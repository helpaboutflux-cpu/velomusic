package com.velomusic.app.ui

import android.os.Build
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.Collection
import com.velomusic.app.data.Track
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo

/**
 * A playlist, album, artist or channel page.
 *
 * The whole page is one soft field of the artwork's colour: the still sits behind everything,
 * blurred and scaled, and a colour gradient keeps that tone from the status bar down to the
 * last row. There is no dark header that stops at a line and no white sheet underneath; in
 * light mode the field turns into a pastel version of the same colour and the rows become
 * white glass cards, so the type stays dark and readable without breaking the surface.
 */
@Composable
fun CollectionScreen(
    route: Route,
    vm: MainViewModel,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val player by PlaybackManager.state.collectAsStateWithLifecycle()

    var reload by remember { mutableStateOf(0) }

    val async by produceState<Result<Collection>?>(initialValue = null, route, reload) {
        value = null
        value = runCatching {
            kotlinx.coroutines.withTimeout(20_000L) {
                when (route) {
                    // An account playlist only opens with the session attached; without it the
                    // browse call answered an empty page and the spinner never resolved.
                    is Route.MusicBrowse -> InnerTube.musicBrowse(
                        route.id,
                        signedIn = YouTubeAuth.isSignedIn()
                    )
                    is Route.YtPlaylist -> {
                        // The account's own playlist opens with the session attached, which is
                        // what makes a private or unlisted one play at all. The extractor is
                        // the fallback for every other playlist and for a signed-out app.
                        val id = InnerTube.playlistIdOf(route.url)
                        val signed = if (id.isNotBlank() && YouTubeAuth.isSignedIn()) {
                            val rows = InnerTube.playlistTracks(id)
                            if (rows.isEmpty()) null else {
                                val known = (vm.ytLibrary.value as? UiState.Ready)?.data
                                    ?.playlists?.firstOrNull { InnerTube.playlistIdOf(it.url) == id }
                                Collection(
                                    id = id,
                                    title = known?.title?.ifBlank { "재생목록" } ?: "재생목록",
                                    subtitle = "${rows.size}곡",
                                    thumbnail = rows.firstOrNull()?.thumbnail ?: known?.thumbnail,
                                    tracks = rows
                                )
                            }
                        } else null
                        signed ?: YouTubeSource.playlist(route.url)
                    }
                    is Route.YtChannel -> YouTubeSource.channel(route.url)
                    is Route.LocalPlaylist -> {
                        val playlist = vm.library.state.value.playlists.firstOrNull { it.id == route.id }
                        Collection(
                            id = route.id,
                            title = playlist?.name ?: "재생목록",
                            subtitle = "${playlist?.tracks?.size ?: 0}곡",
                            thumbnail = playlist?.tracks?.firstOrNull()?.thumbnail,
                            tracks = playlist?.tracks.orEmpty()
                        )
                    }
                    else -> Collection("", "", "", null, emptyList())
                }
            }
        }.recoverCatching { error ->
            throw IllegalStateException(
                when (error) {
                    is kotlinx.coroutines.TimeoutCancellationException ->
                        "시간이 초과되었습니다. 비공개 목록이거나 네트워크가 느립니다"
                    else -> error.message ?: "불러오지 못했습니다"
                },
                error
            )
        }
    }

    val local = (route as? Route.LocalPlaylist)?.let { r -> library.playlists.firstOrNull { it.id == r.id } }
    val fallbackTitle = when (route) {
        is Route.MusicBrowse -> route.title
        is Route.YtChannel -> route.name
        is Route.YtPlaylist -> "재생목록"
        is Route.LocalPlaylist -> local?.name ?: "재생목록"
        else -> ""
    }
    val fallbackSubtitle = (route as? Route.MusicBrowse)?.subtitle.orEmpty()
    val fallbackThumb = (route as? Route.MusicBrowse)?.thumbnail

    val collection = async?.getOrNull()
    val title = collection?.title?.ifEmpty { fallbackTitle } ?: fallbackTitle
    val subtitle = collection?.subtitle?.ifEmpty { fallbackSubtitle } ?: fallbackSubtitle
    val thumbnail = collection?.thumbnail ?: fallbackThumb
    val allTracks = collection?.tracks.orEmpty()
    val palette = rememberArtworkPalette(thumbnail)

    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    val tracks = if (query.isBlank()) allTracks else allTracks.filter {
        it.title.contains(query, true) || it.artist.contains(query, true)
    }
    val playingHere = player.playing && player.current != null && allTracks.any { it.id == player.current?.id }
    val totalSec = allTracks.sumOf { it.durationSec }
    val ink = Velo.Text

    Box(Modifier.fillMaxSize()) {
        // --- one continuous colour field, top to bottom -------------------------
        val deep = if (Velo.isDark) 0.50f else 0.30f
        val fieldTop = lerp(Velo.Bg, palette.top, deep)
        val fieldMid = lerp(Velo.Bg, palette.mid, deep * 0.8f)
        val fieldLow = lerp(Velo.Bg, palette.accent, if (Velo.isDark) 0.12f else 0.20f)
        if (thumbnail != null) {
            AsyncImage(
                model = thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.45f
                        scaleY = 1.45f
                        alpha = if (Velo.isDark) 0.42f else 0.55f
                    }
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(96.dp) else Modifier)
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to fieldTop,
                        0.35f to fieldMid,
                        0.72f to fieldLow,
                        1f to lerp(Velo.Bg, palette.accent, 0.08f)
                    )
                )
        )
        // A light scrim in light mode only, to keep the pastel readable without painting the
        // colour out at the bottom.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        if (Velo.isDark) {
                            listOf(
                                Color.Black.copy(alpha = 0.10f),
                                Color.Black.copy(alpha = 0.16f),
                                Color.Black.copy(alpha = 0.30f)
                            )
                        } else {
                            listOf(
                                Color.White.copy(alpha = 0.10f),
                                Color.White.copy(alpha = 0.24f),
                                Color.White.copy(alpha = 0.30f)
                            )
                        }
                    )
                )
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = NavStackInset)
        ) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 16.dp, top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.16f else 0.82f))
                                .border(0.8.dp, Velo.Line, CircleShape)
                                .clickable(onClick = onBack),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Back, "뒤로", tint = ink, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.weight(1f))
                    }

                    Spacer(Modifier.height(52.dp))

                    Column(Modifier.padding(horizontal = 22.dp)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.displaySmall.copy(fontSize = 34.sp),
                            color = ink,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Bold
                        )
                        if (subtitle.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = ink.copy(alpha = 0.70f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            listOfNotNull(
                                if (allTracks.isNotEmpty()) "${allTracks.size}곡" else null,
                                durationText(totalSec).takeIf { it.isNotBlank() }
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = ink.copy(alpha = 0.54f)
                        )

                        Spacer(Modifier.height(18.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier
                                    .height(48.dp)
                                    .clip(CircleShape)
                                    .background(ink)
                                    .clickable {
                                        if (allTracks.isEmpty()) return@clickable
                                        if (playingHere) PlaybackManager.toggle()
                                        else onPlay(allTracks, 0)
                                    }
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (playingHere) VeloIcons.Pause else VeloIcons.Play,
                                    contentDescription = if (playingHere) "일시정지" else "재생",
                                    tint = Velo.Bg,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (playingHere) "일시정지" else "재생",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Velo.Bg
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.16f else 0.82f))
                                    .border(0.8.dp, Velo.Line, CircleShape)
                                    .clickable {
                                        if (allTracks.isNotEmpty()) onPlay(allTracks.shuffled(), 0)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(VeloIcons.Shuffle, "셔플", tint = ink, modifier = Modifier.size(19.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.16f else 0.82f))
                                    .border(0.8.dp, Velo.Line, CircleShape)
                                    .clickable { searchOpen = !searchOpen },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(VeloIcons.Search, "검색", tint = ink, modifier = Modifier.size(19.dp))
                            }
                        }

                        if (searchOpen) {
                            Spacer(Modifier.height(14.dp))
                            SearchPill(
                                value = query,
                                placeholder = "이 재생목록에서 검색",
                                onValueChange = { query = it },
                                onSubmit = {}
                            )
                        }
                        Spacer(Modifier.height(18.dp))
                    }
                }
            }

            val result = async
            when {
                result == null -> item { LoadingBox() }
                result.isFailure -> item {
                    ErrorBox(result.exceptionOrNull()?.message ?: "불러오지 못했습니다", onRetry = { reload++ })
                }
                tracks.isEmpty() && allTracks.isEmpty() -> item {
                    EmptyBox(VeloIcons.Music, "곡이 없습니다", "다른 콘텐츠를 선택해 보세요.")
                }
                tracks.isEmpty() -> item { ErrorBox("검색 결과가 없습니다") }
                else -> {
                    items(tracks.distinctBy { it.id }, key = { it.id }) { track ->
                        val isCurrent = track.id == player.current?.id
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.72f else 0.78f))
                                .border(0.8.dp, Velo.Line.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                                .clickable {
                                    if (isCurrent && !player.playing) PlaybackManager.toggle()
                                    else onPlay(allTracks, allTracks.indexOf(track).coerceAtLeast(0))
                                }
                                .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                ArtImage(track.thumbnail, Modifier.size(48.dp), corner = 11.dp)
                                if (isCurrent) {
                                    NowPlayingOverlay(
                                        player.playing,
                                        corner = 11.dp,
                                        modifier = Modifier.size(48.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 14.5.sp,
                                    color = ink,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    track.artist,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontSize = 12.sp,
                                    color = ink.copy(alpha = 0.55f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconAction(VeloIcons.More, "더보기", { onTrackMore(track) }, size = 17.dp, tint = ink.copy(alpha = 0.5f))
                        }
                    }
                }
            }

            if (local != null) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.5f else 0.7f))
                            .clickable { renameOpen = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(VeloIcons.Edit, null, tint = Velo.Text, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("재생목록 이름 바꾸기", style = MaterialTheme.typography.labelLarge, color = Velo.Text)
                    }
                }
                item {
                    var confirm by remember { mutableStateOf(false) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 18.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.5f else 0.7f))
                            .clickable {
                                if (confirm) {
                                    vm.library.deletePlaylist(local.id)
                                    onBack()
                                } else confirm = true
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(VeloIcons.Trash, null, tint = Velo.Danger, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (confirm) "한 번 더 누르면 삭제됩니다" else "재생목록 삭제",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Danger
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }

    if (renameOpen && local != null) {
        RenamePlaylistDialog(
            current = local.name,
            onSave = { name ->
                if (name.isNotBlank()) vm.library.renamePlaylist(local.id, name)
                renameOpen = false
            },
            onDismiss = { renameOpen = false }
        )
    }
}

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
