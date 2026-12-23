package com.velomusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.velomusic.app.data.FlowPace
import com.velomusic.app.ui.theme.Velo

/**
 * Velo UI — the Compose half of the Velo UI kit (v2.15.4).
 *
 * The kit (velo-ui on the hub pages) is vanilla HTML/CSS/JS; everything here is the same
 * design carried into Compose without a library:
 *
 *  - the Water Flow curve `cubic-bezier(.208, 0, .043, .997)` and its timings (icon moves
 *    460–760ms, controls ~160–240ms, tabs 320ms, panels 380ms);
 *  - animated line icons that run **once per tap**: nothing loops, nothing runs while idle,
 *    and the animated fraction is read only inside the draw lambda, so a move invalidates
 *    the drawing and never recomposes a page;
 *  - the Velo switch (52×30 track, 24 knob, mint teal when on);
 *  - motion buttons (solid mint teal primary, press scale, a light sweep across the face, an
 *    arrow that slides on press);
 *  - a sliding tab indicator.
 *
 * Every move scales with the listener's animation pace (설정 > 애니메이션 속도, 0.50x–2.00x)
 * through [LocalFlowSpeed] and [FlowPace.duration].
 */
val VeloKitEase: Easing = Easing { WaterFlow.cubicBezier(0.208f, 0f, 0.043f, 1f, it) }

/** The one accent the kit paints a primary action with — v1.1.4 mint teal #14B8A6. */
val VeloMint = Color(MagazineColors.MINT_TEAL)
val VeloMintDeep = Color(MagazineColors.MINT_TEAL_DEEP)
val VeloMintSoft = Color(MagazineColors.MINT_TEAL_SOFT)
val VeloMintLine = Color(MagazineColors.MINT_TEAL_LINE)

/** Pure numbers behind the kit: timings and the keyframes of the CSS icon presets. */
object VeloKit {

    // Icon preset durations at 1.00x (styles.css: .play .vi ...).
    const val POP_MS = 460
    const val PULSE_MS = 520
    const val SPIN_MS = 720
    const val SWING_MS = 720
    const val BOUNCE_MS = 520
    const val ARC_MS = 560
    const val FILL_MS = 620
    const val DROP_MS = 560
    const val DRAW_MS = 560
    const val SHIFT_MS = 480
    const val PLAYPAUSE_MS = 760
    const val DELAY_1 = 140f
    const val DELAY_2 = 280f

    // Controls (the kit: 조작 전환 ~200ms · Water Flow 280–380ms).
    const val PRESS_MS = 160
    const val SWITCH_MS = 240
    const val TAB_MS = 320
    const val MORPH_MS = 320
    const val PANEL_MS = 380

    /** A preset's own duration at the listener's pace, never below one frame's worth. */
    fun ms(base: Int, pace: Float): Int = FlowPace.duration(base, pace)

    /**
     * Piecewise-linear keyframes: `t` in [0,1] against pairs of (position, value).
     * The CSS presets are written the same way (0% → 40% → 70% → 100%).
     */
    fun key(t: Float, vararg frames: Float): Float {
        if (frames.size < 2) return frames.firstOrNull() ?: 0f
        val x = t.coerceIn(0f, 1f)
        var i = 0
        while (i + 3 < frames.size) {
            val x0 = frames[i]
            val y0 = frames[i + 1]
            val x1 = frames[i + 2]
            val y1 = frames[i + 3]
            if (x <= x1) {
                if (x1 <= x0) return y1
                val f = ((x - x0) / (x1 - x0)).coerceIn(0f, 1f)
                return y0 + (y1 - y0) * f
            }
            i += 2
        }
        return frames[frames.size - 1]
    }

    /** vi-pop: scale 1 → 1.2 (40%) → 0.93 (70%) → 1. */
    fun pop(t: Float): Float = key(t, 0f, 1f, 0.40f, 1.2f, 0.70f, 0.93f, 1f, 1f)

    /** vi-pulse: scale 1 → 1.18 (45%) → 1. */
    fun pulse(t: Float): Float = key(t, 0f, 1f, 0.45f, 1.18f, 1f, 1f)

