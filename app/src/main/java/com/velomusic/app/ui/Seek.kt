package com.velomusic.app.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.Color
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
    position: Long,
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
    var dragValue by remember { mutableLongStateOf(position) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val haptics = LocalHapticFeedback.current
    val seek by rememberUpdatedState(onSeek)

    LaunchedEffect(dragging) {
        if (!dragging) dragValue = position
    }

    val shown = if (dragging) dragValue else position
    val fraction = if (total > 0) (shown.toFloat() / total).coerceIn(0f, 1f) else 0f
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
                    if (landed != position) seek(landed)
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(barHeight)
                .clip(CircleShape)
                .background(inactiveColor)
        )
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(barHeight)
                .clip(CircleShape)
                .background(activeColor)
        )
        if (showThumb && total > 0) {
            BoxWithConstraints(Modifier.fillMaxWidth().height(touchHeight)) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = (maxWidth * fraction) - thumbSize / 2)
                        .size(thumbSize)
                        .clip(CircleShape)
                        .background(activeColor)
                )
            }
        }
    }
}

/** Time under a seek bar: tabular figures so the clock does not jitter as it counts. */
@Composable
fun SeekTimes(
    position: Long,
    duration: Long,
    modifier: Modifier = Modifier,
    color: Color = Color.White.copy(alpha = 0.62f)
) {
    Row(modifier.fillMaxWidth().padding(top = 2.dp, start = 2.dp, end = 2.dp)) {
        Text(formatTime(position), style = VeloNumberStyle, color = color)
        Spacer(Modifier.weight(1f))
        Text(formatTime(duration), style = VeloNumberStyle, color = color)
    }
}

/** Seek bar plus its two timestamps, the block every player pane shows. */
@Composable
fun PlayerSeekBlock(
    position: Long,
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
    position: Long,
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
    position: Long,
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
