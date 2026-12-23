package com.velomusic.app

/**
 * v1.1.6: the last few search answers, kept in memory for five minutes.
 *
 * A search is a round of network calls (YouTube Music, iTunes, Deezer, artists). Going back
 * to a word that was just searched - the listener taps the field, fixes a letter and puts it
 * back, or opens the same song again - showed the spinner and paid for the whole round a
 * second time. The answer is cached under (mode, method, normalised query), so the same
 * search comes back on the frame the key is pressed.
 *
 * Pure Kotlin (no Android), so the key, the TTL and the bound are checked in unit tests.
 */
object SearchCache {

    /** How long one answer stays good. */
    const val TTL_MS = 5 * 60_000L

    /** The most answers kept at once (least recently used is dropped first). */
    const val MAX_ENTRIES = 20

    private val spaces = Regex("\\s+")

    /** Case, outer spaces and repeated spaces do not make a different search. */
    fun normalize(query: String): String = query.trim().lowercase().replace(spaces, " ")

    /** The cache key of one search: the mode, the catalogue method and the words. */
    fun key(mode: String, method: String, query: String): String =
        mode.trim().uppercase() + "|" + method.trim().uppercase() + "|" + normalize(query)

    private data class Stored(val payload: SearchPayload, val at: Long)

    private val entries = object : LinkedHashMap<String, Stored>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Stored>?): Boolean =
            size > MAX_ENTRIES
    }

    /** The answer of [key] when it is younger than [TTL_MS], otherwise null (and dropped). */
    @Synchronized
    fun get(key: String, now: Long = System.currentTimeMillis()): SearchPayload? {
        val stored = entries[key] ?: return null
        val age = now - stored.at
        if (age < 0L || age > TTL_MS) {
            entries.remove(key)
            return null
        }
        return stored.payload
    }

    @Synchronized
    fun put(key: String, payload: SearchPayload, now: Long = System.currentTimeMillis()) {
        entries[key] = Stored(payload, now)
    }

    @Synchronized
    fun clear() = entries.clear()

    @Synchronized
    fun size(): Int = entries.size
}