    /** vi-swing: 0 → 14° (20%) → -12° (42%) → 8° (62%) → -4° (82%) → 0. */
    fun swing(t: Float): Float = key(t, 0f, 0f, 0.20f, 14f, 0.42f, -12f, 0.62f, 8f, 0.82f, -4f, 1f, 0f)

    /** vi-bounce-y: 0 → +3 (35%) → -2 (65%) → 0. */
    fun bounceY(t: Float): Float = key(t, 0f, 0f, 0.35f, 3f, 0.65f, -2f, 1f, 0f)

    /** vi-bounce-x: 0 → +3 (35%) → -2 (65%) → 0. */
    fun bounceX(t: Float): Float = key(t, 0f, 0f, 0.35f, 3f, 0.65f, -2f, 1f, 0f)

    /** vi-arc: 0 → 1 (50%) → 0, multiplied by the preset's own degrees (28°, 42°, 72°). */
    fun arc(t: Float): Float = key(t, 0f, 0f, 0.5f, 1f, 1f, 0f)

    /** vi-drop: translateY -4 → 1.5 (45%) → 3 (70%) → 0. */
    fun dropY(t: Float): Float = key(t, 0f, -4f, 0.45f, 1.5f, 0.70f, 3f, 1f, 0f)

    /** vi-drop opacity: 0.3 → 1 (45%) → 1. */
    fun dropAlpha(t: Float): Float = key(t, 0f, 0.3f, 0.45f, 1f, 1f, 1f)

    /** vi-fill: fill-opacity 0 → 1 (40%) → 1 (70%) → 0. */
    fun fill(t: Float): Float = key(t, 0f, 0f, 0.40f, 1f, 0.70f, 1f, 1f, 0f)

    /** vi-shift: 0 → 1 (50%) → 0 (drawn toward -2px). */
    fun shift(t: Float): Float = key(t, 0f, 0f, 0.5f, 1f, 1f, 0f)

    /** vi-shackle: 0 → 1 (45%) → 0. */
    fun lift(t: Float): Float = key(t, 0f, 0f, 0.45f, 1f, 1f, 0f)

    /** vi-fly: 0 → 1 (40%) → 0.7 (65%) → 1. */
    fun fly(t: Float): Float = key(t, 0f, 0f, 0.40f, 1f, 0.65f, 0.7f, 1f, 1f)

    /** vi-lid: 0 → -10° (45%) → 0. */
    fun lid(t: Float): Float = key(t, 0f, 0f, 0.45f, -10f, 1f, 0f)

    // The play/pause preset (vi-pp-play / vi-pp-bar, 760ms).
    fun ppPlayAlpha(t: Float): Float = key(t, 0f, 1f, 0.30f, 0f, 0.70f, 0f, 1f, 1f)
    fun ppBarAlpha(t: Float): Float = key(t, 0f, 0f, 0.18f, 0f, 0.35f, 1f, 0.68f, 1f, 0.88f, 0f, 1f, 0f)
    fun ppBarScale(t: Float): Float = key(t, 0f, 0.4f, 0.18f, 0.4f, 0.35f, 1f, 0.68f, 1f, 0.88f, 0.4f, 1f, 0.4f)

    /** A staggered child's own progress: `delayFraction` of the move passes first. */
    fun stagger(t: Float, delayFraction: Float): Float =
        if (delayFraction <= 0f) t.coerceIn(0f, 1f)
        else ((t - delayFraction) / (1f - delayFraction)).coerceIn(0f, 1f)

    /** A press-release pop (used by tab icons): 0 → 1.16 (35%) → 0.96 (70%) → 1. */
    fun pressPop(t: Float): Float = key(t, 0f, 1f, 0.35f, 1.16f, 0.70f, 0.96f, 1f, 1f)

    /** The knob's travel across the 52dp switch: 22dp from left. */
    const val SWITCH_TRAVEL_DP = 22f
}

/** The animated glyphs the kit draws itself (24-unit box, 1.8 stroke, round ends). */
enum class VeloMotionKind {
    Search, Heart, PlayPause, Download, Check, Bell, Settings, Refresh, Share, Copy, Music, Home
}

