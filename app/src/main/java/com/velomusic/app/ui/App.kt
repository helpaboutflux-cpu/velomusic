package com.velomusic.app.ui

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.velomusic.app.MainViewModel
import com.velomusic.app.DeferredStart
import com.velomusic.app.moment.MomentScreen
import com.velomusic.app.SearchMode
import com.velomusic.app.AppIntents
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.ListenSource
import com.velomusic.app.data.AppShortcut
import com.velomusic.app.data.DailyMix
import com.velomusic.app.net.InnerTube
import com.velomusic.app.data.MoodPages
import com.velomusic.app.data.VeloSync
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.QueuePlan
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.ExportCenter
import com.velomusic.app.util.ExportFormat
import com.velomusic.app.util.ExportState
import com.velomusic.app.util.formatTime
import com.velomusic.app.util.runCatchingCancellable
import com.velomusic.app.util.UpdateWatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.unit.IntOffset

/**
 * The page a home card key opens: one of this app's own lists, an artist, a real YouTube
 * playlist, or a catalogue page.
 *
 * Pure, so the banner's own keys are checked without a screen (v2.15.2). `fresh:` is the
 * 새로 들어보기 list the home holds itself - it is not a YouTube browse id, and asking
 * InnerTube for it answered `browse 400` on the playlist page.
 */
internal fun routeForCard(card: com.velomusic.app.data.BrowseCard): Route = when {
    card.id.startsWith("artist:") -> Route.Artist(card.title)
    card.id.startsWith("ytpl:") -> Route.YtPlaylist(card.id.removePrefix("ytpl:"), card.title, card.thumbnail)
    // The day's own mix is a real playlist, opened like one.
    card.id.startsWith("mix:") -> Route.LocalPlaylist(card.id.removePrefix("mix:"))
    // 새로 들어보기: the banner's `처음 듣는 곡 N곡` card (v2.15.2).
    card.id.startsWith("fresh:") -> Route.Fresh
    // The banner's own cards: one of this app's playlists, or the month's numbers (v2.1.0).
    card.id.startsWith("pl:") -> Route.LocalPlaylist(card.id.removePrefix("pl:"))
    card.id.startsWith("stats:") -> Route.Stats
    else -> Route.MusicBrowse(card.id, card.title, card.subtitle, card.thumbnail)
}

/**
 * The page a detail page was opened from, when it is not the home.
 *
 * The shell keeps one route, not a stack, so the back gesture went to the home from every
 * page - including an artist's whole song list, which is a page of the artist's own
 * (v2.10.0).
 */
private fun previousOf(route: Route): Route? = when (route) {
    is Route.ArtistSongs -> Route.Artist(route.name)
    is Route.Album -> Route.Artist(route.artist)
    is Route.MomentShelfPage -> Route.MomentHome
    else -> null
}

/** Which list the track sheet was opened from, so its delete action is the right one. */
sealed interface SheetContext {
    data object Shelf : SheetContext
    data object History : SheetContext
    data object Queue : SheetContext
    data class Playlist(val playlistId: String) : SheetContext
}

object PipFlags {
    @Volatile
    var videoVisible: Boolean = false

    var inPip by mutableStateOf(false)
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Music("홈", VeloIcons.Home),
    /**
     * The search page (v2.15.19): it is a destination of the shell but not a tab of the
     * floating capsule - the separate round search key opens it, so it is kept out of
     * [ShellTabs] and wears no indicator of its own.
     */
    Search("탐색", VeloIcons.Search),
    Library("보관함", VeloIcons.Library),
    YouTube("유튜브", VeloIcons.YouTube),
    /** Settings, account and statistics in one place. */
    Me("나", VeloIcons.Person)
}

/** The four destinations the floating capsule shows, left to right (v2.15.19: 탐색 left). */
private val ShellTabs = listOf(Tab.Music, Tab.Library, Tab.YouTube, Tab.Me)

/** The shell's fixed numbers, kept here so the tests can check them without a screen. */
object NavSpec {
    /** Four destinations in the capsule - 홈 · 보관함 · 유튜브 · 나 - each a glyph over its label (v2.15.19). */
    const val TAB_COUNT = 4
    const val SHOW_LABELS = true
    const val BAR_HEIGHT_DP = 64f
    /** The separate round search key beside the capsule: 56dp, 10dp to its right. */
    const val SEARCH_SIZE_DP = 56f
    const val SEARCH_GAP_DP = 10f
    /** The violet of Velo Store 6's floating bar: the active tab and the search glyph. */
    val ACCENT: Int = 0xFF7C3AED.toInt()

    // ---- the active tab's indicator (v2.15.21) ------------------------------------------
    // The indicator used to be a 32dp bar glued to the capsule's very top edge. On the end
    // tabs (홈, 나) that edge is already curving away - a 64dp capsule has a 32dp round end,
    // and the centre of the first tab sits only ~33dp from the capsule's end - so the bar ran
    // into the round corner and its outer corner was cut off diagonally ("저기가 잘려").
    // It is now a short rounded capsule (22dp) centred over the tab and set [INDICATOR_TOP_DP]
    // below the top edge, where the capsule's outline has receded far enough that even the
    // outer tabs' indicator sits wholly inside the glass. [indicatorLeftDp] also keeps it
    // inside the safe span on very narrow screens.

    const val INDICATOR_W_DP = 22f
    const val INDICATOR_H_DP = 3f
    const val INDICATOR_TOP_DP = 5f
    /** Extra clearance kept between the capsule's end and the indicator. */
    const val INDICATOR_MARGIN_DP = 1f

    /**
     * The smallest distance from the capsule's end at which the indicator's top outer corner
     * (y = [INDICATOR_TOP_DP], the indicator's closest line to the curving outline) still lies
     * inside the round end.
     *
     * The capsule is a stadium: its round end is a circle of radius [BAR_HEIGHT_DP]/2 centred
     * at (radius, radius). At the indicator's top line y the circle's inner boundary is at
     * x = r - sqrt(r² - (r - y)²); below that line the outline only recedes further inwards
     * (towards the flat top), so the top line decides.
     */
    fun indicatorSafeEndDp(): Float {
        val r = BAR_HEIGHT_DP / 2f
        val y = INDICATOR_TOP_DP
        val dy = (r - y).coerceAtLeast(0f)
        return (r - kotlin.math.sqrt(r * r - dy * dy)).coerceAtLeast(0f) + INDICATOR_MARGIN_DP
    }

    /**
     * The indicator's left edge (dp) inside a capsule [barWidthDp] wide whose tabs are each
     * [tabWidthDp] wide, for the animated tab [position]: centred over that tab, and never
     * closer to either end than [indicatorSafeEndDp] - so it can never be clipped by the
     * capsule's round ends, on the 홈 and 나 tabs included.
     */
    fun indicatorLeftDp(barWidthDp: Float, tabWidthDp: Float, position: Float): Float {
        val safe = indicatorSafeEndDp()
        val maxLeft = barWidthDp - safe - INDICATOR_W_DP
        val desired = tabWidthDp * position + tabWidthDp / 2f - INDICATOR_W_DP / 2f
        return if (maxLeft < safe) safe else desired.coerceIn(safe, maxLeft)
    }
    /**
     * The soft bottom scrim behind the floating bar and the search key (v2.15.19): the
     * list's own text used to show through the gap between the capsule and the round key.
     * The gradient is transparent at its top and the page's background at its foot.
     */
    const val SCRIM_HEIGHT_DP = 224f
    val SCRIM_STOPS: List<Pair<Float, Float>> = listOf(
        0.00f to 0.00f,
        0.28f to 0.42f,
        0.48f to 0.86f,
        0.62f to 0.98f,
        1.00f to 1.00f
    )

    // ---- v2.15.22: the double tap on the bar and the full-menu panel it unfolds ---------

    /** How quickly two taps on the capsule count as one double tap (ms). */
    const val DOUBLE_TAP_MS = 280L

