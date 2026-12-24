package com.velomusic.app.player

import android.content.Context
import org.json.JSONObject
import java.io.File
import kotlin.math.max

/**
 * VeloMusic Lite v1.1.4 — the dual-TTL smart cache.
 *
 * The disk cache itself is the same media3 [PlaybackCache] (stream urls, the audio cache and
 * mqdefault thumbnails are untouched). This adds one thing on top: a small ledger that
 * remembers why a song is in the cache and when it was last used, so two kinds of songs get
 * the two lifetimes the listener asked for:
 *
 *  - **AUTO**: a song that was only fetched behind the listener from the queue (queue
 *    prefetch). It is dropped after [CachePolicy.AUTO_TTL_MS] (7 days) since it was last
 *    prefetched/played.
 *  - **USER**: a song the listener actually played (searched for or played from a playlist).
 *    It survives past 7 days and is dropped only after [CachePolicy.USER_TTL_MS] (30 days)
 *    since the last time it was played. Playing it again refreshes the 30-day timer.
 *
 * On top of the lifetimes there is a safety cap ([CachePolicy.CAP_BYTES], 500MB): when the
 * cache is over it, the oldest AUTO entries go first, then the oldest USER entries.
 *
 * Nothing here polls or schedules work: the sweep is one pass on a low-priority daemon
 * thread when the app starts and right after a song starts playing.
 */
object CachePolicy {

    const val DAY_MS = 24L * 60 * 60 * 1000
    const val AUTO_TTL_MS = 7L * DAY_MS
    const val USER_TTL_MS = 30L * DAY_MS

    /** Safety ceiling of the audio cache; over it the oldest AUTO entries are dropped first. */
    const val CAP_BYTES = 500L * 1024 * 1024

    /** Where a cached song came from. */
    enum class Origin { AUTO, USER }

    data class Entry(
        val videoId: String,
        val origin: Origin,
        /** The last time the listener actually played the song (USER TTL starts here). */
        val lastPlayedAt: Long = 0L,
        /** The last time the queue prefetch fetched it (AUTO TTL starts here). */
        val prefetchedAt: Long = 0L,
        /** Bytes currently held for this song, as measured from the media3 cache. */
        val bytes: Long = 0L,
        /** v1.1.7: the itag of the stream the cached bytes belong to (0 = not recorded yet). */
        val itag: Int = 0,
        /** v1.1.7: the full length of that stream in bytes (0 = unknown). */
        val contentLength: Long = 0L,
        /** v1.1.7: true once the whole file was cached (a truncated entry is repaired). */
        val completed: Boolean = false
    )

    /** A play upgrades the row to USER and refreshes its 30-day timer. */
    fun markPlayed(existing: Entry?, videoId: String, now: Long): Entry {
        val base = existing ?: Entry(videoId, Origin.AUTO)
        return base.copy(origin = Origin.USER, lastPlayedAt = now)
    }

    /**
     * A background prefetch: a new row is AUTO (7 days). A song the listener already played
     * stays USER — the prefetch only notes that it was fetched again.
     */
    fun markPrefetched(existing: Entry?, videoId: String, now: Long, bytes: Long = 0L): Entry {
        val base = existing ?: Entry(videoId, Origin.AUTO)
        return base.copy(
            prefetchedAt = now,
            bytes = max(base.bytes, bytes)
        )
    }

    fun isExpired(entry: Entry, now: Long): Boolean = when (entry.origin) {
        Origin.AUTO -> now - max(entry.prefetchedAt, entry.lastPlayedAt) >= AUTO_TTL_MS
        Origin.USER -> now - entry.lastPlayedAt >= USER_TTL_MS
    }

    /** What one sweep keeps and what it removes. */
    data class Sweep(val keep: List<Entry>, val remove: List<Entry>)

    /**
     * Decides one sweep: every expired entry goes (AUTO past 7 days, USER past 30 days), and
     * if the cache is still over [capBytes] the oldest AUTO entries are removed first, then
     * the oldest USER entries, until it fits.
     */
    fun plan(
        entries: Collection<Entry>,
        now: Long,
        totalBytes: Long,
        capBytes: Long = CAP_BYTES
    ): Sweep {
        val removed = ArrayList<Entry>()
        val alive = ArrayList<Entry>()
        for (entry in entries) {
            if (isExpired(entry, now)) removed.add(entry) else alive.add(entry)
        }
        var total = totalBytes - removed.sumOf { it.bytes }
        if (total > capBytes) {
            val order = alive.sortedWith(
                compareBy<Entry> { if (it.origin == Origin.AUTO) 0 else 1 }
                    .thenBy {
                        if (it.origin == Origin.AUTO) max(it.prefetchedAt, it.lastPlayedAt)
                        else it.lastPlayedAt
                    }
            )
            for (victim in order) {
                if (total <= capBytes) break
                alive.remove(victim)
                removed.add(victim)
                total -= victim.bytes
            }
        }
        return Sweep(alive, removed)
    }

