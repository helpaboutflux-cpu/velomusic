package com.velomusic.app.player

import java.util.concurrent.atomic.AtomicLong

/**
 * The newest-play-request gate (v2.15.9).
 *
 * Every request to show or start a song takes a new, larger id ([begin]). Work a tap
 * started asynchronously (an official-upload lookup, a picture check, Loop's first video)
 * carries the id it was issued with, and when its answer arrives it is only allowed to act
 * while that id is still the newest one ([isCurrent]). A late answer from an older tap
 * therefore cannot overwrite the song the listener has moved on to.
 */
class PlayRequestGate {
    private val latest = AtomicLong(0L)

    /** Starts a new request and returns its id; every older id becomes stale. */
    fun begin(): Long = latest.incrementAndGet()

    /** The newest request's id. */
    fun current(): Long = latest.get()

    /** Whether [requestId] is still the newest request. */
    fun isCurrent(requestId: Long): Boolean = latest.get() == requestId
}

/**
 * Whether the song on screen is the song the player holds (v2.15.9).
 *
 * The player and the screen are two things that can disagree for a moment: a tapped song is
 * shown as pending ([PlaybackManager.showPending]) while the player still plays the previous
 * one, and a track change takes a moment to reach ExoPlayer. These rules make the screen
 * honest about it - the playhead of a song the player does not hold is 0:00, and pressing
 * Play starts the song on screen rather than toggling the song the player still has.
 */
object PlayerDisplay {

    /**
     * True when the player holds items and its current item is a different song than the
     * one on screen ([displayedId]). An empty player is not a mismatch: the state's own
     * queue is laid into the player (resumeFromState), which starts the displayed song.
     */
    fun holdsOtherSong(displayedId: String?, liveCount: Int, heldId: String?): Boolean {
        if (displayedId.isNullOrBlank()) return false
        if (liveCount <= 0) return false
        return heldId != displayedId
    }

    /**
     * The playhead of the track with [trackId]: the player's position when the player
     * really holds that track, otherwise 0 (a pending song or a track change in flight
     * starts at 0:00, never at the previous song's "2:58").
     */
    fun positionFor(trackId: String?, heldId: String?, playerPositionMs: Long): Long {
        if (trackId.isNullOrBlank() || trackId != heldId) return 0L
        return playerPositionMs.coerceAtLeast(0L)
    }
}