    /** The panel's corner, its minimum touch target and its shortcut columns. */
    const val MENU_RADIUS_DP = 28f
    const val MENU_CELL_DP = 48f
    const val MENU_COLUMNS = 4
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VeloRoot(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    // The first screen is on the glass: a stop after this is not a start-up failure, and the
    // crash file says so (v2.14.7).
    androidx.compose.runtime.LaunchedEffect(Unit) {
        runCatching { com.velomusic.app.LaunchTrace.firstFrameReached() }
    }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(Tab.Music) }
    var detail by remember { mutableStateOf<Route?>(null) }
    // v2.15.32: an artist page is prepared BEFORE its route is shown - loadArtist publishes
    // the device's own rows and the already-known channel portrait synchronously, so the
    // page's very first frame carries the name, the picture and the songs instead of a
    // blank paper wait (the listener: "아티스트 페이지를 들어갈때 1초정도 딜레이가 있어").
    val openArtist: (String) -> Unit = { artistName ->
        vm.loadArtist(artistName)
        detail = Route.Artist(artistName)
    }
    // v2.15.22: the full menu the floating bar's double tap unfolds (the panel above the
    // capsule, its scrim and the system back key all close it).
    var navMenuOpen by remember { mutableStateOf(false) }
    // The tabs that have been opened, in the order they were first reached (v2.14.2). A tab is
    // composed once and then kept: switching only changes which one is laid out and drawn.
    // A plain set on purpose - the frame that adds the new tab draws it out of this same pass,
    // so the switch never shows an empty frame first.
    val mountedTabs = remember { mutableSetOf(Tab.Music) }
    // The page a detail page has just covered. The tabs are drawn under it while its own move
    // runs - that is what makes the page slide in over the home instead of over a blank -
    // and dropped from the layout as soon as it has landed. An open page and the home under
    // it drawn together would be two full screens of work on every scroll for nothing.
    var coverSettled by remember { mutableStateOf(false) }
    // A page that grows out of a card (the library's own move) needs the shelf behind it for
    // much longer than one that slides in: its own window grows for nearly 700ms before it is
    // a page. A page that slides in covers the screen in 300ms.
    val openRoute: Route? = detail
    val underPageMs = if (openRoute != null && morphKeyOf(openRoute) != null) 900L else TabKeepAlive.UNDER_PAGE_MS
    androidx.compose.runtime.LaunchedEffect(detail, underPageMs) {
        if (detail == null) {
            coverSettled = false
        } else if (!coverSettled) {
            kotlinx.coroutines.delay(underPageMs)
            coverSettled = true
        }
    }
    val tabsPlaced = detail == null || !coverSettled
    // The tab fades out from under an arriving page exactly as it did when the page was
    // animated against it (v2.14.2): 170ms for a slide, and for a card's page the shelf stays
    // until the card has grown and then leaves over 220ms at 540ms - the move the listener
    // already knows. Coming back, the page fades in over 160ms.
    val morphUnder = openRoute != null && morphKeyOf(openRoute) != null
    val underAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (detail == null) 1f else 0f,
        animationSpec = if (detail == null) {
            tween(160)
        } else if (morphUnder) {
            tween(durationMillis = 220, delayMillis = 540)
        } else {
            tween(170)
        },
        label = "tabsUnderPage"
    )
    // Counts library entries: a new visit applies the chosen opening shelf, while coming
    // back from a playlist page inside the library leaves the shelf where it was.
    var libraryVisit by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(tab) {
        if (tab == Tab.Library) libraryVisit++
    }
    // The card a playlist or an album grows out of, and how far it has grown.
    val navMorph = rememberNavMorph()
    val flowPace = LocalFlowSpeed.current
    var playerOpen by remember { mutableStateOf(false) }
    // The tablet's player bar has a queue key of its own; opening the player from it must
    // land on the queue list, and every other way in must not.
    var queueOnOpen by remember { mutableStateOf(false) }
    // How far the full player has been pulled up. Shared with the mini player so a finger
    // dragging up on the bar grows the player itself, and a collapse lands back on the bar.
    val playerExpand = remember { androidx.compose.animation.core.Animatable(0f) }
    var videoOpen by remember { mutableStateOf(false) }
    // v2.15.35: the YouTube video player was collapsed with a downward swipe / close key to
    // the mini bar. Its queue stays in VIDEO mode (videoMode true) so tapping the mini bar
    // brings the video player back; only an explicit 오디오로 듣기 turns the picture off.
    var videoCollapsed by remember { mutableStateOf(false) }
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    // Which page the track sheet opens on: the menu, or the playlist picker behind it.
    var actionPage by remember { mutableStateOf(0) }
    var createPlaylistOpen by remember { mutableStateOf(false) }
    var commentsTrack by remember { mutableStateOf<Track?>(null) }
    // A report about a song or its lyrics, opened by the lyrics panel or a song's menu.
    var reportTrack by remember { mutableStateOf<Pair<Track, String>?>(null) }
    // The speakers sheet, from a song's menu or the Connect sheet (v2.7.0).
    var castOpen by remember { mutableStateOf(false) }
    // v2.15.37: the TV control sheet (shared by the player header, the TV mini bar and
    // `더보기 → 다른 기기로 전송`).
    val tvSheetOpen by TvSheet.open.collectAsStateWithLifecycle()
    val tvLink by com.velomusic.app.data.TvConnect.state.collectAsStateWithLifecycle()
    // Spotify Connect: the moment the TV link is up with TV output, whatever the phone was
    // playing pauses - one song, one speaker.
    androidx.compose.runtime.LaunchedEffect(tvLink.connected, tvLink.output) {
        if (com.velomusic.app.data.TvRoute.pausePhoneOnConnect(tvLink, PlaybackManager.state.value.playing)) {
            PlaybackManager.pauseForTv()
        }
    }
    var actionContext by remember { mutableStateOf<SheetContext>(SheetContext.Shelf) }
    // Shorts open as their own full-screen pager, outside the detail stack.
    var shorts by remember { mutableStateOf<Pair<List<Track>, Int>?>(null) }
    // Loop is a full screen of its own as well: a feed cannot live under a tab bar.
    var loopOpen by remember { mutableStateOf(false) }
    // The song the feed interrupted: Loop has its own queue, and the listen it replaced is
    // put back when the feed closes (v2.10.0).
    var loopBack by remember { mutableStateOf<PlaybackManager.ListeningSnapshot?>(null) }
    // Every tap that starts a song takes a number; a slower lookup from an earlier tap sees
    // that a newer one owns the player and stops instead of starting its own song over it.
    val playSeq = remember { java.util.concurrent.atomic.AtomicInteger(0) }
    // The same for the feed: Loop opened twice quickly must not start its first song twice.
    val loopSeq = remember { java.util.concurrent.atomic.AtomicInteger(0) }
    // The sign-in screen returns to settings when it was opened from there.
    var loginFromSettings by remember { mutableStateOf(false) }
    // 백업 및 복구 (v2.15.19): opened from the LK account card (back returns to the 나 tab)
    // or from 설정 (back returns to 설정).
    var backupFromSettings by remember { mutableStateOf(false) }
    // The first-run tour (v2.7.0): shown once, after the opening has landed, and brought
    // back by 설정 > 앱 정보 > 온보딩 다시 보기.
    val settingsStore = remember { com.velomusic.app.data.SettingsStore.get(context) }
    var onboardingOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        IntroState.awaitLanded()
        if (!settingsStore.onboarded) onboardingOpen = true
    }

    // ---- profiles (v2.15.0) ----------------------------------------------
    // Who is listening decides the library, the taste, the bans, the home page and the LK
    // account this shell draws from, so the switch lives at the shell's own level: every
    // page below it reads the stores, and a switch is a new state on them.
    val profileStore = remember { com.velomusic.app.data.ProfileStore.get(context) }
    val profileRoster by profileStore.profiles.collectAsStateWithLifecycle()
    val activeProfileId by profileStore.activeId.collectAsStateWithLifecycle()
    val activeProfile = profileRoster.firstOrNull { it.id == activeProfileId } ?: profileRoster.firstOrNull()
    var profilePickerOpen by remember { mutableStateOf(false) }
    // A launch that was not asked to choose can dismiss the picker; one that was asked
    // (the switch is on) has to answer it.
    var profilePickerRequired by remember { mutableStateOf(false) }
    var profilePageOpen by remember { mutableStateOf(false) }
    // The active profile's colour is the app's accent, laid on the theme when it changes.
    LaunchedEffect(activeProfile?.color) {
        runCatching { com.velomusic.app.ui.theme.Velo.setAccent(activeProfile?.color) }
    }
    // The launch's own question, asked once the opening has landed - and only when there is
    // a real choice: one profile is not a question (v2.15.0).
    LaunchedEffect(Unit) {
        IntroState.awaitLanded()
        if (profileStore.needsPick() && profileRoster.size > 1) {
            profilePickerRequired = true
            profilePickerOpen = true
        }
    }

    // The shell itself only ever asks the player three yes/no questions - is there a song on
    // the bar, is it playing, is the picture on - while the bars that draw the playhead read
    // the player themselves ([LiveMiniPlayer], [LiveTabletNowPlayingBar]). Collecting the whole
    // state here, as this function used to, meant the playhead's once-a-second write recomposed
    // the shell, its AnimatedContent and every overlay again and again (the v2.14.0 report of
    // an app that still stutters while a song plays).
    val shellPlayer = rememberShellPlayer()
    // The library is not collected here any more (v2.14.2). Its every change - a like, a
    // playlist renamed, a download finishing - used to recompose this whole function: the
    // tab pages, the page on top, every floating bar. The two places that need it (the
    // tablet rail and a playlist's name in the blur band) read it themselves now.
    val exportState by ExportCenter.state.collectAsStateWithLifecycle()
    val exportHidden by ExportCenter.hidden.collectAsStateWithLifecycle()
    val exportVisible = !exportHidden && exportState !is ExportState.Idle
    val hazeState = remember { HazeState() }

    PipFlags.videoVisible = videoOpen

    LaunchedEffect(Unit) {
        // The home's own first fetch - the caches, the chart, the covers - no longer waits for
        // the opening's flight to land (v2.14.1). It used to: the listener's launch was then
        // two waits in a row - the motion (1.6s at the 0.50x intro clock), and only then the
        // shelves - which is the "처음 로딩이 너무 느려" of 2026-12-11. It is asked for from the
        // view model's own start now, under the flight, so the page the mark lands on is
        // already whole. This call is the retry when that first ask failed.
        runCatching { vm.loadHome() }
        // The rest of the process start - the release watch, the notification channel, the
        // account's sync, the lyric finder - is not needed to draw this screen: it runs here,
        // once the opening has landed, instead of inside `Application.onCreate` before the
        // first frame could be measured (v2.9.1).
        IntroState.awaitLanded()
        runCatching { DeferredStart.run(context) }
    }
    // The player service may have moved on while the app was closed: read it back before
    // the first frame, and keep the account sync and the lyrics finder running.
    LaunchedEffect(Unit) {
        // Nothing that talks to the player, the account or the network may take the
        // first screen down with it: each start-up step stands on its own.
        // The song and the queue the app was closed with are read back first (v2.4.0), so
        // the mini player is there on the first frame and its play key resumes the song
        // where it was left, even when the process that played it is long gone.
        // The session file is read off the frame (v2.14.4): the store answers with what the
        // start-up thread already parsed, and a launch that beat it reads the file on the IO
        // lane instead of on the thread drawing the opening.
        runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { PlaybackManager.restoreSession(context) } }
        runCatching { PlaybackManager.ensureController(context) }
        runCatching { PlaybackManager.refreshNow() }
        // The song on the bar and the two after it are warmed now, so the first tap of
        // this launch makes sound instead of waiting for YouTube (v2.9.3).
        runCatching { PlaybackManager.warmFirstPlay(context) }
        runCatching { LyricsSync.start(context) }
        runCatching { VeloSync.start(context) }
    }
    LaunchedEffect(Unit) {
        // A newer build is looked for as soon as the opening has landed: the network call,
        // the JSON and the notification never compete with the flight (v2.4.0).
        IntroState.awaitLanded()
        runCatching { UpdateWatcher.checkNow(context) }
    }
    // Saved rows that are still in their English spelling are corrected in the background,
    // once per launch, so the library reads in Korean before a song is played.
    LaunchedEffect(Unit) {
        IntroState.awaitLanded()
        runCatching { vm.localizeSavedTitles() }
    }
    LaunchedEffect(Unit) {
        IntroState.awaitLanded()
        runCatching {
            YouTubeAuth.init(context)
            if (YouTubeAuth.isSignedIn()) vm.loadYouTubeLibrary()
        }
    }

    val openSettingsSignal by AppIntents.openSettings.collectAsStateWithLifecycle()
    LaunchedEffect(openSettingsSignal) {
        if (openSettingsSignal > 0) {
            playerOpen = false
            videoOpen = false
            detail = Route.Settings
            // Taken in hand: cleared so a recreated Activity does not open 설정 again (v2.14.9).
            AppIntents.consumeOpenSettings(openSettingsSignal)
        }
    }

    // The update notification was tapped: look once, and start the download of the build it
    // announced. The banner that follows carries the install; a build that is already
    // downloaded goes straight to the installer's own screen.
    val openUpdateSignal by AppIntents.openUpdate.collectAsStateWithLifecycle()
    LaunchedEffect(openUpdateSignal) {
        if (openUpdateSignal <= 0) return@LaunchedEffect
        val signal = openUpdateSignal
        // Consumed before the wait starts: clearing the signal re-keys this effect, so the
        // wait itself runs in the composition's scope and is not cancelled by its own
        // cleanup (v2.14.9). A recreated Activity no longer downloads the build again.
        AppIntents.consumeOpenUpdate(signal)
        scope.launch {
            if (UpdateCenter.state.value is UpdateState.Available ||
                UpdateCenter.state.value is UpdateState.Ready ||
                UpdateCenter.state.value is UpdateState.NeedsPermission
            ) {
                UpdateCenter.update(context)
                return@launch
            }
            UpdateCenter.check(context)
            repeat(30) {
                delay(500)
                when (UpdateCenter.state.value) {
                    is UpdateState.Available -> {
                        UpdateCenter.download(context)
                        return@launch
                    }
                    is UpdateState.UpToDate, is UpdateState.Failed -> return@launch
                    else -> Unit
                }
            }
        }
    }

    // A playlist handed over by Cream ai Hub (`velomusic://import?d=…`). The link is turned
    // into a real playlist of this library, and the app lands on it; a link that cannot be
    // read says why in the library's notice line and changes nothing (v2.3.0).
    val creamRequest by AppIntents.creamImport.collectAsStateWithLifecycle()
    LaunchedEffect(creamRequest) {
        val request = creamRequest ?: return@LaunchedEffect
        AppIntents.consumeCream(request)
        // The import awaits the library read and write, so it runs in the composition's own
        // scope: consuming the request re-keys this effect at once (v2.14.9).
        scope.launch {
            val playlist = runCatching { vm.importCream(request.payload) }.getOrNull()
            if (playlist != null) {
                playerOpen = false
                videoOpen = false
                tab = Tab.Library
                detail = Route.LocalPlaylist(playlist.id)
            }
        }
    }

    // `velomusic://moment`: the link the Moment page copies opens Moment's own home, on a
    // second device of the account or on this one (v2.6.0).
    val reportRequest by AppIntents.report.collectAsStateWithLifecycle()
    LaunchedEffect(reportRequest) {
        val request = reportRequest ?: return@LaunchedEffect
        reportTrack = request.track to request.kind
        AppIntents.consumeReport(request)
    }

    val momentRequest by AppIntents.openMoment.collectAsStateWithLifecycle()
    LaunchedEffect(momentRequest) {
        if (momentRequest > 0) {
            playerOpen = false
            videoOpen = false
            detail = Route.MomentHome
            AppIntents.consumeOpenMoment(momentRequest)
        }
    }

    // `velomusic://play` from Velo Maps navigation (v2.15.6): bring up the last song and play it.
    val playRequest by AppIntents.openPlay.collectAsStateWithLifecycle()
    LaunchedEffect(playRequest) {
        if (playRequest > 0) {
            AppIntents.consumeOpenPlay(playRequest)
            runCatching { PlaybackManager.playOrResume(context) }
        }
    }

    // `앨범 보기` on the player (v2.15.0): the player folds away and the song's album opens
    // under it, the same way the report and the Moment link land.
    val albumRequest by AppIntents.album.collectAsStateWithLifecycle()
    LaunchedEffect(albumRequest) {
        val request = albumRequest ?: return@LaunchedEffect
        AppIntents.consumeAlbum(request)
        playerOpen = false
        queueOnOpen = false
        videoOpen = false
        detail = Route.AlbumView(request.artist, request.album)
    }

    // A `music.youtube.com` link handed over by the system's chooser (v2.9.0). The address
    // says what it is: a song starts on its own, a playlist or a channel opens on its own
    // page, and a browse id names an artist, an album or a mood that is read before it is
    // opened. A link that names none of those says so and changes nothing.
    val musicLinkRequest by AppIntents.musicLink.collectAsStateWithLifecycle()
    LaunchedEffect(musicLinkRequest) {
        val request = musicLinkRequest ?: return@LaunchedEffect
        val link = com.velomusic.app.data.MusicLink.parse(request.url)
        when (link) {
            is com.velomusic.app.data.MusicLink.Song -> {
                playerOpen = false
                videoOpen = false
                PlaybackManager.setNotice("YouTube Music 링크의 곡을 여는 중…")
                scope.launch {
                    // The link names the video, not its title: the player's own answer has
                    // the title, the artist, the length and the cover, and the song is put
                    // on screen at once when that answer is in hand. A refused lookup
                    // still plays the id, with the generic name the chooser already shows.
                    val info = runCatching {
                        withContext(Dispatchers.IO) { InnerTube.player(link.videoId) }
                    }.getOrNull()
                    val track = com.velomusic.app.data.Track(
                        id = link.videoId,
                        title = info?.title?.takeIf { it.isNotBlank() } ?: "YouTube Music",
                        artist = info?.author.orEmpty(),
                        thumbnail = info?.thumbnail,
                        durationSec = info?.lengthSec ?: 0L,
                        kind = com.velomusic.app.data.TrackKind.MUSIC
                    )
                    // The link named this song, so it is played as itself: no catalogue
                    // lookup and no substitution for another upload. The player opens on
                    // it, the way a tap on a search result does.
                    playerOpen = true
                    queueOnOpen = false
                    PlaybackManager.play(
                        context,
                        listOf(track),
                        0,
                        "YouTube Music",
                        radio = true,
                        source = ListenSource.YouTube
                    )                }
            }
            is com.velomusic.app.data.MusicLink.Playlist -> {
                playerOpen = false
                videoOpen = false
                detail = Route.YtPlaylist(
                    "https://music.youtube.com/playlist?list=${link.listId}"
                )
            }
            is com.velomusic.app.data.MusicLink.Channel -> {
                playerOpen = false
                videoOpen = false
                detail = Route.YtChannel(link.url, link.name)
            }
            is com.velomusic.app.data.MusicLink.Browse -> {
                playerOpen = false
                videoOpen = false
                scope.launch {
                    val collection = runCatching { InnerTube.musicBrowse(link.browseId) }.getOrNull()
                    detail = when {
                        collection != null && collection.tracks.isNotEmpty() ->
                            Route.MusicBrowse(
                                link.browseId,
                                collection.title,
                                collection.subtitle,
                                collection.thumbnail
                            )
                        collection != null && collection.title.isNotBlank() ->
                            Route.Artist(collection.title)
                        else -> {
                            PlaybackManager.setNotice("이 링크에서 열 수 있는 페이지를 찾지 못했습니다")
                            detail
                        }
                    }
                }
            }
            com.velomusic.app.data.MusicLink.Unknown ->
                PlaybackManager.setNotice("이 링크에서 재생할 곡을 찾지 못했습니다")
        }
        AppIntents.consumeMusicLink(request)
    }

    // An audio file handed over by the system (v2.9.2): it plays as itself, as a local row.
    val audioFileRequest by AppIntents.audioFile.collectAsStateWithLifecycle()
    LaunchedEffect(audioFileRequest) {
        val request = audioFileRequest ?: return@LaunchedEffect
        val uri = android.net.Uri.parse(request.uri)
        val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
            ?.takeIf { it.isNotBlank() } ?: "오디오 파일"
        val track = com.velomusic.app.data.Track(
            id = "file:" + request.uri,
            title = name,
            artist = "",
            localPath = request.uri,
            kind = com.velomusic.app.data.TrackKind.MUSIC
        )
        playerOpen = true
        queueOnOpen = false
        PlaybackManager.play(context, listOf(track), 0, "", source = ListenSource.Library)
        AppIntents.consumeAudioFile(request)
    }

    // "Play a song called …" from the system or an assistant (v2.9.2): the words are searched
    // the way a typed search is, and the search page is the one that opens.
    val playFromSearchRequest by AppIntents.playFromSearch.collectAsStateWithLifecycle()
    LaunchedEffect(playFromSearchRequest) {
        val request = playFromSearchRequest ?: return@LaunchedEffect
        vm.setMode(SearchMode.MUSIC)
        vm.onQueryChange(request.words)
        vm.submitSearch()
        tab = Tab.Search
        AppIntents.consumePlayFromSearch(request)
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START ->
                    // While the app is on screen the other device's card is polled quickly;
                    // in the background the account is left alone.
                    runCatching { com.velomusic.app.data.RemoteControl.setForeground(true) }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    runCatching { com.velomusic.app.data.RemoteControl.setForeground(false) }
                    // v2.15.8: the app is no longer on the glass. Anything that only ran for a
                    // visible screen (the session writer, the other-device poll) stops now
                    // unless a song is still playing in the background.
                    runCatching { PlaybackManager.onBackground() }
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    UpdateCenter.recheckPermission(context)
                    // The picture's quality follows the connection the phone is on now.
                    runCatching { com.velomusic.app.player.StreamResolver.refreshNetwork(context) }
                    // The song on screen must be the song that is playing, even when the app
                    // spent time in the background and the queue moved on without it. A play
                    // that was held back while the app was away is carried out here
                    // (v2.9.3).
                    runCatching { PlaybackManager.onForeground(context) }
                    // Every entry into the app re-reads the shelf that changes on the
                    // outside; a cached home from the last visit is not the same home.
                    runCatching { vm.onForeground() }
                    // A release that went up while the app was in the background is found
                    // the moment the listener comes back, not on the next 15-minute tick
                    // (v2.4.0; the watcher's own rate limit keeps this quiet).
                    scope.launch { runCatching { UpdateWatcher.checkNow(context) } }
                    // A followed artist's new release is looked for when the listener comes
                    // back, not only on the slow loop (v2.7.0; its own rate limit keeps this
                    // to one check every few hours).
                    scope.launch { runCatching { com.velomusic.app.data.FollowNews.checkNow(context) } }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        // A queue that runs out of songs the player can open asks the screen to turn the next
        // waiting catalogue row into a playable one (v2.9.2). Registered only while the app
        // is composed: the player keeps playing without it and simply refills instead.
        PlaybackManager.resolveTrack = { row ->
            runCatching { vm.resolveForPlayback(row) }.getOrNull()?.takeIf { !it.needsMatch }
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            PlaybackManager.resolveTrack = null
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, "android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
        ) {
            // A launcher that refuses (the activity is already leaving, the system dialog is
            // locked) is not worth the app: the notice simply has no permission this time.
            runCatching { permissionLauncher.launch("android.permission.POST_NOTIFICATIONS") }
        }
    }

    LaunchedEffect(shellPlayer.videoMode) {
        // While the feed is open the picture belongs to Loop's own page: opening the watch
        // screen over it was the "Loop를 누르면 유튜브 플레이어로 튀는" report (v2.10.0).
        if (loopOpen) {
            videoOpen = false
            return@LaunchedEffect
        }
        if (shellPlayer.videoMode) {
            videoCollapsed = false
            if (!videoOpen) {
                playerOpen = false
                videoOpen = true
            }
        } else {
            videoCollapsed = false
            if (videoOpen) videoOpen = false
        }
    }

    // v2.15.35: collapsing the YouTube video player to the mini bar keeps the VIDEO queue
    // (PlaybackManager.videoMode stays true). The picture is only turned off when the
    // listener taps 오디오로 듣기 (VideoScreen's onOpenPlayer -> setVideoMode(false)).
    val collapseVideoToBar: () -> Unit = {
        videoOpen = false
        videoCollapsed = true
        playerOpen = false
    }

    // A playlist or an album page goes back into the card it grew out of: the page stays
    // composed through its own exit and shrinks on the reference's 560ms cubic-bezier while
    // the home is already drawing underneath the moving window.
    val closeDetail: () -> Unit = { detail = null }

    LaunchedEffect(detail) {
        val key = detail?.let { morphKeyOf(it) }
        if (key != null) {
            if (navMorph.key != key) {
                navMorph.begin(key)
                navMorph.open(flowPace)
            }
        } else if (!navMorph.closing) {
            navMorph.key = null
        }
    }

    /**
     * Closes Loop and hands back the listen it interrupted.
     *
     * Loop plays its own queue, so the song that was playing is set aside when the feed
     * opens; closing the feed puts it back at the second it left, paused if it was paused
     * (v2.10.0).
     */
    val closeLoop: () -> Unit = {
        loopOpen = false
        PlaybackManager.loopFeed = false
        runCatching { PlaybackManager.setVideoMode(context, false) }
        val back = loopBack
        loopBack = null
        if (back != null) {
            runCatching { PlaybackManager.resume(context, back) }
        } else {
            // Nothing was playing before the feed: its own sound ends with it.
            runCatching { PlaybackManager.controller()?.pause() }
        }
    }

    BackHandler(
        // v2.15.19: the search page is reached by the round search key, not by a tab of the
        // capsule - so the system back from it returns to the home tab instead of leaving
        // the app (there is no 탐색 tab left to step back to).
        enabled = videoOpen || playerOpen || detail != null || shorts != null || loopOpen || onboardingOpen || tab == Tab.Search
    ) {
        when {
            // The first-run tour closes before anything else, and never takes the app with it.
            onboardingOpen -> onboardingOpen = false
            // Loop is a full screen of its own, outside the detail stack, so the system back
            // gesture has to close it here: without this it fell through to the activity and
            // took the app down (the listener's v2.6.0 report). Closing it hands the listen it
            // interrupted back (v2.10.0).
            loopOpen -> closeLoop()
            shorts != null -> shorts = null
            videoOpen -> collapseVideoToBar()
            playerOpen -> playerOpen = false
            // A page opened from another page goes back to that page, not to the home: the
            // artist's songs belong to the artist, an album to its artist, the shelf's list
            // to Moment (v2.10.0).
            else -> {
                val parent = detail?.let { previousOf(it) }
                when {
                    parent != null -> detail = parent
                    detail is Route.BackupRestore && backupFromSettings -> detail = Route.Settings
                    detail != null -> closeDetail()
                    tab == Tab.Search -> tab = Tab.Music
                }
            }
        }
    }

    /** Resolves the other catalogue rows of a queue in the background after it starts. */
    fun resolveQueue(list: List<Track>, played: Track) {
        val rows = list.filter { it.id != played.id }
            .filter { !it.isLocal && (it.needsMatch || com.velomusic.app.data.OfficialSources.entryFor(it) == null) }
            .take(6)
        if (rows.isEmpty()) return
        scope.launch {
            rows.forEach { row ->
                // One row that cannot be matched, or a lookup that throws, is not allowed to
                // close the app: the queue keeps that row unresolved and plays on.
                val resolved = runCatching { vm.resolveForPlayback(row) }.getOrNull()
                    ?: return@forEach
                if (!resolved.needsMatch && resolved.id != row.id) {
                    runCatching { PlaybackManager.replaceTrack(row.id, resolved) }
                }
            }
        }
    }

    /**
     * Opens Loop: the feed is built from the listener's own taste, and it plays on its own.
     *
     * The feed used to be laid into the main queue and switched to video, which opened the
     * watch screen over it - the listener tapped Loop and landed in a YouTube player while
     * the feed stayed black underneath. Now the listen that is playing is set aside, the feed
     * builds its own queue of pictures, and closing it puts the song back (v2.10.0).
     */
    fun openLoop() {
        val rows = vm.loopQueue()
        if (rows.isEmpty()) {
            PlaybackManager.setNotice("Loop에 채울 곡이 아직 없습니다")
            return
        }
        if (!loopOpen) loopBack = runCatching { PlaybackManager.snapshot() }.getOrNull()
        loopOpen = true
        videoOpen = false
        playerOpen = false
        PlaybackManager.loopFeed = true
        // The feed's first song is looked up for its music video before the feed starts: the
        // cache answers at once, and a search is given a short budget so the audio row is
        // played rather than a spinner (v2.13.0). A second tap on Loop while this runs owns
        // the feed, and this one stands down.
        val seq = loopSeq.incrementAndGet()
        val requestId = PlaybackManager.beginPlayRequest()
        scope.launch {
            val first = kotlinx.coroutines.withTimeoutOrNull(2_800L) {
                runCatching { com.velomusic.app.data.LoopVideos.resolve(rows.first()) }.getOrNull()
            } ?: rows.first()
            if (!loopOpen || seq != loopSeq.get()) return@launch
            // v2.15.9: anything newer (a tap, a widget key) supersedes this lookup.
            if (!PlaybackManager.isCurrentPlayRequest(requestId)) return@launch
            PlaybackManager.play(
                context,
                listOf(first) + rows.drop(1),
                0,
                "Loop",
                videoItemIndex = 0,
                radio = true,
                source = ListenSource.Home,
                musicVideo = true,
                requestId = requestId
            )
        }
    }

    fun playTracks(
        list: List<Track>,
        index: Int,
        title: String,
        single: Boolean = false,
        source: ListenSource = ListenSource.Other
    ) {
        if (list.isEmpty()) return
        val start = index.coerceIn(0, list.size - 1)
        // This tap is the newest one; a lookup still running for an earlier tap is not
        // allowed to start its song on top of this one (v2.10.0).
        val seq = playSeq.incrementAndGet()
        videoOpen = false
        videoCollapsed = false
        queueOnOpen = false
        // v2.15.35: 재생 시 플레이어 자동 열기. On (default) the full player opens as before;
        // off leaves the song on the mini bar without expanding the sheet.
        playerOpen = settingsStore.autoOpenPlayer.value
        // A single song tapped in a search or on the home screen starts its own queue: the
        // recommendations for it become what plays next, not the rest of the list it was
        // found in. A playlist keeps its own order.
        // Every row is first moved to the one official upload the app knows for its song,
        // so a title opened from the search and the same title opened from the library are
        // the same recording and the same length (v2.0.0).
        val queue = (if (single) listOf(list[start]) else list)
            .map { com.velomusic.app.data.OfficialSources.canonical(it) }
        val queueStart = if (single) 0 else start
        val selected = queue[queueStart]
        // A music row the app has no official upload for yet is resolved before it plays:
        // a saved stage cut, a row from an older build, or a catalogue row. A YouTube video
        // tapped in the YouTube tab is that video and is left alone (v2.0.2).
        // A row that already carries its own playable recording (the YouTube Music
        // catalogue rows of a search result or a playlist) starts the moment it is tapped
        // (v2.15.5): waiting for the store's official-upload search before playing left the
        // player on the tapped song with no sound for seconds. Only a catalogue row with no
        // recording yet, or a video that is not the song's own audio, is settled first.
        val alreadyPlayable = !selected.isLocal && selected.id.length == 11 && !selected.needsMatch &&
            com.velomusic.app.player.QueuePlan.isPlayable(selected)
        val ytmCatalogue = selected.kind == com.velomusic.app.data.TrackKind.MUSIC &&
            selected.sourceChannel.isNullOrBlank() &&
            selected.videoType != "MUSIC_VIDEO_TYPE_OMV"
        val needsOfficial = !selected.isLocal &&
            (selected.needsMatch ||
                (selected.kind == com.velomusic.app.data.TrackKind.MUSIC &&
                    !com.velomusic.app.data.OfficialSources.isOfficial(selected) &&
                    !(alreadyPlayable && ytmCatalogue)))
        if (needsOfficial) {
            // A catalogue song: show it at once, then find its YouTube stream.
            val requestId = PlaybackManager.showPending(
                queue, queueStart, title, video = false, source = source, radio = single
            )
            scope.launch {
                // The lookup and the start run outside the click; a failure here used to
                // close the app from a coroutine instead of saying so in the player.
                runCatching {
                    val resolved = vm.resolveForPlayback(selected)
                    // A song tapped after this one owns the player now: the answer to the old
                    // tap must not replace it (the "이전 곡이 계속 나오는" report, v2.10.0).
                    if (seq != playSeq.get()) return@launch
                    // v2.15.9: any newer play request (a tap on another list, a widget key,
                    // Loop, a remote key) supersedes this lookup as well.
                    if (!PlaybackManager.isCurrentPlayRequest(requestId)) return@launch
                    if (resolved.needsMatch) {
                        PlaybackManager.cancelPending(requestId)
                        PlaybackManager.setNotice("재생할 음원을 찾지 못했습니다")
                        return@launch
                    }
                    val updated = queue.toMutableList().also { it[queueStart] = resolved }
                    PlaybackManager.play(
                        context, updated, queueStart, title,
                        radio = single, source = source, requestId = requestId
                    )
                    if (!single) resolveQueue(updated, resolved)
                }.onFailure { error ->
                    if (seq != playSeq.get()) return@launch
                    if (!PlaybackManager.isCurrentPlayRequest(requestId)) return@launch
                    // The pending song never started: put back what the player really
                    // holds so the screen never shows a song with another one's sound.
                    PlaybackManager.cancelPending(requestId)
                    PlaybackManager.setNotice(
                        "재생을 시작하지 못했습니다: " + (error.message ?: error.javaClass.simpleName)
                    )
                }
            }
            return
        }
        PlaybackManager.play(context, queue, queueStart, title, radio = single, source = source)
        if (!single) resolveQueue(queue, selected)
    }

    fun playVideos(list: List<Track>, index: Int, source: ListenSource = ListenSource.YouTube) {
        if (list.isEmpty()) return
        val start = index.coerceIn(0, list.size - 1)
        val track = list[start]
        // Only the tapped video starts the queue: the watch screen asks YouTube for the
        // related videos and appends those, so the list under the player is what YouTube
        // recommends for this video instead of the search results that led here.
        val queue = listOf(track)
        // Put the tap on screen at once (buffering) and open the video screen, so the
        // player lookup below never looks like a tap that did nothing.
        val requestId = PlaybackManager.showPending(queue, 0, "YouTube", video = true, source = source)
        playerOpen = false
        videoCollapsed = false
        videoOpen = true
        scope.launch {
            // v2.15.17 (Y1/Y2): the video chain takes the first picture answer or at most one
            // more client for a muxed file. When that still has no picture, the look is
            // repeated through the lighter audio chain and the extractor before the video is
            // dropped to sound, so "재생만 안 됨" is not decided by one refused client.
            val hasVideo = withContext(Dispatchers.IO) {
                runCatching {
                    val needed = StreamResolver.player(track.id, needVideo = true)
                    if (StreamResolver.canPlayVideo(needed)) return@runCatching true
                    val again = runCatching { StreamResolver.player(track.id, needVideo = false) }.getOrNull()
                    if (again != null && StreamResolver.canPlayVideo(again)) return@runCatching true
                    val npe = runCatching { com.velomusic.app.net.YouTubeSource.streams(track.id) }.getOrNull()
                    npe != null && npe.video.isNotEmpty()
                }.getOrDefault(false)
            }
            // v2.15.9: a newer tap/play request owns the player now; this answer is stale.
            if (!PlaybackManager.isCurrentPlayRequest(requestId)) return@launch
            PlaybackManager.play(
                context, queue, 0, "YouTube", if (hasVideo) 0 else null,
                source = source, requestId = requestId
            )
            if (!hasVideo) {
                // v2.15.35: the old false 'video is not supported' warning was removed
                // (playback works in practice). The sound simply plays, and the player
                // opens only if the listener wants it to.
                videoOpen = false
                playerOpen = settingsStore.autoOpenPlayer.value
            }
        }
    }

    /**
     * v2.15.35: a YouTube result picked from the Music tab's own 유튜브 chip.
     *
     * The picture never opens: the video's audio stream starts from 0:00 (audioOnly),
     * and only the player (or the mini bar when 자동 열기 is off) appears. The main YouTube
     * tab's videos keep opening the video player through [playVideos].
     */
    fun playYouTubeAudio(list: List<Track>, index: Int) {
        if (list.isEmpty()) return
        val start = index.coerceIn(0, list.size - 1)
        val track = list[start]
        playSeq.incrementAndGet()
        videoOpen = false
        videoCollapsed = false
        queueOnOpen = false
        playerOpen = settingsStore.autoOpenPlayer.value
        // videoItemIndex = null -> audio item only (no picture); radio = true so the song's
        // recommendations continue behind it like any other single tap.
        PlaybackManager.play(
            context,
            listOf(track),
            0,
            "YouTube 검색",
            videoItemIndex = null,
            radio = true,
            source = ListenSource.Search
        )
    }

    /**
     * Plays the day's own mix: the home widget's play-mix key and the "오늘의 믹스 재생"
     * shortcut (v2.15.2).
     *
     * On a cold start the library file is still being read when the first screen appears, so
     * the read is awaited off the main thread first. Today's mix is built when it is missing
     * and the play starts as soon as it lands; a day the mix cannot be built still plays the
     * newest mix on the device.
     */
    suspend fun playTodayMix() {
        withContext(Dispatchers.IO) {
            runCatching { vm.library.awaitLoaded(3_000L) }
        }
        val todayId = DailyMix.playlistId(DailyMix.key())
        fun todayMix(): com.velomusic.app.data.Playlist? = vm.library.state.value.playlists
            .firstOrNull { it.id == todayId }
            ?.takeIf { it.tracks.isNotEmpty() }
        var mix = todayMix()
        if (mix == null) {
            mix = runCatchingCancellable { vm.ensureDailyMixAndWait() }.getOrNull()
        }
        if (mix == null) {
            mix = vm.library.state.value.playlists
                .filter { DailyMix.isMix(it.id) }
                .maxByOrNull { it.createdAt }
                ?.takeIf { it.tracks.isNotEmpty() }
        }
        if (mix != null) {
            playTracks(mix.tracks, 0, mix.name, single = false, source = ListenSource.Home)
        } else {
            tab = Tab.Music
            PlaybackManager.setNotice("오늘의 믹스를 준비하지 못했습니다")
        }
    }

    // A press on a widget's play key: what to start is decided here, with the library in
    // hand, because the app is already in the foreground when the intent arrives.
    val startRequest by AppIntents.start.collectAsStateWithLifecycle()
    LaunchedEffect(startRequest) {
        val request = startRequest ?: return@LaunchedEffect
        when (request.kind) {
            "mix" -> playTodayMix()
            "recent" -> {
                val recent = vm.library.state.value.recent
                    .filter { it.kind == com.velomusic.app.data.TrackKind.MUSIC }
                    .take(30)
                if (recent.isNotEmpty()) playTracks(recent, 0, "최근 재생", single = false, source = ListenSource.Library)
            }
            "liked" -> {
                val liked = vm.library.state.value.favorites.take(30)
                if (liked.isNotEmpty()) playTracks(liked, 0, "좋아요", single = false, source = ListenSource.Library)
            }
        }
        AppIntents.consumeStart(request)
    }

    // A static launcher shortcut or Samsung Modes and Routines "앱 동작 실행" (v2.15.2):
    // "프로필 변경", "오늘의 믹스 재생", "검색". MainActivity has already read the intent
    // once and cleared it, so a recreated Activity never runs the same action again.
    val shortcutRequest by AppIntents.shortcut.collectAsStateWithLifecycle()
    LaunchedEffect(shortcutRequest) {
        val request = shortcutRequest ?: return@LaunchedEffect
        AppIntents.consumeShortcut(request)
        when (request.action) {
            AppShortcut.Action.Profile -> {
                playerOpen = false
                videoOpen = false
                detail = null
                // The picker the shortcut asked for is a question to answer, not a required
                // one: it can be put away like the one from 설정 > 프로필 전환.
                profilePickerRequired = false
                profilePickerOpen = true
            }
            AppShortcut.Action.TodayMix -> {
                videoOpen = false
                shorts = null
                if (loopOpen) closeLoop()
                detail = null
                tab = Tab.Music
                playTodayMix()
            }
            AppShortcut.Action.Search -> {
                playerOpen = false
                videoOpen = false
                shorts = null
                if (loopOpen) closeLoop()
                detail = null
                vm.setMode(SearchMode.MUSIC)
                tab = Tab.Search
                // The same request as a second tap on the 탐색 tab: the field takes focus and
                // the keyboard comes up once the page is in front.
                SearchFocus.bump()
            }
        }
    }

    // The story is its own screen. While it is open the whole shell - the rail, the content
    // column, the mini player, the tab bar, the blur band and every overlay - is out of the
    // composition, so no device, inset or leftover state can ever draw a bar over it.
    if (detail is Route.Moment) {
        MomentScreen(vm = vm, onBack = { detail = null })
        return
    }

    // The shell is put away, not thrown away: what its screens hold in `rememberSaveable` -
    // a list's scroll position, a search field, a tab's page - is handed back when the story
    // closes, so the listener returns to the page they left.
    val shellState = rememberSaveableStateHolder()
    shellState.SaveableStateProvider("shell") {
    // The opening move: the page is already here, and the mark above it flows into the
    // home's own header (see [IntroCurtain]). The shell itself is never scaled or faded - a
    // transform here would put the header's measured corner and the flying mark in two
    // different coordinate spaces, and the logo would land next to the mark instead of on it.
    val intro = rememberIntro()
    // The home's header mark waits for the flying mark: it holds its place empty until the
    // flight has landed, so the logo never appears twice at once (v2.0.0).
    CompositionLocalProvider(LocalIntro provides intro) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Velo.Bg)
    ) {
        val windowWidthDp = maxWidth.value
        val tablet = MagazineSpec.isTablet(windowWidthDp)
        // v2.15.31: the phone mini bar and the tablet now-playing bar keep separate
        // FlowBounds slots - this tells FlowBounds which layout's bar is on screen before
        // the bars measure (onGloballyPositioned) and before PlayerOverlay reads the card,
        // cover and title rects in this same composition pass.
        FlowBounds.tabletLayout = tablet
        // v2.15.18: room for the floating capsule (with labels), the search key and the
        // mini player above them, plus the navigation bar and a little air.
        SideEffect { NavStackInset = if (tablet) 24.dp else 208.dp }
        // The floating glass (mini player, bottom bar, the banner above them, the top blur)
        // must never sit inside the node that carries `haze`: Haze 1.1.0 refuses to draw a
        // hazeChild during its own source's content pass and throws
        // "Layout nodes using Modifier.haze and Modifier.hazeChild can not be descendants
        // of each other". Only the scrolling content is marked as the source; every glass
        // bar is its sibling, drawn after it.
        Box(Modifier.fillMaxSize()) {
        // The shell's one row: the rail on a large screen, the body column beside it. Every
        // floating piece - the banners, the player bar, the tab bar - belongs inside that
        // column, never beside it: a row measures its plain children before the weighted one,
        // so a plain `fillMaxWidth` child would take the whole remaining width and leave the
        // page 0dp wide (the rail painted, the right side white - the DeX screenshot of
        // 1.7.1). [ShellColumns] holds that shape and is tested on its own.
        ShellColumns(
            tablet = tablet,
            rail = {
                // The rail is measured once by this BoxWithConstraints and drawn at exactly
                // that width. A BoxWithConstraints of its own used to sit inside the row and
                // take the whole leftover width, which pushed the content column to 0dp: the
                // tablet showed the sidebar and an empty canvas.
                TabletRailLive(
                    vm = vm,
                    current = tab,
                    settingsOpen = detail is Route.Settings,
                    widthDp = MagazineSpec.railWidth(windowWidthDp),
                    onSelect = { t ->
                        tab = t
                        detail = null
                    },
                    onSettings = { detail = Route.Settings },
                    onOpenLiked = { detail = Route.SavedList("favorites", "all") },
                    onOpenPlaylist = { id -> detail = Route.LocalPlaylist(id) },
                    onCreatePlaylist = { createPlaylistOpen = true }
                )
            }
        ) {
        // fill = true on both weights matters on DeX: when the window widens mid-session
        // Compose re-measures this column, and a weight without fill could hand the body
        // 0dp for a frame - the rail painted, the right side white.
        Box(
            Modifier
                .weight(1f, fill = true)
                .fillMaxSize()
                .background(Velo.Bg)
                .statusBarsPadding()
                // The content is what the floating glass blurs. Only when a device keeps the
                // live blur (v2.14.1: on by default again) is the source layer taken; the
                // frosted sheet reads nothing, so it costs nothing.
                .then(if (VeloEffects.lite) Modifier else Modifier.haze(hazeState))
                .graphicsLayer {
                    // The home's own elements rise into place while the mark is still in the
                    // air: 80ms after the flight begins, over 520ms, on
                    // cubic-bezier(0.2, 0, 0, 1). By the time the mark lands they are where
                    // they will stay, so the landing never moves the page under it.
                    val rise = WaterFlow.homeProgress(intro.value)
                    translationY = (1f - rise) * 22.dp.toPx()
                    // v2.15.27 (Mochy MainActivity's BackgroundZoomOnExpand): while the
                    // player opens, the app behind zooms out a little (1.00 -> 0.94) and
                    // fades away over the last quarter of the move (alpha = (1 - p) / 0.25)
                    // in an offscreen layer, so the sheet reads as a layer above a page that
                    // steps back - and the dock's fall below has real depth behind it.
                    val expand = playerExpand.value
                    val scale = WaterFlow.behindScale(expand)
                    scaleX = scale
                    scaleY = scale
                    alpha = (0.12f + 0.88f * rise) * WaterFlow.behindAlpha(expand)
                    if (expand > 0.001f && expand < 0.999f) {
                        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                    }
                }
        ) {
            // The five tab pages are their own layer under the pages above them, and
            // they are kept alive (v2.14.2). `AnimatedContent(targetState = tab)` used to
            // stand here, which threw the whole screen away on every switch: going 나 ->
            // 홈 built `MusicHomeScreen` from its first line again - the pager, the
            // shelves, the cover requests, the palette - on the frame the finger landed.
            // A tab that has been opened stays composed; only the one in front is
            // laid out and drawn, and only it is allowed to animate. A page opened over
            // them keeps them composed as well, so coming back is the page sliding away
            // instead of the home being built again.
            mountedTabs.add(tab)
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = underAlpha }) {
            TabHostFrame(
                active = tab,
                placed = tabsPlaced,
                mounted = mountedTabs
            ) { t ->
                    when (t) {
                        Tab.Music -> MusicHomeScreen(
                            vm = vm,
                            onSearch = { vm.setMode(SearchMode.MUSIC); tab = Tab.Search },
                            onOpenSettings = { detail = Route.Settings },
                            onOpenCard = { card -> detail = routeForCard(card) },
                            onTrackMore = { actionTrack = it },
                            onOpenTop100 = { detail = Route.Top100 },
                            onOpenArtists = { detail = Route.Artists },
                            onOpenArtist = openArtist,
                            onOpenFull = { which -> detail = Route.BrowseList(which) },
                            onPlay = { list, index, title ->
                                playTracks(list, index, title, single = true, source = ListenSource.Home)
                            },
                            onPlayList = { list, index, title ->
                                playTracks(list, index, title, single = false, source = ListenSource.Top100)
                            },
                            onPlayNow = { list, index, title ->
                                playTracks(list, index, title, single = false, source = ListenSource.Home)
                            },
                            // The dice of 빠르게 선택: the taste list shuffled, playing on
                            // and recommending as it goes (v2.5.0). Only released songs go
                            // in - a saved YouTube video is not one of them (v2.13.0).
                            onPlayRandom = {
                                val pool = vm.loopQueue(30)
                                val songs = pool.filter {
                                    com.velomusic.app.data.QuickPicks.isOfficialSong(it)
                                }.ifEmpty { pool }
                                val rows = songs.shuffled()
                                if (rows.isEmpty()) {
                                    PlaybackManager.setNotice("추천할 곡이 아직 없습니다")
                                } else {
                                    playTracks(rows, 0, "빠르게 선택 · 랜덤", single = false, source = ListenSource.Home)
                                }
                            }
                        )
                        Tab.YouTube -> YouTubeScreen(
                            vm = vm,
                            onOpenSearch = { vm.setMode(SearchMode.YOUTUBE); tab = Tab.Search },
                            onQuickSearch = { q ->
                                vm.setMode(SearchMode.YOUTUBE)
                                vm.onQueryChange(q)
                                vm.submitSearch()
                                tab = Tab.Search
                            },
                            onPlayVideo = { list, index -> playVideos(list, index) },
                            onTrackMore = { actionTrack = it },
                            onOpenLogin = {
                                loginFromSettings = false
                                detail = Route.YoutubeLogin
                            },
                            onOpenChannel = { url, name -> detail = Route.YtChannel(url, name) },
                            onOpenPlaylist = { url -> detail = Route.YtPlaylist(url) },
                            onOpenSubscriptions = { detail = Route.Subscriptions },
                            onOpenShorts = { list, index ->
                                // The shorts player has its own sound; the music queue waits.
                                runCatching { PlaybackManager.controller()?.pause() }
                                shorts = list to index
                            }
                        )
                        Tab.Search -> SearchScreen(
                            vm = vm,
                            onPlayMusic = { list, index ->
                                playTracks(list, index, "검색 결과", single = true, source = ListenSource.Search)
                            },
                            onPlayVideo = { list, index -> playVideos(list, index) },
                            // v2.15.35: Music tab's 유튜브 chip plays audio-only from 0:00.
                            onPlayMusicYoutube = { list, index -> playYouTubeAudio(list, index) },
                            onOpenChannel = { channel -> detail = Route.YtChannel(channel.url, channel.name) },
                            onOpenPlaylist = { playlist -> detail = Route.YtPlaylist(playlist.url, playlist.title, playlist.thumbnail) },
                            onTrackMore = { actionTrack = it },
                            // A tap on an artist's face or name in the results opens the
                            // artist's page (v2.13.0, the listener's request).
                            onOpenArtist = openArtist,
                            onOpenSettings = { detail = Route.Settings },
                            onOpenMood = { detail = Route.Mood(it) },
                            onOpenMoods = { detail = Route.Moods },
                            onOpenLoop = { openLoop() }
                        )
                        Tab.Me -> MeScreen(
                            vm = vm,
                            onOpenStats = { detail = Route.Stats },
                            onOpenRecap = { detail = Route.MomentHome },
                            onOpenSettings = { detail = Route.Settings },
                            onOpenYouTubeLogin = {
                                loginFromSettings = false
                                detail = Route.YoutubeLogin
                            },
                            onSignOutYouTube = { vm.clearYouTubeAccount() },
                            onOpenArtists = { detail = Route.Artists },
                            onOpenArtist = openArtist,
                            onOpenBackup = {
                                backupFromSettings = false
                                detail = Route.BackupRestore
                            }
                        )
                        Tab.Library -> LibraryScreen(
                            vm = vm,
                            visit = libraryVisit,
                            onOpenPlaylist = { id -> detail = Route.LocalPlaylist(id) },
                            onCreatePlaylist = { createPlaylistOpen = true },
                            onOpenSettings = { detail = Route.Settings },
                            onOpenLogin = {
                                loginFromSettings = false
                                detail = Route.YoutubeLogin
                            },
                            onOpenYouTubePlaylist = { url -> detail = Route.YtPlaylist(url) },
                            onPlay = { list, index -> playTracks(list, index, "보관함", source = ListenSource.Library) },
                            onPlayVideo = { list, index -> playVideos(list, index) },
                            onTrackMore = { actionTrack = it },
                            onOpenStats = { detail = Route.Stats },
                            onOpenRecap = { detail = Route.MomentHome },
                            // A history row's menu carries "재생 기록에서 삭제", a saved row's does not.
                            onTrackMoreInHistory = {
                                actionContext = SheetContext.History
                                actionTrack = it
                            },
                            onOpenAllPlaylists = { detail = Route.Playlists },
                            onOpenLocalFiles = { detail = Route.LocalFiles },
                            onOpenSaved = { kind, media -> detail = Route.SavedList(kind, media) },
                            onOpenAlbum = { artist, album -> detail = Route.AlbumView(artist, album) }
                        )
                    }
            }
            }

            // The page above the tabs. Its own state is what the shell changes when a
            // card, a setting or an account is opened; a tab change never reaches it.
            //
            // Every page keeps the same horizontal direction it always had - in from the
            // right and back out to the right - but the tab under it no longer fades away
            // and gets rebuilt on the way back (v2.14.2): the home is still there, so the
            // page arrives over the real page and leaves the real page behind it.
            AnimatedContent(
                modifier = Modifier.fillMaxSize(),
                targetState = detail,
                transitionSpec = {
                    // A library card opens into its page the way the reference does: the
                    // card's shelf stays where it is and the page grows out of the card's
                    // place, from 90% with the card's own spring, instead of sliding in from
                    // the side. Other pages keep the horizontal move that says "back".
                    val morph = (targetState as? Route)?.let { morphKeyOf(it) } != null
                    val leavingMorph = (initialState as? Route)?.let { morphKeyOf(it) } != null
                    if (targetState != null) {
                        if (morph) {
                            // The card's page is revealed by its own growing window; the
                            // home it grew out of stays drawn under it until it has landed.
                            fadeIn(tween(1))
                                .togetherWith(
                                    fadeOut(tween(220, delayMillis = 540))
                                )
                        } else {
                            (slideInHorizontally(
                                animationSpec = tween(300, easing = FastOutSlowInEasing)
                            ) { width -> width } + fadeIn(tween(240)))
                                .togetherWith(fadeOut(tween(170)))
                        }
                    } else if (leavingMorph) {
                        // Closing a card's page: the home fades in from its first frame and
                        // the page shrinks over it, so the window always has something real
                        // under it - the shelf the card was pressed on.
                        fadeIn(tween(160))
                            .togetherWith(
                                fadeOut(tween(ContainerCloseMillis + 40))
                            )
                    } else {
                        fadeIn(tween(240))
                            .togetherWith(
                                slideOutHorizontally(
                                    animationSpec = tween(280, easing = FastOutSlowInEasing)
                                ) { width -> width } + fadeOut(tween(200))
                            )
                    }
                },
                label = "detail"
            ) { route ->
                when {
                    route is Route.BackupRestore -> BackupRestoreScreen(
                        vm = vm,
                        onBack = { detail = if (backupFromSettings) Route.Settings else null }
                    )
                    route is Route.Settings -> SettingsScreen(
                        onBack = { detail = null },
                        onOpenBackup = {
                            backupFromSettings = true
                            detail = Route.BackupRestore
                        },
                        onOpenLogin = {
                            loginFromSettings = true
                            detail = Route.YoutubeLogin
                        },
                        onSignOut = { vm.clearYouTubeAccount() },
                        onChartSourceChanged = { vm.setChartSource(it) },
                        onHotSourceChanged = { vm.setHotSource(it) },
                        onOpenStorage = { detail = Route.Storage },
                        onReplayOnboarding = { onboardingOpen = true },
                        onOpenProfilePicker = {
                            profilePickerRequired = false
                            profilePickerOpen = true
                        },
                        onOpenProfiles = { profilePageOpen = true }
                    )
                    route is Route.YoutubeLogin -> YouTubeLoginScreen(
                        onBack = { detail = if (loginFromSettings) Route.Settings else null },
                        onSignedIn = {
                            vm.loadHome(force = true)
                            vm.loadYouTubeLibrary(force = true)
                        }
                    )
                    route is Route.YtChannel -> ChannelScreen(
                        url = route.url,
                        name = route.name,
                        onBack = { detail = null },
                        onPlayVideo = { list, index -> playVideos(list, index) },
                        onOpenShorts = { list, index ->
                            runCatching { PlaybackManager.controller()?.pause() }
                            shorts = list to index
                        },
                        onOpenPlaylist = { url -> detail = Route.YtPlaylist(url) },
                        onTrackMore = { actionTrack = it }
                    )
                    route is Route.Subscriptions -> SubscriptionsScreen(
                        vm = vm,
                        onBack = { detail = null },
                        onOpenChannel = { url, name -> detail = Route.YtChannel(url, name) }
                    )
                    route is Route.Storage -> StorageScreen(
                        vm = vm,
                        onBack = { detail = null }
                    )
                    route is Route.AlbumView -> AlbumScreen(
                        vm = vm,
                        artist = route.artist,
                        album = route.album,
                        onBack = { detail = null },
                        onPlay = { list, index, title ->
                            playTracks(list, index, title, single = false, source = ListenSource.Library)
                        }
                    )
                    route is Route.Stats -> StatsScreen(
                        vm = vm,
                        onBack = { detail = null },
                        onOpenRecap = { detail = Route.MomentHome }
                    )
                    // Moment never reaches this screen: it is its own branch at the top of
                    // the shell (see the early return above), so the pager, the mini player
                    // and the tab bar are not even composed while the story is open. This
                    // branch stays as the one thing that would open here if that changed -
                    // an empty page, never a story under the tab bar.
                    route is Route.Moment -> Box(Modifier.fillMaxSize())
                    route is Route.MomentHome -> com.velomusic.app.moment.MomentHomeScreen(
                        vm = vm,
                        onBack = { detail = null },
                        onOpenStory = { detail = Route.Moment },
                        onOpenShelf = { range, sort ->
                            detail = Route.MomentShelfPage(range.name, sort.name)
                        },
                        onOpenTimeMachine = { detail = Route.TimeMachine },
                        onPlay = { list, index, title ->
                            playTracks(list, index, title, single = false, source = ListenSource.Moment)
                        }
                    )
                    route is Route.MomentShelfPage -> com.velomusic.app.moment.MomentShelfScreen(
                        vm = vm,
                        rangeName = route.range,
                        sortName = route.sort,
                        onBack = { detail = Route.MomentHome },
                        onPlay = { list, index, title ->
                            playTracks(list, index, title, single = false, source = ListenSource.Moment)
                        }
                    )
                    route is Route.TimeMachine -> TimeMachineScreen(
                        vm = vm,
                        onBack = { detail = null },
                        onPlay = { list, index, title ->
                            playTracks(list, index, title, single = false, source = ListenSource.Library)
                        },
                        onTrackMore = { actionTrack = it },
                        onOpenPlaylist = { id -> detail = Route.LocalPlaylist(id) }
                    )
                    route is Route.LocalFiles -> LocalFilesScreen(
                        vm = vm,
                        onBack = { detail = null },
                        onPlay = { list, index ->
                            playTracks(list, index, "로컬 파일", single = false, source = ListenSource.Library)
                        },
                        onTrackMore = { actionTrack = it }
                    )
                    route is Route.SavedList -> SavedListScreen(
                        vm = vm,
                        kind = route.kind,
                        media = route.media,
                        onBack = { detail = null },
                        onPlay = { list, index -> playTracks(list, index, "보관함", source = ListenSource.Library) },
                        onPlayVideo = { list, index -> playVideos(list, index, source = ListenSource.Library) },
                        onTrackMore = { actionTrack = it },
                        onTrackMoreInHistory = {
                            actionContext = SheetContext.History
                            actionTrack = it
                        }
                    )
                    route is Route.Artist -> ArtistScreen(
                        vm = vm,
                        name = route.name,
                        onBack = { detail = null },
                        // The artist page's own lists play as themselves: a popular song
                        // starts the five popular ones from where it was tapped, and the
                        // endless queue picks up after them. `single = true` dropped the
                        // other four and played the tapped song alone (v2.9.1).
                        onPlay = { list, index -> playTracks(list, index, route.name, single = false, source = ListenSource.Search) },
                        onTrackMore = { actionTrack = it },
                        // `모든 노래` is the playlist design page, headed by the artist's
                        // own name, not a longer list on the artist page (v2.1.0).
                        onOpenAllSongs = { name -> detail = Route.ArtistSongs(name) },
                        onOpenPlaylist = { id -> detail = Route.LocalPlaylist(id) },
                        onOpenArtist = openArtist,
                        onOpenAlbum = { artist, album -> detail = Route.Album(artist, album) },
                        onOpenYouTubePlaylist = { url, title, thumb ->
                            detail = Route.YtPlaylist(url, title, thumb)
                        },
                        onPlayQueue = { list, index, title ->
                            playTracks(list, index, title, single = false, source = ListenSource.Search)
                        },
                        // The magnifier in the page's own bar opens a search starting from
                        // this artist's name (v2.15.16).
                        onSearch = { q ->
                            detail = null
                            vm.setMode(SearchMode.MUSIC)
                            vm.onQueryChange(q)
                            vm.submitSearch()
                            tab = Tab.Search
                        }
                    )
                    route is Route.BrowseList -> BrowseListScreen(
                        vm = vm,
                        which = route.which,
                        onBack = { detail = null },
                        onOpenCard = { card -> detail = routeForCard(card) },
                        onPlayTrack = { track ->
                            playTracks(listOf(track), 0, "빠르게 선택", single = true, source = ListenSource.Home)
                        },
                        onPlayList = { list, index ->
                            playTracks(
                                list,
                                index,
                                com.velomusic.app.data.FreshPicks.TITLE,
                                source = ListenSource.Home
                            )
                        }
                    )
                    route is Route.Playlists -> PlaylistsScreen(
                        vm = vm,
                        onBack = closeDetail,
                        onOpenPlaylist = { id -> detail = Route.LocalPlaylist(id) },
                        onCreatePlaylist = { createPlaylistOpen = true }
                    )
                    route is Route.Artists -> ArtistsScreen(
                        vm = vm,
                        onBack = { detail = null },
                        onOpenArtist = openArtist
                    )
                    route is Route.Top100 -> Top100Screen(
                        vm = vm,
                        onBack = { detail = null },
                        onPlay = { list, index -> playTracks(list, index, "TOP 100 차트", source = ListenSource.Top100) },
                        onTrackMore = { actionTrack = it },
                        onOpenPlaylist = { id -> detail = Route.LocalPlaylist(id) }
                    )
                    route is Route.Moods -> MoodAllScreen(
                        vm = vm,
                        onBack = { detail = null },
                        onOpenMood = { key -> detail = Route.Mood(key) },
                        onSearch = { word ->
                            detail = null
                            tab = Tab.Search
                            if (word.isBlank()) {
                                SearchFocus.bump()
                            } else {
                                vm.onQueryChange(word)
                                vm.submitSearch()
                            }
                        }
                    )
                    route is Route.Mood -> MoodScreen(
                        vm = vm,
                        key = route.key,
                        onBack = { detail = null },
                        onPlay = { list, index ->
                            playTracks(list, index, "분위기", single = false, source = ListenSource.Search)
                        },
                        onOpenPlaylist = { playlist ->
                            detail = Route.YtPlaylist(playlist.url, playlist.title, playlist.thumbnail)
                        },
                        onTrackMore = { actionTrack = it }
                    )
                    route != null -> {
                        val morphKey = morphKeyOf(route)
                        val page: @Composable () -> Unit = {
                            CollectionScreen(
                                route = route,
                                vm = vm,
                                onBack = closeDetail,
                                onPlay = { list, index -> playTracks(list, index, "재생", source = ListenSource.Playlist) },
                                onOpenPlaylist = { id -> detail = Route.LocalPlaylist(id) },
                                onTrackMore = {
                                    actionContext = when {
                                        route is Route.LocalPlaylist -> SheetContext.Playlist(route.id)
                                        route is Route.SavedList && route.kind == "history" -> SheetContext.History
                                        else -> SheetContext.Shelf
                                    }
                                    actionTrack = it
                                }
                            )
                        }
                        if (morphKey != null) {
                            MorphPage(
                                morph = navMorph,
                                leaving = this.transition.targetState == EnterExitState.PostExit
                            ) { page() }
                        } else page()
                    }
                    else -> Unit
                }
            }
        }
        // On a large screen the player bar sits under the page, inside this same column. It
        // used to be a plain child of the shell's row, next to the weighted column: a row
        // measures its plain children first, so with `fillMaxWidth` the bar took the whole
        // remaining width, the column was left 0dp wide and DeX showed the rail and a white
        // page (the 1.7.1 screenshot). Nothing beside the rail may be measured before the
        // body.
        if (tablet) {
            Column(Modifier.fillMaxWidth()) {
                CompositionLocalProvider(LocalHazeState provides hazeState) {
                    ExportBanner(
                        modifier = Modifier
                            .padding(horizontal = 14.dp)
                            .padding(bottom = if (exportVisible) 6.dp else 0.dp)
                    )
                    UpdateBanner(
                        modifier = Modifier
                            .padding(horizontal = 14.dp)
                            .padding(bottom = 6.dp)
                    )
                }
                LiveTabletNowPlayingBar(
                    onOpen = {
                        queueOnOpen = false
                        if (PlaybackManager.state.value.videoMode) {
                            videoCollapsed = false
                            videoOpen = true
                        } else {
                            playerOpen = true
                        }
                    },
                    onPlayPause = { PlaybackManager.playPause(context) },
                    onNext = { PlaybackManager.next() },
                    onPrevious = { PlaybackManager.previous() },
                    onToggleFavorite = { track -> vm.toggleFavorite(track) },
                    onMore = { track -> actionTrack = track },
                    // The queue key opens the queue, not the cover: a key named 대기열 that
                    // lands somewhere else is one tap the listener did not ask to make.
                    onQueue = {
                        queueOnOpen = true
                        playerOpen = true
                    }
                )
            }
        }
        }

        }

        // The home's floating row stays while the player is on its way up or down: the
        // sheet grows out of the mini player and the tab bar has to still be under it, the
        // way the reference shows the page through the move. It is only put away once the
        // sheet has fully landed, where it could not be seen through the page anyway.
        // `derivedStateOf` keeps that a yes/no question: the row is composed and dropped
        // twice per move, not once per animation frame.
        val floatingRowNeeded by remember(playerOpen, videoOpen, shorts) {
            derivedStateOf { !videoOpen && shorts == null && (!playerOpen || playerExpand.value < 0.999f) }
        }
        // The player's own card carries the bar's cover, words and keys while it grows and
        // shrinks. The real mini player is kept composed for the whole move, behind the card:
        // its glass and its backdrop blur are already live when the card comes back down, so
        // the blur fades in with the bar instead of arriving in one frame at the end (the
        // "블러가 끊기는" report, v2.10.0).
        if (!tablet && floatingRowNeeded) {
            // v2.15.24: a light, even veil behind the opening card (0 -> 0.25). It sits under
            // the dock column (drawn after it) so the dock drops out crisp and undimmed, and
            // its alpha is read in the layer - no frame recomposes it.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = com.velomusic.app.ui.WaterFlow.scrimAlpha(playerExpand.value)
                    }
                    .background(Color.Black)
            )
            // v2.15.22: the full-menu panel's scrim - the whole screen dims under the panel
            // the bar's double tap unfolds; a tap anywhere on it puts the panel away. It sits
            // under the dock column (drawn after this block) so the bar stays bright.
            androidx.compose.animation.AnimatedVisibility(
                visible = navMenuOpen,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.34f))
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) { navMenuOpen = false }
                )
            }
            // The system back key closes the panel before it leaves the app.
            BackHandler(enabled = navMenuOpen) { navMenuOpen = false }
            // v2.15.19: the soft bottom scrim behind the floating bar stack. The gap between
            // the capsule and the round search key used to show the list's own text through
            // it; the scrim fades the page into its background there and lets every touch
            // through (it has no pointer input of its own).
            BottomNavScrim(
                rise = WaterFlow.homeProgress(intro.value),
                // v2.15.36: the artist page's paper tints the dock only while that page is
                // the page on top. detail is cleared in the same frame as the back press, so
                // the rosy scrim no longer lingers over the dark home while the exiting
                // artist screen is still composed for its 200ms fade.
                tint = PageBottomScrim.visibleTo(detail is Route.Artist),
                modifier = Modifier.align(Alignment.BottomCenter)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                    .graphicsLayer {
                        // The bar and the tab capsule arrive with the page, not after it.
                        val rise = WaterFlow.homeProgress(intro.value)
                        // v2.15.24: and they leave physically - the whole dock (mini bar,
                        // capsule, search key) slides down off the screen with the player's
                        // own progress instead of turning transparent while the card grows
                        // through it.
                        // v2.15.30: only while OPENING. On a close the dock stays home at
                        // the exact resting rect the card lands on (the listener: "애니메이션
                        // 닫을때를 한번 봐바 위치가 중구난방이야" · "접혔을때 가 위치까지
                        // 애니메이션이 가게"): its own buttons never slide up under the
                        // shrinking card - they crossfade in place at rest (miniBarHandover).
                        val exit = if (playerOpen) WaterFlow.dockExit(playerExpand.value) else 0f
                        translationY = (1f - rise) * 22.dp.toPx() + exit * (size.height + 24.dp.toPx())
                        // v2.15.27 (Mochy's barMotion): alongside the slide the dock also
                        // fades on progress / 0.6 - alpha = 1 - p / 0.6 - so by 60% of the
                        // open it is wholly gone.
                        alpha = (0.12f + 0.88f * rise) * WaterFlow.dockAlpha(playerExpand.value)
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CompositionLocalProvider(LocalHazeState provides hazeState) {
                    ExportBanner(
                        modifier = Modifier.padding(bottom = if (shellPlayer.present || exportVisible) 9.dp else 0.dp)
                    )
                    UpdateBanner(
                        modifier = Modifier.padding(bottom = if (shellPlayer.present) 9.dp else 0.dp)
                    )
                    if (shellPlayer.present) {
                        // v2.15.33 (Mochy's single BottomSheet): the mini bar itself IS the
                        // player sheet's collapsed content (PlayerOverlay's MochyBottomSheet).
                        // This slot only keeps the dock's layout and measures the pill's
                        // resting rectangle - the sheet's clip at p = 0 and the place the
                        // cover's flight starts from.
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .onGloballyPositioned { coordinates ->
                                    val bounds = coordinates.boundsInRoot()
                                    FlowBounds.miniCard = com.velomusic.app.ui.WaterFlow.restingDockRect(
                                        FlowBounds.miniCard,
                                        com.velomusic.app.ui.WfRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
                                        playerExpand.value
                                    )
                                }
                        )
                        Spacer(Modifier.height(9.dp))
                    }
                    // v2.15.22: the full-menu panel unfolds upward from just above the capsule
                    // (a spring with the soft-start long-settle shape); nothing pops up as a
                    // dialog - it is a frosted glass sheet inside the dock column itself.
                    androidx.compose.animation.AnimatedVisibility(
                        visible = navMenuOpen,
                        enter = fadeIn(tween(200)) + slideInVertically(
                            animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)
                        ) { it },
                        exit = fadeOut(tween(180)) + slideOutVertically(tween(240, easing = FastOutSlowInEasing)) { it }
                    ) {
                        NavMenuPanel(
                            current = tab,
                            onTab = { t ->
                                navMenuOpen = false
                                if (t == Tab.Search && tab == Tab.Search) SearchFocus.bump()
                                tab = t
                                detail = null
                            },
                            onRoute = { route ->
                                navMenuOpen = false
                                detail = route
                            }
                        )
                    }
                    if (navMenuOpen) Spacer(Modifier.height(9.dp))
                    FloatingNavBar(
                        current = tab,
                        onSelect = { t ->
                            // A second tap on 검색 while search is already open focuses the
                            // field and brings the keyboard up, the way a search key should.
                            if (t == Tab.Search && tab == Tab.Search) SearchFocus.bump()
                            navMenuOpen = false
                            tab = t
                            detail = null
                        },
                        menuOpen = navMenuOpen,
                        onToggleMenu = { navMenuOpen = !navMenuOpen }
                    )
                }
            }
        }

        CompositionLocalProvider(LocalHazeState provides hazeState) {
        PlayerOverlay(
            vm = vm,
            open = playerOpen,
            onOpen = {
                queueOnOpen = false
                if (PlaybackManager.state.value.videoMode) {
                    // v2.15.35: the collapsed YouTube video reopens as the video player.
                    videoCollapsed = false
                    videoOpen = true
                } else {
                    playerOpen = true
                }
            },
            onClose = {
                playerOpen = false
                queueOnOpen = false
            },
            onOpenVideo = {
                playerOpen = false
                videoCollapsed = false
                videoOpen = true
            },
            onTrackMore = {
                actionPage = 0
                actionContext = SheetContext.Queue
                actionTrack = it
            },
            onAddToPlaylist = {
                // The player's 더보기 has a row of its own: it must open the playlist
                // picker, not the same menu it was pressed in (v2.4.0).
                actionContext = SheetContext.Queue
                actionPage = 1
                actionTrack = it
            },
            onDownload = { vm.download(it) },
            onToggleFavorite = { vm.toggleFavorite(it) },
            onOpenArtist = { name ->
                // The artist page opens over the player, not under it: the player folds
                // away first, so the page is what the listener sees (v2.1.0).
                playerOpen = false
                queueOnOpen = false
                openArtist(name)
            },
            onMoreSheet = {
                actionContext = SheetContext.Queue
                actionPage = 0
                actionTrack = it
            },
            expand = playerExpand,
            openAtQueue = queueOnOpen
        )
        }

        // Loop plays pictures: every row the feed lands on is a video, and the surface is
        // Loop's own. Only a row that arrived without the picture is asked for again; the
        // item of a normal transition is already built as video (v2.10.0).
        // The song is read when the feed opens, not on every playhead tick.
        LaunchedEffect(loopOpen, shellPlayer.present) {
            if (loopOpen && !PlaybackManager.state.value.videoMode) {
                runCatching { PlaybackManager.setVideoMode(context, true) }
            }
        }
        if (loopOpen) {
            LoopScreen(
                onClose = closeLoop,
                onToggleFavorite = { vm.toggleFavorite(it) },
                onTrackMore = { track ->
                    actionPage = 0
                    actionContext = SheetContext.Queue
                    actionTrack = track
                },
                onOpenComments = { track -> commentsTrack = track },
                onNeedMore = { PlaybackManager.ensureQueueFilled() }
            )
        }

        AnimatedVisibility(
            visible = videoOpen,
            enter = slideInVertically(initialOffsetY = { it }, animationSpec = tween(260, easing = FastOutSlowInEasing)) + fadeIn(tween(220)),
            exit = slideOutVertically(targetOffsetY = { it }, animationSpec = tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(180))
        ) {
            VideoScreen(
                // v2.15.35: closing (chevron, swipe down on the picture, system back) folds
                // the picture to the mini bar but stays in VIDEO mode. Only 오디오로 듣기
                // (onOpenPlayer, after setVideoMode(false) in VideoScreen) turns it off.
                onClose = collapseVideoToBar,
                onOpenPlayer = {
                    videoCollapsed = false
                    videoOpen = false
                    playerOpen = true
                },
                onOpenChannel = { url, channelName ->
                    // The watch screen's channel row opens the channel's own YouTube page
                    // (v2.15.14). The picture is turned off so the page is what shows, and
                    // the sound keeps playing as audio.
                    runCatching { PlaybackManager.setVideoMode(context, false) }
                    videoOpen = false
                    detail = Route.YtChannel(url, channelName)
                },
                onTrackMore = { actionTrack = it },
                onAddToPlaylist = { actionTrack = it },
                onDownload = { vm.download(it) },
                onToggleFavorite = { vm.toggleFavorite(it) }
            )
        }

        shorts?.let { (list, start) ->
            ShortsPlayerScreen(
                items = list,
                startIndex = start,
                onClose = { shorts = null },
                onToggleFavorite = { vm.toggleFavorite(it) },
                onOpenComments = { commentsTrack = it }
            )
        }

        // Moment is not drawn here any more: it is its own screen at the top of the shell, and
        // while it is open none of this - the pager, the mini player, the tab bar, the sheets -
        // is composed at all.

        commentsTrack?.let { track ->
            CommentsSheet(track = track, onDismiss = { commentsTrack = null })
        }

        actionTrack?.let { track ->
            TrackActionsSheet(
                track = track,
                vm = vm,
                onDismiss = { actionTrack = null; actionPage = 0 },
                startPage = actionPage,
                onPlayNext = { PlaybackManager.enqueue(track) },
                onOpenComments = { commentsTrack = it },
                // 아티스트 정보 from the player's ⋮ used to sit behind the player, which
                // never closed: the page was built and hidden. The sheet is the player's
                // own, so the player folds away with it (v2.1.0).
                onOpenArtist = { name ->
                    playerOpen = false
                    queueOnOpen = false
                    openArtist(name)
                },
                onOpenVideo = { t ->
                    val playable = !t.isLocal && QueuePlan.isPlayable(t)
                    if (playable) {
                        playerOpen = false
                        videoOpen = true
                        PlaybackManager.setVideoMode(context, true)
                    }
                },
                sheetContext = actionContext,
                onReport = { t ->
                    actionTrack = null
                    reportTrack = t to "song"
                },
                onOpenCast = {
                    actionTrack = null
                    castOpen = true
                }
            )
        }

        if (castOpen) {
            CastSheet(onDismiss = { castOpen = false })
        }

        // v2.15.37: the TV control sheet (a ModalBottomSheet window, so it always sits above
        // the player's Mochy sheet), its small toast, and the Spotify Connect pause: the
        // moment a TV link comes up with TV output, whatever the phone itself was playing is
        // paused so the two devices never play at the same time.
        if (tvSheetOpen) {
            TvControlSheet(onDismiss = { TvSheet.hide() })
        }
        TvToastHost()

        reportTrack?.let { (track, kind) ->
            IssueReportSheet(
                track = track,
                initialKind = kind,
                onDismiss = { reportTrack = null }
            )
        }

        if (createPlaylistOpen) {
            CreatePlaylistSheet(
                onCreate = { name ->
                    vm.library.createPlaylist(name)
                    createPlaylistOpen = false
                    // Made from the playlists page, the page stays open with the new tile;
                    // made from the library, the library keeps its place.
                    if (detail !is Route.Playlists) {
                        tab = Tab.Library
                        detail = null
                    }
                },
                onDismiss = { createPlaylistOpen = false }
            )
        }

        // 프로필 관리 is a page of its own over the shell: the roster, the editor, the
        // picture and the colour, all in one place (v2.15.0). It slides up from the shell
        // and settles on the water-flow curve (v2.15.1).
        androidx.compose.animation.AnimatedVisibility(
            visible = profilePageOpen,
            enter = androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(260)
            ) + androidx.compose.animation.slideInVertically(
                animationSpec = androidx.compose.animation.core.tween(
                    380,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                )
            ) { it / 10 },
            exit = androidx.compose.animation.fadeOut(
                androidx.compose.animation.core.tween(200)
            ) + androidx.compose.animation.slideOutVertically(
                animationSpec = androidx.compose.animation.core.tween(240)
            ) { it / 12 }
        ) {
            Box(Modifier.fillMaxSize().background(Velo.Bg)) {
                ProfilePage(
                    onBack = { profilePageOpen = false },
                    onSwitched = {
                        // The new profile's library, taste and home were switched by the
                        // time this lands: the shell's pages are rebuilt from them.
                        vm.onProfileSwitched()
                        profilePageOpen = false
                    }
                )
            }
        }

        // The launch's own question: who is listening? Drawn over everything, under the
        // first-run tour only when both are asking (a fresh install is one profile and no
        // question at all).
        androidx.compose.animation.AnimatedVisibility(
            visible = profilePickerOpen,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200))
        ) {
            ProfilePickerOverlay(
                canDismiss = !profilePickerRequired,
                onPick = { picked ->
                    profileStore.picked()
                    profilePickerOpen = false
                    profilePickerRequired = false
                    if (picked.id != activeProfileId) {
                        com.velomusic.app.data.ProfileSwitch.switchTo(context, picked.id) {
                            vm.onProfileSwitched()
                        }
                    }
                },
                onManage = {
                    profilePickerOpen = false
                    profilePickerRequired = false
                    profilePageOpen = true
                },
                onDismiss = {
                    profileStore.picked()
                    profilePickerOpen = false
                    profilePickerRequired = false
                }
            )
        }

        // The first-run tour sits above every sheet and the player: it is the one screen a
        // new listener sees before anything else (v2.7.0).
        if (onboardingOpen) {
            OnboardingScreen(
                onDone = { onboardingOpen = false },
                onOpenYouTubeLogin = {
                    settingsStore.onboarded = true
                    onboardingOpen = false
                    loginFromSettings = false
                    detail = Route.YoutubeLogin
                }
            )
        }

        // The curtain is drawn last so it is over every sheet and bar of the first frame;
        // by the time it is gone the home is loaded behind it.
        IntroCurtain(intro = intro)
    }
    }
    }
}

