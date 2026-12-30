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
    onOpenArtist: (String) -> Unit = {}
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
                    LkAccountCard(
                        signedIn = lk != null,
                        email = lk?.email.orEmpty(),
                        name = lk?.name.orEmpty(),
                        syncing = sync.syncing,
                        lastAt = sync.lastAt,
                        error = sync.error,
                        message = sync.message,
                        remoteEvents = sync.remoteEvents,
                        recovery = sync.recovery,
                        recoveryLoading = sync.recoveryLoading,
                        activeProfileId = vm.library.profileId
                    )
                    Spacer(Modifier.height(14.dp))
                    // v2.15.17: the offline backup file, always here - signed in or not, with
                    // or without a connection.
                    LibraryBackupCard(vm.library, lk?.email.orEmpty())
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
        Column(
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

private fun ago(at: Long): String {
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

@Composable
private fun MePill(label: String, filled: Boolean, onClick: () -> Unit) {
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
    recovery: RecoveryDiagnosis? = null,
    recoveryLoading: Boolean = false,
    activeProfileId: String = Profiles.DEFAULT_ID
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
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                MePill(if (syncing) "동기화 중…" else "지금 동기화", filled = true) {
                    if (!syncing) VeloSync.syncNow()
                }
                MePill(if (confirmOut) "정말 로그아웃" else "로그아웃", filled = false) {
                    if (!confirmOut) {
                        confirmOut = true
                    } else {
                        VeloSync.signOut()
                        confirmOut = false
                    }
                }
            }
            // v2.15.16: a safe way back for a library that looks thinner than it was. It only
            // reads the account and adds its rows to this profile - nothing here is deleted.
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                MePill("보관함 복구", filled = false) {
                    if (!syncing) VeloSync.recoverNow()
                }
                Text(
                    "계정에 남아 있는 보관함을 다시 읽어 합칩니다 · 기존 행은 지우지 않습니다",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            // v2.15.17: the account's row, every share of it and the server snapshots, read
            // only - and a key to merge any of them back in when there is something there.
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                MePill(if (recoveryLoading) "진단 중…" else "복구 진단", filled = false) {
                    if (!recoveryLoading) VeloSync.inspectNow()
                }
                Text(
                    "계정 문서·프로필 몫·서버 스냅샷을 읽기 전용으로 보여 줍니다",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            if (recovery != null) {
                Spacer(Modifier.height(8.dp))
                RecoveryPanel(recovery, activeProfileId)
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
        // v2.15.17: the recovery key stays here when signed out as well, and pressing it
        // says why it cannot run instead of doing nothing; the backup file below works
        // with no account at all.
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            MePill("보관함 복구", filled = false) {
                if (!syncing) VeloSync.recoverNow()
            }
            Text(
                "계정에 로그인하면 남아 있는 보관함을 다시 읽어 합칩니다 · 로그인 없이도 아래 백업 파일로 복구할 수 있습니다",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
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

private fun syncingLine(syncing: Boolean, lastAt: Long): String = when {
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

/**
 * The read-only account diagnosis (v2.15.17): the e-mail, when `velomusic:v1` was last
 * written, how many rows the document's top level and every share of `profileData` hold,
 * and the server snapshots - each with a key that merges it back into this profile. Only
 * rows are counted here; the panel changes nothing until one of its keys is pressed.
 */
@Composable
private fun RecoveryPanel(d: RecoveryDiagnosis, activeProfileId: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Velo.wash(0.05f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "복구 진단",
            style = MaterialTheme.typography.labelLarge,
            color = Velo.Text,
            fontWeight = FontWeight.SemiBold
        )
        if (d.error != null) {
            Text(d.error, style = MaterialTheme.typography.labelMedium, color = Velo.Danger)
        }
        if (d.email.isNotBlank()) DiagLine("계정", d.email)
        DiagLine(
            "velomusic:v1",
            buildString {
                append(if (d.updatedAt.isBlank()) "행 없음" else "최근 저장 " + d.updatedAt)
                if (d.docVersion > 0) append(" · 문서 v").append(d.docVersion)
                if (d.device.isNotBlank()) append(" · ").append(d.device)
            }
        )
        d.flat?.let { DiagLine(it.id, it.line()) }
        val active = Profiles.normalize(activeProfileId)
        d.shares.forEach { s ->
            val title = if (s.name.isNotBlank()) s.id + " · " + s.name else s.id
            DiagLine(title, s.line())
            if (Profiles.normalize(s.id) != active && s.rows > 0) {
                MePill("이 몫 합치기", filled = false) { VeloSync.restoreRemoteShare(s.id) }
            }
        }
        if (d.snapshots.isEmpty()) {
            Text(
                "서버 스냅샷 없음 · 앞으로 보관함을 저장할 때마다 그 전 값이 서버에 스냅샷으로 남습니다",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
        } else {
            Text(
                "서버 스냅샷 ${d.snapshots.size}개",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted,
                fontWeight = FontWeight.SemiBold
            )
            d.snapshots.forEach { snap ->
                DiagLine(
                    snap.stamp + if (snap.updatedAt.isNotBlank()) " · " + snap.updatedAt else "",
                    snap.share.line()
                )
                if (snap.share.rows > 0) {
                    MePill("이 시점 합치기", filled = false) { VeloSync.restoreSnapshot(snap.key) }
                }
            }
        }
        Text(
            "합치기는 지금 보관함에 더하기만 합니다 · 서버에 저장하기 전에 현재 값이 스냅샷으로 남습니다",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DiagLine(label: String, value: String) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Text,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            value.ifBlank { "—" },
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * The offline backup card (v2.15.17) that sits inside the LK account group.
 *
 * 내보내기 writes the whole library into a JSON file the listener picks with Android's own
 * file dialog; 가져오기 reads one back, keeps an automatic snapshot of the library on the
 * phone first, and offers the two ways to take it: 기존에 합치기 (union, nothing removed) or
 * 전체 덮어쓰기 (two presses to confirm). Neither touches the network, and neither needs
 * an account, so it works in airplane mode with nothing signed in.
 */
@Composable
private fun LibraryBackupCard(lib: LibraryStore, accountEmail: String) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeError by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<LibraryBackup.Parsed?>(null) }
    var previewName by remember { mutableStateOf("") }
    var snapshotName by remember { mutableStateOf("") }
    var overwriteStep by remember { mutableStateOf(0) }

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(LibraryBackup.MIME)) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        notice = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (!lib.awaitLoaded(3_000L)) {
                        throw LibraryBackup.BackupException("보관함을 읽는 중입니다. 잠시 후 다시 시도해 주세요")
                    }
                    val state = lib.state.value
                    val doc = LibraryBackup.build(
                        state = state,
                        taste = TasteCenter.profile.value,
                        queue = PlaybackManager.state.value.queue,
                        queueTitle = PlaybackManager.state.value.queueTitle,
                        blocks = BlockStore.current(context),
                        accountEmail = accountEmail,
                        profileId = lib.profileId,
                        device = android.os.Build.MODEL.ifBlank { "Android" },
                        appVersion = BuildConfig.VERSION_NAME
                    )
                    LibraryBackup.write(context, uri, doc.toString())
                    LibraryBackup.countsOf(state)
                }
            }
            busy = false
            result.onSuccess { c ->
                notice = "백업 파일을 저장했습니다 · " + c.line()
                noticeError = false
            }.onFailure { err ->
                notice = "저장하지 못했습니다: " + (err.message ?: err.javaClass.simpleName)
                noticeError = true
            }
        }
    }

    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        notice = null
        preview = null
        overwriteStep = 0
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = LibraryBackup.read(context, uri)
                    val parsed = LibraryBackup.parse(text)
                    val c = parsed.counts
                    if (c.total == 0 && parsed.state.recent.isEmpty()) {
                        throw LibraryBackup.BackupException("가져올 보관함 내용이 없습니다")
                    }
                    if (!lib.awaitLoaded(3_000L)) {
                        throw LibraryBackup.BackupException("보관함을 읽는 중입니다. 잠시 후 다시 시도해 주세요")
                    }
                    // Keep what this phone holds now before anything is merged or replaced.
                    val snap = lib.snapshotNow("before-import")
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "백업 파일"
                    Pair(parsed, Pair(name, snap?.name.orEmpty()))
                }
            }
            busy = false
            result.onSuccess { triple ->
                preview = triple.first
                previewName = triple.second.first
                snapshotName = triple.second.second
            }.onFailure { err ->
                notice = "가져오지 못했습니다: " + (err.message ?: err.javaClass.simpleName)
                noticeError = true
            }
        }
    }

    fun applyImport(parsed: LibraryBackup.Parsed, overwrite: Boolean) {
        if (busy) return
        busy = true
        notice = null
        overwriteStep = 0
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (!lib.awaitLoaded(3_000L)) {
                        throw LibraryBackup.BackupException("보관함을 읽는 중입니다. 잠시 후 다시 시도해 주세요")
                    }
                    val current = lib.state.value
                    if (overwrite) {
                        BlockStore.get(context).replaceAll(parsed.blocks)
                        lib.replaceAll(parsed.state)
                        TasteCenter.refresh(parsed.state)
                    } else {
                        val (nextState, nextBlocks) = LibraryBackup.union(current, BlockStore.current(context), parsed)
                        val lost = SyncMerge.lostRows(current, nextState)
                        if (lost.isNotEmpty()) {
                            throw LibraryBackup.BackupException(
                                "이 기기의 보관함을 지키려고 가져오기를 멈췄습니다 (" + lost.size + "건)"
                            )
                        }
                        BlockStore.get(context).mergeFrom(nextBlocks)
                        lib.replaceAll(nextState)
                        TasteCenter.refresh(nextState)
                    }
                    LibraryBackup.countsOf(lib.state.value)
                }
            }
            busy = false
            result.onSuccess { c ->
                preview = null
                notice = (if (overwrite) "전체 덮어쓰기로 가져왔습니다" else "기존 보관함에 합쳤습니다") +
                    " · " + c.line() +
                    if (LkAuth.isSignedIn) " · 로그인 중이라 다음 동기화 때 계정에도 반영됩니다" else ""
                noticeError = false
            }.onFailure { err ->
                notice = "가져오지 못했습니다: " + (err.message ?: err.javaClass.simpleName)
                noticeError = true
            }
        }
    }

    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Text(
            "보관함 백업 파일",
            style = MaterialTheme.typography.titleMedium,
            color = Velo.Text
        )
        Text(
            "인터넷·로그인 없이 이 기기의 보관함 전체를 JSON 파일로 저장하고 다시 가져옵니다",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            MePill(if (busy) "처리 중…" else "내보내기", filled = true) {
                if (!busy) {
                    notice = null
                    preview = null
                    createDoc.launch(LibraryBackup.fileName())
                }
            }
            MePill(if (busy) "처리 중…" else "가져오기", filled = false) {
                if (!busy) {
                    notice = null
                    openDoc.launch(arrayOf("*/*"))
                }
            }
        }
        preview?.let { parsed ->
            val c = parsed.counts
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Velo.wash(0.05f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "가져올 백업",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Text,
                    fontWeight = FontWeight.SemiBold
                )
                Text(c.line(), style = MaterialTheme.typography.labelMedium, color = Velo.Text)
                val meta = listOf(
                    previewName,
                    if (parsed.exportedAtText.isNotBlank()) parsed.exportedAtText + " 저장" else "",
                    if (parsed.appVersion.isNotBlank()) "v" + parsed.appVersion else "",
                    parsed.accountEmail
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    if (snapshotName.isNotBlank()) "먼저 지금 보관함을 기기 안에 자동 스냅샷으로 저장했습니다 · " + snapshotName
                    else "자동 스냅샷을 만들지 못했습니다 · 합치기는 기존 행을 지우지 않습니다",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    MePill(if (busy) "가져오는 중…" else "기존에 합치기", filled = true) {
                        applyImport(parsed, overwrite = false)
                    }
                    MePill(
                        when (overwriteStep) {
                            0 -> "전체 덮어쓰기"
                            1 -> "전체 덮어쓰기 (1/2 확인)"
                            else -> "정말 덮어쓰기 (2/2)"
                        },
                        filled = false
                    ) {
                        if (!busy) {
                            if (overwriteStep < 2) overwriteStep += 1
                            else applyImport(parsed, overwrite = true)
                        }
                    }
                }
                if (overwriteStep == 1) {
                    Text(
                        "전체 덮어쓰기는 지금 보관함을 이 백업 파일로 통째로 바꿉니다. 한 번 더 눌러 확인해 주세요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Danger
                    )
                } else if (overwriteStep == 2) {
                    Text(
                        "정말 덮어씁니다 · 이 버튼을 다시 누르면 지금 보관함이 백업 파일의 내용으로 교체됩니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Danger
                    )
                }
                MePill("취소", filled = false) {
                    preview = null
                    overwriteStep = 0
                }
            }
        }
        if (notice != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                notice.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = if (noticeError) Velo.Danger else Velo.Teal
            )
        }
    }
}
