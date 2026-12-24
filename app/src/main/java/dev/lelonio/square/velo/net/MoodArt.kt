package dev.lelonio.square.velo.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The cover a mood card shows: a real album cover of a song that belongs to the mood.
 *
 * The search home used to put whichever home thumbnail happened to sit at the card's index
 * under the mood's name, so "포커스 모드" could show a dance single. The catalogue is asked
 * for the mood's own words instead and the first cover it answers with is kept - one request
 * per mood per process, shared by every card and page that draws it (v2.2.0).
 */
object MoodArt {

    private val cache = LinkedHashMap<String, String?>()
    private val mutex = Mutex()

    suspend fun resolve(query: String): String? {
        if (query.isBlank()) return null
        mutex.withLock { cache[query]?.let { return it } }
        val found = withContext(Dispatchers.IO) {
            runCatching {
                ITunes.search(query, 4).firstOrNull { !it.thumbnail.isNullOrBlank() }?.thumbnail
            }.getOrNull()
        }
        mutex.withLock { cache[query] = found }
        return found
    }

    /** What is already resolved, for the first frame of a page. */
    fun cached(query: String): String? = cache[query]
}
