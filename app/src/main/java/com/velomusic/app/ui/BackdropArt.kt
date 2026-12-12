package com.velomusic.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The cover, blurred once, as a small picture the screens can blow up.
 *
 * Every full-screen backdrop in the app is the playing artwork smeared into a wash: the
 * player behind its words (64dp and 48dp), the Loop page behind its video (60dp and 48dp), a
 * video screen, an artist page. `Modifier.blur` does that with a render effect, so the GPU
 * re-blurs a whole screen of pixels whenever that layer is recorded again - and on the
 * player those layers also drift, which is how a background turned into a blur per frame
 * and the player opened with a visible drop (v2.14.4, v2.14.5).
 *
 * Here the same picture is made once per song, on the IO lane, from a 128px copy: the small
 * image is blurred with a box pass and then drawn at full screen, where the upscale does the
 * rest of the smearing. Nothing about the frame draws a blur any more - the layers only move.
 * The result is the wash the listener already knows: a colour field with the cover's light
 * and shade in it, sitting under the word layer, never a picture you could read.
 */
object BackdropArt {

    /** The longest side of the baked picture. Small on purpose: it *is* the blur. */
    private const val SIZE = 128

    /** Belt and braces: eight songs is more than the player, the Loop page and a video need. */
    private val cache = LruCache<String, ImageBitmap>(8)

    /** The baked picture for [url] at this radius, if it is already made. */
    fun cached(url: String?, radius: Int = RADIUS): ImageBitmap? =
        url?.let { cache.get("$it|$radius") }

    /**
     * The blurred artwork, made once and kept by url and radius. [radius] is in pixels of
     * the 128px copy: 18 is the player's and the Loop page's wash, 24 the wider fields.
     */
    suspend fun get(context: Context, url: String?, radius: Int = RADIUS): ImageBitmap? {
        if (url.isNullOrBlank()) return null
        val key = "$url|$radius"
        cache.get(key)?.let { return it }
        val baked = withContext(Dispatchers.IO) {
            runCatching { bake(context, url, radius) }.getOrNull()
        } ?: return null
        cache.put(key, baked)
        return baked
    }

    /** For a test: what the object holds. */
    fun clear() {
        cache.evictAll()
    }

    private suspend fun bake(context: Context, url: String, radius: Int): ImageBitmap? {
        val request = ImageRequest.Builder(context)
            .data(url)
            .allowHardware(false)
            .size(SIZE, SIZE)
            .build()
        val result = context.imageLoader.execute(request)
        val source = when (val d = result.drawable) {
            is BitmapDrawable -> d.bitmap
            null -> null
            else -> runCatching { d.toBitmap(SIZE, SIZE) }.getOrNull()
        } ?: return null
        return blur(source, radius).asImageBitmap()
    }

    /**
     * A small copy of [source], box-blurred twice in each direction.
     *
     * Two box passes are enough to erase the banding of one, and at this size the whole thing
     * is a few hundred thousand integer adds - a millisecond of work, once per song.
     */
    private fun blur(source: Bitmap, radius: Int): Bitmap {
        val scale = SIZE.toFloat() / maxOf(source.width, source.height).toFloat()
        val w = (source.width * scale).toInt().coerceAtLeast(1)
        val h = (source.height * scale).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== source) small.recycle()
        val r = radius.coerceIn(1, minOf(w, h) / 2 - 1).coerceAtLeast(1)
        val scratch = IntArray(pixels.size)
        repeat(2) {
            blurRows(pixels, scratch, w, h, r)
            blurColumns(scratch, pixels, w, h, r)
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun blurRows(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val window = 2 * r + 1
        for (y in 0 until h) {
            val row = y * w
            var a = 0
            var rr = 0
            var g = 0
            var b = 0
            for (x in -r..r) {
                val p = src[row + x.coerceIn(0, w - 1)]
                a += p ushr 24 and 0xFF
                rr += p ushr 16 and 0xFF
                g += p ushr 8 and 0xFF
                b += p and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = (a / window shl 24) or (rr / window shl 16) or (g / window shl 8) or (b / window)
                val out = src[row + (x - r).coerceIn(0, w - 1)]
                val into = src[row + (x + r + 1).coerceIn(0, w - 1)]
                a += (into ushr 24 and 0xFF) - (out ushr 24 and 0xFF)
                rr += (into ushr 16 and 0xFF) - (out ushr 16 and 0xFF)
                g += (into ushr 8 and 0xFF) - (out ushr 8 and 0xFF)
                b += (into and 0xFF) - (out and 0xFF)
            }
        }
    }

    private fun blurColumns(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val window = 2 * r + 1
        for (x in 0 until w) {
            var a = 0
            var rr = 0
            var g = 0
            var b = 0
            for (y in -r..r) {
                val p = src[y.coerceIn(0, h - 1) * w + x]
                a += p ushr 24 and 0xFF
                rr += p ushr 16 and 0xFF
                g += p ushr 8 and 0xFF
                b += p and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (a / window shl 24) or (rr / window shl 16) or (g / window shl 8) or (b / window)
                val out = src[(y - r).coerceIn(0, h - 1) * w + x]
                val into = src[(y + r + 1).coerceIn(0, h - 1) * w + x]
                a += (into ushr 24 and 0xFF) - (out ushr 24 and 0xFF)
                rr += (into ushr 16 and 0xFF) - (out ushr 16 and 0xFF)
                g += (into ushr 8 and 0xFF) - (out ushr 8 and 0xFF)
                b += (into and 0xFF) - (out and 0xFF)
            }
        }
    }

    /** The radius every backdrop uses unless it asks for another. */
    const val RADIUS = 18

    /** The wider fields - the Loop page, a video screen - get a slightly softer wash. */
    const val RADIUS_WIDE = 24
}
