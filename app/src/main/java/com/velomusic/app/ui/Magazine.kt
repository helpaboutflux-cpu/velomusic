package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import coil.compose.AsyncImage
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track
import com.velomusic.app.ui.theme.Velo

// ---------------------------------------------------------------------------
// The design's building blocks
// ---------------------------------------------------------------------------

/**
 * A card of the magazine layout: a flat fill and one hairline border, nothing else.
 *
 * 1.5.0 removed every shadow in the app. A card now reads through its surface colour and
 * its edge, which is what makes a page of many boxes look settled instead of stacked.
 */
@Composable
fun Modifier.magazineCard(
    radius: Dp = MagazineSpec.CARD_RADIUS_DP.dp,
    fill: Color = Velo.Surface,
    line: Color = Velo.Line,
    elevation: Dp = 0.dp
): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .clip(shape)
        .background(fill)
        .border(0.8.dp, line, shape)
}

/**
 * The very large, tight screen title of the reference: Home, 검색, 보관함, 유튜브, 설정.
 *
 * [leading] takes a small mark before the title (the home's brand mark, which the opening's
 * logo lands on).
 */
@Composable
fun MagazineTitle(
    title: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val size = MagazineSpec.titleSize(maxWidth.value)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(
                    start = MagazineSpec.pad(maxWidth.value).dp,
                    end = 16.dp,
                    top = 20.dp,
                    bottom = 8.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(12.dp))
            }
            Text(
                title,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = size.sp,
                    lineHeight = (size * 1.08f).sp,
                    letterSpacing = (-1.4f).sp
                ),
                fontWeight = FontWeight.Bold,
                color = Velo.Text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            actions()
        }
    }
}

/**
 * The home's brand mark, at the top-left corner of the page.
 *
 * It is the corner the launch's logo flies into: the mark measures itself here with
 * `onGloballyPositioned` and leaves its rectangle in [FlowBounds], so the opening lands on
 * this exact spot and this exact size instead of on an estimate.
 */
@Composable
fun BrandMark(size: Dp = 38.dp, modifier: Modifier = Modifier) {
    val intro = LocalIntro.current
    VeloMark(
        modifier = modifier
            .size(size)
            // While the launch mark is still in the air this header holds the empty place
            // it will land on: the rectangle is measured as usual, but nothing is drawn
            // there, so the travelling mark never overlaps a second copy of itself.
            .graphicsLayer { alpha = IntroHandover.headerAlpha(intro?.value ?: 1f) }
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInRoot()
                FlowBounds.headerLogo = WfRect(bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
    )
}

/** The round white header key (search, settings) of the reference. */
@Composable
fun HeaderCircleButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    active: Boolean = false,
    /**
     * Draw the app's own vector as it always was instead of the Velo UI kit's animated
     * glyph. The 나 tab's gear asked for its original eight-tooth gear back (v2.15.5).
     */
    classicGlyph: Boolean = false
) {
    val shape = CircleShape
    val tap = rememberTapTrigger()
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(if (active) Velo.Text else Velo.Surface)
            .border(0.8.dp, if (active) Velo.Text else Velo.Line, shape)
            .clickable {
                if (!classicGlyph) tap.tap()
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        if (classicGlyph) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (active) Velo.Bg else Velo.Text,
                modifier = Modifier.size(iconSize)
            )
        } else {
            VeloIconGlyph(
                icon = icon,
                tint = if (active) Velo.Bg else Velo.Text,
                trigger = tap.count,
                size = iconSize,
                contentDescription = label,
                active = active
            )
        }
    }
}

