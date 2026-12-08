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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.IssueReports
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.theme.Velo

/**
 * The settings this release adds (v2.7.0): what the statistics count, the player's page
 * order, the first-run tour, and the reports kept on the device.
 *
 * One file so the page stays a list of groups and each group's own rules live together.
 */

/** Whether YouTube videos count, and the two labels that depend on YouTube rows. */
@Composable
fun YoutubeSettingsSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val inStats by settings.includeYoutubeInStats.collectAsStateWithLifecycle()
    var badgeArtist by remember { mutableStateOf(settings.youtubeMusicBadgeArtist) }
    var followNews by remember { mutableStateOf(settings.followNewsEnabled) }

    Column(modifier.fillMaxWidth()) {
        SettingSwitch(
            title = "유튜브 영상도 청취로 집계",
            detail = if (inStats) {
                "유튜브 탭에서 본 영상도 통계·Moment·추천에 들어갑니다."
            } else {
                "유튜브 탭의 일반 영상은 통계·Moment·추천에서 빠집니다. 음악은 그대로 집계됩니다."
            },
            on = inStats
        ) {
            settings.setIncludeYoutubeInStats(it)
            LibraryStore.get(context).refreshTaste()
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
        Spacer(Modifier.height(14.dp))
        SettingSwitch(
            title = "유튜브 뮤직 배지에 아티스트 표시",
            detail = if (badgeArtist) "배지에 YouTube Music과 함께 아티스트 이름이 나옵니다."
            else "배지에는 YouTube Music만 표시합니다.",
            on = badgeArtist
        ) {
            badgeArtist = it
            settings.youtubeMusicBadgeArtist = it
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
        Spacer(Modifier.height(14.dp))
        SettingSwitch(
            title = "팔로우 아티스트 새 소식",
            detail = if (followNews) "팔로우한 아티스트의 새 싱글·앨범이 나오면 알려 줍니다."
            else "새 소식을 확인하지 않습니다.",
            on = followNews
        ) {
            followNews = it
            settings.followNewsEnabled = it
        }
    }
}

/** The order the phone player's pages sit in, moved with the two keys on each row. */
@Composable
fun PlayerPageOrderSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    var order by remember { mutableStateOf(settings.playerPageOrder()) }
    Column(modifier.fillMaxWidth()) {
        Text(
            "스와이프로 넘길 때의 순서입니다. 기본 플레이어는 항상 첫 장에 둡니다.",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            lineHeight = 17.sp
        )
        Spacer(Modifier.height(10.dp))
        order.forEachIndexed { index, page ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .background(Velo.wash(0.04f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.width(18.dp)
                )
                Icon(PlayerPages.icon(page), null, tint = Velo.Muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(9.dp))
                Text(
                    PlayerPages.label(page),
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 14.sp,
                    color = Velo.Text,
                    modifier = Modifier.weight(1f)
                )
                OrderKey("▲", enabled = index > 1) {
                    order = PlayerPages.moved(order, page, -1)
                    settings.setPlayerPageOrder(order)
                }
                Spacer(Modifier.width(4.dp))
                OrderKey("▼", enabled = index in 1 until order.lastIndex) {
                    order = PlayerPages.moved(order, page, 1)
                    settings.setPlayerPageOrder(order)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "기본 플레이어(첫 장)는 옮길 수 없습니다. 순서는 저장되어 다음에 열 때도 그대로입니다.",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )
    }
}

@Composable
private fun OrderKey(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Velo.Surface2)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) Velo.Text else Velo.Muted2,
            fontSize = 10.sp
        )
    }
}

/** A row with a switch, shared by the YouTube group and the followers' news. */
@Composable
fun SettingSwitch(
    title: String,
    detail: String,
    on: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text, maxLines = 1)
            Text(
                detail,
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                maxLines = 2,
                lineHeight = 16.sp
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .width(52.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(if (on) Velo.Text else Velo.Surface3)
                .clickable { onChange(!on) }
        ) {
            Box(
                Modifier
                    .padding(3.dp)
                    .then(
                        if (on) Modifier.padding(start = 22.dp) else Modifier
                    )
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (on) Velo.Bg else Velo.Muted2)
            )
        }
    }
}

