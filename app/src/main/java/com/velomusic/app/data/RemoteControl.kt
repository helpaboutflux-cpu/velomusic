package com.velomusic.app.data

import android.content.Context
import com.velomusic.app.player.PlaybackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * One device's "now playing" as the account carries it.
 *
 * The document is written by the device that is playing and read by the others: the phone
 * sees what the tablet is playing, the tablet sees the phone, and the controls on the other
 * device's card act on the device that owns the sound.
 */
data class RemoteNow(
    val deviceId: String,
    val deviceName: String,
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val thumbnail: String? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val queueSize: Int = 0,
    /** The rows after the one playing, as the device that owns the sound holds them. */
    val queueTracks: List<RemoteQueueEntry> = emptyList(),
    /** Which row of [queueTracks] the device is on, -1 when it does not say. */
    val queueIndex: Int = -1,
    val queueTitle: String = "",
    /** When this snapshot was made, in the sending device's clock. */
    val updatedAt: Long = 0L
) {
    val hasTrack: Boolean get() = title.isNotBlank() || trackId.isNotBlank()

    /** True when the sending device shared the rows themselves, not just their number. */
    val hasQueueList: Boolean get() = queueTracks.isNotEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        put("v", 2)
        put("deviceId", deviceId)
        put("device", deviceName)
        put("trackId", trackId)
        put("title", title)
        put("artist", artist)
        if (thumbnail != null) put("thumbnail", thumbnail)
        put("playing", playing)
        put("pos", positionMs)
        // The count stays where 1.7.0 wrote it, so an older build (and the LK web pages
        // that already read this row) keeps showing a number; the rows are the addition,
        // under names a browser can use as they are.
        put("queue", if (queueTracks.isNotEmpty()) queueTracks.size else queueSize)
        put("queueIndex", queueIndex)
        if (queueTitle.isNotBlank()) put("queueTitle", queueTitle)
        if (queueTracks.isNotEmpty()) {
            put("queueList", JSONArray().apply { queueTracks.forEach { put(it.toJson()) } })
        }
        put("at", updatedAt)
    }

    /** A playable row for the receiving device's own player. */
    fun asTrack(): Track? =
        if (trackId.isBlank() || title.isBlank()) null
        else Track(id = trackId, title = title, artist = artist, thumbnail = thumbnail)

    companion object {
        fun fromJson(o: JSONObject?): RemoteNow? {
            if (o == null) return null
            val id = o.optString("deviceId")
            if (id.isBlank()) return null
            val rows = ArrayList<RemoteQueueEntry>()
            o.optJSONArray("queueList")?.let { arr ->
                for (i in 0 until arr.length()) {
                    RemoteQueueEntry.fromJson(arr.optJSONObject(i))?.let { rows.add(it) }
                }
            }
            return RemoteNow(
                deviceId = id,
                deviceName = o.optString("device").ifBlank { "다른 기기" },
                trackId = o.optString("trackId"),
                title = o.optString("title"),
                artist = o.optString("artist"),
                thumbnail = o.optString("thumbnail").takeIf { it.isNotBlank() },
                playing = o.optBoolean("playing"),
                positionMs = o.optLong("pos"),
                queueSize = o.optInt("queue").takeIf { it > 0 } ?: rows.size,
                queueTracks = rows,
                queueIndex = o.optInt("queueIndex", -1),
                queueTitle = o.optString("queueTitle"),
                updatedAt = o.optLong("at")
            )
        }
    }
}

/** One row of the other device's queue, in the shape the LK web pages can read. */
data class RemoteQueueEntry(
    val id: String,
    val title: String,
    val artist: String = "",
    val thumbnail: String? = null,
    val durationSec: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        if (thumbnail != null) put("thumbnail", thumbnail)
        put("dur", durationSec)
    }

    /** The row as this device would play it, when it ever needs to. */
    fun asTrack(): Track = Track(id = id, title = title, artist = artist, thumbnail = thumbnail, durationSec = durationSec)

    companion object {
        fun fromJson(o: JSONObject?): RemoteQueueEntry? {
            if (o == null) return null
            val title = o.optString("title")
            val id = o.optString("id")
            if (title.isBlank() && id.isBlank()) return null
            return RemoteQueueEntry(
                id = id,
                title = title,
                artist = o.optString("artist"),
                thumbnail = o.optString("thumbnail").takeIf { it.isNotBlank() },
                durationSec = o.optLong("dur")
            )
        }
    }
}