/** Section title with the "전체 보기 >" affordance on the right. */
@Composable
fun SectionBar(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    subtitle: String? = null
) {
    // v2.15.30: a page whose paper is the artist picture's own bottom-edge colour (the artist
    // page) provides its ink here; every other page keeps the theme's tokens unchanged.
    val surf = LocalSectionSurface.current
    val titleInk = surf?.ink ?: Velo.Text
    val actionInk = surf?.muted ?: Velo.Muted
    val quietInk = surf?.muted2 ?: Velo.Muted2
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = ScreenPad, end = 12.dp)
            .padding(top = 22.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = titleInk,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = quietInk)
            }
        }
        if (action != null && onAction != null) {
            Row(
                Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(action, style = MaterialTheme.typography.labelLarge, color = actionInk)
                Spacer(Modifier.width(3.dp))
                Icon(VeloIcons.ChevronRight, null, tint = quietInk, modifier = Modifier.size(15.dp))
            }
        }
    }
}

/** v2.15.30: the page surface a SectionBar on the artist page reads (null: the theme's own). */
val LocalSectionSurface = androidx.compose.runtime.compositionLocalOf<ArtistSurfaceColors?> { null }

/** A compact white tile: thumbnail, title, subtitle, chevron. Two per row on the phone. */
@Composable
fun QuickPickTile(
    card: BrowseCard,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier
            .height(84.dp)
            .magazineCard(radius = MagazineSpec.TILE_RADIUS_DP.dp)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtImage(card.thumbnail, Modifier.size(46.dp), corner = 11.dp, iconSize = 18.dp)
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                card.title,
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (card.subtitle.isNotBlank()) {
                Text(
                    card.subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 11.sp,
                    color = Velo.Muted2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(13.dp))
    }
}

/**
 * The big curated card: full-bleed artwork, the title and subtitle printed top-left, the
 * small source label bottom-left and a round play key bottom-right.
 */
@Composable
fun CuratedCard(
    card: BrowseCard,
    width: Dp,
    height: Dp,
    onOpen: () -> Unit,
    onPlay: () -> Unit
) {
    Box(
        Modifier
            .width(width)
            .height(height)
            .containerOrigin(morphKeyOf(card), MagazineSpec.CARD_RADIUS_DP.dp)
            .pressScale(onClick = onOpen, scale = 0.985f)
            .clip(RoundedCornerShape(MagazineSpec.CARD_RADIUS_DP.dp))
            .background(Velo.Surface2)
    ) {
        ArtImage(
            card.thumbnail,
            Modifier.fillMaxSize(),
            corner = MagazineSpec.CARD_RADIUS_DP.dp,
            iconSize = 40.dp
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.46f),
                        0.34f to Color.Black.copy(alpha = 0.10f),
                        0.68f to Color.Black.copy(alpha = 0.16f),
                        1f to Color.Black.copy(alpha = 0.62f)
                    )
                )
        )
        Column(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = 16.dp, end = 16.dp, top = 16.dp)
        ) {
            Text(
                card.title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 21.sp,
                    lineHeight = 26.sp
                ),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (card.subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    card.subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 11.5.sp,
                    color = Color.White.copy(alpha = 0.86f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        // The card's mark: the black-and-white VeloMusic logo, not a word typed in a
        // label style. The bars keep the icon's own shape and sit beside the wordmark.
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VeloMonoMark(
                Modifier.size(13.dp),
                tint = Color.White.copy(alpha = 0.92f)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "VeloMusic",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.3.sp),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.92f)
            )
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 14.dp)) {
            ArtPlayButton(onClick = onPlay, size = 46.dp, art = card.thumbnail)
        }
    }
}

/**
 * The play key drawn over artwork cards, as quiet glass (v2.2.0).
 *
 * The cover itself is blurred inside the circle, under a thin white veil: no rim, no opaque
 * disc, and no frame around the key. Every cover key in the app - 최근 재생, 자주 듣는 곡,
 * 좋아하는 곡과 비슷한 추천, a mood card - draws this one, so they cannot drift apart again.
 * [art] is the cover the key sits on; without it the key is the flat veil it was.
 */
