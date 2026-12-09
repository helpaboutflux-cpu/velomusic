package com.velomusic.app.moment

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.MomentShelf
import com.velomusic.app.data.ShelfAlbum
import com.velomusic.app.data.ShelfRange
import com.velomusic.app.data.ShelfSort
import com.velomusic.app.data.TimeMachine
import com.velomusic.app.data.Track
import com.velomusic.app.ui.ArtImage
import com.velomusic.app.ui.BlurToast
import com.velomusic.app.ui.MagazineListInset
import com.velomusic.app.ui.MagazineSpec
import com.velomusic.app.ui.ScreenPad
import com.velomusic.app.ui.SectionBar
import com.velomusic.app.ui.TrackTopBlur
import com.velomusic.app.ui.VeloIcons
import com.velomusic.app.ui.rememberArtworkPalette
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.launch

/**
 * Moment's home: the year's story behind one card, the albums of a period standing on a
 * shelf, and the time machine at the foot of the same page (v2.6.0).
 *
 * The listener's own choice of two references: the page's arrangement is the clean
 * editorial one (2026 Moment / period segmented at the top, the hero with its three ways to
 * keep it, the shelf, then the time machine's two doors), and the shelf itself is the
 * standing one - covers on a board, with the month each one arrived printed beneath it.
 *
 * Everything on the page is read from the listens the player wrote: the hero's numbers, the
 * shelf's covers and their dates, and the time machine's own counts.
 */
