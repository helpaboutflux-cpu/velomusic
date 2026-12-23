package com.velomusic.app

import androidx.media3.common.Player
import com.velomusic.app.util.PowerPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.8: battery drain ("배터리를 너무 많이 잡아먹는데", "앱을 꺼도 많이 닳아").
 *
 * The battery screen showed VeloMusic at 12.2% for eight minutes on screen, above YouTube
 * at 3.6% for thirty minutes. What kept the CPU and radio awake was a set of always-on
 * loops and endless animations:
 *
 *  - PlaybackManager's watchdog and listen ticker polled every 2 seconds for the life of
 *    the service, paused or not; the session writer rewrote the whole queue file every 4
 *    seconds from the moment the app opened;
 *  - RemoteControl's Velo Connect poll ran a `while (true)` loop even with the feature off;
 *  - FollowNews held its own `while (true)` loop in the process;
 *  - UpdateWatcher asked GitHub every 15 minutes;
 *  - VeloWidgets rebuilt RemoteViews on every player event even with no widget installed
 *    or a backgrounded app with the screen off;
 *  - the player's drifting canvas, the seek glow, the canvas clip's muted video, the paused
 *    playhead timer and the off-switch lab animations kept running without a song or screen.
 *
 * The rules are pure ([PowerPolicy]) and the wiring is pinned against the sources.
 */
class V2158Test {

    private fun source(name: String): String {
        for (path in listOf(
            "app/src/main/java/com/velomusic/app/$name",
            "src/main/java/com/velomusic/app/$name"
        )) {
            val f = File(path)
            if (f.isFile) return f.readText()
        }
        throw IllegalStateException("missing source $name")
    }

    // ---- 1. the loop rules ---------------------------------------------------------------

    @Test
    fun theWatchdogOnlyRunsWhilePlayingOrOpeningAStalledStream() {
        assertTrue(PowerPolicy.watchdogNeeded(true, Player.STATE_BUFFERING))
        assertTrue(PowerPolicy.watchdogNeeded(true, Player.STATE_IDLE))
        // READY/ENDED with nothing wrong: no 2-second polling.
        assertFalse(PowerPolicy.watchdogNeeded(true, Player.STATE_READY))
        assertFalse(PowerPolicy.watchdogNeeded(true, Player.STATE_ENDED))
        // Paused: nothing to watch at all.
        assertFalse(PowerPolicy.watchdogNeeded(false, Player.STATE_BUFFERING))
        assertFalse(PowerPolicy.watchdogNeeded(false, Player.STATE_READY))
        assertFalse(PowerPolicy.watchdogNeeded(false, Player.STATE_IDLE))
        assertFalse(PowerPolicy.watchdogNeeded(false, Player.STATE_ENDED))
    }

    @Test
    fun theListenTickerOnlyRunsWhileSoundIsComingOut() {
        assertTrue(PowerPolicy.listenTickerNeeded(true))
        assertFalse(PowerPolicy.listenTickerNeeded(false))
    }

    @Test
    fun theSessionWriterRunsOnScreenOrWhilePlayingInTheBackground() {
        assertTrue(PowerPolicy.sessionTickerNeeded(foreground = true, playing = false))
        assertTrue(PowerPolicy.sessionTickerNeeded(foreground = false, playing = true))
        assertTrue(PowerPolicy.sessionTickerNeeded(foreground = true, playing = true))
        assertFalse(PowerPolicy.sessionTickerNeeded(foreground = false, playing = false))
    }

    @Test
    fun veloConnectOnlyPollsWhenEnabledSignedInAndVisibleOrPlaying() {
        // The switch off: never, whatever the screen says.
        assertFalse(PowerPolicy.remotePollNeeded(enabled = false, signedIn = true, foreground = true, playing = true))
        assertFalse(PowerPolicy.remotePollNeeded(enabled = false, signedIn = true, foreground = false, playing = true))
        // Signed out: never.
        assertFalse(PowerPolicy.remotePollNeeded(enabled = true, signedIn = false, foreground = true, playing = false))
        // On screen, signed in, enabled: the quick foreground poll.
        assertTrue(PowerPolicy.remotePollNeeded(enabled = true, signedIn = true, foreground = true, playing = false))
        assertTrue(PowerPolicy.remotePollNeeded(enabled = true, signedIn = true, foreground = true, playing = true))
        // Background: only while a song is actually playing (a remote key still has to land).
        assertTrue(PowerPolicy.remotePollNeeded(enabled = true, signedIn = true, foreground = false, playing = true))
        assertFalse(PowerPolicy.remotePollNeeded(enabled = true, signedIn = true, foreground = false, playing = false))
    }

