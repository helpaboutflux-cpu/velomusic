package dev.lelonio.square.velo.data

import android.content.Context
import android.content.SharedPreferences
import dev.lelonio.square.velo.net.ITunes
import dev.lelonio.square.velo.net.InnerTube
import dev.lelonio.square.velo.net.OfficialAudio
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * The music video of a song, for Loop.
 *
 * v2.10.0 made Loop play the upload each row named, so a song opened from the library or
 * the chart showed its picture. For a song the app resolved itself that picture is the
 * label's audio upload - an artist's `- Topic` channel, one still cover for four minutes -
 * so the feed that is supposed to be music videos was a slideshow (the listener's report,
 * v2.13.0: "정지 커버 대신 진짜 MV를 찾아서 띄워 줘").
 *
 * Loop now asks YouTube for the song's own music video before a row is played. The search
 * answers with everything that carries the title - a stage cut, a fancam, a cover, a lyric
 * clip, somebody else's song with the same name - so nothing is taken on its title alone:
 *
 *  - [needsVideo] says which rows are worth asking about at all (an audio upload or a
 *    catalogue row, never a row that already is a video).
 *  - [pick] keeps only the uploads that are the song's official video, with the artist a
 *    song is by ([OfficialAudio.contradictedBy]) and a title that names this song
 *    ([ITunes.matchScore]) as two separate gates.
 *  - A song with no video keeps the audio it had: [resolve] answers with the row it was
 *    given, so the feed is never empty and never plays a stranger's cover.
 *
 * The answer is cached by the song's identity ([SongIdentity]), in memory and in a small
 * JSON map, a miss included - a song without a video is not looked up again on every swipe.
 * The pure parts are tested without a phone or a network in
 * [dev.lelonio.square.velo.V2130Test].
 */
object LoopVideos {

    private const val PREFS = "velo_loop_mv"
    private const val KEY_MAP = "map_v1"

    /** A video found is trusted for this long; a deleted upload is looked up again. */
    const val HIT_TTL_MS = 45L * 24 * 60 * 60 * 1000

    /** A song with no video is asked about again after this long - a new video may exist. */
    const val MISS_TTL_MS = 3L * 24 * 60 * 60 * 1000

    /** Words an official music video puts in its title. */
    private val videoWords = listOf(
        "official music video", "official mv", "official m/v", "official video",
        "music video", "m/v", "mv", "뮤직비디오", "공식 뮤직비디오", "official film"
    )

    /**
     * Words of a lyric clip, a dance practice or a behind-the-scenes video: the same song,
     * not the video the listener means by "MV".
     */
    private val notVideoWords = listOf(
        "lyric video", "lyrics", "lyric", "가사", "자막", "color coded", "han/rom", "rom/eng",
        "dance practice", "안무", "choreography", "behind", "비하인드", "making film",
        "메이킹", "teaser", "티저", "reaction", "리액션", "shorts", "쇼츠"
    )

    /** Words of the label's own audio upload: a still cover, which is what Loop replaces. */
    private val artTrackWords = listOf(
        "official audio", "audio only", "art track", "provided to youtube", "auto-generated"
    )

    /** One cached answer for a song: a video, or the fact that there was none. */
    private data class Entry(
        val videoId: String,
        val title: String,
        val artist: String,
        val thumbnail: String?,
        val durationSec: Long,
        val at: Long
    ) {
        val miss: Boolean get() = videoId.isBlank()

        fun toTrack(display: Track): Track = Track(
            id = videoId,
            title = title.ifBlank { display.title },
            artist = artist.ifBlank { display.artist },
            album = display.album,
            thumbnail = thumbnail ?: display.thumbnail,
            durationSec = durationSec,
            kind = TrackKind.VIDEO,
            sourceChannel = artist.ifBlank { null }
        )

        fun toJson(): JSONObject = JSONObject().apply {
            put("id", videoId)
            put("title", title)
            put("artist", artist)
            if (thumbnail != null) put("thumb", thumbnail)
            put("dur", durationSec)
            put("at", at)
        }

        companion object {
            fun fromJson(o: JSONObject): Entry? {
                val at = o.optLong("at")
                if (at <= 0L) return null
                return Entry(
                    videoId = o.optString("id"),
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    thumbnail = o.optString("thumb").takeIf { it.isNotBlank() },
                    durationSec = o.optLong("dur"),
                    at = at
                )
            }
        }
    }

