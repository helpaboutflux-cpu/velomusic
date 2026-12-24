package com.velomusic.app

import com.velomusic.app.data.SearchFill
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.OfficialAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * VeloMusic Lite v1.1.7 — the search timing, freshness guards and view-state memory.
 *
 * Everything here is pure Kotlin (no Android, no network) so the rules can be checked in unit
 * tests, and so one search and the search after it follow exactly the same path:
 *
 *  - **Debounce split** (search guide §3.1): the local filter answers at once (`0ms`), an
 *    autocomplete suggestion waits `120ms`, and the external catalogue round waits `180ms`
 *    (was one `220ms` for everything).
 *  - **Cancel the previous request** ([SearchScheduler]): every new word cancels the job of
 *    the word before it, and because the HTTP layer is cancellable too the old sockets are
 *    closed instead of piling up behind the new search (the "first search fast, later slow"
 *    report).
 *  - **Stale UI guard** ([SearchGuard]): every payload remembers which query it is for; a
 *    late answer for an older word never overwrites the screen of the newer one.
 *  - **Tab/query view state memory** ([SearchViewStates]): the last answer and scroll
 *    position of a (mode, method, query) come back on the same frame when the listener
 *    returns to that tab or word, beside the 5-minute [SearchCache].
 *  - **Early pagination prefetch** ([PagerPrefetch]): the next page starts when the last
 *    visible row is within 4 items of the end.
 */
object SearchPipeline {

    /** Debounce of a local-only filter (nothing to wait for). */
    const val LOCAL_DEBOUNCE_MS = 0L

    /** Debounce of autocomplete suggestions. */
    const val SUGGEST_DEBOUNCE_MS = 120L

    /** Debounce of the external catalogue search (iTunes / www.youtube.com). */
    const val API_DEBOUNCE_MS = 180L

    /**
     * How long the optional `music.youtube.com` search may take before the search goes on
     * without it. In Korea YouTube Music is restricted (empty answers / timeouts without a
     * VPN); it is an extra, never a dependency.
     */
    const val MUSIC_CATALOGUE_BUDGET_MS = 1_200L

    /** The primary YouTube source: www.youtube.com InnerTube, which answers from Korea. */
    const val WEB_SEARCH_TIMEOUT_MS = 4_000L

    /** How many background matches (= playable ids) one search may start. */
    const val MATCH_TOP = 12

    /** How many matching rows run at once. */
    const val MATCH_CONCURRENCY = 2

    /** One page of search result rows shown before the next is prefetched. */
    const val PAGE_SIZE = 20

    enum class Surface { LOCAL, SUGGEST, API }

    /** The pause before a search for [surface] leaves the device. */
    fun debounceMs(surface: Surface): Long = when (surface) {
        Surface.LOCAL -> LOCAL_DEBOUNCE_MS
        Surface.SUGGEST -> SUGGEST_DEBOUNCE_MS
        Surface.API -> API_DEBOUNCE_MS
    }

    /** Which kind of wait a typed word takes: typed-in-full API search, suggestions, local. */
    fun surfaceFor(mode: SearchMode?, submitted: Boolean): Surface = when {
        mode == SearchMode.LYRICS -> Surface.API
        submitted -> Surface.API
        else -> Surface.SUGGEST
    }
}

/**
 * The freshness guard of the search screen (`forQuery == currentQuery`).
 *
 * A payload is stamped with the query it was found for (`SearchPayload.forQuery`). The screen
 * and the view model both ask this object whether a state may be drawn for the words that are
 * in the field right now: a late answer for "IU" is refused while the field says "IUA"
 * instead of flashing for a frame.
 */
object SearchGuard {

    fun isCurrent(forQuery: String, currentQuery: String): Boolean {
        val q = currentQuery.trim()
        if (q.isEmpty()) return forQuery.isEmpty()
        return forQuery.trim() == q
    }

    /** Passes a fresh state through and holds a stale one behind the loading skeleton. */
    fun gate(state: UiState<SearchPayload>, currentQuery: String): UiState<SearchPayload> {
        if (state !is UiState.Ready) return state
        val q = currentQuery.trim()
        if (q.isEmpty()) return state
        if (state.data.music.isEmpty() && state.data.artists.isEmpty() &&
            state.data.playlists.isEmpty() && state.data.youtube.videos.isEmpty() &&
            state.data.youtube.channels.isEmpty() && state.data.youtube.playlists.isEmpty() &&
            state.data.forQuery.isEmpty()
        ) return state
        return if (isCurrent(state.data.forQuery, q)) state else UiState.Loading
    }
}

