package dev.lelonio.square.velo.player

import androidx.media3.common.C

/**
 * Whether the silence between two songs may still be held.
 *
 * Copied verbatim from VeloMusic v2.15.13 (`PlaybackManager.kt`, object TrackGap):
 * a pause put between a song that ended on its own and the next one, only while
 * the next song is still within [HOLD_WINDOW_MS] of its start (v2.10.0/v2.15.7),
 * and the next song always restarts from 0:00 after the held gap (v2.15.12).
 */
object TrackGap {

    /** How far into the next song a gap may still be put in front of it. */
    const val HOLD_WINDOW_MS = 400L

    /** v2.15.12: the next song always restarts from 0:00 after the held gap. */
    const val RESTART_MS = 0L

    /** Whether a gap of [gapSec] seconds is held in front of the next song at [positionMs]. */
    fun shouldHold(gapSec: Int, positionMs: Long): Boolean = gapSec > 0 && mayHold(positionMs)

    /** How close to the end of a song its next item is "about to start" (v2.15.7). */
    const val EVE_MS = 4_000L

    fun mayHold(positionMs: Long): Boolean = positionMs in 0..HOLD_WINDOW_MS

    /** Whether the song is within its last seconds, so the next item is about to sound. */
    fun nearEnd(positionMs: Long, durationMs: Long, eveMs: Long = EVE_MS): Boolean {
        if (durationMs <= 0L || durationMs == C.TIME_UNSET) return false
        if (positionMs <= 0L) return false
        return (durationMs - positionMs) <= eveMs
    }
}

/**
 * Whether an item that reported `STATE_ENDED` really reached its end (v2.8.0).
 */
object EarlyStop {

    const val NEAR_END_MS = 4_000L

    const val MARGIN_SHARE = 0.06

    const val LONG_REMAIN_MS = 10_000L

    fun cutShort(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L || durationMs == C.TIME_UNSET) return false
        if (positionMs <= 0L) return true
        val margin = durationMs - positionMs
        val allowed = maxOf(NEAR_END_MS, (durationMs * MARGIN_SHARE).toLong())
        return margin > allowed || margin > LONG_REMAIN_MS
    }
}
