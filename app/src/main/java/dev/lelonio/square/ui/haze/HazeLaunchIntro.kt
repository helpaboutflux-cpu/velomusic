package dev.lelonio.square.ui.haze

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * The 660 ms launch intro — from the splash mark to the lockup on Home.
 *
 * The mark sits still in the middle of the dark field for a frame, then
 * shrinks into the app's lockup on the home header: its position follows one
 * curve and its scale another, an exponential settle, so the big mark has
 * almost arrived before the cross-screen move finishes.
 *
 * Process-wide like PlayerMorph: one activity, one intro. It is requested
 * from MainActivity on a fresh start and lands on whatever carries
 * [hazeLaunchTarget] — the home lockup — or, where nothing has laid out yet,
 * settles smaller where it is.
 */
object HazeIntro {

    /** True while the intro is owed or playing. */
    var pending by mutableStateOf(false)
        private set

    /** Bumped per request so a second launch is a new intro, not a resumed one. */
    var generation by mutableIntStateOf(0)
        private set

    /** Where the home lockup is in root coordinates, once it has laid out. */
    var target by mutableStateOf<Rect?>(null)

    fun request() {
        target = null
        generation++
        pending = true
    }

    fun finish() {
        pending = false
    }
}

/**
 * Marks the lockup the launch mark lands on and reports where it is.
 * Only recorded while an intro is owed, so onboarding and loading screens
 * cannot claim the target.
 */
fun Modifier.hazeLaunchTarget(): Modifier = onGloballyPositioned {
    if (HazeIntro.pending) {
        HazeIntro.target = Rect(it.positionInRoot(), it.size.toSize())
    }
}

/**
 * Sits above the whole app for the intro. Nothing is drawn when no intro is
 * pending, and when the phone asks for quiet motion it is dropped at once.
 */
@Composable
fun HazeLaunchIntroHost(
    /** System "Remove animations" or Haze's own reduce-motion switch. */
    quiet: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!HazeIntro.pending) return
    val generation = HazeIntro.generation
    val flight = remember(generation) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    LaunchedEffect(generation) {
        if (quiet) {
            HazeIntro.finish()
            return@LaunchedEffect
        }
        // Let the first real frame of the app land while the mark stands still.
        withFrameNanos { }
        withFrameNanos { }
        flight.animateTo(1f, tween(HazeMotion.LAUNCH_INTRO_MS, easing = LinearEasing))
        HazeIntro.finish()
    }

    Box(
        modifier
            .fillMaxSize()
            .zIndex(60f)
            .pointerInput(generation) {
                detectTapGestures {
                    // A tap skips the rest: the mark lands at once.
                    scope.launch {
                        flight.snapTo(1f)
                        HazeIntro.finish()
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = flight.value.coerceIn(0f, 1f)
            val backdrop = HazeMotion.launchBackdrop(t)
            if (backdrop > 0f) {
                drawRect(Color(0xFF090A12).copy(alpha = backdrop))
            }
            val short = min(size.width, size.height)
            val startSize = short * HazeMotion.LAUNCH_START_SCALE
            val target = HazeIntro.target
            val endSize = if (target != null) target.width * 0.62f else startSize * 0.55f
            val startX = size.width / 2f
            val startY = size.height * 0.44f
            val endX = target?.center?.x ?: startX
            val endY = target?.center?.y ?: startY

            val cx = HazeMotion.launchCentreAt(t, startX, endX)
            val cy = HazeMotion.launchCentreAt(t, startY, endY)
            val mark = HazeMotion.launchSizeAt(t, startSize, endSize)

            drawHazeLaunchMark(cx, cy, mark, alpha = 1f - HazeMotion.smoothstep(0.9f, 1f, t))

            if (t < 0.4f) {
                val wordAlpha = 1f - HazeMotion.smoothstep(0.08f, 0.38f, t)
                if (wordAlpha > 0.01f) {
                    val style = TextStyle(
                        color = Color(0xFFF4F7FF).copy(alpha = 0.92f * wordAlpha),
                        fontSize = with(density) { (short * 0.078f).toSp() },
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = with(density) { (short * 0.001f).toSp() },
                    )
                    drawHazeWord(measurer, "Haze", style, cx, startY + startSize * 0.78f)
                }
            }
        }
    }
}

/** The Haze mark: three frosted bars — the middle one tallest — on a soft haze. */
private fun DrawScope.drawHazeLaunchMark(cx: Float, cy: Float, size: Float, alpha: Float) {
    if (alpha <= 0.01f || size <= 0.5f) return
    // The mist behind the bars: lavender on one side, ice on the other.
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF6E5BFF).copy(alpha = 0.34f * alpha),
                Color(0xFF9BC2FF).copy(alpha = 0.12f * alpha),
                Color.Transparent,
            ),
            center = Offset(cx, cy),
            radius = size * 1.12f,
        ),
        radius = size * 1.12f,
        center = Offset(cx, cy),
    )
    val barW = size * 0.17f
    val gap = size * 0.145f
    val heights = floatArrayOf(size * 0.50f, size * 0.84f, size * 0.64f)
    for (i in 0..2) {
        val barCx = cx + (i - 1) * (barW + gap)
        val h = heights[i]
        val top = cy - h / 2f
        val left = barCx - barW / 2f
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFF6F8FF).copy(alpha = 0.95f * alpha),
                    Color(0xFFB6C2F0).copy(alpha = 0.82f * alpha),
                ),
                startY = top,
                endY = top + h,
            ),
            topLeft = Offset(left, top),
            size = Size(barW, h),
            cornerRadius = CornerRadius(barW / 2f),
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.42f * alpha),
            topLeft = Offset(left + barW * 0.08f, top + barW * 0.08f),
            size = Size(barW - barW * 0.16f, h - barW * 0.16f),
            cornerRadius = CornerRadius(barW * 0.42f),
            style = Stroke(width = (barW * 0.05f).coerceAtLeast(1f)),
        )
    }
}

private fun DrawScope.drawHazeWord(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    centerX: Float,
    baselineCenterY: Float,
) {
    val layout = measurer.measure(AnnotatedString(text), style)
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(
            centerX - layout.size.width / 2f,
            baselineCenterY - layout.size.height / 2f,
        ),
    )
}

