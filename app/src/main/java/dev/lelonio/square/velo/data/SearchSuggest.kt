package dev.lelonio.square.velo.data

/**
 * What the search field says while it is being typed in: the words that are nearly what
 * was typed, and the words that go with what was typed.
 *
 * Pure, so the correction and the ranking can be tested without a screen. The app used to
 * answer nothing until the search key was pressed, and a mistyped syllable meant an empty
 * page; these two lists are what the 탐색 tab shows under the field instead (v2.5.0).
 */
object SearchSuggest {

    /** At most this many suggestions under the field. */
    const val LIMIT = 6

    /**
     * The closest known word when the typed one is one or two letters off.
     *
     * The budget grows with the word (a third of its length, at least one) so a short word
     * is not "corrected" into another one by a single stroke, and a long one forgives
     * more. Equal words and words the query already contains are not corrections.
     */
    fun correction(query: String, known: List<String>): String? {
        val q = normalize(query)
        if (q.length < 2) return null
        val budget = (q.length / 3).coerceIn(1, 2)
        var best: String? = null
        var bestDistance = Int.MAX_VALUE
        for (word in known) {
            val w = normalize(word)
            if (w.length < 2 || w == q) continue
            if (w.contains(q) && w.length - q.length <= 2) return word
            val d = distance(q, w)
            if (d <= budget && d < bestDistance) {
                bestDistance = d
                best = word
            }
        }
        return best
    }

    /**
     * The words that continue what was typed: a known word containing the query, then the
     * listener's own artists for it, ordered by how early the query appears in them.
     */
    fun related(query: String, known: List<String>, artists: List<String> = emptyList()): List<String> {
        val q = normalize(query)
        if (q.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        known.forEach { word ->
            val w = normalize(word)
            if (w.isNotBlank() && w != q && w.contains(q)) out.add(word)
        }
        artists.forEach { name ->
            val n = normalize(name)
            if (n.isNotBlank() && n != q && n.contains(q)) out.add(name)
        }
        return out.take(LIMIT)
    }

    /** "“첩피”를 찾으셨나요?" - the line the results page shows above the results. */
    fun correctionLine(fixed: String): String = "\u201C$fixed\u201D를 찾으셨나요?"

    /** Edit distance, two rows of the table instead of the whole matrix. */
    fun distance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    private fun normalize(raw: String): String =
        raw.trim().lowercase().replace(Regex("\\s+"), " ")
}
