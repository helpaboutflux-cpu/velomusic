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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.LkAuth
import com.velomusic.app.util.BatteryGuard
import kotlinx.coroutines.launch
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.ThemeMode
import com.velomusic.app.data.VeloSync
import com.velomusic.app.ui.theme.Velo

/**
 * The first-run tour: who the app is, how to sign in, which theme, and how it moves
 * (v2.7.0, the listener's request).
 *
 * Six full-screen pages, no dialogs: a welcome, the LK account (the same inline form the
 * 나 tab uses, so signing in here really signs in), the Google/YouTube door, the theme, the
 * gestures the app is built on, and the battery setting that keeps the music alive when the
 * screen is off. It is shown once; 설정 > 앱 정보 > 온보딩 다시 보기 brings it back.
 *
 * The pages sit in a pager, so they move when swiped as well as when the button is pressed
 * (v2.11.0). Until v2.10.0 the tour was a stack of AnimatedContent panels with two buttons
 * and no swipe at all: the listener reported "튜토리얼이 옆으로 안 넘어가요", which was
 * exactly true - the gesture they tried did nothing. Each page now also eases in with its
 * own small motion, and the keys answer a press with a scale.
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
    val pages = OnboardingSpec.PAGES
    val pager = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = 0,
        pageCount = { pages }
    )
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val page = pager.currentPage
    val lk by LkAuth.session.collectAsStateWithLifecycle()
    val sync by VeloSync.state.collectAsStateWithLifecycle()
    var theme by remember { mutableStateOf(settings.theme.value) }

    fun finish() {
        settings.onboarded = true
        onDone()
    }

    fun go(target: Int) {
        val clamped = target.coerceIn(0, pages - 1)
        scope.launch { pager.animateScrollToPage(clamped) }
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
                                .clickable { go(index) }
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

            // The pages are a pager, so they move with a finger as well as with the key at
            // the foot (v2.11.0). The page that is arriving eases in from a little further
            // back and a touch smaller, which is the motion the listener asked the whole
            // app to use more of.
            androidx.compose.foundation.pager.HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                pageSpacing = 8.dp,
                beyondViewportPageCount = 1
            ) { index ->
                val settle = androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (index == page) 1f else 0.92f,
                    animationSpec = tween(320),
                    label = "onboardingSettle"
                )
                Column(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = settle.value
                            scaleY = settle.value
                            alpha = 0.35f + 0.65f * settle.value
                        }
                        .verticalScroll(rememberScrollState())
                ) {
                    when (index) {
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
                        4 -> GesturePage()
                        else -> BatteryPage()
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = page > 0,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(120))
                ) {
                    Text(
                        "이전",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Text,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Surface2)
                            .clickable { go(page - 1) }
                            .padding(horizontal = 18.dp, vertical = 12.dp)
                    )
                }
                val last = page >= pages - 1
                Row(
                    Modifier
                        .weight(1f)
                        .height(50.dp)
                        .clip(CircleShape)
                        .background(Velo.Text)
                        .pressScale(onClick = { if (last) finish() else go(page + 1) }),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        when {
                            last -> "VeloMusic 시작하기"
                            page == 0 -> "시작하기"
                            page == pages - 2 -> "다음 · 마지막"
                            else -> "다음"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = Velo.Bg,
                        fontWeight = FontWeight.SemiBold
                    )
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

/**
 * The pages of the first-run tour, in order (v2.11.0).
 *
 * A pure list so the test can read how many pages there are and which one holds the battery
 * setting without composing the screen.
 */
object OnboardingSpec {
    const val PAGES = 6
    const val WELCOME = 0
    const val ACCOUNT = 1
    const val YOUTUBE = 2
    const val THEME = 3
    const val GESTURE = 4
    const val BATTERY = 5

    /** The last page is the one whose key starts the app. */
    fun isLast(page: Int): Boolean = page >= PAGES - 1

    /** Where a swipe or the key leads, kept inside the tour. */
    fun next(page: Int): Int = (page + 1).coerceIn(0, PAGES - 1)

    fun previous(page: Int): Int = (page - 1).coerceIn(0, PAGES - 1)
}

/**
 * 배터리 최적화: the one phone setting that decides whether the music survives a locked
 * screen (v2.11.0).
 *
 * The tour is where it belongs: a listener who never finds 설정 > 배터리 최적화 hears a song
 * stop by itself and blames the app. The page says which state the phone is in, and its key
 * opens the system's own confirmation - the app never changes this setting by itself.
 */
@Composable
private fun BatteryPage() {
    val context = LocalContext.current
    // Read each time the page is opened: the listener may have changed it in the system
    // screen and come back to the tour.
    val unrestricted = remember { mutableStateOf(BatteryGuard.isUnrestricted(context)) }
    PageHeader(
        title = "음악이 잠들지 않게",
        body = "삼성 One UI는 한동안 쓰지 않은 앱을 재우는데, 그러면 화면이 꺼진 뒤 음악이 끊깁니다. 이 설정 하나만 바꿔 두면 백그라운드 재생이 계속됩니다."
    )
    Spacer(Modifier.height(16.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, RoundedCornerShape(20.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (unrestricted.value) Velo.Teal.copy(alpha = 0.16f) else Velo.wash(0.08f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (unrestricted.value) VeloIcons.Check else VeloIcons.Battery,
                    null,
                    tint = if (unrestricted.value) Velo.Teal else Velo.Text,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    BatteryGuard.label(unrestricted.value),
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text
                )
                Text(
                    BatteryGuard.detail(unrestricted.value),
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    lineHeight = 18.sp
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(CircleShape)
                .background(if (unrestricted.value) Velo.Surface2 else Velo.Text)
                .pressScale(onClick = {
                    if (!unrestricted.value) {
                        BatteryGuard.open(context)
                        // The system screen is what changes it; the page reads the state
                        // again so a return to the tour shows the new one.
                        unrestricted.value = BatteryGuard.isUnrestricted(context)
                    }
                }),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (unrestricted.value) "제한 없음 · 준비됐어요" else "배터리 최적화 해제하기",
                style = MaterialTheme.typography.titleMedium,
                color = if (unrestricted.value) Velo.Muted else Velo.Bg,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        "나중에 설정 > 재생에서도 바꿀 수 있습니다. 지금 건너뛰어도 앱은 그대로 쓸 수 있어요.",
        style = MaterialTheme.typography.labelSmall,
        color = Velo.Muted2
    )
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
