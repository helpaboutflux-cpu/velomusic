package com.velomusic.app.player

import android.content.Context
import com.velomusic.app.data.Track
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The song, the queue and the playhead the app was left with.
 *
 * Until v2.4.0 the player only knew its session while the playback service lived: closing the
 * app from the recents list took the service with it, and the next launch opened on an empty
 * screen - no mini player, no queue, the song to be found again by hand. The session is now
 * written to a small file while the app plays (every few seconds, and once more when the app
 * is swiped away), and read back at launch so the mini player is there with the same song and
 * the same place in it.
 *
 * The record is plain data, so the round trip is checked in a unit test without a device.
 */
data class SavedSession(
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0L,
    val playing: Boolean = false,
    val queueTitle: String = "",
    val savedAt: Long = 0L
) {
    /** The row that was playing. */
    val current: Track? get() = queue.getOrNull(index.coerceIn(0, queue.lastIndex.coerceAtLeast(0)))

    val isEmpty: Boolean get() = queue.isEmpty() || current == null

    fun toJson(): JSONObject = JSONObject().apply {
        val rows = JSONArray()
        queue.forEach { rows.put(it.toJson()) }
        put("queue", rows)
        put("index", index)
        put("position", positionMs)
        put("playing", playing)
        put("title", queueTitle)
        put("savedAt", savedAt)
    }

    companion object {
        fun fromJson(raw: String?): SavedSession? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(raw)
                val rows = o.optJSONArray("queue") ?: return null
                val queue = ArrayList<Track>(rows.length())
                for (i in 0 until rows.length()) {
                    rows.optJSONObject(i)?.let { row ->
                        runCatching { Track.fromJson(row) }.getOrNull()
                            ?.takeIf { it.id.isNotBlank() }
                            ?.let { queue.add(it) }
                    }
                }
                if (queue.isEmpty()) return null
                SavedSession(
                    queue = queue,
                    index = o.optInt("index", 0).coerceIn(0, queue.lastIndex),
                    positionMs = o.optLong("position").coerceAtLeast(0L),
                    playing = o.optBoolean("playing"),
                    queueTitle = o.optString("title"),
                    savedAt = o.optLong("savedAt")
                )
            }.getOrNull()
        }
    }
}

/** The one file the last session lives in, inside the app's own storage. */
object SessionStore {

    private const val FILE = "last_session.json"

    /** A session older than this is not the "last played" one any more. */
    const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000

    private fun file(context: Context): File = File(context.applicationContext.filesDir, FILE)

    fun save(context: Context, session: SavedSession) {
        if (session.isEmpty) return
        runCatching {
            val target = file(context)
            val tmp = File(target.parentFile, "$FILE.tmp")
            tmp.writeText(session.toJson().toString())
            // A rename is atomic on the same filesystem: a process that dies mid-write leaves
            // the previous record rather than half a file.
            if (!tmp.renameTo(target)) {
                target.writeText(session.toJson().toString())
                tmp.delete()
            }
        }
    }

    fun load(context: Context): SavedSession? = runCatching {
        val f = file(context)
        if (!f.exists()) return null
        val session = SavedSession.fromJson(f.readText()) ?: return null
        if (session.savedAt > 0 && System.currentTimeMillis() - session.savedAt > MAX_AGE_MS) {
            return null
        }
        session
    }.getOrNull()

    /**
     * The session read once on the start-up thread, for the first frame's mini player
     * (v2.14.4).
     *
     * `restoreSession` is called from the shell's own composition, and it read this file on
     * the thread that draws the screen. The read is small but it is a disk read in the middle
     * of the opening: it now happens beside the launch, and the shell only takes the answer.
     * `loaded` says whether the disk has been read at all yet, so a lookup that arrives first
     * still reads it (on its own caller's lane) instead of reporting "no session".
     */
    @Volatile private var preloaded: SavedSession? = null
    @Volatile private var preloadedOnce: Boolean = false

    fun preload(context: Context) {
        if (preloadedOnce) return
        preloaded = load(context)
        preloadedOnce = true
    }

    /** The session, from the start-up read when it has happened, from the disk otherwise. */
    fun take(context: Context): SavedSession? {
        if (preloadedOnce) return preloaded
        val read = load(context)
        preloaded = read
        preloadedOnce = true
        return read
    }

    /** What the start-up read found, without touching the disk (tests and diagnostics). */
    fun preloadedOrNull(): SavedSession? = if (preloadedOnce) preloaded else null

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }
}
