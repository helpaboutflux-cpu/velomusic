package com.velomusic.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.KoreanWeekdays
import com.velomusic.app.data.ListenCount
import com.velomusic.app.data.ListenSource
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.Listening
import com.velomusic.app.data.ListeningStats
import com.velomusic.app.data.Monthly
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import java.util.Calendar

private const val MOMENT_PAGE_MS = 7_000L

/**
 * Moment: this month's listening, told as a story with sound.
 *
 * The screen follows the chosen design exactly: the five segments and the "2026년 12월 ·
 * Moment" line at the top, one quiet pill naming the page, the cover large in a rounded
 * card, the title at story size under it, and the song's own strip at the bottom with the
 * share key. A page advances on its own after seven seconds, or with an upward swipe; the
 * page's song starts with it and the queue that was playing is put back when the story
 * closes.
 *
 * Nothing here is laid out at a fixed height: the cover takes the room that is left and
 * stops being square when the screen is short, and every line is measured against the room
 * it has. That is what keeps the auto advance from cutting a title or a card - the old
 * screen pushed a fixed 132dp cover and fixed paddings into a Column that could not
 * shrink, so on a shorter screen the card and the words below it were clipped.
 */
@Composable
fun MomentScreen(vm: MainViewModel, onBack: () -> Unit) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val now = remember { System.currentTimeMillis() }
    val monthStart = remember(now) { Monthly.monthStart(now) }
    val monthEvents = remember(library.playEvents, monthStart) {
        library.playEvents.filter { it.startedAt >= monthStart }
    }
    val stats = remember(monthEvents) {
        val month = Listening.aggregate(monthEvents)
        // A month that has only just begun still has something to tell: the story falls
        // back to everything on the device instead of an empty screen.
        if (month.isEmpty) Listening.aggregate(library.playEvents) else month
    }
    val scope = rememberCoroutineScope()

    // The story paints to the very top and bottom edges of the screen, so the system icons
    // turn white while it is open (a light theme would otherwise draw dark ones on the
    // night background) and go back to the theme's own appearance when it closes.
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.windowOf()
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            controller?.isAppearanceLightStatusBars = !Velo.isDark
            controller?.isAppearanceLightNavigationBars = !Velo.isDark
        }
    }

    if (stats.isEmpty) {
        MomentEmpty(onBack)
        return
    }

    // The story is fixed the moment it opens. Its pages were rebuilt from the library before,
    // and every play the story itself wrote to that library rebuilt them again under the
    // listener - a new list, a new pager, a clock restarted on another page.
    val pages = remember { momentPages(stats, library) }
    val pager = rememberPagerState(pageCount = { pages.size })
    val progress = remember { Animatable(0f) }
    // The page whose segment is filling. A drag, a fling and the story's own move all end on
    // one whole page, so the segments always name the page that is on screen.
    val activePage = remember { mutableIntStateOf(0) }

    suspend fun playPage(track: Track?) {
        val row = track ?: return
        val resolved = if (row.needsMatch) {
            runCatching { vm.resolveForPlayback(row) }.getOrNull() ?: return
        } else row
        if (resolved.needsMatch || resolved.id.isBlank()) return
        MomentAudio.play(context, resolved)
    }

    // The story has its own sound; the queue that was playing waits for it and comes back.
    DisposableEffect(Unit) {
        MomentAudio.begin(context)
        onDispose { MomentAudio.finish(context) }
    }

    // The page's own seven seconds, and the move to the next page, as a clock that is started
    // once and never restarted: see [MomentClock] for the rules (a whole page at a time, a
    // touch pauses, the last page ends the story). The clock used to be keyed on the page the
    // pager reported, and the pager reports the new page at the half-way point of its own
    // move: the effect was cancelled there, `animateScrollToPage` was cancelled with it, and
    // the story came to rest with two pages half on screen.
    val stage = remember(pager, pages) {
        object : MomentStage {
            override val pageCount: Int get() = pages.size

            override val page: Int get() = pager.currentPage

            override suspend fun rest() {
                snapshotFlow { pager.isScrollInProgress }.first { !it }
                // A scroll that was cut short - a cancelled fling, a finger lifted in the
                // middle - can leave the pager between two pages with nothing left to finish
                // the move. Put it on the page it is nearest to before the clock starts.
                if (pager.currentPageOffsetFraction != 0f) {
                    pager.scrollToPage(pager.currentPage)
                }
            }

            override suspend fun beginPage(page: Int) {
                activePage.intValue = page
                playPage(pages[page].track)
                progress.snapTo(0f)
            }

            override suspend fun countPage(): Boolean = coroutineScope {
                // Seven seconds of segment, or the moment a finger touches the pager.
                val timer = async {
                    progress.animateTo(1f, tween(MOMENT_PAGE_MS.toInt(), easing = LinearEasing))
                    true
                }
                val touch = async {
                    snapshotFlow { pager.isScrollInProgress }.first { it }
                    false
                }
                val finished = select<Boolean> {
                    timer.onAwait { it }
                    touch.onAwait { it }
                }
                timer.cancel()
                touch.cancel()
                finished
            }

            override suspend fun fillPage() {
                progress.snapTo(1f)
            }

            override suspend fun advanceTo(page: Int) {
                // The move runs in the screen's own scope, not inside the clock: nothing that
                // changes in the clock can cancel it, and this call only waits for it to land.
                scope.launch {
                    pager.animateScrollToPage(
                        page = page,
                        animationSpec = tween(520, easing = FastOutSlowInEasing)
                    )
                }.join()
            }

            override suspend fun awaitOtherPage(page: Int) {
                snapshotFlow { pager.currentPage }.first { it != page }
            }
        }
    }
    LaunchedEffect(stage) {
        if (pages.isNotEmpty()) MomentClock(stage).run()
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0A0E1E))) {
        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1
        ) { index ->
            MomentPageView(
                page = pages[index],
                monthLabel = monthLabel(now),
                index = index,
                total = pages.size,
                progressProvider = {
                    when {
                        index == activePage.intValue -> progress.value
                        index < activePage.intValue -> 1f
                        else -> 0f
                    }
                },
                onClose = onBack,
                onPlay = { track -> scope.launch { playPage(track) } },
                isLast = index == pages.lastIndex
            )
        }
    }
}

