package com.velomusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * v2.15.33 — Mochy-Music's ONE player BottomSheet, ported directly.
 *
 * The listener's brief: "도대체 왜 고치지 못하는걸까 MOCHY MUSIC코드를 그래도 사용해봐". Until
 * v2.15.32 the player was patched together on top of the mini bar: a copied card that faded
 * over the real bar, a copied title that tried to dodge the growing cover, copied keys that
 * rode the card foot, three different fade windows and a 420ms tween - and every capture of
 * it showed another seam (a grey translucent card, the bar's words jumping, keys scattered,
 * the last frame snapping to the frosted bar).
 *
 * Mochy-Music never does that. Its player is ONE [BottomSheet] container
 * (`ui/component/BottomSheet.kt`): a single bottom sheet whose collapsed bound is the mini
 * player's own place, whose expanded bound is the screen, whose clip shape is the pill's
 * rectangle lerped to the screen on ONE progress `p`, and whose content is layered inside
 * that one clipped sheet:
 *
 *  - `background` - the sheet's own backdrop, scaled `1.10 -> 1.00` on `p` (BottomSheet.kt
 *    L666-675);
 *  - `sharedContent` - Mochy's MorphingCover: the pill glass (`SheetPillGlass`), the blurred
 *    album backdrop fading in on `FastOutSlowIn(p / 0.18)` (`SheetBackdrop`, MorphingCover.kt
 *    L1762-1763, L1834-1914), the ONE cover that grows and travels on Mochy's `artRect`
 *    (MorphingCover.kt L264-306) and the mini row's words and keys flying to the page's own
 *    anchors (MorphingCover.kt L1277-1345);
 *  - `content` - the expanded player, its alpha Mochy's `((p - 0.25) / 0.60).coerceIn(0, 1)`
 *    (BottomSheet.kt L716-721);
 *  - `collapsedContent` - the real mini player bar, its alpha Mochy's
 *    `(1 - p / 0.3).coerceIn(0, 1)` (BottomSheet.kt L737-744) - hidden in Mochy's pill
 *    branch because MorphingCover draws the same row there; VeloMusic's bar is a real
 *    composable (its own glass, row and keys) so it stays here as the collapsed content of
 *    the SAME container.
 *
 * Every number below quotes the Mochy-Music source file and line it was read from
 * (`work/mochy-ref/app/src/main/kotlin/com/mochyy/mochymusic/...`). The pure functions are
 * kept out of Compose so V21533Test can pin each one without a device.
 */
object MochySheet {

    // ---- ui/component/BottomSheet.kt ---------------------------------------------------

    /** `PlayerSheetAnimationSpec = spring<Dp>(dampingRatio = 0.96f, stiffness = 80f)` - L95-98. */
    const val SPRING_DAMPING = 0.96f
    const val SPRING_STIFFNESS = 80f

    /**
     * v2.15.34: how close the spring must come to its target before it may stop.
     *
     * Compose's own default for `spring<Float>()` is 0.01f: the close spring used to end at
     * p ~ 0.01..0.05 (8..40px above the bar on an 800px travel) and the `snapTo(0f)` after it
     * cut the last stretch away - the listener: "한 95프로 가다가 툭 끊긴다니까". At 0.0005 the
     * sheet is within 0.4px of the bar when the spring ends, so the final snap is invisible.
     */
    const val ARRIVAL_THRESHOLD = 0.0005f

    /**
     * v2.15.34: the folded pill's frosted glass fade-in window (smoothstep, zero slope at the
     * bar): 1 through 0.08, easing to 0 by 0.21 where Mochy's mount hysteresis lets it go.
     */
    const val PILL_GLASS_FADE_FROM = 0.08f
    const val PILL_GLASS_FADE_TO = 0.21f

    /** `SheetSwipeCommit = 8.dp` - how far past the touch slop a drag must go before the sheet moves (L100). */
    const val SWIPE_COMMIT_DP = 8f

    /** A quick flick down closes it past this speed and travel (`SheetCloseFlick`/`Travel`, L103-104). */
    const val CLOSE_FLICK_DP = 900f
    const val CLOSE_FLICK_TRAVEL_DP = 12f

    /** Let go faster than this and the sheet goes the way the finger went (`SheetReleaseSpeed`, L107). */
    const val RELEASE_SPEED_DP = 300f

    /** Let go slower: closes once pulled this far down (`SheetCloseTravel`, L110), opens once pulled this far up (`SheetOpenTravel`, L113). */
    const val CLOSE_TRAVEL_DP = 36f
    const val OPEN_TRAVEL_DP = 36f

    /** The soft spring's own pace and its ceiling for a critically damped settle (`SettleOmega`/`MaxSettleOmega`, L116-117). */
    const val SETTLE_OMEGA = 8.94f
    const val MAX_SETTLE_OMEGA = 42f

