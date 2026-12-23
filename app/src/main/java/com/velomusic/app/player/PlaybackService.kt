package com.velomusic.app.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import com.velomusic.app.AppForeground
import com.velomusic.app.MainActivity
import com.velomusic.app.R
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The one audio chain this app plays through.
 *
 * The sink carries the 실험실 mono processor for the whole session; the switch only changes
 * the processor's flag, so mono can be turned on and off in the middle of a song without
 * touching the queue or the session id.
 */
@UnstableApi
private class VeloRenderersFactory(context: android.content.Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: android.content.Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setAudioProcessors(arrayOf(com.velomusic.app.audio.SpatialLab.monoProcessor))
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .build()
}

/**
 * Foreground media session: keeps audio playing with the screen off, drives the lock
 * screen / notification controls and the headset buttons.
 *
 * The session also publishes one custom button - the heart - next to the transport keys
 * in the media notification, which is the slot the Android 13 media panel and Samsung's
 * now bar draw. It mirrors the app's liked songs and writes back to the same store, so a
 * tap in the notification and a tap in the player are the same action.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private var libraryJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The heart's command as the notification sends it. */
    companion object {
        const val ACTION_TOGGLE_FAVORITE = "com.velomusic.app.TOGGLE_FAVORITE"

        /** The channel and the notice id the media notification uses. */
        const val PLAYBACK_CHANNEL = "velo_playback"
        const val PLAYBACK_NOTICE_ID = 1300

        /** Exposed for the unit test that checks the command's shape. */
        fun favoriteCommand(): SessionCommand = SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY)
    }

    override fun onCreate() {
        super.onCreate()

        PlaybackLog.note("서비스", "시작 · " + (if (AppForeground.visible) "앱 화면" else "백그라운드"))
        runCatching { com.velomusic.app.LaunchTrace.mark("재생 서비스") }

        // The notice's own channel at the lowest importance that is still a media notice:
        // no sound, no heads-up, and One UI keeps it while the song plays (v2.9.3).
        runCatching { ensurePlaybackChannel() }

        // v2.15.9: fast start (750ms to first sound, 1.5s after a rebuffer) with a still
        // generous 15s/60s window - see PlaybackTuning.
        val loadControl = PlaybackTuning.newLoadControl()

        val exo = ExoPlayer.Builder(this)
            // Video items that YouTube only serves as a picture stream plus a sound stream
            // are joined here; every other item is prepared exactly as before.
            .setMediaSourceFactory(VeloMediaSourceFactory(this))
            .setLoadControl(loadControl)
            // 실험실 > 모노 오디오 lives in this one processor for the whole session: the
            // switch flips its flag, not the player, so turning mono on never interrupts
            // the song. It has to be in the renderer's sink, which is where the PCM of every
            // song in this session passes.
            .setRenderersFactory(VeloRenderersFactory(this))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .setSpatializationBehavior(
                        if (com.velomusic.app.data.SettingsStore.get(this).spatialAudio.value) 1 else 0
                    )
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            // WAKE_MODE_NETWORK is kept for background streaming quality: media3 holds the
            // CPU wake lock and the Wi-Fi lock only while playWhenReady is true AND the player
            // is BUFFERING or READY (ExoPlayerImpl.updateWakeAndWifiLock), and releases both
            // the moment a song is paused or the player goes idle/ended. What kept the phone
            // awake after pause (v2.15.8) was not this lock but the app's own always-on loops -
            // now gated by PowerPolicy and cancelled when the task is swiped away below.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player = exo
        // The listener's own volume, kept from the last session (v2.5.0).
        runCatching {
            exo.volume = com.velomusic.app.data.SettingsStore.get(this).playerVolume
        }

        val notification = DefaultMediaNotificationProvider.Builder(this)
            .setNotificationId(PLAYBACK_NOTICE_ID)
            .setChannelId(PLAYBACK_CHANNEL)
            .setChannelName(R.string.playback_channel_name)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_stat_velo)
            }
        setMediaNotificationProvider(notification)

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val mediaSession = MediaSession.Builder(this, exo)
            .setSessionActivity(sessionActivity)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult =
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailablePlayerCommands(
                            MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                                .add(Player.COMMAND_SET_MEDIA_ITEM)
                                .add(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                                .build()
                        )
                        .setAvailableSessionCommands(
                            MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                                .buildUpon()
                                .add(favoriteCommand())
                                .build()
                        )
                        .build()

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle
                ): com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.SessionResult> {
                    if (customCommand.customAction == ACTION_TOGGLE_FAVORITE) {
                        toggleFavorite()
                        return com.google.common.util.concurrent.Futures.immediateFuture(
                            androidx.media3.session.SessionResult(
                                androidx.media3.session.SessionResult.RESULT_SUCCESS
                            )
                        )
                    }
                    return super.onCustomCommand(session, controller, customCommand, args)
                }
            })
            .build()

        session = mediaSession
        PlaybackManager.attach(this, exo, mediaSession)
        refreshFavoriteButton()

        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                refreshFavoriteButton()
                broadcastVeloMapsState()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                refreshFavoriteButton()
                broadcastVeloMapsState()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                broadcastVeloMapsState()
            }
        })

        // A like made anywhere else (the player, the shelf, the sheet) redraws the heart on
        // the notification at the same moment.
        libraryJob = scope.launch {
            LibraryStore.get(this@PlaybackService).state.collectLatest { refreshFavoriteButton() }
        }
    }

    /** The song the session is on, from the app's own state (it carries the artist etc.). */
    private fun currentTrack(): Track? = PlaybackManager.state.value.current

    /**
     * Velo Maps navigation's mini music bar (v2.15.6): tells only the Velo Maps package what
     * is playing (title · artist · playing). Sent to that package only, never broadcast-wide.
     */
    private fun broadcastVeloMapsState() {
        runCatching {
            val track = currentTrack()
            val playing = runCatching { session?.player?.isPlaying == true }.getOrDefault(false)
            val i = Intent("com.velomusic.app.PLAYBACK_STATE").apply {
                setPackage("com.lkgroup.velomaps")
                putExtra("title", track?.title ?: "")
                putExtra("artist", track?.artist ?: "")
                putExtra("playing", playing)
            }
            sendBroadcast(i)
        }
    }

    private fun isFavorite(): Boolean {
        val track = currentTrack() ?: return false
        return runCatching { LibraryStore.get(this).state.value.isFavorite(track.id) }.getOrDefault(false)
    }

    private fun toggleFavorite() {
        val track = currentTrack() ?: return
        runCatching { LibraryStore.get(this).toggleFavorite(track) }
        refreshFavoriteButton()
    }

    /** Rewrites the one custom button so its icon matches the current song's like state. */
    private fun refreshFavoriteButton() {
        // This runs on every state change, including the moment a song starts; a refused
        // session command must never be the reason the app closes there.
        runCatching {
            val s = session ?: return
            val track = currentTrack()
            val liked = isFavorite()
            val button = CommandButton.Builder()
                .setDisplayName(if (liked) "좋아요 취소" else "좋아요")
                .setIconResId(if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline)
                .setSessionCommand(favoriteCommand())
                .setEnabled(track != null)
                .build()
            s.setCustomLayout(listOf(button))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /**
     * The notice is brought to the front here, and this is the call Android 12 refuses when
     * the app is in the background.
     *
     * `ForegroundServiceStartNotAllowedException` extends `IllegalStateException`, and it is
     * thrown on the main thread from inside the service: unhandled, it closed the app at the
     * moment a song started after the task had been swiped away - the crash the listener
     * reported as "백그라운드 재생이 계속 끊겨" / "앱이 꺼져" (v2.9.3). The refusal is written to
     * the diagnostics log and the song keeps playing: the system will simply keep a tighter
     * hold on the process, which is a better outcome than a crash.
     */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        try {
            super.onUpdateNotification(session, startInForegroundRequired)
        } catch (error: IllegalStateException) {
            noteForegroundRefused(error)
        } catch (error: SecurityException) {
            noteForegroundRefused(error)
        }
    }

    /** The one line a refused foreground promotion leaves behind. */
    private fun noteForegroundRefused(error: Throwable) {
        val why = error.javaClass.simpleName + ": " + (error.message?.take(90) ?: "")
        PlaybackLog.note(
            "서비스",
            "포그라운드 승격 거부($why) · " +
                (if (AppForeground.visible) "앱 화면" else "백그라운드") + " · 재생은 계속"
        )
    }

    /**
     * The system asks for a command to be handled. A start that arrives when the app is in
     * the background is the other door to the same refusal, so it is answered and the
     * service stays alive rather than letting the exception out of the main thread.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        try {
            super.onStartCommand(intent, flags, startId)
        } catch (error: IllegalStateException) {
            noteForegroundRefused(error)
            START_NOT_STICKY
        } catch (error: SecurityException) {
            noteForegroundRefused(error)
            START_NOT_STICKY
        }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // The app was swiped away: its session is written before the service goes, so the
        // next launch opens on the same song and the same place in it (v2.4.0).
        runCatching { PlaybackManager.persistSession() }
        val p = player
        // v2.15.8: only a song that is really sounding (or opening its stream) keeps the
        // service and its wake lock alive after the task leaves the recents list. A player
        // merely left playWhenReady while stalled/ended used to count as "playing" and keep
        // the whole process (and its loops) awake in the background.
        val active = p != null && p.mediaItemCount > 0 && p.playWhenReady &&
            (p.isPlaying || p.playbackState == Player.STATE_BUFFERING)
        PlaybackLog.note("서비스", if (active) "최근 앱에서 제거 · 재생 중이라 유지" else "최근 앱에서 제거 · 정지 상태라 종료")
        if (!active) {
            // Stop first: an idle/ended player holds no media session and releasing the wake
            // paths here is what makes sure nothing is left behind.
            runCatching { p?.pause() }
            runCatching { p?.stop() }
            stopSelf()
        }
    }

    override fun onLowMemory() {
        PlaybackLog.note("서비스", "메모리 부족 경고")
        super.onLowMemory()
    }

    override fun onTrimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) PlaybackLog.note("서비스", "메모리 정리 요청($level)")
        super.onTrimMemory(level)
    }

    override fun onDestroy() {
        PlaybackLog.note("서비스", "종료 · " + (if (player?.playWhenReady == true) "재생 중이었음" else "정지 상태"))
        libraryJob?.cancel()
        scope.cancel()
        PlaybackManager.detach()
        session?.run {
            player.release()
            release()
        }
        session = null
        player = null
        super.onDestroy()
    }

    /** One media channel, low importance, created before the first notice is drawn. */
    private fun ensurePlaybackChannel() {
        val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(PLAYBACK_CHANNEL) != null) return
        val channel = android.app.NotificationChannel(
            PLAYBACK_CHANNEL,
            "재생",
            android.app.NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "지금 재생 중인 곡"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)
    }
}
