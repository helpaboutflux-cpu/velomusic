package com.velomusic.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.HomeBanner
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.ListenCount
import com.velomusic.app.data.ListeningStats
import com.velomusic.app.data.MusicSection
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.flow.first

/**
 * How much of the home is on the page on its first frames (v2.14.2). Kept from the magazine
 * home so a cold start still spreads the rows after the first two over the next frames.
 */
object HomeStage {
    const val FIRST_FRAME = 2
    const val FRAMES = 3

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

/** The four home filter chips (v1.1.0 Spotify home). */
val HOME_FILTERS: List<String> = listOf("전체", "노래", "플레이리스트", "아티스트")

/** Whether a home section belongs to the chosen filter chip. Pure, so it can be tested. */
fun homeSectionMatchesFilter(id: String, filter: String): Boolean = when (filter) {
    "노래" -> id in setOf("recent", "most", "similar", "quick", "fresh", "chart")
    "플레이리스트" -> id in setOf("hero", "curated")
    "아티스트" -> id == "artists"
    else -> true
}

/** The greeting at the top of the home, by the listener's hour of day. Pure for tests. */
fun homeGreeting(hour: Int): String = when (hour) {
    in 5..11 -> "좋은 아침이에요"
    in 12..17 -> "좋은 오후예요"
    in 18..22 -> "좋은 저녁이에요"
    else -> "늦은 밤이에요"
}

/**
 * Home of VeloMusic Lite v1.1.0 — the Spotify-style dark home.
 *
 * A flat #121212 canvas: a short greeting header with search/settings keys, four filter
 * chips, a two-column grid of compact #282828 quick-access tiles (liked songs, recent
 * plays, today's mix, the listener's playlists), then the real Lite data as bold section
 * titles over square/round cover carousels. Every card comes from data Lite already has;
 * nothing is a placeholder. No blur, no Haze, no colour-washed backdrop - and the only
 * motion is the short fade the page mounts with.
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
    val screenActive = rememberScreenActive()
    val active = LocalTabActive.current && screenActive
    val homeState by vm.home.collectAsStateWithLifecycle()
    val library = rememberLibraryWhileActive(active)
    val top100State by vm.top100.collectAsStateWithLifecycle()
    val player = rememberNowPlaying()

    var sectionsRaw by remember { mutableStateOf(settings.homeSections) }
    var editing by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(HOME_FILTERS.first()) }
    var blockTarget by remember { mutableStateOf<Track?>(null) }

    val sections = (homeState as? UiState.Ready)?.data.orEmpty()
    val quickSection = sections.firstOrNull { it.title == "빠르게 선택" }
    val quickTracks = quickSection?.tracks.orEmpty()
    val freshSection = sections.firstOrNull { it.title == com.velomusic.app.data.FreshPicks.TITLE }
    val freshTracks = freshSection?.tracks.orEmpty()
    val allCards = sections.flatMap { it.cards }.distinctBy { it.id }
    val curatedSection = sections.firstOrNull { it.title == "큐레이션 플레이리스트" }
    val curatedCards = curatedSection?.cards?.distinctBy { it.id }.orEmpty().ifEmpty { allCards }
    val stats = rememberStats(library.playEvents)
    val chart = (top100State as? UiState.Ready)?.data.orEmpty()
    val artistPhotos by vm.artistPhotos.collectAsStateWithLifecycle()
    val lastDerived = remember { HomeDerived() }
    val artists = remember(stats, library, artistPhotos, active) {
        if (!active) lastDerived.artists
        else artistRows(library, stats, artistPhotos).also { lastDerived.artists = it }
    }
    LaunchedEffect(artists.map { it.name }) { vm.warmArtistPhotos(artists.map { it.name }) }
    val similar = remember(library, sections, chart, active) {
        if (!active) lastDerived.similar
        else similarTracks(library, sections, chart).also { lastDerived.similar = it }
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
    val dailyMix = remember(library.playlists) {
        library.playlists.firstOrNull {
            it.id == com.velomusic.app.data.DailyMix.playlistId(com.velomusic.app.data.DailyMix.key())
        } ?: library.playlists.filter { com.velomusic.app.data.DailyMix.isMix(it.id) }
            .maxByOrNull { it.createdAt }
    }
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
    val currentId = player.current?.id
    val musicRecent = remember(library.recent) { library.recent.filter { it.kind == TrackKind.MUSIC } }

    LaunchedEffect(Unit) {
        vm.loadTop100()
        vm.ensureDailyMix()
    }

    // The launch gate: the page is drawn behind the curtain and fades in over 180ms.
    val intro = LocalIntro.current
    val mountAt = remember { HomeMount.at(settings.startupLoad.value) }
    var mounted by remember { mutableStateOf(intro == null) }
    var appeared by remember { mutableStateOf(mounted) }
    LaunchedEffect(intro) {
        if (intro != null && !mounted) {
            kotlinx.coroutines.withTimeoutOrNull(2_000) {
                androidx.compose.runtime.snapshotFlow { intro.value }
                    .first { HomeMount.ready(it, mountAt) }
            }
            mounted = true
        }
        if (mountAt <= HomeMount.EARLY) appeared = true
        else {
            kotlinx.coroutines.delay(16)
            appeared = true
        }
    }
    val pageHasContent = sections.any { it.tracks.isNotEmpty() || it.cards.isNotEmpty() }
    LaunchedEffect(mounted, pageHasContent) {
        if (mounted && pageHasContent) IntroState.markPageReady()
    }
    if (!mounted) {
        Box(Modifier.fillMaxSize().background(Spot.bg))
        return
    }

    var bodyFrames by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        repeat(3) {
            androidx.compose.runtime.withFrameNanos { }
            bodyFrames++
        }
    }
    val order = orderedSections(sectionsRaw)
    val mountedSections = HomeStage.sectionsOn(bodyFrames, order.size)
    // The one motion of the home (v1.1.1): a 200ms fade while rising 22dp from below as
    // the page mounts (FastOutSlowIn, graphics layer only).
    val appear by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = tween(SpotMotion.IN_MS, easing = FastOutSlowInEasing),
        label = "homeAppear"
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Spot.bg)
            .graphicsLayer {
                alpha = appear
                translationY = (1f - appear) * SpotMotion.RISE_DP.dp.toPx()
            }
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = maxWidth.value
            val pad = MagazineSpec.pad(width)
            val cardSize = if (width >= 600f) 164.dp else 140.dp

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = MagazineListInset)
            ) {
                // ---- header: greeting + search / settings ----
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = pad.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                homeGreeting(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)),
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                                color = Spot.text,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "VeloMusic Lite",
                                style = MaterialTheme.typography.labelMedium,
                                color = Spot.muted
                            )
                        }
                        SpotIconKey(VeloIcons.Search, "검색", onSearch, size = 44.dp, iconSize = 21.dp)
                        SpotIconKey(VeloIcons.Settings, "설정", onOpenSettings, size = 44.dp, iconSize = 20.dp)
                    }
                }

                // ---- filter chips ----
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = pad.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(HOME_FILTERS, key = { "chip-" + it }) { label ->
                            val on = label == filter
                            Text(
                                label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (on) Spot.onGreen else Spot.text,
                                modifier = Modifier
                                    .clip(SpotCorners.Thumb)
                                    .background(if (on) Spot.green else Spot.sub)
                                    .clickable { filter = label }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                // ---- quick access tiles: 2 columns, #282828, square cover + bold title ----
                val tiles = quickTiles(library, dailyMix, musicRecent, onOpenCard)
                if (tiles.isNotEmpty() && filter != "아티스트") {
                    item { Spacer(Modifier.height(14.dp)) }
                    items(
                        tiles.chunked(2).toList().withIndex().toList(),
                        key = { entry -> "tiles-" + entry.index }
                    ) { entry ->
                        val row = entry.value
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = pad.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { tile ->
                                QuickAccessTile(tile, Modifier.weight(1f))
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                if (homeState is UiState.Loading) item { LoadingBox() }

                // ---- sections: bold title + square/round cover carousels ----
                val shown = order.filter { homeSectionMatchesFilter(it.id, filter) }
                shown.forEachIndexed { sectionIndex, spec ->
                    if (sectionIndex >= mountedSections) return@forEachIndexed
                    when (spec.id) {
                        "hero" -> if (heroDeck.isNotEmpty()) {
                            item { SpotSectionBar("오늘의 믹스") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(heroDeck.distinctBy { it.id }, key = { "hero-" + it.id }) { slide ->
                                        HeroSquareCard(
                                            slide = slide,
                                            size = cardSize,
                                            onClick = {
                                                if (slide.playable) onPlayNow(slide.tracks, 0, slide.title)
                                                else onOpenCard(
                                                    BrowseCard(
                                                        id = slide.id,
                                                        title = slide.title,
                                                        subtitle = slide.note.orEmpty(),
                                                        thumbnail = slide.thumbnail,
                                                        pageType = if (slide.opensStats) "STATS" else "HERO"
                                                    )
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        "artists" -> if (artists.isNotEmpty()) {
                            item {
                                SpotSectionBar("자주 듣는 아티스트", action = "전체 보기", onAction = onOpenArtists)
                            }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(artists, key = { "ar-" + it.name }) { row ->
                                        ArtistRoundCard(row, width, onClick = { onOpenArtist(row.name) })
                                    }
                                }
                            }
                        }

                        "similar" -> if (similar.isNotEmpty()) {
                            item { SpotSectionBar("좋아하는 곡과 비슷한 추천") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(similar.distinctBy { it.id }, key = { "sim-" + it.id }) { track ->
                                        TrackSquareCard(
                                            track = track,
                                            size = cardSize,
                                            current = track.id == currentId,
                                            onClick = {
                                                onPlay(similar, similar.indexOf(track).coerceAtLeast(0), "비슷한 추천")
                                            },
                                            onLongClick = { blockTarget = track }
                                        )
                                    }
                                }
                            }
                        }

                        "recent" -> if (musicRecent.isNotEmpty()) {
                            item { SpotSectionBar("최근 재생") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(musicRecent.distinctBy { it.id }.take(14), key = { it.id }) { track ->
                                        TrackSquareCard(
                                            track = track,
                                            size = cardSize,
                                            current = track.id == currentId,
                                            onClick = {
                                                val queue = musicRecent.take(30)
                                                onPlay(queue, queue.indexOf(track).coerceAtLeast(0), "최근 재생")
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        "most" -> if (mostPlayed.isNotEmpty()) {
                            item { SpotSectionBar("자주 듣는 곡") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(mostPlayed, key = { "mp-" + it.id }) { track ->
                                        TrackSquareCard(
                                            track = track,
                                            size = cardSize,
                                            current = track.id == currentId,
                                            subtitle = stats.topTracks.firstOrNull { it.name == track.title }
                                                ?.let { "${it.count}회 재생" } ?: track.artist,
                                            onClick = {
                                                onPlay(mostPlayed, mostPlayed.indexOf(track).coerceAtLeast(0), "자주 듣는 곡")
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        "chart" -> {
                            item { SpotSectionBar("TOP 100 차트", action = "전체 보기", onAction = onOpenTop100) }
                            if (chart.isNotEmpty()) {
                                item {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = pad.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(chart.take(12).withIndex().toList(), key = { "chart-" + it.index + "-" + it.value.id }) { entry ->
                                            val track = entry.value
                                            ChartSquareCard(
                                                rank = entry.index + 1,
                                                track = track,
                                                size = cardSize,
                                                current = track.id == currentId,
                                                onClick = { onPlayList(chart, entry.index, "TOP 100 차트") },
                                                onMore = { onTrackMore(track) }
                                            )
                                        }
                                    }
                                }
                            } else if (top100State is UiState.Loading || top100State is UiState.Idle) {
                                item { SpotLoadingShelf(cardSize, pad) }
                            } else {
                                item {
                                    Box(Modifier.padding(horizontal = pad.dp)) {
                                        ChartUnavailable(onRetry = { vm.loadTop100(true) })
                                    }
                                }
                            }
                        }

                        "quick" -> if (quickTracks.isNotEmpty()) {
                            item {
                                SpotSectionBar(
                                    "빠르게 선택",
                                    action = if (onPlayRandom != null) "랜덤 재생" else "전체 보기",
                                    onAction = if (onPlayRandom != null) onPlayRandom else { { onOpenFull("quick") } }
                                )
                            }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(quickTracks.distinctBy { it.id }, key = { "quick-" + it.id }) { track ->
                                        TrackSquareCard(
                                            track = track,
                                            size = cardSize,
                                            current = track.id == currentId,
                                            onClick = {
                                                onPlay(
                                                    quickTracks,
                                                    quickTracks.indexOf(track).coerceAtLeast(0),
                                                    "빠르게 선택"
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        } else if (quickSection?.loading == true) {
                            item { SpotSectionBar("빠르게 선택") }
                            item { SpotLoadingShelf(cardSize, pad) }
                        }

                        "fresh" -> if (freshTracks.isNotEmpty()) {
                            item {
                                SpotSectionBar(
                                    com.velomusic.app.data.FreshPicks.TITLE,
                                    action = "전체 보기",
                                    onAction = { onOpenFull("fresh") }
                                )
                            }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(freshTracks.distinctBy { it.id }, key = { "fresh-" + it.id }) { track ->
                                        TrackSquareCard(
                                            track = track,
                                            size = cardSize,
                                            current = track.id == currentId,
                                            onClick = {
                                                onPlay(
                                                    freshTracks,
                                                    freshTracks.indexOf(track).coerceAtLeast(0),
                                                    com.velomusic.app.data.FreshPicks.TITLE
                                                )
                                            },
                                            onLongClick = { blockTarget = track }
                                        )
                                    }
                                }
                            }
                        }

                        "curated" -> if (curatedCards.isNotEmpty()) {
                            item {
                                SpotSectionBar(
                                    "큐레이션 플레이리스트",
                                    action = "전체 보기",
                                    onAction = { onOpenFull("curated") }
                                )
                            }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(curatedCards.take(8), key = { "cur-" + it.id }) { card ->
                                        CardSquareCard(
                                            title = card.title,
                                            subtitle = if (card.pageType.contains("ARTIST")) "아티스트" else card.subtitle,
                                            thumbnail = card.thumbnail,
                                            size = cardSize,
                                            onClick = { onOpenCard(card) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ---- every other catalogue row Lite returned, on the same carousel design ----
                if (filter == "전체") {
                    val used = setOf("빠르게 선택", "큐레이션 플레이리스트", "새로 들어보기")
                    sections.filter { it.title !in used }.forEach { section ->
                        magazineSection(
                            section = section,
                            player = player,
                            pad = pad,
                            cardSize = cardSize,
                            onOpenCard = onOpenCard,
                            onTrackMore = onTrackMore,
                            onPlay = onPlay,
                            onLongPress = { blockTarget = it }
                        )
                    }
                }

                if (homeState is UiState.Failed) {
                    item { ErrorBox((homeState as UiState.Failed).message, onRetry = { vm.loadHome(true) }) }
                }

                // foot: home layout editor
                item {
                    Box(Modifier.fillMaxWidth().padding(horizontal = pad.dp, vertical = 18.dp)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(SpotCorners.Card)
                                .background(Spot.card)
                                .clickable { editing = true }
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(VeloIcons.Menu, contentDescription = null, tint = Spot.muted, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(9.dp))
                            Text(
                                "홈 배치 수정",
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 14.sp,
                                color = Spot.text,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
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

    blockTarget?.let { target ->
        HomeBlockSheet(
            track = target,
            onSong = {
                blockStore(context).blockTrack(target)
                blockTarget = null
            },
            onArtist = {
                blockStore(context).blockArtist(target.artist)
                blockTarget = null
            },
            onDismiss = { blockTarget = null }
        )
    }
}

private fun blockStore(context: android.content.Context) =
    com.velomusic.app.data.BlockStore.get(context)

/** The rows the home last built, kept while a page is behind another tab. */
private class HomeDerived {
    var artists: List<ArtistRow> = emptyList()
    var similar: List<Track> = emptyList()
}

private data class QuickTile(
    val title: String,
    val subtitle: String,
    val thumbnail: String?,
    val icon: ImageVector?,
    val onClick: () -> Unit
)

/**
 * The quick-access tiles of the home: liked songs, recent plays, today's mix and the
 * listener's own playlists. Only tiles whose data really exists are returned.
 */
private fun quickTiles(
    library: LibraryState,
    dailyMix: com.velomusic.app.data.Playlist?,
    musicRecent: List<Track>,
    onOpenCard: (BrowseCard) -> Unit
): List<QuickTile> {
    val out = ArrayList<QuickTile>()
    if (library.favorites.isNotEmpty()) {
        out += QuickTile(
            title = "좋아요",
            subtitle = "${library.favorites.size}곡",
            thumbnail = library.favorites.firstOrNull()?.thumbnail,
            icon = VeloIcons.Heart,
            onClick = { onOpenCard(BrowseCard("liked:", "좋아요", "${library.favorites.size}곡", null, "LIKED")) }
        )
    }
    if (musicRecent.isNotEmpty()) {
        out += QuickTile(
            title = "최근 재생",
            subtitle = "${musicRecent.size}곡",
            thumbnail = musicRecent.firstOrNull()?.thumbnail,
            icon = VeloIcons.Clock,
            onClick = { onOpenCard(BrowseCard("recent:", "최근 재생", "", null, "HISTORY")) }
        )
    }
    if (dailyMix != null && dailyMix.tracks.isNotEmpty()) {
        out += QuickTile(
            title = dailyMix.name,
            subtitle = "${dailyMix.tracks.size}곡",
            thumbnail = dailyMix.cover ?: dailyMix.tracks.firstOrNull()?.thumbnail,
            icon = VeloIcons.Wave,
            onClick = {
                onOpenCard(BrowseCard("mix:" + dailyMix.id, dailyMix.name, "${dailyMix.tracks.size}곡", dailyMix.cover, "PLAYLIST"))
            }
        )
    }
    library.playlists
        .filter { it.tracks.isNotEmpty() && !com.velomusic.app.data.DailyMix.isMix(it.id) }
        .sortedByDescending { it.updatedAt }
        .take(2)
        .forEach { playlist ->
            out += QuickTile(
                title = playlist.name,
                subtitle = "${playlist.tracks.size}곡",
                thumbnail = playlist.cover ?: playlist.tracks.firstOrNull()?.thumbnail,
                icon = VeloIcons.Library,
                onClick = {
                    onOpenCard(BrowseCard("pl:" + playlist.id, playlist.name, "${playlist.tracks.size}곡", playlist.thumbnailOrNull(), "PLAYLIST"))
                }
            )
        }
    if (library.playlists.isNotEmpty()) {
        out += QuickTile(
            title = "플레이리스트",
            subtitle = "모두 보기",
            thumbnail = null,
            icon = VeloIcons.Library,
            onClick = { onOpenCard(BrowseCard("playlists:", "플레이리스트", "", null, "PLAYLISTS")) }
        )
    }
    return out.take(6)
}

private fun com.velomusic.app.data.Playlist.thumbnailOrNull(): String? = cover ?: tracks.firstOrNull()?.thumbnail

@Composable
private fun QuickAccessTile(tile: QuickTile, modifier: Modifier = Modifier) {
    Row(
        modifier
            .height(56.dp)
            .spotRise(key = "tile-" + tile.title)
            .clip(SpotCorners.Card)
            .background(Spot.sub)
            .clickable(onClick = tile.onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (tile.thumbnail != null) {
            ArtImage(tile.thumbnail, Modifier.size(56.dp), corner = 0.dp, iconSize = 20.dp)
        } else {
            Box(
                Modifier.size(56.dp).background(Spot.card),
                contentAlignment = Alignment.Center
            ) {
                Icon(tile.icon ?: VeloIcons.Music, null, tint = Spot.muted, modifier = Modifier.size(22.dp))
            }
        }
        Text(
            tile.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 13.5.sp,
            color = Spot.text,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
        )
    }
}

/** The bold section heading of the Spotify home: title on the left, quiet "더보기" key. */
@Composable
private fun SpotSectionBar(
    title: String,
    action: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .spotRise(key = "bar-" + title)
            .padding(start = ScreenPad, end = 10.dp)
            .padding(top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = Spot.text,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (action != null && onAction != null) {
            Text(
                action,
                style = MaterialTheme.typography.labelLarge,
                color = Spot.muted,
                modifier = Modifier
                    .clip(SpotCorners.Thumb)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun HeroSquareCard(
    slide: HeroSlide,
    size: Dp,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .width(size)
            .spotRise(key = "hero-" + slide.id)
            .pressScale(onClick = onClick)
    ) {
        ArtImage(slide.thumbnail, Modifier.size(size), corner = 4.dp, iconSize = 34.dp, tier = Thumbs.Tier.LARGE)
        Spacer(Modifier.height(8.dp))
        Text(
            slide.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 14.sp,
            color = Spot.text,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            listOfNotNull(slide.badge, slide.note).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = Spot.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TrackSquareCard(
    track: Track,
    size: Dp,
    current: Boolean,
    subtitle: String = track.artist,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Column(
        Modifier
            .width(size)
            .spotRise(key = "track-" + track.id)
            .pressScale(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box {
            ArtImage(track.thumbnail, Modifier.size(size), corner = 4.dp, iconSize = 28.dp, tier = Thumbs.Tier.LARGE)
            if (current) NowPlayingOverlay(true, corner = 4.dp, modifier = Modifier.size(size))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            track.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 14.sp,
            color = if (current) Spot.green else Spot.text,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = Spot.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CardSquareCard(
    title: String,
    subtitle: String,
    thumbnail: String?,
    size: Dp,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .width(size)
            .spotRise(key = "card-" + title)
            .pressScale(onClick = onClick)
    ) {
        ArtImage(thumbnail, Modifier.size(size), corner = 4.dp, iconSize = 28.dp, tier = Thumbs.Tier.LARGE)
        Spacer(Modifier.height(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 14.sp,
            color = Spot.text,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = Spot.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ChartSquareCard(
    rank: Int,
    track: Track,
    size: Dp,
    current: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    Column(
        Modifier
            .width(size)
            .spotRise(key = "chart-" + track.id)
            .pressScale(onClick = onClick)
    ) {
        Box {
            ArtImage(track.thumbnail, Modifier.size(size), corner = 4.dp, iconSize = 28.dp, tier = Thumbs.Tier.LARGE)
            if (current) NowPlayingOverlay(true, corner = 4.dp, modifier = Modifier.size(size))
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Spot.bg.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "$rank",
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 13.sp,
                    color = if (current) Spot.green else Spot.text,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 13.5.sp,
                    color = if (current) Spot.green else Spot.text,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    track.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 12.sp,
                    color = Spot.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onMore),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.More, "더보기", tint = Spot.muted, modifier = Modifier.size(15.dp))
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Artists
// ---------------------------------------------------------------------------

private data class ArtistRow(val name: String, val image: String?, val detail: String)

private fun hasHangul(text: String): Boolean = text.any { it in '가'..'힣' }

private fun artistRows(
    library: LibraryState,
    stats: ListeningStats,
    photos: Map<String, String> = emptyMap()
): List<ArtistRow> {
    fun portrait(name: String, cover: String?): String? {
        val key = com.velomusic.app.data.ArtistPhotos.key(name)
        val known = photos[key]
        return Thumbs.highRes(known?.takeIf { it.isNotBlank() } ?: cover, Thumbs.Tier.LIST)
    }
    val followed = library.followedArtists
    val fromStats = stats.topArtists.take(10)
    val merged = LinkedHashMap<String, ListenCount>()
    fromStats.forEach { row ->
        val canonical = com.velomusic.app.net.ITunes.koreanArtist(row.name)
        val fixed = row.copy(name = canonical)
        val key = canonical.trim().lowercase().replace(" ", "")
        val existing = merged[key]
        val other = merged.values.firstOrNull { it.trackId.isNotEmpty() && it.trackId == fixed.trackId }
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
                row.thumbnail ?: library.recent.firstOrNull { it.artist.equals(row.name, true) }?.thumbnail
            ),
            detail = if (row.count > 0) "재생 ${row.count}회" else "아티스트"
        )
    }
    val followedRows = followed.mapNotNull { name ->
        rows.firstOrNull { it.name.equals(name, true) }
            ?: ArtistRow(
                name = name,
                image = portrait(name, library.recent.firstOrNull { it.artist.equals(name, true) }?.thumbnail),
                detail = "팔로잉"
            )
    }
    return (followedRows + rows).distinctBy { it.name.lowercase() }.take(10)
}

@Composable
private fun ArtistRoundCard(row: ArtistRow, windowWidth: Float, onClick: () -> Unit) {
    val size = if (windowWidth >= 600f) 104.dp else 88.dp
    Column(
        Modifier.width(size + 8.dp).spotRise(key = "artist-" + row.name).pressScale(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ArtImage(row.image, Modifier.size(size), corner = size / 2, iconSize = 26.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            row.name,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 12.5.sp,
            color = Spot.text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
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
    fun artistKey(name: String): String = name.lowercase().replace(" ", "")
    val likedArtists = (library.favorites.map { it.artist } + library.recent.take(12).map { it.artist })
        .filter { it.isNotBlank() }
        .map { artistKey(it) }
        .toSet()
    if (likedArtists.isEmpty()) return emptyList()
    val pool = sections.flatMap { it.tracks } + chart + library.recent
    val affinity = HashMap<String, Int>()
    (library.favorites + library.recent).forEach { track ->
        val key = artistKey(track.artist)
        if (key.isNotBlank()) affinity[key] = (affinity[key] ?: 0) + 1
    }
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

// ---------------------------------------------------------------------------
// Catalogue rows
// ---------------------------------------------------------------------------

@Composable
private fun SpotLoadingShelf(size: Dp, pad: Float) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = pad.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false
    ) {
        items(3) {
            Column(Modifier.width(size)) {
                Box(
                    Modifier
                        .width(size)
                        .height(size)
                        .clip(SpotCorners.Thumb)
                        .background(Spot.card)
                )
                Spacer(Modifier.height(9.dp))
                Box(
                    Modifier.width(size * 0.66f).height(11.dp)
                        .clip(SpotCorners.Thumb).background(Spot.card)
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun LazyListScope.magazineSection(
    section: MusicSection,
    player: NowPlaying,
    pad: Float,
    cardSize: Dp,
    onOpenCard: (BrowseCard) -> Unit,
    onTrackMore: (Track) -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit,
    onLongPress: ((Track) -> Unit)? = null
) {
    if (section.loading && section.cards.isEmpty() && section.tracks.isEmpty()) {
        item { SpotSectionBar(section.title) }
        item { SpotLoadingShelf(cardSize, pad) }
        return
    }
    if (section.cards.isNotEmpty()) {
        item { SpotSectionBar(section.title) }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = pad.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(section.cards.distinctBy { it.id }, key = { "s-" + it.id }) { card ->
                    CardSquareCard(
                        title = card.title,
                        subtitle = if (card.pageType.contains("ARTIST")) "아티스트" else card.subtitle,
                        thumbnail = card.thumbnail,
                        size = cardSize,
                        onClick = { onOpenCard(card) }
                    )
                }
            }
        }
    }
    if (section.tracks.isNotEmpty()) {
        val queue = section.tracks.distinctBy { it.id }
        val label = if (section.cards.isNotEmpty()) section.title + " 곡" else section.title
        item { SpotSectionBar(label) }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = pad.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(queue, key = { "t-" + it.id }) { track ->
                    TrackSquareCard(
                        track = track,
                        size = cardSize,
                        current = track.id == player.current?.id,
                        onClick = { onPlay(queue, queue.indexOf(track).coerceAtLeast(0), label) },
                        onLongClick = onLongPress?.let { block -> { block(track) } }
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Sheets
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeBlockSheet(
    track: Track,
    onSong: () -> Unit,
    onArtist: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        shape = SpotCorners.Sheet,
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Spot.card,
        contentColor = Spot.text,
        dragHandle = { SheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 26.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtImage(track.thumbnail, Modifier.size(52.dp), corner = 4.dp, iconSize = 18.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Spot.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        track.artist,
                        style = MaterialTheme.typography.labelMedium,
                        color = Spot.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("홈 추천에서 빼기", style = MaterialTheme.typography.labelMedium, color = Spot.muted)
            Spacer(Modifier.height(6.dp))
            BlockSheetRow("이 노래 추천 안 함", "홈·대기열·오늘의 믹스에서 다시 나오지 않습니다", onSong)
            BlockSheetRow("이 아티스트 추천 안 함", "${track.artist}의 곡을 모두 추천에서 뺍니다", onArtist)
        }
    }
}

@Composable
private fun BlockSheetRow(title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(SpotCorners.Card)
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(VeloIcons.Filter, null, tint = Spot.text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Spot.text, maxLines = 1)
            Text(detail, style = MaterialTheme.typography.labelSmall, color = Spot.muted, maxLines = 2)
        }
        Icon(VeloIcons.ChevronRight, null, tint = Spot.muted, modifier = Modifier.size(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeLayoutSheet(
    raw: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val shownIds = remember(raw) { orderedSections(raw).map { it.id } }
    var order by remember {
        mutableStateOf(shownIds + HOME_SECTION_SPECS.map { it.id }.filter { it !in shownIds })
    }
    var hidden by remember {
        mutableStateOf(HOME_SECTION_SPECS.map { it.id }.filter { it !in shownIds }.toSet())
    }
    ModalBottomSheet(
        shape = SpotCorners.Sheet,
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Spot.card,
        contentColor = Spot.text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
        ) {
            Text("홈 편집", style = MaterialTheme.typography.titleLarge, color = Spot.text, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            order.forEachIndexed { index, id ->
                val spec = HOME_SECTION_SPECS.firstOrNull { it.id == id } ?: return@forEachIndexed
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .zIndex(if (false) 1f else 0f)
                        .clip(SpotCorners.Card)
                        .background(Spot.sub)
                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        spec.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (id in hidden) Spot.muted else Spot.text,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (id in hidden) "숨김" else "보임",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (id in hidden) Spot.muted else Spot.green,
                        modifier = Modifier
                            .clip(SpotCorners.Thumb)
                            .clickable {
                                hidden = if (id in hidden) hidden - id else hidden + id
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "저장",
                    style = MaterialTheme.typography.labelLarge,
                    color = Spot.onGreen,
                    modifier = Modifier
                        .weight(1f)
                        .clip(SpotCorners.Thumb)
                        .background(Spot.green)
                        .clickable { onSave(order.filter { it !in hidden }.joinToString(",")) }
                        .padding(vertical = 13.dp),
                    textAlign = TextAlign.Center
                )
                Text(
                    "기본값",
                    style = MaterialTheme.typography.labelLarge,
                    color = Spot.text,
                    modifier = Modifier
                        .weight(1f)
                        .clip(SpotCorners.Thumb)
                        .background(Spot.sub)
                        .clickable { onSave("") }
                        .padding(vertical = 13.dp),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun ChartUnavailable(onRetry: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(SpotCorners.Card)
            .background(Spot.card)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("차트를 불러오지 못했어요", style = MaterialTheme.typography.titleMedium, color = Spot.text, maxLines = 1)
            Text("네트워크를 확인하고 다시 시도해 주세요", style = MaterialTheme.typography.labelSmall, color = Spot.muted, maxLines = 1)
        }
        Row(
            Modifier
                .clip(SpotCorners.Thumb)
                .background(Spot.green)
                .clickable(onClick = onRetry)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(VeloIcons.Refresh, null, tint = Spot.onGreen, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text("다시 시도", style = MaterialTheme.typography.labelMedium, color = Spot.onGreen)
        }
    }
}
