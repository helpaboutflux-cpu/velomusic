package com.velomusic.app.net

import com.velomusic.app.data.Track
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Lyrics from several sources, in the order that gives the best sync:
 *  1. LRCLIB (community LRC with line timestamps, sometimes word timestamps)
 *  2. YouTube caption track (word level json3, cut to this exact video)
 *  3. YouTube Music lyrics page / LRCLIB plain lyrics (no timing)
 *
 * The first two are cross-checked against each other: when the lyric file belongs to a
 * different edit of the song the caption track is used to measure (and correct) the shift,
 * and to lend its word timings to the matching lines.
 */
object LyricsRepository {

    private const val UA = "VeloMusic/1.1.1 (personal Android app)"

    /** Apple Music's provider key in the source list and on [Lyrics.source]. */
    private const val APPLE_SOURCE = "Apple Music"

    private val cache = ConcurrentHashMap<String, Lyrics?>()

    private val noiseWords = listOf(
        "official", "video", "mv", "m/v", "lyric", "lyrics", "가사", "audio", "뮤직비디오",
        "performance", "live", "fan cam", "fancam", "color coded", "한글", "자막", "eng",
        "한국어", "국어", "korean", "japanese", "english", "ver", "version", "cover",
        "커버", "remastered", "remaster", "스튜디오", "세로", "직캠",
        "1시간", "hour", "loop", "full ver", "full album", "teaser", "쇼츠", "shorts"
    )

    suspend fun load(
        rawTrack: Track,
        captions: List<CaptionTrack> = emptyList(),
        mediaDurationMs: Long = 0L
    ): Lyrics? = withContext(Dispatchers.IO) {
        // v2.15.12: an upload's channel (웅키, 알파, 트렌디 TRENDY) is never sent to the
        // lyric databases as the song's artist - the title's own credit is read instead.
        val track = com.velomusic.app.data.SearchFill.lyricsTrack(rawTrack)
        // The captioned answer is a different result (word timing attached), so it gets its
        // own key: the page shows the plain database answer at once and the captioned one
        // replaces it a moment later.
        val key = track.id + "@" + (mediaDurationMs / 1000) + if (captions.isEmpty()) "" else "+c"
        cache[key]?.let { return@withContext it }
        val want = when {
            mediaDurationMs > 0 -> mediaDurationMs
            track.durationSec > 0 -> track.durationSec * 1000
            else -> 0L
        }
        // The second pass only carries the video's own captions, and the words are already
        // known by then: the captions lend their timing to the file in hand instead of every
        // database being asked a second time.
        if (captions.isNotEmpty()) {
            val base = lastGood[track.id] ?: cached(track.id)
            if (base != null) {
                val captionAnswer = captionLyrics(track, captions)?.let { LyricMeta.clean(it, track) }
                val merged = LyricMeta.clean(resolve(want, base, captionAnswer) ?: base, track)
                cache[key] = merged
                lastGood[track.id] = merged
                // The caption track stays a provider of its own, even when the file's own
                // words were the ones kept: the listener can still pick it (v2.5.0).
                captionAnswer?.let { offer(track.id, it) }
                return@withContext merged
            }
        }
        val result = fetch(track, captions, mediaDurationMs, key)
        if (result != null) {
            // v2.15.19: the heading and credit lines some files open with are dropped before
            // the words are cached, offered or shown (and so before anything is translated).
            val cleaned = LyricMeta.clean(result, track)
            cache[key] = cleaned
            lastGood[track.id] = cleaned
            cleaned
        } else {
            // Never trade lyrics that were already found for nothing: a later lookup with
            // an unknown duration (or a source that is briefly down) keeps the words.
            lastGood[track.id] ?: cached(track.id)
        }
    }

    /** The last lyrics that were actually shown for a track, whatever the lookup key. */
    private val lastGood = ConcurrentHashMap<String, Lyrics>()

    /**
     * Every provider's answer for a track, kept so the listener can switch between them.
     * A provider that answered late still lands here, even if another one was shown first.
     */
    private val offers = ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, Lyrics>>()

    /** The answers of each source for [trackId], best first. */
    fun offerings(trackId: String): List<Lyrics> {
        val map = offers[trackId] ?: return emptyList()
        return map.values.sortedWith(
            compareByDescending<Lyrics> { it.lines.count { l -> l.words.size >= 2 } }
                .thenByDescending { it.synced }
                .thenByDescending { it.lines.size }
        )
    }

    private fun offer(trackId: String, lyrics: Lyrics) {
        if (lyrics.lines.isEmpty()) return
        note(trackId, lyrics.source, lyrics)
        val bucket = offers.getOrPut(trackId) { java.util.concurrent.ConcurrentHashMap() }
        val key = lyrics.source + "|" + lyrics.lines.size + "|" + lyrics.synced
        val existing = bucket[key]
        if (existing == null || lyrics.lines.count { it.words.isNotEmpty() } >
            existing.lines.count { it.words.isNotEmpty() }
        ) bucket[key] = lyrics
    }

    /**
     * Every provider that was asked for a track, answered or not, so the source list can
     * show "단어별" / "줄별" / "동기화되지 않음" / "가사 없음" next to its name.
     *
     * [name] is the key the choice is made by; [label] is what the row reads on screen.
     */
    data class SourceOffer(
        val name: String,
        val lyrics: Lyrics?,
        val state: String,
        val label: String = name
    )

    val providerOrder = listOf(
        "LRCLIB", "Netease", "Kugou", "QQ Music", "lyrics.ovh",
        "Apple Music", "YouTube 자막", "YouTube 뮤직"
    )

    /** The four the list shows first; the rest live under "다른 출처". */
    val primaryProviders = providerOrder.take(4)

    private val sourceStates =
        ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, SourceOffer>>()

