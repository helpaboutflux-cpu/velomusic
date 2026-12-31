package com.velomusic.app.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.compositionLocalOf
import kotlin.math.pow
import com.velomusic.app.data.FlowPace

/**
 * The pace the water flow moves run at, provided once at the root of the app.
 *
 * A composition local rather than a setting read at every call site: the settings row
 * writes it once, every move composed under it picks it up on its next frame, and the
 * player's opening, the mini bar's drag and the launch opening all follow the same number.
 */
val LocalFlowSpeed = compositionLocalOf { FlowPace.DEFAULT }

/**
 * A rectangle in root pixels.
 *
 * Plain Kotlin on purpose: every number behind the "water flow" moves is computed here, away
 * from any composable, so the interpolation, the corner radius and the hand-over between the
 * mini player and the full player can be checked in a unit test without a device
 * ([com.velomusic.app.V174Test]).
 */
data class WfRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val isEmpty: Boolean get() = width <= 0.5f || height <= 0.5f

    companion object {
        val Zero = WfRect(0f, 0f, 0f, 0f)

        fun of(left: Float, top: Float, width: Float, height: Float) =
            WfRect(left, top, left + width, top + height)
    }
}

/**
 * The maths of the two moves the listener named "water flow".
 *
 * 1. **The opening.** The mark sits big in the middle of the screen, then flows into the home
 *    header's real place - the header measures itself with `onGloballyPositioned`, so the
 *    destination is the widget's own rectangle, not a guess. The curve is a damped spring:
 *    it runs a little past the corner and settles, like water finding its level.
 * 2. **The player.** The mini player's own card - its `boundsInRoot` - grows into the whole
 *    screen while its small cover slides up into the full player's square, and the sheet
 *    shrinks back into the card when it closes. Every frame is a lerp between two measured
 *    rectangles, so a drag, a tap, an opening and a closing all run the same path backwards
 *    and forwards.
 */
object WaterFlow {

    /** The mini player's card radius, which is what the sheet starts as (VeloShapes.Bar). */
    const val CARD_RADIUS_DP = 24f

    /** The full player has square corners: the card melts into the page. */
    const val PLAYER_RADIUS_DP = 0f

    /** The mini cover's corner, and the big square's (MagazineSpec.COVER_RADIUS_DP). */
    const val COVER_RADIUS_DP = 10f
    const val PLAYER_COVER_RADIUS_DP = 26f

    // ------------------------------------------------------------------------------------
    // The clock, and the shape of the two moves
    // ------------------------------------------------------------------------------------
    //
    // The listener sent a capture of the animation the app should feel like, then checked the
    // Mochy-Music motion for its numbers: a low, quiet spring for the player and a long
    // geometric flight for the mark. What is below is that specification, not a fitted guess,
    // and 1.8.0 runs it as the 1.00x setting. The 설정 slider multiplies only the clock.
    //
    //  - the player grows and shrinks on `spring(dampingRatio = 0.96, stiffness = 80)`: almost
    //    no bounce at all, a soft tail that keeps moving for nearly a second;
    //  - the mark holds 150ms in the middle, then flies 660ms on
    //    `cubic-bezier(0.55, 0, 0.1, 1)` - a slow leave, a fast middle, a settle;
    //  - its size is not interpolated linearly but geometrically
    //    (`start * (end / start) ^ t`, on `cubic-bezier(0.45, 0, 0.1, 1)`), so the shrinking
    //    mark reads as moving away from the eye rather than flattening;
    //  - the home's own elements start rising 80ms after the flight begins and take 520ms to
    //    arrive, on `cubic-bezier(0.2, 0, 0, 1)`.

    /** How long the big mark holds still in the middle before it starts to move. */
    const val OPENING_HOLD_MS = 150

    /** The mark's own flight, from the middle of the screen to the header's rectangle. */
    const val OPENING_FLIGHT_MS = 660

    /** The home's elements begin to rise this long after the flight has started. */
    const val HOME_RISE_DELAY_MS = 80

