package com.velomusic.app.data

import org.json.JSONObject
import java.net.URLDecoder

/**
 * Velo Connect TV (v2.15.36): the room code that pairs this phone with VeloMusic TV.
 *
 * The TV (`https://velomusic-tv.pages.dev`) runs a Supabase Realtime Broadcast channel named
 * `velo-tv:<ROOM>`, where the room is eight uppercase letters and digits. The listener meets
 * the code in one of three shapes - the plain eight characters, the hyphenated `XXXX-XXXX`
 * the TV shows, or the `remote.html?code=...` link the TV's QR carries - and all three mean
 * the same room. Everything here is pure so the parsing is unit tested without Android.
 */
object TvRoomCode {
    /** Number of characters in a room code. */
    const val LENGTH = 8

    /** Where the TV app lives; the link the TV's QR points at is [REMOTE_URL]. */
    const val HOST_URL = "https://velomusic-tv.pages.dev"
    const val REMOTE_URL = "https://velomusic-tv.pages.dev/remote.html"

    /**
     * Reads the room out of [input]: a raw code, a hyphenated or spaced code, or a pasted
     * `...remote.html?code=XXXXXXXX` link (a lowercase or hyphenated code inside the link is
     * fine too). Returns the normalized eight uppercase characters, or null when there is no
     * eight-character code in the text.
     */
    fun normalize(input: String?): String? {
        if (input == null) return null
        var s = input.trim()
        if (s.isEmpty()) return null
        if (s.contains("code=", ignoreCase = true)) {
            s = s.substringAfter("code=", "")
            s = s.substringBefore('&').substringBefore('#').substringBefore('?')
            s = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
        } else if (s.contains("://")) {
            // A link without a `code=` parameter cannot name a room.
            return null
        }
        val code = s.filter { it != '-' && it != '_' && !it.isWhitespace() }.uppercase()
        if (code.length != LENGTH) return null
        if (code.any { !(it in 'A'..'Z' || it in '0'..'9') }) return null
        return code
    }

    /** `ABCD2345` -> `ABCD-2345`, the way the TV prints it. Any other string is returned as is. */
    fun format(code: String): String =
        if (code.length == LENGTH) code.substring(0, 4) + "-" + code.substring(4) else code

    /** The Supabase Realtime channel name: `velo-tv:<ROOM>`. */
    fun channel(code: String): String = TvProtocol.CHANNEL_PREFIX + code

    /** The Phoenix topic a client joins: `realtime:velo-tv:<ROOM>`. */
    fun topic(code: String): String = TvProtocol.TOPIC_PREFIX + code

    /** The link a phone could open for this room (the TV's own QR target). */
    fun remoteLink(code: String): String = REMOTE_URL + "?code=" + code
}

/** The one song shape both ends speak: the phone sends it, the TV echoes it in `state`. */
data class TvTrack(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val cover: String? = null,
    val durationMs: Long = 0L,
    val videoId: String? = null
) {
    val hasTitle: Boolean get() = title.isNotBlank() || id.isNotBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        if (!cover.isNullOrBlank()) put("cover", cover)
        put("durationMs", durationMs.coerceAtLeast(0L))
        if (!videoId.isNullOrBlank()) put("videoId", videoId)
    }

    companion object {
        private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")

        /** Reads a track object; null when it is missing or names nothing. */
        fun fromJson(o: JSONObject?): TvTrack? {
            if (o == null) return null
            val t = TvTrack(
                id = o.optString("id"),
                title = o.optString("title"),
                artist = o.optString("artist"),
                cover = o.optString("cover").takeIf { it.isNotBlank() },
                durationMs = o.optLong("durationMs", 0L).coerceAtLeast(0L),
                videoId = o.optString("videoId").takeIf { it.isNotBlank() }
            )
            return t.takeIf { it.hasTitle }
        }

        /**
         * The song this phone is playing, in the shape the TV speaks.
         *
         * A YouTube row's id is already its video id; a catalogue row's id is only a video id
         * once it has been matched, so [videoId] is filled only when the id looks like one.
         * [durationMs] is the player's own duration when it knows it (more accurate than the
         * catalogue row's seconds).
         */
        fun fromTrack(track: Track, durationMs: Long = 0L): TvTrack {
            val ms = if (durationMs > 0L) durationMs else track.durationSec * 1000L
            return TvTrack(
                id = track.id,
                title = track.title,
                artist = track.artist,
                cover = track.thumbnail,
                durationMs = ms,
                videoId = track.id.takeIf { VIDEO_ID.matches(it) }
            )
        }
    }
}