    const val NO_KEY_STATE = "키 필요"

    /** The provider key of the video's own captions, and the one an ASR track is filed under. */
    const val CAPTION = "YouTube 자막"
    const val AUTO_CAPTION = "YouTube 자동 자막"

    /**
     * What a provider is called on screen.
     *
     * The keys stay as they are - they are what a chosen source is stored by - but the list
     * says 유튜브, the way the rest of the app does (v2.4.0).
     */
    fun displayName(name: String?): String = when (name) {
        CAPTION -> "유튜브 자막"
        AUTO_CAPTION -> "유튜브 자동 자막"
        "YouTube 뮤직" -> "유튜브 뮤직"
        else -> name.orEmpty()
    }

    /**
     * Apple Music's lyrics (the Better Lyrics TTML answer) are the one source whose name is
     * not shown anywhere on the lyrics UI (v2.15.3). The v2.15.1 build had removed every
     * provider label, but the listener meant only this one: when Apple's lines are on screen
     * the card reads "준비됨" and the provider is left out of the source list, while LRCLIB,
     * KuGou, Netease, QQ Music, lyrics.ovh and YouTube show their names as before.
     */
    fun hidesSource(source: String?): Boolean {
        val name = source?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return name.equals(APPLE_SOURCE, ignoreCase = true) ||
            name.startsWith("$APPLE_SOURCE ", ignoreCase = true) ||
            name.startsWith("$APPLE_SOURCE(", ignoreCase = true)
    }

    /** The source name the lyrics header and strip may show; null for Apple Music (or no source). */
    fun visibleSource(source: String?): String? {
        val name = source?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (hidesSource(name)) null else name
    }

    /** The provider list for the source panel with Apple Music left out (v2.15.3). */
    fun visibleSources(offers: List<SourceOffer>): List<SourceOffer> =
        offers.filterNot { hidesSource(it.name) }

    fun stateOf(lyrics: Lyrics?): String = when {
        lyrics == null || lyrics.lines.isEmpty() -> "가사 없음"
        lyrics.hasWordTiming -> "단어별"
        lyrics.synced -> "줄별"
        else -> "동기화되지 않음"
    }

    private fun note(trackId: String, name: String, lyrics: Lyrics?, state: String? = null) {
        val bucket = sourceStates.getOrPut(trackId) { java.util.concurrent.ConcurrentHashMap() }
        // An auto-generated caption track is named apart from a written one: the listener
        // chose "유튜브 자동 자막" knowingly, and a click on it must land (v2.4.0).
        val shown = if (name == CAPTION && lyrics?.asr == true) AUTO_CAPTION else name
        val next = SourceOffer(name, lyrics, state ?: stateOf(lyrics), displayName(shown))
        val old = bucket[name]
        // A later answer replaces an earlier one, except that a real lyric is never
        // replaced by a miss.
        if (old == null || next.lyrics != null || old.lyrics == null) bucket[name] = next
        // The auto track is listed under its own key as well, so both caption kinds can be
        // seen - and picked - side by side.
        if (shown == AUTO_CAPTION && lyrics != null) {
            bucket[AUTO_CAPTION] = SourceOffer(AUTO_CAPTION, lyrics, stateOf(lyrics), displayName(AUTO_CAPTION))
        }
    }

    /** The lyrics a provider answer is remembered under, for a click on its row. */
    fun offerOf(trackId: String, name: String): Lyrics? = sourceStates[trackId]?.get(name)?.lyrics

    /** The whole list for the info sheet, in a stable order. */
    fun sources(trackId: String): List<SourceOffer> {
        val bucket = sourceStates[trackId].orEmpty()
        val out = ArrayList<SourceOffer>(providerOrder.size + 1)
        for (name in providerOrder) {
            out += bucket[name] ?: SourceOffer(name, null, "가사 없음", displayName(name))
            if (name == CAPTION) {
                bucket[AUTO_CAPTION]?.let { out += it }
            }
        }
        return out
    }

    /**
     * The pick the app makes by itself: word-level timing first, then line timing, then
     * untimed words. Among equals, the file written for the same length of recording wins.
     */
    fun auto(trackId: String): Lyrics? {
        val answers = sourceStates[trackId].orEmpty().values
            .mapNotNull { it.lyrics }
            .filter { it.lines.isNotEmpty() }
        // A recognised caption is never the app's own pick while anything written exists.
        val written = answers.filter { !it.asr }
        return best(if (written.isNotEmpty()) written else answers)
    }

    /**
     * True when these lines are Korean: at least a few syllables of Hangul.
     *
     * A K-pop release is often uploaded to Chinese and Western databases twice: once in
     * Hangul and once in romanised syllables ("Bunmyeong da anda mideossji"). Both are the
     * same song, and the romanised file can even carry word timing - but it is not what a
     * Korean listener wants to read, and translating it produces nonsense on top.
     */
    fun hasHangul(lines: List<LyricLine>): Boolean =
        lines.any { line -> hangul.containsMatchIn(line.text) }

    private val hangul = Regex("[\\uAC00-\\uD7A3]")

    /**
     * Drops candidates written in Latin letters when another candidate has real Korean.
     * A Hangul line-timed file therefore beats a romanised word-timed one. When nothing has
     * Hangul (an English song, or a Korean song only found romanised) the list is untouched.
     */
    fun preferHangul(candidates: List<Lyrics>): List<Lyrics> {
        if (candidates.size < 2) return candidates
        val korean = candidates.filter { it.lines.isNotEmpty() && hasHangul(it.lines) }
        return if (korean.isEmpty()) candidates else korean
    }

    fun best(candidates: List<Lyrics>): Lyrics? {
        val pool = preferHangul(candidates)
        // v2.15.18: among files with Hangul, the one that reads most Korean wins the tie
        // (a mostly-Hangul file over a Hangul/romanised mix).
        return pool.maxWithOrNull(
            compareBy<Lyrics> { rank(it) }
                .thenBy { hangulShare(it.lines) }
                .thenBy { it.lines.size }
        )
    }