    /** ... and take this long to arrive. */
    const val HOME_RISE_MS = 520

    /**
     * How close to the bar the player's spring has to get before it counts as arrived.
     *
     * Compose's default is 0.01 (one per cent of the move), which left the flying cover a
     * few pixels short when the overlay was already being put away. A ten-thousandth of the
     * move is invisible even on a 1440px tablet, so the cover lands on the mini player's
     * exact rectangle and only then does the real bar take over (v2.7.0).
     */
    const val PLAYER_VISIBILITY_THRESHOLD = 0.0001f

    /** The player's spring: a ratio just short of 1, so it settles without a visible bounce. */
    const val PLAYER_DAMPING = 0.96f

    /** The player's spring, as measured. The pace scales it by its square (see [playerStiffness]). */
    const val PLAYER_STIFFNESS = 80f

    /**
     * The spring constant for a pace.
     *
     * A spring's own frequency is the square root of its stiffness, so scaling the *squared*
     * pace makes the whole move - overshoot, settle time and tail - run at exactly the pace
     * chosen: 1.00x leaves the measured 80, 1.50x gives 180, 0.65x gives 33.8. Keeping the
     * damping ratio fixed is what keeps the character: fast is the same quiet move, sooner.
     */
    fun playerStiffness(speed: Float = 1f): Float {
        val pace = FlowPace.normalize(speed)
        return PLAYER_STIFFNESS * pace * pace
    }

    /**
     * About how long a spring of this shape keeps moving before it is visually at rest.
     *
     * Four time constants is the usual "settled" line (about 2% of the distance left). It is
     * what the settings page shows as 펼치기/닫기, since a spring has no duration of its own.
     */
    fun springSettleMs(
        damping: Float = PLAYER_DAMPING,
        stiffness: Float = PLAYER_STIFFNESS
    ): Int {
        if (damping <= 0f || stiffness <= 0f) return OPENING_FLIGHT_MS
        return (4.6f / (damping * kotlin.math.sqrt(stiffness)) * 1000f).toInt().coerceAtLeast(120)
    }

    /** The clock of one move under the listener's pace: the same for opening and closing. */
    fun openingHoldMs(speed: Float = 1f): Int = FlowPace.duration(OPENING_HOLD_MS, speed)

    /**
     * The least the mark stays still before it flies, whatever the page is doing (v2.14.4).
     *
     * The hold exists so the mark is *seen* resting before it moves; a page that is already
     * ready may cut the rest short, but not so short that the opening becomes a twitch.
     */
    fun openingMinHoldMs(speed: Float = 1f): Int =
        minOf(FlowPace.duration(OPENING_HOLD_MS, speed), MIN_HOLD_MS)

    /** How long the curtain takes to clear once the page under it has content. */
    const val CURTAIN_LIFT_MS = 240

    /** The shortest a hold may be, in real milliseconds: long enough to be seen. */
    const val MIN_HOLD_MS = 120

    fun openingFlightMs(speed: Float = 1f): Int = FlowPace.duration(OPENING_FLIGHT_MS, speed)

    /** The player's growth, expressed as the time its spring takes to settle at this pace. */
    fun openMs(speed: Float = 1f): Int = springSettleMs(PLAYER_DAMPING, playerStiffness(speed))

    /** The player's shrink: the same spring, so the same time. */
    fun closeMs(speed: Float = 1f): Int = openMs(speed)

