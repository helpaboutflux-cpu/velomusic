package com.velomusic.app.ui

import androidx.compose.animation.animateContentSize
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.BuildConfig
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.BlockStore
import com.velomusic.app.data.LibraryBackup
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.LkAuth
import com.velomusic.app.data.Listening
import com.velomusic.app.data.Monthly
import com.velomusic.app.data.MonthDigest
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.RecoveryDiagnosis
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.TasteCenter
import com.velomusic.app.data.VeloSync
import com.velomusic.app.net.UpdateChecker
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The "나" tab: who is signed in, how much has been listened to, and every setting.
 *
 * It is the one place the listener needs for account, statistics and preferences, so the
 * top-right gear on the other screens is no longer the only way into settings.
 */
@Composable
fun MeScreen(
    vm: MainViewModel,
    onOpenStats: () -> Unit,
    onOpenRecap: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenYouTubeLogin: () -> Unit,
    onSignOutYouTube: () -> Unit,
    /** The artist shelf, behind 팔로우 중인 아티스트 > 모두 보기 (v2.7.0). */
    onOpenArtists: () -> Unit = {},
    /** An artist, from a face or a row of this page. */
    onOpenArtist: (String) -> Unit = {},
    /** The dedicated 백업 및 복구 page (v2.15.19): sync, recovery, snapshots and the JSON file. */
    onOpenBackup: () -> Unit = {}
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val sync by VeloSync.state.collectAsStateWithLifecycle()
    val lk by LkAuth.session.collectAsStateWithLifecycle()
    val connect by com.velomusic.app.data.RemoteControl.state.collectAsStateWithLifecycle()
    // The numbers are summed once per history, off the main thread: this page used to walk
    // 925 listens inside its own composition (v2.13.0).
    val stats = rememberStats(library.playEvents)
    val month = rememberMonth(library)
    var connectOpen by remember { mutableStateOf(false) }
    var castOpen by remember { mutableStateOf(false) }

    // One scroll, like every other tab: the account, the Moment banner, the numbers, then
    // Velo Connect and settings, all the way to the bottom of the page. The two keys used
    // to be pinned above the tab bar, so the page ended where they began and the list under
    // them was cut short (the v2.0.2 screenshot). Nothing is fixed any more: the room the
    // mini player and the tab bar need is the list's own bottom padding, the same as on
    // 홈 and 보관함 (v2.1.0).
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // The artist shelves read one cover map and one list of most-heard artists, built once
    // per library change rather than inside the list's own builder (v2.7.0).
    val topArtists = stats.topArtists
    val artistCovers = remember(library) {
        val out = HashMap<String, String?>()
        (library.recent + library.favorites).forEach { track ->
            if (track.artist.isNotBlank()) out.putIfAbsent(track.artist, track.thumbnail)
        }
        out
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MagazineListInset)
    ) {
        // The corner gear is back on this page only (v2.7.0, the listener's request): the
        // 나 tab is where a listener looks for settings, so one tap in the corner reaches
        // them as well as the black button at the foot.
        item {
            MagazineTitle(title = "나") {
                HeaderCircleButton(VeloIcons.Settings, "설정", onOpenSettings, classicGlyph = true)
            }
        }

        // ① LK 계정
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "LK 계정") {
                    // v2.15.19: the card is slim - sync, backup/recovery and sign out only.
                    // Recovery, diagnostics and the JSON backup file moved to their own
                    // page (백업 및 복구), behind the 백업 · 복구 > key, so the listener's
                    // Moment banner and statistics sit right under the account again.
                    LkAccountCard(
                        signedIn = lk != null,
                        email = lk?.email.orEmpty(),
                        name = lk?.name.orEmpty(),
                        syncing = sync.syncing,
                        lastAt = sync.lastAt,
                        error = sync.error,
                        message = sync.message,
                        remoteEvents = sync.remoteEvents,
                        onOpenBackup = onOpenBackup
                    )
                }
            }
        }

        // ② Moment 배너: the listener's own covers flow through it (v2.6.0).
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                MomentFlowBanner(
                    plays = stats.plays,
                    artists = stats.topArtists.size,
                    hours = String.format(Locale.KOREA, "%.1f", stats.totalMs / 3_600_000.0),
                    period = month.label + " · 올해의 기록",
                    covers = remember(library) {
                        (library.recent.mapNotNull { it.thumbnail } + library.favorites.mapNotNull { it.thumbnail })
                            .distinct()
                            .take(6)
                    },
                    onOpen = onOpenRecap,
                    onOpenStats = onOpenStats
                )
            }
        }

        // ③ 청취 통계
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "청취 통계") {
                    StatsSummary(stats.totalMs, stats.plays, stats.trackCount, stats.currentStreak)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        MePill("상세 통계", filled = true) { onOpenStats() }
                        MePill("Moment 보기", filled = false) { onOpenRecap() }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "${month.label} 기록 · 처음 들은 곡 " +
                            (month.firstListen?.title ?: "아직 없음") +
                            " · 좋아요 ${month.liked.size}곡 · 새 재생목록 ${month.newPlaylists.size}개",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 3
                    )
                }
            }
        }

        // ③-1 자주 듣는 아티스트: a long press takes one out of the records.
        item {
            FrequentArtistSection(
                artists = topArtists.take(6),
                covers = artistCovers,
                onOpen = onOpenArtist,
                onRemoveHistory = { name -> vm.library.removeArtistHistory(name) }
            )
        }

        // ③-2 요일별 차트: the same sum the statistics page draws.
        item {
            WeekdayChartCard(
                byWeekday = stats.byWeekday,
                topWeekday = stats.topWeekday,
                totalMs = stats.totalMs,
                modifier = Modifier.padding(vertical = 6.dp)
            )
        }

        // ③-3 팔로우 중인 아티스트: everyone, in one row, with the days since the follow.
        item {
            FollowedArtistRail(
                names = library.followedArtists,
                followedAt = library.followedAt,
                covers = artistCovers,
                onOpen = onOpenArtist,
                onSeeAll = onOpenArtists,
                modifier = Modifier.padding(vertical = 6.dp)
            )
        }

        // ④ Velo Connect: another device of the account, and the sheet that explains it.
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Velo.Surface)
                        .border(0.8.dp, Velo.Line, RoundedCornerShape(20.dp))
                        .clickable { connectOpen = true }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Velo.Accent.copy(alpha = 0.10f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(VeloIcons.Wave, "Velo Connect", tint = Velo.Text, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Velo Connect",
                            style = MaterialTheme.typography.titleMedium,
                            color = Velo.Text,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        // Only what is actually true is written under the name: another
                        // device's song, or that the link is off. A line explaining what the
                        // card is for was decoration (v2.9.2).
                        val connectLine = when {
                            connect.peer?.hasTrack == true ->
                                "${connect.peer?.deviceName.orEmpty()} · ${connect.peer?.title.orEmpty()}"
                            connect.enabled -> null
                            else -> "꺼져 있음"
                        }
                        if (connectLine != null) {
                            Text(
                                connectLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(18.dp))
                }
            }
        }

        // ⑤ 설정: the last row of the page, one tap and no gear in any corner of the app.
        item {
            Box(Modifier.padding(horizontal = ScreenPad).padding(top = 4.dp, bottom = 10.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(CircleShape)
                        .background(Velo.Text)
                        .clickable(onClick = onOpenSettings),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(VeloIcons.Settings, "설정", tint = Velo.Bg, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "설정",
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 15.sp,
                        color = Velo.Bg,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    if (connectOpen) {
        com.velomusic.app.ui.VeloConnectSheet(
            remote = connect,
            onClose = { connectOpen = false },
            onOpenSettings = {
                connectOpen = false
                onOpenSettings()
            },
            onOpenAudio = {
                connectOpen = false
                castOpen = true
            }
        )
    }

    if (castOpen) {
        CastSheet(onDismiss = { castOpen = false })
    }
}

/** Velo Connect in its own sheet, from the foot of the 나 tab. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun VeloConnectSheet(
    remote: com.velomusic.app.data.RemoteView,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAudio: () -> Unit = {}
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Bg,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        // v2.15.36: the sheet has two pages - Velo Connect itself, and TV와 연결 (the TV's
        // realtime remote). The TV page replaces the content in the same sheet instead of
        // opening another sheet on top, so back returns to Velo Connect in one tap.
        var showTv by remember { mutableStateOf(false) }
        val tvLink by com.velomusic.app.data.TvConnect.state.collectAsStateWithLifecycle()
        if (showTv) {
            TvConnectPanel(onBack = { showTv = false })
        } else Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
                .navigationBarsPadding()
        ) {
            Text(
                "Velo Connect",
                style = MaterialTheme.typography.headlineSmall,
                color = Velo.Text,
                fontWeight = FontWeight.Bold
            )
            Text(
                "LK 계정의 다른 기기에서 재생 중인 곡을 이어 듣고, 재생을 제어합니다.",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2
            )
            Spacer(Modifier.height(12.dp))
            // v2.15.36: VeloMusic TV (velomusic-tv.pages.dev) as a realtime remote.
            TvConnectEntry(link = tvLink, onOpen = { showTv = true })
            Spacer(Modifier.height(14.dp))
            if (remote.peer?.hasTrack == true) {
                VeloConnectCard(remote = remote, withLabel = false)
                Spacer(Modifier.height(12.dp))
            } else {
                Text(
                    if (remote.enabled) {
                        "지금은 다른 기기에서 재생 중인 곡이 없습니다. 그 기기에서 곡을 재생하면 이 카드가 채워집니다."
                    } else {
                        "Velo Connect가 꺼져 있습니다. 설정에서 켜면 다른 기기의 재생을 이어받을 수 있습니다."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "기기 연결과 홈 카드 표시는 설정에서 바꿀 수 있습니다.",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2
            )
            Spacer(Modifier.height(10.dp))
            MePill("오디오 기기 · 블루투스", filled = false) { onOpenAudio() }
            Spacer(Modifier.height(8.dp))
            MePill("Velo Connect 설정 열기", filled = true) { onOpenSettings() }
        }
    }
}

private fun syncLine(signedIn: Boolean, lastAt: Long, count: Int): String = when {
    !signedIn -> "로그인하지 않았습니다"
    lastAt <= 0L -> "아직 동기화하지 않았습니다"
    else -> "마지막 동기화 ${ago(lastAt)} · 기록 ${count}건"
}

internal fun ago(at: Long): String {
    val diff = (System.currentTimeMillis() - at).coerceAtLeast(0L)
    return when {
        diff < 60_000 -> "방금"
        diff < 3_600_000 -> "${diff / 60_000}분 전"
        diff < 86_400_000 -> "${diff / 3_600_000}시간 전"
        else -> SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA).format(Date(at))
    }
}

@Composable
private fun StatsSummary(totalMs: Long, plays: Int, tracks: Int, streak: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        StatCell(Listening.durationLabel(totalMs), "누적 시간", Modifier.weight(1f))
        StatCell("$plays 회", "재생", Modifier.weight(1f))
        StatCell("$tracks 곡", "고유 곡", Modifier.weight(1f))
        StatCell("$streak 일", "연속", Modifier.weight(1f))
    }
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Velo.wash(0.05f))
            .padding(vertical = 11.dp, horizontal = 10.dp)
    ) {
        Text(
            value,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp),
            color = Velo.Text,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2, maxLines = 1)
    }
}

@Composable
private fun MonthSummary(month: MonthDigest) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                month.firstListen?.title?.let { "처음 들은 곡 · $it" } ?: "이번 달 기록이 아직 없습니다",
                style = MaterialTheme.typography.bodyMedium,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            month.lastListen?.title?.let { "마지막 곡 · $it" } ?: " ",
            style = MaterialTheme.typography.bodyMedium,
            color = Velo.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            StatCell("${month.distinctTracks} 곡", "들은 곡", Modifier.weight(1f))
            StatCell("${month.plays} 회", "재생", Modifier.weight(1f))
            StatCell("${month.liked.size} 곡", "좋아요", Modifier.weight(1f))
            StatCell("${month.newPlaylists.size} 개", "새 재생목록", Modifier.weight(1f))
        }
    }
}

/** One of the LK account card's three short keys: an equal-width pill (v2.15.19). */
@Composable
private fun AccountKey(
    label: String,
    filled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(40.dp)
            .clip(CircleShape)
            .background(if (filled) Velo.Text else Velo.Surface2)
            .border(0.8.dp, if (filled) Velo.Text else Velo.Line, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
            color = if (filled) Velo.Bg else Velo.Text,
            maxLines = 1
        )
    }
}

@Composable
internal fun MePill(label: String, filled: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = if (filled) Velo.Bg else Velo.Text,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (filled) Velo.Text else Velo.Surface2)
            .border(0.8.dp, if (filled) Velo.Text else Velo.Line, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp)
    )
}

