package com.velomusic.app.ui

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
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
 * The whole real chart: one hundred ranked songs from the Korean public chart feed, each
 * row carrying its own number. Nothing here is generated; when the feed answers with fewer
 * than a hundred rows, that is how many rows the screen shows.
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
    val songs = (state as? UiState.Ready)?.data.orEmpty()

    LaunchedEffect(Unit) { vm.loadTop100() }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    TrackTopBlur(listState)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MagazineListInset)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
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
                    Icon(VeloIcons.Back, "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "TOP 100",
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 40.sp,
                            letterSpacing = (-1.4).sp
                        ),
                        color = Velo.Text
                    )
                }
            }
        }

        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScreenPad, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    (chartSource.ifBlank { "차트" }) + " 대한민국 차트 · 1위부터 100위까지",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.weight(1f)
                )
                if (songs.isNotEmpty()) {
                    Text(
                        "전체 재생",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Bg,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Text)
                            .clickable { onPlay(songs, 0) }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        when {
            state is UiState.Loading || state is UiState.Idle -> item { LoadingBox() }
            state is UiState.Failed -> item {
                ErrorBox((state as UiState.Failed).message, onRetry = { vm.loadTop100(true) })
            }
            else -> itemsIndexed(songs, key = { _, t -> t.id }) { index, track ->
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