private fun VeloMotionKind.mainDuration(): Int = when (this) {
    VeloMotionKind.Search -> VeloKit.ARC_MS
    VeloMotionKind.Heart -> VeloKit.FILL_MS
    VeloMotionKind.PlayPause -> VeloKit.PLAYPAUSE_MS
    VeloMotionKind.Download -> VeloKit.DROP_MS
    VeloMotionKind.Check -> VeloKit.DRAW_MS
    VeloMotionKind.Bell -> VeloKit.SWING_MS
    VeloMotionKind.Settings -> VeloKit.SPIN_MS
    VeloMotionKind.Refresh -> VeloKit.SPIN_MS
    VeloMotionKind.Share -> VeloKit.POP_MS
    VeloMotionKind.Copy -> VeloKit.SHIFT_MS
    VeloMotionKind.Music -> VeloKit.BOUNCE_MS
    VeloMotionKind.Home -> VeloKit.POP_MS
}

/**
 * A Velo UI line icon that moves once when [trigger] changes.
 *
 * `trigger` starts at 0 and is incremented by the button's own onClick: the icon never moves
 * on its own. While the trigger stays the same the [Animatable] sits still at its last value
 * and nothing is scheduled; during a move only the draw lambda reads the animated fraction
 * (`Canvas`), so the surrounding composable is not recomposed per frame.
 *
 * [active] is the state drawn when the icon is at rest (a filled heart, the pause bars).
 */
@Composable
fun VeloMotionIcon(
    kind: VeloMotionKind,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    trigger: Int = 0,
    active: Boolean = false,
    contentDescription: String? = null
) {
    val pace = LocalFlowSpeed.current
    val anim = remember(kind) { Animatable(0f) }
    LaunchedEffect(trigger) {
        if (trigger != 0) {
            anim.snapTo(0f)
            anim.animateTo(
                1f,
                tween(durationMillis = VeloKit.ms(kind.mainDuration(), pace), easing = VeloKitEase)
            )
        }
    }
    val semantic = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else Modifier
    Canvas(modifier = modifier.size(size).then(semantic)) {
        val u = this.size.minDimension / 24f
        val t = anim.value
        withTransform({ scale(u, u, pivot = Offset.Zero) }) {
            drawMotionGlyph(kind, tint, t, active)
        }
    }
}

private val glyphStroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.line(tint: Color, x1: Float, y1: Float, x2: Float, y2: Float, width: Float = 1.8f, alpha: Float = 1f) {
    if (alpha <= 0.001f) return
    drawLine(tint.copy(alpha = tint.alpha * alpha), Offset(x1, y1), Offset(x2, y2), strokeWidth = width, cap = StrokeCap.Round)
}

