package com.velomusic.app.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.TransitionDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.drawable.toBitmap

/** The three tones the artist page is painted with (v2.15.22). */
data class ArtistFieldColors(
    /** The page's own paper: the hero fades into it, every surface sits on it. */
    val paper: Color,
    /** The one harmonious point colour of the page: 재생 pill, follow heart, playing bars. */
    val accent: Color,
    /** The ink on top of [accent] (white on the deep light-mode tone, dark on the dark one). */
    val onAccent: Color
)

/**
 * The artist page follows the artist's picture (v2.15.22).
 *
 * The page used to be one fixed white paper (or a fixed charcoal in dark) with a violet
 * `#7C3AED` point colour. Now the picture the hero shows gives the page its colour, the same
 * way the 4B player's field follows the album cover:
 *
 *  - the seed is picked from the loaded bitmap by [CoverSeed.pick] (only pixels with real
 *    chroma, the fullest hue band, the bottom weighted - the band the hero fades out into);
 *  - [paper] is [PlayerField]'s light pastel (L 0.87) or dark deep tone (L 0.17) of that hue,
 *    which keeps the page ink at a WCAG contrast of 13:1 or more;
 *  - [accent] is a deeper tone of the same hue in light mode (L 0.26) and a lighter one in
 *    dark mode (L 0.80): at least 4.5:1 against the paper and at least 4.5:1 under
 *    [onAccent], even at the most saturated yellow;
 *  - no picture colour (an achromatic picture, or none yet): the page's own plain paper and
 *    a clean neutral ink - white/dark charcoal in light, charcoal/white in dark. No violet.
 *
 * Plain Kotlin on purpose, so the tones, the fallbacks and the contrast can be checked in a
 * unit test without a device.
 */
object ArtistField {

    /** Light paper: white when there is no colour to follow. */
    val LIGHT_PAPER_FALLBACK = Color(0xFFFFFFFF)
    /** Dark paper: the deep charcoal stage. */
    val DARK_PAPER_FALLBACK = Color(0xFF0D0E12)

    /** The neutral point colours when the picture gives no hue. */
    val LIGHT_INK = Color(0xFF111116)
    val DARK_INK = Color(0xFFF5F5F7)
    val ON_LIGHT_INK = Color(0xFFFFFFFF)
    val ON_DARK_INK = Color(0xFF0E0F13)

    /** The accent's own lightness: deep in light mode, light in dark mode. */
    const val ACCENT_LIGHT_L = 0.26f
    const val ACCENT_DARK_L = 0.80f

    /** How much of the seed's saturation the accent keeps, and its cap. */
    const val ACCENT_LIGHT_SAT = 0.95f
    const val ACCENT_LIGHT_MAX_SAT = 0.62f
    const val ACCENT_DARK_SAT = 0.80f
    const val ACCENT_DARK_MAX_SAT = 0.52f

    /** The page paper for a picture colour [seed] (null: the plain paper). */
    fun paper(seed: Color?, dark: Boolean): Color = when {
        seed == null -> if (dark) DARK_PAPER_FALLBACK else LIGHT_PAPER_FALLBACK
        else -> PlayerField.field(seed, dark)
    }

    /** The point colour for [seed]: a deep / light tone of the picture's hue, or neutral ink. */
    fun accent(seed: Color?, dark: Boolean): Color {
        if (seed == null) return if (dark) DARK_INK else LIGHT_INK
        val hsl = PlayerField.hsl(seed)
        return if (dark) {
            PlayerField.hslToColor(
                hsl[0],
                (hsl[1] * ACCENT_DARK_SAT).coerceIn(0f, ACCENT_DARK_MAX_SAT),
                ACCENT_DARK_L
            )
        } else {
            PlayerField.hslToColor(
                hsl[0],
                (hsl[1] * ACCENT_LIGHT_SAT).coerceIn(0f, ACCENT_LIGHT_MAX_SAT),
                ACCENT_LIGHT_L
            )
        }
    }

