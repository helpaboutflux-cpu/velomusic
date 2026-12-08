package com.velomusic.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.LkAuth
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.ThemeMode
import com.velomusic.app.data.VeloSync
import com.velomusic.app.ui.theme.Velo

/**
 * The first-run tour: who the app is, how to sign in, which theme, and how it moves
 * (v2.7.0, the listener's request).
 *
 * Five full-screen pages, no dialogs: a welcome, the LK account (the same inline form the
 * 나 tab uses, so signing in here really signs in), the Google/YouTube door, the theme, and
 * the two gestures the app is built on - the swipe between player pages and the pull that
 * opens Velo Connect. It is shown once; 설정 > 앱 정보 > 온보딩 다시 보기 brings it back.
 *
 * [onOpenYouTubeLogin] leaves the tour for the web sign-in and comes back to the next page;
 * every other move is inside this screen.
 */
@Composable
fun OnboardingScreen(
    onDone: () -> Unit,
    onOpenYouTubeLogin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    var page by remember { mutableIntStateOf(0) }
    val pages = 5
    val lk by LkAuth.session.collectAsStateWithLifecycle()
    val sync by VeloSync.state.collectAsStateWithLifecycle()
    var theme by remember { mutableStateOf(settings.theme.value) }

    fun finish() {
        settings.onboarded = true
        onDone()
    }

    Box(
        modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        if (Velo.isDark) Color(0xFF15131C) else Velo.Bg,
                        if (Velo.isDark) Color(0xFF0C0B10) else Velo.Bg
                    )
                )
            )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(pages) { index ->
                        Box(
                            Modifier
                                .size(width = if (index == page) 22.dp else 7.dp, height = 7.dp)
                                .clip(CircleShape)
                                .background(if (index == page) Velo.Text else Velo.wash(0.14f))
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "건너뛰기",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Muted2,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { finish() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    (
                        fadeIn(tween(240)) + slideInHorizontally(tween(280)) { it / 5 }
                        ).togetherWith(
                        fadeOut(tween(160)) + slideOutHorizontally(tween(220)) { -it / 5 }
                    )
                },
                label = "onboarding"
            ) { step ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    when (step) {
                        0 -> WelcomePage()
                        1 -> LkPage(
                            signedIn = lk != null,
                            email = lk?.email.orEmpty(),
                            name = lk?.name.orEmpty(),
                            syncing = sync.syncing,
                            lastAt = sync.lastAt,
                            error = sync.error,
                            message = sync.message,
                            remoteEvents = sync.remoteEvents
                        )
                        2 -> YoutubePage(onOpen = onOpenYouTubeLogin)
                        3 -> ThemePage(selected = theme) {
                            theme = it
                            settings.setTheme(it)
                        }
                        else -> GesturePage()
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (page > 0) {
                    Text(
                        "이전",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Text,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Surface2)
                            .clickable { page -= 1 }
                            .padding(horizontal = 18.dp, vertical = 12.dp)
                    )
                }
                if (page < pages - 1) {
                    Row(
                        Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(CircleShape)
                            .background(Velo.Text)
                            .clickable { page += 1 },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (page == 0) "시작하기" else "다음",
                            style = MaterialTheme.typography.titleMedium,
                            color = Velo.Bg,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Row(
                        Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(CircleShape)
                            .background(Velo.Text)
                            .clickable { finish() },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "VeloMusic 시작하기",
                            style = MaterialTheme.typography.titleMedium,
                            color = Velo.Bg,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomePage() {
    Column(
        Modifier.fillMaxWidth().padding(top = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(118.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF8465EC), Color(0xFF54D6C0))))
            ,
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(74.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFFFDFCF9))) {
                VeloMark(Modifier.fillMaxSize(), corner = 0.28f)
            }
        }
        Spacer(Modifier.height(26.dp))
        Text(
            "VeloMusic",
            style = MaterialTheme.typography.displaySmall,
            fontSize = 40.sp,
            color = Velo.Text,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "유튜브 뮤직과 유튜브를 한 앱에서, 단어별 가사와 함께.",
            style = MaterialTheme.typography.bodyLarge,
            color = Velo.Muted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))
        listOf(
            "내 계정으로 기기 사이를 이어 듣고",
            "홈·검색·보관함·유튜브를 한 손에",
            "Moment로 한 해의 음악을 다시 봅니다"
        ).forEach { line ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Check, null, tint = Velo.Teal, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(line, style = MaterialTheme.typography.bodyMedium, color = Velo.Text)
            }
        }
    }
}

