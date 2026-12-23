package com.velomusic.app

import android.content.Context
import com.velomusic.app.audio.AudioEffects
import com.velomusic.app.data.BlockStore
import com.velomusic.app.data.LkAuth
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.VeloSync
import com.velomusic.app.net.Translate
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.util.UpdateNotifier

/**
 * The rest of the process start, once the first screen is on the glass.
 *
 * A launch used to do all of it inside `Application.onCreate`: the notification channel,
 * WorkManager's 15-minute watch, the account's background sync, the other device's playback
 * state, the followed artists' news, the lyric finder, the blocklist, the translation client
 * and the audio probes. None of that is needed to draw the home, and all of it ran before
 * the first frame could be measured - which is the wait the listener felt when the app was
 * opened (v2.9.1).
 *
 * What stays in `VeloApp` is what the first screen genuinely reads before it can draw: the
 * settings the network layer searches with, the library the shelves are built from, the
 * YouTube session and the crash recorder. Everything here runs once, after the opening
 * motion has landed, on the thread that owns the app.
 */
object DeferredStart {

    @Volatile private var started = false

    /** How many times this process has run the steps (0 or 1; a test reads it). */
    @Volatile var runs: Int = 0
        private set

    /** The names of the steps actually reached, in order, for the startup test. */
    @Volatile var steps: List<String> = emptyList()
        private set

    /**
     * Runs the deferred work once per process. Returns true when this call ran it.
     *
     * Each step stands on its own: a file or a service that refuses must never take the app
     * down after the user is already looking at it.
     */
    fun run(context: Context): Boolean {
        if (started) return false
        started = true
        val app = context.applicationContext
        val done = ArrayList<String>()
        fun step(name: String, block: () -> Unit) {
            runCatching(block)
            done.add(name)
        }
        // The saved equaliser and the 실험실 switches are pushed onto the session that is
        // already running, not only the next one.
        step("effects") { AudioEffects.restore(SettingsStore.get(app)) }
        step("spatial") {
            com.velomusic.app.audio.SpatialLab.restore(SettingsStore.get(app))
            com.velomusic.app.audio.SpatialLab.probe(app)
        }
        step("translate") { Translate.init(app) }
        // Lite: no periodic update watch. The notification channel is kept for the
        // playback notification; updates are only checked by hand in Settings.
        step("update") { UpdateNotifier.ensureChannel(app) }
        // The account, its background sync, the other device's state, the followed artists'
        // news and the lyric finder all live in the process, not in a screen.
        step("account") { LkAuth.init(app) }
        step("sync") { VeloSync.start(app) }
        step("blocks") { BlockStore.get(app) }
        step("lyrics") { LyricsSync.start(app) }
        // v1.1.4: one light sweep of the dual-TTL smart cache on app start (7-day queue
        // auto-prefetch / 30-day played songs, 500MB cap). One low-priority thread, no
        // polling and no WorkManager.
        step("cache") { com.velomusic.app.player.SmartCache.sweepAsync(app) }
        steps = done
        runs += 1
        return true
    }

    /** A test starts the process over as a fresh launch would. */
    fun resetForTest() {
        started = false
        runs = 0
        steps = emptyList()
    }
}
