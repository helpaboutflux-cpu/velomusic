package com.velomusic.app

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.ThemeMode
import com.velomusic.app.ui.PipFlags
import com.velomusic.app.ui.VeloRoot
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.ui.theme.VeloTheme
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A request from outside the screens, such as the update notification, that has to land
 * somewhere inside them. A counter rather than a boolean so the same request can be made
 * twice in a row and still be seen.
 */
object AppIntents {
    val openSettings = MutableStateFlow(0)

    /**
     * The update notification was tapped: the app checks again and starts the download of
     * the build it names, so one tap is the whole errand (v2.4.0).
     */
    val openUpdate = MutableStateFlow(0)

    /** A request from a widget: "mix", "recent" or "liked". */
    data class Start(val kind: String, val n: Int)

    val start = MutableStateFlow<Start?>(null)
    private var starts = 0

    /** A `velomusic://moment` link: open Moment's home (v2.6.0). */
    val openMoment = MutableStateFlow(0)

    /**
     * A `velomusic://play` link from Velo Maps navigation (v2.15.6): resume the last song
     * and make sure it plays. A counter, so the same link twice in a row still lands.
     */
    val openPlay = MutableStateFlow(0)

    /**
     * A report about a broken song or out-of-step lyrics, asked for from a screen that does
     * not own the sheet (the lyrics panel, v2.7.0). A counter so the same song can be
     * reported twice in a row.
     */
    data class Report(val track: com.velomusic.app.data.Track, val kind: String, val n: Int)

    val report = MutableStateFlow<Report?>(null)
    private var reports = 0

    fun requestReport(track: com.velomusic.app.data.Track, kind: String = "song") {
        reports += 1
        report.value = Report(track, kind, reports)
    }

    fun requestStart(kind: String) {
        if (kind.isBlank()) return
        starts += 1
        start.value = Start(kind, starts)
    }

    /**
     * `앨범 보기` on the player (v2.15.0): the song's album, opened as its own page.
     *
     * The player is a full-screen surface of its own and is not part of the detail stack, so
     * the request travels the same way the report and the Moment link do: a counter, read by
     * the shell, which closes the player and opens the album under it.
     */
    data class AlbumRequest(val artist: String, val album: String, val n: Int)

    val album = MutableStateFlow<AlbumRequest?>(null)
    private var albums = 0

    fun requestAlbum(artist: String, album: String) {
        val name = album.trim()
        if (name.isBlank()) return
        albums += 1
        this.album.value = AlbumRequest(artist.trim(), name, albums)
    }

    fun consumeAlbum(request: AlbumRequest) {
        album.compareAndSet(request, null)
    }

    /**
     * A playlist handed over by Cream ai Hub: `velomusic://import?d=…`.
     *
     * The activity can receive the same link twice - once in `onCreate` for the launch, once
     * in `onNewIntent` when the app is already open - so the request carries a counter and the
     * view handles each one once. The payload is decoded where the library lives, not here.
     */
    data class Cream(val payload: String, val n: Int)

    val creamImport = MutableStateFlow<Cream?>(null)
    private var creams = 0

    fun requestCreamImport(payload: String) {
        if (payload.isBlank()) return
        creams += 1
        creamImport.value = Cream(payload, creams)
    }

    /**
     * A `music.youtube.com` link the system handed over: the app is one of the applications
     * the chooser lists for it (v2.9.0). A counter, so the same link received twice is
     * handled twice rather than swallowed as an equal value.
     */
    data class Link(val url: String, val n: Int)

    val musicLink = MutableStateFlow<Link?>(null)
    private var links = 0

    fun requestMusicLink(url: String) {
        if (url.isBlank()) return
        links += 1
        musicLink.value = Link(url, links)
    }

    /** An audio file the system handed over: `content://…` or `file://…` (v2.9.2). */
    data class AudioFile(val uri: String, val n: Int)

    val audioFile = MutableStateFlow<AudioFile?>(null)
    private var files = 0

    fun requestAudioFile(uri: String) {
        if (uri.isBlank()) return
        files += 1
        audioFile.value = AudioFile(uri, files)
    }

    /** "Play a song called …" from the system or an assistant (v2.9.2). */
    data class PlayFromSearch(val words: String, val n: Int)

    val playFromSearch = MutableStateFlow<PlayFromSearch?>(null)
    private var searches = 0

    fun requestPlayFromSearch(words: String) {
        if (words.isBlank()) return
        searches += 1
        playFromSearch.value = PlayFromSearch(words, searches)
    }