    /**
     * A CSS-style cubic bezier: the easing curve of a move, `x` running 0..1 on the clock
     * and the result 0..1 on the distance.
     *
     * x is solved by Newton's method on the bezier's own x(t), then y(t) is read off, which
     * is how a browser's `cubic-bezier()` behaves - so the curves fitted to the reference
     * video are the curves this app runs, to the pixel.
     */
    fun cubicBezier(x1: Float, y1: Float, x2: Float, y2: Float, x: Float): Float {
        val px = clamp01(x)
        if (px <= 0f) return 0f
        if (px >= 1f) return 1f
        var t = px
        var i = 0
        while (i < 8) {
            val mt = 1f - t
            val xt = 3f * mt * mt * t * x1 + 3f * mt * t * t * x2 + t * t * t
            val dx = 3f * mt * mt * x1 + 6f * mt * t * (x2 - x1) + 3f * t * t * (1f - x2)
            if (dx < 1e-5f) break
            val next = (t - (xt - px) / dx).coerceIn(0f, 1f)
            if (kotlin.math.abs(next - t) < 1e-6f) {
                t = next
                break
            }
            t = next
            i++
        }
        val mt = 1f - t
        return 3f * mt * mt * t * y1 + 3f * mt * t * t * y2 + t * t * t
    }

    /** `cubic-bezier(0.55, 0, 0.1, 1)` - the mark's flight across the screen, 660ms. */
    fun flightProgress(progress: Float): Float =
        cubicBezier(0.55f, 0f, 0.1f, 1f, progress)

    /**
     * `cubic-bezier(0.45, 0, 0.1, 1)` - the mark's own size on the way.
     *
     * It runs on a curve of its own, a little ahead of the position: the mark shrinks into
     * the header's corner rather than arriving big and popping small at the end.
     */
    fun sizeProgress(progress: Float): Float =
        cubicBezier(0.45f, 0f, 0.1f, 1f, progress)

    /**
     * `cubic-bezier(0.2, 0, 0, 1)` over the window [HOME_RISE_DELAY_MS] .. delay + [HOME_RISE_MS]
     * of the flight: how far the home's own elements have risen into place.
     */
    fun homeProgress(progress: Float): Float {
        val elapsed = clamp01(progress) * OPENING_FLIGHT_MS
        val local = (elapsed - HOME_RISE_DELAY_MS) / HOME_RISE_MS.toFloat()
        return cubicBezier(0.2f, 0f, 0f, 1f, local)
    }

    /**
     * A size that changes by a ratio rather than by a difference.
     *
     * A mark shrinking from 160dp to 38dp linearly loses most of its size in the first half
     * and then crawls, which reads as flattening. Growing it by the same *factor* each frame
     * is what a thing moving away from the eye does: at halfway it is the geometric mean of
     * the two sizes, sqrt(160 * 38) = 78dp, not their average, 99dp.
     */
    fun geometric(from: Float, to: Float, t: Float): Float {
        if (from <= 0f || to <= 0f) return lerp(from, to, clamp01(t))
        return from * (to / from).pow(clamp01(t))
    }

    /**
     * The mark's rectangle on one frame of the flight: its centre moves on [flightProgress],
     * its side on [sizeProgress] through [geometric]. Pure, so the whole opening can be
     * checked without a screen.
     */
    fun flightRect(from: WfRect, to: WfRect, progress: Float): WfRect {
        val t = flightProgress(progress)
        val size = geometric(from.width, to.width, sizeProgress(progress))
        val cx = lerp(from.centerX, to.centerX, t)
        val cy = lerp(from.centerY, to.centerY, t)
        return WfRect.of(cx - size / 2f, cy - size / 2f, size, size)
    }

    fun clamp01(value: Float): Float = when {
        value.isNaN() -> 0f
        value < 0f -> 0f
        value > 1f -> 1f
        else -> value
    }

    fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t

    /** A rectangle between two measured ones. `t` is not clamped: a spring may overshoot. */
    fun lerpRect(from: WfRect, to: WfRect, t: Float): WfRect = WfRect(
        left = lerp(from.left, to.left, t),
        top = lerp(from.top, to.top, t),
        right = lerp(from.right, to.right, t),
        bottom = lerp(from.bottom, to.bottom, t)
    )