@Composable
fun ArtPlayButton(
    onClick: () -> Unit,
    size: Dp = 40.dp,
    art: String? = null
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (!art.isNullOrBlank()) {
            AsyncImage(
                model = art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (android.os.Build.VERSION.SDK_INT >= 31) {
                            Modifier.blur(12.dp, edgeTreatment = androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)
                        } else Modifier
                    )
            )
            // A dark breath first, so a white key still reads on a pale cover.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.10f))
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.White.copy(alpha = if (art.isNullOrBlank()) 0.20f else 0.18f))
        )
        Icon(VeloIcons.Play, "재생", tint = Color.White, modifier = Modifier.size(size * 0.42f))
    }
}


/**
 * The play key that sits on a cover, in frosted glass.
 *
 * The cover itself is the blur source, so the key shows the artwork's own colours through
 * a soft blur instead of a flat white circle: the picture stays the subject and the key
 * still reads at a glance. The thin light border keeps its edge on a bright cover.
 */
@Composable
fun CoverPlayButton(
    hazeState: HazeState,
    onClick: () -> Unit,
    size: Dp = 40.dp
) {
    Box(
        Modifier
            .size(size)
            .then(
                // A live blur of the cover for a 40dp key, on every card of every row: the
                // sheet draws only when the listener turned the real blur on (v2.14.0).
                if (VeloEffects.lite) {
                    Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                        .border(0.7.dp, Color.White.copy(alpha = 0.26f), CircleShape)
                } else {
                    Modifier.hazeChild(
                        state = hazeState,
                        shape = CircleShape,
                        style = HazeStyle(
                            backgroundColor = Color.Transparent,
                            tints = listOf(HazeTint(Color.White.copy(alpha = 0.16f))),
                            blurRadius = 18.dp,
                            noiseFactor = 0.03f
                        )
                    )
                }
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            VeloIcons.Play,
            "재생",
            tint = Color.White,
            modifier = Modifier.size(size * 0.40f)
        )
    }
}

/** Marks a cover as the source its own play key blurs. */
fun Modifier.coverHazeSource(state: HazeState): Modifier = this.haze(state)

