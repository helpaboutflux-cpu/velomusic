package com.velomusic.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.LkAuth
import com.velomusic.app.data.RemoteControl
import com.velomusic.app.data.RemoteNow
import com.velomusic.app.data.RemoteView
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.theme.Velo

/**
 * Velo Connect: the account's other device, at the top of the home screen.
 *
 * The card is the same set of keys the other device answers to - play/pause, previous,
 * next - plus the rows that device is about to play. The queue is folded away by default:
 * the card stays one line tall while a song is playing elsewhere, and a tap on the queue row
 * opens it when the listener actually wants to see what is coming.
 *
 * A press is not a local action: it writes a command row the other device reads, so this
 * phone never needs that device's screen. Nothing here is composed when the account is
 * signed out or the other device has not played for a while (see [RemoteControl.freshest]).
 */
@Composable
fun VeloConnectCard(
    remote: RemoteView,
    modifier: Modifier = Modifier,
    /** The home card carries its own title; inside settings the section already has one. */
    withLabel: Boolean = true,
    onOpenSettings: (() -> Unit)? = null
) {
    val peer = remote.peer?.takeIf { it.hasTrack } ?: return
    var queueOpen by remember(peer.deviceId) { mutableStateOf(false) }
    val chevron by animateFloatAsState(
        targetValue = if (queueOpen) 180f else 0f,
        animationSpec = tween(260),
        label = "connectChevron"
    )

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, RoundedCornerShape(22.dp))
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        if (withLabel) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(6.dp).clip(CircleShape).background(Velo.Accent)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    "VELO CONNECT",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp),
                    color = Velo.Muted2
                )
                Spacer(Modifier.weight(1f))
                Text(
                    peer.deviceName,
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Velo.Surface2)
                        .clickable(enabled = onOpenSettings != null) { onOpenSettings?.invoke() }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Spacer(Modifier.height(9.dp))
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                ArtImage(peer.thumbnail, Modifier.size(52.dp), corner = 12.dp, iconSize = 20.dp)
                if (peer.playing) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(Velo.Bg.copy(alpha = 0.82f))
                            .padding(3.dp)
                    ) {
                        // v2.15.8: the equaliser only moves while the card is on a visible tab
                        // of a screen in front (it used to animate behind other tabs too).
                        PlayingBars(color = Velo.Accent, animate = LocalTabActive.current && rememberScreenActive())
                    }
                }
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    peer.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                    color = Velo.Text,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    listOfNotNull(
                        peer.artist.takeIf { it.isNotBlank() },
                        if (peer.playing) "재생 중" else "일시정지"
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            ConnectKey(VeloIcons.Previous, "이전 곡") { RemoteControl.send("previous") }
            Spacer(Modifier.width(2.dp))
            ConnectKey(
                if (peer.playing) VeloIcons.Pause else VeloIcons.Play,
                if (peer.playing) "일시정지" else "재생",
                filled = true
            ) { RemoteControl.send("toggle") }
            Spacer(Modifier.width(2.dp))
            ConnectKey(VeloIcons.Next, "다음 곡") { RemoteControl.send("next") }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Velo.Surface2)
                .clickable { queueOpen = !queueOpen }
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(VeloIcons.Queue, null, tint = Velo.Muted, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (peer.hasQueueList) "재생 대기열 ${peer.queueTracks.size}곡" else "재생 대기열 ${peer.queueSize}곡",
                style = MaterialTheme.typography.labelLarge,
                color = Velo.Text,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (queueOpen) "접기" else "펼치기",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                VeloIcons.ChevronDown,
                null,
                tint = Velo.Muted,
                modifier = Modifier
                    .size(15.dp)
                    .graphicsLayer { rotationZ = chevron }
            )
        }

        AnimatedVisibility(
            visible = queueOpen,
            enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { -it / 6 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { -it / 6 }
        ) {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                if (!peer.hasQueueList || peer.queueTracks.isEmpty()) {
                    Text(
                        "다른 기기가 대기열의 곡 정보를 아직 보내지 않았습니다. 그 기기에서 다음 곡이 시작되면 여기에 나옵니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    )
                } else {
                    // A short list inside the card, never a scroller of its own: the home
                    // page keeps its one scroll, and the card cannot grow into the section
                    // under it. Six rows are enough to know what is coming.
                    Column(Modifier.fillMaxWidth()) {
                        peer.queueTracks.take(6).forEachIndexed { index, row ->
                            val current = index == peer.queueIndex
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(11.dp))
                                    .clickable {
                                        // The row's song travels with the key: the other
                                        // device's queue may have moved on since it published,
                                        // and then this row number means another song.
                                        RemoteControl.jump(index, row.id)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box {
                                    ArtImage(row.thumbnail, Modifier.size(34.dp), corner = 8.dp, iconSize = 13.dp)
                                    if (current) {
                                        NowPlayingOverlay(
                                            peer.playing,
                                            corner = 8.dp,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        row.title,
                                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.sp),
                                        color = if (current) Velo.Text else Velo.Text.copy(alpha = 0.9f),
                                        fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        row.artist,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Velo.Muted2,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (current) {
                                    Text(
                                        "재생 중",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Velo.Accent
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        remote.error?.let { error ->
            Spacer(Modifier.height(6.dp))
            Text(error, style = MaterialTheme.typography.labelSmall, color = Velo.Danger)
        }
    }
}

@Composable
private fun ConnectKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    filled: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(if (filled) 40.dp else 34.dp)
            .clip(CircleShape)
            .background(if (filled) Velo.Text else Velo.Surface2)
            .border(0.8.dp, if (filled) Velo.Text else Velo.Line, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (filled) Velo.Bg else Velo.Text,
            modifier = Modifier.size(if (filled) 18.dp else 16.dp)
        )
    }
}

/**
 * 설정 > Velo Connect: the switches and the same card, so the listener can see what the
 * home screen will show before going back to it.
 */
@Composable
fun VeloConnectSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val remote by RemoteControl.state.collectAsStateWithLifecycle()
    var enabled by remember { mutableStateOf(settings.remoteControlEnabled) }
    var onHome by remember { mutableStateOf(settings.connectHomeCard) }
    val signedIn = LkAuth.isSignedIn

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Velo Connect", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                Text(
                    when {
                        !enabled -> "꺼져 있습니다. 켜면 이 계정의 폰·태블릿·웹이 서로의 재생을 보고 조종합니다."
                        !signedIn -> "LK 계정으로 로그인하면 폰과 태블릿이 서로의 재생을 제어합니다."
                        remote.active -> "지금 다른 기기에서 ${remote.peer?.title.orEmpty()} 재생 중입니다."
                        else -> "다른 기기에서 재생을 시작하면 여기에 그 곡과 대기열이 나타납니다."
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 3
                )
            }
            Spacer(Modifier.width(12.dp))
            ToggleDot(on = enabled) {
                enabled = !enabled
                RemoteControl.setEnabled(context, enabled)
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("홈 화면 맨 위에 표시", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                Text(
                    if (onHome) {
                        "다른 기기에서 재생 중일 때만 카드가 나타납니다."
                    } else {
                        "홈에는 나타나지 않고, 이 설정에서만 다른 기기를 조종합니다."
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 2
                )
            }
            Spacer(Modifier.width(12.dp))
            ToggleDot(on = onHome) {
                onHome = !onHome
                settings.connectHomeCard = onHome
            }
        }

        if (enabled && remote.active) {
            Spacer(Modifier.height(12.dp))
            VeloConnectCard(remote = remote, withLabel = false)
        }
    }
}

@Composable
private fun ToggleDot(on: Boolean, onToggle: () -> Unit) {
    Box(
        Modifier
            .width(52.dp)
            .height(30.dp)
            .clip(CircleShape)
            .background(if (on) Velo.Text else Velo.Surface3)
            .clickable(onClick = onToggle)
    ) {
        Box(
            Modifier
                .padding(3.dp)
                .graphicsLayer { translationX = if (on) 22.dp.toPx() else 0f }
                .size(24.dp)
                .clip(CircleShape)
                .background(if (on) Velo.Bg else Velo.Muted2)
        )
    }
}
