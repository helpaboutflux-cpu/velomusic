package com.velomusic.app.ui

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.KoreanWeekdays
import com.velomusic.app.data.ListenCount
import com.velomusic.app.data.ListenSource
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.Listening
import com.velomusic.app.data.ListeningStats
import com.velomusic.app.data.TasteProfile
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.launch

private const val PAGE_MS = 7000L

/**
 * The recap: the same numbers as the statistics page, told as a story with sound.
 *
 * Each page opens with its own song — the number one track, the favourite artist's most
 * played song, the fifth place row of the top five — so the story is heard as well as read.
 * The album cover floats and turns slowly, the numbers count up, the bars fill, and the
 * backdrop morphs into the colours of the page's artwork. The player's own queue is put
 * back when the story closes.
 */
@Composable
fun RecapScreen(vm: MainViewModel, onBack: () -> Unit) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val stats = remember(library.playEvents) { Listening.aggregate(library.playEvents) }
    val context = LocalContext.current

    if (stats.isEmpty) {
        Box(Modifier.fillMaxSize().background(Color(0xFF07060B))) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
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
                    "곡을 조금 더 들으면 실제 기록으로 Recap이 만들어집니다",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.6f)
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    "닫기",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.Black,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(onClick = onBack)
                        .padding(horizontal = 22.dp, vertical = 11.dp)
                )
            }
        }
        return
    }

    val pages = remember(stats, library.favorites) { recapPages(stats, library) }
    val pager = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val progress = remember(pager.currentPage) { Animatable(0f) }
    var muted by remember { mutableStateOf(false) }
    val storyScope = rememberCoroutineScope()

    // A catalog row (an Apple/YouTube-Music entry) has no stream of its own: it has to be
    // matched to a YouTube track before anything can play. The recap asks the same lookup
    // the rest of the app uses, and only then hands the song to the player.
    suspend fun playRecapTrack(track: Track?) {
        val row = track ?: return
        val resolved = if (row.needsMatch) {
            runCatching { vm.resolveForPlayback(row) }.getOrNull() ?: return
        } else row
        if (resolved.needsMatch || resolved.id.isBlank()) return
        RecapAudio.playTrack(context, resolved)
    }
    val resolveTrack: suspend (Track) -> Track = { row ->
        if (row.needsMatch) runCatching { vm.resolveForPlayback(row) }.getOrDefault(row) else row
    }

    // The story has its own sound; the queue that was playing waits for it and comes back.
    DisposableEffect(Unit) {
        RecapAudio.begin(context)
        onDispose { RecapAudio.finish(context) }
    }

    LaunchedEffect(pager.currentPage) {
        val page = pages.getOrNull(pager.currentPage)
        if (!muted) playRecapTrack(page?.track)
        progress.snapTo(0f)
        progress.animateTo(1f, tween((PAGE_MS).toInt(), easing = LinearEasing))
        if (pager.currentPage < pages.lastIndex) {
            pager.animateScrollToPage(pager.currentPage + 1)
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF07060B))) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { index ->
            val page = pages[index]
            val palette = rememberArtworkPalette(page.art)
            val here = index == pager.currentPage
            RecapPageView(
                page = page,
                palette = palette,
                active = here,
                onBackTap = {
                    if (index > 0) storyScope.launch { pager.animateScrollToPage(index - 1) }
                },
                onForwardTap = {
                    if (index < pages.lastIndex) storyScope.launch { pager.animateScrollToPage(index + 1) }
                    else onBack()
                },
                onPlayRow = { row ->
                    // A row is a song to hear now, never a reason to move the story on.
                    storyScope.launch {
                        val resolved = resolveTrack(row)
                        if (!resolved.needsMatch && resolved.id.isNotBlank()) {
                            RecapAudio.playTrack(context, resolved)
                        }
                    }
                }
            )
        }

        // Story segments.
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            pages.indices.forEach { index ->
                val fill = when {
                    index < pager.currentPage -> 1f
                    index == pager.currentPage -> progress.value
                    else -> 0f
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.24f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(fill)
                            .height(2.5.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                }
            }
        }

        Row(
            Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 18.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "VeloMusic Recap",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.42f)
            )
        }

        Row(
            Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(end = 14.dp, top = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .clickable {
                        muted = !muted
                        if (muted) RecapAudio.pause() else RecapAudio.resume(context)
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (muted) VeloIcons.Pause else VeloIcons.Play,
                    contentDescription = if (muted) "소리 끄기" else "소리 켜기",
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(15.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "닫기",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.82f),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .clickable(onClick = onBack)
                    .padding(horizontal = 13.dp, vertical = 7.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Pages
// ---------------------------------------------------------------------------

private data class RecapRow(
    val rank: String,
    val title: String,
    val subtitle: String,
    val art: String?,
    val track: Track?
)

private data class RecapPage(
    val eyebrow: String,
    val headline: String,
    /** A number that counts up, when the page is about a number. */
    val countTo: Long? = null,
    val countSuffix: String = "",
    val big: String = "",
    val detail: String = "",
    val art: String? = null,
    val artGrid: List<String?> = emptyList(),
    val rows: List<RecapRow> = emptyList(),
    /** The song this page plays when it opens. */
    val track: Track? = null,
    /** A progress ring for the completion page. */
    val fraction: Float? = null
)

private fun recapPages(stats: ListeningStats, library: LibraryState): List<RecapPage> {
    fun trackOf(row: ListenCount?): Track? {
        row ?: return null
        if (row.trackId.isBlank()) return null
        library.recent.firstOrNull { it.id == row.trackId }?.let { return it }
        library.favorites.firstOrNull { it.id == row.trackId }?.let { return it }
        // A row heard before it was saved anywhere: its id is enough to play it.
        if (row.trackId.length == 11) {
            return Track(
                id = row.trackId,
                title = row.name,
                artist = row.artist,
                thumbnail = row.thumbnail
            )
        }
        return null
    }

    val topTrack = stats.topTracks.firstOrNull()
    val topArtist = stats.topArtists.firstOrNull()
    val artistTrack = trackOf(
        topArtist?.let { artist ->
            stats.topTracks.firstOrNull { it.artist == artist.name } ?: topTrack
        }
    )

    val pages = ArrayList<RecapPage>()
    pages.add(
        RecapPage(
            eyebrow = "지금까지",
            headline = "음악과 함께한 시간",
            countTo = stats.totalMinutes,
            countSuffix = "분",
            big = Listening.durationLabel(stats.totalMs),
            detail = "${stats.plays}번 재생 · ${stats.trackCount}곡을 들었습니다",
            art = topTrack?.thumbnail,
            track = trackOf(topTrack),
            fraction = stats.completionRate.takeIf { it > 0f }
        )
    )
    topArtist?.let { artist ->
        pages.add(
            RecapPage(
                eyebrow = "최고의 아티스트",
                headline = "가장 많이 들은 아티스트",
                big = artist.name,
                detail = "${Listening.durationLabel(artist.ms)} · ${artist.count}회",
                art = artist.thumbnail,
                track = artistTrack
            )
        )
    }
    topTrack?.let { track ->
        pages.add(
            RecapPage(
                eyebrow = "최고의 곡",
                headline = "가장 많이 들은 곡",
                big = track.name,
                detail = listOfNotNull(
                    track.artist.takeIf { it.isNotBlank() },
                    Listening.durationLabel(track.ms),
                    "${track.count}회"
                ).joinToString(" · "),
                art = track.thumbnail,
                track = trackOf(track)
            )
        )
    }
    if (stats.topHourStart >= 0) {
        pages.add(
            RecapPage(
                eyebrow = "가장 많이 들은 시간",
                headline = "이 시간에 가장 자주",
                big = Listening.hourLabel(stats.topHourStart),
                detail = "${stats.timeOfDayLabel()}에 가장 많이 들었습니다",
                art = artistTrack?.thumbnail ?: topArtist?.thumbnail,
                track = artistTrack ?: trackOf(topTrack)
            )
        )
    }
    if (stats.topWeekday in 0..6) {
        pages.add(
            RecapPage(
                eyebrow = "가장 많이 들은 요일",
                headline = "그리고 이 요일에,",
                big = KoreanWeekdays[stats.topWeekday],
                detail = "이 요일에 가장 오래 음악을 들었습니다",
                art = topArtist?.thumbnail,
                track = artistTrack
            )
        )
    }
    if (stats.topTracks.size >= 2) {
        val rows = stats.topTracks.take(5).mapIndexed { index, item ->
            RecapRow(
                rank = "${index + 1}",
                title = item.name,
                subtitle = listOfNotNull(
                    item.artist.takeIf { it.isNotBlank() },
                    "${item.count}회"
                ).joinToString(" · "),
                art = item.thumbnail,
                track = trackOf(item)
            )
        }
        pages.add(
            RecapPage(
                eyebrow = "TOP 5",
                headline = "이번 기록의 다섯 곡",
                big = "",
                detail = "항목을 누르면 그 곡이 재생됩니다",
                art = topTrack?.thumbnail,
                rows = rows,
                track = trackOf(topTrack)
            )
        )
    }
    if (stats.longestStreak > 1) {
        pages.add(
            RecapPage(
                eyebrow = "꾸준함",
                headline = "가장 길게 이어진 청취",
                countTo = stats.longestStreak.toLong(),
                countSuffix = "일",
                big = "${stats.longestStreak}일 연속",
                detail = "지금 ${stats.currentStreak}일째 이어지는 중입니다",
                art = topArtist?.thumbnail,
                track = artistTrack
            )
        )
    }
    val grid = stats.topTracks.mapNotNull { it.thumbnail }
    if (grid.size >= 3) {
        pages.add(
            RecapPage(
                eyebrow = "이번 기록의 표지",
                headline = "자주 들은 앨범",
                big = "",
                detail = "가장 많이 들은 순서",
                artGrid = grid.take(9),
                track = trackOf(stats.topTracks.getOrNull(1) ?: topTrack)
            )
        )
    }
    pages.add(
        RecapPage(
            eyebrow = "요약",
            headline = "이만큼 들었어요",
            countTo = stats.totalMinutes,
            countSuffix = "분",
            big = Listening.durationLabel(stats.totalMs),
            detail = "${stats.distinctDays}일 동안 · ${stats.artistCount}명의 아티스트 · ${stats.trackCount}곡",
            art = stats.topTracks.getOrNull(1)?.thumbnail ?: topTrack?.thumbnail,
            track = trackOf(stats.topTracks.getOrNull(1) ?: topTrack)
        )
    )
    return pages
}

@Composable
private fun RecapPageView(
    page: RecapPage,
    palette: ArtworkPalette,
    active: Boolean,
    onBackTap: () -> Unit,
    onForwardTap: () -> Unit,
    onPlayRow: (Track) -> Unit
) {
    // The backdrop morphs into the artwork's colours each time a page arrives.
    val top by androidx.compose.animation.animateColorAsState(
        if (active) palette.top else Color(0xFF07060B),
        tween(900),
        label = "recapTop"
    )
    val mid by androidx.compose.animation.animateColorAsState(
        if (active) palette.mid else Color(0xFF07060B),
        tween(900),
        label = "recapMid"
    )
    val accent by androidx.compose.animation.animateColorAsState(
        if (active) palette.accent else Color.Transparent,
        tween(900),
        label = "recapAccent"
    )

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0f to top, 0.48f to mid, 1f to Color(0xFF07060B)))
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.34f), Color.Transparent)))
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.16f)))

        // The story's tap zones sit UNDER the page: back on the left third, forward on the
        // rest. Because a row's own clickable is drawn above them, tapping a song plays it
        // instead of turning the page - the overlay used to be on top and swallowed every
        // touch, which is why cards never played.
        Row(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(active) {
                        detectTapGestures { onBackTap() }
                    }
            )
            Box(
                Modifier
                    .weight(2f)
                    .fillMaxHeight()
                    .pointerInput(active) {
                        detectTapGestures { onForwardTap() }
                    }
            )
        }

        AnimatedContent(
            targetState = active,
            transitionSpec = {
                (fadeIn(tween(520)) + slideInVertically(tween(620, easing = FastOutSlowInEasing)) { it / 9 })
                    .togetherWith(fadeOut(tween(260)) + slideOutVertically(tween(360)) { -it / 12 })
            },
            label = "recapActive"
        ) { shown ->
            if (!shown) {
                Box(Modifier.fillMaxSize())
                return@AnimatedContent
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 26.dp)
                    .padding(top = 48.dp, bottom = 64.dp)
            ) {
                if (page.art != null) {
                    FloatingCover(page.art, palette)
                    Spacer(Modifier.height(20.dp))
                }
                Text(page.eyebrow, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.72f))
                Spacer(Modifier.height(6.dp))
                Text(
                    page.headline,
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 25.sp, lineHeight = 31.sp),
                    color = Color.White.copy(alpha = 0.86f),
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(10.dp))
                if (page.countTo != null) {
                    CountUp(page.countTo, page.countSuffix)
                } else if (page.big.isNotBlank()) {
                    Text(
                        page.big,
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = if (page.big.length > 14) 38.sp else 52.sp,
                            lineHeight = if (page.big.length > 14) 44.sp else 58.sp,
                            letterSpacing = (-1.2).sp
                        ),
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (page.detail.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(page.detail, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.66f))
                }
                if (page.fraction != null) {
                    Spacer(Modifier.height(14.dp))
                    FillBar(page.fraction)
                }
                if (page.rows.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    page.rows.forEachIndexed { index, row ->
                        RecapRowView(row, index) { track -> onPlayRow(track) }
                    }
                }
                if (page.artGrid.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    CoverGrid(page.artGrid, palette)
                }
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FloatingCover(art: String, palette: ArtworkPalette) {
    val transition = rememberInfiniteTransition(label = "cover")
    val float by transition.animateFloat(
        initialValue = -7f,
        targetValue = 7f,
        animationSpec = infiniteRepeatable(tween(5200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "float"
    )
    val turn by transition.animateFloat(
        initialValue = -1.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(7400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "turn"
    )
    val breathe by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.045f,
        animationSpec = infiniteRepeatable(tween(6100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe"
    )
    val enter = remember { Animatable(0f) }
    LaunchedEffect(art) {
        enter.snapTo(0f)
        enter.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 220f))
    }
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = float * enter.value
                rotationZ = turn
                scaleX = (0.82f + 0.18f * enter.value) * breathe
                scaleY = (0.82f + 0.18f * enter.value) * breathe
                alpha = enter.value
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(150.dp)
                .background(
                    Brush.radialGradient(
                        listOf(palette.accent.copy(alpha = 0.45f), Color.Transparent)
                    )
                )
        )
        ArtImage(art, Modifier.size(132.dp), corner = 22.dp, iconSize = 40.dp)
    }
}

