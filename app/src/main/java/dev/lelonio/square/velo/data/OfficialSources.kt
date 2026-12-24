package dev.lelonio.square.velo.data

import android.content.Context
import android.content.SharedPreferences
import dev.lelonio.square.velo.net.ITunes
import dev.lelonio.square.velo.net.OfficialAudio
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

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

    private const val PREFS = "velo_song_identity"
    private const val KEY_TITLES = "titles_v1"

    @Volatile private var prefs: SharedPreferences? = null

    /**
     * Two spellings of one song's title, folded onto one.
     *
     * The same recording is listed as "How to be mine" by the store's English catalogue and
     * as "내꺼 하는 법" by its Korean one. The app retitles the row it plays, but a row saved
     * before that, a recommendation that came back in the other language, and a queue built
     * from both shelves each kept their own spelling - so one song stood twice in the home,
     * twice in the queue, and the lyrics of one did not belong to the other (v2.10.0). The
     * store teaches the pair whenever it answers both names for one id; from then on the two
     * spellings are one key. Held here, in memory and in a small JSON map, so every shelf of
     * the app agrees, and kept across launches.
     */
    private val titleAliases = ConcurrentHashMap<String, String>()

    /** The app's context, once, before any read of the learned titles. */
    fun attach(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            runCatching {
                val raw = p.getString(KEY_TITLES, null) ?: return@runCatching
                val root = JSONObject(raw)
                root.keys().forEach { k ->
                    root.optString(k).takeIf { it.isNotBlank() }?.let { v -> titleAliases[k] = v }
                }
            }
            prefs = p
        }
    }

    /**
     * Remembers that [a] and [b] are the same song's title.
     *
     * The Hangul spelling becomes the one key, because the app shows Korean titles when it
     * can; when both or neither are Hangul, the first is kept. Nothing is learned from a
     * title with a remark in it ("(Japanese Ver.)"): that is a different release, not the
     * same name in another language.
     */
    fun learnTitles(a: String, b: String, artistA: String = "", artistB: String = "") {
        // The two shelves' names for the singer are learned beside the titles, so the artist
        // key of a song does not depend on the script it was spelled in (v2.10.0).
        if (artistA.isNotBlank() && artistB.isNotBlank()) ITunes.learnArtistPair(artistA, artistB)
        val ka = rawTitleKey(a)
        val kb = rawTitleKey(b)
        if (ka.isEmpty() || kb.isEmpty() || ka == kb) return
        if (OfficialAudio.isLocalized(a) || OfficialAudio.isLocalized(b)) return
        val hangulA = hasHangul(a)
        val hangulB = hasHangul(b)
        // A pair that is Hangul on one side and Latin on the other is the two catalogues'
        // spellings of one song. Two Latin names ("Remember Me" / "Remember Me (feat. X)")
        // are already one key, and two Hangul names are two Korean songs.
        if (hangulA == hangulB) return
        val canonical = if (hangulB && !hangulA) kb else ka
        titleAliases[ka] = canonical
        titleAliases[kb] = canonical
        persist()
    }

    private fun hasHangul(text: String): Boolean =
        text.any { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u318E' }

    private fun persist() {
        val p = prefs ?: return
        runCatching {
            val root = JSONObject()
            titleAliases.forEach { (k, v) -> root.put(k, v) }
            p.edit().putString(KEY_TITLES, root.toString()).apply()
        }
    }

    /** How many spellings were folded, for the diagnostics and the tests. */
    fun learnedCount(): Int = titleAliases.size

    fun clearLearnedForTest() {
        titleAliases.clear()
        prefs = null
    }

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
        var key = rawTitleKey(title)
        // The other catalogues' spelling of this title, when the store taught it: the same
        // song must not be two rows because one shelf named it in English (v2.10.0).
        var hops = 0
        while (hops++ < 4) {
            val next = titleAliases[key] ?: break
            if (next == key) break
            key = next
        }
        return key
    }

    /** The key of this title alone, before any learned spelling is applied. */
    fun rawTitleKey(title: String): String {
        var t = remarks.replace(title, " ")
        t = feature.replace(t, " ")
        t = releaseTail.replace(t, " ")
        t = noise.replace(t, " ")
        t = t.lowercase()
            // v2.15.10: "?" and the other sentence punctuation are dropped too. "What Is Love?"
            // and "What Is Love" were two different songs to every key here (the store titles
            // it with the question mark, the catalogue without it), so the remembered
            // official recording of one never matched the row of the other.
            .replace(Regex("[\\[\\](){}'\"`,.!~·\\-–—:/+?&×‘’“”…]"), " ")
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
        // The channel decoration comes off before the name is looked up: the store taught
        // "Ayatsuno Yuni", and a Topic channel spells it "Ayatsuno Yuni - Topic" (v2.10.0).
        base = base.replace(Regex("\\s+-\\s*topic$", RegexOption.IGNORE_CASE), " ")
        base = base.replace(Regex("\\s+(official|music|vevo)$", RegexOption.IGNORE_CASE), " ")
        // The key is the Korean spelling when there is one, whichever script this row came
        // in: a Korean name is already the key, and a Latin one is looked up in what the
        // store taught. Without that step the two shelves' rows for one artist were two
        // keys, and one song stood twice (v2.10.0).
        val hangul = base.any { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u318E' }
        var a = if (hangul) base else ITunes.koreanArtist(base)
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

    /**
     * One row per song, first one kept.
     *
     * Every shelf that built a list from more than one answer - a home merged from two
     * caches, a search that asked a store and YouTube, a queue that was refilled - could
     * hold the same song twice when the two answers spelled its title in different
     * languages. They all pass their rows through here (v2.10.0).
     */
    fun distinct(rows: List<Track>): List<Track> {
        if (rows.size < 2) return rows
        val seen = HashSet<String>(rows.size)
        val out = ArrayList<Track>(rows.size)
        rows.forEach { row ->
            val key = key(row)
            if (seen.add(key)) out.add(row)
        }
        return out
    }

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
    // v5: 2.10.0, because a remembered upload may belong to another artist with the same
    // title, and every row is looked up again so the wrong one is never played.
    // v6: 2.14.4, because a performance could be remembered as the recording - the search
    // gate now prefers what can be vouched for over an artist-channel upload, and the map is
    // emptied once so every saved song is settled again with that rule.
    // v8: 2.15.5, because a remembered answer stored the song's own artist rather than the
    // upload's own credit - so a wrong upload saved before the artist check was fixed (the
    // 빌런의 앨범 Home Sweet Home one) passed every check and kept playing. Entries now carry
    // the candidate's own credit and the old ones (which have none) are ignored outright.
    // v9: 2.15.7, because the artist gate was off for every channel upload (a channel that
    // is not a Topic channel answered "" as its artist) and the words "Official Audio" gave
    // tier 0 to another artist's video. The remembered answers are dropped once so every song
    // is settled again with the gate on.
    private const val KEY_MIGRATED = "migrated_v9"

    /** Set once the v9 map has been emptied, so a long pass can continue over launches. */
    private const val KEY_FORGOTTEN = "forgotten_v9"

    /**
     * One official upload: only the fields a playable row needs.
     *
     * [artist] is the upload's own credit (or channel), not the song's display artist
     * (v2.15.5): a wrong answer saved under the song's artist could not be recognised as
     * someone else's recording. [credited] marks an entry written with that rule; entries
     * saved by older builds have none and are dropped on read.
     */
    data class Entry(
        val videoId: String,
        val title: String,
        val artist: String,
        val album: String?,
        val thumbnail: String?,
        val durationSec: Long,
        val credited: Boolean = true
    ) {
        fun toTrack(display: Track): Track = display.copy(
            id = videoId,
            album = album ?: display.album,
            thumbnail = display.thumbnail ?: thumbnail,
            // One length for one song, whichever shelf it was opened from.
            durationSec = if (durationSec > 0) durationSec else display.durationSec,
            kind = TrackKind.MUSIC,
            match = null,
            uploadTitle = title.takeIf { it.isNotBlank() } ?: display.uploadTitle,
            // v2.15.7: the upload's own credit stays on the row, so a later remember() of
            // this row keeps judging it by the uploader and not by the song's artist.
            uploadArtist = artist.takeIf { it.isNotBlank() } ?: display.uploadArtist
        )

        fun toJson(): JSONObject = JSONObject().apply {
            put("id", videoId)
            put("title", title)
            put("artist", artist)
            if (album != null) put("album", album)
            if (thumbnail != null) put("thumbnail", thumbnail)
            put("duration", durationSec)
            put("credited", credited)
        }

        companion object {
            fun fromJson(o: JSONObject): Entry? {
                val id = o.optString("id")
                if (id.isBlank()) return null
                // An answer saved before v2.15.5 kept the song's own artist as the upload's
                // credit, so it cannot be trusted to be this song's recording any more.
                if (!o.optBoolean("credited", false)) return null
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
        // The entry now keeps the upload's own title (v2.14.4), so a remembered performance
        // - a live clip titled with the song's name and the show's - is recognised here and
        // looked up again instead of being played for ever. A channel that only ever posts
        // stages is a performance too, whatever the title says.
        (OfficialAudio.isTopicChannel(entry.artist) ||
            // v2.15.12: a version-titled song (Remix/Live/…) lives on re-uploads; keep the
            // remembered upload of that version even though its title carries the word.
            OfficialAudio.isVersionTitled(entry.title) ||
            (!OfficialAudio.isStage(entry.title, entry.artist) &&
                !OfficialAudio.isStageChannel(entry.artist) &&
                !OfficialAudio.isInstrumental(entry.title, entry.artist))) &&
            // A translation is not the recording of the song behind this key: the key of
            // "BAD (Japanese Ver.)" and of "BAD" is the same, so a remembered Japanese
            // upload would make every Korean BAD play in Japanese (v2.8.0).
            !OfficialAudio.isLocalized(entry.title)
    }

    /**
     * The remembered recording for this row, if it is really this row's song.
     *
     * A map written by an older build may hold another artist's upload for the same title -
     * "Monster" by eldon keyed to a pop hit's video, which is what played a different song
     * whenever that row was tapped. An entry whose artist is clearly someone else is not an
     * answer and is looked up again instead (v2.10.0).
     */
    fun entryFor(track: Track): Entry? = SongIdentity.keysOf(track).firstNotNullOfOrNull { k ->
        get(k)?.takeIf { e ->
            (
                !OfficialAudio.contradicts(track.artist, e.artist, track.durationSec, e.durationSec) ||
                    // v2.15.11: a remembered lyric/audio video names the lyrics channel as its
                    // uploader; the artist is witnessed by its title instead.
                    (OfficialAudio.isLyricAudioVideo(e.title, e.artist, e.durationSec, track.title) &&
                        OfficialAudio.lyricWithinSong(e.durationSec, track.durationSec) &&
                        OfficialAudio.titleNamesArtist(track.artist, e.title))
                ) &&
                // A music video is never a song's remembered recording (v2.15.11): an M/V
                // saved by an older build is looked up again for the audio or lyrics video.
                !OfficialAudio.isMusicVideo(e.title) &&
                // A title that spells the song's name twice - "하루하루 Haru Haru" - is the
                // catalogue's shape for the other language's release, so it is not the
                // recording of the Korean row that asks for it (v2.14.7). Nothing else had
                // to be true of it: no tag, no kana, and a Korean album name.
                !OfficialAudio.isBilingualTitle(e.title, track.title)
        }
    }

    fun isMigrated(): Boolean = prefs?.getBoolean(KEY_MIGRATED, false) ?: false

    fun markMigrated() {
        prefs?.edit()?.putBoolean(KEY_MIGRATED, true)?.apply()
    }

    /** True once the answers of the old rule were dropped (the map is emptied once). */
    fun isForgotten(): Boolean = prefs?.getBoolean(KEY_FORGOTTEN, false) ?: false

    fun markForgotten() {
        prefs?.edit()?.putBoolean(KEY_FORGOTTEN, true)?.apply()
    }

    fun size(): Int = map.size

    fun clearForTest() {
        map.clear()
        prefs = null
    }

    /**
     * Empties the remembered uploads, once, when the rule that chose them changed.
     *
     * The next lookup of a song asks the catalogue again with the new gate, and the library's
     * own pass rewrites the rows it reaches (v2.14.4). Nothing is lost by forgetting: an
     * answer is one search away, and a saved performance is a wrong answer kept for ever.
     */
    fun forgetAll() {
        map.clear()
        persist()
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
            title = track.uploadTitle ?: track.title,
            // The upload's own credit when the row carries one (v2.15.5).
            artist = track.uploadArtist ?: track.artist,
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
        // v1.1.4: the YouTube Music catalogue's own video type settles it first — an Art
        // Track (ATV / MUSIC_AUDIO) is the released recording and needs no further search,
        // while an official music video (OMV) is not the audio and resolves to the ATV.
        if (OfficialAudio.isArtTrackRow(track)) return true
        if (OfficialAudio.isMusicVideoType(track.videoType)) return false
        // The uploader, when the source knew it, is what the gate judges; a saved row that
        // does not carry one is judged by its own title and channel-shaped artist name.
        val channel = track.sourceChannel ?: track.artist
        if (OfficialAudio.isTopicChannel(channel)) return true
        // The upload's own words when the row was renamed to the song's (v2.14.4).
        // v2.15.12: these compare against the row's own title: "Luo Lei (Douyin Remix)" is
        // the song's name, not a remix of something else.
        val shown = track.uploadTitle ?: track.title
        if (OfficialAudio.isStage(shown, channel, track.title)) return false
        if (OfficialAudio.isInstrumental(shown, channel, track.title)) return false
        if (OfficialAudio.isRework(shown, channel, track.title)) return false
        if (OfficialAudio.isNonMusic(shown, track.title)) return false
        // A music video is not the official audio (v2.15.5): only the label's audio counts.
        if (OfficialAudio.isMusicVideo(shown)) return false
        // v2.15.11: a studio-length lyric/audio video is an accepted recording too, so a tap
        // on one starts at once instead of looking it up again.
        if (OfficialAudio.isLyricAudioVideo(shown, channel, track.durationSec, track.title)) return true
        val t = track.title.lowercase()
        return t.contains("official audio") || t.contains("audio only") ||
            t.contains("official music") || t.contains("topic")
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
        // A row with no uploader that carries the song's own artist is a catalogue row, not an
        // upload of it: see the same rule in [ITunes.pick] (v2.14.4).
        fun channelOf(row: Track): String = ITunes.uploaderOf(row)
        val scored = candidates
            .asSequence()
            .filter { it.id.length == 11 && it.kind != TrackKind.SHORT }
            // This song's artist, not somebody else's recording of the same title.
            // v2.15.11: a lyric/audio video's channel is the lyrics channel, so its artist
            // is witnessed by its title instead.
            .filterNot { OfficialAudio.contradictedBy(song, it) && !OfficialAudio.lyricVideoForSong(song, it) }
            // The recording itself, or nothing: a stage, a cover, an instrumental and a
            // re-upload the app cannot vouch for are never the answer (v2.0.2). v2.15.11: a
            // studio-length lyric/audio video naming the artist is the accepted second rank.
            .filter {
                (OfficialAudio.isOfficialMusic(
                    it.title,
                    channelOf(it),
                    song.artist,
                    song.title
                ) || OfficialAudio.lyricVideoForSong(song, it))
                    // v2.15.12: for a version-titled song ("Luo Lei (Douyin Remix)") its
                    // re-upload of that same version is allowed too.
                    || OfficialAudio.allowsVersionUpload(song, it)
            }
            // The original recording, not its Japanese or English release. The same filter
            // [ITunes.pick] applies: this path asks YouTube Music directly, and a catalogue
            // row of another language passes every other gate (v2.14.7).
            .filter {
                !OfficialAudio.isForeignVersion(it.title, it.album.orEmpty(), song.title) ||
                    OfficialAudio.isLocalized(song.title)
            }
            .map { it to ITunes.matchScore(song, it) }
            // The gate above is what decides "is this the recording"; the score only ranks
            // the candidates that passed it. It used to be cut at 40 here, which dropped
            // a real upload whose title is a shorter form of the song's ("무인도" for
            // "웃소의 무인도": about 34) and left the song unplayable anywhere (v2.4.0).
            .filter { it.second >= 26 }
            // What can be vouched for as the recording comes first (v2.14.4): the
            // catalogue's row, a Topic channel, the label's audio - and only then the
            // label's or the artist's own video of it. An artist-channel upload named after
            // the song passes every gate, and it used to win on score.
            // v2.15.11: released audio (0) > studio-length lyric/audio video (1) > another
            // official upload (2) > the rest (3); an M/V is never above them.
            .sortedWith(
                compareBy<Pair<Track, Int>> { (row, _) ->
                    OfficialAudio.searchPriority(row, song.title)
                }
                    .thenBy { (row, _) ->
                        OfficialAudio.sourceTierOf(row, channelOf(row), song.artist)
                    }
                    // v1.1.4: an Art Track (MUSIC_VIDEO_TYPE_ATV / MUSIC_AUDIO) leads its tier.
                    .thenByDescending { (row, _) -> OfficialAudio.isArtTrackRow(row) }
                    .thenByDescending {
                        // v2.15.7: only an uploader that may claim the recording earns the audio tie-break.
                        OfficialAudio.ownedAudio(it.first.title, channelOf(it.first), song.artist)
                    }
                    // A music video (by its own OMV type or its title) never outranks the
                    // audio at the same tier (v2.15.5, video type added v1.1.4).
                    .thenBy { (row, _) -> if (OfficialAudio.isMusicVideoRow(row, song.title)) 1 else 0 }
                    .thenByDescending { it.second }
            )
            .toList()
        val best = scored.firstOrNull()
            // Nothing cleared the bar but the gate vouched for a row: a title in the
            // listener's own words (a Korean upload named differently from the store) is
            // still the song, and silence is the worse answer.
            ?: candidates.asSequence()
                .filter { it.id.length == 11 && it.kind != TrackKind.SHORT }
                .filterNot { OfficialAudio.contradictedBy(song, it) }
                .filter {
                    !OfficialAudio.isForeignVersion(it.title, it.album.orEmpty(), song.title) ||
                        OfficialAudio.isLocalized(song.title)
                }
                .filter {
                    (OfficialAudio.isOfficialMusic(
                        it.title,
                        channelOf(it),
                        song.artist,
                        song.title
                    ) || OfficialAudio.lyricVideoForSong(song, it))
                        || OfficialAudio.allowsVersionUpload(song, it)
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
            alias = null,
            uploadTitle = chosen.title.takeIf { it.isNotBlank() },
            uploadArtist = chosen.artist.takeIf { it.isNotBlank() }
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
            title = found.uploadTitle ?: found.title,
            artist = found.uploadArtist ?: selected.artist,
            album = selected.album,
            thumbnail = selected.thumbnail,
            durationSec = selected.durationSec
        ))
        return selected
    }
}
