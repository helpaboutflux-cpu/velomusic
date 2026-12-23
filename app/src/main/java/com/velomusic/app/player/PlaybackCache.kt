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
     * How much of a coming song is fetched ahead into the disk cache (v2.15.9, from Lite
     * v1.1.3).
     *
     * The warm-up only needs the first beats to be there so the song starts at once; the
     * rest streams as it plays. 384KB covers tens of seconds of the stream, finishes
     * faster than the old 1.5MB head start (which took seconds on a mobile connection), and
     * spends far less data on rows the listener may not reach.
     */
    const val PREFETCH_BYTES = 384_000L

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
        val upstream = DefaultDataSource.Factory(context.applicationContext, VeloDataSourceFactory())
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
    }

    /**
     * Fills the start of a track into the cache ahead of time. Safe to call for a track
     * that is already cached or already being fetched: it returns at once.
     */
    fun prefetch(context: Context, videoId: String) {
        if (prefetching.putIfAbsent(videoId, true) != null) return
        Thread {
            try {
                val uri = android.net.Uri.parse(StreamResolver.audioUri(videoId))
                val spec = DataSpec.Builder()
                    .setUri(uri)
                    .setKey(uri.toString())
                    .setLength(PREFETCH_BYTES)
                    .build()
                val source = cacheDataSource(context).createDataSource()
                CacheWriter(source, spec, null, null).cache()
            } catch (_: Throwable) {
                // A warm-up is an optimisation: a failure must never surface anywhere.
            } finally {
                prefetching.remove(videoId)
            }
        }.apply {
            // The thread name marks this as a background warm-up: InnerTube lets a tap's own
            // player call go first and keeps the 400ms gap only between warm-ups (v2.15.9).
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
