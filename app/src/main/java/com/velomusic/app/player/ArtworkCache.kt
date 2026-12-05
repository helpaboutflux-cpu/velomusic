package com.velomusic.app.player

import android.util.LruCache
import com.velomusic.app.net.Http
import com.velomusic.app.ui.Thumbs
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * High-resolution cover bytes for the media notification and the lock screen.
 *
 * The list thumbnails are 60–120 px wide, which is what made Samsung's One UI paint the
 * notification background from a magnified, broken image. The media session wants a real
 * picture, so the cover is downloaded once at ~1200 px and handed to the media metadata as
 * `artworkData`; the upgraded `artworkUri` stays as the fallback while that download runs.
 */
object ArtworkCache {

    /** ~24MB: a few dozen 1200px covers, enough for a listening session. */
    private val memory = LruCache<String, ByteArray>(24 * 1024 * 1024)

    private val inFlight = ConcurrentHashMap<String, Boolean>()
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

    /** Downloads the cover in the background when it is not in memory yet. */
    fun request(url: String?) {
        val key = highRes(url) ?: return
        if (memory.get(key) != null) return
        if (inFlight.putIfAbsent(key, true) != null) return
        executor.execute {
            try {
                val bytes = fetch(key)
                if (bytes != null && bytes.isNotEmpty()) memory.put(key, bytes)
            } finally {
                inFlight.remove(key)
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

    fun clear() = memory.evictAll()
}
