package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.audio.AudioEffects
import com.velomusic.app.ui.theme.Velo
import kotlin.math.roundToInt

/**
 * The equaliser, inline in settings and drawn as the five vertical faders of the design:
 * a dB scale on the left, one band per column, and the presets as pills underneath.
 *
 * Presets set all five bands in one tap; dragging a fader moves one band and switches the
 * label to the custom value. When the device refuses an audio effect the panel says so
 * instead of pretending.
 */
@Composable
fun EqualizerPanel() {
    val state by AudioEffects.state.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (state.attached) "재생 중인 소리에 바로 적용됩니다"
                    else "재생을 시작하면 소리에 적용됩니다",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(if (state.enabled) Velo.Text else Velo.Surface2)
                    .clickable { AudioEffects.setEnabled(!state.enabled) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    if (state.enabled) "ON" else "OFF",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.enabled) Velo.Bg else Velo.Muted
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(Modifier.fillMaxWidth()) {
            // The dB scale, printed beside the faders as in the reference.
            Column(
                Modifier
                    .width(38.dp)
                    .height(150.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text("+10dB", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = Velo.Muted2)
                Text("0dB", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = Velo.Muted2)
                Text("-10dB", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = Velo.Muted2)
            }
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                AudioEffects.bandLabels.forEachIndexed { index, label ->
                    val value = state.levels.getOrNull(index) ?: 0
                    BandFader(
                        label = label,
                        value = value,
                        enabled = state.enabled,
                        onValue = { AudioEffects.setBand(index, it) }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Preset pills.
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            AudioEffects.presets.take(5).forEach { preset ->
                val selected = preset.name == state.preset
                Text(
                    preset.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 11.sp,
                    color = if (selected) Velo.Bg else Velo.Muted,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (selected) Velo.Text else Velo.Surface2)
                        .clickable { AudioEffects.setPreset(preset.name) }
                        .padding(vertical = 8.dp),
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(9.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.available) "기기 이퀄라이저에 저장된 값을 적용합니다"
                else "이 기기에서는 오디오 효과를 열 수 없습니다",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                modifier = Modifier.weight(1f)
            )
            Text(
                "초기화",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Text,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Velo.Surface2)
                    .clickable { AudioEffects.reset() }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

/**
 * One vertical fader. It is drawn (not a rotated Slider) so the track and the knob keep the
 * exact weights of the reference and a drag maps straight to dB without coordinate tricks.
 */
@Composable
private fun BandFader(
    label: String,
    value: Int,
    enabled: Boolean,
    onValue: (Int) -> Unit
) {
    var height by remember { mutableIntStateOf(1) }
    val range = 12f
    val fraction = ((value + range) / (range * 2f)).coerceIn(0f, 1f)

    fun fromY(y: Float): Int {
        val f = (1f - (y / height.toFloat().coerceAtLeast(1f))).coerceIn(0f, 1f)
        return ((f * range * 2f) - range).roundToInt().coerceIn(-12, 12)
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "$value",
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            color = if (enabled) Velo.Text else Velo.Muted2
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .size(width = 30.dp, height = 118.dp)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        onValue(fromY(change.position.y))
                    }
                }
                .onSizeChanged { height = it.height },
            contentAlignment = Alignment.Center
        ) {
            // The groove: a thin line with the zero mark and faint ticks.
            Box(Modifier.width(1.5.dp).fillMaxHeight(0.94f).background(Velo.Surface3))
            Box(
                Modifier
                    .align(Alignment.Center)
                    .width(16.dp)
                    .height(0.8.dp)
                    .background(Velo.Line)
            )
            // The filled part, from the zero point to the knob.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .width(1.5.dp)
                    .fillMaxHeight(((fraction - 0.5f).coerceAtLeast(0f)) * 0.94f)
                    .background(if (enabled) Velo.Text else Velo.Muted2)
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = ((fraction * 0.94f) * 118f).dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(if (enabled) Velo.Text else Velo.Muted2)
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            color = Velo.Muted2,
            maxLines = 1
        )
    }
}
