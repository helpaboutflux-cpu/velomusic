package com.velomusic.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Velo Connect TV (v2.15.36): this phone as the remote of VeloMusic TV.
 *
 * One Supabase Realtime Broadcast channel carries both directions - `cmd` from this phone,
 * `state` back from the TV - over the `soft-hub` project's own WebSocket, with the same
 * publishable key the LK account uses. Nothing is written to a table: a channel message
 * only reaches the clients in the same room, so pairing is the shared eight-character code
 * and nothing else.
 *
 * The Phoenix socket is an OkHttp [WebSocket]: join the room topic, answer the join reply
 * with a `ping` so the TV sends its state at once, send a heartbeat every 25 seconds, and
 * reconnect briefly on a dropped socket before giving up with a message. All the pure
 * pieces (codes, JSON, state transitions) live in [TvProtocol] and are unit tested; this
 * object owns the socket and the Android preferences only.
 */
object TvConnect {
    private const val PREFS = "velo_tv"
    private const val KEY_LAST_ROOM = "last_room"

    /** Phoenix heartbeat period, in milliseconds. */
    const val HEARTBEAT_MS = 25_000L

    /** How long the join reply may take before the attempt is abandoned. */
    const val JOIN_TIMEOUT_MS = 12_000L

    /** Reconnects tried after a drop before the panel says the link is down. */
    const val MAX_RETRIES = 2
    const val RETRY_DELAY_MS = 1_800L

    /** The volume slider's settle time before a `volume` key is sent. */
    const val VOLUME_DEBOUNCE_MS = 160L

    private const val MSG_NO_ANSWER = "TV가 응답하지 않습니다"
    private const val MSG_LOST = "TV와의 연결이 끊어졌습니다"
    private const val MSG_FAILED = "TV에 연결하지 못했습니다"

    private val _state = MutableStateFlow(TvLinkState())
    val state: StateFlow<TvLinkState> = _state.asStateFlow()

    /** v2.15.37: a small line the app shows for a moment (e.g. `TV에서 재생합니다`). */
    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    fun toast(message: String) {
        _toast.value = message
        scope.launch {
            delay(2_400)
            if (_toast.value == message) _toast.value = null
        }
    }

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nextRef = AtomicLong(0)

    @Volatile private var socket: WebSocket? = null
    @Volatile private var sessionToken: Int = 0
    @Volatile private var joinRef: String = ""
    @Volatile private var attempts: Int = 0
    private var heartbeatJob: Job? = null
    private var timeoutJob: Job? = null
    private var volumeJob: Job? = null

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    // ---- remembered room -------------------------------------------------------------

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The last room this phone connected to; one tap reconnects without typing it again. */
    fun rememberedRoom(context: Context): String? =
        runCatching { TvRoomCode.normalize(prefs(context).getString(KEY_LAST_ROOM, null)) }.getOrNull()

    /** Forgets the remembered room (the `코드 지우기` key of the connect screen). */
    fun forgetRoom(context: Context) {
        runCatching { prefs(context).edit().remove(KEY_LAST_ROOM).apply() }
    }

    // ---- connect / disconnect --------------------------------------------------------

    /**
     * Connects to the TV named by [input] - a raw code, `XXXX-XXXX`, or the remote link the
     * TV's QR carries. Returns false when no eight-character code can be read from it.
     */
    fun connect(context: Context, input: String?): Boolean {
        val room = TvRoomCode.normalize(input) ?: return false
        runCatching { prefs(context).edit().putString(KEY_LAST_ROOM, room).apply() }
        val cur = _state.value
        if (cur.status == TvStatus.CONNECTED && cur.room == room) return true
        attempts = 0
        synchronized(lock) { _state.value = TvLinkMachine.connect(cur, room, System.currentTimeMillis()) }
        openSocket(room)
        return true
    }

    /** The listener pressed 연결 끊기: closes the socket and clears the last state. */
    fun disconnect() {
        sessionToken++
        heartbeatJob?.cancel(); heartbeatJob = null
        timeoutJob?.cancel(); timeoutJob = null
        volumeJob?.cancel(); volumeJob = null
        socket?.close(1000, "disconnected")
        socket = null
        attempts = 0
        synchronized(lock) { _state.value = TvLinkMachine.disconnect(_state.value) }
    }

    // ---- keys ------------------------------------------------------------------------

