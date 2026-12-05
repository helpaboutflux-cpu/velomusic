package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
    // Light mode used to carry almost the same opaque fill as dark (an 0.91 alpha white),
    // so the blur behind a bar was covered by its own tint and never showed. The light
    // glass is now a much thinner veil (~0.42-0.55) with a wider blur radius, which lets
    // the colours of the artwork and the page read through it.
    val tintAlpha = if (Velo.isDark) 1f else 0.52f
    val strongTint = fill.copy(alpha = (fill.alpha * tintAlpha).coerceIn(0.30f, 0.62f))
    val radius = if (Velo.isDark) blurRadius else blurRadius + 10.dp
    val base = if (state != null) {
        // The shape overload clips to [shape] internally (`clip(shape).hazeChild(...)`), so
        // no extra .clip() is applied here: the previous double clip is gone.
        this.hazeChild(
            state = state,
            shape = shape,
            style = HazeStyle(
                backgroundColor = if (Velo.isDark) Velo.Bg else Velo.Bg.copy(alpha = 0.30f),
                tints = listOf(HazeTint(strongTint)),
                blurRadius = radius,
                noiseFactor = 0.04f
            )
        )
    } else {
        this
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        strongTint.copy(alpha = (strongTint.alpha + 0.06f).coerceAtMost(1f)),
                        strongTint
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
 * Reports how far a list has scrolled so the app can gather the top blur under the status
 * bar. The fraction is 0 at the top of the page and reaches 1 after a short scroll.
 */
@Composable
fun TrackTopBlur(listState: LazyListState) {
    val fraction by remember(listState) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / 140f).coerceIn(0f, 1f)
        }
    }
    SideEffect { TopBlur.value = fraction }
    DisposableEffect(listState) {
        onDispose { TopBlur.value = 0f }
    }
}
