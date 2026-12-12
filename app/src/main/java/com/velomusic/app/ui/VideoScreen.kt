package com.velomusic.app.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.os.Build
import android.util.Rational
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.velomusic.app.data.Track
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.ExportCenter
import com.velomusic.app.util.ExportFormat
import com.velomusic.app.util.formatTime
import kotlinx.coroutines.delay

/**
 * The watch screen.
 *
 * It is its own dark room whatever the app theme is: the artwork of the video sits behind
 * everything, blurred and dimmed, the picture keeps a black surface with no white system
 * controller over it, and the controls it does have are the app's own keys drawn in the
 * same language as the music player.
 */
@Composable
fun VideoScreen(
    onClose: () -> Unit,
    onOpenPlayer: () -> Unit,
    onTrackMore: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownload: (Track) -> Unit
) {
    val state by PlaybackManager.state.collectAsStateWithLifecycle()
    val exo by PlaybackManager.servicePlayerFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val track = state.current
    val inPip = PipFlags.inPip
    var pendingFormat by remember { mutableStateOf<ExportFormat?>(null) }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val format = pendingFormat
        pendingFormat = null
        if (granted && format != null) track?.let { ExportCenter.export(context, it, format) }
    }

    fun save(format: ExportFormat) {
        val item = track ?: return
        if (ExportCenter.needsStoragePermission(context)) {
            pendingFormat = format
            storagePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            ExportCenter.export(context, item, format)
        }
    }

    var related by remember(track?.id) { mutableStateOf<List<Track>>(emptyList()) }
    // The comments of the video on screen: the same sheet the audio player opens (v2.7.0).
    var commentsOpen by remember(track?.id) { mutableStateOf(false) }
    var relatedLoading by remember(track?.id) { mutableStateOf(false) }
    LaunchedEffect(track?.id) {
        val t = track ?: return@LaunchedEffect
        if (t.isLocal) return@LaunchedEffect
        relatedLoading = true
        val items = runCatching { YouTubeSource.related(t.id) }.getOrDefault(emptyList())
        related = items
        relatedLoading = false
        if (items.isNotEmpty()) PlaybackManager.appendQueue(items)
    }

    // The clock is an object here too (v2.14.5): the seek line reads it in its own draw
    // pass and the two times read the whole second, so a playing video no longer rebuilds
    // this screen - the surface, the keys and the list under it - every frame.
    val playhead = rememberPlayhead(state.playing, track?.id, smooth = true)
    val duration = state.durationMs.takeIf { it > 0 } ?: (track?.durationSec ?: 0L) * 1000
    var controlsVisible by remember { mutableStateOf(true) }
    LaunchedEffect(state.playing, controlsVisible) {
        if (state.playing && controlsVisible) {
            delay(3600)
            controlsVisible = false
        }
    }

    Box(Modifier.fillMaxSize().blockTaps().background(Color(0xFF07070A))) {
        if (inPip) {
            VideoSurface(exo, Modifier.fillMaxSize())
            return@Box
        }

        // The video's own still behind everything, so the room changes colour with it.
        if (track?.thumbnail != null) {
            AsyncImage(
                model = track.thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(70.dp)
                    .background(Color(0xFF07070A).copy(alpha = 0.4f))
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.42f),
                        0.45f to Color.Black.copy(alpha = 0.72f),
                        1f to Color(0xFF07070A)
                    )
                )
        )

        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassIconButton(
                    VeloIcons.Back,
                    "닫기",
                    onClose,
                    size = 40.dp,
                    iconSize = 20.dp,
                    fill = Color.White.copy(alpha = 0.12f)
                )
                Spacer(Modifier.weight(1f))
                GlassIconButton(
                    VeloIcons.Pip,
                    "작은 화면",
                    { enterPip(context) },
                    size = 40.dp,
                    iconSize = 19.dp,
                    fill = Color.White.copy(alpha = 0.12f)
                )
                Spacer(Modifier.width(8.dp))
                GlassIconButton(
                    VeloIcons.Lyrics,
                    "오디오 플레이어",
                    onOpenPlayer,
                    size = 40.dp,
                    iconSize = 19.dp,
                    fill = Color.White.copy(alpha = 0.12f)
                )
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .aspectRatio(16f / 9f)
                    .background(Color.Black)
                    .clickable { controlsVisible = !controlsVisible }
            ) {
                VideoSurface(exo, Modifier.fillMaxSize())
                if (exo == null) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.align(Alignment.Center).size(26.dp)
                    )
                }

                // The overlay keys: white on a soft scrim instead of the platform's
                // white-on-white controller strip.
                val controlsAlpha by animateFloatAsState(
                    targetValue = if (controlsVisible) 1f else 0f,
                    animationSpec = tween(220),
                    label = "videoControls"
                )
                if (controlsAlpha > 0.01f) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = controlsAlpha }
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.10f), Color.Black.copy(alpha = 0.46f))
                                )
                            )
                    ) {
                        Row(
                            Modifier.align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            VideoKey(VeloIcons.Previous, 30.dp) { PlaybackManager.previous() }
                            Spacer(Modifier.width(26.dp))
                            Box(
                                Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.42f))
                                    .clickable { PlaybackManager.playPause(context) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (state.playing) VeloIcons.Pause else VeloIcons.Play,
                                    contentDescription = if (state.playing) "일시정지" else "재생",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(Modifier.width(26.dp))
                            VideoKey(VeloIcons.Next, 30.dp) { PlaybackManager.next() }
                        }

                        Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 14.dp, vertical = 10.dp)) {
                            VeloSeekBar(
                                position = { playhead.ms },
                                duration = duration,
                                onSeek = { PlaybackManager.seekToPosition(it) },
                                restHeight = 3.dp,
                                activeHeight = 5.dp,
                                showThumb = true,
                                thumbSize = 11.dp
                            )
                            Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                                Text(
                                    formatTime(playhead.second),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.86f)
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    formatTime(duration),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.86f)
                                )
                            }
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        track?.title.orEmpty(),
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 23.sp),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        track?.artist.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                        color = Color.White.copy(alpha = 0.56f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    VeloIcons.More,
                    contentDescription = "더보기",
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                        .clickable { track?.let(onTrackMore) }
                        .padding(8.dp)
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VideoChip(VeloIcons.Lyrics, "오디오로 듣기", true) {
                    PlaybackManager.setVideoMode(context, false)
                    onOpenPlayer()
                }
                VideoChip(VeloIcons.Queue, "댓글", false) {
                    if (track != null) commentsOpen = true
                }
                VideoChip(VeloIcons.Plus, "담기", false) { track?.let(onAddToPlaylist) }
                VideoChip(VeloIcons.Download, "저장", false) { track?.let(onDownload) }
                VideoChip(VeloIcons.Music, "MP3", false) { save(ExportFormat.MP3) }
                VideoChip(VeloIcons.Video, "MP4", false) { save(ExportFormat.MP4) }
            }

            state.error?.let { error ->
                Box(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                    NoticeBar(error) { PlaybackManager.clearError() }
                }
            }
            state.notice?.let { notice ->
                Box(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                    NoticeBar(notice) { PlaybackManager.clearNotice() }
                }
            }

            val queue = state.queue
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "추천 영상",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.weight(1f))
                if (relatedLoading) {
                    CircularProgressIndicator(
                        color = Color.White.copy(alpha = 0.5f),
                        strokeWidth = 1.6.dp,
                        modifier = Modifier.size(13.dp)
                    )
                } else if (queue.size > 1) {
                    Text(
                        "${queue.size - 1}개",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.44f)
                    )
                }
            }

            if (queue.size > 1) {
                LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    itemsIndexed(queue) { index, item ->
                        if (index == state.index) return@itemsIndexed
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .pressScale(onClick = { PlaybackManager.seekTo(index) }, scale = 0.985f)
                                .padding(horizontal = 18.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                ArtImage(item.thumbnail, Modifier.size(112.dp, 63.dp), corner = 10.dp)
                                if (item.durationSec > 0) {
                                    Text(
                                        formatTime(item.durationSec * 1000),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = Color.White,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(5.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.Black.copy(alpha = 0.72f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                                    color = Color.White.copy(alpha = 0.94f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    item.artist,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.46f),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    if (relatedLoading) "이 영상과 이어지는 영상을 찾는 중" else "추천 영상을 가져오지 못했습니다",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.4f),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                )
            }
        }
    }

    if (commentsOpen && track != null) {
        CommentsSheet(track = track, onDismiss = { commentsOpen = false })
    }
}

@Composable
internal fun VideoSurface(player: androidx.media3.common.Player?, modifier: Modifier = Modifier) {
    if (player != null) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    // No platform controller: it drew a white scrim and large overlapping
                    // keys over the picture. The overlay above is the whole control set.
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    setKeepContentOnPlayerReset(true)
                    this.player = player
                    keepScreenOn = true
                }
            },
            update = { view -> view.player = player },
            modifier = modifier
        )
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("영상을 준비하는 중", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun VideoKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    size: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size))
    }
}

@Composable
private fun VideoChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    primary: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (primary) Color.White else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (primary) Color.Black else Color.White.copy(alpha = 0.9f),
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (primary) Color.Black else Color.White.copy(alpha = 0.9f)
        )
    }
}

fun enterPip(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val activity = context as? Activity ?: return
    val params = PictureInPictureParams.Builder()
        .setAspectRatio(Rational(16, 9))
        .build()
    runCatching { activity.enterPictureInPictureMode(params) }
}