    /** v2.15.37: the collapsed bar's and the player's transport keys while the TV is the output. */
    fun toggle(): Boolean = send(TvCommands.toggle())
    fun next(): Boolean = send(TvCommands.next())
    fun prev(): Boolean = send(TvCommands.prev())
    fun shuffle(): Boolean = send(TvCommands.shuffle())
    fun seek(positionMs: Long): Boolean = send(TvCommands.seek(positionMs))

    /** `repeat` names the mode; the TV only moves when it is told off / all / one. */
    fun cycleRepeat(): Boolean {
        val current = _state.value.state?.repeat ?: TvProtocol.REPEAT_OFF
        return send(TvCommands.repeat(TvProtocol.nextRepeat(current)))
    }

    /** Spotify Connect: a song tapped on the phone while the TV is the output. */
    fun playTrack(track: Track, durationMs: Long = 0L): Boolean =
        send(TvCommands.playTrack(TvTrack.fromTrack(track, durationMs)))

    fun enqueueTrack(track: Track, durationMs: Long = 0L): Boolean =
        send(TvCommands.enqueue(TvTrack.fromTrack(track, durationMs)))

    /** v2.15.37: `이 폰에서 듣기` - the link stays up, the phone becomes the output. */
    fun useLocalOutput() {
        synchronized(lock) { _state.value = TvLinkMachine.outputLocal(_state.value) }
    }

    /** v2.15.37: `TV로 다시 출력` - Spotify Connect TV output again, with a fresh state. */
    fun useTvOutput() {
        synchronized(lock) { _state.value = TvLinkMachine.outputTv(_state.value) }
        sendNow(TvCommands.ping(System.currentTimeMillis()))
    }

    /** Sends one command; a key that changes a local control is reflected before the TV's reply. */
    fun send(command: TvCommand): Boolean {
        val stamped = command.copy(ts = System.currentTimeMillis())
        val sent = sendNow(stamped)
        if (sent) {
            synchronized(lock) { optimistic(stamped)?.let { _state.value = it } }
        }
        return sent
    }

    /** The volume slider: the TV hears one `volume` after the finger settles, not every frame. */
    fun sendVolume(value: Float) {
        val v = value.coerceIn(0f, 1f)
        synchronized(lock) {
            val cur = _state.value
            val st = cur.state
            if (cur.status == TvStatus.CONNECTED && st != null) {
                _state.value = cur.copy(state = st.copy(volume = v))
            }
        }
        volumeJob?.cancel()
        volumeJob = scope.launch {
            delay(VOLUME_DEBOUNCE_MS)
            send(TvCommands.volume(v))
        }
    }

    /** Asks the TV for its current `state` right away. */
    fun ping(): Boolean = sendNow(TvCommands.ping(System.currentTimeMillis()))

    private fun sendNow(command: TvCommand): Boolean {
        val cur = _state.value
        val ws = socket ?: return false
        if (cur.status != TvStatus.CONNECTED || cur.room.isEmpty()) return false
        if (ws !== socket) return false
        return runCatching {
            ws.send(TvProtocol.commandEnvelope(cur.room, command, ref(), joinRef))
        }.getOrDefault(false)
    }

    // ---- socket ----------------------------------------------------------------------