private fun DrawScope.drawMotionGlyph(kind: VeloMotionKind, tint: Color, t: Float, active: Boolean) {
    when (kind) {
        VeloMotionKind.Search -> {
            val s = VeloKit.pop(t)
            withTransform({ scale(s, s, pivot = Offset(11f, 11f)) }) {
                drawCircle(tint, radius = 6.5f, center = Offset(11f, 11f), style = glyphStroke)
            }
            withTransform({ rotate(28f * VeloKit.arc(t), pivot = Offset(15.8f, 15.8f)) }) {
                line(tint, 15.8f, 15.8f, 20f, 20f)
            }
        }

        VeloMotionKind.Heart -> {
            val heart = Path().apply {
                moveTo(12f, 20f)
                cubicTo(9.5f, 18.2f, 5f, 14.6f, 5f, 10f)
                cubicTo(5f, 7.4f, 6.9f, 5.6f, 9f, 5.6f)
                cubicTo(10.3f, 5.6f, 11.4f, 6.3f, 12f, 7.4f)
                cubicTo(12.6f, 6.3f, 13.7f, 5.6f, 15f, 5.6f)
                cubicTo(17.1f, 5.6f, 19f, 7.4f, 19f, 10f)
                cubicTo(19f, 14.6f, 14.5f, 18.2f, 12f, 20f)
                close()
            }
            val s = VeloKit.pop(t)
            withTransform({ scale(s, s, pivot = Offset(12f, 12f)) }) {
                val fillAlpha = if (active) 1f else VeloKit.fill(t) * 0.85f
                if (fillAlpha > 0.001f) drawPath(heart, tint.copy(alpha = tint.alpha * fillAlpha))
                if (!active || t > 0.001f) drawPath(heart, tint, style = glyphStroke)
            }
        }

        VeloMotionKind.PlayPause -> {
            // Switch from the previous state to `active`: the triangle fades into the bars or
            // the bars into the triangle, with a small elastic scale on the way.
            val toPause = active
            val triangleAlpha = if (t <= 0.0001f) (if (toPause) 0f else 1f) else if (toPause) 1f - t else t
            val barAlpha = if (t <= 0.0001f) (if (toPause) 1f else 0f) else if (toPause) t else 1f - t
            val s = if (t <= 0.0001f) 1f else VeloKit.key(t, 0f, 0.72f, 0.40f, 1.12f, 0.70f, 0.97f, 1f, 1f)
            withTransform({ scale(s, s, pivot = Offset(12f, 12f)) }) {
                if (triangleAlpha > 0.001f) {
                    val tri = Path().apply {
                        moveTo(8f, 5.5f); lineTo(8f, 18.5f); lineTo(19f, 12f); close()
                    }
                    drawPath(tri, tint.copy(alpha = tint.alpha * triangleAlpha))
                }
                if (barAlpha > 0.001f) {
                    val a = tint.copy(alpha = tint.alpha * barAlpha)
                    drawLine(a, Offset(9f, 5.5f), Offset(9f, 18.5f), strokeWidth = 3.2f, cap = StrokeCap.Round)
                    drawLine(a, Offset(15f, 5.5f), Offset(15f, 18.5f), strokeWidth = 3.2f, cap = StrokeCap.Round)
                }
            }
        }

        VeloMotionKind.Download -> {
            val dy = if (t <= 0.0001f) 0f else VeloKit.dropY(t)
            val a = if (t <= 0.0001f) 1f else VeloKit.dropAlpha(t)
            withTransform({ translate(0f, dy) }) {
                line(tint, 12f, 4f, 12f, 15f, alpha = a)
                line(tint, 7.5f, 10.5f, 12f, 15f, alpha = a)
                line(tint, 12f, 15f, 16.5f, 10.5f, alpha = a)
            }
            line(tint, 4.5f, 19.5f, 19.5f, 19.5f)
        }

        VeloMotionKind.Check -> {
            val circleScale = if (t <= 0.0001f) 1f else VeloKit.key(t, 0f, 0.9f, 0.40f, 1.04f, 1f, 1f)
            val ringAlpha = if (t <= 0.0001f) 1f else VeloKit.key(t, 0f, 0.4f, 0.4f, 1f, 1f, 1f)
            withTransform({ scale(circleScale, circleScale, pivot = Offset(12f, 12f)) }) {
                drawCircle(tint.copy(alpha = tint.alpha * ringAlpha), radius = 8.5f, center = Offset(12f, 12f), style = glyphStroke)
            }
            val check = Path().apply { moveTo(8f, 12.4f); lineTo(10.8f, 15.2f); lineTo(16.2f, 9.4f) }
            val progress = if (t <= 0.0001f) 1f else VeloKit.stagger(t, 0.15f)
            drawPartialPath(check, tint, progress)
        }

        VeloMotionKind.Bell -> {
            val deg = if (t <= 0.0001f) 0f else VeloKit.swing(t)
            val s = if (t <= 0.0001f) 1f else VeloKit.pop(t)
            withTransform({
                rotate(deg, pivot = Offset(12f, 2.9f))
                scale(s, s, pivot = Offset(12f, 12f))
            }) {
                val body = Path().apply {
                    moveTo(6f, 16f); lineTo(6f, 11f)
                    cubicTo(6f, 7.7f, 8.7f, 5f, 12f, 5f)
                    cubicTo(15.3f, 5f, 18f, 7.7f, 18f, 11f)
                    lineTo(18f, 16f); lineTo(19.5f, 18f); lineTo(4.5f, 18f); close()
                }
                drawPath(body, tint, style = glyphStroke)
                val clapper = Path().apply { moveTo(10f, 20.3f); quadraticTo(12f, 22.4f, 14f, 20.3f) }
                drawPath(clapper, tint, style = glyphStroke)
            }
        }

        VeloMotionKind.Settings -> {
            drawCircle(tint, radius = 3.2f, center = Offset(12f, 12f), style = glyphStroke)
            withTransform({ rotate(360f * t, pivot = Offset(12f, 12f)) }) {
                line(tint, 12f, 3.5f, 12f, 6.1f)
                line(tint, 12f, 17.9f, 12f, 20.5f)
                line(tint, 3.5f, 12f, 6.1f, 12f)
                line(tint, 17.9f, 12f, 20.5f, 12f)
                line(tint, 6f, 6f, 7.8f, 7.8f)
                line(tint, 16.2f, 16.2f, 18f, 18f)
                line(tint, 18f, 6f, 16.2f, 7.8f)
                line(tint, 7.8f, 16.2f, 6f, 18f)
            }
        }

        VeloMotionKind.Refresh -> {
            val deg = if (t <= 0.0001f) 0f else 360f * t
            withTransform({ rotate(deg, pivot = Offset(12f, 12f)) }) {
                drawArc(
                    color = tint,
                    startAngle = -60f,
                    sweepAngle = 300f,
                    useCenter = false,
                    topLeft = Offset(4.5f, 4.5f),
                    size = Size(15f, 15f),
                    style = glyphStroke
                )
                line(tint, 19.5f, 4.5f, 19.5f, 8.7f)
                line(tint, 19.5f, 4.5f, 15.3f, 4.5f)
            }
        }

        VeloMotionKind.Share -> {
            val a = VeloKit.pop(t)
            val b = VeloKit.pop(VeloKit.stagger(t, 0.16f))
            val c = VeloKit.pop(VeloKit.stagger(t, 0.32f))
            withTransform({ scale(a, a, pivot = Offset(17.5f, 5.5f)) }) {
                drawCircle(tint, radius = 2.5f, center = Offset(17.5f, 5.5f), style = glyphStroke)
            }
            withTransform({ scale(b, b, pivot = Offset(6.5f, 12f)) }) {
                drawCircle(tint, radius = 2.5f, center = Offset(6.5f, 12f), style = glyphStroke)
            }
            withTransform({ scale(c, c, pivot = Offset(17.5f, 18.5f)) }) {
                drawCircle(tint, radius = 2.5f, center = Offset(17.5f, 18.5f), style = glyphStroke)
            }
            val lineA = VeloKit.stagger(t, 0.20f)
            line(tint, 8.7f, 10.8f, 8.7f + 6.6f * lineA, 10.8f - 3.9f * lineA, alpha = if (lineA <= 0.001f) 0.25f else 1f)
            line(tint, 8.7f, 13.2f, 8.7f + 6.6f * lineA, 13.2f + 3.9f * lineA, alpha = if (lineA <= 0.001f) 0.25f else 1f)
        }

        VeloMotionKind.Copy -> {
            val s = if (t <= 0.0001f) 0f else VeloKit.shift(t)
            withTransform({ translate(-2f * s, -2f * s) }) {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(8.5f, 8.5f),
                    size = Size(11f, 11f),
                    cornerRadius = CornerRadius(2f, 2f),
                    style = glyphStroke
                )
            }
            val back = Path().apply {
                moveTo(15.5f, 8.5f); lineTo(15.5f, 6f); quadraticTo(15.5f, 4.5f, 14f, 4.5f)
                lineTo(6f, 4.5f); quadraticTo(4.5f, 4.5f, 4.5f, 6f)
                lineTo(4.5f, 14f); quadraticTo(4.5f, 15.5f, 6f, 15.5f); lineTo(8.5f, 15.5f)
            }
            drawPath(back, tint, style = glyphStroke)
        }

        VeloMotionKind.Music -> {
            val dy = if (t <= 0.0001f) 0f else VeloKit.bounceY(t)
            withTransform({ translate(0f, -dy) }) {
                line(tint, 9f, 17f, 9f, 6.5f)
                line(tint, 9f, 6.5f, 18f, 4.5f)
                line(tint, 18f, 4.5f, 18f, 15f)
                drawCircle(tint, radius = 2f, center = Offset(7f, 17f), style = glyphStroke)
                drawCircle(tint, radius = 2f, center = Offset(16f, 15f), style = glyphStroke)
            }
        }

        VeloMotionKind.Home -> {
            val s = VeloKit.pop(t)
            withTransform({ scale(s, s, pivot = Offset(12f, 12f)) }) {
                val roof = Path().apply { moveTo(4f, 11f); lineTo(12f, 4.5f); lineTo(20f, 11f) }
                drawPath(roof, tint, style = glyphStroke)
                val body = Path().apply { moveTo(6f, 10f); lineTo(6f, 19f); lineTo(18f, 19f); lineTo(18f, 10f) }
                drawPath(body, tint, style = glyphStroke)
            }
        }
    }
}

