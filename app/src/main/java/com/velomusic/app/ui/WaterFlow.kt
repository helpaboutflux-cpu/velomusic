package com.velomusic.app.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.compositionLocalOf
import kotlin.math.abs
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

    /**
     * The player's move at [speed] (v2.15.24).
     *
     * Until v2.15.23 the card grew on `spring(dampingRatio = 0.96, stiffness = 80)`: a long
     * tail that kept creeping for nearly a second, which the listener read as slow and
     * awkward. The card's shape now runs a plain 420ms tween on [PLAYER_FLOW_EASE], and the
     * pace divides that time like every other tween in the app (see [playerFlowMs]).
     */
    fun openMs(speed: Float = 1f): Int = playerFlowMs(speed, 1f)

    /** The player's shrink: the same move, so the same time. */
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

    // ------------------------------------------------------------------------------------
    // v2.15.24: a physical morph, not a fade
    // ------------------------------------------------------------------------------------
    //
    // The listener watched v2.15.23 open and close and said "애니메이션이 너무 어색해", then
    // "페이드 자체도 너무 어색해", and finally "앨범 커버 크기를 조절해서 마지막에 탁 바뀌지 않게
    // 해줘 닫을때부터 크기를 조절하면서 닫는거야". The shape of the move is now:
    //
    //  - one 420ms tween on `cubic-bezier(0.22, 1, 0.36, 1)` - a crisp leave and a long
    //    settle - drives the card's rectangle, corner, the cover and the floating dock;
    //  - the card is OPAQUE the whole way: its own alpha only crosses 0 -> 1 inside the first
    //    0.04 (the single frame the real mini player hands over to it);
    //  - the frosted glass tint and the one baked blurred album field stay on the card from
    //    the very first closing frame, so the bar's glass is already there on the way down;
    //  - the cover is ONE opaque picture (ContentScale.Crop) that follows a plain continuous
    //    lerp from the mini tile to its landing rectangle: no cross-fade, no late snap;
    //  - the bar's row leaves inside 0 -> 0.12 and the page's controls enter over 0.15 -> 0.50
    //    rising 16dp into place - the two never share a frame;
    //  - the floating dock slides down off the screen and the page behind dims at most 0.25.

    /** The player's own move at 1.00x (v2.15.24): 420ms - crisp, not a slow crawl. */
    const val PLAYER_FLOW_MS = 420

    /** Soft leave with a long settle (`cubic-bezier(0.22, 1, 0.36, 1)`): the card's opening curve. */
    val PLAYER_FLOW_EASE: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /**
     * The closing move's own curve (v2.15.31): `cubic-bezier(0.25, 0.55, 0.40, 1)`.
     *
     * The listener on v2.15.30: "열때는 괜찮은거 같은데 닫을때 접힌 플레이어의 요소 위치보다 더 가
     * 안맞고 마지막에 페이드로 바껴". The opening curve (0.22, 1, 0.36, 1) is a steep ease-out:
     * run to 0 it dropped p below 0.04 (the hand-over fade) in the first ~160ms and kept the
     * sheet there for the remaining 60% of the close - a long ghost fade. The close now runs
     * its own balanced, decelerating curve: p(0.4) is still 0.256 (the card is visibly still
     * travelling at 40% of the clock, a step of 0.097 per 0.1 of time), the last tenth moves
     * only 0.0045, and p stays under 0.005 for 10.6% of the clock (44ms at 420ms) instead of
     * 32% before. V21531Test pins and prints the samples.
     */
    val CLOSE_FLOW_EASE: Easing = CubicBezierEasing(0.25f, 0.55f, 0.4f, 1f)

    /**
     * How long the player's move runs at [speed] with [remaining] of the way still to go.
     *
     * A move interrupted part way (a close while it is still opening, a drag let go half
     * way) only spends the time that is left, so a reversal never restarts a full 420ms
     * from a card that is already nearly there.
     */
    fun playerFlowMs(speed: Float = 1f, remaining: Float = 1f): Int {
        val full = FlowPace.duration(PLAYER_FLOW_MS, speed)
        val left = clamp01(remaining).coerceAtLeast(0.08f)
        return kotlin.math.round(full * left).toInt().coerceAtLeast(1)
    }

    /**
     * The closing move's own value p at clock fraction [x] (v2.15.31).
     *
     * Opening runs `animateTo(1f, tween(easing = PLAYER_FLOW_EASE))` -> p = E(x), a fast
     * leave and a long settle onto the page. Closing runs a tween to 0 with [CLOSE_FLOW_EASE]
     * -> p = 1 - C(x): a balanced decelerating fold where p(0.4) is still 0.256, the card
     * keeps travelling physically all the way down, and the hand-over fade zone (p < 0.005)
     * lasts only the final 10.6% of the clock. This is the exact value Compose's tween writes
     * on the way down; V21531Test pins and prints its samples.
     */
    fun closeProgress(x: Float): Float = 1f - CLOSE_FLOW_EASE.transform(clamp01(x))

    /**
     * The card's own opacity (v2.15.24): 0 at the very bar, 1 from [CARD_HANDOVER_FLOW] on.
     *
     * v2.15.31: the hand-over is now a single end-frame crossing (0.005 of the move, about
     * one frame at 420ms) instead of the first 0.04. With the old close curve that 0.04 window
     * was entered 160ms before the end and the real bar's row sat faded over the almost-landed
     * card for the rest of the close - the listener's "마지막에 페이드로 바뀜".
     */
    const val CARD_HANDOVER_FLOW = 0.005f

    fun cardAlpha(t: Float): Float = smoothstep(0f, CARD_HANDOVER_FLOW, t)

    /**
     * The frosted glass tint's own opacity over the blurred field (v2.15.24): 0.78 on the
     * dark canvas, 0.88 on the light one. High enough that words behind the card could never
     * be read through it, low enough that the blurred album hue still glows underneath.
     */
    const val GLASS_TINT_DARK = 0.78f
    const val GLASS_TINT_LIGHT = 0.88f

    /**
     * The glass tint is on for the whole move (v2.15.24): the bar's frosted surface is
     * already there on the first closing frame and stays under the page on the way up.
     */
    fun glassAlpha(t: Float): Float = 1f

    // ---- v2.15.27: Mochy-Music's sheet backdrop (clean-room) -----------------------------
    //
    // In Mochy-Music the blurred album stays up for the whole move at a slightly larger
    // zoom and settles to 1.00 as the sheet lands (its SheetBackdrop: scale 1.10 - 0.10 * p),
    // and its veil is solid by 18% of the open on FastOutSlowIn. The card's blurred field now
    // breathes the same way instead of sitting still behind the flight.

    /** How far the blurred album field is zoomed at the bar: it settles to 1.00 as the sheet lands. */
    const val BACKDROP_SCALE_FROM = 1.10f

    /** The backdrop over the opening sheet is solid from this progress on (Mochy: 0.18). */
    const val BACKDROP_SOLID_AT = 0.18f

    fun backdropScale(t: Float): Float = lerp(BACKDROP_SCALE_FROM, 1f, clamp01(t))

    /**
     * The one blurred album field layer: solid over the opaque base by 18% (FastOutSlowIn).
     *
     * v2.15.32: the wash also SETTLES BACK OUT below 18% - it is 0 at the bar and only grows
     * once the card has left it ([BACKDROP_WASH_START] .. [BACKDROP_SOLID_AT]). Before, the
     * wash was still ~30% at p = 0.05 and cleared over the last two frames of a close, so the
     * folding card sat grey and turned white only at the hand-over (the listener's "닫을때
     * 마지막에 탁"). Now the card's last frames are already the bar's plain frost.
     */
    fun backdropAlpha(t: Float): Float {
        val x = clamp01(t)
        val rise = cubicBezier(0.4f, 0f, 0.2f, 1f, clamp01(x / BACKDROP_SOLID_AT))
        return rise * smoothstep(BACKDROP_WASH_START, BACKDROP_SOLID_AT, x)
    }

    /** Below this progress the album wash has fully receded: the card is the bar's own frost. */
    const val BACKDROP_WASH_START = 0.04f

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

    // ---- v2.15.27: Mochy-Music's morphing cluster (clean-room) ---------------------------
    //
    // The listener's capture of v2.15.26 (f_55.jpg) showed what the old two-row hand-over
    // left behind: the bar's row vanished at 0.10, and from 0.25 the open page - its opaque
    // field and its own controls - was already drawn underneath the still-travelling cover.
    // Mochy-Music never does that. Its MiniSongInfo and MiniPlayerButton are the SAME
    // elements from the pill to the open player: each is placed at the lerp of its mini and
    // full rectangles every frame, the buttons grow (1 + p) as they travel, and the whole
    // mini cluster fades out over the first half of the open (alpha = 1 - p / 0.5). The open
    // page's own controls are a separate layer that fades in later ((p - 0.25) / 0.60), so
    // the two never show up at two different places at once.

    /** The mini cluster (words + play / next keys) is fully gone at half open (Mochy: 0.5). */
    const val MINI_CLUSTER_FADE_END = 0.5f

    /** The mini cluster's own opacity at [t]: 1 at the bar, 0 from half open on. */
    fun miniInfoAlpha(t: Float): Float =
        (1f - clamp01(t) / MINI_CLUSTER_FADE_END).coerceIn(0f, 1f)

    /** The mini cluster's keys share the same fade (Mochy: 1 - p / 0.5). */
    fun miniButtonAlpha(t: Float): Float = miniInfoAlpha(t)

    /** The keys grow with the sheet as they travel (Mochy: scale = 1 + p, about their centre). */
    fun miniButtonScale(t: Float): Float = 1f + clamp01(t)

    /**
     * The mini player's words and keys (v2.15.27): the same window as the morphing cluster,
     * gone by half open - they travel to the page's own place while they fade instead of
     * disappearing at the bar.
     */
    fun miniLayerAlpha(t: Float): Float = miniInfoAlpha(t)

    /**
     * The mini player's row geometry inside its measured card, in root pixels: the bar's
     * own layout (12dp inset, 44dp tile, 12dp gap, a 40dp play key and a 40dp next key at
     * the right end) - the same numbers MiniPlayerRow lays out, so the morphing cluster
     * starts on the exact pixels of the real bar.
     */
    fun miniTextRect(card: WfRect, density: Float): WfRect {
        val inset = 12f * density
        val tile = 44f * density
        val gap = 12f * density
        val key = 40f * density
        val left = card.left + inset + tile + gap
        val width = (card.width - inset * 2f - tile - gap - key * 2f).coerceAtLeast(1f)
        val height = 40f * density
        return WfRect.of(left, card.centerY - height / 2f, width, height)
    }

    /** The centre of the bar's play key, inside its measured card. */
    fun miniPlayCenterX(card: WfRect, density: Float): Float = card.right - 12f * density - 40f * density - 20f * density

    /** The centre of the bar's next key, inside its measured card. */
    fun miniNextCenterX(card: WfRect, density: Float): Float = card.right - 12f * density - 20f * density

    /**
     * Where the flying words sit at [p]: a lerp of the mini text block's and the page title
     * block's left, top and width; the block keeps the mini row's height (Mochy's
     * MiniSongInfo: textX / textY / textW lerped on p, height fixed to the pill's).
     */
    fun clusterTextRect(mini: WfRect, full: WfRect, p: Float): WfRect {
        val t = clamp01(p)
        return WfRect.of(
            left = lerp(mini.left, full.left, t),
            top = lerp(mini.top, full.top, t),
            width = lerp(mini.width, full.width, t),
            height = mini.height
        )
    }

    // ---- v2.15.28: the title never sits under the flying cover ---------------------------
    //
    // The listener's capture of v2.15.27 (work/_vid_5648/f_15.jpg, f_39.jpg) showed the cover
    // eating the title mid-flight: the words travelled back toward the bar's own block while
    // the cover (which grows far faster to the right) swept over them, leaving "...tmas Is
    // You" sticking out from behind the picture. f_14.jpg showed the same one moment before
    // landing: the open page's own title block sat at full ink while the cover's bottom edge
    // was still crossing it. The rule is now geometric, and the same functions the screen
    // draws with are the ones V21528Test checks:
    //
    //  - the morphing mini title is pushed ahead of the cover: its left edge never sits left
    //    of cover.right + 12dp ([clusterTitleRect]), so the two rectangles share no pixel;
    //  - the mini cluster (title and the play / next keys) leaves inside the first 22% of the
    //    move ([morphExit]), so none of the bar's row is left floating in the wash;
    //  - the open page's own title block is shown only once the cover has cleared it
    //    ([pageTitleReveal]): 0 while the cover still touches the block (plus 12dp of air),
    //    then eased in over the rest of the move to the landing.

    /** Air kept between the flying cover and any title it passes (dp). */
    const val TITLE_COVER_GAP_DP = 12f

    /** The morphing mini cluster is gone by this much of the open (v2.15.28). */
    const val MORPH_EXIT_END = 0.22f

    /**
     * The mini cluster's own exit as the cover starts to grow: 1 at the bar, 0 from
     * [MORPH_EXIT_END] on. It is the gate multiplied onto [miniInfoAlpha] /
     * [miniButtonAlpha] on the screen - the cluster leaves together, before the cover can
     * reach any of it.
     */
    fun morphExit(t: Float): Float = 1f - smoothstep(0f, MORPH_EXIT_END, clamp01(t))

    /** True when the two rectangles share at least one pixel of area (touching edges do not count). */
    fun rectsOverlap(a: WfRect, b: WfRect): Boolean =
        a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top

    /** [rect] grown by [gap] on every side. */
    fun growRect(rect: WfRect, gap: Float): WfRect =
        WfRect(rect.left - gap, rect.top - gap, rect.right + gap, rect.bottom + gap)

    /**
     * The flying title's rectangle (v2.15.28): its travelling block [base] (what
     * [clusterTextRect] gives) pushed to the right of [cover] with [gapPx] of air and cut
     * off at its own travelling right edge, so it can never lie under the picture. At p = 0
     * the cover's right edge plus the same 12dp is the bar's own text left, so the title
     * starts on the real bar's pixels and is only pushed as the cover grows.
     */
    fun clusterTitleRect(base: WfRect, cover: WfRect, gapPx: Float): WfRect {
        val left = maxOf(base.left, cover.right + gapPx)
        val right = maxOf(left, base.right)
        return WfRect(left, base.top, right, base.bottom)
    }

    /**
     * The last progress at which the cover ([coverFrom] -> [coverTo], a plain lerpRect) still
     * overlaps [rect] grown by [gapPx]; 0 when it never does.
     *
     * Every cover edge is linear in p, so the stretch where the cover touches the rectangle
     * is one interval of p: each of the four overlap inequalities clips it from one side,
     * and its upper end is the progress from which the cover has cleared the rectangle for
     * good. Nothing is sampled - the number is exact for any device.
     */
    fun coverClearProgress(coverFrom: WfRect, coverTo: WfRect, rect: WfRect, gapPx: Float): Float {
        val g = growRect(rect, gapPx)
        var lo = 0f
        var hi = 1f
        // Edge a(p) = a0 + d*p must stay below (or above) bound.
        fun below(a0: Float, a1: Float, bound: Float): Boolean {
            val d = a1 - a0
            if (d == 0f) return a0 < bound
            val cut = (bound - a0) / d
            if (d > 0f) { if (cut < hi) hi = cut } else { if (cut > lo) lo = cut }
            return lo < hi
        }
        fun above(a0: Float, a1: Float, bound: Float): Boolean {
            val d = a1 - a0
            if (d == 0f) return a0 > bound
            val cut = (bound - a0) / d
            if (d > 0f) { if (cut > lo) lo = cut } else { if (cut < hi) hi = cut }
            return lo < hi
        }
        // Overlap: cover.left < g.right, cover.right > g.left, cover.top < g.bottom, cover.bottom > g.top.
        if (!below(coverFrom.left, coverTo.left, g.right)) return 0f
        if (!above(coverFrom.right, coverTo.right, g.left)) return 0f
        if (!below(coverFrom.top, coverTo.top, g.bottom)) return 0f
        if (!above(coverFrom.bottom, coverTo.bottom, g.top)) return 0f
        if (lo >= hi || hi <= 0f) return 0f
        return hi.coerceIn(0f, 1f)
    }

    /**
     * How visible the open page's own title block may be at [p] (v2.15.28).
     *
     * 0 while the flying cover still touches the block ([coverClearProgress] with [gapPx]
     * of air), then an ease from the progress at which the cover has cleared it to the
     * landing, so the page's title fades in under the landing artwork and is never sliced by
     * the cover's edge (f_14.jpg). 1 when the cover never touches the block at all.
     */
    fun pageTitleReveal(p: Float, coverFrom: WfRect, coverTo: WfRect, title: WfRect, gapPx: Float): Float {
        val t = clamp01(p)
        val clear = coverClearProgress(coverFrom, coverTo, title, gapPx)
        if (clear <= 0f) return 1f
        val span = ((1f - clear) * 0.9f).coerceAtLeast(0.0001f)
        return smoothstep(clear, clear + span, t)
    }

    // ---- v2.15.28: the card's wash while in flight ----------------------------------------
    //
    // f_15.jpg / f_39.jpg also showed the right half of the growing card as a flat dark
    // brown box: the blurred album field WAS under it (backdropAlpha is 1 from 0.18) but the
    // glass frost above it was still the full 0.78 dark tint, so only 22% of the wash came
    // through. While the sheet is in flight the frost now thins to a light veil over the
    // blurred album - the bar's own glass at p = 0, a fifth of the full tint from 0.22 on -
    // and the page's own field settles over it on fieldBackdropAlpha (0.55 -> 0.94).

    /** Share of the full frost ([GLASS_TINT_DARK]) the flight keeps over the wash. */
    const val FLIGHT_FROST_DARK_SHARE = 0.24f
    const val FLIGHT_FROST_LIGHT_SHARE = 0.34f

    /** The collapsed mini bar's own dark glass (Velo.Glass 0x99 on dark, clamped to 0.60). */
    const val BAR_GLASS_ALPHA_DARK = 0.60f

    /** From this progress on the frost is at its flight strength. */
    const val FLIGHT_FROST_SETTLE = 0.22f

    /**
     * The frosted tint over the blurred album while the card is in flight (v2.15.28).
     *
     * At the bar it is the mini player's own glass (0.60 dark / 0.92 light) so the hand-over
     * is the same pixels; as the sheet leaves the bar the frost thins to [tintAlpha] times
     * the flight share, so the blurred album reads as the wash behind the cover instead of a
     * flat dark box.
     */
    fun flightFrostAlpha(t: Float, dark: Boolean, tintAlpha: Float): Float {
        val bar = if (dark) BAR_GLASS_ALPHA_DARK else GlassBarStyle.LIGHT_TINT_ALPHA
        val share = if (dark) FLIGHT_FROST_DARK_SHARE else FLIGHT_FROST_LIGHT_SHARE
        val k = smoothstep(0f, FLIGHT_FROST_SETTLE, clamp01(t))
        return lerp(bar, tintAlpha * share, k)
    }

    // ---- RETIRED IN v2.15.33: the carrier / bar-key / card / frost patchwork -----------------
    //
    // From v2.15.27 to v2.15.32 the player was patched on top of the mini bar with the functions
    // below: a copied card, a travelling title carrier, copied bar keys on the card foot, three
    // different fade windows. The listener sent it back - "도대체 왜 고치지 못하는걸까 MOCHY
    // MUSIC코드를 그래도 사용해봐" - and v2.15.33 replaced the whole player with Mochy-Music's
    // ONE BottomSheet (see MochySheet.kt: the single clip, the real bar as collapsedContent,
    // Mochy's ((p - 0.25) / 0.60), FastOutSlowIn(p / 0.18) backdrop and artRect cover).
    //
    // NOTHING below is called by the player any more. The pure functions are kept only because
    // the earlier version tests (V21524-V21532) still print and pin their numbers as history;
    // the live player reads MochySheet instead.
    //
    // ---- v2.15.29: one continuous carrier for the title and the play / next keys --------
    //
    // The listener's f_21 -> f_22 -> f_23 capture of v2.15.28: as the sheet closed, the
    // page's content left on the page window (fullLayerAlpha hits 0 at 0.25) while the
    // morphing cluster had already been killed at 0.22 (morphExit) - so between the two
    // there was no title and no key at all, and the last third of the fold was a big
    // empty navy card with a small cover stuck to its left (f_22). And because
    // pageTitleReveal keeps the page's own title hidden until the cover has cleared it
    // (p > 0.967), the fold had NO title for almost its whole length.
    //
    // v2.15.29 removes the hand-over gap entirely: ONE carrier (title + artist, play key,
    // next key) owns those three things for the WHOLE move, driven by the same p as the
    // card and the cover:
    //
    //  - at p = 0 it sits on the real mini player's row pixels (bar typography, bar keys);
    //    alpha = cardAlpha(p) * carrierAlpha(p) crossfades with the real bar inside 0..0.04
    //    exactly like the card itself, so the last frame is not a cut;
    //  - carrierAlpha(p) = 1 - pageTitleReveal(p): the page's own title / play / next keys
    //    fade in on pageTitleReveal and the carrier fades out on its exact complement -
    //    total ink is 1 at every p (never a dip to zero and back);
    //  - the title block travels from the bar's text rectangle to the page's own measured
    //    title block ([carrierTitleRect]): it rides UNDER the cover while the cover is wide
    //    (full width, page-like) and slides around the cover's bottom-right corner to sit
    //    BESIDE it as the cover becomes the small tile - never overlapping the cover by even
    //    one pixel (0px invariant kept for every p);
    //  - the play and next keys stay pinned to the card's own foot (31dp above the card's
    //    bottom edge, 72dp / 32dp in from its right edge - the bar's own geometry on the
    //    frame's card) while the card folds, then glide to the page's measured key anchors
    //    as the page foot arrives (0.55 -> 0.92).

    /** The phone page layer's own window (v2.15.29): only the last stretch of the open. */
    const val PAGE_LAYER_START = 0.55f
    const val PAGE_LAYER_END = 0.90f

    /** The page layer's content (seek, drawer, other keys): 0 below 0.55, 1 from 0.90. */
    fun pageLayerAlpha(t: Float): Float = smoothstep(PAGE_LAYER_START, PAGE_LAYER_END, clamp01(t))

    /** The carrier's title block reaches the page's own anchor at this progress and holds it there. */
    const val CARRIER_TRAVEL_END = 0.55f

    /**
     * The title block's travel clock (v2.15.29): the sheet's own p, eased over 0..0.55 so the
     * block arrives at the page's title anchor at the same moment the page layer and the key
     * travel begin - from 0.55 on it simply rides under the shrinking cover at the page's
     * own title block, and the hand-over to the page title is a crossfade at the same pixels.
     */
    fun carrierTravel(t: Float): Float = smoothstep(0f, CARRIER_TRAVEL_END, clamp01(t))

    /**
     * The carrier's opacity: the exact complement of the page's own title ink, which is
     * pageTitleReveal (when the cover has cleared the block) times pageLayerAlpha (when the
     * phone page layer itself is on). carrier + page title ink == 1 at every p, for every
     * look - never a dip to zero and back.
     */
    fun carrierAlpha(p: Float, coverFrom: WfRect, coverTo: WfRect, titleAnchor: WfRect, gapPx: Float): Float =
        1f - pageTitleReveal(p, coverFrom, coverTo, titleAnchor, gapPx) * pageLayerAlpha(p)

    /** The plain travelling block from the bar's text rect (p = 0) to the page's (p = 1). */
    fun carrierTextBase(miniText: WfRect, fullTitle: WfRect, t: Float): WfRect =
        lerpRect(miniText, fullTitle, clamp01(t))

    /** Share of [base]'s width that free room beside the cover has to reach to sit beside it. */
    const val CARRIER_BESIDE_LO = 0.55f
    const val CARRIER_BESIDE_HI = 0.95f

    /** Vertical air (dp) over which the below/beside turn is gated in as the cover reaches the block. */
    const val CARRIER_VERT_FEATHER_DP = 24f

    /** Air kept between the carrier's title block and the play key (dp). */
    const val CARRIER_KEY_GAP_DP = 4f

    // ---- v2.15.32: the folded bar's own keys ride the card the whole way -------------------
    //
    // The listener on v2.15.31: "애니메이션이 끝나도 탁 한번 끊기면서 끝나잖아 그냥 처음부터
    // 끝까지 완벽하게 접힌 플레이어에 정확히 맞게 해야돼". The video (work/_vid_5675) showed
    // the fold with NO keys at all from 22% of the close on - the page's transport keys had
    // faded out with the page layer and the real bar's keys only came in at the 0.005
    // hand-over - and then the play/next keys popped in at the very last frame. The bar's two
    // keys now travel on the card itself: the sheet's own copy of them, pinned at the folded
    // bar's geometry inside whatever card rectangle is on screen (40dp touch box, play centre
    // 72dp / next centre 32dp in from the card's right edge, centre [BAR_KEY_CENTER_FROM_BOTTOM_DP]
    // above its bottom edge - exactly MiniPlayerRow's IconAction boxes at rest), so at p = 0
    // they sit on the real keys' own pixels (0px). They cross-fade with the page layer
    // (alpha = cardAlpha * (1 - pageLayerAlpha)): on a close the page's keys leave over
    // 0.55..0.90 while these take over on the card, and on the last frame the real bar's keys
    // fade in beneath them on the same pixels.

    /** The bar's key boxes (IconAction's 40dp touch box) and the play / next insets (dp). */
    const val BAR_KEY_BOX_DP = 40f
    const val BAR_KEY_PLAY_INSET_DP = 72f
    const val BAR_KEY_NEXT_INSET_DP = 32f

    /** At rest (64dp bar) the key centres are 32dp above the card's bottom edge - its centre line. */
    const val BAR_KEY_CENTER_FROM_BOTTOM_DP = 32f

    /**
     * One of the folded mini bar's two keys inside the card at its current rectangle [card]:
     * the exact 40dp box MiniPlayerRow lays out (12dp side padding, a 40dp next box then a 40dp
     * play box), pinned to the card's foot. At p = 0 the card IS the resting bar, so this is
     * the bar's own key box to the pixel.
     */
    fun barKeyRect(card: WfRect, density: Float, next: Boolean): WfRect {
        val inset = (if (next) BAR_KEY_NEXT_INSET_DP else BAR_KEY_PLAY_INSET_DP) * density
        val cx = card.right - inset
        val cy = card.bottom - BAR_KEY_CENTER_FROM_BOTTOM_DP * density
        val half = BAR_KEY_BOX_DP * density / 2f
        return WfRect(cx - half, cy - half, cx + half, cy + half)
    }

    /** v2.15.32: the bar's key layer's own opacity: the exact complement of the page layer. */
    fun barKeyAlpha(p: Float): Float = cardAlpha(p) * (1f - pageLayerAlpha(p)).coerceIn(0f, 1f)

    /** The bar's own key insets: play centre 72dp, next centre 32dp from the card's right edge. */
    const val CARRIER_KEY_PLAY_INSET_DP = 72f
    const val CARRIER_KEY_NEXT_INSET_DP = 32f

    /** The keys are pinned to the card foot below this p and sit on the page anchors above [CARRIER_KEY_TRAVEL_END]. */
    const val CARRIER_KEY_TRAVEL_START = 0.55f
    const val CARRIER_KEY_TRAVEL_END = 0.92f

    fun carrierKeyTravel(t: Float): Float = smoothstep(CARRIER_KEY_TRAVEL_START, CARRIER_KEY_TRAVEL_END, clamp01(t))

    /**
     * The carrier's title block at [t] (v2.15.29): the travelling block [base] kept clear of
     * the flying [cover] with [gapPx] of air, on one smooth path:
     *
     *  - while the cover is wide the block rides UNDER it - full width, its top at
     *    cover.bottom + gap (and the free bottom edge of the card is what carries it down);
     *  - as the cover becomes the small tile the block slides around the cover's bottom-right
     *    corner: first right along cover.bottom + gap, then up along cover.right + gap,
     *    until it sits BESIDE the tile - the real mini row's own layout (left = cover.right +
     *    gap, vertically on its centre line);
     *  - every point of that path is either below the cover or right of it, so the block and
     *    the cover share no pixel at any p. At t = 0 the result is exactly [miniText].
     */
    fun carrierTitleRect(
        miniText: WfRect,
        fullTitle: WfRect,
        cover: WfRect,
        gapPx: Float,
        vertFeatherPx: Float,
        t: Float
    ): WfRect {
        val base = carrierTextBase(miniText, fullTitle, carrierTravel(t))
        val tx = cover.right + gapPx
        val ty = cover.bottom + gapPx
        // Room beside the cover, as a share of the block's own width.
        val r = if (base.width > 0.5f) (base.right - tx) / base.width else 0f
        // The beside path only opens once the cover's bottom has reached the block.
        val vGate = smoothstep(0f, vertFeatherPx.coerceAtLeast(1f), ty - base.top)
        val s = smoothstep(CARRIER_BESIDE_LO, CARRIER_BESIDE_HI, r) * vGate
        val h = base.height
        return when {
            s <= 0f -> {
                val top = maxOf(base.top, ty)
                WfRect(base.left, top, base.right, top + h)
            }
            s >= 1f -> WfRect(maxOf(base.left, tx), base.top, base.right, base.bottom)
            s < 0.5f -> {
                val left = lerp(base.left, tx, s / 0.5f)
                WfRect(left, ty, base.right, ty + h)
            }
            else -> {
                val top = lerp(ty, base.top, (s - 0.5f) / 0.5f)
                WfRect(tx, top, base.right, top + h)
            }
        }
    }

    /**
     * The title block kept clear of the play key [playKey] with [gapPx] of air (v2.15.29).
     *
     * While the keys are pinned to the card foot ([keyTravel] = 0) the block's right edge
     * stops [gapPx] short of the play key's left edge, so the words and the keys share the
     * small card without ever touching. As the keys leave for the page anchors the limit
     * eases back to the block's own right edge on the same [keyTravel] clock - continuous in
     * p, no pop when the key passes below the block. At the bar the block already ends 4dp
     * before the key, so nothing is trimmed there.
     */
    fun carrierTitleClearOfKey(title: WfRect, playKey: WfRect, gapPx: Float, keyTravel: Float): WfRect {
        val limit = lerp(playKey.left - gapPx, title.right, clamp01(keyTravel))
        val right = maxOf(title.left + 1f, minOf(title.right, limit))
        return if (right >= title.right) title else WfRect(title.left, title.top, right, title.bottom)
    }

    /**
     * The play / next key's rectangle at [p] (v2.15.29).
     *
     * Pinned to the frame's card foot ([card] is the card at this p): 72dp / 32dp in from
     * its right edge and [restHalfHeightPx] above its bottom edge - which at p = 0 is the
     * measured bar's own key centres - then gliding to the page's measured [anchor] over
     * [CARRIER_KEY_TRAVEL_START] .. [CARRIER_KEY_TRAVEL_END] and growing from [miniBoxPx] to
     * the anchor's own size.
     */
    fun carrierKeyRect(
        card: WfRect,
        anchor: WfRect?,
        p: Float,
        density: Float,
        restHalfHeightPx: Float,
        miniBoxPx: Float,
        next: Boolean
    ): WfRect {
        val w = carrierKeyTravel(p)
        val px = card.right - (if (next) CARRIER_KEY_NEXT_INSET_DP else CARRIER_KEY_PLAY_INSET_DP) * density
        val py = card.bottom - restHalfHeightPx
        val cx = if (anchor != null) lerp(px, anchor.centerX, w) else px
        val cy = if (anchor != null) lerp(py, anchor.centerY, w) else py
        val box = if (anchor != null) lerp(miniBoxPx, anchor.width, w) else miniBoxPx
        val half = box / 2f
        return WfRect(cx - half, cy - half, cx + half, cy + half)
    }

    // ---- v2.15.29: folding the player by dragging its cover down --------------------------
    //
    // The listener: "플레이어에서 커버 있는 부분을 아래로 내리면 플레이어가 접히게 해줘". The
    // finger drives the same expand progress `p` the open/close tween drives, so the fold
    // follows the finger (1.0 at the open page -> 0.0 at the bar) and lets go into the very
    // same continuous move - no second animation, no seam.

    /** The progress under which a released cover folds the player all the way to the bar. */
    const val DRAG_COLLAPSE_PROGRESS = 0.72f

    /** A downward fling (px/s) that folds the player whatever the progress was. */
    const val DRAG_COLLAPSE_VELOCITY_PX_S = 900f

    /** The expand progress after the finger has moved [dyPx] down from [start] on a screen [heightPx] tall. */
    fun dragProgress(start: Float, dyPx: Float, heightPx: Float): Float =
        if (heightPx <= 0f) clamp01(start) else clamp01(start - dyPx / heightPx)

    /**
     * Whether letting go at [progress] with a vertical velocity [velocityY] (px/s, down
     * positive) folds the player to the bar (true) or settles back to the open page (false).
     */
    fun dragReleaseCollapses(progress: Float, velocityY: Float): Boolean =
        progress < DRAG_COLLAPSE_PROGRESS || velocityY >= DRAG_COLLAPSE_VELOCITY_PX_S

    /**
     * True when the first movement of a touch is the cover fold's own gesture: a downward
     * vertical drag - |dy| > |dx| and dy > 0 (v2.15.29). Horizontal and upward gestures are
     * left alone for the rest of the screen.
     */
    fun isCoverFoldDrag(dx: Float, dy: Float): Boolean = dy > 0f && abs(dy) > abs(dx)

    /**
     * The open page's own opaque field (the album-tinted canvas the 4B page paints): it
     * must not show through the still-travelling card, so it comes in late, once the cover
     * is nearly in place. Mochy's open page has no field of its own - its sheet backdrop is
     * the blurred album - which is why its card never shows an empty coloured half.
     */
    fun fieldBackdropAlpha(t: Float): Float = smoothstep(0.55f, 0.94f, t)

    /**
     * The top dim behind the status bar and the 4B header (Player4BHeader's black gradient).
     *
     * v2.15.27 faded it on smoothstep(0.30, 0.95). v2.15.28: the listener asked for the dark
     * part at the top to come in softly on a bright cover ("열릴때도 위에 어두운 부분 있잖아
     * 그게 부드럽게 나타나게 해줘"), so the window starts much later and ends at the landing
     * - smoothstep(0.55, 1.00). v2.15.29: the header is back in the page layer (the
     * listener: "열때 로고 애니메이션이 이상해 이전으로 되돌리고") - the fade curve itself stays.
     */
    const val TOP_SCRIM_START = 0.05f
    const val TOP_SCRIM_END = 0.98f

    /**
     * v2.15.32: the top dim eases in across the WHOLE move (p 0.05 -> 0.98) instead of being
     * bundled into the last half (0.55 -> 1.00), where the opening curve has already spent
     * most of its distance and the dark band snapped on in a few frames ("플레이어를 펼칠때
     * 위쪽에 흐림 효과가 아직도 부드럽게 나타나지가 않아"). The same layer is carried by the
     * flying cover during the flight (FlyingCover's top scrim), so on a bright cover the dark
     * top grows over the cover itself from the first stretch of the open and the landing
     * hand-over to the page's own scrim changes nothing on screen.
     */
    fun topScrimAlpha(t: Float): Float = smoothstep(TOP_SCRIM_START, TOP_SCRIM_END, clamp01(t))

    // ---- v2.15.27: the app behind the sheet (Mochy MainActivity's BackgroundZoomOnExpand) --
    //
    // Mochy zooms the app behind the player out a little (scale 1 - 0.06 * p) and fades it
    // away over the last quarter of the open (alpha = (1 - p) / 0.25) in an offscreen layer,
    // and sends its floating bar down by its own height with alpha 1 - p / 0.6.

    /** How far the app behind the player is scaled down at full open (Mochy: 1 - 0.06). */
    const val BEHIND_SCALE_TO = 0.94f

    fun behindScale(t: Float): Float = lerp(1f, BEHIND_SCALE_TO, clamp01(t))

    /** The app behind the player fades over the last quarter of the open (Mochy: (1 - p) / 0.25). */
    fun behindAlpha(t: Float): Float = ((1f - clamp01(t)) / 0.25f).coerceIn(0f, 1f)

    /** The floating dock's own fade as it leaves (Mochy: 1 - p / 0.6), on top of its slide. */
    fun dockAlpha(t: Float): Float = (1f - clamp01(t) / 0.6f).coerceIn(0f, 1f)

    /**
     * How much of the player's own dark base the card still carries (v2.6.0).
     *
     * 1 is the player's surface, 0 the app's. The card's fill blends between them on the
     * same clock as everything else, so a light app with a dark player dissolves from dark
     * to light instead of switching on the last frame (the collapse the listener kept
     * seeing as a cut).
     */
    fun playerSurfaceBlend(t: Float): Float = smoothstep(0f, 1f, clamp01(t))

    /** The morphing mini cluster's opacity at [t]: the same 1 - p / 0.5 as [miniInfoAlpha]. */
    fun miniRowAlpha(t: Float): Float = miniInfoAlpha(t)

    /**
     * The dim behind the opening card (v2.15.24): an even, light veil of at most 0.25 that
     * comes in as the card opens and is gone again when it closes.
     */
    const val SCRIM_MAX = 0.25f

    fun scrimAlpha(t: Float): Float = SCRIM_MAX * smoothstep(0f, 0.55f, t)

    /**
     * How far the floating dock (mini bar, capsule, search key) has slid down on its way
     * out of the screen (v2.15.24): 0 at rest, 1 once the card has landed. The dock falls
     * physically instead of turning transparent.
     */
    fun dockExit(t: Float): Float = clamp01(t)

    /**
     * The hero's foot fade on the flying cover (v2.15.24): 0 at the bar, where the cover is
     * the plain thumbnail the bar itself draws, and 1 at LANDED, where it is the hero's own
     * picture - so the hand-over at both ends is the same pixels.
     */
    fun coverFadeAlpha(t: Float): Float = smoothstep(0.30f, 0.95f, t)

    /**
     * The bar's own solid surface under the glass, as the card comes down.
     *
     * The blurred artwork and the glass are for the flight, but the card has to land as the
     * mini player the listener knows - a light card with dark words - or the last frames
     * read as a grey box over the home that suddenly turns white (v2.0.2).
     */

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
     * The player's own title, seek, transport and keys (v2.15.27).
     *
     * Mochy-Music's open page is one layer whose content fades in on
     * `(progress - 0.25) / 0.60` - from 25% to 85% of the open. The mini cluster (words and
     * keys, [miniInfoAlpha]) travels toward these same rectangles and fades out over the
     * first half, so the two converge in place instead of showing a stale ghost at another
     * position. The page no longer rises: its content fades in where it lives.
     */
    const val FULL_LAYER_START = 0.25f
    const val FULL_LAYER_SPAN = 0.60f

    fun fullLayerAlpha(t: Float): Float =
        smoothstep(FULL_LAYER_START, FULL_LAYER_START + FULL_LAYER_SPAN, t)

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


    /** The sheet has landed; from here the player's own layout is the truth. */
    const val LANDED = 0.999f

    /**
     * The player's own cover is drawn only once the sheet has landed - while the move is
     * running, the flying cover *is* the cover. At both ends the two rectangles are the same
     * rectangle (the small tile, the big square), so the swap cannot be seen.
     */
    fun fullCoverAlpha(t: Float): Float = if (t >= LANDED) 1f else 0f

    // ---- v2.15.24: the hand-over at the foot of the move --------------------------------
    //
    // The overlay card and the real mini player swap over the first 0.04 of the move and
    // nowhere else. The card is [cardAlpha] and the real bar is its exact complement, so
    // the moment the card leaves the bar it is already opaque (no translucent middle, no
    // '탁' on the last frame). The cover does not cross-fade at all: the flying cover is the
    // same opaque picture on the card and on the bar's tile, and only the bar's own tile
    // fades on the same complement.

    /** The overlay card's own opacity at [t]: [cardAlpha] (0 at the bar, 1 from 0.04 on). */
    fun playerHandover(t: Float): Float = cardAlpha(t)

    /** The real mini player's alpha at [t]: the exact complement of [playerHandover]. */
    fun miniBarHandover(t: Float): Float = 1f - playerHandover(t)

    /** The real mini player's tile alpha at [t]: the same complement as the bar itself. */
    fun miniTileHandover(t: Float): Float = 1f - cardAlpha(t)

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
     * around 90% and then nothing until the overlay went away. It is the identity (v2.15.31:
     * the cover, the card and the title all progress on the very same p - see
     * [coverFlightRect], which now uses the clamped p directly). Kept for the older tests.
     */
    fun coverProgress(t: Float): Float = clamp01(t)

    // ------------------------------------------------------------------------------------
    // v2.15.25-26: the flight lands on the bar at rest, and flies one straight diagonal
    // ------------------------------------------------------------------------------------
    //
    // The listener's capture of v2.15.24 showed the closing card and cover falling THROUGH
    // the tab bar to the bottom of the screen, behind the system navigation bar, and then
    // jumping to the mini player. The dock slides out of the screen while the player opens
    // (App.kt), and onGloballyPositioned reports the translated rect - so the bar's measured
    // rect became a rect pushed off the bottom of the screen, and the close flew to it. The
    // landing rect is the bar at rest, and a measurement is only the bar while the dock is
    // home ([restingDockRect]). That gate stays for good.
    //
    // v2.15.25 then locked the 4B cover to the card's full width to close a right-hand gap,
    // which made the cover a huge banner that slid straight down with the card and only
    // swept left to the tile in its last 0.15 - an L-shaped path with a late snap. The
    // listener's answer (v2.15.26): "그냥 처음부터 대각선으로 내려갔다 올라갔다 하면 되지".
    // So the cover is one plain [lerpRect] from the mini tile to its landing rect for every
    // look: its centre lies on the straight diagonal between the two centres at every frame
    // ([coverDiagonalErrorPx] == 0), and it grows and shrinks continuously with the card.

    /** The player's move at which the dock counts as home: below this it is still the bar. */
    const val DOCK_REST_EPSILON = 0.0005f

    /** Air under the dock that the slide-out adds beyond its own height (App.kt). */
    const val DOCK_SLIDE_EXTRA_DP = 24f

    /** How far the dock has slid down (px) at the player's progress [expand] (App.kt). */
    fun dockSlide(expand: Float, dockHeightPx: Float, density: Float): Float =
        clamp01(expand) * (dockHeightPx + DOCK_SLIDE_EXTRA_DP * density)

    /** True while the player's move has not started, i.e. the dock (and the bar in it) is home. */
    fun dockMeasuredAtRest(expand: Float): Boolean = expand <= DOCK_REST_EPSILON

    /**
     * The mini player's rect after a layout pass measured [measured] with the player's move at [expand].
     *
     * While the dock is sliding out (expand > 0) the measured rect has been pushed down
     * toward the bottom of the screen and is not the bar; the last rect measured at rest
     * ([current]) is kept instead. A null [current] stays null, so the caller falls back to
     * the documented bar place rather than to a rect under the navigation bar.
     */
    fun restingDockRect(current: WfRect?, measured: WfRect, expand: Float): WfRect? =
        if (dockMeasuredAtRest(expand)) measured else current

    /**
     * v2.15.30: the mini player's thumbnail (the 44dp tile) at rest - the exact landing
     * square of the flying cover. The same gate as [restingDockRect]: the tile is read only
     * while the dock is home, never from its translated copy while it slides away.
     */
    fun restingCoverRect(current: WfRect?, measured: WfRect, expand: Float): WfRect? =
        restingDockRect(current, measured, expand)

    /**
     * v2.15.30: the folding card at [p] (1 = the open page, 0 = the folded mini bar).
     *
     * The card is ONE continuous clamped lerp between the real resting dock rectangle
     * ([restingDockRect], measured in root pixels) and the screen - so at p = 0.00 every
     * edge is the real bar's own edge (0px error, not a guess), and the radius is the bar's
     * own 24dp (containerRadiusDp). The cover is the same lerp from the resting thumbnail
     * ([restingCoverRect]) to the look's landing rectangle (coverFlightRect). The listener's
     * v2.15.30 report: the card and the cover must run all the way to where the bar really
     * sits when folded, not stop at an intermediate rectangle.
     */
    fun foldCardRect(dock: WfRect, screen: WfRect, p: Float): WfRect =
        lerpRect(dock, screen, clamp01(p))


    // ---- v2.15.25: the settings speed dial -----------------------------------------------
    //
    // The material slider's handle (material3 1.3) is a 4dp x 44dp vertical bar that at the
    // slow end sits with its centre on the first pixel of the track - on the listener's phone
    // it read as a white stick poking out of the track's left edge. The dial below is drawn
    // by the app itself: a 20dp round handle whose centre travels from radius to width-radius,
    // so the handle always sits wholly inside the track and never leaves it at either end.

    /** The dial's round handle diameter (dp). */
    const val DIAL_THUMB_DP = 20f

    /** The dial's track thickness (dp). */
    const val DIAL_TRACK_DP = 4f

    /** The dial's touch height (dp). */
    const val DIAL_TOUCH_DP = 44f

    /** The handle's centre x (px) on a dial [widthPx] wide for [value] in [range]. */
    fun dialThumbX(value: Float, range: ClosedFloatingPointRange<Float>, widthPx: Float, density: Float): Float {
        val r = DIAL_THUMB_DP / 2f * density
        val travel = (widthPx - 2f * r).coerceAtLeast(1f)
        val span = (range.endInclusive - range.start).let { if (it <= 0f) 1f else it }
        val f = ((value - range.start) / span).coerceIn(0f, 1f)
        return r + travel * f
    }

    /** The value a finger at [xPx] picks on a dial [widthPx] wide, snapped to [step]. */
    fun dialValueAt(
        xPx: Float,
        range: ClosedFloatingPointRange<Float>,
        widthPx: Float,
        density: Float,
        step: Float
    ): Float {
        val r = DIAL_THUMB_DP / 2f * density
        val travel = (widthPx - 2f * r).coerceAtLeast(1f)
        val f = ((xPx - r) / travel).coerceIn(0f, 1f)
        val raw = range.start + f * (range.endInclusive - range.start)
        val snapped = range.start + kotlin.math.round((raw - range.start) / step) * step
        return snapped.coerceIn(range.start, range.endInclusive)
    }

    /**
     * The flying cover's rectangle at [p] (v2.15.26) - one straight diagonal for every look.
     *
     * The rectangle is the plain continuous [lerpRect] of left, top, width and height from
     * the mini player's own tile (p = 0) to the look's landing rectangle (p = 1): the 4B
     * hero, the classic square or the vinyl label. No look is locked to the card's width any
     * more - that lock (`fullBleedCoverRect`, v2.15.25) made the cover a full-width banner
     * that went straight down and swept left only in its last 0.15. With one linear lerp the
     * cover's centre travels the straight line between the two centres, so it flies down and
     * left (or up and right) diagonally from the first frame to the last, with no corner and
     * no late snap.
     */
    fun coverFlightRect(miniCover: WfRect, target: WfRect, p: Float): WfRect =
        // v2.15.31: the same clamped p as the card (foldCardRect) and the flying title
        // (MorphingMiniRow) - no coverProgress indirection can drift the cover's progress
        // away from the card's.
        lerpRect(miniCover, target, clamp01(p))

    /**
     * How far (px) the cover's centre at [p] strays from the straight line between the
     * mini tile's centre and the landing rect's centre. Zero for the linear flight above -
     * the number the v2.15.26 test pins so the path can never bend back into an L.
     */
    fun coverDiagonalErrorPx(miniCover: WfRect, target: WfRect, p: Float): Float {
        val rect = coverFlightRect(miniCover, target, p)
        val x0 = miniCover.centerX
        val y0 = miniCover.centerY
        val x1 = target.centerX
        val y1 = target.centerY
        val dx = x1 - x0
        val dy = y1 - y0
        val length = kotlin.math.sqrt(dx * dx + dy * dy)
        if (length < 0.0001f) return 0f
        // Perpendicular distance of the cover's centre from the line through both centres.
        return kotlin.math.abs(dy * (rect.centerX - x0) - dx * (rect.centerY - y0)) / length
    }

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
    /**
     * v2.15.31: which layout's bar is on screen (written by App.kt from `tablet`).
     *
     * The phone bar (72dp tall, 44dp tile) and the tablet now-playing bar (86dp tall, 58dp
     * cover) used to write the same `miniCard` / `miniCover` fields, so a window that switched
     * between the two layouts (DeX, a foldable, a resized window) read the other layout's bar
     * for a frame - and the card / cover flew to a rectangle that was not the bar on screen.
     * Each layout now keeps its own slot; [miniCard], [miniCover] and [miniText] read and
     * write the slot of the layout that is currently composed, so neither overwrites the other.
     */
    @Volatile
    var tabletLayout: Boolean = false

    @Volatile
    private var phoneCard: WfRect? = null

    @Volatile
    private var phoneCover: WfRect? = null

    @Volatile
    private var phoneText: WfRect? = null

    @Volatile
    private var tabletCard: WfRect? = null

    @Volatile
    private var tabletCover: WfRect? = null

    @Volatile
    private var tabletText: WfRect? = null

    /** The bar's measured card of the active layout (phone or tablet). */
    var miniCard: WfRect?
        get() = if (tabletLayout) tabletCard else phoneCard
        set(value) {
            if (tabletLayout) tabletCard = value else phoneCard = value
        }

    /** The bar's measured cover tile of the active layout. */
    var miniCover: WfRect?
        get() = if (tabletLayout) tabletCover else phoneCover
        set(value) {
            if (tabletLayout) tabletCover = value else phoneCover = value
        }

    /**
     * v2.15.31: the bar's title / artist Column, measured by `onGloballyPositioned`
     * (`boundsInRoot`) - the exact p = 0 rectangle of the flying title (MorphingMiniRow), the
     * same resting-dock gate as [miniCard].
     */
    var miniText: WfRect?
        get() = if (tabletLayout) tabletText else phoneText
        set(value) {
            if (tabletLayout) tabletText = value else phoneText = value
        }

    /** The home header's mark, the corner the opening's logo settles into. */
    @Volatile
    var headerLogo: WfRect? = null

    fun resetForTest() {
        tabletLayout = false
        phoneCard = null
        phoneCover = null
        phoneText = null
        tabletCard = null
        tabletCover = null
        tabletText = null
        headerLogo = null
    }
}

/**
 * The open page's own anchors for the morphing mini cluster (v2.15.27), in root pixels.
 *
 * Mochy-Music computes its destination rectangles from constants of the pill and the open
 * page. VeloMusic has three cover looks and a measured layout, so the open page's title
 * block, play key and next key report their own rectangles through `onGloballyPositioned`
 * as they are laid out (the page is always composed under the sheet, even at alpha 0), and
 * the flying words and keys read them as their destination. [fullTitle] is the title block
 * (4B / 바이닐 `Player4BTitleRow`, 클래식 `ClassicTitleRow`), [fullPlay] the round play key
 * and [fullNext] the next key of the foot.
 */
object MorphBounds {
    @Volatile
    var fullTitle: WfRect? = null

    @Volatile
    var fullPlay: WfRect? = null

    @Volatile
    var fullNext: WfRect? = null

    fun resetForTest() {
        fullTitle = null
        fullPlay = null
        fullNext = null
    }
}