@Composable
fun MomentHomeScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onOpenStory: () -> Unit,
    onOpenShelf: (ShelfRange, ShelfSort) -> Unit = { _, _ -> },
    onOpenTimeMachine: () -> Unit = {},
    onPlay: (List<Track>, Int, String) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val library by vm.library.state.collectAsStateWithLifecycle()
    val now = remember { System.currentTimeMillis() }
    val thisYear = remember(now) { YearMomentBuilder.yearOf(now) }
    val year = remember(library.playEvents, thisYear) {
        YearMomentBuilder.build(library.playEvents, thisYear)
    }
    // The page's two switches: which Moment, and how the shelf stands.
    var yearMode by rememberSaveable { mutableStateOf(true) }
    var rangeName by rememberSaveable { mutableStateOf(ShelfRange.Month1.name) }
    var sortName by rememberSaveable { mutableStateOf(ShelfSort.MostPlayed.name) }
    val range = if (yearMode) ShelfRange.Year else ShelfRange.of(rangeName)
    val sort = ShelfSort.of(sortName)

    val summary = remember(library.playEvents, range, now) {
        MomentShelf.summary(library.playEvents, range, now)
    }
    val albums = remember(library.playEvents, range, now) {
        MomentShelf.albums(library.playEvents, range, now)
    }
    val shelf = remember(albums, sort) { MomentShelf.sorted(albums, sort) }
    val palette = rememberArtworkPalette(summary.cover)
    val memories by vm.timeMachine.collectAsStateWithLifecycle()
    val years = remember { TimeMachine.years() }
    LaunchedEffect(library.playEvents) { vm.refreshTimeMachine() }

    var toast by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    TrackTopBlur(listState)
    // The card the save key records: drawn at a fixed size off screen, exactly as it will
    // be saved, the way Moment's own poster is.
    val posterLayer = rememberGraphicsLayer()

    val saveImage: () -> Unit = {
        if (!saving) {
            saving = true
            scope.launch {
                val ok = saveLayerPng(context, posterLayer, "VeloMusic-Moment-home")
                toast = if (ok) "Moment 카드를 갤러리에 저장했습니다" else "저장하지 못했습니다"
                saving = false
            }
        }
    }
    val saveVideo: () -> Unit = {
        if (!saving) {
            saving = true
            scope.launch {
                toast = "Moment 영상을 만드는 중…"
                val result = MomentFilmEncoder(context, year)
                    .render(year.topSongs.firstOrNull()?.let { s ->
                        YearMomentBuilder.trackOf(s)?.let { vm.resolveForPlayback(it) }
                    })
                toast = result.message
                saving = false
            }
        }
    }
    val copyLink: () -> Unit = {
        val link = momentLink(thisYear, range)
        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clip?.setPrimaryClip(ClipData.newPlainText("VeloMusic Moment", link))
        toast = "Moment 링크를 복사했습니다 · 앱이 있는 기기에서 열립니다"
    }

    BackHandler { onBack() }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = MagazineListInset)
        ) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 12.dp, end = 16.dp, top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Velo.Surface)
                            .border(0.8.dp, Velo.Line, CircleShape)
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(VeloIcons.Back, "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        "Moment",
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 34.sp,
                            letterSpacing = (-1.0).sp
                        ),
                        color = Velo.Text,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // ---- 2026 Moment / 기간 선택 ------------------------------------
            item {
                MomentSwitch(
                    yearMode = yearMode,
                    yearLabel = thisYear.toString(),
                    rangeLabel = range.label,
                    onYear = { yearMode = true },
                    onRange = { yearMode = false },
                    modifier = Modifier.padding(horizontal = ScreenPad, vertical = 12.dp)
                )
            }
            if (!yearMode) {
                item {
                    RangeChips(
                        selected = range,
                        onSelect = { rangeName = it.name },
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
            } else {
                item {
                    Text(
                        "${thisYear}년 1월 1일부터 오늘까지의 음악",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2,
                        modifier = Modifier.padding(horizontal = ScreenPad, vertical = 2.dp)
                    )
                }
            }

            // ---- the hero ---------------------------------------------------
            item {
                Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                    MomentHero(
                        yearLabel = thisYear.toString(),
                        periodLabel = if (yearMode) "$thisYear" else range.label,
                        summary = summary,
                        palette = palette,
                        covers = shelf.take(3).map { it.art },
                        onStory = onOpenStory,
                        onImage = saveImage,
                        onVideo = saveVideo,
                        onLink = copyLink
                    )
                }
            }

            // ---- Moment Shelf -----------------------------------------------
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = ScreenPad, end = ScreenPad)
                        .padding(top = 22.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Moment Shelf",
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp),
                            color = Velo.Text,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (shelf.isEmpty()) "아직 선반에 올릴 앨범이 없어요"
                            else "${shelf.size}장의 앨범 · ${summary.plays}번의 재생",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2,
                            maxLines = 1
                        )
                    }
                    ShelfSortChips(
                        selected = sort,
                        onSelect = { sortName = it.name }
                    )
                }
            }

            if (shelf.isEmpty()) {
                item {
                    Box(
                        Modifier
                            .padding(horizontal = ScreenPad)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(Velo.Surface)
                            .border(0.8.dp, Velo.Line, RoundedCornerShape(22.dp))
                            .padding(horizontal = 18.dp, vertical = 24.dp)
                    ) {
                        Column {
                            Text(
                                "선반이 비어 있어요",
                                style = MaterialTheme.typography.titleMedium,
                                color = Velo.Text,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "음악을 들으면 그 앨범이 이 선반에 차곡차곡 놓입니다.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Velo.Muted2
                            )
                        }
                    }
                }
            } else {
                // Two rows stand on the home; the whole shelf is its own page.
                val rows = shelf.take(8).chunked(4)
                rows.forEach { row ->
                    item(key = "shelf-" + row.first().key) {
                        Box(Modifier.padding(horizontal = ScreenPad)) {
                            Column {
                                ShelfRow(
                                    albums = row,
                                    opened = opened,
                                    onTap = { album ->
                                        opened = if (opened == album.key) null else album.key
                                    }
                                )
                            }
                        }
                        // The cover's own numbers, opened in place rather than in a popup.
                        val openAlbum = row.firstOrNull { it.key == opened }
                        if (openAlbum != null) {
                            Box(Modifier.padding(horizontal = ScreenPad).padding(top = 10.dp)) {
                                ShelfDetail(
                                    album = openAlbum,
                                    onPlay = {
                                        val list = openAlbum.tracks.ifEmpty { listOfNotNull(openAlbum.trackOrNull) }
                                        if (list.isNotEmpty()) {
                                            onPlay(list, 0, openAlbum.title)
                                        }
                                    },
                                    onClose = { opened = null }
                                )
                            }
                        }
                    }
                }
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScreenPad, vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(Velo.Surface)
                                .border(0.8.dp, Velo.Line, CircleShape)
                                .clickable { onOpenShelf(range, sort) }
                                .padding(horizontal = 18.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "더 보기",
                                style = MaterialTheme.typography.labelLarge,
                                color = Velo.Text
                            )
                            Spacer(Modifier.width(5.dp))
                            Icon(
                                VeloIcons.ChevronDown,
                                null,
                                tint = Velo.Muted,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            // ---- Time Machine, in the same page ------------------------------
            item {
                SectionBar(
                    "Time Machine",
                    subtitle = "시간을 넘나드는 나의 음악 차트"
                )
            }
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScreenPad),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TimePanel(
                        modifier = Modifier.weight(1f),
                        label = "FORGOTTEN HITS",
                        title = "잊고 있던\n내 취향 소환",
                        note = if (memories.isEmpty()) "아직 없음" else "${memories.size}곡이 기다립니다",
                        tint = if (Velo.isDark) Color(0xFF2A2140) else Color(0xFFEDE6FA),
                        accent = if (Velo.isDark) Color(0xFFB9A2FF) else Color(0xFF7B5BD6),
                        icon = VeloIcons.Clock,
                        onClick = onOpenTimeMachine
                    )
                    TimePanel(
                        modifier = Modifier.weight(1f),
                        label = "YEARLY CHARTS",
                        title = "연도별\n나의 차트",
                        note = if (years.isEmpty()) "아직 없음" else "${years.size}개년의 차트",
                        tint = if (Velo.isDark) Color(0xFF17302A) else Color(0xFFE2F4EA),
                        accent = if (Velo.isDark) Color(0xFF8FE0BE) else Color(0xFF2E9C74),
                        icon = VeloIcons.Chart,
                        onClick = onOpenTimeMachine
                    )
                }
            }
            item { Spacer(Modifier.height(18.dp)) }
        }

        // The recorded card, invisible on the page but real in the layer the save reads.
        Box(
            Modifier
                .size(width = 360.dp, height = 640.dp)
                .graphicsLayer { alpha = 0f; translationX = -4000f }
                .drawWithContent {
                    posterLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(posterLayer)
                }
        ) {
            MomentHomePoster(
                yearLabel = thisYear.toString(),
                periodLabel = if (yearMode) "$thisYear Moment" else range.label,
                summary = summary,
                covers = shelf.take(4).map { it.art }
            )
        }

        BlurToast(
            text = toast,
            onGone = { toast = null },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp)
        )
    }
}

