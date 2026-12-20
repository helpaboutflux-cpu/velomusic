package com.velomusic.app.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatDuration

/**
 * The whole real chart, on the page a playlist uses (v2.2.0).
 *
 * The chart answers with a hundred ranked songs from the Korean public chart feed. It used
 * to open as a plain list under a small header; the listener asked for the playlist design,
 * so the page now opens on the first song's cover, the chart's own name and count, and the
 * three keys every playlist carries: 전체 재생, 셔플, 보관함에 추가. The ranks stay on the
 * rows beneath, because the number is what a chart is.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Top100Screen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit,
    /** Opens the chart kept in the library, from the save key's own sheet (v2.12.0). */
    onOpenPlaylist: (String) -> Unit = {}
) {
    val state by vm.top100.collectAsStateWithLifecycle()
    val player = rememberNowPlaying()
    val chartSource by vm.chartSourceName.collectAsStateWithLifecycle()
    val library by vm.library.state.collectAsStateWithLifecycle()
    val songs = (state as? UiState.Ready)?.data.orEmpty()

    LaunchedEffect(Unit) { vm.loadTop100() }

    val first = songs.firstOrNull()
    val palette = rememberArtworkPalette(first?.thumbnail)
    val pageBg = if (Velo.isDark) Color(0xFF0A0A0D) else Color.White
    val ink = Velo.Text
    val bleed = statusBarBleed()
    val totalSec = songs.sumOf { it.durationSec }
    val playingHere = player.playing && player.current != null && songs.any { it.id == player.current?.id }
    val saved = library.playlists.firstOrNull { it.sourceId == TOP100_SOURCE }
    var notice by remember { mutableStateOf<String?>(null) }
    // Long-press selection on the chart (v2.12.0): a rank is a list of songs like any
    // other, and the listener asked to take several of them at once from here too.
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var saveSheet by remember { mutableStateOf(false) }
    val savedNote = saved?.let {
        com.velomusic.app.data.PlaylistStamp.chartNote(it, library.playEvents)
    }.orEmpty()

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val coverSize = (maxWidth.value * 0.48f).coerceIn(172f, 224f).dp
        val topH = maxHeight * 0.36f + bleed
        Box(
            Modifier
                .fillMaxWidth()
                .height(maxHeight + bleed)
                .offset(y = -bleed)
                .background(pageBg)
        )
        // The field under the first song: the cover blurred into the page's colour.
        if (first?.thumbnail != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(topH)
                    .offset(y = -bleed)
                    .clipToBounds()
            ) {
                ArtImage(
                    first.thumbnail,
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.3f
                            scaleY = 1.3f
                            alpha = if (Velo.isDark) 0.62f else 0.78f
                        }
                        .then(
                            if (Build.VERSION.SDK_INT >= 31) {
                                Modifier.blur(70.dp, edgeTreatment = androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)
                            } else Modifier
                        ),
                    corner = 0.dp,
                    iconSize = 40.dp
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to pageBg.copy(alpha = 0.08f),
                                0.42f to pageBg.copy(alpha = 0.30f),
                                0.72f to pageBg.copy(alpha = 0.86f),
                                1f to pageBg
                            )
                        )
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = NavStackInset)
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onBack),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Back, "뒤로", tint = ink, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        if (chartSource.isNotBlank()) {
                            // A tap walks the chart's service (멜론 → Apple Music → 빌보드,
                            // v2.15.5): the Billboard HOT 100 is one tap from here.
                            Text(
                                chartSource,
                                style = MaterialTheme.typography.labelMedium,
                                color = ink.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { vm.cycleChartSource() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .size(coverSize)
                            .shadow(
                                elevation = 16.dp,
                                shape = RoundedCornerShape(22.dp),
                                clip = false,
                                ambientColor = Color.Black.copy(alpha = 0.16f),
                                spotColor = Color.Black.copy(alpha = 0.22f)
                            )
                    ) {
                        ArtImage(first?.thumbnail, Modifier.fillMaxSize(), corner = 22.dp, iconSize = 40.dp)
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(
                        "TOP 100",
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 32.sp,
                            lineHeight = 38.sp,
                            letterSpacing = (-1.1).sp
                        ),
                        color = ink,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        listOfNotNull(
                            if (songs.isNotEmpty()) "${songs.size}곡" else "불러오는 중",
                            durationText(totalSec).takeIf { it.isNotBlank() }
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 14.sp,
                        color = ink.copy(alpha = 0.52f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(20.dp))

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(CircleShape)
                                .background(ink)
                                .clickable(enabled = songs.isNotEmpty()) {
                                    if (playingHere) PlaybackManager.toggle() else onPlay(songs, 0)
                                }
                                .padding(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (playingHere) VeloIcons.Pause else VeloIcons.Play,
                                contentDescription = if (playingHere) "일시정지" else "전체 재생",
                                tint = Velo.Bg,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                if (playingHere) "일시정지" else "전체 재생",
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 16.sp,
                                color = Velo.Bg,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(Velo.Surface)
                                .clickable(enabled = songs.isNotEmpty()) { onPlay(songs.shuffled(), 0) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Shuffle, "셔플", tint = ink, modifier = Modifier.size(21.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(if (saved != null) Velo.Teal.copy(alpha = 0.18f) else Velo.Surface)
                                .clickable(enabled = songs.isNotEmpty()) {
                                    if (saved != null) {
                                        saveSheet = true
                                        return@clickable
                                    }
                                    val name = "TOP 100 차트"
                                    val start = songs.firstOrNull() ?: return@clickable
                                    val created = vm.library.createPlaylist(name, start)
                                    vm.library.addTracksToPlaylist(created.id, songs.drop(1))
                                    vm.library.markSource(created.id, TOP100_SOURCE)
                                    vm.library.stampSaved(created.id)
                                    notice = "'$name'을(를) 보관함에 추가했습니다 · ${songs.size}곡"
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (saved != null) VeloIcons.Check else VeloIcons.Plus,
                                contentDescription = if (saved != null) "보관함에 있음" else "보관함에 추가",
                                tint = if (saved != null) Velo.Teal else ink,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    if (saved != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "보관함에 있음 · ${saved.name}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Velo.Teal,
                            maxLines = 1,
                            modifier = Modifier.clickable { onOpenPlaylist(saved.id) }
                        )
                        if (savedNote.isNotBlank()) {
                            Text(
                                savedNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted2,
                                maxLines = 1
                            )
                        }
                    }
                    notice?.let { text ->
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.padding(horizontal = 20.dp)) {
                            NoticeBar(text) { notice = null }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }

            if (selecting) {
                item(key = "chart-selection") {
                    SelectionBar(
                        count = selected.size,
                        allSelected = songs.isNotEmpty() && songs.all { it.id in selected },
                        onToggleAll = {
                            selected = if (songs.isNotEmpty() && songs.all { it.id in selected }) {
                                emptySet()
                            } else songs.map { it.id }.toSet()
                        },
                        onCancel = {
                            selecting = false
                            selected = emptySet()
                        },
                        actions = listOf(
                            SelectionKey(VeloIcons.Library, "플레이리스트", enabled = selected.isNotEmpty()) {
                                val chosen = songs.filter { it.id in selected }
                                val created = vm.library.createPlaylist("TOP 100 차트", chosen.firstOrNull())
                                vm.library.addTracksToPlaylist(created.id, chosen.drop(1))
                                notice = "${chosen.size}곡을 새 재생목록에 담았습니다"
                                selecting = false
                                selected = emptySet()
                            },
                            SelectionKey(VeloIcons.Queue, "대기열", enabled = selected.isNotEmpty()) {
                                songs.filter { it.id in selected }.forEach { PlaybackManager.enqueue(it) }
                                notice = "${selected.size}곡을 대기열 다음 순서에 추가했습니다"
                                selecting = false
                                selected = emptySet()
                            },
                            SelectionKey(VeloIcons.Heart, "좋아요", enabled = selected.isNotEmpty()) {
                                songs.filter { it.id in selected }.forEach { vm.library.toggleFavorite(it) }
                                notice = "${selected.size}곡을 좋아요에 담았습니다"
                                selecting = false
                                selected = emptySet()
                            },
                            SelectionKey(VeloIcons.Chart, "차트에 저장", enabled = selected.isNotEmpty()) {
                                val chosen = songs.filter { it.id in selected }
                                if (saved != null) vm.library.refreshChart(saved.id, chosen)
                                else {
                                    val created = vm.library.createPlaylist("TOP 100 차트", chosen.firstOrNull())
                                    vm.library.addTracksToPlaylist(created.id, chosen.drop(1))
                                    vm.library.markSource(created.id, TOP100_SOURCE)
                                    vm.library.stampSaved(created.id)
                                }
                                notice = "${chosen.size}곡으로 차트를 저장했습니다"
                                selecting = false
                                selected = emptySet()
                            }
                        ),
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
            }

            when {
                state is UiState.Loading || state is UiState.Idle -> item { LoadingBox() }
                state is UiState.Failed -> item {
                    ErrorBox((state as UiState.Failed).message, onRetry = { vm.loadTop100(true) })
                }
                else -> itemsIndexed(songs, key = { i, t -> t.id + "-" + i }) { index, track ->
                    val rank = index + 1
                    val current = track.id == player.current?.id
                    val isSelected = track.id in selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScreenPad)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isSelected) Velo.Accent.copy(alpha = if (Velo.isDark) 0.22f else 0.10f)
                                else Color.Transparent
                            )
                            .padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // The song, its rank and its cover are the press target; the ⋮ is
                        // outside it so the menu always opens instead of playing (v2.12.0).
                        Row(
                            Modifier
                                .weight(1f)
                                .combinedClickable(
                                    onClick = {
                                        if (selecting) {
                                            selected = if (isSelected) selected - track.id else selected + track.id
                                        } else onPlay(songs, index)
                                    },
                                    onLongClick = {
                                        selecting = true
                                        selected = selected + track.id
                                    }
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selecting) {
                                Box(
                                    Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) Velo.Accent else Color.Transparent)
                                        .border(1.2.dp, if (isSelected) Velo.Accent else Velo.Muted2, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(VeloIcons.Check, null, tint = Velo.Bg, modifier = Modifier.size(13.dp))
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                rank.toString(),
                                style = MaterialTheme.typography.titleLarge,
                                fontSize = if (rank <= 3) 20.sp else 16.sp,
                                color = if (rank <= 3) Velo.Text else Velo.Muted2,
                                fontWeight = if (rank <= 3) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.width(34.dp)
                            )
                            Box {
                                ArtImage(track.thumbnail, Modifier.size(52.dp), corner = 12.dp)
                                if (current) {
                                    NowPlayingOverlay(player.playing, corner = 12.dp, modifier = Modifier.size(52.dp))
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Velo.Text,
                                    fontWeight = if (current) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOfNotNull(
                                        track.artist.takeIf { it.isNotBlank() },
                                        track.album?.takeIf { it.isNotBlank() }
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontSize = 12.sp,
                                    color = Velo.Muted2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (!selecting) {
                            if (track.durationSec > 0) {
                                Text(
                                    formatDuration(track.durationSec),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Velo.Muted2
                                )
                            }
                            IconAction(VeloIcons.More, "더보기", { onTrackMore(track) }, size = 17.dp, tint = Velo.Muted2)
                        }
                    }
                }
            }
        }
    }

    if (saveSheet && saved != null) {
        ChartSaveSheet(
            savedNote = savedNote,
            onRefresh = {
                vm.library.refreshChart(saved.id, songs)
                notice = "차트를 지금 목록으로 갱신했습니다 · ${songs.size}곡"
                saveSheet = false
            },
            onCopy = {
                val stamp = com.velomusic.app.data.PlaylistStamp.short(System.currentTimeMillis())
                val copy = vm.library.createPlaylist("TOP 100 차트 · $stamp", songs.firstOrNull())
                vm.library.addTracksToPlaylist(copy.id, songs.drop(1))
                vm.library.markSource(copy.id, "chart:top100:" + System.currentTimeMillis())
                vm.library.stampSaved(copy.id)
                notice = "오늘의 차트를 새 목록으로 저장했습니다 · ${songs.size}곡"
                saveSheet = false
            },
            onOpen = {
                saveSheet = false
                onOpenPlaylist(saved.id)
            },
            onDismiss = { saveSheet = false }
        )
    }
}

/**
 * The sheet behind a saved chart's key: the chart moves, so the same list can be refreshed
 * or a copy of today's ranking can be kept beside it (v2.12.0).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ChartSaveSheet(
    savedNote: String,
    onRefresh: () -> Unit,
    onCopy: () -> Unit,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 24.dp)
        ) {
            Text("TOP 100 차트", style = MaterialTheme.typography.titleLarge, color = Velo.Text)
            Text(
                if (savedNote.isBlank()) "보관함에 저장됨" else "보관함에 있음 · $savedNote",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
            Spacer(Modifier.height(14.dp))
            ChartSheetRow("지금 차트로 갱신", "저장한 목록을 오늘의 순위로 바꾸고 저장 시각을 새로 적습니다", onRefresh)
            Spacer(Modifier.height(6.dp))
            ChartSheetRow("오늘의 차트를 새로 저장", "지금 순위를 날짜가 붙은 새 목록으로 하나 더 남깁니다", onCopy)
            Spacer(Modifier.height(6.dp))
            ChartSheetRow("보관함에서 열기", "저장한 차트를 재생목록으로 엽니다", onOpen)
        }
    }
}

@Composable
private fun ChartSheetRow(title: String, note: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Velo.Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Text(note, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(15.dp))
    }
}

/** The marker that says a playlist is this chart, so the chart is kept only once. */
const val TOP100_SOURCE = "chart:top100"

private fun durationText(seconds: Long): String {
    if (seconds <= 0) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return when {
        h > 0 -> "${h}시간 ${m}분"
        m > 0 -> "${m}분"
        else -> "${seconds}초"
    }
}
