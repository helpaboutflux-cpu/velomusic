package com.velomusic.app.ui

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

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

    /** How long the big mark holds before it starts to move, as a share of the opening. */
    const val OPENING_HOLD = 0.20f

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

    /**
     * A damped spring from 0 to 1, normalised so it lands on exactly 1 at the end.
     *
     * It is a real second-order response (not a polynomial ease), which is why the mark runs
     * slightly past its corner - about 6% of the way - and then settles. A spring that never
     * overshoots reads as a slide; the overshoot is what makes it read as water.
     */
    fun spring(x: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        val damping = 6.2f
        val omega = 7.0f
        val raw = 1f - exp(-damping * x) * (cos(omega * x) + (damping / omega) * sin(omega * x))
        val end = 1f - exp(-damping) * (cos(omega) + (damping / omega) * sin(omega))
        return if (end <= 0f) 1f else (raw / end).coerceIn(0f, 1.12f)
    }

    /**
     * The opening's own clock: the mark holds still at the centre for [OPENING_HOLD] of the
     * launch, then flows to the header with the spring above.
     */
    fun flightProgress(progress: Float): Float {
        val p = clamp01(progress)
        if (p <= OPENING_HOLD) return 0f
        return spring((p - OPENING_HOLD) / (1f - OPENING_HOLD))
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

    /** The mini player's words ride the growing card, then hand over to the player's. */
    fun miniLayerAlpha(t: Float): Float = 1f - smoothstep(0.42f, 0.66f, t)

    /** The player's own title, seek and transport: they arrive with the full page. */
    fun fullLayerAlpha(t: Float): Float = smoothstep(0.50f, 0.90f, t)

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
     * The cover lands a little before the sheet does.
     *
     * It is the thing the eye follows, and a cover still sliding while the page around it
     * has already settled reads as a mistake - so the cover's own clock runs a touch ahead,
     * and from then on it sits exactly where the player's layout puts it.
     */
    fun coverProgress(t: Float): Float = clamp01(t / 0.88f)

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
        val inset = 10f * density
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
