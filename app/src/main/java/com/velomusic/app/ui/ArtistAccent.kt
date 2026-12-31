package com.velomusic.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color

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
 */
object ArtistSeed {
    const val MAX_SIDE = 96

    fun pick(pixels: IntArray, width: Int, height: Int): Color? {
        val argb = CoverSeed.pick(pixels, width, height) ?: return null
        return Color(argb)
    }
}