    /**
     * Whether this row is a Korean song (v2.15.18): its title or artist carries Hangul.
     *
     * Such a song's romanised lyrics ("Saekki songarak geon yaksogeun an ...") are the same
     * words in Latin letters - never what a Korean listener should be shown while any
     * source has real Hangul, and never a source for a Korean machine translation.
     */
    fun isKoreanTrack(track: Track?): Boolean {
        if (track == null) return false
        if (hangul.containsMatchIn(track.title) || hangul.containsMatchIn(track.artist)) return true
        val original = track.originalTitle.orEmpty()
        return original.isNotBlank() && hangul.containsMatchIn(original)
    }

    /** Share of the letters in these lines that are Hangul (0 for a romanised Korean file). */
    fun hangulShare(lines: List<LyricLine>): Float {
        var letters = 0
        var hangulCount = 0
        for (line in lines) {
            for (c in line.text) {
                if (!c.isLetter()) continue
                letters++
                if (isHangul(c)) hangulCount++
            }
        }
        return if (letters == 0) 0f else hangulCount.toFloat() / letters
    }

    /** The same share read off raw LRC / plain text, before it is parsed. */
    fun hangulShareText(raw: String): Float {
        var letters = 0
        var hangulCount = 0
        for (c in raw) {
            if (!c.isLetter()) continue
            letters++
            if (isHangul(c)) hangulCount++
        }
        return if (letters == 0) 0f else hangulCount.toFloat() / letters
    }

    private fun isHangul(c: Char): Boolean =
        c in '\uAC00'..'\uD7A3' || c in '\u3131'..'\u314E' || c in '\u314F'..'\u3163'


    /**
     * 4 = word timing from a lyric file, 3 = line timing from LRCLIB, 2 = line timing from
     * any other source, 1 = words without timing, 0 = the video's own captions or speech
     * recognition, which are offered but never chosen by themselves.
     *
     * LRCLIB goes ahead of the other line-timed sources: its files are written for the
     * recording itself, while a line-timed NetEase or KuGou file that has a few more lines
     * is often a different edit of the song and drifts.
     */
    private fun rank(lyrics: Lyrics): Int = when {
        lyrics.asr -> 0
        lyrics.hasWordTiming -> 4
        lyrics.source.startsWith("YouTube") -> 1
        lyrics.synced && lyrics.source.startsWith("LRCLIB", true) -> 3
        lyrics.synced -> 2
        else -> 1
    }

    fun invalidate(trackId: String) {
        cache.keys.filter { it.startsWith(trackId) }.forEach { cache.remove(it) }
        sourceStates.remove(trackId)
        // A lookup that came back empty (a timeout, a key refusal) must not stay empty for
        // “가사 다시 찾기”: Apple's cache is kept by title and artist, not by track id, so
        // it is emptied beside this one (v2.15.1).
        runCatching { AppleLyrics.clear() }
    }

    fun cached(trackId: String): Lyrics? = cache.entries.firstOrNull { it.key.startsWith(trackId) }?.value

