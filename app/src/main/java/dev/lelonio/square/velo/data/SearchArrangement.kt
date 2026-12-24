package dev.lelonio.square.velo.data

/**
 * How a finished music search is laid out on its results page.
 *
 * A search answers with songs, an artist row, other people's playlists and the corrections
 * of the words typed. Until v2.8.0 the artist row came from iTunes alone: when that one
 * request timed out (it is given six seconds, and it is the first thing the search waits
 * for), the row simply was not on the results page - the artist was still in the songs, and
 * the only place a name could be tapped was the typing page above the results. The row is
 * now filled from the songs themselves as well, so an artist is always there when the
 * results name one.
 *
 * Everything here is pure, so the rule is checked without a screen
 * ([dev.lelonio.square.velo.V280Test]).
 */
object SearchArrangement {

    /** The artist row: the catalogue's own hits, then the artists the songs name. */
    fun artists(hits: List<ArtistHit>, tracks: List<Track>, limit: Int = 6): List<ArtistHit> {
        if (limit <= 0) return emptyList()
        val out = ArrayList<ArtistHit>(limit)
        val seen = HashSet<String>()
        fun add(hit: ArtistHit) {
            if (out.size >= limit) return
            val name = hit.name.trim()
            if (name.isEmpty()) return
            val key = name.lowercase()
            if (!seen.add(key)) return
            out.add(hit.copy(name = name))
        }
        hits.forEach { add(it) }
        // The songs' own artist line, with the song's cover standing in for a portrait: a
        // row with real names and real art is better than no row at all.
        tracks.forEach { track ->
            val name = track.artist.trim()
            if (name.isEmpty()) return@forEach
            if (name.equals("YouTube Music", true)) return@forEach
            // v2.15.12: the uploader channel of a lyric/audio video (웅키, 알파, 트렌디 TRENDY)
            // is not an artist. Only the iTunes official artist or the parsed singer counts.
            if (SearchFill.isUploaderCredit(track)) return@forEach
            add(
                ArtistHit(
                    id = "track-artist:" + name.lowercase(),
                    name = name,
                    thumbnail = track.thumbnail,
                    subtitle = ""
                )
            )
        }
        return out
    }

    /**
     * The song whose own name is exactly what was typed, if the answer carries it.
     *
     * It is drawn on its own card above the list, so a listener who typed a title does not
     * have to find it among rows that merely mention the words.
     */
    fun exact(tracks: List<Track>, query: String): Track? {
        val q = query.trim()
        if (q.isEmpty()) return null
        return tracks.firstOrNull { SameWords.of(it.title, q) }
    }

    /**
     * Whether the results page is the right page for this state.
     *
     * The flag is the search key, not the typing: it survives leaving the tab and coming
     * back - which is what made the results and their artist row turn into the typing page
     * again, as if the search had never been made (v2.8.0).
     */
    fun showsResults(submitted: Boolean, query: String, ready: Boolean): Boolean =
        submitted && query.isNotBlank() && ready
}

/** Two titles are the same when their letters and numbers are. */
object SameWords {
    fun of(a: String, b: String): Boolean {
        fun key(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
        val ka = key(a)
        val kb = key(b)
        return ka.isNotEmpty() && ka == kb
    }
}
