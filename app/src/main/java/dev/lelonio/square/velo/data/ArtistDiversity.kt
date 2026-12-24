package dev.lelonio.square.velo.data

/**
 * 동일 아티스트 다양성 캡 (v2.15.12).
 *
 * A recommendation row or an auto queue that keeps one artist's songs next to each other
 * reads like a discography, not a mix. The rule here is the one from the recommender
 * designs of the brief: inside the last [WINDOW] rows an artist may appear at most
 * [MAX_IN_WINDOW] time (one song in five), and across a whole refill or row an artist
 * takes at most [MAX_TOTAL] songs. Rows that would break either rule are skipped and the
 * next eligible row fills the slot, so the list keeps its length.
 *
 * Pure, so the spacing can be checked without a phone.
 */
object ArtistDiversity {

    /** How many recent rows the spacing looks back over. */
    const val WINDOW = 5

    /** How many songs of one artist are allowed inside that window. */
    const val MAX_IN_WINDOW = 1

    /** How many songs of one artist a whole row/refill may hold. */
    const val MAX_TOTAL = 3

    /**
     * Fills up to [limit] rows from [candidates], skipping any row whose artist already
     * sits inside the last [window] picked rows ([leading] are the rows before this batch,
     * e.g. what is already playing) or has reached [maxTotal] songs.
     */
    fun fill(
        candidates: List<Track>,
        limit: Int = Int.MAX_VALUE,
        window: Int = WINDOW,
        maxInWindow: Int = MAX_IN_WINDOW,
        maxTotal: Int = MAX_TOTAL,
        leading: List<String> = emptyList()
    ): List<Track> {
        if (limit <= 0) return emptyList()
        val out = ArrayList<Track>(minOf(limit, candidates.size))
        val recent = ArrayDeque<String>()
        val totals = HashMap<String, Int>()
        fun push(artist: String) {
            if (artist.isBlank()) return
            recent.addLast(artist)
            while (recent.size > window.coerceAtLeast(0)) recent.removeFirst()
            totals[artist] = (totals[artist] ?: 0) + 1
        }
        leading.forEach { name -> push(TasteProfile.normalize(name)) }
        for (track in candidates) {
            if (out.size >= limit) break
            val artist = TasteProfile.normalize(track.artist)
            if (artist.isNotBlank()) {
                if (maxInWindow > 0 && recent.count { it == artist } >= maxInWindow) continue
                if (maxTotal > 0 && (totals[artist] ?: 0) >= maxTotal) continue
                push(artist)
            }
            out.add(track)
        }
        return out
    }

    /** True when [artist] may be placed after [recent] under the same window rule. */
    fun allowed(artist: String, recent: List<String>, window: Int = WINDOW, maxInWindow: Int = MAX_IN_WINDOW): Boolean {
        val key = TasteProfile.normalize(artist)
        if (key.isBlank()) return true
        val tail = recent.takeLast(window.coerceAtLeast(0)).map { TasteProfile.normalize(it) }
        return tail.count { it == key } < maxInWindow
    }
}
