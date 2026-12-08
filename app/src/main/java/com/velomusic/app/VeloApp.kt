package com.velomusic.app

import android.app.Application
import com.velomusic.app.audio.AudioEffects
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.BlockStore
import com.velomusic.app.data.LkAuth
import com.velomusic.app.data.RemoteControl
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.VeloSync
import com.velomusic.app.net.Translate
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.util.UpdateNotifier

class VeloApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // The last thing a crash leaves behind, so a report can say what happened instead
        // of "it closed sometimes" (v2.7.0). The previous handler is always called after
        // the file is written: this records the crash, it does not swallow it.
        runCatching {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                runCatching {
                    val text = buildString {
                        appendLine("VeloMusic v" + com.velomusic.app.net.UpdateChecker.currentVersion())
                        appendLine("시각: " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.KOREA)
                            .format(java.util.Date()))
                        appendLine("스레드: " + (thread?.name ?: "?"))
                        appendLine("오류: " + error.javaClass.name + ": " + (error.message ?: ""))
                        appendLine()
                        appendLine(error.stackTraceToString())
                    }
                    java.io.File(filesDir, "last_crash.txt").writeText(text)
                }
                previous?.uncaughtException(thread, error)
            }
        }
        // Nothing in the process start may end the app. A file or a preference left by an
        // older build can be unreadable, and a start-up that throws here would close the
        // app before any screen exists: every step stands on its own.
        runCatching { LibraryStore.get(this) }
        // Search method, Korean-recommendation toggle and the optional music relay are
        // handed to the request layer before any screen can search.
        runCatching { SettingsStore.get(this).applyToNetwork() }
        // The saved equaliser is known before the first player exists, so a session that
        // opens seconds later already has the listener's curve.
        runCatching { AudioEffects.restore(SettingsStore.get(this)) }
        // 실험실 switches (spatial, mono, surround) are read before the player exists too,
        // so a session that opens later starts already in the shape the listener chose.
        runCatching { com.velomusic.app.audio.SpatialLab.restore(SettingsStore.get(this)) }
        runCatching { com.velomusic.app.audio.SpatialLab.probe(this) }
        runCatching { Translate.init(this) }
        // A session left over from a previous launch has to be readable before the first
        // request, otherwise the home feed loads as an anonymous visitor once.
        runCatching { YouTubeAuth.init(this) }
        runCatching { UpdateNotifier.ensureChannel(this) }
        // The release watch: a 15-minute periodic job that posts a notification when a new
        // build is up, even while the app is closed (v2.4.0).
        runCatching { com.velomusic.app.util.UpdateWatcher.schedule(this) }
        // The LK account, its background sync and the automatic lyric finder all live in
        // the process, not in a screen: they keep working while the player is closed.
        runCatching { LkAuth.init(this) }
        runCatching { VeloSync.start(this) }
        // Reads the blocklist before any recommendation can be built, and keeps the
        // other device's playback state in view while the account is signed in.
        runCatching { BlockStore.get(this) }
        runCatching { RemoteControl.start(this) }
        // New releases from followed artists, checked slowly while the app lives (v2.7.0).
        runCatching { com.velomusic.app.data.FollowNews.start(this) }
        runCatching { LyricsSync.start(this) }
        Thread {
            runCatching { YouTubeSource.init() }
            runCatching { com.velomusic.app.net.InnerTube.warmUp() }
        }.start()
    }

    override fun onTerminate() {
        super.onTerminate()
    }
}