    /** The mini player's hairline outline is gone by this progress (`PillEdgeFadeEnd`, L143). */
    const val PILL_EDGE_FADE_END = 0.08f

    /** The pill's corner radius (`PillCornerRadius = 20.dp`, L146) - VeloMusic's bar uses its own 24dp (VeloShapes.Bar). */
    const val PILL_CORNER_DP = 20f

    /** Expanded content alpha: `((p - 0.25f) / 0.60f).coerceIn(0f, 1f)` - BottomSheet.kt L716-721 (pill branch). */
    const val CONTENT_START = 0.25f
    const val CONTENT_SPAN = 0.60f

    /** Collapsed content alpha: `(1f - (p / 0.3f)).coerceIn(0f, 1f)` - BottomSheet.kt L737-744 (pill branch). */
    const val COLLAPSED_FADE_SPAN = 0.30f

    /** The non-pill branch's collapsed fade: `1f - (progress * 4).coerceAtMost(1f)` - BottomSheet.kt L300-304. */
    fun collapsedAlphaNonPill(p: Float): Float = 1f - (clamp01(p) * 4f).coerceAtMost(1f)

    /** The sheet backdrop's zoom: `1.10f - 0.10f * p` - BottomSheet.kt L666-675. */
    const val BACKDROP_SCALE_FROM = 1.10f
    const val BACKDROP_SCALE_TO = 1.00f

    /** `SheetBackdrop`: solid from 18% of the open on FastOutSlowIn - MorphingCover.kt L1753, L1762-1763. */
    const val BACKDROP_SOLID_AT = 0.18f

    /** `PillGlassMountBelow = 0.19f`, `PillGlassUnmountAbove = 0.21f` - MorphingCover.kt L1756-1757. */
    const val PILL_GLASS_MOUNT_BELOW = 0.19f
    const val PILL_GLASS_UNMOUNT_ABOVE = 0.21f

    /** The wide bar's own glass fades in by this much of the open (`MergedGlassInBy`, MorphingCover.kt L1760). */
    const val MERGED_GLASS_IN_BY = 0.06f

    // ---- ui/player/MorphingCover.kt -----------------------------------------------------

    /** `LateGrowFrom = 0.7f` - a boxed cover keeps its mini size until it is nearly in place (L264). */
    const val LATE_GROW_FROM = 0.70f

    /** The mini row's words and keys fade on `1 - p / 0.5` (`PillFadeEnd = 0.15f` is the pill itself) - L241, L1310, L1290. */
    const val MINI_CLUSTER_FADE_END = 0.50f

    /** The squared cover's resting corner (`SquaredCoverCornerRadius = 22.dp`, L253). */
    const val SQUARED_COVER_CORNER_DP = 22f

    /** The thumbnail corner (`ThumbnailCornerRadius`, constants/Dimensions.kt L36: 6.dp); VeloMusic's tile is 10dp. */
    const val THUMBNAIL_CORNER_DP = 10f

    // ---- the formulas -----------------------------------------------------------------

    fun clamp01(value: Float): Float = when {
        value.isNaN() -> 0f
        value < 0f -> 0f
        value > 1f -> 1f
        else -> value
    }

    fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t

    /** smoothstep as Mochy's `smoothstep(x) = x*x*(3-2x)` clamped - MorphingCover.kt L1732-1735. */
    fun smoothstep(x: Float): Float {
        val t = clamp01(x)
        return t * t * (3f - 2f * t)
    }

    /** FastOutSlowInEasing = cubic-bezier(0.4, 0, 0.2, 1) - the curve Mochy's `sheetBackdropAlpha` uses. */
    fun fastOutSlowIn(x: Float): Float {
        val px = clamp01(x)
        if (px <= 0f) return 0f
        if (px >= 1f) return 1f
        var t = px
        var i = 0
        while (i < 8) {
            val mt = 1f - t
            val xt = 3f * mt * mt * t * 0.4f + 3f * mt * t * t * 0.2f + t * t * t
            val dx = 3f * mt * mt * 0.4f + 6f * mt * t * (0.2f - 0.4f) + 3f * t * t * (1f - 0.2f)
            if (dx < 1e-5f) break
            val next = (t - (xt - px) / dx).coerceIn(0f, 1f)
            if (abs(next - t) < 1e-6f) {
                t = next
                break
            }
            t = next
            i++
        }
        val mt = 1f - t
        return 3f * mt * mt * t * 0f + 3f * mt * t * t * 1f + t * t * t
    }

    /** The expanded player's own opacity on the sheet's one progress - BottomSheet.kt L716-721. */
    fun contentAlpha(p: Float): Float = ((clamp01(p) - CONTENT_START) / CONTENT_SPAN).coerceIn(0f, 1f)