/**
 * Phone -> TV command (`event: "cmd"`):
 * `{ "v": 1, "type": "...", "positionMs": ..., "volume": ..., "track": {...}, "ts": ... }`.
 *
 * Only the fields the type carries are written, so a `toggle` is two keys and a `ts`.
 */
data class TvCommand(
    val type: String,
    val positionMs: Long? = null,
    val volume: Float? = null,
    val track: TvTrack? = null,
    /** For `repeat`: the repeat mode the TV should be in (`off` / `all` / `one`). */
    val repeat: String? = null,
    val ts: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("v", TvProtocol.VERSION)
        put("type", type)
        positionMs?.let { put("positionMs", it.coerceAtLeast(0L)) }
        volume?.let { put("volume", it.coerceIn(0f, 1f).toDouble()) }
        track?.let { put("track", it.toJson()) }
        repeat?.takeIf { it == TvProtocol.REPEAT_OFF || it == TvProtocol.REPEAT_ALL || it == TvProtocol.REPEAT_ONE }
            ?.let { put("repeat", it) }
        put("ts", ts)
    }

    companion object {
        fun fromJson(o: JSONObject?): TvCommand? {
            if (o == null) return null
            val type = o.optString("type")
            if (type.isBlank()) return null
            return TvCommand(
                type = type,
                positionMs = if (o.has("positionMs") && !o.isNull("positionMs")) o.optLong("positionMs") else null,
                volume = if (o.has("volume") && !o.isNull("volume")) o.optDouble("volume").toFloat() else null,
                track = TvTrack.fromJson(o.optJSONObject("track")),
                repeat = o.optString("repeat").takeIf { it.isNotBlank() },
                ts = o.optLong("ts", 0L)
            )
        }
    }
}

/** The named keys of the phone -> TV protocol. */
object TvCommands {
    fun playback(type: String, now: Long = System.currentTimeMillis()): TvCommand = TvCommand(type, ts = now)
    fun toggle(now: Long = System.currentTimeMillis()) = playback(TvProtocol.TYPE_TOGGLE, now)
    fun play(now: Long = System.currentTimeMillis()) = playback(TvProtocol.TYPE_PLAY, now)
    fun pause(now: Long = System.currentTimeMillis()) = playback(TvProtocol.TYPE_PAUSE, now)
    fun next(now: Long = System.currentTimeMillis()) = playback(TvProtocol.TYPE_NEXT, now)
    fun prev(now: Long = System.currentTimeMillis()) = playback(TvProtocol.TYPE_PREV, now)
    fun shuffle(now: Long = System.currentTimeMillis()) = playback(TvProtocol.TYPE_SHUFFLE, now)

    /**
     * `repeat` names the mode to land on, not a blind toggle: the TV's handler only moves
     * when it is told `off` / `all` / `one` (the same payload its own `/remote.html` sends).
     */
    fun repeat(mode: String, now: Long = System.currentTimeMillis()) = TvCommand(
        type = TvProtocol.TYPE_REPEAT,
        repeat = mode.takeIf { it == TvProtocol.REPEAT_OFF || it == TvProtocol.REPEAT_ALL || it == TvProtocol.REPEAT_ONE }
            ?: TvProtocol.REPEAT_OFF,
        ts = now
    )
    fun lyricsToggle(now: Long = System.currentTimeMillis()) = playback(TvProtocol.TYPE_LYRICS_TOGGLE, now)
    fun ping(now: Long = System.currentTimeMillis()) = playback(TvProtocol.TYPE_PING, now)
    fun seek(positionMs: Long, now: Long = System.currentTimeMillis()) =
        TvCommand(TvProtocol.TYPE_SEEK, positionMs = positionMs.coerceAtLeast(0L), ts = now)
    fun volume(value: Float, now: Long = System.currentTimeMillis()) =
        TvCommand(TvProtocol.TYPE_VOLUME, volume = value.coerceIn(0f, 1f), ts = now)
    fun playTrack(track: TvTrack, now: Long = System.currentTimeMillis()) =
        TvCommand(TvProtocol.TYPE_PLAY_TRACK, track = track, ts = now)
    fun enqueue(track: TvTrack, now: Long = System.currentTimeMillis()) =
        TvCommand(TvProtocol.TYPE_ENQUEUE, track = track, ts = now)
}