    /** The ink that sits on [accent]. */
    fun onAccent(seed: Color?, dark: Boolean): Color = if (dark) ON_DARK_INK else ON_LIGHT_INK

    /** WCAG contrast ratio of two opaque colours (1..21). */
    fun contrast(a: Color, b: Color): Float {
        fun channel(c: Float): Double {
            val v = c.toDouble()
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        val la = 0.2126 * channel(a.red) + 0.7152 * channel(a.green) + 0.0722 * channel(a.blue)
        val lb = 0.2126 * channel(b.red) + 0.7152 * channel(b.green) + 0.0722 * channel(b.blue)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return ((hi + 0.05) / (lo + 0.05)).toFloat()
    }

    // ---- v2.15.30: the page below the hero is the picture's own bottom edge ----------------
    //
    // The listener: "아티스트 저 이미지가 맨 위부터 제목 정도까지 이미지로 채우고 그 이미지의
    // 밑에 쪽 색상을 아래로 이어서 채워줘". The hero photo now runs edge to edge from y=0,
    // and the colour of its bottom band ([ArtistSeed.bottomColor], the last 18% of rows) is
    // the page's paper from the title down through the buttons, the chart and the shelves. The
    // ink (title, body, icons) is chosen by that colour's luminance so it stays sharp on a
    // bright photo edge (dark ink) as well as on a dark one (light ink).

    /** The light ink on a dark picture edge and the dark ink on a light one. */
    val LIGHT_INK_ON_DARK = Color(0xFFF5F5F7)
    val DARK_INK_ON_LIGHT = Color(0xFF111116)

    /** The WCAG relative luminance of [c] (0 = black, 1 = white). */
    fun luminance(c: Color): Float {
        fun ch(v: Float): Double {
            val x = v.toDouble()
            return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4)
        }
        return (0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)).toFloat()
    }

    /** True when a surface of colour [bg] is too dark to carry dark ink. */
    fun isDarkSurface(bg: Color): Boolean {
        val d = contrast(DARK_INK_ON_LIGHT, bg)
        val l = contrast(LIGHT_INK_ON_DARK, bg)
        return l > d
    }

    /**
     * The ink that stays sharpest on [bg]: dark on a bright edge, white on a dark one. Chosen
     * by the higher WCAG contrast of the two candidates, never by a guess about the theme -
     * so the page stays readable whichever colour the picture's bottom edge turns out to be.
     */
    fun inkOn(bg: Color): Color =
        if (isDarkSurface(bg)) LIGHT_INK_ON_DARK else DARK_INK_ON_LIGHT

    /**
     * v2.15.31: the floating bar's ink over the hero's top band.
     *
     * Light (#F5F5F7) on a dark top band (the ILLIT logo's black field), dark (#111116) on a
     * bright one (the Taeyeon photo) - the same WCAG-contrast choice as [inkOn]. With no top
     * sample yet (no picture, or unreadable) the page's own ink [fallback] stays.
     */
    fun barInk(top: Color?, fallback: Color): Color = if (top == null) fallback else inkOn(top)

    /**
     * The page's surface for a bottom-edge colour [edge]: the colour itself as the paper, its
     * ink, and the muted tones derived from that ink. With no colour (no picture yet, or an
     * unreadable bitmap) the theme's own plain paper comes back, exactly as before.
     */
    fun surface(edge: Color?, themeDark: Boolean): ArtistSurfaceColors {
        val bg = edge?.copy(alpha = 1f) ?: if (themeDark) DARK_PAPER_FALLBACK else LIGHT_PAPER_FALLBACK
        val ink = inkOn(bg)
        // v2.15.32: on a dark edge (the Alan Walker page's charcoal / brown hero) a 0.44 ink
        // is only ~3:1 on the paper - the subscriber line, the outline 셔플 pill and its
        // border, the inactive chips and the 전체보기 captions all washed out. A dark surface
        // gets its own brighter muted tones (0.80 / 0.64 / 0.26), which keep every one of
        // them above WCAG 4.5:1 on the darkest papers and stay visibly softer than the ink.
        val darkBg = isDarkSurface(bg)
        return ArtistSurfaceColors(
            background = bg,
            ink = ink,
            muted = ink.copy(alpha = if (darkBg) DARK_MUTED_ALPHA else LIGHT_MUTED_ALPHA),
            muted2 = ink.copy(alpha = if (darkBg) DARK_MUTED2_ALPHA else LIGHT_MUTED2_ALPHA),
            line = ink.copy(alpha = if (darkBg) DARK_LINE_ALPHA else LIGHT_LINE_ALPHA)
        )
    }

    /** The muted tones on a light paper (unchanged since v2.15.30). */
    const val LIGHT_MUTED_ALPHA = 0.64f
    const val LIGHT_MUTED2_ALPHA = 0.44f
    const val LIGHT_LINE_ALPHA = 0.14f

    /** v2.15.32: the brighter muted tones a dark paper needs to stay readable. */
    const val DARK_MUTED_ALPHA = 0.80f
    const val DARK_MUTED2_ALPHA = 0.64f
    const val DARK_LINE_ALPHA = 0.26f
}