/** Draws the first [progress] of a path, as the vi-draw keyframe (stroke-dashoffset 1 → 0). */
private fun DrawScope.drawPartialPath(path: Path, tint: Color, progress: Float) {
    if (progress >= 0.999f) {
        drawPath(path, tint, style = glyphStroke)
        return
    }
    if (progress <= 0.001f) return
    runCatching {
        val measure = PathMeasure()
        measure.setPath(path, false)
        val part = Path()
        measure.getSegment(0f, measure.length * progress, part, true)
        drawPath(part, tint, style = glyphStroke)
    }
}

/**
 * A tap counter for an icon: the caller increments [count] in its own onClick, and the icon
 * moves once for each new value. Nothing here runs until a tap happens.
 */
class TapTrigger(initial: Int = 0) {
    var count by mutableIntStateOf(initial)
        private set

    fun tap() {
        count += 1
    }
}

@Composable
fun rememberTapTrigger(): TapTrigger = remember { TapTrigger() }

/**
 * Any vector icon with the kit's tap pop: a 460ms scale 1 → 1.16 → 0.96 → 1 on the draw layer.
 * It replaces a bare `Icon` on a tab or a tool button without changing the glyph.
 */
@Composable
fun VeloTapPopIcon(
    icon: ImageVector,
    tint: Color,
    trigger: Int,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    popScale: Float = 0.16f
) {
    val pace = LocalFlowSpeed.current
    val anim = remember { Animatable(0f) }
    LaunchedEffect(trigger) {
        if (trigger != 0) {
            anim.snapTo(0f)
            anim.animateTo(1f, tween(VeloKit.ms(VeloKit.POP_MS, pace), easing = VeloKitEase))
        }
    }
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.graphicsLayer {
            val t = anim.value
            val s = if (t <= 0.0001f) 1f else 1f + (VeloKit.pop(t) - 1f) * (popScale / 0.2f)
            scaleX = s
            scaleY = s
        }
    )
}