/**
 * TV -> Phone state (`event: "state"`), broadcast on ping, on any change and every few
 * seconds while playing. Every field has a default: an older or partial TV is still usable.
 */
data class TvState(
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 0.8f,
    val shuffle: Boolean = false,
    val repeat: String = TvProtocol.REPEAT_OFF,
    val track: TvTrack? = null,
    val queueCount: Int = 0,
    val deviceName: String = "VeloMusic TV",
    val ts: Long = 0L
) {
    val hasTrack: Boolean get() = track?.hasTitle == true

    /** `꺼짐` / `전체 반복` / `한 곡 반복`, for the repeat key's caption. */
    val repeatLabel: String get() = when (repeat) {
        TvProtocol.REPEAT_ALL -> "전체 반복"
        TvProtocol.REPEAT_ONE -> "한 곡 반복"
        else -> "반복 꺼짐"
    }

    /** `state` as the TV's JSON - the reverse of [fromJson], used by the round-trip tests. */
    fun toJson(): JSONObject = JSONObject().apply {
        put("v", TvProtocol.VERSION)
        put("playing", playing)
        put("positionMs", positionMs)
        put("durationMs", durationMs)
        put("volume", volume.toDouble())
        put("shuffle", shuffle)
        put("repeat", repeat)
        track?.let { put("track", it.toJson()) }
        put("queueCount", queueCount)
        put("deviceName", deviceName)
        put("ts", ts)
    }

    companion object {
        fun fromJson(o: JSONObject?): TvState? {
            if (o == null) return null
            val rawVolume = o.optDouble("volume", 0.8)
            val volume = (if (rawVolume.isNaN()) 0.8 else rawVolume).toFloat().coerceIn(0f, 1f)
            val repeat = o.optString("repeat", TvProtocol.REPEAT_OFF)
                .takeIf { it == TvProtocol.REPEAT_ALL || it == TvProtocol.REPEAT_ONE || it == TvProtocol.REPEAT_OFF }
                ?: TvProtocol.REPEAT_OFF
            return TvState(
                playing = o.optBoolean("playing", false),
                positionMs = o.optLong("positionMs", 0L).coerceAtLeast(0L),
                durationMs = o.optLong("durationMs", 0L).coerceAtLeast(0L),
                volume = volume,
                shuffle = o.optBoolean("shuffle", false),
                repeat = repeat,
                track = TvTrack.fromJson(o.optJSONObject("track")),
                queueCount = o.optInt("queueCount", 0).coerceAtLeast(0),
                deviceName = o.optString("deviceName").ifBlank { "VeloMusic TV" },
                ts = o.optLong("ts", 0L)
            )
        }
    }
}

/**
 * Everything the two ends share: the Supabase Realtime endpoint, the Phoenix envelope and
 * the names of the events. Must match the `VeloMusic TV` web app byte for byte.
 */
object TvProtocol {
    const val VERSION = 1

    const val CHANNEL_PREFIX = "velo-tv:"
    const val TOPIC_PREFIX = "realtime:velo-tv:"

    const val EVENT_CMD = "cmd"
    const val EVENT_STATE = "state"

    const val TYPE_PLAY = "play"
    const val TYPE_PAUSE = "pause"
    const val TYPE_TOGGLE = "toggle"
    const val TYPE_NEXT = "next"
    const val TYPE_PREV = "prev"
    const val TYPE_SEEK = "seek"
    const val TYPE_VOLUME = "volume"
    const val TYPE_PLAY_TRACK = "play_track"
    const val TYPE_ENQUEUE = "enqueue"
    const val TYPE_SHUFFLE = "shuffle"
    const val TYPE_REPEAT = "repeat"
    const val TYPE_LYRICS_TOGGLE = "lyrics_toggle"
    const val TYPE_PING = "ping"