    /**
     * Every provider is asked at the same moment and the first words to arrive are the
     * words on screen.
     *
     * A lyric lookup used to be a chain of waits: the file database first, then the other
     * databases, then a timed file, then the plain ones, and only after all of them had
     * given up were the song's other names (a Korean release's English original) looked up.
     * On a new song that added up to twenty seconds before anything was returned, so the
     * words appeared a few retries later, when one of the caches had filled in the
     * background. Now the race decides: the first real answer is shown at once, the slow
     * providers keep going and write their answer into the cache and the source panel, and
     * the player's own re-pick swaps in a better timed file a moment later.
     */
    private suspend fun fetch(
        track: Track,
        captions: List<CaptionTrack>,
        mediaDurationMs: Long,
        key: String
    ): Lyrics? {
        val want = when {
            mediaDurationMs > 0 -> mediaDurationMs
            track.durationSec > 0 -> track.durationSec * 1000
            else -> 0L
        }
        // v2.15.18: a Korean song is never settled by a romanised spelling while another
        // source in the race can answer with real Hangul.
        val koreanSong = isKoreanTrack(track)
        val answers = Channel<Lyrics>(Channel.UNLIMITED)

        fun ask(name: String, block: suspend () -> Lyrics?) {
            sideScope.launch {
                val result = runCatching { block() }.getOrNull()
                    ?.let { LyricMeta.clean(it, track) }
                    ?.takeIf { it.lines.isNotEmpty() }
                if (result != null) {
                    remember(key, track.id, result)
                    answers.trySend(result)
                } else {
                    note(track.id, name, null)
                }
            }
        }
        // The video's own captions are a real answer, not only a timing aid. A written
        // Korean caption track goes into the race at once, so a song the databases do not
        // know under any of its names still shows its words instead of an empty page
        // (v2.5.0). A machine-recognised track waits for the databases first.
        val captionAnswer = captionLyrics(track, captions)?.let { LyricMeta.clean(it, track) }
        if (captionAnswer != null && !captionAnswer.asr) {
            remember(key, track.id, captionAnswer)
            answers.trySend(captionAnswer)
        }
        ask("LRCLIB") { lrclib(track, want) }
        ask("Netease") { Netease.lyrics(track) }
        ask("Kugou") { LyricsSources.kugou(track) }
        ask("QQ Music") { QqMusic.lyrics(track) }
        ask("lyrics.ovh") { LyricsSources.ovh(track) }
        // Apple Music's syllable-level TTML, when the public service has it cached. Its
        // answer also says whether a key would be needed, for the source panel.
        sideScope.launch {
            val answer = runCatching { AppleLyrics.fetch(track) }.getOrNull()
                ?: AppleLyrics.AppleAnswer(null)
            val lyrics = answer.lyrics?.let { LyricMeta.clean(it, track) }
            if (lyrics != null && lyrics.lines.isNotEmpty()) {
                remember(key, track.id, lyrics)
                answers.trySend(lyrics)
            } else {
                note(
                    track.id,
                    AppleLyrics.SOURCE,
                    null,
                    if (answer.needsKey) NO_KEY_STATE else null
                )
            }
        }

        // A Korean release is often in the databases under its English name only (아일릿
        // "체포하겠어" is `ILLIT - NOT CUTE ANYMORE`). Those names are asked at the same
        // moment as everything else - and each name is looked up in the three databases at
        // once - instead of after every other answer had already failed.
        if (asksAlternates(track)) {
            sideScope.launch {
                val names = runCatching { ITunes.alternateTitles(track, want) }.getOrNull().orEmpty()
                for ((title, artist) in names) {
                    val alternate = track.copy(
                        id = track.id + "#alt:" + title.take(24),
                        title = title,
                        artist = artist.ifBlank { track.artist },
                        match = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
                    )
                    val found = firstAnswer(
                        listOf(
                            { lrclib(alternate, want) },
                            { Netease.lyrics(alternate) },
                            { LyricsSources.kugou(alternate) },
                            { QqMusic.lyrics(alternate) },
                            { LyricsSources.ovh(alternate) }
                        ),
                        preferHangul = koreanSong
                    )
                    val cleaned = found?.let { LyricMeta.clean(it, track) }
                    if (cleaned != null) {
                        remember(key, track.id, cleaned)
                        answers.trySend(cleaned)
                        return@launch
                    }
                }
            }
        }

        // v2.15.12: 한글 곡의 가사가 한글 제목·아티스트로 0건일 때 - iTunes US의 영문 공식
        // 제목·아티스트로 다시 찾는다. `눈` / `릴타치 & 호치키스` (206초)는 US 매장에서
        // `Snow` / `Lil tachi & HOTCHKISS` (205.7초)이고, LRCLIB에 영문 이름으로 물으면
        // 6건이 답한다. 아티스트의 &·,·feat.도 나눠 `Lil tachi`만으로도 묻는다.
        if (hangul.containsMatchIn(track.title) || hangul.containsMatchIn(track.artist)) {
            sideScope.launch {
                val english = runCatching { ITunes.englishCredit(track) }.getOrNull() ?: return@launch
                if (english.title.equals(track.title, true) && english.artist.equals(track.artist, true)) return@launch
                val pairs = ITunes.lyricAliasPairs(english.title, english.artist)
                for ((title, artist) in pairs) {
                    val alias = track.copy(
                        id = track.id + "#en:" + title.take(20) + ":" + artist.take(16),
                        title = title,
                        artist = artist,
                        match = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
                    )
                    val found = firstAnswer(
                        listOf(
                            { lrclib(alias, want) },
                            { Netease.lyrics(alias) },
                            { LyricsSources.kugou(alias) },
                            { QqMusic.lyrics(alias) },
                            { LyricsSources.ovh(alias) }
                        ),
                        preferHangul = koreanSong
                    )
                    val cleaned = found?.let { LyricMeta.clean(it, track) }
                    if (cleaned != null) {
                        remember(key, track.id, cleaned)
                        answers.trySend(cleaned)
                        return@launch
                    }
                }
            }
        }

        // v2.15.18: when the first answer for a Korean song is a romanised spelling (no
        // Hangul at all), it is kept only as the fallback - the race keeps listening (within
        // the same wait) for a source with real Hangul before anything is returned.
        var firstHangul: Lyrics? = null
        var firstAny: Lyrics? = null
        withTimeoutOrNull(FIRST_ANSWER_WAIT_MS) {
            while (firstHangul == null) {
                val next = answers.receive()
                if (firstAny == null) firstAny = next
                if (!koreanSong || hasHangul(next.lines)) firstHangul = next
            }
        }
        val first = firstHangul ?: firstAny
        if (first != null) {
            val shown = resolve(want, first, captionAnswer) ?: first
            offer(track.id, shown)
            // A caption track that is not the one shown is still a provider the listener
            // can pick from the info panel.
            captionAnswer?.let { offer(track.id, it) }
            return shown
        }

        // Nothing from any database within the wait: the video's own captions are still
        // words, and a database answer that lands during the grace is still taken.
        val fromCaptions = captionLyrics(track, captions)?.let { LyricMeta.clean(it, track) }
        fromCaptions?.let { offer(track.id, it) }
        withTimeoutOrNull(CAPTION_GRACE_MS) { answers.receive() }?.let { late ->
            val shown = resolve(want, late, fromCaptions) ?: late
            offer(track.id, shown)
            return shown
        }

        // Nothing timed: any real words are still worth showing, so the video's lyrics page
        // is the last question.
        withTimeoutOrNull(PLAIN_WAIT_MS) { runCatching { musicPlain(track) }.getOrNull() }
            ?.let {
                val cleaned = LyricMeta.clean(it, track)
                offer(track.id, cleaned)
                return cleaned
            }
        return fromCaptions
    }

