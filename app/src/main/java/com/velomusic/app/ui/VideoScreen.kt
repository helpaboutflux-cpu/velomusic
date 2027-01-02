package com.velomusic.app.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.util.Rational
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Track
import com.velomusic.app.data.WatchMeta
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.net.YouTubeWatch
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.VideoSheetRule
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.ExportCenter
import com.velomusic.app.util.ExportFormat
import com.velomusic.app.util.formatTime
import kotlinx.coroutines.delay

/** YouTube's own red (v2.15.14): the played part of the watch screen's seek bar. */
val YouTubeRed = Color(0xFFFF0000)

/**
 * The watch screen, drawn like YouTube's mobile app (v2.15.14).
 *
 * Above the fold a 16:9 full-width picture with the YouTube overlay (tap to show the keys:
 * play/pause, 10 seconds back and forward, fullscreen, audio mode, close, and the red seek
 * line with its times). Below it: the bold title that opens the description, the view and
 * date line, the channel row that opens the channel's own YouTube page, the row of action
 * pills (like, save, add, comment, share, audio mode, MP3/MP4, more), and the "다음 동영상"
 * feed of the algorithm's related videos, each a 16:9 card that switches straight to it.
 *
 * The player state is the same single owner as before; the recommendations are the watch
 * page's own `/next` answer ([YouTubeWatch]), appended to the queue as video items so a
 * transition keeps its picture.
 */