    /**
     * A static launcher shortcut or a Samsung Modes and Routines "앱 동작 실행" (v2.15.2):
     * "프로필 변경", "오늘의 믹스 재생" or "검색". A counter, so the same action asked for
     * twice in a row is handled twice, and cleared once the shell has taken it in hand.
     */
    data class ShortcutRequest(val action: com.velomusic.app.data.AppShortcut.Action, val n: Int)

    val shortcut = MutableStateFlow<ShortcutRequest?>(null)
    private var shortcuts = 0

    fun requestShortcut(action: com.velomusic.app.data.AppShortcut.Action) {
        shortcuts += 1
        shortcut.value = ShortcutRequest(action, shortcuts)
    }

    // ------------------------------------------------------------------
    // Consuming a request once it has been handled (v2.14.9)
    // ------------------------------------------------------------------
    //
    // These flows live in the process, not in the Activity. A request that was handled used
    // to be left as it was, so when the same process created MainActivity again (the app
    // reopened while a song kept the process alive) every `LaunchedEffect` replayed the old
    // request: the song of a link played again, the widget's mix started again, the app
    // jumped back to 설정 or Moment, an update downloaded again. Each handler now clears its
    // own value as soon as it has taken the request in hand. `seen` is checked so a newer
    // request that arrived meanwhile is never wiped by the old one's cleanup.

    fun consumeOpenSettings(seen: Int = openSettings.value) {
        if (openSettings.value == seen) openSettings.value = 0
    }

    fun consumeOpenUpdate(seen: Int = openUpdate.value) {
        if (openUpdate.value == seen) openUpdate.value = 0
    }

    fun consumeOpenMoment(seen: Int = openMoment.value) {
        if (openMoment.value == seen) openMoment.value = 0
    }

    fun consumeOpenPlay(seen: Int = openPlay.value) {
        if (openPlay.value == seen) openPlay.value = 0
    }

    fun consumeStart(seen: Start? = start.value) {
        if (start.value == seen) start.value = null
    }

    fun consumeReport(seen: Report? = report.value) {
        if (report.value == seen) report.value = null
    }

    fun consumeCream(seen: Cream? = creamImport.value) {
        if (creamImport.value == seen) creamImport.value = null
    }

    fun consumeMusicLink(seen: Link? = musicLink.value) {
        if (musicLink.value == seen) musicLink.value = null
    }

    fun consumeAudioFile(seen: AudioFile? = audioFile.value) {
        if (audioFile.value == seen) audioFile.value = null
    }

    fun consumePlayFromSearch(seen: PlayFromSearch? = playFromSearch.value) {
        if (playFromSearch.value == seen) playFromSearch.value = null
    }

