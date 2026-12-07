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
