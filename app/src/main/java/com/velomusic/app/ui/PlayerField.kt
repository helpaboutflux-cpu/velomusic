package com.velomusic.app.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The 4B field follows the album cover (v2.15.20, strengthened in v2.15.21).
 *
 * The cover page's field - the colour under the artwork, the target of the 8-stop fade, the
 * bottom drawer's sheet and the background of the lyrics and queue pages - used to be one
 * fixed warm beige in light mode (#F5F3EF) and one charcoal in dark mode (#0E0F13), whichever
 * song was playing. Now the dominant colour of the playing cover gives the field its hue:
 *
 *  - light mode keeps the hue and lifts it into a clear, light tint of the cover (v2.15.21:
 *    lightness 0.87 and a stronger chroma than the first 0.945 pastel, which sat so close to
 *    white that the cover's colour could hardly be felt);
 *  - dark mode keeps the hue and sinks it into a deep, rich tone instead of pure black
 *    (v2.15.21: lightness 0.17, stronger chroma than the first 0.115 dusk).
 *
 * Only the hue of the seed is carried; its own lightness never decides how dark or light the
 * field is, so a near-black cover and a near-white cover still give a readable field. The
 * lightness and chroma limits were chosen so the field's own ink always keeps a WCAG
 * contrast of at least 7:1: the dark ink (#0D0D12 PlayerInk) on the light field even at the
 * most saturated yellow, and white ink on the dark field at the most saturated yellow.
 *
 * Plain Kotlin on purpose: no Android types, so the conversion, the limits and the resulting
 * contrast can be checked in a unit test without a device.
 */
object PlayerField {

    // ---- light mode: a clear, light tint of the cover's hue (v2.15.21: was 0.945) ---------

    /** Lightness of the field: still light enough for dark ink, strong enough to see the hue. */
    const val LIGHT_L = 0.87f
    const val LIGHT_SHEET_L = 0.925f
    /** Share of the seed's own saturation kept in the light field. */
    const val LIGHT_SAT = 0.80f
    const val LIGHT_MAX_SAT = 0.60f
    /** The sheet's saturation share and cap (a hair softer than the field it sits on). */
    const val LIGHT_SHEET_SAT = 0.85f
    const val LIGHT_SHEET_MAX_SAT = 0.52f

    // ---- dark mode: a deep, rich tone of the cover's hue, never black (v2.15.21: was 0.115) --

    const val DARK_L = 0.17f
    const val DARK_SHEET_L = 0.215f
    const val DARK_SAT = 0.85f
    const val DARK_MAX_SAT = 0.58f
    const val DARK_SHEET_SAT = 0.85f
    const val DARK_SHEET_MAX_SAT = 0.50f

    /** The field when there is no cover colour to follow: 4B's own warm alabaster / charcoal. */
    fun fallbackField(dark: Boolean): Color =
        Color(if (dark) PlayerFullBleed.DARK_FIELD else PlayerFullBleed.LIGHT_FIELD)

    fun fallbackSheet(dark: Boolean): Color =
        Color(if (dark) PlayerFullBleed.DARK_SHEET else PlayerFullBleed.LIGHT_SHEET)

    /** The light or dark field for a cover's dominant colour [seed]. */
    fun field(seed: Color, dark: Boolean): Color {
        val hsl = hsl(seed)
        return if (dark) {
            hslToColor(hsl[0], (hsl[1] * DARK_SAT).coerceIn(0f, DARK_MAX_SAT), DARK_L)
        } else {
            hslToColor(hsl[0], (hsl[1] * LIGHT_SAT).coerceIn(0f, LIGHT_MAX_SAT), LIGHT_L)
        }
    }

    /** The bottom drawer's sheet for a cover's dominant colour [seed]: a hair off [field]. */
    fun sheet(seed: Color, dark: Boolean): Color {
        val hsl = hsl(seed)
        return if (dark) {
            hslToColor(hsl[0], (hsl[1] * DARK_SHEET_SAT).coerceIn(0f, DARK_SHEET_MAX_SAT), DARK_SHEET_L)
        } else {
            hslToColor(hsl[0], (hsl[1] * LIGHT_SHEET_SAT).coerceIn(0f, LIGHT_SHEET_MAX_SAT), LIGHT_SHEET_L)
        }
    }

    /** Hue of a colour in degrees [0, 360). */
    fun hueOf(color: Color): Float = hsl(color)[0]

    // ---- colour maths (HSL) ------------------------------------------------------------------

    /** [hue 0..360, saturation 0..1, lightness 0..1] of a Compose colour. */
    fun hsl(color: Color): FloatArray {
        val r = color.red
        val g = color.green
        val b = color.blue
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val l = (hi + lo) / 2f
        if (hi - lo < 1e-6f) return floatArrayOf(0f, 0f, l)
        val d = hi - lo
        val s = if (l > 0.5f) d / (2f - hi - lo) else d / (hi + lo)
        val h = when (hi) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f)) * 60f
            g -> ((b - r) / d + 2f) * 60f
            else -> ((r - g) / d + 4f) * 60f
        }
        return floatArrayOf(h, s, l)
    }

    /** A colour from hue [0..360], saturation and lightness (both 0..1), opaque. */
    fun hslToColor(h: Float, s: Float, l: Float): Color {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val lig = l.coerceIn(0f, 1f)
        val c = (1f - abs(2f * lig - 1f)) * sat
        val hp = hue / 60f
        val x = c * (1f - abs(hp % 2f - 1f))
        val (r1, g1, b1) = when {
            hp < 1f -> Triple(c, x, 0f)
            hp < 2f -> Triple(x, c, 0f)
            hp < 3f -> Triple(0f, c, x)
            hp < 4f -> Triple(0f, x, c)
            hp < 5f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = lig - c / 2f
        return Color(red = (r1 + m).coerceIn(0f, 1f), green = (g1 + m).coerceIn(0f, 1f), blue = (b1 + m).coerceIn(0f, 1f), alpha = 1f)
    }
}
