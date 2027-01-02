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
import com.velomusic.app.data.TvConnect
import com.velomusic.app.data.TvRoute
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
    /**
     * The queue that is playing is a YouTube video queue (v2.15.14): it started from the
     * YouTube tab / the video player, or it is Loop's feed. Every row it moves to is a
     * picture, the watch screen stays open across transitions, and the refill asks
     * YouTube's own related videos - never VeloMusic's music recommendation.
     */
    val videoContext: Boolean = false,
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
    /**
     * v2.15.14: inside a video queue the listener pressed "오디오로 듣기" - the queue is
     * still YouTube videos, but the picture stays off until they turn it back on.
     */
    @Volatile private var videoAudioOnly: Boolean = false
    /** Plain-language check for the transition handler and tests. */
    fun showsPictureFor(st: PlayerState): Boolean =
        VideoPictureRule.showsPicture(st.videoContext, videoMode = st.videoMode, audioOnly = videoAudioOnly, loopFeed = loopFeed)
    /** A chart, a playlist or the library: its own order runs first, then recommendations. */
    @Volatile private var listMode: Boolean = false
    private var refillJob: Job? = null

    /** When a top-up was last asked for, so a short answer is not retried on every event. */
    @Volatile private var lastRefillAt: Long = 0L
    /** Playhead seen by the listen ticker, so a transition can tell "finished" from "skipped". */
    @Volatile private var lastPositionMs: Long = 0L
    private var retried = HashSet<String>()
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

    /** v2.15.10: how many times one song has been retried with a fresh url (max 3). */
    private val errorRetries = HashMap<String, Int>()

    /** v2.15.12: consecutive ERROR_CODE_IO_UNSPECIFIED failures per video id. */
    private val ioFailures = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** v2.15.12: video ids whose alternate upload was already looked for. */
    private val alternateTried = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * v2.15.17 (Y5): video ids [ensureVideoItem] already re-bound once. A second transition on
     * the same item never replaces and re-prepares it again (the replace/prepare/play loop).
     */
    private val videoRebindDone = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** v2.15.12: whether a held gap muted the player and its volume must be restored. */
    @Volatile private var gapMuted = false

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
    /** When the listener last moved the playhead, and the seek waiting for READY. */
    @Volatile private var lastSeekAt = 0L

    /**
     * A seek asked for while its song was still loading, kept with the track it belongs to
     * (v2.15.9). Applied when that exact track is READY; dropped when the track changes.
     *
     * It used to be a bare `Long?` that was only used when the player held no item at all.
     * Tapping a late lyric line while a song was buffering therefore called `seekTo` on a
     * player with no duration to bound it, the player reported the end of the song, and the
     * end-of-track handler moved to the next song ("가사 뒷부분을 누르면 다른 노래로
     * 넘어가버려").
     */
    @Volatile private var pendingSeek: LyricSeek.Pending? = null

    /**
     * Monotonic id of the newest request to show or start a song (v2.15.9).
     *
     * A tap starts asynchronous work (the official-upload lookup, the picture check, the
     * ring-around warm-up). A slower answer that belongs to an older tap must never
     * overwrite the song the listener has moved on to, so every request carries the id it
     * was issued with and a result whose id is no longer the newest one is discarded.
     */
    private val playGate = PlayRequestGate()

    /** The newest play request's id. */
    fun playRequestId(): Long = playGate.current()

    /** Starts a new play request and returns its id; every older request becomes stale. */
    fun beginPlayRequest(): Long = playGate.begin()

    /** Whether [requestId] is still the newest play request (no newer tap has come since). */
    fun isCurrentPlayRequest(requestId: Long): Boolean = playGate.isCurrent(requestId)

    /**
     * A song shown on screen at once before its lookup finished ([showPending]), kept so a
     * press of Play during the wait can start that very song (v2.15.9).
     */
    private data class PendingShow(
        val requestId: Long,
        val queue: List<Track>,
        val startIndex: Int,
        val title: String,
        val video: Boolean,
        val radio: Boolean,
        val source: ListenSource,
        val trackId: String
    )

    @Volatile private var pendingShow: PendingShow? = null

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
        // v2.15.8: a play/pause in the background also reconciles Velo Connect's poll, even
        // when no UI controller is attached to see the event.
        runCatching { com.velomusic.app.data.RemoteControl.onPlaybackChanged() }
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
        // The home-screen widgets read the player, so every change redraws them (the
        // updater collapses a burst of changes into one pass).
        runCatching { appContext?.let { com.velomusic.app.widget.VeloWidgets.request(it) } }
        // A device that is playing is what the account's other devices see.
        runCatching { com.velomusic.app.data.RemoteControl.publishNow() }
        val st = _state.value
        val item = p.currentMediaItem
        val id = item?.mediaId
        val uriVideo = StreamResolver.isVideoHost(item?.localConfiguration?.uri?.host)
        // v2.15.14: inside a video queue the picture stays on across transitions. The
        // old rule read only the current item's uri, and a transition that momentarily
        // carried an audio uri (or the moment before a video item was re-bound) flipped
        // videoMode off - closing the watch screen and leaving a thumbnail on the audio
        // player for the next recommended video. Only an explicit "오디오로 듣기" turns
        // the picture off while the queue is still a video queue.
        val videoMode = if (st.videoContext) !videoAudioOnly else uriVideo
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
        // v2.15.9: the player moved to another item. The position it reports for the first
        // moments can still be the previous song's (the bar showed a new song at "2:58"),
        // so the new track starts at 0:00 and with its own length.
        val switched = id != null && id != lastMediaId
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
        val positionChanged = switched || !sameItem || kotlin.math.abs(position - st.positionMs) >= 1_000L
        val playerDuration = runCatching { p.duration }.getOrDefault(C.TIME_UNSET)
        val trackDuration = track?.let { (it.durationSec * 1000L).coerceAtLeast(0L) } ?: 0L
        _state.value = st.copy(
            current = track ?: st.current,
            queue = queue,
            index = if (count == 0) st.index
            else if (queueIndex >= 0) queueIndex else p.currentMediaItemIndex.coerceAtLeast(0),
            playing = playingNow,
            buffering = p.playbackState == Player.STATE_BUFFERING,
            durationMs = when {
                playerDuration > 0L && playerDuration != C.TIME_UNSET -> playerDuration
                switched -> trackDuration
                else -> st.durationMs
            },
            // An empty player sits at 0:00, and reading that back would wipe the place the
            // restored song was left at on the bar the app opened on (v2.9.1). A switched
            // track always starts at 0:00 (v2.15.9).
            positionMs = if (switched) 0L else if (positionChanged) position else st.positionMs,
            repeatMode = p.repeatMode,
            shuffle = p.shuffleModeEnabled,
            videoMode = videoMode,
            videoContext = st.videoContext || uriVideo,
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
            // A queued lyric seek for the song that just left never lands on this one.
            pendingSeek?.let { pending ->
                if (!LyricSeek.appliesTo(pending, id)) pendingSeek = null
            }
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
                val inVideo = video || loopFeed
                if (inVideo) videoAudioOnly = false
                _state.value = st.copy(
                    queue = tracks,
                    index = index,
                    current = tracks.getOrNull(index) ?: st.current,
                    playing = p.isPlaying,
                    buffering = p.playbackState == Player.STATE_BUFFERING,
                    durationMs = if (p.duration > 0 && p.duration != C.TIME_UNSET) p.duration else st.durationMs,
                    positionMs = runCatching { p.currentPosition }.getOrDefault(st.positionMs),
                    videoMode = video,
                    videoContext = inVideo,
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

    /**
     * v2.15.37 Spotify Connect: true while the TV link is connected with TV output. Every key
     * and every tapped song then goes to the TV instead of the phone's own player.
     */
    private fun tvOutputActive(): Boolean = TvRoute.routesToTv(TvConnect.state.value)

    /**
     * v2.15.37: stops the phone's own audio without sending anything to the TV - called when a
     * TV link comes up (so both devices never play at once), when the listener switches back
     * to `TV로 다시 출력` and when a tapped song leaves for the TV.
     */
    fun pauseForTv() {
        fadeJob?.cancel()
        runCatching { controller?.pause() }
        runCatching { exo?.pause() }
        if (_state.value.playing) {
            _state.value = _state.value.copy(playing = false, buffering = false)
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
         * The request id a pending lookup was issued with ([showPending]). When it is no
         * longer the newest play request, this call belongs to an older tap and does
         * nothing: the song the listener moved on to keeps playing (v2.15.9).
         */
        requestId: Long? = null
    ) {
        if (requestId != null && !isCurrentPlayRequest(requestId)) {
            PlaybackLog.note("건너뜀", "이전 탭의 재생 요청 도착 · 무시")
            return
        }
        // v2.15.37 Spotify Connect: while the TV is the one output, any song tapped in the
        // app plays on the TV (`play_track`) - the phone never starts its own audio.
        val tvPick = list.getOrNull(startIndex)
        if (tvPick != null && tvOutputActive()) {
            val sent = TvConnect.playTrack(tvPick)
            pauseForTv()
            PlaybackLog.note("TV", "TV에서 재생 · ${tvPick.title.take(24)}")
            TvConnect.toast(if (sent) TvRoute.TOAST_TV_PLAY else "TV로 보내지 못했습니다. 연결을 확인해 주세요")
            return
        }
        // This play is the newest request: every older pending lookup is stale now.
        beginPlayRequest()
        pendingShow = null
        pendingSeek = null
        // One tap starts a whole chain - a queue plan, media items, the controller, the
        // artwork, the recommendations - and any one of them refusing used to close the
        // app from the click itself. The tap now reports what failed instead.
        runCatching {
        // Every row is moved to the one upload the app has settled on for its song, so a
        // list handed in by a radio, a restore or a widget plays the same recording as the
        // search result and the library row for it (v2.0.0).
        val rows = if (musicVideo) list
        else list.map { runCatching { com.velomusic.app.data.OfficialSources.canonical(it) }
            .getOrDefault(it) }
        val plan = QueuePlan.of(rows, startIndex)
        val track = plan.startTrack ?: return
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
        errorRetries.clear()
        ioFailures.clear()
        alternateTried.clear()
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
        alternateJob?.cancel()
        radioJob?.cancel()
        // A press is a press: a gap held between songs and a pause that was still fading
        // out behind it belong to the song before this one. Left running, the fade reached
        // `pause()` a few hundred milliseconds after the new song had started, which is
        // what made a tap on a search result look like it played nothing at all (v2.8.0).
        cancelGap()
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
        // v2.15.14: a new play decides the context. A play from the YouTube tab / video
        // screen is a video queue (every row and every recommendation is a picture); a
        // play from the music tab is not, even if the previous queue was a video.
        videoAudioOnly = false
        _state.value = _state.value.copy(
            queue = plan.queue,
            index = plan.startIndex,
            current = track,
            queueTitle = title,
            videoMode = video,
            videoContext = video || loopFeed,
            buffering = true,
            // The play key shows what was asked for (it will play as soon as it is ready),
            // not a paused song that needs a second tap (v2.15.5).
            playing = !startPaused,
            durationMs = (track.durationSec * 1000L).coerceAtLeast(0L),
            positionMs = startPositionMs.coerceAtLeast(0L),
            error = null,
            notice = null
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
                    durationMs = (nearest.value.durationSec * 1000L).coerceAtLeast(0L),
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
        if (_state.value.videoMode || _state.value.videoContext) return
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
        return ranked.take(INSTANT_ROWS)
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
        if (st.videoMode || st.videoContext) return
        // A chart or a playlist keeps its own rows; only a single-song queue asks for
        // recommendations once its last row is reached.
        if (!QueuePolicy.startsRecommendations(radioMode)) {
            if (st.index < st.queue.lastIndex) return
        }
        if (!radioAsked.add(track.id)) return
        radioJob?.cancel()
        radioJob = scope.launch {
            val items = runCatching { Radio.related(track, taste = autoPlayTaste()) }.getOrDefault(emptyList())
            // v2.15.9: the recommendations belong to the song that asked for them. If the
            // listener has moved to another song while they loaded, they must not be put
            // behind that song's queue.
            if (_state.value.current?.id != track.id) return@launch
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
     */
    fun showPending(
        list: List<Track>,
        startIndex: Int,
        title: String,
        video: Boolean,
        source: ListenSource = ListenSource.Other,
        /** A single tapped song: the rest of the queue becomes recommendations. */
        radio: Boolean = false
    ): Long {
        val plan = QueuePlan.of(list, startIndex)
        // This pending display is the newest play request; a lookup still running for an
        // earlier tap is stale from here on (v2.15.9).
        val requestId = beginPlayRequest()
        val track = plan.startTrack ?: return requestId
        pendingShow = PendingShow(requestId, list, startIndex, title, video, radio, source, track.id)
        currentSource = source
        radioMode = false
        listMode = false
        lastPositionMs = 0L
        pendingSeek = null
        // v2.15.14: the pending display already knows whether this tap is a YouTube video.
        videoAudioOnly = false
        tracksById[track.id] = track
        ArtworkCache.request(track.thumbnail)
        _state.value = _state.value.copy(
            queue = plan.queue,
            index = plan.startIndex,
            current = track,
            queueTitle = title,
            videoMode = video,
            videoContext = video,
            buffering = true,
            playing = false,
            durationMs = (track.durationSec * 1000L).coerceAtLeast(0L),
            // A pending song starts at 0:00 on the bar: it has no playhead until the player
            // actually holds it (v2.15.9).
            positionMs = 0L,
            error = null,
            notice = null
        )
        return requestId
    }

    /**
     * Drops a pending display whose lookup did not become a play (v2.15.9).
     *
     * The screen goes back to what the player really holds: a failed lookup must never leave
     * the tapped song sitting on the player with the previous song's sound and position
     * underneath it.
     */
    fun cancelPending(requestId: Long) {
        if (!isCurrentPlayRequest(requestId)) return
        val pending = pendingShow?.takeIf { it.requestId == requestId }
        if (pending != null) pendingShow = null
        val p = player
        val live = runCatching { p?.mediaItemCount ?: 0 }.getOrDefault(0)
        if (p != null && live > 0) {
            // Back to the song the player really holds.
            runCatching { refresh(p) }
            _state.value = _state.value.copy(buffering = p.playbackState == Player.STATE_BUFFERING)
        } else {
            val st = _state.value
            if (pending == null || st.current?.id == pending.trackId) {
                _state.value = st.copy(
                    current = null,
                    queue = emptyList(),
                    index = 0,
                    buffering = false,
                    playing = false,
                    durationMs = 0L,
                    positionMs = 0L,
                    videoMode = false,
                    videoContext = false
                )
            }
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
        if (!QueuePlan.isPlayable(track)) {
            _state.value = _state.value.copy(notice = "이 곡은 아직 재생할 수 있는 음원을 찾지 못했습니다")
            return
        }
        val st = _state.value
        if (st.current == null || st.queue.isEmpty()) {
            appContext?.let { ctx -> play(ctx, listOf(track), 0, "", source = ListenSource.Other) }
            return
        }
        if (st.current?.id == track.id) {
            _state.value = st.copy(notice = "이미 재생 중인 곡입니다")
            return
        }
        tracksById[track.id] = track
        val existing = st.queue.indexOfFirst { it.id == track.id }
        val at = st.index.coerceIn(0, (st.queue.size - 1).coerceAtLeast(0))
        if (existing >= 0) {
            if (existing == at + 1) {
                _state.value = st.copy(notice = "이미 다음 순서에 있습니다")
                return
            }
            // Removing a row above the playing one moves the playing one up by a place, so
            // the row lands right after it either way.
            val target = if (existing < at) at else at + 1
            moveQueueItem(existing, target)
            _state.value = _state.value.copy(notice = "대기열에서 다음 순서로 옮겼습니다")
            return
        }
        val next = st.queue.toMutableList().also { it.add((at + 1).coerceAtMost(it.size), track) }
        _state.value = st.copy(queue = next, notice = "다음 순서로 재생합니다")
        withController { c ->
            guarded("다음 순서에 넣지 못했습니다") {
                val position = QueuePlan.playerPositionOf(next, at + 1).coerceIn(0, c.mediaItemCount)
                c.addMediaItem(position, buildItem(track, video = st.videoMode && !track.isLocal))
            }
        }
    }

    fun enqueue(track: Track) {        if (!QueuePlan.isPlayable(track)) {
            _state.value = _state.value.copy(notice = "이 곡은 아직 재생할 수 있는 음원을 찾지 못했습니다")
            return
        }
        tracksById[track.id] = track
        val enq = _state.value
        withController { c -> guarded("대기열에 넣지 못했습니다") { c.addMediaItem(buildItem(track, video = enq.videoMode && !track.isLocal)) } }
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
                // v2.15.14: every recommended row added inside a video queue is a picture
                // item (video+audio), never a plain audio Song.
                val wantVideo = st.videoMode && !videoAudioOnly && (st.videoContext || st.videoMode)
                val items = add.filter { it.id !in existing }
                    .map { buildItem(it, video = wantVideo && !it.isLocal) }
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
        radioJob?.cancel()
        radioJob = null
        recoveryJob?.cancel()
        recoveryJob = null
        alternateJob?.cancel()
        alternateJob = null
        cancelGap()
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
        errorRetries.clear()
        ioFailures.clear()
        alternateTried.clear()
        earlyEnds.clear()
        unstickTried.clear()
        stallTries.clear()
        stallSkips.clear()
        bufferingSkips.clear()
        radioAsked.clear()
        tracksById.clear()
        pendingStart = null
        pendingSeek = null
        pendingShow = null
        beginPlayRequest()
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
        if (tvOutputActive()) {
            TvConnect.toggle()
            return
        }
        pressCount++
        pendingAutoPlay = false
        cancelGap()
        val st0 = _state.value
        val c0 = controller
        val live0 = runCatching { c0?.mediaItemCount ?: 0 }.getOrDefault(0)
        val held0 = if (live0 > 0) runCatching { c0?.currentMediaItem?.mediaId }.getOrNull() else null
        val displayed0 = st0.current?.id
        // v2.15.9: the song on screen is not the song the player holds (a tapped song whose
        // lookup is still running after [showPending], or a display that outlived its player
        // item). Pressing Play must start the song on screen - never toggle the previous song
        // the player still has loaded ("재생을 눌러도 안나와 누르기 전 곡이 재생되고든").
        val pendingNow = pendingShow?.takeIf {
            it.trackId == displayed0 && isCurrentPlayRequest(it.requestId)
        }
        if (displayed0 != null && (pendingNow != null || PlayerDisplay.holdsOtherSong(displayed0, live0, held0))) {
            val ctx = appContext
            if (ctx != null) startDisplayed(ctx, st0)
            return
        }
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

    /**
     * Starts the song the screen is showing when the player does not hold it (v2.15.9).
     *
     * A pending tap ([showPending]) starts its own queue - with the flags it was shown with
     * - and any other displayed track lays the state's queue into the player again from the
     * row on screen. Never toggles whatever the player happened to hold before.
     */
    private fun startDisplayed(context: Context, st: PlayerState): Boolean {
        val displayed = st.current ?: return false
        val pending = pendingShow?.takeIf { it.trackId == displayed.id && isCurrentPlayRequest(it.requestId) }
        pendingShow = null
        if (pending != null) {
            PlaybackLog.note("재생", "대기 중인 곡 바로 시작 · ${displayed.title.take(24)}")
            play(
                context,
                pending.queue,
                pending.startIndex,
                pending.title,
                videoItemIndex = if (pending.video) 0 else null,
                radio = pending.radio,
                source = pending.source,
                requestId = pending.requestId
            )
            return true
        }
        val queue = st.queue.ifEmpty { listOf(displayed) }
        val row = st.index.coerceIn(0, queue.lastIndex)
        PlaybackLog.note("재생", "화면의 곡 시작 · ${displayed.title.take(24)}")
        play(context, queue, row, st.queueTitle, source = currentSource)
        return true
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
        if (tvOutputActive()) {
            TvConnect.toggle()
            return
        }
        // A cold process has no queue at all: the session on disk is read back first, so the
        // mini player's key resumes the song where it was left instead of doing nothing.
        restoreSession(context)
        // v2.15.9: the screen is showing a pending song the player has not started yet. The
        // key starts that song, not whatever the player still holds.
        val st0 = _state.value
        val pendingNow = pendingShow?.takeIf {
            it.trackId == st0.current?.id && isCurrentPlayRequest(it.requestId)
        }
        if (pendingNow != null && startDisplayed(context.applicationContext, st0)) return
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
        if (tvOutputActive()) {
            TvConnect.next()
            return
        }
        pressCount++
        cancelGap()
        withController { c ->
            guarded("다음 곡으로 넘어가지 못했습니다") {
                if (c.hasNextMediaItem()) c.seekToNextMediaItem()
                else if (c.repeatMode == Player.REPEAT_MODE_ALL && c.mediaItemCount > 0) c.seekTo(0, 0)
            }
        }
    }

    fun previous() {
        if (tvOutputActive()) {
            TvConnect.prev()
            return
        }
        pressCount++
        cancelGap()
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
                if (controller != null && live > 0) {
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
                    // v2.15.14: a recommendation tapped in the watch screen's list moves to
                    // a picture item. If that row was still an audio item (queued in audio
                    // mode), it is turned back into video+audio before seeking to it.
                    val item = c.getMediaItemAt(position)
                    if (st.videoContext && st.videoMode && !track.isLocal && QueuePlan.isPlayable(track) &&
                        !StreamResolver.isVideoHost(item.localConfiguration?.uri?.host)
                    ) {
                        c.replaceMediaItem(position, buildItem(track, video = true))
                    }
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

    /**
     * Moves the playhead to [ms] (the progress bar, the video page).
     *
     * v2.15.9: the seek only happens on the track the player really holds and is READY on;
     * while the song is still loading it is queued against that exact track ([pendingSeek])
     * and applied when that track is READY, clamped inside its length. Before, a late lyric
     * line tapped while loading could land past the stream's end and make the player report
     * the end of the song, which advanced to the next one.
     */
    fun seekToPosition(ms: Long) {
        if (tvOutputActive()) {
            TvConnect.seek(ms)
            return
        }
        requestSeek(ms, expectTrackId = null)
    }

    /**
     * A lyric line tapped on the lyrics of [trackId]: ignored when that is no longer the
     * song on screen (the words the finger touched belonged to the previous song).
     */
    fun seekToLyric(trackId: String?, ms: Long) {
        if (tvOutputActive()) {
            TvConnect.seek(ms)
            return
        }
        val current = _state.value.current?.id
        if (!trackId.isNullOrBlank() && current != null && trackId != current) {
            PlaybackLog.note("건너뜀", "이전 곡 가사 탭 무시")
            return
        }
        requestSeek(ms, expectTrackId = trackId)
    }

    private fun requestSeek(ms: Long, expectTrackId: String?) {
        val target = ms.coerceAtLeast(0L)
        withController { c ->
            val st = _state.value
            val trackId = st.current?.id
            // The lyric tap was rendered for a song the screen has already moved past.
            if (!expectTrackId.isNullOrBlank() && trackId != null && expectTrackId != trackId) {
                return@withController
            }
            val playerTrackId = runCatching { c.currentMediaItem?.mediaId }.getOrNull()
            val count = runCatching { c.mediaItemCount }.getOrDefault(0)
            val state = runCatching { c.playbackState }.getOrDefault(Player.STATE_IDLE)
            val duration = runCatching { c.duration }.getOrDefault(C.TIME_UNSET)
            when (val decision = LyricSeek.decide(trackId, target, playerTrackId, count, state, duration)) {
                is LyricSeek.Decision.Apply -> {
                    lastSeekAt = android.os.SystemClock.elapsedRealtime()
                    guarded("그 위치로 이동하지 못했습니다") { c.seekTo(decision.positionMs) }
                }
                is LyricSeek.Decision.Queue -> {
                    // Still loading / changing to this song: remember where the listener
                    // pointed and move there once that exact track is READY. Never seek a
                    // loading player past its end.
                    pendingSeek = decision.pending
                    PlaybackLog.note("이동 예약", "준비 후 · ${decision.pending.targetMs / 1000}초")
                }
                LyricSeek.Decision.Ignore -> {}
            }
        }
    }

    fun cycleRepeat() {
        if (tvOutputActive()) {
            TvConnect.cycleRepeat()
            return
        }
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
        if (tvOutputActive()) {
            TvConnect.shuffle()
            return
        }
        withController { c -> guarded("셔플을 바꾸지 못했습니다") { c.shuffleModeEnabled = !c.shuffleModeEnabled } }
    }

    fun currentPosition(): Long = runCatching { controller?.currentPosition ?: 0L }.getOrDefault(0L)

    /**
     * The playhead of the track with [trackId], or 0 while the player is not holding that
     * track (v2.15.9).
     *
     * A pending song (shown before its lookup finished) or a track change in flight must
     * never borrow the playhead of the song the player still holds - that is how the bar
     * showed the new song at "2:58 / 3:01".
     */
    fun positionFor(trackId: Any?): Long {
        val id = trackId as? String ?: return 0L
        val c = controller ?: return 0L
        val held = runCatching { c.currentMediaItem?.mediaId }.getOrNull()
        val position = if (held == id) runCatching { c.currentPosition }.getOrDefault(0L) else 0L
        return PlayerDisplay.positionFor(id, held, position)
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
            // Turning the picture on for a YouTube video (from the player or a menu) makes
            // this a video queue from here on: the next recommendation is a picture too.
            videoAudioOnly = false
            if (track.kind != TrackKind.MUSIC) _state.value = st.copy(videoContext = true)
            val cached = StreamResolver.cached(track.id)
            if (cached == null) {
                _state.value = st.copy(buffering = true, videoContext = track.kind != TrackKind.MUSIC || st.videoContext)
                scope.launch {
                    val data = runCatching {
                        kotlinx.coroutines.withContext(Dispatchers.IO) { StreamResolver.player(track.id, needVideo = true) }
                    }.getOrNull()
                    applyVideoMode(context, track, on, data != null && StreamResolver.canPlayVideo(data))
                }
                return
            }
            if (!StreamResolver.canPlayVideo(cached)) {
                // v2.15.35: no bogus "video not supported" notice - the audio keeps playing.
                return
            }
        } else {
            // Turning the picture off does not need a new stream: the muxed item that is
            // playing keeps going and only its video track is switched off. Replacing the
            // item here used to re-prepare at 0:00, which is what left the notification
            // spinning while the audio had already stopped.
            // v2.15.14: inside a video queue this is "listen to it as audio", not leaving
            // the video context: the recommendations stay YouTube videos, the picture
            // just stays off until the listener turns it back on.
            if (st.videoContext) videoAudioOnly = true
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

    /**
     * v2.15.35: re-resolves the picture that is playing at the quality the listener just
     * picked in the watch screen (자동 · 1080p · 720p · 480p · 360p).
     *
     * The old answer and its urls are dropped first so StreamResolver chooses the new cap;
     * the item is replaced at the same position and playhead, so the song does not restart.
     */
    fun applyVideoQuality(context: Context) {
        val c = controller ?: return
        val st = _state.value
        val track = st.current ?: return
        if (track.isLocal || !st.videoMode || !QueuePlan.isPlayable(track)) return
        StreamResolver.forget(track.id)
        val index = c.currentMediaItemIndex
        if (index !in 0 until runCatching { c.mediaItemCount }.getOrDefault(0)) return
        val at = runCatching { c.currentPosition }.getOrDefault(0L)
        val wasPlaying = runCatching { c.isPlaying }.getOrDefault(true)
        guarded("화질을 바꾸지 못했습니다") {
            c.replaceMediaItem(index, buildItem(track, video = true))
            c.prepare()
            if (at > 0L) c.seekTo(index, at)
            if (wasPlaying) c.play() else c.pause()
        }
        _state.value = _state.value.copy(buffering = true)
        PlaybackLog.note("영상", "화질 변경 · ${StreamResolver.VideoQuality.inlineLabel(StreamResolver.VideoQuality.inlineCap)} · ${track.title.take(20)}")
    }

    /**
     * Every waiting item of a video queue is a picture item (v2.15.14).
     *
     * Turning the picture back on converts the rows already queued behind the current one,
     * so the next recommended video opens its frame at once instead of playing as the audio
     * item it was while the listener was listening only.
     */
    private fun convertPendingToVideo(c: Player) {
        val st = _state.value
        if (!st.videoContext) return
        val current = runCatching { c.currentMediaItemIndex }.getOrDefault(-1)
        val count = runCatching { c.mediaItemCount }.getOrDefault(0)
        for (i in 0 until count) {
            if (i == current) continue
            val item = runCatching { c.getMediaItemAt(i) }.getOrNull() ?: continue
            if (StreamResolver.isVideoHost(item.localConfiguration?.uri?.host)) continue
            val track = tracksById[item.mediaId] ?: continue
            if (track.isLocal || !QueuePlan.isPlayable(track)) continue
            runCatching { c.replaceMediaItem(i, buildItem(track, video = true)) }
        }
    }

    /**
     * Makes the item that just became current a picture item when it was still audio.
     *
     * The watch screen stays mounted across a video transition only while the current
     * item really carries video; if a recommendation entered the timeline as an audio
     * item (it was queued before the picture was turned back on, or while the listener
     * was in audio mode) this re-binds it as video+audio and starts it from the top.
     */
    private fun ensureVideoItem(p: Player, track: Track): Boolean {
        val item = p.currentMediaItem ?: return false
        if (StreamResolver.isVideoHost(item.localConfiguration?.uri?.host)) return false
        if (track.isLocal || !QueuePlan.isPlayable(track)) return false
        // v2.15.17 (Y5): one re-bind per item. A transition that kept landing on an audio
        // item (the build still had no picture for it) used to replace + prepare + play on
        // every event: a loop that restarted the song. After one try the item stays sound
        // and the card says why instead.
        if (!videoRebindDone.add(track.id)) {
            _state.value = _state.value.copy(videoMode = false)
            PlaybackLog.note("영상", "재바인딩 1회 제한 · 오디오 유지 · ${track.title.take(20)}")
            return false
        }
        if (!canShowVideo(track)) {
            // The player answer in hand says this upload has no picture at all.
            _state.value = _state.value.copy(videoMode = false)
            return false
        }
        val index = runCatching { p.currentMediaItemIndex }.getOrDefault(-1)
        if (index !in 0 until runCatching { p.mediaItemCount }.getOrDefault(0)) return false
        val at = runCatching { p.currentPosition }.getOrDefault(0L)
        val ok = runCatching {
            p.replaceMediaItem(index, buildItem(track, video = true))
            p.prepare()
            if (at > 0L) p.seekTo(index, at)
            p.play()
        }.isSuccess
        if (ok) _state.value = _state.value.copy(videoMode = true, buffering = true)
        PlaybackLog.note("영상", if (ok) "전환된 영상을 화면 항목으로 다시 붙임 · ${track.title.take(20)}" else "영상 항목 재바인딩 실패")
        return ok
    }

    private fun applyVideoMode(context: Context, track: Track, on: Boolean, supported: Boolean) {
        val c = controller ?: return
        val st = _state.value
        // v2.15.9: the picture lookup ran in the background while the listener could have
        // moved to another song. Its answer belongs to the song that is no longer on screen
        // and must never replace the item that is playing now.
        val liveId = runCatching { c.currentMediaItem?.mediaId }.getOrNull()
        if (st.current?.id != track.id || liveId != track.id) {
            _state.value = _state.value.copy(buffering = false)
            return
        }
        if (!supported || !QueuePlan.isPlayable(track)) {
            _state.value = st.copy(buffering = false)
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
            if (on) convertPendingToVideo(c)
            _state.value = _state.value.copy(videoMode = on, buffering = false)
            return
        }
        guarded("화면 모드를 바꾸지 못했습니다") {
            c.replaceMediaItem(index, buildItem(track, on))
            c.prepare()
            c.seekTo(index, position)
            if (wasPlaying) c.play()
        }
        if (on) {
            runCatching {
                c.trackSelectionParameters = c.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                    .build()
            }
            convertPendingToVideo(c)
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

    /** How many rows behind the playing song are warmed in the background. */
    private val PREFETCH_QUEUE = 15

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
        // v2.15.14: a YouTube video queue asks YouTube's algorithm for the next videos and
        // nothing else. VeloMusic's music pools (device library, iTunes chart, music
        // radio) never fill a video queue.
        val video = st.videoContext
        val recent = runCatching {
            LibraryStore.get(ctx).state.value.recent.take(30).mapTo(HashSet()) { it.id }
        }.getOrDefault(emptySet())
        val queued = st.queue.mapTo(HashSet()) { it.id }
        val taste = autoPlayTaste()
        // v2.15.13 흥미 하락 감지: 연속 스킵·질림 쿨다운의 곡은 자동 대기열 풀에서 빠진다.
        val sat = com.velomusic.app.data.SatisfactionCenter.current()

        val pools = ArrayList<EndlessQueue.Pool>()
        fun pick(): List<Track> = EndlessQueue.pick(pools, queued, recent, seed.id, limit = need)

        // 1. The song's own radio: YouTube Music's related songs (or, for a video, YouTube's
        //    related videos), then the same artist. This is the answer that belongs here.
        val radio = runCatching {
            if (video) Radio.relatedVideos(seed, QueueDepth.BATCH)
            else Radio.extend(seed, st.queue, recent, need, taste = taste)
        }.getOrDefault(emptyList())
        // v2.15.12 70/30 탐색 비율: the automatic queue mixes the device's familiar taste
        // (liked + recent, satisfaction-ranked) 70% with the radio's new/similar rows 30%
        // ([ExploreMix]). Same-artist spacing is applied to the whole refill at the end.
        val familiar = if (video) emptyList() else runCatching {
            val lib = LibraryStore.get(ctx).state.value
            val pool = (lib.favorites + lib.recent)
                .filter { it.kind == TrackKind.MUSIC && QueuePlan.isPlayable(it) && !it.isLocal }
                .distinctBy { QueuePlan.songKey(it) }
                .filter { it.id != seed.id && it.id !in queued && it.id !in recent }
                .let { if (sat != null) sat.usable(it) else it }
            if (sat != null) sat.rank(pool) else pool
        }.getOrDefault(emptyList())
        val explore = radio.filter {
            it.id != seed.id && it.id !in queued && it.id !in recent && QueuePlan.isPlayable(it) &&
                (sat == null || !sat.cooling(it))
        }
        val firstPool = if (!video && familiar.isNotEmpty()) {
            com.velomusic.app.data.ExploreMix.mix(familiar, explore, need)
        } else if (sat != null) sat.usable(radio) else radio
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

        // 3. The device's own music, which plays with no network at all. Not for a video
        //    queue: its next row has to be a YouTube recommendation, not a song.
        if (!video && rows.size < need) {
            val library = LibraryStore.get(ctx).state.value.let { lib ->
                (lib.favorites + lib.recent)
                    .filter { it.kind == TrackKind.MUSIC && QueuePlan.isPlayable(it) }
                    .distinctBy { it.id }
                    .let { if (sat != null) sat.usable(it) else it }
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
        if (!video && rows.size < need) {
            val chart = runCatching {
                ITunes.topSongs(20).mapNotNull { song -> runCatching { ITunes.match(song) }.getOrNull() }
                    .filter { it.id.isNotBlank() && !it.needsMatch }
                    .let { if (sat != null) sat.usable(it) else it }
            }.getOrDefault(emptyList())
            pools += EndlessQueue.Pool(chart)
            rows = pick()
        }
        if (video) {
            // A video queue ends where YouTube's answer ends: no repeats, no music. The
            // watch screen retries and asks again for this video's recommendations.
            return rows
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
    private fun holdForGap() {
        val ctx = appContext ?: return
        val gap = runCatching { SettingsStore.get(ctx).autoPlayGapSec }.getOrDefault(0)
        val now = player ?: return
        val at = runCatching { now.currentPosition }.getOrDefault(0L)
        // In the background the transition event can arrive a second late. The gap is only
        // held while the next song has not started to sound yet; past that point the song
        // simply plays through (v2.10.0).
        if (!TrackGap.shouldHold(gap, at)) {
            if (gap > 0) {
                PlaybackLog.note(
                    "간격",
                    "전환 뒤 ${at / 1000}.${(at % 1000) / 100}초에 도착 · 곡을 끊지 않고 건너뜀"
                )
            }
            return
        }
        val pressedAt = pressCount
        gapJob?.cancel()
        // v2.15.12: 쉬기 전에 다음 곡의 첫 음이 나오지 않게 - 전환이 끝난 순간 바로 볼륨을
        // 0으로 잠그고 playWhenReady=false로 세운 뒤 0:00으로 되돌린다. 예전에는 다음 곡이
        // 먼저 소리를 낸 뒤 pause()해서 "한 박자 들리고 1초 끊겼다 다시 재생"처럼 들렸다.
        // 초기화가 끝난 0:00에서, 쉬기가 끝나면 한 번에 play()한다.
        gapMuted = true
        runCatching { now.volume = 0f }
        runCatching { now.playWhenReady = false }
        runCatching { now.seekTo(TrackGap.RESTART_MS) }
        PlaybackLog.note("간격", "다음 곡 첫 음 전에 ${gap}초 쉽니다 · 0:00부터 한 번에 재생")
        gapJob = scope.launch {
            delay(gap * 1000L)
            if (pressedAt != pressCount) {
                restoreGapVolume()
                return@launch
            }
            val p = player
            if (p != null) {
                runCatching { p.seekTo(TrackGap.RESTART_MS) }
                runCatching { p.volume = sanitizeVolume(lastVolume, 1f) }
                gapMuted = false
                runCatching { if (!p.isPlaying) p.play() }
            } else {
                withController { c ->
                    guarded("다음 곡을 이어가지 못했습니다") {
                        runCatching { c.seekTo(TrackGap.RESTART_MS) }
                        runCatching { c.volume = sanitizeVolume(lastVolume, 1f) }
                        gapMuted = false
                        if (!c.isPlaying) c.play()
                    }
                }
            }
        }
    }

    /** v2.15.12: puts the player's own volume back after a gap silenced it. */
    private fun restoreGapVolume() {
        if (!gapMuted) return
        gapMuted = false
        val volume = sanitizeVolume(lastVolume, 1f)
        player?.let { p -> runCatching { p.volume = volume } }
        controller?.let { c -> runCatching { c.volume = volume } }
    }

    /** Cancels a held gap and gives the sound back (v2.15.12). */
    private fun cancelGap() {
        gapJob?.cancel()
        gapJob = null
        restoreGapVolume()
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
     * v2.15.12: asks for a different playable upload of the song that is failing.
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
        alternateJob?.cancel()
        alternateJob = scope.launch {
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

    private var alternateJob: Job? = null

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
        // v2.15.10 (Mochy Music pipeline): a 416 (the range request is past the stream's
        // end) and a 403/410 (the googlevideo url expired or was refused) are answered by
        // clearing this song's url and its disk cache bytes first and asking for a fresh url
        // once more - up to MAX_RETRY_PER_SONG times, 1s apart. Only then does the general
        // skip/next/stop recovery take over.
        val status = PlaybackRecovery.httpStatusOf(error)
        val kind = PlaybackRecovery.classify(error.errorCode, status)
        // v2.15.17 (Y3): every failure of a picture item goes into the diagnosis log with the
        // ExoPlayer code, the HTTP status the stream answered and the velo uri - so "목록은
        // 뜨고 재생만 안 됨" can be read off the log without reproducing it.
        runCatching {
            val host = p.currentMediaItem?.localConfiguration?.uri?.host
            val st0 = _state.value
            if (st0.videoContext || st0.videoMode || StreamResolver.isVideoHost(host)) {
                val uri = p.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                PlaybackLog.note(
                    "영상",
                    "ExoPlayer ${error.errorCodeName}(${error.errorCode})" +
                        (if (status != null) " · HTTP $status" else "") +
                        " · " + uri.take(48) + " · " + (error.cause?.message?.take(40) ?: "")
                )
            }
        }
        // v2.15.12: two ERROR_CODE_IO_UNSPECIFIED in a row on the same videoId - the id is not
        // serving this phone. The client that issued the stream is demoted (client fallback)
        // and another upload of the same song is asked for instead of retrying the same
        // broken id until the song is skipped.
        if (id != null && PlaybackRecovery.isIoUnspecified(error.errorCodeName)) {
            StreamUrlCache.get("audio", id)?.userAgent?.let { StreamResolver.penalizeAgent(it) }
            val streak = (ioFailures[id] ?: 0) + 1
            ioFailures[id] = streak
            if (PlaybackRecovery.shouldSwitchVideo(error.errorCodeName, streak) && tryAlternateVideo(id)) {
                PlaybackLog.note("대체 음원", "${error.errorCodeName} ${streak}회 연속 · $id 대신 다른 음원 찾기")
                return
            }
        }
        if (id != null && (PlaybackRecovery.wantsFreshUrl(kind) ||
                (kind == PlaybackRecovery.Kind.RETRYABLE_NETWORK && status == null))) {
            val tries = errorRetries[id] ?: 0
            if (PlaybackRecovery.shouldRetry(tries)) {
                errorRetries[id] = tries + 1
                consecutiveFailures = 0
                val at = runCatching { p.currentPosition }.getOrDefault(0L)
                PlaybackLog.note(
                    "복구",
                    "${if (status != null) "HTTP $status" else error.errorCodeName} · " +
                        "캐시 정리 후 새 URL (${tries + 1}/${PlaybackRecovery.MAX_RETRY_PER_SONG}) · ${at / 1000}초 지점"
                )
                performAggressiveCacheClear(id)
                _state.value = _state.value.copy(buffering = true, error = null)
                mainHandler.postDelayed({
                    runCatching {
                        val pos = p.currentPosition
                        p.prepare()
                        if (pos > 0) p.seekTo(pos)
                        if (p.playWhenReady) p.play()
                    }
                }, PlaybackRecovery.RETRY_DELAY_MS)
                return
            }
        }
        val retryable = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        val canRetrySame = retryable && id != null && retried.add(id)
        consecutiveFailures += 1
        val st = _state.value
        val row = QueuePlan.nextPlayableIndex(st.queue, st.index)
        val step = PlaybackGuard.onError(
            consecutiveFailures,
            canRetrySame,
            hasNextTimelineItem(p),
            row >= 0
        )
        PlaybackLog.note(
            "오류",
            "${error.errorCodeName} 실패 $consecutiveFailures/${PlaybackGuard.MAX_CONSECUTIVE_FAILURES} → $step"
        )
        when (step) {
            PlaybackGuard.Recovery.RetrySame -> {
                // The stream url probably died (403 after a while, or a wrong agent).
                // Drop it and try once more from a fresh player response.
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
     * v2.15.10 (Mochy Music pipeline): the attack cache clear before a retry.
     *
     * Drops the in-memory stream url ([StreamUrlCache]), the song's disk cache entry
     * (`media_cache`) and the resolver's cached player answer, so the next prepare asks
     * YouTube for a brand new googlevideo url instead of handing back the expired one or
     * reading the same truncated bytes again.
     */
    private fun performAggressiveCacheClear(mediaId: String) {
        runCatching { StreamResolver.invalidate(mediaId) }
        appContext?.let { ctx ->
            runCatching { PlaybackCache.forget(ctx, mediaId) }
            runCatching { PlaybackCache.clearFormatMark(PlaybackCache.cacheKeyFor("audio", mediaId)) }
            runCatching { PlaybackCache.clearFormatMark(PlaybackCache.cacheKeyFor("video", mediaId)) }
        }
        PlaybackLog.note("캐시", "공격적 초기화 · URL·곡 캐시 삭제 후 재해석")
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
            // A queued lyric seek for the song that just left never lands on this one.
            pendingSeek?.let { pending ->
                if (!LyricSeek.appliesTo(pending, mediaItem?.mediaId)) pendingSeek = null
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
                    unstickTried.remove(id)
                    stallTries.remove(id)
                    stallSkips.remove(id)
                    bufferingSkips.remove(id)
                    errorRetries.remove(id)
                    ioFailures.remove(id)
                    alternateTried.remove(id)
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
            ensureAutoPlay(player)
            if (player.playbackState == Player.STATE_READY) {
                // A fresh, working stream: allow one retry again for this item later.
                player.currentMediaItem?.mediaId?.let { retried.remove(it) }
                player.currentMediaItem?.mediaId?.let { earlyEnds.remove(it) }
                player.currentMediaItem?.mediaId?.let { errorRetries.remove(it) }
                player.currentMediaItem?.mediaId?.let { ioFailures.remove(it) }
                player.currentMediaItem?.mediaId?.let { alternateTried.remove(it) }
                // One song that played is not a run of failures (v2.9.2).
                consecutiveFailures = 0
                emptyRefills = 0
                // v2.15.9: a lyric seek asked for while this song was loading lands now,
                // clamped inside the track's real length, and only on the exact track it
                // was asked for. Anything else is dropped: it was for another song.
                pendingSeek?.let { pending ->
                    val readyId = runCatching { player.currentMediaItem?.mediaId }.getOrNull()
                    val duration = runCatching { player.duration }.getOrDefault(C.TIME_UNSET)
                    val position = LyricSeek.resolvePending(pending, readyId, duration)
                    pendingSeek = null
                    if (position != null) {
                        lastSeekAt = android.os.SystemClock.elapsedRealtime()
                        PlaybackLog.note("이동", "준비 후 가사 위치 · ${position / 1000}초")
                        runCatching { player.seekTo(position) }
                    }
                }
                // Keep the queue ahead of the player: a short timeline behind a long queue is
                // what let the music stop after two songs while the screen showed more (v2.9.2).
                maybeRefill()
            }
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                val item = player.currentMediaItem
                // A queued seek for the previous song never lands on this one.
                pendingSeek?.let { pending ->
                    if (!LyricSeek.appliesTo(pending, item?.mediaId)) pendingSeek = null
                }
                val track = item?.mediaId?.let { tracksById[it] }
                if (track != null) {
                    val now = _state.value
                    if (showsPictureFor(now)) {
                        // v2.15.14: inside a video queue (YouTube tab, the video screen,
                        // Loop) every transition keeps the picture on. Before, this set
                        // videoMode = false on the first transition, which closed the
                        // watch screen and left the next recommended video showing only
                        // its thumbnail in the audio player.
                        if (!now.videoMode) _state.value = now.copy(videoMode = true)
                        ensureVideoItem(player, track)
                    } else if (now.videoMode && !loopFeed) {
                        // A music queue where the listener turned the picture on for one
                        // song only: the next song is audio again, as before (v2.10.0).
                        _state.value = now.copy(videoMode = false)
                    }
                    // The player's timeline index is not the queue's row when the queue holds
                    // catalogue rows the timeline skipped: the app's index is the row that
                    // matches the song (v2.15.1).
                    val queueRow = _state.value.queue.indexOfFirst { it.id == track.id }
                    _state.value = _state.value.copy(
                        current = track,
                        index = if (queueRow >= 0) queueRow else player.currentMediaItemIndex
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
                val endedEarly = EarlyStop.cutShort(
                    runCatching { player.currentPosition }.getOrDefault(0L),
                    runCatching { player.duration }.getOrDefault(C.TIME_UNSET)
                )
                val itemId = player.currentMediaItem?.mediaId
                if (endedEarly && itemId != null) {
                    // v2.15.10: a second early end used to skip straight to the next song (the
                    // one-shot earlyEnds set). Now the same song is retried at its saved
                    // position with a fresh url/cache up to MAX_RETRY_PER_SONG times, 1s apart;
                    // only when that is exhausted does the queue move on.
                    val tries = errorRetries[itemId] ?: 0
                    if (PlaybackRecovery.shouldRetry(tries)) {
                        errorRetries[itemId] = tries + 1
                        val at = runCatching { player.currentPosition }.getOrDefault(0L)
                        _state.value = _state.value.copy(playing = false, buffering = true)
                        performAggressiveCacheClear(itemId)
                        PlaybackLog.note(
                            "복구",
                            "일찍 끊긴 스트림 · ${at / 1000}초 지점에서 다시 " +
                                "(${tries + 1}/${PlaybackRecovery.MAX_RETRY_PER_SONG})"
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
                        }, PlaybackRecovery.RETRY_DELAY_MS)
                        return@onEvents
                    }
                    earlyEnds.add(itemId)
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
 * The one rule that decides whether the player shows the picture (v2.15.14).
 *
 * Inside a YouTube video queue the picture stays across transitions unless the listener
 * explicitly chose "오디오로 듣기"; Loop's feed is always pictures; a music queue only shows
 * the picture for the one song the listener turned it on for. Kept separate from
 * PlaybackManager so the rule can be tested without the Android player attached.
 */
object VideoPictureRule {
    fun showsPicture(videoContext: Boolean, videoMode: Boolean, audioOnly: Boolean, loopFeed: Boolean): Boolean =
        loopFeed || (videoContext && !audioOnly)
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

    /** v2.15.12: the next song always restarts from 0:00 after the held gap. */
    const val RESTART_MS = 0L

    /** Whether a gap of [gapSec] seconds is held in front of the next song at [positionMs]. */
    fun shouldHold(gapSec: Int, positionMs: Long): Boolean = gapSec > 0 && mayHold(positionMs)

    /** How close to the end of a song its next item is "about to start" (v2.15.7). */
    const val EVE_MS = 4_000L

    fun mayHold(positionMs: Long): Boolean = positionMs in 0..HOLD_WINDOW_MS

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

    /** A long song may lose this share of its length and still be a real ending. */
    const val MARGIN_SHARE = 0.06

    /** v2.15.10: more than ten seconds still left in the song is always a cut, never an ending. */
    const val LONG_REMAIN_MS = 10_000L

    fun cutShort(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L || durationMs == C.TIME_UNSET) return false
        if (positionMs <= 0L) return true
        val margin = durationMs - positionMs
        val allowed = maxOf(NEAR_END_MS, (durationMs * MARGIN_SHARE).toLong())
        return margin > allowed || margin > LONG_REMAIN_MS
    }
}