    /**
     * The first of several lookups that has words. The others are left to finish in the
     * background, so a caller never waits for the slowest of them. Internal for the tests.
     */
    internal suspend fun firstAnswer(
        asks: List<suspend () -> Lyrics?>,
        timeoutMs: Long = ALTERNATE_WAIT_MS,
        /** A Korean song: wait for an answer with real Hangul before taking the first one (v2.15.18). */
        preferHangul: Boolean = false
    ): Lyrics? {
        val any = CompletableDeferred<Lyrics>()
        val hangul = CompletableDeferred<Lyrics>()
        asks.forEach { ask ->
            sideScope.launch {
                val found = runCatching { ask() }.getOrNull()
                    ?.takeIf { it.lines.isNotEmpty() } ?: return@launch
                any.complete(found)
                if (hasHangul(found.lines)) hangul.complete(found)
            }
        }
        if (preferHangul) {
            withTimeoutOrNull(timeoutMs) { hangul.await() }?.let { return it }
            // No source answered with Hangul in time: the first answer stands as fallback.
            return withTimeoutOrNull(50L) { any.await() }
        }
        return withTimeoutOrNull(timeoutMs) { any.await() }
    }

    /**
     * A Korean title or artist, or a row the app renamed: the databases may know the song
     * only under its original (English, Japanese) name, which the row now carries in
     * [Track.alias] (v2.5.0).
     */
    fun asksAlternates(track: Track): Boolean =
        hangul.containsMatchIn(track.title) ||
            hangul.containsMatchIn(track.artist) ||
            !track.originalTitle.isNullOrBlank()

    /** A source that answered after the screen gave up still fills the cache for the retry. */
    private fun remember(key: String, trackId: String, lyrics: Lyrics) {
        cache[key] = lyrics
        lastGood[trackId] = lyrics
        offer(trackId, lyrics)
    }

    /** How long the screen waits for any database before falling back to captions. */
    private const val FIRST_ANSWER_WAIT_MS = 5_000L
    /** How long a database answer that is already in the cache is waited for. */
    private const val CAPTION_GRACE_MS = 1_200L
    /** The first words of one alternate title (three databases asked at once). */
    private const val ALTERNATE_WAIT_MS = 4_000L
    private const val PLAIN_WAIT_MS = 2_500L

    /** Database lookups outlive the screen that asked for them; they only fill the cache. */
    private val sideScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Picks between the lyric file and the video's own captions, correcting the file when
     * the two disagree by a constant.
     */
    private fun resolve(want: Long, file: Lyrics?, captions: Lyrics?): Lyrics? {
        if (file == null) return captions
        if (captions == null || !captions.synced) return file
        // Once a database has the words, they stay: a caption track (especially an
        // automatic one) is never allowed to replace the text, only to lend its timing.

        val drift = if (want > 0 && file.sourceDurationMs > 0) {
            abs(file.sourceDurationMs - want)
        } else 0L

        // A file written for a different edit (an intro, a radio cut) reads late; then its
        // own timing is not applied, and the words are shown as they are.
        if (drift > 3000) return file.copy(confidence = 0.4f)

        val offset = LyricsAlign.estimateOffset(file.lines, captions.lines) ?: 0L
        val confidence = LyricsAlign.confidence(file.lines, captions.lines)
        val words = LyricsAlign.attachWords(file.lines, captions.lines, offset)
        return file.copy(
            lines = words,
            autoOffsetMs = offset,
            confidence = if (offset == 0L) confidence else maxOf(confidence, 0.5f)
        )
    }

    // ------------------------------------------------------------------
    // LRCLIB
    // ------------------------------------------------------------------

    private fun lrclib(track: Track, wantDurationMs: Long): Lyrics? {
        val wantSec = if (wantDurationMs > 0) wantDurationMs / 1000 else 0L
        val candidates = candidates(track)
        val korean = hangul.containsMatchIn(track.title) || hangul.containsMatchIn(track.artist)
        // v2.15.18: for a Korean song a romanised answer (no Hangul at all) is kept only as
        // the last fallback - every step below prefers a file with real Hangul and the
        // search runs on until one is found or the candidates are exhausted.
        var romanized: Lyrics? = null
        fun keep(found: Lyrics?): Lyrics? {
            if (found == null) return null
            if (!korean || hasHangul(found.lines)) return found
            if (romanized == null) romanized = found
            return null
        }

        // 1. The exact record. A duration that is a few seconds off from the uploaded video
        //    is normal (intro, outro, a radio edit), so the same lookup is repeated without
        //    the duration before giving up on the exact endpoint.
        candidates.forEachIndexed { index, (title, artist) ->
            if (title.isBlank()) return@forEachIndexed
            // v2.15.7: the song's own artist is the witness even when the query pair carries
            // none (a title-only last resort); a blank witness let another artist's file of
            // the same title through on a length that happened to match.
            val by = artist.ifBlank { track.artist }
            keep(runCatching { exact(title, by, wantSec) }.getOrNull())?.let { return it }
            if (index < 2 && wantSec > 0) {
                keep(runCatching { exact(title, by, 0L) }.getOrNull())?.let { return it }
            }
        }

        // 2. Search by title and artist, where a remix or a differently written artist name
        //    still lands on the right song.
        for ((title, artist) in candidates) {
            if (title.isBlank()) continue
            val by = artist.ifBlank { track.artist }
            runCatching {
                val url = buildString {
                    append("https://lrclib.net/api/search?track_name=")
                    append(InnerTube.urlEncode(title))
                    if (artist.isNotBlank()) {
                        append("&artist_name=")
                        append(InnerTube.urlEncode(artist))
                    }
                }
                val arr = getJson(url) as? JSONArray ?: return@runCatching null
                pickBest(arr, wantSec, title, by, wantHangul = korean)
            }.getOrNull()?.let { keep(it) }?.let { return it }
        }

        // 3. A free text search: the pairing of a candidate title with the artist first
        //    ("붉은 노을 BIGBANG"), then the bare title. LRCLIB stores a song under one of
        //    its two names ("Sunset Glow (붉은 노을)"), so a search without the artist is
        //    easily pushed aside by another song that carries the same words.
        for (q in freeSearchQueries(track)) {
            runCatching {
                val arr = getJson("https://lrclib.net/api/search?q=" + InnerTube.urlEncode(q)) as? JSONArray
                    ?: return@runCatching null
                pickBest(arr, wantSec, q, track.artist, wantHangul = korean)
            }.getOrNull()?.let { keep(it) }?.let { return it }
        }

        return romanized
    }

