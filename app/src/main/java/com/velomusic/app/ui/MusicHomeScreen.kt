package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.HomeBanner
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.ListenCount
import com.velomusic.app.data.Listening
import com.velomusic.app.data.MusicSection
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.PlayerState
import com.velomusic.app.ui.theme.Velo
import androidx.compose.ui.platform.LocalContext
import com.velomusic.app.data.TrackKind
import kotlin.math.abs

/**
 * How much of the home is on the page on its first frames (v2.14.2).
 *
 * The page is measured and given its covers in one pass today: the header, the banner, the
 * artist row, three shelves and the chart, each its own image requests, on the frame the
 * mark has just landed on. A LazyColumn only composes what fits on screen, so the rows after
 * the first two cost the first frame nothing to leave for the next ones - and by the third
 * frame the page is whole, tens of milliseconds before a finger could reach the part that was
 * still on its way. Nothing is removed or shortened: every row mounts, in its own order.
 */
object HomeStage {

    /** The rows the page is drawn with on its first frame (the banner and the first shelf). */
    const val FIRST_FRAME = 2

    /** How many frames the rest of the page is spread over. */
    const val FRAMES = 3

    /** How many of [total] rows are on the page at [frame], counting from 0. */
    fun sectionsOn(frame: Int, total: Int): Int {
        val grown = when {
            frame <= 0 -> FIRST_FRAME
            frame == 1 -> FIRST_FRAME + 2
            frame == 2 -> FIRST_FRAME + 4
            else -> total
        }
        return grown.coerceIn(0, total.coerceAtLeast(0))
    }
}

/** One entry of the home page, so the listener can reorder or hide it. */
private data class HomeSectionSpec(val id: String, val label: String)
private val HOME_SECTION_SPECS = listOf(
    HomeSectionSpec("hero", "오늘의 믹스"),
    HomeSectionSpec("artists", "자주 듣는 아티스트"),
    HomeSectionSpec("similar", "좋아하는 곡과 비슷한 추천"),
    HomeSectionSpec("recent", "최근 재생"),
    HomeSectionSpec("most", "자주 듣는 곡"),
    HomeSectionSpec("chart", "TOP 100 차트"),
    HomeSectionSpec("quick", "빠르게 선택"),
    // 새로 들어보기 sits right after the picks: a door to songs this listener has never
    // played, drawn from the artists they already keep (v2.11.0).
    HomeSectionSpec("fresh", "새로 들어보기"),
    HomeSectionSpec("curated", "큐레이션 플레이리스트")
)

private fun orderedSections(raw: String): List<HomeSectionSpec> {
    if (raw.isBlank()) return HOME_SECTION_SPECS
    val ids = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    val byId = HOME_SECTION_SPECS.associateBy { it.id }
    val out = ids.mapNotNull { byId[it] }
    return out.ifEmpty { HOME_SECTION_SPECS }
}

/**
 * The rows the home last built, so a page behind another tab can keep them.
 *
 * The home is not thrown away when the listener changes tabs (v2.14.2), and rebuilt rows
 * are the one thing it must not do while it is away: the artist shelf and the recommendation
 * pool are the two derivations that cost real work, and the library that feeds them changes
 * while a song plays (v2.14.5).
 */
private class HomeDerived {
    var artists: List<ArtistRow> = emptyList()
    var similar: List<Track> = emptyList()
}

/**
 * Home of the clean magazine design, following the v1.6 reference: the mix carousel at
 * the top, the round faces of the artists actually listened to, the songs that resemble
 * the liked ones, the chart as two scrolling rows, and then the rows the catalogue
 * returned. Every section can be moved or hidden from the home's own editor.
 */
