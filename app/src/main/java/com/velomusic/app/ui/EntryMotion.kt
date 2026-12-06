package com.velomusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * The first frame of a launch: the mark, and the "water flow" placement that carries it home.
 *
 * The mark sits big in the middle of the screen for a beat, then flows to the home header's
 * own rectangle - the widget measures itself with `onGloballyPositioned` and leaves the
 * result in [FlowBounds], so the logo lands exactly on the mark the header draws, at the
 * header's size, instead of fading out somewhere near it. While it travels, the curtain
 * behind it lifts and the home is revealed under it. The home is already composed and
 * loading behind the curtain, so the move costs the app nothing, and a device that redraws
 * the activity does not replay it ([IntroState]).
 */
object IntroState {
    /** Set once the opening has played in this process. */
    var played: Boolean = false

    /** For a test or a "replay the opening" menu item; the app itself never resets it. */
    fun reset() {
        played = false
    }
}

/** The animation's own progress, 0..1, played once per launch. */
@Composable
fun rememberIntro(): Animatable<Float, AnimationVector1D> {
    val anim = remember { Animatable(if (IntroState.played) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (IntroState.played) return@LaunchedEffect
        // A beat of the mark alone, before anything moves.
        delay(180)
        // The flight is the same water-flow spring every frame computes; the tween only
        // hands it the clock.
        anim.animateTo(1f, tween(640))
        IntroState.played = true
    }
    return anim
}

/**
 * The VeloMusic mark: a rounded square holding the app's own "V".
 *
 * It is drawn instead of loaded so it can be any size the flight needs - the same drawing is
 * 160dp in the middle of the opening and 38dp in the header, with no second asset and no
 * quality loss in between.
 */
@Composable
fun VeloMark(
    modifier: Modifier = Modifier,
    corner: Float = 0.30f,
    blockColor: Color = Velo.Text,
    markColor: Color = Velo.Bg
) {
    Canvas(modifier) {
        val side = size.minDimension
        val radius = side * corner
        drawRoundRect(
            color = blockColor,
            size = Size(side, side),
            cornerRadius = CornerRadius(radius, radius)
        )
        // The V of the app icon, in the icon's own 32-unit grid.
        val u = side / 32f
        val path = Path().apply {
            moveTo(8.6f * u, 9.6f * u)
            lineTo(13.1f * u, 9.6f * u)
            lineTo(16.0f * u, 19.4f * u)
            lineTo(18.9f * u, 9.6f * u)
            lineTo(23.4f * u, 9.6f * u)
            lineTo(17.9f * u, 23.2f * u)
            lineTo(14.1f * u, 23.2f * u)
            close()
        }
        drawPath(path, markColor)
    }
}

/**
 * What sits over the unfolding page: the curtain, clearing, and the mark in flight.
 *
 * The mark is one node whose rectangle is interpolated between the middle of the screen and
 * the header's measured corner, so it shrinks and travels at once - never a fade between two
 * copies. The curtain is fully gone by the time the mark has travelled most of the way, which
 * is what lets the hero, the shelves and the mini player appear under the landing logo.
 */
@Composable
fun IntroCurtain(intro: Animatable<Float, AnimationVector1D>) {
    val progress = intro.value
    if (progress >= 0.999f) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val d = density.density
        val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
        val pad = MagazineSpec.pad(maxWidth.value) * d
        val bigPx = minOf(widthPx * 0.40f, 168f * d)
        val from = WaterFlow.openingMarkRect(widthPx, heightPx, bigPx)
        // The header's real rectangle. Until the home has measured itself (the first frame of
        // a cold start, before layout), its documented place is used - 38dp at the top-left
        // corner of the page, inside the magazine gutter.
        val headerSide = 38f * d
        val header = FlowBounds.headerLogo ?: WfRect.of(
            left = pad,
            top = statusTop + 20f * d,
            width = headerSide,
            height = headerSide
        )

        val curtain = WaterFlow.curtainAlpha(progress)
        if (curtain > 0.004f) {
            Box(Modifier.fillMaxSize().background(Velo.Bg.copy(alpha = curtain)))
        }

        val t = WaterFlow.flightProgress(progress)
        val rect = WaterFlow.lerpRect(from, header, t)
        val width = with(density) { rect.width.toDp() }
        val height = with(density) { rect.height.toDp() }
        Box(
            Modifier
                .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                .size(width, height)
        ) {
            VeloMark(Modifier.fillMaxSize())
        }
    }
}
