package dev.lelonio.square.velo.data

import dev.lelonio.square.velo.net.ArtistNames

/**
 * The songs of one artist, put together from everything the app already knows.
 *
 * An artist page used to be the catalogue's answer alone, so a slow or empty answer left the
 * page with a name, a picture and no songs. The page now starts from what this device has -
 * likes, the recent list, the playlists - and adds the catalogue and YouTube to it. That
 * order matters: a song the listener already listens to is drawn at once, before any network
 * answer arrives, and a page opened for an artist in the library is never empty.
 *
 * Pure, so the merge can be tested without a phone: no store, no network, only lists.
 */
object ArtistCatalog {

    /**
     * The artist's newest work, newest first.
     *
     * Only a row the catalogue dated can be the newest one: a library row carries no
     * release date, so it never takes the first slot of this shelf - it is still in the
     * discography below, where it belongs (v2.1.0).
     */
    fun latest(rows: List<Track>, limit: Int = 6): List<Track> =
        rows.filter { it.releasedAt > 0L && it.title.isNotBlank() }
            .sortedByDescending { it.releasedAt }
            .distinctBy { ArtistNames.songKey(it.title, it.artist) }
            .take(limit)

    /**
     * The recordings themselves, and nothing that is a video of one.
     *
     * The artist page is a discography: a stage cut, a fancam, a cover, a reaction or any
     * other upload the app cannot vouch for is not one of the artist's songs, so it does
     * not sit in the list as if it were. A catalogue row (`itunes:`) is a released song by
     * definition, a local file is the listener's own, and a YouTube row has to pass the
     * official-recording gate.
     */
    fun officialOnly(rows: List<Track>): List<Track> = rows.filter { row ->
        when {
            row.title.isBlank() -> false
            row.kind != TrackKind.MUSIC -> false
            row.isLocal -> true
            row.id.startsWith("itunes:") -> true
            else -> dev.lelonio.square.velo.net.OfficialAudio.isOfficialRecording(row, row.title)
        }
    }

    /** An artist the page suggests beside this one: who, their face, and why they are here. */
    data class ArtistRef(val name: String, val image: String?, val reason: String)

    private val notAnArtist = setOf(
        "various artists", "youtube music", "youtube", "topic", "vevo", "unknown", "기타"
    )

    /**
     * The artists that belong beside this one, from the artist's own neighbourhood only.
     *
     * v2.15.12: the listener's report was that `릴타치`'s "비슷한 아티스트" shelf showed
     * 아야츠노 유니·아일릿·이오몽 - the listener's OWN listening history, labelled "함께 듣는
     * 아티스트". That fallback is gone. What remains is what is actually related to this
     * artist:
     *
     *  1. the related artists the services name ([related]: YouTube Music's own neighbours
     *     and Deezer `/artist/{id}/related`);
     *  2. the featured / collaborating artists on this artist's own songs ([collaborators]:
     *     `feat.`, `ft.`, `&`, `,` in the title or the artist credit);
     *  3. the other artists whose official recordings came back in this artist's own
     *     search ([others]).
     *
     * Nothing is invented and the listener's library is never read: an empty answer means
     * the page draws no such shelf at all. Pure, so the ranking is testable.
     */
    fun similarArtists(
        artist: String,
        library: LibraryState,
        others: List<Track> = emptyList(),
        subscribed: Set<String> = emptySet(),
        related: List<ArtistRef> = emptyList(),
        limit: Int = 8
    ): List<ArtistRef> {
        val mine = artist.trim()
        if (mine.isBlank()) return emptyList()
        val lead = ArrayList<ArtistRef>()
        val taken = HashSet<String>()
        fun acceptable(clean: String): Boolean {
            if (clean.isBlank()) return false
            if (names(clean) == names(mine)) return false
            if (clean.lowercase() in notAnArtist) return false
            if (dev.lelonio.square.velo.net.OfficialAudio.isStageChannel(clean)) return false
            if (clean.lowercase().endsWith(" - topic")) return false
            return names(clean) !in subscribed.mapTo(HashSet()) { names(it) }
        }
        related.forEach { ref ->
            val clean = ref.name.trim()
            if (!acceptable(clean)) return@forEach
            if (taken.add(names(clean))) {
                lead.add(ref.copy(reason = "비슷한 아티스트"))
            }
        }
        val score = LinkedHashMap<String, Int>()
        val image = HashMap<String, String?>()
        fun add(name: String, weight: Int, cover: String?) {
            val clean = name.trim()
            if (!acceptable(clean)) return
            score[clean] = (score[clean] ?: 0) + weight
            if (cover != null && !image.containsKey(clean)) image[clean] = cover
        }
        // 2. Featured and collaborating artists on this artist's own songs.
        others.forEach { row ->
            collaborators(row, mine).forEach { name -> add(name, 3, row.thumbnail) }
        }
        // 3. The other artists of the released songs the artist's own search came back with.
        //    A video row's "artist" is its uploader (a channel the listener may even be
        //    subscribed to), never a similar artist; only a released song counts.
        others.forEach { row ->
            if (row.kind != TrackKind.MUSIC) return@forEach
            if (dev.lelonio.square.velo.data.SearchFill.isUploaderCredit(row)) return@forEach
            if (!ArtistNames.matches(mine, row.artist)) add(row.artist, 2, row.thumbnail)
        }
        val rest = score.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .filter { names(it.key) !in taken }
            .map { entry ->
                ArtistRef(
                    name = entry.key,
                    image = image[entry.key] ?: dev.lelonio.square.velo.data.ArtistPhotos.get(entry.key),
                    reason = "함께 작업한 아티스트"
                )
            }
        return (lead + rest).take(limit)
    }