/** A key pressed on another device, addressed to the device that owns the sound. */
data class RemoteCommand(
    val id: String,
    /** toggle, play, pause, next, previous, jump. Empty means "already handled". */
    val action: String,
    val from: String,
    val at: Long,
    /** For "jump": the row of the device's queue to move to; -1 otherwise. */
    val index: Int = -1
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("action", action)
        put("from", from)
        put("at", at)
        if (index >= 0) put("index", index)
    }

    companion object {
        fun fromJson(o: JSONObject?): RemoteCommand? {
            if (o == null) return null
            val id = o.optString("id")
            if (id.isBlank()) return null
            return RemoteCommand(
                id,
                o.optString("action"),
                o.optString("from"),
                o.optLong("at"),
                o.optInt("index", -1)
            )
        }
    }
}

/** What the other-device card shows. */
data class RemoteView(
    val enabled: Boolean = false,
    val peer: RemoteNow? = null,
    val error: String? = null,
    val sending: String? = null
) {
    val active: Boolean get() = peer != null && peer.hasTrack
}

/**
 * Remote playback between the account's devices.
 *
 * Every device keeps two rows in the LK store: `velomusic:now:<device>` with what it is
 * playing, and `velomusic:cmd:<device>` with the last key pressed for it. A device
 * publishes its own row, reads the others' rows to show what they are playing, and carries
 * out a command addressed to it. Because each device writes only its own keys, two devices
 * never overwrite one another's state, and the same rows are readable by the LK web pages.
 *
 * The parsing and the decision of which snapshot is the live one are pure so they can be
 * tested; the polling loop is the only Android part.
 */
object RemoteControl {

    const val NOW_PREFIX = "velomusic:now:"
    const val CMD_PREFIX = "velomusic:cmd:"

    /** How old a snapshot may be and still be shown as "now playing". */
    const val LIVE_WINDOW_MS = 3 * 60 * 1000L

    /** A command older than this is stale and is never carried out. */
    const val COMMAND_WINDOW_MS = 90 * 1000L

    private const val POLL_MS = 9_000L
    private const val PUBLISH_EVERY_MS = 12_000L