    /** The collapsed mini bar's own opacity on the sheet's one progress - BottomSheet.kt L737-744. */
    fun collapsedAlpha(p: Float): Float = (1f - clamp01(p) / COLLAPSED_FADE_SPAN).coerceIn(0f, 1f)

    /** The mini row's words and keys in MorphingCover: `(1f - p / 0.5f).coerceIn(0f, 1f)` - L1310 / L1290. */
    fun miniClusterAlpha(p: Float): Float = (1f - clamp01(p) / MINI_CLUSTER_FADE_END).coerceIn(0f, 1f)

    /** `MiniPlayerButton` scale: `1f + p` about its centre - MorphingCover.kt L1284-1287. */
    fun miniButtonScale(p: Float): Float = 1f + clamp01(p)

    /** The sheet backdrop's zoom - BottomSheet.kt L666-675. */
    fun backdropScale(p: Float): Float = lerp(BACKDROP_SCALE_FROM, BACKDROP_SCALE_TO, clamp01(p))

    /** `sheetBackdropAlpha(p) = FastOutSlowInEasing.transform((p / 0.18f).coerceIn(0f, 1f))` - MorphingCover.kt L1762-1763. */
    fun backdropAlpha(p: Float): Float = fastOutSlowIn(clamp01(p) / BACKDROP_SOLID_AT)

    /**
     * `SheetPillGlass`'s mount hysteresis - MorphingCover.kt L1775-1790: mounted below 0.19,
     * unmounted above 0.21, and held in between so the glass neither comes nor goes twice in
     * one move. [mounted] is what the previous frame decided.
     */
    fun pillGlassMounted(p: Float, mounted: Boolean): Boolean = when {
        p < PILL_GLASS_MOUNT_BELOW -> true
        p > PILL_GLASS_UNMOUNT_ABOVE -> false
        else -> mounted
    }

    /** The pill's hairline outline alpha: `1f - p / PillEdgeFadeEnd` - BottomSheet.kt L398-400. */
    fun pillEdgeAlpha(p: Float): Float = (1f - clamp01(p) / PILL_EDGE_FADE_END).coerceIn(0f, 1f)

    /**
     * v2.15.34: the folded bar's frosted glass opacity as the sheet comes home.
     *
     * The listener: "접힌 플레이어의 배경 블러와 제목, 아티스트, 재생, 다음 버튼이 나타날때
     * 페이드를 넣어줘". The glass used to be mounted/unmounted by a hard `if` (at 0.19/0.21) and
     * was not composed at all at rest, so the bar popped in. Now it is always composed and
     * this smoothstep curve brings it from 0 (gone by 0.21) to 1 at the bar with zero slope -
     * a soft fade-in ending in the full frost at p = 0.
     */
    fun pillGlassAlpha(p: Float): Float =
        1f - smoothstep((clamp01(p) - PILL_GLASS_FADE_FROM) / (PILL_GLASS_FADE_TO - PILL_GLASS_FADE_FROM))

    /**
     * v2.15.34: how much of the sheet's own surface is on screen at [p] - the bar's row
     * (`collapsedAlpha`), the page (`contentAlpha`) or the opaque album backdrop behind them
     * (`backdropAlpha`). Never an empty shell: the minimum over the whole move is > 0.99.
     */
    fun shellAlpha(p: Float): Float = maxOf(collapsedAlpha(p), contentAlpha(p), backdropAlpha(p))

    // ---- the cover that grows and travels (MorphingCover.kt L264-306) -------------------

    /** How far the cover has grown at [p]; a late one (boxed styles) keeps its mini size until [LATE_GROW_FROM]. */
    fun coverGrowth(p: Float, growLate: Boolean): Float =
        if (growLate) smoothstep((clamp01(p) - LATE_GROW_FROM) / (1f - LATE_GROW_FROM)) else clamp01(p)

    /** How far the cover's middle has travelled; a late one eases out (`1 - (1 - p)^2`). */
    fun coverTravel(p: Float, growLate: Boolean): Float {
        val t = clamp01(p)
        return if (growLate) 1f - (1f - t) * (1f - t) else t
    }