/**
 * Tab/query view state memory (`viewStateMap`): the answer, its scroll row and when it was
 * shown, keyed by (mode, method, normalised query). Bounded LRU so a long session cannot grow
 * without end; the 5-minute [SearchCache] still decides whether an answer is fresh enough to
 * skip the network — this only makes coming back to a tab or a just-typed word instant.
 */
object SearchViewStates {

    const val MAX_ENTRIES = 24

    data class ViewState(val payload: SearchPayload, val scrollIndex: Int = 0, val at: Long = 0L)

    private val entries = object : LinkedHashMap<String, ViewState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ViewState>?): Boolean =
            size > MAX_ENTRIES
    }

    private fun key(mode: String, method: String, query: String): String =
        SearchCache.key(mode, method, query)

    @Synchronized
    fun put(mode: String, method: String, query: String, payload: SearchPayload, scrollIndex: Int = 0, now: Long = System.currentTimeMillis()) {
        if (SearchCache.normalize(query).isEmpty()) return
        entries[key(mode, method, query)] = ViewState(payload, scrollIndex.coerceAtLeast(0), now)
    }

    @Synchronized
    fun get(mode: String, method: String, query: String): ViewState? =
        entries[key(mode, method, query)]

    /** Remembers how far the listener had scrolled in the answer of [query]. */
    @Synchronized
    fun rememberScroll(mode: String, method: String, query: String, index: Int) {
        val k = key(mode, method, query)
        val old = entries[k] ?: return
        entries[k] = old.copy(scrollIndex = index.coerceAtLeast(0))
    }

    @Synchronized
    fun scrollFor(mode: String, method: String, query: String): Int =
        entries[key(mode, method, query)]?.scrollIndex ?: 0

    @Synchronized
    fun clear() = entries.clear()

    @Synchronized
    fun size(): Int = entries.size
}

/**
 * Cancels the previous search and runs the new one; only the newest generation may deliver a
 * result. Kept apart from the view model so three searches in a row can be checked in a unit
 * test: each one finishes in its own budget, the one before it is cancelled, and an older
 * answer arriving late is dropped.
 */
class SearchScheduler {

    @Volatile private var current: Job? = null

    @Volatile private var generation: Long = 0L

    /** The query of the newest submission (trimmed). */
    @Volatile var latestQuery: String = ""
        private set

    fun cancel() {
        generation += 1
        current?.cancel()
        current = null
    }

    fun isCurrent(gen: Long): Boolean = gen == generation && gen > 0L

    fun generationOf(): Long = generation

    /**
     * Cancels whatever was running and starts [search] after [debounceMs] (0 = at once).
     * [onResult] runs only when this submission is still the newest one.
     */
    fun <T> submit(
        scope: CoroutineScope,
        query: String,
        debounceMs: Long,
        search: suspend () -> T,
        onResult: (T) -> Unit
    ): Job {
        current?.cancel()
        val gen = ++generation
        latestQuery = query.trim()
        val job = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            if (gen != generation) return@launch
            val result = search()
            if (gen == generation) onResult(result)
        }
        current = job
        return job
    }
}

/**
 * Early pagination prefetch (search guide §3.4): the next page is asked for when the last
 * visible row is within [EARLY_ITEMS] items of the end, not when the listener hits the floor
 * and waits on a spinner.
 */
object PagerPrefetch {

    /** How many rows before the end the next page starts. */
    const val EARLY_ITEMS = 4

    /** True when the visible window reaches the last [threshold] rows of [totalItems]. */
    fun isNearEnd(lastVisibleIndex: Int, totalItems: Int, threshold: Int = EARLY_ITEMS): Boolean {
        if (totalItems <= 0 || lastVisibleIndex < 0) return false
        return lastVisibleIndex >= totalItems - threshold
    }

    /** How many rows are shown after one more page is added. */
    fun nextShown(shown: Int, total: Int, page: Int = SearchPipeline.PAGE_SIZE): Int {
        if (total <= shown) return total
        return minOf(total, shown.coerceAtLeast(0) + page.coerceAtLeast(1))
    }

    /** The first page of [total] rows. */
    fun firstShown(total: Int, page: Int = SearchPipeline.PAGE_SIZE): Int =
        minOf(total, page.coerceAtLeast(1)).coerceAtLeast(0)
}