    const val REPEAT_OFF = "off"
    const val REPEAT_ALL = "all"
    const val REPEAT_ONE = "one"

    /** The fields `state` carries `repeat` in, for the UI's cycle preview. */
    fun nextRepeat(current: String): String = when (current) {
        REPEAT_OFF -> REPEAT_ALL
        REPEAT_ALL -> REPEAT_ONE
        else -> REPEAT_OFF
    }

    /**
     * `wss://dgqagaiaykmrmmyxqtol.supabase.co/realtime/v1/websocket?apikey=<ANON_KEY>&vsn=1.0.0`
     * - the same `soft-hub` project and publishable key the LK account sync already uses.
     */
    fun websocketUrl(
        projectUrl: String = LkAuth.PROJECT_URL,
        anonKey: String = LkAuth.ANON_KEY
    ): String {
        val ws = projectUrl.trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        return "$ws/realtime/v1/websocket?apikey=$anonKey&vsn=1.0.0"
    }

    /** The `phx_join` frame. `self: false` so our own `cmd` is never echoed back to us. */
    fun joinMessage(room: String, ref: String): String = JSONObject().apply {
        put("topic", TvRoomCode.topic(room))
        put("event", "phx_join")
        // Phoenix V2 routes the channel by join_ref; the TV's own client sends the same.
        put("join_ref", ref)
        put("payload", JSONObject().apply {
            put("config", JSONObject().apply {
                put("broadcast", JSONObject().apply { put("self", false) })
                put("presence", JSONObject().apply { put("key", "") })
            })
        })
        put("ref", ref)
    }.toString()

    /** The 25-second Phoenix heartbeat. */
    fun heartbeatMessage(ref: String): String = JSONObject().apply {
        put("topic", "phoenix")
        put("event", "heartbeat")
        put("payload", JSONObject())
        put("ref", ref)
    }.toString()

    /** One key for the TV, wrapped in the channel's broadcast envelope. */
    fun commandEnvelope(room: String, command: TvCommand, ref: String, joinRef: String = ""): String = JSONObject().apply {
        put("topic", TvRoomCode.topic(room))
        put("event", "broadcast")
        if (joinRef.isNotEmpty()) put("join_ref", joinRef)
        put("payload", JSONObject().apply {
            put("type", "broadcast")
            put("event", EVENT_CMD)
            put("payload", command.toJson())
        })
        put("ref", ref)
    }.toString()

    /** The channel's own `state` broadcast envelope, as the TV sends it (used by tests). */
    fun stateEnvelope(room: String, state: TvState): String = JSONObject().apply {
        put("topic", TvRoomCode.topic(room))
        put("event", "broadcast")
        put("payload", JSONObject().apply {
            put("type", "broadcast")
            put("event", EVENT_STATE)
            put("payload", state.toJson())
        })
    }.toString()
}

/** What an inbound WebSocket text frame turned out to be. */
sealed class TvInbound {
    /** The reply to our `phx_join`. [ok] false means the channel refused the room. */
    data class Joined(val ok: Boolean, val error: String? = null) : TvInbound()

    /** A `state` broadcast from the TV. */
    data class State(val state: TvState) : TvInbound()

    /** The server closed the channel (`phx_close` / `phx_error` / a system error). */
    data class ChannelLost(val reason: String) : TvInbound()

    /** Anything we do not act on: heartbeat replies, acks, the TV's own commands. */
    data class Other(val event: String) : TvInbound()

    /** Not JSON, or a `state` broadcast that carried nothing readable. */
    object Malformed : TvInbound()

