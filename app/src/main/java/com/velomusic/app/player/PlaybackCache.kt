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

    /** The format (itag and length) last written under a cache key (v2.15.10). */
    private data class FormatMark(val itag: Int, val contentLength: Long)
    private val formats = ConcurrentHashMap<String, FormatMark>()

    private fun cache(context: Context): SimpleCache {
        simpleCache?.let { return it }
        return synchronized(this) {
            simpleCache ?: run {
                val app = context.applicationContext
                val dir = File(app.cacheDir, "media_cache")
                dir.mkdirs()
                val db = database ?: StandaloneDatabaseProvider(app).also { database = it }
                val created = SimpleCache(dir, LeastRecentlyUsedCacheEvictor(MAX_BYTES), db)
                simpleCache = created
                // v2.15.10: every resolved stream tells the cache its itag and length, so
                // bytes of a different format are dropped before they can mix in one entry.
                StreamResolver.onResolved = { kind, videoId, itag, contentLength ->
                    runCatching {
                        val key = cacheKeyFor(kind, videoId)
                        dropStaleCachedBytes(app, key, itag, contentLength)
                        // A truncated entry for this stream is dropped now, before the player
                        // reads it (v2.15.10).
                        if (contentLength > 0L) holdsWhole(app, key, contentLength)
                    }
                }
                created
            }
        }
    }

    /** The velo uri the player caches a stream under, from the resolved host name. */
    fun cacheKeyFor(kind: String, videoId: String): String = when (kind) {
        StreamResolver.HOST_VIDEO -> StreamResolver.videoUri(videoId)
        StreamResolver.HOST_VIDEO_ONLY -> StreamResolver.videoOnlyUri(videoId)
        StreamResolver.HOST_MERGED -> StreamResolver.videoUri(videoId)
        StreamResolver.HOST_MERGED_AUDIO -> StreamResolver.mergedAudioUri(videoId)
        else -> StreamResolver.audioUri(videoId)
    }

    /** The bytes the cache holds for one key, all spans together. */
    fun cachedBytes(context: Context, key: String): Long = runCatching {
        cache(context).getCachedSpans(key).sumOf { it.length }
    }.getOrDefault(0L)

    /**
     * v2.15.10: whether the cache holds the *whole* stream for [key] at [contentLength].
     *
     * A cached span shorter than the content length is a truncated write (the app was killed,
     * the connection dropped mid-song). It is removed here so the next play is a clean fresh
     * read instead of a stream that stops at the truncation point.
     */
    fun holdsWhole(context: Context, key: String, contentLength: Long): Boolean {
        val bytes = cachedBytes(context, key)
        if (CacheIntegrity.isTruncated(bytes, contentLength)) {
            runCatching { cache(context).removeResource(key) }
            return false
        }
        return CacheIntegrity.holdsWhole(bytes, contentLength)
    }

    /**
     * v2.15.10: pre-emptively drops the bytes cached under [key] when the stream for it now
     * resolves to another itag (codec/bitrate) or content length - two YouTube formats must
     * never be appended into one cache entry. Returns true when old bytes were dropped.
     */
    fun dropStaleCachedBytes(context: Context, key: String, itag: Int, contentLength: Long): Boolean {
        val prev = formats[key]
        val changed = CacheIntegrity.formatChanged(prev?.itag, prev?.contentLength ?: 0L, itag, contentLength)
        formats[key] = FormatMark(itag, contentLength)
        if (!changed) return false
        runCatching { cache(context).removeResource(key) }
        com.velomusic.app.player.PlaybackLog.note(
            "캐시",
            "포맷 변경(itag ${prev?.itag ?: -1} → $itag) · 기존 캐시 바이트 삭제"
        )
        return true
    }

    /** Forgets the format marks and the counters; used by tests. */
    fun clearFormatMarksForTest() {
        formats.clear()
    }

    /** Forgets the format mark of one cache key (used when its bytes are cleared for a retry). */
    fun clearFormatMark(key: String) {
        formats.remove(key)
    }

    /** The format last noted for a key, for the unit tests. */
    fun formatMarkForTest(key: String): Pair<Int, Long>? =
        formats[key]?.let { it.itag to it.contentLength }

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
