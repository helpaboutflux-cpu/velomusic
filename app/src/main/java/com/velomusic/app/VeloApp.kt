package com.velomusic.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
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
        // Where this launch got to, for the crash file and for the next launch (v2.14.7).
        val previousTrace = runCatching { com.velomusic.app.LaunchTrace.begin(this) }.getOrNull()
        // A launch that died before its first screen left the page cache and the saved
        // session half-way read. They are laid aside once, so the next launch starts from a
        // clean read instead of walking into the same stop ("두 번 하면 되긴 해", 2026-12-13).
        runCatching {
            if (com.velomusic.app.LaunchTrace.stoppedBeforeFirstFrame(this, previousTrace)) {
                com.velomusic.app.data.HomeCache.clear(this)
                com.velomusic.app.player.SessionStore.clear(this)
                com.velomusic.app.player.PlaybackLog.note(
                    "복구",
                    "지난 실행이 첫 화면 전에 멈춰 캐시와 세션을 비우고 시작했습니다"
                )
            }
        }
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
                        // Which step of the launch was running (v2.14.7): a crash inside the
                        // first composition leaves no screen to read, and this is the line
                        // that says where it was.
                        appendLine(com.velomusic.app.LaunchTrace.describe())
                        appendLine("스레드: " + (thread?.name ?: "?"))
                        appendLine("오류: " + error.javaClass.name + ": " + (error.message ?: ""))
                        appendLine()
                        appendLine(error.stackTraceToString())
                        // The last lines of the playback log, beside the trace: the song that
                        // was playing and the steps the player took before the stop.
                        val recent = runCatching {
                            com.velomusic.app.player.PlaybackLog.snapshot().takeLast(6).joinToString("\n")
                        }.getOrNull()
                        if (!recent.isNullOrBlank()) {
                            appendLine()
                            appendLine("최근 기록:")
                            appendLine(recent.trimEnd())
                        }
                    }
                    java.io.File(filesDir, com.velomusic.app.LaunchTrace.CRASH_FILE).writeText(text)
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
        runCatching { com.velomusic.app.LaunchTrace.mark("보관함") }
        // Which profile is listening (v2.15.0): its home page, its LK account and its colour
        // are the ones this launch opens with. The first profile keeps the files the app has
        // always used, so a phone that listened before this build opens exactly as it did.
        runCatching {
            val profiles = com.velomusic.app.data.ProfileStore.get(this)
            val active = profiles.activeId.value
            com.velomusic.app.data.HomeCache.useProfile(active)
            runCatching { com.velomusic.app.data.ImpressionStore.get(this) }
            com.velomusic.app.data.LkAuth.init(this)
            com.velomusic.app.ui.theme.Velo.setAccent(profiles.active().color)
        }
        // Whether a screen is in front (v2.9.3). Android 12 refuses a foreground service
        // start from the background, and the player needs to know which side of that line
        // it is on before it starts one.
        runCatching { AppForeground.install(this) }
        // v2.15.8: the widgets are not redrawn while the screen is off in the background (see
        // VeloWidgets.request). The system cannot deliver ACTION_SCREEN_ON to a manifest
        // receiver on Android 8+, so it is registered here and repaints them the moment the
        // screen comes back on.
        runCatching {
            ContextCompat.registerReceiver(
                this,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        if (intent?.action == Intent.ACTION_SCREEN_ON) {
                            runCatching { com.velomusic.app.widget.VeloWidgets.request(this@VeloApp) }
                        }
                    }
                },
                IntentFilter(Intent.ACTION_SCREEN_ON),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
        runCatching { com.velomusic.app.LaunchTrace.mark("화면 감지") }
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
        val startUp = Thread {
            runCatching { com.velomusic.app.LaunchTrace.mark("시작 스레드") }
            runCatching { com.velomusic.app.player.PlaybackLog.attach(this) }
            // The two files the first screen is built from are read here, beside the opening:
            // the page the last launch saved, and the song it was left playing (v2.14.4).
            // Both used to be read later - the page on the view model's own lane, the session
            // on the thread that composes the shell - so the very first frames waited for a
            // disk that was free all along. Reading them here means the view model finds both
            // already parsed, and nothing on the first screen touches the disk.
            runCatching { com.velomusic.app.data.HomeCache.load(this) }
            runCatching { com.velomusic.app.LaunchTrace.mark("홈 캐시") }
            runCatching { com.velomusic.app.player.SessionStore.preload(this) }
            runCatching { com.velomusic.app.LaunchTrace.mark("재생 세션") }
            // The artist faces found on earlier launches, read beside the opening (v2.14.9).
            runCatching { com.velomusic.app.data.ArtistPhotos.attach(this) }
            runCatching { YouTubeSource.init() }
            runCatching { com.velomusic.app.net.InnerTube.warmUp() }
            runCatching { com.velomusic.app.LaunchTrace.mark("네트워크") }
        }.apply { name = "velo-start"; isDaemon = true }
        // A phone that cannot give the process another thread (the pid limit of a low-memory
        // launch) used to close the app here, before any screen existed: this is the one
        // start-up step that can fail as an Error rather than an exception (v2.14.7). The
        // screen comes up without the pre-reads, and the view model reads them on its own
        // lane as it did before v2.14.4.
        runCatching { startUp.start() }
    }

    override fun onTerminate() {
        super.onTerminate()
    }
}
