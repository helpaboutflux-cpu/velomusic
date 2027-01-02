package com.velomusic.app.moment

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.ArtImage
import com.velomusic.app.ui.FloatAnim
import com.velomusic.app.ui.LocalFlowSpeed
import com.velomusic.app.ui.VeloIcons
import com.velomusic.app.ui.VeloMark
import com.velomusic.app.ui.rememberArtworkPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Moment 2026: the year told as a story with sound.
 *
 * The screen follows the reference app's yearly story (Mochy Music, GPL-3.0 - see
 * THIRD-PARTY-NOTICES.md): one clock runs through every page, a tap glides to the next
 * beat, a press holds the story and offers the ways to keep it, a swipe down closes it, and
 * each page plays its own song from the year under it.
 */
@Composable
fun MomentScreen(vm: MainViewModel, onBack: () -> Unit) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val now = remember { System.currentTimeMillis() }
    val thisYear = remember(now) { YearMomentBuilder.yearOf(now) }
    val year = remember(library.playEvents, thisYear) {
        YearMomentBuilder.build(library.playEvents, thisYear)
    }
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    // The story paints edge to edge, so the system icons turn white while it is open.
    DisposableEffect(view) {
        val window = view.context.windowOf()
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            controller?.isAppearanceLightStatusBars = true
            controller?.isAppearanceLightNavigationBars = true
        }
    }

    if (year.isEmpty) {
        MomentEmpty(onBack)
        return
    }

    // Only the pages the year can tell: a year with no albums does not show an album page.
    val chapters = remember(year) {
        buildList {
            add(MomentChapter.INTRO)
            add(MomentChapter.MINUTES)
            if (year.topArtists.isNotEmpty()) add(MomentChapter.ARTIST)
            if (year.topArtists.size >= 2) add(MomentChapter.ARTIST_LIST)
            if (year.streak != null) add(MomentChapter.STREAK)
            if (year.topSongs.isNotEmpty()) {
                add(MomentChapter.SONGS)
                add(MomentChapter.TOP_SONG)
            }
            if (year.topAlbums.isNotEmpty()) {
                add(MomentChapter.ALBUM_INTRO)
                add(MomentChapter.TOP_ALBUM)
            }
            if (year.genres.isNotEmpty()) add(MomentChapter.GENRE)
            add(MomentChapter.OUTRO)
        }
    }
    val timeline = remember(chapters) { MomentTimeline(chapters) }
    val palette = rememberArtworkPalette(year.topSongs.firstOrNull()?.art)
    val pageProgress = remember { Animatable(0f) }
    var shareOpen by remember { mutableStateOf(false) }
    var sizeOpen by remember { mutableStateOf(false) }
    val saveLayer = rememberGraphicsLayer()
    val posterLayer = rememberGraphicsLayer()
    val receiptLayer = rememberGraphicsLayer()
    var message by remember { mutableStateOf<String?>(null) }
    var pull by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }

    // One clock for the whole story, stepped a frame at a time.
    LaunchedEffect(timeline) {
        var last = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (last != 0L) timeline.step(((nanos - last) / 1_000_000_000f).coerceAtMost(0.05f))
                last = nanos
            }
        }
    }

    // The page's own song, played under it and faded out as the next page comes.
    LaunchedEffect(timeline.currentIndex) {
        val track = highlightOf(year, timeline.currentChapter)
        MomentSoundtrack.play(context, track, fadeInMs = 900)
    }
    DisposableEffect(Unit) {
        MomentSoundtrack.begin(context)
        onDispose {
            MomentSoundtrack.finish(context)
            momentSheetVisible = false
        }
    }

    BackHandler(enabled = true) {
        if (shareOpen || sizeOpen) {
            shareOpen = false
            sizeOpen = false
            timeline.isShareOpen = false
            timeline.isSheetOpen = false
        } else {
            onBack()
        }
    }

    val pace = LocalFlowSpeed.current

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF07090F))
            .pointerInput(timeline) {
                detectTapGestures(
                    onTap = { offset ->
                        if (offset.x < size.width * 0.34f) timeline.tapPrevious() else timeline.tapNext()
                    },
                    onLongPress = {
                        if (timeline.isPaused) {
                            shareOpen = true
                            sizeOpen = true
                            timeline.isShareOpen = true
                            timeline.isSheetOpen = true
                        } else {
                            timeline.isPaused = true
                        }
                    }
                )
            }
            .draggable(
                state = rememberDraggableState { dy -> pull = pull.coerceAtLeast(0f) + dy },
                orientation = Orientation.Vertical,
                onDragStarted = { pull = 0f },
                onDragStopped = {
                    // A downward pull closes the story, the way every story is closed.
                    if (pull > 90f) onBack()
                    pull = 0f
                }
            )
    ) {
        val density = LocalDensity.current
        val mock = Mock(with(density) { maxWidth.toPx() }, with(density) { maxHeight.toPx() })

        // The backdrop drifts in the lead cover's own colours.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xFF10162E),
                        0.45f to Color(0xFF0B1020),
                        1f to Color(0xFF06080F)
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(palette.accent.copy(alpha = 0.34f), Color.Transparent)
                    )
                )
        )

        // Every page in its window of the clock, drawn through its own local seconds.
        val mounted = timeline.mountedRange()
        val first = mounted / 32
        val last = mounted % 32
        Box(
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    saveLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(saveLayer)
                }
        ) {
            for (index in first..last) {
                val start = timeline.startOf(index)
                val chapter = MomentChapter.entries.getOrNull(index) ?: continue
                if (index == 0 && timeline.storySeconds < start - MomentLeadSec) continue
                MoodPage(
                    pageIndex = index,
                    chapter = chapter,
                    timeline = timeline,
                    year = year,
                    mock = mock,
                    progress = pageProgress
                )
            }
        }

        // The poster and the receipt are drawn at their fixed sizes off-screen and recorded
        // the same way, so a save is the very picture the design shows, not a screenshot.
        Box(
            Modifier
                .size(width = 360.dp, height = 640.dp)
                .graphicsLayer { alpha = 0f; translationX = -4000f }
                .drawWithContent {
                    posterLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(posterLayer)
                }
        ) {
            MomentPoster(year)
        }
        Box(
            Modifier
                .width(320.dp)
                .graphicsLayer { alpha = 0f; translationX = -4000f }
                .drawWithContent {
                    receiptLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(receiptLayer)
                }
        ) {
            MomentReceipt(year)
        }

        // ---- the chrome: one bar per page, the label, and the way out -------------
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().height(3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                repeat(timeline.pages.size) { segment ->
                    val fill = when {
                        segment < timeline.currentIndex -> 1f
                        segment == timeline.currentIndex -> timeline.progressOf(segment)
                        else -> 0f
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.20f))
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(fill.coerceIn(0f, 1f))
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${year.year} · Moment",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    color = Color.White.copy(alpha = 0.92f),
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                if (timeline.isPaused) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable { timeline.togglePause() }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text("이어보기", color = Color.White, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        VeloIcons.Close,
                        contentDescription = "닫기",
                        tint = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            // A page's own name, quietly, at the foot: what is on screen and what comes next.
            Text(
                pageHint(timeline.currentChapter),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = Color.White.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
        }

        // ---- the sheet that keeps it ---------------------------------------------
        if (shareOpen || sizeOpen) {
            MomentKeepSheet(
                saving = false,
                title = momentTag(year.year) + " 남기기",
                message = message,
                onClose = {
                    shareOpen = false
                    sizeOpen = false
                    timeline.isShareOpen = false
                    timeline.isSheetOpen = false
                },
                onPhoto = {
                    scope.launch {
                        val ok = saveLayerPng(context, saveLayer, "VeloMusic-${momentTag(year.year).replace(" ", "")}-scene")
                        message = if (ok) "이 장면을 사진으로 저장했습니다" else "저장하지 못했습니다"
                    }
                },
                onPoster = {
                    scope.launch {
                        val ok = saveLayerPng(context, posterLayer, "VeloMusic-${momentTag(year.year).replace(" ", "")}-poster")
                        message = if (ok) "포스터를 갤러리에 저장했습니다" else "저장하지 못했습니다"
                    }
                },
                onReceipt = {
                    scope.launch {
                        val ok = saveLayerPng(context, receiptLayer, "VeloMusic-${momentTag(year.year).replace(" ", "")}-receipt")
                        message = if (ok) "감상 영수증을 갤러리에 저장했습니다" else "저장하지 못했습니다"
                    }
                },
                onVideo = {
                    scope.launch {
                        message = "영상을 만드는 중…"
                        val result = MomentFilmEncoder(context, year)
                            .render(MomentTrackOf(year)?.let { t -> vm.resolveForPlayback(t) })
                        message = result.message
                    }
                },
                onShare = {
                    scope.launch {
                        message = "공유할 이미지를 만드는 중…"
                        val ok = shareMomentImage(context, posterLayer, year)
                        message = if (ok) "공유 창을 열었습니다" else "공유할 이미지를 만들지 못했습니다"
                    }
                }
            )
        }
    }
}