/**
 * The shell's one horizontal arrangement: the rail on a large screen, the body column beside
 * it.
 *
 * Everything the shell floats - the banners, the player bar, the bottom tab bar - is a child
 * of [body], never a sibling here. A row measures its plain children before its weighted one,
 * so a plain `fillMaxWidth` sibling takes the whole remaining width and leaves the body 0dp:
 * on DeX that was the rail and a blank white page (the 1.7.1 screenshot), and the player bar
 * was the one that took it. V172Test holds the body's width beside a rail and a player bar.
 */
@Composable
internal fun ShellColumns(
    tablet: Boolean,
    rail: @Composable () -> Unit,
    body: @Composable ColumnScope.() -> Unit
) {
    Row(Modifier.fillMaxSize()) {
        if (tablet) rail()
        Column(Modifier.weight(1f, fill = true).fillMaxHeight(), content = body)
    }
}

/** The violet the floating bar's active tab and search key wear - Velo Store 6's (v2.15.18). */
private val NavViolet = Color(NavSpec.ACCENT)

/**
 * The Velo Store 6 floating bar's glass, unified with the collapsed mini player (v2.15.27).
 *
 * The capsule and the round search key used to carry their own recipe (0x161820 / 0xE6 tint,
 * 30dp blur, 1dp rim at 0.18) which read heavier than the mini player bar above them (36dp
 * blur, 0.92 / 0.32..0.62 frost, 0.8dp rim at 0.14). Both now come from [GlassBarStyle] and
 * the same [glass] modifier, at the collapsed mini player's strength - one material, one set.
 */
