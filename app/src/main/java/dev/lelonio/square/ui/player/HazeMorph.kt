package dev.lelonio.square.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import dev.lelonio.square.ui.components.artSource
import dev.lelonio.square.ui.haze.HazeMorphMath
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Haze's MorphingCover: the four elements of the now-playing pill — cover,
 * title, artist and play button — each fly from their own pill coordinates
 * and size to where the full player puts them, and the bottom of the cover
 * gets a quiet mirror reflection.
 *
 * The cover itself is carried by [FlyingCover] (PlayerMorph); this file adds
 * the three text/button elements and the reflection. Everything is drawn
 * from recorded rectangles, never measured or laid out on the way.
 */
enum class HazeSlot(val target: Boolean = false) {
    Cover,
    Title,
    Artist,
    Play,
    TitleTarget(true),
    ArtistTarget(true),
    PlayTarget(true),
}

object HazeMorph {
    private val rects = mutableStateMapOf<HazeSlot, Rect>()

    /** The [NowPlayingSheet]'s progress, 0 closed to 1 open. */
    var progress: () -> Float = { 0f }

    internal fun put(slot: HazeSlot, rect: Rect) {
        // The player kept alive while shut is parked far below the window;
        // keep the last on-screen destination instead of that off-screen one.
        if (slot.target && rect.top > 20_000f) return
        if (rect.width <= 0f || rect.height <= 0f) return
        val old = rects[slot]
        if (old == null || old != rect) rects[slot] = rect
    }

    fun rect(slot: HazeSlot): Rect? = rects[slot]

    val SOURCES = listOf(HazeSlot.Cover, HazeSlot.Title, HazeSlot.Artist, HazeSlot.Play)
    val TARGETS = listOf(HazeSlot.TitleTarget, HazeSlot.ArtistTarget, HazeSlot.PlayTarget)

    /** All four source rectangles and the three destination slots are known. */
    fun ready(): Boolean = SOURCES.all { rects[it] != null } && TARGETS.all { rects[it] != null }

    /** True while the elements are on their way and the sheet is open part-way. */
    fun travels(): Boolean {
        val p = progress()
        return ready() && p > 0.002f && p < 0.985f
    }
}

/** Records a composable's rectangle in root coordinates for the element morph. */
fun Modifier.hazeSlot(slot: HazeSlot): Modifier = onGloballyPositioned {
    HazeMorph.put(slot, Rect(it.positionInRoot(), it.size.toSize()))
}

/**
 * Draws the title, artist and play button flying between the pill and the
 * player. Reads the recorded rectangles and the sheet's progress in the draw
 * pass only, so nothing here recomposes on the way.
 */