/**
 * The artist page's surface below the hero (v2.15.30): the picture's bottom-edge colour as
 * the paper and the ink that reads on it. Plain data so it can be checked without a screen.
 */
data class ArtistSurfaceColors(
    val background: Color,
    val ink: Color,
    val muted: Color,
    val muted2: Color,
    val line: Color
)

/**
 * The three colours one loaded artist picture gives the page (v2.15.31): the vivid seed for
 * the point colour, the bottom band (the page paper below the hero) and the top band (the
 * floating bar's ink over the hero). Plain data, sampled in one guarded pass.
 */
data class ArtistSample(
    val seed: Color?,
    val edge: Color?,
    val top: Color?
) {
    val hasAny: Boolean get() = seed != null || edge != null || top != null
}

/**
 * The artist picture colours remembered per url for the session (v2.15.31).
 *
 * Re-entering an artist (or opening the same artist from a bar / similar-artists row) used to
 * start from the white fallback paper until the picture loaded and was sampled again - a
 * white flash before the 560ms glide to the real edge colour. The sample is cached by url, so
 * a revisit (and an image Coil serves from its memory cache) applies the colours on the very
 * first frame. Bounded LRU.
 */
object ArtistSurfaceCache {
    const val MAX = 64

    private val entries = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, ArtistSample>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ArtistSample>?): Boolean =
                size > MAX
        }
    )

    fun get(url: String?): ArtistSample? = if (url.isNullOrBlank()) null else entries[url]

    fun put(url: String?, sample: ArtistSample?) {
        if (url.isNullOrBlank() || sample == null || !sample.hasAny) return
        entries[url] = sample
    }

    fun size(): Int = entries.size

    fun clearForTest() {
        entries.clear()
    }
}

/**
 * The artist page's animated surface (v2.15.30): when the hero's bottom-edge colour arrives
 * (or changes with a new picture) the paper and its ink glide to it over 560ms on the same
 * soft-start, long-settle curve as the hue field.
 */
@Composable
fun rememberArtistSurface(edge: Color?, themeDark: Boolean): ArtistSurfaceColors {
    val ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val target = ArtistField.surface(edge, themeDark)
    // v2.15.32: 280ms - the picture's colour is now sampled off the main thread while the
    // picture is already on screen (the known channel portrait seeds the hero on the first
    // frame), so the page only needs a short soft glide over the default paper.
    val background by animateColorAsState(target.background, tween(280, easing = ease), label = "artistEdgeBg")
    val ink by animateColorAsState(target.ink, tween(280, easing = ease), label = "artistEdgeInk")
    val muted by animateColorAsState(target.muted, tween(280, easing = ease), label = "artistEdgeMuted")
    val muted2 by animateColorAsState(target.muted2, tween(280, easing = ease), label = "artistEdgeMuted2")
    val line by animateColorAsState(target.line, tween(280, easing = ease), label = "artistEdgeLine")
    return ArtistSurfaceColors(background, ink, muted, muted2, line)
}

