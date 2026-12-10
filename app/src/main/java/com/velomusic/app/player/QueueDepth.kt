package com.velomusic.app.player

import com.velomusic.app.data.Track

/**
 * How deep a queue should be, and how many rows are missing (v2.11.0).
 *
 * Until v2.10.0 a queue was topped up three songs before its end: the listener saw a queue
 * of four or five rows that grew by ten whenever it nearly ran out, so the list on screen
 * was short, jumped in size, and a song tapped once showed almost nothing behind it. The
 * report - "대기열이 항상 30곡은 있어야지, 한 곡 틀면 29곡 남으면 바로 채워 줘" - asks for a
 * queue that is simply always [TARGET] songs deep.
 *
 * So every play and every transition looks at the rows *ahead* of the one playing and, as
 * soon as one is missing, asks for exactly one more. [ahead] counts only rows that can
 * actually play, because a catalogue row still waiting for its stream is not a song the
 * queue can hand to the player.
 *
 * Pure, so the depth is checked without a player ([com.velomusic.app.V2110Test]).
 */
object QueueDepth {

    /** The depth a playing queue is kept at, behind the song that is playing. */
    const val TARGET = 30

    /** One request never asks for more than this many rows, however empty the queue is. */
    const val BATCH = 20

    /** The rows behind [index] that can play. */
    fun ahead(queue: List<Track>, index: Int, playable: (Track) -> Boolean = { QueuePlan.isPlayable(it) }): Int {
        if (queue.isEmpty()) return 0
        val from = (index + 1).coerceAtLeast(0)
        if (from >= queue.size) return 0
        var count = 0
        for (i in from until queue.size) if (playable(queue[i])) count++
        return count
    }

    /** How many rows to ask for so the queue is [TARGET] deep again; 0 when it is. */
    fun deficit(ahead: Int, target: Int = TARGET): Int =
        (target - ahead).coerceIn(0, target).coerceAtMost(BATCH)

    /** True when this queue is short of its depth and more rows should be asked for. */
    fun needsTopUp(ahead: Int, target: Int = TARGET): Boolean = ahead < target

    /**
     * The rows a top-up may ask for, in the order they are worth asking for: exactly the
     * missing ones, so the queue does not grow past its depth and is not refilled ten rows at
     * a time. A fresh queue asks for a full batch in one go.
     */
    fun ask(ahead: Int, target: Int = TARGET): Int = deficit(ahead, target)
}
