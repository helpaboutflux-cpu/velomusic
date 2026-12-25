package dev.lelonio.square.ui.haze

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FloatSpringSpec
import kotlin.math.abs
import kotlin.math.exp

/**
 * Haze's motion language — White Labs' first work.
 *
 * One place for every curve the player moves on, so the launch, the sheet,
 * the cover morph and the lyrics all share the same weight instead of each
 * screen inventing its own numbers.
 *
 * Nothing here touches Android: the curves are pure functions so the unit
 * tests can hold the numbers still.
 */
object HazeMotion {

    // ---- LaunchIntro -------------------------------------------------------

    /** How long the launch mark takes to settle into the home lockup. */
    const val LAUNCH_INTRO_MS = 660

    /** Position and scale are split: the mark crosses first, then settles. */
    val LAUNCH_MOVE = CubicBezierEasing(0.55f, 0f, 0.1f, 1f)
    val LAUNCH_SCALE = CubicBezierEasing(0.45f, 0f, 0.1f, 1f)

    /** Where the launch mark starts, as a fraction of the screen's short side. */
    const val LAUNCH_START_SCALE = 0.42f

    /** How quickly the exponential settle eats the remaining distance. */
    const val LAUNCH_SETTLE_RATE = 5f

    // ---- Mini player ↔ full player sheet ------------------------------------

    /** The sheet's spring: almost critically damped, low stiffness — a slow breath. */
    const val SHEET_DAMPING = 0.96f
    const val SHEET_STIFFNESS = 80f
    const val SHEET_VISIBILITY = 0.0005f
    val SHEET_SPRING = FloatSpringSpec(SHEET_DAMPING, SHEET_STIFFNESS, SHEET_VISIBILITY)

    // ---- Lyrics stagger wave -------------------------------------------------

    /** Each line starts this much after the one above it. */
    const val LYRICS_STAGGER_MS = 55L
    const val LYRICS_PEAK_MS = 550
    const val LYRICS_SETTLE_MS = 950
    const val LYRICS_LIFT_DP = 8f

    /** No line waits longer than this, however far it is from the active one. */
    const val LYRICS_MAX_DELAY_MS = 600L

    // ---- Container transform (card → page) ----------------------------------

    /** Cards and pages meet on this curve; the corner follows the same clock. */
    val CONTAINER_EASE = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** An exponential settle from 0 to 1, held outside 0..1. */
    fun expSettle(t: Float, rate: Float = LAUNCH_SETTLE_RATE): Float {
        val x = t.coerceIn(0f, 1f)
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        return (1f - exp(-rate * x)) / (1f - exp(-rate))
    }

    /** Where the launch mark's centre is at [t], 0..1 of the 660 ms flight. */
    fun launchMove(t: Float): Float = LAUNCH_MOVE.transform(t.coerceIn(0f, 1f))

    /** How far the mark has shrunk at [t]: an exponential settle on the scale curve. */
    fun launchSize(t: Float): Float = expSettle(LAUNCH_SCALE.transform(t.coerceIn(0f, 1f)))

    /** The mark's size at [t], from [start] to [end] pixels. */
    fun launchSizeAt(t: Float, start: Float, end: Float): Float =
        start + (end - start) * launchSize(t)

    /** The mark's centre at [t], from [start] to [end] pixels. */
    fun launchCentreAt(t: Float, start: Float, end: Float): Float =
        start + (end - start) * launchMove(t)

    /** How much of the dark launch ground is still on screen at [t]. */
    fun launchBackdrop(t: Float): Float = 1f - smoothstep(0.18f, 0.72f, t)

    /**
     * Delay before the line at [index] joins the wave when [anchor] becomes
     * the active line: 55 ms per line away from it, capped at 600 ms.
     */
    fun lyricsStaggerDelay(index: Int, anchor: Int): Long =
        (abs(index - anchor).toLong() * LYRICS_STAGGER_MS).coerceAtMost(LYRICS_MAX_DELAY_MS)

    /** Delay for the wave a manual scroll sends down the list, top to bottom. */
    fun lyricsScrollDelay(index: Int): Long =
        ((index.coerceAtLeast(0)) % 12).toLong() * LYRICS_STAGGER_MS

    /** A 0..1 smooth ease. */
    fun smoothstep(from: Float, to: Float, x: Float): Float {
        if (to <= from) return if (x >= to) 1f else 0f
        val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun linear(from: Float, to: Float, fraction: Float): Float = from + (to - from) * fraction

    /** The corner radius a card's transform shows at [progress]: card → page. */
    fun containerCorner(from: Float, to: Float, progress: Float): Float {
        val t = CONTAINER_EASE.transform(progress.coerceIn(0f, 1f))
        return linear(from, to, t)
    }
}

/**
 * The four elements of the cover morph — cover, title, artist, play button —
 * moved from the pill's coordinates to the player's. Pure maths so the unit
 * tests can pin the path.
 */
object HazeMorphMath {
    /** How far along an element's move is at sheet progress [p] (0..1). */
    fun elementTravel(p: Float): Float = HazeMotion.smoothstep(0.02f, 0.82f, p)

    /** When the flying elements are visible: in just after launch, out as the player's own arrive. */
    fun elementAlpha(p: Float): Float {
        val enter = HazeMotion.smoothstep(0f, 0.06f, p)
        val exit = 1f - HazeMotion.smoothstep(0.62f, 0.86f, p)
        return enter * exit
    }

    /** A rectangle's left/top/right/bottom interpolated from [from] to [to] at [t]. */
    fun lerpRect(from: FloatArray, to: FloatArray, t: Float): FloatArray {
        require(from.size == 4 && to.size == 4) { "rects are [l, t, r, b]" }
        return FloatArray(4) { i -> from[i] + (to[i] - from[i]) * t }
    }

    /** Centre x/y and width/height of a [l, t, r, b] rectangle. */
    fun width(rect: FloatArray): Float = rect[2] - rect[0]
    fun height(rect: FloatArray): Float = rect[3] - rect[1]
    fun centerX(rect: FloatArray): Float = (rect[0] + rect[2]) / 2f
    fun centerY(rect: FloatArray): Float = (rect[1] + rect[3]) / 2f
}
