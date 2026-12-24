package com.velomusic.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.database.StandaloneDatabaseProvider
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * A disk cache that sits under the player.
 *
 * Every stream the player opens is written to `cacheDir/media_cache` as it plays, keyed by
 * the `velo://audio/{id}` uri rather than the googlevideo url, so a song that was heard
 * once starts instantly the next time even though YouTube hands out a fresh signed url
 * every time. The same cache is what makes the "next song" pre-warm useful: the first
 * couple of megabytes of a queued track are fetched while the current one still plays.
 */
@OptIn(UnstableApi::class)
object PlaybackCache {

    private const val MAX_BYTES = 512L * 1024 * 1024

    /**
     * How much of a coming song is fetched ahead into the disk cache (v1.1.3).
     *
     * The warm-up only needs the first beats to be there so the song starts at once; the
     * rest streams as it plays. 384KB covers tens of seconds of the light stream, finishes
     * faster than the old 1.5MB head start (which took seconds on a mobile connection), and
     * spends far less data on rows the listener may not reach. Lite stays light.
     */
    const val PREFETCH_BYTES = 384_000L

    /**
     * How much of a coming song is cached on Wi-Fi (v1.1.4).
     *
     * On Wi-Fi the queue behind the playing song is cached ahead (up to 20 songs), and a
     * whole song is only a few megabytes on the light stream: this ceiling covers a full
     * song and CacheWriter stops at the end of the stream, so a song shorter than this is
     * cached in full for an instant, offline-safe replay. On mobile data the small
     * [PREFETCH_BYTES] head start stays unless the listener turns on "모바일 데이터에서도
     * 대기열 미리 받기".
     */
    const val WIFI_PREFETCH_BYTES = 12_000_000L

    /** At most two full-song downloads run at once, so a Wi-Fi queue warm-up stays quiet. */
    private val audioGate = java.util.concurrent.Semaphore(2)

    @Volatile private var simpleCache: SimpleCache? = null
    @Volatile private var database: StandaloneDatabaseProvider? = null
    private val prefetching = ConcurrentHashMap<String, Boolean>()

    private fun cache(context: Context): SimpleCache {
        simpleCache?.let { return it }
        return synchronized(this) {
            simpleCache ?: run {
                val dir = File(context.cacheDir, "media_cache")
                dir.mkdirs()
                val db = database ?: StandaloneDatabaseProvider(context.applicationContext).also { database = it }
                SimpleCache(dir, LeastRecentlyUsedCacheEvictor(MAX_BYTES), db).also { simpleCache = it }
            }
        }
    }

    /** The factory the player should read through: cache first, then the network. */
    fun mediaSourceFactory(context: Context): DataSource.Factory = cacheDataSource(context)

    private fun cacheDataSource(context: Context): CacheDataSource.Factory {
        // v1.1.7: the factory carries the context so the stream data source can check the
        // cache entry's integrity (itag / length / truncation) before opening it.
        val upstream = DefaultDataSource.Factory(context.applicationContext, VeloDataSourceFactory(context.applicationContext))
        return CacheDataSource.Factory()
            .setCache(cache(context))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            // The media id, not the url: googlevideo links expire and carry a signature,
            // so keying on the url would miss every time.
            .setCacheKeyFactory { spec: DataSpec -> spec.key ?: spec.uri.toString() }
    }

    fun sizeBytes(context: Context): Long = runCatching { cache(context).cacheSpace }.getOrDefault(0L)

    fun clear(context: Context) {
        runCatching {
            val c = cache(context)
            c.keys.toList().forEach { key -> c.removeResource(key) }
        }
        runCatching { SmartCache.clear(context) }
    }

    /** Bytes held for every cached audio stream, keyed by the `velo://audio/{id}` key. */
    internal fun cachedBytesByKey(context: Context): Map<String, Long> = runCatching {
        val c = cache(context)
        val out = HashMap<String, Long>()
        for (key in c.keys.toList()) {
            if (CachePolicy.videoIdOf(key) == null) continue
            val bytes = runCatching { c.getCachedBytes(key, 0, Long.MAX_VALUE) }.getOrDefault(0L)
            if (bytes > 0L) out[key] = bytes
        }
        out
    }.getOrDefault(emptyMap())

    /** Removes one cached key (used by the smart cache sweep and the integrity guard). */
    internal fun removeKey(context: Context, key: String) {
        runCatching { cache(context).removeResource(key) }
    }

    /** Bytes held for one song's audio stream (`velo://audio/{id}`), 0 when it is not cached. */
    fun cachedBytes(context: Context, videoId: String): Long =
        cachedBytesByKey(context)[CachePolicy.keyOf(videoId)] ?: 0L

    /**
     * v1.1.7: drops the cached bytes and the ledger row of one song so the next open asks for
     * a fresh stream url (the aggressive cache clear of the error recovery, and the itag mix
     * guard).
     */
    fun dropCachedBytes(context: Context, videoId: String) {
        if (videoId.length != 11) return
        removeKey(context, CachePolicy.keyOf(videoId))
    }

    /**
     * Drops what the device cached for one video id.
     *
     * A song that was saved as a live stage and is now played from the label's own upload
     * leaves the stage's audio behind in the cache: it would never be heard again (the row
     * names another id now), and on a full cache it is the official recording that would be
     * evicted instead. The migration drops it (v2.4.0).
     */
    fun forget(context: Context, videoId: String) {
        if (videoId.length != 11) return
        runCatching {
            val c = cache(context)
            val key = StreamResolver.audioUri(videoId)
            c.removeResource(key)
        }
        runCatching { SmartCache.forget(context, videoId) }
    }

    /**
     * Fills the start of a track into the cache ahead of time. Safe to call for a track
     * that is already cached or already being fetched: it returns at once.
     */
    fun prefetch(context: Context, videoId: String, full: Boolean = false) {
        if (prefetching.putIfAbsent(videoId, true) != null) return
        // The ledger marks this song AUTO (7 days) unless the listener has already played it
        // as USER (30 days) — v1.1.4 dual-TTL smart cache.
        runCatching { SmartCache.markPrefetched(context, videoId) }
        val app = context.applicationContext
        Thread {
            var acquired = false
            try {
                val uri = android.net.Uri.parse(StreamResolver.audioUri(videoId))
                val builder = DataSpec.Builder()
                    .setUri(uri)
                    .setKey(uri.toString())
                if (full) {
                    // Wi-Fi queue prefetch: a whole song (up to the ceiling, EOF ends it).
                    audioGate.acquire()
                    acquired = true
                    builder.setLength(WIFI_PREFETCH_BYTES)
                } else {
                    builder.setLength(PREFETCH_BYTES)
                }
                val spec = builder.build()
                val source = cacheDataSource(app).createDataSource()
                CacheWriter(source, spec, null, null).cache()
                // A full prefetch that reached the end of the stream may have stored the
                // whole song: mark it completed so a later cut entry is recognised as truncated.
                if (full) runCatching { SmartCache.markCompletedIfWhole(app, videoId) }
            } catch (_: Throwable) {
                // A warm-up is an optimisation: a failure must never surface anywhere.
            } finally {
                if (acquired) audioGate.release()
                prefetching.remove(videoId)
            }
        }.apply {
            // The thread name marks this as a background warm-up: InnerTube lets a tap's own
            // player call go first and keeps the 400ms gap only between warm-ups (v1.1.3).
            name = "velo-prefetch-audio"
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }.start()
    }

    fun release() {
        runCatching { simpleCache?.release() }
        simpleCache = null
        runCatching { database?.close() }
        database = null
    }
}
