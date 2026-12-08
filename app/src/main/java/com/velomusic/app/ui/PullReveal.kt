package com.velomusic.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The home's downward pull, as one small piece of state (v2.6.0).
 *
 * The Velo Connect card is not on the home any more; it is behind the pull. This holds how
 * far the finger has pulled and whether the card has been let out, so the gesture's own
 * arithmetic can be tested without a screen: a downward drag at the top of the page counts,
 * an upward one gives it back, and only a release past the threshold shows the card.
 */
class PullReveal(private val thresholdPx: Float) {

    /** How far the finger has pulled, in pixels, 0 while not pulling. */
    var pull by mutableFloatStateOf(0f)
        private set

    /** True once the pull has been released past the threshold. */
    var revealed by mutableStateOf(false)
        private set

    /** How far the pull has come, 0..1 - the grip a hint is drawn with. */
    val progress: Float get() = if (thresholdPx <= 0f) 0f else (pull / thresholdPx).coerceIn(0f, 1f)

    fun start() {
        pull = 0f
    }

    /** One drag step. Only a downward move while the page is at its top pulls the card out. */
    fun drag(dy: Float, atTop: Boolean) {
        pull = when {
            dy > 0f && atTop -> (pull + dy).coerceAtMost(thresholdPx * 1.6f)
            dy < 0f -> (pull + dy).coerceAtLeast(0f)
            else -> pull
        }
    }

    /** The finger left: true when the card is now out. */
    fun release(): Boolean {
        val hit = pull >= thresholdPx
        pull = 0f
        if (hit) revealed = true
        return hit
    }

    /** The card goes back behind the pull (its swipe, or the feature turned off). */
    fun hide() {
        pull = 0f
        revealed = false
    }
}
