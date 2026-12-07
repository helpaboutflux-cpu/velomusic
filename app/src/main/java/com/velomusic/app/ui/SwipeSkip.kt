package com.velomusic.app.ui

import kotlin.math.abs

/**
 * Which song a sideways drag on the mini player asks for (v2.2.0).
 *
 * Right (a positive dx) asks for the song before this one, left for the one after -
 * the direction of a page turning back and forward. A drag counts only past a fifth of the
 * bar or 64 pixels, whichever is larger, so a wobble while reaching for the play key never
 * changes the song.
 */
object SwipeSkip {

    const val MIN_PX = 64f
    const val FRACTION = 0.22f

    /** -1 previous, +1 next, 0 not a skip. */
    fun direction(dx: Float, widthPx: Float): Int {
        val threshold = maxOf(widthPx * FRACTION, MIN_PX)
        if (abs(dx) < threshold) return 0
        return if (dx > 0) -1 else 1
    }

    /** The offset the bar flies to for a [direction], as a share of its own width. */
    fun exitOffset(direction: Int, widthPx: Float): Float = when {
        direction < 0 -> widthPx
        direction > 0 -> -widthPx
        else -> 0f
    }
}
