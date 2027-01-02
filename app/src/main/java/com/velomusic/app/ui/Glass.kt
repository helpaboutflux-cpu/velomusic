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
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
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
 * How much of the backdrop a glass bar's blur pass samples (v2.14.8).
 *
 * The bar keeps its real backdrop blur; what changes is the resolution it is worked out at.
 * Haze draws the strip of content behind the bar into its own effect layer, blurs that layer
 * with a RenderEffect and scales it back up. That layer was built at the screen's own
 * resolution, so a 36dp-radius blur (about 99px at 2.75x) was run over the bar's full pixel
 * count on every frame the page moved - twice per frame with the bar and the tab capsule.
 *
 * A blur is scale invariant: halving the layer's resolution and the radius together leaves
 * the same picture, only worked out on a quarter of the pixels. 0.6 keeps 36% of them, and
 * the 28-36dp radii the bars use are far above the point where sampling starts to show
 * (Haze picks 1/3 by itself for anything over 7dp). What is left is a bar that looks the
 * same and costs about a third of the blur work per frame.
 */
const val GlassBlurScale: Float = 0.6f

/**
 * The one glass recipe of every floating bar (v2.15.27).
 *
 * The listener saw the bottom capsule bar (`홈 · 보관함 · 유튜브 · 나` + the round search key) and
 * the collapsed mini player bar sitting one above the other with visibly different frost:
 * the capsule had its own `navGlass` (blur 30dp, tint 0.90, 1dp rim at 0.18) while the mini
 * player used [glass] (blur 36dp, tint 0.92 / 0.32..0.62, 0.8dp rim at 0.14). The values are
 * now fixed here to the collapsed mini player's own strength - the listener's "접힌 플레이어의
 * 강도로 통일해줘" - and both bars are built from this one object, so the two capsules read as
 * one set of the same material.
 */
/**
 * v2.15.32: the colour the floating dock's bottom scrim fades the page into.
 *
 * The scrim behind the mini bar / tab capsule used to paint in the app's own light canvas
 * ([com.velomusic.app.ui.theme.Velo.Bg]) whatever page was behind it. On an artist page whose
 * paper is the picture's dark edge (the Alan Walker page's brown-black), the bottom of the
 * page therefore cut to WHITE exactly where the dock began. A page whose own background is
 * not the canvas publishes its paper here while it is composed; the dock reads it and the
 * scrim melts into that page instead.
 */
object PageBottomScrim {
    var tint: Color? by mutableStateOf(null)

    /** The page that published [tint]; only that page may take it away again. */
    private var owner: Any? = null

    fun show(by: Any, color: Color) {
        owner = by
        if (tint != color) tint = color
    }

    fun hide(by: Any) {
        if (owner === by) {
            owner = null
            tint = null
        }
    }

    /**
     * v2.15.36: the tint the dock may show, decided by whether the artist page is the page
     * on top. The artist screen stays composed through its exit animation (AnimatedContent),
     * so its SideEffect kept publishing the rosy paper for ~200ms after Home was already
     * dark underneath - the dock scrim (and the glass bars blurred over it) held the stale
     * artist colour and then snapped off when the screen was finally disposed. The shell
     * now asks with its own route: the moment the artist page is no longer the one on top,
     * the tint is gone in the same frame, and the scrim's colour glides to the canvas.
     */
    fun visibleTo(artistOnTop: Boolean): Color? = if (artistOnTop) tint else null

    fun resetForTest() {
        owner = null
        tint = null
    }
}

object GlassBarStyle {
    /** The blur radius the bars' backdrop is worked out at (the mini player's 36dp). */
    const val BLUR_RADIUS_DP: Float = 36f

    /** The hairline rim: the mini player's 0.8dp at 0.14 over the dark canvas. */
    const val BORDER_WIDTH_DP: Float = 0.8f
    const val BORDER_ALPHA: Float = 0.14f

    /** The frost tint: white 0.92 on the light canvas and the glass fill clamped 0.32..0.62 on the dark one. */
    const val LIGHT_TINT_ALPHA: Float = 0.92f
    const val DARK_TINT_MIN: Float = 0.32f
    const val DARK_TINT_MAX: Float = 0.62f

    /** On the light canvas the rim is the dark ink at this share of [BORDER_ALPHA]. */
    const val LIGHT_RIM_FACTOR: Float = 0.7f

    /** The frost over the blurred backdrop for a fill on the current canvas. */
    fun frost(fill: Color, dark: Boolean): Color =
        if (dark) fill.copy(alpha = fill.alpha.coerceIn(DARK_TINT_MIN, DARK_TINT_MAX))
        else Color.White.copy(alpha = LIGHT_TINT_ALPHA)

    /** The hairline's top alpha on the current canvas. */
    fun rimAlpha(dark: Boolean, borderAlpha: Float = BORDER_ALPHA): Float =
        if (dark) borderAlpha else borderAlpha * LIGHT_RIM_FACTOR
}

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
@OptIn(ExperimentalHazeApi::class)
@Composable
fun Modifier.glass(
    shape: Shape = VeloShapes.Bar,
    fill: Color = Velo.Glass,
    borderAlpha: Float = GlassBarStyle.BORDER_ALPHA,
    borderWidth: Dp = GlassBarStyle.BORDER_WIDTH_DP.dp,
    blurRadius: Dp = GlassBarStyle.BLUR_RADIUS_DP.dp,
    blurScale: Float = GlassBlurScale
): Modifier {
    val state = LocalHazeState.current
    // The bar is a frosted panel, not a see-through one: the backdrop blur melts what is
    // behind it, and the fill stays a bright, almost opaque frost on top (0.92 white in
    // light mode). Lowering the alpha instead let artwork and text show through unblurred
    // wherever the blur was thin, which is what made light mode look messy. Every bar reads
    // the same numbers from [GlassBarStyle] (v2.15.27).
    val frost = GlassBarStyle.frost(fill, Velo.isDark)
    // A live backdrop blur is a full-frame texture and a blur pass per bar per frame. A
    // low-RAM device, a build without RenderEffect, or the listener's "효과 줄이기" keeps
    // the same bar as an opaque frost instead (v2.13.0).
    val blur = state != null && !VeloEffects.lite
    val radius = if (VeloEffects.lite) blurRadius * 0.5f else blurRadius
    val base = if (blur) {
        // One clip, then the child: the block overload of `hazeChild` (the one that can set
        // `inputScale`) does not clip to the shape on its own, and the deprecated shape
        // overload this replaces was only `clip(shape).hazeChild(state, style)` anyway.
        this
            .clip(shape)
            .hazeChild(
                state = state!!,
                style = HazeStyle(
                    backgroundColor = if (Velo.isDark) Velo.Bg else Color.White,
                    tints = listOf(HazeTint(frost)),
                    blurRadius = radius,
                    // No grain shader on top of the blur: it is a second pass over the same
                    // pixels for a texture nobody can see while the list moves (v2.13.0).
                    noiseFactor = 0f
                )
            ) {
                // The bar's own layer at [blurScale] (v2.14.8). Haze scales the blur radius
                // by the same factor, so the picture it produces is the same one, worked out
                // on a fraction of the pixels.
                inputScale = HazeInputScale.Fixed(blurScale.coerceIn(0.1f, 1f))
            }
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
    val rimAlpha = GlassBarStyle.rimAlpha(Velo.isDark, borderAlpha)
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
