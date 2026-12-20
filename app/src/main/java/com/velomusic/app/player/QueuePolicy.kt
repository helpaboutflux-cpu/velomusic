package com.velomusic.app.player

/**
 * When a queue continues by itself, and when it must not.
 *
 * A chart or a playlist is a list with an order: the song under the one that was tapped
 * plays next, and recommendations never push those rows aside. A single song, or a radio
 * queue built around one, keeps going instead: when only a few songs are left the queue is
 * refilled from the recommendations so the music never stops in the middle of a session.
 *
 * Pure, so the rule can be tested without a player.
 */
object QueuePolicy {

    /** Fill the queue this many songs before its end, so the next song always exists. */
    const val REFILL_THRESHOLD = 3

    /** How many songs are left after [index] in a queue of [size] rows. */
    fun remaining(index: Int, size: Int): Int = (size - index - 1).coerceAtLeast(0)

    /**
     * A list play keeps its own order because the whole list is the queue and the next row
     * is already the next song; only a single-song play starts a recommendation queue.
     */
    fun startsRecommendations(single: Boolean): Boolean = single

    /** The list under a tap is the queue itself when more than one row was handed over. */
    fun keepsListOrder(single: Boolean, size: Int): Boolean = !single && size > 1

    /**
     * True when the queue should be extended.
     *
     * Every queue is topped up three songs before its end - the chart and the playlist
     * included. The list's own order is kept: the rows are only appended behind it, so the
     * next song is still the row under the one that is playing; the recommendations simply
     * carry on after the last row instead of the music stopping there. A single song with
     * nothing behind it is filled at once.
     */
    fun shouldRefill(index: Int, size: Int, threshold: Int = REFILL_THRESHOLD): Boolean {
        if (size <= 0) return false
        return remaining(index.coerceAtLeast(0), size) <= threshold
    }

    /** The list with one row moved, used by the queue's drag handle. */
    /**
     * The row slot a drag lands on: the start slot moved by however many rows the finger
     * has travelled, held inside the list (v2.15.5).
     */
    fun targetSlot(startSlot: Int, travelPx: Float, rowHeightPx: Float, size: Int): Int {
        if (size <= 1 || rowHeightPx <= 0f) return startSlot.coerceIn(0, (size - 1).coerceAtLeast(0))
        val steps = kotlin.math.round(travelPx / rowHeightPx).toInt()
        return (startSlot + steps).coerceIn(0, size - 1)
    }

    /** The same list with the row at [from] moved to [to]; any element type (v2.15.5). */
    fun <T> reordered(list: List<T>, from: Int, to: Int): List<T> {
        if (from == to || from !in list.indices || to !in list.indices) return list
        return list.toMutableList().apply {
            val item = removeAt(from)
            add(to, item)
        }
    }

    fun moved(list: List<com.velomusic.app.data.Track>, from: Int, to: Int): List<com.velomusic.app.data.Track> {
        if (from == to || from !in list.indices || to !in list.indices) return list
        return list.toMutableList().apply {
            val item = removeAt(from)
            add(to, item)
        }
    }

    /**
     * True when a recommendation may be appended: not already queued, not something that
     * was played in the last few minutes, and not the seed song itself.
     */
    fun accepts(
        candidateId: String?,
        queueIds: Set<String>,
        recentIds: Set<String>,
        seedId: String?
    ): Boolean {
        if (candidateId.isNullOrBlank()) return false
        if (candidateId == seedId) return false
        if (candidateId in queueIds) return false
        if (candidateId in recentIds) return false
        return true
    }
}
