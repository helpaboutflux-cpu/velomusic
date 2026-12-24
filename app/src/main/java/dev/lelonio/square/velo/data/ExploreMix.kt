package dev.lelonio.square.velo.data

/**
 * 70/30 탐색 비율 (v2.15.12).
 *
 * Filling a shelf or a queue with only the best-scoring rows is how a recommender closes
 * in on itself: the same loved songs come back every time and nothing new ever gets a
 * chance. The known remedy is a fixed exploration share - Spotify's BaRT and the usual
 * epsilon-greedy slot all keep about a third of the slots for something the listener has
 * not played yet. Here the mix is exactly 70% familiar taste and 30% exploration, decided
 * slot by slot so the two never clump at opposite ends of a row.
 *
 * The exploring slot is taken at fixed positions in every block of ten (3rd, 6th, 10th),
 * which makes twenty or thirty rows land on 7/3 each time. When one side runs out the
 * other fills the rest, so a row is never left short.
 *
 * Pure, so the ratio is checked without a phone.
 */
object ExploreMix {

    /** Share of the slots that come from the listener's familiar taste. */
    const val FAMILIAR_PERCENT = 70

    /** Share of the slots kept for new / less-played songs. */
    const val EXPLORE_PERCENT = 30

    /** One block of ten slots: 0 = familiar, 1 = explore (seven familiar, three explore). */
    private val PATTERN = intArrayOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 1)

    /** How many familiar and exploring rows a list of [limit] rows is made of. */
    fun quota(limit: Int): Pair<Int, Int> {
        val l = limit.coerceAtLeast(0)
        val explore = l * EXPLORE_PERCENT / 100
        return (l - explore) to explore
    }

    /** True when this slot (0-based) is an exploration slot. */
    fun isExploreSlot(index: Int): Boolean = PATTERN[index % PATTERN.size] == 1

    /**
     * Interleaves [familiar] and [explore] into [limit] rows, 70/30 slot by slot.
     *
     * The same song (by [SongIdentity.key]) is kept once; a row with a blank id is dropped.
     * With no explore rows the result is simply the familiar list (and the other way round),
     * so an offline row still fills.
     */
    fun mix(
        familiar: List<Track>,
        explore: List<Track>,
        limit: Int = 20
    ): List<Track> {
        if (limit <= 0) return emptyList()
        val fam = usable(familiar)
        val exp = usable(explore)
        if (exp.isEmpty()) return fam.take(limit)
        if (fam.isEmpty()) return exp.take(limit)
        val out = ArrayList<Track>(limit)
        val seen = HashSet<String>(limit * 2)
        var fi = 0
        var ei = 0
        var slot = 0
        while (out.size < limit && (fi < fam.size || ei < exp.size)) {
            val wantsExplore = isExploreSlot(slot)
            var takeExplore = wantsExplore
            if (wantsExplore && ei >= exp.size) takeExplore = false
            if (!wantsExplore && fi >= fam.size) takeExplore = true
            if (takeExplore) {
                while (ei < exp.size) {
                    val row = exp[ei++]
                    if (seen.add(keyOf(row))) {
                        out.add(row)
                        break
                    }
                }
            } else {
                while (fi < fam.size) {
                    val row = fam[fi++]
                    if (seen.add(keyOf(row))) {
                        out.add(row)
                        break
                    }
                }
            }
            slot++
        }
        return out
    }

    private fun keyOf(track: Track): String {
        val key = SongIdentity.key(track)
        return if (key.isNotBlank() && key != "|") key else track.id
    }

    private fun usable(rows: List<Track>): List<Track> =
        rows.filter { it.id.isNotBlank() && it.kind != TrackKind.SHORT }
            .distinctBy { keyOf(it) }
}
