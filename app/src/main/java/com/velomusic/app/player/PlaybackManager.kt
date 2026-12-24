package com.velomusic.app.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import androidx.media3.exoplayer.ExoPlayer
import com.velomusic.app.AppForeground
import com.velomusic.app.audio.AudioEffects
import com.google.common.util.concurrent.ListenableFuture
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.ListenSource
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.util.PowerPolicy
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.Radio
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.asStateFlow

data class PlayerState(
    val current: Track? = null,
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val videoMode: Boolean = false,
    val durationMs: Long = 0L,
    /** Playhead of the item that is playing, refreshed with the player's own reports. */
    val positionMs: Long = 0L,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val queueTitle: String = ""
) {
    val hasNext: Boolean get() = index < queue.size - 1 || repeatMode == Player.REPEAT_MODE_ALL
    val hasPrevious: Boolean get() = index > 0
}

/**
 * What a home-screen widget can ask the player to do without the app on screen.
 *
 * The keys are the same four the notification and the player have - play/pause, next,
 * previous and the heart - plus the two a widget can start by itself: the day's mix and one
 * of the songs a list on the widget names.
 */
enum class WidgetCommand { TOGGLE, NEXT, PREVIOUS, LIKE }

/**
 * Single owner of the playback queue. The service owns the ExoPlayer; the UI talks to it
 * through a MediaController. Both live in the same process, and this object is the one
 * place that maps media ids back to full [Track] records.
 */
@UnstableApi
object PlaybackManager {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var appContext: Context? = null
    private var player: Player? = null
    private var exo: ExoPlayer? = null
    private var pending: ((MediaController) -> Unit)? = null
    private var lastMediaId: String? = null
    /** Where the queue that is playing came from, for the listening statistics. */
    @Volatile private var currentSource: ListenSource = ListenSource.Other
    /** A single-song play: recommendations belong behind it and the queue refills. */
    @Volatile private var radioMode: Boolean = false
    /** A chart, a playlist or the library: its own order runs first, then recommendations. */
    @Volatile private var listMode: Boolean = false
    private var refillJob: Job? = null

    /** When a top-up was last asked for, so a short answer is not retried on every event. */
    @Volatile private var lastRefillAt: Long = 0L
    /** Playhead seen by the listen ticker, so a transition can tell "finished" from "skipped". */
    @Volatile private var lastPositionMs: Long = 0L
    private var retried = HashSet<String>()

    /** v1.1.7: how many times one song has been retried after a stream error (max 3). */
    private val errorRetries = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** v1.1.10: consecutive ERROR_CODE_IO_UNSPECIFIED failures per video id. */
    private val ioFailures = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** v1.1.10: video ids whose alternate upload was already looked for. */
    private val alternateTried = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var connectAttempts = 0

    /**
     * Songs in a row that could not play (v2.9.2). Reset the moment a song reaches READY, so
     * one bad stream in an evening never adds up to a stopped session; four in a row does.
     */
    @Volatile private var consecutiveFailures: Int = 0

    /** Refills that came back empty, in a row, while the queue had nothing left to play. */
    @Volatile private var emptyRefills: Int = 0

    /** The error already acted on, so the two listeners never recover the same one twice. */
    @Volatile private var lastErrorKey: String? = null

    /** When the end of the queue was last handled, so both listeners do not handle it twice. */
    @Volatile private var endedAt: Long = 0L
    private var endedJob: Job? = null

    /** Items a stall already moved past, so a truly broken stream is skipped once. */
    private val stallSkips = HashSet<String>()
    private val bufferingSkips = HashSet<String>()

    /**
     * How the app turns a catalogue row into a playable one, for a queue that reaches the end
     * of everything that can play while rows waiting for their stream are still behind it
     * (v2.9.2). The screen registers it; the player never needs the view model itself.
     */
    @Volatile var resolveTrack: (suspend (Track) -> Track?)? = null

    /**
     * A play that arrived while the app was in the background and had no service alive
     * (v2.9.3).
     *
     * Android 12 does not allow a background app to start the playback service, and trying
     * it closed the app. The request is kept here instead and carried out the moment a
     * screen comes back, so a key pressed on a widget or sent from the other device is
     * still honoured - just never by starting a foreground service where it is forbidden.
     */
    private data class PendingStart(
        val rows: List<Track>,
        val index: Int,
        val title: String,
        val videoItemIndex: Int?,
        val radio: Boolean,
        val source: ListenSource,
        /** Loop's feed: its rows are already the pictures to play (v2.13.0). */
        val musicVideo: Boolean = false
    )

    @Volatile private var pendingStart: PendingStart? = null

    /**
     * A play that was asked for and has not started sounding yet (v2.15.5).
     *
     * `setMediaItems` + `prepare` + `play` is asynchronous: the song is ready a moment
     * later, and anything that touches playWhenReady in between (a status read, a controller
     * re-bind) could leave a tapped song sitting paused until the listener pressed play
     * again. While this is set, the player is put back on play whenever it is ready.
     */
    @Volatile private var pendingAutoPlay = false

    /**
     * v1.1.6: the generation of the newest play request.
     *
     * Every tap that asks for a song - a direct play or a pending catalogue row waiting
     * for its stream - takes a new generation. A lookup that finishes for an older
     * generation is discarded and can never touch the player, its queue or the screen.
     */
    @Volatile private var playGeneration: Long = PlayRequestGate.NO_REQUEST

    /** The song on screen whose stream is still being looked up, with its own generation. */
    @Volatile private var pendingRequest: PlayRequestGate.Pending? = null

    /** The lookup of [pendingRequest], cancelled the moment another request takes over. */
    private var pendingJob: Job? = null

    /**
     * v1.1.6: the song "다음 순서로 재생" pinned behind the one playing. The Next key and an
     * automatic advance come here first, so the pinned song plays even while shuffle is on.
     */
    @Volatile private var pinnedNextId: String? = null

    /** The pending request that is still the active generation, or null. */
    private fun activePending(): PlayRequestGate.Pending? =
        pendingRequest?.takeIf { PlayRequestGate.accepts(it.generation, playGeneration) }

    /** Whether a lookup tagged with [generation] is still the newest request. */
    fun isCurrentRequest(generation: Long): Boolean =
        PlayRequestGate.accepts(generation, playGeneration)

    /**
     * Registers the coroutine that is looking up [generation]'s stream, so the play key can
     * tell an in-flight lookup from one that ended without an answer (v1.1.6).
     */
    fun watchPending(generation: Long, job: Job) {
        if (activePending()?.generation == generation) pendingJob = job
    }

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _servicePlayer = MutableStateFlow<Player?>(null)

    /** The ExoPlayer owned by the service. The video surface has to wait for it to exist,
     *  so it is exposed as state and not only as a getter. */
    val servicePlayerFlow: StateFlow<Player?> = _servicePlayer.asStateFlow()

    private val tracksById = HashMap<String, Track>()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Items already nudged once because a player sat in BUFFERING with nothing to play. */
    private val unstickTried = HashSet<String>()

    /**
     * How many times each item was restarted from a dead player (v2.9.1).
     *
     * A stream that dies without an error leaves the player IDLE with `playWhenReady` still
     * true - the app looks like it is playing and makes no sound. Two restarts per item is
     * enough to ride out a url that expired; a third would be a song that simply cannot play.
     */
    private val stallTries = HashMap<String, Int>()

    /** How long a "should be playing, is not" state is tolerated before the item restarts. */
    private var stalledSince: Long = 0L

    /**
     * Items whose stream was already recovered from an early end, so a stream that keeps
     * running out is allowed to end instead of re-preparing for ever. Cleared whenever the
     * item reaches READY again (v2.8.0).
     */
    private val earlyEnds = HashSet<String>()

    /** The item whose finished cover was already written into its metadata. */
    // v2.15.1: covers are attached to waiting items by [pushArtwork] / [attachArtwork]; the
    // playing item is never replaced, so no per-track "already pushed" marker is needed.
    private var bufferingSince = 0L

    /**
     * The last press on the play key, and what it asked for, for the few hundred
     * milliseconds the player itself needs to report it back.
     *
     * A press writes the new state before the player is asked to change anything, so the
     * icon, the bar and the notification flip inside the tap; a report from the player that
     * still carries the old answer during that window must not flip them back (v2.13.0).
     */
    @Volatile private var pressAt: Long = 0L
    @Volatile private var pressPlaying: Boolean = false
    /** When the listener last moved the playhead, and the position waiting for READY. */
    @Volatile private var lastSeekAt = 0L
    @Volatile private var pendingSeekMs: Long? = null

    /** A seek's own re-buffer is not a stalled stream. */
    private const val SEEK_GRACE_MS = 4_500L

    /**
     * How much listened time is gathered before the library is written again.
     *
     * The save is a whole rewrite of the history file, and it wakes every screen that reads
     * the library; at ten seconds that was six rewrites a minute for the entire length of a
     * song (v2.14.5).
     */
    private const val LISTEN_FLUSH_MS = 30_000L

    /** Why the player moved to its current item, to tell an automatic next from a press. */
    @Volatile private var lastTransitionReason: Int = Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
    /** Counts every press on the transport, so a held gap never overrides a real pause. */
    @Volatile private var pressCount: Int = 0
    private var gapJob: Job? = null

    val isConnected: Boolean get() = controller != null

    fun controller(): MediaController? = controller

    /** The ExoPlayer instance owned by the service, for the in-app video surface. */
    fun servicePlayer(): Player? = player

    /** The session the equaliser and the 실험실 effects sit on; 0 while there is no player. */
    fun audioSessionId(): Int = runCatching { exo?.audioSessionId ?: 0 }.getOrDefault(0)

    /**
     * 실험실 > 공간 음향: tells the player whether its stereo may be placed around the
     * head by the system spatialiser. The system switch itself is [SpatialLab]'s; this is
     * the half that says the content allows it.
     */
    fun applySpatialAudio(on: Boolean) {
        val instance = exo ?: return
        mainHandler.post {
            runCatching {
                val behavior = if (on && android.os.Build.VERSION.SDK_INT >= 32) 1 else 0
                instance.setAudioAttributes(
                    androidx.media3.common.AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .setUsage(C.USAGE_MEDIA)
                        .setSpatializationBehavior(behavior)
                        .build(),
                    true
                )
            }
        }
    }

    /** Called from the service; lets us react without a controller in the same process. */
    fun attach(context: Context, exo: Player, session: MediaSession) {
        appContext = context.applicationContext
        player = exo
        this.exo = exo as? ExoPlayer
        _servicePlayer.value = exo
        PlaybackLog.note("서비스", "재생 엔진 연결")
        startSession(context.applicationContext)
        exo.addListener(serviceListener)
        runCatching { applyGapPolicy() }
        runCatching { (exo as? ExoPlayer)?.let { AudioEffects.attach(context.applicationContext, it.audioSessionId) } }
        // The 실험실 surround effect follows the same session, and the panel's picture of
        // what this phone can do is read once the player exists.
        runCatching { (exo as? ExoPlayer)?.let { com.velomusic.app.audio.SpatialLab.attach(context.applicationContext, it.audioSessionId) } }
        // v2.15.8: the watchdog, the listen ticker and the session writer start only for the
        // state the player is actually in (paused = none of them), and follow every play /
        // pause / buffering change through [serviceListener] -> [syncLoops].
        syncLoops()
        val c = controller
        if (c != null) {
            // A controller already exists; keep the state in sync.
            restoreFromController(c)
        } else {
            ensureController(context)
        }
    }

    private var watchdog: Job? = null
    private var listenJob: Job? = null
    /** Heard milliseconds not yet written to the library, flushed on pause as well as on tick. */
    private var listenPending: Long = 0L
    private var listenLastAt: Long = 0L

    /** The last snapshot written by the four-second loop, so an unchanged session is not rewritten. */
    @Volatile private var lastSessionKey: String? = null

    /**
     * v2.15.8: puts every background loop in agreement with the player's real state.
     *
     * Called from attach, every play/pause/buffer event of the service player, and when the
     * app goes to or comes from the background. A paused or idle player runs no watchdog,
     * no listen ticker and (in the background) no session writer.
     */
    private fun syncLoops() {
        val p = player
        if (p == null) {
            watchdog?.cancel(); watchdog = null
            stopListenTicker(p)
            sessionJob?.cancel(); sessionJob = null
            return
        }
        // --- watchdog ---
        val watch = runCatching {
            PowerPolicy.watchdogNeeded(p.playWhenReady, p.playbackState)
        }.getOrDefault(false)
        if (!watch) {
            watchdog?.cancel()
            watchdog = null
        } else if (watchdog?.isActive != true) {
            watchdog = scope.launch {
                while (isActive) {
                    delay(2000)
                    // A watchdog that throws would close the app from a background coroutine;
                    // it reads a player that may be released at any moment.
                    runCatching { checkBuffering() }
                }
            }
        }
        // --- listen ticker ---
        val playing = runCatching { p.isPlaying }.getOrDefault(false)
        if (PowerPolicy.listenTickerNeeded(playing)) {
            if (listenJob?.isActive != true) {
                listenLastAt = android.os.SystemClock.elapsedRealtime()
                listenJob = scope.launch {
                    while (isActive) {
                        delay(2000)
                        val now = android.os.SystemClock.elapsedRealtime()
                        val delta = (now - listenLastAt).coerceAtMost(5000L)
                        listenLastAt = now
                        val c = controller ?: player
                        val hearing = c != null && c.isPlaying && c.playbackState == Player.STATE_READY
                        // v1.1.10: keep the gap policy in step with the setting while a song plays.
                        runCatching { applyGapPolicy() }
                        if (hearing) {
                            listenPending += delta
                            runCatching { c?.currentPosition?.let { lastPositionMs = it } }
                        }
                        // Flushed every thirty seconds while playing (v2.14.5) and at once
                        // when the sound stops, so nothing heard is lost on a pause.
                        if (listenPending > 0L && (listenPending >= LISTEN_FLUSH_MS || !hearing)) {
                            flushListen()
                        }
                    }
                }
            }
        } else {
            stopListenTicker(p)
        }
        // --- session writer ---
        maybeStartSessionTicker()
    }

    /** Writes the heard milliseconds gathered so far; nothing is written when none. */
    private fun flushListen() {
        val heard = listenPending
        listenPending = 0L
        if (heard <= 0L) return
        val ctx = appContext ?: return
        scope.launch(Dispatchers.IO) {
            runCatching { LibraryStore.get(ctx).addListened(heard) }
        }
    }

    /** Stops the listen ticker and keeps the last playhead, flushing what was heard. */
    private fun stopListenTicker(p: Player?) {
        listenJob?.cancel()
        listenJob = null
        if (p != null) runCatching { controller?.currentPosition?.let { lastPositionMs = it } }
        flushListen()
    }