@Composable
private fun Modifier.navGlass(shape: androidx.compose.ui.graphics.Shape): Modifier =
    glass(
        shape = shape,
        fill = Velo.Glass,
        borderAlpha = GlassBarStyle.BORDER_ALPHA,
        borderWidth = GlassBarStyle.BORDER_WIDTH_DP.dp,
        blurRadius = GlassBarStyle.BLUR_RADIUS_DP.dp
    )

/**
 * The bottom scrim behind the floating bar stack (v2.15.19): transparent at its top, the
 * page's own background at its foot, where the capsule and the round search key float.
 * It is a plain drawing box - no pointer input - so touches pass straight through.
 */
@Composable
private fun BottomNavScrim(rise: Float, tint: Color?, modifier: Modifier = Modifier) {
    // v2.15.32: a page with its own paper (the artist page's picture-edge surface) hands
    // that colour here, so the bottom scrim melts into the page instead of cutting to the
    // app's light canvas (the dark artist page's white band under the mini bar).
    // v2.15.36: the colour glides (200ms - the exit's own fade) between that paper and the
    // canvas, so leaving the artist page fades the dock's tint out with the page instead of
    // freezing it and snapping it away.
    val bg by androidx.compose.animation.animateColorAsState(
        targetValue = tint ?: Velo.Bg,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "navScrimTint"
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(NavSpec.SCRIM_HEIGHT_DP.dp)
            .graphicsLayer { alpha = 0.12f + 0.88f * rise }
            .background(
                Brush.verticalGradient(
                    *NavSpec.SCRIM_STOPS
                        .map { (at, a) -> at to bg.copy(alpha = a) }
                        .toTypedArray()
                )
            )
    )
}