    private fun openSocket(room: String) {
        val token = ++sessionToken
        joinRef = ""
        heartbeatJob?.cancel(); heartbeatJob = null
        timeoutJob?.cancel(); timeoutJob = null
        socket?.close(1000, "reconnect")
        socket = null

        val request = Request.Builder().url(TvProtocol.websocketUrl()).build()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (token != sessionToken) return
                val ref = ref()
                joinRef = ref
                runCatching { webSocket.send(TvProtocol.joinMessage(room, ref)) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (token != sessionToken) return
                onInbound(room, token, text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (token != sessionToken) return
                runCatching { webSocket.close(1000, null) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (token != sessionToken) return
                connectionLost(token, room, MSG_LOST)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (token != sessionToken) return
                connectionLost(token, room, MSG_FAILED)
            }
        }
        socket = client.newWebSocket(request, listener)
        timeoutJob = scope.launch {
            delay(JOIN_TIMEOUT_MS)
            if (token == sessionToken && _state.value.status == TvStatus.CONNECTING) {
                connectionLost(token, room, MSG_NO_ANSWER)
            }
        }
    }

    private fun onInbound(room: String, token: Int, text: String) {
        when (val msg = TvInbound.parse(text, joinRef)) {
            is TvInbound.Joined -> {
                if (msg.ok) {
                    timeoutJob?.cancel(); timeoutJob = null
                    attempts = 0
                    synchronized(lock) {
                        _state.value = TvLinkMachine.joined(_state.value, System.currentTimeMillis())
                    }
                    heartbeatJob?.cancel()
                    heartbeatJob = scope.launch {
                        while (isActive && token == sessionToken) {
                            delay(HEARTBEAT_MS)
                            if (token != sessionToken) break
                            socket?.send(TvProtocol.heartbeatMessage(ref()))
                        }
                    }
                    // The TV answers a ping with its whole state, so the panel fills at once.
                    sendNow(TvCommands.ping(System.currentTimeMillis()))
                } else {
                    connectionLost(token, room, msg.error ?: "TV 채널에 들어가지 못했습니다")
                }
            }
            is TvInbound.State -> {
                if (token != sessionToken) return
                attempts = 0
                synchronized(lock) {
                    _state.value = TvLinkMachine.stateArrived(_state.value, msg.state, System.currentTimeMillis())
                }
            }
            is TvInbound.ChannelLost -> connectionLost(token, room, msg.reason)
            else -> Unit
        }
    }

    /**
     * The socket or channel died: retry a couple of times with a short pause, then give up
     * with a message. The room stays in the state so `다시 연결` is one tap.
     */
    private fun connectionLost(token: Int, room: String, reason: String) {
        if (token != sessionToken) return
        heartbeatJob?.cancel(); heartbeatJob = null
        timeoutJob?.cancel(); timeoutJob = null
        val cur = _state.value
        if (cur.status == TvStatus.DISCONNECTED || cur.room != room) return
        socket?.cancel()
        socket = null
        if (attempts < MAX_RETRIES) {
            attempts++
            synchronized(lock) {
                _state.value = TvLinkMachine.connectionLost(cur, reason, System.currentTimeMillis())
            }
            // Invalidate this socket's callbacks so one drop can never schedule two retries.
            val retryToken = ++sessionToken
            scope.launch {
                delay(RETRY_DELAY_MS)
                if (retryToken == sessionToken && _state.value.room == room &&
                    _state.value.status == TvStatus.CONNECTING
                ) {
                    openSocket(room)
                }
            }
        } else {
            sessionToken++
            synchronized(lock) {
                _state.value = TvLinkMachine.gaveUp(
                    _state.value,
                    "$reason. TV에서 VeloMusic TV가 켜져 있는지 확인한 뒤 다시 연결하세요."
                )
            }
        }
    }

    /**
     * The last state, with the key that was just pressed already applied.
     *
     * The TV echoes a `state` for every change, but it takes a round trip; without this the
     * play key would look dead for that moment. The playhead is frozen at where it actually
     * is before the flip, so a song paused for a minute does not jump forward when resumed.
     */
    private fun optimistic(cmd: TvCommand): TvLinkState? {
        val cur = _state.value
        if (cur.status != TvStatus.CONNECTED) return null
        val st = cur.state ?: return null
        val now = System.currentTimeMillis()
        val elapsed = if (st.playing) (now - cur.lastStateAt).coerceAtLeast(0L) else 0L
        val shown = (st.positionMs + elapsed).let { if (st.durationMs > 0L) it.coerceAtMost(st.durationMs) else it }
        return when (cmd.type) {
            TvProtocol.TYPE_TOGGLE ->
                cur.copy(state = st.copy(playing = !st.playing, positionMs = shown), lastStateAt = now)
            TvProtocol.TYPE_PLAY ->
                cur.copy(state = st.copy(playing = true, positionMs = shown), lastStateAt = now)
            TvProtocol.TYPE_PAUSE ->
                cur.copy(state = st.copy(playing = false, positionMs = shown), lastStateAt = now)
            TvProtocol.TYPE_SEEK -> cmd.positionMs?.let { target ->
                val pos = if (st.durationMs > 0L) target.coerceAtMost(st.durationMs) else target
                cur.copy(state = st.copy(positionMs = pos), lastStateAt = now)
            }
            TvProtocol.TYPE_VOLUME -> cmd.volume?.let { v ->
                cur.copy(state = st.copy(volume = v.coerceIn(0f, 1f)))
            }
            // The TV toggles shuffle on the key; repeat names the mode it should land on.
            TvProtocol.TYPE_SHUFFLE -> cur.copy(state = st.copy(shuffle = !st.shuffle))
            TvProtocol.TYPE_REPEAT -> cmd.repeat?.let { mode -> cur.copy(state = st.copy(repeat = mode)) }
            else -> null
        }
    }

    private fun ref(): String = nextRef.incrementAndGet().toString()
}