    private fun isPlayingNow(): Boolean {
        val p = player
        val byPlayer = runCatching {
            p != null && (p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING))
        }.getOrDefault(false)
        return byPlayer || _state.value.playing
    }

    /**
     * v2.15.8: the four-second session writer runs only while a screen is on the glass or a
     * song is playing in the background, and writes only when the snapshot really moved.
     *
     * It used to start on every launch (`restoreSession`) and rewrite the whole queue file
     * every four seconds for ever - even with the app closed to the background and nothing
     * playing.
     */
    private fun maybeStartSessionTicker() {
        val needed = PowerPolicy.sessionTickerNeeded(AppForeground.visible, isPlayingNow())
        if (!needed) {
            sessionJob?.cancel()
            sessionJob = null
            return
        }
        if (sessionJob?.isActive == true) return
        sessionJob = scope.launch {
            while (isActive) {
                delay(if (AppForeground.visible) 4_000L else 15_000L)
                // The whole queue is serialised and written here. On the main thread it was
                // a stutter every four seconds - a frame drop the listener felt as the app
                // being slow (v2.13.0) - so the write now happens on the IO lane, one at a
                // time, in the order the ticks were made.
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    runCatching { persistSessionIfChanged() }
                }
            }
        }
    }

    private fun checkBuffering() {
        // The service's own player, not the controller: the watchdog has to keep working
        // while the app is in the background with no controller attached (v2.9.2).
        val c = player ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        // A player that was told to play and is doing nothing at all: not buffering, not
        // playing, no error reported. That is a stream that died quietly (a closed
        // response, a url that expired in a range request) - the song "switching itself
        // off" the listener kept hearing. It is restarted from its own position with a
        // freshly resolved url instead of waiting for a press (v2.9.1).
        if (c.playWhenReady && !c.isPlaying && c.playbackState == Player.STATE_IDLE) {
            if (now - lastSeekAt < SEEK_GRACE_MS) {
                stalledSince = 0L
                return
            }
            if (stalledSince == 0L) {
                stalledSince = now
                return
            }
            val id = c.currentMediaItem?.mediaId ?: return
            val tries = stallTries[id] ?: 0
            if (now - stalledSince >= 3_000L) {
                if (tries < 2) {
                    stallTries[id] = tries + 1
                    stalledSince = 0L
                    val at = runCatching { c.currentPosition }.getOrDefault(0L)
                    StreamResolver.invalidate(id)
                    _state.value = _state.value.copy(buffering = true, error = null)
                    PlaybackLog.note("복구", "IDLE ${tries + 1}/2 · 새 URL · ${at / 1000}초 지점")
                    runCatching {
                        c.prepare()
                        if (at > 0) c.seekTo(at)
                        c.play()
                    }
                    return
                }
                // Two restarts did not help: this stream cannot play at all. The song is
                // skipped instead of leaving the player silent and the bar frozen (v2.9.2).
                if (stallSkips.add(id)) {
                    stalledSince = 0L
                    consecutiveFailures += 1
                    PlaybackLog.note("복구", "IDLE 2회 복구 실패 → 다음 곡")
                    skipToNextItem(id, reason = "정지된 스트림")
                    return
                }
            }
        } else {
            stalledSince = 0L
        }
        if (c.playbackState != Player.STATE_BUFFERING) {
            bufferingSince = 0L
            return
        }
        // A seek made by the listener (a lyric line, the progress bar) starts a short
        // re-buffer of its own. Counting that as a stall made the watchdog throw the item
        // away and re-prepare it in the middle of the song, which sounded like the audio
        // stopping and starting again.
        if (now - lastSeekAt < SEEK_GRACE_MS) {
            bufferingSince = now
            return
        }
        if (bufferingSince == 0L) {
            bufferingSince = now
            return
        }
        val stalled = now - bufferingSince
        val id = c.currentMediaItem?.mediaId ?: return
        if (stalled >= 8000 && unstickTried.add(id)) {
            StreamResolver.invalidate(id)
            PlaybackLog.note("복구", "버퍼링 8초 · 새 URL")
            runCatching {
                c.prepare()
                if (c.playWhenReady) c.play()
            }
            return
        }
        if (stalled >= 26000) {
            bufferingSince = 0L
            // A stream that has buffered for 26 seconds is not slow, it is not coming. The
            // song is skipped once before the session stops, so one dead video does not end
            // the listening (v2.9.2).
            if (bufferingSkips.add(id)) {
                consecutiveFailures += 1
                PlaybackLog.note("복구", "버퍼링 26초 → 다음 곡")
                skipToNextItem(id, reason = "버퍼링 시간 초과")
                return
            }
            PlaybackLog.note("멈춤", "버퍼링 26초 · 건너뛸 곡도 없음")
            _state.value = _state.value.copy(
                buffering = false,
                playing = false,
                error = "재생이 멈쳤습니다. 다시 눌러 주세요"
            )
        }
    }

    fun detach() {
        // The session is written one last time before the player goes: the app may be swiped
        // away while a song is paused, and the next launch still has to know it.
        runCatching { persistSession() }
        // v2.14.9: the service's own loops stop with the service. The watchdog and the listen
        // ticker used to keep polling a player that no longer existed, and the session writer
        // kept serialising the whole queue and rewriting the file every four seconds for the
        // rest of the process even after playback had stopped. A later attach or ensureController
        // starts them again from null.
        watchdog?.cancel()
        watchdog = null
        listenJob?.cancel()
        listenJob = null
        flushListen()
        sessionJob?.cancel()
        sessionJob = null
        pendingAutoPlay = false
        player = null
        exo = null
        _servicePlayer.value = null
        val c = controller
        controller = null
        runCatching { c?.release() }
        _state.value = _state.value.copy(playing = false, buffering = false)
    }

    /**
     * Connects to the playback service. A failed connect used to leave the future set
     * forever, so every later play() call queued work onto a controller that would never
     * exist and the app stayed silent. Now the future is cleared and a few retries follow.
     */
    fun ensureController(context: Context) {
        appContext = context.applicationContext
        startSession(context.applicationContext)
        if (controller != null || controllerFuture != null) return
        // A background process with no service will not be allowed to make one, and the
        // attempt is the crash. Nothing is lost by waiting: the request (a widget key, a
        // command from the other device) is carried out when a screen is back (v2.9.3).
        if (!AppForeground.visible && player == null) {
            PlaybackLog.note("엔진", "백그라운드 · 재생 엔진 시작 보류")
            return
        }
        val ctx = appContext ?: return
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        // Building the controller binds the service, and on a background launch that bind
        // can refuse (a wrong-process start, a service the system has just stopped). It must
        // never close the app from the click or the broadcast that asked for it.
        val future = runCatching { MediaController.Builder(ctx, token).buildAsync() }.getOrNull()
        if (future == null) {
            PlaybackLog.note("엔진", "컨트롤러 생성 거부 · 앱이 열릴 때 다시")
            _state.value = _state.value.copy(
                buffering = false,
                error = "재생 엔진을 시작하지 못했습니다. 잠시 후 다시 시도해 주세요"
            )
            return
        }
        controllerFuture = future
        future.addListener({
            val c = runCatching { future.get() }.getOrNull()
            controllerFuture = null
            if (c != null) {
                connectAttempts = 0
                controller = c
                c.addListener(uiListener)
                val run = pending
                pending = null
                run?.invoke(c)
                // The player may have moved on while no controller was attached (the app
                // was closed, the activity was recreated): read the real timeline now.
                restoreFromController(c)
            } else {
                if (connectAttempts < 3) {
                    connectAttempts++
                    mainHandler.postDelayed({ appContext?.let { ensureController(it) } }, 1200)
                } else {
                    connectAttempts = 0
                    _state.value = _state.value.copy(
                        buffering = false,
                        error = "재생 엔진에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요"
                    )
                }
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) {
            block(c)
            return
        }
        pending = block
        appContext?.let { ensureController(it) }
    }

    /** Keeps a just-requested play playing: if the ready player is not on play, put it on play. */
    private fun ensureAutoPlay(p: Player) {
        if (!pendingAutoPlay) return
        if (p.isPlaying) {
            pendingAutoPlay = false
            return
        }
        if (p.playbackState == Player.STATE_ENDED || p.playbackState == Player.STATE_IDLE) return
        if (!p.playWhenReady) runCatching { p.play() }
    }

    private fun refresh(p: Player) {
        val st = _state.value
        val item = p.currentMediaItem
        val id = item?.mediaId
        val videoMode = StreamResolver.isVideoHost(item?.localConfiguration?.uri?.host)
        // v1.1.6: the screen is showing a song the player has not loaded yet. Events from
        // the song before it (a pause, a buffer report) must not put that old song or its
        // playhead back on screen: keep the pending song at 0:00 with its own length.
        val pendingNow = activePending()
        if (pendingNow != null && id != pendingNow.trackId) {
            val prev = _state.value
            _state.value = prev.copy(
                current = pendingNow.track ?: prev.current,
                queue = pendingNow.queue,
                index = pendingNow.index,
                // The key reads as "this song is starting" (pause glyph), never as a reason
                // to press Play on the previous song.
                playing = true,
                buffering = true,
                durationMs = pendingNow.durationMs,
                positionMs = PlayRequestGate.positionAfterSwitch(0L),
                error = null
            )
            return
        }
        // A track that is not in the in-memory map (the process was restarted, or the row
        // came from the player's own timeline) is rebuilt from the item's metadata.
        val track = id?.let { mediaId ->
            tracksById[mediaId] ?: PlaybackRestore.trackOf(item, videoMode)?.also { tracksById[it.id] = it }
        }
        val queue = queueFromTimeline(p, st.queue, videoMode)
        val count = runCatching { p.mediaItemCount }.getOrDefault(0)
        // The timeline only holds playable rows, so its index is not the row on screen.
        // The media id is the one thing both lists share.
        val queueIndex = id?.let { mediaId -> queue.indexOfFirst { it.id == mediaId } } ?: -1
        val healthy = p.isPlaying || p.playbackState == Player.STATE_READY
        val sameItem = id == lastMediaId
        // A press on the play key is answered before the player reports it; that report
        // arrives a moment later and still carries the old answer (v2.13.0).
        val pressed = android.os.SystemClock.elapsedRealtime() - pressAt < 600L
        val playingNow = if (pressed && pressPlaying != p.isPlaying) pressPlaying
        else p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING)
        if (p.isPlaying) pendingAutoPlay = false
        // The playhead is read for the session and the other device, not for the screen
        // (the player and the bar animate it themselves), so the state carries it to the
        // nearest second: a fresher number here redrew the whole app several times a second.
        val position = if (count == 0) st.positionMs
        else runCatching { p.currentPosition }.getOrDefault(st.positionMs)
        val positionChanged = !sameItem || kotlin.math.abs(position - st.positionMs) >= 1_000L
        _state.value = st.copy(
            current = track ?: st.current,
            queue = queue,
            index = if (count == 0) st.index
            else if (queueIndex >= 0) queueIndex else p.currentMediaItemIndex.coerceAtLeast(0),
            playing = playingNow,
            buffering = p.playbackState == Player.STATE_BUFFERING,
            durationMs = if (p.duration > 0 && p.duration != C.TIME_UNSET) p.duration else st.durationMs,
            // An empty player sits at 0:00, and reading that back would wipe the place the
            // restored song was left at on the bar the app opened on (v2.9.1).
            positionMs = if (positionChanged) position else st.positionMs,
            repeatMode = p.repeatMode,
            shuffle = p.shuffleModeEnabled,
            videoMode = videoMode,
            error = if (healthy) null else st.error
        )
        if (id != null && id != lastMediaId) {
            val previousDuration = st.durationMs
            val nextTrack = track
            val wasFirst = lastMediaId == null
            lastMediaId = id
            if (nextTrack != null) {
                appContext?.let { ctx ->
                    val store = LibraryStore.get(ctx)
                    // Close the song that just ended before the next one opens. The
                    // playhead was within a ticker step of the real position, so a listen
                    // that reached the end counts as completed and a song left early as a
                    // skip.
                    if (!wasFirst) {
                        val reachedEnd = previousDuration > 0 &&
                            lastPositionMs >= previousDuration - 3_500L
                        val leftEarly = !reachedEnd && previousDuration > 0 &&
                            lastPositionMs < previousDuration * 0.7
                        store.finishListen(completed = reachedEnd, skipped = leftEarly)
                    }
                    store.addRecent(nextTrack)
                    // A new track starts a new listen; the ticker grows it while it plays.
                    store.beginListen(nextTrack, currentSource)
                    if (nextTrack.durationSec > 0) {
                        store.setListenDuration(nextTrack.durationSec * 1000L)
                    }
                }
                // Warm the covers of the songs that come next, while they are only waiting:
                // a waiting item's metadata can be replaced without touching the sound, and
                // then the next song already carries its cover when it becomes current
                // (v2.15.1). The playing item itself is never replaced.
                pushArtworkAhead()
            }
            lastPositionMs = 0L
        } else if (id != null) {
            // The player reports the real length a moment after the item starts.
            val dur = _state.value.durationMs
            if (dur > 0L && track != null) {
                appContext?.let { LibraryStore.get(it).setListenDuration(dur) }
            }
        }
    }

    /**
     * The queue as the player actually holds it.
     *
     * When the app's list and the timeline name the same songs the app's list is kept (it
     * still holds catalogue rows the player skipped). When they differ — a fresh controller
     * onto a running session — the timeline is read back into tracks, which is what fixes
     * the player showing the song from before the app was closed.
     */
    private fun queueFromTimeline(p: Player, known: List<Track>, video: Boolean): List<Track> {
        val count = runCatching { p.mediaItemCount }.getOrDefault(0)
        if (count == 0) return known
        val items = ArrayList<MediaItem>(count)
        for (i in 0 until count) {
            runCatching { p.getMediaItemAt(i) }.getOrNull()?.let { items.add(it) }
        }
        if (PlaybackRestore.matches(known, items)) return known
        val knownIds = known.mapTo(HashSet()) { it.id }
        val timelineIds = items.map { it.mediaId }
        if (timelineIds.all { it in knownIds } && timelineIds.size < known.size) {
            // Same songs, fewer playable rows: keep the richer local queue.
            return known
        }
        val rebuilt = PlaybackRestore.queueOf(items, video)
        rebuilt.forEach { tracksById[it.id] = it }
        return if (rebuilt.isEmpty()) known else rebuilt
    }

    /**
     * Re-reads the whole player after a (re)connection: the queue, the song that is really
     * playing, the playhead and whether it is playing. Called when the controller connects
     * and every time the app comes back to the foreground.
     */
    private fun restoreFromController(p: Player) {
        if (activePending() != null) {
            // v1.1.6: a pending song is on screen and has not been loaded yet. Re-reading
            // the old player must not put the previous song back on screen.
            refresh(p)
            return
        }
        val video = StreamResolver.isVideoHost(p.currentMediaItem?.localConfiguration?.uri?.host)
        val count = runCatching { p.mediaItemCount }.getOrDefault(0)
        if (count > 0) {
            val items = ArrayList<MediaItem>(count)
            for (i in 0 until count) runCatching { p.getMediaItemAt(i) }.getOrNull()?.let { items.add(it) }
            val tracks = PlaybackRestore.queueOf(items, video)
            tracks.forEach { tracksById[it.id] = it }
            if (tracks.isNotEmpty()) {
                val currentId = p.currentMediaItem?.mediaId
                val index = PlaybackRestore.indexOf(tracks, currentId).coerceAtLeast(0)
                val st = _state.value
                _state.value = st.copy(
                    queue = tracks,
                    index = index,
                    current = tracks.getOrNull(index) ?: st.current,
                    playing = p.isPlaying,
                    buffering = p.playbackState == Player.STATE_BUFFERING,
                    durationMs = if (p.duration > 0 && p.duration != C.TIME_UNSET) p.duration else st.durationMs,
                    positionMs = runCatching { p.currentPosition }.getOrDefault(st.positionMs),
                    videoMode = video,
                    error = null
                )
            }
        }
        refresh(p)
    }

    /**
     * Foreground resume: make sure a controller exists and read the player again. Without
     * this the state kept whatever song was on screen when the app was last used, even
     * when the service had already moved on to the next one.
     */
    fun refreshNow() {
        val c = controller
        if (c != null) {
            runCatching { restoreFromController(c) }
            if (_state.value.buffering && c.playbackState == Player.STATE_READY) {
                _state.value = _state.value.copy(buffering = false)
            }
        } else {
            appContext?.let { ensureController(it) }
        }
    }

    @Suppress("unused")
    private fun sync(p: Player) {
        val st = _state.value
        _state.value = st.copy(
            playing = p.isPlaying,
            buffering = p.playbackState == Player.STATE_BUFFERING,
            index = p.currentMediaItemIndex,
            durationMs = if (p.duration > 0) p.duration else st.durationMs
        )
    }

    // ------------------------------------------------------------------
    // Playback commands
    // ------------------------------------------------------------------

    /**
     * A controller command must never take the app down. A rejected command (a race with
     * a released player, a stale index) is reported in the player instead of thrown from
     * the click that made it.
     */
    private inline fun guarded(what: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            _state.value = _state.value.copy(buffering = false, error = "$what: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    fun play(
        context: Context,
        list: List<Track>,
        startIndex: Int,
        title: String = "",
        videoItemIndex: Int? = null,
        /** A single song tapped in a list: the rest of its queue becomes recommendations. */
        radio: Boolean = false,
        /** The screen the song was started from, for the statistics. */
        source: ListenSource = ListenSource.Other,
        /**
         * Where in the song to begin. Only a restored session uses it: every other way into
         * the player starts at the top of the song the listener picked (v2.4.0).
         */
        startPositionMs: Long = 0L,
        /**
         * Show the song without starting it: putting the player back the way it was left
         * (Loop's own sound ends and the song before it resumes, v2.10.0).
         */
        startPaused: Boolean = false,
        /**
         * The rows are already what should play - Loop's feed, whose every row was moved to
         * the song's music video before it was handed here (v2.13.0). A normal play folds
         * each row to the one official *audio* upload the app settled on for its song;
         * doing that to a feed of videos would put the still covers back.
         */
        musicVideo: Boolean = false,
        /**
         * v1.1.6: the generation of the request this play answers. A lookup that started
         * for an older tap passes its generation here and is discarded when a newer song
         * owns the player by the time it arrives.
         */
        requestGeneration: Long = PlayRequestGate.NO_REQUEST
    ) {
        // One tap starts a whole chain - a queue plan, media items, the controller, the
        // artwork, the recommendations - and any one of them refusing used to close the
        // app from the click itself. The tap now reports what failed instead.
        if (!PlayRequestGate.allows(requestGeneration, playGeneration)) return
        runCatching {
        // Every row is moved to the one upload the app has settled on for its song, so a
        // list handed in by a radio, a restore or a widget plays the same recording as the
        // search result and the library row for it (v2.0.0).
        val rows = if (musicVideo) list
        else list.map { runCatching { com.velomusic.app.data.OfficialSources.canonical(it) }
            .getOrDefault(it) }
        val plan = QueuePlan.of(rows, startIndex)
        val track = plan.startTrack ?: return
        // v1.1.6: this play is the newest request now. A lookup still running for the song
        // before it is cancelled, and whatever it answers later is refused by its generation.
        if (requestGeneration > PlayRequestGate.NO_REQUEST) {
            if (!PlayRequestGate.accepts(requestGeneration, playGeneration)) return
        } else {
            playGeneration = PlayRequestGate.nextGeneration(playGeneration)
        }
        pendingRequest = null
        // (the lookup that handed this play over may be this very coroutine: no cancel here)
        pendingJob = null
        // A new chain of songs replaces the pinned "next" song of the queue before it.
        pinnedNextId = null
        // A background start is not an option on Android 12+: the service would be promoted
        // to the foreground where that is forbidden, and the app closed with it. The request
        // is kept and played when a screen is back (v2.9.3).
        if (!StartGate.mayStart(AppForeground.visible, player != null)) {
            pendingStart = PendingStart(rows, startIndex, title, videoItemIndex, radio, source, musicVideo)
            PlaybackLog.note("보류", StartGate.deferredLine(track.title, "백그라운드 재생 요청"))
            _state.value = _state.value.copy(
                queue = plan.queue,
                index = plan.startIndex,
                current = track,
                queueTitle = title,
                buffering = false,
                playing = false,
                durationMs = (track.durationSec * 1000L).coerceAtLeast(0L),
                error = null,
                notice = StartGate.DEFERRED_NOTICE
            )
            return
        }
        currentSource = source
        radioMode = radio
        listMode = !radio && plan.queue.size > 1
        lastPositionMs = startPositionMs
        connectAttempts = 0
        unstickTried.clear()
        bufferingSince = 0L
        // A new chain of songs starts with a clean slate: the failures counted before it are
        // about songs that are no longer playing (v2.9.2).
        consecutiveFailures = 0
        emptyRefills = 0
        endedAt = 0L
        lastErrorKey = null
        stallSkips.clear()
        bufferingSkips.clear()
        // A recovery or a recommendation pass that belonged to the queue this play just
        // replaced must not append to the new one: a slow resolve from an earlier tap used
        // to finish after a second tap had started its own song, and the first song came
        // back over it (v2.10.0).
        recoveryJob?.cancel()
        radioJob?.cancel()
        // A press is a press: a gap held between songs and a pause that was still fading
        // out behind it belong to the song before this one. Left running, the fade reached
        // `pause()` a few hundred milliseconds after the new song had started, which is
        // what made a tap on a search result look like it played nothing at all (v2.8.0).
        gapJob?.cancel()
        pressCount++
        // The tap is a fresh request: an answered press from a moment ago must not colour
        // this song's state, and the song plays as soon as it is ready (v2.15.5).
        pressAt = 0L
        pressPlaying = false
        pendingAutoPlay = !startPaused
        releaseFade()
        ensureController(context)
        plan.queue.forEach { tracksById[it.id] = it }
        ArtworkCache.request(track.thumbnail)
        val video = videoItemIndex != null
        // v1.1.6: the playhead and the length start over with the new song (or the restore
        // point) - the previous song's time is never carried into this one.
        _state.value = PlayRequestGate.switchedState(
            previous = _state.value,
            queue = plan.queue,
            index = plan.startIndex,
            track = track,
            title = title,
            video = video,
            playing = !startPaused,
            startPositionMs = startPositionMs
        )
        // Only rows that can play become media items. A catalogue row still waiting for
        // its match would otherwise hand ExoPlayer a `velo://audio/itunes:…` uri and
        // leave the queue out of step with what the screen shows.
        val items = plan.queue
            .filter { QueuePlan.isPlayable(it) }
            .map { buildItem(it, video = video && !it.isLocal) }
        // The row that was asked for cannot play (its stream was not found). The queue
        // behind it still can, so the player starts on the nearest row that has a stream
        // instead of sitting on a spinner for ever, and says which row it moved to.
        var playerStart = plan.playerStartIndex
        if (playerStart !in items.indices && items.isNotEmpty()) {
            val playableRows = plan.queue.withIndex().filter { QueuePlan.isPlayable(it.value) }
            val nearest = playableRows.minByOrNull { kotlin.math.abs(it.index - plan.startIndex) }
            if (nearest != null) {
                playerStart = playableRows.indexOfFirst { it.index == nearest.index }
                val row = _state.value.copy(
                    index = nearest.index,
                    current = nearest.value,
                    queueTitle = title,
                    durationMs = PlayRequestGate.durationAfterSwitch(nearest.value),
                    positionMs = PlayRequestGate.positionAfterSwitch(startPositionMs),
                    notice = "재생할 수 없는 곡을 건넜습니다: " +
                        (nearest.value.title.takeIf { it.isNotBlank() } ?: "다음 곡")
                )
                _state.value = row
            }
        }
        withController { c ->
            if (playerStart in items.indices) {
                guarded("재생을 시작하지 못했습니다") {
                    c.setMediaItems(items, playerStart, startPositionMs.coerceAtLeast(0L))
                    c.prepare()
                    c.play()
                    // A song put back on screen without its sound: this is Loop closing, not
                    // a tap that did nothing (v2.10.0).
                    if (startPaused) c.pause()
                }
            } else {
                // Nothing in this list has a stream: say so now rather than buffering for
                // half a minute and then timing out in the watchdog.
                _state.value = _state.value.copy(
                    buffering = false,
                    playing = false,
                    error = "재생할 수 있는 곡이 없습니다. 다른 곡을 골라 주세요"
                )
            }
        }
        prefetchAround(plan.queue, plan.startIndex)
            // v1.1.4: the song the listener just started is USER-cached (30-day TTL, refreshed
            // on every play) and one light sweep of the dual-TTL cache runs quietly behind it.
            runCatching {
                val app = context.applicationContext
                if (!track.isLocal && track.id.length == 11) SmartCache.markPlayed(app, track.id)
                SmartCache.sweepAsync(app)
            }
            PlaybackLog.note(
                "재생",
                "${track.title.take(28)} · 대기열 ${plan.queue.size}곡 중 ${plan.startIndex + 1}번째 · " +
                    "플레이어 ${items.size}곡" + if (radio) " · 라디오" else ""
            )
            // One song tapped: the queue screen had nothing behind it until the radio's
            // answer arrived - a second of empty list on a good network, nothing at all on
            // a slow one. The device's own songs fill it in the same moment, and the
            // radio's answer is added after them (v2.11.0). A video or Loop's feed is not
            // this: its queue is pictures, and a shelf of songs does not belong behind it.
            if (radio && !video) appendQueue(instantQueue(track))
            if (radio && plan.playerStartIndex >= 0) startRadio(track, plan.startIndex) else maybeAutoRadio()
        }.onFailure { error ->
            _state.value = _state.value.copy(
                buffering = false,
                playing = false,
                error = "재생을 시작하지 못했습니다: ${error.message ?: error.javaClass.simpleName}"
            )
        }
    }

    /**
     * Fills what plays after a single tapped song with its recommendations. The tapped song
     * starts at once; the recommendation list arrives a moment later and is added behind the
     * rows the queue already has, up to [QueueDepth.TARGET] songs (v2.11.0).
     */
    fun startRadio(track: Track, queueIndex: Int) {
        if (track.isLocal || track.needsMatch || track.id.isBlank()) return
        if (_state.value.videoMode) return
        // Marked before the lookup starts: the player's own transition event can arrive
        // first and would otherwise append the same recommendations a second time.
        radioAsked.add(track.id)
        radioJob?.cancel()
        radioJob = scope.launch {
            val items = runCatching { Radio.related(track, taste = autoPlayTaste()) }.getOrDefault(emptyList())
            if (items.isEmpty()) {
                // The radio came back with nothing: what the device filled in at the tap is
                // the queue, topped up to its depth.
                maybeRefill()
                return@launch
            }
            val st = _state.value
            if (st.current?.id != track.id) return@launch
            val head = st.queue.take(queueIndex + 1)
            val behind = st.queue.drop(queueIndex + 1)
            val fresh = items.filter { it.id != track.id && it.id.isNotBlank() }
                .filter { QueuePlan.isPlayable(it) }
                // One row per song: a recommendation that came back as the same song under
                // another upload, or under its English title, is not a second song (v2.10.0).
                .distinctBy { QueuePlan.songKey(it) }
                .filter { QueuePlan.songKey(it) != QueuePlan.songKey(track) }
            // The rows that filled the queue at the tap stay (they were taste-ranked on this
            // device); the radio's own answer follows them, one row per song, and the queue
            // stops at its depth.
            val seen = head.mapTo(HashSet()) { QueuePlan.songKey(it) }
            val merged = ArrayList<Track>(head)
            val room = QueueDepth.TARGET
            for (row in behind + fresh) {
                if (merged.size >= head.size + room) break
                if (seen.add(QueuePlan.songKey(row))) merged.add(row)
            }
            _state.value = st.copy(queue = merged)
            withController { c ->
                guarded("추천 목록을 대기열에 넣지 못했습니다") {
                    val from = QueuePlan.playerPositionOf(st.queue, queueIndex + 1).coerceIn(0, c.mediaItemCount)
                    runCatching { c.removeMediaItems(from, c.mediaItemCount) }
                    val add = merged.drop(queueIndex + 1)
                        .filter { QueuePlan.isPlayable(it) }
                        .map { buildItem(it, video = false) }
                    if (add.isNotEmpty()) c.addMediaItems(add)
                }
            }
            prefetchAround(merged, queueIndex)
            maybeRefill()
        }
    }

    /**
     * The rows a single tapped song shows behind it at once, with no network (v2.11.0).
     *
     * The liked and recently heard songs of this device, ordered by the sharper signals, so
     * the queue screen is a real list from the first frame and a radio answer that is slow
     * or empty never leaves the listener looking at one row.
     */
    private fun instantQueue(seed: Track): List<Track> {
        val ctx = appContext ?: return emptyList()
        val state = runCatching { LibraryStore.get(ctx).state.value }.getOrNull() ?: return emptyList()
        val signals = com.velomusic.app.data.RecommendCenter.current()
        val seedKey = QueuePlan.songKey(seed)
        val pool = (state.favorites + state.recent)
            .filter { it.kind == TrackKind.MUSIC && QueuePlan.isPlayable(it) }
            .distinctBy { QueuePlan.songKey(it) }
            .filter { QueuePlan.songKey(it) != seedKey }
        val ranked = if (signals != null) signals.rank(pool) else pool
        // v1.1.10 만족도 프록시 + 동일 아티스트 간격: the songs filled in at a tap are the
        // device's loved/recent ones, ranked by 30s+ listens, completions, likes and saves
        // against early skips, and spaced so the same artist is not back to back.
        val ordered = com.velomusic.app.data.Taste.orderTracks(
            com.velomusic.app.data.TasteCenter.profile.value,
            pool,
            signals,
            com.velomusic.app.data.SatisfactionCenter.current()
        ).ifEmpty { ranked }
        return com.velomusic.app.data.ArtistDiversity.fill(ordered, INSTANT_ROWS, leading = listOf(seed.artist))
    }

    /** How many of the device's own songs stand in behind a single tapped song at once. */
    private val INSTANT_ROWS = 12

    /** Tracks whose recommendations were already asked for, so a repeat play does not redo it. */
    private val radioAsked = HashSet<String>()
    private var radioJob: Job? = null

    /**
     * Whether Loop's feed owns the picture.
     *
     * Every row of the feed is a video, so a media-item transition must not switch the
     * picture off the way it does for a music queue (v2.10.0).
     */
    @Volatile
    var loopFeed: Boolean = false

    /**
     * Puts what YouTube Music plays after this song into the queue, but only when nothing is
     * waiting behind it. A playlist keeps its own order and only gets recommendations once
     * its last song is reached; a song played from a search result continues straight into
     * the recommendations.
     */
    private fun maybeAutoRadio() {
        val st = _state.value
        val track = st.current ?: return
        if (track.isLocal || track.id.isBlank()) return
        if (st.videoMode) return
        // A chart or a playlist keeps its own rows; only a single-song queue asks for
        // recommendations once its last row is reached.
        if (!QueuePolicy.startsRecommendations(radioMode)) {
            if (st.index < st.queue.lastIndex) return
        }
        if (!radioAsked.add(track.id)) return
        radioJob?.cancel()
        radioJob = scope.launch {
            val items = runCatching { Radio.related(track, taste = autoPlayTaste()) }.getOrDefault(emptyList())
            if (items.isNotEmpty()) {
                appendQueue(items)
                val now = _state.value
                prefetchAround(now.queue, now.index)
            }
        }
    }

    /**
     * Shows the item that was just tapped before its stream has been looked up, so a slow
     * lookup reads as buffering instead of as a tap that did nothing.
     *
     * v1.1.6: the request takes a new generation and is kept as [pendingRequest]. The song
     * that was loaded before it is paused and never touched again by this request's answer:
     *  - the playhead starts at 0:00 with this song's own length (v1.1.5 kept the old
     *    position, so the new song opened at 0:13 / 2:58);
     *  - the state reads as buffering/playing, and the play key answers this song, never
     *    the old one the controller still holds;
     *  - [resolvePending] / [abandonPending] only act for this generation.
     * Returns the generation the lookup has to present back to [play] / [abandonPending].
     */
    fun showPending(
        list: List<Track>,
        startIndex: Int,
        title: String,
        video: Boolean,
        source: ListenSource = ListenSource.Other,
        radio: Boolean = false
    ): Long {
        val plan = QueuePlan.of(list, startIndex)
        val track = plan.startTrack ?: return PlayRequestGate.NO_REQUEST
        val generation = PlayRequestGate.nextGeneration(playGeneration)
        playGeneration = generation
        pendingJob?.cancel()
        pendingJob = null
        recoveryJob?.cancel()
        radioJob?.cancel()
        gapJob?.cancel()
        fadeJob?.cancel()
        gapJob = null
        pressAt = 0L
        pressPlaying = false
        pendingAutoPlay = false
        pressCount++
        // The player still holds the previous song: stop it so the old audio can never sound
        // under the new song's name or resume from the play key (v1.1.6).
        runCatching { controller?.pause() }
        currentSource = source
        radioMode = radio
        listMode = !radio && plan.queue.size > 1
        lastPositionMs = 0L
        pendingSeekMs = null
        stallSkips.clear()
        bufferingSkips.clear()
        tracksById[track.id] = track
        plan.queue.forEach { tracksById[it.id] = it }
        ArtworkCache.request(track.thumbnail)
        val pending = PlayRequestGate.Pending(
            generation = generation,
            queue = plan.queue,
            index = plan.startIndex,
            title = title,
            radio = radio,
            source = source
        )
        pendingRequest = pending
        _state.value = PlayRequestGate.pendingState(_state.value, pending, video = video)
        PlaybackLog.note("대기", "${track.title.take(28)} · 음원 찾는 중 (요청 #$generation)")
        return generation
    }

    /**
     * A pending lookup that succeeded: hand the resolved queue to the player, for the same
     * generation only. A late answer from an earlier tap is dropped (v1.1.6).
     */
    fun resolvePending(
        context: Context,
        generation: Long,
        resolved: Track,
        radio: Boolean,
        source: ListenSource = ListenSource.Other
    ): Boolean {
        if (!PlayRequestGate.accepts(generation, playGeneration)) return false
        val pending = pendingRequest?.takeIf { it.generation == generation } ?: return false
        if (resolved.needsMatch) return false
        val updated = pending.queue.toMutableList().also {
            if (pending.index in it.indices) it[pending.index] = resolved
        }
        play(
            context = context,
            list = updated,
            startIndex = pending.index,
            title = pending.title,
            radio = radio,
            source = source,
            requestGeneration = generation
        )
        return true
    }

    /**
     * A pending lookup that found nothing (or failed): the song was never loaded, so the
     * screen goes back to what the player really holds and says why (v1.1.6). Without this
     * the screen kept the unresolved song and the play key resumed the old one.
     */
    fun abandonPending(generation: Long, notice: String? = "재생할 음원을 찾지 못했습니다") {
        if (!PlayRequestGate.accepts(generation, playGeneration)) return
        pendingRequest = null
        // Not cancelled: this may be the lookup coroutine that called in (no cancel self).
        pendingJob = null
        val c = controller
        val count = runCatching { c?.mediaItemCount ?: 0 }.getOrDefault(0)
        if (c != null && count > 0) {
            // Back to the song the player really holds (it was paused in showPending).
            runCatching { restoreFromController(c) }
        }
        _state.value = _state.value.copy(
            buffering = false,
            playing = runCatching { c?.isPlaying == true }.getOrDefault(false),
            positionMs = if (count > 0) _state.value.positionMs else PlayRequestGate.positionAfterSwitch(0L),
            error = null,
            notice = notice ?: _state.value.notice
        )
    }

    /**
     * The play key was pressed while the screen shows a pending song: look for its stream
     * again for the same generation instead of toggling the previous song (v1.1.6).
     */
    private fun retryPending() {
        val pending = activePending() ?: return
        val resolve = resolveTrack ?: run {
            abandonPending(pending.generation, "재생할 음원을 찾지 못했습니다")
            return
        }
        pendingJob?.cancel()
        pendingJob = scope.launch {
            val target = pending.track ?: return@launch
            val resolved = runCatching { resolve(target) }.getOrNull()
            if (!PlayRequestGate.accepts(pending.generation, playGeneration)) return@launch
            if (resolved == null || resolved.needsMatch) {
                abandonPending(pending.generation, "재생할 음원을 찾지 못했습니다")
                return@launch
            }
            val ctx = appContext ?: return@launch
            resolvePending(ctx, pending.generation, resolved, pending.radio, pending.source)
        }
    }

    /**
     * 재생 중인 곡 바로 다음 자리로 한 곡을 넣는다 - the song sheet's "다음 순서로 재생"
     * (v2.9.0).
     *
     * A song already in the queue is moved rather than added a second time: the header said
     * "다음 순서" and the listener expects one copy of it, in that place. A song that is
     * playing now cannot be put next to itself, so the key says so instead.
     */
    fun playNext(track: Track) {
        val st = _state.value
        when (val action = QueueNext.plan(st.queue, st.current?.id, st.index, track)) {
            QueueNext.Action.NotPlayable -> {
                // v1.1.6: a catalogue row of a search result has no stream yet. It used to be
                // refused here ("재생할 수 있는 음원을 찾지 못했습니다"), so 다음 순서로 재생 did
                // nothing on most search rows. The row is resolved first and then placed
                // behind the song that is playing - or played at once when it is the first.
                val resolve = resolveTrack
                if (track.isLocal || track.id.isBlank() || resolve == null) {
                    _state.value = st.copy(notice = "이 곡은 아직 재생할 수 있는 음원을 찾지 못했습니다")
                    return
                }
                _state.value = st.copy(notice = "다음 곡을 준비하는 중…")
                scope.launch {
                    val resolved = runCatching { resolve(track) }.getOrNull()
                    if (resolved == null || resolved.needsMatch) {
                        _state.value = _state.value.copy(notice = "재생할 음원을 찾지 못했습니다")
                        return@launch
                    }
                    playNext(resolved)
                }
            }
            QueueNext.Action.AlreadyPlaying -> {
                _state.value = st.copy(notice = "이미 재생 중인 곡입니다")
            }
            QueueNext.Action.AlreadyNext -> {
                pinnedNextId = track.id
                _state.value = st.copy(notice = "이미 다음 순서에 있습니다")
            }
            is QueueNext.Action.Insert -> {
                // Nothing playing yet: this song is the first one, so it starts now.
                if (st.current == null || st.queue.isEmpty()) {
                    appContext?.let { ctx ->
                        play(ctx, listOf(track), 0, "", source = ListenSource.Other)
                    }
                    return
                }
                tracksById[track.id] = track
                pinnedNextId = track.id
                _state.value = st.copy(queue = action.queue, notice = "다음 순서로 재생합니다")
                withController { c ->
                    guarded("다음 순서에 넣지 못했습니다") {
                        val position = action.playerIndex.coerceIn(0, c.mediaItemCount)
                        c.addMediaItem(position, buildItem(track, video = st.videoMode && !track.isLocal))
                    }
                }
                // The pinned song is the first row behind the playing one: warm it now.
                prefetchAround(action.queue, st.index.coerceIn(0, (action.queue.size - 1).coerceAtLeast(0)))
                PlaybackLog.note("대기열", "다음 순서에 넣음 · ${track.title.take(24)}")
            }
            is QueueNext.Action.Move -> {
                tracksById[track.id] = track
                pinnedNextId = track.id
                val currentId = st.current?.id
                val newIndex = if (currentId == null) st.index else action.queue.indexOfFirst { it.id == currentId }.takeIf { it >= 0 } ?: st.index
                _state.value = st.copy(queue = action.queue, index = newIndex, notice = "대기열에서 다음 순서로 옮겼습니다")
                withController { c ->
                    guarded("다음 순서로 옮기지 못했습니다") {
                        if (action.playerFrom in 0 until c.mediaItemCount && action.playerTo in 0 until c.mediaItemCount) {
                            c.moveMediaItem(action.playerFrom, action.playerTo)
                        }
                    }
                }
                prefetchAround(action.queue, newIndex)
                PlaybackLog.note("대기열", "다음 순서로 이동 · ${track.title.take(24)}")
            }
        }
    }

    fun enqueue(track: Track) {        if (!QueuePlan.isPlayable(track)) {
            _state.value = _state.value.copy(notice = "이 곡은 아직 재생할 수 있는 음원을 찾지 못했습니다")
            return
        }
        tracksById[track.id] = track
        withController { c -> guarded("대기열에 넣지 못했습니다") { c.addMediaItem(buildItem(track, video = false)) } }
        val st = _state.value
        if (st.queue.none { it.id == track.id }) {
            _state.value = st.copy(queue = st.queue + track)
        }
    }

    /**
     * Adds items behind what is playing without touching it. The watch screen uses this for
     * YouTube's related videos: the tapped video keeps playing and the recommendations
     * become the queue, so "next" and automatic advance carry on with them.
     */
    fun appendQueue(list: List<Track>) {
        val st = _state.value
        val known = st.queue.mapTo(HashSet()) { it.id }
        val knownSongs = st.queue.mapTo(HashSet()) { QueuePlan.songKey(it) }
        val add = list.filter { it.id.isNotBlank() && it.id !in known && QueuePlan.isPlayable(it) }
            .filter { QueuePlan.songKey(it) !in knownSongs }
            .distinctBy { QueuePlan.songKey(it) }
        if (add.isEmpty()) return
        add.forEach { tracksById[it.id] = it }
        withController { c ->
            guarded("추천을 대기열에 넣지 못했습니다") {
                val existing = (0 until c.mediaItemCount)
                    .mapTo(HashSet()) { c.getMediaItemAt(it).mediaId }
                val items = add.filter { it.id !in existing }
                    .map { buildItem(it, video = st.videoMode && !it.isLocal) }
                if (items.isNotEmpty()) c.addMediaItems(items)
            }
        }
        _state.value = _state.value.copy(queue = _state.value.queue + add)
    }

    fun playSingle(
        context: Context,
        track: Track,
        video: Boolean = false,
        source: ListenSource = ListenSource.Other
    ) {
        play(context, listOf(track), 0, if (video) "YouTube" else "", if (video) 0 else null, source = source)
    }

    /** A pause is a short fade: the music lets go instead of stopping dead (v2.5.0). */
    private var fadeJob: Job? = null

    /** The volume a fade starts from, restored the moment the music continues. */
    private var lastVolume: Float = 1f

    /**
     * Stops a pause that is still fading out and puts the player's volume back where it was.
     *
     * A fade owns the controller's volume for half a second. Anything that starts or resumes
     * a song in that window - a tap on another song, a widget key, a restore - has to take
     * the volume back, or the song it started plays at the fading volume or is paused by the
     * fade's own last step (v2.8.0).
     */
    private fun releaseFade() {
        fadeJob?.cancel()
        fadeJob = null
        val c = controller ?: return
        runCatching { c.volume = sanitizeVolume(lastVolume, 1f) }
    }

    /**
     * A volume the player will accept: NaN and anything outside 0..1 are dropped here
     * rather than handed to MediaController, which throws on them (v2.6.0).
     */
    fun sanitizeVolume(value: Float, fallback: Float = lastVolume): Float {
        val f = if (fallback.isNaN()) 1f else fallback.coerceIn(0f, 1f)
        if (value.isNaN()) return f
        return value.coerceIn(0f, 1f)
    }

    /**
     * The play/pause key.
     *
     * A pause fades half a second first. Every step is guarded and re-checks that it is
     * still the same controller: the service can unbind mid-fade (the app went away, the
     * device moved), and a set on a released controller used to close the app from a key
     * press. If no controller has connected yet the key waits for it instead of doing
     * nothing, so the first tap after a cold start is never swallowed (v2.6.0).
     */
    /**
     * Stops the queue for a profile switch (v2.15.0; hardened in v2.15.1).
     *
     * The song, the queue and the playhead belong to the listener who was using the app: a
     * player carrying them into another profile would count the listen there and show that
     * profile's bar with music it never chose. The leaving profile's session is written to
     * ITS own session file first (so switching back finds its queue again), then the player
     * is stopped, the timeline, jobs, lookups and every in-memory row are dropped and the
     * state is a fresh [PlayerState]. Nothing of the old profile's queue, track map,
     * retries or radio lookups survives the switch.
     */
    fun stopForProfileSwitch(context: Context) {
        // The active profile is still the one that is leaving at this moment (the caller
        // switches it after this call), so this lands in the leaving profile's own file.
        runCatching { persistSession() }
        refillJob?.cancel()
        refillJob = null
        pendingRequest = null
        pendingJob?.cancel()
        pendingJob = null
        pinnedNextId = null
        playGeneration = PlayRequestGate.nextGeneration(playGeneration)
        radioJob?.cancel()
        radioJob = null
        recoveryJob?.cancel()
        recoveryJob = null
        gapJob?.cancel()
        gapJob = null
        fadeJob?.cancel()
        fadeJob = null
        pendingAutoPlay = false
        pressCount++
        runCatching { controller?.stop() }
        runCatching { controller?.clearMediaItems() }
        runCatching { exo?.stop() }
        runCatching { exo?.clearMediaItems() }
        lastMediaId = null
        retried.clear()
        earlyEnds.clear()
        unstickTried.clear()
        stallTries.clear()
        stallSkips.clear()
        bufferingSkips.clear()
        radioAsked.clear()
        tracksById.clear()
        pendingStart = null
        pendingSeekMs = null
        savedPositionMs = 0L
        lastPositionMs = 0L
        consecutiveFailures = 0
        emptyRefills = 0
        endedAt = 0L
        lastErrorKey = null
        radioMode = false
        listMode = false
        currentSource = ListenSource.Other
        _state.value = PlayerState()
    }

    fun toggle() {
        // v1.1.6: the key acts on the song that is on screen, never blindly on whatever item
        // the player still holds. A pending song retries its lookup; a mismatch starts the
        // shown song; only when both agree is this an ordinary play/pause.
        val shownState = _state.value
        val shown = shownState.current
        val liveId = runCatching { controller?.currentMediaItem?.mediaId }.getOrNull()
        val pending = activePending()
        when (PlayRequestGate.decidePlay(shown?.id, liveId, pending != null)) {
            PlayRequestGate.PlayDecision.RESUME_PENDING -> {
                pressAt = 0L
                pressPlaying = false
                pendingAutoPlay = false
                gapJob?.cancel()
                _state.value = shownState.copy(
                    buffering = true,
                    playing = true,
                    positionMs = PlayRequestGate.positionAfterSwitch(0L),
                    error = null,
                    notice = null
                )
                PlaybackLog.note("조작", "대기 중인 곡 다시 시작 · 요청 #${pending?.generation}")
                if (pendingJob?.isActive != true) retryPending()
                return
            }
            PlayRequestGate.PlayDecision.START_DISPLAYED -> {
                val ctx = appContext
                if (shown == null || ctx == null) return
                if (!QueuePlan.isPlayable(shown)) {
                    _state.value = shownState.copy(
                        buffering = false,
                        playing = false,
                        notice = "재생할 음원을 찾지 못했습니다"
                    )
                    return
                }
                val queue = shownState.queue.ifEmpty { listOf(shown) }
                val row = shownState.queue.indexOfFirst { it.id == shown.id }
                val index = (if (row >= 0) row else shownState.index).coerceIn(0, queue.lastIndex)
                PlaybackLog.note("조작", "화면의 곡으로 시작 · ${shown.title.take(24)}")
                pressCount++
                play(ctx, queue, index, shownState.queueTitle, radio = radioMode, source = currentSource)
                return
            }
            PlayRequestGate.PlayDecision.TOGGLE -> Unit
        }
        pressCount++
        pendingAutoPlay = false
        gapJob?.cancel()
        val c = controller
        // Nothing in the player itself: on a cold process the song on the bar lives in the
        // app's state only, and a play on an empty player does nothing at all. The key
        // starts that song here instead of being swallowed (v2.9.1).
        if (c == null || runCatching { c.mediaItemCount }.getOrDefault(0) == 0) {
            val ctx = appContext
            if (ctx != null && resumeFromState(ctx)) return
            withController { player ->
                guarded("재생 상태를 바꾸지 못했습니다") {
                    if (player.isPlaying) player.pause() else player.play()
                }
            }
            return
        }
        val playing = runCatching { c.isPlaying }.getOrDefault(false)
        // The key answers on the frame it is pressed: the state is written first, so the
        // icon, the bar and the notification change at once and the player follows. The
        // 480ms volume fade that used to sit in front of `pause()` made every pause feel
        // like a slow app - the listener's report of v2.13.0 - and the fade is gone: a
        // pause is now the press itself.
        pressAt = android.os.SystemClock.elapsedRealtime()
        pressPlaying = !playing
        fadeJob?.cancel()
        _state.value = _state.value.copy(playing = !playing, buffering = false, error = null)
        if (playing) {
            runCatching { lastVolume = sanitizeVolume(c.volume, lastVolume) }
            withController { player ->
                guarded("재생 상태를 바꾸지 못했습니다") {
                    runCatching { player.volume = sanitizeVolume(lastVolume) }
                    player.pause()
                }
            }
        } else {
            runCatching { c.volume = sanitizeVolume(lastVolume) }
            withController { player ->
                guarded("재생 상태를 바꾸지 못했습니다") {
                    // The queue played to its end and nothing followed it. `play()` alone
                    // starts nothing on an ended player, which is the play key that "did
                    // nothing" after the music stopped. The bar still names a song, so the
                    // key starts that row again (v2.9.2).
                    if (player.playbackState == Player.STATE_ENDED) {
                        val st = _state.value
                        if (st.queue.isNotEmpty()) {
                            val row = st.index.coerceIn(0, st.queue.size - 1)
                            PlaybackLog.note("재생", "끝난 대기열 다시 시작 · ${st.queue[row].title.take(24)}")
                            reloadQueueAt(row, "재생 키")
                            return@guarded
                        }
                    }
                    // A player that stopped on an error is idle: `play()` alone does nothing
                    // there, which is the button that "did not work" after a stream died.
                    // Preparing the same item again asks the resolver for a fresh url, and
                    // gives that song its one retry back.
                    if (player.playbackState == Player.STATE_IDLE ||
                        player.playerError != null
                    ) {
                        player.currentMediaItem?.mediaId?.let {
                            StreamResolver.invalidate(it)
                            retried.remove(it)
                            consecutiveFailures = 0
                        }
                        player.prepare()
                    }
                    player.play()
                }
            }
        }
    }

    /** The player's own volume, 0..1, from the audio sheet's 음량 설정. */
    fun volume(): Float = sanitizeVolume(
        runCatching { controller?.volume ?: lastVolume }.getOrDefault(lastVolume),
        1f
    )

    fun setVolume(value: Float) {
        val v = sanitizeVolume(value, lastVolume)
        lastVolume = v
        runCatching { controller?.volume = v }
        appContext?.let { ctx ->
            runCatching { com.velomusic.app.data.SettingsStore.get(ctx).playerVolume = v }
        }
    }

    fun playPause(context: Context) {
        // v1.1.6: a pending song whose stream is being looked up is answered by [toggle]
        // itself (it retries/resumes that song and never touches the previous one).
        if (activePending() != null) {
            toggle()
            return
        }
        // A cold process has no queue at all: the session on disk is read back first, so the
        // mini player's key resumes the song where it was left instead of doing nothing.
        restoreSession(context)
        // The state carrying the song is not the player holding it. After the app was
        // closed and opened again (or its process was killed) the controller connects to a
        // service with no media item, and every play/pause on that empty player is a no-op -
        // the key that "did nothing" on the bar the app opened on (v2.9.1). The saved queue
        // is laid into the player and started from where it was left.
        if (controller == null || liveItems() == 0) {
            if (resumeFromState(context)) return
        }
        toggle()
    }

    /**
     * Velo Maps navigation's `velomusic://play` (v2.15.6): start playing without toggling a song
     * that is already playing. A cold process reads the saved session back first.
     */
    fun playOrResume(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (activePending() != null) {
            toggle()
            return
        }
        restoreSession(ctx)
        val c = controller
        val live = runCatching { c?.mediaItemCount ?: 0 }.getOrDefault(0)
        if (c == null || live == 0) {
            if (resumeFromState(ctx)) return
        }
        val playing = runCatching { c?.isPlaying == true }.getOrDefault(false) || _state.value.playing
        if (!playing) toggle()
    }

    /** How many songs the player itself holds right now, 0 while it holds none. */
    private fun liveItems(): Int =
        runCatching { controller?.mediaItemCount ?: 0 }.getOrDefault(0)

    /**
     * Starts the song the bar is showing, from the app's own state.
     *
     * This is the one way back from a restored session: the queue, the row and the playhead
     * live in the state (and on disk), and the player is empty until they are handed to it.
     * Returns false when there is no song to start.
     */
    private fun resumeFromState(context: Context): Boolean {
        val st = _state.value
        val point = SessionResume.point(
            current = st.current,
            queue = st.queue,
            index = st.index,
            positionMs = savedPositionMs.takeIf { it > 0L } ?: st.positionMs
        ) ?: return false
        savedPositionMs = 0L
        play(context, point.queue, point.index, st.queueTitle, startPositionMs = point.positionMs)
        return true
    }

    fun next() {
        // v1.1.6: while a pending song is being looked up the old player is not moved.
        if (activePending() != null) return
        pressCount++
        gapJob?.cancel()
        withController { c ->
            guarded("다음 곡으로 넘어가지 못했습니다") {
                // "다음 순서로 재생" pinned a song behind the current one: the key goes to it,
                // even in shuffle mode where ExoPlayer's own next follows the shuffle order.
                val pin = pinnedNextId
                if (pin != null) {
                    val ids = (0 until runCatching { c.mediaItemCount }.getOrDefault(0)).mapNotNull { i ->
                        runCatching { c.getMediaItemAt(i).mediaId }.getOrNull()
                    }
                    val target = QueueNext.pinnedIndex(ids, c.currentMediaItemIndex, pin)
                    pinnedNextId = null
                    if (target != null) {
                        c.seekTo(target, 0)
                        c.play()
                        PlaybackLog.note("조작", "다음 순서로 재생 · ${_state.value.queue.getOrNull(_state.value.index)?.title?.take(22).orEmpty()}")
                        return@guarded
                    }
                }
                if (c.hasNextMediaItem()) c.seekToNextMediaItem()
                else if (c.repeatMode == Player.REPEAT_MODE_ALL && c.mediaItemCount > 0) c.seekTo(0, 0)
            }
        }
    }

    fun previous() {
        if (activePending() != null) return
        pressCount++
        gapJob?.cancel()
        withController { c ->
            guarded("이전 곡으로 돌아가지 못했습니다") {
                if (c.currentPosition > 4000) c.seekTo(0)
                else if (c.hasPreviousMediaItem()) c.seekToPreviousMediaItem()
                else c.seekTo(0)
            }
        }
    }

    // ------------------------------------------------------------------
    // v2.4.0: the last session, and the widgets' keys
    // ------------------------------------------------------------------

    /** Where the song had got to when the session was read back from disk. */
    @Volatile private var savedPositionMs: Long = 0L
    private var sessionJob: Job? = null

    /**
     * Starts (or stops) the session writer for the app's current state (v2.15.8).
     *
     * Whether the loop runs is [maybeStartSessionTicker]'s decision: on screen, or while a
     * song is playing in the background. It is no longer an always-on four-second rewrite of
     * the whole queue file for the life of the process.
     */
    fun startSession(context: Context) {
        appContext = context.applicationContext
        if (appContext == null) return
        maybeStartSessionTicker()
    }

    /** Writes what is playing, the queue and the playhead, for the next launch. */
    fun persistSession() {
        val ctx = appContext ?: return
        val st = _state.value
        val current = st.current ?: return
        val queue = st.queue.ifEmpty { listOf(current) }
        val index = st.index.coerceIn(0, queue.lastIndex)
        val position = runCatching { controller?.currentPosition ?: st.positionMs }
            .getOrDefault(st.positionMs)
            .coerceAtLeast(0L)
        SessionStore.save(
            ctx,
            SavedSession(
                queue = queue,
                index = index,
                positionMs = position,
                playing = st.playing,
                queueTitle = st.queueTitle,
                savedAt = System.currentTimeMillis()
            )
        )
        lastSessionKey = sessionKey(st, position)
    }

    /** The fields a rewrite would change; the timestamp alone never justifies a write. */
    private fun sessionKey(st: PlayerState, positionMs: Long): String =
        (st.current?.id ?: "") + "|" + st.index + "|" + st.playing + "|" +
            (positionMs / 1000L) + "|" + st.queue.size + "|" + st.queueTitle

    /** The loop's own write: only when the song, row, play state or second changed. */
    fun persistSessionIfChanged() {
        val st = _state.value
        val current = st.current ?: return
        val position = runCatching { controller?.currentPosition ?: st.positionMs }
            .getOrDefault(st.positionMs)
            .coerceAtLeast(0L)
        if (sessionKey(st, position) == lastSessionKey) return
        persistSessionFromSnapshot(st, current, position)
    }

    private fun persistSessionFromSnapshot(st: PlayerState, current: Track, position: Long) {
        val ctx = appContext ?: return
        val queue = st.queue.ifEmpty { listOf(current) }
        val index = st.index.coerceIn(0, queue.lastIndex)
        SessionStore.save(
            ctx,
            SavedSession(
                queue = queue,
                index = index,
                positionMs = position,
                playing = st.playing,
                queueTitle = st.queueTitle,
                savedAt = System.currentTimeMillis()
            )
        )
        lastSessionKey = sessionKey(st, position)
    }

    /**
     * Reads the session that was left behind into the app's state, when this process has no
     * player of its own.
     *
     * Nothing is started by this: the mini player appears with the song and its place, and
     * the play key resumes it there. A live service is never overwritten with an older file.
     */
    fun restoreSession(context: Context): PlayerState {
        appContext = context.applicationContext
        val ctx = appContext ?: return _state.value
        startSession(ctx)
        if (_state.value.current != null) return _state.value
        val live = runCatching { controller?.mediaItemCount ?: 0 }.getOrDefault(0)
        if (live > 0) return _state.value
        // Read on the start-up thread when it got there first (v2.14.4): this runs from the
        // shell's composition, and the file used to be parsed there.
        val saved = SessionStore.take(ctx) ?: return _state.value
        val track = saved.current ?: return _state.value
        saved.queue.forEach { tracksById[it.id] = it }
        savedPositionMs = saved.positionMs
        _state.value = _state.value.copy(
            queue = saved.queue,
            index = saved.index,
            current = track,
            queueTitle = saved.queueTitle,
            playing = false,
            buffering = false,
            positionMs = saved.positionMs,
            durationMs = (track.durationSec * 1000L).takeIf { it > 0L } ?: _state.value.durationMs,
            error = null,
            notice = null
        )
        return _state.value
    }

    /**
     * A key pressed on a widget, with no app on screen.
     *
     * The widgets exist to control the music, not to open a screen: a press lands here
     * through a broadcast, and this runs it through the same player the notice bar and the
     * player itself use. A cold process first reads the session back, so "play" on a widget
     * after the app was closed starts the song that was left playing instead of doing nothing.
     */
    fun widgetCommand(context: Context, command: WidgetCommand) {
        val ctx = context.applicationContext
        appContext = ctx
        startSession(ctx)
        if (_state.value.current == null) restoreSession(ctx)
        val st = _state.value
        val current = st.current ?: return
        val live = runCatching { controller?.mediaItemCount ?: 0 }.getOrDefault(0)
        when (command) {
            WidgetCommand.TOGGLE -> {
                if (activePending() != null) {
                    // The screen holds a pending song: the key answers it, never the old item.
                    toggle()
                } else if (controller != null && live > 0) {
                    toggle()
                } else {
                    val resumeAt = savedPositionMs
                    savedPositionMs = 0L
                    play(ctx, st.queue.ifEmpty { listOf(current) }, st.index, st.queueTitle, startPositionMs = resumeAt)
                }
            }
            WidgetCommand.NEXT -> {
                if (controller != null && live > 0) {
                    next()
                } else {
                    val queue = st.queue.ifEmpty { listOf(current) }
                    val index = if (queue.size > 1) (st.index + 1) % queue.size else 0
                    play(ctx, queue, index, st.queueTitle)
                }
            }
            WidgetCommand.PREVIOUS -> {
                if (controller != null && live > 0) {
                    previous()
                } else {
                    val queue = st.queue.ifEmpty { listOf(current) }
                    val index = if (queue.size > 1) (st.index - 1 + queue.size) % queue.size else 0
                    play(ctx, queue, index, st.queueTitle)
                }
            }
            WidgetCommand.LIKE -> {
                runCatching { LibraryStore.get(ctx).toggleFavorite(current) }
            }
        }
    }

    /** A widget's own list (today's mix, a recent song) started without opening the app. */
    fun widgetPlay(context: Context, list: List<Track>, title: String) {
        widgetPlayAt(context, list, 0, title)
    }

    /** The same, from a named row of the list the widget showed. */
    fun widgetPlayAt(context: Context, list: List<Track>, index: Int, title: String) {
        if (list.isEmpty()) return
        val ctx = context.applicationContext
        appContext = ctx
        startSession(ctx)
        play(ctx, list, index.coerceIn(0, list.lastIndex), title, source = ListenSource.Library)
    }

    /** [queueIndex] is the row on screen, not the index in the player timeline. */
    fun seekTo(queueIndex: Int) {
        val st = _state.value
        val track = st.queue.getOrNull(queueIndex) ?: return
        if (!QueuePlan.isPlayable(track)) {
            _state.value = st.copy(notice = "이 곡은 아직 재생할 수 있는 음원을 찾지 못했습니다")
            return
        }
        val position = QueuePlan.playerPositionOf(st.queue, queueIndex)
        withController { c ->
            if (position in 0 until c.mediaItemCount) {
                guarded("그 곡으로 이동하지 못했습니다") {
                    c.seekTo(position, 0)
                    c.play()
                }
            }
        }
    }

    /**
     * Moves the queue to a song by its id, for a key pressed on another device.
     *
     * The other device can only know this device's queue as it was published, and the queue
     * moves on by itself while nobody presses anything. The id is the one thing both sides
     * agree on, so it is looked up in the queue as it is now; the published row number is
     * used only when the song has already left the queue (it was skipped, or a new
     * recommendation replaced it).
     */
    fun jumpTo(trackId: String, publishedIndex: Int = -1) {
        val st = _state.value
        val byId = trackId.takeIf { it.isNotBlank() }
            ?.let { id -> st.queue.indexOfFirst { it.id == id } } ?: -1
        val row = when {
            byId >= 0 -> byId
            publishedIndex in st.queue.indices -> publishedIndex
            else -> -1
        }
        if (row < 0) {
            _state.value = st.copy(notice = "다른 기기에서 고른 곡이 지금 대기열에 없습니다")
            return
        }
        seekTo(row)
    }

    fun seekToPosition(ms: Long) {
        // v1.1.6: never seek the previous song while the screen shows a pending one.
        val liveId = runCatching { controller?.currentMediaItem?.mediaId }.getOrNull()
        if (PlayRequestGate.useStatePosition(_state.value.current?.id, liveId, activePending() != null)) return
        val target = ms.coerceAtLeast(0L)
        lastSeekAt = android.os.SystemClock.elapsedRealtime()
        withController { c ->
            // A seek only moves the playhead: it never calls play() or pause(), so a tap on
            // the words of a song that is still starting cannot stop it. While the item is
            // not prepared yet (no media item, unknown length) the position is kept and
            // applied as soon as the player is READY.
            val count = runCatching { c.mediaItemCount }.getOrDefault(0)
            if (count <= 0) {
                pendingSeekMs = target
                return@withController
            }
            guarded("그 위치로 이동하지 못했습니다") {
                val duration = runCatching { c.duration }.getOrDefault(C.TIME_UNSET)
                val limit = if (duration > 0 && duration != C.TIME_UNSET) {
                    (duration - 400L).coerceAtLeast(0L)
                } else target
                c.seekTo(target.coerceAtMost(limit))
            }
        }
    }

    fun cycleRepeat() {
        withController { c ->
            guarded("반복 모드를 바꾸지 못했습니다") {
                val next = when (c.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                c.repeatMode = next
            }
        }
    }

    fun toggleShuffle() {
        withController { c -> guarded("셔플을 바꾸지 못했습니다") { c.shuffleModeEnabled = !c.shuffleModeEnabled } }
    }

    /** The playhead of the song on screen (the state's own position while it is pending). */
    fun currentPosition(): Long {
        val st = _state.value
        val c = controller ?: return st.positionMs
        val liveId = runCatching { c.currentMediaItem?.mediaId }.getOrNull()
        // v1.1.6: while the player still holds another song its playhead is that song's
        // (0:13 / 2:58 leaking onto the pending song). The screen reads the state's own
        // position then - 0:00 for a pending song.
        if (PlayRequestGate.useStatePosition(st.current?.id, liveId, activePending() != null)) {
            return st.positionMs
        }
        return runCatching { c.currentPosition }.getOrDefault(0L)
    }

    fun currentTrack(): Track? = _state.value.current

    fun clearNotice() {
        _state.value = _state.value.copy(notice = null)
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    fun reportError(message: String) {
        _state.value = _state.value.copy(error = message)
    }

    fun setNotice(message: String) {
        _state.value = _state.value.copy(notice = message)
    }

    /**
     * What is playing now, so another feed can play in its place and hand it back.
     *
     * Loop is its own feed: it must not eat the queue the listener was listening to, and
     * closing it must put that song back where it was (v2.10.0). Everything the restart
     * needs is here - the rows, the row that was playing, the position, and whether it was
     * sounding at all.
     */
    data class ListeningSnapshot(
        val queue: List<Track>,
        val index: Int,
        val positionMs: Long,
        val title: String,
        val playing: Boolean,
        val radio: Boolean,
        val source: ListenSource
    )

    fun snapshot(): ListeningSnapshot? {
        val st = _state.value
        val track = st.current ?: return null
        if (st.queue.isEmpty()) return null
        // The position belongs to the item that is playing, not to a bar that was drawn.
        val at = runCatching {
            val c = controller ?: player
            c?.currentPosition
        }.getOrNull() ?: lastPositionMs
        return ListeningSnapshot(
            queue = st.queue,
            index = st.index.coerceIn(0, st.queue.lastIndex),
            positionMs = at.coerceAtLeast(0L),
            title = st.queueTitle,
            playing = st.playing,
            radio = radioMode,
            source = currentSource
        )
    }

    /**
     * Puts a remembered listen back exactly as it was: same song, same second, same silence.
     * The play keys are the listener's, so a song that was paused comes back paused.
     */
    fun resume(context: Context, snap: ListeningSnapshot, paused: Boolean = false) {
        if (snap.queue.isEmpty()) return
        play(
            context,
            snap.queue,
            snap.index.coerceIn(0, snap.queue.lastIndex),
            snap.title,
            radio = snap.radio,
            source = snap.source,
            startPositionMs = snap.positionMs,
            startPaused = paused || !snap.playing
        )
    }

    /** Switches the current item between audio only and video. */
    fun setVideoMode(context: Context, on: Boolean) {
        // The picture's quality follows the connection it is about to use (v2.10.0).
        if (on) StreamResolver.refreshNetwork(context)
        val c = controller ?: return
        val st = _state.value
        val track = st.current ?: return
        if (on) {
            if (track.isLocal) {
                _state.value = st.copy(notice = "저장한 오디오 파일에는 영상이 없습니다")
                return
            }
            if (!QueuePlan.isPlayable(track)) {
                _state.value = st.copy(notice = "이 영상은 아직 준비되지 않았습니다")
                return
            }
            val cached = StreamResolver.cached(track.id)
            if (cached == null) {
                _state.value = st.copy(buffering = true)
                scope.launch {
                    val data = runCatching {
                        kotlinx.coroutines.withContext(Dispatchers.IO) { StreamResolver.player(track.id, needVideo = true) }
                    }.getOrNull()
                    applyVideoMode(context, track, on, data != null && StreamResolver.canPlayVideo(data))
                }
                return
            }
            if (!StreamResolver.canPlayVideo(cached)) {
                _state.value = st.copy(notice = "이 영상은 화면 재생을 지원하지 않아 오디오로 재생합니다")
                return
            }
        } else {
            // Turning the picture off does not need a new stream: the muxed item that is
            // playing keeps going and only its video track is switched off. Replacing the
            // item here used to re-prepare at 0:00, which is what left the notification
            // spinning while the audio had already stopped.
            runCatching {
                c.trackSelectionParameters = c.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .build()
            }
            _state.value = st.copy(videoMode = false, buffering = false)
            return
        }
        applyVideoMode(context, track, on, true)
    }

    private fun applyVideoMode(context: Context, track: Track, on: Boolean, supported: Boolean) {
        val c = controller ?: return
        val st = _state.value
        if (!supported || !QueuePlan.isPlayable(track)) {
            _state.value = st.copy(buffering = false, notice = "이 영상은 화면 재생을 지원하지 않아 오디오로 재생합니다")
            return
        }
        val index = c.currentMediaItemIndex
        if (index !in 0 until c.mediaItemCount) {
            _state.value = st.copy(buffering = false)
            return
        }
        val position = c.currentPosition
        val wasPlaying = c.isPlaying
        val hadVideo = StreamResolver.isVideoHost(c.currentMediaItem?.localConfiguration?.uri?.host)
        if (hadVideo == on) {
            // Already the right variant: only the video track has to be switched.
            runCatching {
                c.trackSelectionParameters = c.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !on)
                    .build()
            }
            _state.value = _state.value.copy(videoMode = on, buffering = false)
            return
        }
        guarded("화면 모드를 바꾸지 못했습니다") {
            c.replaceMediaItem(index, buildItem(track, on))
            c.prepare()
            c.seekTo(index, position)
            if (wasPlaying) c.play()
        }
        _state.value = _state.value.copy(videoMode = on, buffering = true)
    }

    /**
     * Swaps a catalogue row for its playable version without touching what is playing.
     *
     * A row that was skipped by the timeline (it had no stream yet) is inserted at the
     * position it has among the playable rows; a row that was already playing is replaced
     * in place. Rows are resolved in list order, so the insert lands where the screen
     * shows the song.
     */
    fun replaceTrack(oldId: String, track: Track) {
        tracksById[track.id] = track
        val st = _state.value
        val pos = st.queue.indexOfFirst { it.id == oldId }
        if (pos < 0) return
        val wasPlayable = QueuePlan.isPlayable(st.queue[pos])
        val wasCurrent = st.current?.id == oldId
        val nextQueue = st.queue.toMutableList().also { it[pos] = track }
        val nextCurrent = if (wasCurrent) track else st.current
        _state.value = st.copy(queue = nextQueue, current = nextCurrent)
        if (oldId == track.id) return
        // v2.15.7: the row that is playing is never rebuilt (a rebuilt item is re-prepared
        // and its sound cuts). The row waiting right behind it is left alone as well while
        // it is the one about to play; it plays as it is and the match is stored for the
        // next time.
        if (wasCurrent) return
        val liveId = runCatching { player?.currentMediaItem?.mediaId ?: controller?.currentMediaItem?.mediaId }
            .getOrNull()
        val liveIndex = runCatching { controller?.currentMediaItemIndex }.getOrDefault(-1)
        withController { c ->
            guarded("다음 곡을 준비하지 못했습니다") {
                if (wasPlayable) {
                    for (i in 0 until c.mediaItemCount) {
                        if (c.getMediaItemAt(i).mediaId == oldId &&
                            i != c.currentMediaItemIndex && oldId != liveId && i != liveIndex
                        ) {
                            c.replaceMediaItem(i, buildItem(track, video = st.videoMode && !track.isLocal))
                        }
                    }
                } else if (QueuePlan.isPlayable(track)) {
                    val at = QueuePlan.playerPositionOf(nextQueue, pos).coerceIn(0, c.mediaItemCount)
                    c.addMediaItems(at, listOf(buildItem(track, video = st.videoMode && !track.isLocal)))
                }
            }
        }
    }

    fun removeFromQueue(trackId: String) {
        val st = _state.value
        val pos = st.queue.indexOfFirst { it.id == trackId }
        if (pos < 0) return
        // The song that is playing is not a row the queue may take away: a swipe on it
        // would stop the music with nothing to carry on from (v2.9.0).
        if (st.current?.id == trackId) {
            _state.value = st.copy(notice = "재생 중인 곡은 대기열에서 뺄 수 없습니다")
            return
        }
        val wasPlayable = QueuePlan.isPlayable(st.queue[pos])
        val q = st.queue.filterNot { it.id == trackId }
        _state.value = st.copy(queue = q)
        if (!wasPlayable) return
        withController { c ->
            guarded("대기열에서 빼지 못했습니다") {
                var idx = -1
                for (i in 0 until c.mediaItemCount) {
                    if (c.getMediaItemAt(i).mediaId == trackId) { idx = i; break }
                }
                if (idx >= 0) c.removeMediaItem(idx)
            }
        }
    }

    /**
     * Moves a row of the app's queue, as the listener dragged it.
     *
     * The app's queue holds catalogue rows that the player timeline skipped, so the move
     * is done on the app's list and mirrors onto the player's own positions; the playing
     * song keeps playing and its index is corrected when it moved.
     */
    fun moveQueueItem(from: Int, to: Int) {
        val st = _state.value
        if (from == to || from !in st.queue.indices || to !in st.queue.indices) return
        val next = QueuePolicy.moved(st.queue, from, to)
        val currentId = st.current?.id
        val newIndex = if (currentId == null) st.index else next.indexOfFirst { it.id == currentId }
        _state.value = st.copy(
            queue = next,
            index = if (newIndex >= 0) newIndex else st.index
        )
        val a = QueuePlan.playerPositionOf(st.queue, from)
        val b = QueuePlan.playerPositionOf(st.queue, to)
        withController { c ->
            if (a in 0 until c.mediaItemCount && b in 0 until c.mediaItemCount) {
                guarded("대기열 순서를 바꾸지 못했습니다") { c.moveMediaItem(a, b) }
            }
        }
    }

    fun moveInQueue(from: Int, to: Int) {
        withController { c ->
            if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) {
                c.moveMediaItem(from, to)
            }
        }
    }

    // ------------------------------------------------------------------
    // Media items
    // ------------------------------------------------------------------

    fun buildItem(track: Track, video: Boolean): MediaItem {
        // A catalogue id can never become a stream uri: the item would ask YouTube for a
        // video called "itunes:1234". Callers hand over playable rows only; this is the
        // last line of defence.
        val uri: Uri = if (track.isLocal) {
            // A local row is either a file this app saved (a plain path) or a song the device
            // already holds, whose address is a `content://` media uri. Both play as they
            // are: the content one is read through the system's media provider, never through
            // the app's stream resolver (v2.3.0).
            val path = track.localPath.orEmpty()
            if (path.startsWith("content://")) Uri.parse(path) else Uri.parse("file://$path")
        } else if (!QueuePlan.isPlayable(track)) {
            Uri.EMPTY
        } else if (video && canShowVideo(track)) {
            // A muxed stream when YouTube has one, otherwise the picture half that the media
            // source merges with the audio (see VeloMediaSourceFactory).
            Uri.parse(StreamResolver.videoPlaybackUri(track.id))
        } else {
            // Sound only - and the answer for a song whose upload has no picture at all. A
            // video item asked to be shown for an audio upload failed to open, which is one
            // of the ways Loop's page stayed black (v2.10.0).
            Uri.parse(StreamResolver.audioUri(track.id))
        }
        // Never hand the media session a list-sized still: One UI stretches the
        // notification background from this image, and a 60px `w60` thumbnail looks
        // broken there. The sharp url and, when already downloaded and small enough, the
        // bitmap itself go into the metadata. A cover over the binder limit is dropped
        // (the url stays): a large byte array in a session call is a
        // TransactionTooLargeException, which is exactly the intermittent crash that used
        // to hit the app a moment after a song started.
        val highRes = ArtworkCache.highRes(track.thumbnail)
        val artworkBytes = ArtworkCache.sessionArtwork(track.thumbnail)
        val metadata = runCatching {
            MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .setAlbumTitle(track.album)
                // Everything the app needs to reconstruct this row after a restart, so a fresh
                // controller can show the real current song instead of the last one on screen.
                .setExtras(PlaybackRestore.extrasOf(track))
                .setDurationMs(if (track.durationSec > 0) track.durationSec * 1000 else null)
                .setArtworkUri(highRes?.let { Uri.parse(it) } ?: track.thumbnail?.let { Uri.parse(it) })
                .apply {
                    if (artworkBytes != null) {
                        setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    }
                }
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .build()
        }.getOrElse {
            // A metadata that cannot be built must not take the play command with it: the
            // title and the stream url are enough to play.
            MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .build()
        }
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }

    /**
     * Whether this upload can really be shown on screen.
     *
     * An official audio upload is often the sound of a record with a still cover, and some
     * of them carry no picture stream at all. Asking such an item to play as video failed to
     * open and left the page black; when the player answer is already in hand, the item is
     * built as sound instead. An answer that is not in hand yet keeps the video form, which
     * is what the resolver was built for.
     */
    private fun canShowVideo(track: Track): Boolean =
        StreamResolver.cached(track.id)?.let { StreamResolver.canPlayVideo(it) } ?: true

    /**
     * Puts a waiting song's finished cover into its item - never the playing one.
     *
     * The session's metadata crosses to SystemUI (the notification, the lock screen and
     * Samsung's Now Bar) as it is set. A cover that arrives before the song starts is
     * written into its waiting item: replacing an item that is not current leaves the sound
     * of the current song alone.
     *
     * v2.15.1 - the background "1 second" cut: the playing item must never be replaced.
     * Replacing the current item makes ExoPlayer prepare its source again. The v2.10.0 guard
     * only skipped it while `isPlaying` was true, but at an automatic transition in the
     * background the event arrives while the new item is still BUFFERING (isPlaying is
     * false for a moment) - so the cover replace went through, and the first second of the
     * new song cut in and out. The current item is now skipped unconditionally; its cover
     * was attached earlier, while it was still waiting ([pushArtworkAhead], [prefetchAround]).
     */
    private fun pushArtwork(track: Track) {
        val c = controller ?: return
        val count = runCatching { c.mediaItemCount }.getOrDefault(0)
        if (count <= 0) return
        val current = runCatching { c.currentMediaItemIndex }.getOrDefault(-1)
        val at = (0 until count).firstOrNull {
            runCatching { c.getMediaItemAt(it).mediaId }.getOrNull() == track.id
        } ?: return
        if (at == current) return
        val item = runCatching { c.getMediaItemAt(at) }.getOrNull() ?: return
        // An item that is served as two merged halves is re-prepared on a replace; its
        // picture half already carries the cover, and a picture does not need one.
        if (StreamResolver.isVideoHost(item.localConfiguration?.uri?.host)) return
        if (item.mediaMetadata.artworkData != null) return
        ArtworkCache.request(track.thumbnail) { art -> attachArtwork(track.id, art) }
    }

    /** Writes a finished cover into a waiting item of the timeline (never the playing one). */
    private fun attachArtwork(trackId: String, art: ByteArray) {
        val c = controller ?: return
        val count = runCatching { c.mediaItemCount }.getOrDefault(0)
        if (count <= 0) return
        val current = runCatching { c.currentMediaItemIndex }.getOrDefault(-1)
        val at = (0 until count).firstOrNull {
            runCatching { c.getMediaItemAt(it).mediaId }.getOrNull() == trackId
        } ?: return
        if (at == current) return
        // v2.15.7: never rebuild the item that is about to start. Replacing a media item
        // makes ExoPlayer prepare it again, and done on the eve of a transition that
        // re-prepare was heard as the first second of the next song cutting out - the same
        // cut v2.15.1 closed for the playing item. Artwork that arrives this late is left
        // out; the item already carries its artwork url for the notification to load.
        val live = player ?: c
        val position = runCatching { live.currentPosition }.getOrDefault(0L)
        val duration = runCatching { live.duration }.getOrDefault(C.TIME_UNSET)
        if (at == current + 1 && TrackGap.nearEnd(position, duration)) return
        val item = runCatching { c.getMediaItemAt(at) }.getOrNull() ?: return
        if (StreamResolver.isVideoHost(item.localConfiguration?.uri?.host)) return
        if (item.mediaMetadata.artworkData != null) return
        val meta = runCatching {
            item.mediaMetadata.buildUpon()
                .setArtworkData(art, androidx.media3.common.MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
        }.getOrNull() ?: return
        runCatching { c.replaceMediaItem(at, item.buildUpon().setMediaMetadata(meta).build()) }
    }

    /**
     * Puts the cover into the songs waiting behind the one that is playing.
     *
     * Called when a song becomes current: the next two songs of the app's queue and the
     * next two items of the player's own timeline are asked for their finished cover while
     * they are still waiting. By the time one of them starts it already carries the
     * artwork the notification and the Now Bar draw, so nothing has to be replaced under
     * the sound (v2.15.1).
     */
    private fun pushArtworkAhead() {
        val st = _state.value
        runCatching {
            QueuePlan.visibleUpcoming(st.queue, st.index, 2).forEach { (_, next) -> pushArtwork(next) }
        }
        val c = controller ?: return
        val current = runCatching { c.currentMediaItemIndex }.getOrDefault(-1)
        val count = runCatching { c.mediaItemCount }.getOrDefault(0)
        for (offset in 1..2) {
            val at = current + offset
            if (at !in 0 until count) break
            val item = runCatching { c.getMediaItemAt(at) }.getOrNull() ?: continue
            val next = item.mediaId?.let { tracksById[it] } ?: continue
            runCatching { pushArtwork(next) }
        }
    }

    private fun prefetchAround(list: List<Track>, index: Int) {
        // The songs behind the one that is playing, not only one (v2.9.3) and not only four
        // (v2.11.0): the queue is thirty deep now, and its rows are matched, given a stream
        // url and a first chunk while the current song still plays, one row at a time on a
        // quiet thread. The first few rows are asked for quickly; the rest follow slowly, so
        // the walk never looks like a burst of requests to YouTube and never eats a data
        // plan whole. A chart or a search answer is mostly catalogue rows still waiting for
        // their stream, so a single playable row was usually not found and the queue was
        // never warmed at all.
        val ctx = appContext ?: return
        val rows = Prefetch.upcoming(list, index, PREFETCH_QUEUE)
        if (rows.isEmpty()) return
        // The cover of a waiting song is written into its item as soon as it is in memory,
        // so the song starts with its artwork already in place (v2.15.1).
        rows.forEach { row ->
            runCatching {
                ArtworkCache.request(row.thumbnail) { art -> runCatching { attachArtwork(row.id, art) } }
            }
        }
        Prefetch.warmQueue(ctx, rows, resolve = resolveTrack)
    }

    /** How many rows behind the playing song are warmed in the background (v1.1.4: 15 → 20,
     *  the Wi-Fi queue prefetch window; mobile data still stops after 1–2 in PrefetchPolicy). */
    private val PREFETCH_QUEUE = 20

    /** Warms a shelf the listener is about to tap, for a first play that starts at once. */
    fun prefetchRows(context: Context, rows: List<Track>) {
        val warm = Prefetch.firstRows(rows)
        if (warm.isEmpty()) return
        Prefetch.warm(context, warm, resolve = resolveTrack)
    }

    /** The same, a moment after the first screen: it must not race the home's own loading. */
    fun prefetchLater(context: Context, rows: List<Track>) {
        val warm = Prefetch.firstRows(rows)
        if (warm.isEmpty()) return
        Prefetch.warmLater(context, warm, 1_200L, resolveTrack)
    }

    /**
     * The first play after a launch (v2.9.3): the song the bar is showing and the two after
     * it are looked up and warmed, so the tap makes sound instead of waiting for YouTube.
     */
    /** How long a warm-up of the first play is reused across Activity recreation (v2.14.9). */
    private const val WARM_FIRST_PLAY_MS = 60_000L
    private var lastWarmPlayAt = 0L

    fun warmFirstPlay(context: Context) {
        val st = _state.value
        val current = st.current ?: return
        // A recreated Activity calls this again a moment after the last call; the streams
        // warmed a minute ago are still warm, so the lookup and prefetch are not repeated.
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastWarmPlayAt != 0L && now - lastWarmPlayAt < WARM_FIRST_PLAY_MS) return
        lastWarmPlayAt = now
        val rows = (listOf(current) + Prefetch.upcoming(st.queue, st.index, 2))
            .distinctBy { it.id }
        Prefetch.warmLater(context, rows, 500L, resolveTrack)
    }

    /**
     * A screen is back in front (v2.9.3). Reads the player again and carries out a play that
     * had to wait while the app was in the background.
     */
    fun onForeground(context: Context) {
        refreshNow()
        // The loops that were off while the app was away come back for the foreground (v2.15.8).
        syncLoops()
        startSession(context)
        val pending = pendingStart ?: return
        pendingStart = null
        PlaybackLog.note("재개", StartGate.deferredLine(pending.rows.getOrNull(pending.index)?.title.orEmpty(), "앱 복귀"))
        play(context, pending.rows, pending.index, pending.title, pending.videoItemIndex, pending.radio, pending.source, musicVideo = pending.musicVideo)
    }

    /**
     * v2.15.8: the app went to the background. Anything that only mattered while a screen was
     * visible stops now; a song that keeps playing in the background keeps its own loops.
     */
    fun onBackground() {
        // No refreshNow() here: it could bind the service from a background transition. The
        // loops simply re-read the player they already hold.
        syncLoops()
        maybeStartSessionTicker()
    }

    /** Whether a play is waiting for a screen (a test reads it). */
    fun hasPendingStart(): Boolean = pendingStart != null

    /** Whether the songs after this one may lean on the listener's own history. */
    private fun autoPlayTaste(): Boolean {
        val ctx = appContext ?: return true
        return runCatching { com.velomusic.app.data.SettingsStore.get(ctx).autoPlayTaste.value }.getOrDefault(true)
    }

    /**
     * Keeps any queue from ever running dry.
     *
     * Three songs before the end - in a radio, a playlist, a chart, the day's mix, the
     * library's own lists, a video queue alike - more songs are fetched in the background
     * and appended. The list's own order is not touched: the rows go behind it. The pools
     * are asked in order (the song's radio, the rows around it, the device's own music,
     * the chart) and the last one may repeat what was already heard, so a queue always has
     * a next song even when every network answer comes back empty or everything the device
     * knows is already in it.
     */
    /** Asks for the next rows now: Loop's feed calls this as it nears its end. */
    fun ensureQueueFilled() = maybeRefill(force = true)

    private fun maybeRefill(force: Boolean = false) {
        val st = _state.value
        if (st.current == null || st.queue.isEmpty()) return
        // What runs out is what can actually play, not the length of the list on screen: a
        // chart or a playlist still holds catalogue rows waiting for their stream, and
        // counting those as "songs left" is why a queue showed twenty rows and stopped after
        // two songs without ever asking for more (v2.9.2).
        //
        // The depth is the listener's own: the queue keeps 30 songs behind the one playing,
        // and a single song that just went by is asked for at once instead of three songs
        // before the end (v2.11.0).
        val playableLeft = QueueDepth.ahead(st.queue, st.index)
        val wanted = if (force) maxOf(QueueDepth.ask(playableLeft), EndlessQueue.REFILL_SIZE)
        else QueueDepth.ask(playableLeft)
        if (!force && !QueueDepth.needsTopUp(playableLeft)) return
        if (wanted <= 0) return
        if (refillJob?.isActive == true) return
        // A queue that a short answer left below its depth is asked again on the next song,
        // not on every player event: the same second used to fire the request a dozen
        // times, which is exactly the burst of lookups YouTube refuses.
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastRefillAt < 2_500L) return
        lastRefillAt = now
        val ctx = appContext ?: return
        refillJob = scope.launch {
            val more = runCatching { refillNow(st, wanted) }.getOrDefault(emptyList())
            if (more.isEmpty()) {
                PlaybackLog.note("리필", "빈손 · 남은 재생 가능 ${playableLeft}곡 · ${wanted}곡 요청")
                return@launch
            }
            appendQueue(more)
            PlaybackLog.note(
                "리필",
                "+${more.size}곡 · 남은 재생 가능 ${playableLeft}곡에서 → " +
                    "${QueueDepth.ahead(_state.value.queue, _state.value.index)}곡"
            )
            val now = _state.value
            prefetchAround(now.queue, now.index)
        }
    }

    /**
     * The rows one refill adds, from the pools of [EndlessQueue].
     *
     * The pools are asked one at a time and the next is only reached when the ones before
     * it left fewer than [MIN_REFILL] rows: a song whose radio answered ten songs never
     * pays for the chart to be matched, and the expensive answers (the rows around it, then
     * the chart) are only asked when the cheap ones came back short.
     */
    private suspend fun refillNow(st: PlayerState, need: Int = EndlessQueue.REFILL_SIZE): List<Track> {
        val ctx = appContext ?: return emptyList()
        val seed = st.current ?: return emptyList()
        val video = st.videoMode
        val recent = runCatching {
            LibraryStore.get(ctx).state.value.recent.take(30).mapTo(HashSet()) { it.id }
        }.getOrDefault(emptySet())
        val queued = st.queue.mapTo(HashSet()) { it.id }
        val taste = autoPlayTaste()

        val pools = ArrayList<EndlessQueue.Pool>()
        fun pick(): List<Track> = EndlessQueue.pick(pools, queued, recent, seed.id, limit = need)

        // 1. The song's own radio: YouTube Music's related songs (or, for a video, YouTube's
        //    related videos), then the same artist. This is the answer that belongs here.
        val radio = runCatching {
            if (video) Radio.relatedVideos(seed, QueueDepth.BATCH)
            else Radio.extend(seed, st.queue, recent, need, taste = taste)
        }.getOrDefault(emptyList())
        // v1.1.10 70/30 탐색 비율: the automatic queue mixes the device's familiar taste
        // (liked + recent, satisfaction-ranked) 70% with the radio's new/similar rows 30%
        // ([ExploreMix]). Same-artist spacing is applied to the whole refill at the end.
        val familiar = if (video) emptyList() else runCatching {
            val lib = LibraryStore.get(ctx).state.value
            val pool = (lib.favorites + lib.recent)
                .filter { it.kind == TrackKind.MUSIC && QueuePlan.isPlayable(it) && !it.isLocal }
                .distinctBy { QueuePlan.songKey(it) }
                .filter { it.id != seed.id && it.id !in queued && it.id !in recent }
            val sat = com.velomusic.app.data.SatisfactionCenter.current()
            if (sat != null) sat.rank(pool) else pool
        }.getOrDefault(emptyList())
        val explore = radio.filter {
            it.id != seed.id && it.id !in queued && it.id !in recent && QueuePlan.isPlayable(it)
        }
        val firstPool = if (!video && familiar.isNotEmpty()) {
            com.velomusic.app.data.ExploreMix.mix(familiar, explore, need)
        } else radio
        pools += EndlessQueue.Pool(firstPool)
        var rows = pick()

        // 2. The rows around it: a seed with nothing of its own (a very new or very small
        //    release) still sits next to songs the listener chose to hear.
        if (rows.size < need) {
            val neighbours = runCatching {
                st.queue.asSequence()
                    .filter { it.id != seed.id && QueuePlan.isPlayable(it) && !it.isLocal }
                    .toList()
                    .takeLast(2)
                    .mapNotNull { row ->
                        if (video) Radio.relatedVideos(row, 4).firstOrNull()
                        else Radio.related(row, 6, taste = taste).firstOrNull()
                    }
            }.getOrDefault(emptyList())
            pools += EndlessQueue.Pool(neighbours)
            rows = pick()
        }

        // 3. The device's own music, which plays with no network at all.
        if (rows.size < need) {
            val library = LibraryStore.get(ctx).state.value.let { lib ->
                (lib.favorites + lib.recent)
                    .filter { it.kind == TrackKind.MUSIC && QueuePlan.isPlayable(it) }
                    .distinctBy { it.id }
            }
            pools += EndlessQueue.Pool(library)
            rows = pick()
            if (rows.isEmpty()) {
                // Everything the device knows is already in the queue: the music still
                // carries on, with a row that was heard before.
                pools += EndlessQueue.Pool(library, strict = false)
                rows = pick()
            }
        }

        // 4. The chart, matched to a stream: the last real answer before a repeat.
        if (rows.size < need) {
            val chart = runCatching {
                ITunes.topSongs(20).mapNotNull { song -> runCatching { ITunes.match(song) }.getOrNull() }
                    .filter { it.id.isNotBlank() && !it.needsMatch }
            }.getOrDefault(emptyList())
            pools += EndlessQueue.Pool(chart)
            rows = pick()
        }
        if (rows.isEmpty()) {
            // Nothing new anywhere. The music still goes on: every pool is asked again
            // without its "already heard" rule, so a queue that has used everything this
            // device knows keeps playing a row it has played before instead of falling
            // silent at its last one (v2.9.1).
            rows = EndlessQueue.pick(
                pools = pools.map { it.copy(strict = false) },
                queuedIds = queued,
                recentIds = emptySet(),
                seedId = seed.id,
                limit = need
            )
        }
        if (rows.isEmpty()) {
            // Even the repeats are in the queue already: one of them again is what "never
            // stops" means, and it is better than silence.
            rows = EndlessQueue.pick(
                pools = pools.map { it.copy(strict = false) },
                queuedIds = emptySet(),
                recentIds = emptySet(),
                seedId = seed.id,
                limit = need.coerceAtLeast(1)
            )
        }
        val recentArtists = st.queue.drop(st.index.coerceAtLeast(0))
            .takeLast(com.velomusic.app.data.ArtistDiversity.WINDOW)
            .map { it.artist }
        return com.velomusic.app.data.ArtistDiversity.fill(rows, need, leading = recentArtists)
    }

    /** A refill stops asking further pools once it has this many rows. */
    private val MIN_REFILL = 3

    /**
     * The silence the listener asked for between songs.
     *
     * Only an automatic move (the song ended on its own) is held back; a press on next
     * jumps straight in. The next song is already prepared under the pause, so the gap is
     * silence rather than a slow start, and the pause is released after the chosen
     * seconds - unless a real press happened in between, in which case that press wins.
     */
    /**
     * v1.1.10: "다음 노래 자동 재생 간격" is counted BEFORE the next song's first sound.
     *
     * The old hold paused the player a moment after the next item had already begun to
     * sound (the transition callback arrives after the audio starts), so the listener heard
     * a second of the new song, a second of silence, then the song again - "아직도 1초정도
     * 끊기고 재생돼". ExoPlayer's own `pauseAtEndOfMediaItems` pauses AT the end of the
     * current item, before the next one starts: playWhenReady drops to false with reason
     * [Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM], the gap timer runs on silence,
     * and play() then begins the next song once from 0:00.
     */
    private fun applyGapPolicy() {
        val ctx = appContext ?: return
        val instance = exo ?: return
        val gap = runCatching { SettingsStore.get(ctx).autoPlayGapSec }.getOrDefault(0)
        val want = TrackGap.countsBeforeNext(gap)
        val now = runCatching { instance.pauseAtEndOfMediaItems }.getOrDefault(false)
        if (now != want) runCatching { instance.setPauseAtEndOfMediaItems(want) }
    }

    /** The gap timer itself: silence after the song ended, before the next item starts. */
    private fun beginGapAtEndOfItem() {
        val ctx = appContext ?: return
        val gap = runCatching { SettingsStore.get(ctx).autoPlayGapSec }.getOrDefault(0)
        if (gap <= 0) {
            runCatching { player?.play() }
            return
        }
        val pressedAt = pressCount
        gapJob?.cancel()
        PlaybackLog.note("간격", "다음 곡 앞에 ${gap}초 쉽니다 · 첫 음 전")
        _state.value = _state.value.copy(playing = false)
        gapJob = scope.launch {
            delay(gap * 1000L)
            if (pressedAt != pressCount) return@launch
            val p = player ?: return@launch
            // play() on the service's player moves to the next item and starts it at 0:00.
            runCatching { p.play() }
        }
    }

    private fun holdForGap() {
        val ctx = appContext ?: return
        val gap = runCatching { SettingsStore.get(ctx).autoPlayGapSec }.getOrDefault(0)
        if (gap <= 0) return
        // v1.1.10: when pauseAtEndOfMediaItems is doing the hold, the gap was already counted
        // before this song's first sound (beginGapAtEndOfItem); pausing here again would cut
        // the new song and add a second silence.
        if (runCatching { exo?.pauseAtEndOfMediaItems }.getOrNull() == true) return
        // In the background the transition event can arrive a second late. Pausing there
        // landed the silence *inside* the new song - one second of music, one second of
        // quiet, then the rest - which is exactly what the listener described (v2.10.0).
        // The gap is only held while the next song has not started to sound yet; past that
        // point the song simply plays through.
        val now = player ?: return
        val at = runCatching { now.currentPosition }.getOrDefault(0L)
        if (!TrackGap.mayHold(at)) {
            PlaybackLog.note(
                "간격",
                "전환 뒤 ${at / 1000}.${(at % 1000) / 100}초에 도착 · 곡을 끊지 않고 건너뜀"
            )
            return
        }
        val pressedAt = pressCount
        gapJob?.cancel()
        // The service's own player, not the controller: a command sent through the session
        // from a background app waited behind the main thread and arrived after the sound
        // had started.
        runCatching { now.pause() }
        PlaybackLog.note("간격", "다음 곡 앞에 ${gap}초 쉽니다")
        gapJob = scope.launch {
            delay(gap * 1000L)
            if (pressedAt != pressCount) return@launch
            withController { c ->
                guarded("다음 곡을 이어가지 못했습니다") {
                    if (!c.isPlaying) c.play()
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Listeners
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // v2.9.2: a failing song and a finished queue are not the end of the music
    // ------------------------------------------------------------------

    /** Whether the player's own timeline holds a row after the one on screen. */
    private fun hasNextTimelineItem(p: Player): Boolean =
        runCatching { p.currentMediaItemIndex < p.mediaItemCount - 1 }.getOrDefault(false)

    /**
     * Moves to the next item the player holds, or - when it holds nothing more - to the next
     * song of the app's queue, or to a refill. The failing song is left behind instead of
     * taking the whole session with it (v2.9.2).
     */
    private fun skipToNextItem(id: String?, reason: String) {
        val p = player ?: return
        val advanced = runCatching {
            if (p.currentMediaItemIndex < p.mediaItemCount - 1) {
                id?.let { StreamResolver.invalidate(it) }
                p.seekToNextMediaItem()
                p.prepare()
                p.play()
                true
            } else false
        }.getOrDefault(false)
        if (advanced) {
            _state.value = _state.value.copy(buffering = true, error = null, playing = true)
            PlaybackLog.note("건너뜀", "$reason → 다음 곡")
            return
        }
        val st = _state.value
        val row = QueuePlan.nextPlayableIndex(st.queue, st.index)
        if (row >= 0) reloadQueueAt(row, reason) else refillAndContinue()
    }

    /**
     * Lays the app's own queue back into the player, starting at [row].
     *
     * This is the case the stop after two songs was made of: the queue on screen still held
     * songs (a chart list is mostly catalogue rows until each one finds its stream) while
     * the player's timeline had run out, and nothing ever handed the rest over again.
     */
    private fun reloadQueueAt(row: Int, why: String) {
        val ctx = appContext ?: return
        val st = _state.value
        val track = st.queue.getOrNull(row)
        if (track == null || !QueuePlan.isPlayable(track)) {
            refillAndContinue()
            return
        }
        PlaybackLog.note("이어감", "$why · ${track.title.take(26)} (${row + 1}/${st.queue.size})")
        play(ctx, st.queue, row, st.queueTitle, radio = radioMode, source = currentSource)
    }

    /** Asks for more rows and carries on with them; a queue may be refilled for ever. */
    private fun refillAndContinue() {
        if (recoveryJob?.isActive == true) return
        recoveryJob = scope.launch { refillLoop() }
    }

    private var recoveryJob: Job? = null

    private suspend fun refillLoop() {
        var rounds = 0
        while (rounds < PlaybackGuard.MAX_EMPTY_REFILLS) {
            rounds++
            val st = _state.value
            val before = st.queue.size
            val more = runCatching { refillNow(st) }.getOrDefault(emptyList())
            if (more.isNotEmpty()) {
                emptyRefills = 0
                appendQueue(more)
                PlaybackLog.note("리필", "+${more.size}곡 (${before}→${_state.value.queue.size})")
                afterAppend(before)
                return
            }
            emptyRefills = rounds
            PlaybackLog.note("리필", "빈손 $rounds/${PlaybackGuard.MAX_EMPTY_REFILLS}")
            delay(700)
        }
        stopAtQueueEnd()
    }

    /** Starts what the refill just appended, or the queue's next song when the player did not take it. */
    private fun afterAppend(appendedFrom: Int) {
        val p = player ?: return
        val now = _state.value
        val advanced = runCatching {
            if (p.currentMediaItemIndex < p.mediaItemCount - 1) {
                p.seekToNextMediaItem()
                p.prepare()
                p.play()
                true
            } else false
        }.getOrDefault(false)
        if (advanced) {
            PlaybackLog.note("계속", "새로 붙은 곡으로 이동")
            prefetchAround(now.queue, now.index)
            return
        }
        val firstNew = (appendedFrom until now.queue.size)
            .firstOrNull { QueuePlan.isPlayable(now.queue[it]) }
            ?: QueuePlan.nextPlayableIndex(now.queue, now.index)
        if (firstNew != null) reloadQueueAt(firstNew, "새로 붙은 곡부터") else stopAtQueueEnd()
    }

    /**
     * The queue really has nothing behind it. Said as a notice, not an error: the app is not
     * broken, and the play key starts the song on the bar again (v2.9.2).
     */
    private fun stopAtQueueEnd() {
        PlaybackLog.note("멈춤", "다음 곡 없음 · 재생 키로 다시 시작")
        _state.value = _state.value.copy(
            playing = false,
            buffering = false,
            notice = "다음 곡을 찾지 못했습니다. 재생을 누르면 이 곡부터 다시 시작합니다"
        )
    }

    /** What a queue that reached its end does next (v2.9.2). */
    private fun handleEnded(p: Player) {
        val st = _state.value
        val row = QueuePlan.nextPlayableIndex(st.queue, st.index)
        val pending = QueuePlan.nextPendingIndex(st.queue, st.index)
        val hasNext = hasNextTimelineItem(p)
        val step = PlaybackGuard.onEnded(hasNext, row >= 0)
        PlaybackLog.note(
            "끝",
            "타임라인 다음=$hasNext · 대기열 다음=$row · 대기=$pending · ${st.queue.size}곡 중 ${st.index + 1}번째 → $step"
        )
        when (step) {
            PlaybackGuard.Recovery.NextItem -> {
                runCatching {
                    p.seekToNextMediaItem()
                    p.prepare()
                    p.play()
                }
                _state.value = _state.value.copy(playing = true, buffering = true)
            }
            PlaybackGuard.Recovery.ReloadQueue -> reloadQueueAt(row, "대기열의 다음 곡")
            else -> {
                // The very next row is a catalogue song still looking for its stream: that is
                // often what "두 곡 뒤에 멈춘다" was - the rest of the list was never resolved.
                if (pending >= 0 && resolveTrack != null) resolvePendingThenContinue(pending)
                else refillAndContinue()
            }
        }
    }

    /** Turns the next waiting row into a playable song, then carries on with it (v2.9.2). */
    private fun resolvePendingThenContinue(row: Int) {
        val resolver = resolveTrack ?: return refillAndContinue()
        if (recoveryJob?.isActive == true) return
        recoveryJob = scope.launch {
            val rowTrack = _state.value.queue.getOrNull(row)
            if (rowTrack == null) return@launch refillLoop()
            PlaybackLog.note("음원", "대기 중인 행 확인: ${rowTrack.title.take(24)}")
            val resolved = runCatching { resolver(rowTrack) }.getOrNull()
            if (resolved == null || !QueuePlan.isPlayable(resolved)) {
                PlaybackLog.note("음원", "찾지 못함 → 리필")
                return@launch refillLoop()
            }
            val queue = _state.value.queue.toMutableList()
            val at = queue.indexOfFirst { it.id == rowTrack.id }
            if (at < 0) return@launch refillLoop()
            queue[at] = resolved
            tracksById[resolved.id] = resolved
            _state.value = _state.value.copy(queue = queue)
            reloadQueueAt(at, "음원을 찾은 다음 곡")
        }
    }

    /**
     * One song could not play. The same stream is tried once more, then the music moves on
     * rather than stopping: next item, next playable row, refill - and only four songs in a
     * row of failure ends the session (v2.9.2).
     */
    private fun handleFailure(error: PlaybackException) {
        val p = player ?: return
        val id = runCatching { p.currentMediaItem?.mediaId }.getOrNull()
        // The controller and the service player both report this one error; the timestamp is
        // what tells a repeat of the same failure from a new one.
        val key = "${id.orEmpty()}:${error.errorCode}:${error.timestampMs}"
        if (key == lastErrorKey) return
        lastErrorKey = key
        val retryable = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        // v1.1.7: HTTP 416 (range) and 403/410 (expired url) are told apart and answered with
        // an aggressive cache clear + fresh url, up to MAX_RETRY_PER_SONG (3) times, 1s apart.
        val kind = PlaybackErrors.classify(error)
        val attempt = if (id != null) errorRetries[id] ?: 0 else 0
        // v1.1.10: two ERROR_CODE_IO_UNSPECIFIED in a row on the same videoId - the id is not
        // serving this phone. The client that issued the stream is demoted (client fallback)
        // and another upload of the same song is asked for ([tryAlternateVideo]) instead of
        // retrying the same broken id until the song is skipped.
        if (id != null && PlaybackErrors.isIoUnspecified(error.errorCodeName)) {
            StreamUrlCache.get("audio", id)?.userAgent?.let { StreamResolver.penalizeAgent(it) }
            val streak = (ioFailures[id] ?: 0) + 1
            ioFailures[id] = streak
            if (PlaybackErrors.shouldSwitchVideo(error.errorCodeName, streak) && tryAlternateVideo(id)) {
                PlaybackLog.note("대체 음원", "${error.errorCodeName} ${streak}회 연속 · $id 대신 다른 음원 찾기")
                return
            }
        }
        val canRetrySame = id != null && PlaybackErrors.shouldRetry(attempt) &&
            (retryable || PlaybackErrors.retryable(kind))
        val st = _state.value
        if (canRetrySame) {
            errorRetries[id!!] = PlaybackErrors.nextAttempt(attempt)
            performAggressiveCacheClear(id, kind)
            PlaybackLog.note(
                "오류",
                "${error.errorCodeName}${if (kind == PlaybackErrors.Kind.OTHER) "" else " ($kind)"} → 캐시 정리 후 재시도 ${attempt + 1}/${PlaybackErrors.MAX_RETRY_PER_SONG}"
            )
            _state.value = st.copy(buffering = true, error = null)
            mainHandler.postDelayed({
                runCatching {
                    val at = p.currentPosition
                    p.prepare()
                    if (at > 0) p.seekTo(at)
                    p.play()
                }
            }, PlaybackErrors.RETRY_DELAY_MS)
            return
        }
        consecutiveFailures += 1
        val row = QueuePlan.nextPlayableIndex(st.queue, st.index)
        val step = PlaybackGuard.onError(
            consecutiveFailures,
            false,
            hasNextTimelineItem(p),
            row >= 0
        )
        PlaybackLog.note(
            "오류",
            "${error.errorCodeName} 실패 $consecutiveFailures/${PlaybackGuard.MAX_CONSECUTIVE_FAILURES} → $step"
        )
        when (step) {
            PlaybackGuard.Recovery.RetrySame -> {
                id?.let { StreamResolver.invalidate(it) }
                _state.value = st.copy(buffering = true, error = null)
                mainHandler.post {
                    runCatching {
                        val at = p.currentPosition
                        p.prepare()
                        if (at > 0) p.seekTo(at)
                        p.play()
                    }
                }
            }
            PlaybackGuard.Recovery.NextItem -> skipToNextItem(id, "재생 불가")
            PlaybackGuard.Recovery.ReloadQueue -> reloadQueueAt(row, "재생 못한 곡 다음")
            PlaybackGuard.Recovery.Refill -> refillAndContinue()
            PlaybackGuard.Recovery.Stop -> stopOnFailure(error)
        }
    }

    /**
     * v1.1.10: asks for a different playable upload of the song that is failing.
     *
     * The song is looked up by its title and artist again ([ITunes.matchAlternate]), leaving
     * out every video id already tried, and the queue row is replaced in place when another
     * upload is found. Returns false when there is nothing to look up or this id was already
     * switched once (then the ordinary recovery continues). When no other upload exists the
     * player moves on to the next song rather than sitting on 0:00.
     */
    private fun tryAlternateVideo(id: String): Boolean {
        val st = _state.value
        val row = st.queue.getOrNull(st.index)?.takeIf { it.id == id } ?: tracksById[id] ?: return false
        if (!alternateTried.add(id)) return false
        recoveryJob?.cancel()
        recoveryJob = scope.launch {
            val exclude = HashSet<String>(alternateTried)
            exclude.add(id)
            val alt = runCatching { ITunes.matchAlternate(row, exclude) }.getOrNull()
            val current = _state.value
            if (current.current?.id != id) return@launch
            val at = current.queue.indexOfFirst { it.id == id }
            if (at < 0) return@launch
            if (alt == null || !QueuePlan.isPlayable(alt)) {
                PlaybackLog.note("대체 음원", "대체 없음 → 다음 곡 · ${row.title.take(24)}")
                skipToNextItem(id, "대체 음원 없음")
                return@launch
            }
            PlaybackLog.note(
                "대체 음원",
                "$id → ${alt.id} · ${(alt.uploadTitle ?: alt.title).take(28)}"
            )
            errorRetries.remove(id)
            ioFailures.remove(id)
            val queue = current.queue.toMutableList()
            queue[at] = alt
            tracksById[alt.id] = alt
            _state.value = current.copy(queue = queue, buffering = true, error = null)
            reloadQueueAt(at, "대체 음원")
        }
        return true
    }

    /**
     * v1.1.7: drops every cached artefact of one song and forces its url to be resolved again.
     * The URL cache and the player answer ([StreamResolver.invalidate]) and, for a range error
     * or an expired url, the song's cached bytes and ledger row. The caller then prepares the
     * player again, which asks for a new url.
     */
    private fun performAggressiveCacheClear(videoId: String, kind: PlaybackErrors.Kind) {
        runCatching { StreamResolver.invalidate(videoId) }
        val ctx = appContext ?: return
        if (PlaybackErrors.forcesNewUrl(kind)) {
            runCatching { PlaybackCache.dropCachedBytes(ctx, videoId) }
        }
        if (PlaybackErrors.clearsCache(kind)) {
            runCatching { SmartCache.forget(ctx, videoId) }
        }
    }

    private fun stopOnFailure(error: PlaybackException) {
        val cause = error.cause?.message?.takeIf { it.isNotBlank() }
            ?: error.message?.takeIf { it.isNotBlank() }
        // "Could not fetch any client streams" / "Sign in to confirm you're not a bot"
        // is YouTube shutting its door for a while, not a broken song. Say so, so the
        // listener waits a minute instead of believing the app is broken.
        val refused = generateSequence(error as Throwable?) { it.cause }
            .mapNotNull { it.message }
            .any { InnerTube.isRefusal(it) }
        PlaybackLog.note("멈춤", "연속 ${consecutiveFailures}곡 재생 불가 · ${error.errorCodeName}")
        _state.value = _state.value.copy(
            buffering = false,
            playing = false,
            error = if (refused) {
                "재생할 수 없습니다: 유튜브가 지금 재생 요청을 잠시 막고 있어요. 1~2분 뒤 다시 시도해 주세요"
            } else {
                "재생할 수 없습니다: ${cause ?: error.errorCodeName}"
            }
        )
        // A press after this is a fresh request, and gets a fresh count.
        consecutiveFailures = 0
    }

    private val serviceListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // The controller listener keeps the queue state; the service player still reports
            // the transition so a missing controller never leaves the UI without a signal -
            // and the song's own counters start clean (v2.9.2).
            mediaItem?.mediaId?.let { id ->
                tracksById[id]
                stalledSince = 0L
                bufferingSince = 0L
            }
            // v1.1.6: a pinned "다음 순서로 재생" song is where an automatic advance lands,
            // also when the player is in shuffle mode and chose another item first.
            val pin = pinnedNextId
            if (pin != null) {
                if (mediaItem?.mediaId == pin) {
                    pinnedNextId = null
                } else if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    val instance = exo
                    val index = if (instance != null) {
                        (0 until instance.mediaItemCount).firstOrNull { i ->
                            runCatching { instance.getMediaItemAt(i).mediaId }.getOrNull() == pin
                        }
                    } else null
                    if (index != null && instance != null && index != instance.currentMediaItemIndex) {
                        mainHandler.post {
                            runCatching {
                                if (instance.currentMediaItemIndex != index) {
                                    instance.seekTo(index, 0)
                                    instance.play()
                                }
                            }
                        }
                    }
                }
            }
            lastTransitionReason = reason
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            // Counters that must not carry across songs: a stream that worked again is not a
            // failure any more.
            if (pendingAutoPlay && playbackState == Player.STATE_READY) {
                val p = player
                if (p != null && !p.playWhenReady) runCatching { p.play() }
            }
            if (playbackState == Player.STATE_READY) {
                consecutiveFailures = 0
                emptyRefills = 0
                runCatching { player?.currentMediaItem?.mediaId }?.getOrNull()?.let { id ->
                    retried.remove(id)
                    errorRetries.remove(id)
                    ioFailures.remove(id)
                    alternateTried.remove(id)
                    unstickTried.remove(id)
                    stallTries.remove(id)
                    stallSkips.remove(id)
                    bufferingSkips.remove(id)
                }
            }
            // With no controller attached nobody else would carry the music past the end of
            // the queue (v2.9.2).
            if (playbackState == Player.STATE_ENDED) maybeHandleEnded()
            // v2.15.8: the watchdog follows the real state - started while buffering or
            // stalled, cancelled the moment the stream is READY or the song paused.
            syncLoops()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // Only while sound is coming out: the listen ticker starts and stops here.
            syncLoops()
        }

        override fun onPlayerError(error: PlaybackException) {
            runCatching { handleFailure(error) }
        }

        /**
         * A phone call, another app taking the sound, headphones unplugged (v2.9.3). The
         * player pauses itself through its audio attributes; the log says which of them it
         * was, because a session that "stopped by itself" is usually this.
         */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // v1.1.10: the song ended and ExoPlayer paused AT the end before the next item
            // could sound (pauseAtEndOfMediaItems). Count the gap here, on silence.
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                runCatching { beginGapAtEndOfItem() }
            }
            when (reason) {
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ->
                    PlaybackLog.note("포커스", "다른 앱·통화가 소리를 가져감 · 일시정지")
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ->
                    PlaybackLog.note("포커스", "오디오 기기 분리 · 일시정지")
                Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE ->
                    PlaybackLog.note("조작", "외부(알림·이어폰·다른 기기)에서 " + if (playWhenReady) "재생" else "일시정지")
            }
            // v2.15.8: a pause cancels the watchdog at once (a play while buffering starts it).
            syncLoops()
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            // A fresh session (the player recreates it after a gap) needs the equaliser
            // moved onto it, otherwise the panel keeps its values and the sound ignores
            // them. The 실험실 surround effect rides the same session.
            appContext?.let { ctx ->
                runCatching { AudioEffects.attach(ctx, audioSessionId) }
                runCatching { com.velomusic.app.audio.SpatialLab.attach(ctx, audioSessionId) }
            }
        }
    }

    /** Ends the queue once per end, whichever listener saw it first. */
    private fun maybeHandleEnded() {
        val p = player ?: return
        if (p.repeatMode != Player.REPEAT_MODE_OFF) return
        if (p.playbackState != Player.STATE_ENDED) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (endedAt > 0L && now - endedAt < 1_200L) return
        endedAt = now
        runCatching { handleEnded(p) }
    }

    private val uiListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // Recorded before the events arrive, so the gap below can tell a song that
            // ended by itself from one the listener skipped to.
            lastTransitionReason = reason
        }

        override fun onEvents(player: Player, events: Player.Events) {
            // A listener on the player must never be the reason the app closes: one rejected
            // command or a released player would otherwise surface as a crash at the moment
            // a song starts.
            runCatching { refresh(player) }
            // v1.1.6: events from the song before a pending one must not auto-play it,
            // refill its queue or move anything: the pending lookup owns the next move.
            if (activePending() != null) return
            ensureAutoPlay(player)
            if (player.playbackState == Player.STATE_READY) {
                // A fresh, working stream: allow one retry again for this item later.
                player.currentMediaItem?.mediaId?.let { retried.remove(it) }
                player.currentMediaItem?.mediaId?.let { errorRetries.remove(it) }
                player.currentMediaItem?.mediaId?.let { ioFailures.remove(it) }
                player.currentMediaItem?.mediaId?.let { earlyEnds.remove(it) }
                // One song that played is not a run of failures (v2.9.2).
                consecutiveFailures = 0
                emptyRefills = 0
                pendingSeekMs?.let { target ->
                    pendingSeekMs = null
                    runCatching { player.seekTo(target) }
                }
                // Keep the queue ahead of the player: a short timeline behind a long queue is
                // what let the music stop after two songs while the screen showed more (v2.9.2).
                maybeRefill()
            }
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                val item = player.currentMediaItem
                val track = item?.mediaId?.let { tracksById[it] }
                if (track != null) {
                    if (_state.value.videoMode && !loopFeed) {
                        // Video mode applies to the item the user asked for only - except in
                        // Loop, where every row of the feed is a picture (v2.10.0).
                        _state.value = _state.value.copy(videoMode = false)
                    }
                    // The player's timeline index is not the queue's row when the queue holds
                    // catalogue rows the timeline skipped: the app's index is the row that
                    // matches the song (v2.15.1).
                    val queueRow = _state.value.queue.indexOfFirst { it.id == track.id }
                    _state.value = _state.value.copy(
                        current = track,
                        index = if (queueRow >= 0) queueRow else player.currentMediaItemIndex,
                        // v1.1.6: a transition is the start of this song: its own length and
                        // 0:00, never the previous song's playhead.
                        durationMs = PlayRequestGate.durationAfterSwitch(track).takeIf { it > 0L }
                            ?: _state.value.durationMs,
                        positionMs = PlayRequestGate.positionAfterSwitch(0L)
                    )
                    PlaybackLog.note(
                        "전환",
                        "${track.title.take(22)} · ${player.currentMediaItemIndex + 1}/${player.mediaItemCount} · " +
                            if (lastTransitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) "자동" else "직접"
                    )
                    // The songs after this one get their cover while they wait, so the next
                    // transition never has to touch the playing item (v2.15.1).
                    pushArtworkAhead()
                    // v2.15.7: and their streams are kept warm again from this song on. A list
                    // started from the library warms once at the tap and nothing warmed it
                    // after that; a warm that was cut short (a shelf warm-up in the same
                    // moment, a failed lookup) was never picked up again, so the song after
                    // this one opened cold and its first second went to resolving and
                    // buffering.
                    val settled = _state.value
                    prefetchAround(settled.queue, settled.index)
                    // v1.1.4: an automatically advanced song was listened to as well: it
                    // becomes USER-cached (30 days from this play) and the cache is swept.
                    appContext?.let { app ->
                        if (!track.isLocal && track.id.length == 11) {
                            runCatching { SmartCache.markPlayed(app, track.id) }
                        }
                        SmartCache.sweepAsync(app)
                    }
                }
                maybeAutoRadio()
                maybeRefill()
                if (lastTransitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    holdForGap()
                }
            }
            if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                player.playbackState == Player.STATE_ENDED &&
                player.repeatMode == Player.REPEAT_MODE_OFF
            ) {
                // A stream that stops a minute before the end of a four minute song did not
                // end: its url was cut short (a 403 in the middle of a range request, a
                // response that closed early). Advancing here is what made a song jump to
                // the next one while the listener was still on it (v2.8.0).
                //
                // v1.1.7: with more than [EarlyStop.MIN_REMAINING_MS] (10s) of the song left
                // the player does NOT move to the next track. It drops the song's url/cached
                // bytes, asks for a fresh stream and seeks back to the same position - up to
                // PlaybackErrors.MAX_RETRY_PER_SONG (3) times per song. Only a song that
                // still stops short after that is treated as ended.
                val at = runCatching { player.currentPosition }.getOrDefault(0L)
                val total = runCatching { player.duration }.getOrDefault(C.TIME_UNSET)
                val endedEarly = EarlyStop.cutShort(at, total)
                val itemId = player.currentMediaItem?.mediaId
                if (endedEarly && itemId != null) {
                    val attempt = errorRetries[itemId] ?: 0
                    if (PlaybackErrors.shouldRetry(attempt)) {
                        errorRetries[itemId] = PlaybackErrors.nextAttempt(attempt)
                        earlyEnds.add(itemId)
                        _state.value = _state.value.copy(playing = false, buffering = true)
                        performAggressiveCacheClear(itemId, PlaybackErrors.Kind.EXPIRED_URL)
                        PlaybackLog.note(
                            "복구",
                            "일찍 끊긴 스트림 · ${at / 1000}초 지점(남은 ${(total - at) / 1000}초)에서 다시 ${attempt + 1}/${PlaybackErrors.MAX_RETRY_PER_SONG}"
                        )
                        mainHandler.postDelayed({
                            runCatching {
                                val p = player
                                if (p != null) {
                                    p.prepare()
                                    if (at > 0) p.seekTo(at)
                                    p.play()
                                }
                            }
                        }, if (attempt == 0) 0L else PlaybackErrors.RETRY_DELAY_MS)
                        return@onEvents
                    }
                }
                _state.value = _state.value.copy(playing = false)
                // The queue reached its end. Behind it there may still be songs the player
                // does not hold (a timeline shorter than the queue), a waiting catalogue row
                // to resolve, or room for a refill - all of which carry on (v2.9.2).
                maybeHandleEnded()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // One song that cannot play must not end the session: the recovery decides
            // between a retry, the next song, the queue's own next row and a refill.
            runCatching { handleFailure(error) }
        }
    }
}