/**
 * The main shell's floating navigation, after Velo Store 6 (v2.15.18): one frosted capsule
 * with the four destinations of the app (v2.15.19: 홈 · 보관함 · 유튜브 · 나) - a thin line
 * glyph over its short Korean label, the active one in violet with a short violet indicator
 * on the capsule's top edge - and, to its right, the separate round search key in the same
 * glass with a violet magnifier that jumps straight to the search page (and focuses the
 * field when the search page is already open).
 */
@Composable
private fun FloatingNavBar(
    current: Tab,
    onSelect: (Tab) -> Unit,
    /** v2.15.22: whether the full-menu panel is unfolded above the capsule. */
    menuOpen: Boolean = false,
    /** A quick double tap on the capsule asks the shell to toggle that panel. */
    onToggleMenu: () -> Unit = {}
) {
    // v2.15.19: 탐색 is reached by the separate round search key, so the capsule carries the
    // four remaining destinations (홈 · 보관함 · 유튜브 · 나) at equal widths.
    val tabs = ShellTabs
    // The double tap is watched in the Initial pass without consuming anything: every tab
    // keeps its own clickable and answers a single tap at once (no waiting out the double
    // tap window), and a second tap inside [NavSpec.DOUBLE_TAP_MS] of the first toggles the
    // full-menu panel. The search key beside the capsule is not part of it.
    val currentToggle by rememberUpdatedState(onToggleMenu)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .height(NavSpec.BAR_HEIGHT_DP.dp)
                .shadow(
                    elevation = 14.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.10f),
                    spotColor = Color.Black.copy(alpha = 0.16f)
                )
                .navGlass(CircleShape)
                .pointerInput(Unit) {
                    var lastUp = 0L
                    var lastPos = Offset.Zero
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val up = waitForUpOrCancellation(PointerEventPass.Initial)
                        if (up != null) {
                            val slop = viewConfiguration.touchSlop * 2f
                            val tap = (up.position - down.position).getDistance() <= slop &&
                                up.uptimeMillis - down.uptimeMillis <= 400L
                            if (tap) {
                                val now = up.uptimeMillis
                                val quickAgain = lastUp != 0L && now - lastUp in 1..NavSpec.DOUBLE_TAP_MS &&
                                    (down.position - lastPos).getDistance() <= slop * 2f
                                if (quickAgain) {
                                    lastUp = 0L
                                    currentToggle()
                                } else {
                                    lastUp = now
                                    lastPos = down.position
                                }
                            } else {
                                lastUp = 0L
                            }
                        }
                    }
                }
        ) {
            val itemWidth = maxWidth / tabs.size
            // -1 while the search page is on screen: it has no tab in the capsule, so no
            // indicator is drawn (and nothing crashes on the missing index).
            val index = tabs.indexOf(current)
            val position by animateFloatAsState(
                targetValue = index.coerceAtLeast(0).toFloat(),
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                label = "navPill"
            )
            // The active indicator (v2.15.21): a short violet capsule centred over the tab,
            // a few dips below the capsule's top edge where the round ends have receded - so
            // on 홈 and 나 it stays wholly inside the glass instead of being cut by the corner.
            if (index >= 0) {
                Box(
                    Modifier
                        .offset(
                            x = NavSpec.indicatorLeftDp(maxWidth.value, itemWidth.value, position).dp,
                            y = NavSpec.INDICATOR_TOP_DP.dp
                        )
                        .width(NavSpec.INDICATOR_W_DP.dp)
                        .height(NavSpec.INDICATOR_H_DP.dp)
                        .clip(CircleShape)
                        .background(NavViolet)
                )
            }
            // Velo UI tap motion (v2.15.4): a tab's glyph answers the tap with one move. The
            // counters live only for the bar; an idle tab schedules nothing.
            val taps = remember { tabs.associateWith { TapTrigger() } }
            Row(Modifier.fillMaxSize()) {
                tabs.forEach { t ->
                    val selected = t == current
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .clickable {
                                taps[t]?.tap()
                                onSelect(t)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            VeloTapPopIcon(
                                icon = t.icon,
                                tint = if (selected) NavViolet else Velo.Muted,
                                trigger = taps[t]?.count ?: 0,
                                modifier = Modifier.size(22.dp),
                                contentDescription = t.label
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                t.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) NavViolet else Velo.Muted,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(NavSpec.SEARCH_GAP_DP.dp))
        // The separate round search key: the same glass, the violet magnifier.
        val searchTap = remember { TapTrigger() }
        Box(
            Modifier
                .size(NavSpec.SEARCH_SIZE_DP.dp)
                .shadow(
                    elevation = 14.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.10f),
                    spotColor = Color.Black.copy(alpha = 0.16f)
                )
                .navGlass(CircleShape)
                .clickable {
                    searchTap.tap()
                    if (current == Tab.Search) SearchFocus.bump()
                    onSelect(Tab.Search)
                },
            contentAlignment = Alignment.Center
        ) {
            VeloTapPopIcon(
                icon = VeloIcons.Search,
                tint = NavViolet,
                trigger = searchTap.count,
                modifier = Modifier.size(24.dp),
                contentDescription = "검색"
            )
        }
    }
}