@Composable
fun VideoScreen(
    onClose: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onTrackMore: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit
) {
    val state by PlaybackManager.state.collectAsStateWithLifecycle()
    val exo by PlaybackManager.servicePlayerFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val library by LibraryStore.get(context).state.collectAsStateWithLifecycle()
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

    var meta by remember(track?.id) { mutableStateOf<WatchMeta?>(null) }
    var commentsOpen by remember(track?.id) { mutableStateOf(false) }
    var relatedLoading by remember(track?.id) { mutableStateOf(false) }
    var expanded by remember(track?.id) { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    var reloadKey by remember(track?.id) { mutableStateOf(0) }
    // v2.15.35: in-player quality pick (자동 · 1080p · 720p · 480p · 360p) and the swipe-down
    // offset that follows the finger before the picture is released to the mini bar.
    var qualityOpen by remember { mutableStateOf(false) }
    var inlineQuality by remember { mutableStateOf(StreamResolver.VideoQuality.inlineCap) }
    var dragY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current

    LaunchedEffect(track?.id, reloadKey) {
        val t = track ?: return@LaunchedEffect
        if (t.isLocal) return@LaunchedEffect
        relatedLoading = true
        // v2.15.14: the watch page's own /next answer - Korean title, views, date, description,
        // channel row and YouTube's algorithm related videos - replaces the extractor shelf.
        val loaded = runCatching { YouTubeWatch.load(t.id, 20) }.getOrNull() ?: WatchMeta(t.id)
        meta = loaded
        relatedLoading = false
        if (loaded.related.isNotEmpty()) {
            // Every row is appended as a picture item while the video queue is in video
            // mode, so the next recommended video keeps its frame (v2.15.14 fix).
            PlaybackManager.appendQueue(loaded.related)
        }
    }

    // Fullscreen: landscape and the system bars hidden, restored when left.
    DisposableEffect(fullscreen) {
        val activity = context as? Activity
        val controller = activity?.let { WindowInsetsControllerCompat(it.window, it.window.decorView) }
        if (activity != null) {
            runCatching {
                activity.requestedOrientation = if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            if (fullscreen) {
                controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller?.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (fullscreen && activity != null) {
                runCatching { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val playhead = rememberPlayhead(state.playing, track?.id, smooth = true)
    val duration = state.durationMs.takeIf { it > 0 } ?: (track?.durationSec ?: 0L) * 1000
    var controlsVisible by remember(track?.id) { mutableStateOf(true) }
    LaunchedEffect(state.playing, controlsVisible, track?.id) {
        if (state.playing && controlsVisible) {
            delay(3400)
            controlsVisible = false
        }
    }

    if (inPip) {
        Box(Modifier.fillMaxSize().blockTaps().background(Color.Black)) {
            VideoSurface(exo, Modifier.fillMaxSize())
        }
        return
    }

    val favorite = track != null && library.favorites.any { it.id == track.id }
    val channelName = meta?.channelName?.takeIf { it.isNotBlank() } ?: track?.artist.orEmpty()
    val channelUrl = meta?.channelUrl?.takeIf { it.isNotBlank() } ?: track?.channelUrl.orEmpty()
    val channelAvatar = meta?.channelAvatar ?: track?.thumbnail
    val viewsLine = buildViewsLine(meta, track)

    if (fullscreen) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxSize()) {
            VideoStage(
                exo = exo,
                playing = state.playing,
                controlsVisible = controlsVisible,
                fullscreen = true,
                playhead = playhead,
                duration = duration,
                onToggleControls = { controlsVisible = !controlsVisible },
                onClose = { fullscreen = false },
                onTogglePlay = { PlaybackManager.playPause(context) },
                onSeekBy = { delta -> PlaybackManager.seekToPosition((playhead.ms + delta).coerceAtLeast(0L)) },
                onSeek = { PlaybackManager.seekToPosition(it) },
                onToggleFullscreen = { fullscreen = false },
                onOpenPlayer = {
                    fullscreen = false
                    PlaybackManager.setVideoMode(context, false)
                    onOpenPlayer()
                },
                onPip = { enterPip(context) },
                qualityLabel = StreamResolver.VideoQuality.inlineLabel(inlineQuality),
                onQuality = { qualityOpen = true }
            )
            }
            if (qualityOpen) {
                QualitySheet(
                    selected = inlineQuality,
                    available = runCatching { StreamResolver.availableHeights(track?.id.orEmpty()) }.getOrDefault(emptyList()),
                    onPick = { cap ->
                        StreamResolver.setInlineCap(cap)
                        inlineQuality = StreamResolver.VideoQuality.inlineCap
                        qualityOpen = false
                        PlaybackManager.applyVideoQuality(context)
                    },
                    onDismiss = { qualityOpen = false }
                )
            }
        }
        return
    }

    Box(
        Modifier
            .fillMaxSize()
            .blockTaps()
            .background(Velo.Bg)
            .graphicsLayer { translationY = dragY }
    ) {
        Column(Modifier.fillMaxSize()) {
            // The 16:9 picture runs edge to edge at the top, under the status bar like
            // YouTube's own watch screen.
            // v2.15.35: dragging the picture downward folds the player to the mini bar. The
            // vertical draggable sits on the picture area only; taps, the seek bar and the
            // keys inside keep their own horizontal/tap gestures.
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .draggable(
                        state = rememberDraggableState { dy ->
                            dragY = (dragY + dy).coerceAtLeast(0f)
                        },
                        orientation = Orientation.Vertical,
                        onDragStopped = { velocity ->
                            val collapse = VideoSheetRule.collapseOnRelease(
                                dragPx = dragY,
                                velocityPxPerSec = velocity,
                                thresholdPx = VideoSheetRule.thresholdPx(density.density),
                                minVelocityPxPerSec = VideoSheetRule.minVelocityPx(density.density)
                            )
                            dragY = 0f
                            if (collapse) onClose()
                        }
                    )
            ) {
                VideoStage(
                    exo = exo,
                    playing = state.playing,
                    controlsVisible = controlsVisible,
                    fullscreen = false,
                    playhead = playhead,
                    duration = duration,
                    onToggleControls = { controlsVisible = !controlsVisible },
                    onClose = onClose,
                    onTogglePlay = { PlaybackManager.playPause(context) },
                    onSeekBy = { delta -> PlaybackManager.seekToPosition((playhead.ms + delta).coerceAtLeast(0L)) },
                    onSeek = { PlaybackManager.seekToPosition(it) },
                    onToggleFullscreen = { fullscreen = true },
                    onOpenPlayer = {
                        PlaybackManager.setVideoMode(context, false)
                        onOpenPlayer()
                    },
                    onPip = { enterPip(context) },
                    qualityLabel = StreamResolver.VideoQuality.inlineLabel(inlineQuality),
                    onQuality = { qualityOpen = true }
                )
                // v2.15.17 (Y3): the error or notice sits on the stage itself, so a video
                // that does not start says why without scrolling the list below it. It used
                // to be an item under the chips, where it was never seen.
                val banner = state.error ?: state.notice
                if (banner != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Velo.Bg.copy(alpha = 0.90f))
                    ) {
                        NoticeBar(banner) {
                            if (state.error != null) PlaybackManager.clearError()
                            else PlaybackManager.clearNotice()
                        }
                    }
                }
            }

            // The queue snapshot: one immutable list read for the whole list (no index
            // crash when the queue shrinks while it is drawn).
            val queueSnapshot = state.queue
            val currentIndex = state.index.coerceIn(0, (queueSnapshot.size - 1).coerceAtLeast(0))
            val recs = queueSnapshot.filterIndexed { index, t -> index != currentIndex && t.id != track?.id }
            val recIndices = queueSnapshot.indices.filter { it != currentIndex && queueSnapshot[it].id != track?.id }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                item(key = "info") {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                        Text(
                            track?.title.orEmpty().ifBlank { "영상" },
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 23.sp),
                            color = Velo.Text,
                            fontWeight = FontWeight.Bold,
                            maxLines = if (expanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { expanded = !expanded }
                        )
                        if (viewsLine.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                viewsLine,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                                color = Velo.Muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (expanded) {
                            val description = meta?.description.orEmpty()
                            if (description.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    description,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp),
                                    color = Velo.Muted,
                                    maxLines = 60,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Velo.Surface)
                                        .padding(12.dp)
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "설명 접기",
                                style = MaterialTheme.typography.labelMedium,
                                color = Velo.Muted2,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { expanded = false }
                                    .padding(vertical = 6.dp)
                            )
                        } else {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "더보기",
                                style = MaterialTheme.typography.labelMedium,
                                color = Velo.Muted2,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { expanded = true }
                                    .padding(vertical = 5.dp)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }

                item(key = "channel") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = channelName.isNotBlank()) {
                                onOpenChannel(channelUrl, channelName)
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtImage(channelAvatar, Modifier.size(38.dp), corner = 19.dp, iconSize = 18.dp)
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                channelName.ifBlank { "채널" },
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                                color = Velo.Text,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subs = meta?.subscriberText.orEmpty()
                            if (subs.isNotBlank()) {
                                Text(
                                    subs,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                                    color = Velo.Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(Velo.Surface)
                                .padding(horizontal = 13.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("채널", style = MaterialTheme.typography.labelLarge, color = Velo.Text)
                            Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(15.dp))
                        }
                    }
                }

                item(key = "chips") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WatchChip(
                            icon = VeloIcons.Heart,
                            label = "좋아요",
                            filled = favorite
                        ) { track?.let(onToggleFavorite) }
                        WatchChip(VeloIcons.Plus, "담기", false) { track?.let(onAddToPlaylist) }
                        WatchChip(VeloIcons.Comment, "댓글", false) {
                            if (track != null) commentsOpen = true
                        }
                        WatchChip(VeloIcons.Share, "공유", false) { shareVideo(context, track) }
                        WatchChip(VeloIcons.Headphones, "오디오로 듣기", false) {
                            PlaybackManager.setVideoMode(context, false)
                            onOpenPlayer()
                        }
                        WatchChip(VeloIcons.Download, "MP3", false) { save(ExportFormat.MP3) }
                        WatchChip(VeloIcons.Video, "MP4", false) { save(ExportFormat.MP4) }
                        WatchChip(VeloIcons.More, "더보기", false) { track?.let(onTrackMore) }
                    }
                }

                item(key = "next-header") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "다음 동영상",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                            color = Velo.Text,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.weight(1f))
                        if (relatedLoading) {
                            CircularProgressIndicator(
                                color = Velo.Muted2,
                                strokeWidth = 1.6.dp,
                                modifier = Modifier.size(14.dp)
                            )
                        } else if (recs.isNotEmpty()) {
                            Text(
                                "${recs.size}개",
                                style = MaterialTheme.typography.labelMedium,
                                color = Velo.Muted2
                            )
                        }
                    }
                }

                if (recs.isEmpty()) {
                    item(key = "next-empty") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(
                                if (relatedLoading) "이 영상과 이어지는 다음 동영상을 찾는 중"
                                else "추천 동영상을 가져오지 못했습니다",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Velo.Muted
                            )
                            if (!relatedLoading) {
                                Text(
                                    "다시 불러오기",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Velo.Text,
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .clip(CircleShape)
                                        .background(Velo.Surface)
                                        .clickable {
                                        val id = track?.id ?: return@clickable
                                        if (id.isNotBlank()) reloadKey++
                                    }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

                itemsIndexed(recs, key = { _, item -> "rec-" + item.id }) { position, item ->
                    val queueIndex = recIndices.getOrNull(position) ?: -1
                    NextVideoCard(
                        item = item,
                        onClick = {
                            if (queueIndex >= 0) PlaybackManager.seekTo(queueIndex)
                        },
                        onMore = { onTrackMore(item) }
                    )
                }
            }
        }
    }

    if (qualityOpen) {
        QualitySheet(
            selected = inlineQuality,
            available = runCatching { StreamResolver.availableHeights(track?.id.orEmpty()) }.getOrDefault(emptyList()),
            onPick = { cap ->
                StreamResolver.setInlineCap(cap)
                inlineQuality = StreamResolver.VideoQuality.inlineCap
                qualityOpen = false
                PlaybackManager.applyVideoQuality(context)
            },
            onDismiss = { qualityOpen = false }
        )
    }

    if (commentsOpen && track != null) {
        CommentsSheet(track = track, onDismiss = { commentsOpen = false })
    }
}