/**
 * Whether the silence between two songs may still be held.
 *
 * The gap is a pause put between a song that ended on its own and the next one. When the
 * transition is noticed late - a background app, a busy main thread - the pause would land
 * on top of the next song's first second of sound, and the listener heard the new song, a
 * second of quiet, then the song again (v2.10.0). Past this window there is nothing left to
 * hold: the song is already playing, and it plays through.
 */
object TrackGap {

    /** How far into the next song a gap may still be put in front of it. */
    const val HOLD_WINDOW_MS = 400L

    /** How close to the end of a song its next item is "about to start" (v2.15.7). */
    const val EVE_MS = 4_000L

    fun mayHold(positionMs: Long): Boolean = positionMs in 0..HOLD_WINDOW_MS

    /**
     * v1.1.10: whether the between-song gap is counted before the next song's first sound.
     * A gap above zero is always held before the next item starts (pauseAtEndOfMediaItems),
     * never by pausing a song that has already started sounding.
     */
    fun countsBeforeNext(gapSec: Int): Boolean = gapSec > 0

    /** Whether the song is within its last seconds, so the next item is about to sound. */
    fun nearEnd(positionMs: Long, durationMs: Long, eveMs: Long = EVE_MS): Boolean {
        if (durationMs <= 0L || durationMs == C.TIME_UNSET) return false
        if (positionMs <= 0L) return false
        return (durationMs - positionMs) <= eveMs
    }
}

