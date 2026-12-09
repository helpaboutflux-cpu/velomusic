package com.velomusic.app.data

import android.content.Context
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.OfficialAudio
import org.json.JSONObject

/**
 * A song's identity across the app's many shelves.
 *
 * The same recording arrives here under several names and several videos: the Korean
 * catalogue's row, the English store's spelling, a search answer, a recommendation, a row
 * that was saved months ago with a live stage's video. What the listener hears, though, is
 * one song - so every row is folded to one key (the artist's name and the song's name,
 * without the brackets and the broadcast words around it) and that key owns one official
 * recording.
 */
object SongIdentity {

    /** Words a title carries around the song itself, not part of its name. */
    private val remarks = Regex("\\([^)]*\\)|\\[[^\\]]*\\]|【[^】]*】")

    private val noise = Regex(
        "\\b(official\\s*(audio|video|music video|mv)|music video|m/v|lyric(s)? video|" +
            "audio only|audio|visualizer|color coded|가사|뮤직비디오|라이브|live|performance|" +
            "stage|fancam|직캠|무대|remaster(ed)?|version|ver\\.?)\\b",
        RegexOption.IGNORE_CASE
    )

    /** A guest credit - "(feat. X)", "feat. X" - names somebody else, not the song. */
    private val feature = Regex(
        "\\s*(feat\\.?|ft\\.?|featuring)\\s+[^,;]+$",
        RegexOption.IGNORE_CASE
    )

    /** The tail a store puts on a single: "- Single", "- EP". */
    private val releaseTail = Regex("\\s*[-–—]\\s*(single|ep|album)$", RegexOption.IGNORE_CASE)