/**
 * The Velo UI switch: a 52×30dp track that turns mint teal #14B8A6 when on, and a 24dp white
 * knob that slides 22dp on the Water Flow curve (240ms at 1.00x, paced by the listener's
 * speed). The knob position and the colour are read only in the draw lambda.
 */
@Composable
fun VeloSwitch(
    on: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val pace = LocalFlowSpeed.current
    val progress = remember { Animatable(if (on) 1f else 0f) }
    LaunchedEffect(on) {
        progress.animateTo(
            if (on) 1f else 0f,
            tween(durationMillis = VeloKit.ms(VeloKit.SWITCH_MS, pace), easing = VeloKitEase)
        )
    }
    Box(
        modifier
            .size(width = 52.dp, height = 30.dp)
            .clip(CircleShape)
            .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
    ) {
        Canvas(Modifier.size(width = 52.dp, height = 30.dp)) {
            val p = progress.value
            val track = lerp(Color(0xFFEEEEF2), VeloMint, p)
            val border = lerp(Color(0xFFE3E3E8), VeloMint, p)
            drawRoundRect(color = track, cornerRadius = CornerRadius(size.height / 2f, size.height / 2f))
            drawRoundRect(
                color = border,
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                style = Stroke(width = 1.dp.toPx())
            )
            val r = 12.dp.toPx()
            val x = 2.dp.toPx() + r + VeloKit.SWITCH_TRAVEL_DP.dp.toPx() * p
            val y = size.height / 2f
            // A soft shadow under the knob, then the knob itself.
            drawCircle(Color(0x33111114), radius = r, center = Offset(x, y + 0.6.dp.toPx()))
            drawCircle(Color.White, radius = r, center = Offset(x, y))
        }
    }
}

