package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.StartupLoadMode
import com.velomusic.app.net.UpdateChecker
import com.velomusic.app.player.PlaybackLog
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.BatteryGuard

/**
 * 백그라운드 재생 보호 (v2.9.3): whether One UI may put the app to sleep, and the one tap that
 * changes it.
 *
 * "노래 듣다가 앱이 꺼져" / "중간에 끊겨" is often this setting rather than the app: a phone
 * that has not seen the app for a while freezes it, and the music stops with the process.
 * The row shows the state the system reports and opens the screen where 배터리 > 제한 없음 is
 * set; the state is read again the moment the listener comes back.
 */
@Composable
fun BackgroundPlaySection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var unrestricted by remember { mutableStateOf(BatteryGuard.isUnrestricted(context)) }
    // Read again the moment the listener comes back from the system's own screen.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                unrestricted = BatteryGuard.isUnrestricted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable {
                    BatteryGuard.open(context)
                    unrestricted = BatteryGuard.isUnrestricted(context)
                }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "백그라운드 재생 보호",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text
                )
                Text(
                    BatteryGuard.label(unrestricted),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (unrestricted) Velo.Teal else Velo.Accent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                if (unrestricted) "설정 열기" else "바로 설정",
                style = MaterialTheme.typography.labelLarge,
                color = Velo.Text,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Velo.Surface2)
                    .padding(horizontal = 13.dp, vertical = 8.dp)
            )
        }
        Text(
            BatteryGuard.detail(unrestricted),
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            lineHeight = 15.sp
        )
    }
}

/**
 * 시작 로딩 (v2.9.2): whether the home fills itself in pieces or all at once.
 *
 * The listener's own read of the slow first screen was "한번에 다 불러오느라 느린거 같네",
 * and they asked for the choice rather than one answer for everyone. Two rows, the chosen one
 * marked, applied on the next entry into the home.
 */
@Composable
fun StartupLoadSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val current by settings.startupLoad.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth()) {
        Text("시작 로딩", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Text(
            "앱을 열 때 홈을 어떤 순서로 채울지 고릅니다.",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            maxLines = 2
        )
        Spacer(Modifier.height(8.dp))
        StartupLoadMode.entries.forEach { option ->
            val selected = option == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Velo.wash(0.06f) else Velo.Surface2.copy(alpha = 0f))
                    .clickable { settings.setStartupLoad(option) }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 14.sp,
                        color = Velo.Text
                    )
                    Text(
                        option.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    Modifier
                        .width(20.dp)
                        .height(20.dp)
                        .clip(CircleShape)
                        .background(if (selected) Velo.Text else Velo.Surface3)
                        .border(1.dp, if (selected) Velo.Text else Velo.Line, CircleShape)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "다음에 앱을 열 때부터 적용됩니다 · 지금은 ‘${current.label}’",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )
    }
}

/**
 * 재생 진단 로그 (v2.9.2; files since v2.9.3): the last things the player did, for the clipboard.
 *
 * A report like "두 곡 나오면 끊긴다" can only be fixed by knowing which of the ways it
 * stopped actually happened - a finished queue, a stream error, an empty refill, a player
 * left IDLE. The lines stay in memory and in this app's own file; the copy key is the only
 * way they leave it. Because the file survives the process, a report made after the app
 * closed still shows the songs and the reason from before it went.
 */
@Composable
fun PlaybackLogSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val startup by settings.startupLoad.collectAsStateWithLifecycle()
    val version by PlaybackLog.version.collectAsStateWithLifecycle()
    val lines = remember(version) { PlaybackLog.snapshot() }
    var copied by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "재생 진단 로그",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text
                )
                Text(
                    if (lines.isEmpty()) "이번 실행에서 기록된 재생 이벤트가 없습니다."
                    else "${lines.size}줄",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 2
                )
            }
            if (lines.isNotEmpty()) {
                Text(
                    if (copied) "복사됨" else "복사",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Text,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Velo.Surface2)
                        .clickable {
                            runCatching {
                                val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                    as android.content.ClipboardManager
                                manager.setPrimaryClip(
                                    android.content.ClipData.newPlainText(
                                        "VeloMusic 재생 진단",
                                        PlaybackLog.text(UpdateChecker.currentVersion(), startup.label)
                                    )
                                )
                            }
                            copied = true
                        }
                        .padding(horizontal = 13.dp, vertical = 8.dp)
                )
            }
        }
        if (lines.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (open) "접기" else "내용 보기",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { open = !open }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "지우기",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Danger,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            PlaybackLog.clear()
                            copied = false
                            open = false
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            if (open) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Velo.Surface2)
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    lines.asReversed().forEach { line ->
                        Text(
                            line,
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }
}