    @Volatile private var prefs: SharedPreferences? = null
    private val map = ConcurrentHashMap<String, Entry>()

    /** The app's context, once, before any read of the file. */
    fun attach(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            runCatching {
                val raw = p.getString(KEY_MAP, null) ?: return@runCatching
                val root = JSONObject(raw)
                root.keys().forEach { k ->
                    root.optJSONObject(k)?.let { o -> Entry.fromJson(o)?.let { map[k] = it } }
                }
            }
            prefs = p
        }
    }

    // ------------------------------------------------------------------
    // What a row is
    // ------------------------------------------------------------------

    private fun hasWord(haystack: String, word: String): Boolean {
        if (word.isEmpty() || haystack.isEmpty()) return false
        val latin = word.all { it.code < 128 }
        if (!latin) return haystack.contains(word)
        val escaped = Regex.escape(word)
        return Regex("(?<![a-z0-9])$escaped(?![a-z0-9])").containsMatchIn(haystack)
    }

    private fun channelOf(track: Track): String =
        (track.sourceChannel ?: track.artist).trim()

    /** True when the title itself names a music video. */
    fun hasVideoWords(title: String): Boolean {
        val t = title.lowercase()
        return videoWords.any { hasWord(t, it) }
    }

    /** True when the title is a lyric clip, a dance practice or a clip about the song. */
    fun isClipAboutTheSong(title: String): Boolean {
        val t = title.lowercase()
        return notVideoWords.any { hasWord(t, it) }
    }

    /**
     * True when this row is the label's audio upload: an artist's `- Topic` channel, an
     * `official audio` / `art track` title, or a catalogue row the app resolved itself.
     * Those are the rows Loop looks a video up for.
     */
    fun isArtTrack(track: Track): Boolean {
        if (track.isLocal || track.id.length != 11) return false
        if (track.kind == TrackKind.SHORT) return false
        val channel = channelOf(track)
        if (OfficialAudio.isTopicChannel(channel)) return true
        val t = track.title.lowercase()
        if (artTrackWords.any { hasWord(t, it) }) return true
        // A YouTube Music catalogue row carries no channel: the app matched it to the
        // label's audio when it played, and that upload is the one with the still cover.
        return track.kind == TrackKind.MUSIC && track.sourceChannel.isNullOrBlank()
    }

    /**
     * True when this row is worth a look-up: a song whose picture is a still cover.
     *
     * A row that already carries a music video (from a search, a playlist or an earlier
     * look-up) is left alone, and so is a saved stage cut: Loop's rule for the rest of the
     * app - the recording itself - still decides what may play.
     */
    fun needsVideo(track: Track): Boolean {
        if (track.isLocal || track.id.length != 11) return false
        if (track.kind == TrackKind.SHORT) return false
        if (track.needsMatch) return false
        if (!isArtTrack(track)) return false
        // A catalogue row resolved to a video already has its picture.
        return true
    }

    // ------------------------------------------------------------------
    // Choosing the video
    // ------------------------------------------------------------------

    /**
     * True when this upload is the official music video of [song].
     *
     * The artist's own channel, a label's upload and a VEVO channel are official; a stage
     * cut, a fancam, a cover, a remix, a backing track and a lyric clip never are, whatever
     * the title says. Artist and title identity are checked by [pick], not here.
     */
    fun isMusicVideo(song: Track, candidate: Track): Boolean {
        val channel = channelOf(candidate)
        if (OfficialAudio.isTopicChannel(channel)) return false
        if (OfficialAudio.isStage(candidate.title, channel, song.title)) return false
        if (OfficialAudio.isInstrumental(candidate.title, channel, song.title)) return false
        if (OfficialAudio.isRework(candidate.title, channel, song.title)) return false
        if (OfficialAudio.isNonMusic(candidate.title, song.title)) return false
        if (isClipAboutTheSong(candidate.title)) return false
        if (!OfficialAudio.isOfficialMusic(candidate.title, channel, song.artist, song.title)) {
            return false
        }
        if (hasVideoWords(candidate.title)) return true
        if (channel.lowercase().replace(" ", "").contains("vevo")) return true
        // An upload on the artist's own channel with neither word is still a video of the
        // song (an official visualiser, a live film): the channel is the evidence.
        if (song.artist.isNotBlank() && channel.isNotBlank()) {
            return OfficialAudio.sameArtist(channel, song.artist)
        }
        return false
    }

    /** How well an upload answers "the music video of this song". Higher wins. */
    fun videoScore(song: Track, candidate: Track): Int {
        if (!isMusicVideo(song, candidate)) return Int.MIN_VALUE
        var score = ITunes.matchScore(song, candidate)
        val title = candidate.title.lowercase()
        when {
            hasWord(title, "official music video") -> score += 30
            hasWord(title, "official mv") || hasWord(title, "official m/v") -> score += 26
            hasWord(title, "official video") -> score += 22
            hasWord(title, "music video") || hasWord(title, "뮤직비디오") -> score += 18
            hasWord(title, "mv") || hasWord(title, "m/v") -> score += 8
        }
        val channel = channelOf(candidate)
        if (channel.lowercase().replace(" ", "").contains("vevo")) score += 12
        if (song.artist.isNotBlank() && OfficialAudio.sameArtist(channel, song.artist)) score += 10
        // The video should be the same song, not a ten-minute film or a thirty-second cut.
        if (song.durationSec > 0 && candidate.durationSec > 0) {
            val gap = kotlin.math.abs(song.durationSec - candidate.durationSec)
            score += when {
                gap <= 15 -> 14
                gap <= 45 -> 8
                gap <= 120 -> 0
                else -> -18
            }
        }
        return score
    }

    /** Letters and digits only: the shape two spellings of a name share. */
    private fun shape(value: String): String =
        value.lowercase().replace(Regex("[^0-9a-z가-힣]"), "")

    /**
     * True when the upload says whose song it is: the artist's own channel, a VEVO channel,
     * or a title that names the artist (a distributor writes "ARTIST - TITLE").
     *
     * A label's channel does not say who sings, so the title is the only witness there - and
     * another singer's upload of the same title has neither the channel nor the name, which
     * is exactly the difference this tells (v2.13.0).
     */
    fun namesTheArtist(song: Track, candidate: Track): Boolean {
        val artist = song.artist.trim()
        if (artist.isEmpty()) return true
        val channel = channelOf(candidate)
        if (OfficialAudio.sameArtist(channel, artist)) return true
        if (channel.lowercase().replace(" ", "").contains("vevo")) return true
        val title = shape(candidate.title)
        if (title.isEmpty()) return false
        val own = shape(artist)
        if (own.length >= 2 && title.contains(own)) return true
        val korean = shape(runCatching { ITunes.koreanArtist(artist) }.getOrDefault(""))
        if (korean.length >= 2 && korean != own && title.contains(korean)) return true
        val latin = shape(runCatching { ITunes.latinArtist(artist) }.getOrDefault(""))
        return latin.length >= 2 && latin != own && title.contains(latin)
    }

    /**
     * The best music video among [candidates] for [song], or null when none of them is.
     *
     * Three gates stand in front of the ranking: the upload has to be the artist's (or a
     * label's, which names the artist in its title - [namesTheArtist]), it has to be the
     * recording and not a performance of it ([isMusicVideo], and
     * [OfficialAudio.contradictedBy] for the lengths), and its title has to name this song
     * ([ITunes.matchScore]). The score only orders what already passed.
     */
    fun pick(song: Track, candidates: List<Track>): Track? {
        val scored = candidates.asSequence()
            .filter { it.id.length == 11 && it.kind != TrackKind.SHORT && !it.isLocal }
            .filter { it.durationSec == 0L || it.durationSec in 20..1_500 }
            .filterNot { OfficialAudio.contradictedBy(song, it) }
            .filter { namesTheArtist(song, it) }
            .filter { isMusicVideo(song, it) }
            .map { it to videoScore(song, it) }
            .filter { it.second > Int.MIN_VALUE }
            .filter { ITunes.matchScore(song, it.first) >= 26 }
            .sortedByDescending { it.second }
            .toList()
        return scored.firstOrNull()?.first
    }

    /** The phrases asked of YouTube for a row, most specific first. */
    fun phrases(song: Track): List<String> {
        val out = LinkedHashSet<String>()
        val title = song.title.trim()
        val artist = song.artist.trim()
        if (title.isNotEmpty()) {
            out.add(listOf("$artist $title".trim(), "official music video").joinToString(" "))
            out.add(listOf("$artist $title".trim(), "MV").joinToString(" "))
            out.add(listOf(title, artist).filter { it.isNotBlank() }.joinToString(" "))
        }
        return out.take(3)
    }

    /**
     * [song] as the row Loop plays: the video's id and still, the song's own name and
     * artist, so the card under the picture still says which song this is.
     */
    fun apply(song: Track, video: Track): Track = song.copy(
        id = video.id,
        thumbnail = video.thumbnail ?: song.thumbnail,
        durationSec = if (video.durationSec > 0) video.durationSec else song.durationSec,
        alias = song.alias,
        match = null
    )

    // ------------------------------------------------------------------
    // The cache
    // ------------------------------------------------------------------

    private fun persist() {
        val p = prefs ?: return
        runCatching {
            val root = JSONObject()
            map.forEach { (k, v) -> root.put(k, v.toJson()) }
            p.edit().putString(KEY_MAP, root.toString()).apply()
        }
    }

    /** The remembered video for [song], when one was found and is still fresh. */
    fun cachedFor(song: Track, now: Long = System.currentTimeMillis()): Track? {
        val entry = map[SongIdentity.key(song)] ?: return null
        if (entry.miss) return null
        if (now - entry.at > HIT_TTL_MS) return null
        return entry.toTrack(song)
    }

    /** True when this song was asked about recently and had no video. */
    fun recentlyMissed(song: Track, now: Long = System.currentTimeMillis()): Boolean {
        val entry = map[SongIdentity.key(song)] ?: return false
        return entry.miss && now - entry.at <= MISS_TTL_MS
    }

    /** Remembers [video] (or the absence of one) for [song]'s identity. */
    fun remember(song: Track, video: Track?, now: Long = System.currentTimeMillis()) {
        val key = SongIdentity.key(song)
        if (key.endsWith("|")) return
        val entry = if (video == null) {
            Entry("", "", "", null, 0L, now)
        } else {
            Entry(
                videoId = video.id,
                title = video.title,
                artist = video.artist,
                thumbnail = video.thumbnail,
                durationSec = video.durationSec,
                at = now
            )
        }
        map[key] = entry
        persist()
    }

    fun size(): Int = map.size

    fun clearForTest() {
        map.clear()
        prefs = null
    }

    // ------------------------------------------------------------------
    // The look-up
    // ------------------------------------------------------------------

    /**
     * [song] as Loop should play it: its official music video when one is found, the row
     * itself when there is none. [find] answers one phrase with candidate uploads, so the
     * whole look-up runs in a test without a network.
     */
    suspend fun resolve(
        song: Track,
        find: suspend (String) -> List<Track> = { InnerTube.webSearch(it, 12) },
        now: Long = System.currentTimeMillis()
    ): Track {
        if (!needsVideo(song)) return song
        cachedFor(song, now)?.let { return apply(song, it) }
        if (recentlyMissed(song, now)) return song
        var best: Track? = null
        for (phrase in phrases(song)) {
            val candidates = runCatching { find(phrase) }.getOrDefault(emptyList())
            best = pick(song, candidates)
            if (best != null) break
        }
        remember(song, best, now)
        return best?.let { apply(song, it) } ?: song
    }

    /**
     * The same for a run of rows, one at a time: the feed's own order is the order worth
     * asking in, and a burst of searches is what gets the phone's address challenged.
     */
    suspend fun resolveAll(
        rows: List<Track>,
        find: suspend (String) -> List<Track> = { InnerTube.webSearch(it, 12) }
    ): List<Track> = rows.map { resolve(it, find) }
}
