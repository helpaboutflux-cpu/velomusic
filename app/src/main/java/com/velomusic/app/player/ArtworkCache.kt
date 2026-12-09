package com.velomusic.app.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.velomusic.app.net.Http
import com.velomusic.app.ui.Thumbs
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * High-resolution cover bytes for the media notification and the lock screen.
 *
 * The list thumbnails are 60–120 px wide, which is what made Samsung's One UI paint the
 * notification background from a magnified, broken image. The media session wants a real
 * picture, so the cover is downloaded once, decoded, scaled to [SESSION_SIDE] and handed to
 * the media metadata as `artworkData`; the upgraded `artworkUri` stays as the fallback while
 * that download runs.
 *
 * Two things made the cover disappear from the notification and the Now Bar in v2.7.0:
 *
 *  - the metadata was built at the moment a song started, when the download had almost
 *    always not finished yet, and nothing ever replaced it - so the session carried only an
 *    `https` artwork uri, which SystemUI does not fetch. The listeners registered with
 *    [request] now let the player put the finished bytes into the playing item (v2.8.0).
 *  - YouTube serves `maxresdefault` only for uploads that had a large master; every other
 *    song answered 404, so the bytes were never fetched at all. [Thumbs.ladder] is walked
 *    now, the way the lists do it (v2.8.0).
 */
object ArtworkCache {

    /** ~24MB: a few dozen 1200px covers, enough for a listening session. */
    private val memory = LruCache<String, ByteArray>(24 * 1024 * 1024)