/** `velomusic://moment?year=2026&range=Month3` - the link the copy key leaves behind. */
fun momentLink(year: Int, range: ShelfRange): String =
    "velomusic://moment?year=$year&range=${range.name}"

/**
 * The two-way switch at the top: the year's Moment, or a period the listener picks.
 *
 * Drawn as one capsule divided in two, the selected half filled with the page's ink, which
 * is the reference's own control (v2.6.0).
 */
@Composable
private fun MomentSwitch(
    yearMode: Boolean,
    yearLabel: String,
    rangeLabel: String,
    onYear: () -> Unit,
    onRange: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(CircleShape)
            .background(Velo.Surface2)
            .border(0.8.dp, Velo.Line, CircleShape)
            .padding(4.dp)
    ) {
        SwitchHalf(
            label = "$yearLabel Moment",
            active = yearMode,
            modifier = Modifier.weight(1f),
            onClick = onYear
        )
        SwitchHalf(
            label = if (yearMode) "기간 선택" else rangeLabel,
            active = !yearMode,
            modifier = Modifier.weight(1f),
            onClick = onRange
        )
    }
}

@Composable
private fun SwitchHalf(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .clip(CircleShape)
            .background(if (active) Velo.Text else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontSize = 13.5.sp,
            color = if (active) Velo.Bg else Velo.Muted,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** The periods inside 기간 선택, inline under the switch (the app draws no popups). */
@Composable
private fun RangeChips(selected: ShelfRange, onSelect: (ShelfRange) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPad),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        ShelfRange.entries.forEach { option ->
            val active = option == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(if (active) Velo.Text else Velo.Surface)
                    .border(0.8.dp, if (active) Velo.Text else Velo.Line, CircleShape)
                    .clickable { onSelect(option) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    option.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 12.sp,
                    color = if (active) Velo.Bg else Velo.Muted,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * The hero: the period's own summary over a collage of the covers it holds, the story's way
 * in, and the three keys that keep it - an image, a film, and a link.
 *
 * v2.9.0 took the flat purple gradient out. The card is now built from the music itself: the
 * period's top covers fan out on the right over a deep colour drawn from the artwork, one
 * blurred copy of the top cover glows behind them, and the words sit on the left with room
 * to breathe. When there is no music yet the card is the same shape with the colour alone.
 */
@Composable
private fun MomentHero(
    yearLabel: String,
    periodLabel: String,
    summary: com.velomusic.app.data.MomentSummary,
    palette: com.velomusic.app.ui.ArtworkPalette,
    covers: List<String?> = emptyList(),
    onStory: () -> Unit,
    onImage: () -> Unit,
    onVideo: () -> Unit,
    onLink: () -> Unit
) {
    val dark = Velo.isDark
    // The hero is one editorial card in both themes: the music's own colour, pushed down to
    // a deep charcoal, with white words on it. In a light app the ink used to stay dark on
    // this dark card - "올해, 당신의 음악 순간들" was near-black on a mauve field, and the
    // subtitle was unreadable over the covers (v2.9.1).
    val base = Color(0xFF141119)
    val depth = if (dark) 0.55f else 0.62f
    fun deep(c: Color): Color = androidx.compose.ui.graphics.lerp(c, base, depth)
    val ink = Color.White
    val soft = Color.White.copy(alpha = 0.76f)
    val arts = (covers.filterNotNull() + listOfNotNull(summary.cover))
        .filter { it.isNotBlank() }
        .distinct()
        .take(3)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, RoundedCornerShape(26.dp))
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(262.dp)
                .background(
                    Brush.linearGradient(
                        listOf(deep(palette.top), deep(palette.mid), base)
                    )
                )
        ) {
            // The artwork as colour, not as a picture: one blurred copy of the top cover
            // glows behind everything, so the card belongs to the season it describes.
            if (summary.cover != null) {
                ArtImage(
                    summary.cover,
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.45f
                            scaleY = 1.45f
                            alpha = if (dark) 0.42f else 0.34f
                        }
                        .then(
                            if (Build.VERSION.SDK_INT >= 31) {
                                Modifier.blur(
                                    52.dp,
                                    edgeTreatment = androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded
                                )
                            } else Modifier
                        ),
                    corner = 0.dp,
                    iconSize = 34.dp
                )
            }
            // A soft light from the top left, and the covers' own colour washing up from
            // the bottom right: two glows, no lines.
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-70).dp, y = (-90).dp)
                    .size(230.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(palette.accent.copy(alpha = if (dark) 0.34f else 0.26f), Color.Transparent)
                        )
                    )
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 70.dp, y = 80.dp)
                    .size(250.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(palette.top.copy(alpha = if (dark) 0.46f else 0.30f), Color.Transparent)
                        )
                    )
            )
            // The fan of covers: the period's newest and biggest records, fanned out on the
            // right. They are decorative - the shelf below is where they are touched - so
            // they sit under the scrim and never fight the words.
            if (arts.isNotEmpty()) {
                Row(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .offset(x = 26.dp, y = (-4).dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    arts.forEachIndexed { i, art ->
                        val size = when {
                            arts.size == 1 -> 116.dp
                            i == arts.lastIndex -> 104.dp
                            i == 0 -> 66.dp
                            else -> 84.dp
                        }
                        val angle = when {
                            arts.size == 1 -> 4f
                            i == 0 -> -9f
                            i == arts.lastIndex -> 5f
                            else -> -2f
                        }
                        val lift = when {
                            arts.size == 1 -> 0.dp
                            i == arts.lastIndex -> (-10).dp
                            i == 0 -> 14.dp
                            else -> 3.dp
                        }
                        Box(
                            Modifier
                                .offset(y = lift)
                                .size(size)
                                .graphicsLayer {
                                    rotationZ = angle
                                    alpha = if (dark) 0.82f else 0.9f
                                    shadowElevation = 10.dp.toPx()
                                }
                                .clip(RoundedCornerShape(12.dp))
                                .border(
                                    0.8.dp,
                                    Color.White.copy(alpha = if (dark) 0.16f else 0.55f),
                                    RoundedCornerShape(12.dp)
                                )
                        ) {
                            ArtImage(art, Modifier.fillMaxSize(), corner = 12.dp, iconSize = 22.dp)
                        }
                    }
                }
            }
            // The scrim: dark from the left where the words are, and up from the bottom
            // where the keys are, so the type keeps its contrast over any cover. Both are
            // black-on-dark, because this card is dark in both themes (v2.9.1).
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0f to base.copy(alpha = 0.92f),
                            0.46f to base.copy(alpha = 0.70f),
                            0.72f to base.copy(alpha = 0.22f),
                            1f to Color.Transparent
                        )
                    )
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.55f to Color.Transparent,
                            1f to base.copy(alpha = if (dark) 0.55f else 0.48f)
                        )
                    )
            )
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 18.dp)
            ) {
                // The words keep to the left of the fan of covers: the subtitle used to run
                // under the artwork and disappear into it (v2.9.1).
                Box(Modifier.fillMaxWidth(0.66f)) {
                Column {
                Text(
                    "$periodLabel MY MUSIC MOMENT".uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.2.sp),
                    color = ink.copy(alpha = 0.58f),
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    if (summary.isEmpty) "아직 담긴 순간이\n없어요" else momentHeadline(periodLabel),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 26.sp,
                        lineHeight = 33.sp,
                        letterSpacing = (-0.9).sp
                    ),
                    color = ink,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(9.dp))
                Text(
                    if (summary.isEmpty) {
                        "음악을 들으면 이곳에 이 기간의 순간이 쌓입니다."
                    } else {
                        "기억에 남은 음악의 순간을 한눈에 돌아보세요."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 12.sp,
                    color = soft,
                    lineHeight = 18.sp
                )
                }
                }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.16f))
                            .clickable(onClick = onStory)
                            .padding(start = 12.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(ink),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                VeloIcons.Play,
                                null,
                                // The circle is white in both themes, so the glyph is the
                                // card's own dark.
                                tint = base,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (summary.isEmpty) "둘러보기" else "다시 보기",
                            style = MaterialTheme.typography.labelLarge,
                            fontSize = 12.5.sp,
                            color = ink,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (!summary.isEmpty) {
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.16f))
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${summary.songs}곡 · ${summary.hours}시간",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.5.sp,
                                color = Color.White.copy(alpha = 0.94f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        HeroActions(
            enabled = !summary.isEmpty,
            onImage = onImage,
            onVideo = onVideo,
            onLink = onLink
        )
    }
}

