package com.velomusic.app.ui

import androidx.compose.animation.animateContentSize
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.LkAuth
import com.velomusic.app.data.Listening
import com.velomusic.app.data.Monthly
import com.velomusic.app.data.MonthDigest
import com.velomusic.app.data.VeloSync
import com.velomusic.app.net.UpdateChecker
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.launch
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
    onSignOutYouTube: () -> Unit
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val sync by VeloSync.state.collectAsStateWithLifecycle()
    val lk by LkAuth.session.collectAsStateWithLifecycle()
    val stats = remember(library.playEvents) { Listening.aggregate(library.playEvents) }
    val month = remember(library.playEvents, library.favorites, library.playlists, library.likedTimes) {
        Monthly.of(library)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavStackInset)
    ) {
        item {
            MagazineTitle(title = "나") {
                HeaderCircleButton(VeloIcons.Chart, "통계", onOpenStats, iconSize = 19.dp)
                Spacer(Modifier.width(9.dp))
                HeaderCircleButton(VeloIcons.Settings, "설정", onOpenSettings)
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "LK 계정", hint = "기록·재생목록·좋아요·취향을 기기와 계정에 함께 저장합니다") {
                    LkAccountCard(
                        signedIn = lk != null,
                        email = lk?.email.orEmpty(),
                        name = lk?.name.orEmpty(),
                        syncing = sync.syncing,
                        lastAt = sync.lastAt,
                        error = sync.error,
                        message = sync.message,
                        remoteEvents = sync.remoteEvents
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(6.dp))
                    InfoRow(
                        icon = VeloIcons.YouTube,
                        title = "유튜브 계정",
                        subtitle = "구독·재생목록·좋아요를 이 앱으로 가져옵니다",
                        onClick = onOpenYouTubeLogin
                    )
                    InfoRow(
                        icon = VeloIcons.Close,
                        title = "유튜브 연결 해제",
                        subtitle = "앱의 좋아요와 재생목록은 그대로 남습니다",
                        onClick = onSignOutYouTube,
                        showDivider = false
                    )
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "청취 기록") {
                    StatsSummary(stats.totalMs, stats.plays, stats.trackCount, stats.currentStreak)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        MePill("Moment 보기", filled = true) { onOpenRecap() }
                        MePill("상세 통계", filled = false) { onOpenStats() }
                    }
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "${month.label} 기록", hint = "이번 달에 실제로 남은 기록") {
                    MonthSummary(month)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "이번 달 처음 · 마지막 · 많이 들은 곡과 좋아요, 새 재생목록까지 상세 통계에서 볼 수 있습니다",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "테마 및 화면") { ThemeSection() }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(
                    title = "음악 검색 방식",
                    hint = "한국 IP에서 VPN 없이 바로 동작하는 방식만 넣었습니다"
                ) { MusicSearchSection() }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "고급 오디오 & 이퀄라이저") { EqualizerPanel() }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "재생 및 저장") {
                    CacheRow()
                }
            }
        }

        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "앱 정보") {
                    InfoRow(
                        icon = VeloIcons.Info,
                        title = "버전",
                        subtitle = "VeloMusic v" + UpdateChecker.currentVersion(),
                        showDivider = true
                    )
                    UpdateCard(Modifier.padding(top = 2.dp))
                    InfoRow(
                        icon = VeloIcons.Settings,
                        title = "모든 설정 열기",
                        subtitle = "앱 정보·라이선스·개인정보 처리방침",
                        onClick = onOpenSettings
                    )
                    InfoRow(
                        icon = VeloIcons.Cloud,
                        title = "동기화 상태",
                        subtitle = syncLine(sync.signedIn, sync.lastAt, sync.remoteEvents),
                        showDivider = false
                    )
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

private fun syncLine(signedIn: Boolean, lastAt: Long, count: Int): String = when {
    !signedIn -> "LK 계정에 로그인하면 기기 간에 이어집니다"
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
private fun LkAccountCard(
    signedIn: Boolean,
    email: String,
    name: String,
    syncing: Boolean,
    lastAt: Long,
    error: String?,
    message: String?,
    remoteEvents: Int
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