    /**
     * The song's name as a key: lowercase, without bracket remarks, without the words that
     * only describe the upload, without punctuation or spacing. "All I Want for Christmas Is
     * You (Live at Wembley)" and "All I Want For Christmas Is You" meet here.
     */
    fun titleKey(title: String): String {
        var t = remarks.replace(title, " ")
        t = feature.replace(t, " ")
        t = releaseTail.replace(t, " ")
        t = noise.replace(t, " ")
        t = t.lowercase()
            .replace(Regex("[\\[\\](){}'\"`,.!~·\\-–—:/+]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return t
    }

    /**
     * The artist's name as a key. A catalogue spells one artist several ways
     * ("아일릿(ILLIT)", "ILLIT", "아야츠노 유니"), so the bracket and the spacing go, and a
     * name the Korean store already taught is used in its place.
     */
    fun artistKey(artist: String): String {
        val trimmed = artist.trim()
        if (trimmed.isEmpty()) return ""
        // The bracketed other spelling a store puts beside the name comes off first, so the
        // name that is looked up is the artist's own: "ILLIT (아일릿)" is ILLIT, and ILLIT is
        // 아일릿 here (v2.9.1).
        var base = remarks.replace(trimmed, " ")
        base = feature.replace(base, " ")
        val learned = ITunes.koreanArtist(base)
        var a = learned
        // An artist's YouTube channel is named "Artist - Topic"; the person is the artist.
        a = a.replace(Regex("\\s+-\\s*topic$", RegexOption.IGNORE_CASE), " ")
        // "Artist Official", "Artist Music": the channel's decoration, not the name.
        a = a.replace(Regex("\\s+(official|music|vevo)$", RegexOption.IGNORE_CASE), " ")
        a = a.lowercase()
            .replace(Regex("[\\[\\](){}'\"`,.!~·\\-–—:/+]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return a
    }

    fun key(title: String, artist: String): String =
        artistKey(artist) + "|" + titleKey(title)

    fun key(track: Track): String = key(track.title, track.artist)

    /** Every key a row may have been saved under: its own name, and the name it came in as. */
    fun keysOf(track: Track): List<String> {
        val out = LinkedHashSet<String>()
        out.add(key(track.title, track.artist))
        // The spelling a row came in under ("How to be mine", "Past Lives - Single") is a
        // second key for the same song; the artist is the row's own.
        track.alias?.takeIf { it.isNotBlank() }?.let { alias -> out.add(key(alias, track.artist)) }
        track.match?.takeIf { it.isNotBlank() }?.let { phrase ->
            out.add(key(phrase, track.artist))
        }
        return out.filter { !it.endsWith("|") }
    }
}

/**
 * The one official recording of each song, remembered across launches.
 *
 * The app plays the same song from a search, a recommendation and the library; each of those
 * paths used to find its own video, so the same title could be the studio recording in one
 * place and a live stage in another (and 4:01 long in one place and 4:02 in the other). A
 * song's identity ([SongIdentity]) is resolved to one upload - the label's own audio, an
 * artist's `- Topic` channel, never a stage, a cover, an MR or a karaoke file - and every
 * row for that song is rewritten to that upload's id and length before it plays.
 *
 * The pure parts ([pick], [isOfficial], the key functions) are testable without a phone;
 * [canonical] and [remember] persist through the small JSON map below.
 */
object OfficialSources {

    private const val PREFS = "velo_official_sources"
    private const val KEY_MAP = "map_v1"
    // v4: the pass runs again at 2.4.0, because the identity of a song was widened (a guest
    // credit, a "- Single" tail, an artist's channel decoration) and a row saved as a live
    // stage has to be re-matched to the label's recording and its cached audio dropped.
    private const val KEY_MIGRATED = "migrated_v4"

    /** One official upload: only the fields a playable row needs. */
    data class Entry(
        val videoId: String,
        val title: String,
        val artist: String,
        val album: String?,
        val thumbnail: String?,
        val durationSec: Long
    ) {
        fun toTrack(display: Track): Track = display.copy(
            id = videoId,
            album = album ?: display.album,
            thumbnail = display.thumbnail ?: thumbnail,
            // One length for one song, whichever shelf it was opened from.
            durationSec = if (durationSec > 0) durationSec else display.durationSec,
            kind = TrackKind.MUSIC,
            match = null
        )

        fun toJson(): JSONObject = JSONObject().apply {
            put("id", videoId)
            put("title", title)
            put("artist", artist)
            if (album != null) put("album", album)
            if (thumbnail != null) put("thumbnail", thumbnail)
            put("duration", durationSec)
        }

        companion object {
            fun fromJson(o: JSONObject): Entry? {
                val id = o.optString("id")
                if (id.isBlank()) return null
                return Entry(
                    videoId = id,
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    album = o.optString("album").takeIf { it.isNotBlank() },
                    thumbnail = o.optString("thumbnail").takeIf { it.isNotBlank() },
                    durationSec = o.optLong("duration")
                )
            }
        }
    }

    private var prefs: android.content.SharedPreferences? = null
    private val map = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    /** The app's context, once, before any read. */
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

    /**
     * One remembered upload, unless what was remembered is a performance of the song.
     *
     * 2.0.1 could settle a song on a stage when the official audio was missing from the
     * answer; such an entry is dropped here, so the row is looked up again instead of
     * being played from the bad id for ever (v2.0.2).
     */
    fun get(key: String): Entry? = map[key]?.takeIf { entry ->
        // An artist's Topic channel is the label's audio whatever the title says; anything
        // else that reads as a stage or a backing track was a bad answer and is dropped.
        (OfficialAudio.isTopicChannel(entry.artist) ||
            (!OfficialAudio.isStage(entry.title, entry.artist) &&
                !OfficialAudio.isInstrumental(entry.title, entry.artist))) &&
            // A translation is not the recording of the song behind this key: the key of
            // "BAD (Japanese Ver.)" and of "BAD" is the same, so a remembered Japanese
            // upload would make every Korean BAD play in Japanese (v2.8.0).
            !OfficialAudio.isLocalized(entry.title)
    }

    fun entryFor(track: Track): Entry? = SongIdentity.keysOf(track).firstNotNullOfOrNull { get(it) }

    fun isMigrated(): Boolean = prefs?.getBoolean(KEY_MIGRATED, false) ?: false

    fun markMigrated() {
        prefs?.edit()?.putBoolean(KEY_MIGRATED, true)?.apply()
    }

    fun size(): Int = map.size

    fun clearForTest() {
        map.clear()
        prefs = null
    }

    /** Writes one upload under the track's own key (and its alternate names). */
    fun remember(track: Track, entry: Entry? = null) {
        if (track.isLocal || track.id.length != 11) return
        // Another-language versions are never remembered as the song's one recording: the
        // name they share with the original would hand the translation to every row of it.
        // The row itself still plays its own video; it is just not the answer for the song.
        if (OfficialAudio.isLocalized(track.title)) return
        val e = entry ?: Entry(
            videoId = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            thumbnail = track.thumbnail,
            durationSec = track.durationSec
        )
        SongIdentity.keysOf(track).forEach { k -> map[k] = e }
        persist()
    }

    /** A row already rewritten to its official upload, if one is known. */
    fun canonical(track: Track): Track {
        // A video the listener opened in the watch screen is that video, not a song's
        // audio: only music rows are folded to the official recording.
        if (track.isLocal || track.kind != TrackKind.MUSIC) return track
        val hit = entryFor(track) ?: return track
        if (track.id == hit.videoId &&
            (hit.durationSec <= 0 || track.durationSec == hit.durationSec)
        ) {
            return track
        }
        return hit.toTrack(track)
    }

    /**
     * True when this row already is the recording itself rather than a video of it: the
     * artist's own Topic channel, or an upload whose title says it is the audio.
     */
    fun isOfficial(track: Track): Boolean {
        if (track.isLocal || track.id.length != 11) return false
        // The uploader, when the source knew it, is what the gate judges; a saved row that
        // does not carry one is judged by its own title and channel-shaped artist name.
        val channel = track.sourceChannel ?: track.artist
        if (OfficialAudio.isTopicChannel(channel)) return true
        if (OfficialAudio.isStage(track.title, channel)) return false
        if (OfficialAudio.isInstrumental(track.title, channel)) return false
        if (OfficialAudio.isRework(track.title, channel)) return false
        if (OfficialAudio.isNonMusic(track.title)) return false
        val t = track.title.lowercase()
        return t.contains("official audio") || t.contains("audio only") ||
            t.contains("official music") || t.contains("official video") ||
            t.contains("music video") || t.contains("official mv")
    }

    private fun persist() {
        val p = prefs ?: return
        runCatching {
            val root = JSONObject()
            map.forEach { (k, v) -> root.put(k, v.toJson()) }
            p.edit().putString(KEY_MAP, root.toString()).apply()
        }
    }

    /**
     * The best upload among [candidates] for [song], or null when none is really the song.
     *
     * A stage, a cover or an instrumental is never the answer; among the rest the catalogue
     * match's own score decides, which already rewards the `- Topic` channel, the official
     * audio title and a length close to the row's.
     */
    fun pick(song: Track, candidates: List<Track>): Track? {
        val scored = candidates
            .asSequence()
            .filter { it.id.length == 11 && it.kind != TrackKind.SHORT }
            // The recording itself, or nothing: a stage, a cover, an instrumental and a
            // re-upload the app cannot vouch for are never the answer (v2.0.2).
            .filter {
                OfficialAudio.isOfficialMusic(
                    it.title,
                    it.sourceChannel ?: it.artist,
                    song.artist,
                    song.title
                )
            }
            .map { it to ITunes.matchScore(song, it) }
            // The gate above is what decides "is this the recording"; the score only ranks
            // the candidates that passed it. It used to be cut at 40 here, which dropped
            // a real upload whose title is a shorter form of the song's ("무인도" for
            // "웃소의 무인도": about 34) and left the song unplayable anywhere (v2.4.0).
            .filter { it.second >= 26 }
            // The label's audio itself comes before its music video.
            .sortedWith(
                compareByDescending<Pair<Track, Int>> {
                    OfficialAudio.isOfficialAudio(it.first.title, it.first.sourceChannel ?: it.first.artist, song.title)
                }.thenByDescending { it.second }
            )
            .toList()
        val best = scored.firstOrNull()
            // Nothing cleared the bar but the gate vouched for a row: a title in the
            // listener's own words (a Korean upload named differently from the store) is
            // still the song, and silence is the worse answer.
            ?: candidates.asSequence()
                .filter { it.id.length == 11 && it.kind != TrackKind.SHORT }
                .filter {
                    OfficialAudio.isOfficialMusic(
                        it.title,
                        it.sourceChannel ?: it.artist,
                        song.artist,
                        song.title
                    )
                }
                .map { it to ITunes.matchScore(song, it) }
                .filter { it.second >= 14 }
                .maxByOrNull { it.second }
            ?: return null
        val chosen = best.first
        return Track(
            id = chosen.id,
            title = song.title,
            artist = song.artist,
            album = song.album ?: chosen.album,
            thumbnail = song.thumbnail ?: chosen.thumbnail,
            durationSec = if (song.durationSec > 0) song.durationSec else chosen.durationSec,
            kind = TrackKind.MUSIC,
            match = null,
            alias = null
        )
    }

    /** The phrases asked of YouTube for a row, most specific first. */
    fun phrases(song: Track): List<String> {
        val out = LinkedHashSet<String>()
        val title = song.title.trim()
        val artist = song.artist.trim()
        if (title.isNotEmpty()) out.add("$title $artist official audio".trim())
        song.alias?.takeIf { it.isNotBlank() }?.let { out.add("$it official audio".trim()) }
        if (title.isNotEmpty()) out.add("$title $artist".trim())
        return out.filter { it.isNotBlank() }.take(3)
    }

    /**
     * Finds and remembers the official recording of [song]. [find] answers one phrase with
     * candidates, so the whole lookup can be driven by a test or another source.
     */
    suspend fun resolve(
        song: Track,
        find: suspend (String) -> List<Track>
    ): Track? {
        if (song.isLocal) return song
        entryFor(song)?.let { return it.toTrack(song) }
        if (isOfficial(song)) {
            remember(song)
            return canonical(song)
        }
        val found = runCatching {
            var best: Track? = null
            val pool = ArrayList<Track>()
            for (phrase in phrases(song)) {
                pool += runCatching { find(phrase) }.getOrDefault(emptyList())
                best = pick(song, pool)
                if (best != null && ITunes.matchScore(song, best) >= 52) break
            }
            best
        }.getOrNull() ?: return null
        val selected = canonical(found)
        remember(found, Entry(
            videoId = selected.id,
            title = selected.title,
            artist = selected.artist,
            album = selected.album,
            thumbnail = selected.thumbnail,
            durationSec = selected.durationSec
        ))
        return selected
    }
}