    fun consumeShortcut(seen: ShortcutRequest? = shortcut.value) {
        if (shortcut.value == seen) shortcut.value = null
    }
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { com.velomusic.app.LaunchTrace.mark("화면 생성") }
        // A link the system handed over is read here, on the thread that creates the first
        // screen: a parser that refused one would have closed the app on open (v2.14.7).
        runCatching { handleIntent(intent) }
        // Draw behind both system bars. Transparent scrims keep the bars free of the pale
        // strip the platform otherwise puts under the player; the icon appearance follows
        // the app's own theme in the SideEffect below.
        runCatching {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
            )
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setBackgroundDrawable(ColorDrawable(Color.parseColor("#000000")))
        }
        val settings = runCatching { SettingsStore.get(this) }.getOrNull()
        setContent {
            val mode by (settings?.theme ?: MutableStateFlow(ThemeMode.Light)).collectAsStateWithLifecycle()
            // 설정 > 애니메이션 속도: one value, provided once, read by every water flow move.
            val speedFallback = remember { MutableStateFlow(com.velomusic.app.data.FlowPace.DEFAULT) }
            val flowSpeed by (settings?.flowSpeed ?: speedFallback)
                .collectAsStateWithLifecycle()
            val dark = when (mode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            VeloTheme(dark = dark) {
                SideEffect {
                    window.setBackgroundDrawable(ColorDrawable(if (dark) Color.BLACK else 0xFFF8F8FA.toInt()))
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                androidx.compose.runtime.CompositionLocalProvider(
                    com.velomusic.app.ui.LocalFlowSpeed provides flowSpeed
                ) {
                    VeloRoot()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        runCatching { handleIntent(intent) }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        // A static shortcut / Samsung Modes and Routines "앱 동작" (v2.15.2): the action is
        // read from the custom action, the `velomusic://action/...` link or the extra. It is
        // taken once and cleared from the intent, so the other handlers below - and a
        // recreated Activity that is handed the same intent again - never run it twice.
        val shortcut = shortcutOf(intent)
        if (shortcut != null) {
            intent.action = Intent.ACTION_MAIN
            intent.data = null
            intent.removeExtra(com.velomusic.app.data.AppShortcut.EXTRA_ACTION)
            AppIntents.requestShortcut(shortcut)
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) {
            intent.removeExtra(EXTRA_OPEN_SETTINGS)
            AppIntents.openSettings.value = AppIntents.openSettings.value + 1
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_UPDATE, false)) {
            intent.removeExtra(EXTRA_OPEN_UPDATE)
            AppIntents.openUpdate.value = AppIntents.openUpdate.value + 1
        }
        // A widget's play key opens the app on the shelf it names; the app is in the
        // foreground then, so starting the song is allowed.
        intent.getStringExtra(EXTRA_START)?.let { kind ->
            intent.removeExtra(EXTRA_START)
            AppIntents.requestStart(kind)
        }
        // `velomusic://import?d=…` from Cream ai Hub: the playlist is read here, saved in the
        // library, and the app lands on it. The link is only taken for this scheme and host,
        // so a stray VIEW intent cannot ask the app for anything.
        val data = intent.data
        if (data != null && "velomusic".equals(data.scheme, true) && "import".equals(data.host, true)) {
            data.getQueryParameter("d")?.let { AppIntents.requestCreamImport(it) }
        }
        // `velomusic://moment`: the link Moment's copy key leaves behind. It opens Moment's
        // home on whichever device has the app (v2.6.0).
        if (data != null && "velomusic".equals(data.scheme, true) && "moment".equals(data.host, true)) {
            AppIntents.openMoment.value = AppIntents.openMoment.value + 1
        }
        // `velomusic://play` / `velomusic://open` from Velo Maps navigation (v2.15.6):
        // play resumes the last song; open just brings the app to the front.
        if (data != null && "velomusic".equals(data.scheme, true) && "play".equals(data.host, true)) {
            AppIntents.openPlay.value = AppIntents.openPlay.value + 1
        }
        // A YouTube address of any spelling (v2.9.0, widened in v2.9.2): music.youtube.com,
        // youtube.com/watch?v=…, youtu.be/…, a playlist, a shorts link. The shape the link
        // has decides whether a song starts, a playlist opens or a channel page does; a link
        // that names nothing playable is left alone.
        if (data != null &&
            ("http".equals(data.scheme, true) || "https".equals(data.scheme, true)) &&
            com.velomusic.app.data.MusicLink.parse(data.toString()) !is com.velomusic.app.data.MusicLink.Unknown
        ) {
            AppIntents.requestMusicLink(data.toString())
        }
        // An audio file opened from the file manager or another app (v2.9.2).
        if (data != null && ("content".equals(data.scheme, true) || "file".equals(data.scheme, true))) {
            AppIntents.requestAudioFile(data.toString())
        }
        // The system's own "play a song called …": a voice assistant, Android Auto or
        // MEDIA_PLAY_FROM_SEARCH from another app (v2.9.2).
        if ("android.media.action.MEDIA_PLAY_FROM_SEARCH" == intent.action) {
            val words = intent.getStringExtra(android.app.SearchManager.QUERY)
                ?: intent.getStringExtra("query")
            if (!words.isNullOrBlank()) AppIntents.requestPlayFromSearch(words)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && PipFlags.videoVisible) {
            runCatching {
                enterPictureInPictureMode(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .build()
                )
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PipFlags.inPip = isInPictureInPictureMode
    }

    companion object {
        const val EXTRA_OPEN_SETTINGS = "open_settings"
        const val EXTRA_OPEN_UPDATE = "open_update"
        const val EXTRA_START = "velo_start"

        /** The static-shortcut action an incoming intent names, or null (v2.15.2). */
        fun shortcutOf(intent: Intent?): com.velomusic.app.data.AppShortcut.Action? {
            if (intent == null) return null
            return com.velomusic.app.data.AppShortcut.parse(
                action = intent.action,
                data = intent.data?.toString(),
                extra = intent.getStringExtra(com.velomusic.app.data.AppShortcut.EXTRA_ACTION)
            )
        }
    }
}
