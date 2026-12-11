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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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

    /**
     * True from the moment the mark has landed in the header.
     *
     * The home's own work - the first fetch, the covers being decoded, the chart being
     * parsed - waits for this (v2.4.0): all of it used to run during the 660ms flight and
     * the frame it cost was the one the logo jumped on.
     */
    val landed = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * Waits for the flight to land, or for [maxMs] when it will not play at all (a deep
     * link straight into a page, a device that redrew the activity).
     */
    suspend fun awaitLanded(maxMs: Long = 2_500L) {
        if (landed.value) return
        kotlinx.coroutines.withTimeoutOrNull(maxMs) {
            landed.first { it }
        }
    }

    /**
     * True when the page the mark flies to has real content on it (v2.14.4).
     *
     * The curtain is not a clock any more: it exists to hide a page that is not there yet, so
     * it lifts when the page is worth showing instead of when the mark finishes its flight.
     * Under 나눠 불러오기 the cached home is on the first frame, so the listener sees their
     * music in a few hundred milliseconds while the mark still makes its full water flow
     * over it to the header - the motion is untouched, the wait is gone. 한 번에 모두 never
     * sets this before the flight ends, and keeps the opening it has always had.
     */
    val pageReady = kotlinx.coroutines.flow.MutableStateFlow(false)

    fun markPageReady() {
        if (!pageReady.value) pageReady.value = true
    }

    /** For a test or a "replay the opening" menu item; the app itself never resets it. */
    fun reset() {
        played = false
        landed.value = false
        pageReady.value = false
    }
}

/**
 * The launch move, handed down to the home so its own header mark can wait for it.
 *
 * The mark that flies is the only mark on screen: the header draws nothing until the
 * flight has landed on it, then the two are the same node at the same rectangle and the
 * swap cannot be seen. Read inside a graphics layer, never in composition, so the header
 * does not recompose sixty times a second while the logo travels.
 */
val LocalIntro = staticCompositionLocalOf<Animatable<Float, AnimationVector1D>?> { null }

/** When the header may draw its mark: only once the flying mark has arrived. */
object IntroHandover {
    const val LANDED = 0.995f

    fun headerAlpha(progress: Float): Float = if (progress >= LANDED) 1f else 0f
}

/**
 * When the page under the opening may be composed (v2.14.1).
 *
 * The home is a heavy tree, and measuring it while the mark travels was the stutter of
 * v2.6.0 - so under 한 번에 모두 it is still built only once the flight has landed. Under
 * 나눠 불러오기 (the listener's 빠른 시작) it is built during the mark's hold instead: the big
 * mark rests still in the middle of the screen for a beat before it moves, so those frames
 * are already spent, and the page that rises behind the clearing curtain is the one the
 * mark lands on instead of a blank sheet that fills afterwards.
 */
object HomeMount {
    /** The flight's own end: no frames left to give the page. */
    const val LATE = 0.985f

    /** Before the flight: the mark is still, and the page may take the frames it needs. */
    const val EARLY = 0f

    fun at(mode: com.velomusic.app.data.StartupLoadMode): Float =
        if (mode == com.velomusic.app.data.StartupLoadMode.Progressive) EARLY else LATE

    fun ready(progress: Float, at: Float): Boolean = progress >= at
}

/** The animation's own progress, 0..1, played once per launch. */
@Composable
fun rememberIntro(): Animatable<Float, AnimationVector1D> {
    val anim = remember { Animatable(if (IntroState.played) 1f else 0f) }
    // The opening listens to the listener's pace like every other water flow move. The
    // value is read from the settings file itself, not only from the composition local: a
    // launch that starts before the root has collected the setting (or a replay after the
    // slider moved) still opens at the pace the listener actually chose, which is the bug
    // the listener reported after v2.6.0 (v2.7.0).
    val provided = LocalFlowSpeed.current
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    // The opening has a clock of its own now: 설정 > 앱 시작 로고 속도, 0.50x by default, so
    // the mark takes its time while the player keeps whatever pace the other slider names
    // (v2.8.0). Read from the settings file rather than from the composition local, because
    // a launch that starts before the root collects it still has to open at the chosen pace.
    val speed = remember(provided, context) {
        runCatching {
            com.velomusic.app.data.SettingsStore.get(context).introSpeedValue
        }.getOrDefault(com.velomusic.app.data.FlowPace.INTRO_DEFAULT)
    }
    LaunchedEffect(Unit) {
        if (IntroState.played) {
            IntroState.landed.value = true
            return@LaunchedEffect
        }
        // A beat of the mark alone, then the flight. Both are the reference recording's own
        // clock: the mark rests for five of its frames (~150ms) and then crosses to the
        // header in 277ms on the curve the video draws, not on a spring.
        //
        // The beat is not a wait for the page (v2.14.4): it ends as soon as the page under
        // the curtain has its first real row, and never before the mark has been still long
        // enough to be seen doing it. On a launch that has nothing cached the beat is the
        // whole clock, exactly as before.
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val hold = WaterFlow.openingHoldMs(speed).toLong()
        val least = WaterFlow.openingMinHoldMs(speed).toLong()
        kotlinx.coroutines.withTimeoutOrNull(hold) {
            IntroState.pageReady.first { it }
        }
        val still = android.os.SystemClock.elapsedRealtime() - startedAt
        if (still < least) delay(least - still)
        anim.animateTo(1f, tween(WaterFlow.openingFlightMs(speed), easing = FlowLogoEase))
        IntroState.played = true
        // Only now does the home's own loading start (see IntroState.landed).
        IntroState.landed.value = true
    }
    return anim
}