    companion object {
        fun parse(raw: String, joinRef: String = ""): TvInbound {
            val o = runCatching { JSONObject(raw) }.getOrNull() ?: return Malformed
            val event = o.optString("event")
            val topic = o.optString("topic")
            return when (event) {
                "phx_reply" -> {
                    if (topic == "phoenix") return Other("heartbeat")
                    val payload = o.optJSONObject("payload")
                    val status = payload?.optString("status").orEmpty()
                    val ref = o.optString("ref")
                    if (joinRef.isNotEmpty() && ref == joinRef) {
                        if (status == "ok") Joined(true)
                        else Joined(false, replyError(payload) ?: "TV 채널에 들어가지 못했습니다")
                    } else {
                        Other("phx_reply")
                    }
                }
                "broadcast" -> {
                    val outer = o.optJSONObject("payload") ?: return Malformed
                    val innerEvent = outer.optString("event")
                    if (innerEvent == TvProtocol.EVENT_STATE) {
                        val state = TvState.fromJson(outer.optJSONObject("payload"))
                        if (state != null) State(state) else Malformed
                    } else {
                        Other(innerEvent.ifEmpty { "broadcast" })
                    }
                }
                "phx_close" -> ChannelLost("TV와의 연결이 끊어졌습니다")
                "phx_error" -> ChannelLost("TV와의 연결에 문제가 생겼습니다")
                "system" -> {
                    val p = o.optJSONObject("payload")
                    if (p?.optString("status") == "error") ChannelLost("TV와의 연결에 문제가 생겼습니다")
                    else Other("system")
                }
                else -> Other(event.ifEmpty { "unknown" })
            }
        }

        private fun replyError(payload: JSONObject?): String? {
            if (payload == null) return null
            val response = payload.optJSONObject("response")
            val reason = response?.optString("reason")?.takeIf { it.isNotBlank() }
                ?: payload.optString("reason").takeIf { it.isNotBlank() }
            return reason
        }
    }
}

/**
 * v2.15.37 Spotify Connect: while the TV link is alive the listener picks one output -
 * the TV (`TV`, the default the moment the link comes up) or this phone (`LOCAL`).
 *
 * Switching to `LOCAL` keeps the Realtime socket open, so the TV can still be controlled
 * from the sheet and `TV로 다시 출력` comes back without pairing again. Only
 * `연결 끊기` closes the link.
 */
enum class TvOutputMode { TV, LOCAL }

/** Where the TV link stands, for the badge and the panel. */
enum class TvStatus(val label: String, val badge: String) {
    DISCONNECTED("연결 안 됨", "연결 안 됨"),
    CONNECTING("연결 중...", "연결 중..."),
    CONNECTED("연결됨", "연결됨")
}

/**
 * The TV link's state: the room, the socket's place in the join handshake, and the last
 * `state` the TV sent (and when it arrived, so the playhead can move between broadcasts).
 */
data class TvLinkState(
    val status: TvStatus = TvStatus.DISCONNECTED,
    val room: String = "",
    val state: TvState? = null,
    val lastStateAt: Long = 0L,
    val connectedAt: Long = 0L,
    val retrying: Boolean = false,
    val error: String? = null,
    /** v2.15.37: TV output (Spotify Connect default) or this phone while the link stays alive. */
    val output: TvOutputMode = TvOutputMode.TV
) {
    val connected: Boolean get() = status == TvStatus.CONNECTED
    val displayRoom: String get() = TvRoomCode.format(room)

    /** Connected with the TV as the one output: taps play on the TV and the bars mirror it. */
    val tvOutput: Boolean get() = connected && output == TvOutputMode.TV

    /** Connected while this phone is the output: the link stays up so the TV is still remote. */
    val phoneOutput: Boolean get() = connected && output == TvOutputMode.LOCAL

    /** `연결됨 · VeloMusic TV (LG webOS)` / `연결 중...` / `연결 안 됨`. */
    val badge: String
        get() = when (status) {
            TvStatus.CONNECTED -> "연결됨 · " + (state?.deviceName?.takeIf { it.isNotBlank() } ?: "VeloMusic TV")
            TvStatus.CONNECTING -> "연결 중..."
            TvStatus.DISCONNECTED -> "연결 안 됨"
        }
}

/**
 * The link's transitions, pure so reconnect and disconnect can be tested without a socket.
 *
 *  - connect(room)      DISCONNECTED/CONNECTED -> CONNECTING (new session)
 *  - joined             CONNECTING -> CONNECTED
 *  - stateArrived       only while CONNECTED (a stray state is not a connection)
 *  - connectionLost     CONNECTED -> CONNECTING(retrying) - the runtime decides on a retry
 *  - gaveUp             -> DISCONNECTED, the room kept for one-tap 다시 연결
 *  - disconnect         -> DISCONNECTED, state cleared, room kept for the field
 */