/** One shortcut of the full-menu panel (v2.15.22): only screens the app really has. */
private data class NavShortcut(val label: String, val icon: ImageVector, val route: Route)

/** The five screens of the shell, the search page (탐색) included. */
private val NavMenuTabs: List<Triple<String, Tab, ImageVector>> = listOf(
    Triple("홈", Tab.Music, VeloIcons.Home),
    Triple("탐색", Tab.Search, VeloIcons.Search),
    Triple("보관함", Tab.Library, VeloIcons.Library),
    Triple("유튜브", Tab.YouTube, VeloIcons.YouTube),
    Triple("나", Tab.Me, VeloIcons.Person)
)

/** The real pages behind the bar's double tap: every one is an existing Route. */
private val NavMenuShortcuts: List<NavShortcut> = listOf(
    NavShortcut("좋아요", VeloIcons.Heart, Route.SavedList("liked", "all")),
    NavShortcut("재생목록", VeloIcons.Queue, Route.Playlists),
    NavShortcut("기록", VeloIcons.Clock, Route.SavedList("history", "all")),
    NavShortcut("통계", VeloIcons.Chart, Route.Stats),
    NavShortcut("Moment", VeloIcons.Sparkle, Route.MomentHome),
    NavShortcut("백업 · 복구", VeloIcons.Cloud, Route.BackupRestore),
    NavShortcut("저장 공간", VeloIcons.Download, Route.Storage),
    NavShortcut("로컬 파일", VeloIcons.Music, Route.LocalFiles),
    NavShortcut("설정", VeloIcons.Settings, Route.Settings)
)