/**
 * A Velo motion button: solid mint teal #14B8A6 for the one primary action, an outlined card
 * for a secondary one. On press it scales to 0.98 (160ms), a light band sweeps across its
 * face (380ms) and an optional arrow slides 4dp. All three read their animated fractions on
 * the draw layer only.
 */
@Composable
fun VeloFlowButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    arrow: Boolean = false,
    leadingIcon: ImageVector? = null,
    trigger: TapTrigger = rememberTapTrigger()
) {
    val pace = LocalFlowSpeed.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = tween(VeloKit.ms(VeloKit.PRESS_MS, pace), easing = VeloKitEase),
        label = "veloPress"
    )
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(trigger.count) {
        if (trigger.count != 0) {
            sweep.snapTo(0f)
            sweep.animateTo(1f, tween(VeloKit.ms(VeloKit.PANEL_MS, pace), easing = VeloKitEase))
        }
    }
    val shape = SpotCorners.Card
    // v1.1.4: mint teal — bright #14B8A6 with dark ink on the dark canvas, deep #0F766E
    // with white ink on the light canvas, so the primary action keeps its contrast.
    val background = if (primary) (if (Velo.isDark) VeloMint else VeloMintDeep) else Velo.Surface
    val foreground = if (primary) (if (Velo.isDark) Color(0xFF04201C) else Color.White) else Velo.Text
    val outline = if (primary) (if (Velo.isDark) VeloMint else VeloMintDeep) else Velo.Line
    Box(
        modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .background(if (enabled) background else background.copy(alpha = 0.4f))
            .border(1.dp, if (enabled) outline else outline.copy(alpha = 0.4f), shape)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null
            ) {
                trigger.tap()
                onClick()
            }
            .drawWithContent {
                drawContent()
                val t = sweep.value
                if (t > 0.0001f && t < 0.9999f) {
                    val band = size.width * 0.34f
                    val x = -band + (size.width + band * 2f) * t
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.5f to Color.White.copy(alpha = if (primary) 0.36f else 0.55f),
                            1f to Color.Transparent,
                            startX = x,
                            endX = x + band
                        ),
                        topLeft = Offset(x, 0f),
                        size = Size(band, size.height)
                    )
                }
            }
            .padding(horizontal = 20.dp, vertical = 0.dp)
            .height(46.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (leadingIcon != null) {
                Icon(leadingIcon, null, tint = foreground, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 14.5.sp),
                color = foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (arrow) {
                Spacer(Modifier.width(8.dp))
                Canvas(Modifier.size(18.dp)) {
                    val u = size.minDimension / 24f
                    val slide = (if (sweep.value <= 0.0001f) 0f else VeloKit.arc(sweep.value)) * 4f
                    withTransform({
                        scale(u, u, pivot = Offset.Zero)
                        translate(slide, 0f)
                    }) {
                        line(foreground, 5f, 12f, 19f, 12f, width = 2f)
                        line(foreground, 13f, 6f, 19f, 12f, width = 2f)
                        line(foreground, 19f, 12f, 13f, 18f, width = 2f)
                    }
                }
            }
        }
    }
}

/**
 * A segmented row whose indicator slides from the old segment to the new one (320ms on the
 * Water Flow curve) instead of jumping: the Velo UI sliding tab.
 *
 * v2.15.7: the indicator is drawn first and the labels on a higher zIndex above it, and
 * the selected label is always white on the mint teal pill. In dark mode the pill and the
 * selected label were once the same tone, so the chosen tab read as an empty box; the pill
 * is mint teal in both themes now ([VeloMintDeep] with white ink keeps contrast), so a
 * selected label is legible over it wherever the tabs sit.
 */