/** The headline of the hero, per period, as the reference sets it. */
fun momentHeadline(periodLabel: String): String = when {
    periodLabel == "최근 1개월" -> "이번 달, 당신의\n음악 순간들"
    periodLabel.startsWith("최근") -> "$periodLabel, 당신의\n음악 순간들"
    else -> "올해, 당신의\n음악 순간들"
}

/** 이미지로 저장 / 영상으로 저장 / 링크 복사, in one bar with hairlines between them. */
@Composable
private fun HeroActions(
    enabled: Boolean,
    onImage: () -> Unit,
    onVideo: () -> Unit,
    onLink: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeroAction(VeloIcons.Image, "이미지로 저장", Modifier.weight(1f), enabled, onImage)
        HeroDivider()
        HeroAction(VeloIcons.Video, "영상으로 저장", Modifier.weight(1f), enabled, onVideo)
        HeroDivider()
        HeroAction(VeloIcons.Link, "링크 복사", Modifier.weight(1f), enabled, onLink)
    }
}

@Composable
private fun HeroDivider() {
    Box(Modifier.width(0.8.dp).height(20.dp).background(Velo.Line))
}

@Composable
private fun HeroAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier
            .fillMaxSize()
            .let { if (enabled) it.clickable(onClick = onClick) else it },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            null,
            tint = Velo.Text.copy(alpha = if (enabled) 0.86f else 0.30f),
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontSize = 12.sp,
            color = Velo.Text.copy(alpha = if (enabled) 0.86f else 0.30f),
            maxLines = 1
        )
    }
}