/** The window of the activity this view lives in, through any context wrapper. */
private fun Context.windowOf(): android.view.Window? {
    var context: Context = this
    while (true) {
        if (context is android.app.Activity) return context.window
        context = (context as? android.content.ContextWrapper)?.baseContext ?: return null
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
                "곡을 조금 더 들으면 이번 달의 Moment가 만들어집니다",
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

// ---------------------------------------------------------------------------
// Pages
// ---------------------------------------------------------------------------

private data class MomentRow(
    val rank: String,
    val title: String,
    val artist: String,
    val art: String?,
    val track: Track?
)

private data class MomentPage(
    /** The pill's words: "이달의 가장 많이 들은 순간". */
    val label: String,
    val title: String,
    val artist: String,
    val detail: String,
    val art: String?,
    /** The smaller resume of the same song in the bottom strip. */
    val stripTitle: String,
    val stripArtist: String,
    val track: Track? = null,
    val rows: List<MomentRow> = emptyList()
)

private fun monthLabel(now: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    return "${cal.get(Calendar.YEAR)}년 ${cal.get(Calendar.MONTH) + 1}월"
}

private fun hourLabel(ms: Long): String {
    val minutes = (ms / 60_000L).coerceAtLeast(0L)
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours > 0 && rest > 0 -> "${hours}시간 ${rest}분"
        hours > 0 -> "${hours}시간"
        else -> "${minutes}분"
    }
}

private fun momentPages(stats: ListeningStats, library: LibraryState): List<MomentPage> {
    fun trackOf(row: ListenCount?): Track? {
        row ?: return null
        if (row.trackId.isBlank()) return null
        library.recent.firstOrNull { it.id == row.trackId }?.let { return it }
        library.favorites.firstOrNull { it.id == row.trackId }?.let { return it }
        if (row.trackId.length == 11) {
            return Track(id = row.trackId, title = row.name, artist = row.artist, thumbnail = row.thumbnail)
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
    val pages = ArrayList<MomentPage>()

    topTrack?.let { track ->
        pages.add(
            MomentPage(
                label = "이달의 가장 많이 들은 순간",
                title = track.name,
                artist = track.artist,
                detail = "${track.count}회 재생 · ${hourLabel(track.ms)}",
                art = track.thumbnail,
                stripTitle = track.name,
                stripArtist = track.artist,
                track = trackOf(track)
            )
        )
    }
    topArtist?.let { artist ->
        pages.add(
            MomentPage(
                label = "이달의 아티스트",
                title = artist.name,
                artist = "${artist.count}회 재생",
                detail = hourLabel(artist.ms) + " 함께한 아티스트",
                art = artist.thumbnail,
                stripTitle = artist.name,
                stripArtist = "가장 많이 들은 아티스트",
                track = artistTrack
            )
        )
    }
    pages.add(
        MomentPage(
            label = "이달의 재생 시간",
            title = hourLabel(stats.totalMs),
            artist = "${stats.trackCount}곡 · ${stats.plays}회 재생",
            detail = "${stats.distinctDays}일 동안 들었습니다",
            art = topTrack?.thumbnail ?: topArtist?.thumbnail,
            stripTitle = topTrack?.name ?: "이달의 기록",
            stripArtist = topTrack?.artist ?: "VeloMusic",
            track = trackOf(topTrack)
        )
    )
    if (stats.topTracks.size >= 3) {
        pages.add(
            MomentPage(
                label = "이달의 다섯 곡",
                title = "자주 들은 순서",
                artist = "항목을 누르면 그 곡이 재생됩니다",
                detail = "",
                art = null,
                stripTitle = topTrack?.name ?: "이달의 다섯 곡",
                stripArtist = topTrack?.artist.orEmpty(),
                track = trackOf(topTrack),
                rows = stats.topTracks.take(5).mapIndexed { index, item ->
                    MomentRow(
                        rank = "${index + 1}",
                        title = item.name,
                        artist = listOfNotNull(
                            item.artist.takeIf { it.isNotBlank() },
                            "${item.count}회"
                        ).joinToString(" · "),
                        art = item.thumbnail,
                        track = trackOf(item)
                    )
                }
            )
        )
    }
    pages.add(
        MomentPage(
            label = "이달의 마무리",
            title = "${stats.distinctDays}일의 기록",
            artist = "${stats.artistCount}명의 아티스트 · ${stats.trackCount}곡",
            detail = when {
                stats.topWeekday in 0..6 -> "${KoreanWeekdays[stats.topWeekday]}에 가장 많이 들었습니다"
                else -> "이번 달도 음악과 함께였습니다"
            },
            art = stats.topTracks.getOrNull(1)?.thumbnail ?: topTrack?.thumbnail,
            stripTitle = topTrack?.name ?: "이달의 기록",
            stripArtist = topTrack?.artist.orEmpty(),
            track = trackOf(stats.topTracks.getOrNull(1) ?: topTrack)
        )
    )
    return pages
}

@Composable
private fun MomentPageView(
    page: MomentPage,
    monthLabel: String,
    index: Int,
    total: Int,
    progressProvider: () -> Float,
    onClose: () -> Unit,
    onPlay: (Track?) -> Unit,
    isLast: Boolean
) {
    val context = LocalContext.current
    val palette = rememberArtworkPalette(page.art)
    val glow = palette.accent.copy(alpha = 0.55f)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenW = maxWidth
        val screenH = maxHeight

        // Backdrop: the artwork's own colour, blurred into the night. It starts above the
        // status bar so the story has no separate strip at the top.
        val bleed = statusBarBleed()
        Box(
            Modifier
                .fillMaxWidth()
                .height(maxHeight + bleed)
                .offset(y = -bleed)
        ) {
        Box(Modifier.fillMaxSize().background(Color(0xFF0A0E1E)))
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xFF131A38),
                        0.42f to Color(0xFF0C1226),
                        1f to Color(0xFF070A16)
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(glow, Color.Transparent)))
        )
        }

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(6.dp))
            // Five segments, as the design draws them.
            Row(
                Modifier.fillMaxWidth().height(3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                repeat(total) { segment ->
                    val fill = when {
                        segment < index -> 1f
                        segment == index -> progressProvider()
                        else -> 0f
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f))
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
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$monthLabel  ·  Moment",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    color = Color.White.copy(alpha = 0.9f),
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                // One key only: close. The old screen put a mute key beside it, which read
                // as a control the story does not have.
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClose),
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

            Spacer(Modifier.height(10.dp))

            // The pill naming the page.
            Row(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    VeloIcons.Sparkle,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    page.label,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    color = Color.White.copy(alpha = 0.92f)
                )
            }

            Spacer(Modifier.height(14.dp))

            // The art, or the five songs, takes the room that is left. A square that fits
            // the height and the width at once, so a short screen shrinks the card instead
            // of pushing the title off the bottom.
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                if (page.rows.isNotEmpty()) {
                    MomentTopFive(page.rows, onPlay)
                } else if (page.art != null) {
                    val coverSize = minOf(screenW * 0.86f, screenH * 0.38f)
                    val haloSize = minOf(screenW * 0.92f, screenH * 0.42f)
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .size(haloSize)
                                .background(
                                    Brush.radialGradient(
                                        listOf(palette.accent.copy(alpha = 0.42f), Color.Transparent)
                                    )
                                )
                        )
                        MomentArt(art = page.art, modifier = Modifier.size(coverSize))
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Title and its lines. The size follows the room the words have: a long title
            // wraps to two lines and shrinks a step instead of running past the strip.
            val titleSize = when {
                page.title.length > 24 -> 27.sp
                page.title.length > 14 -> 32.sp
                else -> 40.sp
            }
            Text(
                page.title,
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = titleSize,
                    lineHeight = (titleSize.value * 1.12f).sp,
                    letterSpacing = (-1.2).sp
                ),
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
            if (page.artist.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    page.artist,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    color = Color.White.copy(alpha = 0.86f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (page.detail.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    page.detail,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = Color.White.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(14.dp))

            MomentStrip(
                title = page.stripTitle,
                artist = page.stripArtist,
                art = page.art ?: page.rows.firstOrNull()?.art,
                playing = page.track != null
            ) { share(context, page) }

            Spacer(Modifier.height(10.dp))

            // "위로 스와이프하여 다음 보기", or the way out on the last page.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (isLast) VeloIcons.Close else VeloIcons.ChevronUp, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (isLast) "아래로 내려 닫기" else "위로 스와이프하여 다음 보기",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        color = Color.White.copy(alpha = 0.5f)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun MomentArt(art: String?, modifier: Modifier) {
    val shape = RoundedCornerShape(34.dp)
    Box(modifier.clip(shape)) {
        ArtImage(art, Modifier.fillMaxSize(), corner = 34.dp, iconSize = 56.dp)
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xFF0A0E1E).copy(alpha = 0.18f))
                    )
                )
        )
    }
}