/**
 * The VeloMusic mark: the app's real icon, drawn.
 *
 * It is the launcher icon itself - the cream plate and the three equalizer bars, the middle
 * one in the app's purple - so the mark in the middle of the opening, the mark that lands in
 * the home header and the icon on the launcher are one and the same. Drawing it instead of
 * loading a bitmap is what lets it be any size the flight needs (160dp in the middle of the
 * opening, 38dp in the header) with no second asset and no quality loss in between.
 */
object VeloLogo {

    /** The icon's paper. */
    val PAPER = Color(0xFFFDFCF9)

    /** The two outer bars. */
    val INK = Color(0xFF22252C)

    /** The middle bar: the one colour the icon has. */
    val ACCENT = Color(0xFF8465EC)

    /** One equalizer bar, as a share of the mark's square. */
    class Bar(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
        val color: Color
    )

    /**
     * The three bars of the launcher icon, measured off the rendered icon
     * (`velomusic-icon-simple-3-white-minimal.png`, 1254px) and divided by its side. Their
     * caps are round, which is why each bar's corner is half its own width.
     *
     * The middle bar hangs lower than the other two and the right one is the tallest - the
     * staggered "V" of the icon, not three equal columns.
     */
    val BARS = listOf(
        Bar(0.2887f, 0.3285f, 0.1002f, 0.3166f, INK),
        Bar(0.4482f, 0.4697f, 0.0988f, 0.2783f, ACCENT),
        Bar(0.6108f, 0.2512f, 0.1005f, 0.3939f, INK)
    )
}

@Composable
fun VeloMark(modifier: Modifier = Modifier, corner: Float = 0.30f) {
    Canvas(modifier) {
        val side = size.minDimension
        val ox = (size.width - side) / 2f
        val oy = (size.height - side) / 2f
        val radius = side * corner
        drawRoundRect(
            color = VeloLogo.PAPER,
            topLeft = Offset(ox, oy),
            size = Size(side, side),
            cornerRadius = CornerRadius(radius, radius)
        )
        // A hairline along the plate. The icon's paper is the same paper as a light page, so
        // without it the mark would lose its edge the moment it lands in the header; on a
        // dark page it disappears, the way the real icon sits on a dark wallpaper.
        drawRoundRect(
            color = Color(0x14000000),
            topLeft = Offset(ox, oy),
            size = Size(side, side),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = (side * 0.008f).coerceAtLeast(1f))
        )
        VeloLogo.BARS.forEach { bar ->
            val barWidth = bar.width * side
            drawRoundRect(
                color = bar.color,
                topLeft = Offset(ox + bar.left * side, oy + bar.top * side),
                size = Size(barWidth, bar.height * side),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

/**
 * The mark in one colour: the icon's three bars without the paper plate.
 *
 * The curated cards carry it beside the wordmark in place of the typed "VELOMUSIC" label
 * (v2.2.0). It is the same geometry as the launcher's bars, so the small mark is the real
 * logo rather than a redrawn guess.
 */
@Composable
fun VeloMonoMark(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val side = size.minDimension
        val ox = (size.width - side) / 2f
        val oy = (size.height - side) / 2f
        VeloLogo.BARS.forEach { bar ->
            val barWidth = bar.width * side
            drawRoundRect(
                color = tint,
                topLeft = Offset(ox + bar.left * side, oy + bar.top * side),
                size = Size(barWidth, bar.height * side),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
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
    // Reading the flight's value in composition recomposed this whole overlay sixty times a
    // second. It is read inside the layers below instead, and only the one fact that has to
    // change the tree - that the move is over - is derived here, once (v2.4.0).
    val finishedState = remember(intro) {
        androidx.compose.runtime.derivedStateOf { intro.value >= 0.999f }
    }
    if (finishedState.value) return
    // The curtain's own lift (v2.14.4). It is not tied to the mark's clock: a page that is
    // already there is revealed at once, and the mark keeps travelling over it. The clock's
    // own curtain stays as the floor, so a launch with nothing to show still ends the way it
    // always did.
    val ready by IntroState.pageReady.collectAsState()
    val lift = remember { Animatable(if (ready) 1f else 0f) }
    LaunchedEffect(ready) {
        if (ready && lift.value < 1f) {
            lift.animateTo(1f, tween(WaterFlow.CURTAIN_LIFT_MS, easing = FlowLogoEase))
        }
    }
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

        // The curtain's own layer: its alpha is animated on the GPU as well.
        Box(
            Modifier
                .fillMaxSize()
                .background(Velo.Bg)
                .graphicsLayer {
                    alpha = minOf(WaterFlow.curtainAlpha(intro.value), 1f - lift.value)
                }
        )

        // The mark is measured exactly once, at the size it starts at. Every frame of the
        // flight only moves the layer - translation and scale - so the layout is never
        // re-run and the logo cannot cost the home a frame.
        Box(
            Modifier
                .offset { IntOffset(from.left.roundToInt(), from.top.roundToInt()) }
                .size(with(density) { from.width.toDp() }, with(density) { from.height.toDp() })
                .graphicsLayer {
                    val rect = WaterFlow.flightRect(from, header, intro.value)
                    val scale = if (from.width > 0f) rect.width / from.width else 1f
                    scaleX = scale
                    scaleY = scale
                    translationX = rect.centerX - from.centerX
                    translationY = rect.centerY - from.centerY
                }
        ) {
            VeloMark(Modifier.fillMaxSize())
        }
    }
}
