package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.velomusic.app.ui.theme.Velo
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild

// ---------------------------------------------------------------------------
// One set of design tokens for every screen
// ---------------------------------------------------------------------------

/** Horizontal gutter shared by every screen, header and list row. */
val ScreenPad: Dp = 20.dp

/** Space a scrolling screen keeps clear at the bottom for the bar stack.
 *  The shell lowers it on a tablet, where the bar sits under the content instead of over it. */
var NavStackInset by mutableStateOf(196.dp)

object VeloShapes {
    /** Album / mood cards. */
    val Card = RoundedCornerShape(16.dp)

    /** Artwork inside a list row, playlist covers, thumbnails. */
    val Thumb = RoundedCornerShape(12.dp)

    /** Floating bars: mini player, sheets. */
    val Bar = RoundedCornerShape(24.dp)

    /** Small inline surfaces: notice, next-up bar, inputs. */
    val Inline = RoundedCornerShape(14.dp)

    val Pill = CircleShape
}

/**
 * The Haze state of the screen that is currently being blurred. Floating glass is drawn
 * on top of a source node marked with [haze]; the local is how each bar finds that source
 * without every call site threading it through.
 */
val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

/**
 * Frosted glass over the content behind it.
 *
 * On a screen that provides a [HazeState] this is a real backdrop blur: the pixels behind
 * the shape are blurred with a RenderEffect (API 31+) and tinted, so text scrolling under
 * the bar melts away instead of showing through. On older devices, or where no source is
 * registered, it falls back to the translucent gradient that still reads as a sheet.
 *
 * The fill stays fairly transparent on purpose: the bar has to let the blurred backdrop
 * through, otherwise the blur is covered by an almost opaque scrim and never reads.
 */
@Composable
fun Modifier.glass(
    shape: Shape = VeloShapes.Bar,
    fill: Color = Velo.Glass,
    borderAlpha: Float = 0.14f,
    borderWidth: Dp = 0.7.dp,
    blurRadius: Dp = 28.dp
): Modifier {
    val state = LocalHazeState.current
    // The bar is a frosted panel, not a see-through one: the backdrop blur melts what is
    // behind it, and the fill stays a bright, almost opaque frost on top (0.85-0.92 white
    // in light mode). Lowering the alpha instead let artwork and text show through
    // unblurred wherever the blur was thin, which is what made light mode look messy.
    val frost = if (Velo.isDark) {
        fill.copy(alpha = fill.alpha.coerceIn(0.32f, 0.62f))
    } else {
        Color.White.copy(alpha = 0.92f)
    }
    // A live backdrop blur is a full-frame texture and a blur pass per bar per frame. A
    // low-RAM device, a build without RenderEffect, or the listener's "효과 줄이기" keeps
    // the same bar as an opaque frost instead (v2.13.0).
    val blur = state != null && !VeloEffects.lite
    val radius = if (VeloEffects.lite) blurRadius * 0.5f else blurRadius
    val base = if (blur) {
        // The shape overload clips to [shape] internally (`clip(shape).hazeChild(...)`), so
        // no extra .clip() is applied here: the previous double clip is gone.
        this.hazeChild(
            state = state!!,
            shape = shape,
            style = HazeStyle(
                backgroundColor = if (Velo.isDark) Velo.Bg else Color.White,
                tints = listOf(HazeTint(frost)),
                blurRadius = radius,
                // No grain shader on top of the blur: it is a second pass over the same
                // pixels for a texture nobody can see while the list moves (v2.13.0).
                noiseFactor = 0f
            )
        )
    } else {
        this
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        frost.copy(alpha = (frost.alpha + 0.05f).coerceAtMost(1f)),
                        frost
                    )
                )
            )
    }
    // A soft glass highlight: the top edge catches white light on the dark canvas and a
    // faint dark rim on the light canvas, so the bar keeps its edge in both themes.
    val rim = if (Velo.isDark) Color.White else Color.Black
    val rimAlpha = if (Velo.isDark) borderAlpha else borderAlpha * 0.7f
    return base.border(
        width = borderWidth,
        brush = Brush.verticalGradient(
            listOf(rim.copy(alpha = rimAlpha), rim.copy(alpha = 0.02f))
        ),
        shape = shape
    )
}

/**
 * Makes a full-screen layer swallow taps on its empty space, so a tap can never reach the
 * screen behind it and start another song. Children keep their own gestures.
 */
