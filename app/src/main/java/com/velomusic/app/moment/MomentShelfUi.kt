package com.velomusic.app.moment

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.data.DiaryEntry
import com.velomusic.app.data.MomentShelf
import com.velomusic.app.data.ShelfAlbum
import com.velomusic.app.data.ShelfFilter
import com.velomusic.app.data.ShelfKind
import com.velomusic.app.data.ShelfRange
import com.velomusic.app.data.ShelfSort
import com.velomusic.app.data.ShelfStyle
import com.velomusic.app.data.TimeMachine
import com.velomusic.app.ui.ArtImage
import com.velomusic.app.ui.SheetHandle
import com.velomusic.app.ui.VeloIcons
import com.velomusic.app.ui.theme.Velo

/**
 * The Moment shelf's own pieces (v2.12.0): a disc, the glass rail it stands in, the pull
 * that takes it out, the filter, and the sheet that opens with the record's own diary.
 *
 * The listener asked for three things at once - the covers wrapped like CDs, the shelf made
 * of glass with its underside clear, and a record that comes out of the shelf with an
 * animation when it is touched - and for the month chips to become a real filter. Everything
 * here is drawn from the shelf's data only, so the home and the full page show the same
 * shelf.
 */

// ---------------------------------------------------------------------------
// The disc
// ---------------------------------------------------------------------------

/**
 * One album or single as a CD: the cover printed on the disc, the rings of a pressed disc
 * over it, and the clear hole at the centre. A jewel case's rim shows behind the disc on
 * its lower right, the way a disc sits in its case.
 */
