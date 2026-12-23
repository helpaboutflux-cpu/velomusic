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

/** Lite keeps the signature; no blur scale is used any more. */
const val GlassBlurScale: Float = 1f

/**
 * A crisp solid bar surface for VeloMusic Lite (v1.0.0).
 *
 * The full app drew a real backdrop blur (Haze + RenderEffect) behind each floating bar.
 * Lite drops the blur entirely: every bar is the same opaque frost, so there is no blur
 * pass per bar per frame and no Haze dependency in the APK.
 */
@Composable
fun Modifier.glass(
    shape: Shape = VeloShapes.Bar,
    fill: Color = Velo.Glass,
    borderAlpha: Float = 0.14f,
    borderWidth: Dp = 0.7.dp,
    @Suppress("UNUSED_PARAMETER") blurRadius: Dp = 28.dp,
    @Suppress("UNUSED_PARAMETER") blurScale: Float = 1f
): Modifier {
    // VeloMusic Lite (v1.0.0): the bars stay crisp solid surfaces. No backdrop blur pass,
    // no RenderEffect and no Haze: the same panels as an opaque frost on every device.
    val solid = if (Velo.isDark) Color(0xFF17171C) else Color(0xFFFFFFFF)
    val rim = if (Velo.isDark) Color.White else Color.Black
    val rimAlpha = if (Velo.isDark) borderAlpha else borderAlpha * 0.7f
    return this
        .clip(shape)
        .background(solid)
        .border(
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


/**
 * Whether the page that reads this is the one on screen (v2.14.2).
 *
 * The tab pages are kept composed now, including the ones behind the one in front and the
 * home under an open page. A screen uses this for the work that only a visible page should
 * do: a banner turning over on a page nobody sees, an endless shimmer, a list's own
 * housekeeping. The band that used to be fed from here is gone (v2.14.4): the listener asked
 * for the bar over the status bar to be removed outright, so no page reports a scroll
 * position for it any more.
 */
val LocalTabActive = androidx.compose.runtime.staticCompositionLocalOf { true }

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