@Composable
private fun MomentTopFive(rows: List<MomentRow>, onPlay: (Track?) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        rows.forEach { row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(15.dp))
                    .background(Color.White.copy(alpha = 0.07f))
                    .clickable(enabled = row.track != null) { onPlay(row.track) }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    row.rank,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.5f),
                    modifier = Modifier.width(20.dp)
                )
                MomentArt(art = row.art, modifier = Modifier.size(40.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        row.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                        color = Color.White.copy(alpha = 0.95f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        row.artist,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * The light strip at the bottom: the same song, its waveform, and the share key.
 */
@Composable
private fun MomentStrip(
    title: String,
    artist: String,
    art: String?,
    playing: Boolean,
    onShare: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFFE9EDF4))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!art.isNullOrBlank()) {
            ArtImage(art, Modifier.size(54.dp), corner = 12.dp, iconSize = 20.dp)
        } else {
            Box(
                Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFD4DAE6)),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.Music, null, tint = Color(0xFF6B7385), modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                color = Color(0xFF14161F),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (artist.isNotBlank()) {
                Text(
                    artist,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF5A6072),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))
            MomentWave(active = playing)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .border(1.dp, Color(0xFF14161F).copy(alpha = 0.35f), CircleShape)
                    .clickable(onClick = onShare),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.Share, contentDescription = "공유", tint = Color(0xFF14161F), modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "공유하기",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = Color(0xFF5A6072)
            )
        }
    }
}