@Composable
fun MusicHomeScreen(
    vm: MainViewModel,
    onSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCard: (BrowseCard) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenTop100: () -> Unit,
    onOpenArtists: () -> Unit = {},
    onOpenFull: (String) -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    onPlay: (List<Track>, Int, String) -> Unit,
    /** The chart is a list: a tap plays the row after it, never a recommendation queue. */
    onPlayList: (List<Track>, Int, String) -> Unit = onPlay,
    /** The banner's 지금 듣기: the card's own list, in its order, from the home. */
    onPlayNow: (List<Track>, Int, String) -> Unit = onPlayList,
    /** The dice in 빠르게 선택: a taste-matched shuffle that keeps recommending (v2.5.0). */
    onPlayRandom: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    // Whether this page is the one in front (v2.14.2). The home now stays composed while the
    // listener is in another tab or under an open page, so the one thing a page behind must
    // not do is keep moving: the banner's 30-second turn and everything it drags with it are
    // held while it is away, and it picks its place up again when it comes back.
    // v2.15.8: a page that is not on a screen in front is not "active" either - the banner's
    // 30-second timer and the library subscription stop with the screen.
    val screenActive = rememberScreenActive()
    val active = LocalTabActive.current && screenActive
    val homeState by vm.home.collectAsStateWithLifecycle()
    // The library is read only while this page is in front (v2.14.5): a home kept behind
    // another tab used to redraw its shelves on every listen count the player wrote.
    val library = rememberLibraryWhileActive(active)
    val top100State by vm.top100.collectAsStateWithLifecycle()
    val chartSourceName by vm.chartSourceName.collectAsStateWithLifecycle()
    val player = rememberNowPlaying()

    var sectionsRaw by remember { mutableStateOf(settings.homeSections) }
    var editing by remember { mutableStateOf(false) }
    // The Velo Connect card is behind a pull now (v2.6.0): it is never on the home at the
    // moment it opens, and a downward pull at the top of the page lets it out.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pullThreshold = remember(density) { with(density) { 64.dp.toPx() } }
    val pull = remember(pullThreshold) { PullReveal(pullThreshold) }
    var connectVisible by remember { mutableStateOf(true) }
    // Long-press selection on the home: the songs of 빠르게 선택 can be handled together
    // (v2.5.0).
    val selection = remember { SelectionState() }
    var pickerOpen by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    // The recommendation songs the listener may say "이 노래 추천 안 함" about, and the one
    // they just said it for: the sheet asks whether the song or its artist (v2.15.0).
    val blockStore = remember { com.velomusic.app.data.BlockStore.get(context) }
    val blocked by blockStore.state.collectAsStateWithLifecycle()
    var blockTarget by remember { mutableStateOf<Track?>(null) }

    val sections = (homeState as? UiState.Ready)?.data.orEmpty()
        // A song or an artist told never to be recommended again leaves the page the moment
        // it is chosen, not on the next rebuild (v2.15.0).
        .map { section ->
            if (blocked.isEmpty) section
            else section.copy(tracks = section.tracks.filterNot { blocked.blocks(it) })
        }
    val hot = sections.firstOrNull { it.title == "빠르게 선택" } ?: sections.firstOrNull { it.tracks.isNotEmpty() }
    val allCards = sections.flatMap { it.cards }.distinctBy { it.id }
    val quickSection = sections.firstOrNull { it.title == "빠르게 선택" }
    val quickCards = quickSection?.cards?.distinctBy { it.id }.orEmpty().ifEmpty { allCards }
    // "빠르게 선택" is songs now: a tile is the song itself and plays it in one tap.
    val quickTracks = quickSection?.tracks.orEmpty()
    // 새로 들어보기: the home's own row of never-heard songs, and the banner's card for it
    // (v2.11.0).
    val freshSection = sections.firstOrNull { it.title == com.velomusic.app.data.FreshPicks.TITLE }
    val freshTracks = freshSection?.tracks.orEmpty()
    val curatedSection = sections.firstOrNull { it.title == "큐레이션 플레이리스트" }
    val curatedCards = curatedSection?.cards?.distinctBy { it.id }.orEmpty().ifEmpty {
        allCards.filter { it !in quickCards }
    }
    val stats = rememberStats(library.playEvents)
    val chartTracks = (top100State as? UiState.Ready)?.data.orEmpty()
    // The official channel portrait of each artist, filled in the background as the row is
    // drawn; a song's own cover is only the fallback (v2.0.0).
    val artistPhotos by vm.artistPhotos.collectAsStateWithLifecycle()
    // What the home last built, kept while the page is behind another tab (v2.14.5).
    val lastDerived = remember { HomeDerived() }
    val artists = remember(stats, library, artistPhotos, active) {
        // Nothing is rebuilt for a page behind another one: the home keeps the rows it has
        // and picks the newest state up when it comes back in front (v2.14.5).
        if (!active) lastDerived.artists else artistRows(library, stats, artistPhotos).also { lastDerived.artists = it }
    }
    LaunchedEffect(artists.map { it.name }) { vm.warmArtistPhotos(artists.map { it.name }) }
    val similar = remember(library, sections, chartTracks, blocked, active) {
        // The pool is compared artist by artist for every song: a few thousand string
        // allocations on the frame that draws the home, three times a minute while a song
        // plays. It is computed when the page is in front and kept otherwise (v2.14.5).
        if (!active) lastDerived.similar
        else blocked.filter(similarTracks(library, sections, chartTracks)).also { lastDerived.similar = it }
    }
    val mostPlayed = remember(stats, library.recent, library.favorites) {
        stats.topTracks
            .mapNotNull { count ->
                library.recent.firstOrNull { it.title == count.name }
                    ?: library.favorites.firstOrNull { it.title == count.name }
            }
            .distinctBy { it.id }
            .take(8)
    }
    val chart = (top100State as? UiState.Ready)?.data.orEmpty()
    // The day's own mix, which is a real playlist: the hero opens it like any other list.
    val dailyMix = remember(library.playlists) {
        library.playlists.firstOrNull { it.id == com.velomusic.app.data.DailyMix.playlistId(com.velomusic.app.data.DailyMix.key()) }
            ?: library.playlists.filter { com.velomusic.app.data.DailyMix.isMix(it.id) }
                .maxByOrNull { it.createdAt }
    }
    // The banner is the listener's own now: the day's mix, their playlists, this month's
    // numbers and the curated cards, in whatever the settings keep switched on (v2.1.0).
    val bannerIds by settings.homeBannerIds.collectAsStateWithLifecycle()
    val month = rememberMonth(library)
    val bannerStats = remember(month, library) {
        HeroStats(
            monthLabel = month.label,
            plays = month.plays,
            hours = String.format(java.util.Locale.KOREA, "%.1f", month.totalMs / 3_600_000.0),
            artists = month.topTracks.map { it.name }.distinct().size,
            cover = month.topTracks.firstOrNull()?.let { top ->
                library.recent.firstOrNull { it.title == top.name }?.thumbnail
                    ?: library.favorites.firstOrNull()?.thumbnail
            } ?: library.favorites.firstOrNull()?.thumbnail
        )
    }
    val heroDeck = remember(bannerIds, dailyMix, library.playlists, curatedCards, bannerStats, freshTracks) {
        heroSlides(
            ids = bannerIds,
            mix = dailyMix,
            playlists = library.playlists,
            curated = curatedCards,
            stats = bannerStats,
            fresh = freshTracks
        )
    }
    val heroPager = androidx.compose.foundation.pager.rememberPagerState(
        pageCount = { heroDeck.size.coerceAtLeast(1) }
    )
    // The page the banner has come to rest on, not the one under the finger. `currentPage`
    // changes on every offset while a card is dragged or animated, and it used to be read in
    // this composable's own body and in a LaunchedEffect key - so a swipe, and the 30-second
    // turn itself, recomposed this entire page (the banner, the shelves, every row) on each
    // frame of the move. `settledPage` changes once, when the card has arrived (v2.14.0).
    val heroSettled by remember(heroPager) {
        androidx.compose.runtime.derivedStateOf { heroPager.settledPage }
    }
    // The banner turns by itself (v2.11.0): every card stays for the seconds the listener
    // set in the settings, thirty by default, and the timer starts again whenever the card
    // changes - a swipe resets it instead of racing the next turn.
    val bannerAuto by settings.bannerAuto.collectAsStateWithLifecycle()
    val bannerAutoSec by settings.bannerAutoSec.collectAsStateWithLifecycle()
    LaunchedEffect(heroDeck.size, bannerAuto, bannerAutoSec, heroSettled, active) {
        if (!active || !bannerAuto || heroDeck.size < 2) return@LaunchedEffect
        kotlinx.coroutines.delay(bannerAutoSec.coerceAtLeast(HomeBanner.AUTO_MIN_SEC) * 1_000L)
        val next = HomeBanner.nextPage(heroSettled, heroDeck.size)
        runCatching { heroPager.animateScrollToPage(next) }
    }
    val heroNow = heroDeck.getOrNull(heroSettled.coerceIn(0, (heroDeck.size - 1).coerceAtLeast(0)))
    val heroPalette = rememberArtworkPalette(heroNow?.thumbnail)
    // Turning cards off in the settings can leave the pager past the new last card: it
    // comes back to the last one instead of drawing a page that no longer exists.
    LaunchedEffect(heroDeck.size) {
        if (heroDeck.isNotEmpty() && heroSettled > heroDeck.lastIndex) {
            heroPager.scrollToPage(heroDeck.lastIndex)
        }
    }
    val currentId = player.current?.id
    // The account's other devices, read once per home frame: the card behind the pull
    // only exists while another device is really playing.
    val connect by com.velomusic.app.data.RemoteControl.state.collectAsStateWithLifecycle()
    val connectAllowed = connectVisible && settings.connectHomeCard && connect.enabled && connect.active
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // A downward pull at the very top of the page is read here, in the Initial pass and
    // without consuming anything, so the list still scrolls exactly as it did. Only when
    // the finger leaves past the threshold is the card let out.
    val pullGesture = Modifier.pointerInput(connectAllowed, listState) {
        if (!connectAllowed) return@pointerInput
        awaitPointerEventScope {
            while (true) {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                pull.start()
                var lastY = down.position.y
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    val dy = change.position.y - lastY
                    lastY = change.position.y
                    val atTop = listState.firstVisibleItemIndex == 0 &&
                        listState.firstVisibleItemScrollOffset == 0
                    pull.drag(dy, atTop)
                    if (change.changedToUp()) break
                }
                pull.release()
            }
        }
    }
    // The band under the status bar follows this page's own head row, not "has the list
    // moved" (v2.14.3): the head is `[로고] Home`, and the Velo Connect card the pull lets
    // out sits above it. So the band stays away while the header is still on the page, and
    // the card's top can never be cut by a band that appeared before the page moved.

    LaunchedEffect(Unit) {
        vm.loadTop100()
        // Built once a day, after the home is on screen: the row is there from the first
        // minute of the day and stays the same until tomorrow.
        vm.ensureDailyMix()
    }

    // The page's own order, read here so the banner's colour field can know whether the
    // mix is still the first thing on it (v2.5.0).
    val order = orderedSections(sectionsRaw)
    val heroFirst = order.firstOrNull()?.id == "hero"
    val musicRecent = remember(library.recent) {
        library.recent.filter { it.kind == TrackKind.MUSIC }
    }

    // The opening's flight owns the first frames (v2.6.0). The home is a heavy tree - a
    // blurred colour field, a pager of covers, a shelf of artwork - and measuring it while
    // the mark was still in the air is what made a cold start stutter, so it waits for the
    // mark to land.
    //
    // Under 나눠 불러오기 (빠른 시작) the waiting part is the hold instead (v2.14.1): the big
    // mark rests still in the middle of the screen before it moves, and a page composed in
    // those frames costs the flight nothing - the frames are already spent on a mark that
    // does not travel. So the page rises into the curtain while the mark is on its hold and
    // is revealed as the curtain clears, which is what the opening has always meant to do
    // ("the home is already composed and loading behind the curtain"). 한 번에 모두 keeps the
    // old rule: its one page only exists at the end of the load, so there is nothing to
    // compose early.
    val intro = LocalIntro.current
    val mountAt = remember { HomeMount.at(settings.startupLoad.value) }
    var mounted by remember { mutableStateOf(intro == null) }
    val appear = remember { androidx.compose.animation.core.Animatable(if (mounted) 1f else 0f) }
    LaunchedEffect(intro) {
        if (intro != null && !mounted) {
            kotlinx.coroutines.withTimeoutOrNull(2_000) {
                androidx.compose.runtime.snapshotFlow { intro.value }
                    .first { HomeMount.ready(it, mountAt) }
            }
            mounted = true
        }
        // Under 빠른 시작 the page was composed behind the curtain, so it is already there
        // when the curtain lifts: a second fade would only delay it again (v2.14.4). The
        // fade stays for the launch that draws its page at the end of the flight.
        if (mountAt <= HomeMount.EARLY) appear.snapTo(1f)
        else appear.animateTo(1f, androidx.compose.animation.core.tween(200))
    }
    // The curtain lifts as soon as this page has something real on it (v2.14.4): a row of
    // songs, a card, a banner. Rows that are still placeholders are not content, and the
    // opening keeps its own clock for those.
    val pageHasContent = sections.any { it.tracks.isNotEmpty() || it.cards.isNotEmpty() }
    LaunchedEffect(mounted, pageHasContent) {
        if (mounted && pageHasContent) IntroState.markPageReady()
    }
    if (!mounted) {
        // The page's own colour while the mark travels: no list, no blur, no artwork.
        Box(Modifier.fillMaxSize().background(Velo.Bg))
        return
    }
    // The page shows its head first and the rest of itself on the next frames (v2.14.2). A
    // cold home was measured, laid out and given its covers all at once: the header, the
    // banner, four shelves and the chart, forty image requests deep, on the one frame the
    // mark had just landed on. Nothing below the fold is drawn on that frame anyway - a
    // LazyColumn composes only what fits - so the rows after the first two are handed to the
    // next frames: the frame that matters draws, and the page is whole 30ms later, long
    // before a finger could reach the part still on its way. No timer and no placeholder: the
    // rows mount in their own order, each exactly as it will stay. This is declared after the
    // opening's gate on purpose - counted behind the curtain, it would all be over before the
    // page it belongs to was drawn.
    var bodyFrames by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        repeat(3) {
            androidx.compose.runtime.withFrameNanos { }
            bodyFrames++
        }
    }
    val mountedSections = HomeStage.sectionsOn(bodyFrames, order.size)

    Box(Modifier.fillMaxSize().graphicsLayer { alpha = appear.value }) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth.value
        val pad = MagazineSpec.pad(width)
        val curatedWidth = MagazineSpec.curatedCardWidth(width)
        val curatedHeight = MagazineSpec.curatedCardHeight(width)
        // One cover size for every sideways music row (최근 재생, 자주 듣는 곡, 좋아하는 곡과
        // 비슷한 추천): three different widths made the rows look misaligned when one scrolled
        // under the next.
        val shelfCard = if (width >= 600f) 168.dp else 148.dp

        // The banner's colour field, from the very top of the screen: it sits behind the
        // header as well, so the page's colour starts under the clock instead of beginning
        // below the title. When the mix is not the page's first row - the layout editor
        // moved it - there is no colour field at all, because there is no banner up there
        // to belong to it (v2.5.0).
        if (heroFirst && heroDeck.isNotEmpty()) {
            val heroBox = (if (width >= 600f) 300.dp else 236.dp) + 44.dp
            val shift by remember(listState) {
                androidx.compose.runtime.derivedStateOf {
                    if (listState.firstVisibleItemIndex > 0) 6000f
                    else listState.firstVisibleItemScrollOffset.toFloat()
                }
            }
            val fade by remember(listState) {
                androidx.compose.runtime.derivedStateOf {
                    if (listState.firstVisibleItemIndex > 0) 0f
                    else (1f - listState.firstVisibleItemScrollOffset / 520f).coerceIn(0f, 1f)
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(heroBox + 150.dp)
                    .graphicsLayer {
                        translationY = -shift
                        alpha = fade
                    }
            ) {
                HeroGlow(
                    palette = heroPalette,
                    playing = player.playing,
                    height = heroBox + 150.dp
                )
            }
        }

        Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(pullGesture),
            contentPadding = PaddingValues(bottom = MagazineListInset)
        ) {
            // Velo Connect sits behind the page's own pull (v2.6.0): the account's other
            // device, its song and its keys, only while it is actually playing something,
            // and only after the listener has pulled the home down for it. The switch that
            // allows it lives in the settings beside the one that turns the feature off.
            val connectAllowed = connectVisible && settings.connectHomeCard && connect.enabled && connect.active
            if (connectAllowed) {
                item(key = "velo-connect") {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = pull.revealed,
                        enter = androidx.compose.animation.expandVertically(
                            animationSpec = androidx.compose.animation.core.spring(
                                dampingRatio = 0.86f,
                                stiffness = 320f
                            )
                        ) + androidx.compose.animation.fadeIn(
                            androidx.compose.animation.core.tween(220)
                        ),
                        exit = androidx.compose.animation.shrinkVertically(
                            animationSpec = androidx.compose.animation.core.tween(200)
                        ) + androidx.compose.animation.fadeOut(
                            androidx.compose.animation.core.tween(160)
                        )
                    ) {
                        SwipeAway(onDismiss = {
                            pull.hide()
                            connectVisible = false
                            settings.connectHomeCard = false
                        }) {
                            Box(Modifier.padding(start = pad.dp, end = pad.dp, top = 10.dp, bottom = 2.dp)) {
                                VeloConnectCard(
                                    remote = connect,
                                    onOpenSettings = onOpenSettings
                                )
                            }
                        }
                    }
                }
            }

            item {
                // The gear that used to sit here is gone: the 홈 배치 수정 key lives at
                // the foot of the page now, where the home ends and the listener is done
                // looking at it (v2.1.0).
                MagazineTitle(title = "Home", leading = { BrandMark() }) {
                    HeaderCircleButton(VeloIcons.Search, "검색", onSearch)
                }
            }

            if (homeState is UiState.Loading) item { LoadingBox() }

            order.forEachIndexed { sectionIndex, spec ->
                // Only the first rows on the first frames (see [mountedSections]). The order
                // never changes as the rest arrives - they are only appended - so a mounted
                // row is never moved under the finger.
                if (sectionIndex >= mountedSections) return@forEachIndexed
                // A little air between the sections: two rows with different shapes read as
                // one block when they touch, and the editor's order made that worse when a
                // compact row landed under the banner (v2.5.0).
                if (sectionIndex > 0) item { Spacer(Modifier.height(12.dp)) }
                when (spec.id) {
                    "hero" -> {
                        if (heroDeck.isNotEmpty()) {
                            item {
                                // The page keeps the cards' own height plus the soft end of
                                // the colour field: a glow that pushed the section taller
                                // would read as a gap under the banner.
                                val heroBox = (if (width >= 600f) 300.dp else 236.dp) + 44.dp
                                Box(Modifier.fillMaxWidth().height(heroBox)) {
                                    // The colour field is drawn behind the whole page, from
                                    // the top of the screen down (see the shell above), so
                                    // the cards sit on it without a second copy here.
                                    HeroCarousel(
                                        slides = heroDeck,
                                        pager = heroPager,
                                        width = width,
                                        pad = pad,
                                        autoTurn = bannerAuto && active,
                                        autoSec = bannerAutoSec,
                                        onOpen = { slide ->
                                            onOpenCard(
                                                BrowseCard(
                                                    id = slide.id,
                                                    title = slide.title,
                                                    subtitle = slide.note.orEmpty(),
                                                    thumbnail = slide.thumbnail,
                                                    pageType = if (slide.opensStats) "STATS" else "HERO"
                                                )
                                            )
                                        },
                                        // 지금 듣기 starts the queue itself: the page is one
                                        // tap further, on the card, not in the way of the
                                        // song (v2.1.0).
                                        onPlayNow = { slide ->
                                            if (slide.playable) {
                                                onPlayNow(slide.tracks, 0, slide.title)
                                            } else {
                                                onOpenCard(
                                                    BrowseCard(
                                                        id = slide.id,
                                                        title = slide.title,
                                                        subtitle = slide.note.orEmpty(),
                                                        thumbnail = slide.thumbnail,
                                                        pageType = if (slide.opensStats) "STATS" else "HERO"
                                                    )
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    "artists" -> if (artists.isNotEmpty()) {
                        item { SectionBar("자주 듣는 아티스트", action = "전체 보기", onAction = onOpenArtists) }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = pad.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                items(artists, key = { "ar-" + it.name }) { row ->
                                    ArtistBubble(row, width, onClick = { onOpenArtist(row.name) })
                                }
                            }
                        }
                    }

                    "similar" -> if (similar.isNotEmpty()) {
                        item { SectionBar("좋아하는 곡과 비슷한 추천") }
                        item {
                            // A row of its own state, reset to the first card whenever the
                            // list changes: the shelf used to show its last items first, as
                            // if it had been scrolled to the end before it was drawn.
                            val rowState = remember(similar.map { it.id }) {
                                androidx.compose.foundation.lazy.LazyListState()
                            }
                            LazyRow(
                                state = rowState,
                                contentPadding = PaddingValues(horizontal = pad.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(similar.distinctBy { it.id }, key = { "sim-" + it.id }) { track ->
                                    RecommendCard(
                                        track = track,
                                        width = shelfCard,
                                        current = track.id == currentId,
                                        playing = player.playing,
                                        onLongClick = { blockTarget = track },
                                        onClick = { onPlay(similar, similar.indexOf(track).coerceAtLeast(0), "비슷한 추천") }
                                    )
                                }
                            }
                        }
                    }

                    "recent" -> {
                        if (musicRecent.isNotEmpty()) {
                            item { SectionBar("최근 재생") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(musicRecent.distinctBy { it.id }.take(14), key = { it.id }) { track ->
                                        RecentCover(
                                            track = track,
                                            width = shelfCard,
                                            current = track.id == currentId,
                                            playing = player.playing,
                                            onClick = {
                                                val queue = musicRecent.take(30)
                                                onPlay(queue, queue.indexOf(track).coerceAtLeast(0), "최근 재생")
                                            },
                                            onMore = { onTrackMore(track) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    "most" -> if (mostPlayed.isNotEmpty()) {
                        item { SectionBar("자주 듣는 곡") }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = pad.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(mostPlayed, key = { "mp-" + it.id }) { track ->
                                    val count = stats.topTracks.firstOrNull { it.name == track.title }
                                    Column(
                                        Modifier
                                            .width(shelfCard)
                                            .pressScale(onClick = {
                                                onPlay(mostPlayed, mostPlayed.indexOf(track).coerceAtLeast(0), "자주 듣는 곡")
                                            })
                                    ) {
                                        Box {
                                            ArtImage(track.thumbnail, Modifier.size(shelfCard), corner = 18.dp)
                                            Box(Modifier.align(Alignment.BottomEnd).padding(7.dp)) {
                                                ArtPlayButton(
                                                    onClick = {
                                                        onPlay(mostPlayed, mostPlayed.indexOf(track).coerceAtLeast(0), "자주 듣는 곡")
                                                    },
                                                    size = 30.dp,
                                                    art = track.thumbnail
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            track.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontSize = 13.5.sp,
                                            color = Velo.Text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            count?.let { "${it.count}회 재생" } ?: track.artist,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontSize = 11.5.sp,
                                            color = Velo.Muted2,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // TOP 100 차트 is the page's fixed row again (v2.12.0): it is drawn
                    // even while the feed is loading and even when it fails, with a key to
                    // ask again. A row that quietly erased itself when one request failed
                    // was the reason the listener could not find the chart at all.
                    "chart" -> {
                        item {
                            SectionBar(
                                "TOP 100 차트",
                                action = "전체 보기",
                                onAction = onOpenTop100
                            )
                        }
                        if (chart.isNotEmpty()) {
                            item {
                                ChartTwoRows(
                                    chart = chart.take(30),
                                    currentId = currentId,
                                    playing = player.playing,
                                    pad = pad,
                                    onPlay = { index -> onPlayList(chart, index, "TOP 100 차트") },
                                    onMore = onTrackMore,
                                    onLongPress = { blockTarget = it }
                                )
                            }
                        } else if (top100State is UiState.Loading || top100State is UiState.Idle) {
                            item { LoadingShelf(146.dp, pad) }
                        } else {
                            item {
                                Box(Modifier.padding(horizontal = pad.dp)) {
                                    ChartUnavailable(onRetry = { vm.loadTop100(true) })
                                }
                            }
                        }
                    }

                    "quick" -> if (quickTracks.isEmpty() && quickSection?.loading == true) {
                        item { SectionBar("빠르게 선택") }
                        item { LoadingShelf(146.dp, pad) }
                    } else if (quickTracks.isNotEmpty()) {
                        item {
                            SectionBar(
                                "빠르게 선택",
                                action = "전체 보기",
                                onAction = { onOpenFull("quick") }
                            )
                        }
                        // Five songs, then the sixth cell is the dice: a taste-matched
                        // shuffle that plays on and keeps recommending (v2.5.0).
                        val five = quickTracks.take(5)
                        val cells = five.size + if (onPlayRandom != null) 1 else 0
                        items(
                            (0 until cells).chunked(2).toList(),
                            key = { row -> "quick-" + row.first() },
                            contentType = { "quickRow" }
                        ) { row ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = pad.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                row.forEach { cell ->
                                    if (cell < five.size) {
                                        val track = five[cell]
                                        QuickSongTile(
                                            track = track,
                                            modifier = Modifier.weight(1f),
                                            current = track.id == currentId,
                                            playing = player.playing,
                                            selected = selection.holds(track),
                                            selecting = selection.active,
                                            onLongClick = { selection.begin(track) }
                                        ) {
                                            if (selection.active) selection.toggle(track)
                                            else onPlay(quickTracks, cell.coerceIn(0, quickTracks.lastIndex), "빠르게 선택")
                                        }
                                    } else {
                                        DiceTile(
                                            modifier = Modifier.weight(1f),
                                            onClick = onPlayRandom ?: {}
                                        )
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    "fresh" -> if (freshTracks.isNotEmpty()) {
                        item {
                            SectionBar(
                                com.velomusic.app.data.FreshPicks.TITLE,
                                action = "전체 보기",
                                onAction = { onOpenFull("fresh") }
                            )
                        }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = pad.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(freshTracks.distinctBy { it.id }, key = { "fresh-" + it.id }) { track ->
                                    RecommendCard(
                                        track = track,
                                        width = shelfCard,
                                        current = track.id == currentId,
                                        playing = player.playing,
                                        onClick = {
                                            val queue = freshTracks
                                            onPlay(queue, queue.indexOf(track).coerceAtLeast(0), com.velomusic.app.data.FreshPicks.TITLE)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    "curated" -> if (curatedCards.isNotEmpty()) {
                        item {
                            SectionBar(
                                "큐레이션 플레이리스트",
                                action = "전체 보기",
                                onAction = { onOpenFull("curated") }
                            )
                        }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = pad.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(curatedCards.take(8), key = { "cur-" + it.id }) { card ->
                                    CuratedCard(
                                        card = card,
                                        width = curatedWidth.dp,
                                        height = curatedHeight.dp,
                                        onOpen = { onOpenCard(card) },
                                        onPlay = { onOpenCard(card) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Any other row the catalogue returned: shown once, never a repeat of a
            // section already printed above.
            val used = setOf("빠르게 선택", "큐레이션 플레이리스트") + hot?.title.orEmpty()
            sections.filter { it.title !in used }.forEach { section ->
                magazineSection(
                    section = section,
                    player = player,
                    pad = pad,
                    contentWidth = width,
                    onOpenCard = onOpenCard,
                    onTrackMore = onTrackMore,
                    onPlay = onPlay,
                    onLongPress = { blockTarget = it }
                )
            }

            if (homeState is UiState.Failed) {
                item { ErrorBox((homeState as UiState.Failed).message, onRetry = { vm.loadHome(true) }) }
            }

            // The foot of the home: the one key that changes the page's own order and
            // which rows it shows (v2.1.0).
            item {
                Box(Modifier.fillMaxWidth().padding(horizontal = pad.dp, vertical = 18.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(CircleShape)
                            .background(Velo.Surface)
                            .border(0.8.dp, Velo.Line, CircleShape)
                            .clickable { editing = true }
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            VeloIcons.Menu,
                            contentDescription = null,
                            tint = Velo.Muted,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(
                            "홈 배치 수정",
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 14.sp,
                            color = Velo.Text,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // While the home is being pulled down, a small capsule says what is behind it, so
        // the gesture is discovered instead of guessed (v2.6.0).
        if (connectAllowed && !pull.revealed && pull.progress > 0.02f) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .graphicsLayer {
                        alpha = pull.progress
                        translationY = (1f - pull.progress) * -10.dp.toPx()
                    }
                    .clip(CircleShape)
                    .background(Velo.Glass)
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Wave, null, tint = Velo.Text, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Velo Connect · 더 당기기",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Text,
                    maxLines = 1
                )
            }
        }

        // The selection the quick tiles started, and the message a bulk add leaves.
        val picked = quickTracks.filter { it.id in selection.ids }
        SelectionBar(
            count = selection.ids.size,
            onAddToPlaylist = { pickerOpen = true },
            onPlayNext = {
                picked.forEach { PlaybackManager.enqueue(it) }
                toast = "${picked.size}곡을 대기열 다음 순서에 추가했습니다"
                selection.clear()
            },
            onLike = {
                picked.forEach { vm.library.toggleFavorite(it) }
                toast = "${picked.size}곡을 좋아요에 담았습니다"
                selection.clear()
            },
            onMore = {
                picked.firstOrNull()?.let(onTrackMore)
                selection.clear()
            },
            onBlock = {
                picked.forEach { blockStore.blockTrack(it) }
                toast = "${picked.size}곡을 추천에서 뺐습니다"
                selection.clear()
            },
            onCancel = { selection.clear() },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        )
        BlurToast(
            text = toast,
            onGone = { toast = null },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 18.dp)
                .padding(bottom = if (selection.active) 88.dp else 18.dp)
        )
        }
    }

    if (pickerOpen) {
        PlaylistPickerSheet(
            playlists = library.playlists.filter { it.id != com.velomusic.app.data.DailyMix.playlistId(com.velomusic.app.data.DailyMix.key()) },
            onPick = { playlist ->
                val picked = quickTracks.filter { it.id in selection.ids }
                vm.library.addTracksToPlaylist(playlist.id, picked)
                toast = "${picked.size}곡을 ${playlist.name}에 추가했습니다"
                pickerOpen = false
                selection.clear()
            },
            onCreate = { pickerOpen = false },
            onDismiss = { pickerOpen = false }
        )
    }

    }

    if (editing) {
        HomeLayoutSheet(
            raw = sectionsRaw,
            onSave = { raw ->
                sectionsRaw = raw
                settings.homeSections = raw
                editing = false
            },
            onDismiss = { editing = false }
        )
    }

    // A long press on any recommended song asks what to take out of the recommendations
    // (v2.15.0): the song, or its artist. The choice is this profile's own ban and is
    // published to the account the way a like is.
    blockTarget?.let { target ->
        HomeBlockSheet(
            track = target,
            onSong = {
                blockStore.blockTrack(target)
                toast = "‘${target.title}’을 추천에서 뺐습니다"
                blockTarget = null
            },
            onArtist = {
                blockStore.blockArtist(target.artist)
                toast = "‘${target.artist}’을 추천에서 뺐습니다"
                blockTarget = null
            },
            onDismiss = { blockTarget = null }
        )
    }
}

/**
 * The choice a long press on a home card offers (v2.15.0): this song, or this artist, never
 * in the recommendations again. It is the same list the settings' 추천 제외 shows, kept per
 * profile and synced to the account.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HomeBlockSheet(
    track: Track,
    onSong: () -> Unit,
    onArtist: () -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 26.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtImage(track.thumbnail, Modifier.size(52.dp), corner = 12.dp, iconSize = 18.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        track.artist,
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "홈 추천에서 빼기",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted
            )
            Spacer(Modifier.height(6.dp))
            BlockSheetRow("이 노래 추천 안 함", "홈·대기열·오늘의 믹스에서 다시 나오지 않습니다", onSong)
            BlockSheetRow("이 아티스트 추천 안 함", "${track.artist}의 곡을 모두 추천에서 뻐니다", onArtist)
            Spacer(Modifier.height(10.dp))
            Text(
                "추천 제외는 이 프로필의 목록에 담기고, LK 계정이 연결돼 있으면 그 계정의 이 프로필 자리에 동기화됩니다. " +
                    "설정 > 추천 제외에서 언제든 풀 수 있습니다.",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
        }
    }
}

@Composable
private fun BlockSheetRow(title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(VeloIcons.Filter, null, tint = Velo.Text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text, maxLines = 1)
            Text(detail, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2, maxLines = 2)
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(16.dp))
    }
}

// ---------------------------------------------------------------------------
// Hero
// ---------------------------------------------------------------------------

@Composable
private fun HeroCarousel(
    slides: List<HeroSlide>,
    pager: androidx.compose.foundation.pager.PagerState,
    width: Float,
    pad: Float,
    onOpen: (HeroSlide) -> Unit,
    onPlayNow: (HeroSlide) -> Unit,
    /** The banner's own turn, which the tablet's two-column row follows too (v2.12.0). */
    autoTurn: Boolean = false,
    autoSec: Int = com.velomusic.app.data.HomeBanner.AUTO_DEFAULT_SEC
) {
    if (slides.isEmpty()) return
    val tablet = width >= 600f
    val cardHeight = if (tablet) 300.dp else 236.dp
    Column {
        if (tablet) {
            // A large screen lays the banner out in two columns, as the listener asked: the
            // whole width was one photograph wide, and a second card could only be reached
            // by swiping (v2.7.0). The row still scrolls for the third card onwards.
            val cardWidth = ((width - 2f * pad - 12f) / 2f).coerceAtLeast(220f)
            // The advertisement turns by itself here too (v2.12.0): the phone's pager got
            // the timer in the second round, and a tablet page that only moved under a
            // finger was the one place the setting did nothing. A page is two cards, so
            // the row moves by two and starts again at the first card.
            val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
            val firstVisible by remember(rowState) {
                androidx.compose.runtime.derivedStateOf { rowState.firstVisibleItemIndex }
            }
            LaunchedEffect(autoTurn, autoSec, firstVisible, slides.size) {
                if (!autoTurn || slides.size <= 2) return@LaunchedEffect
                kotlinx.coroutines.delay(
                    autoSec.coerceAtLeast(com.velomusic.app.data.HomeBanner.AUTO_MIN_SEC) * 1_000L
                )
                val next = com.velomusic.app.data.HomeBanner.nextPage(firstVisible, slides.size, 1)
                runCatching { rowState.animateScrollToItem(next) }
            }
            androidx.compose.foundation.lazy.LazyRow(
                state = rowState,
                contentPadding = PaddingValues(horizontal = pad.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(slides.distinctBy { it.id }, key = { it.id }) { slide ->
                    HeroCard(
                        slide = slide,
                        cardHeight = cardHeight,
                        onOpen = onOpen,
                        onPlayNow = onPlayNow,
                        modifier = Modifier.width(cardWidth.dp)
                    )
                }
            }
        } else {
            androidx.compose.foundation.pager.HorizontalPager(
                state = pager,
                contentPadding = PaddingValues(horizontal = pad.dp),
                pageSpacing = 12.dp
            ) { index ->
                val slide = slides.getOrNull(index) ?: return@HorizontalPager
                HeroCard(
                    slide = slide,
                    cardHeight = cardHeight,
                    onOpen = onOpen,
                    onPlayNow = onPlayNow,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(10.dp))
            BannerDots(pager = pager, count = slides.size)
        }
    }
}

/**
 * The three or four dots under the banner.
 *
 * They are their own composable because they are the only thing that wants the page *under*
 * the finger: reading `currentPage` in the banner's body recomposed the pager and every card
 * in it on each frame of a swipe (v2.14.0). Here a swipe redraws four small circles.
 */
@Composable
private fun BannerDots(
    pager: androidx.compose.foundation.pager.PagerState,
    count: Int
) {
    val current = pager.currentPage
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center
    ) {
        repeat(count) { index ->
            val active = index == current
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(if (active) 7.dp else 5.dp)
                    .clip(CircleShape)
                    .background(if (active) Velo.Text else Velo.Muted2.copy(alpha = 0.5f))
            )
        }
    }
}

/** One banner card: the photograph, its badge, its words and the key that starts it. */
@Composable
private fun HeroCard(
    slide: HeroSlide,
    cardHeight: androidx.compose.ui.unit.Dp,
    onOpen: (HeroSlide) -> Unit,
    onPlayNow: (HeroSlide) -> Unit,
    modifier: Modifier = Modifier
) {
    // The two pieces of chrome on the card - the badge and 지금 듣기 - are thin white veils on
    // the card's own picture instead of a flat white pill that hid the photograph behind it
    // (v2.0.1). They used to be a live blur of the picture, which meant a texture and a
    // RenderEffect for each of the two pieces on every card, again on both cards while the
    // banner moved, and again on every frame of the 30-second turn (v2.14.0). On a photograph
    // at 0.09-0.14 white the blur was almost invisible, so the veil reads the same and costs
    // nothing.
    Box(
        modifier
            .height(cardHeight)
            .clip(RoundedCornerShape(MagazineSpec.CARD_RADIUS_DP.dp))
            .clickable { onOpen(slide) }
    ) {
        ArtImage(
            slide.thumbnail,
            Modifier.fillMaxSize(),
            corner = MagazineSpec.CARD_RADIUS_DP.dp,
            iconSize = 44.dp
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.42f),
                        0.45f to Color.Black.copy(alpha = 0.06f),
                        1f to Color.Black.copy(alpha = 0.62f)
                    )
                )
        )
        Column(Modifier.align(Alignment.TopStart).padding(18.dp)) {
            Text(
                slide.badge,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier
                    .clip(CircleShape)
                    // Quieter than 2.0.1's: a 0.09 veil and no rim, so the badge sits in the
                    // photograph instead of punching a frosted hole in it (v2.0.2, v2.14.0).
                    .background(Color.White.copy(alpha = 0.10f))
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                slide.title,
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 27.sp, lineHeight = 32.sp),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            slide.note?.let { note ->
                Spacer(Modifier.height(5.dp))
                Text(
                    note,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(18.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.15f))
                .border(0.7.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                .clickable { onPlayNow(slide) }
                .padding(horizontal = 17.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                when {
                    slide.opensStats -> "통계 보기"
                    slide.playable -> "지금 듣기"
                    else -> "열어 보기"
                },
                style = MaterialTheme.typography.labelLarge,
                color = Color.White
            )
            Spacer(Modifier.width(6.dp))
            Icon(VeloIcons.Play, null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
    }
}

/**
 * The banner's colour under and above it: the current card's own picture, taken as a
 * palette, spread over a tall soft field.
 *
 * Sliding to another card changes the colour over 720ms ([rememberArtworkPalette] does the
 * cross-fade). It used to drift sideways and breathe all the time as well, through an
 * infinite transition, and the field was a 76dp RenderEffect blur under those transforms: a
 * full-width, 400dp-tall layer re-blurred every frame whether the page moved or not, which is
 * the "banner stutters even when it turns by itself" report of v2.14.0. The softness is now
 * the gradient itself - four stops that fall away to transparent - so the same colour wash is
 * drawn once per palette change and costs nothing while a list scrolls.
 */
@Composable
private fun HeroGlow(
    palette: ArtworkPalette,
    playing: Boolean,
    height: androidx.compose.ui.unit.Dp
) {
    // The song's state no longer changes how the field moves (nothing moves), so [playing]
    // only decides how present the colour is: a paused page rests a little quieter.
    val strength = (if (Velo.isDark) 0.62f else 0.44f) * if (playing) 1f else 0.88f
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .background(
                Brush.verticalGradient(
                    0f to palette.accent.copy(alpha = strength),
                    0.22f to palette.accent.copy(alpha = strength * 0.72f),
                    0.42f to palette.mid.copy(alpha = strength * 0.42f),
                    0.66f to palette.mid.copy(alpha = strength * 0.18f),
                    1f to Color.Transparent
                )
            )
    )
}

/**
 * One song of "빠르게 선택": the cover, the song's own name and its artist. A tile is the
 * song, not the artist behind it - one tap plays it and puts its recommendations behind it.
 */
@Composable
private fun QuickSongTile(
    track: Track,
    modifier: Modifier = Modifier,
    current: Boolean,
    playing: Boolean,
    selected: Boolean = false,
    selecting: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier
            .height(76.dp)
            .magazineCard(radius = MagazineSpec.TILE_RADIUS_DP.dp)
            .then(
                if (onLongClick != null) {
                    Modifier.tapOrLongPress(onClick = onClick, onLongClick = onLongClick)
                } else Modifier.clickable(onClick = onClick)
            )
            .graphicsLayer { alpha = if (selecting && !selected) 0.55f else 1f }
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            ArtImage(track.thumbnail, Modifier.size(52.dp), corner = 12.dp, iconSize = 20.dp)
            if (current) NowPlayingOverlay(playing, corner = 12.dp, modifier = Modifier.size(52.dp))
            if (selecting) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = if (selected) 0.35f else 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(if (selected) Velo.Text else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.32f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            androidx.compose.material3.Icon(VeloIcons.Check, "선택됨", tint = Velo.Bg, modifier = Modifier.size(12.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 13.5.sp,
                color = Velo.Text,
                fontWeight = if (current) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                track.artist,
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 11.5.sp,
                color = Velo.Muted2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * The sixth cell of 빠르게 선택: a die, and a taste-matched shuffle behind it.
 *
 * One tap picks songs the profile already likes, plays the first and starts a radio from
 * it, so the music continues on its own - the same rule as tapping a song, without picking
 * one (v2.5.0).
 */
@Composable
private fun DiceTile(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .height(76.dp)
            .magazineCard(radius = MagazineSpec.TILE_RADIUS_DP.dp)
            .pressScale(onClick = onClick, scale = 0.97f)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                .background(Velo.Surface2),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.foundation.Canvas(Modifier.size(26.dp)) {
                val r = size.minDimension * 0.13f
                val edge = size.minDimension * 0.16f
                val mid = size.minDimension / 2f
                val spots = listOf(
                    androidx.compose.ui.geometry.Offset(edge, edge),
                    androidx.compose.ui.geometry.Offset(size.width - edge, edge),
                    androidx.compose.ui.geometry.Offset(mid, mid),
                    androidx.compose.ui.geometry.Offset(edge, size.height - edge),
                    androidx.compose.ui.geometry.Offset(size.width - edge, size.height - edge)
                )
                drawRoundRect(
                    color = Velo.Text,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.minDimension * 0.22f)
                )
                spots.forEach { spot ->
                    drawCircle(color = Velo.Bg, radius = r, center = spot)
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "랜덤 재생",
                style = MaterialTheme.typography.titleMedium,
                fontSize = 13.5.sp,
                color = Velo.Text,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/** A card that can be pushed off the page to the left or right, with the finger. */
@Composable
private fun SwipeAway(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    // The finger's own number while it is down, the spring's once it is up: a drag never
    // launches a coroutine per pixel, so the card follows the finger without stutter.
    var dragging by remember { mutableStateOf(false) }
    var dragX by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val settle = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val x = if (dragging) dragX else settle.value
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationX = x
                alpha = (1f - (kotlin.math.abs(x) / 900f)).coerceIn(0.25f, 1f)
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragX = settle.value
                        dragging = true
                    },
                    onDragEnd = {
                        dragging = false
                        scope.launch {
                            if (kotlin.math.abs(dragX) > 140f) {
                                settle.snapTo(dragX)
                                settle.animateTo(
                                    if (dragX > 0) 1200f else -1200f,
                                    androidx.compose.animation.core.tween(200)
                                )
                                onDismiss()
                            } else {
                                settle.snapTo(dragX)
                                settle.animateTo(0f, androidx.compose.animation.core.spring())
                            }
                        }
                    },
                    onDragCancel = {
                        dragging = false
                        scope.launch {
                            settle.snapTo(dragX)
                            settle.animateTo(0f, androidx.compose.animation.core.spring())
                        }
                    }
                ) { change, dx ->
                    change.consume()
                    dragX += dx
                }
            }
    ) {
        content()
    }
}

// ---------------------------------------------------------------------------
// Artists
// ---------------------------------------------------------------------------

/** One artist of the round row: portrait, name and the reason it is here. */
private data class ArtistRow(val name: String, val image: String?, val detail: String)

private fun hasHangul(text: String): Boolean = text.any { it in '가'..'힣' }

private fun artistRows(
    library: LibraryState,
    stats: com.velomusic.app.data.ListeningStats,
    photos: Map<String, String> = emptyMap()
): List<ArtistRow> {
    fun portrait(name: String, cover: String?): String? {
        val key = com.velomusic.app.data.ArtistPhotos.key(name)
        val known = photos[key]
        return Thumbs.highRes(known?.takeIf { it.isNotBlank() } ?: cover)
    }
    val followed = library.followedArtists
    val fromStats = stats.topArtists.take(10)
    val merged = LinkedHashMap<String, ListenCount>()
    fromStats.forEach { row ->
        // One person, one bubble: an artist whose Korean spelling was learned from the
        // catalogue is folded into that name, so "Ayatsuno Yuni" and "아야츠노 유니" no
        // longer appear as two artists.
        val canonical = com.velomusic.app.net.ITunes.koreanArtist(row.name)
        val fixed = row.copy(name = canonical)
        val key = canonical.trim().lowercase().replace(" ", "")
        val existing = merged[key]
        // Two spellings of the same artist (Ayatsuno Yuni / 아야츠노 유니) often win the
        // same top song: when they do, they are one person, and the Korean spelling is
        // the one shown.
        val other = merged.values.firstOrNull {
            it.trackId.isNotEmpty() && it.trackId == fixed.trackId
        }
        when {
            other != null -> {
                val keepRow = if (fixed.ms > other.ms) fixed else other
                val keepName = if (hasHangul(other.name) && !hasHangul(fixed.name)) other.name
                else if (hasHangul(fixed.name) && !hasHangul(other.name)) fixed.name
                else keepRow.name
                val keyOld = merged.entries.first { it.value === other }.key
                merged[keyOld] = keepRow.copy(name = keepName, ms = maxOf(fixed.ms, other.ms))
            }
            existing == null -> merged[key] = fixed
        }
    }
    val rows = merged.values.sortedByDescending { it.ms }.map { row ->
        ArtistRow(
            name = row.name,
            image = portrait(
                row.name,
                row.thumbnail
                    ?: library.recent.firstOrNull { it.artist.equals(row.name, true) }?.thumbnail
            ),
            detail = if (row.count > 0) "재생 ${row.count}회" else "아티스트"
        )
    }
    // Followed artists come first, even if their listening time is small.
    val followedRows = followed.mapNotNull { name ->
        rows.firstOrNull { it.name.equals(name, true) }
            ?: ArtistRow(
                name = name,
                image = portrait(
                    name,
                    library.recent.firstOrNull { it.artist.equals(name, true) }?.thumbnail
                ),
                detail = "팔로잉"
            )
    }
    return (followedRows + rows).distinctBy { it.name.lowercase() }.take(10)
}

@Composable
private fun ArtistBubble(row: ArtistRow, windowWidth: Float, onClick: () -> Unit) {
    val size = if (windowWidth >= 600f) 104.dp else 84.dp
    Column(
        Modifier.width(size + 18.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ArtImage(row.image, Modifier.size(size), corner = size / 2, iconSize = 26.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            row.name,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 12.5.sp,
            color = Velo.Text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            row.detail,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.5.sp,
            color = Velo.Muted2,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            // The name above is centred on the circle; the line under it sits on the same
            // axis instead of starting at the left edge.
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Songs that resemble the liked ones: the artists the listener already loves, drawn from
 * the catalogue rows the home already returned. No different genre is mixed in.
 */
internal fun similarTracks(
    library: LibraryState,
    sections: List<MusicSection>,
    chart: List<Track> = emptyList()
): List<Track> {
    // The artist key is built once per row and compared as a plain string (v2.14.9): the
    // comparator used to lowercase and strip spaces over and over while sorting.
    fun artistKey(name: String): String = name.lowercase().replace(" ", "")
    val likedArtists = (library.favorites.map { it.artist } + library.recent.take(12).map { it.artist })
        .filter { it.isNotBlank() }
        .map { artistKey(it) }
        .toSet()
    if (likedArtists.isEmpty()) return emptyList()
    val pool = sections.flatMap { it.tracks } + chart + library.recent
    // How much this listener already loves each artist: the songs of an artist they like
    // most come first, and the shelf always opens on its best row instead of wherever the
    // catalogue answer happened to end.
    val affinity = HashMap<String, Int>()
    (library.favorites + library.recent).forEach { track ->
        val key = artistKey(track.artist)
        if (key.isNotBlank()) affinity[key] = (affinity[key] ?: 0) + 1
    }
    // A song that is already liked is not a recommendation: it is already in the library,
    // and seeing it here read as the app suggesting what the listener just chose.
    val likedIds = library.favorites.mapTo(HashSet()) { it.id }
    val likedKeys = library.favorites.mapTo(HashSet()) {
        it.title.lowercase().trim() + "|" + it.artist.lowercase().trim()
    }
    fun affinityOf(artist: String): Int {
        affinity[artist]?.let { return it }
        var best = 0
        for ((name, count) in affinity) {
            if (artist.contains(name) || name.contains(artist)) {
                if (count > best) best = count
            }
        }
        return best
    }
    val seen = HashSet<String>()
    val matched = ArrayList<Pair<Track, Int>>()
    for (track in pool) {
        val artist = artistKey(track.artist)
        val match = likedArtists.any { a -> artist.contains(a) || a.contains(artist) }
        if (!match || track.id.isBlank() || track.kind != TrackKind.MUSIC || track.id in likedIds) continue
        val key = track.title.lowercase().trim() + "|" + track.artist.lowercase().trim()
        if (key in likedKeys || !seen.add(track.id)) continue
        matched.add(track to affinityOf(artist))
    }
    return matched
        .sortedWith(compareByDescending<Pair<Track, Int>> { it.second })
        .map { it.first }
        .take(12)
}

@Composable
private fun RecommendCard(
    track: Track,
    width: androidx.compose.ui.unit.Dp,
    current: Boolean,
    playing: Boolean,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Column(Modifier.width(width).pressScale(onClick = onClick, onLongClick = onLongClick)) {
        Box {
            ArtImage(track.thumbnail, Modifier.size(width), corner = 18.dp)
            if (current) NowPlayingOverlay(playing, corner = 18.dp, modifier = Modifier.size(width))
            // A plain key rather than a blur of the cover: the haze in a scrolling row was
            // one more moving part at the exact moment a tap plays a song, and the flat key
            // reads just as well on any cover.
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                ArtPlayButton(onClick = onClick, size = 32.dp, art = track.thumbnail)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            track.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 13.5.sp,
            color = Velo.Text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            track.artist,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 11.5.sp,
            color = Velo.Muted2,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ---------------------------------------------------------------------------
// Chart, two scrolling rows
// ---------------------------------------------------------------------------

@Composable
private fun ChartTwoRows(
    chart: List<Track>,
    currentId: String?,
    playing: Boolean,
    pad: Float,
    onPlay: (Int) -> Unit,
    onMore: (Track) -> Unit,
    /** A long press on a row: the song is not recommended again (v2.15.0). */
    onLongPress: ((Track) -> Unit)? = null
) {
    val columnWidth = 262.dp
    val columns = chart.take(30).withIndex().toList().chunked(2)
    LazyRow(
        contentPadding = PaddingValues(horizontal = pad.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(columns, key = { "col-" + it.first().index }) { pair ->
            Column(
                Modifier
                    .width(columnWidth)
                    .magazineCard(radius = 16.dp)
                    .padding(vertical = 4.dp)
            ) {
                pair.forEach { entry ->
                    val track = entry.value
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .pressScale(
                                onClick = { onPlay(entry.index) },
                                onLongClick = onLongPress?.let { block -> { block(track) } }
                            )
                            .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${entry.index + 1}",
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 13.sp,
                            color = if (track.id == currentId) Velo.Accent else Velo.Muted2,
                            modifier = Modifier.width(22.dp)
                        )
                        Box {
                            ArtImage(track.thumbnail, Modifier.size(40.dp), corner = 9.dp)
                            if (track.id == currentId) {
                                NowPlayingOverlay(playing, corner = 9.dp, modifier = Modifier.size(40.dp))
                            }
                        }
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 12.5.sp,
                                color = Velo.Text,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                track.artist,
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted2,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).clickable { onMore(track) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.More, "더보기", tint = Velo.Muted2, modifier = Modifier.size(14.dp))
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.height(44.dp))
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Home editor
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeLayoutSheet(
    raw: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // The editor works on the full list: hidden sections are those the saved order left out.
    // Every row is listed, including the ones the saved order leaves out: a hidden section
    // is still a row here, at the end, so it can be brought back. The editor used to draw
    // only the visible ids, so once a row was hidden it could never be found again
    // (v2.5.0).
    val shownIds = remember(raw) { orderedSections(raw).map { it.id } }
    var order by remember {
        mutableStateOf(shownIds + HOME_SECTION_SPECS.map { it.id }.filter { it !in shownIds })
    }
    var hidden by remember {
        mutableStateOf(HOME_SECTION_SPECS.map { it.id }.filter { it !in shownIds }.toSet())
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
        ) {
            Text("홈 편집", style = MaterialTheme.typography.titleLarge, color = Velo.Text, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            // Drag to reorder: the row follows the finger and the rows it passes change
            // places under it, so the order is the one on screen when the finger lifts.
            val rowHeightPx = with(androidx.compose.ui.platform.LocalDensity.current) { 52.dp.toPx() }
            var dragIndex by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
            var dragOffset by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            order.forEachIndexed { index, id ->
                val spec = HOME_SECTION_SPECS.firstOrNull { it.id == id } ?: return@forEachIndexed
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .graphicsLayer {
                            translationY = if (index == dragIndex) dragOffset else 0f
                        }
                        .zIndex(if (index == dragIndex) 1f else 0f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (index == dragIndex) Velo.Surface3 else Velo.Surface2)
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        spec.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (id in hidden) Velo.Muted2 else Velo.Text,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (id in hidden) "숨김" else "보임",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (id in hidden) Velo.Muted2 else Velo.Teal,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                hidden = if (id in hidden) hidden - id else hidden + id
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .pointerInput(index, order.size) {
                                detectDragGestures(
                                    onDragStart = {
                                        dragIndex = index
                                        dragOffset = 0f
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount.y
                                        val at = order.indexOf(id)
                                        if (at < 0) return@detectDragGestures
                                        if (dragOffset > rowHeightPx / 2f && at < order.lastIndex) {
                                            order = order.toMutableList().also {
                                                val tmp = it[at]; it[at] = it[at + 1]; it[at + 1] = tmp
                                            }
                                            dragOffset -= rowHeightPx
                                            dragIndex = at + 1
                                        } else if (dragOffset < -rowHeightPx / 2f && at > 0) {
                                            order = order.toMutableList().also {
                                                val tmp = it[at]; it[at] = it[at - 1]; it[at - 1] = tmp
                                            }
                                            dragOffset += rowHeightPx
                                            dragIndex = at - 1
                                        }
                                    },
                                    onDragEnd = {
                                        dragIndex = -1
                                        dragOffset = 0f
                                    },
                                    onDragCancel = {
                                        dragIndex = -1
                                        dragOffset = 0f
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            VeloIcons.Menu,
                            contentDescription = "끌어서 순서 바꾸기",
                            tint = Velo.Muted2,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "저장",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Bg,
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(Velo.Text)
                        .clickable {
                            onSave(order.filter { it !in hidden }.joinToString(","))
                        }
                        .padding(vertical = 13.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Text(
                    "기본값",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Text,
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(Velo.Surface2)
                        .clickable {
                            onSave("")
                        }
                        .padding(vertical = 13.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Cards shared with the older rows
// ---------------------------------------------------------------------------

@Composable
private fun RecentCover(
    track: Track,
    width: androidx.compose.ui.unit.Dp,
    current: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    Column(
        Modifier
            .width(width)
            .pressScale(onClick = onClick)
    ) {
        Box {
            ArtImage(track.thumbnail, Modifier.size(width), corner = 18.dp)
            if (current) {
                NowPlayingOverlay(playing, corner = 18.dp, modifier = Modifier.size(width))
            }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
            ) {
                ArtPlayButton(onClick = onClick, size = 32.dp, art = track.thumbnail)
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            track.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 14.sp,
            color = Velo.Text,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            track.artist,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = Velo.Muted2,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * The shape of a row that has not answered yet (v2.9.2).
 *
 * Three card-shaped blocks and the two lines of a song, in the page's own surface colours:
 * the listener sees where the row will be and that it is on its way, instead of a page that
 * is short and then jumps.
 */
@Composable
private fun LoadingShelf(width: androidx.compose.ui.unit.Dp, pad: Float) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            "불러오는 중",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            modifier = Modifier.padding(start = pad.dp, bottom = 8.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = pad.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            userScrollEnabled = false
        ) {
            items(3) {
                Column(Modifier.width(width)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(width)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                            .background(Velo.wash(0.055f))
                    )
                    Spacer(Modifier.height(9.dp))
                    Box(
                        Modifier
                            .fillMaxWidth(0.68f)
                            .height(11.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                            .background(Velo.wash(0.045f))
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth(0.42f)
                            .height(9.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(5.dp))
                            .background(Velo.wash(0.035f))
                    )
                }
            }
        }
    }
}

/** A remaining music section: its browse cards, then its songs, both scrolling sideways. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun LazyListScope.magazineSection(
    section: MusicSection,
    player: NowPlaying,
    pad: Float,
    contentWidth: Float,
    onOpenCard: (BrowseCard) -> Unit,
    onTrackMore: (Track) -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit,
    /** A long press on any recommended song: no more of it in the recommendations (v2.15.0). */
    onLongPress: ((Track) -> Unit)? = null
) {
    val cardWidth = if (contentWidth >= 600f) 168.dp else 146.dp
    // The row's place is kept while its answer is still travelling (v2.9.2): its title, a
    // quiet "불러오는 중" and the shapes of the cards that are about to arrive.
    if (section.loading && section.cards.isEmpty() && section.tracks.isEmpty()) {
        item { SectionBar(section.title) }
        item { LoadingShelf(cardWidth, pad) }
        return
    }
    if (section.cards.isNotEmpty()) {
        item { SectionBar(section.title) }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = pad.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(section.cards.distinctBy { it.id }, key = { "s-" + it.id }) { card ->
                    MagazineAlbumCard(
                        card,
                        cardWidth,
                        modifier = Modifier.animateItem(
                            fadeInSpec = tween(220),
                            placementSpec = spring(
                                dampingRatio = 0.86f,
                                stiffness = 320f,
                                visibilityThreshold = IntOffset.VisibilityThreshold
                            ),
                            fadeOutSpec = tween(220)
                        )
                    ) { onOpenCard(card) }
                }
            }
        }
    }
    if (section.tracks.isNotEmpty()) {
        val queue = section.tracks.distinctBy { it.id }
        val label = if (section.cards.isNotEmpty()) section.title + " 곡" else section.title
        item { SectionBar(label) }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = pad.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(queue, key = { "t-" + it.id }) { track ->
                    Column(
                        Modifier
                            // Blocking a song takes it out of the row with a fade and lets the
                            // songs after it glide forward on a soft spring (v2.15.1).
                            .animateItem(
                                fadeInSpec = tween(220),
                                placementSpec = spring(
                                    dampingRatio = 0.86f,
                                    stiffness = 320f,
                                    visibilityThreshold = IntOffset.VisibilityThreshold
                                ),
                                fadeOutSpec = tween(220)
                            )
                            .width(cardWidth)
                            .pressScale(
                                onClick = {
                                    onPlay(queue, queue.indexOf(track).coerceAtLeast(0), label)
                                },
                                onLongClick = onLongPress?.let { block -> { block(track) } }
                            )
                    ) {
                        Box {
                            ArtImage(track.thumbnail, Modifier.size(cardWidth), corner = 18.dp)
                            if (track.id == player.current?.id) {
                                NowPlayingOverlay(
                                    player.playing,
                                    corner = 18.dp,
                                    modifier = Modifier.size(cardWidth)
                                )
                            }
                            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                                ArtPlayButton(
                                    onClick = { onPlay(queue, queue.indexOf(track).coerceAtLeast(0), label) },
                                    size = 32.dp,
                                    art = track.thumbnail
                                )
                            }
                        }
                        Spacer(Modifier.height(9.dp))
                        Text(
                            track.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 14.sp,
                            color = Velo.Text,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            track.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 12.sp,
                            color = Velo.Muted2,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MagazineAlbumCard(
    card: BrowseCard,
    width: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier
            .width(width)
            .containerOrigin(morphKeyOf(card), 18.dp)
            .pressScale(onClick = onClick)
    ) {
        Box {
            ArtImage(card.thumbnail, Modifier.size(width), corner = 18.dp)
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                ArtPlayButton(onClick = onClick, size = 32.dp, art = card.thumbnail)
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            card.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 14.sp,
            color = Velo.Text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            if (card.pageType.contains("ARTIST")) "아티스트" else card.subtitle,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = Velo.Muted2,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}


/**
 * The chart's row when the feed does not answer: the shelf keeps its place and says so,
 * with one key to ask again (v2.12.0). Silence here was read as the row being gone.
 */
@Composable
private fun ChartUnavailable(onRetry: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "차트를 불러오지 못했어요",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1
            )
            Text(
                "네트워크를 확인하고 다시 시도해 주세요",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 1
            )
        }
        Row(
            Modifier
                .clip(CircleShape)
                .background(Velo.Text)
                .clickable(onClick = onRetry)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(VeloIcons.Refresh, null, tint = Velo.Bg, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "다시 시도",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Bg
            )
        }
    }
}
