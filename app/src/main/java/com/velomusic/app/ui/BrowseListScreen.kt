package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.Track
import com.velomusic.app.ui.theme.Velo

/**
 * The whole list behind a home row's "전체 보기": every quick pick, or every curated
 * playlist, instead of the first card that row happened to open before.
 */
@Composable
fun BrowseListScreen(
    vm: MainViewModel,
    which: String,
    onBack: () -> Unit,
    onOpenCard: (BrowseCard) -> Unit,
    /** A quick pick is a song: one tap plays it and starts its recommendations. */
    onPlayTrack: (Track) -> Unit = {},
    /** 새로 들어보기 is a shelf: a tap plays that song and the rest of the row after it. */
    onPlayList: (List<Track>, Int) -> Unit = { _, _ -> }
) {
    val home by vm.home.collectAsStateWithLifecycle()
    val library by vm.library.state.collectAsStateWithLifecycle()
    val sections = (home as? UiState.Ready)?.data.orEmpty()
    val all = sections.flatMap { it.cards }.distinctBy { it.id }
    val quickTracks = sections.firstOrNull { it.title == "빠르게 선택" }?.tracks.orEmpty()
        .distinctBy { it.id }
    // 새로 들어보기 has its own page now: every never-heard song the home holds, not only
    // the row's first tiles (v2.11.0).
    val freshTracks = sections.firstOrNull { it.title == com.velomusic.app.data.FreshPicks.TITLE }
        ?.tracks.orEmpty().distinctBy { it.id }
    val trackList = if (which == "fresh") freshTracks else quickTracks
    val cards = remember(sections, which) {
        if (which == "quick") {
            sections.firstOrNull { it.title == "빠르게 선택" }?.cards?.distinctBy { it.id }.orEmpty()
                .ifEmpty { all }
        } else {
            val quick = sections.firstOrNull { it.title == "빠르게 선택" }?.cards?.map { it.id }?.toSet().orEmpty()
            sections.firstOrNull { it.title == "큐레이션 플레이리스트" }?.cards?.distinctBy { it.id }.orEmpty()
                .ifEmpty { all.filterNot { it.id in quick } }
        }
    }
    val title = when (which) {
        "quick" -> "빠르게 선택"
        "fresh" -> com.velomusic.app.data.FreshPicks.TITLE
        else -> "큐레이션 플레이리스트"
    }
    // The curated page is a place to browse, not only a longer shelf: a mood or a keyword
    // asks the catalogue for playlists of its own (v2.5.0).
    var category by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<List<com.velomusic.app.data.PlaylistCard>>(emptyList()) }
    var finding by remember { mutableStateOf(false) }
    LaunchedEffect(category) {
        val word = category ?: return@LaunchedEffect
        finding = true
        found = runCatching {
            com.velomusic.app.net.YouTubeSource.search(word, com.velomusic.app.net.YouTubeSource.Filter.PLAYLISTS)
                .playlists
        }.getOrDefault(emptyList())
        finding = false
    }
    val count = if (trackList.isNotEmpty()) trackList.size else cards.size

    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()

    Column(Modifier.fillMaxSize().background(Velo.Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = ScreenPad, top = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconAction(VeloIcons.Back, "뒤로", onBack, size = 22.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = Velo.Text, fontWeight = FontWeight.Bold)
                Text(
                    "${count}개",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2
                )
            }
        }
        if (which != "quick" && which != "fresh") {
            // 분위기 and 키워드: one row of words, and the playlists they answer with.
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(androidx.compose.foundation.rememberScrollState())
                    .padding(horizontal = ScreenPad, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CuratedCategories.forEach { word ->
                    val on = category == word
                    Text(
                        word,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (on) Velo.Bg else Velo.Muted,
                        modifier = Modifier
                            .clip(SpotCorners.Thumb)
                            .background(if (on) Velo.Text else Velo.Surface)
                            .border(0.8.dp, if (on) Velo.Text else Velo.Line, SpotCorners.Thumb)
                            .clickable { category = if (on) null else word }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
            if (finding) {
                LoadingBox()
            } else if (!category.isNullOrBlank()) {
                if (found.isEmpty()) {
                    Text(
                        "이 단어로는 플레이리스트를 찾지 못했어요",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2,
                        modifier = Modifier.padding(horizontal = ScreenPad, vertical = 8.dp)
                    )
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(found.take(12), key = { "cat-" + it.url }) { card ->
                            Column(
                                Modifier
                                    .width(132.dp)
                                    .pressScale(onClick = {
                                        onOpenCard(
                                            BrowseCard(
                                                id = card.url,
                                                title = card.title,
                                                subtitle = card.uploader ?: "YouTube 재생목록",
                                                thumbnail = card.thumbnail,
                                                pageType = "YT_PLAYLIST"
                                            )
                                        )
                                    })
                            ) {
                                ArtImage(card.thumbnail, Modifier.size(132.dp), corner = 14.dp, tier = Thumbs.Tier.LARGE)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    card.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Velo.Text,
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
        if (cards.isEmpty() && trackList.isEmpty()) {
            EmptyBox(VeloIcons.Queue, "목록이 비어 있어요", "홈을 새로고침해 보세요")
            return@Column
        }
        if (trackList.isNotEmpty() && (which == "quick" || which == "fresh")) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(1),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = ScreenPad, end = ScreenPad, top = 8.dp, bottom = NavStackInset),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(trackList, key = { "qt-" + it.id }) { track ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .magazineCard(radius = 16.dp)
                            .clickable {
                                if (which == "fresh") {
                                    onPlayList(trackList, trackList.indexOf(track).coerceAtLeast(0))
                                } else {
                                    onPlayTrack(track)
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtImage(track.thumbnail, Modifier.size(50.dp), corner = 11.dp, iconSize = 18.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = Velo.Text,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Text(
                                track.artist,
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted2,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        Icon(VeloIcons.Play, null, tint = Velo.Text.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                    }
                }
            }
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = ScreenPad, end = ScreenPad, top = 8.dp, bottom = NavStackInset),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(cards.distinctBy { it.id }, key = { it.id }) { card ->
                if (which == "quick") {
                    QuickPickTile(card, Modifier.fillMaxWidth()) { onOpenCard(card) }
                } else {
                    Box(Modifier.fillMaxWidth()) {
                        MagazineAlbumCardPublic(card) { onOpenCard(card) }
                    }
                }
            }
        }
    }
}

/** The album card of the home rows, at the width the grid gives it. */
@Composable
private fun MagazineAlbumCardPublic(card: BrowseCard, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().pressScale(onClick = onClick)) {
        Box {
            ArtImage(card.thumbnail, Modifier.fillMaxWidth().height(150.dp), corner = 16.dp, tier = Thumbs.Tier.LARGE)
        }
        Spacer(Modifier.height(7.dp))
        Text(
            card.title,
            style = MaterialTheme.typography.titleMedium,
            color = Velo.Text,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
        Text(
            card.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}


/** The words the curated page browses by: a mood first, then the keyword shelf. */
private val CuratedCategories = listOf(
    "새벽 감성", "카페", "드라이브", "운동", "공부", "잔잔한 팝", "K-POP 인기", "힙합", "R&B", "인디"
)