/** The page's own clock and place, so its scene is drawn from the story's one number. */
@Composable
private fun MoodPage(
    pageIndex: Int,
    chapter: MomentChapter,
    timeline: MomentTimeline,
    year: YearMoment,
    mock: Mock,
    progress: FloatAnim
) {
    val start = timeline.startOf(pageIndex)
    // The page's own seconds: the story's clock, minus where this page begins.
    val seconds: () -> Float = { timeline.storySeconds - start }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        MomentChapterContent(
            chapter = chapter,
            previous = timeline.pages.getOrNull(pageIndex - 1),
            next = timeline.pages.getOrNull(pageIndex + 1),
            year = year,
            m = mock,
            seconds = seconds
        )
    }
}

private fun highlightOf(year: YearMoment, chapter: MomentChapter): Track? {
    val song = when (chapter) {
        MomentChapter.ARTIST, MomentChapter.ARTIST_LIST, MomentChapter.STREAK ->
            year.topArtists.firstOrNull()?.let { artist -> year.topSongs.firstOrNull { it.artist == artist.name } }
        else -> null
    } ?: year.topSongs.firstOrNull() ?: return null
    return YearMomentBuilder.trackOf(song)
}

private fun MomentTrackOf(year: YearMoment): Track? =
    year.topSongs.firstOrNull()?.let { YearMomentBuilder.trackOf(it) }

