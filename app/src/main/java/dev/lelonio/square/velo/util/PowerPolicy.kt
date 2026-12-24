package dev.lelonio.square.velo.util

import androidx.media3.common.Player

/**
 * v2.15.8: what may wake the CPU, and when.
 *
 * The listener's battery screen showed VeloMusic at 12.2% battery for eight minutes on
 * screen (the top row, above YouTube with thirty minutes at 3.6%) and "앱을 꺼도 많이
 * 닳아". The loops were the reason: the playback watchdog and the listen ticker polled
 * every two seconds whether or not a song was playing, the session writer rewrote the
 * whole queue to disk every four seconds, the other-device poll ran every few seconds
 * even with Velo Connect off, the update check asked GitHub every fifteen minutes, and
 * the widgets were rebuilt even when none were on the home screen.
 *
 * Every loop now asks one of these pure questions first, so the rules can be pinned in a
 * unit test without a device ([dev.lelonio.square.velo.V2158Test]).
 */
object PowerPolicy {

    /**
     * The buffering/stall watchdog: only while the player was told to play and is either
     * still opening the stream or sitting IDLE (a stream that died quietly). A paused,
     * stopped, ended or merely READY player has nothing to watch.
     */
    fun watchdogNeeded(playWhenReady: Boolean, playbackState: Int): Boolean =
        playWhenReady && (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE)

    /** The listen ticker: only while sound is actually coming out. */
    fun listenTickerNeeded(isPlaying: Boolean): Boolean = isPlaying

    /** The four-second session writer: on screen, or while a song is heard in the background. */
    fun sessionTickerNeeded(foreground: Boolean, playing: Boolean): Boolean = foreground || playing

    /**
     * Velo Connect's poll for the other device. Never when the switch is off or the account
     * is signed out; in the background only while a song is actually playing (so a key from
     * the other device can still reach the music); not at all when the app sits paused in
     * the background.
     */
    fun remotePollNeeded(
        enabled: Boolean,
        signedIn: Boolean,
        foreground: Boolean,
        playing: Boolean
    ): Boolean = enabled && signedIn && (foreground || playing)

    /**
     * Redrawing the home-screen widgets: never with zero widgets installed, and not while
     * the app is in the background with the screen off (the launcher is not showing them).
     */
    fun widgetRedrawNeeded(widgetCount: Int, foreground: Boolean, interactive: Boolean): Boolean =
        widgetCount > 0 && (foreground || interactive)

    /** How often the update check may wake the phone (was 15 minutes). */
    const val UPDATE_INTERVAL_HOURS: Long = 6L

    /** The first look after a launch, a little after the launch check already ran. */
    const val UPDATE_INITIAL_DELAY_MINUTES: Long = 10L

    /** Followed-artist news is looked for at most this often, and only when the app is opened. */
    const val FOLLOW_NEWS_INTERVAL_MS: Long = 6L * 60 * 60 * 1000
}