    /** The media3 cache key of one song (`velo://audio/{id}`). */
    fun keyOf(videoId: String): String = StreamResolver.audioUri(videoId)

    /** The video id of a media3 cache key, or null when the key is not an audio stream. */
    fun videoIdOf(key: String): String? =
        key.takeIf { it.startsWith("${StreamResolver.SCHEME}://${StreamResolver.HOST_AUDIO}/") }
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
}

/**
 * The ledger behind [CachePolicy], persisted as `cache_ledger.json` in the app's files dir.
 *
 * It is deliberately small and lock-protected: a play, a prefetch and a sweep can happen on
 * three different threads, and every write is one pass over the map.
 */
object SmartCache {

    private const val FILE = "cache_ledger.json"

    private val entries = LinkedHashMap<String, CachePolicy.Entry>()
    private val lock = Any()

    @Volatile private var loaded = false
    @Volatile private var sweeping = false
    @Volatile private var persisting = false

    private fun file(context: Context): File = File(context.applicationContext.filesDir, FILE)

    private fun loadLocked(context: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val f = file(context)
            if (!f.isFile) return
            val root = JSONObject(f.readText())
            val arr = root.optJSONArray("entries") ?: return
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                val origin = runCatching { CachePolicy.Origin.valueOf(o.optString("origin")) }
                    .getOrDefault(CachePolicy.Origin.AUTO)
                entries[id] = CachePolicy.Entry(
                    videoId = id,
                    origin = origin,
                    lastPlayedAt = o.optLong("lastPlayedAt"),
                    prefetchedAt = o.optLong("prefetchedAt"),
                    bytes = o.optLong("bytes"),
                    itag = o.optInt("itag"),
                    contentLength = o.optLong("contentLength"),
                    completed = o.optBoolean("completed", false)
                )
            }
        }
    }

    private fun persistLocked(context: Context) {
        runCatching {
            val arr = org.json.JSONArray()
            for (e in entries.values) {
                arr.put(
                    JSONObject()
                        .put("id", e.videoId)
                        .put("origin", e.origin.name)
                        .put("lastPlayedAt", e.lastPlayedAt)
                        .put("prefetchedAt", e.prefetchedAt)
                        .put("bytes", e.bytes)
                        .put("itag", e.itag)
                        .put("contentLength", e.contentLength)
                        .put("completed", e.completed)
                )
            }
            val root = JSONObject().put("entries", arr)
            val f = file(context)
            val tmp = File(f.parentFile, "$FILE.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(f)) {
                f.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    /** Reads the ledger once on the launch's start-up thread, so a tap never waits for disk. */
    fun attach(context: Context) {
        synchronized(lock) { loadLocked(context) }
    }

    /** Writes the ledger on a quiet daemon thread: a tap or a prefetch never blocks on disk. */
    private fun schedulePersist(context: Context) {
        if (persisting) return
        persisting = true
        val app = context.applicationContext
        runCatching {
            Thread({
                try {
                    synchronized(lock) { persistLocked(app) }
                } catch (_: Throwable) {
                } finally {
                    persisting = false
                }
            }, "velo-cache-ledger").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }.start()
        }.onFailure { persisting = false }
    }

    /** A song the listener is playing now: USER origin, 30-day timer refreshed. */
    fun markPlayed(context: Context, videoId: String, now: Long = System.currentTimeMillis()) {
        if (videoId.length != 11) return
        synchronized(lock) {
            loadLocked(context)
            entries[videoId] = CachePolicy.markPlayed(entries[videoId], videoId, now)
        }
        schedulePersist(context)
    }

    /** A song the queue prefetch is fetching ahead: AUTO origin unless it is already USER. */
    fun markPrefetched(context: Context, videoId: String, now: Long = System.currentTimeMillis()) {
        if (videoId.length != 11) return
        synchronized(lock) {
            loadLocked(context)
            entries[videoId] = CachePolicy.markPrefetched(entries[videoId], videoId, now)
        }
        schedulePersist(context)
    }

    /**
     * v1.1.7: records which stream (itag + full length) the cached bytes of [videoId] belong
     * to, and answers whether the bytes already there are from another stream or cut short.
     * The caller ([StreamCacheGuard]) drops the key on any verdict other than OK before the
     * player opens it, so two itags can never mix into one cached file.
     */
    fun noteStream(
        context: Context,
        videoId: String,
        itag: Int,
        contentLength: Long,
        now: Long = System.currentTimeMillis()
    ): CacheIntegrity.Verdict {
        if (videoId.length != 11) return CacheIntegrity.Verdict.OK
        var verdict = CacheIntegrity.Verdict.OK
        synchronized(lock) {
            loadLocked(context)
            val old = entries[videoId]
            val cached = actualBytes(context, videoId) ?: 0L
            if (old != null) {
                verdict = CacheIntegrity.judge(
                    old.itag, itag, old.contentLength, contentLength, cached, old.completed
                )
            }
            if (verdict != CacheIntegrity.Verdict.OK) {
                // The old bytes are not this stream: clear the record so the fresh bytes can be
                // written under it (the caller removes the cache key itself).
                val base = old ?: CachePolicy.Entry(videoId, CachePolicy.Origin.AUTO, prefetchedAt = now)
                entries[videoId] = base.copy(
                    itag = itag,
                    contentLength = contentLength,
                    completed = false,
                    bytes = 0L
                )
            } else if (old != null) {
                entries[videoId] = old.copy(
                    itag = if (itag > 0) itag else old.itag,
                    contentLength = if (contentLength > 0L) contentLength else old.contentLength,
                    bytes = maxOf(old.bytes, cached)
                )
            } else {
                entries[videoId] = CachePolicy.Entry(
                    videoId = videoId,
                    origin = CachePolicy.Origin.AUTO,
                    prefetchedAt = now,
                    bytes = cached,
                    itag = itag,
                    contentLength = contentLength
                )
            }
        }
        schedulePersist(context)
        return verdict
    }

    /** Marks the song as fully cached once all [CachePolicy.Entry.contentLength] bytes are on disk. */
    fun markCompletedIfWhole(context: Context, videoId: String) {
        if (videoId.length != 11) return
        var changed = false
        synchronized(lock) {
            loadLocked(context)
            val old = entries[videoId] ?: return
            val cached = actualBytes(context, videoId) ?: 0L
            if (!old.completed && CacheIntegrity.holdsWhole(old.contentLength, cached)) {
                entries[videoId] = old.copy(completed = true, bytes = cached)
                changed = true
            }
        }
        if (changed) schedulePersist(context)
    }

    fun forget(context: Context, videoId: String) {
        synchronized(lock) {
            loadLocked(context)
            entries.remove(videoId)
        }
        schedulePersist(context)
    }

    fun clear(context: Context) {
        synchronized(lock) {
            loadLocked(context)
            entries.clear()
        }
        schedulePersist(context)
    }

    fun entry(context: Context, videoId: String, now: Long = System.currentTimeMillis()): CachePolicy.Entry? {
        synchronized(lock) {
            loadLocked(context)
            return entries[videoId]?.copy(bytes = actualBytes(context, videoId) ?: entries[videoId]!!.bytes)
        }
    }

    private fun actualBytes(context: Context, videoId: String): Long? =
        PlaybackCache.cachedBytesByKey(context)[CachePolicy.keyOf(videoId)]

    /**
     * One sweep: drop expired rows, enforce the 500MB cap (oldest AUTO first), persist the
     * ledger. Returns how many songs were removed.
     */
    fun sweep(context: Context, now: Long = System.currentTimeMillis()): Int = synchronized(lock) {
        loadLocked(context)
        val cached = PlaybackCache.cachedBytesByKey(context)
        // A song cached by an older build has no ledger row yet: treat it as the listener's
        // own (USER, 30 days from now) rather than silently deleting their offline song.
        for ((key, bytes) in cached) {
            val id = CachePolicy.videoIdOf(key) ?: continue
            val old = entries[id]
            if (old == null) {
                entries[id] = CachePolicy.Entry(
                    videoId = id,
                    origin = CachePolicy.Origin.USER,
                    lastPlayedAt = now,
                    prefetchedAt = now,
                    bytes = bytes
                )
            } else {
                entries[id] = old.copy(bytes = bytes)
            }
        }
        // Ledger rows whose bytes are already gone stay as cheap tombstones only while their
        // lifetime holds; the plan below removes them once expired.
        val total = cached.values.sum()
        val plan = CachePolicy.plan(entries.values, now, total)
        for (victim in plan.remove) {
            PlaybackCache.removeKey(context, CachePolicy.keyOf(victim.videoId))
            entries.remove(victim.videoId)
        }
        // Remove ledger entries for songs that are not in the cache at all and whose lifetime
        // is over (bytes 0 rows do not affect the cap, but they should not pile up forever).
        val keepIds = plan.keep.mapTo(HashSet()) { it.videoId }
        val doomed = entries.keys.filter { it !in keepIds }
        doomed.forEach { entries.remove(it) }
        persistLocked(context)
        plan.remove.size
    }

    /**
     * The same sweep on one low-priority daemon thread, for the app start and the moment a
     * song starts. A sweep already running skips the new request: one pass is enough.
     */
    fun sweepAsync(context: Context) {
        if (sweeping) return
        sweeping = true
        val app = context.applicationContext
        runCatching {
            Thread({
                try {
                    sweep(app)
                } catch (_: Throwable) {
                    // A sweep is housekeeping: a failure must never surface anywhere.
                } finally {
                    sweeping = false
                }
            }, "velo-cache-sweep").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }.start()
        }.onFailure { sweeping = false }
    }

    /** A test resets the in-memory ledger so the next call reads the file again. */
    internal fun resetForTest() {
        synchronized(lock) {
            entries.clear()
            loaded = false
        }
    }
}
