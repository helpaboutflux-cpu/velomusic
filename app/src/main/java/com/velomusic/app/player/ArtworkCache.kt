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

    /** The sharp address of a thumbnail, or null. */
    fun highRes(url: String?): String? = Thumbs.highRes(url)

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
