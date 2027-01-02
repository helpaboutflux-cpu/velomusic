package com.velomusic.app.moment

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import com.velomusic.app.ui.ArtImage
import com.velomusic.app.ui.VeloMark
import com.velomusic.app.ui.easeOutCubic
import com.velomusic.app.ui.lerpF
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/*
 * The story's pages, ported from the reference app's yearly scenes (Mochy Music, GPL-3.0 -
 * see THIRD-PARTY-NOTICES.md). Every number here - the baselines, the rows' pace, the
 * bubbles' rise, the zigzag, the deck's two lanes, the cascade's diagonal, the genre ring
 * and reel - is that app's own, put on VeloMusic's year.
 */

// ---------------------------------------------------------------- the kit

/** Puts a child at its parent's top-left, so its layer's translation is where it lands. */
fun Modifier.placeOrigin(): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(p.width, p.height) { p.place(0, 0) }
}

/** Puts a text's first baseline on the parent's top edge. */
fun Modifier.baselineOrigin(): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = Constraints.Infinity))
    val baseline = p[FirstBaseline].let { if (it == -1) 0 else it }
    layout(p.width.coerceAtMost(constraints.maxWidth), p.height) { p.place(0, -baseline) }
}

fun Mock.sp(px: Float, density: Density): TextUnit =
    (s(px) / (density.density * density.fontScale)).sp

fun Mock.dp(px: Float, density: Density): Dp = with(density) { s(px).toDp() }

/** The concept's type: bold, -5% tracking, sized on its 401-wide frame. */
fun Mock.type(
    px: Float,
    density: Density,
    alpha: Float = 1f,
    lineHeight: Float = 1f,
    align: TextAlign = TextAlign.Start,
    color: Color = Color.White
): TextStyle = TextStyle(
    fontWeight = FontWeight.Bold,
    fontSize = sp(px, density),
    letterSpacing = (-0.05).em,
    lineHeight = lineHeight.em,
    textAlign = align,
    color = color.copy(alpha = color.alpha * alpha)
)

/** Sets a layer's alpha, and drops it with its blur once it is gone. */
fun GraphicsLayerScope.showing(a: Float): Boolean {
    if (a <= 0.003f) {
        alpha = 0f
        renderEffect = null
        return false
    }
    alpha = a.coerceAtMost(1f)
    return true
}

private fun motionBlurX(radius: Float): BlurEffect? =
    if (Build.VERSION.SDK_INT >= 31 && radius > 0.5f) BlurEffect(radius, 0f, TileMode.Clamp) else null

private fun motionBlurY(radius: Float): BlurEffect? =
    if (Build.VERSION.SDK_INT >= 31 && radius > 0.5f) BlurEffect(0f, radius, TileMode.Clamp) else null

private fun motionBlur(radius: Float): BlurEffect? =
    if (Build.VERSION.SDK_INT >= 31 && radius > 0.5f) BlurEffect(radius, radius, TileMode.Clamp) else null

/** Blurs along whichever way the thing is moving fastest: sideways, up and down, or both. */
fun GraphicsLayerScope.blurAlong(sideways: Float, upDown: Float, both: Float = 0f) {
    renderEffect = when {
        both >= sideways && both >= upDown -> motionBlur(both)
        sideways >= upDown -> motionBlurX(sideways)
        else -> motionBlurY(upDown)
    }
}

/** A line of the story's type placed by its baseline. */
@Composable
fun RwText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    width: Dp = Dp.Unspecified,
    layer: GraphicsLayerScope.() -> Unit,
) {
    val boxed = width != Dp.Unspecified
    BasicText(
        text = text,
        style = style,
        softWrap = boxed,
        maxLines = if (boxed) 1 else Int.MAX_VALUE,
        overflow = if (boxed) TextOverflow.Ellipsis else TextOverflow.Clip,
        modifier = (if (boxed) modifier.width(width) else modifier)
            .baselineOrigin()
            .graphicsLayer(layer)
    )
}

/** A picture [size] concept pixels across, placed by its top-left corner. */
@Composable
fun RwArt(
    url: String?,
    m: Mock,
    density: Density,
    size: Float,
    shape: Shape,
    layer: GraphicsLayerScope.() -> Unit,
) {
    MomentArtwork(
        url = url,
        shape = shape,
        modifier = Modifier
            .placeOrigin()
            .graphicsLayer(layer)
            .requiredSize(m.dp(size, density))
    )
}

private val cornerCache = HashMap<Int, RoundedCornerShape>()

fun cachedCornerShape(radiusPx: Float): RoundedCornerShape {
    val key = (radiusPx.coerceAtLeast(0f) * 2f).toInt()
    return cornerCache.getOrPut(key) { RoundedCornerShape(key / 2f) }
}

fun formatNumber(value: Long): String =
    java.text.NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

/** The year's rows: baseline, alpha, when it starts sliding, how fast, and its cover gaps. */
private class YearRow(
    val baseline: Float,
    val alpha: Float,
    val start: Float,
    val speed: Float,
    val gap: Float,
    val gap2: Float
)

private fun yearRows(year: Int): List<YearRow> {
    val rng = Random(year * 7919L)
    fun pace(base: Float) = base * (0.9f + rng.nextFloat() * 0.2f)
    return listOf(
        YearRow(252f, 1.00f, 6.5f, pace(58f), 58f, 40f),
        YearRow(376f, 0.84f, 6.1f, pace(84f), 40f, 30f),
        YearRow(491f, 0.64f, 5.9f, pace(100f), 70f, 26f),
        YearRow(616f, 0.44f, 6.0f, pace(118f), 24f, 64f)
    )
}

private const val HeroYearX = 36f
private const val HeroYearBaseline = 777f
private const val RowX = 118f
private const val RowCover = 98f

private fun rowSlide(row: YearRow, s: Float): Float {
    val u = (s - row.start).coerceAtLeast(0f)
    val cruise = row.speed * (u - (1f - exp(-2.2f * u)) / 2.2f)
    return cruise + 640f * outAt(s, 12.5f, 1.7f)
}

private fun rowBlur(row: YearRow, s: Float): Float {
    val u = (s - row.start).coerceAtLeast(0f)
    val cruise = row.speed * (1f - exp(-2.2f * u)) / 30f
    return cruise + sin(PI.toFloat() * seg(s, 12.5f, 14.2f)) * 16f
}

