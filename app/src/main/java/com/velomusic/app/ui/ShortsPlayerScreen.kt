package com.velomusic.app.ui

import androidx.annotation.OptIn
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.velomusic.app.data.Track
import com.velomusic.app.net.ShortsFeed
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.VeloDataSourceFactory
import com.velomusic.app.ui.theme.Velo

/**
 * A real short player: a vertical page of full-screen clips, swiped up and down, each one
 * started as it comes into view and looping until the next swipe. Playback goes through the
 * same resolver as the rest of the app, so every clip is a real stream rather than a
 * thumbnail.
 */
@Composable
private fun ShortsKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.32f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.material3.Icon(
            icon,
            contentDescription = label,
            tint = if (active) Color(0xFFFF5C8A) else Color.White,
            modifier = Modifier.size(22.dp)
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
fun ShortsPlayerScreen(
    items: List<Track>,
    startIndex: Int,
    onClose: () -> Unit,
    onToggleFavorite: (Track) -> Unit = {},
    onOpenComments: (Track) -> Unit = {}
) {
    if (items.isEmpty()) return
    val context = androidx.compose.ui.platform.LocalContext.current
    // The feed keeps growing: the pager's page count is the list's, so appending a page is
    // all it takes for the next swipe to land on a real clip.
    var feed by remember { mutableStateOf(items) }
    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, items.size - 1),
        pageCount = { feed.size }
    )
    val scope = rememberCoroutineScope()
    var muted by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(true) }
    var fetching by remember { mutableStateOf(false) }
    var refills by remember { mutableStateOf(0) }
    // A clip that plays to its end moves on by itself, the way a short does.
    var endedPage by remember { mutableStateOf(-1) }

    val exo = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    DefaultDataSource.Factory(context, VeloDataSourceFactory())
                )
            )
            .build()
            .apply {
                // One play, then the next short: a clip that loops forever never reaches
                // the end of the feed, and the feed used to end with it.
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = true
                volume = 1f
            }
    }
    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    endedPage = pagerState.currentPage
                }
            }
        }
        exo.addListener(listener)
        onDispose {
            runCatching { exo.removeListener(listener) }
            runCatching { exo.release() }
        }
    }

    val current = feed.getOrNull(pagerState.currentPage)
    LaunchedEffect(pagerState.currentPage, feed.size) {
        val track = feed.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        exo.setMediaItem(
            MediaItem.Builder()
                .setUri(StreamResolver.videoUri(track.id))
                .setMediaId(track.id)
                .build()
        )
        exo.prepare()
        exo.play()

        // Two clips of runway left is the moment to ask for more, so the swipe after the
        // next one always has something to show.
        if (pagerState.currentPage >= feed.size - 3 && !fetching) {
            fetching = true
            val seed = track
            val more = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    ShortsFeed.more(
                        seen = feed.mapTo(HashSet()) { it.id },
                        seedTitle = seed.title,
                        seedArtist = seed.artist,
                        around = refills,
                        limit = 12
                    )
                }.getOrDefault(emptyList())
            }
            if (more.isNotEmpty()) {
                feed = feed + more
                refills++
            }
            fetching = false
        }
    }

    // The end of a clip is a swipe: move to the next page (adding a page first when the
    // feed is at its end).
    LaunchedEffect(endedPage, feed.size) {
        if (endedPage != pagerState.currentPage) return@LaunchedEffect
        if (pagerState.currentPage < feed.lastIndex) {
            pagerState.animateScrollToPage(pagerState.currentPage + 1)
        } else if (!fetching) {
            fetching = true
            val seed = feed.getOrNull(pagerState.currentPage)
            val more = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    ShortsFeed.more(
                        seen = feed.mapTo(HashSet()) { it.id },
                        seedTitle = seed?.title,
                        seedArtist = seed?.artist,
                        around = refills + 1,
                        limit = 12
                    )
                }.getOrDefault(emptyList())
            }
            if (more.isNotEmpty()) {
                feed = feed + more
                refills++
                pagerState.animateScrollToPage(pagerState.currentPage + 1)
            }
            fetching = false
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).blockTaps()) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1
        ) { page ->
            // v2.15.13: 피드가 바뀌는 순간의 옛 페이지 번호로는 그리지 않고 건너뛴다.
            val track = feed.getOrNull(page) ?: return@VerticalPager
            Box(Modifier.fillMaxSize()) {
                if (page == pagerState.currentPage) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                setShutterBackgroundColor(android.graphics.Color.BLACK)
                            }
                        },
                        update = { view -> view.player = exo },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    ArtImage(track.thumbnail, Modifier.fillMaxSize(), corner = 0.dp, iconSize = 40.dp)
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))
                            )
                        )
                )

                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 18.dp, end = 80.dp, bottom = 40.dp)
                ) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "@" + track.artist.ifBlank { "YouTube" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "위아래로 넘겨 다음 쇼츠",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.5f)
                    )
                }

                // The two keys a short really needs: a heart that also likes it on the
                // account, and the comments of this clip.
                val library = com.velomusic.app.data.LibraryStore.get(context)
                    .state.collectAsStateWithLifecycle().value
                val liked = library.isFavorite(track.id)
                Column(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 96.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ShortsKey(
                        icon = if (liked) VeloIcons.Heart else VeloIcons.HeartOutline,
                        label = if (liked) "좋아요 취소" else "좋아요",
                        active = liked
                    ) { onToggleFavorite(track) }
                    ShortsKey(
                        icon = VeloIcons.Queue,
                        label = "댓글",
                        active = false
                    ) { onOpenComments(track) }
                }
            }
        }

        // Header: close and a muted label, kept clear of the status bar.
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.ChevronDown, "닫기", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(
                "쇼츠 · ${pagerState.currentPage + 1}/${feed.size}",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.8f),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.36f))
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            )
        }

        // Right rail: pause and sound.
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RoundRailButton(
                icon = if (playing) VeloIcons.Pause else VeloIcons.Play,
                label = "재생",
                onClick = {
                    if (exo.isPlaying) exo.pause() else exo.play()
                }
            )
            RoundRailButton(
                icon = VeloIcons.Wave,
                label = "소리",
                active = !muted,
                onClick = {
                    muted = !muted
                    exo.volume = if (muted) 0f else 1f
                }
            )
        }
    }
}

@Composable
private fun RoundRailButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    active: Boolean = true
) {
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.40f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (active) Color.White else Color.White.copy(alpha = 0.45f),
            modifier = Modifier.size(20.dp)
        )
    }
}
