package com.velomusic.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.velomusic.app.data.AlbumPage
import com.velomusic.app.data.Albums
import com.velomusic.app.data.SavedAlbum
import com.velomusic.app.data.Track
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatTime
import kotlinx.coroutines.launch

/**
 * One album, from the song on the player or from 보관함 (v2.15.0).
 *
 * The listener asked for the record behind the song that is playing: `앨범 보기` on the
 * player opens this page, which finds the album's rows in the same catalogue the app
 * searches with, shows the whole record and plays it in its own order. The key at the top
 * keeps the album in 보관함 - per profile, and with the profile's own account when one is
 * connected - and turns to `저장됨` once it is there.
 */
@Composable
fun AlbumScreen(
    vm: MainViewModel,
    artist: String,
    album: String,
    seed: Track? = null,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val library by vm.library.state.collectAsStateWithLifecycle()
    val key = Albums.keyOf(artist, album)
    val savedAlbum = library.albums.firstOrNull { it.id == key }
    var page by remember(key) { mutableStateOf<AlbumPage?>(savedAlbum?.let {
        AlbumPage(title = it.title, artist = it.artist, cover = it.cover, tracks = it.tracks, fromCatalogue = true)
    }) }
    var loading by remember(key) { mutableStateOf(page == null) }

    LaunchedEffect(key) {
        if (page != null) return@LaunchedEffect
        loading = true
        page = runCatching { Albums.load(artist, album, seed) }.getOrNull()
        loading = false
    }

    val shown = page
    val tracks = shown?.tracks.orEmpty()
    val title = shown?.title?.ifBlank { album } ?: album.ifBlank { seed?.album.orEmpty() }
    val singer = shown?.artist?.ifBlank { artist } ?: artist.ifBlank { seed?.artist.orEmpty() }
    val cover = shown?.cover ?: savedAlbum?.cover ?: seed?.thumbnail

    LazyColumn(
        Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 40.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = ScreenPad, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(Velo.Surface).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.Back, contentDescription = "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    "앨범",
                    style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp, letterSpacing = (-1.0).sp),
                    color = Velo.Text
                )
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtImage(cover, Modifier.size(118.dp), corner = 16.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp),
                        color = Velo.Text,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        singer,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Velo.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        if (tracks.isEmpty()) "곡을 찾는 중…" else "${tracks.size}곡" +
                            if (shown?.year != null) " · ${shown.year}" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2,
                        maxLines = 1
                    )
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = ScreenPad),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val playable = tracks.isNotEmpty()
                AlbumKey("전체 재생", filled = true, enabled = playable) {
                    if (playable) onPlay(tracks, 0, title)
                }
                AlbumKey("셔플", filled = false, enabled = playable) {
                    if (playable) onPlay(tracks.shuffled(), 0, title)
                }
                AlbumKey(
                    if (savedAlbum != null) "저장됨" else "보관함에 저장",
                    filled = savedAlbum == null,
                    enabled = true
                ) {
                    val albumPage = shown ?: AlbumPage(title = title, artist = singer, cover = cover, tracks = tracks)
                    if (savedAlbum != null) {
                        vm.library.removeAlbum(albumPage.key)
                    } else {
                        scope.launch { vm.library.saveAlbum(albumPage.asSaved()) }
                    }
                }
            }
        }
        if (loading && tracks.isEmpty()) {
            item {
                Text(
                    "앨범의 곡을 불러오는 중…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.padding(horizontal = ScreenPad, vertical = 18.dp)
                )
            }
        }
        if (!loading && tracks.isEmpty()) {
            item {
                Text(
                    "이 앨범의 곡을 찾지 못했습니다. 기기에 저장된 곡만 보여 줍니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.padding(horizontal = ScreenPad, vertical = 18.dp)
                )
            }
        }
        itemsIndexed(tracks, key = { index, track -> track.id + "-" + index }) { index, track ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPlay(tracks, index, title) }
                    .padding(horizontal = ScreenPad, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    (index + 1).toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.width(24.dp)
                )
                ArtImage(track.thumbnail ?: cover, Modifier.size(42.dp), corner = 10.dp, iconSize = 16.dp)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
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
                Spacer(Modifier.width(8.dp))
                Text(
                    if (track.durationSec > 0) formatTime(track.durationSec * 1000) else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
        }
        item {
            Text(
                "앨범을 보관함에 저장하면 이 프로필의 보관함에 남고, LK 계정이 연결돼 있으면 계정에도 함께 저장됩니다.",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                modifier = Modifier.padding(horizontal = ScreenPad, vertical = 20.dp)
            )
        }
    }
}

@Composable
private fun AlbumKey(label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = when {
            !enabled -> Velo.Muted2
            filled -> Velo.Bg
            else -> Velo.Text
        },
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (filled && enabled) Velo.Text else Velo.Surface2)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    )
}

/**
 * One kept album on 보관함's shelf: the record's cover, its name and the artist.
 * A long press takes it out of the library (the page's own 저장됨 key does the same).
 */
@Composable
fun SavedAlbumCard(
    album: SavedAlbum,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    width: androidx.compose.ui.unit.Dp = 132.dp
) {
    Column(
        Modifier
            .width(width)
            .animateContentSize()
            .pressScale(onClick = onClick, onLongClick = onRemove)
    ) {
        ArtImage(album.cover ?: album.tracks.firstOrNull()?.thumbnail, Modifier.size(width), corner = 16.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            album.title,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.5.sp),
            color = Velo.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            "${album.artist} · ${album.trackCount}곡",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