    /**
     * Mochy's `artRect` - MorphingCover.kt L285-306: the size grows on [coverGrowth] and the
     * centre travels on [coverTravel]; the rectangle stays centred on that travelling middle.
     */
    fun artRect(mini: WfRect, full: WfRect, p: Float, growLate: Boolean): WfRect {
        val grow = coverGrowth(p, growLate)
        val travel = coverTravel(p, growLate)
        val w = lerp(mini.width, full.width, grow)
        val h = lerp(mini.height, full.height, grow)
        val cx = lerp(mini.centerX, full.centerX, travel)
        val cy = lerp(mini.centerY, full.centerY, travel)
        return WfRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    /** The cover's corner at [p]: `lerp(ThumbnailCornerRadius, expandedRadius, coverGrowth(p, growLate))` - L943-945. */
    fun artCornerDp(p: Float, growLate: Boolean, expandedRadiusDp: Float, thumbCornerDp: Float = THUMBNAIL_CORNER_DP): Float =
        lerp(thumbCornerDp, expandedRadiusDp, coverGrowth(p, growLate))

    // ---- the sheet container (BottomSheet.kt L371-411) -----------------------------------

    /**
     * The sheet's clip outline at [p] (box-local px, bottom sheet aligned to the bottom):
     * `left = lerp(pillStart, 0, p)`, `right = lerp(pillEnd, 0, p)`, `corner = lerp(pillCorner, 0, p)`,
     * `visibleHeight = lerp(pillHeight, expandedBound, p)` - BottomSheet.kt L388-392.
     *
     * The resulting visible rectangle is exactly the plain lerp of the pill's rectangle to
     * the screen ([sheetVisibleRect]): at p = 0 every edge is the pill's own edge (0px).
     */
    fun clipLeft(p: Float, pillStartPx: Float): Float = pillStartPx * (1f - clamp01(p))
    fun clipRight(p: Float, pillEndInsetPx: Float, fullWidthPx: Float): Float =
        fullWidthPx - pillEndInsetPx * (1f - clamp01(p))
    fun clipCorner(p: Float, pillCornerPx: Float): Float = pillCornerPx * (1f - clamp01(p))
    fun clipHeight(p: Float, pillHeightPx: Float, expandedBoundPx: Float): Float =
        lerp(pillHeightPx, expandedBoundPx, clamp01(p))

    /**
     * `placeSheet`: `translationY = expandedBound - value` - BottomSheet.kt L155-157.
     * With `value = lerp(collapsedBound, expandedBound, p)` and `collapsedBound = expandedBound - pillTop`
     * this is `pillTop * (1 - p)`: at p = 0 the box's top is the pill's top, at p = 1 the screen's top.
     */
    fun translationY(p: Float, pillTopPx: Float): Float = pillTopPx * (1f - clamp01(p))

    /** The sheet's visible rectangle on screen at [p]: the plain lerp of the pill to the full screen. */
    fun sheetVisibleRect(pill: WfRect, full: WfRect, p: Float): WfRect = WfRect(
        left = lerp(pill.left, full.left, clamp01(p)),
        top = lerp(pill.top, full.top, clamp01(p)),
        right = lerp(pill.right, full.right, clamp01(p)),
        bottom = lerp(pill.bottom, full.bottom, clamp01(p))
    )

    // ---- the spring and the drag (BottomSheet.kt L95-124, L937-966) ---------------------

    /** The sheet's own spring stiffness at the listener's pace: Mochy's 80 x pace^2. */
    fun springStiffness(speed: Float = 1f): Float {
        val pace = com.velomusic.app.data.FlowPace.normalize(speed)
        return SPRING_STIFFNESS * pace * pace
    }

    /**
     * Mochy's `PlayerSheetAnimationSpec` at [speed], with an explicit arrival threshold
     * (v2.15.34: [ARRIVAL_THRESHOLD] - Compose's 0.01f default ended the close early).
     */
    fun springSpec(speed: Float = 1f): androidx.compose.animation.core.SpringSpec<Float> =
        spring(
            dampingRatio = SPRING_DAMPING,
            stiffness = springStiffness(speed),
            visibilityThreshold = ARRIVAL_THRESHOLD
        )

    /**
     * `release()`'s critically damped settle - BottomSheet.kt L952-966: the omega is at least
     * [SETTLE_OMEGA] and as fast as the finger was going, clamped to [MAX_SETTLE_OMEGA].
     */
    fun releaseOmega(distanceDp: Float, towardDpPerSec: Float): Float =
        max(SETTLE_OMEGA, if (distanceDp > 0.5f && towardDpPerSec > 0f) towardDpPerSec / distanceDp else 0f)
            .coerceAtMost(MAX_SETTLE_OMEGA)

    /** `closes(velocityY, travelled)` - BottomSheet.kt L465-469 (px/s and px -> dp). */
    fun closesOnRelease(velocityDpPerSec: Float, travelledDp: Float): Boolean = when {
        velocityDpPerSec > RELEASE_SPEED_DP -> true
        velocityDpPerSec < -RELEASE_SPEED_DP -> false
        else -> travelledDp > CLOSE_TRAVEL_DP
    }

    /** `opens(velocityY, travelled)` - BottomSheet.kt L471-475. */
    fun opensOnRelease(velocityDpPerSec: Float, travelledDp: Float): Boolean = when {
        velocityDpPerSec < -RELEASE_SPEED_DP -> true
        velocityDpPerSec > RELEASE_SPEED_DP -> false
        else -> -travelledDp > OPEN_TRAVEL_DP
    }

    /** `closesOnRelease`: the held sheet came up from the mini player, so letting go decides whether it opens (L478-479). */
    fun closesOnReleaseFromMini(velocityDpPerSec: Float, travelledDp: Float): Boolean =
        !opensOnRelease(velocityDpPerSec, travelledDp)

    /** `dragHeld`: the sheet follows the finger 1:1 (px down = sheet height down) - BottomSheet.kt L948-952. */
    fun dragProgress(heldProgress: Float, deltaPx: Float, spanPx: Float): Float =
        if (spanPx <= 0f) clamp01(heldProgress) else (heldProgress - deltaPx / spanPx).coerceIn(0f, 1f)

    /** `shouldChangeSong` on a sideways swipe of the collapsed sheet - BottomSheet.kt L661-664. */
    fun shouldSkip(offsetPx: Float, horizontalVelocityPxPerMs: Float, widthPx: Float): Boolean =
        (abs(offsetPx) > 50f && abs(horizontalVelocityPxPerMs) > 2f) || abs(offsetPx) > widthPx / 3f

    /** The sideways resistance of the collapsed sheet: `1 - |offset| / (width / 2)` clamped 0..0.8 - BottomSheet.kt L572-573. */
    fun horizontalResistance(offsetPx: Float, widthPx: Float): Float =
        1f - (abs(offsetPx) / (widthPx / 2f).coerceAtLeast(1f)).coerceIn(0f, 0.8f)

    /** The pill glass's box over the sheet's clip shape: the clip outline at [p] - MorphingCover.kt L1766-1781 (`sheetShapeLayout`). */
    fun shapeRect(p: Float, pillStartPx: Float, pillEndInsetPx: Float, pillHeightPx: Float, fullWidthPx: Float, expandedBoundPx: Float): WfRect {
        val left = floor(clipLeft(p, pillStartPx))
        val right = ceil(clipRight(p, pillEndInsetPx, fullWidthPx))
        val height = ceil(clipHeight(p, pillHeightPx, expandedBoundPx))
        return WfRect(left, 0f, right, height)
    }

    // ---- page title kept clear of the moving cover ------------------------------------

    /** True when the two rectangles share at least one pixel of area (touching edges do not count). */
    fun rectsOverlap(a: WfRect, b: WfRect): Boolean =
        a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top

    /** [rect] grown by [gap] on every side. */
    fun growRect(rect: WfRect, gap: Float): WfRect =
        WfRect(rect.left - gap, rect.top - gap, rect.right + gap, rect.bottom + gap)

    /**
     * The last progress at which the cover ([artRect] on [mini] -> [full]) still overlaps
     * [rect] grown by [gapPx]; 0 when it never touches it. Sampled at 0.0025 of the move -
     * fine enough that the answer is exact to a quarter of a percent on any device.
     */
    fun coverClearProgress(mini: WfRect, full: WfRect, rect: WfRect, growLate: Boolean, gapPx: Float): Float {
        val g = growRect(rect, gapPx)
        var touched = false
        val steps = 400
        for (i in 0..steps) {
            val p = i / steps.toFloat()
            val hit = rectsOverlap(artRect(mini, full, p, growLate), g)
            if (hit) touched = true
            if (touched && !hit) return p
        }
        return 0f
    }

    /**
     * How visible the page's own title block may be at [p]: 0 while the moving cover still
     * crosses it, eased in over the rest once it has cleared, 1 when it never touches it.
     */
    fun pageTitleReveal(p: Float, mini: WfRect, full: WfRect, title: WfRect, growLate: Boolean, gapPx: Float): Float {
        val t = clamp01(p)
        val clear = coverClearProgress(mini, full, title, growLate, gapPx)
        if (clear <= 0f) return 1f
        val span = ((1f - clear) * 0.9f).coerceAtLeast(0.0001f)
        val x = clamp01((t - clear) / span)
        return x * x * (3f - 2f * x)
    }
}


/** The sheet's rounded clip outline, mutated per frame in the layer like Mochy's `sheetClipShape` (BottomSheet.kt L358-384). */
private class MochySheetClipShape : Shape {
    var left = 0f
    var right = 0f
    var visibleHeight = 0f
    var corner = 0f

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(
            RoundRect(
                left = left,
                top = 0f,
                right = right,
                bottom = visibleHeight,
                cornerRadius = CornerRadius(corner, corner)
            )
        )
}

/**
 * The one BottomSheet container (Mochy `BottomSheet.kt`, pill branch L340-760).
 *
 * A bottom-aligned box, the height of the screen, translated down by `pillTop * (1 - p)` and
 * clipped to the pill's rectangle lerped to the full screen ([MochySheet.clipLeft] ...
 * [MochySheet.clipHeight]) - one sheet, one clip, one progress. Inside it, in draw order
 * (v2.15.34 - the bar sits ABOVE the backdrop so it is never buried by the solid album
 * rectangle between 0.18 and 0.25; Mochy draws its collapsed bar above the sheet too):
 *
 *  1. `sharedContent` - the pill's frosted glass that stretches with the clip shape (Mochy
 *     `SheetPillGlass`) - the bar's own background at p = 0, faded on [MochySheet.pillGlassAlpha];
 *  2. `background` - the sheet's backdrop, zoomed `1.10 - 0.10 * p`, alpha [MochySheet.backdropAlpha]
 *     (0 at the bar, solid from 0.18);
 *  3. `collapsedContent` - the real mini bar's row (title, artist, play, next), in the pill's
 *     rectangle, alpha [MochySheet.collapsedAlpha] = `(1 - p / 0.3)`;
 *  4. `content` - the expanded player, alpha [MochySheet.contentAlpha] = `((p - 0.25) / 0.60)`;
 *  5. `overlayContent` - the flying cover and the top scrim, drawn above the page.
 *
 * Gestures are Mochy's too: a tap on the collapsed sheet opens it; a vertical drag holds the
 * sheet and moves it 1:1 ([MochySheet.dragProgress]); letting go settles on Mochy's rules
 * ([MochySheet.closesOnRelease] / [MochySheet.opensOnRelease]); a sideways drag on the
 * collapsed sheet slides it with [MochySheet.horizontalResistance] and skips on release.
 */
@Composable
fun MochyBottomSheet(
    progress: Animatable<Float, AnimationVector1D>,
    pill: WfRect,
    screen: WfRect,
    speed: Float = 1f,
    modifier: Modifier = Modifier,
    pillCornerDp: Float = 24f,
    dimmed: () -> Boolean = { progress.value > 0.02f },
    onOpen: () -> Unit = {},
    onClose: () -> Unit = {},
    onSkip: (previous: Boolean) -> Unit = {},
    onRelease: (open: Boolean, velocityProgress: Float) -> Unit = { _, _ -> },
    dragWhenOpen: () -> Boolean = { false },
    collapsedContent: @Composable BoxScope.() -> Unit = {},
    background: @Composable BoxScope.() -> Unit = {},
    sharedContent: @Composable BoxScope.() -> Unit = {},
    content: @Composable BoxScope.() -> Unit = {},
    overlayContent: @Composable BoxScope.() -> Unit = {}
) {
    val density = LocalDensity.current
    val d = density.density
    val scope = rememberCoroutineScope()
    val currentOnOpen by rememberUpdatedState(onOpen)
    val currentOnClose by rememberUpdatedState(onClose)
    val currentOnSkip by rememberUpdatedState(onSkip)
    val currentOnRelease by rememberUpdatedState(onRelease)
    val currentDragWhenOpen by rememberUpdatedState(dragWhenOpen)
    val pillCornerPx = pillCornerDp * d
    val pillTopPx = pill.top.coerceAtLeast(1f)
    val spanPx = pillTopPx
    val clipShape = remember { MochySheetClipShape() }
    val horizontalOffset = remember { mutableFloatStateOf(0f) }
    val heldAt = remember { floatArrayOf(progress.value) }
    val covering = remember { booleanArrayOf(false) }

    // Mochy's hold / dragHeld (BottomSheet.kt L930-952): nothing may send the sheet home under the finger.
    fun hold() {
        heldAt[0] = progress.value
        covering[0] = true
        scope.launch { progress.stop() }
    }

    fun dragHeld(deltaPx: Float) {
        heldAt[0] = MochySheet.dragProgress(heldAt[0], deltaPx, spanPx)
        val target = heldAt[0]
        scope.launch { progress.snapTo(target) }
    }

    fun release(velocityPx: Float, fromMini: Boolean, travelledPx: Float) {
        covering[0] = false
        val velocityDp = -velocityPx / d
        val travelledDp = travelledPx / d
        val wantOpen = if (fromMini) {
            !MochySheet.closesOnReleaseFromMini(velocityDp, travelledDp)
        } else {
            !MochySheet.closesOnRelease(velocityDp, travelledDp)
        }
        // The progress the finger let go at, and its speed in progress units per second.
        val velocityProgress = -velocityPx / spanPx
        val target = if (wantOpen) 1f else 0f
        val distanceDp = abs(target - progress.value) * spanPx / d
        val towardDp = if (target < progress.value) -velocityDp else velocityDp
        val omega = MochySheet.releaseOmega(distanceDp, towardDp)
        if (omega > MochySheet.SETTLE_OMEGA) {
            // A fast finger raises the settle: the critically damped spring Mochy's release() builds.
            scope.launch {
                progress.animateTo(
                    target,
                    spring(dampingRatio = 1f, stiffness = omega * omega, visibilityThreshold = MochySheet.ARRIVAL_THRESHOLD),
                    initialVelocity = velocityProgress
                )
            }
            if (wantOpen) currentOnOpen() else currentOnClose()
        } else {
            currentOnRelease(wantOpen, velocityProgress)
        }
    }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(with(density) { screen.height.toDp() })
                .graphicsLayer {
                    val now = progress.value.coerceIn(0f, 1f)
                    clipShape.left = MochySheet.clipLeft(now, pill.left)
                    clipShape.right = MochySheet.clipRight(now, screen.width - pill.right, screen.width)
                    clipShape.visibleHeight = MochySheet.clipHeight(now, pill.height, screen.height)
                    clipShape.corner = MochySheet.clipCorner(now, pillCornerPx)
                    shape = clipShape
                    clip = true
                    translationY = MochySheet.translationY(now, pillTopPx)
                    translationX = horizontalOffset.floatValue
                }
                .pointerInput(pill, screen) {
                    // Mochy's collapsed tap: a tap on the pill opens the sheet (BottomSheet.kt L424-434).
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val now = progress.value
                        if (now > 0.001f) return@awaitEachGesture
                        if (!inSheetVisible(down.position, now, pill, screen)) return@awaitEachGesture
                        if (!covering[0]) {
                            val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                            up.consume()
                            if (progress.value <= 0.001f) currentOnOpen()
                        }
                    }
                }
                .pointerInput(pill, screen) {
                    // Mochy's `detectSheetDrag` (BottomSheet.kt L540-708): drags follow the finger,
                    // let go on Mochy's rules; sideways on the pill slides and skips.
                    val velocityTracker = VelocityTracker()
                    var startTime = 0L
                    var totalHorizontal = 0f
                    var holding = false
                    var heldFromMini = false
                    var acted = false
                    var startedOpen = false
                    var dragSumY = 0f
                    var dragSumX = 0f
                    val slopBase = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // A press a child already took (the bar's own play / next keys) is theirs.
                        if (down.isConsumed) return@awaitEachGesture
                        val now = progress.value
                        if (!inSheetVisible(down.position, now, pill, screen)) return@awaitEachGesture
                        if (now > 0.5f && !currentDragWhenOpen()) return@awaitEachGesture
                        val slop = slopBase * (if (now > 0.5f) 2f else 1f)
                        var total = Offset.Zero
                        var started: PointerInputChange? = null
                        while (started == null) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                            if (!change.pressed || change.isConsumed) return@awaitEachGesture
                            total += change.positionChange()
                            if (total.getDistance() >= slop) {
                                change.consume()
                                started = change
                            } else {
                                awaitPointerEvent(PointerEventPass.Final)
                                if (change.isConsumed) return@awaitEachGesture
                            }
                        }
                        // Mochy's onDragStart.
                        startTime = System.currentTimeMillis()
                        totalHorizontal = 0f
                        velocityTracker.resetTracking()
                        acted = false
                        holding = false
                        dragSumY = 0f
                        dragSumX = 0f
                        startedOpen = now > 0.9f
                        velocityTracker.addPointerInputChange(started)
                        val distance = total.getDistance()
                        val first = if (distance > 0f) total * ((distance - slop) / distance) else Offset.Zero
                        val commitPx = MochySheet.SWIPE_COMMIT_DP * d
                        val dismissPx = 48f * d
                        fun onMove(change: PointerInputChange, dragAmount: Offset) {
                            velocityTracker.addPointerInputChange(change)
                            dragSumX += dragAmount.x
                            dragSumY += dragAmount.y
                            if (holding) {
                                dragHeld(dragAmount.y)
                                change.consume()
                                return
                            }
                            val vertical = abs(dragSumY) > abs(dragSumX)
                            val pulledUp = vertical && dragSumY < -commitPx
                            val pulledDown = vertical && dragSumY > commitPx
                            val currentlyCollapsed = progress.value < 0.5f && !startedOpen
                            if (abs(dragAmount.x) > abs(dragAmount.y) && currentlyCollapsed) {
                                totalHorizontal += dragAmount.x
                                val width = (screen.width - pill.left - (screen.width - pill.right)).coerceAtLeast(1f)
                                val resistance = MochySheet.horizontalResistance(horizontalOffset.floatValue, width)
                                horizontalOffset.floatValue += dragAmount.x * resistance
                                change.consume()
                            } else if (!acted && (dragAmount.y < -2f || pulledUp) && currentlyCollapsed) {
                                // The player rides the finger up out of the mini player.
                                acted = true
                                holding = true
                                heldFromMini = true
                                hold()
                                dragHeld(dragAmount.y + first.y)
                                change.consume()
                            } else if (!acted && startedOpen && pulledDown && currentDragWhenOpen()) {
                                // The open player rides the finger down into the mini player.
                                acted = true
                                holding = true
                                heldFromMini = false
                                hold()
                                dragHeld(dragAmount.y)
                                change.consume()
                            } else if (!acted && currentlyCollapsed && startedOpen.not() && dragSumY > dismissPx && abs(dragSumY) > abs(dragSumX) * 2f) {
                                acted = true
                                currentOnClose()
                                change.consume()
                            }
                        }
                        onMove(started, first)
                        val finished = drag(started.id) { change ->
                            onMove(change, change.positionChange())
                            change.consume()
                        }
                        // Mochy's onDragEnd / onDragCancel.
                        if (holding) {
                            holding = false
                            val velocityY = velocityTracker.calculateVelocity().y
                            velocityTracker.resetTracking()
                            release(velocityY, heldFromMini, dragSumY)
                        } else {
                            val velocityY = velocityTracker.calculateVelocity().y
                            val velocityX = velocityTracker.calculateVelocity().x
                            velocityTracker.resetTracking()
                            val nowProgress = progress.value
                            if (startedOpen && !acted && abs(dragSumY) > abs(dragSumX) &&
                                dragSumY > MochySheet.CLOSE_FLICK_TRAVEL_DP * d && velocityY > MochySheet.CLOSE_FLICK_DP * d && currentDragWhenOpen()
                            ) {
                                release(velocityY, fromMini = false, travelledPx = dragSumY)
                            } else if (nowProgress < 0.5f) {
                                val duration = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                                val horizontalVelocity = totalHorizontal / duration
                                val width = (screen.width - pill.left - (screen.width - pill.right)).coerceAtLeast(1f)
                                if (MochySheet.shouldSkip(horizontalOffset.floatValue, horizontalVelocity, width)) {
                                    currentOnSkip(horizontalOffset.floatValue > 0f)
                                }
                            }
                            if (!finished) {
                                // a cancelled gesture that held nothing still settles its sideways offset
                            }
                            scope.launch { animateHorizontalOffsetTo(horizontalOffset, 0f) }
                        }
                    }
                }
        ) {
            // 1. Mochy's SheetPillGlass - the folded bar's OWN frosted background at p = 0.
            //    v2.15.34: drawn first (under everything) and always composed while the bar
            //    exists; its opacity eases on pillGlassAlpha (smoothstep) instead of a hard mount.
            Box(Modifier.fillMaxSize()) { sharedContent() }
            // 2. The sheet's backdrop, zoomed 1.10 -> 1.00 on p (Mochy BottomSheet L666-675).
            //    alpha 0 at the bar, opaque from 0.18 on (the owner's backdropAlpha gate).
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = MochySheet.backdropScale(progress.value)
                        scaleX = s
                        scaleY = s
                    }
            ) { background() }
            // 3. The real mini player bar, in the pill's own rectangle, ABOVE the backdrop:
            //    Mochy's collapsedContent alpha `(1 - p / 0.3).coerceIn(0f, 1f)`. Between
            //    0.18 and 0.25 the backdrop is already solid while the page is not yet there -
            //    the fading bar row rides on top of it instead of being buried under it.
            if (pill.width > 0f && pill.height > 0f) {
                Box(
                    Modifier
                        .offset { IntOffset(pill.left.roundToInt(), 0) }
                        .size(with(density) { pill.width.toDp() }, with(density) { pill.height.toDp() })
                        .graphicsLayer { alpha = MochySheet.collapsedAlpha(progress.value) }
                ) {
                    collapsedContent()
                }
            }
            // 4. The expanded player, alpha `((p - 0.25) / 0.60).coerceIn(0f, 1f)`.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = MochySheet.contentAlpha(progress.value) }
            ) { content() }
            // 5. The flying cover and the top scrim, above the page.
            Box(Modifier.fillMaxSize()) { overlayContent() }
        }
    }
}

/** Whether [position] (box-local) lies inside the sheet's visible clip rectangle at progress [p]. */
internal fun inSheetVisible(position: Offset, p: Float, pill: WfRect, screen: WfRect): Boolean {
    val left = MochySheet.clipLeft(p, pill.left)
    val right = MochySheet.clipRight(p, screen.width - pill.right, screen.width)
    val height = MochySheet.clipHeight(p, pill.height, screen.height)
    return position.x >= left - 0.5f && position.x <= right + 0.5f && position.y >= -0.5f && position.y <= height + 0.5f
}

private suspend fun animateHorizontalOffsetTo(state: androidx.compose.runtime.MutableFloatState, target: Float) {
    androidx.compose.animation.core.animate(
        initialValue = state.floatValue,
        targetValue = target,
        animationSpec = spring(dampingRatio = 0.92f, stiffness = 90f)
    ) { value, _ -> state.floatValue = value }
}