/**
 * The artist page's animated tones (v2.15.22): every time the hero's loaded picture changes
 * its colour - a thumbnail first, the real profile picture a moment later - the paper, the
 * accent and its ink glide to the new tones over 560ms on the soft-start long-settle curve.
 */
@Composable
fun rememberArtistField(seed: Color?, dark: Boolean): ArtistFieldColors {
    val ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val paper by animateColorAsState(
        ArtistField.paper(seed, dark),
        tween(560, easing = ease),
        label = "artistPaper"
    )
    val accent by animateColorAsState(
        ArtistField.accent(seed, dark),
        tween(560, easing = ease),
        label = "artistAccent"
    )
    val onAccent by animateColorAsState(
        ArtistField.onAccent(seed, dark),
        tween(560, easing = ease),
        label = "artistOnAccent"
    )
    return ArtistFieldColors(paper, accent, onAccent)
}

/**
 * The colour of one loaded picture as a seed, or null when it has no chroma to follow.
 *
 * Reads the bitmap the page really shows (the loaded result, never the URL) - scaled down to
 * at most [MAX_SIDE] pixels so the pixel walk stays a few milliseconds - and hands it to
 * [CoverSeed.pick]. Pure enough to call from a background thread.
 *
 * v2.15.23 - the crash fix. In v2.15.22 the hero's Coil `onSuccess` called
 * `Bitmap.createScaledBitmap` / `getPixels` straight on `state.result.drawable`'s bitmap. On
 * Android 8+ Coil decodes to a **`Bitmap.Config.HARDWARE`** bitmap by default, and those two
 * calls throw `IllegalArgumentException` / `IllegalStateException` on a hardware bitmap - so
 * the artist page closed about a second after it opened, the moment the hero photo arrived.
 * Now every bitmap is copied to a software ARGB_8888 bitmap first ([toSoftware]) and every
 * step is guarded: a missing, recycled, hardware or 0-side bitmap answers null (the page's
 * neutral paper) and never throws.
 */
object ArtistSeed {
    const val MAX_SIDE = 96

    /** A small software copy's pixels, ready for [pick]. */
    class Sample(val pixels: IntArray, val width: Int, val height: Int)

    /** The ARGB colour of a small sample's pixels, or null when it has no chroma. */
    fun pick(pixels: IntArray, width: Int, height: Int): Color? {
        if (width <= 0 || height <= 0) return null
        if (pixels.size.toLong() < width.toLong() * height.toLong()) return null
        val argb = runCatching { CoverSeed.pick(pixels, width, height) }.getOrNull() ?: return null
        return Color(argb)
    }

    /**
     * A readable software bitmap for [source], or null when there is nothing to read.
     *
     * A `Bitmap.Config.HARDWARE` bitmap (Coil's default on Android 8+) cannot be read on the
     * CPU at all - it is copied into a software ARGB_8888 bitmap here. A bitmap that already
     * is software comes back as it is. Never throws.
     */
    fun toSoftware(source: Bitmap?): Bitmap? {
        if (source == null) return null
        return runCatching {
            if (source.isRecycled || source.width <= 0 || source.height <= 0) return@runCatching null
            if (source.config == Bitmap.Config.HARDWARE) {
                source.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                source
            }
        }.getOrNull()
    }

