package com.velomusic.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.LoopVideos
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Loop: the music video feed.
 *
 * One video fills the screen and a swipe up is the next song - a shorts feed of official
 * music videos, in the order the listener's own taste put them (v2.5.0). The picture and the
 * sound are the same stream, so the video is exactly the recording that is playing; the
 * queue behind it keeps filling from the same recommendation path as any radio.
 */
@Composable
fun LoopScreen(
    onClose: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onTrackMore: (Track) -> Unit,
    /** The comments of the video on screen - the feed's own, not only the watch screen's. */
    onOpenComments: (Track) -> Unit = {},
    /** Asks the player for more rows when the feed nears its end. */
    onNeedMore: () -> Unit = {}
) {
    val state by PlaybackManager.state.collectAsStateWithLifecycle()
    val exo by PlaybackManager.servicePlayerFlow.collectAsStateWithLifecycle()
    val library by LibraryStore.get(LocalContext.current).state.collectAsStateWithLifecycle()
    val queue = state.queue.ifEmpty { state.current?.let { listOf(it) }.orEmpty() }
    if (queue.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color(0xFF07070A)), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
        }
        return
    }
    val pager = rememberPagerState(
        initialPage = state.index.coerceIn(0, queue.lastIndex),
        pageCount = { queue.size.coerceAtLeast(1) }
    )
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // The player is the truth: a next tap, the end of a song or a swiped page all land the
    // pager on the row that is actually playing.
    LaunchedEffect(state.index, queue.size) {
        val target = state.index.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        if (pager.currentPage != target && !pager.isScrollInProgress) {
            pager.scrollToPage(target)
        }
    }
    // A page the finger settled on is the song to play - and near the end, the feed asks for
    // more rows so it never runs dry.
    LaunchedEffect(pager.settledPage, queue.size) {
        val row = queue.getOrNull(pager.settledPage) ?: return@LaunchedEffect
        if (row.id != state.current?.id) PlaybackManager.jumpTo(row.id)
        if (pager.settledPage >= queue.size - 3) onNeedMore()
    }

    // The pictures ahead: the two rows behind the one on screen are looked up for their
    // music video now, so the swipe that reaches one lands on a video instead of a still
    // cover (v2.13.0). The row that is playing is not swapped here - its place on the
    // player's timeline is the sound the listener is hearing - and the feed's first row is
    // already resolved before it starts (App.openLoop). Every answer is remembered, so a
    // row that comes back costs nothing.
    LaunchedEffect(state.index, queue.size) {
        val from = state.index.coerceIn(0, queue.lastIndex)
        val ahead = queue.drop(from + 1).take(2)
        if (ahead.isEmpty()) return@LaunchedEffect
        ahead.forEach { row ->
            // The search runs off the main thread; the player is told about the answer on
            // it, because a MediaController is a main-thread object.
            val video = withContext(Dispatchers.Default) {
                runCatching { LoopVideos.resolve(row) }.getOrNull()
            } ?: return@forEach
            if (video.id != row.id) {
                runCatching { PlaybackManager.replaceTrack(row.id, video) }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1
        ) { page ->
            val track = queue.getOrNull(page) ?: return@VerticalPager
            val live = page == state.index && page == pager.currentPage
            LoopPage(
                track = track,
                live = live,
                player = exo,
                playing = state.playing,
                favorite = library.isFavorite(track.id),
                onPlayPause = { PlaybackManager.playPause(context) },
                onNext = { PlaybackManager.next() },
                onToggleFavorite = { onToggleFavorite(track) },
                onComments = { onOpenComments(track) },
                onMore = { onTrackMore(track) },
                onTap = { if (live) PlaybackManager.playPause(context) }
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.Back, "닫기", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(
                "Loop",
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 20.sp),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(40.dp))
        }
    }
}

@Composable
private fun LoopPage(
    track: Track,
    live: Boolean,
    player: androidx.media3.common.Player?,
    playing: Boolean,
    favorite: Boolean,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onComments: () -> Unit,
    onMore: () -> Unit,
    onTap: () -> Unit
) {
    Box(Modifier.fillMaxSize().clickable(onClick = onTap)) {
        // The still of the video behind everything, so the page is never black for the
        // frame the picture needs to arrive. The picture is the song's own artwork baked
        // into a wash once (BackdropArt): a 60dp live blur here is a full-screen texture on
        // every frame, and the pager keeps three of these pages composed, so the Loop page
        // alone was drawing half a dozen whole-screen blurs at once (v2.14.5). A device
        // without the budget for the wash gets the dim image it always got.
        val lite = VeloEffects.lite
        val context = LocalContext.current
        val wash by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
            initialValue = BackdropArt.cached(track.thumbnail, BackdropArt.RADIUS_WIDE),
            track.thumbnail,
            lite
        ) {
            // Keyed by the artwork: the state is remembered across the key, so the old
            // picture has to be replaced explicitly (v2.15.1 - `if (value == null)` kept
            // the first song's wash for every song after it).
            if (!lite) {
                value = BackdropArt.cached(track.thumbnail, BackdropArt.RADIUS_WIDE)
                    ?: BackdropArt.get(context, track.thumbnail, BackdropArt.RADIUS_WIDE)
            }
        }
        val baked = wash
        if (lite || baked == null) {
            AsyncImage(
                model = track.thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
            )
        } else {
            Image(
                bitmap = baked,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
            )
        }
        if (live) {
            VideoSurface(player, Modifier.fillMaxSize())
        } else {
            // No moving picture for this song: the page keeps the blurred field instead of
            // a sharp poster. A full-screen sharp cover reads as a still video and hides
            // the words behind it; the blurred cover is what the player shows for a song
            // without a Canvas, and this page follows it now (v2.8.0).
            if (lite || baked == null) {
                AsyncImage(
                    model = track.thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.18f
                            scaleY = 1.18f
                        }
                )
            } else {
                Image(
                    bitmap = baked,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.18f
                            scaleY = 1.18f
                        }
                )
            }
            // The song's own square, small enough to be a cover rather than a background.
            AsyncImage(
                model = track.thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 56.dp)
                    .aspectRatio(1f)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.28f),
                        0.55f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.82f)
                    )
                )
        )
        // The song's own card at the foot: the cover, who it is, and the keys.
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = track.thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        track.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                LoopKey(
                    if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline,
                    if (favorite) "보관함에서 빼기" else "보관함에 추가",
                    onToggleFavorite
                )
                Spacer(Modifier.width(8.dp))
                LoopKey(VeloIcons.Comment, "댓글", onComments)
                Spacer(Modifier.width(8.dp))
                LoopKey(if (playing) VeloIcons.Pause else VeloIcons.Play, "재생", onPlayPause)
                Spacer(Modifier.width(8.dp))
                LoopKey(VeloIcons.Next, "다음", onNext)
                Spacer(Modifier.width(8.dp))
                LoopKey(VeloIcons.More, "더보기", onMore)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "위로 넘겨 다음 뮤직비디오",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.45f)
            )
        }
    }
}

@Composable
private fun LoopKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .border(0.8.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(19.dp))
    }
}
