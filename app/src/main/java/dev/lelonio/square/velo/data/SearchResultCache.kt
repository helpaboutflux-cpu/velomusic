package dev.lelonio.square.velo.data

/**
 * A small in-memory cache of search answers (v2.15.9).
 *
 * Typing the same words again, or stepping back to a search that was just shown, used to
 * ask every store again and wait a second or more for rows the phone had received a moment
 * ago. An answer is kept for [TTL_MS] under `(mode, method, normalizedQuery)`, an
 * access-ordered map keeps at most [maxEntries] answers, and the clock is injectable so
 * the TTL can be checked without waiting.
 *
 * Normalising the query (trim, lower case, collapsed spaces) makes "하얀  그리움 " and
 * "하얀 그리움" the same search.
 */
class SearchResultCache<T>(
    private val ttlMs: Long = TTL_MS,
    private val maxEntries: Int = MAX_ENTRIES,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    private data class Entry<T>(val value: T, val at: Long)

    private val map = object : LinkedHashMap<String, Entry<T>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry<T>>?): Boolean =
            size > maxEntries
    }

    fun key(mode: String, method: String, query: String): String =
        mode.trim().uppercase() + "|" + method.trim().uppercase() + "|" + normalizeQuery(query)

    /** The cached answer, or null when it is missing or older than [ttlMs]. */
    fun get(mode: String, method: String, query: String): T? {
        val k = key(mode, method, query)
        val hit = synchronized(map) { map[k] } ?: return null
        if (now() - hit.at >= ttlMs) {
            synchronized(map) { map.remove(k) }
            return null
        }
        return hit.value
    }

    fun put(mode: String, method: String, query: String, value: T) {
        if (query.isBlank()) return
        val k = key(mode, method, query)
        synchronized(map) { map[k] = Entry(value, now()) }
    }

    fun clear() {
        synchronized(map) { map.clear() }
    }

    fun size(): Int = synchronized(map) { map.size }

    companion object {
        /** How long one search answer is reused. */
        const val TTL_MS = 5L * 60 * 1000

        /** How many answers are kept at most; the least recently used one leaves first. */
        const val MAX_ENTRIES = 20

        /** Trim, lower-case and collapse runs of spaces into one. */
        fun normalizeQuery(query: String): String =
            query.trim().lowercase().replace(Regex("\\s+"), " ")
    }
}