/** v2.15.35: the watch screen's quality panel - an in-tree sheet, no dialog popup. */
@Composable
private fun QualitySheet(
    selected: Int?,
    available: List<Int>,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf<Pair<String, Int?>>(
        "자동" to null,
        "1080p" to 1080,
        "720p" to 720,
        "480p" to 480,
        "360p" to 360
    )
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(onClick = onDismiss)
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Velo.Surface)
                .clickable { }
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "영상 화질",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text,
                    modifier = Modifier.weight(1f)
                )
                if (available.isNotEmpty()) {
                    Text(
                        "제공 " + available.joinToString(" · ") { "${it}p" },
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            options.forEach { (label, cap) ->
                val active = (cap ?: 0) == (selected ?: 0)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) Velo.wash(0.08f) else Color.Transparent)
                        .clickable { onPick(cap) }
                        .padding(horizontal = 10.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (active) Velo.Text else Velo.Muted,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                    if (active) {
                        Icon(VeloIcons.Check, null, tint = Velo.Accent, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** "조회수 12만회 · 3개월 전" from the watch page, or a count built from the row's own numbers. */
fun buildViewsLine(meta: WatchMeta?, track: Track?): String {
    if (meta != null && (meta.viewsText.isNotBlank() || meta.dateText.isNotBlank())) {
        return listOf(meta.viewsText, meta.dateText).filter { it.isNotBlank() }.joinToString(" · ")
    }
    val views = track?.views ?: 0L
    if (views > 0L) return "조회수 " + YouTubeSource.formatCount(views) + "회"
    return ""
}

private fun shareVideo(context: Context, track: Track?) {
    val item = track ?: return
    val url = "https://www.youtube.com/watch?v=${item.id}"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, item.title)
        putExtra(Intent.EXTRA_TEXT, if (item.title.isBlank()) url else "${item.title}\n$url")
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "동영상 공유").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * The 16:9 picture with the YouTube control layer. Used both in the page and in fullscreen.
 */
@Composable
private fun VideoStage(
    exo: androidx.media3.common.Player?,
    playing: Boolean,
    controlsVisible: Boolean,
    fullscreen: Boolean,
    playhead: Playhead,
    duration: Long,
    onToggleControls: () -> Unit,
    onClose: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeek: (Long) -> Unit,
    onToggleFullscreen: () -> Unit,
    onOpenPlayer: () -> Unit,
    onPip: () -> Unit,
    qualityLabel: String = "자동",
    onQuality: () -> Unit = {}
) {
    Box(
        Modifier
            .fillMaxWidth()
            .then(if (fullscreen) Modifier.fillMaxSize() else Modifier.aspectRatio(16f / 9f))
            .background(Color.Black)
            .clickable(onClick = onToggleControls)
    ) {
        VideoSurface(exo, Modifier.fillMaxSize())
        if (exo == null) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.align(Alignment.Center).size(26.dp)
            )
        }

        val controlsAlpha by animateFloatAsState(
            targetValue = if (controlsVisible) 1f else 0f,
            animationSpec = tween(200),
            label = "watchControls"
        )
        if (controlsAlpha > 0.01f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = controlsAlpha }
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.46f),
                            0.35f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.56f)
                        )
                    )
            ) {
                // Top key row: close, title, pip.
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .then(if (fullscreen) Modifier.padding(horizontal = 8.dp) else Modifier.statusBarsPadding().padding(horizontal = 4.dp)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WatchKey(VeloIcons.ChevronDown, "닫기", onClose)
                    Spacer(Modifier.weight(1f))
                    WatchKey(VeloIcons.Pip, "작은 화면", onPip)
                    if (fullscreen) {
                        WatchKey(VeloIcons.Headphones, "오디오로 듣기", onOpenPlayer)
                    }
                }

                // Centre transport: 10s back, play/pause, 10s forward.
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    WatchKey(VeloIcons.Replay10, "10초 뒤로", { onSeekBy(-10_000L) }, big = true)
                    Spacer(Modifier.width(26.dp))
                    Box(
                        Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.38f))
                            .clickable(onClick = onTogglePlay),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (playing) VeloIcons.Pause else VeloIcons.Play,
                            contentDescription = if (playing) "일시정지" else "재생",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(Modifier.width(26.dp))
                    WatchKey(VeloIcons.Forward10, "10초 앞으로", { onSeekBy(10_000L) }, big = true)
                }

                // Bottom: the red seek line, its times, fullscreen and audio keys.
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    VeloSeekBar(
                        position = { playhead.ms },
                        duration = duration,
                        onSeek = onSeek,
                        activeColor = YouTubeRed,
                        inactiveColor = Color.White.copy(alpha = 0.32f),
                        restHeight = 3.dp,
                        activeHeight = 5.dp,
                        showThumb = true,
                        thumbSize = 12.dp
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 0.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            formatTime(playhead.second),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.92f)
                        )
                        Text(
                            " / " + formatTime(duration),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.62f)
                        )
                        Spacer(Modifier.weight(1f))
                        // v2.15.35: in-player quality picker (자동 · 1080p · 720p · 480p · 360p)
                        Box(
                            Modifier
                                .height(30.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.16f))
                                .clickable(onClick = onQuality)
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "화질 · $qualityLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                        WatchKey(VeloIcons.Headphones, "오디오로 듣기", onOpenPlayer, size = 34.dp)
                        WatchKey(
                            if (fullscreen) VeloIcons.FullscreenExit else VeloIcons.Fullscreen,
                            if (fullscreen) "전체화면 끄기" else "전체화면",
                            onToggleFullscreen,
                            size = 34.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 42.dp,
    big: Boolean = false
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(if (big) 32.dp else 21.dp)
        )
    }
}