@Composable
private fun CountUp(value: Long, suffix: String) {
    val animated by animateIntAsState(
        targetValue = value.toInt().coerceAtLeast(0),
        animationSpec = tween(1500, easing = FastOutSlowInEasing),
        label = "count"
    )
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            animated.toString(),
            style = MaterialTheme.typography.displayMedium.copy(fontSize = 60.sp, lineHeight = 66.sp),
            color = Color.White,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            suffix,
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White.copy(alpha = 0.72f),
            modifier = Modifier.padding(start = 6.dp, bottom = 10.dp)
        )
    }
}

@Composable
private fun FillBar(fraction: Float) {
    val width by androidx.compose.animation.core.animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(1400, easing = FastOutSlowInEasing),
        label = "fill"
    )
    Column {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))) {
            Box(
                Modifier
                    .fillMaxWidth(width)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "완청 ${(width * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.6f)
        )
    }
}

@Composable
private fun RecapRowView(row: RecapRow, index: Int, onPlay: (Track) -> Unit) {
    val rowContext = LocalContext.current
    val enter = remember { Animatable(0f) }
    LaunchedEffect(row) {
        enter.snapTo(0f)
        kotlinx.coroutines.delay(90L * index)
        enter.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationX = (1f - enter.value) * 60f
                alpha = enter.value
            }
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = row.track != null) {
                row.track?.let(onPlay)
            }
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            row.rank,
            style = MaterialTheme.typography.titleLarge,
            color = Color.White.copy(alpha = 0.45f),
            modifier = Modifier.width(28.dp)
        )
        ArtImage(row.art, Modifier.size(44.dp), corner = 10.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                row.title,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.94f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                row.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (row.track != null) {
            Icon(
                VeloIcons.Play,
                contentDescription = "재생",
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun CoverGrid(grid: List<String?>, palette: ArtworkPalette) {
    val enter = remember { Animatable(0f) }
    LaunchedEffect(grid) {
        enter.snapTo(0f)
        enter.animateTo(1f, tween(760, easing = FastOutSlowInEasing))
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.graphicsLayer {
            scaleX = 0.94f + 0.06f * enter.value
            scaleY = 0.94f + 0.06f * enter.value
            alpha = enter.value
        }
    ) {
        grid.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { url ->
                    ArtImage(url, Modifier.weight(1f).aspectRatio(1f), corner = 14.dp)
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Sound
// ---------------------------------------------------------------------------

/**
 * The recap's own audio. It remembers the queue that was playing before the story opened
 * and puts it back when the story closes, so browsing the recap never loses the song the
 * listener was in the middle of.
 */
private object RecapAudio {
    private var savedQueue: List<Track> = emptyList()
    private var savedIndex: Int = 0
    private var savedPosition: Long = 0L
    private var savedPlaying: Boolean = false
    private var savedTitle: String = ""
    private var started = false
    private var lastTrackId: String? = null

    fun begin(context: Context) {
        if (started) return
        val st = PlaybackManager.state.value
        savedQueue = st.queue
        savedIndex = st.index
        savedPosition = st.positionMs
        savedPlaying = st.playing
        savedTitle = st.queueTitle
        started = true
    }

    fun playTrack(context: Context, track: Track) {
        if (track.id == lastTrackId) return
        lastTrackId = track.id
        // The recap always speaks at full app volume: a player volume left at zero by an
        // earlier fade is the reason a page could open in silence.
        runCatching { PlaybackManager.controller()?.volume = 1f }
        runCatching {
            PlaybackManager.play(context, listOf(track), 0, "Recap", source = ListenSource.Recap)
        }
    }

    fun pause() {
        runCatching { PlaybackManager.controller()?.pause() }
    }

    fun resume(context: Context) {
        val id = lastTrackId ?: return
        runCatching {
            val c = PlaybackManager.controller()
            if (c != null) {
                c.volume = 1f
                if (c.currentMediaItem?.mediaId == id) {
                    c.play()
                } else {
                    // The page's song was never started (or was replaced): start it now.
                    val st = PlaybackManager.state.value
                    st.current?.let { PlaybackManager.playPause(context) }
                }
            }
        }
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
                source = ListenSource.Other
            )
            if (savedPosition > 0) PlaybackManager.seekToPosition(savedPosition)
            if (!savedPlaying) PlaybackManager.controller()?.pause()
        }
    }
}