/**
 * The full menu the floating bar's double tap unfolds (v2.15.22) - an inline frosted glass
 * panel right above the capsule, not a dialog. The five shell screens on top, then every
 * real shortcut of the app on a four-column grid, each cell at least 48dp tall.
 */
@Composable
private fun NavMenuPanel(
    current: Tab,
    onTab: (Tab) -> Unit,
    onRoute: (Route) -> Unit
) {
    val shape = RoundedCornerShape(NavSpec.MENU_RADIUS_DP.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 14.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.10f),
                spotColor = Color.Black.copy(alpha = 0.16f)
            )
            .navGlass(shape)
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        Text(
            "전체 메뉴",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            NavMenuTabs.forEach { (label, t, icon) ->
                NavMenuItem(
                    label = label,
                    icon = icon,
                    selected = t == current,
                    modifier = Modifier.weight(1f)
                ) { onTab(t) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
        Spacer(Modifier.height(10.dp))
        Text(
            "바로가기",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        Spacer(Modifier.height(4.dp))
        NavMenuShortcuts.chunked(NavSpec.MENU_COLUMNS).forEach { rowItems ->
            Row(Modifier.fillMaxWidth()) {
                rowItems.forEach { item ->
                    NavMenuItem(
                        label = item.label,
                        icon = item.icon,
                        selected = false,
                        modifier = Modifier.weight(1f)
                    ) { onRoute(item.route) }
                }
                repeat(NavSpec.MENU_COLUMNS - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** One cell of the full-menu panel: a glyph over its word, 48dp tall at the least. */
@Composable
private fun NavMenuItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tint = if (selected) NavViolet else Velo.Text
    Column(
        modifier
            .heightIn(min = NavSpec.MENU_CELL_DP.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (selected) NavViolet.copy(alpha = 0.14f) else Velo.wash(0.05f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.height(5.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackActionsSheet(
    track: Track,
    vm: MainViewModel,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onOpenComments: (Track) -> Unit,
    onOpenArtist: (String) -> Unit,
    /** Opens this song's video; the player's own sheet carries it too. */
    onOpenVideo: (Track) -> Unit = {},
    /** Where the sheet was opened: a playlist row, the history, the queue, or a shelf. */
    sheetContext: SheetContext = SheetContext.Shelf,
    /** 0 is the menu; 1 is the playlist picker behind it. */
    startPage: Int = 0,
    /** Files a report about this song or its lyrics (v2.7.0). */
    onReport: (Track) -> Unit = {},
    /** Opens the Bluetooth/cast speakers sheet (v2.7.0). */
    onOpenCast: () -> Unit = {}
) {
    val context = LocalContext.current
    val library by vm.library.state.collectAsStateWithLifecycle()
    val exportState by ExportCenter.state.collectAsStateWithLifecycle()
    val playback by PlaybackManager.state.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var page by remember { mutableStateOf(startPage) }
    var newName by remember { mutableStateOf("" ) }
    var pendingFormat by remember { mutableStateOf<ExportFormat?>(null) }
    val fav = library.isFavorite(track.id)
    val settings = remember { com.velomusic.app.data.SettingsStore.get(context) }
    val saved = library.downloads.any { it.track.id == track.id && it.status != "failed" }
    val playlistsWith = library.playlists.filter { p -> p.tracks.any { it.id == track.id } }
    val inHistory = library.recent.any { it.id == track.id }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val format = pendingFormat
        pendingFormat = null
        if (granted && format != null) ExportCenter.export(context, track, format)
    }

    fun exportTo(format: ExportFormat) {
        if (ExportCenter.needsStoragePermission(context)) {
            pendingFormat = format
            storagePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            ExportCenter.export(context, track, format)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // The sheet is its own window, so the Haze state of the screen behind it cannot
        // reach it: a translucent surface just showed the artwork and text raw. It is
        // transparent now and draws its own blur — the playing album art, blurred hard,
        // under a frosted tint — which reads as glass in both themes.
        containerColor = Color.Transparent,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Box {
            val cover = track.thumbnail
            if (cover != null) {
                ArtImage(
                    cover,
                    Modifier
                        .matchParentSize()
                        .blur(64.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                )
            }
            Box(
                Modifier
                    .matchParentSize()
                    .background(if (Velo.isDark) Velo.Bg.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.86f))
            )
        // A tall sheet on a small phone used to cut off its own last rows: there was no
        // scrolling anywhere, so "MP3로 기기 저장" and "삭제" sat below the screen edge.
        // The body now has a bounded height and scrolls inside it, on both pages.
        val maxBody = (LocalConfiguration.current.screenHeightDp * 0.72f).dp
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 14.dp, bottom = 20.dp)
                .navigationBarsPadding()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtImage(track.thumbnail, Modifier.size(56.dp), corner = 12.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = Velo.Muted, maxLines = 1)
                    // The badge of a song the app plays from YouTube: the service, and - when
                    // the setting says so - the artist the row belongs to (v2.7.0).
                    if (track.kind == com.velomusic.app.data.TrackKind.MUSIC &&
                        track.id.length == 11 && !track.isLocal
                    ) {
                        Row(
                            Modifier
                                .padding(top = 4.dp)
                                .clip(CircleShape)
                                .background(Velo.Surface2)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(VeloIcons.YouTube, null, tint = Velo.Danger, modifier = Modifier.size(11.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (settings.youtubeMusicBadgeArtist && track.artist.isNotBlank()) {
                                    "YouTube Music · ${track.artist}"
                                } else {
                                    "YouTube Music"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            if (page == 0) {
                // The menu itself scrolls: on a short screen the list of actions is taller
                // than the sheet, and nothing may be left below the edge.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxBody)
                        .verticalScroll(rememberScrollState())
                ) {
                // Repeat and shuffle belong to the queue, but they sit here so the "..."
                // is the single place for everything about what is playing.
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val repeatOn = playback.repeatMode != androidx.media3.common.Player.REPEAT_MODE_OFF
                    SheetToggle(
                        icon = if (playback.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE) VeloIcons.RepeatOne else VeloIcons.Repeat,
                        label = if (repeatOn) "반복 켬" else "반복",
                        active = repeatOn,
                        modifier = Modifier.weight(1f)
                    ) { PlaybackManager.cycleRepeat() }
                    SheetToggle(
                        icon = VeloIcons.Shuffle,
                        label = if (playback.shuffle) "셔플 켬" else "셔플",
                        active = playback.shuffle,
                        modifier = Modifier.weight(1f)
                    ) { PlaybackManager.toggleShuffle() }
                }
                if (track.artist.isNotBlank() || sheetContext is SheetContext.Queue) {
                    SheetAction(VeloIcons.Person, "아티스트 정보", Velo.Text) {
                        onOpenArtist(track.artist)
                        onDismiss()
                    }
                }
                SheetAction(if (fav) VeloIcons.Heart else VeloIcons.HeartOutline, if (fav) "좋아요 취소" else "좋아요", if (fav) Velo.Accent else Velo.Text) {
                    vm.toggleFavorite(track)
                }
                // Keeping a song - or everything by its artist - out of the recommendations.
                // The choice lands at once: the song leaves the queue behind the player, the
                // home rows on screen and every radio that is built from now on.
                val blocks = com.velomusic.app.data.BlockStore.get(context)
                val blockedSong = blocks.isTrackBlocked(track.id)
                val blockedArtist = track.artist.isNotBlank() && blocks.isArtistBlocked(track.artist)
                if (track.id.length == 11 && !track.isLocal) {
                    SheetAction(
                        if (blockedSong) VeloIcons.Check else VeloIcons.Close,
                        if (blockedSong) "이 노래 추천 다시 받기" else "이 노래 추천 안 함",
                        Velo.Text
                    ) {
                        if (blockedSong) blocks.unblockTrack(track.id)
                        else {
                            blocks.blockTrack(track)
                            PlaybackManager.removeFromQueue(track.id)
                            PlaybackManager.setNotice("이 노래는 이제 추천에 나오지 않습니다")
                        }
                        vm.applyBlocklist()
                    }
                }
                if (track.artist.isNotBlank()) {
                    SheetAction(
                        if (blockedArtist) VeloIcons.Check else VeloIcons.Close,
                        if (blockedArtist) "이 아티스트 추천 다시 받기" else "이 아티스트 추천 안 함",
                        Velo.Text
                    ) {
                        if (blockedArtist) blocks.unblockArtist(track.artist)
                        else {
                            blocks.blockArtist(track.artist)
                            PlaybackManager.setNotice("${track.artist} 곡은 이제 추천에 나오지 않습니다")
                        }
                        vm.applyBlocklist()
                    }
                }
                SheetAction(VeloIcons.Plus, "재생목록에 추가", Velo.Text) { page = 1 }
                if (track.id.length == 11 && !track.isLocal) {
                    SheetAction(VeloIcons.Queue, "댓글 보기", Velo.Text) {
                        onOpenComments(track)
                        onDismiss()
                    }
                }
                SheetAction(VeloIcons.Queue, "대기열에 추가", Velo.Text) {
                    onPlayNext()
                    onDismiss()
                }
                // 재생 중인 곡 바로 뒤에 놓기 (v2.9.0): what the queue screen's own order
                // cannot say, because adding at the end is not the same as playing next.
                SheetAction(VeloIcons.Next, "다음 순서로 재생", Velo.Text) {
                    PlaybackManager.playNext(track)
                    onDismiss()
                }
                // Sending the song to the TV (v2.15.37): this used to read the account's
                // remote-play peer and only raise a notice, so the key looked dead. It now
                // opens the TV control sheet over the player - the live remote when a TV is
                // connected (`현재 곡 TV로 보내기` / `대기열에 추가`), or TV와 연결 with QR
                // 스캔 and the 8-character code field when it is not.
                if (!track.isLocal) {
                    SheetAction(VeloIcons.Tv, "다른 기기로 전송", Velo.Text) {
                        onDismiss()
                        TvSheet.show()
                    }
                }
                SheetAction(VeloIcons.Volume, "오디오 기기 · 블루투스", Velo.Text) {
                    onOpenCast()
                }
                SheetAction(VeloIcons.Info, "이상한 곡 · 싱크 오류 보고", Velo.Text) {
                    onReport(track)
                }
                // A row that is already a file on this device has nothing to save or export:
                // it is the file (v2.3.0).
                if (!track.isLocal) {
                    SheetAction(
                        VeloIcons.Download,
                        if (saved) "오프라인 저장 삭제" else "오프라인 저장",
                        if (saved) Velo.Teal else Velo.Text
                    ) {
                        if (saved) vm.removeDownload(track.id) else vm.download(track)
                        if (!saved) onDismiss()
                    }
                }
                if (track.kind != com.velomusic.app.data.TrackKind.MUSIC) {
                    SheetAction(VeloIcons.Video, "MP4로 기기 저장", Velo.Text) {
                        exportTo(ExportFormat.MP4)
                        onDismiss()
                    }
                }
                if (track.id.length == 11 && !track.isLocal && track.kind == com.velomusic.app.data.TrackKind.MUSIC) {
                    SheetAction(VeloIcons.Video, "영상으로 보기", Velo.Text) {
                        onOpenVideo(track)
                        onDismiss()
                    }
                }
                if (!track.isLocal) {
                    SheetAction(VeloIcons.Music, "MP3로 기기 저장", Velo.Text) {
                        exportTo(ExportFormat.MP3)
                        onDismiss()
                    }
                }
                // The queue that is playing can be kept as a playlist in one tap.
                if (sheetContext is SheetContext.Queue || playback.queue.size > 1) {
                    SheetAction(VeloIcons.Plus, "현재 재생 목록 저장", Velo.Text) {
                        val name = playback.queueTitle.ifBlank { "재생목록" }
                        vm.library.createPlaylist(
                            if (playback.queueTitle.isBlank()) "저장한 재생목록" else "$name 저장"
                        )
                        val saved = vm.library.state.value.playlists.firstOrNull {
                            it.name == (if (playback.queueTitle.isBlank()) "저장한 재생목록" else "$name 저장")
                        }
                        if (saved != null) {
                            playback.queue.forEach { row -> vm.library.addToPlaylist(saved.id, row) }
                        }
                        onDismiss()
                    }
                }
                val state = exportState
                if (state is ExportState.Running && state.trackId == track.id) {
                    Spacer(Modifier.height(10.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Velo.Surface2)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            "${state.format.label} 저장 중 · ${(state.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Text
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(Velo.wash(0.12f))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(state.progress)
                                    .height(3.dp)
                                    .clip(CircleShape)
                                    .background(Velo.Accent)
                            )
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            "Download/VeloMusic 폴더에 저장됩니다",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2
                        )
                    }
                }
                // The delete action follows the list the sheet was opened from, so a
                // playlist row never offers "재생 기록에서 삭제".
                when (sheetContext) {
                    is SheetContext.Playlist -> {
                        Spacer(Modifier.height(6.dp))
                        SheetAction(VeloIcons.Trash, "이 재생목록에서 삭제", Velo.Danger) {
                            vm.library.removeFromPlaylist(sheetContext.playlistId, track.id)
                            onDismiss()
                        }
                    }
                    SheetContext.History -> if (inHistory) {
                        Spacer(Modifier.height(6.dp))
                        SheetAction(VeloIcons.Clock, "재생 기록에서 삭제", Velo.Danger) {
                            vm.library.removeHistory(track.id)
                        }
                    }
                    SheetContext.Queue -> {
                        Spacer(Modifier.height(6.dp))
                        SheetAction(VeloIcons.Trash, "대기열에서 삭제", Velo.Danger) {
                            PlaybackManager.removeFromQueue(track.id)
                            onDismiss()
                        }
                    }
                    SheetContext.Shelf -> Unit
                }
                if (playlistsWith.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "저장된 재생목록: " + playlistsWith.joinToString(", ") { it.name },
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconAction(VeloIcons.Back, "뒤로", { page = 0 }, size = 18.dp, tint = Velo.Muted)
                    Text("재생목록 선택", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                }
                Spacer(Modifier.height(6.dp))
                if (library.playlists.isEmpty()) {
                    Text(
                        "재생목록이 없습니다. 아래에서 새로 만들어 보세요.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Velo.Muted,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                }
                // Each playlist shows its own cover - the chosen one, or the 2x2 collage of
                // its songs - and the list scrolls smoothly however many there are.
                LazyColumn(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxBody)
                        .weight(1f, fill = false)
                ) {
                    items(library.playlists.distinctBy { it.id }, key = { it.id }) { playlist ->
                        val contains = playlist.tracks.any { it.id == track.id }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (!contains) vm.library.addToPlaylist(playlist.id, track)
                                    onDismiss()
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlaylistCover(
                                playlist,
                                Modifier.size(46.dp),
                                corner = 11.dp,
                                iconSize = 16.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    playlist.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (contains) Velo.Teal else Velo.Text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${playlist.tracks.size}곡" + if (contains) " · 이미 저장됨" else "",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Velo.Muted2,
                                    maxLines = 1
                                )
                            }
                            if (contains) {
                                Icon(VeloIcons.Check, null, tint = Velo.Teal, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Velo.Surface2)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        BasicTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Velo.Text),
                            cursorBrush = SolidColor(Velo.Accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                if (newName.isNotBlank()) {
                                    vm.library.createPlaylist(newName, track)
                                    newName = ""
                                    onDismiss()
                                }
                            }),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                        )
                        if (newName.isEmpty()) {
                            Text("새 재생목록 이름", style = MaterialTheme.typography.bodyLarge, color = Velo.Muted2, modifier = Modifier.padding(vertical = 12.dp))
                        }
                    }
                    Text(
                        "만들기",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (newName.isBlank()) Velo.Muted2 else Velo.Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = newName.isNotBlank()) {
                                vm.library.createPlaylist(newName, track)
                                newName = ""
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                }
            }
        }
        }
    }
}

/**
 * The slim notice for "this is being written into Download/VeloMusic". It keeps the
 * progress of a long export on screen after the sheet that started it is gone, and stays
 * out of the way on the next launch.
 */
@Composable
private fun ExportBanner(modifier: Modifier = Modifier) {
    val state by ExportCenter.state.collectAsStateWithLifecycle()
    val hidden by ExportCenter.hidden.collectAsStateWithLifecycle()
    if (hidden || state is ExportState.Idle) return
    val running = state as? ExportState.Running
    val done = state as? ExportState.Done
    val failed = state as? ExportState.Failed
    Row(
        modifier = modifier
            .fillMaxWidth()
            .glass(shape = VeloShapes.Bar, fill = Velo.GlassStrong, borderAlpha = 0.16f)
            .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(Velo.Accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(VeloIcons.Download, null, tint = Velo.AccentSoft, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    running != null -> "${running.format.label} 저장 중"
                    done != null -> "${done.format.label} 저장 완료"
                    else -> "${failed?.format?.label ?: ""} 저장 실패"
                },
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.5.sp),
                color = Velo.Text,
                maxLines = 1
            )
            Text(
                when {
                    running != null -> running.stage + " · " + (running.progress * 100).toInt() + "%"
                    done != null -> done.path
                    else -> failed?.message ?: ""
                },
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    failed != null -> Velo.Danger
                    done != null -> Velo.Teal
                    else -> Velo.Muted
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (running != null) {
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Velo.wash(0.12f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(running.progress)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(Velo.Accent)
                    )
                }
            }
        }
        IconAction(VeloIcons.Close, "닫기", { ExportCenter.dismiss() }, size = 14.dp, tint = Velo.Muted2)
    }
}

@Composable
private fun SheetToggle(
    icon: ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) Velo.Accent.copy(alpha = 0.16f) else Velo.Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (active) Velo.Accent else Velo.Text, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (active) Velo.Accent else Velo.Text,
            maxLines = 1
        )
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Velo.Surface2),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = Velo.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreatePlaylistSheet(onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        dragHandle = { SheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("새 재생목록", style = MaterialTheme.typography.titleLarge, color = Velo.Text)
            Spacer(Modifier.height(12.dp))
            BasicTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Velo.Text),
                cursorBrush = SolidColor(Velo.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onCreate(name) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Velo.Surface2)
                    .padding(14.dp)
            )
            if (name.isBlank()) {
                Spacer(Modifier.height(4.dp))
                Text("이름을 입력해 주세요", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
            }
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (name.isBlank()) Velo.Surface3 else Velo.Text)
                    .clickable(enabled = name.isNotBlank()) { onCreate(name) }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "만들기",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (name.isBlank()) Velo.Muted2 else Velo.Bg
                )
            }
        }
    }
}

@Composable
fun SheetHandle() {
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Velo.Surface3))
    }
}