@Composable
internal fun HazeMorphOverlay(
    title: String,
    artist: String,
    playing: Boolean,
    ink: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (!enabled || !HazeMorph.ready()) return
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    Canvas(modifier.fillMaxSize()) {
        val p = HazeMorph.progress().coerceIn(0f, 1f)
        if (p <= 0.002f || p >= 0.985f) return@Canvas
        val alpha = HazeMorphMath.elementAlpha(p)
        if (alpha <= 0.01f) return@Canvas
        val t = HazeMorphMath.elementTravel(p)

        drawFlyingText(
            measurer = measurer,
            density = density,
            text = title,
            src = HazeMorph.rect(HazeSlot.Title),
            dst = HazeMorph.rect(HazeSlot.TitleTarget),
            t = t,
            alpha = alpha,
            ink = ink,
            weight = FontWeight.Bold,
        )
        drawFlyingText(
            measurer = measurer,
            density = density,
            text = artist,
            src = HazeMorph.rect(HazeSlot.Artist),
            dst = HazeMorph.rect(HazeSlot.ArtistTarget),
            t = t,
            alpha = alpha * 0.78f,
            ink = ink,
            weight = FontWeight.Medium,
        )

        val playSrc = HazeMorph.rect(HazeSlot.Play) ?: return@Canvas
        val playDst = HazeMorph.rect(HazeSlot.PlayTarget) ?: return@Canvas
        val r = HazeMorphMath.lerpRect(playSrc.toArray(), playDst.toArray(), t)
        val cx = HazeMorphMath.centerX(r)
        val cy = HazeMorphMath.centerY(r)
        val radius = min(HazeMorphMath.width(r), HazeMorphMath.height(r)) * 0.42f
        if (radius < 1f) return@Canvas
        drawCircle(ink.copy(alpha = alpha * 0.14f), radius, Offset(cx, cy))
        drawCircle(ink.copy(alpha = alpha * 0.34f), radius, Offset(cx, cy), style = Stroke((radius * 0.06f).coerceAtLeast(1f)))
        val glyph = radius * 0.52f
        if (playing) {
            val barW = glyph * 0.34f
            val gap = glyph * 0.24f
            drawRoundRect(
                color = ink.copy(alpha = alpha),
                topLeft = Offset(cx - barW - gap, cy - glyph),
                size = Size(barW, glyph * 2f),
                cornerRadius = CornerRadius(barW / 2f),
            )
            drawRoundRect(
                color = ink.copy(alpha = alpha),
                topLeft = Offset(cx + gap, cy - glyph),
                size = Size(barW, glyph * 2f),
                cornerRadius = CornerRadius(barW / 2f),
            )
        } else {
            val triangle = Path().apply {
                moveTo(cx - glyph * 0.55f, cy - glyph * 0.9f)
                lineTo(cx + glyph * 0.9f, cy)
                lineTo(cx - glyph * 0.55f, cy + glyph * 0.9f)
                close()
            }
            drawPath(triangle, ink.copy(alpha = alpha))
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFlyingText(
    measurer: androidx.compose.ui.text.TextMeasurer,
    density: androidx.compose.ui.unit.Density,
    text: String,
    src: Rect?,
    dst: Rect?,
    t: Float,
    alpha: Float,
    ink: Color,
    weight: FontWeight,
) {
    if (text.isBlank() || src == null || dst == null || alpha <= 0.01f) return
    val r = HazeMorphMath.lerpRect(src.toArray(), dst.toArray(), t)
    val w = HazeMorphMath.width(r)
    val h = HazeMorphMath.height(r)
    if (w < 1f || h < 1f) return
    val fontSizePx = h * 0.76f
    val fontSizeSp = with(density) { fontSizePx.toSp() }
    var style = TextStyle(
        color = ink.copy(alpha = alpha),
        fontSize = fontSizeSp,
        fontWeight = weight,
    )
    var layout = measurer.measure(AnnotatedString(text), style)
    // One line, clipped by the slot's width: shrink until it fits.
    if (layout.size.width > w * 1.04f && layout.size.width > 0) {
        val factor = (w / layout.size.width.toFloat()).coerceIn(0.55f, 1f)
        style = style.copy(fontSize = fontSizeSp * factor)
        layout = measurer.measure(AnnotatedString(text), style)
    }
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(
            HazeMorphMath.centerX(r) - layout.size.width / 2f,
            HazeMorphMath.centerY(r) - layout.size.height / 2f,
        ),
    )
}

private fun Rect.toArray(): FloatArray = floatArrayOf(left, top, right, bottom)

/**
 * The quiet mirror under the cover: the picture upside down, fading out in a
 * third of a screen's width, as the frosted glass it sits on would show it.
 *
 * Only drawn while the player is standing still and the phone has not asked
 * for quiet motion.
 */
@Composable
internal fun HazeCoverMirror(
    url: String?,
    aspect: Float = 3f / 4f,
    endFraction: Float = 0.97f,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    if (!enabled || url == null || dev.lelonio.square.ui.perf.DeviceTier.midRange) return
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, url) {
        value = runCatching {
            context.imageLoader.execute(
                ImageRequest.Builder(context)
                    .data(artSource(url))
                    .size(256)
                    .allowHardware(false)
                    .build(),
            ).drawable?.toBitmap()?.asImageBitmap()
        }.getOrNull()
    }
    val picture = image ?: return
    Canvas(
        modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val foot = size.width / aspect * endFraction
        if (foot >= size.height || foot <= 0f) return@Canvas
        val band = min(size.width * 0.30f, size.height - foot)
        if (band <= 1f) return@Canvas
        clipRect(0f, foot, size.width, foot + band) {
            withTransform({ scale(1f, -1f, pivot = Offset(0f, foot)) }) {
                // Cover-fit into the picture above the foot line.
                val scale = max(size.width / picture.width, foot / picture.height)
                val dw = (picture.width * scale).roundToInt()
                val dh = (picture.height * scale).roundToInt()
                val dx = ((size.width - dw) / 2f).roundToInt()
                drawImage(
                    image = picture,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(picture.width, picture.height),
                    dstOffset = IntOffset(dx, 0),
                    dstSize = IntSize(dw, dh),
                )
            }
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.24f),
                        Color.Transparent,
                    ),
                    startY = foot,
                    endY = foot + band,
                ),
                topLeft = Offset(0f, foot),
                size = Size(size.width, band),
                blendMode = BlendMode.DstIn,
            )
        }
    }
}