    /**
     * The pixels of a software copy shrunk to at most [maxSide] on its longest side, or null
     * when the bitmap cannot be read. The scaled copy is only read, never kept.
     */
    fun sample(bitmap: Bitmap?, maxSide: Int = MAX_SIDE): Sample? {
        val soft = toSoftware(bitmap) ?: return null
        return runCatching {
            val longest = maxOf(soft.width, soft.height)
            val small: Bitmap
            val w: Int
            val h: Int
            if (maxSide > 0 && longest > maxSide) {
                val scale = maxSide / longest.toFloat()
                w = maxOf(1, (soft.width * scale).toInt())
                h = maxOf(1, (soft.height * scale).toInt())
                small = Bitmap.createScaledBitmap(soft, w, h, true)
            } else {
                small = soft
                w = soft.width
                h = soft.height
            }
            if (w <= 0 || h <= 0) return@runCatching null
            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            Sample(pixels, w, h)
        }.getOrNull()
    }

    /** The seed colour of [bitmap], or null when it has none or cannot be read. Never throws. */
    fun fromBitmap(bitmap: Bitmap?): Color? = runCatching {
        val s = sample(bitmap) ?: return@runCatching null
        pick(s.pixels, s.width, s.height)
    }.getOrNull()

    /** The seed colour of Coil's loaded result (a drawable), or null. Never throws. */
    fun fromDrawable(drawable: Drawable?): Color? = runCatching {
        fromBitmap(bitmapOf(drawable))
    }.getOrNull()

    // ---- v2.15.31: the drawable unwrapped to its real picture layer --------------------

    /**
     * A readable bitmap behind [drawable], or null when there is none. Never throws.
     *
     * Coil's `crossfade(...)` hands `onSuccess` a `CrossfadeDrawable` (a TransitionDrawable
     * whose second layer is the picture and whose first layer is a transparent colour): at the
     * moment the callback runs the picture layer is still at alpha 0, so drawing the wrapper
     * (`toBitmap()`) produced an all-transparent bitmap. Every colour sampled from it read as
     * "no colour" - the page fell back to white paper and neutral ink, and because the url was
     * marked as done it never tried again (the listener's ILLIT page: "색을 못불러올때거 있어").
     * The wrapper is unwrapped to its real picture layer here.
     */
    fun bitmapOf(drawable: Drawable?): Bitmap? {
        if (drawable == null) return null
        return runCatching {
            when (drawable) {
                is BitmapDrawable -> drawable.bitmap
                is TransitionDrawable -> bestLayerBitmap(drawable)
                is LayerDrawable -> bestLayerBitmap(drawable)
                is DrawableWrapper -> bitmapOf(drawable.drawable)
                is ColorDrawable -> null
                else -> runCatching { drawable.toBitmap() }.getOrNull()
            }
        }.getOrNull()
    }

    private fun bestLayerBitmap(layers: LayerDrawable): Bitmap? {
        var best: Bitmap? = null
        var bestArea = Long.MIN_VALUE
        for (i in 0 until layers.numberOfLayers) {
            val layer = runCatching { layers.getDrawable(i) }.getOrNull() ?: continue
            val b = bitmapOf(layer) ?: continue
            val area = b.width.toLong() * b.height.toLong()
            if (area > bestArea) {
                best = b
                bestArea = area
            }
        }
        return best
    }

    // ---- v2.15.30: the bottom band's average colour (the page continues from the picture) --

    /** Share of the picture's rows, from the bottom, whose average colour becomes the page. */
    const val BOTTOM_BAND_FRACTION = 0.18f

    /** v2.15.31: share of the picture's rows, from the top, whose average is the bar's ink. */
    const val TOP_BAND_FRACTION = 0.18f

    /**
     * The average colour of the bottom [band] of a picture (default: the last 18% of rows) -
     * the colour the hero melts into, so the page below the title can wear the very same tone.
     *
     * Pure Kotlin over the sampled ARGB pixels (no Android bitmap call), so it can be tested
     * without a device. Fully transparent pixels are skipped; null when nothing readable sits
     * in the band (or the array is too small / empty) - never throws.
     */
    fun bottomColor(pixels: IntArray, width: Int, height: Int, band: Float = BOTTOM_BAND_FRACTION): Color? =
        bandColor(pixels, width, height, band, fromTop = false)

