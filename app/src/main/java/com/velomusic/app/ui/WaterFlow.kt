package com.velomusic.app.ui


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
    // The reference's clock
    // ------------------------------------------------------------------------------------
    //
    // Every number below was measured off the listener's own reference recording
    // (`3701-e7c107be7b4d4612989dc357195e7260.mp4`: 590x1280, 29.97fps, one frame every
    // 33.33ms, 529 frames) rather than guessed:
    //
    //  - the opening: the mark rests in the middle for five frames (11-15, ~150ms), then
    //    crosses to the header over frames 15-24 (277ms). Its distance travelled frame by
    //    frame was 0, 7, 21, 53, 74, 86, 91, 97, 99, 100% - a soft start, a fast middle and
    //    a long, easing settle with **no overshoot at all**.
    //  - the expand: the cover grew from the bar's tile to the player's square over frames
    //    156-167 (395ms), at 0, 8, 37, 55, 71, 82, 87, 92, 95, 97, 100%.
    //  - the close: the same square shrank back into the bar over frames 229-236 (227ms),
    //    at 0, 13, 39, 61, 79, 89, 97, 100% - it leaves at once and spends its whole tail
    //    easing into the card.
    //
    // A cubic bezier was fitted to each sample set (least squares over the per-frame
    // values, the duration free). This is what makes the move read the way the listener
    // asked for: not "quicker" or "slower", but the same *shape* as the reference. The
    // springs this replaced reached 70% of the distance in 128ms and then crawled - fast at
    // the eye and slow to finish, which is what read as a snap.

    /** How long the big mark holds still in the middle before it starts to move. */
    const val OPENING_HOLD_MS = 150

    /** The mark's own flight, from the middle of the screen to the header's rectangle. */
    const val OPENING_FLIGHT_MS = 280

    /** The player growing out of the mini card. */
    const val OPEN_MS = 400

    /** The player shrinking back into the mini card. */
    const val CLOSE_MS = 240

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

    /** `cubic-bezier(0.518, 0.231, 0.105, 0.828)` - the opening's flight, 277ms. */
    fun flightProgress(progress: Float): Float =
        cubicBezier(0.518f, 0.231f, 0.105f, 0.828f, progress)

    /** `cubic-bezier(0.208, 0, 0.043, 0.997)` - the player opening, 395ms. */
    fun openProgress(progress: Float): Float =
        cubicBezier(0.208f, 0f, 0.043f, 0.997f, progress)

    /** `cubic-bezier(0.209, 0.003, 0.348, 0.876)` - the player closing, 227ms. */
    fun closeProgress(progress: Float): Float =
        cubicBezier(0.209f, 0.003f, 0.348f, 0.876f, progress)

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