/** A playlist tile of the 2/3/4-column grid: artwork first, then name and length. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistGridCard(
    playlist: Playlist,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null
) {
    Row(
        modifier
            .containerOrigin(morphKeyOf(playlist), MagazineSpec.TILE_RADIUS_DP.dp)
            .height(64.dp)
            // The card gives under the finger and springs back past its size, with a sheen
            // of light across the glass: the press of the reference library.
            .glassPress(
                onClick = onClick,
                onLongClick = onLongPress,
                cornerDp = MagazineSpec.TILE_RADIUS_DP
            )
            .magazineCard(radius = MagazineSpec.TILE_RADIUS_DP.dp)
            .then(
                if (selected) Modifier.border(1.4.dp, Velo.Accent, RoundedCornerShape(MagazineSpec.TILE_RADIUS_DP.dp))
                else Modifier
            )
            .padding(start = 9.dp, end = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlaylistCover(playlist, Modifier.size(40.dp), corner = 10.dp, iconSize = 16.dp)
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                playlist.name,
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // A kept chart carries the day and hour it was saved under its name: the
            // version in the library is the ranking of that moment (v2.12.0).
            val chartNote = if (com.velomusic.app.data.PlaylistStamp.isChart(playlist)) {
                com.velomusic.app.data.PlaylistStamp.short(
                    com.velomusic.app.data.PlaylistStamp.savedAt(playlist)
                )
            } else ""
            Text(
                listOfNotNull(
                    "${playlist.tracks.size}곡",
                    chartNote.takeIf { it.isNotBlank() }?.let { "$it 저장" }
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                fontSize = 11.sp,
                color = Velo.Muted2,
                maxLines = 1
            )
        }
    }
}

/** A numbered suggestion pill of "인기 검색어": number, then the words. */
@Composable
fun NumberedSearchPill(
    index: Int,
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier
            .height(44.dp)
            .magazineCard(radius = 14.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            index.toString(),
            style = MaterialTheme.typography.labelLarge,
            color = Velo.Muted2,
            modifier = Modifier.width(18.dp)
        )
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = Velo.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * One song row, designed to sit inside a white card: 48dp artwork, title, subtitle, a play
 * key and the "more" key. The row itself opens the song.
 */
@Composable
fun CardSongRow(
    track: Track,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onMore: (() -> Unit)? = null,
    /** A history row can be dropped on the spot, without opening the menu. */
    onRemove: (() -> Unit)? = null,
    /**
     * The heart on the row itself (v2.9.3): a song found in a search is saved in one tap
     * instead of through its menu, and the row stays where it is - the results never hide
     * what is already saved.
     */
    onSave: (() -> Unit)? = null,
    /** Whether the song is already in the library, so the heart is drawn filled. */
    saved: Boolean = false,
    subtitle: String? = null,
    /**
     * The artist line under the title, when it is a way into the artist's page (v2.13.0):
     * the listener asked for a tap on a search result's artist name to open the artist.
     * The line keeps its look; only its own width becomes a target.
     */
    onSubtitleClick: (() -> Unit)? = null,
    current: Boolean = false,
    playing: Boolean = false,
    showDivider: Boolean = true,
    /** Long-press selection mode: a tick on the cover, and the tap toggles the row. */
    selected: Boolean = false,
    selecting: Boolean = false,
    onLongClick: (() -> Unit)? = null
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (onLongClick != null) {
                        // The platform's own tap/long-press rules: a scrolling finger
                        // never opens a row (v2.15.5).
                        Modifier.tapOrLongPress(onClick = onClick, onLongClick = onLongClick)
                    } else {
                        Modifier.pressScale(onClick = onClick, scale = 0.99f)
                    }
                )
                .graphicsLayer { alpha = if (selecting && !selected) 0.55f else 1f }
                .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                ArtImage(track.thumbnail, Modifier.size(48.dp), corner = 11.dp, iconSize = 18.dp)
                if (current) NowPlayingOverlay(playing, corner = 11.dp, modifier = Modifier.size(48.dp))
                if (selecting) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(11.dp))
                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = if (selected) 0.35f else 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(if (selected) Velo.Text else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.30f)),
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
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 14.5.sp,
                    color = if (current) Velo.Text else Velo.Text,
                    fontWeight = if (current) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle ?: track.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 12.sp,
                    color = Velo.Muted2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (onSubtitleClick != null) {
                        // Some height and width of its own, or the target is the thin line
                        // of 12sp text and nothing else.
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onSubtitleClick)
                            .padding(horizontal = 2.dp, vertical = 3.dp)
                    } else Modifier
                )
            }
            if (onSave != null) {
                IconAction(
                    if (saved) VeloIcons.Heart else VeloIcons.HeartOutline,
                    if (saved) "보관함에서 빼기" else "보관함에 저장",
                    onSave,
                    size = 17.dp,
                    tint = if (saved) Velo.Accent else Velo.Muted2
                )
            }
            IconAction(VeloIcons.Play, "재생", onPlay, size = 17.dp, tint = Velo.Text)
            if (onRemove != null) {
                IconAction(VeloIcons.Close, "기록에서 삭제", onRemove, size = 15.dp, tint = Velo.Muted2)
            }
            if (onMore != null) {
                IconAction(VeloIcons.More, "더보기", onMore, size = 17.dp, tint = Velo.Muted2)
            }
        }
        if (showDivider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 70.dp)
                    .height(0.8.dp)
                    .background(Velo.Line)
            )
        }
    }
}

/** A white card that groups rows together, with the reference's corner radius. */
@Composable
fun CardGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .fillMaxWidth()
            .magazineCard()
            .padding(vertical = 2.dp),
        content = content
    )
}