/** A YouTube-style pill action under the title (v2.15.14). Every one is a real action. */
@Composable
private fun WatchChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    filled: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (filled) Velo.Text else Velo.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (filled) Velo.Bg else Velo.Text,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (filled) Velo.Bg else Velo.Text,
            maxLines = 1
        )
    }
}

/** One algorithm recommendation as YouTube's mobile feed card: 16:9 still, then title + meta. */
@Composable
private fun NextVideoCard(item: Track, onClick: () -> Unit, onMore: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .pressScale(onClick = onClick, scale = 0.99f)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Velo.Surface2)
        ) {
            ArtImage(item.thumbnail, Modifier.fillMaxSize(), corner = 12.dp, iconSize = 30.dp)
            if (item.durationSec > 0) {
                Text(
                    formatTime(item.durationSec * 1000L),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.76f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.5.sp, lineHeight = 20.sp),
                    color = Velo.Text,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val sub = listOfNotNull(
                    item.sourceChannel?.takeIf { it.isNotBlank() } ?: item.artist.takeIf { it.isNotBlank() },
                    if (item.views > 0L) "조회수 " + YouTubeSource.formatCount(item.views) + "회" else null
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                        color = Velo.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconAction(VeloIcons.More, "더보기", onMore, size = 18.dp, tint = Velo.Muted2)
        }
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

fun enterPip(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val activity = context as? Activity ?: return
    val params = PictureInPictureParams.Builder()
        .setAspectRatio(Rational(16, 9))
        .build()
    runCatching { activity.enterPictureInPictureMode(params) }
}
