package com.velomusic.app.ui

import android.os.Build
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
@Composable
fun Top100Screen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val state by vm.top100.collectAsStateWithLifecycle()
    val player by PlaybackManager.state.collectAsStateWithLifecycle()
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

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    TrackTopBlur(listState)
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
                            Text(
                                chartSource,
                                style = MaterialTheme.typography.labelMedium,
                                color = ink.copy(alpha = 0.5f),
                                modifier = Modifier.padding(end = 10.dp)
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
                                .clickable(enabled = saved == null && songs.isNotEmpty()) {
                                    val name = "TOP 100 차트"
                                    val start = songs.firstOrNull() ?: return@clickable
                                    val created = vm.library.createPlaylist(name, start)
                                    vm.library.addTracksToPlaylist(created.id, songs.drop(1))
                                    vm.library.markSource(created.id, TOP100_SOURCE)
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
                            color = Velo.Teal
                        )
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

            when {
                state is UiState.Loading || state is UiState.Idle -> item { LoadingBox() }
                state is UiState.Failed -> item {
                    ErrorBox((state as UiState.Failed).message, onRetry = { vm.loadTop100(true) })
                }
                else -> itemsIndexed(songs, key = { i, t -> t.id + "-" + i }) { index, track ->
                    val rank = index + 1
                    val current = track.id == player.current?.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .pressScale(onClick = { onPlay(songs, index) }, scale = 0.99f)
                            .padding(horizontal = ScreenPad, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