/** A quiet waveform, as on the design: bars that breathe while the page's song plays. */
@Composable
private fun MomentWave(active: Boolean) {
    val transition = rememberInfiniteTransition(label = "momentWave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "momentPhase"
    )
    val ink = if (active) Color(0xFF495066) else Color(0xFFAEB5C4)
    Canvas(Modifier.fillMaxWidth().height(16.dp)) {
        val bars = 34
        val gap = size.width / bars
        val barWidth = gap * 0.42f
        for (i in 0 until bars) {
            val wave = kotlin.math.sin((i * 0.55f) + phase * 6.28f)
            val wave2 = kotlin.math.sin((i * 0.21f) - phase * 3.14f)
            val h = (0.22f + 0.55f * ((wave + wave2 + 2f) / 4f)) * size.height
            val left = i * gap
            drawRoundRect(
                color = ink,
                topLeft = Offset(left, (size.height - h) / 2f),
                size = Size(barWidth, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f)
            )
        }
    }
}

/** Opens the phone's own share sheet with the moment's words. */
private fun share(context: Context, page: MomentPage) {
    val link = page.track?.let { "https://music.youtube.com/watch?v=" + it.id }
    val body = buildString {
        append(page.title)
        if (page.artist.isNotBlank()) append(" · ").append(page.artist)
        if (page.detail.isNotBlank()) append('\n').append(page.detail)
        if (link != null) append('\n').append(link)
        append("\n\nVeloMusic Moment")
    }
    runCatching {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "이달의 Moment · ${page.title}")
            putExtra(Intent.EXTRA_TEXT, body)
        }
        context.startActivity(Intent.createChooser(send, "공유하기"))
    }
}

// ---------------------------------------------------------------------------
// Sound
// ---------------------------------------------------------------------------

/**
 * The moment's own audio. It remembers the queue that was playing before the story opened
 * and puts it back when the story closes, so browsing the story never loses the song the
 * listener was in the middle of.
 */
private object MomentAudio {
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

    fun play(context: Context, track: Track) {
        if (track.id == lastTrackId) return
        lastTrackId = track.id
        runCatching { PlaybackManager.controller()?.volume = 1f }
        runCatching {
            PlaybackManager.play(context, listOf(track), 0, "Moment", source = ListenSource.Moment)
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