/**
 * v1.1.7: how a www.youtube.com search answer completes an iTunes answer in memory.
 *
 * The two primary catalogues answer the same query in the same round. The web rows let each
 * store row carry its official upload id before anything is tapped ([matchStoreRows]), and
 * add the songs only YouTube carries ([webExtras]). Pure, so the merge is checked in tests
 * with real answer rows.
 *
 * v1.1.9: a www.youtube.com row is a playable upload (often a fan's lyric video on 웅키/알파),
 * not the song's official record. Its id stays the playable video id, but its title, artist,
 * album, cover and length are replaced with the iTunes official ones when the store answered
 * the same song ([webCatalogue]/[webExtras] with `store`). Uploader channels are never shown
 * as the artist, the same official song is kept once, and a lyric upload the store did not
 * know has its title cleaned in the fallback.
 */
object CatalogueMerge {

    /** The song title and artist parsed from a YouTube upload title. */
    data class Credit(val title: String, val artist: String?)

    private val remark = Regex("""[(（\[【]([^)）\]】]*)[)）\]】]""")
    private val trailingBracket = Regex("""^(.+?)\s*[(（\[【]([^)）\]】]*)[)）\]】]\s*$""")
    private val separator = Regex("""\s+[-–—]\s+""")
    private val emoji = Regex("""[\uD83C-\uDBFF\uDC00-\uDFFF\u2600-\u27BF\u2B00-\u2BFF]""")
    private val lyricTail = Regex("""\s*[ㅣ｜|]\s*(lyrics?|가사).*$""", RegexOption.IGNORE_CASE)
    private val trailingRemark = Regex(
        """\s+(official\s*(audio|video|music\s*video|mv|m/v|lyric\s*video)|lyric\s*video|lyrics?\s*(video)?|가사|audio\s*only|audio|m/v|mv|music\s*video|뮤직비디오)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val uploadRemarkWords = listOf(
        "lyric", "lyrics", "가사", "번역", "color coded", "han/rom/eng", "han rom eng",
        "자막", "lrc", "official audio", "official video", "official music video",
        "official mv", "official m/v", "music video", "m/v", "뮤직비디오", "audio only",
        "lyric video", "official lyric", "remaster", "remastered", "eng", "jpn", "chn",
        "kor", "hd", "4k"
    )

    private fun isUploadRemark(inner: String): Boolean {
        val lower = inner.lowercase().trim()
        if (lower.isEmpty()) return false
        // Keep a guest/producer credit and the song's own parenthetical title.
        if (lower.startsWith("feat") || lower.startsWith("ft.") || lower.startsWith("prod") ||
            lower.startsWith("with ")
        ) return false
        return uploadRemarkWords.any { word -> lower == word || lower.contains(word) }
    }

    /**
     * The song title and artist inside a YouTube upload title.
     *
     * `릴러말즈 (Leellamarz) - 거리에서 (Feat. ASH ISLAND) [거리에서]ㅣLyrics/가사` becomes
     * `거리에서 (Feat. ASH ISLAND)` by `릴러말즈 (Leellamarz)`. `🖤…🖤 | 릴러말즈 - 거리에서 ...`
     * keeps what follows the `|`. Only upload remarks are removed: `[가사/Lyrics]`,
     * `ㅣLyrics/가사`, `(Official Audio)`, `(2022 Remastered)`, language notes.
     */
    fun cleanCredit(raw: String): Credit {
        var text = raw.trim()
        if (text.contains('|') || text.contains('｜')) {
            val after = text.substringAfterLast('|').substringAfterLast('｜').trim()
            if (after.isNotEmpty()) text = after
        }
        text = lyricTail.replace(text, " ")
        text = remark.replace(text) { m -> if (isUploadRemark(m.groupValues[1])) " " else m.value }
        var previous = ""
        while (previous != text) {
            previous = text
            text = trailingRemark.replace(text, " ").trim()
        }
        text = text.replace(Regex("\\s+"), " ").trim().trim('-', '–', '—', '|', '·').trim()
        var artist: String? = null
        var title = text
        val sep = separator.find(text)
        if (sep != null) {
            val left = text.substring(0, sep.range.first).trim()
            val right = text.substring(sep.range.last + 1).trim()
            if (left.isNotEmpty() && right.isNotEmpty() && left.length <= 60) {
                artist = left
                title = right
            }
        }
        // A bracket that repeats the song's own name ("거리에서 [거리에서]") comes off.
        val key = SongIdentity.rawTitleKey(title)
        if (key.isNotEmpty()) {
            title = remark.replace(title) { m ->
                val inner = SongIdentity.rawTitleKey(m.groupValues[1])
                if (inner.isNotEmpty() && inner == key) " " else m.value
            }
            title = title.replace(Regex("\\s+"), " ").trim()
        }
        return Credit(title = title, artist = artist?.replace(Regex("\\s+"), " ")?.trim())
    }

    /** An emotional hook with no song credit in it ("🖤여태껏 쓴 곡이 모두 한 …"). */
    fun looksEmotionalPhrase(raw: String): Boolean {
        val text = raw.trim()
        val hook = text.substringBefore('|').substringBefore('｜').trim()
        if (hook.isEmpty()) return false
        val hasCredit = separator.containsMatchIn(hook)
        if (emoji.containsMatchIn(hook) && !hasCredit) return true
        return hook != text && !hasCredit && hook.length >= 12
    }

    /** `김광석 (Kim Kwang Seok)` → `김광석`, when the bracket is the other script. */
    fun koreanLead(text: String): String {
        val trimmed = text.trim()
        val m = trailingBracket.matchEntire(trimmed) ?: return trimmed
        val outer = m.groupValues[1].trim()
        val inner = m.groupValues[2].trim()
        return if (SearchFill.containsHangul(outer) && !SearchFill.containsHangul(inner)) outer else trimmed
    }

    /**
     * The iTunes official row of [store] for this upload, or null when none is clearly the
     * same song.
     *
     * An exact title (brackets and guest credits taken out by [SearchFill.baseTitleKey]) is
     * required. Several singers have a song called `거리에서`, so the artist has to agree
     * (the parsed credit, the store name inside the upload title, or the same act) or the
     * length has to within 5 seconds. Pure, so the choice is checked in tests.
     */
    fun matchStore(
        title: String,
        artist: String?,
        durationSec: Long,
        rawTitle: String,
        store: List<Track>
    ): Track? {
        if (store.isEmpty() || title.isBlank()) return null
        val webKeys = listOf(SearchFill.baseTitleKey(title), SongIdentity.rawTitleKey(title))
            .filter { it.isNotEmpty() }.toSet()
        if (webKeys.isEmpty()) return null
        val lead = artist?.trim()?.takeIf { it.isNotEmpty() }?.let { SongIdentity.artistKey(koreanLead(it)) }.orEmpty()
        val artistKey = artist?.trim()?.takeIf { it.isNotEmpty() }?.let { SongIdentity.artistKey(it) }.orEmpty()
        var best: Track? = null
        var bestScore = -1
        var bestDiff = Long.MAX_VALUE
        for (row in store) {
            val storeKeys = listOf(SearchFill.baseTitleKey(row.title), SongIdentity.rawTitleKey(row.title))
            if (storeKeys.none { it.isNotEmpty() && it in webKeys }) continue
            val storeArtistKey = SongIdentity.artistKey(row.artist)
            val artistScore = when {
                lead.isNotEmpty() && storeArtistKey.isNotEmpty() &&
                    (lead == storeArtistKey || lead.contains(storeArtistKey) || storeArtistKey.contains(lead)) -> 50
                artistKey.isNotEmpty() && artistKey == storeArtistKey -> 50
                // v1.1.10 한글↔영문 아티스트 표: "시스템 서울" upload ↔ "System Seoul" store row.
                artist != null && artist.isNotBlank() &&
                    com.velomusic.app.data.ArtistAliases.same(row.artist, artist) -> 50
                lead.isNotEmpty() && com.velomusic.app.data.ArtistAliases.same(row.artist, lead) -> 50
                OfficialAudio.titleNamesArtist(row.artist, rawTitle) -> 45
                !artist.isNullOrBlank() && OfficialAudio.sameArtist(row.artist, artist) -> 45
                else -> 0
            }
            val diff = if (durationSec > 0L && row.durationSec > 0L) abs(durationSec - row.durationSec) else Long.MAX_VALUE
            val durationScore = when {
                diff <= 2L -> 30
                diff <= 5L -> 20
                diff <= 15L -> 8
                else -> 0
            }
            if (artistScore == 0 && durationScore < 20) continue
            val score = 60 + artistScore + durationScore
            if (score > bestScore || (score == bestScore && diff < bestDiff)) {
                best = row
                bestScore = score
                bestDiff = diff
            }
        }
        return best
    }

    /** The official title: a Korean upload title beats an English translation from the store. */
    fun officialTitle(cleanTitle: String, storeTitle: String): String {
        val store = storeTitle.trim()
        val clean = cleanTitle.trim()
        if (store.isEmpty()) return clean
        return if (!SearchFill.containsHangul(store) && SearchFill.containsHangul(clean)) clean else store
    }

    /** The official artist: never the uploader channel; Korean spelling kept over a translation. */
    fun officialArtist(cleanArtist: String?, storeArtist: String): String {
        val store = storeArtist.trim()
        val clean = cleanArtist?.trim().orEmpty()
        if (store.isEmpty()) return if (clean.isEmpty()) "" else koreanLead(clean)
        return if (!SearchFill.containsHangul(store) && SearchFill.containsHangul(clean)) koreanLead(clean) else store
    }

    private fun officialize(row: Track, store: List<Track>): Track? {
        val credit = cleanCredit(row.title)
        val matched = matchStore(credit.title, credit.artist, row.durationSec, row.title, store)
        val evidence = row.copy(
            uploadTitle = row.uploadTitle ?: row.title,
            uploadArtist = row.uploadArtist ?: row.artist,
            match = null
        )
        if (matched != null) {
            return evidence.copy(
                title = officialTitle(credit.title, matched.title),
                artist = officialArtist(credit.artist, matched.artist),
                album = matched.album ?: row.album,
                thumbnail = matched.thumbnail ?: row.thumbnail,
                durationSec = if (matched.durationSec > 0L) matched.durationSec else row.durationSec
            )
        }
        if (credit.title.isBlank()) return null
        // An emotional hook with no song credit in it is not a result row.
        if ((credit.artist == null || credit.artist.isBlank()) && looksEmotionalPhrase(row.title)) return null
        // Fallback: the cleaned title and the artist parsed from the title. The uploader
        // channel is never shown as the artist (v1.1.9).
        val artist = credit.artist?.let { koreanLead(it) }.orEmpty()
        return evidence.copy(title = credit.title, artist = artist)
    }

    /**
     * Each store row that is still waiting for its stream gets the official upload chosen from
     * [web] by [com.velomusic.app.net.ITunes.pick] (the label's own M/V / `- Topic` audio, never
     * a stage, a cover or a random re-upload). Rows that do not match stay as they are.
     */
    fun matchStoreRows(store: List<Track>, web: List<Track>): List<Track> {
        if (store.isEmpty() || web.isEmpty()) return store
        return store.map { row ->
            if (!row.needsMatch) row
            else runCatching { ITunes.pick(row, web) }.getOrNull() ?: row
        }
    }

    /**
     * v1.1.8: the `www.youtube.com` search rows that may stand as a song answer on their own:
     * the official pure audio (tier 0), a lyric video (tier 1) or an audio-only upload
     * (tier 2). A music video, a stage, a fancam, a cover or an unvouched re-upload is not
     * one. When the YouTube Music catalogue answers nothing from a Korean address, these rows
     * are the search's primary source.
     *
     * v1.1.9: each row is rewritten to the official metadata of the same song in [store]
     * (its YouTube id stays), duplicates of one official song are kept once (the official
     * audio first), and the official pure audio rows lead the lyric uploads.
     */
    fun webCatalogue(q: String, web: List<Track>, store: List<Track> = emptyList()): List<Track> {
        if (web.isEmpty()) return emptyList()
        data class Held(val index: Int, val row: Track, val tier: Int, val matched: Boolean)
        val held = LinkedHashMap<String, Held>()
        for ((index, row) in web.withIndex()) {
            val channel = row.sourceChannel ?: row.artist
            val tier = OfficialAudio.playbackTier(row, channel, "", q, 0L)
            if (tier > 2) continue
            val enriched = officialize(row, store) ?: continue
            val key = SongIdentity.key(enriched).takeIf { it != "|" } ?: ("id:" + row.id)
            val candidate = Held(index, enriched, tier, enriched.album != null)
            val old = held[key]
            if (old == null) {
                held[key] = candidate
            } else if (candidate.tier < old.tier ||
                (candidate.tier == old.tier && candidate.matched && !old.matched)
            ) {
                // The better upload of the same song takes the first song's place.
                held[key] = candidate.copy(index = old.index)
            }
        }
        return held.values
            .sortedWith(compareBy<Held> { it.tier }.thenBy { it.index })
            .map { it.row }
    }

    /**
     * Songs only www.youtube.com carries for the typed words (not in the store's answer).
     *
     * A row is added when it is about the words typed, is not a song a store row already holds
     * (its title, or a title with the artist name in front of it), and is an official audio or
     * a lyric/audio upload ([webCatalogue]). At most [WEB_EXTRAS], in YouTube's own order.
     */
    fun webExtras(q: String, store: List<Track>, web: List<Track>): List<Track> {
        if (web.isEmpty()) return emptyList()
        val typed = SongIdentity.rawTitleKey(q)
        if (typed.isEmpty()) return emptyList()
        // A one-syllable Korean word is a whole song name ("눈"): keep Hangul words of any
        // length, and only a one-letter Latin fragment is pointless as a match word.
        val words = typed.split(' ').filter { it.isNotEmpty() && (it.length > 1 || it.any { c -> c.code > 127 }) }
        if (words.isEmpty()) return emptyList()
        // A store row is the song's title and artist. A web row is the same song when its
        // title key is that title (alone, or with the artist's name in front of it, as the
        // uploads of a music video do). A same-named song by another artist is a new row.
        // The artist is compared in every spelling known for it: the Korean key, the Latin
        // spelling the store gave, and the compact form.
        val storeSongs = store.map { s ->
            val name = s.artist.trim()
            val keys = (listOf(
                SongIdentity.artistKey(name),
                SongIdentity.rawTitleKey(name),
                runCatching { ITunes.koreanArtist(name) }.getOrNull().orEmpty(),
                runCatching { ITunes.latinArtist(name) }.getOrNull().orEmpty()
            ) + com.velomusic.app.data.ArtistAliases.forms(name).map { SongIdentity.rawTitleKey(it) })
                .filter { it.isNotEmpty() }.distinct()
            val key = SongIdentity.rawTitleKey(s.title)
            val extras = keys + keys.map { it.replace(" ", "") }
            Triple(key, keys, extras)
        }
        val storeKeys = store.mapTo(HashSet()) { SongIdentity.key(it) }
        val candidates = webCatalogue(q, web, store)
        val seen = HashSet<String>()
        val out = ArrayList<Track>()
        for (row in candidates) {
            if (out.size >= WEB_EXTRAS) break
            val key = SongIdentity.key(row)
            val textKey = SongIdentity.rawTitleKey(row.title)
            if (textKey.isEmpty()) continue
            val hay = textKey + " " + SongIdentity.artistKey(row.artist)
            if (words.none { word -> hay.split(' ').contains(word) || hay.contains(word) }) continue
            // The store already answered this song: it is not a YouTube-only extra.
            if (key in storeKeys) continue
            val uploader = row.uploadArtist ?: row.sourceChannel ?: row.artist
            val uploaderKey = SongIdentity.artistKey(uploader)
            val uploaderRaw = SongIdentity.rawTitleKey(uploader)
            val keyCompact = textKey.replace(" ", "")
            val sameSong = storeSongs.any { (titleKey, artistKeys, artistForms) ->
                if (titleKey.isEmpty()) return@any false
                val artistMatch = artistKeys.isNotEmpty() && artistKeys.any { a ->
                    a.isNotEmpty() && (uploaderKey == a || uploaderKey.contains(a) || uploaderRaw.contains(a))
                }
                val artistInTitle = artistForms.any { a ->
                    a.isNotEmpty() && (textKey.contains(a) || keyCompact.contains(a.replace(" ", "")))
                }
                when {
                    // Same title: the same song only when it is the same artist's upload. Another
                    // artist's song of that name (same title, different uploader) is a new row.
                    textKey == titleKey -> artistMatch || artistInTitle
                    // The title inside a longer one ("TWICE What is Love M/V"): the same song
                    // when the artist's name is in the title or the uploader is that artist.
                    textKey.contains(titleKey) -> artistMatch || artistInTitle
                    else -> false
                }
            }
            if (sameSong) continue
            if (!seen.add(key)) continue
            out.add(row.copy(kind = TrackKind.VIDEO, match = null))
        }
        return out
    }

    /** How many YouTube-only rows one search may add beside the store answer. */
    const val WEB_EXTRAS = 12
}
