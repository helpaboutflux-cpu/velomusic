package com.velomusic.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.ui.theme.VeloNumberStyle
import com.velomusic.app.util.formatTime

/**
 * The playback bar used by the mini player, the player and the lyrics pane.
 *
 * A thin capsule that swells to 8dp while a finger is on it (the Apple Music / Mochy
 * behaviour), with no thumb sticking out of it. Dragging seeks: the finger position on the
 * track sets the time and the seek lands on release.
 */
@Composable
fun VeloSeekBar(
    /** The playhead as a function: read in the draw pass, never in composition (v2.14.5). */
    position: () -> Long,
    duration: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = Color.White.copy(alpha = 0.94f),
    inactiveColor: Color = Color.White.copy(alpha = 0.24f),
    restHeight: Dp = 4.dp,
    activeHeight: Dp = 8.dp,
    touchHeight: Dp = 32.dp,
    enabled: Boolean = true,
    /** A small round knob on the played position, as in the player design. */
    showThumb: Boolean = false,
    thumbSize: Dp = 11.dp
) {
    val total = if (duration > 0) duration else 0L
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableLongStateOf(0L) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val haptics = LocalHapticFeedback.current
    val seek by rememberUpdatedState(onSeek)

    val barHeight by animateDpAsState(
        targetValue = if (dragging) activeHeight else restHeight,
        animationSpec = tween(if (dragging) 120 else 220),
        label = "seekHeight"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(touchHeight)
            .pointerInput(enabled, total) {
                if (!enabled || total <= 0) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    widthPx = size.width.toFloat().coerceAtLeast(1f)
                    dragging = true
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    dragValue = ((down.position.x / widthPx).coerceIn(0f, 1f) * total).toLong()
                    var pointer = down
                    while (pointer.pressed) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == pointer.id } ?: break
                        pointer = change
                        if (!change.pressed) break
                        change.consume()
                        dragValue = ((change.position.x / widthPx).coerceIn(0f, 1f) * total).toLong()
                    }
                    val landed = dragValue
                    dragging = false
                    if (landed != position()) seek(landed)
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // The track, the played part and the knob are one canvas, so a frame of playback
        // costs a redraw of this box instead of a recomposition of the surface it sits in.
        Canvas(Modifier.fillMaxSize()) {
            val fraction = if (total > 0) {
                (if (dragging) dragValue else position()).toFloat().div(total).coerceIn(0f, 1f)
            } else 0f
            val h = barHeight.toPx()
            val y = size.height / 2f
            val radius = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f)
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(0f, y - h / 2f),
                size = androidx.compose.ui.geometry.Size(size.width, h),
                cornerRadius = radius
            )
            if (fraction > 0f) {
                val played = size.width * fraction
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(0f, y - h / 2f),
                    size = androidx.compose.ui.geometry.Size(played, h),
                    cornerRadius = radius
                )
                if (showThumb && total > 0) {
                    val r = thumbSize.toPx() / 2f
                    drawCircle(color = activeColor, radius = r, center = Offset(played - r, y))
                }
            }
        }
    }
}

/*
 * The player's own progress bar, in the reference app's (Mochy Music) shape: a solid
 * capsule with no knob sticking out of it, 6dp at rest and 12dp under the finger. What the
 * eye follows instead of a handle is a small dot at the played edge with a soft halo that
 * breathes - never a bright ring, just enough light to say where the music is.
 *
 * The numbers live here, apart from the drawing, so the breathing can be checked without a
 * screen.
 */
object MochySeek {
    const val REST_DP = 6f
    const val HELD_DP = 12f
    const val THUMB_DP = 7f
    const val THUMB_HELD_DP = 8.5f
    const val GLOW_DP = 16f
    const val PULSE_MS = 2600

    fun barHeightDp(held: Boolean): Float = if (held) HELD_DP else REST_DP

    fun thumbDp(held: Boolean): Float = if (held) THUMB_HELD_DP else THUMB_DP

    /** 0..1, a slow breath; the same phase every PULSE_MS. */
    fun pulse(phase: Float): Float {
        val x = phase - kotlin.math.floor(phase)
        return 0.5f - 0.5f * kotlin.math.cos(x * 2f * Math.PI.toFloat())
    }

    /** The halo's alpha: faint at rest, a hair brighter at the top of the breath. */
    fun glowAlpha(phase: Float, playing: Boolean): Float =
        if (!playing) 0f else 0.10f + 0.08f * pulse(phase)

    fun glowRadiusDp(phase: Float): Float = GLOW_DP * (1f + 0.10f * pulse(phase))

    /** The played fraction a bar of [widthPx] and [barHeightPx] can travel, used by its dot. */
    fun leadingX(widthPx: Float, barHeightPx: Float, fraction: Float): Float {
        val inset = barHeightPx / 2f
        val usable = (widthPx - barHeightPx).coerceAtLeast(0f)
        return inset + usable * fraction.coerceIn(0f, 1f)
    }
}

/**
 * The player's capsule seek bar (Mochy Music's default track).
 *
 * No thumb knob: the bar itself swells under a finger, the played part is one colour, and
 * the leading dot carries a faint breathing halo while the song plays. A drag seeks on
 * release, exactly like [VeloSeekBar].
 */