/** A wide gradient card used for the listening recap block in the library. */
@Composable
fun RecapMagazineCard(
    plays: Int,
    artists: Int,
    hours: String,
    period: String,
    artwork: String?,
    onOpen: () -> Unit,
    onOpenStats: (() -> Unit)? = null
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(210.dp)
            .magazineCard(radius = 24.dp, fill = Velo.Surface)
    ) {
        // A soft lavender field, as in the reference; the last artwork sits on the right.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            if (Velo.isDark) Color(0xFF1D1A2B) else Color(0xFFEDE9F7),
                            if (Velo.isDark) Color(0xFF17151F) else Color(0xFFF7F5FB)
                        )
                    )
                )
        )
        if (artwork != null) {
            ArtImage(
                artwork,
                Modifier
                    .fillMaxHeight()
                    .width(190.dp)
                    .align(Alignment.CenterEnd),
                corner = 24.dp,
                iconSize = 30.dp
            )
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(230.dp)
                    .align(Alignment.CenterEnd)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                if (Velo.isDark) Color(0xFF1B1826) else Color(0xFFF3F0FA),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp)
        ) {
            Text(
                "나의 청취 통계 & Moment",
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                color = Velo.Text,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(period, style = MaterialTheme.typography.labelMedium, color = Velo.Muted)
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                RecapNumber(plays.toString(), "총 재생 곡 수")
                RecapNumber(artists.toString(), "아티스트")
                RecapNumber(hours, "총 감상 시간(시간)")
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.14f else 0.92f))
                        .clickable(onClick = onOpen)
                        .padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Moment 다시 보기", style = MaterialTheme.typography.labelLarge, color = Velo.Text)
                    Spacer(Modifier.width(4.dp))
                    Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted, modifier = Modifier.size(15.dp))
                }
                if (onOpenStats != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "통계 자세히",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Text.copy(alpha = 0.8f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.10f else 0.7f))
                            .clickable(onClick = onOpenStats)
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RecapNumber(value: String, label: String) {
    Column {
        Text(
            value,
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
            color = Velo.Text,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = Velo.Muted, maxLines = 1)
    }
}

/** A grouped block of the settings screen: a card with its own title and contents. */
@Composable
fun SettingGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .fillMaxWidth()
            .magazineCard(radius = 24.dp)
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp),
            color = Velo.Text,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))
        content()
    }
}

/** The icon + title + subtitle + chevron row of the settings and account cards. */
@Composable
fun InfoRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    showDivider: Boolean = true
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Velo.Surface2),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = Velo.Text, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text, maxLines = 1)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else if (onClick != null) {
                Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(17.dp))
            }
        }
        if (showDivider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 45.dp)
                    .height(0.8.dp)
                    .background(Velo.Line)
            )
        }
    }
}

/** The capsule filter row of the library: one white capsule per view. */
@Composable
fun CapsuleFilter(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = ScreenPad),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            val active = option == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .magazineCard(
                        radius = 20.dp,
                        fill = if (active) Velo.Text else Velo.Surface,
                        line = if (active) Velo.Text else Velo.Line
                    )
                    .clickable { onSelect(option) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    option,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) Velo.Bg else Velo.Muted,
                    maxLines = 1,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** The pagination-free section label used by the results lists. */
@Composable
fun CountLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = Velo.Muted,
        modifier = Modifier.padding(start = ScreenPad, top = 14.dp, bottom = 8.dp)
    )
}

/** Colour of a mood card's scrim: dark ink so white type always reads. */
@Composable
fun moodScrim(): Brush = Brush.verticalGradient(
    listOf(
        Color.Black.copy(alpha = 0.30f),
        Color.Black.copy(alpha = 0.18f),
        Color.Black.copy(alpha = 0.62f)
    )
)

/** Pads a list so the last row clears the floating chrome. */
val MagazineListInset: Dp = NavStackInset
