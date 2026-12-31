package com.velomusic.app.ui

import kotlin.math.min

/**
 * The colour the 4B field takes from an album cover (v2.15.21).
 *
 * Until now the field's seed was the `androidx.palette` vibrant swatch, falling back to the
 * dominant one. On the covers this app plays most - white sleeves with a thin dark title, a
 * black stage photo, a pale pastel poster - the "dominant" colour is white, black or grey,
 * and even the "vibrant" swatch of a mostly monochrome cover is often a washed-out grey. The
 * field then had no hue to follow and the cover's own colour never showed under the artwork.
 *
 * This reads the cover's pixels directly and chooses the colour the eye actually takes from
 * the cover:
 *  - only pixels that carry real chroma count (saturation above [MIN_SAT], lightness inside
 *    [MIN_L]..[MAX_L]), so white paper, black shadows and grey text never become the seed;
 *  - the pixels are grouped by hue ([HUE_BINS] bins) and the fullest hue wins - the share of
 *    the cover that wears that hue, weighted by how coloured each pixel is;
 *  - the **bottom** of the cover counts [BOTTOM_WEIGHT] times as much as the rest: that is
 *    the part of the artwork the 8-stop fade melts into the field, so the field continues
 *    the colour the cover ends with instead of fighting it;
 *  - the seed is the weighted average of the winning hue's pixels, so it is the colour of the
 *    area, not one stray pixel.
 *
 * A cover with no chroma at all (a true black-and-white sleeve) answers null: the field then
 * keeps its own warm alabaster / charcoal fallback.
 *
 * Plain Kotlin (ARGB ints in, an ARGB int or null out), so the picking can be checked in a
 * unit test without a device or a bitmap.
 */
object CoverSeed {

    /** Below this HSL saturation a pixel is white, black or grey, not a colour. */
    const val MIN_SAT = 0.20f

    /** A colour has to be neither a shadow nor a highlight to colour the field. */
    const val MIN_L = 0.12f
    const val MAX_L = 0.90f

    /** From this share of the cover's height downward - the band the fade enters - a pixel
     *  counts extra. */
    const val BOTTOM_FROM = 0.60f
    const val BOTTOM_WEIGHT = 2.4f

    /** Hue resolution: 15 degrees a bin. */
    const val HUE_BINS = 24

    /** At least this share of the opaque pixels must carry chroma, or the cover is achromatic. */
    const val MIN_CHROMA_SHARE = 0.015f

    /** The ARGB colour of the cover's winning hue, or null when the cover has no colour. */
    fun pick(argb: IntArray, width: Int, height: Int): Int? {
        if (width <= 0 || height <= 0 || argb.size < width * height) return null
        val sumW = FloatArray(HUE_BINS)
        val sumR = FloatArray(HUE_BINS)
        val sumG = FloatArray(HUE_BINS)
        val sumB = FloatArray(HUE_BINS)
        var opaque = 0
        var chromatic = 0
        val bottomStart = (height * BOTTOM_FROM).toInt()
        for (y in 0 until height) {
            val row = y * width
            val rowWeight = if (y >= bottomStart) BOTTOM_WEIGHT else 1f
            for (x in 0 until width) {
                val c = argb[row + x]
                if (((c ushr 24) and 0xFF) < 64) continue
                opaque++
                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                val hi = maxOf(r, g, b)
                val lo = minOf(r, g, b)
                val l = (hi + lo) / 2f
                if (l < MIN_L || l > MAX_L) continue
                val d = hi - lo
                if (d < 1e-4f) continue
                val s = if (l > 0.5f) d / (2f - hi - lo) else d / (hi + lo)
                if (s < MIN_SAT) continue
                val h = when (hi) {
                    r -> ((g - b) / d + (if (g < b) 6f else 0f)) * 60f
                    g -> ((b - r) / d + 2f) * 60f
                    else -> ((r - g) / d + 4f) * 60f
                }
                val bin = ((h / 360f * HUE_BINS).toInt()).coerceIn(0, HUE_BINS - 1)
                // A more coloured pixel speaks louder; the bottom band speaks loudest.
                val w = rowWeight * (0.5f + s)
                sumW[bin] += w
                sumR[bin] += r * w
                sumG[bin] += g * w
                sumB[bin] += b * w
                chromatic++
            }
        }
        if (opaque == 0 || chromatic.toFloat() / opaque < MIN_CHROMA_SHARE) return null
        var best = 0
        for (i in 1 until HUE_BINS) if (sumW[i] > sumW[best]) best = i
        val w = sumW[best]
        if (w <= 0f) return null
        val r = (sumR[best] / w * 255f + 0.5f).toInt().coerceIn(0, 255)
        val g = (sumG[best] / w * 255f + 0.5f).toInt().coerceIn(0, 255)
        val b = (sumB[best] / w * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** The ARGB colour of one opaque pixel, for building test covers. */
    fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}