@Composable
fun <T> VeloSlidingTabs(
    items: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabledFor: (T) -> Boolean = { true }
) {
    if (items.isEmpty()) return
    val pace = LocalFlowSpeed.current
    val index = items.indexOf(selected).coerceAtLeast(0)
    val anim = remember { Animatable(index.toFloat()) }
    LaunchedEffect(index) {
        anim.animateTo(index.toFloat(), tween(VeloKit.ms(VeloKit.TAB_MS, pace), easing = VeloKitEase))
    }
    BoxWithConstraints(
        modifier
            .clip(SpotCorners.Card)
            .background(Velo.Surface2)
            .border(0.8.dp, Velo.Line, SpotCorners.Card)
            .padding(4.dp)
    ) {
        val itemWidth = maxWidth / items.size
        // Drawn under the labels: zIndex 0 for the sliding pill, 1 for the text row.
        Box(
            Modifier
                .zIndex(0f)
                .offset(x = itemWidth * anim.value)
                .width(itemWidth)
                .height(30.dp)
                .clip(SpotCorners.Card)
                .background(if (Velo.isDark) VeloMintDeep else VeloMintDeep)
                .border(0.8.dp, if (Velo.isDark) VeloMintLine else VeloMintDeep, SpotCorners.Card)
        )
        Row(Modifier.fillMaxWidth().zIndex(1f)) {
            items.forEach { item ->
                val active = item == selected
                Box(
                    Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(SpotCorners.Card)
                        .clickable(enabled = enabledFor(item)) { onSelect(item) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label(item),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                            fontSize = 12.5.sp
                        ),
                        color = if (active) Color.White else Velo.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }
}

/**
 * One Velo icon with its tap motion: the kit's own animated glyph where it has one (search,
 * heart, play/pause, download, check, bell, settings, refresh, share, copy), and the tap pop
 * on the same vector for any other icon. [active] is the icon's resting state (a filled heart,
 * the pause bars of a song that is playing).
 */
@Composable
fun VeloIconGlyph(
    icon: ImageVector,
    tint: Color,
    trigger: Int,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    contentDescription: String? = null,
    active: Boolean = false
) {
    when (icon) {
        VeloIcons.Search -> VeloMotionIcon(VeloMotionKind.Search, tint, modifier, size, trigger, contentDescription = contentDescription)
        VeloIcons.Settings -> VeloMotionIcon(VeloMotionKind.Settings, tint, modifier, size, trigger, contentDescription = contentDescription)
        VeloIcons.Refresh -> VeloMotionIcon(VeloMotionKind.Refresh, tint, modifier, size, trigger, contentDescription = contentDescription)
        VeloIcons.Heart, VeloIcons.HeartOutline ->
            VeloMotionIcon(VeloMotionKind.Heart, tint, modifier, size, trigger, active = active || icon === VeloIcons.Heart, contentDescription = contentDescription)
        VeloIcons.Play, VeloIcons.Pause ->
            VeloMotionIcon(VeloMotionKind.PlayPause, tint, modifier, size, trigger, active = active || icon === VeloIcons.Pause, contentDescription = contentDescription)
        VeloIcons.Download -> VeloMotionIcon(VeloMotionKind.Download, tint, modifier, size, trigger, contentDescription = contentDescription)
        VeloIcons.Check -> VeloMotionIcon(VeloMotionKind.Check, tint, modifier, size, trigger, contentDescription = contentDescription)
        VeloIcons.Share -> VeloMotionIcon(VeloMotionKind.Share, tint, modifier, size, trigger, contentDescription = contentDescription)
        VeloIcons.Home -> VeloMotionIcon(VeloMotionKind.Home, tint, modifier, size, trigger, contentDescription = contentDescription)
        VeloIcons.Music -> VeloMotionIcon(VeloMotionKind.Music, tint, modifier, size, trigger, contentDescription = contentDescription)
        else -> VeloTapPopIcon(icon, tint, trigger, modifier, contentDescription)
    }
}