@Composable
fun Modifier.blockTaps(): Modifier = this.clickable(
    interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
    indication = null
) {}

/** Marks a container as the thing floating glass blurs. */
fun Modifier.hazeSource(state: HazeState): Modifier = this.haze(state)


/**
 * Whether the page that reads this is the one on screen (v2.14.2).
 *
 * The tab pages are kept composed now, including the ones behind the one in front and the
 * home under an open page. A screen uses this for the work that only a visible page should
 * do: a banner turning over on a page nobody sees, an endless shimmer, a scroll position
 * written into the shared blur band.
 */
val LocalTabActive = androidx.compose.runtime.staticCompositionLocalOf { true }

/**
 * The page this composition is (v2.14.3): a tab's own name, or [Pages.ABOVE_TABS] for one of
 * the pages opened over them. The band takes a reading only from the name the shell has in
 * front, so the page that is leaving cannot hand its scroll to the page behind it.
 */
val LocalPageKey = staticCompositionLocalOf { Pages.ABOVE_TABS }

/**
 * Reports how far a list has scrolled so the app can gather the top blur under the status
 * bar.
 *
 * Only the page in front reports (v2.14.2), and it reports under its own name (v2.14.3): with
 * the tabs kept alive, a hidden page still holds its own scroll state, and its last reading
 * must not take the band from the page the listener is looking at. Coming back re-enters this
 * write, so a page that was scrolled down when it was left hands its own reading back at once.
 *
 * @param headIndex the list item that is the page's own big title, when the page keeps
 *   something above it (the home's Velo Connect card). The band then follows that row instead
 *   of "has the list moved": nothing is drawn while the row is still on the page, and the
 *   band fades in only after it has gone up ([TopBand]). -1 keeps the plain short-scroll
 *   reading for a page whose head is its first row anyway.
 */
@Composable
fun TrackTopBlur(listState: LazyListState, headIndex: Int = -1) {
    val active = LocalTabActive.current
    val page = LocalPageKey.current
    val fadePx = with(androidx.compose.ui.platform.LocalDensity.current) {
        TopBand.FADE_DP.dp.toPx()
    }
    val fraction by remember(listState, headIndex, fadePx) {
        // The head's own height, kept from the frames it was on screen: once it has left, the
        // list no longer measures it, and the band still needs to know how far past it the
        // page has gone.
        var headHeightPx = 0f
        derivedStateOf {
            val firstIndex = listState.firstVisibleItemIndex
            val firstOffset = listState.firstVisibleItemScrollOffset
            if (headIndex < 0) {
                if (firstIndex > 0) 1f
                else (firstOffset / 140f).coerceIn(0f, 1f)
            } else {
                listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == headIndex }
                    ?.let { headHeightPx = it.size.toFloat() }
                TopBand.strength(
                    headIndex = headIndex,
                    headHeightPx = headHeightPx,
                    firstVisibleIndex = firstIndex,
                    firstVisibleOffsetPx = firstOffset.toFloat(),
                    fadePx = fadePx
                )
            }
        }
    }
    if (active) SideEffect { TopBlur.publish(page, fraction) }
}

/** The same reading for a page built on a grid (the home's 두 전체 보기 pages). */
@Composable
fun TrackTopBlur(gridState: androidx.compose.foundation.lazy.grid.LazyGridState) {
    val active = LocalTabActive.current
    val page = LocalPageKey.current
    val fraction by remember(gridState) {
        derivedStateOf {
            if (gridState.firstVisibleItemIndex > 0) 1f
            else (gridState.firstVisibleItemScrollOffset / 140f).coerceIn(0f, 1f)
        }
    }
    if (active) SideEffect { TopBlur.publish(page, fraction) }
}

/**
 * How tall the status bar is.
 *
 * A screen whose own background is not the theme canvas - a gradient, artwork, a colour
 * field - has to paint that background behind the status bar too, or the strip above the
 * padded content shows the app's plain canvas as a separate band. The value is the height
 * to extend the background layer up by.
 */
@Composable
fun statusBarBleed(): androidx.compose.ui.unit.Dp {
    val view = androidx.compose.ui.platform.LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val tops = androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(view.rootWindowInsets, view)
        .getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top
    return with(density) { tops.toDp() }
}
