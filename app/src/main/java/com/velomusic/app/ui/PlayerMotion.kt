package com.velomusic.app.ui

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The player's motion, ported from the motion-specification app the listener pointed at
 * (Mochy Music, GPL-3.0 - see THIRD-PARTY-NOTICES.md). The numbers below are that app's
 * own: the mini player's button geometry, where the four elements land on the open page,
 * the two cover curves, the mirror's box and fade, the pause scale, the page springs and
 * the lyric stagger's damping. What is written here is VeloMusic's own code, built on the
 * same measurements, so the moves feel the same to the millisecond.
 */

internal fun smoothstep01(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

internal fun lerpF(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

/** One of the four things that fly between the mini player and the open one. */
enum class MorphPart { COVER, TEXT, PREVIOUS, PLAY, NEXT }

/**
 * The numbers of the open/close move, taken from the reference app's player.
 *
 * The reference's player is built on a 401 x 874 concept frame; the parts that matter for
 * the feel - the two cover curves, where the buttons sit on each end, the mirror, the pause
 * scale - are kept exactly, and the rest is read off VeloMusic's own layout.
 */
object MorphSpec {

    // ---- the sheet -------------------------------------------------------------

    /** The open/close spring: almost no bounce, a tail that softens for nearly a second. */
    const val SHEET_DAMPING = 0.96f
    const val SHEET_STIFFNESS = 80f

    /** Let go slower than this and the sheet goes back the way its travel points. */
    const val RELEASE_SPEED_DP = 300f

    /** Past this travel a slow release closes; short of it, it opens again. */
    const val RELEASE_TRAVEL_DP = 36f

    // ---- the cover -------------------------------------------------------------

    /** The reference's edge-to-edge cover grows on `p` itself; its boxed styles grow late. */
    const val LATE_GROW_FROM = 0.7f

    /** A cover that grows late keeps its mini size until the sheet is this far open. */
    fun coverGrowth(p: Float, growLate: Boolean = false): Float =
        if (growLate) smoothstep01((p - LATE_GROW_FROM) / (1f - LATE_GROW_FROM)) else p.coerceIn(0f, 1f)

    /** ... and its middle eases out, so it is nearly there by the time it grows. */
    fun coverTravel(p: Float, growLate: Boolean = false): Float =
        if (growLate) 1f - (1f - p.coerceIn(0f, 1f)) * (1f - p.coerceIn(0f, 1f)) else p.coerceIn(0f, 1f)

    /** The size is a plain lerp of the two squares; the centre travels on its own curve. */
    fun coverRect(from: WfRect, to: WfRect, p: Float, growLate: Boolean = false): WfRect {
        val grow = coverGrowth(p, growLate)
        val travel = coverTravel(p, growLate)
        val w = lerpF(from.width, to.width, grow)
        val h = lerpF(from.height, to.height, grow)
        val cx = lerpF(from.centerX, to.centerX, travel)
        val cy = lerpF(from.centerY, to.centerY, travel)
        return WfRect.of(cx - w / 2f, cy - h / 2f, w, h)
    }

    /**
     * The cover flying from the open page into the lyrics header's thumbnail.
     *
     * The reference's header thumbnail is 60dp at 36dp from the left, 28dp below the status
     * bar, with a 12dp corner; a page's own progress drives the same straight lerp.
     */
    const val LYRICS_ART_DP = 60f
    // The page's own margin: the small cover sits on the same left line as the words, the
    // chips, the seek bar and the pill under them (v2.5.0).
    const val LYRICS_ART_X_DP = 24f
    const val LYRICS_ART_TOP_DP = 28f
    const val LYRICS_ART_RADIUS_DP = 12f

    fun lyricsArtRect(widthPx: Float, statusTopPx: Float, density: Float): WfRect {
        val size = LYRICS_ART_DP * density
        return WfRect.of(LYRICS_ART_X_DP * density, statusTopPx + LYRICS_ART_TOP_DP * density, size, size)
    }

    /**
     * The corner radius of the cover at a frame: it rounds with the size, so a cover still
     * travelling small keeps its thumbnail corners, and it reaches the header's 12dp as the
     * lyrics page opens.
     */
    fun coverRadiusDp(p: Float, pageProgress: Float, miniDp: Float, fullDp: Float, growLate: Boolean = false): Float {
        val grown = lerpF(miniDp, fullDp, coverGrowth(p, growLate))
        return lerpF(grown, LYRICS_ART_RADIUS_DP, pageProgress.coerceIn(0f, 1f))
    }

    /**
     * The mirror under the cover: from the cover's visible bottom edge down to where the
     * screen ends at full size, moving and shrinking with the cover.
     *
     * The reference tucks it 2px under the cover so no hairline of backdrop shows between
     * them, and lets it run to the bottom of the page by the time the sheet lands.
     */
    const val REFLECTION_TUCK_PX = 2f

    fun reflectionRect(cover: WfRect, fullCover: WfRect, screenHeightPx: Float, magnify: Float): WfRect {
        val below = ((screenHeightPx - fullCover.bottom) / fullCover.height.coerceAtLeast(1f))
            .coerceAtLeast(0f)
        val top = cover.bottom - REFLECTION_TUCK_PX
        val height = (cover.height * (below + (1f - magnify) / 2f) + REFLECTION_TUCK_PX)
            .coerceAtLeast(1f)
        return WfRect(cover.left, top, cover.right, top + height)
    }

    /** The mirror fades in over the last part of an open, and out quickly into the page header. */
    fun reflectionFade(p: Float, pageProgress: Float): Float =
        smoothstep01((p - 0.45f) / 0.5f) * (1f - smoothstep01(pageProgress / 0.45f))

    // ---- the paused cover ------------------------------------------------------

    /** Playing the cover is its own size; paused it settles 6% smaller (0.94), over 400ms. */
    const val PAUSE_SCALE = 0.94f

    fun pauseScale(playing: Boolean): Float = if (playing) 1f else PAUSE_SCALE

    // ---- the sides dissolve while the cover travels ----------------------------

    /**
     * The cover's sides dissolve into the backdrop while it is in the air: full at 28% of
     * the open, easing off from 55%, gone by 90%, and exactly 0 at both ends so the layer
     * is not offscreen at rest.
     */
    fun sideFade(p: Float): Float {
        if (p <= 0f || p >= 0.9f) return 0f
        val rise = smoothstep01(p / 0.28f)
        val fall = smoothstep01((p - 0.55f) / (0.9f - 0.55f))
        return rise * (1f - fall)
    }

    /** How much of the cover's width, at each side, [sideFade] erases at its fullest. */
    const val SIDE_FADE_FRACTION = 0.2f

    // ---- the four elements -----------------------------------------------------

    /**
     * The mini player's own geometry, in root pixels, from the card the bar measured.
     *
     * VeloMusic's bar: 10dp in from its left edge, a 44dp cover centred in its height, the
     * words 11dp after it, and the two keys at the right end (play 24dp, next 22dp, 8dp of
     * padding). The reference's 36dp keys sit 12dp in; the same rhythm, our own sizes.
     */
    fun miniParts(card: WfRect, density: Float): Map<MorphPart, WfRect> {
        val inset = 10f * density
        val coverSize = 44f * density
        val cover = WfRect.of(card.left + inset, card.centerY - coverSize / 2f, coverSize, coverSize)
        val nextCenter = card.right - 8f * density - 11f * density
        val playCenter = nextCenter - 8f * density - 12f * density - 12f * density
        val textLeft = cover.right + 11f * density
        val textRight = (playCenter - 12f * density).coerceAtLeast(textLeft + 10f * density)
        val text = WfRect(textLeft, card.centerY - 17f * density, textRight, card.centerY + 17f * density)
        fun key(centerX: Float, sizeDp: Float) = WfRect.of(
            centerX - sizeDp * density / 2f,
            card.centerY - sizeDp * density / 2f,
            sizeDp * density,
            sizeDp * density
        )
        return mapOf(
            MorphPart.COVER to cover,
            MorphPart.TEXT to text,
            MorphPart.PLAY to key(playCenter, 24f),
            MorphPart.NEXT to key(nextCenter, 22f),
            MorphPart.PREVIOUS to key(playCenter - 30f * density, 22f)
        )
    }

    /**
     * The open page's own geometry, in root pixels, from the layout it is about to be drawn
     * in: 24dp side padding, the square cover under the handle, the title row 22dp below it,
     * and the transport under the seek line. [coverSide] is the square the page gives it.
     */
    fun fullParts(
        widthPx: Float,
        heightPx: Float,
        density: Float,
        statusTopPx: Float,
        coverSidePx: Float,
        navBottomPx: Float
    ): Map<MorphPart, WfRect> {
        val pad = 24f * density
        val coverTop = statusTopPx + 36f * density
        val cover = WfRect.of((widthPx - coverSidePx) / 2f, coverTop, coverSidePx, coverSidePx)
        val titleTop = cover.bottom + 22f * density
        // Two lines of the 25sp title plus the artist line, which is the room the row takes
        // at its tallest; the flying block reads the same on both ends.
        val titleHeight = 76f * density
        val text = WfRect(pad, titleTop, widthPx - pad - 96f * density, titleTop + titleHeight)
        // The transport is the last thing above the bottom keys: 78dp play, 56dp sides.
        val keysBottom = heightPx - navBottomPx - 78f * density
        val transportTop = keysBottom - 78f * density
        val play = WfRect.of(widthPx / 2f - 39f * density, transportTop, 78f * density, 78f * density)
        val previous = WfRect.of(play.left - 20f * density - 56f * density, play.centerY - 28f * density, 56f * density, 56f * density)
        val next = WfRect.of(play.right + 20f * density, play.centerY - 28f * density, 56f * density, 56f * density)
        return mapOf(
            MorphPart.COVER to cover,
            MorphPart.TEXT to text,
            MorphPart.PLAY to play,
            MorphPart.PREVIOUS to previous,
            MorphPart.NEXT to next
        )
    }

    /** The reference's button fade: gone by halfway open, while it grows to its place. */
    fun partAlpha(p: Float): Float = (1f - p / 0.5f).coerceIn(0f, 1f)

    /** ... and its scale, growing with the sheet so the key arrives at its own size. */
    fun partGrow(p: Float): Float = 1f + p.coerceIn(0f, 1f)

    /**
     * A part's rectangle at a frame: the cover follows [coverRect], everything else is a
     * plain lerp of the two measured rectangles, which is the reference's own line for the
     * keys and the words.
     */
    fun partRect(
        part: MorphPart,
        mini: Map<MorphPart, WfRect>,
        full: Map<MorphPart, WfRect>,
        p: Float
    ): WfRect? {
        val a = mini[part] ?: return null
        val b = full[part] ?: return null
        if (part == MorphPart.COVER) return coverRect(a, b, p)
        return WfRect(
            lerpF(a.left, b.left, p.coerceIn(0f, 1f)),
            lerpF(a.top, b.top, p.coerceIn(0f, 1f)),
            lerpF(a.right, b.right, p.coerceIn(0f, 1f)),
            lerpF(a.bottom, b.bottom, p.coerceIn(0f, 1f))
        )
    }
}

/**
 * The lyric rows' follow-through, ported from the reference's `LyricsStagger`.
 *
 * When the list scrolls, a row below the active line holds back: each row one further down
 * lags a little more (55ms a row, up to nine), and every row then chases its place on a
 * critically damped spring solved exactly for the frame's own dt - so a fast scroll reads as
 * a wave of words settling, never as a jump, and a slow one reads as nothing at all.
 */
@Stable
class LyricsStagger(rowCount: Int) {

    private val lags = FloatArray(rowCount)
    private val velocities = FloatArray(rowCount)

    /** Plain numbers are not snapshot state: one tick tells the layers to redraw. */
    private val version = mutableIntStateOf(0)
    private val moving = mutableStateOf(false)

    var anchorRow = -1

    /** How far this row trails its place, in px; read it in a graphics layer only. */
    fun lagOf(row: Int): Float {
        version.intValue
        return if (row in lags.indices) lags[row] else 0f
    }

    fun observe() {
        version.intValue
    }

    /** The list just moved this row by [px]; it holds back by that much. */
    fun holdBack(row: Int, px: Float) {
        if (row !in lags.indices) return
        lags[row] += px
        version.intValue++
        moving.value = true
    }

    /** How much row [row]'s spring lags behind the active line's, in seconds. */
    fun lagSeconds(row: Int): Float =
        LAG_PER_ROW / 1000f * (row - anchorRow).coerceIn(1, MAX_ROWS)

    // Runs for as long as the page is open, asleep whenever every row is in place.
    suspend fun run() {
        while (true) {
            snapshotFlow { moving.value }.first { it }
            var lastNanos = 0L
            var still: Boolean
            do {
                still = withFrameNanos { now ->
                    val dt = if (lastNanos == 0L) 0.016f
                    else ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.064f)
                    lastNanos = now
                    step(dt).also { version.intValue++ }
                }
            } while (still || anyLag())
            moving.value = false
        }
    }

    // Each row chases its place on a critically damped spring, solved exactly so any frame
    // time is stable.
    private fun step(dt: Float): Boolean {
        var any = false
        for (row in lags.indices) {
            val lag = lags[row]
            val v = velocities[row]
            if (lag == 0f && v == 0f) continue
            val k = (row - anchorRow).coerceIn(1, MAX_ROWS)
            val omega = 1000f / (LAG_PER_ROW * k)
            val e = exp(-omega * dt)
            val tmp = (v + omega * lag) * dt
            val nextLag = (lag + tmp) * e
            val nextV = (v - omega * tmp) * e
            if (abs(nextLag) < 0.3f && abs(nextV) < 4f) {
                lags[row] = 0f
                velocities[row] = 0f
            } else {
                lags[row] = nextLag
                velocities[row] = nextV
                any = true
            }
        }
        return any
    }

    private fun anyLag(): Boolean = lags.any { it != 0f }

    companion object {
        /** How much more each row below the active line lags, per row of distance. */
        const val LAG_PER_ROW = 55f
        const val MAX_ROWS = 9
    }
}

/**
 * The two pages' own clock: how far the lyrics or the queue page has grown out of the
 * player, ported with the reference's springs and their release rules.
 */
object PageMotion {

    /** A page opening out of the player: a little give at the end so it lands. */
    fun openSpec(pace: Float = 1f) = spring<Float>(
        dampingRatio = 0.82f,
        stiffness = 230f * pace * pace,
        visibilityThreshold = 0.0005f
    )

    /** Closing back into the player: no bounce, it settles into its slot. */
    fun closeSpec(pace: Float = 1f) = spring<Float>(
        dampingRatio = 1f,
        stiffness = 280f * pace * pace,
        visibilityThreshold = 0.0005f
    )

    /** Switching from one page to the other under a header that stays put. */
    val SWITCH: Easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

    const val SWITCH_MS = 420

    /** A fling faster than this (progress per second) decides the direction alone. */
    const val FLING_DECIDES = 1.4f

    /** How far ahead a slow release is projected before picking a side. */
    const val RELEASE_PROJECTION_SEC = 0.14f

    /** Past this projected progress the page opens; short of it, it falls back. */
    const val OPEN_THRESHOLD = 0.38f

    /** The most fling speed handed to the spring. */
    const val MAX_CARRIED_VELOCITY = 4.5f

    /**
     * Whether a released page opens: a fast fling decides by its sign, a slow one by where
     * it would be 140ms further on.
     */
    fun opens(progress: Float, velocityPerSec: Float): Boolean {
        val projected = progress + velocityPerSec * RELEASE_PROJECTION_SEC
        return if (abs(velocityPerSec) > FLING_DECIDES) velocityPerSec > 0f
        else projected > OPEN_THRESHOLD
    }

    fun carriedVelocity(velocityPerSec: Float): Float =
        velocityPerSec.coerceIn(-MAX_CARRIED_VELOCITY, MAX_CARRIED_VELOCITY)

    /** The sheet's own settle for a finger let go of a held page (critically damped). */
    const val SETTLE_OMEGA = 8.94f
    const val MAX_SETTLE_OMEGA = 42f

    fun settleStiffness(remaining: Float, towardVelocity: Float): Float {
        val omega = maxOf(
            SETTLE_OMEGA,
            if (remaining > 0.0005f && towardVelocity > 0f) towardVelocity / remaining else 0f
        ).coerceAtMost(MAX_SETTLE_OMEGA)
        return omega * omega
    }

    fun settleSpec(remaining: Float, towardVelocity: Float) = spring<Float>(
        dampingRatio = 1f,
        stiffness = settleStiffness(remaining, towardVelocity)
    )

    /** The song page's crossfade to the next song, the reference's 280ms fade. */
    val SONG_SWAP_MS = 280

    /** ... and its breathing icon swap. */
    val ICON_SWAP_MS = 160
}

/** Animatable-typed alias so call sites do not repeat the vector type. */
typealias FloatAnim = androidx.compose.animation.core.Animatable<Float, AnimationVector1D>

/** The reflection's magnify, in px, from the paused scale, as the reference reads it. */
internal fun magnifyOf(pauseScale: Float): Float = pauseScale

/** A soft breathing phase for the cover's floating edge glow, over the sheet's own clock. */
internal fun glowPulse(seconds: Float, phase: Float = 0f): Float =
    (0.5f + 0.5f * sin((seconds * 0.6f + phase) * 2f * PI.toFloat())).coerceIn(0f, 1f)

/** Kept for the story's own clock: a smooth easing over seconds, like the reference's curves. */
internal fun easeOutCubic(t: Float): Float {
    val x = 1f - t.coerceIn(0f, 1f)
    return 1f - x * x * x
}

/** Distance a touch must travel before the sheet follows it, in dp (the reference's 8dp). */
internal const val SHEET_COMMIT_DP = 8f

/** A quick flick that closes the sheet even before it has travelled (900dp, 12dp). */
internal const val SHEET_CLOSE_FLICK_DP = 900f
internal const val SHEET_CLOSE_FLICK_TRAVEL_DP = 12f

/** The sheet's upward number for a spring is a ratio, so its own stillness is sqrt-based. */
internal fun springStillMs(stiffness: Float): Int =
    (4.6f / sqrt(stiffness) * 1000f).toInt()

/** Unused constants that belong to the same specification, kept for the tests' honesty. */
internal val SPRING_DEFAULT_DAMPING: Float = Spring.DampingRatioNoBouncy
