package com.velomusic.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.net.YouTubeSource

class VeloApp : Application(), ImageLoaderFactory {

    /**
     * The one image loader of the process (v2.13.0).
     *
     * Every cover in the app - a shelf of 30 discs, a search page of 100 rows - is a
     * network image, and on a phone that scrolls them the cost is not the download but the
     * decode: a default loader keeps a small cache, so a row that scrolls out and back is
     * fetched and decoded again while the finger is still moving. This one keeps a fifth
     * of the app's memory for decoded covers, a disk cache of 128MB across launches, and
     * no crossfade - a fade keeps a frame's work alive after the row has already left.
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache {
            MemoryCache.Builder(this).maxSizePercent(0.20).build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("covers"))
                .maxSizeBytes(128L * 1024 * 1024)
                .build()
        }
        .crossfade(false)
        .respectCacheHeaders(false)
        .build()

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
        // What the first screen reads before it can draw stays here; everything that reads a
        // file goes on the start-up thread below (v2.14.1). A launch used to spend the wait
        // before its first frame reading library.json and the playback log, and the listener
        // felt exactly that: "앱 처음 로딩이 너무 느려" (2026-12-11). library.json is now read on
        // a thread of its own inside the store, and the log is restored beside it.
        runCatching { LibraryStore.get(this) }
        // Whether a screen is in front (v2.9.3). Android 12 refuses a foreground service
        // start from the background, and the player needs to know which side of that line
        // it is on before it starts one.
        runCatching { AppForeground.install(this) }
        // The effects budget of this device is read once, before any bar is drawn: a low-RAM
        // phone keeps the same glass as a translucent sheet rather than a live backdrop blur
        // on every frame (v2.13.0). It reads one preference and one system service, no file
        // of its own, so it costs the first frame nothing.
        runCatching { com.velomusic.app.ui.VeloEffects.attach(this) }
        // Search method, Korean-recommendation toggle and the optional music relay are
        // handed to the request layer before any screen can search - a preference read, not
        // a file.
        runCatching { SettingsStore.get(this).applyToNetwork() }
        // A session left over from a previous launch has to be readable before the first
        // request, otherwise the home feed loads as an anonymous visitor once.
        runCatching { YouTubeAuth.init(this) }
        // Everything else the launch used to do on the main thread before its first frame -
        // restore the playback log, warm the player and the request layer - runs beside it,
        // so the opening motion is already in the air while these land.
        Thread {
            runCatching { com.velomusic.app.player.PlaybackLog.attach(this) }
            // The two files the first screen is built from are read here, beside the opening:
            // the page the last launch saved, and the song it was left playing (v2.14.4).
            // Both used to be read later - the page on the view model's own lane, the session
            // on the thread that composes the shell - so the very first frames waited for a
            // disk that was free all along. Reading them here means the view model finds both
            // already parsed, and nothing on the first screen touches the disk.
            runCatching { com.velomusic.app.data.HomeCache.load(this) }
            runCatching { com.velomusic.app.player.SessionStore.preload(this) }
            runCatching { YouTubeSource.init() }
            runCatching { com.velomusic.app.net.InnerTube.warmUp() }
        }.apply { name = "velo-start"; isDaemon = true }.start()
    }

    override fun onTerminate() {
        super.onTerminate()
    }
}