@Composable
private fun LkPage(
    signedIn: Boolean,
    email: String,
    name: String,
    syncing: Boolean,
    lastAt: Long,
    error: String?,
    message: String?,
    remoteEvents: Int
) {
    PageHeader(
        title = "LK 계정으로 시작하기",
        body = "재생목록·좋아요·청취 기록·팔로우 아티스트가 계정에 저장되어 다른 기기와 이어집니다. 지금 로그인하지 않아도 앱은 그대로 쓸 수 있습니다."
    )
    Spacer(Modifier.height(14.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Velo.Surface)
            .padding(14.dp)
    ) {
        LkAccountCard(
            signedIn = signedIn,
            email = email,
            name = name,
            syncing = syncing,
            lastAt = lastAt,
            error = error,
            message = message,
            remoteEvents = remoteEvents
        )
    }
}

@Composable
private fun YoutubePage(onOpen: () -> Unit) {
    PageHeader(
        title = "유튜브 계정 연결",
        body = "구독 채널·내 재생목록·좋아요 표시한 곡을 앱으로 가져옵니다. 로그인은 구글의 실제 로그인 화면에서 이루어지고, 쿠키는 이 기기의 암호화된 저장소에만 보관됩니다."
    )
    Spacer(Modifier.height(18.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(CircleShape)
            .background(Velo.Text)
            .clickable(onClick = onOpen),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(VeloIcons.YouTube, null, tint = Velo.Bg, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            "YouTube 계정 연결",
            style = MaterialTheme.typography.titleMedium,
            color = Velo.Bg,
            fontWeight = FontWeight.SemiBold
        )
    }
    Spacer(Modifier.height(10.dp))
    Text(
        "지금 연결하지 않으면 홈 탭의 YouTube 계정 카드에서 언제든 할 수 있습니다.",
        style = MaterialTheme.typography.labelSmall,
        color = Velo.Muted2
    )
}

@Composable
private fun ThemePage(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    PageHeader(
        title = "화면 테마",
        body = "밝은 매거진 페이지가 기본입니다. 밤에는 다크로, 기기의 설정을 따르게 할 수도 있습니다. 재생 화면만 따로 어둡게 하는 설정도 있습니다."
    )
    Spacer(Modifier.height(16.dp))
    ThemeMode.entries.forEach { mode ->
        val active = selected == mode
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (active) Velo.wash(0.08f) else Velo.Surface)
                .border(
                    0.8.dp,
                    if (active) Velo.Text else Velo.Line,
                    RoundedCornerShape(16.dp)
                )
                .clickable { onSelect(mode) }
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when (mode) {
                            ThemeMode.Light -> Brush.linearGradient(
                                listOf(Color(0xFFF8F8FA), Color(0xFFECECF2))
                            )
                            ThemeMode.Dark -> Brush.linearGradient(
                                listOf(Color(0xFF14141A), Color(0xFF232330))
                            )
                            ThemeMode.System -> Brush.linearGradient(
                                listOf(Color(0xFFF8F8FA), Color(0xFF14141A))
                            )
                        }
                    )
            )
            Spacer(Modifier.width(12.dp))
            Text(
                mode.label,
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                modifier = Modifier.weight(1f)
            )
            if (active) {
                Icon(VeloIcons.Check, "선택됨", tint = Velo.Accent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun GesturePage() {
    PageHeader(
        title = "손짓으로 다루기",
        body = "VeloMusic의 두 가지 움직임만 익히면 나머지는 눈에 익습니다."
    )
    Spacer(Modifier.height(18.dp))
    GestureCard(
        icon = VeloIcons.Lyrics,
        title = "플레이어에서 좌우로",
        body = "커버 → 가사 → 대기열 → 아티스트 정보 순서로 넘어갑니다. 설정에서 이 순서를 바꿀 수 있습니다."
    )
    Spacer(Modifier.height(10.dp))
    GestureCard(
        icon = VeloIcons.Queue,
        title = "미니 플레이어에서 위로",
        body = "카드를 끌어 올리면 풀 플레이어가 손끝에서 자랍니다. 홈을 당기면 Velo Connect가 나타납니다."
    )
    Spacer(Modifier.height(10.dp))
    GestureCard(
        icon = VeloIcons.Search,
        title = "아래 탭 사이를 스와이프",
        body = "홈·탐색·보관함·유튜브·나를 좌우로 넘겨 이동합니다."
    )
}

@Composable
private fun PageHeader(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge,
            fontSize = 30.sp,
            color = Velo.Text,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = Velo.Muted,
            lineHeight = 23.sp
        )
    }
}

@Composable
private fun GestureCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Velo.wash(0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = Velo.Text, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                body,
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                lineHeight = 17.sp
            )
        }
    }
}
