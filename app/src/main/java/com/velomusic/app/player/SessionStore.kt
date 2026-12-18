package com.velomusic.app.player

import android.content.Context
import com.velomusic.app.data.ProfileStore
import com.velomusic.app.data.Profiles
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

    /**
     * Whose session the files belong to (v2.15.1): each profile keeps its own last queue,
     * song and playhead, so switching back to a profile brings that profile's queue back and
     * never another's. The first profile keeps `last_session.json`.
     */
    private fun profileId(context: Context): String =
        runCatching { ProfileStore.get(context).activeId.value }
            .getOrDefault(Profiles.DEFAULT_ID)
            .let { Profiles.normalize(it) }

    private fun file(context: Context, id: String = profileId(context)): File =
        File(context.applicationContext.filesDir, Profiles.sessionFileName(id))

    fun save(context: Context, session: SavedSession) {
        if (session.isEmpty) return
        runCatching {
            val id = profileId(context)
            val target = file(context, id)
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(session.toJson().toString())
            // A rename is atomic on the same filesystem: a process that dies mid-write leaves
            // the previous record rather than half a file.
            if (!tmp.renameTo(target)) {
                target.writeText(session.toJson().toString())
                tmp.delete()
            }
            // The in-memory read follows the file, so a take right after a save never sees
            // the old (or missing) answer it cached a moment ago (v2.15.1).
            preloaded = session
            preloadedFor = id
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
     * The read is kept with the profile it was made for (v2.15.1), so a profile switch in the
     * same process reads the new profile's file instead of handing over the old one's.
     */
    @Volatile private var preloaded: SavedSession? = null
    @Volatile private var preloadedFor: String? = null

    fun preload(context: Context) {
        val id = profileId(context)
        if (preloadedFor == id) return
        preloaded = load(context)
        preloadedFor = id
    }

    /** The session, from the start-up read when it was made for this profile. */
    fun take(context: Context): SavedSession? {
        val id = profileId(context)
        if (preloadedFor == id) return preloaded
        val read = load(context)
        preloaded = read
        preloadedFor = id
        return read
    }

    /** What the start-up read found, without touching the disk (tests and diagnostics). */
    fun preloadedOrNull(): SavedSession? = if (preloadedFor != null) preloaded else null

    fun clear(context: Context) {
        runCatching { file(context).delete() }
        preloaded = null
        preloadedFor = profileId(context)
    }

    /** Drops the in-memory read only: the next take reads the active profile's file. */
    fun forgetCache() {
        preloaded = null
        preloadedFor = null
    }
}
