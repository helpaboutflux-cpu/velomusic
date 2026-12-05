package com.velomusic.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo

/**
 * Everything behind a shelf's "모두 보기": the whole liked list, or the whole play history,
 * filtered the way the shelf it came from is (all of it, music only, or videos only).
 *
 * It is the same row the shelf shows, just all of them, so a song is found the same way it
 * was found in the preview and tapping it starts the whole list from there.
 */
@Composable
fun SavedListScreen(
    vm: MainViewModel,
    kind: String,
    media: String,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onPlayVideo: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit,
    onTrackMoreInHistory: (Track) -> Unit = onTrackMore
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val player by PlaybackManager.state.collectAsStateWithLifecycle()
    val history = kind == "history"
    val rows = remember(library, kind, media) {
        val source = if (history) library.recent else library.favorites
        source.filter {
            when (media) {
                "music" -> it.kind == TrackKind.MUSIC
                "video" -> it.kind != TrackKind.MUSIC
                else -> true
            }
        }
    }
    val title = when {
        history && media == "music" -> "최근 들은 음악"
        history && media == "video" -> "최근 본 동영상"
        history -> "최근 기록"
        media == "music" -> "좋아요한 음악"
        media == "video" -> "좋아요한 동영상"
        else -> "좋아요"
    }
    val video = media == "video"
    var confirmClear by remember { mutableStateOf(false) }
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
                    Icon(VeloIcons.Back, contentDescription = "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.size(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 34.sp, letterSpacing = (-1.2).sp),
                        color = Velo.Text,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${rows.size}${if (video || media == "video") "개" else "곡"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2
                    )
                }
                if (history && rows.isNotEmpty()) {
                    Text(
                        if (confirmClear) "한 번 더 누르면 지워집니다" else "전체 비우기",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (confirmClear) Velo.Danger else Velo.Muted,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                if (confirmClear) {
                                    vm.library.clearHistory()
                                    confirmClear = false
                                } else {
                                    confirmClear = true
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }
        }

        if (rows.isEmpty()) {
            item {
                EmptyBox(
                    icon = if (history) VeloIcons.Clock else VeloIcons.HeartOutline,
                    title = "아직 아무것도 없어요",
                    body = if (history) "곡을 들으면 여기에 쌓입니다." else "하트를 누른 곡이 여기에 모입니다."
                )
            }
        }

        itemsIndexed(rows, key = { _, t -> "saved-" + t.id }) { index, track ->
            Box(Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
                CardSongRow(
                    track = track,
                    subtitle = listOfNotNull(track.artist.takeIf { it.isNotBlank() }, track.album).joinToString(" · "),
                    current = track.id == player.current?.id,
                    playing = player.playing,
                    showDivider = index != rows.lastIndex,
                    onClick = {
                        val list = rows
                        if (video) onPlayVideo(list, index.coerceIn(0, list.lastIndex))
                        else onPlay(list, index.coerceIn(0, list.lastIndex))
                    },
                    onPlay = {
                        val list = rows
                        if (video) onPlayVideo(list, index.coerceIn(0, list.lastIndex))
                        else onPlay(list, index.coerceIn(0, list.lastIndex))
                    },
                    onMore = { if (history) onTrackMoreInHistory(track) else onTrackMore(track) }
                )
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }
}