private fun pageHint(chapter: MomentChapter): String = when (chapter) {
    MomentChapter.INTRO -> "탭해서 다음, 꾹 눌러 잠시 멈추기 · 아래로 닫기"
    MomentChapter.MINUTES -> "올해의 시간"
    MomentChapter.ARTIST -> "가장 많이 들은 아티스트"
    MomentChapter.ARTIST_LIST -> "TOP 5 아티스트"
    MomentChapter.STREAK -> "가장 오래 사랑한 아티스트"
    MomentChapter.SONGS -> "올해의 노래들"
    MomentChapter.TOP_SONG -> "1위 곡"
    MomentChapter.ALBUM_INTRO -> "올해를 만든 앨범"
    MomentChapter.TOP_ALBUM -> "1위 앨범"
    MomentChapter.GENRE -> "가장 좋아한 장르"
    MomentChapter.OUTRO -> "다음 해에도"
}

/** The ways to keep the year, in one sheet: four saves and the share sheet. */
@Composable
private fun MomentKeepSheet(
    saving: Boolean,
    title: String,
    message: String?,
    onClose: () -> Unit,
    onPhoto: () -> Unit,
    onPoster: () -> Unit,
    onReceipt: () -> Unit,
    onVideo: () -> Unit,
    onShare: () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(onClick = onClose)
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(Color(0xFF12141C))
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp)
                .clickable { }
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f))
            )
            Spacer(Modifier.height(16.dp))
            Text(
                title,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                message ?: "사진과 영상은 갤러리에 저장됩니다",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 12.sp
            )
            Spacer(Modifier.height(16.dp))
            KeepRow(VeloIcons.Sparkle, "이 장면 사진으로 저장", "지금 보고 있는 장면 (PNG)") { if (!saving) onPhoto() }
            KeepRow(VeloIcons.Music, "포스터 저장", "1위 곡 · TOP 5 · 앨범 (PNG)") { if (!saving) onPoster() }
            KeepRow(VeloIcons.Chart, "감상 영수증 저장", "올 한 해 전체를 한 장에 (PNG)") { if (!saving) onReceipt() }
            KeepRow(VeloIcons.Video, "영상으로 저장", "16초 MP4 · 배경 음악 포함") { if (!saving) onVideo() }
            KeepRow(VeloIcons.Share, "공유하기", "Moment 이미지 파일로 공유") { onShare() }
            Spacer(Modifier.height(10.dp))
            Text(
                "닫기",
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 13.sp,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(CircleShape)
                    .clickable(onClick = onClose)
                    .padding(horizontal = 22.dp, vertical = 9.dp)
            )
        }
    }
}

@Composable
private fun KeepRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(VeloIcons.ChevronRight, null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun MomentEmpty(onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xFF0A0E1E))) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "아직 이야기가 없어요",
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "곡을 조금 더 들으면 올해의 Moment가 만들어집니다",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.6f),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Text(
                "닫기",
                style = MaterialTheme.typography.labelLarge,
                color = Color(0xFF0A0E1E),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            )
        }
    }
}

