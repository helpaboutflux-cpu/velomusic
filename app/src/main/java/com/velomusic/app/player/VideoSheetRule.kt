package com.velomusic.app.player

/**
 * v2.15.35: the rule for the YouTube video player's downward swipe.
 *
 * The picture (the 16:9 stage at the top of the watch screen) follows the finger down; on
 * release it collapses to the mini bar when it was dragged far enough or flung down fast
 * enough. Collapsing keeps the queue in VIDEO mode - only an explicit 오디오로 듣기 turns
 * the picture off. Pure so the threshold can be unit-tested.
 */
object VideoSheetRule {

    /** How far (dp) the picture must travel before letting go collapses it. */
    const val COLLAPSE_DP = 72f

    /** A quick downward fling (dp/s) also collapses even when short. */
    const val COLLAPSE_VELOCITY_DP = 700f

    fun thresholdPx(density: Float): Float = COLLAPSE_DP * density.coerceAtLeast(0f)

    fun minVelocityPx(density: Float): Float = COLLAPSE_VELOCITY_DP * density.coerceAtLeast(0f)

    fun collapseOnRelease(
        dragPx: Float,
        velocityPxPerSec: Float,
        thresholdPx: Float = 1f,
        minVelocityPxPerSec: Float = 1f
    ): Boolean = dragPx >= thresholdPx || (dragPx > 0f && velocityPxPerSec >= minVelocityPxPerSec)
}