// ---------------------------------------------------------------- intro

@Composable
fun IntroScene(year: YearMoment, m: Mock, seconds: () -> Float) {
    val density = LocalDensity.current
    val yearText = year.yearLabel
    val yearStyle = m.type(130f, density)
    val measurer = rememberTextMeasurer()
    val yearWidth = remember(yearText, yearStyle, m) {
        measurer.measure(yearText, yearStyle, softWrap = false, maxLines = 1).size.width / m.s(1f)
    }
    val rows = remember(year.year) { yearRows(year.year) }
    val covers = year.covers
    val coverShape = cachedCornerShape(m.s(20f))
    val d = MomentChapter.INTRO.durationSec

    HeroMark(m, density, seconds, enterAt = 0.1f, leaveAt = 4.95f, year = year.year)

    for (i in rows.indices.reversed()) {
        val row = rows[i]
        val fanAt = 5.45f + 0.12f * i

        fun baselineAt(s: Float): Float = when (i) {
            0 -> lerpF(HeroYearBaseline, row.baseline, moveAt(s, 5.0f, 1.1f))
            else -> lerpF(rows[0].baseline, row.baseline, moveAt(s, fanAt, 0.9f))
        }

        fun leftAt(s: Float): Float = when (i) {
            0 -> lerpF(HeroYearX, RowX, moveAt(s, 5.0f, 1.1f))
            else -> RowX
        } - rowSlide(row, s)

        for (j in 0 until 2) {
            val url = covers.getOrNull((i * 2 + j) % covers.size.coerceAtLeast(1))
            RwArt(url, m, density, RowCover, coverShape) {
                val s = seconds()
                val shown = if (i == 0) seg(moveAt(s, 5.0f, 1.1f), 0.95f, 1f) else inAt(s, fanAt, 0.6f)
                val x = leftAt(s) + yearWidth + row.gap + j * (RowCover + row.gap2)
                val offScreen = x > 410f || x < -RowCover - 10f
                if (!showing(if (offScreen) 0f else shown * (1f - seg(s, 14.0f, 14.8f)))) return@RwArt
                translationX = m.x(x)
                translationY = m.y(baselineAt(s) - 100f)
                blurAlong(rowBlur(row, s), 0f)
            }
        }

        RwText(yearText, yearStyle.copy(color = Color.White.copy(alpha = row.alpha))) {
            val s = seconds()
            val shown = if (i == 0) inAt(s, 0.3f, 1.0f) else inAt(s, fanAt, 0.6f)
            val x = leftAt(s)
            if (!showing(if (x < -yearWidth - 10f) 0f else shown * (1f - seg(s, 14.0f, 14.8f)))) return@RwText
            translationX = m.x(x)
            translationY = m.y(baselineAt(s) + if (i == 0) (1f - shown) * 44f else 0f)
            val fly = if (i == 0) sin(PI.toFloat() * moveAt(s, 5.0f, 1.1f)) * 12f
            else sin(PI.toFloat() * moveAt(s, fanAt, 0.9f)) * 8f
            blurAlong(rowBlur(row, s), if (i == 0) (1f - shown) * 14f else 0f, fly)
        }
    }

    // The white band rising with "Moment 27" sweeping across it (the year is derived from
    // the story's own year, never hardcoded - v2.15.35).
    val tag = momentTag(year.year)
    Box(
        modifier = Modifier
            .placeOrigin()
            .graphicsLayer {
                val s = seconds()
                val raised = moveAt(s, 5.6f, 0.9f) * (1f - moveAt(s, 8.7f, 0.9f))
                if (!showing(if (raised > 0.001f) 1f else 0f)) return@graphicsLayer
                translationY = m.y(874f - 222f * raised)
            }
            .width(with(density) { m.x(401f).toDp() })
            .height(with(density) { m.y(230f).toDp() })
            .background(Color.White)
    ) {
        RwText(tag, m.type(150f, density, color = Color(0xFF8C8C8C))) {
            val s = seconds()
            translationX = m.x(30f - 440f * seg(s, 5.6f, 9.6f))
            translationY = m.y(198f)
        }
    }

    RwText("${year.year}년의 기록", m.type(31f, density, lineHeight = 1.29f)) {
        val s = seconds()
        val e = inAt(s, 9.6f)
        val l = outAt(s, d, 0.8f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(43f)
        translationY = m.y(769f + (1f - e) * 34f - l * 44f)
        blurAlong(0f, (1f - e) * 12f + l * 12f)
    }
}

@Composable
private fun HeroMark(m: Mock, density: Density, seconds: () -> Float, enterAt: Float, leaveAt: Float, year: Int = 0) {
    androidx.compose.foundation.layout.Box(
        Modifier
            .placeOrigin()
            .graphicsLayer {
                val s = seconds()
                val e = inAt(s, enterAt)
                val l = outAt(s, leaveAt, 0.8f)
                if (!showing(e * (1f - l))) return@graphicsLayer
                translationX = m.x(33f)
                translationY = m.y(481f + (1f - e) * 40f + l * 70f)
                blurAlong(0f, (1f - e) * 14f + l * 14f)
            }
            .requiredSize(with(density) { m.dp(76f, density) }, with(density) { m.dp(83f, density) })
    ) {
        VeloMark(Modifier.requiredSize(with(density) { m.dp(76f, density) }))
    }
    RwText(momentTag(year), m.type(38f, density, alpha = SoftInk)) {
        val s = seconds()
        val e = inAt(s, enterAt + 0.1f)
        val l = outAt(s, leaveAt + 0.1f, 0.8f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(37f)
        translationY = m.y(648f + (1f - e) * 40f + l * 70f)
        blurAlong(0f, (1f - e) * 14f + l * 14f)
    }
}

// ---------------------------------------------------------------- minutes

@Composable
fun MinutesScene(year: YearMoment, m: Mock, seconds: () -> Float) {
    val density = LocalDensity.current
    val minutes = formatNumber(year.minutes)
    val numberStyle = m.type(116f, density)
    val numberBaseline = with(density) { m.y(591f) } - with(density) { numberStyle.fontSize.toPx() } * 0.72f
    val d = MomentChapter.MINUTES.durationSec

    RwText("minutes", m.type(200f, density, alpha = 0.82f)) {
        val s = seconds()
        val e = inAt(s, 0.15f, 1.3f)
        val sweep = moveAt(s, 3.0f, 2.3f)
        if (!showing(if (sweep >= 0.999f) 0f else e)) return@RwText
        translationX = m.x(62f) + m.s(520f) * (1f - e) - (size.width + m.s(140f)) * sweep
        translationY = m.y(771f)
        blurAlong((1f - e) * 18f + sin(PI.toFloat() * sweep) * 22f, 0f)
    }

    // The number rolls up with the word and lingers a moment after it.
    RwText(minutes, numberStyle) {
        val s = seconds()
        val e = inAt(s, 0.2f, 1.6f)
        val l = outAt(s, 3.7f, 1.3f)
        if (!showing(if (l >= 0.999f) 0f else e)) return@RwText
        translationX = m.x(39f) + m.s(420f) * (1f - e) - (size.width + m.s(100f)) * l
        translationY = m.y(591f) - numberBaseline
        blurAlong((1f - e) * 6f + sin(PI.toFloat() * l) * 18f, 0f)
    }

    fun dockX(s: Float): Float = lerpF(158f, 41f, moveAt(s, 4.8f, 1.2f)) + 90f * (1f - inAt(s, 3.5f))
    fun dockBlur(s: Float): Float = (1f - inAt(s, 3.5f)) * 12f + sin(PI.toFloat() * moveAt(s, 4.8f, 1.2f)) * 10f

    RwText("내 감상 시간", m.type(31f, density, alpha = SoftInk)) {
        val s = seconds()
        val l = outAt(s, d, 0.8f)
        if (!showing(inAt(s, 3.5f) * (1f - l))) return@RwText
        translationX = m.x(dockX(s))
        translationY = m.y(168f - l * 36f)
        blurAlong(dockBlur(s), l * 12f)
    }
    RwText(minutes, m.type(65f, density)) {
        val s = seconds()
        val l = outAt(s, d + 0.05f, 0.8f)
        if (!showing(inAt(s, 3.6f) * (1f - l))) return@RwText
        translationX = m.x(dockX(s - 0.1f))
        translationY = m.y(233f - l * 36f)
        blurAlong(dockBlur(s - 0.1f), l * 12f)
    }

    if (year.biggestDayLabel.isNotBlank()) {
        RwText(
            text = year.biggestDayLabel,
            style = m.type(96f, density, align = TextAlign.End),
            width = m.dp(330f, density),
        ) {
            val s = seconds()
            val e = inAt(s, 5.9f, 1.1f)
            val l = outAt(s, d, 0.9f)
            if (!showing(e * (1f - l))) return@RwText
            translationX = m.x(353f) - size.width
            translationY = m.y(706f + (1f - e) * 56f + l * 70f)
            blurAlong(0f, (1f - e) * 14f + l * 14f)
        }
        RwText("가장 많이 들은 날", m.type(31f, density, alpha = SoftInk, align = TextAlign.End)) {
            val s = seconds()
            val e = inAt(s, 6.05f, 1.1f)
            val l = outAt(s, d + 0.05f, 0.9f)
            if (!showing(e * (1f - l))) return@RwText
            translationX = m.x(360f) - size.width
            translationY = m.y(760f + (1f - e) * 56f + l * 70f)
            blurAlong(0f, (1f - e) * 14f + l * 14f)
        }
    }
}

// ---------------------------------------------------------------- artists

private val BubbleSpots = arrayOf(
    floatArrayOf(195f, 22f, 181f),
    floatArrayOf(40f, 287f, 155f),
    floatArrayOf(207f, 352f, 181f),
    floatArrayOf(63f, 473f, 155f),
    floatArrayOf(233f, 643f, 155f),
    floatArrayOf(55f, 762f, 181f)
)

private val FarBubbleSpots = arrayOf(
    floatArrayOf(300f, 120f, 92f, 9f),
    floatArrayOf(118f, 196f, 78f, 11f),
    floatArrayOf(318f, 470f, 104f, 8f),
    floatArrayOf(8f, 560f, 86f, 10f),
    floatArrayOf(172f, 690f, 96f, 9f),
    floatArrayOf(304f, 820f, 80f, 11f),
    floatArrayOf(150f, 40f, 70f, 12f)
)

private const val HeroCircleX = 156f
private const val HeroCircleY = 337f
private const val HeroCircle = 208f

private const val ListX = 35f
private const val ListCircle = 90f
private val ListTops = floatArrayOf(198f, 302f, 410f, 518f, 630f)
private val ListZig = floatArrayOf(31f, 143f, 23f, 156f, 26f)
private val ListStretch = floatArrayOf(-46f, -22f, 6f, 61f, 109f)

private const val StreakX = 41f
private const val StreakY = 201f
private const val StreakCircle = 209f

@Composable
fun ArtistScene(year: YearMoment, m: Mock, seconds: () -> Float) {
    val hero = year.topArtists.firstOrNull() ?: return
    val density = LocalDensity.current
    val d = MomentChapter.ARTIST.durationSec
    // With a list after it, the list takes the winner's circle over.
    val handsOff = year.topArtists.size >= 2
    val bubbles = year.bubbleArtists

    for (k in FarBubbleSpots.indices) {
        val spot = FarBubbleSpots[k]
        RwArt(bubbles.getOrNull((BubbleSpots.size + k) % bubbles.size), m, density, spot[2], CircleShape) {
            val s = seconds()
            val appear = inAt(s, 0.1f + 0.07f * k, 1.1f)
            val fly = outAt(s, 3.2f, 2.0f)
            val y = spot[1] + (2.4f - s) * 66f + (1f - appear) * 70f - 900f * fly
            if (!showing(if (y > 880f || y < -spot[2] - 20f) 0f else appear * 0.82f)) return@RwArt
            translationX = m.x(spot[0] + sin(s * 0.7f + k * 2.1f) * 4f)
            translationY = m.y(y)
            val rise = sin(PI.toFloat() * fly) * 14f
            blurAlong(0f, rise, both = maxOf(spot[3], rise))
        }
    }

    RwText("다시, 또", m.type(32f, density, alpha = SoftInk, lineHeight = 1.03f)) {
        val s = seconds()
        val e = inAt(s, 0.1f)
        val l = outAt(s, d, 0.9f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(lerpF(80f, 36f, moveAt(s, 0.5f, 3.9f)) + 70f * (1f - e) - 300f * l)
        translationY = m.y(193f)
        blurAlong((1f - e) * 12f + l * 16f, 0f)
    }

    for (k in BubbleSpots.indices) {
        val spot = BubbleSpots[k]
        RwArt(bubbles.getOrNull(k % bubbles.size), m, density, spot[2], CircleShape) {
            val s = seconds()
            val appear = inAt(s, 0.05f + 0.08f * k, 0.9f)
            val fly = outAt(s, 3.1f, 2.0f)
            val y = spot[1] + (2.4f - s) * 110f + (1f - appear) * 120f - 1050f * fly
            if (!showing(if (y > 880f || y < -spot[2] - 20f) 0f else appear)) return@RwArt
            val sc = lerpF(0.7f, 1f, appear)
            scaleX = sc
            scaleY = sc
            translationX = m.x(spot[0] + sin(s * 0.9f + k * 1.3f) * 5f)
            translationY = m.y(y)
            blurAlong(0f, sin(PI.toFloat() * fly) * 18f + (1f - appear) * 8f)
        }
    }

    RwArt(hero.art, m, density, HeroCircle, CircleShape) {
        val s = seconds()
        val e = inAt(s, 4.9f, 1.3f)
        val l = if (handsOff) 0f else outAt(s, d, 0.9f)
        if (!showing(if (handsOff && s >= d) 0f else e * (1f - l))) return@RwArt
        val sc = lerpF(0.86f, 1f, e)
        scaleX = sc
        scaleY = sc
        translationX = m.x(HeroCircleX - 320f * l)
        translationY = m.y(HeroCircleY + (1f - e) * 560f)
        blurAlong(l * 16f, (1f - e) * 18f)
    }

    RwText(hero.name, m.type(63f, density, align = TextAlign.End), width = m.dp(330f, density)) {
        val s = seconds()
        val e = inAt(s, 5.5f)
        val l = outAt(s, d, 0.9f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(362f) - size.width - m.s(320f) * l
        translationY = m.y(624f + (1f - e) * 40f)
        blurAlong(l * 16f, (1f - e) * 14f)
    }
    RwText("${formatNumber(hero.plays.toLong())}회 재생", m.type(23f, density)) {
        val s = seconds()
        val e = inAt(s, 5.65f)
        val l = outAt(s, d + 0.04f, 0.9f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(364f) - size.width - m.s(320f) * l
        translationY = m.y(667f + (1f - e) * 36f)
        blurAlong(l * 16f, (1f - e) * 12f)
    }
    RwText("${formatNumber(hero.minutes)}분", m.type(23f, density)) {
        val s = seconds()
        val e = inAt(s, 5.8f)
        val l = outAt(s, d + 0.08f, 0.9f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(363f) - size.width - m.s(320f) * l
        translationY = m.y(703f + (1f - e) * 36f)
        blurAlong(l * 16f, (1f - e) * 12f)
    }
}

private fun listMove(i: Int, s: Float): Float = moveAt(s, 0.09f * i, 1.5f)

private fun listLeft(i: Int, s: Float): Float {
    val p = listMove(i, s)
    val from = if (i == 0) HeroCircleX else ListX + 420f
    return lerpF(from, ListX, p) + ListZig[i] * sin(PI.toFloat() * p)
}

private fun listTop(i: Int, s: Float): Float {
    val p = listMove(i, s)
    return if (i == 0) lerpF(HeroCircleY, ListTops[0], p) else ListTops[i] + ListStretch[i] * (1f - p)
}

private fun listSize(i: Int, s: Float): Float =
    if (i == 0) lerpF(HeroCircle, ListCircle, listMove(0, s)) else ListCircle

@Composable
fun ArtistListScene(year: YearMoment, m: Mock, seconds: () -> Float, handsOffStreak: Boolean) {
    val density = LocalDensity.current
    val d = MomentChapter.ARTIST_LIST.durationSec
    val artists = year.topArtists.take(5)
    val streakName = year.streak?.artist
    val keep = if (handsOffStreak && streakName != null) artists.indexOfFirst { it.name == streakName } else -1

    RwText("TOP ARTISTS", m.type(34f, density)) {
        val s = seconds()
        val e = inAt(s, 0.8f)
        val l = outAt(s, d, 0.8f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(37f)
        translationY = m.y(163f - (1f - e) * 24f - l * 40f)
        blurAlong(0f, (1f - e) * 12f + l * 12f)
    }

    artists.forEachIndexed { i, artist ->
        fun leave(s: Float): Float = outAt(s, d - 0.1f + 0.06f * i, 0.9f)
        val base = if (i == 0) HeroCircle else ListCircle

        RwArt(artist.art, m, density, base, CircleShape) {
            val s = seconds()
            if (i == keep && s >= d) {
                showing(0f)
                return@RwArt
            }
            val appear = if (i == 0) 1f else inAt(s, 0.09f * i, 0.6f)
            val l = if (i == keep) 0f else leave(s)
            if (!showing(appear * (1f - l))) return@RwArt
            transformOrigin = TransformOrigin(0f, 0f)
            val sc = listSize(i, s) / base
            scaleX = sc
            scaleY = sc
            translationX = m.x(listLeft(i, s) - 360f * l)
            translationY = m.y(listTop(i, s))
            blurAlong(sin(PI.toFloat() * listMove(i, s)) * (if (i == 0) 6f else 14f) + l * 16f, 0f)
        }

        fun labelIn(s: Float): Float =
            if (i == 0) inAt(s, 0.9f, 0.6f) else inAt(s, 0.09f * i + 0.2f, 0.7f)

        RwText("${i + 1}", m.type(32f, density)) {
            val s = seconds()
            val l = leave(s)
            if (!showing(labelIn(s) * (1f - l))) return@RwText
            val circle = listSize(i, s)
            translationX = m.x(listLeft(i, s) + circle + 31f - 360f * l)
            translationY = m.y(listTop(i, s) + circle * 0.52f)
            blurAlong(sin(PI.toFloat() * listMove(i, s)) * 12f + l * 16f, 0f)
        }
        RwText(artist.name, m.type(20f, density), width = m.dp(220f, density)) {
            val s = seconds()
            val l = leave(s)
            if (!showing(labelIn(s) * (1f - l))) return@RwText
            val circle = listSize(i, s)
            translationX = m.x(listLeft(i, s) + circle + 31f - 360f * l)
            translationY = m.y(listTop(i, s) + circle * 0.52f + 24f)
            blurAlong(sin(PI.toFloat() * listMove(i, s)) * 12f + l * 16f, 0f)
        }
    }
}

@Composable
fun StreakScene(year: YearMoment, m: Mock, seconds: () -> Float, fromList: Boolean) {
    val streak = year.streak ?: return
    val density = LocalDensity.current
    val d = MomentChapter.STREAK.durationSec
    val slot = if (fromList) year.topArtists.take(5).indexOfFirst { it.name == streak.artist } else -1
    val span = "${streak.firstMonth}월–${streak.lastMonth}월"

    RwArt(streak.art ?: year.topArtists.firstOrNull { it.name == streak.artist }?.art, m, density, StreakCircle, CircleShape) {
        val s = seconds()
        val l = outAt(s, d, 0.9f)
        if (slot >= 0) {
            if (!showing(if (s < 0f) 0f else 1f - l)) return@RwArt
            val p = moveAt(s, 0f, 1.3f)
            transformOrigin = TransformOrigin(0f, 0f)
            val sc = lerpF(ListCircle, StreakCircle, p) / StreakCircle
            scaleX = sc
            scaleY = sc
            translationX = m.x(lerpF(ListX, StreakX, p) - 320f * l)
            translationY = m.y(lerpF(ListTops[slot.coerceIn(0, ListTops.lastIndex)], StreakY, p))
            blurAlong(l * 16f, 0f, sin(PI.toFloat() * p) * 8f)
        } else {
            val e = inAt(s, 0.2f, 1.2f)
            if (!showing(e * (1f - l))) return@RwArt
            val sc = lerpF(0.86f, 1f, e)
            scaleX = sc
            scaleY = sc
            translationX = m.x(StreakX - 320f * l)
            translationY = m.y(StreakY + (1f - e) * 560f)
            blurAlong(l * 16f, (1f - e) * 18f)
        }
    }

    RwText("${streak.months}개월 연속 1위", m.type(24f, density)) {
        val s = seconds()
        val e = inAt(s, 0.4f)
        val l = outAt(s, d, 0.9f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(46f - 320f * l)
        translationY = m.y(156f - (1f - e) * 20f)
        blurAlong(l * 16f, (1f - e) * 10f)
    }
    RwText(streak.artist, m.type(63f, density), width = m.dp(330f, density)) {
        val s = seconds()
        val e = inAt(s, 0.7f)
        val l = outAt(s, d + 0.04f, 0.9f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(42f - 320f * l)
        translationY = m.y(489f + (1f - e) * 36f)
        blurAlong(l * 16f, (1f - e) * 14f)
    }
    RwText("${span}, 가장 좋아한 아티스트", m.type(23f, density)) {
        val s = seconds()
        val e = inAt(s, 0.85f)
        val l = outAt(s, d + 0.08f, 0.9f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(45f - 320f * l)
        translationY = m.y(532f + (1f - e) * 30f)
        blurAlong(l * 16f, (1f - e) * 12f)
    }
}

// ---------------------------------------------------------------- songs

private const val CarouselCard = 273f
private const val TopRowCard = 190f

private fun deckSong(j: Int): Int = when (j) {
    0 -> 0
    -1 -> 1
    1 -> 2
    -2 -> 3
    2 -> 4
    3 -> 5
    else -> 6
}

private val DeckOrder = intArrayOf(4, 3, -2, 2, -1, 1, 0)

private const val ZoomAt = 3.7f
private const val TopRowPace = 24f
private const val BottomRowPace = 30f
private const val DriftSettle = 0.35f

private fun deckDrift(pace: Float, s: Float): Float {
    val settle = if (s > ZoomAt) DriftSettle * (1f - exp(-(s - ZoomAt) / DriftSettle)) else 0f
    return pace * (s.coerceIn(0f, ZoomAt) + settle)
}

private fun deckReach(pace: Float): Float = pace * (ZoomAt + DriftSettle)

private fun YearMoment.songArt(index: Int): String? =
    topSongs.getOrNull(index)?.art ?: songCovers.getOrNull(index % songCovers.size)

@Composable
fun SongsScene(year: YearMoment, m: Mock, seconds: () -> Float) {
    val density = LocalDensity.current
    val d = MomentChapter.SONGS.durationSec
    val cardShape = cachedCornerShape(m.s(30f))

    for (k in 4 downTo 0) {
        RwArt(year.songArt(5 + k), m, density, TopRowCard, cardShape) {
            val s = seconds()
            val e = inAt(s, 0.08f + 0.05f * k, 1.4f)
            val spread = moveAt(s, ZoomAt, 1.2f)
            val l = outAt(s, d, 1.0f)
            if (!showing(e * (1f - l))) return@RwArt
            transformOrigin = TransformOrigin(0f, 0f)
            val sc = lerpF(148f, TopRowCard, spread) / TopRowCard
            scaleX = sc
            scaleY = sc
            val drifting = 74f + 110f * k + deckReach(TopRowPace) - deckDrift(TopRowPace, s)
            translationX = m.x(lerpF(drifting, -65f + 140f * k, spread) + 330f * (1f - e))
            translationY = m.y(142f - 260f * l)
            blurAlong((1f - e) * 16f + sin(PI.toFloat() * spread) * 6f + 2f, l * 16f)
        }
    }

    for (j in DeckOrder) {
        RwArt(year.songArt(deckSong(j)), m, density, CarouselCard, cardShape) {
            val s = seconds()
            val e = inAt(s, 0.04f * (j + 2), 1.4f)
            if (!showing(if (s >= d) 0f else e)) return@RwArt
            val spread = moveAt(s, ZoomAt, 1.2f)
            transformOrigin = TransformOrigin(0f, 0f)
            val sc = lerpF(148f, TopRowCard, spread) / CarouselCard
            scaleX = sc
            scaleY = sc
            val drifting = 87f + 110f * j + deckReach(BottomRowPace) - deckDrift(BottomRowPace, s)
            translationX = m.x(lerpF(drifting, 119f + 211f * j, spread) + 330f * (1f - e))
            translationY = m.y(lerpF(304f, 349f, spread))
            blurAlong((1f - e) * 16f + sin(PI.toFloat() * spread) * 6f + 2f, 0f)
        }
    }

    val totalLines = listOf(
        Triple("올해 들은 노래", 23f, 668f),
        Triple(formatNumber(year.songCount.toLong()), 65f, 730f),
        Triple("곡", 23f, 761f)
    )
    totalLines.forEachIndexed { i, (text, px, baseline) ->
        RwText(text, m.type(px, density)) {
            val s = seconds()
            val e = inAt(s, 0.15f + 0.08f * i, 1.2f)
            val l = outAt(s, ZoomAt - 0.1f + 0.05f * i, 0.8f)
            if (!showing(e * (1f - l))) return@RwText
            translationX = m.x((if (px > 30f) 46f else 44f) + 200f * (1f - e))
            translationY = m.y(baseline - 30f * l)
            blurAlong((1f - e) * 16f, l * 12f)
        }
    }

    RwText("1", m.type(63f, density)) {
        val s = seconds()
        val e = inAt(s, 4.2f)
        val l = outAt(s, d, 0.7f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(48f)
        translationY = m.y(648f + (1f - e) * 30f - l * 80f)
        blurAlong(0f, (1f - e) * 12f + l * 12f)
    }
    RwText("이 곡이 최애가 됐어요", m.type(23f, density)) {
        val s = seconds()
        val e = inAt(s, 4.3f)
        val l = outAt(s, d + 0.04f, 0.7f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(46f)
        translationY = m.y(686f + (1f - e) * 30f - l * 80f)
        blurAlong(0f, (1f - e) * 12f + l * 12f)
    }
}

@Composable
fun TopSongScene(year: YearMoment, m: Mock, seconds: () -> Float) {
    val hero = year.topSongs.firstOrNull() ?: return
    val density = LocalDensity.current
    val d = MomentChapter.TOP_SONG.durationSec
    val cardShape = cachedCornerShape(m.s(30f))

    for (j in DeckOrder) {
        RwArt(year.songArt(deckSong(j)), m, density, CarouselCard, cardShape) {
            val s = seconds()
            val l = outAt(s, d, 1.2f)
            if (!showing(if (s < 0f) 0f else 1f - seg(l, 0.85f, 1f))) return@RwArt
            val p = moveAt(s, 0f, 1.3f)
            transformOrigin = TransformOrigin(0f, 0f)
            val card = lerpF(TopRowCard, CarouselCard, p) * lerpF(1f, 0.7f, l)
            val sc = card / CarouselCard
            scaleX = sc
            scaleY = sc
            translationX = m.x(lerpF(119f + 211f * j, 69f + 277f * j, p) + (CarouselCard - card) * 0.5f * l)
            translationY = m.y(lerpF(349f, 151f, p) + 700f * l)
            blurAlong(sin(PI.toFloat() * p) * 6f, l * 20f)
        }
    }

    RwText("TOP SONG", m.type(23f, density)) {
        val s = seconds()
        val e = inAt(s, 0.6f)
        val l = outAt(s, d - 0.05f, 0.8f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(34f)
        translationY = m.y(488f + (1f - e) * 40f + l * 180f)
        blurAlong(0f, (1f - e) * 12f + l * 14f)
    }
    RwText(hero.title, m.type(63f, density), width = m.dp(340f, density)) {
        val s = seconds()
        val e = inAt(s, 0.72f)
        val l = outAt(s, d - 0.02f, 0.8f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(41f)
        translationY = m.y(557f + (1f - e) * 40f + l * 180f)
        blurAlong(0f, (1f - e) * 14f + l * 14f)
    }
    RwText("${formatNumber(hero.plays.toLong())}", m.type(63f, density)) {
        val s = seconds()
        val e = inAt(s, 0.95f)
        val l = outAt(s, d, 0.8f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(358f) - size.width + m.s(60f) * (1f - e)
        translationY = m.y(681f + l * 180f)
        blurAlong((1f - e) * 14f, l * 14f)
    }
    RwText("회 재생 · ${hero.artist}", m.type(23f, density, align = TextAlign.End), width = m.dp(330f, density)) {
        val s = seconds()
        val e = inAt(s, 1.05f)
        val l = outAt(s, d + 0.03f, 0.8f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(357f) - size.width + m.s(60f) * (1f - e)
        translationY = m.y(719f + l * 180f)
        blurAlong((1f - e) * 12f, l * 14f)
    }
}

// ---------------------------------------------------------------- albums

private const val CascadeCard = 186f
private const val CascadeStep = 107f
private const val CascadeCards = 6
private const val CascadeDirX = 0.61f
private const val CascadeDirY = 0.79f
private val CascadeJitter = floatArrayOf(0f, 9f, -6f, 14f, -3f, 8f)
private val CascadeLanes = arrayOf(floatArrayOf(226f, 198f), floatArrayOf(-12f, 647f))

private fun cascadeFlow(s: Float): Float {
    val d = MomentChapter.ALBUM_INTRO.durationSec
    return 150f * (s - 2.2f) - 560f * (1f - inAt(s, 0f, 2.0f)) + 520f * outAt(s, d - 0.3f, 1.7f)
}

@Composable
fun AlbumIntroScene(year: YearMoment, m: Mock, seconds: () -> Float) {
    val density = LocalDensity.current
    val d = MomentChapter.ALBUM_INTRO.durationSec
    val covers = year.cascadeCovers
    val cardShape = cachedCornerShape(m.s(32f))

    for (lane in CascadeLanes.indices) {
        for (k in 0 until CascadeCards) {
            val url = covers.getOrNull((lane * CascadeCards + k) % covers.size.coerceAtLeast(1))
            RwArt(url, m, density, CascadeCard, cardShape) {
                val s = seconds()
                val u = k * CascadeStep + cascadeFlow(s)
                val card = lerpF(132f, CascadeCard, inAt(s, 0f, 2.2f))
                val cx = CascadeLanes[lane][0] + u * CascadeDirX - CascadeJitter[k] * CascadeDirY
                val cy = CascadeLanes[lane][1] + u * CascadeDirY + CascadeJitter[k] * CascadeDirX
                val left = cx - card / 2f
                val top = cy - card / 2f
                val onScreen = left < 410f && top < 884f && left + card > -10f && top + card > -10f
                if (!showing(if (onScreen && s > -0.5f) 1f else 0f)) return@RwArt
                transformOrigin = TransformOrigin(0f, 0f)
                val sc = card / CascadeCard
                scaleX = sc
                scaleY = sc
                translationX = m.x(left)
                translationY = m.y(top)
                val rush = (1f - inAt(s, 0f, 2.0f)) * 14f + sin(PI.toFloat() * seg(s, d - 0.3f, d + 1.4f)) * 16f
                blurAlong(0f, 0f, rush)
            }
        }
    }

    RwText("이 해를 만든 앨범", m.type(39f, density, lineHeight = 1.05f)) {
        val s = seconds()
        val e = inAt(s, 0.9f, 1.1f)
        val l = outAt(s, d, 1.4f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(48f)
        translationY = m.y(414f - (1f - e) * 40f + 420f * l)
        blurAlong(0f, (1f - e) * 12f + sin(PI.toFloat() * l) * 14f)
    }
}

@Composable
fun TopAlbumScene(year: YearMoment, m: Mock, seconds: () -> Float) {
    val album = year.topAlbums.firstOrNull() ?: return
    val density = LocalDensity.current
    val d = MomentChapter.TOP_ALBUM.durationSec

    RwArt(album.art, m, density, 342f, cachedCornerShape(m.s(36f))) {
        val s = seconds()
        val e = inAt(s, 0.15f, 1.3f)
        val l = outAt(s, d, 0.9f)
        if (!showing(e * (1f - l))) return@RwArt
        val sc = lerpF(0.92f, 1f, e)
        scaleX = sc
        scaleY = sc
        translationX = m.x(29f)
        translationY = m.y(126f - 520f * (1f - e) + 760f * l)
        blurAlong(0f, (1f - e) * 20f + l * 22f)
    }

    AlbumLine("TOP ALBUM", 23f, 35f, 521f, 0.7f, m, seconds)
    AlbumLine(album.title, 38f, 36f, 565f, 0.82f, m, seconds, width = 340f)
    AlbumLine("${album.artist} · ${formatNumber(album.plays.toLong())}회", 20f, 35f, 600f, 0.95f, m, seconds)
}

@Composable
private fun AlbumLine(
    text: String,
    px: Float,
    x: Float,
    baseline: Float,
    at: Float,
    m: Mock,
    seconds: () -> Float,
    width: Float = 0f
) {
    val density = LocalDensity.current
    val d = MomentChapter.TOP_ALBUM.durationSec
    RwText(
        text = text,
        style = m.type(px, density),
        width = if (width > 0f) m.dp(width, density) else Dp.Unspecified
    ) {
        val s = seconds()
        val e = inAt(s, at)
        val l = outAt(s, d + (at - 0.7f) * 0.3f, 0.9f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(x)
        translationY = m.y(baseline + (1f - e) * 30f + 420f * l)
        blurAlong(0f, (1f - e) * 12f + l * 18f)
    }
}

// ---------------------------------------------------------------- genres

private const val GenreX = 47f
private const val GenreBaseline = 669f
private const val ReelGap = 82f
private const val ReelLandAt = 4.6f

private const val RingX = 200.5f
private const val RingY = 437f
private const val RingRadius = 150f
private const val RingCover = 104f
private const val RingCovers = 8
private const val RingTurn = 0.5f
private const val RingZoomAt = 3.6f
private const val RingBase = 330f

private const val StackCard = 172f
private val GenreStack = arrayOf(
    floatArrayOf(-22f, 135f),
    floatArrayOf(55f, 197f),
    floatArrayOf(181f, 292f),
    floatArrayOf(288f, 405f)
)

@Composable
fun GenreScene(year: YearMoment, m: Mock, seconds: () -> Float) {
    val genres = year.genres.filter { it.share > 0f }
    if (genres.isEmpty()) return
    val density = LocalDensity.current
    val d = MomentChapter.GENRE.durationSec
    val covers = year.cascadeCovers
    val reelStyle = m.type(63f, density)
    val measurer = rememberTextMeasurer()
    val names = remember(genres, reelStyle) {
        genres.map { measurer.measure(it.name, reelStyle, softWrap = false, maxLines = 1) }
    }
    val spins = (names.size * 2 + 3).coerceAtLeast(9)

    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = seconds()
                    val l = outAt(s, d, 0.9f)
                    if (!showing(inAt(s, 0f, 0.8f) * (1f - l))) return@graphicsLayer
                    translationY = m.y(120f * l)
                    val p = seg(s, 0.1f, ReelLandAt)
                    val linesPerSecond = spins * 3f * (1f - p) * (1f - p) / (ReelLandAt - 0.1f)
                    blurAlong(0f, (linesPerSecond * ReelGap / 60f).coerceAtMost(20f) + l * 12f)
                }
        ) {
            val s = seconds()
            val u = -spins * (1f - easeOutCubic(seg(s, 0.1f, ReelLandAt)))
            val landed = smoothSeg(s, ReelLandAt - 0.2f, ReelLandAt + 0.6f)
            val first = floor(u - (900f - GenreBaseline) / ReelGap).toInt() - 1
            val last = ceil(u + GenreBaseline / ReelGap).toInt() + 1
            for (i in first..last) {
                val a = if (i == 0) lerpF(0.5f, 1f, landed) else 0.5f * (1f - landed)
                if (a <= 0.003f) continue
                val line = names[Math.floorMod(i, names.size)]
                val baseline = m.y(GenreBaseline + (u - i) * ReelGap)
                drawText(
                    textLayoutResult = line,
                    color = Color.White,
                    topLeft = Offset(m.x(GenreX), baseline - line.firstBaseline),
                    alpha = a.coerceAtMost(1f)
                )
            }
        }
    }

    for (c in 0 until RingCovers) {
        RwArt(covers.getOrNull(c % covers.size.coerceAtLeast(1)), m, density, RingBase, cachedCornerShape(m.s(RingBase * 0.17f))) {
            val s = seconds()
            val e = inAt(s, 0.1f + 0.04f * c, 1.1f)
            val zoom = outAt(s, RingZoomAt, 1.4f)
            if (!showing(e * (1f - seg(zoom, 0.75f, 1f)))) return@RwArt
            val angle = 2f * PI.toFloat() * c / RingCovers + RingTurn * s - PI.toFloat() / 2f
            val radius = lerpF(70f, RingRadius, e) * (1f + 3.6f * zoom)
            val cover = lerpF(70f, RingCover, e) * (1f + 2.2f * zoom)
            transformOrigin = TransformOrigin(0f, 0f)
            val sc = cover / RingBase
            scaleX = sc
            scaleY = sc
            translationX = m.x(RingX) + m.s(radius * cos(angle) - cover / 2f)
            translationY = m.y(RingY) + m.s(radius * sin(angle) - cover / 2f)
            blurAlong(0f, 0f, (1f - e) * 10f + zoom * 18f)
        }
    }

    for (c in GenreStack.indices) {
        RwArt(covers.getOrNull(c % covers.size.coerceAtLeast(1)), m, density, StackCard, cachedCornerShape(m.s(30f))) {
            val s = seconds()
            val e = inAt(s, 4.9f + 0.08f * c, 1.2f)
            val drain = outAt(s, d, 1.3f)
            if (!showing(e * (1f - seg(drain, 0.8f, 1f)))) return@RwArt
            translationX = m.x(GenreStack[c][0] - 360f * (1f - e) + 360f * drain)
            translationY = m.y(GenreStack[c][1] - 360f * (1f - e) + 480f * drain)
            blurAlong(0f, 0f, (1f - e) * 16f + sin(PI.toFloat() * drain) * 16f)
        }
    }

    RwText("가장 좋아한 장르", m.type(23f, density)) {
        val s = seconds()
        val e = inAt(s, 5.0f)
        val l = outAt(s, d + 0.05f, 0.9f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(45f)
        translationY = m.y(705f + (1f - e) * 24f + 120f * l)
        blurAlong(0f, (1f - e) * 10f + l * 12f)
    }
    RwText(genres.first().name, m.type(63f, density)) {
        val s = seconds()
        val e = inAt(s, 5.1f)
        val l = outAt(s, d + 0.1f, 0.9f)
        if (!showing(e * (1f - l))) return@RwText
        translationX = m.x(45f)
        translationY = m.y(GenreBaseline + (1f - e) * 30f + 120f * l)
        blurAlong(0f, (1f - e) * 12f + l * 14f)
    }
}

// ---------------------------------------------------------------- outro

private const val OutroYearSize = 300f

@Composable
fun OutroScene(year: YearMoment, m: Mock, seconds: () -> Float) {
    val density = LocalDensity.current
    RwText("또 한 해가\n지나갔어요", m.type(64f, density, alpha = 0.82f, lineHeight = 0.88f)) {
        val s = seconds()
        val e = inAt(s, 0.3f, 1.1f)
        if (!showing(e)) return@RwText
        translationX = m.x(28f)
        translationY = m.y(187f + (1f - e) * 46f)
        blurAlong(0f, (1f - e) * 16f)
    }
    RwText(momentTag(year.year) + "은 여기까지", m.type(26f, density, alpha = 0.6f, lineHeight = 0.9f)) {
        val s = seconds()
        val e = inAt(s, 0.65f)
        if (!showing(e)) return@RwText
        translationX = m.x(28f)
        translationY = m.y(290f + (1f - e) * 30f)
        blurAlong(0f, (1f - e) * 12f)
    }
    RwText("VeloMusic", m.type(52f, density, alpha = SoftInk)) {
        val s = seconds()
        val e = inAt(s, 0.9f)
        if (!showing(e)) return@RwText
        translationX = m.x(28f)
        translationY = m.y(601f + (1f - e) * 40f)
        blurAlong(0f, (1f - e) * 14f)
    }
    RwText(year.yearLabel, m.type(OutroYearSize, density)) {
        val s = seconds()
        val e = inAt(s, 1.05f, 1.3f)
        if (!showing(e)) return@RwText
        translationX = m.x(-6f - (s - 1.05f).coerceAtLeast(0f) * 7f)
        translationY = m.y(870f + (1f - e) * 160f)
        blurAlong(0f, (1f - e) * 18f)
    }
}

// ---------------------------------------------------------------- the page router

@Composable
fun MomentChapterContent(
    chapter: MomentChapter,
    previous: MomentChapter?,
    next: MomentChapter?,
    year: YearMoment,
    m: Mock,
    seconds: () -> Float
) {
    when (chapter) {
        MomentChapter.INTRO -> IntroScene(year, m, seconds)
        MomentChapter.MINUTES -> MinutesScene(year, m, seconds)
        MomentChapter.ARTIST -> ArtistScene(year, m, seconds)
        MomentChapter.ARTIST_LIST -> ArtistListScene(year, m, seconds, handsOffStreak = next == MomentChapter.STREAK)
        MomentChapter.STREAK -> StreakScene(year, m, seconds, fromList = previous == MomentChapter.ARTIST_LIST)
        MomentChapter.SONGS -> SongsScene(year, m, seconds)
        MomentChapter.TOP_SONG -> TopSongScene(year, m, seconds)
        MomentChapter.ALBUM_INTRO -> AlbumIntroScene(year, m, seconds)
        MomentChapter.TOP_ALBUM -> TopAlbumScene(year, m, seconds)
        MomentChapter.GENRE -> GenreScene(year, m, seconds)
        MomentChapter.OUTRO -> OutroScene(year, m, seconds)
    }
}

/** The artwork the story draws: one size for every picture, so nothing pops in later. */
@Composable
fun MomentArtwork(url: String?, shape: Shape, modifier: Modifier) {
    Box(modifier.clip(shape)) {
        ArtImage(url, Modifier.fillMaxSize(), corner = 0.dp, iconSize = 28.dp)
    }
}
