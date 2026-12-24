package dev.lelonio.square.velo.data

/**
 * The last statistics of a listening history, so the screens do not sum it again.
 *
 * [Listening.aggregate] walks every listen the app has - 925 of them in the listener's
 * library at v2.13.0 - and builds a dozen maps on the way. Every screen that shows a number
 * used to run it inside its own composition (`remember(library.playEvents) { ... }`), so
 * opening the 나 tab or the home after a like meant that walk on the main thread, and a
 * tick of the play counter - which rewrites one event - repeated it for the whole history.
 * The listener reported the result as the app being slow, with the 나 tab standing still for
 * seconds (v2.13.0).
 *
 * The history is only ever appended to or grown in place, so a small fingerprint (how many
 * listens, which one is newest, how long it has been heard, which one is oldest) is enough
 * to know whether an answer already exists. The walk itself is asked for on
 * [kotlinx.coroutines.Dispatchers.Default] by [dev.lelonio.square.velo.ui.rememberStats], and a
 * screen keeps drawing the last answer while a new one is computed.
 *
 * Pure except for its one-entry cache, so the reuse is pinned in
 * [dev.lelonio.square.velo.V2130Test].
 */
object StatsMemo {

    /** What the answer was computed from: how many listens, and the ends of the list. */
    data class Key(
        val count: Int,
        val head: String?,
        val headMs: Long,
        val tail: String?,
        val withVideos: Boolean
    )

    private var key: Key? = null
    private var value: ListeningStats? = null

    private var monthKey: ShelfKey? = null
    private var monthValue: MonthDigest? = null

    fun keyOf(events: List<PlayEvent>): Key {
        val head = events.firstOrNull()
        val tail = events.lastOrNull()
        return Key(
            count = events.size,
            head = head?.id,
            headMs = head?.listenedMs ?: 0L,
            tail = tail?.id,
            withVideos = ListeningScope.includeYoutubeVideos
        )
    }

    /** The answer for these listens when it is already known, else null. */
    @Synchronized
    fun peek(events: List<PlayEvent>): ListeningStats? =
        value?.takeIf { key == keyOf(events) }

    /** The last answer computed, whatever it was computed from; empty until the first. */
    @Synchronized
    fun last(): ListeningStats = value ?: ListeningStats()

    /** The statistics of these listens, computed only when the history really changed. */
    @Synchronized
    fun of(events: List<PlayEvent>): ListeningStats {
        val wanted = keyOf(events)
        value?.let { cached -> if (key == wanted) return cached }
        val computed = Listening.aggregate(events)
        key = wanted
        value = computed
        return computed
    }

    /** Everything the month's digest reads, fingerprinted: the listens and the shelves. */
    data class ShelfKey(
        val listens: Key,
        val favorites: Int,
        val firstFavorite: String?,
        val playlists: Int,
        val likedTimes: Int,
        val month: String
    )

    private fun shelfKeyOf(library: LibraryState, now: Long): ShelfKey = ShelfKey(
        listens = keyOf(library.playEvents),
        favorites = library.favorites.size,
        firstFavorite = library.favorites.firstOrNull()?.id,
        playlists = library.playlists.size,
        likedTimes = library.likedTimes.size,
        month = Monthly.monthKey(now)
    )

    /** The month's digest for this library, computed only when the file really changed. */
    @Synchronized
    fun monthOf(library: LibraryState, now: Long = System.currentTimeMillis()): MonthDigest {
        val wanted = shelfKeyOf(library, now)
        monthValue?.let { cached -> if (monthKey == wanted) return cached }
        val computed = Monthly.of(library, now)
        monthKey = wanted
        monthValue = computed
        return computed
    }

    /** The month's digest already computed for this library, else null. */
    @Synchronized
    fun peekMonth(library: LibraryState, now: Long = System.currentTimeMillis()): MonthDigest? =
        monthValue?.takeIf { monthKey == shelfKeyOf(library, now) }

    /**
     * The last digest computed, for a screen to keep drawing while a new one is made.
     *
     * v2.14.9: it no longer computes one synchronously when the cache is empty. A fresh
     * process has no digest yet, and the caller is a composition (`rememberMonth`): this used
     * to walk every listen of the library on the main thread on the first frame of a cold
     * start. The screen draws an empty digest for that moment and the real one arrives from
     * [dev.lelonio.square.velo.ui.rememberMonth]'s `LaunchedEffect(Dispatchers.Default)`.
     */
    @Synchronized
    fun lastMonth(library: LibraryState, now: Long = System.currentTimeMillis()): MonthDigest =
        monthValue ?: MonthDigest()

    @Synchronized
    fun clearForTest() {
        key = null
        value = null
        monthKey = null
        monthValue = null
    }

    /**
     * Drops the remembered statistics: a profile switch (v2.15.1). The last answer belonged
     * to the profile that left and may be drawn for a frame while the new one computes.
     */
    @Synchronized
    fun reset() {
        clearForTest()
    }
}