/** The shelf's two orders: 많이 들은 순, 최신순. */
@Composable
private fun ShelfSortChips(selected: ShelfSort, onSelect: (ShelfSort) -> Unit) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(Velo.Surface2)
            .padding(3.dp)
    ) {
        ShelfSort.entries.forEach { option ->
            val active = option == selected
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (active) Velo.Surface else Color.Transparent)
                    .clickable { onSelect(option) }
                    .padding(horizontal = 11.dp, vertical = 7.dp)
            ) {
                Text(
                    option.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) Velo.Text else Velo.Muted,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * One row of the shelf: the covers, the board they stand on with each one's month printed
 * on it, and the names beneath (v2.6.0, after the standing-shelf reference).
 */
@Composable
private fun ShelfRow(
    albums: List<ShelfAlbum>,
    opened: String?,
    onTap: (ShelfAlbum) -> Unit
) {
    val dark = Velo.isDark
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            albums.forEach { album ->
                ShelfCell(
                    album = album,
                    active = album.key == opened,
                    modifier = Modifier.weight(1f),
                    onClick = { onTap(album) }
                )
            }
            repeat(4 - albums.size) { Spacer(Modifier.weight(1f)) }
        }
        // The board is a real glass plank now (v2.7.0): a translucent slab with a lit top
        // edge, a thicker front face, brackets at both ends and the month printed on the
        // front. It slides up under the covers' reflections so the two read as one surface.
        GlassShelfBoard(
            labels = albums.map { MomentShelf.monthLabel(it.firstAt) },
            slots = 4,
            modifier = Modifier.offset(y = (-9).dp)
        )
        Row(Modifier.fillMaxWidth().padding(top = 7.dp)) {
            albums.forEach { album ->
                Column(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 3.dp)
                        .clickable { onTap(album) }
                ) {
                    Text(
                        album.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 11.sp,
                        color = Velo.Text,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        album.artist,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.5.sp,
                        color = Velo.Muted2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            repeat(4 - albums.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** One standing cover: the art, and the period's plays on its lower corner. */
@Composable
private fun ShelfCell(
    album: ShelfAlbum,
    active: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier
            .padding(horizontal = 3.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            Modifier

                .fillMaxWidth()
                .aspectRatio(1f)
                .graphicsLayer {
                    // The opened cover lifts a little out of the shelf, so the row it
                    // belongs to reads as the one under the finger.
                    val lift = if (active) 0.05f else 0f
                    scaleX = 1f + lift
                    scaleY = 1f + lift
                    translationY = -4.dp.toPx() * if (active) 1f else 0f
                }
        ) {
            ArtImage(
                album.art,
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp)),
                corner = 8.dp,
                iconSize = 22.dp
            )
            // The board's own shadow on the lower edge of every cover.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(16.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f))
                        )
                    )
            )
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.52f))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    VeloIcons.Play,
                    null,
                    tint = Color.White,
                    modifier = Modifier.size(8.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    MomentShelf.numberLabel(album.plays),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    color = Color.White,
                    maxLines = 1
                )
            }
        }
        // The cover's faint mirror on the glass beneath it.
        CoverReflection(
            art = album.art,
            modifier = Modifier.padding(horizontal = 3.dp)
        )
    }
}