    private val inFlight = ConcurrentHashMap<String, Boolean>()
    private val waiting = ConcurrentHashMap<String, MutableList<(ByteArray) -> Unit>>()
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "velo-artwork").apply { isDaemon = true }
    }

    private const val MAX_BYTES = 6 * 1024 * 1024

    /**
     * Cover bytes small enough to travel to the media session.
     *
     * A MediaItem's metadata crosses a Binder when the controller hands the queue to the
     * session, and a Binder transaction has a 1 MB ceiling. A 1200px cover is usually a few
     * hundred kilobytes, but a busy artwork can pass the limit - and the failure is a
     * TransactionTooLargeException at the exact moment a song starts, which is the app
     * closing for no visible reason. Above this size the metadata carries only the image
     * url, which the notification loads itself.
     */
    private const val SESSION_BYTES = 300 * 1024

    /** The cover the session carries: square, this many pixels a side, JPEG. */
    const val SESSION_SIDE = 1024

    /** The sharp address of a thumbnail, or null. */
    fun highRes(url: String?): String? = Thumbs.highRes(url)

    /**
     * The cover as metadata artwork, when it fits a session call; null otherwise so the
     * caller falls back to [highRes] as the artwork uri.
     */
    fun sessionArtwork(url: String?): ByteArray? {
        val bytes = peek(url) ?: return null
        return if (bytes.size <= SESSION_BYTES) bytes else null
    }

    fun peek(url: String?): ByteArray? {
        val key = highRes(url) ?: return null
        return memory.get(key)
    }

    /**
     * Downloads the cover in the background when it is not in memory yet, and hands it to
     * [onReady] on the main thread once it is.
     *
     * The callback is how a song that started before its cover arrived still ends up with
     * the cover in the notification: the player replaces the playing item's metadata with
     * the finished bytes (v2.8.0). Every caller waiting for the same url is answered once,
     * and a cover already in memory answers at once.
     */
    fun request(url: String?, onReady: ((ByteArray) -> Unit)? = null) {
        val key = highRes(url) ?: return
        val cached = memory.get(key)
        if (cached != null) {
            if (onReady != null) main.post { onReady(cached) }
            return
        }
        if (onReady != null) {
            waiting.getOrPut(key) { java.util.Collections.synchronizedList(ArrayList()) }.add(onReady)
        }
        if (inFlight.putIfAbsent(key, true) != null) return
        executor.execute {
            val bytes = try {
                fetchLadder(key)
            } finally {
                inFlight.remove(key)
            }
            if (bytes != null && bytes.isNotEmpty()) {
                val ready = sessionSized(bytes)
                if (ready != null) memory.put(key, ready)
            }
            val listeners = waiting.remove(key).orEmpty().toList()
            if (listeners.isNotEmpty()) {
                val art = memory.get(key)
                main.post { listeners.forEach { listener -> runCatching { if (art != null) listener(art) } } }
            }
        }
    }

    /** Blocking fetch with a short budget, used only from a worker thread. */
    fun fetch(url: String): ByteArray? = runCatching {
        Http.get(url, mapOf("Accept" to "image/*,image/webp,*/*")).use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val length = resp.body?.contentLength() ?: -1L
            if (length > MAX_BYTES) return@runCatching null
            val bytes = resp.body?.bytes() ?: return@runCatching null
            if (bytes.size > MAX_BYTES) null else bytes
        }
    }.getOrNull()

    /**
     * The first cover of the ladder that the server actually has.
     *
     * YouTube only keeps `maxresdefault` for uploads that had a large master: everything
     * else answers 404 there and the cover was never downloaded, which is the second half
     * of the missing Now Bar artwork. The 640px still is what the app falls back to in the
     * lists, and it is sharp enough for a notification.
     */
    fun fetchLadder(url: String): ByteArray? {
        val candidates = Thumbs.ladder(url).ifEmpty { listOf(url) }
        for (candidate in candidates) {
            val bytes = fetch(candidate)
            if (bytes != null && bytes.isNotEmpty()) return bytes
            Thumbs.markBroken(candidate)
        }
        return null
    }

    /**
     * The bytes a media session should carry: decoded, scaled to [SESSION_SIDE] and
     * re-encoded as JPEG, so a poster-sized PNG never crosses a Binder at its full weight.
     *
     * A picture that cannot be decoded is returned as it came - a notification with the
     * original bytes is still better than no picture - unless it is over the session limit,
     * in which case there is nothing safe to send and the url stands in.
     */
    fun sessionSized(raw: ByteArray): ByteArray? {
        if (raw.isEmpty()) return null
        val decoded = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            bounds.outWidth to bounds.outHeight
        }.getOrNull()
        if (decoded == null || decoded.first <= 0 || decoded.second <= 0) {
            return if (raw.size <= SESSION_BYTES) raw else null
        }
        val (width, height) = decoded
        if (width <= SESSION_SIDE && height <= SESSION_SIDE && raw.size <= SESSION_BYTES) return raw
        val bitmap = runCatching {
            val sample = sampleSize(width, height, SESSION_SIDE)
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
        }.getOrNull() ?: return if (raw.size <= SESSION_BYTES) raw else null
        val scaled = runCatching {
            val side = minOf(bitmap.width, bitmap.height)
            val square = Bitmap.createBitmap(
                bitmap,
                (bitmap.width - side) / 2,
                (bitmap.height - side) / 2,
                side,
                side
            )
            val target = SESSION_SIDE.coerceAtMost(side)
            if (square.width == target) square else Bitmap.createScaledBitmap(square, target, target, true)
        }.getOrDefault(bitmap)
        val out = ByteArrayOutputStream()
        runCatching { scaled.compress(Bitmap.CompressFormat.JPEG, 88, out) }
        if (scaled !== bitmap) runCatching { scaled.recycle() }
        runCatching { bitmap.recycle() }
        val bytes = out.toByteArray()
        return when {
            bytes.isEmpty() -> null
            bytes.size <= SESSION_BYTES -> bytes
            // Still too heavy at 1024: one more pass at half the side, which is far below
            // the Binder ceiling even for a very busy picture.
            else -> shrink(bytes)
        }
    }

    private fun shrink(bytes: ByteArray): ByteArray? {
        val bitmap = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull() ?: return null
        val half = SESSION_SIDE / 2
        val small = runCatching { Bitmap.createScaledBitmap(bitmap, half, half, true) }.getOrDefault(bitmap)
        val out = ByteArrayOutputStream()
        runCatching { small.compress(Bitmap.CompressFormat.JPEG, 85, out) }
        if (small !== bitmap) runCatching { small.recycle() }
        runCatching { bitmap.recycle() }
        return out.toByteArray().takeIf { it.isNotEmpty() && it.size <= SESSION_BYTES }
    }

    /** The power-of-two sample that brings a picture down to roughly [side] pixels. */
    fun sampleSize(width: Int, height: Int, side: Int): Int {
        if (width <= 0 || height <= 0 || side <= 0) return 1
        var sample = 1
        while (width / (sample * 2) >= side && height / (sample * 2) >= side) sample *= 2
        return sample
    }

    fun clear() {
        memory.evictAll()
    }
}