/**
 * The LK account, signed in or with the sign-in form inline. There is no popup: the form
 * opens where the card is, and the six-digit code the LK mail carries is entered in the
 * same place.
 */
@Composable
fun LkAccountCard(
    signedIn: Boolean,
    email: String,
    name: String,
    syncing: Boolean,
    lastAt: Long,
    error: String?,
    message: String?,
    remoteEvents: Int,
    /** Opens the dedicated 백업 및 복구 page (v2.15.19). */
    onOpenBackup: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(SignInMode.Password) }
    var mail by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var codeSent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeError by remember { mutableStateOf(false) }
    var needsSignup by remember { mutableStateOf(false) }
    var webLogin by remember { mutableStateOf(false) }
    var confirmOut by remember { mutableStateOf(false) }

    if (signedIn) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(Velo.Accent.copy(alpha = 0.22f), Velo.Teal.copy(alpha = 0.22f)))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (syncing) VeloIcons.Cloud else VeloIcons.CloudDone,
                        null,
                        tint = Velo.Text,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        name.ifBlank { "LK 계정" },
                        style = MaterialTheme.typography.titleMedium,
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOf(
                            email,
                            syncingLine(syncing, lastAt),
                            if (remoteEvents > 0) "기록 ${remoteEvents}건" else ""
                        ).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error, style = MaterialTheme.typography.labelMedium, color = Velo.Danger)
            }
            if (message != null && error == null) {
                Spacer(Modifier.height(8.dp))
                Text(message, style = MaterialTheme.typography.labelMedium, color = Velo.Teal)
            }
            Spacer(Modifier.height(12.dp))
            // v2.15.19: three short keys only - sync, the dedicated backup & recovery page,
            // sign out. The recovery and diagnostics rows that used to stand here live in
            // 백업 및 복구 now, so the Moment banner is visible on this page's first screen.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AccountKey(
                    label = if (syncing) "동기화 중…" else "지금 동기화",
                    filled = true,
                    modifier = Modifier.weight(1f)
                ) {
                    if (!syncing) VeloSync.syncNow()
                }
                AccountKey(
                    label = "백업 · 복구 >",
                    filled = false,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenBackup
                )
                AccountKey(
                    label = if (confirmOut) "정말 로그아웃" else "로그아웃",
                    filled = false,
                    modifier = Modifier.weight(1f)
                ) {
                    if (!confirmOut) {
                        confirmOut = true
                    } else {
                        VeloSync.signOut()
                        confirmOut = false
                    }
                }
            }
        }
        return
    }

    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Text(
            "LK 계정으로 로그인",
            style = MaterialTheme.typography.titleMedium,
            color = Velo.Text
        )
        Text(
            "Soft Hub에서 쓰는 이메일·비밀번호 또는 메일로 받은 6자리 코드로 로그인합니다",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )
        Spacer(Modifier.height(10.dp))
        Field(mail, "이메일", KeyboardType.Email) { mail = it }
        Spacer(Modifier.height(8.dp))
        if (mode == SignInMode.Password) {
            Field(secret, "비밀번호", KeyboardType.Password, password = true) { secret = it }
        } else if (codeSent) {
            Field(secret, "메일로 받은 6자리 코드", KeyboardType.Number) { secret = it.filter { c -> c.isDigit() }.take(8) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (mode == SignInMode.Password) {
                MePill(if (busy) "로그인 중…" else "로그인", filled = true) {
                    if (!busy) {
                        busy = true
                        notice = null
                        scope.launch {
                            LkAuth.signIn(mail, secret)
                                .onSuccess {
                                    VeloSync.onSignedIn()
                                    secret = ""
                                    notice = "로그인했습니다"
                                }
                                .onFailure { notice = it.message }
                            busy = false
                        }
                    }
                }
                MePill("코드로 로그인", filled = false) {
                    mode = SignInMode.Code
                    secret = ""
                    notice = null
                }
            } else {
                if (!codeSent) {
                    MePill(if (busy) "보내는 중…" else "코드 받기", filled = true) {
                        if (!busy) {
                            busy = true
                            notice = null
                            noticeError = false
                            needsSignup = false
                            scope.launch {
                                LkAuth.sendCode(mail)
                                    .onSuccess {
                                        codeSent = true
                                        notice = "메일로 6자리 코드를 보냈습니다 · 스팸함도 확인해 주세요"
                                        noticeError = false
                                    }
                                    .onFailure {
                                        notice = it.message
                                        noticeError = true
                                        needsSignup = it is LkAuth.NotRegistered
                                    }
                                busy = false
                            }
                        }
                    }
                } else {
                    MePill(if (busy) "확인 중…" else "코드로 로그인", filled = true) {
                        if (!busy) {
                            busy = true
                            notice = null
                            scope.launch {
                                LkAuth.verifyCode(mail, secret)
                                    .onSuccess {
                                        VeloSync.onSignedIn()
                                        secret = ""
                                        codeSent = false
                                        notice = "로그인했습니다"
                                    }
                                    .onFailure { notice = it.message }
                                busy = false
                            }
                        }
                    }
                }
                MePill("비밀번호", filled = false) {
                    mode = SignInMode.Password
                    codeSent = false
                    secret = ""
                    notice = null
                }
            }
        }
        if (needsSignup) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                MePill(if (busy) "만드는 중…" else "이메일로 LK ID 만들기", filled = true) {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            LkAuth.sendCode(mail, createUser = true)
                                .onSuccess {
                                    codeSent = true
                                    needsSignup = false
                                    notice = "LK ID를 만들었습니다. 메일로 온 6자리 코드를 입력해 주세요"
                                    noticeError = false
                                }
                                .onFailure {
                                    notice = it.message
                                    noticeError = true
                                }
                            busy = false
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        MePill("LK 웹으로 로그인 (Google 포함)", filled = false) { webLogin = true }
        if (notice != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                notice.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = if (noticeError) Velo.Danger else Velo.Muted
            )
        }
        // v2.15.19: the backup page works with no account at all (offline JSON file), so the
        // way in stays here when signed out too.
        Spacer(Modifier.height(10.dp))
        MePill("백업 · 복구 >", filled = false, onClick = onOpenBackup)
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error, style = MaterialTheme.typography.labelMedium, color = Velo.Danger)
        }
        if (message != null && error == null) {
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.labelMedium, color = Velo.Teal)
        }
    }

    if (webLogin) {
        LkWebLoginDialog(
            onClose = { webLogin = false },
            onSignedIn = { webLogin = false }
        )
    }
}

private enum class SignInMode { Password, Code }

internal fun syncingLine(syncing: Boolean, lastAt: Long): String = when {
    syncing -> "동기화 중"
    lastAt <= 0L -> "아직 동기화 전"
    else -> "마지막 동기화 ${ago(lastAt)}"
}

@Composable
private fun Field(
    value: String,
    hint: String,
    type: KeyboardType,
    password: Boolean = false,
    onChange: (String) -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Velo.Surface2)
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) {
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = Velo.Muted2)
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Velo.Text),
            cursorBrush = SolidColor(Velo.Accent),
            visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {}),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

