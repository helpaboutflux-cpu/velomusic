package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.data.MediaDevice
import com.velomusic.app.data.MediaRoutes
import com.velomusic.app.ui.theme.Velo

/**
 * The speakers sheet: Bluetooth, the headset, a cast route, and the volume they play at
 * (v2.7.0).
 *
 * The list is the system's own - the same devices the phone's volume panel shows - and the
 * key on a device switches the sound to it or back to this phone. The volume is the media
 * stream's, so it is the number a Bluetooth speaker or a cast route hears.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var devices by remember { mutableStateOf(MediaRoutes.devices(context)) }
    var notice by remember { mutableStateOf<String?>(null) }
    var volume by remember { mutableIntStateOf(MediaRoutes.volume(context)) }
    val maxVolume = remember { MediaRoutes.maxVolume(context).coerceAtLeast(1) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
                .navigationBarsPadding()
        ) {
            Text(
                "오디오 기기",
                style = MaterialTheme.typography.headlineSmall,
                color = Velo.Text,
                fontWeight = FontWeight.Bold
            )
            Text(
                "블루투스·이어폰·캐스트로 재생할 기기를 고르고 음량을 조절합니다.",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2
            )
            Spacer(Modifier.height(14.dp))
            devices.forEach { device ->
                DeviceRow(device) {
                    notice = MediaRoutes.select(context, device)
                    devices = MediaRoutes.devices(context)
                }
            }
            if (devices.size <= 1) {
                Text(
                    "연결된 블루투스·캐스트 기기가 없습니다. 기기를 페어링하면 이 목록에 나타납니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
            notice?.let { text ->
                Spacer(Modifier.height(8.dp))
                Text(text, style = MaterialTheme.typography.labelMedium, color = Velo.Teal)
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(VeloIcons.Volume, null, tint = Velo.Muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "음량",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${(volume * 100 / maxVolume)}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Muted2
                )
            }
            Slider(
                value = volume.toFloat(),
                onValueChange = {
                    volume = it.toInt()
                    MediaRoutes.setVolume(context, volume)
                },
                valueRange = 0f..maxVolume.toFloat(),
                steps = (maxVolume - 1).coerceAtLeast(0),
                colors = SliderDefaults.colors(
                    thumbColor = Velo.Text,
                    activeTrackColor = Velo.Accent,
                    inactiveTrackColor = Velo.wash(0.12f)
                )
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "재생 중인 기기의 볼륨입니다. 이 값은 휴대폰의 미디어 음량과 같습니다.",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
        }
    }
}

@Composable
private fun DeviceRow(device: MediaDevice, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (device.selected) Velo.wash(0.07f) else Velo.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Velo.wash(0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                when (device.kind) {
                    "bluetooth" -> VeloIcons.Volume
                    "cast" -> VeloIcons.Video
                    "headset" -> VeloIcons.Wave
                    else -> VeloIcons.Music
                },
                null,
                tint = if (device.selected) Velo.Accent else Velo.Text,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                device.name,
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (device.selected) "지금 이 기기로 재생 중" else device.label,
                style = MaterialTheme.typography.labelSmall,
                color = if (device.selected) Velo.Teal else Velo.Muted2,
                maxLines = 1
            )
        }
        if (device.selected) {
            Text(
                "사용 중",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.AccentSoft,
                maxLines = 1
            )
        } else if (device.canDisconnect) {
            Text(
                "연결",
                style = MaterialTheme.typography.labelLarge,
                color = Velo.Text,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Velo.Surface2)
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}