    @Test
    fun widgetsAreOnlyRedrawnWhenInstalledAndVisible() {
        assertFalse(PowerPolicy.widgetRedrawNeeded(widgetCount = 0, foreground = true, interactive = true))
        assertFalse(PowerPolicy.widgetRedrawNeeded(widgetCount = 0, foreground = false, interactive = false))
        // App in background, screen off: the launcher is not drawing them.
        assertFalse(PowerPolicy.widgetRedrawNeeded(widgetCount = 2, foreground = false, interactive = false))
        assertTrue(PowerPolicy.widgetRedrawNeeded(widgetCount = 2, foreground = true, interactive = false))
        assertTrue(PowerPolicy.widgetRedrawNeeded(widgetCount = 2, foreground = false, interactive = true))
        assertTrue(PowerPolicy.widgetRedrawNeeded(widgetCount = 1, foreground = true, interactive = true))
    }

    @Test
    fun theUpdateCheckIsRelaxedToSixHoursAndWaitsForTheBattery() {
        assertEquals(6L, PowerPolicy.UPDATE_INTERVAL_HOURS)
        assertEquals(10L, PowerPolicy.UPDATE_INITIAL_DELAY_MINUTES)
        assertEquals(6L * 60 * 60 * 1000, PowerPolicy.FOLLOW_NEWS_INTERVAL_MS)
    }

    // ---- 2. the wiring in the sources ----------------------------------------------------