/**
 * Whether an item that reported `STATE_ENDED` really reached its end.
 *
 * ExoPlayer reports a completed item the same way whether the stream played to its last
 * sample or the response stopped early. A song that stops a minute before its own length is
 * a cut stream (an expired url in the middle of a range request, a response that closed),
 * not a finished song - and advancing to the next row there is what made a song change
 * under the listener (v2.8.0).
 */
object EarlyStop {

    /** Never call it "early" inside this margin of the end; that is just the last sample. */
    const val NEAR_END_MS = 4_000L

    /**
     * v1.1.7: more than ten seconds of a normal song still to play when the player reports
     * the end is not an ending - it is a cut stream (a dropped googlevideo connection, an
     * expired url, a range boundary taken for EOF). The recovery restarts from the same
     * position instead of moving to the next song.
     */
    const val MIN_REMAINING_MS = 10_000L

    /** A long song may lose this share of its length and still be a real ending. */
    const val MARGIN_SHARE = 0.06

    /** Songs at least this long use [MIN_REMAINING_MS] as the remaining-length threshold. */
    const val LONG_SONG_MS = 30_000L

    fun cutShort(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L || durationMs == C.TIME_UNSET) return false
        if (positionMs <= 0L) return true
        val margin = durationMs - positionMs
        val allowed = if (durationMs >= LONG_SONG_MS) {
            maxOf(NEAR_END_MS, MIN_REMAINING_MS)
        } else {
            maxOf(NEAR_END_MS, (durationMs * MARGIN_SHARE).toLong())
        }
        return margin > allowed
    }
}
