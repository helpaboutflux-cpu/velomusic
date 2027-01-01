package com.velomusic.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import kotlin.math.abs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.PlayerState
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatDuration

// ---------------------------------------------------------------------------
// Artwork
// ---------------------------------------------------------------------------

/**
 * An image request that survives recomposition (v2.14.2).
 *
 * `AsyncImage(model = ImageRequest.Builder(context)....build())` builds a new request on every
 * recomposition of the row that holds it - and a list recomposes on every scroll, every
 * selection, every playhead of the song on the bar. The request is remembered by its data and
 * its fade, so a row that redraws hands the same request back to the loader: no new object,
 * no second dispatch, no second fade of a picture that is already there.
 *
 * The fade is 90ms rather than 220 (v2.14.5): a quick scroll asks for a few dozen pictures at
 * once, and every one of them spent a fifth of a second redrawing itself, on frames that were
 * already the ones the list needed. 90ms is still a soft arrival and a third of the cost.
 */
@Composable
fun rememberImageRequest(
    model: Any?,
    crossfadeMs: Int = 90,
    lightweight: Boolean = false,
    /** v2.15.23: false decodes into a software bitmap the CPU can read (the artist hero
     *  samples its pixels for the page colour); a hardware bitmap throws on getPixels. */
    allowHardware: Boolean = true
): ImageRequest {
    val context = LocalContext.current
    return remember(context, model, crossfadeMs, lightweight, allowHardware) {
        ImageRequest.Builder(context).data(model).crossfade(crossfadeMs).apply {
            // v2.15.10: a list thumbnail needs no alpha channel - RGB_565 halves the decoded
            // bitmap's memory on a long scroll. The disk cache is Coil's own 128MB one
            // (VeloApp.newImageLoader) and stays on for every cover. Heroes ask for full
            // colour (lightweight = false), so their quality is untouched.
            if (lightweight) bitmapConfig(android.graphics.Bitmap.Config.RGB_565)
            // v2.15.23: a picture whose pixels are read must not be a hardware bitmap.
            if (!allowHardware) allowHardware(false)
        }.build()
    }
}

/**
 * Artwork, at the sharpest still YouTube has for it. A still that the server refuses steps
 * down a size instead of leaving the card empty, and the refusal is remembered so the next
 * row that shows the same video starts at the level that works.
 */
@Composable
fun ArtImage(
    url: String?,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp,
    iconSize: Dp = 26.dp,
    /** List thumbnails decode as RGB_565 (half the bitmap memory); big heroes pass false. */
    lightweight: Boolean = true
) {
    val sources = remember(url) { Thumbs.ladder(url) }
    var attempt by remember(url) { mutableIntStateOf(0) }
    val model = sources.getOrNull(attempt)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(Brush.linearGradient(listOf(Velo.Surface2, Velo.Surface3))),
        contentAlignment = Alignment.Center
    ) {
        if (model != null) {
            AsyncImage(
                model = rememberImageRequest(model, lightweight = lightweight),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = {
                    Thumbs.markBroken(model)
                    if (attempt < sources.lastIndex) attempt++
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(VeloIcons.Wave, contentDescription = null, tint = Velo.Muted2, modifier = Modifier.size(iconSize))
        }
    }
}

/**
 * Two or three pieces of artwork fanned out like records in a crate. Used on the mood cards
 * in search and the big number cards in the library.
 */
@Composable
fun ArtStack(
    thumbs: List<String?>,
    size: Dp = 58.dp,
    corner: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    Box(modifier.size(size * 1.75f, size)) {
        val items = thumbs.filterNotNull().take(3)
        when (items.size) {
            0 -> {}
            1 -> ArtImage(items[0], Modifier.size(size).align(Alignment.CenterEnd), corner = corner)
            2 -> {
                ArtImage(items[0], Modifier.size(size).align(Alignment.CenterStart).rotate(-8f), corner = corner)
                ArtImage(items[1], Modifier.size(size * 0.84f).align(Alignment.CenterEnd).rotate(7f), corner = corner)
            }
            else -> {
                ArtImage(items[0], Modifier.size(size * 0.9f).align(Alignment.CenterStart).rotate(-9f), corner = corner)
                ArtImage(items[1], Modifier.size(size * 0.82f).align(Alignment.CenterEnd).rotate(8f), corner = corner)
                ArtImage(
                    items[2],
                    Modifier.size(size * 0.5f).align(Alignment.BottomEnd).rotate(-4f),
                    corner = (corner.value - 3f).dp
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Headers and section labels
// ---------------------------------------------------------------------------

/** The very large screen title ("홈", "검색", "보관함"). */
@Composable
fun BigTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = ScreenPad, end = 12.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineLarge, color = Velo.Text)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = Velo.Muted2)
            }
        }
        actions()
    }
}