    @Test
    fun playbackLoopsFollowThePlayerState() {
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("PowerPolicy.watchdogNeeded(p.playWhenReady, p.playbackState)"))
        assertTrue(pm.contains("PowerPolicy.listenTickerNeeded(playing)"))
        assertTrue(pm.contains("private fun syncLoops()"))
        assertTrue(pm.contains("override fun onIsPlayingChanged(isPlaying: Boolean)"))
        assertTrue(pm.contains("override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int)"))
        assertTrue(pm.contains("syncLoops()"))
        assertTrue(pm.contains("fun onBackground()"))
        assertTrue(pm.contains("PowerPolicy.sessionTickerNeeded(AppForeground.visible, isPlayingNow())"))
        assertTrue(pm.contains("persistSessionIfChanged()"))
        assertTrue(pm.contains("lastSessionKey"))
        // No always-on loop is left in the player.
        assertFalse(pm.contains("while (true)"))
        // Paused/idle: stops the ticker and flushes what was heard.
        assertTrue(pm.contains("private fun stopListenTicker(p: Player?)"))
        assertTrue(pm.contains("flushListen()"))
    }

    @Test
    fun theServicePollerDoesNotSpinWithVeloConnectOff() {
        val rc = source("data/RemoteControl.kt")
        assertTrue(rc.contains("PowerPolicy.remotePollNeeded(enabled, signedIn, foreground, playing)"))
        assertTrue(rc.contains("fun reconcile()"))
        assertTrue(rc.contains("if (!pollingNeeded())"))
        // The old unconditional loop is gone.
        assertFalse(rc.contains("while (true)"))
        assertTrue(rc.contains("fun setForeground(on: Boolean)"))
        assertTrue(rc.contains("if (on) quickPass()"))
    }

    @Test
    fun followedArtistNewsHasNoAlwaysOnLoop() {
        val fn = source("data/FollowNews.kt")
        assertTrue(fn.contains("PowerPolicy.FOLLOW_NEWS_INTERVAL_MS"))
        assertTrue(fn.contains("fun start(context: Context)"))
        assertFalse(fn.contains("delay(CHECK_EVERY_MS)"))
        assertFalse(fn.contains("loop = scope.launch"))
        assertFalse(fn.contains("while (true)"))
    }

    @Test
    fun theUpdateWatcherUsesSixHoursAndReplacesTheOldFifteenMinuteJob() {
        val uw = source("util/UpdateWatcher.kt")
        assertTrue(uw.contains("PowerPolicy.UPDATE_INTERVAL_HOURS"))
        assertTrue(uw.contains("TimeUnit.HOURS"))
        assertTrue(uw.contains("setRequiresBatteryNotLow(true)"))
        assertTrue(uw.contains("ExistingPeriodicWorkPolicy.UPDATE"))
        assertFalse(uw.contains("(15, TimeUnit.MINUTES)"))
    }

    @Test
    fun widgetsSkipRedrawWhenNoneAreInstalledOrTheScreenIsOff() {
        val w = source("widget/VeloWidgets.kt")
        assertTrue(w.contains("PowerPolicy.widgetRedrawNeeded"))
        assertTrue(w.contains("if (!shouldRedrawNow(ctx)) return"))
        assertTrue(w.contains("fun widgetCount(context: Context): Int"))
        assertTrue(w.contains("val placed = WidgetKind.entries.mapNotNull"))
        assertTrue(w.contains("if (placed.isEmpty()) return"))
        // Screen on brings them back (ACTION_SCREEN_ON cannot be a manifest receiver).
        val app = source("VeloApp.kt")
        assertTrue(app.contains("Intent.ACTION_SCREEN_ON"))
        assertTrue(app.contains("VeloWidgets.request(this@VeloApp)"))
    }

    @Test
    fun theServiceHoldsItsWakeLockOnlyWhileSoundingAndStopsWhenSwipedAwayPaused() {
        val ps = source("player/PlaybackService.kt")
        assertTrue(ps.contains("setWakeMode(C.WAKE_MODE_NETWORK)"))
        assertTrue(ps.contains("p.isPlaying || p.playbackState == Player.STATE_BUFFERING"))
        assertTrue(ps.contains("runCatching { p?.pause() }"))
        assertTrue(ps.contains("stopSelf()"))
    }

    @Test
    fun appBackgroundStopsTheForegroundOnlyLoops() {
        val app = source("ui/App.kt")
        assertTrue(app.contains("PlaybackManager.onBackground()"))
    }

    // ---- 3. UI / GPU animations are gated ------------------------------------------------

    @Test
    fun theCanvasAndSeekGlowOnlyMoveForAPlayingSongOnAScreenInFront() {
        val player = source("ui/PlayerScreen.kt")
        assertTrue(player.contains("val screenActive = rememberScreenActive()"))
        assertTrue(player.contains("val animate = playing && moving && screenActive"))
        assertFalse(player.contains("rememberInfiniteTransition(label = \"canvas\")"))
        val seek = source("ui/Seek.kt")
        assertTrue(seek.contains("if (playing && !dragging)"))
        // The transition is inside the playing branch, not created unconditionally.
        val playingBranch = seek.substringAfter("val pulse: () -> Float = if (playing && !dragging)")
        assertTrue(playingBranch.contains("rememberInfiniteTransition(label = \"mochySeekGlow\")"))
        val lab = source("ui/LabSection.kt")
        assertTrue(lab.contains("val turn = if (active)"))
        assertTrue(lab.contains("val spin = if (active)"))
    }

    @Test
    fun theCanvasClipVideoAndPausedPlayheadStopInTheBackground() {
        val canvas = source("ui/CanvasVideo.kt")
        assertTrue(canvas.contains("val screenActive = rememberScreenActive()"))
        assertTrue(canvas.contains("val shouldPlay = playing && screenActive"))
        assertTrue(canvas.contains("while (shown < 1f)"))
        assertFalse(canvas.contains("while (true)"))
        val pos = source("ui/Position.kt")
        assertTrue(pos.contains("val screenActive = rememberScreenActive()"))
        assertTrue(pos.contains("if (!screenActive) return@LaunchedEffect"))
        val connect = source("ui/VeloConnect.kt")
        assertTrue(connect.contains("LocalTabActive.current && rememberScreenActive()"))
        val home = source("ui/MusicHomeScreen.kt")
        assertTrue(home.contains("val active = LocalTabActive.current && screenActive"))
        val cast = source("ui/CastSheet.kt")
        assertTrue(cast.contains("LaunchedEffect(screenActive)"))
    }

    // ---- 4. the release -----------------------------------------------------------------

    @Test
    fun thisBuildIs2158() {
        val text = File("app/build.gradle.kts").takeIf { it.isFile }?.readText()
            ?: File("build.gradle.kts").readText()
        assertTrue(text.contains("versionCode = 65"))
        assertTrue(text.contains("versionName = \"2.15.10\""))
        assertTrue(
            File("release-notes-2.15.10.md").isFile ||
                File("app/release-notes-2.15.10.md").isFile ||
                File("../release-notes-2.15.10.md").isFile
        )
    }
}
