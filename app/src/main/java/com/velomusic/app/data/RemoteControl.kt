package com.velomusic.app.data

import android.content.Context
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.util.PowerPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
    /** For "jump": the row of the sender's published queue that was tapped; -1 otherwise. */
    val index: Int = -1,
    /**
     * For "jump": the song itself, not only its row number.
     *
     * A row number is only true for the queue the sender happened to see. The web publishes
     * its queue starting at the song it is playing, the phone publishes the whole list, and
     * the queue moves on between two polls - so a bare index lands on the wrong song exactly
     * when the listener is using the card. The id is what both sides agree on, and the device
     * that owns the sound looks the row up in its own queue.
     */
    val trackId: String = "",
    /** For "transfer": the song itself, so the other device can play it off this queue. */
    val title: String = "",
    val artist: String = "",
    val thumbnail: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("action", action)
        put("from", from)
        put("at", at)
        if (index >= 0) put("index", index)
        if (trackId.isNotBlank()) put("track", trackId)
        if (title.isNotBlank()) put("title", title)
        if (artist.isNotBlank()) put("artist", artist)
        if (thumbnail != null) put("thumbnail", thumbnail)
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
                o.optInt("index", -1),
                o.optString("track"),
                o.optString("title"),
                o.optString("artist"),
                o.optString("thumbnail").takeIf { it.isNotBlank() }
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

    /**
     * How often the other devices are read. On screen a key has to land while the finger is
     * still near the card, so the pass is quick; in the background the account is left alone.
     * The old fixed nine seconds is what made a press on the web feel like it needed a second
     * tap, and a press here take longer than the song stayed interesting.
     */
    private const val POLL_FOREGROUND_MS = 3_500L
    private const val POLL_BACKGROUND_MS = 20_000L
    private const val PUBLISH_EVERY_MS = 12_000L

    /** Quick passes after a key was sent, so the card shows the result without waiting a full poll. */
    private const val AFTER_SEND_PASSES = 4
    private const val AFTER_SEND_MS = 1_400L

    private val _state = MutableStateFlow(RemoteView())
    val state: StateFlow<RemoteView> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var loop: Job? = null
    private var generation: Int = 0
    private var context: Context? = null
    private var lastPublish = 0L
    private var lastCommandId: String? = null
    private var lastPublished: RemoteNow? = null
    private var ticking = false
    @Volatile private var foreground = true
    private var quickJob: Job? = null
    @Volatile private var lastQuickAt = 0L

    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences("velo_device", Context.MODE_PRIVATE)
        val known = prefs.getString("id", null)
        if (!known.isNullOrBlank()) return known
        val fresh = UUID.randomUUID().toString().take(8)
        prefs.edit().putString("id", fresh).apply()
        return fresh
    }

    /**
     * v2.15.8: starts the poller only when there is something to poll for.
     *
     * Until now this launched an endless loop for the whole life of the process even
     * with Velo Connect switched off, waking every 3.5 seconds on screen and every 20
     * seconds in the background for ever. The loop is now reconciled with
     * [PowerPolicy.remotePollNeeded]: switch on, account signed in, and either a screen in
     * front or a song actually playing in the background.
     */
    fun start(context: Context) {
        this.context = context.applicationContext
        _state.value = _state.value.copy(
            enabled = runCatching { SettingsStore.get(context).remoteControlEnabled }.getOrDefault(false)
        )
        reconcile()
    }

    private fun pollingNeeded(): Boolean {
        val ctx = context ?: return false
        val enabled = runCatching { SettingsStore.get(ctx).remoteControlEnabled }.getOrDefault(false)
        val signedIn = runCatching { LkAuth.isSignedIn }.getOrDefault(false)
        val playing = runCatching { PlaybackManager.state.value.playing }.getOrDefault(false)
        return PowerPolicy.remotePollNeeded(enabled, signedIn, foreground, playing)
    }

    /** Starts, keeps or cancels the poll loop so it matches the current state. */
    fun reconcile() {
        synchronized(lock) {
            if (!pollingNeeded()) {
                generation++
                loop?.cancel()
                loop = null
                quickJob?.cancel()
                quickJob = null
                return
            }
            if (loop?.isActive == true) return
            val gen = ++generation
            loop = scope.launch {
                try {
                    while (isActive) {
                        runCatching { tick() }
                        if (!pollingNeeded()) break
                        delay(if (foreground) POLL_FOREGROUND_MS else POLL_BACKGROUND_MS)
                    }
                } finally {
                    synchronized(lock) {
                        if (generation == gen) loop = null
                    }
                }
            }
        }
    }

    /**
     * The app went to the background or came back: the poll follows, so the other device's
     * card is current while it is on screen and the account is left quiet while it is not.
     */
    fun setForeground(on: Boolean) {
        foreground = on
        reconcile()
        if (on) quickPass()
    }

    /**
     * A few fast passes now that something was pressed: the other device answers within a
     * heartbeat, so the card's own state catches up before the listener looks away.
     */
    fun quickPass() {
        if (!foreground || !pollingNeeded()) return
        // A press is followed by four quick looks at the other device, but two presses in a
        // row must not multiply them: one burst every few seconds is enough.
        val now = System.currentTimeMillis()
        if (now - lastQuickAt < 4_000L) return
        lastQuickAt = now
        quickJob?.cancel()
        quickJob = scope.launch {
            repeat(AFTER_SEND_PASSES) {
                delay(AFTER_SEND_MS)
                runCatching { tick() }
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            generation++
            loop?.cancel()
            loop = null
            quickJob?.cancel()
            quickJob = null
        }
    }

    fun setEnabled(context: Context, on: Boolean) {
        SettingsStore.get(context).remoteControlEnabled = on
        _state.value = _state.value.copy(enabled = on, peer = if (on) _state.value.peer else null)
        reconcile()
        if (on) quickPass()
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
        // The next poll writes this device's row. No extra pass here: the player reports its
        // state many times a second, and one request per report would be a request storm on
        // the account for a change the other device reads within one pass anyway.
        lastPublish = 0L
        // v2.15.8: a play starts the background poll (so the other device can reach the
        // song) and a pause in the background stops it again - without waiting for a timer.
        onPlaybackChanged()
    }

    /** Re-checks whether the poll loop should be running, without forcing a publish. */
    fun onPlaybackChanged() {
        val needed = pollingNeeded()
        if (needed && loop?.isActive == true) return
        if (!needed && loop == null) return
        reconcile()
    }

    /** One key for the other device: toggle, play, pause, next, previous. */
    fun send(action: String) {
        val ctx = context ?: return
        val target = _state.value.peer ?: return
        _state.value = _state.value.copy(sending = action)
        // A toggle is the one key whose result is known before the other device reports:
        // the card flips now and the next pass corrects it if the device refused.
        if (action == "toggle" && target.hasTrack) {
            val flipped = target.copy(playing = !target.playing, updatedAt = target.updatedAt)
            _state.value = _state.value.copy(peer = flipped)
        }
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
            quickPass()
        }
    }

    /**
     * A tap on a row of the other device's queue: that device moves there and plays.
     *
     * [index] is the row in the list the card is showing, which is the list the other device
     * published; [trackId] is that row's song. The song travels with the key, because the
     * other device's queue may have moved on since it published (a song of its own ended, a
     * recommendation arrived), and then the row number no longer means the same song. The
     * receiving device looks the id up in its own queue and only falls back to the index.
     */
    fun jump(index: Int, trackId: String = "") {
        if (index < 0 && trackId.isBlank()) return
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
                    index = index,
                    trackId = trackId
                )
                LkAuth.putRow(CMD_KEY + target.deviceId, cmd.toJson())
            }
            _state.value = _state.value.copy(sending = null)
            quickPass()
        }
    }

    /**
     * Sends the song that is playing to the other device (v2.7.0).
     *
     * The listener presses `다른 기기로 전송` on a song's menu: the account's other device
     * starts that song, with its own queue behind it. The song travels with the key - id,
     * title, artist and cover - because the other device may never have held it. Returns
     * false when no other device is live, so the menu can say so instead of sending a key
     * nobody will read.
     */
    fun transfer(track: Track): Boolean {
        val ctx = context ?: return false
        val target = _state.value.peer ?: return false
        if (!target.hasTrack && target.deviceId.isBlank()) return false
        _state.value = _state.value.copy(sending = "transfer")
        scope.launch {
            runCatching {
                val cmd = RemoteCommand(
                    id = UUID.randomUUID().toString().take(10),
                    action = "transfer",
                    from = deviceId(ctx),
                    at = System.currentTimeMillis(),
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    thumbnail = track.thumbnail
                )
                LkAuth.putRow(CMD_KEY + target.deviceId, cmd.toJson())
            }
            _state.value = _state.value.copy(sending = null)
            quickPass()
        }
        return true
    }

    /** The device the sound would be sent to, for the menu's own label. */
    fun peerName(): String? = _state.value.peer?.deviceName?.takeIf { it.isNotBlank() }

    fun refresh(context: Context) {
        this.context = context.applicationContext
        reconcile()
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
                    // The device's own queue, in its own order, so a row tapped on the other
                    // phone is the row that device would play (jump carries the index).
                    queueTracks = st.queue.take(MAX_QUEUE_ROWS).map {
                        RemoteQueueEntry(
                            id = it.id,
                            title = it.title,
                            artist = it.artist,
                            thumbnail = it.thumbnail,
                            durationSec = it.durationSec
                        )
                    },
                    queueIndex = st.index,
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
                apply(ctx, cmd.action, cmd.index, cmd.trackId, cmd.title, cmd.artist, cmd.thumbnail)
                // Cleared so the same press never runs twice after a restart.
                LkAuth.putRow(CMD_KEY + mine, RemoteCommand(cmd.id, "", mine, cmd.at).toJson())
                // The other device is looking at this card: publish at once instead of on the
                // next twelve-second pass, so its row shows the move that just happened.
                lastPublish = 0L
            }
            _state.value = RemoteView(enabled = true, peer = peer)
        } finally {
            ticking = false
        }
    }

    private fun apply(
        ctx: Context,
        action: String,
        index: Int = -1,
        trackId: String = "",
        title: String = "",
        artist: String = "",
        thumbnail: String? = null
    ) {
        when (action) {
            "next" -> PlaybackManager.next()
            "previous" -> PlaybackManager.previous()
            "jump" -> {
                // The song first, the row only as a fallback: a row number belongs to the
                // queue the sender saw, and that queue may have moved on. What the sender
                // published as that row is the next best answer, and the raw index last.
                val published = lastPublished?.queueTracks.orEmpty()
                val target = jumpTarget(trackId, index, published)
                val local = PlaybackManager.state.value.queue
                val known = local.any { it.id == target }
                val row = published.indexOfFirst { it.id == target }
                    .takeIf { it >= 0 } ?: index
                if (!known && published.isNotEmpty() && row in published.indices) {
                    // The song is not in this device's own queue at all (it was sent from
                    // the other phone's playlist): the published rows are played as a queue,
                    // so a remote tap on a queue row is never a dead key (v2.7.0).
                    PlaybackManager.play(
                        ctx,
                        published.map { it.asTrack() },
                        row,
                        "다른 기기에서",
                        source = ListenSource.Queue
                    )
                } else {
                    PlaybackManager.jumpTo(target, index)
                }
            }
            "transfer" -> {
                // The song itself, sent from the other device's menu.
                if (title.isNotBlank() || trackId.isNotBlank()) {
                    val song = Track(
                        id = trackId.ifBlank { title },
                        title = title.ifBlank { trackId },
                        artist = artist,
                        thumbnail = thumbnail,
                        kind = TrackKind.MUSIC
                    )
                    PlaybackManager.playSingle(ctx, song, source = ListenSource.Other)
                }
            }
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

    /**
     * The snapshot that is recent enough to be shown.
     *
     * The newest live row wins, except that a device that is actually playing is preferred
     * over one that is paused: the card says "지금 재생 중", and a tablet left paused should
     * not hide the web that is playing right now. Within each group the newest is taken.
     */
    fun freshest(peers: List<RemoteNow>, now: Long, windowMs: Long = LIVE_WINDOW_MS): RemoteNow? {
        val live = peers.filter { it.updatedAt > 0L && now - it.updatedAt <= windowMs }
        return live.filter { it.playing && it.hasTrack }.maxByOrNull { it.updatedAt }
            ?: live.maxByOrNull { it.updatedAt }
    }

    /** The longest queue the account carries; long enough for a playlist, small enough to poll. */
    const val MAX_QUEUE_ROWS = 60

    /**
     * The song a `jump` key means.
     *
     * The key carries the row's id when this build sent it. An older build (and the web
     * until it is updated) sends only a row number, so the sender's own last published queue
     * turns that number back into a song. Pure, so the mapping can be tested.
     */
    fun jumpTarget(trackId: String, index: Int, published: List<RemoteQueueEntry>): String =
        trackId.ifBlank { published.getOrNull(index)?.id.orEmpty() }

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