/** The reports kept on the device, newest first, with copy and clear. */
@Composable
fun ReportHistorySection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var reports by remember { mutableStateOf(IssueReports.recent(context)) }
    var copiedAt by remember { mutableStateOf<Long?>(null) }
    Column(modifier.fillMaxWidth()) {
        Text(
            "이 기기에 남긴 신고 ${reports.size}건",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2
        )
        Spacer(Modifier.height(8.dp))
        if (reports.isEmpty()) {
            Text(
                "곡 더보기나 가사 패널에서 신고하면 여기에 쌓입니다. 서버로 자동 전송되지는 않습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = Velo.Muted2,
                lineHeight = 18.sp
            )
        }
        reports.take(8).forEach { report ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .background(Velo.wash(0.04f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${report.kindLabel} · ${report.title}",
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 13.sp,
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOfNotNull(
                            report.artist.takeIf { it.isNotBlank() },
                            if (report.at > 0L) {
                                java.text.SimpleDateFormat("M월 d일 HH:mm", java.util.Locale.KOREA)
                                    .format(java.util.Date(report.at))
                            } else null
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 1
                    )
                }
                Text(
                    if (copiedAt == report.at) "복사됨" else "복사",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Text,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Velo.Surface2)
                        .clickable {
                            IssueReports.copy(context, report)
                            copiedAt = report.at
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
        if (reports.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "신고 기록 모두 지우기",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Danger,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Velo.Surface2)
                    .clickable {
                        IssueReports.clear(context)
                        reports = emptyList()
                    }
                    .padding(horizontal = 13.dp, vertical = 8.dp)
            )
        }
    }
}

/** Artists whose listens were deleted, and the key that counts them again. */
@Composable
fun RestoreHistorySection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { LibraryStore.get(context) }
    val library by store.state.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth()) {
        Text(
            "청취 기록에서 지운 아티스트",
            style = MaterialTheme.typography.titleMedium,
            color = Velo.Text
        )
        Spacer(Modifier.height(3.dp))
        if (library.hiddenHistoryArtists.isEmpty()) {
            Text(
                "나 탭의 자주 듣는 아티스트를 길게 누르면 그 기록을 지울 수 있습니다. 지운 아티스트는 여기 모여 다시 집계할 수 있습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = Velo.Muted2,
                lineHeight = 18.sp
            )
        } else {
            library.hiddenHistoryArtists.forEach { name ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .background(Velo.wash(0.04f))
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 13.5.sp,
                        color = Velo.Text,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "다시 집계",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Text,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Surface2)
                            .clickable { store.restoreArtistHistory(name) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "다시 집계해도 지운 기록 자체는 돌아오지 않습니다. 앞으로 그 아티스트의 곡을 들으면 새로 쌓입니다.",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
        }
    }
}

/**
 * The last crash, on this device (v2.7.0).
 *
 * Android writes nothing an app can read after a crash unless the app records it itself;
 * the handler in VeloApp keeps the last one in `last_crash.txt`, and this row shows its time
 * and offers the text for the clipboard. The stack trace never leaves the phone by itself.
 */
@Composable
fun LastCrashRow(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(readLastCrash(context)) }
    var copied by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "마지막 오류 로그",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text
                )
                Text(
                    if (text == null) "기록된 오류가 없습니다."
                    else "앱이 마지막으로 멈춘 기록이 있습니다 · " + crashSummary(text.orEmpty()),
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 2
                )
            }
            if (text != null) {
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
                                    android.content.ClipData.newPlainText("VeloMusic 오류", text.orEmpty())
                                )
                            }
                            copied = true
                        }
                        .padding(horizontal = 13.dp, vertical = 8.dp)
                )
            }
        }
        if (text != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text.orEmpty().lineSequence().take(4).joinToString("\n"),
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 4
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "기록 지우기",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Danger,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Velo.Surface2)
                    .clickable {
                        runCatching { java.io.File(context.filesDir, "last_crash.txt").delete() }
                        text = null
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            )
        }
    }
}

private fun readLastCrash(context: android.content.Context): String? {
    val file = runCatching { java.io.File(context.filesDir, "last_crash.txt") }.getOrNull() ?: return null
    if (!file.exists()) return null
    return runCatching { file.readText().take(20_000) }.getOrNull()
}

private fun crashSummary(text: String): String {
    val line = text.lineSequence().firstOrNull { it.startsWith("오류:") }
    return line?.removePrefix("오류:")?.take(80) ?: "내용 보기"
}

/** The row that plays the first-run tour again. */
@Composable
fun OnboardingReplayRow(onReplay: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .clickable(onClick = onReplay)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(VeloIcons.Sparkle, null, tint = Velo.Muted, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "온보딩 다시 보기",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1
            )
            Text(
                "환영·로그인·테마·제스처 안내를 처음부터 다시 봅니다",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 1
            )
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(16.dp))
    }
}

/** A labelled value row with an arrow, for the storage page and other doors. */
@Composable
fun DoorRow(
    title: String,
    detail: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: androidx.compose.ui.graphics.Color = Velo.Text
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = tint, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(detail, style = MaterialTheme.typography.labelMedium, color = Velo.Muted2, maxLines = 2)
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(17.dp))
    }
}