// ---------------------------------------------------------------------------
// Tablet shell
// ---------------------------------------------------------------------------

/**
 * The left sidebar of the large-screen layout, as the web player's page draws it.
 *
 * A full-height column flush with the window's left edge - the surface of the page, a
 * hairline at its right - rather than the floating card 1.7.x had: the wordmark and its
 * icon at the top, the five destinations as filled pills when chosen, then the shelves the
 * listener actually keeps (좋아요 and their own playlists), and 새 플레이리스트 pinned to
 * the bottom. The bottom tab bar is gone here, because this rail is the navigation, exactly
 * as on the web where the same page is opened on a desk.
 */
@Composable
private fun TabletRail(
    current: Tab,
    settingsOpen: Boolean,
    widthDp: Float,
    likedCount: Int,
    playlists: List<Playlist>,
    onSelect: (Tab) -> Unit,
    onSettings: () -> Unit,
    onOpenLiked: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onCreatePlaylist: () -> Unit
) {
    Column(
        Modifier
            .width(widthDp.dp)
            .fillMaxHeight()
            .background(Velo.Surface)
            .statusBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 18.dp, top = 22.dp, bottom = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Velo.Bg)
                    .border(0.8.dp, Velo.Line, RoundedCornerShape(9.dp))
            ) {
                VeloMark(Modifier.fillMaxSize().padding(5.dp), corner = 0.30f)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                "VeloMusic",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                fontWeight = FontWeight.Bold,
                color = Velo.Text,
                maxLines = 1
            )
        }

        val items = listOf(
            Triple(Tab.Music, VeloIcons.Home, "홈"),
            Triple(Tab.Search, VeloIcons.Search, "검색"),
            Triple(Tab.Library, VeloIcons.Library, "보관함"),
            Triple(Tab.YouTube, VeloIcons.YouTube, "유튜브"),
            Triple(Tab.Me, VeloIcons.Person, "나")
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            items.forEach { (target, icon, label) ->
                RailItem(
                    icon = icon,
                    label = label,
                    selected = current == target,
                    onClick = { onSelect(target) }
                )
            }
            RailItem(
                icon = VeloIcons.Settings,
                label = "설정",
                selected = settingsOpen,
                onClick = onSettings
            )
        }

        Spacer(Modifier.height(18.dp))
        Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
        Spacer(Modifier.height(16.dp))

        Text(
            "내 플레이리스트",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            modifier = Modifier.padding(start = 24.dp, bottom = 8.dp)
        )

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .padding(horizontal = 12.dp)
        ) {
            // The two shelves the web page leads with: the liked songs, then the playlists.
            RailShelf(
                title = "좋아요 표시한 곡",
                subtitle = if (likedCount > 0) "${likedCount}곡" else "아직 없음",
                cover = null,
                selected = false,
                onClick = onOpenLiked
            )
            playlists.take(6).forEach { playlist ->
                RailShelf(
                    title = playlist.name,
                    subtitle = "${playlist.tracks.size}곡",
                    cover = playlist.tracks.firstOrNull()?.thumbnail ?: playlist.cover,
                    selected = false,
                    onClick = { onOpenPlaylist(playlist.id) }
                )
            }
        }

        Spacer(Modifier.weight(1f, fill = false))
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onCreatePlaylist)
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(VeloIcons.Plus, null, tint = Velo.Muted, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(11.dp))
            Text(
                "새 플레이리스트",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.5.sp),
                color = Velo.Muted,
                maxLines = 1
            )
        }
    }
}

/** One destination of the rail: a filled pill when it is the page on screen. */
@Composable
private fun RailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    val tap = rememberTapTrigger()
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .padding(vertical = 2.dp)
            .clip(shape)
            .background(if (selected) Velo.Text else Color.Transparent)
            .clickable {
                tap.tap()
                onClick()
            }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VeloIconGlyph(
            icon = icon,
            tint = if (selected) Velo.Bg else Velo.Muted,
            trigger = tap.count,
            modifier = Modifier.size(19.dp),
            contentDescription = label,
            active = selected
        )
        Spacer(Modifier.width(14.dp))
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 14.5.sp,
            color = if (selected) Velo.Bg else Velo.Muted,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

/** One playlist line of the rail: its cover, its name and how many songs it holds. */
@Composable
private fun RailShelf(
    title: String,
    subtitle: String,
    cover: String?,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) Velo.Surface2 else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtImage(
            cover,
            Modifier.size(34.dp),
            corner = 8.dp,
            iconSize = 13.dp
        )
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.5.sp),
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * The one player bar of the tablet layout: what is playing, the transport, the seek bar and
 * the two keys that open the queue and the song's menu. Tapping the rest of the bar opens
 * the full player.
 */
@Composable
private fun TabletNowPlayingBar(
    state: com.velomusic.app.player.PlayerState,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleFavorite: () -> Unit,
    onMore: () -> Unit,
    onQueue: () -> Unit
) {
    val track = state.current ?: return
    val context = LocalContext.current
    val library by LibraryStore.get(context).state.collectAsStateWithLifecycle()
    val favorite = library.isFavorite(track.id)
    val position = rememberPlaybackPosition(state.playing, track.id, smooth = false)
    val duration = state.durationMs.takeIf { it > 0 } ?: track.durationSec * 1000

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        val wide = maxWidth >= 560.dp
        Row(
            Modifier
                .fillMaxWidth()
                .height(86.dp)
                .onGloballyPositioned { coordinates ->
                    val bounds = coordinates.boundsInRoot()
                    FlowBounds.miniCard = WfRect(bounds.left, bounds.top, bounds.right, bounds.bottom)
                }
                .magazineCard(radius = 26.dp, fill = Velo.GlassStrong)
                .clickable(onClick = onOpen)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtImage(
                track.thumbnail,
                Modifier
                    .size(58.dp)
                    .onGloballyPositioned { coordinates ->
                        val bounds = coordinates.boundsInRoot()
                        FlowBounds.miniCover = WfRect(bounds.left, bounds.top, bounds.right, bounds.bottom)
                    },
                corner = 14.dp
            )
            Spacer(Modifier.width(13.dp))
            Column(Modifier.width(if (wide) 150.dp else 110.dp)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 14.5.sp,
                    color = Velo.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    track.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 12.sp,
                    color = Velo.Muted2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(6.dp))
            if (wide) {
                IconAction(
                    if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline,
                    "좋아요",
                    onToggleFavorite,
                    size = 19.dp,
                    tint = if (favorite) Velo.Text else Velo.Muted
                )
                IconAction(VeloIcons.More, "더보기", onMore, size = 19.dp, tint = Velo.Muted)
            }
            Spacer(Modifier.weight(1f))
            if (wide) {
                IconAction(VeloIcons.Shuffle, "셔플", { PlaybackManager.toggleShuffle() }, size = 18.dp, tint = Velo.Muted)
            }
            IconAction(VeloIcons.Previous, "이전 곡", onPrevious, size = 23.dp, tint = Velo.Text)
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Velo.Text)
                    .clickable(onClick = onPlayPause),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (state.playing) VeloIcons.Pause else VeloIcons.Play,
                    contentDescription = if (state.playing) "일시정지" else "재생",
                    tint = Velo.Bg,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            IconAction(VeloIcons.Next, "다음 곡", onNext, size = 23.dp, tint = Velo.Text)
            if (wide) {
                IconAction(VeloIcons.Repeat, "반복", { PlaybackManager.cycleRepeat() }, size = 18.dp, tint = Velo.Muted)
            }
            Spacer(Modifier.width(10.dp))
            if (wide) {
                // The bar carries no progress line: just the two times, so the blurred
                // artwork behind it stays clean.
                Text(
                    formatTime(position) + " / " + formatTime(duration),
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            IconAction(VeloIcons.Queue, "대기열", onQueue, size = 19.dp, tint = Velo.Muted)
        }
    }
}

// ---------------------------------------------------------------------------
// The player, read where it is drawn (v2.14.0)
// ---------------------------------------------------------------------------

/**
 * The three facts the shell draws about the player.
 *
 * The shell asks only "is there a song on the bar", "is it playing" and "is the picture on".
 * Everything else the player carries - the playhead above all, rewritten about once a second
 * so the session and the other device stay right - is somebody else's business, and collecting
 * it here recomposed this whole function, its AnimatedContent and every overlay on every tick.
 */
@androidx.compose.runtime.Immutable
private data class ShellPlayer(
    val present: Boolean,
    val playing: Boolean,
    val videoMode: Boolean
)

@Composable
private fun rememberShellPlayer(): ShellPlayer {
    val holder = remember { mutableStateOf(PlaybackManager.state.value) }
    LaunchedEffect(Unit) {
        PlaybackManager.state.collect { holder.value = it }
    }
    val shell by remember {
        derivedStateOf {
            val s = holder.value
            ShellPlayer(present = s.current != null, playing = s.playing, videoMode = s.videoMode)
        }
    }
    return shell
}

/** What the mini player bar draws: the song, whether it plays, its length (v2.14.9). */
internal data class MiniBar(val track: Track?, val playing: Boolean, val durationMs: Long)

/**
 * The mini player's inputs, without the playhead (v2.14.9).
 *
 * The player's state is written once a second while a song plays (positionMs) and on every
 * player callback besides. Collecting the whole state recomposed the bar and its glass at
 * that rate; the bar never draws the playhead, so only a change of song, of play/pause or of
 * the length is passed through.
 */
internal fun miniPlayerBars(): kotlinx.coroutines.flow.Flow<MiniBar> =
    PlaybackManager.state
        .map { MiniBar(it.current, it.playing, it.durationMs) }
        .distinctUntilChanged()

/** The phone's mini player, which reads the player it draws. */
@Composable
private fun LiveMiniPlayer(
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    expandProgress: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null
) {
    val bar by remember { miniPlayerBars() }.collectAsStateWithLifecycle(
        initialValue = PlaybackManager.state.value.let { MiniBar(it.current, it.playing, it.durationMs) }
    )
    val track = bar.track ?: return
    MiniPlayer(
        state = com.velomusic.app.player.PlayerState(
            current = track,
            playing = bar.playing,
            durationMs = bar.durationMs
        ),
        onOpen = onOpen,
        onPlayPause = onPlayPause,
        onNext = onNext,
        expandProgress = expandProgress
    )
}

/** The tablet's player bar, for the same reason. */
@Composable
private fun LiveTabletNowPlayingBar(
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onMore: (Track) -> Unit,
    onQueue: () -> Unit
) {
    val state by PlaybackManager.state.collectAsStateWithLifecycle()
    val track = state.current ?: return
    TabletNowPlayingBar(
        state = state,
        onOpen = onOpen,
        onPlayPause = onPlayPause,
        onNext = onNext,
        onPrevious = onPrevious,
        onToggleFavorite = { onToggleFavorite(track) },
        onMore = { onMore(track) },
        onQueue = onQueue
    )
}

// ---------------------------------------------------------------------------
// The tabs that stay alive (v2.14.2)
// ---------------------------------------------------------------------------

/**
 * The five tab pages, composed once each and kept.
 *
 * `AnimatedContent(targetState = tab)` used to stand in this place, and what it does is throw
 * the outgoing screen away and build the incoming one from its first line - on every switch,
 * and on a phone where the home is a pager of photographs, three shelves, a chart and a
 * palette read from the artwork, that build *is* the stutter the listener reported: "속도가
 * 그대로야 나 탭에서 홈 탭으로 바꿀때도 그래".
 *
 * Here a page is composed the first time its tab is opened and never disposed: switching
 * changes which one is laid out and drawn, so its list state, its scroll position, its banner
 * and its decoded covers are all still there. A tab that has never been opened is not
 * composed - the first frame of the app pays for the home only.
 */
@Composable
private fun TabHostFrame(
    active: Tab,
    placed: Boolean,
    mounted: Set<Tab>,
    content: @Composable (Tab) -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        // A fixed order, so each page keeps its own slot in the composition as others are
        // added around it. The order of the enum never changes between builds.
        Tab.entries.forEach { t ->
            if (t in mounted) {
                androidx.compose.runtime.key(t) {
                    TabPage(show = placed && t == active) {
                        CompositionLocalProvider(
                            LocalTabActive provides (placed && t == active)
                        ) {
                            content(t)
                        }
                    }
                }
            }
        }
    }
}

/**
 * A page that stays composed whether or not it is in front.
 *
 * When it is not shown the page is not measured, placed or drawn - the composition is the
 * only thing kept, which is exactly what has to survive a switch (the LazyColumn's state, the
 * remembered lists, the pager's page). It also receives no touch: an unplaced child is not in
 * the hit test at all.
 */
@Composable
private fun TabPage(show: Boolean, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(
        content = content,
        modifier = Modifier.fillMaxSize()
    ) { measurables, constraints ->
        if (!show) {
            layout(0, 0) {}
        } else {
            val placeables = measurables.map { it.measure(constraints) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEach { it.place(0, 0) }
            }
        }
    }
}

/** Which tabs the shell has to have composed after the listener has visited [active]. */
object TabKeepAlive {

    /** The longest a page's own opening move runs; the tabs stay under it for that long. */
    const val UNDER_PAGE_MS = 360L

    /** The set of pages to compose: everything opened before, plus the one in front. */
    fun mount(open: Set<String>, active: String): Set<String> = open + active

    /** Whether a page is the one in front and the tabs are on screen at all. */
    fun shown(active: String, page: String, placed: Boolean): Boolean = placed && active == page

    /**
     * Whether the tabs are drawn under a page that has just been opened: they are, while the
     * page's move is running and once it is closed again.
     */
    fun placedUnder(pageOpen: Boolean, settled: Boolean): Boolean = !pageOpen || !settled
}

/**
 * The tablet rail, reading the library itself.
 *
 * The rail needs two numbers out of the library (how many liked, which playlists), and
 * collecting the library in the shell to hand them down meant every like anywhere recomposed
 * every tab page and every overlay with it (v2.14.2).
 */
@Composable
private fun TabletRailLive(
    vm: MainViewModel,
    current: Tab,
    settingsOpen: Boolean,
    widthDp: Float,
    onSelect: (Tab) -> Unit,
    onSettings: () -> Unit,
    onOpenLiked: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onCreatePlaylist: () -> Unit
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    TabletRail(
        current = current,
        settingsOpen = settingsOpen,
        widthDp = widthDp,
        likedCount = library.favorites.size,
        playlists = library.playlists,
        onSelect = onSelect,
        onSettings = onSettings,
        onOpenLiked = onOpenLiked,
        onOpenPlaylist = onOpenPlaylist,
        onCreatePlaylist = onCreatePlaylist
    )
}

