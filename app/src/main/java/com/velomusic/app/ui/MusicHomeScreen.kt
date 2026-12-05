package com.velomusic.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.ListenCount
import com.velomusic.app.data.Listening
import com.velomusic.app.data.MusicSection
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.PlayerState
import com.velomusic.app.ui.theme.Velo
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.platform.LocalContext
import com.velomusic.app.data.TrackKind
import kotlin.math.abs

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
    onPlayList: (List<Track>, Int, String) -> Unit = onPlay
) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val homeState by vm.home.collectAsStateWithLifecycle()
    val library by vm.library.state.collectAsStateWithLifecycle()
    val top100State by vm.top100.collectAsStateWithLifecycle()
    val player by PlaybackManager.state.collectAsStateWithLifecycle()

    var sectionsRaw by remember { mutableStateOf(settings.homeSections) }
    var editing by remember { mutableStateOf(false) }

    val sections = (homeState as? UiState.Ready)?.data.orEmpty()
    val hot = sections.firstOrNull { it.title == "빠르게 선택" } ?: sections.firstOrNull { it.tracks.isNotEmpty() }
    val allCards = sections.flatMap { it.cards }.distinctBy { it.id }
    val quickSection = sections.firstOrNull { it.title == "빠르게 선택" }
    val quickCards = quickSection?.cards?.distinctBy { it.id }.orEmpty().ifEmpty { allCards }
    val curatedSection = sections.firstOrNull { it.title == "큐레이션 플레이리스트" }
    val curatedCards = curatedSection?.cards?.distinctBy { it.id }.orEmpty().ifEmpty {
        allCards.filter { it !in quickCards }
    }
    val stats = remember(library.playEvents) { Listening.aggregate(library.playEvents) }
    val chartTracks = (top100State as? UiState.Ready)?.data.orEmpty()
    val artists = remember(stats, library) { artistRows(library, stats) }
    val similar = remember(library, sections, chartTracks) { similarTracks(library, sections, chartTracks) }
    val mostPlayed = stats.topTracks
        .mapNotNull { count ->
            library.recent.firstOrNull { it.title == count.name }
                ?: library.favorites.firstOrNull { it.title == count.name }
        }
        .distinctBy { it.id }
        .take(8)
    val chart = (top100State as? UiState.Ready)?.data.orEmpty()
    val currentId = player.current?.id
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    TrackTopBlur(listState)

    LaunchedEffect(Unit) { vm.loadTop100() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth.value
        val pad = MagazineSpec.pad(width)
        val curatedWidth = MagazineSpec.curatedCardWidth(width)
        val curatedHeight = MagazineSpec.curatedCardHeight(width)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = MagazineListInset)
        ) {
            item {
                MagazineTitle(title = "Home") {
                    HeaderCircleButton(VeloIcons.Search, "검색", onSearch)
                    Spacer(Modifier.width(9.dp))
                    HeaderCircleButton(
                        VeloIcons.Settings,
                        "홈 편집",
                        { editing = true },
                        iconSize = 18.dp
                    )
                }
            }

            if (homeState is UiState.Loading) item { LoadingBox() }

            val order = orderedSections(sectionsRaw)
            order.forEach { spec ->
                when (spec.id) {
                    "hero" -> if (curatedCards.isNotEmpty() || quickCards.isNotEmpty()) {
                        item {
                            HeroCarousel(
                                cards = curatedCards.take(5).ifEmpty { quickCards.take(5) },
                                width = width,
                                pad = pad,
                                onOpen = onOpenCard
                            )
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
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = pad.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(similar, key = { "sim-" + it.id }) { track ->
                                    RecommendCard(
                                        track = track,
                                        width = if (width >= 600f) 168.dp else 148.dp,
                                        current = track.id == currentId,
                                        playing = player.playing,
                                        onClick = { onPlay(similar, similar.indexOf(track).coerceAtLeast(0), "비슷한 추천") }
                                    )
                                }
                            }
                        }
                    }

                    "recent" -> {
                        val musicRecent = library.recent.filter { it.kind == TrackKind.MUSIC }
                        if (musicRecent.isNotEmpty()) {
                            item { SectionBar("최근 재생") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(musicRecent.take(14), key = { it.id }) { track ->
                                        RecentCover(
                                            track = track,
                                            width = if (width >= 600f) 176.dp else 152.dp,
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
                        item { SectionBar("자주 듣는 곡", subtitle = "이 기기에서 실제로 들은 기록") }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = pad.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(mostPlayed, key = { "mp-" + it.id }) { track ->
                                    val count = stats.topTracks.firstOrNull { it.name == track.title }
                                    val coverHaze = remember(track.id) { HazeState() }
                                    Column(
                                        Modifier
                                            .width(if (width >= 600f) 156.dp else 136.dp)
                                            .pressScale(onClick = {
                                                onPlay(mostPlayed, mostPlayed.indexOf(track).coerceAtLeast(0), "자주 듣는 곡")
                                            })
                                    ) {
                                        Box {
                                            Box(Modifier.coverHazeSource(coverHaze)) {
                                                ArtImage(track.thumbnail, Modifier.size(if (width >= 600f) 156.dp else 136.dp), corner = 18.dp)
                                            }
                                            Box(Modifier.align(Alignment.BottomEnd).padding(7.dp)) {
                                                CoverPlayButton(
                                                    coverHaze,
                                                    onClick = {
                                                        onPlay(mostPlayed, mostPlayed.indexOf(track).coerceAtLeast(0), "자주 듣는 곡")
                                                    },
                                                    size = 32.dp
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

                    "chart" -> if (chart.isNotEmpty()) {
                        item {
                            SectionBar(
                                "TOP 100 차트",
                                subtitle = "1위부터 100위까지",
                                action = "전체 보기",
                                onAction = onOpenTop100
                            )
                        }
                        item {
                            ChartTwoRows(
                                chart = chart.take(30),
                                currentId = currentId,
                                playing = player.playing,
                                pad = pad,
                                onPlay = { index -> onPlayList(chart, index, "TOP 100 차트") },
                                onMore = onTrackMore
                            )
                        }
                    }

                    "quick" -> if (quickCards.isNotEmpty()) {
                        item {
                            SectionBar(
                                "빠르게 선택",
                                action = "전체 보기",
                                onAction = { onOpenFull("quick") }
                            )
                        }
                        items(quickCards.take(6).chunked(2)) { row ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = pad.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                row.forEach { card ->
                                    QuickPickTile(card, Modifier.weight(1f)) { onOpenCard(card) }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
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
                    onPlay = onPlay
                )
            }

            if (homeState is UiState.Failed) {
                item { ErrorBox((homeState as UiState.Failed).message, onRetry = { vm.loadHome(true) }) }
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
}

// ---------------------------------------------------------------------------
// Hero
// ---------------------------------------------------------------------------

@Composable
private fun HeroCarousel(
    cards: List<BrowseCard>,
    width: Float,
    pad: Float,
    onOpen: (BrowseCard) -> Unit
) {
    if (cards.isEmpty()) return
    val pager = rememberPagerState(pageCount = { cards.size })
    val cardHeight = if (width >= 600f) 300.dp else 236.dp
    Column {
        HorizontalPager(
            state = pager,
            contentPadding = PaddingValues(horizontal = pad.dp),
            pageSpacing = 12.dp
        ) { index ->
            val card = cards[index]
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(cardHeight)
                    .clip(RoundedCornerShape(MagazineSpec.CARD_RADIUS_DP.dp))
                    .clickable { onOpen(card) }
            ) {
                ArtImage(card.thumbnail, Modifier.fillMaxSize(), corner = MagazineSpec.CARD_RADIUS_DP.dp, iconSize = 44.dp)
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.42f),
                                0.45f to Color.Black.copy(alpha = 0.06f),
                                1f to Color.Black.copy(alpha = 0.60f)
                            )
                        )
                )
                Column(Modifier.align(Alignment.TopStart).padding(18.dp)) {
                    Text(
                        "오늘의 나만의 믹스",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.18f))
                            .padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        card.title,
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 27.sp, lineHeight = 32.sp),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(18.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.92f))
                        .clickable { onOpen(card) }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("지금 듣기", style = MaterialTheme.typography.labelLarge, color = Color(0xFF101014))
                    Spacer(Modifier.width(6.dp))
                    Icon(VeloIcons.Play, null, tint = Color(0xFF101014), modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            cards.indices.forEach { index ->
                val active = index == pager.currentPage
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
}

// ---------------------------------------------------------------------------
// Artists
// ---------------------------------------------------------------------------

/** One artist of the round row: portrait, name and the reason it is here. */
private data class ArtistRow(val name: String, val image: String?, val detail: String)

private fun hasHangul(text: String): Boolean = text.any { it in '가'..'힣' }

private fun artistRows(library: LibraryState, stats: com.velomusic.app.data.ListeningStats): List<ArtistRow> {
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
            image = row.thumbnail
                ?: library.recent.firstOrNull { it.artist.equals(row.name, true) }?.thumbnail,
            detail = if (row.count > 0) "재생 ${row.count}회" else "아티스트"
        )
    }
    // Followed artists come first, even if their listening time is small.
    val followedRows = followed.mapNotNull { name ->
        rows.firstOrNull { it.name.equals(name, true) }
            ?: ArtistRow(
                name = name,
                image = library.recent.firstOrNull { it.artist.equals(name, true) }?.thumbnail,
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
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Songs that resemble the liked ones: the artists the listener already loves, drawn from
 * the catalogue rows the home already returned. No different genre is mixed in.
 */
private fun similarTracks(
    library: LibraryState,
    sections: List<MusicSection>,
    chart: List<Track> = emptyList()
): List<Track> {
    val likedArtists = (library.favorites.map { it.artist } + library.recent.take(12).map { it.artist })
        .filter { it.isNotBlank() }
        .map { it.lowercase().replace(" ", "") }
        .toSet()
    if (likedArtists.isEmpty()) return emptyList()
    val pool = sections.flatMap { it.tracks } + chart + library.recent
    val seen = HashSet<String>()
    return pool.filter { track ->
        val artist = track.artist.lowercase().replace(" ", "")
        val match = likedArtists.any { a -> artist.contains(a) || a.contains(artist) }
        match && track.id.isNotBlank() && seen.add(track.id)
    }.distinctBy { it.id }.take(12)
}

@Composable
private fun RecommendCard(
    track: Track,
    width: androidx.compose.ui.unit.Dp,
    current: Boolean,
    playing: Boolean,
    onClick: () -> Unit
) {
    val coverHaze = remember(track.id) { HazeState() }
    Column(Modifier.width(width)) {
        Box {
            Box(Modifier.coverHazeSource(coverHaze)) {
                ArtImage(track.thumbnail, Modifier.size(width), corner = 18.dp)
                if (current) NowPlayingOverlay(playing, corner = 18.dp, modifier = Modifier.size(width))
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                CoverPlayButton(coverHaze, onClick = onClick, size = 34.dp)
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
    onMore: (Track) -> Unit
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
                            .clickable { onPlay(entry.index) }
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
    var order by remember { mutableStateOf(orderedSections(raw).map { it.id }) }
    var hidden by remember {
        mutableStateOf(
            HOME_SECTION_SPECS.map { it.id }.filter { it !in orderedSections(raw).map { s -> s.id } }.toSet()
        )
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 26.dp)) {
            Text("홈 편집", style = MaterialTheme.typography.titleLarge, color = Velo.Text, fontWeight = FontWeight.Bold)
            Text(
                "순서를 바꾸고, 숨길 섹션을 고르세요",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
            Spacer(Modifier.height(12.dp))
            order.forEachIndexed { index, id ->
                val spec = HOME_SECTION_SPECS.firstOrNull { it.id == id } ?: return@forEachIndexed
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Velo.Surface2)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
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
                    Text(
                        "▲",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (index == 0) Velo.Muted2.copy(alpha = 0.4f) else Velo.Text,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = index > 0) {
                                order = order.toMutableList().also {
                                    val tmp = it[index]; it[index] = it[index - 1]; it[index - 1] = tmp
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                    Text(
                        "▼",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (index == order.lastIndex) Velo.Muted2.copy(alpha = 0.4f) else Velo.Text,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = index < order.lastIndex) {
                                order = order.toMutableList().also {
                                    val tmp = it[index]; it[index] = it[index + 1]; it[index + 1] = tmp
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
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
    val coverHaze = remember(track.id) { HazeState() }
    Column(
        Modifier
            .width(width)
            .pressScale(onClick = onClick)
    ) {
        Box {
            Box(Modifier.coverHazeSource(coverHaze)) {
                ArtImage(track.thumbnail, Modifier.size(width), corner = 18.dp)
                if (current) {
                    NowPlayingOverlay(playing, corner = 18.dp, modifier = Modifier.size(width))
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
            ) {
                CoverPlayButton(coverHaze, onClick = onClick, size = 36.dp)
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

/** A remaining music section: its browse cards, then its songs, both scrolling sideways. */
private fun LazyListScope.magazineSection(
    section: MusicSection,
    player: PlayerState,
    pad: Float,
    contentWidth: Float,
    onOpenCard: (BrowseCard) -> Unit,
    onTrackMore: (Track) -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit
) {
    val cardWidth = if (contentWidth >= 600f) 168.dp else 146.dp
    if (section.cards.isNotEmpty()) {
        item { SectionBar(section.title) }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = pad.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(section.cards.distinctBy { it.id }, key = { "s-" + it.id }) { card ->
                    MagazineAlbumCard(card, cardWidth) { onOpenCard(card) }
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
                            .width(cardWidth)
                            .pressScale(onClick = {
                                onPlay(queue, queue.indexOf(track).coerceAtLeast(0), label)
                            })
                    ) {
                        val coverHaze = remember(track.id) { HazeState() }
                        Box {
                            Box(Modifier.coverHazeSource(coverHaze)) {
                                ArtImage(track.thumbnail, Modifier.size(cardWidth), corner = 18.dp)
                                if (track.id == player.current?.id) {
                                    NowPlayingOverlay(
                                        player.playing,
                                        corner = 18.dp,
                                        modifier = Modifier.size(cardWidth)
                                    )
                                }
                            }
                            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                                CoverPlayButton(
                                    coverHaze,
                                    onClick = { onPlay(queue, queue.indexOf(track).coerceAtLeast(0), label) },
                                    size = 34.dp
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
private fun MagazineAlbumCard(card: BrowseCard, width: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Column(
        Modifier
            .width(width)
            .pressScale(onClick = onClick)
    ) {
        val coverHaze = remember(card.id) { HazeState() }
        Box {
            Box(Modifier.coverHazeSource(coverHaze)) {
                ArtImage(card.thumbnail, Modifier.size(width), corner = 18.dp)
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                CoverPlayButton(coverHaze, onClick = onClick, size = 34.dp)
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