    private val featureInTitle = Regex(
        """[(（\[]\s*(?:feat\.?|ft\.?|with)\s+([^)）\]]+)[)）\]]""",
        RegexOption.IGNORE_CASE
    )
    private val creditSplit = Regex(
        """\s*(?:&|,|/|\+|·|\bfeat\.?|\bft\.?|\bwith\b)\s*""",
        RegexOption.IGNORE_CASE
    )

    /**
     * The other acts named on [row]: a guest in the title (`(Feat. X)`) or a second credit
     * in the artist line (`릴타치 & 호치키스` -> `호치키스`). The page's own artist is never one.
     */
    fun collaborators(row: Track, artist: String): List<String> {
        val out = LinkedHashSet<String>()
        val mine = names(artist)
        fun offer(raw: String) {
            val clean = raw.trim().removeSurrounding("\"")
            if (clean.length < 2) return
            if (names(clean) == mine) return
            if (names(clean).isNotEmpty() && mine.isNotEmpty() && names(clean).contains(mine)) return
            out.add(clean)
        }
        if (row.artist.isNotBlank()) {
            val parts = row.artist.split(creditSplit).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size > 1) parts.forEach { offer(it) }
        }
        featureInTitle.findAll(row.title).forEach { m ->
            m.groupValues[1].split(creditSplit).forEach { offer(it) }
        }
        // A search answer from another artist that simply names them (not a collab credit)
        // is handled by the official-recording pass in [similarArtists].
        return out.toList()
    }

    private fun names(text: String): String =
        ArtistNames.normalize(text).lowercase().replace(" ", "")

    /** The rows this device holds for an artist, newest and liked first. */
    fun fromLibrary(state: LibraryState, artist: String, alsoKnownAs: List<String> = emptyList()): List<Track> {
        if (artist.isBlank()) return emptyList()
        val names = listOf(artist) + alsoKnownAs
        val seen = LinkedHashSet<String>()
        val out = ArrayList<Track>()
        fun add(rows: List<Track>) {
            rows.forEach { row ->
                // A row saved from a music show is a performance of the artist's song, not
                // the song: the discography does not list it (v2.0.2).
                if (dev.lelonio.square.velo.net.OfficialAudio.isBroadcastUpload(row)) return@forEach
                if (row.artist.isNotBlank() && names.any { ArtistNames.matches(it, row.artist) }) {
                    val key = ArtistNames.songKey(row.title, row.artist)
                    if (seen.add(key) && row.title.isNotBlank()) out.add(row)
                }
            }
        }
        add(state.favorites)
        add(state.recent)
        state.playlists.forEach { add(it.tracks) }
        add(state.downloads.mapNotNull { it.track })
        return out
    }

    /**
     * The page's song list: the device's own rows, then the catalogue, then YouTube.
     *
     * One row per recording: two stores, a single and its album, or the same song in the
     * library and in the search answer all collapse to the first row that named it. A row
     * is only kept when its artist really is this artist or one of the spellings of the
     * name, except for the device's own rows, which were already filtered when read.
     */
    fun merge(
        library: List<Track>,
        catalogue: List<Track>,
        youtube: List<Track> = emptyList(),
        artist: String,
        limit: Int = 40,
        /** Other spellings of the artist the catalogue answered for (Apple's `ILLIT`). */
        alsoKnownAs: List<String> = emptyList(),
        /**
         * Only the recording itself from YouTube, never a video of it.
         *
         * 1.7.x merged the video search into the song list to fill a page the store had
         * left thin, and a general YouTube search for a name answers with stages, fancams,
         * covers and reaction clips. They all carry the artist's name, so they sat among the
         * songs as if they were songs. The artist page is a discography now: the catalogue's
         * rows and the label's own art tracks (the `- Topic` channel), and the videos stay
         * in their own shelf further down the page, where they are asked for as videos.
         */
        officialYouTubeOnly: Boolean = true
    ): List<Track> {
        val out = ArrayList<Track>(limit + 8)
        val seen = HashSet<String>()
        fun put(row: Track) {
            if (out.size >= limit) return
            if (row.title.isBlank()) return
            val key = ArtistNames.songKey(row.title, row.artist)
            if (seen.add(key)) out.add(row)
        }
        library.forEach { put(it) }
        val names = listOf(artist) + alsoKnownAs
        catalogue.forEach { row ->
            if (artist.isBlank() || row.artist.isBlank() || names.any { ArtistNames.matches(it, row.artist) }) put(row)
        }
        youtube.forEach { row ->
            // A video search for the name holds the artist's own uploads; it also holds
            // covers and reaction clips, which are not this artist's songs. Only the
            // label's own art tracks ("… - Topic") belong in a song list.
            if (officialYouTubeOnly && !dev.lelonio.square.velo.net.OfficialAudio.isOfficialArtTrack(row)) return@forEach
            if (row.artist.isBlank() || artist.isBlank() || names.any { ArtistNames.matches(it, row.artist) }) put(row)
        }
        return out
    }
}