    private val _state = MutableStateFlow(RemoteView())
    val state: StateFlow<RemoteView> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    private var context: Context? = null
    private var lastPublish = 0L
    private var lastCommandId: String? = null
    private var lastPublished: RemoteNow? = null
    private var ticking = false

    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences("velo_device", Context.MODE_PRIVATE)
        val known = prefs.getString("id", null)
        if (!known.isNullOrBlank()) return known
        val fresh = UUID.randomUUID().toString().take(8)
        prefs.edit().putString("id", fresh).apply()
        return fresh
    }

    fun start(context: Context) {
        this.context = context.applicationContext
        if (loop != null) return
        _state.value = _state.value.copy(
            enabled = SettingsStore.get(context).remoteControlEnabled
        )
        loop = scope.launch {
            while (true) {
                delay(POLL_MS)
                runCatching { tick() }
            }
        }
    }

    fun stop() {
        loop?.cancel()
        loop = null
    }

    fun setEnabled(context: Context, on: Boolean) {
        SettingsStore.get(context).remoteControlEnabled = on
        _state.value = _state.value.copy(enabled = on, peer = if (on) _state.value.peer else null)
    }

    /**
     * Marks this device's state as changed (a song started, a pause was pressed).
     *
     * Nothing is sent from here: the polling pass already compares what it last published
     * with what is playing and writes only when it differs, and a write on every player
     * event would be two requests a second on the account. The other device sees the
     * change within one pass (nine seconds).
     */
    fun publishNow() {
        lastPublish = 0L
    }

    /** One key for the other device: toggle, play, pause, next, previous. */
    fun send(action: String) {
        val ctx = context ?: return
        val target = _state.value.peer ?: return
        _state.value = _state.value.copy(sending = action)
        scope.launch {
            runCatching {
                val cmd = RemoteCommand(
                    id = UUID.randomUUID().toString().take(10),
                    action = action,
                    from = deviceId(ctx),
                    at = System.currentTimeMillis()
                )
                LkAuth.putRow(CMD_KEY + target.deviceId, cmd.toJson())
            }
            _state.value = _state.value.copy(sending = null)
        }
    }

    /** A tap on a row of the other device's queue: that device moves there and plays. */
    fun jump(index: Int) {
        if (index < 0) return
        val ctx = context ?: return
        val target = _state.value.peer ?: return
        _state.value = _state.value.copy(sending = "jump")
        scope.launch {
            runCatching {
                val cmd = RemoteCommand(
                    id = UUID.randomUUID().toString().take(10),
                    action = "jump",
                    from = deviceId(ctx),
                    at = System.currentTimeMillis(),
                    index = index
                )
                LkAuth.putRow(CMD_KEY + target.deviceId, cmd.toJson())
            }
            _state.value = _state.value.copy(sending = null)
        }
    }

    fun refresh(context: Context) {
        this.context = context.applicationContext
        scope.launch { runCatching { tick() } }
    }

    private suspend fun tick() {
        val ctx = context ?: return
        if (ticking) return
        val settings = SettingsStore.get(ctx)
        if (!settings.remoteControlEnabled || !LkAuth.isSignedIn) {
            _state.value = RemoteView(enabled = settings.remoteControlEnabled)
            return
        }
        ticking = true
        try {
            val mine = deviceId(ctx)
            val st = PlaybackManager.state.value
            val track = st.current
            if (track != null) {
                // The rows themselves travel with the snapshot, so the other device can
                // show the queue and not only count it. The list is cut at
                // [MAX_QUEUE_ROWS] so a long queue does not turn every publish into a
                // large document on the account.
                val now = RemoteNow(
                    deviceId = mine,
                    deviceName = deviceName(),
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    thumbnail = track.thumbnail,
                    playing = st.playing,
                    positionMs = st.positionMs,
                    // What the other device's card can draw: the song playing, then the
                    // rows that come after it, in the order they will play.
                    queueTracks = (listOf(track) + st.queue.filter { it.id != track.id }).take(MAX_QUEUE_ROWS)
                        .map {
                            RemoteQueueEntry(
                                id = it.id,
                                title = it.title,
                                artist = it.artist,
                                thumbnail = it.thumbnail,
                                durationSec = it.durationSec
                            )
                        },
                    queueIndex = 0,
                    queueTitle = st.queueTitle,
                    queueSize = st.queue.size,
                    updatedAt = System.currentTimeMillis()
                )
                val due = System.currentTimeMillis() - lastPublish >= PUBLISH_EVERY_MS
                if (due || lastPublished?.copy(updatedAt = 0L) != now.copy(updatedAt = 0L)) {
                    LkAuth.putRow(NOW_KEY + mine, now.toJson())
                    lastPublish = System.currentTimeMillis()
                    lastPublished = now
                }
            }

            // What the other devices are playing.
            val peers = LkAuth.fetchRows(NOW_PREFIX)
                .mapNotNull { RemoteNow.fromJson(it) }
                .filter { it.deviceId != mine }
            val peer = freshest(peers, System.currentTimeMillis())

            // A key pressed for this device.
            val cmd = RemoteCommand.fromJson(LkAuth.fetchRow(CMD_KEY + mine))
            if (cmd != null && shouldApply(cmd, mine, System.currentTimeMillis()) && cmd.id != lastCommandId) {
                lastCommandId = cmd.id
                apply(ctx, cmd.action, cmd.index)
                // Cleared so the same press never runs twice after a restart.
                LkAuth.putRow(CMD_KEY + mine, RemoteCommand(cmd.id, "", mine, cmd.at).toJson())
            }
            _state.value = RemoteView(enabled = true, peer = peer)
        } finally {
            ticking = false
        }
    }

    private fun apply(ctx: Context, action: String, index: Int = -1) {
        when (action) {
            "next" -> PlaybackManager.next()
            "previous" -> PlaybackManager.previous()
            "jump" -> if (index >= 0) PlaybackManager.seekTo(index)
            "play" -> {
                val c = PlaybackManager.controller()
                if (c != null) {
                    if (!c.isPlaying) c.play()
                } else {
                    PlaybackManager.playPause(ctx)
                }
            }
            "pause" -> PlaybackManager.controller()?.pause()
            "toggle" -> PlaybackManager.playPause(ctx)
        }
    }

    private fun deviceName(): String =
        runCatching { android.os.Build.MODEL }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Android"

    // ------------------------------------------------------------------
    // Pure helpers
    // ------------------------------------------------------------------

    /** The snapshot that is recent enough to be shown, newest first. */
    fun freshest(peers: List<RemoteNow>, now: Long, windowMs: Long = LIVE_WINDOW_MS): RemoteNow? =
        peers.filter { it.updatedAt > 0L && now - it.updatedAt <= windowMs }
            .maxByOrNull { it.updatedAt }

    /** The longest queue the account carries; long enough for a playlist, small enough to poll. */
    const val MAX_QUEUE_ROWS = 60

    /** A command is carried out once, by its addressee, inside its window. */
    fun shouldApply(
        cmd: RemoteCommand,
        myDeviceId: String,
        now: Long,
        windowMs: Long = COMMAND_WINDOW_MS
    ): Boolean {
        if (cmd.action.isBlank()) return false
        if (cmd.id.isBlank()) return false
        if (cmd.from == myDeviceId) return false
        if (cmd.at <= 0L) return false
        return now - cmd.at <= windowMs
    }

    private const val NOW_KEY = NOW_PREFIX
    private const val CMD_KEY = CMD_PREFIX
}
