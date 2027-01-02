package com.velomusic.app.ui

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.velomusic.app.YearChartState
import com.velomusic.app.data.TimeMachine
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatDuration

/**
 * The 나 탭's time machine (v2.3.0).
 *
 * Two ways back into what was already heard. The first is this device's own history: songs
 * that were played more than once and have not been heard for a fortnight, most played
 * first, played at once or kept as a playlist. The second is a finished year's chart, read
 * from the public Korean chart's own era archive, which can be heard or kept as
 * "2015년 차트". Nothing is filled in when there is nothing: an empty history says so.
 */
@Composable
fun TimeMachineScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenPlaylist: (String) -> Unit
) {
    val memories by vm.timeMachine.collectAsStateWithLifecycle()
    val chart by vm.yearChart.collectAsStateWithLifecycle()
    val player = rememberNowPlaying()
    val library by vm.library.state.collectAsStateWithLifecycle()
    val years = remember { TimeMachine.years() }
    val decades = remember(years) { TimeMachine.decades(years) }
    var selectedYear by remember { mutableStateOf(years.firstOrNull()) }
    var decade by remember { mutableStateOf(decades.firstOrNull()) }
    // v2.15.35: Time Machine stands at most five rows tall; 더보기 opens the rest.
    var showAllMemories by remember { mutableStateOf(false) }
    val distinctMemories = memories.distinctBy { it.track.id }
    val shownMemories = distinctMemories.take(TimeMachine.visibleCount(distinctMemories.size, showAllMemories))

    LaunchedEffect(Unit) { vm.refreshTimeMachine() }
    LaunchedEffect(library.playEvents) { vm.refreshTimeMachine() }
    LaunchedEffect(selectedYear) { selectedYear?.let { vm.loadYearChart(it) } }

    val currentId = player.current?.id
    val playing = player.playing

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MagazineListInset)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 16.dp, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Velo.Surface)
                        .border(0.8.dp, Velo.Line, CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.Back, "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    "타임머신",
                    style = MaterialTheme.typography.headlineLarge,
                    color = Velo.Text,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Text(
                "그때 즐겨 듣던 곡과 그 해의 차트로 돌아갑니다. 여기서 고른 것은 재생만 되고,\n" +
                    "보관함에 저장하지 않는 한 기록은 그대로입니다.",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                modifier = Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)
            )
        }

        // ---- ① 그때 많이 듣던 노래 -------------------------------------
        item {
            SectionBar(
                "그때 많이 듣던 노래",
                subtitle = if (memories.isEmpty()) {
                    "아직 없음"
                } else {
                    "${memories.size}곡 · ${TimeMachine.QUIET_DAYS}일 넘게 듣지 않은 곡"
                }
            )
        }

        if (memories.isEmpty()) {
            item {
                EmptyBox(
                    icon = VeloIcons.Clock,
                    title = "아직 되돌아볼 기록이 없어요",
                    body = "두 번 이상 들은 곡이 ${TimeMachine.QUIET_DAYS}일 넘게 재생되지 않으면 여기에 모입니다."
                )
            }
        } else {
            item {
                Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                    TimeMachineHeadCard(
                        title = "그때 많이 듣던 노래",
                        subtitle = "${memories.size}곡 · " +
                            formatDuration(memories.sumOf { it.track.durationSec }),
                        cover = memories.firstOrNull()?.track?.thumbnail,
                        coverTrack = memories.firstOrNull()?.track,
                        onPlay = { onPlay(memories.map { it.track }, 0, "그때 많이 듣던 노래") },
                        onShuffle = {
                            val shuffled = memories.map { it.track }.shuffled()
                            onPlay(shuffled, 0, "그때 많이 듣던 노래")
                        },
                        saved = library.playlists.any {
                            it.name.trim() == TimeMachine.saveName()
                        },
                        onSave = {
                            vm.saveTimeMachine()?.let { playlist -> onOpenPlaylist(playlist.id) }
                        }
                    )
                }
            }
            itemsIndexed(shownMemories, key = { _, memory -> "tm-" + memory.track.id }) { index, memory ->
                Box(Modifier.padding(horizontal = ScreenPad, vertical = 4.dp)) {
                    CardSongRow(
                        track = memory.track,
                        subtitle = "${memory.plays}회 · 마지막 ${TimeMachine.dateLabel(memory.lastAt)}",
                        current = memory.track.id == currentId,
                        playing = playing,
                        showDivider = index != shownMemories.lastIndex,
                        onClick = {
                            onPlay(memories.map { it.track }, index, "그때 많이 듣던 노래")
                        },
                        onPlay = {
                            onPlay(memories.map { it.track }, index, "그때 많이 듣던 노래")
                        },
                        onMore = { onTrackMore(memory.track) }
                    )
                }
            }
            if (TimeMachine.hasMore(distinctMemories.size)) {
                item(key = "tm-more") {
                    val rest = distinctMemories.size - TimeMachine.PREVIEW_COUNT
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScreenPad, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(Velo.Surface)
                                .border(0.8.dp, Velo.Line, CircleShape)
                                .clickable { showAllMemories = !showAllMemories }
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (showAllMemories) "접기" else "더보기 · ${rest}곡",
                                style = MaterialTheme.typography.labelLarge,
                                color = Velo.Text
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                if (showAllMemories) VeloIcons.ChevronUp else VeloIcons.ChevronDown,
                                null,
                                tint = Velo.Muted,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }

        // ---- ② 과거 연도별 차트 -----------------------------------------
        item {
            SectionBar(
                "과거 연도별 차트",
                subtitle = "그 해에 가장 많이 들린 노래"
            )
        }

        // Two rows of choices: the decade first, then its own years. The archive reaches
        // the 1990s now (v2.12.0), and thirty-six years in one strip was a scroll no one
        // could read; a decade is the way a person thinks about them.
        item {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = ScreenPad),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(decades, key = { "dec-$it" }) { dec ->
                    val active = dec == decade
                    Box(
                        Modifier
                            .height(38.dp)
                            .clip(CircleShape)
                            .background(if (active) Velo.Surface else Color.Transparent)
                            .border(0.8.dp, if (active) Velo.Line else Color.Transparent, CircleShape)
                            .clickable {
                                decade = dec
                                TimeMachine.yearsIn(years, dec).firstOrNull()?.let { selectedYear = it }
                            }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            TimeMachine.decadeLabel(dec),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) Velo.Text else Velo.Muted2,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        item {
            val rowYears = TimeMachine.yearsIn(years, decade ?: years.firstOrNull()?.div(10)?.times(10) ?: 0)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = ScreenPad),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(rowYears, key = { "year-$it" }) { year ->
                    val active = year == selectedYear
                    Box(
                        Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(if (active) Velo.Text else Velo.Surface)
                            .border(0.8.dp, if (active) Velo.Text else Velo.Line, CircleShape)
                            .clickable { selectedYear = year }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "$year",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) Velo.Bg else Velo.Muted,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        val year = selectedYear
        when (val state = chart) {
            is YearChartState.Loading -> item {
                Text(
                    "${state.year}년 차트를 불러오는 중…",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.padding(horizontal = ScreenPad, vertical = 14.dp)
                )
            }
            is YearChartState.Failed -> item {
                Box(Modifier.padding(horizontal = ScreenPad, vertical = 8.dp)) {
                    Column3(
                        title = state.message,
                        body = "네트워크를 확인하고 다시 시도해 주세요.",
                        action = "다시 시도",
                        onAction = { vm.loadYearChart(state.year, force = true) }
                    )
                }
            }
            is YearChartState.Ready -> {
                if (state.year == year) {
                    item {
                        Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                            TimeMachineHeadCard(
                                title = TimeMachine.chartName(state.year),
                                subtitle = (if (state.fromDevice) "기기에 기록된 ${state.year}년 청취 · " else "") +
                                    "${state.tracks.size}곡 · " +
                                    formatDuration(state.tracks.sumOf { it.durationSec }),
                                cover = state.tracks.firstOrNull()?.thumbnail,
                                coverTrack = state.tracks.firstOrNull(),
                                onPlay = { onPlay(state.tracks, 0, TimeMachine.chartName(state.year)) },
                                onShuffle = {
                                    onPlay(state.tracks.shuffled(), 0, TimeMachine.chartName(state.year))
                                },
                                saved = library.playlists.any {
                                    it.name.trim() == TimeMachine.chartName(state.year) ||
                                        it.sourceId == com.velomusic.app.data.PlaylistStamp.yearSource(state.year)
                                },
                                onSave = {
                                    vm.saveYearChart()?.let { playlist -> onOpenPlaylist(playlist.id) }
                                }
                            )
                        }
                        // The kept year's own save time, small under the card: a chart can
                        // be saved again, and the note says which save this is (v2.12.0).
                        val kept = library.playlists.firstOrNull {
                            it.name.trim() == TimeMachine.chartName(state.year) ||
                                it.sourceId == com.velomusic.app.data.PlaylistStamp.yearSource(state.year)
                        }
                        if (kept != null) {
                            Text(
                                "저장한 차트 · " + com.velomusic.app.data.PlaylistStamp.chartNote(kept, library.playEvents),
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted2,
                                modifier = Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)
                            )
                        }
                    }
                    val preview = state.tracks.take(12)
                    itemsIndexed(preview.distinctBy { it.id }, key = { _, t -> "yc-" + t.id }) { index, track ->
                        Box(Modifier.padding(horizontal = ScreenPad, vertical = 4.dp)) {
                            CardSongRow(
                                track = track,
                                subtitle = (index + 1).toString().padStart(2, '0') + " · " + track.artist,
                                current = track.id == currentId,
                                playing = playing,
                                showDivider = index != preview.lastIndex,
                                onClick = { onPlay(state.tracks, index, TimeMachine.chartName(state.year)) },
                                onPlay = { onPlay(state.tracks, index, TimeMachine.chartName(state.year)) },
                                onMore = { onTrackMore(track) }
                            )
                        }
                    }
                    if (state.tracks.size > preview.size) {
                        item {
                            Text(
                                "상위 ${preview.size}곡을 보여줍니다 · 저장하면 ${state.tracks.size}곡이 모두 들어갑니다",
                                style = MaterialTheme.typography.labelMedium,
                                color = Velo.Muted2,
                                modifier = Modifier.padding(horizontal = ScreenPad, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
            YearChartState.Idle -> Unit
        }

        item { Spacer(Modifier.height(18.dp)) }
    }
}

/**
 * The wide card a shelf opens with: a cover, the name and the three keys. The cover is the
 * first song's, drawn from the rows themselves, as every playlist card does.
 */
@Composable
private fun TimeMachineHeadCard(
    title: String,
    subtitle: String,
    cover: String?,
    coverTrack: Track?,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    saved: Boolean,
    onSave: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .magazineCard(radius = 24.dp)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(76.dp)) {
            ArtImage(cover, Modifier.fillMaxSize(), corner = 18.dp, iconSize = 26.dp)
        }
        Spacer(Modifier.width(14.dp))
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = Velo.Text,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted,
                maxLines = 2
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(Velo.Text)
                        .clickable(onClick = onPlay)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(VeloIcons.Play, null, tint = Velo.Bg, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("전체 재생", style = MaterialTheme.typography.labelLarge, color = Velo.Bg)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Velo.Surface2)
                        .clickable(onClick = onShuffle),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.Shuffle, "셔플", tint = Velo.Text, modifier = Modifier.size(15.dp))
                }
                Spacer(Modifier.width(8.dp))
                // 보관함에 저장: an icon, not a word. The word was cut to "보관함에 저" in a
                // card that must hold a cover, a title and three keys (v2.9.0). The key
                // says whether the chart is already kept, so pressing it twice cannot
                // silently make a second copy that looks like the first.
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (saved) Velo.Teal.copy(alpha = 0.16f) else Velo.Surface2
                        )
                        .clickable(onClick = onSave),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (saved) VeloIcons.Check else VeloIcons.Plus,
                        contentDescription = if (saved) "보관함에 저장됨" else "보관함에 저장",
                        tint = if (saved) Velo.Teal else Velo.Text,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/** A small inline message with one key, for a chart that could not be read. */
@Composable
private fun Column3(
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .magazineCard(radius = 18.dp)
            .padding(16.dp)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = Velo.Text,
            fontSize = 14.sp
        )
        Text(body, style = MaterialTheme.typography.labelMedium, color = Velo.Muted2)
        Spacer(Modifier.height(10.dp))
        Text(
            action,
            style = MaterialTheme.typography.labelLarge,
            color = Velo.Bg,
            modifier = Modifier
                .clip(CircleShape)
                .background(Velo.Text)
                .clickable(onClick = onAction)
                .padding(horizontal = 16.dp, vertical = 9.dp)
        )
    }
}
