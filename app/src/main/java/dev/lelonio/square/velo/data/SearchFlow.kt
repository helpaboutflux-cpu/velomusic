package dev.lelonio.square.velo.data

/**
 * v2.15.10: the small client-side pieces of a fast search - the stale-UI gate, the
 * per-tab/query in-memory view state and the early pagination prefetch rule.
 *
 * All pure so they are checked without a phone or a network ([dev.lelonio.square.velo.V21510Test]).
 */
object SearchDebounce {
    /** Local filtering (suggestions already in hand): the field answers on the same frame. */
    const val LOCAL_MS = 0L

    /** Auto-complete: a preview lookup while the listener is still typing. */
    const val SUGGEST_MS = 120L

    /** The main search of the external catalogues. */
    const val API_MS = 180L

    enum class Kind { LOCAL, SUGGEST, API }

    fun msFor(kind: Kind): Long = when (kind) {
        Kind.LOCAL -> LOCAL_MS
        Kind.SUGGEST -> SUGGEST_MS
        Kind.API -> API_MS
    }
}

/**
 * The stale UI gate (v2.15.10).
 *
 * Every search answer carries the query it was produced for (`forQuery`). A result that
 * arrives after the field has moved on - the previous query's "IU" rows landing on an "IUA"
 * screen - must not replace what the current query is showing.
 */
object SearchQueryGate {
    fun key(query: String): String = query.trim().lowercase().replace(Regex("\\s+"), " ")

    fun isCurrent(forQuery: String, currentQuery: String): Boolean =
        forQuery.isNotBlank() && key(forQuery) == key(currentQuery)

    /** Whether an answer for [forQuery] may be drawn for [currentQuery] (the forQuery != currentQuery guard). */
    fun renderable(forQuery: String, currentQuery: String): Boolean =
        forQuery.isBlank() || isCurrent(forQuery, currentQuery)
}

/**
 * Tab and query keyed in-memory view state (v2.15.10): returning to a tab, or stepping back
 * to a query shown a moment ago, restores its rows with no network wait. Bounded LRU, the
 * same 5 minute window as [SearchResultCache].
 */
class SearchViewStates<T>(
    private val ttlMs: Long = SearchResultCache.TTL_MS,
    private val maxEntries: Int = SearchResultCache.MAX_ENTRIES,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    private data class Entry<T>(val value: T, val at: Long)

    private val map = object : LinkedHashMap<String, Entry<T>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry<T>>?): Boolean =
            size > maxEntries
    }

    fun key(tab: String, method: String, query: String): String =
        tab.trim().uppercase() + "|" + method.trim().uppercase() + "|" + SearchResultCache.normalizeQuery(query)

    fun get(tab: String, method: String, query: String): T? {
        if (query.isBlank()) return null
        val k = key(tab, method, query)
        val hit = synchronized(map) { map[k] } ?: return null
        if (now() - hit.at >= ttlMs) {
            synchronized(map) { map.remove(k) }
            return null
        }
        return hit.value
    }

    fun put(tab: String, method: String, query: String, value: T) {
        if (query.isBlank()) return
        synchronized(map) { map[key(tab, method, query)] = Entry(value, now()) }
    }

    /** Whether a view state for this tab/method/query exists and is fresh (0ms restore possible). */
    fun has(tab: String, method: String, query: String): Boolean = get(tab, method, query) != null

    fun clear() = synchronized(map) { map.clear() }

    fun size(): Int = synchronized(map) { map.size }
}

/**
 * Early pagination prefetch (v2.15.10): start asking for the next page when the last
 * [THRESHOLD] items of the list come into view, so the listener never reaches the bottom and
 * waits on a spinner.
 */
object PaginationPrefetch {
    const val THRESHOLD = 4

    fun shouldPrefetch(lastVisibleIndex: Int, totalItems: Int, threshold: Int = THRESHOLD): Boolean {
        if (totalItems <= 0 || lastVisibleIndex < 0) return false
        return lastVisibleIndex >= totalItems - threshold
    }
}
