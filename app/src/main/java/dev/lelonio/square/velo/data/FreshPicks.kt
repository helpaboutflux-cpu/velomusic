package dev.lelonio.square.velo.data

/**
 * 새로 들어보기: songs this listener has never played, from the artists and shelves they
 * already like (v2.11.0).
 *
 * The home could recommend only what the device already knew: plays, likes and the same two
 * charts. The listener asked for the other half - "지금까지 한 번도 듣지 않았지만 내가 좋아할
 * 만한 노래" - which is not a random shelf: it is the same taste, pointed at songs that have
 * no history here yet. A song that *has* been heard is never in this row, however long ago,
 * because the row's whole promise is that every tile is new.
 *
 * Pure: the filter is checked without a network ([dev.lelonio.square.velo.V2110Test]).
 */
object FreshPicks {

    /** The home row's title; the banner's card reads it too. */
    const val TITLE = "새로 들어보기"

    /** How many songs the row holds. */
    const val LIMIT = 12

    /** How many songs one artist may take, so the row is a set of doors, not one album. */
    const val PER_ARTIST = 2

    /**
     * Picks the never-heard songs of [candidates].
     *
     * [heard] is every id and title this listener's listens hold ([Recommend.Signals.heardKeys]).
     * A candidate is kept only when nothing in it was ever heard, when it can be played,
     * when it is not blocked, and when its artist still has room in the row. The order is
     * the caller's (already taste-ranked), so the first doors are the ones nearest the
     * listener's own taste.
     */
    fun select(
        candidates: List<Track>,
        heard: Set<String>,
        limit: Int = LIMIT,
        perArtist: Int = PER_ARTIST,
        allow: (Track) -> Boolean = { true }
    ): List<Track> {
        if (limit <= 0) return emptyList()
        val out = ArrayList<Track>(limit)
        val seenIds = HashSet<String>()
        val seenSongs = HashSet<String>()
        val artists = HashMap<String, Int>()
        for (track in candidates) {
            if (out.size >= limit) break
            if (track.id.isBlank() || track.kind != TrackKind.MUSIC) continue
            // Never-heard songs are still songs: no backing track or karaoke file (v2.14.4).
            if (SettingsStore.excludesInstrumentalNow() &&
                dev.lelonio.square.velo.net.OfficialAudio.isInstrumentalRow(track)
            ) continue
            if (!allow(track)) continue
            if (!seenIds.add(track.id)) continue
            if (heard(track, heard)) continue
            val songKey = SongIdentity.key(track)
            if (!seenSongs.add(songKey)) continue
            val artistKey = TasteProfile.normalize(track.artist)
            val used = artists[artistKey] ?: 0
            if (artistKey.isNotBlank() && used >= perArtist) continue
            if (artistKey.isNotBlank()) artists[artistKey] = used + 1
            out.add(track)
        }
        return out
    }

    /** True when this song has never been heard: no id and no title of it is in [heard]. */
    fun heard(track: Track, heard: Set<String>): Boolean {
        if (track.id.isNotBlank() && track.id in heard) return true
        if (TasteProfile.normalize(track.title) in heard) return true
        // A song whose titles were learned in two languages is heard if either is.
        val folded = SongIdentity.key(track)
        if (folded.isNotBlank() && folded in heard) return true
        return false
    }
}
