package com.velomusic.app

import android.app.Application
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.net.YouTubeSource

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
                    // The same line goes into the playback log, so a crash in the middle
                    // of a song is read next to the songs before it (v2.9.3).
                    com.velomusic.app.player.PlaybackLog.note(
                        "크래시",
                        error.javaClass.simpleName + ": " + (error.message ?: "") +
                            (thread?.name?.let { " · $it" } ?: "")
                    )
                }
                previous?.uncaughtException(thread, error)
            }
        }
        // Nothing in the process start may end the app. A file or a preference left by an
        // older build can be unreadable, and a start-up that throws here would close the
        // app before any screen exists: every step stands on its own.
        //
        // Only what the first screen reads before it can draw happens here: the library the
        // shelves are built from, the settings the network layer searches with, and the
        // YouTube session. The rest of the start-up is [DeferredStart], which runs once the
        // opening motion has landed - a launch used to spend its first frames on a
        // notification channel, a WorkManager job and five background services that nobody
        // could see yet (v2.9.1).
        runCatching { LibraryStore.get(this) }
        // Whether a screen is in front (v2.9.3). Android 12 refuses a foreground service
        // start from the background, and the player needs to know which side of that line
        // it is on before it starts one.
        runCatching { AppForeground.install(this) }
        // The playback log is pointed at its file before anything can write a line, so the
        // lines of the previous run are back at the top of the settings' diagnosis screen.
        runCatching { com.velomusic.app.player.PlaybackLog.attach(this) }
        // Search method, Korean-recommendation toggle and the optional music relay are
        // handed to the request layer before any screen can search.
        runCatching { SettingsStore.get(this).applyToNetwork() }
        // A session left over from a previous launch has to be readable before the first
        // request, otherwise the home feed loads as an anonymous visitor once.
        runCatching { YouTubeAuth.init(this) }
        Thread {
            runCatching { YouTubeSource.init() }
            runCatching { com.velomusic.app.net.InnerTube.warmUp() }
        }.start()
    }

    override fun onTerminate() {
        super.onTerminate()
    }
}
