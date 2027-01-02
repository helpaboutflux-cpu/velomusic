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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.net.UpdateChecker
import com.velomusic.app.ui.theme.Velo

/**
 * The one settings screen, now sorted into named categories.
 *
 * Everything the listener can change is here and nowhere else: the 나 tab keeps only the
 * account, the Moment banner and the numbers. Each card is one category - 계정, 재생,
 * 음질·오디오, 가사, 화면·모션, 검색·차트, 홈·추천, 데이터·정보 - and the rows inside it
 * belong to that one subject. Back arrow and the system back gesture; no dialogs, no popups.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onSignOut: () -> Unit,
    onChartSourceChanged: (SettingsStore.ChartSource) -> Unit = {},
    onHotSourceChanged: (SettingsStore.ChartSource) -> Unit = {},
    /** The storage page: cache, covers and downloads with their sizes (v2.7.0). */
    onOpenStorage: () -> Unit = {},
    /** Plays the first-run tour again (v2.7.0). */
    onReplayOnboarding: () -> Unit = {},
    /** The profile picker over the app (v2.15.0). */
    onOpenProfilePicker: () -> Unit = {},
    /** 프로필 관리: the roster and the editor (v2.15.0). */
    onOpenProfiles: () -> Unit = {},
    /** 백업 및 복구 page (v2.15.19): recovery, server snapshots and the offline JSON file. */
    onOpenBackup: () -> Unit = {}
) {
    var licensesOpen by remember { mutableStateOf(false) }
    var privacyOpen by remember { mutableStateOf(false) }
    // A page opened inside settings closes on the back gesture before settings itself does;
    // without this, back from 오픈소스 라이선스 or 개인정보 처리방침 left the whole page
    // (v2.10.0).
    androidx.activity.compose.BackHandler(enabled = licensesOpen || privacyOpen) {
        licensesOpen = false
        privacyOpen = false
    }
    // The page's own search and category filter (v2.6.0): the long page can be read by
    // subject instead of by scrolling.
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var onlyCategory by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableIntStateOf(-1)
    }
    // The page's subjects open and close under a tap (v2.7.0). A search or a category chip
    // opens whatever it matches, so a fold never hides an answer to what was typed.
    var collapsedCats by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf("")
    }
    val isCollapsed = { category: Int ->
        query.isBlank() && onlyCategory < 0 &&
            collapsedCats.split(',').any { it == category.toString() }
    }
    val toggleCat: (Int) -> Unit = { category ->
        val set = collapsedCats.split(',').filter { it.isNotBlank() }.toMutableSet()
        if (!set.add(category.toString())) set.remove(category.toString())
        collapsedCats = set.joinToString(",")
    }
    val show: (Int) -> Boolean = { category ->
        !isCollapsed(category) &&
            (onlyCategory < 0 || onlyCategory == category) &&
            (query.isBlank() || SettingsSearch.matches(category, query) > 0)
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavStackInset)
    ) {
        item { SettingsHeader(onBack) }

        // ---- who is listening (v2.15.0) -------------------------------------
        // The profile card sits first, above the page's own search: it is the one setting
        // that changes every other one, because each profile has its own library, taste and
        // LK account behind it.
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "프로필") {
                    ProfileCard(
                        onSwitch = onOpenProfilePicker,
                        onEdit = onOpenProfiles,
                        onAdd = onOpenProfiles
                    )
                }
            }
        }

        // ---- the page's search and its eight subjects ----------------------
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 4.dp)) {
                SearchPill(
                    value = query,
                    placeholder = "설정 찾기 · 예: 가사 번역, 보관함 탭",
                    onValueChange = { query = it },
                    onSubmit = {},
                    trailing = {
                        if (query.isNotEmpty()) {
                            Box(
                                Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable { query = "" },
                                contentAlignment = Alignment.Center
                            ) {
                                androidx.compose.material3.Icon(
                                    VeloIcons.Close,
                                    contentDescription = "지우기",
                                    tint = Velo.Muted,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                )
            }
        }
        item {
            androidx.compose.foundation.lazy.LazyRow(
                contentPadding = PaddingValues(horizontal = ScreenPad),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
            ) {
                item(key = "cat-all") {
                    SettingsCategoryChip(
                        label = "전체",
                        count = SettingsSearch.search(query).size,
                        active = onlyCategory < 0,
                        onClick = { onlyCategory = -1 }
                    )
                }
                itemsIndexed(
                    SettingsSpec.categories,
                    key = { index, _ -> "cat-$index" }
                ) { index, name ->
                    val count = SettingsSearch.matches(index, query)
                    SettingsCategoryChip(
                        label = name,
                        count = count,
                        active = onlyCategory == index,
                        onClick = { onlyCategory = if (onlyCategory == index) -1 else index }
                    )
                }
            }
        }
        if (query.isNotBlank()) {
            item {
                val found = SettingsSearch.search(query)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScreenPad, vertical = 8.dp)
                ) {
                    Text(
                        if (found.isEmpty()) {
                            "‘$query’와 맞는 설정이 없습니다. 다른 말로 찾아보세요."
                        } else {
                            "‘$query’ 관련 설정 ${found.size}개 · " +
                                SettingsSearch.categoryCount(query) + "개 카테고리"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2
                    )
                    if (found.isNotEmpty()) {
                        Text(
                            found.take(4).joinToString(" · ") { entry ->
                                SettingsSpec.categories.getOrElse(entry.category) { "" } +
                                    " › " + entry.group
                            } + if (found.size > 4) " 외 ${found.size - 4}곳" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2.copy(alpha = 0.8f),
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // ---- 계정 ----------------------------------------------------------
        if (show(0)) {
        item { SettingsCategoryHeader(SettingsSpec.categories[0], Modifier.padding(horizontal = ScreenPad), expanded = !isCollapsed(0), onClick = { toggleCat(0) }) }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(
                    title = "유튜브 계정"
                ) {
                    YouTubeAccountCard(onOpenLogin = onOpenLogin, onSignOut = onSignOut)
                }
            }
        }
        // v2.15.19: the backup & recovery page is reachable from 설정 as well as from the
        // LK account card on the 나 tab.
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "백업 및 복구") {
                    InfoRow(
                        icon = VeloIcons.CloudDone,
                        title = "백업 및 복구",
                        subtitle = "보관함 복구 · 서버 스냅샷 · 오프라인 JSON 백업 파일",
                        onClick = onOpenBackup,
                        showDivider = false
                    )
                }
            }
        }

        }

        // ---- 재생 ----------------------------------------------------------
        if (show(1)) {
        item { SettingsCategoryHeader(SettingsSpec.categories[1], Modifier.padding(horizontal = ScreenPad), expanded = !isCollapsed(1), onClick = { toggleCat(1) }) }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "다음 곡") {
                    AutoOpenPlayerSection()
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    PlaybackGapSection()
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    AutoPlaySection()
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    InstrumentalRecSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "백그라운드 재생") {
                    BackgroundPlaySection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "Velo Connect") {
                    RemotePlaybackSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "저장 공간") {
                    CacheRow(onOpenStorage = onOpenStorage)
                }
            }
        }

        }

        // ---- 음질·오디오 ---------------------------------------------------
        if (show(2)) {
        item { SettingsCategoryHeader(SettingsSpec.categories[2], Modifier.padding(horizontal = ScreenPad), expanded = !isCollapsed(2), onClick = { toggleCat(2) }) }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "영상 화질") { VideoQualitySection() }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "고급 오디오 & 이퀄라이저") { EqualizerPanel() }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(
                    title = "실험실"
                ) {
                    LabSection()
                }
            }
        }

        }

        // ---- 가사 ----------------------------------------------------------
        if (show(3)) {
        item { SettingsCategoryHeader(SettingsSpec.categories[3], Modifier.padding(horizontal = ScreenPad), expanded = !isCollapsed(3), onClick = { toggleCat(3) }) }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "가사 표시") {
                    LyricStyleSection()
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    WordLyricsSection()
                }
            }
        }

        }

        // ---- 화면·모션 -----------------------------------------------------
        if (show(4)) {
        item { SettingsCategoryHeader(SettingsSpec.categories[4], Modifier.padding(horizontal = ScreenPad), expanded = !isCollapsed(4), onClick = { toggleCat(4) }) }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "테마 및 화면") {
                    ThemeSection()
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    GlassEffectsSection()
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    FlowSpeedSection()
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    IntroSpeedSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(
                    title = "시작 로딩"
                ) {
                    StartupLoadSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(
                    title = "개인화"
                ) {
                    PersonalizationSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(
                    title = "플레이어 페이지 순서"
                ) {
                    PlayerPageOrderSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                // v2.15.22: 풀블리드 · 클래식 · 바이닐 - the same three cards as the player's
                // long-press style sheet, so the look can be chosen here too.
                SettingGroup(
                    title = "플레이어 스타일"
                ) {
                    PlayerStyleSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(
                    title = "보관함 · 재생목록"
                ) {
                    PlaylistBackdropSection()
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    LibraryStartSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "움직이는 재생 화면") {
                    CanvasMotionSection()
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
                    Spacer(Modifier.height(14.dp))
                    CanvasVideoSection()
                }
            }
        }

        }

        // ---- 검색·차트 -----------------------------------------------------
        if (show(5)) {
        item { SettingsCategoryHeader(SettingsSpec.categories[5], Modifier.padding(horizontal = ScreenPad), expanded = !isCollapsed(5), onClick = { toggleCat(5) }) }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(
                    title = "음악 검색 방식"
                ) {
                    MusicSearchSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "차트") {
                    ChartSourceSection(
                        onChanged = onChartSourceChanged,
                        onHotChanged = onHotSourceChanged
                    )
                }
            }
        }

        }

        // ---- 홈·추천 -------------------------------------------------------
        if (show(6)) {
        item { SettingsCategoryHeader(SettingsSpec.categories[6], Modifier.padding(horizontal = ScreenPad), expanded = !isCollapsed(6), onClick = { toggleCat(6) }) }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "홈 배너") {
                    HomeBannerSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(
                    title = "유튜브 · 팔로우"
                ) {
                    YoutubeSettingsSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(
                    title = "추천 제외"
                ) {
                    BlocklistSection()
                }
            }
        }

        }

        // ---- 데이터·정보 ---------------------------------------------------
        if (show(7)) {
        item { SettingsCategoryHeader(SettingsSpec.categories[7], Modifier.padding(horizontal = ScreenPad), expanded = !isCollapsed(7), onClick = { toggleCat(7) }) }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "데이터 관리") {
                    DataSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "신고 기록") {
                    ReportHistorySection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "재생 진단 로그") {
                    PlaybackLogSection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "청취 기록 복원") {
                    RestoreHistorySection()
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)) {
                SettingGroup(title = "앱 정보") {
                    OnboardingReplayRow(onReplay = onReplayOnboarding)
                    Spacer(Modifier.height(4.dp))
                    LastCrashRow()
                    Spacer(Modifier.height(4.dp))
                    InfoRow(
                        icon = VeloIcons.Info,
                        title = "버전",
                        subtitle = "VeloMusic v" + UpdateChecker.currentVersion()
                    )
                    UpdateCard(Modifier.padding(top = 2.dp))
                    Spacer(Modifier.height(8.dp))
                    InfoRow(
                        icon = VeloIcons.Queue,
                        title = "오픈소스 라이선스",
                        subtitle = null,
                        onClick = { licensesOpen = !licensesOpen }
                    )
                    if (licensesOpen) {
                        Text(
                            "NewPipeExtractor v0.27.1 · GPLv3\n" +
                                "jump3r 1.0.5 (LAME MP3 인코더) · LGPL-2.1+\n" +
                                "AndroidX, Media3, OkHttp, Coil · Apache-2.0\n" +
                                "Haze · Apache-2.0\n\n" +
                                "jump3r는 MP3로 저장할 때만 쓰이고, 앱은 수정하지 않은 라이브러리를 " +
                                "그대로 포함합니다. 원본은 git.iem.at/sciss/jump3r 에 있습니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.Muted,
                            modifier = Modifier
                                .padding(vertical = 8.dp)
                                .animateContentSize()
                        )
                    }
                    InfoRow(
                        icon = VeloIcons.Check,
                        title = "개인정보 처리방침",
                        subtitle = null,
                        onClick = { privacyOpen = !privacyOpen }
                    )
                    if (privacyOpen) {
                        Text(
                            "재생 기록, 좋아요, 재생목록, 설정은 이 기기 안에만 저장됩니다. " +
                                "유튜브에 로그인한 경우에만 로그인 쿠키가 기기의 암호화된 저장소에 " +
                                "보관되고, 음악 검색과 스트림 조회를 위해 유튜브·iTunes·LRCLIB·멜론에 " +
                                "요청이 나갑니다. 그 요청에는 곡 제목과 아티스트만 담기고, 계정 " +
                                "정보나 재생 기록은 보내지 않습니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.Muted,
                            modifier = Modifier
                                .padding(vertical = 8.dp)
                                .animateContentSize()
                        )
                    }
                }
            }
        }

        }

        item {
            Text(
                "설정은 이 기기에만 저장되고 계정과는 연결되지 않습니다.\n" +
                    "MP3 변환에는 LAME 기반 인코더(jump3r, LGPL)를 사용합니다.",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScreenPad, vertical = 20.dp)
            )
        }
    }
}