    /** Hermite's smoothstep: 0 below the first edge, 1 above the second, S-shaped between. */
    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x < edge0) 0f else 1f
        val t = clamp01((x - edge0) / (edge1 - edge0))
        return t * t * (3f - 2f * t)
    }

    /** The curtain behind the mark: it is gone by the time the mark has nearly landed. */
    fun curtainAlpha(progress: Float): Float =
        1f - smoothstep(0.10f, 0.92f, flightProgress(progress))

    /** Where the big mark starts: the middle of the screen, the way the reference opens. */
    fun openingMarkRect(widthPx: Float, heightPx: Float, markPx: Float): WfRect = WfRect.of(
        left = (widthPx - markPx) / 2f,
        top = heightPx * 0.47f - markPx / 2f,
        width = markPx,
        height = markPx
    )

    // ------------------------------------------------------------------------------------
    // The player's card
    // ------------------------------------------------------------------------------------

    /** The card's corner: the mini bar's 24dp melts to the full page's square corner. */
    fun containerRadiusDp(t: Float): Float =
        lerp(CARD_RADIUS_DP, PLAYER_RADIUS_DP, clamp01(t))

    /** The cover's corner: the small tile's 10dp opens to the big square's 26dp. */
    fun coverRadiusDp(t: Float): Float =
        lerp(COVER_RADIUS_DP, PLAYER_COVER_RADIUS_DP, clamp01(t))

    /** The glass of the mini card, for the first moment of the move (it is the same bar). */
    fun glassAlpha(t: Float): Float = 1f - smoothstep(0.05f, 0.42f, t)

    /** The blurred album field that fills the sheet: in almost as soon as the card moves. */
    fun backdropAlpha(t: Float): Float = smoothstep(0f, 0.32f, t)

    /**
     * The bar's own frosted glass as the player comes down, and as it grows (v2.9.1).
     *
     * The bar only becomes visible once the sheet's card has shrunk past it, which is the
     * last third of the collapse - so a blur that came in over the final tenth arrived as a
     * single step: the listener saw the bar turn from flat to frosted. The fade now runs
     * across the whole stretch the bar is on screen (1 at the bar, 0 by the time the card
     * has left the bar behind), and the pull's own progress drives it, so the glass is
     * already partly there the moment the card thins and no frame carries a jump.
     */
    fun barGlassIn(t: Float): Float = 1f - smoothstep(0.02f, 0.62f, t)

    /**
     * How present the mini player is while the player is open (v2.10.0).
     *
     * The bar stays composed for the whole move so its glass and its backdrop blur are
     * already there when the card comes down; this is what fades the bar itself in, across
     * the stretch where it is visible behind the shrinking card, so no frame carries a step.
     */
    fun barPresence(t: Float): Float = 1f - smoothstep(0.10f, 0.55f, t)

    /** The mini player's words ride the growing card, then hand over to the player's. */
    fun miniLayerAlpha(t: Float): Float = 1f - smoothstep(0.42f, 0.66f, t)

    /**
     * How much of the player's own dark base the card still carries (v2.6.0).
     *
     * 1 is the player's surface, 0 the app's. The card's fill blends between them on the
     * same clock as everything else, so a light app with a dark player dissolves from dark
     * to light instead of switching on the last frame (the collapse the listener kept
     * seeing as a cut).
     */
    fun playerSurfaceBlend(t: Float): Float = smoothstep(0f, 1f, clamp01(t))

    /**
     * The bar's own row inside the landing card: gone until the card is nearly the bar,
     * then drawn in over the last stretch. The full page's keys have already left by 0.45,
     * so the two rows never share the screen.
     */
    fun miniRowAlpha(t: Float): Float = 1f - smoothstep(0.02f, 0.45f, t)

    /**
     * The bar's own solid surface under the glass, as the card comes down.
     *
     * The blurred artwork and the glass are for the flight, but the card has to land as the
     * mini player the listener knows - a light card with dark words - or the last frames
     * read as a grey box over the home that suddenly turns white (v2.0.2).
     */
    fun miniSurfaceAlpha(t: Float): Float = 1f - smoothstep(0.02f, 0.30f, t)

    /** How far the flying words and keys have taken the mini player's own ink. */
    fun miniInk(t: Float): Float = 1f - smoothstep(0f, 0.26f, t)

    /** The glass chips behind the keys are the flight's; the bar's keys have none. */
    fun keyChipAlpha(t: Float): Float = smoothstep(0.10f, 0.38f, t)

    /**
     * The previous key is the page's alone: the bar has play and next, so the third key
     * leaves early instead of arriving as a button the bar does not have (v2.0.2).
     */
    fun previousKeyAlpha(t: Float): Float = smoothstep(0.10f, 0.34f, t)

    /**
     * The player's own title, seek, transport and keys (v2.6.0).
     *
     * They arrive with the page as it opens and let go early as it comes down: by 0.45 the
     * card is on its way and the full controls have faded, which leaves the middle of the
     * move to the cover alone. The bar's own row then appears underneath it - nothing is
     * ever dragged from one layout to the other.
     */
    fun fullLayerAlpha(t: Float): Float = smoothstep(0.45f, 0.75f, t)

    /**
     * How far the words and the keys have travelled from the page to the bar.
     *
     * 0 is the bar's own place and 1 is the page's, so the same number is read the same
     * way on the way up and on the way down. They hold the page's place until the page has
     * faded (`0.62`) and only then travel, which is what makes the last part of a collapse
     * one continuous move instead of a title that disappears in the middle and reappears
     * at the bottom (v2.5.0).
     */
    fun partTravel(t: Float): Float = smoothstep(0.06f, 0.62f, t)

    /**
     * The words' and keys' own ink, the exact complement of the page's fade.
     *
     * The two hands over where the page's title was: at `0.50` the page is gone and the
     * flying words are whole, at `0.90` the flying words are gone and the page is whole,
     * with both drawn on the same rectangle in between. The last tenth fades them out as
     * the real bar's own row fades in, so nothing is ever drawn twice at full strength.
     */
    fun partAlpha(t: Float): Float =
        (1f - fullLayerAlpha(t)) * smoothstep(0.02f, 0.12f, t)

    /** The player's content rises the last few points into place as the sheet lands. */
    fun fullLayerRise(t: Float, heightPx: Float): Float =
        (1f - clamp01(t)) * heightPx * 0.05f

    /** The sheet has landed; from here the player's own layout is the truth. */
    const val LANDED = 0.999f

    /**
     * The player's own cover is drawn only once the sheet has landed - while the move is
     * running, the flying cover *is* the cover. At both ends the two rectangles are the same
     * rectangle (the small tile, the big square), so the swap cannot be seen.
     */
    fun fullCoverAlpha(t: Float): Float = if (t >= LANDED) 1f else 0f

    // ---- v2.15.22: the hand-over at the foot of the move (the mini player's return) ------
    //
    // Closing the player left the overlay's card sitting on the bar with its flat surface
    // still opaque (miniSurfaceAlpha is 1 below 0.02) and then the whole overlay was removed
    // in one frame - "탁 바뀌는게 보여": the bar's frosted blur and its cover arrived in a
    // single step, and the flying cover vanished a frame before the bar's own tile showed.
    // The last stretch of the move is now one cross-fade between the overlay's card and the
    // real mini player: the card's own pieces fade out over [0, HANDOVER_FLOW] and the bar
    // (its glass, its backdrop blur and its row) fades in on exactly the complement, both
    // on the soft-start long-settle curve. The cover swaps over a shorter span of its own
    // ([COVER_HANDOVER_FLOW]) while the flying cover is already within a few per cent of the
    // bar's tile, so no frame is ever without a cover and no frame snaps.

    /** The progress span over which the card hands over to the real mini player. */
    const val HANDOVER_FLOW = 0.22f

    /** The shorter span the flying cover and the bar's own tile cross-fade over. */
    const val COVER_HANDOVER_FLOW = 0.05f

    /** Soft start, long settle: the curve of the roll, the style sheet and the hand-over. */
    val HANDOVER_EASE: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    private fun handover(x: Float): Float = HANDOVER_EASE.transform(clamp01(x))

    /** The overlay card's own alpha at [t]: 0 at the bar, 1 once the card has left it behind. */
    fun playerHandover(t: Float): Float = handover(t / HANDOVER_FLOW)

    /** The real mini player's alpha at [t]: the exact complement of [playerHandover]. */
    fun miniBarHandover(t: Float): Float = 1f - playerHandover(t)

    /** The flying cover's alpha at [t] near the bar: fades out as the bar's own tile fades in. */
    fun flyingCoverHandover(t: Float): Float = handover(t / COVER_HANDOVER_FLOW)

    /** The real mini player's tile alpha at [t]: the exact complement of [flyingCoverHandover]. */
    fun miniTileHandover(t: Float): Float = 1f - flyingCoverHandover(t)

    /**
     * How much the mini player's own row has to grow to fill the card at this frame.
     *
     * The card grows far more in height than in width (the bar is a strip, the page is a
     * page), so neither ratio alone describes it: the row's scale is the geometric mean of
     * the two, which is the scale at which the row's *area* fills the card's. It stays at 1
     * when nothing has been measured, and the row is clipped by the card whatever it is.
     */
    fun miniRowScale(container: WfRect, mini: WfRect): Float {
        if (mini.width <= 0.5f || mini.height <= 0.5f) return 1f
        if (container.width <= 0f || container.height <= 0f) return 1f
        val across = container.width / mini.width
        val down = container.height / mini.height
        return kotlin.math.sqrt(across * down).coerceIn(1f, 2.4f)
    }

    /**
     * The cover's own clock: the sheet's, all the way to the end.
     *
     * It used to run 12% ahead, so the cover reached its final square at 0.88 while the
     * spring still had a long, quiet tail to run - the listener saw the growth stop at
     * around 90% and then nothing until the overlay went away. Now the cover keeps moving
     * on the same spring to the last frame, and lands exactly on the player's own cover
     * rectangle (v2.7.0).
     */
    fun coverProgress(t: Float): Float = clamp01(t)

    /**
     * The mini player's card rectangle, for the frames before the bar has ever measured
     * itself (a queue restored from the service on a cold start can open the player straight
     * away). It is the bar's documented place: 14dp side margins, above the tab bar.
     */
    fun fallbackCard(widthPx: Float, heightPx: Float, density: Float, bottomInsetPx: Float): WfRect {
        val margin = 14f * density
        val height = 62f * density
        val nav = 64f * density
        val bottom = heightPx - bottomInsetPx - 10f * density - nav - 9f * density
        return WfRect(margin, bottom - height, widthPx - margin, bottom)
    }

    /** The small cover inside that fallback bar. */
    fun fallbackCover(card: WfRect, density: Float): WfRect {
        // The bar's own row: 12dp of side padding, then the 44dp tile, centred in the card -
        // the same numbers MiniPlayer lays out, so a bar that was never measured still lands
        // the flying cover on the picture (v2.9.1).
        val inset = 12f * density
        val size = 44f * density
        return WfRect.of(
            left = card.left + inset,
            top = card.centerY - size / 2f,
            width = size,
            height = size
        )
    }
}

/**
 * The last rectangles the floating bars reported about themselves, in root pixels.
 *
 * They are remembered across composition because the mini player is out of the composition
 * the moment the player opens - the sheet still has to know where the bar it came from was.
 * Written by [MiniPlayer] and the tablet bar, read by [PlayerOverlay]; both hand over the
 * newest measured values, so the move always starts at the card the listener tapped.
 */
object FlowBounds {
    @Volatile
    var miniCard: WfRect? = null

    @Volatile
    var miniCover: WfRect? = null

    /** The home header's mark, the corner the opening's logo settles into. */
    @Volatile
    var headerLogo: WfRect? = null

    fun resetForTest() {
        miniCard = null
        miniCover = null
        headerLogo = null
    }
}