    /**
     * v2.15.31: the average colour of the top [band] (default: the first 18% of rows) - the
     * floating bar's ink is chosen against it (white on a dark top, dark on a bright one).
     */
    fun topColor(pixels: IntArray, width: Int, height: Int, band: Float = TOP_BAND_FRACTION): Color? =
        bandColor(pixels, width, height, band, fromTop = true)

    private fun bandColor(pixels: IntArray, width: Int, height: Int, band: Float, fromTop: Boolean): Color? {
        if (width <= 0 || height <= 0) return null
        if (pixels.size.toLong() < width.toLong() * height.toLong()) return null
        val frac = band.coerceIn(0.01f, 1f)
        val rows = (height * frac).toInt().coerceIn(1, height)
        val fromRow = if (fromTop) 0 else (height - rows).coerceIn(0, height - 1)
        val toRow = if (fromTop) rows else height
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0L
        for (y in fromRow until toRow) {
            val row = y * width
            for (x in 0 until width) {
                val p = pixels[row + x]
                val a = (p ushr 24) and 0xFF
                if (a < 128) continue
                r += (p ushr 16) and 0xFF
                g += (p ushr 8) and 0xFF
                b += p and 0xFF
                n++
            }
        }
        if (n == 0L) return null
        return Color(
            red = (r.toDouble() / n).toFloat() / 255f,
            green = (g.toDouble() / n).toFloat() / 255f,
            blue = (b.toDouble() / n).toFloat() / 255f,
            alpha = 1f
        )
    }

    /**
     * The bottom-edge colour of [bitmap], or null when it cannot be read. Goes through
     * [sample] - the same software ARGB_8888 copy and guards that keep the v2.15.22 hardware
     * bitmap crash from ever coming back - and never throws.
     */
    fun edgeFromBitmap(bitmap: Bitmap?): Color? = runCatching {
        val s = sample(bitmap) ?: return@runCatching null
        bottomColor(s.pixels, s.width, s.height)
    }.getOrNull()

    /** The top-band colour of [bitmap], or null when it cannot be read. Never throws. */
    fun topFromBitmap(bitmap: Bitmap?): Color? = runCatching {
        val s = sample(bitmap) ?: return@runCatching null
        topColor(s.pixels, s.width, s.height)
    }.getOrNull()

    /** The bottom-edge colour of Coil's loaded drawable, or null. Never throws. */
    fun edgeFromDrawable(drawable: Drawable?): Color? = runCatching { edgeFromBitmap(bitmapOf(drawable)) }.getOrNull()

    /** The top-band colour of Coil's loaded drawable, or null. Never throws. */
    fun topFromDrawable(drawable: Drawable?): Color? = runCatching { topFromBitmap(bitmapOf(drawable)) }.getOrNull()

    /**
     * v2.15.31: seed, bottom band and top band of [bitmap] read in ONE guarded pass over the
     * small software copy. Null when the bitmap cannot be read at all - never throws.
     */
    fun sampleFromBitmap(bitmap: Bitmap?): ArtistSample? = runCatching {
        val s = sample(bitmap) ?: return@runCatching null
        ArtistSample(
            seed = pick(s.pixels, s.width, s.height),
            edge = bottomColor(s.pixels, s.width, s.height),
            top = topColor(s.pixels, s.width, s.height)
        )
    }.getOrNull()

    /** v2.15.31: the same three colours of Coil's loaded drawable (crossfade wrapper unwrapped). */
    fun sampleFromDrawable(drawable: Drawable?): ArtistSample? = runCatching {
        sampleFromBitmap(bitmapOf(drawable))
    }.getOrNull()
}