@Composable
fun CdDisc(
    art: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    /** The case behind the disc; the sheet draws the disc alone. */
    withCase: Boolean = true
) {
    val dark = Velo.isDark
    Box(modifier.size(size)) {
        if (withCase) {
            // The case: a shallow sleeve with a lit edge, a little wider than the disc and
            // set back so the disc reads as sitting in front of it.
            Box(
                Modifier
                    .fillMaxSize()
                    .offset(x = size * 0.035f, y = size * 0.035f)
                    .clip(RoundedCornerShape(size * 0.08f))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                if (dark) Color(0xFF2A2D38) else Color(0xFFF2F4F9),
                                if (dark) Color(0xFF14161D) else Color(0xFFD8DDE8)
                            )
                        )
                    )
                    .border(
                        0.7.dp,
                        Color.White.copy(alpha = if (dark) 0.18f else 0.7f),
                        RoundedCornerShape(size * 0.08f)
                    )
            )
        }
        // The disc itself: the cover, clipped to the circle.
        Box(Modifier.fillMaxSize().clip(CircleShape)) {
            ArtImage(art, Modifier.fillMaxSize(), corner = size / 2f, iconSize = 0.dp)
            // The disc's own surface over the picture: a cool sheen from the upper left and
            // the darker outer edge of a pressed disc.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            0f to Color.White.copy(alpha = if (dark) 0.20f else 0.30f),
                            0.32f to Color.Transparent,
                            0.72f to Color.Black.copy(alpha = 0.10f),
                            1f to Color.Black.copy(alpha = if (dark) 0.34f else 0.18f)
                        )
                    )
            )
            Canvas(Modifier.fillMaxSize()) {
                val w = size.toPx()
                val centre = Offset(w / 2f, w / 2f)
                // The rings the eye reads as a disc, not as a picture in a circle.
                listOf(0.60f, 0.68f, 0.76f, 0.84f).forEach { ring ->
                    drawCircle(
                        color = Color.White.copy(alpha = 0.10f),
                        radius = w * ring / 2f,
                        center = centre,
                        style = Stroke(width = 0.9.dp.toPx())
                    )
                }
                // The silver band around the hole.
                drawCircle(
                    color = Color(0xFFE7EAF1).copy(alpha = if (dark) 0.7f else 0.95f),
                    radius = w * 0.155f,
                    center = centre
                )
                drawCircle(
                    brush = Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.9f),
                            Color(0xFFB9C0D0).copy(alpha = 0.9f)
                        )
                    ),
                    radius = w * 0.155f,
                    center = centre,
                    style = Stroke(width = 1.2.dp.toPx())
                )
                // The hole: the page behind the disc shows through it.
                drawCircle(
                    color = if (dark) Color(0xFF0A0A0D) else Color.White,
                    radius = w * 0.075f,
                    center = centre
                )
                // The glint across the upper left of the surface.
                drawLine(
                    color = Color.White.copy(alpha = if (dark) 0.24f else 0.4f),
                    start = Offset(w * 0.22f, w * 0.30f),
                    end = Offset(w * 0.42f, w * 0.14f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// The rows on the glass
// ---------------------------------------------------------------------------

/**
 * One row of the shelf: discs (or covers) standing in a glass rail.
 *
 * The row keeps the rail's own labels - the month each record joined the period - printed
 * on the front face of the glass, and nothing else under the art: the listener asked that
 * a title appears when the cover is touched, not before (v2.12.0).
 */
@Composable
fun ShelfRow(
    albums: List<ShelfAlbum>,
    style: ShelfStyle,
    opened: String?,
    onTap: (ShelfAlbum) -> Unit,
    modifier: Modifier = Modifier
) {
    val slots = style.perRow
    // The record comes out before the sheet arrives: the disc is given the moment it needs
    // to leave the glass, and only then is its sheet opened - so the pull is seen instead of
    // happening behind the sheet's own scrim (v2.12.0).
    var pulling by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pulling) {
        val key = pulling ?: return@LaunchedEffect
        kotlinx.coroutines.delay(230)
        albums.firstOrNull { it.key == key }?.let(onTap)
        pulling = null
    }
    Column(modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            albums.forEach { album ->
                val lifted = album.key == opened || album.key == pulling
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (style == ShelfStyle.Cd) {
                        CdShelfCell(
                            album = album,
                            pulled = lifted,
                            onClick = { pulling = album.key }
                        )
                    } else {
                        CoverShelfCell(
                            album = album,
                            pulled = lifted,
                            onClick = { pulling = album.key }
                        )
                    }
                }
            }
            repeat((slots - albums.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
        }
        // The rail: glass with a lit top edge, a clear underside and its brackets, so the
        // art stands inside it rather than on top of a painted plank.
        GlassShelfBoard(
            labels = albums.map { MomentShelf.monthLabel(it.firstAt) },
            slots = slots,
            modifier = Modifier.offset(y = if (style == ShelfStyle.Cd) (-14).dp else (-10).dp)
        )
    }
}

/**
 * A disc on the rail. Touching it pulls it out of the shelf - up, toward the listener and a
 * little turned - and the record's sheet follows; letting the sheet go slides it back in.
 */
@Composable
private fun CdShelfCell(
    album: ShelfAlbum,
    pulled: Boolean,
    onClick: () -> Unit
) {
    val lift by animateFloatAsState(
        targetValue = if (pulled) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
        label = "cd-lift"
    )
    BoxWithConstraints(
        Modifier
            .padding(horizontal = 6.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .graphicsLayer {
                val l = lift
                scaleX = 1f + 0.10f * l
                scaleY = 1f + 0.10f * l
                translationY = -20.dp.toPx() * l
                rotationZ = 7f * l
                shadowElevation = 14.dp.toPx() * l
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        // The disc fills its cell with three to a row, and grows with a tablet's width.
        val discSize = (maxWidth * 0.84f).coerceIn(58.dp, 172.dp)
        CdDisc(album.art, size = discSize)
        // The plays of the period, a small stamp on the glass at the disc's foot.
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 10.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(VeloIcons.Play, null, tint = Color.White, modifier = Modifier.size(7.dp))
            Spacer(Modifier.width(3.dp))
            Text(
                MomentShelf.numberLabel(album.plays),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 8.5.sp,
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

/** A cover standing on the rail, for the listener who chose the picture design. */
@Composable
private fun CoverShelfCell(
    album: ShelfAlbum,
    pulled: Boolean,
    onClick: () -> Unit
) {
    val lift by animateFloatAsState(
        targetValue = if (pulled) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 280f),
        label = "cover-lift"
    )
    Box(
        Modifier
            .padding(horizontal = 4.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .graphicsLayer {
                val l = lift
                scaleX = 1f + 0.06f * l
                scaleY = 1f + 0.06f * l
                translationY = -12.dp.toPx() * l
                shadowElevation = 10.dp.toPx() * l
            }
            .clickable(onClick = onClick)
    ) {
        ArtImage(
            album.art,
            Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
            corner = 10.dp,
            iconSize = 20.dp
        )
        // The board's shadow on the lower edge of every cover.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(14.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.2f))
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
            Icon(VeloIcons.Play, null, tint = Color.White, modifier = Modifier.size(8.dp))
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
}

// ---------------------------------------------------------------------------
// The filter
// ---------------------------------------------------------------------------

/** A small round key of the shelf's header: the filter, and the shelf's own menu. */
@Composable
fun ShelfKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    badge: Int = 0,
    onClick: () -> Unit
) {
    Box(modifier.size(38.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Velo.Surface)
                .border(0.8.dp, Velo.Line, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = Velo.Text, modifier = Modifier.size(16.dp))
        }
        if (badge > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(Velo.Accent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    badge.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    color = Velo.Bg,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/** The one line that says how the shelf is filtered, with the key that changes it. */
@Composable
fun ShelfFilterPill(
    range: ShelfRange,
    sort: ShelfSort,
    filter: ShelfFilter,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    /** Additional note under the words, such as how many records have a diary. */
    note: String = ""
) {
    val words = listOfNotNull(
        range.label,
        filter.kind.label.takeIf { filter.kind != ShelfKind.All },
        filter.artist?.takeIf { it.isNotBlank() },
        sort.label,
        "일기만".takeIf { filter.diaryOnly }
    ).joinToString(" · ")
    Row(
        modifier
            .clip(CircleShape)
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, CircleShape)
            .clickable(onClick = onOpen)
            .padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(VeloIcons.Filter, "필터", tint = Velo.Text, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(7.dp))
        Column {
            Text(
                words,
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (note.isNotBlank()) {
                Text(
                    note,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.5.sp,
                    color = Velo.Muted2,
                    maxLines = 1
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Icon(VeloIcons.ChevronDown, null, tint = Velo.Muted2, modifier = Modifier.size(14.dp))
    }
}

/**
 * The shelf's filter, as one sheet: the period, the kind of record, one artist, the order,
 * and a switch that keeps only the records with a diary (v2.12.0).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShelfFilterSheet(
    range: ShelfRange,
    onRange: (ShelfRange) -> Unit,
    kind: ShelfKind,
    onKind: (ShelfKind) -> Unit,
    sort: ShelfSort,
    onSort: (ShelfSort) -> Unit,
    artist: String?,
    artists: List<String>,
    onArtist: (String?) -> Unit,
    diaryOnly: Boolean,
    onDiaryOnly: (Boolean) -> Unit,
    diaryCount: Int,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 2.dp, bottom = 22.dp)
                .navigationBarsPadding()
        ) {
            Text("선반 필터", style = MaterialTheme.typography.titleLarge, color = Velo.Text)
            Text(
                "기간과 종류, 아티스트, 순서를 한 번에 고릅니다",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
            Spacer(Modifier.height(16.dp))

            FilterLabel("기간")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(ShelfRange.entries.toList(), key = { "fr-" + it.name }) { option ->
                    FilterChip(option.label, option == range) { onRange(option) }
                }
            }
            Spacer(Modifier.height(14.dp))

            FilterLabel("종류")
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                ShelfKind.entries.forEach { option ->
                    FilterChip(option.label, option == kind) { onKind(option) }
                }
            }
            Spacer(Modifier.height(14.dp))

            FilterLabel("순서")
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                ShelfSort.entries.forEach { option ->
                    FilterChip(option.label, option == sort) { onSort(option) }
                }
            }
            Spacer(Modifier.height(14.dp))

            FilterLabel("아티스트")
            if (artists.isEmpty()) {
                Text(
                    "이 기간에 아티스트가 없습니다",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    item(key = "artist-all") {
                        FilterChip("모든 아티스트", artist == null) { onArtist(null) }
                    }
                    items(artists, key = { "ar-" + it }) { name ->
                        FilterChip(name, artist.equals(name, true)) { onArtist(name) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (diaryOnly) Velo.Accent.copy(alpha = 0.14f) else Velo.Surface2)
                    .border(
                        0.8.dp,
                        if (diaryOnly) Velo.Accent.copy(alpha = 0.5f) else Velo.Line,
                        RoundedCornerShape(14.dp)
                    )
                    .clickable { onDiaryOnly(!diaryOnly) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    VeloIcons.Edit,
                    null,
                    tint = if (diaryOnly) Velo.Accent else Velo.Muted,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "일기 쓴 항목만",
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 15.sp,
                        color = Velo.Text
                    )
                    Text(
                        if (diaryCount == 0) "아직 쓴 일기가 없습니다" else "일기 ${diaryCount}개",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                }
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (diaryOnly) Velo.Accent else Color.Transparent)
                        .border(1.2.dp, if (diaryOnly) Velo.Accent else Velo.Muted2, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (diaryOnly) {
                        Icon(VeloIcons.Check, null, tint = Velo.Bg, modifier = Modifier.size(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = Velo.Muted2,
        modifier = Modifier.padding(bottom = 7.dp)
    )
}

@Composable
fun FilterChip(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = if (active) Velo.Bg else Velo.Text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (active) Velo.Text else Velo.Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

/**
 * The shelf's own 더보기: how it is drawn, and the filter behind it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShelfMenuSheet(
    style: ShelfStyle,
    onStyle: (ShelfStyle) -> Unit,
    onFilter: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 2.dp, bottom = 22.dp)
                .navigationBarsPadding()
        ) {
            Text("Moment Shelf", style = MaterialTheme.typography.titleLarge, color = Velo.Text)
            Text(
                "선반을 보는 방식과 필터",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
            Spacer(Modifier.height(14.dp))
            FilterLabel("디자인")
            ShelfStyle.entries.forEach { option ->
                ShelfStyleRow(option, option == style) { onStyle(option) }
                Spacer(Modifier.height(6.dp))
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Velo.Surface2)
                    .clickable(onClick = onFilter)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Filter, null, tint = Velo.Text, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("필터", style = MaterialTheme.typography.titleMedium, fontSize = 15.sp, color = Velo.Text)
                    Text(
                        "기간 · 종류 · 아티스트 · 순서 · 일기",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                }
                Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(15.dp))
            }
        }
    }
}

@Composable
private fun ShelfStyleRow(style: ShelfStyle, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Velo.Accent.copy(alpha = 0.12f) else Velo.Surface2)
            .border(
                0.8.dp,
                if (active) Velo.Accent.copy(alpha = 0.5f) else Velo.Line,
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (style == ShelfStyle.Cd) {
            CdDisc(null, size = 38.dp, withCase = false)
        } else {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Velo.Surface3)
                    .border(0.8.dp, Velo.Line, RoundedCornerShape(9.dp))
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(style.label, style = MaterialTheme.typography.titleMedium, fontSize = 15.sp, color = Velo.Text)
            Text(
                style.detail,
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 2
            )
        }
        if (active) {
            Icon(VeloIcons.Check, null, tint = Velo.Accent, modifier = Modifier.size(16.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// The record's own sheet, with its diary
// ---------------------------------------------------------------------------

/**
 * A record out of the shelf: the disc, what the period did with it, one key to hear it, and
 * the listener's own line about it - written, edited and deleted here (v2.12.0).
 *
 * The sheet opens from a disc that has just been pulled out of the glass, and the disc above
 * the words is drawn at the same moment: the pull continues into the sheet instead of
 * ending in a jump.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ShelfItemSheet(
    album: ShelfAlbum,
    diary: DiaryEntry?,
    onSaveDiary: (String) -> Unit,
    onDeleteDiary: () -> Unit,
    onPlay: () -> Unit,
    onDismiss: () -> Unit
) {
    val entry = remember(album.key) { Animatable(0f) }
    LaunchedEffect(album.key) {
        entry.snapTo(0f)
        entry.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
    }
    var text by remember(album.key) { mutableStateOf(diary?.text.orEmpty()) }
    var deleting by remember(album.key) { mutableStateOf(false) }
    val changed = text.trim() != diary?.text.orEmpty().trim()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 2.dp, bottom = 22.dp)
                .navigationBarsPadding()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.graphicsLayer {
                        // The disc slides the rest of the way out as the sheet arrives.
                        val p = entry.value
                        translationY = -26.dp.toPx() * (1f - p)
                        scaleX = 0.82f + 0.18f * p
                        scaleY = 0.82f + 0.18f * p
                        rotationZ = 8f * (1f - p)
                        alpha = p
                    }
                ) {
                    CdDisc(album.art, size = 96.dp, withCase = false)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        album.title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 20.sp),
                        color = Velo.Text,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        album.artist,
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (album.single) "싱글" else "앨범",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                ItemNumber(MomentShelf.numberLabel(album.plays) + "회", "이 기간 재생")
                ItemNumber(MomentShelf.durationLabel(album.listenedMs), "감상")
                ItemNumber(MomentShelf.firstListenLabel(album.firstAt), "처음")
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(CircleShape)
                    .background(Velo.Text)
                    .clickable(onClick = onPlay)
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Play, "듣기", tint = Velo.Bg, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "듣기 · ${album.tracks.size}곡",
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 15.sp,
                    color = Velo.Bg,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(20.dp))

            // ---- 내 일기 ----------------------------------------------------
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "내 일기",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text,
                    modifier = Modifier.weight(1f)
                )
                if (diary != null) {
                    Text(
                        com.velomusic.app.data.PlaylistStamp.short(diary.updatedAt) + " 기록",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 76.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Velo.Surface2)
                    .border(0.8.dp, Velo.Line, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                if (text.isEmpty()) {
                    Text(
                        "이 음악에 한 줄 남겨 보세요",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Velo.Muted2
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = { if (it.length <= com.velomusic.app.data.DiaryStore.MAX_LEN) text = it },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Velo.Text),
                    cursorBrush = SolidColor(Velo.Accent),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "${text.length} / ${com.velomusic.app.data.DiaryStore.MAX_LEN}",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = Velo.Muted2,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.End
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(13.dp))
                        .background(if (changed && text.isNotBlank()) Velo.Text else Velo.Surface3)
                        .clickable(enabled = changed && text.isNotBlank()) { onSaveDiary(text) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (diary == null) "일기 저장" else "일기 수정",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (changed && text.isNotBlank()) Velo.Bg else Velo.Muted2
                    )
                }
                if (diary != null) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(13.dp))
                            .background(if (deleting) Velo.Danger.copy(alpha = 0.16f) else Velo.Surface2)
                            .clickable {
                                if (deleting) {
                                    onDeleteDiary()
                                    text = ""
                                    deleting = false
                                } else deleting = true
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (deleting) "한 번 더 누르면 지워집니다" else "지우기",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Danger
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemNumber(value: String, label: String) {
    Column {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 14.sp,
            color = Velo.Text,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.5.sp,
            color = Velo.Muted2,
            maxLines = 1
        )
    }
}