@Composable
fun ScreenHeader(kicker: String?, title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = ScreenPad, end = 12.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            if (kicker != null) {
                Text(kicker, style = MaterialTheme.typography.labelMedium, color = Velo.Muted)
            }
            Text(title, style = MaterialTheme.typography.headlineLarge, color = Velo.Text)
        }
        actions()
    }
}

/** Section title with the chevron the reference app puts after it. */
@Composable
fun SectionHeader(
    title: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    onOpen: (() -> Unit)? = null,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPad)
            .padding(top = 26.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = Velo.Text)
                if (onOpen != null) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        VeloIcons.ChevronRight,
                        contentDescription = null,
                        tint = Velo.Muted2,
                        modifier = Modifier
                            .size(20.dp)
                            .pressScale(onClick = onOpen, scale = 0.9f)
                    )
                }
            }
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = Velo.Muted2)
            }
        }
        if (action != null && onAction != null) {
            Text(
                action,
                style = MaterialTheme.typography.labelLarge,
                color = Velo.Muted,
                modifier = Modifier
                    .pressScale(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Rows and cards
// ---------------------------------------------------------------------------

@Composable
fun NowPlayingOverlay(
    playing: Boolean,
    corner: Dp = 11.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(Color.Black.copy(alpha = 0.42f)),
        contentAlignment = Alignment.Center
    ) {
        PlayingBars(color = Color.White, animate = playing)
    }
}

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    showArtist: Boolean = true,
    highlight: Boolean = false,
    current: Boolean = false,
    playing: Boolean = false,
    number: Int? = null,
    subtitleExtra: String? = null,
    /** A long press starts a selection (v2.7.0). */
    onLongClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(onClick = onClick, scale = 0.985f, onLongClick = onLongClick)
            .padding(horizontal = ScreenPad, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (number != null) {
            Text(
                number.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = if (current) Velo.Accent else Velo.Muted2,
                modifier = Modifier.width(26.dp)
            )
        }
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        } else {
            Box {
                ArtImage(track.thumbnail, Modifier.size(52.dp), corner = 12.dp)
                if (current) NowPlayingOverlay(playing, corner = 12.dp, modifier = Modifier.size(52.dp))
            }
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                color = when {
                    current || highlight -> Velo.AccentSoft
                    else -> Velo.Text
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showArtist) {
                Text(
                    listOfNotNull(track.artist.takeIf { it.isNotBlank() }, subtitleExtra).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (track.durationSec > 0) {
            Text(formatDuration(track.durationSec), style = MaterialTheme.typography.labelMedium, color = Velo.Muted2)
        }
        if (onMore != null) {
            IconAction(VeloIcons.More, "더보기", onMore, size = 18.dp, tint = Velo.Muted2)
        }
    }
}

@Composable
fun TrackCard(
    track: Track,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
    width: Dp = 150.dp,
    subtitle: String? = null,
    current: Boolean = false,
    playing: Boolean = false
) {
    Column(
        modifier = Modifier
            .width(width)
            .pressScale(onClick = onClick)
    ) {
        Box {
            ArtImage(track.thumbnail, Modifier.size(width), corner = 16.dp)
            if (current) {
                NowPlayingOverlay(playing, corner = 16.dp, modifier = Modifier.size(width))
            }
            if (onMore != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable { onMore() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.More, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            track.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 14.sp,
            color = Velo.Text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 19.sp
        )
        Text(
            subtitle ?: track.artist,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = Velo.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AlbumCard(card: BrowseCard, onClick: () -> Unit, size: Dp = 150.dp) {
    Column(
        modifier = Modifier
            .width(size)
            .pressScale(onClick = onClick)
    ) {
        ArtImage(card.thumbnail, Modifier.size(size), corner = 16.dp)
        Spacer(Modifier.height(9.dp))
        Text(
            card.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 14.sp,
            color = Velo.Text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 19.sp
        )
        Text(
            if (card.pageType.contains("ARTIST")) "아티스트" else card.subtitle,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = Velo.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun VideoRow(track: Track, onClick: () -> Unit, onMore: (() -> Unit)? = null) {
    VideoCard(track = track, onClick = onClick, onMore = onMore)
}

/**
 * A video as a white card: the still on the left with its length, the title and channel on
 * the right, exactly as the reference prints the recommended videos.
 */
@Composable
fun VideoCard(
    track: Track,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
    showArrow: Boolean = true,
    /** v2.15.14: the channel name opens the channel's own YouTube page, not the artist page. */
    onChannelClick: (() -> Unit)? = null,
    /** A long press starts a selection of several rows (v2.7.0). */
    onLongPress: (() -> Unit)? = null,
    /** null when no selection is active; true/false once one is. */
    selected: Boolean? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .magazineCard(radius = 18.dp)
            .pressScale(onClick = onClick, scale = 0.99f, onLongClick = onLongPress)
            .padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(138.dp)
                .height(82.dp)
        ) {
            ArtImage(track.thumbnail, Modifier.fillMaxSize(), corner = 13.dp, iconSize = 26.dp)
            if (selected != null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(13.dp))
                        .background(Color.Black.copy(alpha = if (selected) 0.34f else 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(if (selected) Velo.Text else Color.White.copy(alpha = 0.34f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            androidx.compose.material3.Icon(
                                VeloIcons.Check,
                                "선택됨",
                                tint = Velo.Bg,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
            }
            if (track.durationSec > 0) {
                Text(
                    formatDuration(track.durationSec),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 14.sp,
                color = Velo.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 19.sp
            )
            Spacer(Modifier.height(3.dp))
            Text(
                track.artist,
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 12.sp,
                color = Velo.Muted2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (onChannelClick != null && track.artist.isNotBlank()) {
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onChannelClick)
                } else Modifier
            )
        }
        if (onMore != null) {
            IconAction(VeloIcons.More, "더보기", onMore, size = 17.dp, tint = Velo.Muted2)
        } else if (showArrow) {
            Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
fun VideoRowOld(track: Track, onClick: () -> Unit, onMore: (() -> Unit)? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(onClick = onClick, scale = 0.985f)
            .padding(horizontal = ScreenPad, vertical = 9.dp)
    ) {
        Box {
            ArtImage(track.thumbnail, Modifier.fillMaxWidth().height(190.dp), corner = 16.dp, iconSize = 34.dp)
            if (track.durationSec > 0) {
                Text(
                    formatDuration(track.durationSec),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    track.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onMore != null) {
                IconAction(VeloIcons.More, "더보기", onMore, size = 20.dp, tint = Velo.Muted2)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Buttons
// ---------------------------------------------------------------------------

@Composable
fun IconAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    size: Dp = 22.dp,
    tint: Color = Velo.Text,
    enabled: Boolean = true,
    background: Color? = null
) {
    // Velo UI icon motion (v2.15.4): the glyph moves once on the tap, never on its own.
    val tap = rememberTapTrigger()
    Box(
        modifier = Modifier
            .size(if (size > 20.dp) 40.dp else 36.dp)
            .clip(CircleShape)
            .then(if (background != null) Modifier.background(background) else Modifier)
            .clickable(enabled = enabled) {
                tap.tap()
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        VeloIconGlyph(
            icon = icon,
            tint = if (enabled) tint else Velo.Muted2,
            trigger = tap.count,
            size = size,
            contentDescription = label
        )
    }
}

/** Round frosted button used in screen headers and over artwork. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    tint: Color = Velo.Text,
    active: Boolean = false,
    fill: Color = Velo.GlassSoft
) {
    val shape = CircleShape
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .then(if (active) Modifier.background(Color.White) else Modifier)
            .then(if (active) Modifier else Modifier.glass(shape = shape, fill = fill, borderAlpha = 0.10f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (active) Color.Black else tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun PlayCircleButton(
    playing: Boolean,
    onToggle: () -> Unit,
    size: Dp = 62.dp,
    background: Color = Velo.Text,
    foreground: Color = Velo.Bg
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (playing) VeloIcons.Pause else VeloIcons.Play,
            contentDescription = if (playing) "일시정지" else "재생",
            tint = foreground,
            modifier = Modifier.size(size * 0.4f)
        )
    }
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .then(
                if (selected) Modifier.background(Velo.Text)
                else Modifier.background(Velo.wash(0.07f))
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Velo.Bg else Velo.Muted,
            maxLines = 1
        )
    }
}

/** A row of filter chips that scrolls sideways when it does not fit. */
@Composable
fun ChipRow(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = ScreenPad),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            Pill(option, option == selected) { onSelect(option) }
        }
    }
}

/** Small outlined label such as "스트리밍" next to the song title. */
@Composable
fun AudioBadge(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = Velo.Text.copy(alpha = 0.82f),
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Velo.wash(0.10f))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

/** The codec chip next to the title, the way the reference player labels the stream. */
@Composable
fun CodecBadge(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
        color = Color.White.copy(alpha = 0.86f),
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .border(0.8.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(5.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

// ---------------------------------------------------------------------------
// Floating bars
// ---------------------------------------------------------------------------

/**
 * The floating mini player. Same glass as the navigation capsule below it, with the
 * playhead on its own thin line.
 *
 * The bar reports its own card and cover rectangles to [FlowBounds] on every layout pass:
 * the player's opening and closing are a lerp between those measured rectangles and the full
 * screen, so the move starts at this card wherever it happens to sit (a phone, a DeX window,
 * a tablet with a rail), never at a hard-coded guess.
 */
@Composable
fun MiniPlayer(
    state: PlayerState,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    /**
     * The full player's own progress, shared so an upward drag on the bar grows the player
     * under the finger instead of firing an open animation after the tap.
     */
    expandProgress: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null
) {
    val track = state.current ?: return
    // v2.14.9: the bar used to read rememberPlaybackPosition() here without drawing it, which
    // cost the bar (and its glass chain) a recomposition ten times a second while a song
    // played and a binder call every half second while paused. The playhead is drawn by the
    // screens that show it, not by the mini player.
    val scope = rememberCoroutineScope()
    // The bar's own collapse follows the listener's pace, like the player it grows into.
    val flowSpeed = LocalFlowSpeed.current
    // How far the bar has been pushed sideways: the finger's own distance while dragging,
    // then a short flight out and in when the drag becomes a skip (v2.2.0).
    val swipeOffset = remember { androidx.compose.animation.core.Animatable(0f) }
    // While the player is growing out of this bar (or shrinking back into it), the sheet
    // draws this same row inside its moving card. The bar keeps its glass and hides its own
    // words for those frames, so the two copies can never be seen sliding apart. The last
    // tenth of a close crossfades the row back in instead of switching it on: read in the
    // layer, so not one frame of the move recomposes this bar.

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInRoot()
                // v2.15.25: the dock this bar sits in slides down out of the screen while the
                // player opens (App.kt), and a layout pass reports the translated rect - off
                // the bottom of the screen. The flight always lands on the bar at rest, so a
                // measurement is only recorded while the dock is home (restingDockRect keeps
                // the last resting rect otherwise).
                val expand = expandProgress?.value ?: 0f
                FlowBounds.miniCard = WaterFlow.restingDockRect(
                    FlowBounds.miniCard,
                    WfRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
                    expand
                )
            }
    ) {
        // The frosted surface is its own layer so the hand-over can fade it: while the
        // player's card grows out of this bar - and while it comes back down - the glass and
        // its backdrop blur dissolve instead of being switched on in the last frame. The
        // layer is read from the shared animation, so no frame of the move recomposes it.
        //
        // The curve is the water flow's own (WaterFlow.barGlassIn), which spreads the fade
        // over the whole time the bar is on screen: a blur that arrived only in the last
        // tenth of the collapse read as a bar that turned frosted in one step (v2.9.1).
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val progress = expandProgress?.value ?: 0f
                    alpha = WaterFlow.barGlassIn(progress)
                }
                .glass(
                    shape = VeloShapes.Bar,
                    fill = Velo.Glass,
                    // v2.15.27: the collapsed mini player is the reference strength every
                    // floating bar (this one and the bottom capsule below it) is built from.
                    borderAlpha = GlassBarStyle.BORDER_ALPHA,
                    borderWidth = GlassBarStyle.BORDER_WIDTH_DP.dp,
                    blurRadius = GlassBarStyle.BLUR_RADIUS_DP.dp
                )
        )
        // The same room on both sides, above and below: the cover used to sit nearer
        // the right edge than the left, which read as a leaning bar (v2.6.0).
        Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
        MiniPlayerRow(
            state = state,
            track = track,
            onPlayPause = onPlayPause,
            onNext = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val progress = expandProgress?.value ?: 0f
                    // v2.15.22: the bar's whole row rides the bar's own hand-over (the
                    // wrapper's graphicsLayer alpha = WaterFlow.miniBarHandover, App.kt), so
                    // the row itself stays whole: it used to be hidden on its own until the
                    // last 0.10 of the move, which left the bar's words absent while the
                    // card's copy was already fading out ("탁 바뀌는게 보여").
                    alpha = 1f
                    translationX = swipeOffset.value
                }
                .pointerInput(expandProgress, track.id) {
                    // One gesture, two axes (v2.2.0). Up grows the player exactly as before;
                    // left and right push the bar aside and start the previous or the next
                    // song. The first axis to pass touch slop owns the drag, so a vertical
                    // open is never mistaken for a skip while the finger wobbles sideways.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var axis = 0 // 0 undecided, 1 horizontal, 2 vertical
                        var totalX = 0f
                        var totalY = 0f
                        var lastX = 0f
                        val slop = viewConfiguration.touchSlop
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUp()) {
                                break
                            }
                            val delta = change.positionChange()
                            totalX += delta.x
                            totalY += delta.y
                            if (axis == 0 && (abs(totalX) > slop || abs(totalY) > slop)) {
                                axis = if (abs(totalX) > abs(totalY)) 1 else 2
                                if (axis == 2 && expandProgress == null) axis = 0
                            }
                            if (axis == 1) {
                                lastX = totalX
                                scope.launch { swipeOffset.snapTo(totalX * 0.9f) }
                                change.consume()
                            } else if (axis == 2 && expandProgress != null) {
                                val step = if (size.height > 0) delta.y / size.height.toFloat() else 0f
                                val next = (expandProgress.value - step).coerceIn(0f, 1f)
                                scope.launch { expandProgress.snapTo(next) }
                                change.consume()
                            }
                        }
                        if (axis == 1) {
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            val direction = SwipeSkip.direction(lastX, width)
                            if (direction != 0) {
                                scope.launch {
                                    val out = SwipeSkip.exitOffset(direction, width)
                                    swipeOffset.animateTo(out * 0.72f, tween(110))
                                    if (direction < 0) PlaybackManager.previous() else PlaybackManager.next()
                                    swipeOffset.snapTo(-out * 0.32f)
                                    swipeOffset.animateTo(0f, spring(stiffness = 380f, dampingRatio = 0.86f))
                                }
                            } else {
                                scope.launch { swipeOffset.animateTo(0f, spring(stiffness = 420f, dampingRatio = 0.9f)) }
                            }
                        } else if (axis == 2 && expandProgress != null) {
                            if (expandProgress.value > 0.22f) onOpen()
                            else scope.launch {
                                expandProgress.animateTo(
                                    0f,
                                    androidx.compose.animation.core.tween(
                                        durationMillis = WaterFlow.playerFlowMs(flowSpeed, expandProgress.value),
                                        // v2.15.31: a drag-down release folds on the close curve.
                                        easing = WaterFlow.CLOSE_FLOW_EASE
                                    )
                                )
                            }
                        }
                    }
                }
                .pressScale(onClick = onOpen, scale = 0.985f),
            // v2.15.31: the bar's real title / artist Column reports its own rectangle (the
            // exact p = 0 place for the flying title), gated at rest like the card and tile.
            onTextBounds = { measured ->
                val expand = expandProgress?.value ?: 0f
                FlowBounds.miniText = WaterFlow.restingDockRect(
                    FlowBounds.miniText,
                    measured,
                    expand
                )
            },
            cover = {
                // v2.15.22: the tile cross-fades with the flying cover over the first 0.05 of
                // the move (WaterFlow.miniTileHandover) - the same span the flying cover
                // fades in over - so the cover never blinks or snaps at either end.
                val progress = expandProgress?.value ?: 0f
                Box(Modifier.graphicsLayer { alpha = WaterFlow.miniTileHandover(progress) }) {
                    ArtImage(
                        track.thumbnail,
                        Modifier
                            .size(44.dp)
                            .onGloballyPositioned { coordinates ->
                                val bounds = coordinates.boundsInRoot()
                                // v2.15.25: the same resting-rect rule as the card above - the
                                // tile the flight lands on is the tile at rest, never the
                                // dock's translated copy at the bottom of the screen.
                                val expand = expandProgress?.value ?: 0f
                                FlowBounds.miniCover = WaterFlow.restingDockRect(
                                    FlowBounds.miniCover,
                                    WfRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
                                    expand
                                )
                            },
                        corner = 10.dp
                    )
                }
            }
        )
        }
    }
}

/**
 * The mini player's one row: cover, title, artist, keys.
 *
 * It is a function of its own because the player's sheet draws the same row inside its moving
 * card during the hand-over - with the cover slot left empty, since the flying cover is drawn
 * by the sheet itself and must not be drawn twice.
 */
@Composable
fun MiniPlayerRow(
    state: PlayerState,
    track: Track,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    cover: @Composable () -> Unit = { ArtImage(track.thumbnail, Modifier.size(44.dp), corner = 10.dp) },
    /** v2.15.31: reports the real title / artist Column bounds (root pixels) on every layout. */
    onTextBounds: ((WfRect) -> Unit)? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        cover()
        Spacer(Modifier.width(12.dp))
        Column(
            Modifier
                .weight(1f)
                .then(
                    if (onTextBounds != null) {
                        Modifier.onGloballyPositioned { coordinates ->
                            val b = coordinates.boundsInRoot()
                            onTextBounds(WfRect(b.left, b.top, b.right, b.bottom))
                        }
                    } else Modifier
                )
        ) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 14.5.sp,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOfNotNull(track.artist.takeIf { it.isNotBlank() }, track.album).joinToString(" — "),
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 11.5.sp,
                color = Velo.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconAction(
            if (state.playing) VeloIcons.Pause else VeloIcons.Play,
            if (state.playing) "일시정지" else "재생",
            onPlayPause,
            size = 24.dp,
            tint = Velo.Text
        )
        IconAction(VeloIcons.Next, "다음 곡", onNext, size = 22.dp, tint = Velo.Text)
    }
}

/**
 * Equaliser bars. They animate only while something is playing so a paused queue does not
 * look like it is running.
 */
@Composable
fun PlayingBars(color: Color = Velo.Accent, animate: Boolean = true) {
    // The four bars are only animated while something is playing (v2.14.2). The infinite
    // transition used to run either way and write four values every frame, so a paused row
    // - or a player standing still - kept waking the screen up to draw the same picture.
    val heights = if (animate) {
        val transition = rememberInfiniteTransition(label = "bars")
        val b1 by transition.animateFloat(
            initialValue = 0.35f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "b1"
        )
        val b2 by transition.animateFloat(
            initialValue = 1f, targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(430), RepeatMode.Reverse), label = "b2"
        )
        val b3 by transition.animateFloat(
            initialValue = 0.5f, targetValue = 0.9f,
            animationSpec = infiniteRepeatable(tween(610), RepeatMode.Reverse), label = "b3"
        )
        val b4 by transition.animateFloat(
            initialValue = 0.8f, targetValue = 0.4f,
            animationSpec = infiniteRepeatable(tween(380), RepeatMode.Reverse), label = "b4"
        )
        listOf(b1, b2, b3, b4)
    } else {
        listOf(0.6f, 1f, 0.7f, 0.45f)
    }
    Row(
        modifier = Modifier.height(15.dp).width(20.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        heights.forEach { h ->
            Box(
                Modifier
                    .width(3.dp)
                    .height((15 * h).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// States
// ---------------------------------------------------------------------------

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 60.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Velo.Accent, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
    }
}

@Composable
fun EmptyBox(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 54.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(54.dp).clip(CircleShape).background(Velo.wash(0.06f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = Velo.Muted, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Velo.Muted)
    }
}

@Composable
fun ErrorBox(message: String, onRetry: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = Velo.Muted)
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(Velo.wash(0.07f))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Refresh, null, tint = Velo.Text, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("다시 시도", style = MaterialTheme.typography.labelLarge, color = Velo.Text)
            }
        }
    }
}

@Composable
fun NoticeBar(text: String, onDismiss: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(VeloShapes.Inline)
            .background(if (Velo.isDark) Color.White.copy(alpha = 0.08f) else Velo.Surface2)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(VeloIcons.Info, null, tint = Velo.AccentSoft, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Velo.AccentSoft, modifier = Modifier.weight(1f))
        if (onDismiss != null) {
            IconAction(VeloIcons.Close, "닫기", onDismiss, size = 15.dp, tint = Velo.Muted)
        }
    }
}

@Composable
fun DividerLine(modifier: Modifier = Modifier, alpha: Float = 0.07f) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Velo.wash(alpha)))
}

@Composable
fun SearchPill(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Velo.Text),
        cursorBrush = SolidColor(Velo.Accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { innerTextField ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .clip(CircleShape)
                    .background(Velo.wash(0.07f))
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Search, null, tint = Velo.Muted, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(11.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = Velo.Muted2)
                    }
                    innerTextField()
                }
                if (trailing != null) trailing()
            }
        }
    )
}