/**
 * The cover's own statistics, opened under the shelf: when it first arrived, how often and
 * how long it was heard, each number counting up as the card appears (v2.6.0).
 */
@Composable
private fun ShelfDetail(album: ShelfAlbum, onPlay: () -> Unit, onClose: () -> Unit) {
    val progress = remember(album.key) { Animatable(0f) }
    LaunchedEffect(album.key) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(720, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    val plays = (album.plays * progress.value).toInt()
    val shownMs = (album.listenedMs * progress.value).toLong()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, RoundedCornerShape(20.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtImage(album.art, Modifier.size(58.dp), corner = 10.dp, iconSize = 20.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                album.title,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 14.sp,
                color = Velo.Text,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                album.artist,
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 1
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                DetailNumber(MomentShelf.firstListenLabel(album.firstAt), "첫 청취")
                DetailNumber("${MomentShelf.numberLabel(plays)}회", "총 재생")
                DetailNumber(MomentShelf.durationLabel(shownMs), "감상")
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Velo.Text)
                .clickable(onClick = onPlay),
            contentAlignment = Alignment.Center
        ) {
            Icon(VeloIcons.Play, "재생", tint = Velo.Bg, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Icon(VeloIcons.Close, "닫기", tint = Velo.Muted2, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun DetailNumber(value: String, label: String) {
    Column {
        Text(
            value,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            color = Velo.Text,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Text(label, style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = Velo.Muted2, maxLines = 1)
    }
}

/** One of the time machine's two doors: the forgotten favourites, or the years' charts. */
@Composable
private fun TimePanel(
    modifier: Modifier,
    label: String,
    title: String,
    note: String,
    tint: Color,
    accent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(168.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(tint)
            .clickable(onClick = onClick)
    ) {
        // The card's own soft bloom, from its lower-right corner.
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .size(130.dp)
                .offset(x = 34.dp, y = 40.dp)
                .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.34f), Color.Transparent)))
        )
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp),
                fontSize = 9.5.sp,
                color = accent,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(7.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 22.sp),
                color = Velo.Text,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(5.dp))
            Text(
                note,
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 2
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Velo.Surface)
                    .border(0.8.dp, Velo.Line, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(15.dp))
            }
        }
    }
}

