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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.velomusic.app.cast.CastController
import com.velomusic.app.data.MediaDevice
import com.velomusic.app.data.MediaRoutes
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.delay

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

    // ---- Chromecast (v2.15.4) --------------------------------------------------------
    // The Cast SDK's own routes: until this release the app had no Cast SDK, so this list was
    // always empty. While the sheet is open the route list is kept live by a router callback;
    // the session state is read a couple of times a second only while the sheet is visible.
    val castAvailable = remember { CastController.available(context) }
    var castRoutes by remember { mutableStateOf(CastController.routes(context)) }
    var castName by remember { mutableStateOf(CastController.sessionName()) }
    var castPlaying by remember { mutableStateOf(CastController.isPlaying()) }
    var castNotice by remember { mutableStateOf<String?>(null) }
    var sentFor by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        val undo = CastController.watch(context) {
            castRoutes = CastController.routes(context)
            castName = CastController.sessionName()
        }
        onDispose { undo() }
    }
    val screenActive = rememberScreenActive()
    LaunchedEffect(screenActive) {
        // v2.15.8: the 800ms poll only runs while the sheet is on a screen in front.
        if (!screenActive) return@LaunchedEffect
        while (true) {
            val name = CastController.sessionName()
            val connected = CastController.isConnected()
            castName = if (connected) name else null
            castPlaying = CastController.isPlaying()
            castRoutes = CastController.routes(context)
            if (connected && sentFor != name) {
                // A session has just come up: hand it the song the phone is on.
                if (CastController.sendCurrent()) {
                    sentFor = name
                    castNotice = "${name ?: "크롬캐스트"}로 재생을 보냈습니다"
                }
            }
            delay(800)
        }
    }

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

            // ---- Chromecast devices (Velo Cast SDK pipeline) ----
            Text(
                "크롬캐스트",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            if (!castAvailable) {
                Text(
                    "이 기기에서 Google Cast를 쓸 수 없습니다(Play 서비스 확인 필요).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else if (castRoutes.isEmpty()) {
                Text(
                    "같은 Wi-Fi에 있는 Chromecast를 찾는 중입니다…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
            castRoutes.forEach { route ->
                val name = route.name?.toString()?.takeIf { it.isNotBlank() } ?: "Chromecast"
                val selected = route.isSelected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (selected) Velo.wash(0.07f) else Velo.Surface)
                        .clickable {
                            if (selected) {
                                CastController.disconnect(context)
                                sentFor = null
                                castNotice = "캐스트 연결을 끊었습니다"
                            } else if (CastController.connect(context, route)) {
                                castNotice = "$name 에 연결하는 중…"
                            } else {
                                castNotice = "$name 에 연결하지 못했습니다"
                            }
                            castRoutes = CastController.routes(context)
                        }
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
                        Icon(VeloIcons.Video, null, tint = if (selected) Velo.Accent else Velo.Text, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleMedium, color = Velo.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                selected && castPlaying -> "캐스트 · 재생 중"
                                selected -> "연결됨"
                                else -> "탭해서 연결"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) Velo.Teal else Velo.Muted2,
                            maxLines = 1
                        )
                    }
                    Text(
                        if (selected) "연결 해제" else "연결",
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
            castNotice?.let { text ->
                Text(text, style = MaterialTheme.typography.labelMedium, color = Velo.Teal, modifier = Modifier.padding(top = 4.dp))
            }
            if (castName != null) {
                Spacer(Modifier.height(6.dp))
                VeloFlowButton(
                    text = "지금 곡을 캐스트로 보내기",
                    onClick = {
                        castNotice = if (CastController.sendCurrent()) "${castName}로 보냈습니다" else "지금 보낼 수 있는 곡이 없습니다"
                    },
                    primary = true,
                    arrow = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
            Spacer(Modifier.height(12.dp))
            Text(
                "이 기기의 소리",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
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
