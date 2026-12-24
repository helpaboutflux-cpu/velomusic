package com.velomusic.app.data

import com.velomusic.app.net.ArtistNames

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
            else -> com.velomusic.app.net.OfficialAudio.isOfficialRecording(row, row.title)
        }
    }

    /** An artist the page suggests beside this one: who, their face, and why they are here. */
    data class ArtistRef(val name: String, val image: String?, val reason: String)

    private val notAnArtist = setOf(
        "various artists", "youtube music", "youtube", "topic", "vevo", "unknown", "기타"
    )

    /**
     * The artists that belong beside this one, from the catalogue and this artist's own songs.
     *
     * v1.1.10: the listener's report was "이 추천 아티스트는 도대체 왜 못바꾸는거야" - the
     * shelf was filled with the listener's own favourites and recent listens (아야츠노 유니,
     * 아일릿, 이오몽 on 릴타치's page). Personal listening history is not evidence that two
     * artists are alike, so it is no longer a source here. What is left is real relation,
     * strongest first:
     *
     *  1. [related] - the catalogue's own neighbours (Deezer `/artist/{id}/related`, and
     *     YouTube Music's related artists);
     *  2. the featured / collaborating artists written in this artist's own songs and
     *     videos ([collaborators]: "눈 (feat. 기리보이)", "릴타치 & 호치키스");
     *  3. the other artists the artist's own video search answered with an official recording.
     *
     * Nothing is invented: with no evidence the list is empty and the page draws no shelf
     * ([ArtistScreen] hides it when `similar.isNotEmpty()` is false). Pure, so the rule is
     * testable.
     */
    fun similarArtists(
        artist: String,
        /** Kept for callers; v1.1.10 no longer reads the listener's library for suggestions. */
        library: LibraryState = LibraryState(),
        others: List<Track> = emptyList(),
        /** The channels this account subscribes to are not "similar artists" (v2.9.0). */
        subscribed: Set<String> = emptySet(),
        /** External related artists (Deezer /artist/{id}/related, YouTube Music related). */
        related: List<ArtistRef> = emptyList(),
        limit: Int = 8
    ): List<ArtistRef> {
        val mine = artist.trim()
        if (mine.isBlank()) return emptyList()
        val lead = ArrayList<ArtistRef>()
        val taken = HashSet<String>()
        fun acceptable(name: String): Boolean {
            val clean = name.trim()
            if (clean.length < 2) return false
            if (names(clean) == names(mine)) return false
            if (clean.lowercase() in notAnArtist) return false
            if (com.velomusic.app.net.OfficialAudio.isStageChannel(clean)) return false
            if (clean.lowercase().endsWith(" - topic")) return false
            return true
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
        val followed = subscribed.mapTo(HashSet()) { names(it) }
        fun add(name: String, weight: Int, cover: String?) {
            val clean = name.trim()
            if (!acceptable(clean)) return
            if (names(clean) in followed) return
            score[clean] = (score[clean] ?: 0) + weight
            if (cover != null && !image.containsKey(clean)) image[clean] = cover
        }
        // 1. Featured / collaborating artists named in this artist's own songs and videos.
        collaborators(mine, others).forEach { (name, cover) -> add(name, 4, cover) }
        // 2. Whoever else the artist's own search answered with an official recording.
        //    A YouTube search also answers with broadcasters, variety channels and fan
        //    uploads; only a catalogue row or an official recording is an artist here (v2.7.0).
        others.forEach { row ->
            if (row.kind != TrackKind.MUSIC &&
                !com.velomusic.app.net.OfficialAudio.isOfficialRecording(row, mine)
            ) return@forEach
            creditSplit.split(row.artist).forEach { part ->
                if (!ArtistNames.matches(mine, part)) add(part, 2, row.thumbnail)
            }
        }
        val rest = score.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .filter { names(it.key) !in taken }
            .map { entry ->
                ArtistRef(
                    name = entry.key,
                    image = image[entry.key] ?: com.velomusic.app.data.ArtistPhotos.get(entry.key),
                    reason = "비슷한 아티스트"
                )
            }
        return (lead + rest).take(limit)
    }

    /** One collaborator named in a song credit or title: their name and a cover when the row had one. */
    data class Collaborator(val name: String, val cover: String?)

    private val featBracket = Regex("""[(\[（【]\s*(?:feat\.?|ft\.?|with|prod\.?\s*by)\s+([^)\]）】]+)[)\]）】]""", RegexOption.IGNORE_CASE)
    private val featPlain = Regex("""\b(?:feat\.?|ft\.?)\s+([^()\[\]|]+)""", RegexOption.IGNORE_CASE)
    private val creditSplit = Regex("""\s*(?:,|&|/|;|\+)\s*|\s+(?:feat\.?|ft\.?|with|x)\s+""", RegexOption.IGNORE_CASE)

    /**
     * The featured / collaborating artists of this artist's own rows (v1.1.10).
     *
     * "눈 (feat. 기리보이)" names 기리보이; "릴타치 & 호치키스" credits 호치키스; a row whose
     * artist is someone else is that collaborator. The artist themself, a blank name, a
     * broadcaster or a topic channel is never a collaborator.
     */
    fun collaborators(artist: String, rows: List<Track>): List<Collaborator> {
        val mine = artist.trim()
        if (mine.isBlank()) return emptyList()
        val out = LinkedHashMap<String, Collaborator>()
        fun add(raw: String, cover: String?) {
            val clean = raw.trim().trim('-', '·', '|').trim()
            if (clean.length < 2) return
            if (names(clean) == names(mine)) return
            if (clean.lowercase() in notAnArtist) return
            if (com.velomusic.app.net.OfficialAudio.isStageChannel(clean)) return
            if (clean.lowercase().endsWith(" - topic")) return
            val key = names(clean)
            if (key.isNotEmpty() && out.keys.none { names(it) == key }) out[clean] = Collaborator(clean, cover)
        }
        for (row in rows) {
            val cover = row.thumbnail
            // A credit with more than one name: "릴타치 & 호치키스", "A, B".
            creditSplit.split(row.artist).forEach { part -> add(part, cover) }
            // Featured artists in the title: "(feat. 기리보이)", "ft. ASH ISLAND".
            featBracket.findAll(row.title).forEach { m ->
                creditSplit.split(m.groupValues[1]).forEach { part -> add(part, cover) }
            }
            featPlain.findAll(row.title).forEach { m ->
                creditSplit.split(m.groupValues[1].takeWhile { it != ')' && it != ']' }).forEach { part -> add(part, cover) }
            }
        }
        return out.values.toList()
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
                if (com.velomusic.app.net.OfficialAudio.isBroadcastUpload(row)) return@forEach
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
            if (officialYouTubeOnly && !com.velomusic.app.net.OfficialAudio.isOfficialArtTrack(row)) return@forEach
            if (row.artist.isBlank() || artist.isBlank() || names.any { ArtistNames.matches(it, row.artist) }) put(row)
        }
        return out
    }
}
