package com.velomusic.app.player

import com.velomusic.app.data.Track

/**
 * Where the song on the bar starts again, read from the app's own state.
 *
 * A restored session lives in the state and on disk, never in the player: after a process
 * dies the controller connects to a service that holds no media item at all, so the queue,
 * the row and the playhead have to be handed to it before anything can play. This is that
 * hand-over worked out on its own - a state with a song but no queue, a row left past the
 * end of the queue, a playhead saved as a negative - so a play key can always start
 * something instead of doing nothing (v2.9.1).
 */
class ResumePoint(
    val queue: List<Track>,
    val index: Int,
    val positionMs: Long
)

object SessionResume {

    /**
     * The queue, the row and the playhead to start from, or null when there is no song.
     *
     * A state that somehow lost its queue still plays the one song it names, a row outside
     * the queue falls back to the nearest real one, and a playhead is never negative.
     */
    fun point(
        current: Track?,
        queue: List<Track>,
        index: Int,
        positionMs: Long
    ): ResumePoint? {
        val track = current ?: return null
        val rows = queue.ifEmpty { listOf(track) }
        return ResumePoint(
            queue = rows,
            index = index.coerceIn(0, rows.lastIndex),
            positionMs = positionMs.coerceAtLeast(0L)
        )
    }
}