@Composable
fun MochySeekBar(
    /**
     * The playhead as a function, not a number: [position] used to be read where it was
     * passed, so the phone's player recomposed the whole cover page at the display's rate
     * for the whole length of a song. The bar reads it inside its own draw pass now, and a
     * frame of playback invalidates the drawing and nothing else (v2.14.5).
     */
    position: () -> Long,
    duration: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = Color.White.copy(alpha = 0.94f),
    inactiveColor: Color = Color.White.copy(alpha = 0.22f),
    playing: Boolean = true,
    enabled: Boolean = true
) {
    val total = if (duration > 0) duration else 0L
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableLongStateOf(0L) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val haptics = LocalHapticFeedback.current
    val seek by rememberUpdatedState(onSeek)

    val barHeight = animateDpAsState(
        targetValue = MochySeek.barHeightDp(dragging).dp,
        animationSpec = tween(if (dragging) 120 else 240, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "mochySeekHeight"
    )
    // v2.15.8: the glow transition is only composed while the song is actually playing.
    // It used to tick at the display's rate for as long as the bar was on screen - paused,
    // in a hidden page, or in the background - even though its value was never read then.
    val pulse: () -> Float = if (playing && !dragging) {
        val transition = rememberInfiniteTransition(label = "mochySeekGlow")
        val phase = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(MochySeek.PULSE_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "mochySeekPhase"
        )
        val read: () -> Float = { phase.value }
        read
    } else {
        { 0f }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .pointerInput(enabled, total) {
                if (!enabled || total <= 0) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    widthPx = size.width.toFloat().coerceAtLeast(1f)
                    dragging = true
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    dragValue = ((down.position.x / widthPx).coerceIn(0f, 1f) * total).toLong()
                    var pointer = down
                    while (pointer.pressed) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == pointer.id } ?: break
                        pointer = change
                        if (!change.pressed) break
                        change.consume()
                        dragValue = ((change.position.x / widthPx).coerceIn(0f, 1f) * total).toLong()
                    }
                    val landed = dragValue
                    dragging = false
                    if (landed != position()) seek(landed)
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // Read here, in the draw pass: this is what a frame of playback touches.
            val fraction = if (total > 0) {
                (if (dragging) dragValue else position()).toFloat().div(total).coerceIn(0f, 1f)
            } else 0f
            val h = barHeight.value.toPx()
            val y = size.height / 2f
            drawLine(
                color = inactiveColor,
                start = Offset(h / 2f, y),
                end = Offset(size.width - h / 2f, y),
                strokeWidth = h,
                cap = StrokeCap.Round
            )
            if (fraction > 0f) {
                val x = MochySeek.leadingX(size.width, h, fraction)
                drawLine(
                    color = activeColor,
                    start = Offset(h / 2f, y),
                    end = Offset(x, y),
                    strokeWidth = h,
                    cap = StrokeCap.Round
                )
                val phase = pulse()
                val glow = MochySeek.glowAlpha(phase, playing && !dragging)
                if (glow > 0.004f) {
                    val radius = MochySeek.glowRadiusDp(phase) * density
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(activeColor.copy(alpha = glow), Color.Transparent),
                            center = Offset(x, y),
                            radius = radius
                        ),
                        radius = radius,
                        center = Offset(x, y)
                    )
                }
                drawCircle(
                    color = activeColor,
                    radius = MochySeek.thumbDp(dragging) * density / 2f,
                    center = Offset(x, y)
                )
            }
        }
    }
}

/** Time under a seek bar: tabular figures so the clock does not jitter as it counts. */
@Composable
fun SeekTimes(
    /** The playhead as a function: the clock is written out once per whole second. */
    position: () -> Long,
    duration: Long,
    modifier: Modifier = Modifier,
    color: Color = Color.White.copy(alpha = 0.62f)
) {
    // Only the whole second is read in composition, so a running song rewrites these words
    // once a second instead of once a frame (v2.14.5).
    val second by remember(position) {
        androidx.compose.runtime.derivedStateOf { position() / 1000L * 1000L }
    }
    Row(modifier.fillMaxWidth().padding(top = 2.dp, start = 2.dp, end = 2.dp)) {
        Text(formatTime(second), style = VeloNumberStyle, color = color)
        Spacer(Modifier.weight(1f))
        Text(formatTime(duration), style = VeloNumberStyle, color = color)
    }
}

/** Seek bar plus its two timestamps, the block every player pane shows. */
@Composable
fun PlayerSeekBlock(
    position: () -> Long,
    duration: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = Color.White.copy(alpha = 0.94f),
    inactiveColor: Color = Color.White.copy(alpha = 0.24f),
    labelColor: Color = Color.White.copy(alpha = 0.62f),
    restHeight: Dp = 4.dp,
    barModifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        VeloSeekBar(
            position = position,
            duration = duration,
            onSeek = onSeek,
            modifier = barModifier,
            activeColor = activeColor,
            inactiveColor = inactiveColor,
            restHeight = restHeight
        )
        SeekTimes(position = position, duration = duration, color = labelColor)
    }
}

/** Seek block in the theme's own colours, for surfaces that are not over artwork. */
@Composable
fun ThemedSeekBlock(
    position: () -> Long,
    duration: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    PlayerSeekBlock(
        position = position,
        duration = duration,
        onSeek = onSeek,
        modifier = modifier,
        activeColor = Velo.Text.copy(alpha = 0.9f),
        inactiveColor = Velo.Wash.copy(alpha = 0.16f),
        labelColor = Velo.Muted
    )
}

/** The thin line inside the mini player. */
@Composable
fun MiniProgress(
    position: () -> Long,
    duration: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    VeloSeekBar(
        position = position,
        duration = duration,
        onSeek = onSeek,
        modifier = modifier,
        activeColor = Velo.Text.copy(alpha = 0.9f),
        inactiveColor = Velo.Wash.copy(alpha = 0.18f),
        restHeight = 2.5.dp,
        activeHeight = 4.5.dp,
        touchHeight = 12.dp
    )
}