/** The window the activity's view lives in, through any context wrapper. */
private fun Context.windowOf(): android.view.Window? {
    var context: Context = this
    while (true) {
        if (context is android.app.Activity) return context.window
        context = (context as? android.content.ContextWrapper)?.baseContext ?: return null
    }
}

/** The year's words, the sentence that rides along with the shared picture. */
private fun momentShareBody(year: YearMoment): String {
    val top = year.topSongs.firstOrNull()
    val link = top?.id?.takeIf { it.isNotBlank() }?.let { "https://music.youtube.com/watch?v=$it" }
    return buildString {
        append("${year.year}년, 나는 ")
        append(YearMomentBuilder.number(year.minutes)).append("분을 들었어요")
        top?.let { append("\n1위는 ").append(it.title).append(" · ").append(it.artist) }
        year.topArtists.firstOrNull()?.let { append("\n가장 많이 들은 아티스트는 ").append(it.name) }
        if (link != null) append('\n').append(link)
        append("\n\nVeloMusic ").append(momentTag(year.year))
    }
}

/**
 * `공유하기` now shares the picture itself (v2.2.0): the Moment poster is painted into a PNG
 * in the app's own cache, handed to the phone through the existing FileProvider, and sent as
 * an image attachment with the year's sentence beside it. A text-only share read as a link
 * to nothing; the image is the Moment.
 */
private suspend fun shareMomentImage(
    context: Context,
    layer: androidx.compose.ui.graphics.layer.GraphicsLayer,
    year: YearMoment
): Boolean = runCatching {
    val bitmap = layer.toImageBitmap().asAndroidBitmap()
    val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val dir = java.io.File(context.cacheDir, "share").apply { mkdirs() }
        val target = java.io.File(dir, "VeloMusic-${momentTag(year.year).replace(" ", "")}-${System.currentTimeMillis()}.png")
        target.outputStream().use { out -> bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out) }
        target
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "VeloMusic " + momentTag(year.year))
        putExtra(Intent.EXTRA_TEXT, momentShareBody(year))
        clipData = ClipData.newRawUri("Moment", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(send, "공유하기").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    )
    true
}.getOrDefault(false)

/**
 * The story's own sound: each page plays its song from the year, and the queue that was
 * playing waits for the story and comes back when it closes.
 */
private object MomentSoundtrack {
    private var savedQueue: List<Track> = emptyList()
    private var savedIndex = 0
    private var savedPosition = 0L
    private var savedPlaying = false
    private var savedTitle = ""
    private var started = false
    private var lastTrackId: String? = null

    fun begin(context: Context) {
        if (started) return
        val state = PlaybackManager.state.value
        savedQueue = state.queue
        savedIndex = state.index
        savedPosition = state.positionMs
        savedPlaying = state.playing
        savedTitle = state.queueTitle
        started = true
    }

    suspend fun play(context: Context, track: Track?, fadeInMs: Int) {
        val t = track ?: return
        if (t.id == lastTrackId) return
        lastTrackId = t.id
        runCatching {
            PlaybackManager.controller()?.volume = 0f
            PlaybackManager.play(context, listOf(t), 0, "Moment", source = com.velomusic.app.data.ListenSource.Moment)
            // The page's song comes up under the words instead of starting at full voice.
            val steps = 12
            for (i in 1..steps) {
                val target = i.toFloat() / steps
                PlaybackManager.controller()?.volume = target
                delay((fadeInMs / steps).toLong())
            }
        }
    }

    /**
     * A new page takes the song over: the old one is faded out over a third of a second
     * and the next page's song starts under it.
     */
    suspend fun handOver(context: Context, track: Track?, fadeInMs: Int) {
        runCatching { PlaybackManager.controller()?.volume = 0.35f }
        play(context, track, fadeInMs)
    }

    fun finish(context: Context) {
        if (!started) return
        started = false
        lastTrackId = null
        runCatching {
            if (savedQueue.isEmpty()) {
                PlaybackManager.controller()?.pause()
                return
            }
            PlaybackManager.play(
                context,
                savedQueue,
                savedIndex.coerceIn(0, savedQueue.lastIndex),
                savedTitle,
                source = com.velomusic.app.data.ListenSource.Other
            )
            if (savedPosition > 0) PlaybackManager.seekToPosition(savedPosition)
            if (!savedPlaying) PlaybackManager.controller()?.pause()
            PlaybackManager.controller()?.volume = 1f
        }
    }
}

/** Whether the story's sheet is up, so the app's own overlays stay out of its way. */
internal var momentSheetVisible: Boolean = false