/** 단어별 가사: the switch that keeps whole lines for a listener who prefers them. */
@Composable
private fun WordLyricsSection() {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val on by settings.wordLyrics.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("단어별 가사", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Text(
                if (on) "부르는 줄이 단어 하나씩 색으로 차오릅니다."
                else "줄 전체가 한 번에 밝아집니다.",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                maxLines = 2
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .width(52.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(if (on) Velo.Text else Velo.Surface3)
                .clickable { settings.setWordLyrics(!on) }
        ) {
            Box(
                Modifier
                    .padding(3.dp)
                    .offset(x = if (on) 22.dp else 0.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (on) Velo.Bg else Velo.Muted2)
            )
        }
    }
}

@Composable
private fun SettingsHeader(onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 16.dp, top = 16.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Velo.Surface)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Icon(
                VeloIcons.Back,
                contentDescription = "뒤로",
                tint = Velo.Text,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "설정",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 38.sp, letterSpacing = (-1.3).sp),
                color = Velo.Text
            )
        }
    }
}

/** One of the eight subjects, as a chip: its name and how many settings it holds. */
@Composable
private fun SettingsCategoryChip(label: String, count: Int, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (active) Velo.Text else Velo.Surface)
            .border(0.8.dp, if (active) Velo.Text else Velo.Line, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) Velo.Bg else Velo.Muted,
            maxLines = 1
        )
        if (count > 0) {
            Spacer(Modifier.width(5.dp))
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = if (active) Velo.Bg.copy(alpha = 0.7f) else Velo.Muted2,
                maxLines = 1
            )
        }
    }
}
