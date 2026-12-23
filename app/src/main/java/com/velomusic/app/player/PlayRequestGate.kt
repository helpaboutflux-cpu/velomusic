package com.velomusic.app.player

import com.velomusic.app.data.ListenSource
import com.velomusic.app.data.Track

/**
 * The gate every play request passes before it may touch the player (v1.1.6).
 *
 * A tapped catalogue row is shown at once and its stream is looked up on the network
 * ([PlaybackManager.showPending]). The song before it is still loaded in the player during
 * that lookup, so two things went wrong in v1.1.5:
 *
 *  - the displayed song (`하얀 그리움`) inherited the previous song's playhead (`Ling Ling`,
 *    0:13 / 2:58) because the pending state kept the old position and the clock read the
 *    old player's `currentPosition()`;
 *  - pressing Play toggled the player that still held the old song, so `Ling Ling` started
 *    again under the new song's name.
 *
 * Every request now carries a monotonic generation. A lookup that finishes for an older
 * generation is discarded, the pending state always starts at 0:00 with its own length, and
 * Play/Pause decides what to do from the song on screen and the item the player really
 * holds. Pure: no Android, no player, so all of it is checked in the unit tests.
 */
object PlayRequestGate {

    /** A fresh request (not the continuation of a pending lookup). */
    const val NO_REQUEST = 0L

    /** A song shown on screen whose stream is still being found. */
    data class Pending(
        val generation: Long,
        val queue: List<Track>,
        val index: Int,
        val title: String,
        val radio: Boolean,
        val source: ListenSource
    ) {
        val track: Track? get() = queue.getOrNull(index)
        val trackId: String? get() = track?.id
        val durationMs: Long get() = durationAfterSwitch(track)
    }

    /** What the play/pause key should do with what is on screen right now. */
    enum class PlayDecision {
        /** The screen shows a pending song: never toggle the old player, keep/retry its lookup. */
        RESUME_PENDING,
        /** The player holds a different item than the screen shows: start the shown song. */
        START_DISPLAYED,
        /** The player and the screen agree: a plain play/pause. */
        TOGGLE
    }

    /** The next generation of a play request: strictly monotonic, never 0. */
    fun nextGeneration(active: Long): Long =
        if (active <= 0L || active == Long.MAX_VALUE) 1L else active + 1L

    /** Only the result tagged with the generation that is still active may touch the player. */
    fun accepts(request: Long, active: Long): Boolean = request > 0L && request == active

    /** A fresh request (NO_REQUEST) always applies; a tagged one must still be the active one. */
    fun allows(request: Long, active: Long): Boolean =
        request == NO_REQUEST || accepts(request, active)

    /**
     * The play/pause decision.
     *
     * - [pending] is true while the screen shows a song whose stream is being looked up.
     * - [liveMediaId] is the item the player itself holds (null when the player is empty).
     * - [displayedTrackId] is the song on screen.
     */
    fun decidePlay(displayedTrackId: String?, liveMediaId: String?, pending: Boolean): PlayDecision = when {
        pending -> PlayDecision.RESUME_PENDING
        displayedTrackId != null && liveMediaId != null && displayedTrackId != liveMediaId ->
            PlayDecision.START_DISPLAYED
        else -> PlayDecision.TOGGLE
    }

    /** A song switch starts at its own top (or the restore point handed in), never the old playhead. */
    fun positionAfterSwitch(startPositionMs: Long): Long = startPositionMs.coerceAtLeast(0L)

    /** The length shown while switching is the new song's own length, never the old player's. */
    fun durationAfterSwitch(track: Track?): Long =
        ((track?.durationSec ?: 0L) * 1000L).coerceAtLeast(0L)

    /**
     * Whether the screen's clock must read the app's own position instead of the player's.
     *
     * While the player still holds the previous song its `currentPosition()` is that song's
     * playhead - exactly the 0:13 / 2:58 that leaked onto the pending song in v1.1.5.
     */
    fun useStatePosition(displayedTrackId: String?, liveMediaId: String?, pending: Boolean): Boolean =
        pending || (displayedTrackId != null && liveMediaId != null && displayedTrackId != liveMediaId)

    /** The state shown the moment a song is tapped, before its stream is known. */
    fun pendingState(previous: PlayerState, pending: Pending, video: Boolean = false): PlayerState {
        val track = pending.track ?: return previous
        return previous.copy(
            queue = pending.queue,
            index = pending.index,
            current = track,
            queueTitle = pending.title,
            videoMode = video,
            buffering = true,
            // The key reads as "starting this song" - it is what was asked for and will play
            // as soon as it is resolved, never a reason to press Play on the old song.
            playing = true,
            durationMs = pending.durationMs,
            // v1.1.6: the playhead of the previous song must not survive the switch.
            positionMs = positionAfterSwitch(0L),
            error = null,
            notice = null
        )
    }

    /** The state of a song that is really being handed to the player. */
    fun switchedState(
        previous: PlayerState,
        queue: List<Track>,
        index: Int,
        track: Track,
        title: String,
        video: Boolean,
        playing: Boolean,
        startPositionMs: Long = 0L
    ): PlayerState = previous.copy(
        queue = queue,
        index = index,
        current = track,
        queueTitle = title,
        videoMode = video,
        buffering = true,
        playing = playing,
        durationMs = durationAfterSwitch(track),
        positionMs = positionAfterSwitch(startPositionMs),
        error = null,
        notice = null
    )
}