    /** `/api/get`, which needs the title, the artist and (optionally) the length to agree. */
    private fun exact(title: String, artist: String, wantSec: Long): Lyrics? {
        val url = buildString {
            append("https://lrclib.net/api/get?track_name=")
            append(InnerTube.urlEncode(title))
            if (artist.isNotBlank()) {
                append("&artist_name=")
                append(InnerTube.urlEncode(artist))
            }
            if (wantSec > 0) append("&duration=").append(wantSec)
        }
        val body = getJson(url) as? JSONObject ?: return null
        val duration = body.optDouble("duration", 0.0)
        // v2.15.7: the words belong to the artist who sings them. A same-title hit by somebody
        // else (G-DRAGON's HOME SWEET HOME for 빌런의 앨범's Home Sweet Home) is not this
        // song's lyrics, however close its length is.
        if (!lyricsMatches(artist, wantSec, body.optString("artistName"), duration.toLong())) return null
        val inside = wantSec <= 0 || duration <= 0 || abs(duration - wantSec) <= MAX_DRIFT_SEC
        return lyricsFromLrclib(body, wantSec, keepTiming = inside)
    }

    private fun getJson(url: String): Any? {
        Http.get(url, mapOf("Accept" to "application/json", "User-Agent" to UA)).use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) return null
            val text = resp.body?.string().orEmpty()
            if (text.isBlank()) return null
            return runCatching { Any().let { org.json.JSONTokener(text).nextValue() } }.getOrNull()
        }
    }

    /**
     * The closest recording wins. A synced candidate more than [MAX_DRIFT_SEC] away from the
     * track that is playing is not trusted for timing, because lining a 3:20 album cut up
     * against a 9:07 music video is exactly what made the words crawl out of step. A music
     * video that is 20 or 30 seconds longer than the album cut is normal, so the window is
     * wide. When nothing inside the window has timing, the words are still worth having: the
     * nearest record is returned as plain lyrics rather than nothing at all.
     */
    private fun pickBest(
        arr: JSONArray,
        wantSec: Long,
        wantTitle: String,
        wantArtist: String = "",
        wantHangul: Boolean = false
    ): Lyrics? {
        pickBestScored(arr, wantSec, wantTitle, wantArtist, Mode.SyncedInWindow, wantHangul)?.let { return it }
        pickBestScored(arr, wantSec, wantTitle, wantArtist, Mode.PlainInWindow, wantHangul)?.let { return it }
        return pickBestScored(arr, wantSec, wantTitle, wantArtist, Mode.Nearest, wantHangul)
    }

    private enum class Mode { SyncedInWindow, PlainInWindow, Nearest }

    private fun pickBestScored(
        arr: JSONArray,
        wantSec: Long,
        wantTitle: String,
        wantArtist: String,
        mode: Mode,
        wantHangul: Boolean = false
    ): Lyrics? {
        var best: JSONObject? = null
        var bestScore = -1.0
        // v2.15.18: for a Korean song the best candidate with real Hangul is tracked apart
        // so a romanised spelling of the same song can never outscore it on length or title.
        var hangulBest: JSONObject? = null
        var hangulScore = -1.0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("instrumental")) continue
            val synced = o.optString("syncedLyrics")
            val plain = o.optString("plainLyrics")
            if (mode == Mode.SyncedInWindow && synced.isBlank()) continue
            if (mode == Mode.PlainInWindow && plain.isBlank()) continue
            if (mode == Mode.Nearest && synced.isBlank() && plain.isBlank()) continue

            val duration = o.optDouble("duration", 0.0)
            val diff = if (wantSec > 0 && duration > 0) abs(duration - wantSec) else 8.0
            val inside = wantSec <= 0 || duration <= 0 || diff <= MAX_DRIFT_SEC
            if (mode != Mode.Nearest && !inside) continue

            val title = o.optString("trackName").ifBlank { o.optString("name") }
            val artist = o.optString("artistName")
            // v2.15.7: another artist's file of the same title is never this song's lyrics.
            if (!lyricsMatches(wantArtist, wantSec, artist, duration.toLong())) continue
            val bonus = titleMatchScore(wantTitle, title, wantArtist, artist)
            // Out of the window, a shorter distance is still the better guess.
            val score = 60.0 - minOf(diff, 55.0) + bonus
            if (score > bestScore) {
                bestScore = score
                best = o
            }
            if (wantHangul) {
                val share = hangulShareText(synced.ifBlank { plain })
                if (share > 0f) {
                    val koreanScore = score + 40.0 * share
                    if (koreanScore > hangulScore) {
                        hangulScore = koreanScore
                        hangulBest = o
                    }
                }
            }
        }
        val chosen = (if (wantHangul) hangulBest ?: best else best) ?: return null
        return lyricsFromLrclib(chosen, wantSec, keepTiming = mode == Mode.SyncedInWindow || mode == Mode.PlainInWindow)
    }

    /**
     * Whether a lyrics provider's record can be the words of this track (v2.15.7).
     *
     * Two witnesses: who sings it and how long it is. A record whose artist is clearly
     * somebody else is refused even when its title and length agree - the lyric files of a
     * hugely popular song that shares a title (G-DRAGON's HOME SWEET HOME, 카더가든's Home
     * Sweet Home, 艾志恒Asen's Home Sweet Home) were being shown for 빌런의 앨범's Home
     * Sweet Home. When either side names no artist at all nothing can be verified, so the
     * record has to name nobody either and agree closely in length; a known singer whose
     * song is not this track's is never taken on a title alone.
     */
    fun lyricsMatches(wantArtist: String, wantSec: Long, gotArtist: String, gotSec: Long): Boolean {
        val mine = wantArtist.trim()
        val theirs = gotArtist.trim()
        if (mine.isBlank()) {
            if (theirs.isNotBlank()) return false
            return lenientLength(wantSec, gotSec)
        }
        if (theirs.isBlank()) return lenientLength(wantSec, gotSec)
        return !OfficialAudio.contradicts(mine, theirs, wantSec, gotSec)
    }

    /** When one side names no artist, the length is the only witness left. */
    private fun lenientLength(wantSec: Long, gotSec: Long): Boolean =
        wantSec <= 0 || gotSec <= 0 || abs(wantSec - gotSec) <= UNKNOWN_ARTIST_DRIFT_SEC

    /** How far a lyrics record without an artist name may be from the song's own length. */
    const val UNKNOWN_ARTIST_DRIFT_SEC = 15L

    /**
     * "내꺼 하는 법 (How to be mine) (Aiobahn Remix)" matches the wanted "내꺼 하는 법"; a
     * record that only shares the first word does not. The two names of a song are often
     * swapped between brackets ("붉은 노을 (Sunset Glow)" vs "Sunset Glow (붉은 노을)"), so the
     * whole title is compared as well as the bare one, and a matching artist adds weight.
     */
    internal fun titleMatchScore(want: String, got: String, wantArtist: String, gotArtist: String): Double {
        val a = normalizeLoose(want)
        val b = normalizeLoose(got)
        var score = 0.0
        if (a.length >= 2 && b.length >= 2) {
            if (a == b) score = 26.0
            else if (b.startsWith(a) || a.startsWith(b) || b.contains(a) || a.contains(b)) score = 20.0
        }
        if (score == 0.0) {
            val ab = normalizeTitle(want)
            val bb = normalizeTitle(got)
            if (ab.length >= 2 && bb.length >= 2) {
                if (ab == bb) score = 22.0
                else if (bb.startsWith(ab) || ab.startsWith(bb) || bb.contains(ab) || ab.contains(bb)) score = 15.0
            }
        }
        if (score > 0.0 && wantArtist.isNotBlank() && gotArtist.isNotBlank()) {
            val x = normalizeTitle(wantArtist)
            val y = normalizeTitle(gotArtist)
            if (x.isNotEmpty() && y.isNotEmpty() && (x.contains(y) || y.contains(x))) score += 8.0
        }
        return score
    }

    /** Lowercase letters and digits only, brackets kept: the two names of a song both stay. */
    private fun normalizeLoose(raw: String): String =
        raw.lowercase().replace(Regex("[^0-9a-z가-힣]"), "")

    private fun normalizeTitle(raw: String): String =
        bareTitle(raw).lowercase().replace(Regex("[^0-9a-z가-힣]"), "")

    private fun lyricsFromLrclib(o: JSONObject, wantSec: Long, keepTiming: Boolean = true): Lyrics? {
        val durationMs = (o.optDouble("duration", 0.0) * 1000).toLong()
        val synced = o.optString("syncedLyrics")
        if (synced.isNotBlank()) {
            val lines = Lrc.parse(synced)
            if (lines.isNotEmpty() && keepTiming) {
                return Lyrics(
                    lines = lines,
                    source = "LRCLIB",
                    synced = true,
                    sourceDurationMs = durationMs
                )
            }
            // The words are right but the timing belongs to another edit of the song, so
            // they are shown without it instead of disappearing.
            if (lines.isNotEmpty()) {
                return Lyrics(
                    lines = lines.map { it.copy(startMs = 0, endMs = 0, words = emptyList()) },
                    source = "LRCLIB",
                    synced = false,
                    plain = lines.joinToString("\n") { it.text },
                    sourceDurationMs = durationMs
                )
            }
        }
        val plain = o.optString("plainLyrics")
        if (plain.isNotBlank()) {
            val lines = Lrc.plain(plain)
            if (lines.isNotEmpty()) {
                return Lyrics(lines, "LRCLIB", false, plain, sourceDurationMs = durationMs)
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // YouTube captions
    // ------------------------------------------------------------------

    private fun captionLyrics(track: Track, captions: List<CaptionTrack>): Lyrics? {
        if (captions.isEmpty()) {
            note(track.id, "YouTube 자막", null)
            return null
        }
        val ranked = captions.sortedBy { c ->
            when {
                c.kind == "asr" -> 9
                c.language.startsWith("ko") && c.kind == null -> 0
                c.language.startsWith("ko") -> 1
                c.language.startsWith("en") && c.kind == null -> 2
                c.language.startsWith("en") -> 3
                else -> 4
            }
        }
        var best: Lyrics? = null
        for (c in ranked.take(3)) {
            val json = InnerTube.captionsJson3(c) ?: continue
            val lines = Lrc.parseJson3(json)
            val usable = lines.count { it.text.length > 1 }
            if (usable < 2) continue
            val candidate = Lyrics(
                lines = lines,
                source = if (c.kind == "asr") "YouTube 자동 자막" else "YouTube 자막",
                synced = true,
                confidence = if (c.kind == "asr") 0.3f else if (usable >= 8) 0.55f else 0.3f,
                asr = c.kind == "asr"
            )
            if (best == null || usable > best.lines.size) best = candidate
        }
        note(track.id, "YouTube 자막", best)
        return best
    }

    // ------------------------------------------------------------------
    // YouTube Music plain lyrics
    // ------------------------------------------------------------------

    private suspend fun musicPlain(track: Track): Lyrics? {
        val text = InnerTube.musicLyrics(track.id)
            // The upload the app plays may carry no lyrics of its own (an official audio
            // upload with the words turned off). The same song's other upload does, and
            // YouTube Music answers with it under either of the row's names (v2.5.0).
            ?: runCatching {
                val names = buildList {
                    add(track.title)
                    track.originalTitle?.let { add(it) }
                }.filter { it.isNotBlank() }.distinct()
                var found: String? = null
                for (name in names.take(2)) {
                    val query = listOf(name, track.artist).filter { it.isNotBlank() }.joinToString(" ")
                    val hit = InnerTube.musicSearch(query, InnerTube.SONGS)
                        .firstOrNull { it.id != track.id && it.id.length == 11 &&
                            // v2.15.7: the first search row can be another artist's song of the
                            // same title; its lyrics page is not this song's.
                            !OfficialAudio.contradicts(track.artist, it.artist, track.durationSec, it.durationSec) &&
                            lyricsMatches(track.artist, track.durationSec, it.artist, it.durationSec)
                        }
                        ?: continue
                    found = InnerTube.musicLyrics(hit.id)
                    if (found != null) break
                }
                found
            }.getOrNull()
        val lines = if (text == null) emptyList() else Lrc.plain(text)
        if (lines.isEmpty()) {
            note(track.id, "YouTube 뮤직", null)
            return null
        }
        val lyrics = Lyrics(lines, "YouTube 뮤직", false, text)
        note(track.id, "YouTube 뮤직", lyrics)
        return lyrics
    }

    // ------------------------------------------------------------------
    // Title / artist candidates
    // ------------------------------------------------------------------

    /**
     * The free-text queries of the last lookup step: every candidate title paired with the
     * artist first ("붉은 노을 BIGBANG"), then on its own. LRCLIB stores a song under one of
     * its two names, so the pairing has to come before the bare title.
     */
    fun freeSearchQueries(track: Track): List<String> {
        val queries = LinkedHashSet<String>()
        for ((title, artist) in candidates(track)) {
            if (title.isBlank()) continue
            if (artist.isNotBlank()) queries.add("$title $artist")
            queries.add(title)
        }
        queries.add(bareTitle(track.title))
        return queries.filter { it.isNotBlank() }.take(8)
    }

    fun candidates(track: Track): List<Pair<String, String>> {
        val raw = track.title
        val artistClean = cleanArtist(track.artist)
        val out = LinkedHashSet<Pair<String, String>>()

        fun add(title: String, by: String) {
            val t = title.trim()
            if (t.length >= 2) out.add(t to by.trim())
        }

        // The title as uploaded, then the same title with every bracket cut out.
        add(cleanTitle(raw), artistClean)
        add(bareTitle(raw), artistClean)

        for (d in listOf(" - ", " – ", " — ", " | ")) {
            val idx = raw.indexOf(d)
            if (idx <= 0) continue
            val left = raw.substring(0, idx).trim()
            val right = raw.substring(idx + d.length).trim()
            val titles = listOf(cleanTitle(right), bareTitle(right)).filter { it.isNotBlank() }.distinct()
            val artists = listOf(cleanTitle(left), bareTitle(left)).filter { it.isNotBlank() }.distinct()
            for (t in titles) {
                for (a in artists) add(t, a)
                // A title on its own still matches: the artist is written differently on
                // almost every upload (stage name, romanisation, "- Topic").
                add(t, "")
            }
            add(cleanTitle(left), artistClean)
        }

        // Nothing matched the separators: hand the search endpoint the bare title anyway.
        add(bareTitle(raw), "")
        // A bracketed second name is its own title too: "붉은 노을 (Sunset Glow)" has to
        // offer both "붉은 노을" and "Sunset Glow" to the lyric databases.
        bracketGroup.findAll(raw).forEach { match ->
            val inner = match.value.trim('(', ')', '[', ']', '【', '】', '（', '）', ' ')
            if (inner.length >= 2) {
                val lower = inner.lowercase()
                val isNote = noiseWords.any { lower.contains(it) } ||
                    lower.startsWith("feat") || lower.contains("feat.")
                if (!isNote) {
                    add(inner, artistClean)
                    add(cleanTitle(inner), artistClean)
                }
            }
        }
        // The name this row had before the app localised it: the databases often hold the
        // song under that spelling only, so it is offered as its own title and with the
        // artist's original name (v2.5.0).
        track.originalTitle?.takeIf { it.length >= 2 }?.let { old ->
            val by = track.originalArtist ?: artistClean
            add(old, by)
            add(old, "")
            add(bareTitle(old), by)
        }
        if (out.isEmpty()) add(raw, artistClean)
        return out.toList()
    }

    /** The title with version notes removed but other brackets kept as they were. */
    fun cleanTitle(raw: String): String {
        var s = bracketGroup.replace(raw) { m ->
            val inner = m.value.lowercase()
            if (noiseWords.any { inner.contains(it) }) " " else " " + m.value + " "
        }
        s = s.replace(Regex("\\s+"), " ").trim()
        s = s.trim(' ', '-', '|', '·', '–', '—')
        return s
    }

    /**
     * The song's own name: every bracket gone, whatever it held. "유니(Yuni) - 내꺼 하는 법
     * (국어 Ver.)" has to offer the search endpoint "내꺼 하는 법" or it is never found.
     */
    fun bareTitle(raw: String): String {
        var s = bracketGroup.replace(raw, " ")
        s = s.replace(Regex("\\s+"), " ").trim()
        return s.trim(' ', '-', '|', '·', '–', '—')
    }

    private fun cleanArtist(raw: String): String {
        var s = raw.trim()
        s = s.removeSuffix(" - Topic").removeSuffix(" - topic")
        s = s.replace("VEVO", "").trim()
        return s
    }

    private const val MAX_DRIFT_SEC = 35.0

    /** Any bracketed note: (…), […], 【…】, in full width or not. */
    private val bracketGroup = Regex("[（(\\[【][^)）\\]】]*[)）\\]】]")
}
