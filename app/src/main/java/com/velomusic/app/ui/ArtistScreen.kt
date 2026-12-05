package com.velomusic.app.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.ArtistPage
import com.velomusic.app.data.ListenSource
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo

/**
 * An artist, built from the catalogue's songs and albums and YouTube's videos for the
 * name. Its official channel picture fills the whole page as a blurred colour field -
 * from the status bar down to the last row - and the page can be followed, so the artist
 * keeps a home in the listener's library instead of being a search away every time.
 */
@Composable
fun ArtistScreen(
    vm: MainViewModel,
    name: String,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val state by vm.artist.collectAsStateWithLifecycle()
    val library by vm.library.state.collectAsStateWithLifecycle()
    val player by PlaybackManager.state.collectAsStateWithLifecycle()
    val page = (state as? UiState.Ready)?.data
    val news by vm.artistNews.collectAsStateWithLifecycle()
    LaunchedEffect(name) {
        vm.clearArtistNews(name)
        vm.loadArtist(name)
    }
    LaunchedEffect(page?.name, page?.channelUrl) {
        page?.let { vm.loadArtistNews(it.name, it.channelUrl, it.songs) }
    }

    val art = page?.banner ?: page?.avatar
    val palette = rememberArtworkPalette(art)
    var allSongs by remember(name) { mutableStateOf(false) }
    val following = library.follows(page?.name ?: name)
    // One row per song: a catalogue answer can repeat the same recording (a deluxe edition,
    // two stores), and a LazyColumn with two equal keys closes the app on the next frame.
    val songs = page?.songs.orEmpty().distinctBy { it.id }

    Box(Modifier.fillMaxSize().background(Velo.Bg).blockTaps()) {
        // ---- one colour field over the entire page, behind the status bar too --
        val bleed = statusBarBleed()
        BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(maxHeight + bleed)
                .offset(y = -bleed)
        ) {
        val deep = if (Velo.isDark) 0.52f else 0.34f
        val top by animateColorAsState(lerp(Velo.Bg, palette.top, deep), tween(700), label = "artistTop")
        val mid by animateColorAsState(lerp(Velo.Bg, palette.mid, deep * 0.82f), tween(700), label = "artistMid")
        val low by animateColorAsState(lerp(Velo.Bg, palette.accent, deep * 0.55f), tween(700), label = "artistLow")
        if (art != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(art).crossfade(true).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.32f
                        scaleY = 1.32f
                        alpha = if (Velo.isDark) 0.46f else 0.60f
                    }
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(70.dp) else Modifier)
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to top,
                        0.32f to mid,
                        0.66f to low,
                        1f to lerp(Velo.Bg, palette.accent, if (Velo.isDark) 0.10f else 0.18f)
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (Velo.isDark) 0f else 0.08f),
                            Color.Transparent,
                            Color.White.copy(alpha = if (Velo.isDark) 0f else 0.14f)
                        )
                    )
                )
        )

        }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = NavStackInset)
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp, end = ScreenPad, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconAction(VeloIcons.Back, "뒤로", onBack, size = 22.dp)
                    Spacer(Modifier.weight(1f))
                }
            }

            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ArtImage(page?.avatar, Modifier.size(132.dp), corner = 66.dp, iconSize = 42.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        page?.name ?: name,
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 34.sp, letterSpacing = (-1f).sp),
                        color = Velo.Text,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (page != null) {
                        Text(
                            listOfNotNull(
                                subscribersText(page.subscribers),
                                page.songs.size.takeIf { it > 0 }?.let { "곡 $it" },
                                page.albums.size.takeIf { it > 0 }?.let { "앨범 $it" },
                                page.videos.size.takeIf { it > 0 }?.let { "영상 $it" }
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.Muted
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtistButton(if (following) "팔로잉" else "팔로우", filled = !following, enabled = true) {
                            vm.library.toggleFollow(page?.name ?: name)
                        }
                        ArtistButton("재생", filled = true, enabled = songs.isNotEmpty()) {
                            if (songs.isNotEmpty()) onPlay(songs, 0)
                        }
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.18f else 0.82f))
                                .border(0.8.dp, Velo.Line, CircleShape)
                                .clickable(enabled = songs.size > 1) {
                                    if (songs.isNotEmpty()) onPlay(songs.shuffled(), 0)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Shuffle, "셔플", tint = Velo.Text, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            when (state) {
                is UiState.Loading -> item { LoadingBox() }
                is UiState.Failed -> item {
                    ErrorBox("아티스트 정보를 불러오지 못했습니다", onRetry = { vm.loadArtist(name, force = true) })
                }
                else -> Unit
            }

            if (songs.isNotEmpty()) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScreenPad, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (allSongs) "모든 노래" else "인기 곡",
                            style = MaterialTheme.typography.titleLarge,
                            color = Velo.Text,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            if (allSongs) "인기 곡만" else "모든 노래 (${songs.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Text.copy(alpha = 0.72f),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.18f else 0.8f))
                                .clickable { allSongs = !allSongs }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        )
                    }
                }
                val shown = if (allSongs) songs else songs.take(12)
                items(shown.withIndex().toList(), key = { "song-" + it.value.id + "-" + it.index }) { entry ->
                    val index = entry.index
                    val track = entry.value
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.14f else 0.52f))
                            .clickable {
                                // The tapped row's own place in the list, never a lookup that
                                // could answer -1 when the page changed under the finger.
                                val start = index.coerceIn(0, (songs.size - 1).coerceAtLeast(0))
                                runCatching {
                                    if (track.id == player.current?.id && !player.playing) PlaybackManager.toggle()
                                    else onPlay(songs, start)
                                }.onFailure { PlaybackManager.setNotice("재생을 시작하지 못했습니다") }
                            }
                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtImage(track.thumbnail, Modifier.size(46.dp), corner = 10.dp)
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = Velo.Text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                track.album ?: track.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Velo.Muted2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            Modifier.size(38.dp).clip(CircleShape).clickable { onTrackMore(track) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.More, "더보기", tint = Velo.Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // What the artist is doing now: the channel's newest uploads, the concerts
            // around the name and the videos other channels posted about them. Every row
            // is a real video the app can play; when nothing answered, the section is not
            // drawn at all.
            if (news.isNotEmpty()) {
                item {
                    SectionBar("소식 · 공연", subtitle = "유튜브 채널과 공연 소식")
                }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(news, key = { "news-" + (it.track?.id ?: it.title) }) { item ->
                            ArtistNewsCard(
                                item = item,
                                onOpen = { item.track?.let { track -> onPlay(listOf(track), 0) } },
                                onMore = { item.track?.let(onTrackMore) }
                            )
                        }
                    }
                }
            }

            if (page != null && page.albums.isNotEmpty()) {
                item { SectionBar("앨범") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(page.albums, key = { "al-" + it.id }) { album ->
                            Column(Modifier.width(142.dp)) {
                                ArtImage(album.thumbnail, Modifier.size(142.dp), corner = 14.dp)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    album.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 13.sp,
                                    color = Velo.Text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    album.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Velo.Muted2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (page != null && page.videos.isNotEmpty()) {
                item { SectionBar("영상", subtitle = "유튜브 검색 결과") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(page.videos, key = { "v-" + it.id }) { video ->
                            Column(
                                Modifier
                                    .width(210.dp)
                                    .pressScale(onClick = { onTrackMore(video) })
                            ) {
                                Box {
                                    ArtImage(
                                        video.thumbnail,
                                        Modifier.fillMaxWidth().height(118.dp),
                                        corner = 14.dp
                                    )
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(7.dp)
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(Velo.Text.copy(alpha = 0.9f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(VeloIcons.Play, null, tint = Velo.Bg, modifier = Modifier.size(15.dp))
                                    }
                                }
                                Spacer(Modifier.height(7.dp))
                                Text(
                                    video.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 13.sp,
                                    color = Velo.Text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (page != null && page.isEmpty) {
                item {
                    EmptyBox(
                        VeloIcons.Person,
                        "아티스트 정보가 없습니다",
                        "다른 검색어로 찾아보세요."
                    )
                }
            }
        }
    }
}

/** "구독자 12.4만명" for the line under the artist name. */
private fun subscribersText(count: Long): String? = when {
    count < 0 -> null
    count >= 100_000_000 -> "구독자 ${"%.1f".format(count / 100_000_000.0)}억명"
    count >= 10_000 -> "구독자 ${"%.1f".format(count / 10_000.0)}만명"
    count > 0 -> "구독자 ${count}명"
    else -> null
}

@Composable
private fun ArtistButton(label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = when {
            !enabled -> Velo.Muted2
            filled -> Velo.Bg
            else -> Velo.Text
        },
        modifier = Modifier
            .clip(CircleShape)
            .background(if (filled && enabled) Velo.Text else Color.Transparent)
            .then(
                if (!filled) Modifier.background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.2f else 0.8f)) else Modifier
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp)
    )
}

/** One line of the artist's news: a label, the picture, the words and where it came from. */
@Composable
private fun ArtistNewsCard(
    item: com.velomusic.app.net.ArtistNewsItem,
    onOpen: () -> Unit,
    onMore: () -> Unit
) {
    Column(
        Modifier
            .width(190.dp)
            .clickable(onClick = onOpen)
    ) {
        Box {
            ArtImage(item.thumbnail, Modifier.fillMaxWidth().height(108.dp), corner = 14.dp)
            Text(
                item.kind,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(7.dp)
                    .clip(CircleShape)
                    .background(Velo.Text.copy(alpha = 0.9f))
                    .clickable(onClick = onMore)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Icon(VeloIcons.More, "더보기", tint = Velo.Bg, modifier = Modifier.size(12.dp))
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 13.sp,
            color = Velo.Text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            item.source,
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
