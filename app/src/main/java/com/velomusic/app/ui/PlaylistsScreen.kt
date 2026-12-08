package com.velomusic.app.ui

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.DailyMix
import com.velomusic.app.data.Playlist
import com.velomusic.app.ui.theme.Velo

/**
 * Every playlist of this app on one page.
 *
 * The library shows the first few and a "모두 보기" key; this is what that key opens: the
 * whole shelf with the one key that makes a new playlist, so the library itself no longer
 * has to carry a create button in its header. Long-pressing a playlist selects it for the
 * two bulk actions (offline save, delete), the same rules as the shelf.
 */
@Composable
fun PlaylistsScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onCreatePlaylist: () -> Unit
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    // The day's mix is generated, not made: it gets its own row above the lists the
    // listener made, and is neither selected nor deleted in bulk.
    val mixes = library.playlists.filter { DailyMix.isMix(it.id) }.sortedByDescending { it.id }
    // Newest first: the list the listener just made is the one on top, instead of the
    // order the storage happened to hand back (v2.5.0).
    val playlists = library.playlists
        .filter { !DailyMix.isMix(it.id) }
        .sortedByDescending { maxOf(it.updatedAt, it.createdAt) }

    BoxWithConstraints(Modifier.fillMaxSize().background(Velo.Bg)) {
        val pad = MagazineSpec.pad(maxWidth.value)
        val columns = MagazineSpec.playlistColumns(maxWidth.value)

        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        TrackTopBlur(listState)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = NavStackInset)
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
                        "재생목록",
                        style = MaterialTheme.typography.headlineLarge,
                        color = Velo.Text,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (mixes.isNotEmpty()) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = pad.dp, end = pad.dp, top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "오늘의 믹스",
                            style = MaterialTheme.typography.titleMedium,
                            color = Velo.Muted,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "내 취향으로 매일 한 장",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2
                        )
                    }
                }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = pad.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(mixes.take(10), key = { mix -> "mix-" + mix.id }) { mix ->
                            PlaylistGridCard(
                                playlist = mix,
                                modifier = Modifier.width(238.dp),
                                onClick = { onOpenPlaylist(mix.id) }
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(10.dp)) }
            }

            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = pad.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "내 플레이리스트 ${playlists.size}개",
                        style = MaterialTheme.typography.titleMedium,
                        color = Velo.Muted,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        Modifier
                            .height(40.dp)
                            .clip(CircleShape)
                            .background(Velo.Text)
                            .clickable(onClick = onCreatePlaylist)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(VeloIcons.Plus, null, tint = Velo.Bg, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "새 플레이리스트",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Bg
                        )
                    }
                }
            }

            if (selecting) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = pad.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${selected.size}개 선택",
                            style = MaterialTheme.typography.titleMedium,
                            color = Velo.Text,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "다운로드",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Text,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Velo.Surface2)
                                .clickable {
                                    playlists.filter { it.id in selected }
                                        .forEach { p -> p.tracks.forEach { vm.download(it) } }
                                    selecting = false
                                    selected = emptySet()
                                }
                                .padding(horizontal = 11.dp, vertical = 7.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (confirmDelete) "한 번 더" else "삭제",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Danger,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Velo.Surface2)
                                .clickable {
                                    if (confirmDelete) {
                                        selected.forEach { vm.library.deletePlaylist(it) }
                                        selecting = false
                                        selected = emptySet()
                                        confirmDelete = false
                                    } else {
                                        confirmDelete = true
                                    }
                                }
                                .padding(horizontal = 11.dp, vertical = 7.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "취소",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Muted,
                            modifier = Modifier
                                .clickable {
                                    selecting = false
                                    selected = emptySet()
                                    confirmDelete = false
                                }
                                .padding(horizontal = 8.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            if (playlists.isEmpty()) {
                item {
                    EmptyBox(
                        icon = VeloIcons.Queue,
                        title = "아직 재생목록이 없어요",
                        body = "오른쪽 위의 새 플레이리스트로 하나 만들어 보세요."
                    )
                }
            }

            items((playlists.indices.toList()).chunked(columns)) { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = pad.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { index ->
                        val playlist: Playlist = playlists[index]
                        PlaylistGridCard(
                            playlist = playlist,
                            modifier = Modifier.weight(1f),
                            selected = playlist.id in selected,
                            onClick = {
                                if (selecting) {
                                    selected = if (playlist.id in selected) selected - playlist.id
                                    else selected + playlist.id
                                } else {
                                    onOpenPlaylist(playlist.id)
                                }
                            },
                            onLongPress = {
                                selecting = true
                                selected = selected + playlist.id
                            }
                        )
                    }
                    repeat((columns - row.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                }
            }

            item {
                Text(
                    "길게 누르면 여러 재생목록을 골라 한 번에 저장하거나 지울 수 있습니다",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = pad.dp, vertical = 16.dp)
                )
            }
        }
    }
}