/**
 * The card the save key records: the period's summary and its first four covers, at a fixed
 * 360×640, so what leaves the app is the design and not a screenshot.
 */
@Composable
private fun MomentHomePoster(
    yearLabel: String,
    periodLabel: String,
    summary: com.velomusic.app.data.MomentSummary,
    covers: List<String?>
) {
    val palette = rememberArtworkPalette(summary.cover)
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(palette.top, palette.mid, Color(0xFF0A0910))
                )
            )
    ) {
        Column(Modifier.fillMaxSize().padding(26.dp)) {
            Text(
                "MOMENT",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 3.sp),
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                periodLabel,
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 40.sp),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "나의 음악 순간",
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp),
                color = Color.White.copy(alpha = 0.72f)
            )
            Spacer(Modifier.height(22.dp))
            if (covers.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    covers.take(4).forEach { art ->
                        ArtImage(
                            art,
                            Modifier.weight(1f).aspectRatio(1f),
                            corner = 10.dp,
                            iconSize = 18.dp
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(
                        MomentShelf.numberLabel(summary.plays.toLong()),
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 38.sp),
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "번의 재생",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.66f)
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        summary.hours,
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 30.sp),
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "시간",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.66f)
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        summary.artists.toString(),
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 30.sp),
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "아티스트",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.66f)
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "VeloMusic · $yearLabel",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.5f)
            )
        }
    }
}

/** The page's own surface between a palette colour and the page's background colour. */
private fun lerpSurface(color: Color, dark: Boolean): Color =
    androidx.compose.ui.graphics.lerp(color, if (dark) Color(0xFF101015) else Color(0xFFF4F2FA), if (dark) 0.58f else 0.30f)

/** The full shelf, reached by 더 보기: every cover of the period, in the same order. */
@Composable
fun MomentShelfScreen(
    vm: MainViewModel,
    rangeName: String,
    sortName: String,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit = { _, _, _ -> }
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val now = remember { System.currentTimeMillis() }
    var range by rememberSaveable { mutableStateOf(ShelfRange.of(rangeName)) }
    var sort by rememberSaveable { mutableStateOf(ShelfSort.of(sortName)) }
    val albums = remember(library.playEvents, range, now) {
        MomentShelf.albums(library.playEvents, range, now)
    }
    val shelf = remember(albums, sort) { MomentShelf.sorted(albums, sort) }
    val summary = remember(library.playEvents, range, now) {
        MomentShelf.summary(library.playEvents, range, now)
    }
    var opened by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    TrackTopBlur(listState)
    BackHandler { onBack() }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MagazineListInset)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 16.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Velo.Surface)
                        .border(0.8.dp, Velo.Line, CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.Back, "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Moment Shelf",
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp),
                        color = Velo.Text
                    )
                    Text(
                        "${range.label} · ${shelf.size}장의 앨범 · ${summary.plays}번의 재생",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 1
                    )
                }
            }
        }
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScreenPad, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RangeChips(selected = range, onSelect = { range = it })
                Spacer(Modifier.width(8.dp))
                ShelfSortChips(selected = sort, onSelect = { sort = it })
            }
        }
        if (shelf.isEmpty()) {
            item {
                Box(Modifier.padding(horizontal = ScreenPad, vertical = 20.dp)) {
                    Column {
                        Text(
                            "이 기간의 선반은 비어 있어요",
                            style = MaterialTheme.typography.titleMedium,
                            color = Velo.Text,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "다른 기간을 골라 보세요. 듣는 대로 이 선반이 채워집니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.Muted2
                        )
                    }
                }
            }
        } else {
            shelf.chunked(4).forEach { row ->
                item(key = "full-" + row.first().key) {
                    Column(Modifier.padding(horizontal = ScreenPad)) {
                        ShelfRow(
                            albums = row,
                            opened = opened,
                            onTap = { album -> opened = if (opened == album.key) null else album.key }
                        )
                        val openAlbum = row.firstOrNull { it.key == opened }
                        if (openAlbum != null) {
                            Box(Modifier.padding(top = 10.dp)) {
                                ShelfDetail(
                                    album = openAlbum,
                                    onPlay = {
                                        val list = openAlbum.tracks
                                        if (list.isNotEmpty()) onPlay(list, 0, openAlbum.title)
                                    },
                                    onClose = { opened = null }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "1,243" - a cover's plays, with the locale's grouping. */
private val ShelfAlbum.trackOrNull: Track?
    get() = tracks.firstOrNull()