object TvLinkMachine {

    fun connect(current: TvLinkState, room: String, now: Long = 0L): TvLinkState {
        val code = TvRoomCode.normalize(room) ?: room
        if (current.status == TvStatus.CONNECTED && current.room == code) return current
        return TvLinkState(status = TvStatus.CONNECTING, room = code, output = TvOutputMode.TV)
    }

    fun joined(current: TvLinkState, now: Long = 0L): TvLinkState =
        if (current.status != TvStatus.CONNECTING) current
        else current.copy(status = TvStatus.CONNECTED, connectedAt = now, retrying = false, error = null)

    /** v2.15.37: `이 폰에서 듣기` - the link stays connected, the phone becomes the output. */
    fun outputLocal(current: TvLinkState): TvLinkState =
        if (current.status != TvStatus.CONNECTED) current
        else current.copy(output = TvOutputMode.LOCAL)

    /** v2.15.37: `TV로 다시 출력` - Spotify Connect TV output again on the same link. */
    fun outputTv(current: TvLinkState): TvLinkState =
        if (current.status != TvStatus.CONNECTED) current
        else current.copy(output = TvOutputMode.TV)

    fun stateArrived(current: TvLinkState, state: TvState, now: Long = 0L): TvLinkState =
        if (current.status != TvStatus.CONNECTED) current
        else current.copy(state = state, lastStateAt = now, error = null)

    fun connectionLost(current: TvLinkState, reason: String? = null, now: Long = 0L): TvLinkState =
        when (current.status) {
            TvStatus.CONNECTED -> current.copy(status = TvStatus.CONNECTING, retrying = true, error = reason)
            TvStatus.CONNECTING -> current.copy(retrying = true, error = reason)
            TvStatus.DISCONNECTED -> current
        }

    fun gaveUp(current: TvLinkState, message: String): TvLinkState =
        if (current.status == TvStatus.DISCONNECTED) current
        else TvLinkState(status = TvStatus.DISCONNECTED, room = current.room, error = message)

    /** `연결 끊기`: the socket closes and the output choice goes back to the standalone phone. */
    fun disconnect(current: TvLinkState): TvLinkState =
        TvLinkState(status = TvStatus.DISCONNECTED, room = current.room, output = TvOutputMode.TV)
}

/**
 * v2.15.37 Spotify Connect: the one rule that decides where a tap plays.
 *
 *  - connected + TV output  -> a tapped song goes to the TV (`play_track`), the phone's own
 *    audio is paused, and the mini bar and the expanded player mirror the TV's live state;
 *  - connected + phone output -> the phone plays locally while the link stays up, so the TV
 *    can still be controlled from the sheet;
 *  - disconnected -> the ordinary local player, exactly as before.
 */
object TvRoute {
    const val HEADER_TV = "TV와 연결됨"
    const val HEADER_LOCAL = "VeloMusic"
    const val TOAST_TV_PLAY = "TV에서 재생합니다"
    const val TAG_PHONE_PLAYING = "이 폰 재생 중"

    /** Connected at all (either output): the header says `TV와 연결됨`. */
    fun headerLabel(link: TvLinkState): String = headerLabel(link.connected)

    fun headerLabel(connected: Boolean): String = if (connected) HEADER_TV else HEADER_LOCAL

    /** True while a song tap must be routed to the TV instead of the local player. */
    fun routesToTv(link: TvLinkState): Boolean = link.connected && link.output == TvOutputMode.TV

    /** True while a song tap plays on this phone (standalone, or `이 폰에서 듣기`). */
    fun playsLocally(link: TvLinkState): Boolean = !routesToTv(link)

    /** On connect (TV output) the phone's own audio must stop so both never play at once. */
    fun pausePhoneOnConnect(link: TvLinkState, phonePlaying: Boolean): Boolean =
        routesToTv(link) && phonePlaying

    /** The sheet's own tag: what the phone is doing right now. */
    fun outputTag(link: TvLinkState): String =
        if (link.phoneOutput) TAG_PHONE_PLAYING else "TV에서 재생 중"
}
