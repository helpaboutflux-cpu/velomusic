package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.net.Format
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.Lrc
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricWord
import com.velomusic.app.net.PlayerData
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.player.PlaybackCache
import com.velomusic.app.player.PlaybackTuning
import com.velomusic.app.player.Prefetch
import com.velomusic.app.player.ResolvedStream
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.StreamUrlCache
import com.velomusic.app.data.ThemeMode
import com.velomusic.app.ui.HOME_FILTERS
import com.velomusic.app.ui.MagazineColors
import com.velomusic.app.ui.MagazineSpec
import com.velomusic.app.ui.Spot
import com.velomusic.app.ui.SpotCorners
import com.velomusic.app.ui.SpotMotion
import com.velomusic.app.ui.Thumbs
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.buildSweep
import com.velomusic.app.ui.homeGreeting
import com.velomusic.app.ui.homeSectionMatchesFilter
import com.velomusic.app.ui.playerSourceLabel
import com.velomusic.app.ui.sweepText
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * VeloMusic Lite (com.velomusic.lite, v1.0.0) — targeted checks for what was kept, what was
 * stripped out, and the data/battery savings the Lite build promises.
 */
class VeloMusicLiteTest {

    private val app: File = run {
        var dir: File? = File(".").absoluteFile
        var found: File? = null
        while (dir != null && found == null) {
            if (File(dir, "app/build.gradle.kts").isFile) found = File(dir, "app")
            else if (File(dir, "src/main/AndroidManifest.xml").isFile && File(dir, "build.gradle.kts").isFile) found = dir
            dir = dir.parentFile
        }
        requireNotNull(found) { "app module not found" }
    }
    private val main: File = File(app, "src/main")
    private val src: File = File(main, "java/com/velomusic/app")

    private fun source(relative: String): String = File(src, relative).readText()

    private fun allMainKotlin(): List<File> = main.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    // ---- identity ---------------------------------------------------------

    @Test
    fun packageAndVersionAreTheLiteOnes() {
        assertTrue(BuildConfig.APPLICATION_ID.startsWith("com.velomusic.lite"))
        assertEquals("1.1.3", BuildConfig.VERSION_NAME)
        assertEquals(5, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("applicationId = \"com.velomusic.lite\""))
        assertTrue(gradle.contains("versionName = \"1.1.3\""))
        assertTrue(gradle.contains("versionCode = 5"))
        val strings = File(main, "res/values/strings.xml").readText()
        assertTrue(strings.contains("<string name=\"app_name\">VeloMusic Lite</string>"))
    }

    @Test
    fun heavyDependenciesAreGoneFromTheBuild() {
        val gradle = File(app, "build.gradle.kts").readText()
        assertFalse("haze", gradle.contains("chrisbanes.haze"))
        assertFalse("cast", gradle.contains("play-services-cast"))
        assertFalse("work", gradle.contains("androidx.work"))
        assertFalse("media3-ui", gradle.contains("media3-ui"))
        assertTrue(gradle.contains("media3-exoplayer"))
        assertTrue(gradle.contains("NewPipeExtractor"))
        assertTrue(gradle.contains("coil-compose"))
    }

    @Test
    fun manifestHasNoCastWidgetsOrPip() {
        val manifest = File(main, "AndroidManifest.xml").readText()
        assertFalse(manifest.contains("OPTIONS_PROVIDER_CLASS_NAME"))
        assertFalse(manifest.contains("CastOptionsProvider"))
        assertFalse(manifest.contains("android.appwidget"))
        assertFalse(manifest.contains(".widget."))
        assertFalse(manifest.contains("supportsPictureInPicture"))
        assertFalse(manifest.contains("ACCESS_WIFI_STATE"))
        assertTrue(manifest.contains("android.intent.action.MAIN"))
        assertTrue(manifest.contains("PlaybackService"))
    }

    // ---- what was removed -------------------------------------------------

    @Test
    fun removedFeatureFilesAreGone() {
        val gone = listOf(
            "ui/VideoScreen.kt",
            "ui/LoopScreen.kt",
            "ui/CanvasVideo.kt",
            "ui/ShortsPlayerScreen.kt",
            "ui/YouTubeScreen.kt",
            "ui/ChannelScreen.kt",
            "ui/YouTubeLoginScreen.kt",
            "ui/CommentsSheet.kt",
            "ui/SubscriptionsScreen.kt",
            "ui/CastSheet.kt",
            "ui/VeloConnect.kt",
            "ui/TimeMachineScreen.kt",
            "ui/Confetti.kt",
            "cast/CastSupport.kt",
            "widget/VeloWidgets.kt",
            "widget/WidgetActions.kt",
            "widget/WidgetProviders.kt",
            "moment/MomentScreen.kt",
            "moment/MomentHomeScreen.kt",
            "data/RemoteControl.kt",
            "data/FollowNews.kt",
            "data/LoopVideos.kt",
            "data/MomentShelf.kt",
            "net/ShortsFeed.kt",
            "util/UpdateWatcher.kt"
        )
        for (path in gone) {
            assertFalse("removed file is still there: $path", File(src, path).exists())
        }
        assertFalse(
            "widget res/layout still there",
            File(main, "res/layout").listFiles().orEmpty().any { it.name.startsWith("widget_") }
        )
    }

    @Test
    fun noRemovedModuleIsReferencedAnywhere() {
        val banned = listOf(
            "dev.chrisbanes.haze",
            "androidx.work.",
            "com.google.android.gms.cast",
            "CanvasVideoLoop",
            "MomentScreen(",
            "VeloConnectCard",
            "RemoteControl.",
            "FollowNews.",
            "UpdateWatcher",
            "LoopVideos.",
            "ShortsFeed.",
            "VideoScreen(",
            "LoopScreen(",
            "YouTubeLoginScreen(",
            "CommentsSheet(",
            "SubscriptionsScreen(",
            "ChannelScreen(",
            "CastSheet("
        )
        val hits = ArrayList<String>()
        for (file in allMainKotlin()) {
            val text = file.readText()
            for (token in banned) {
                if (text.contains(token)) hits += "${file.name}: $token"
            }
        }
        assertTrue("removed references remain: $hits", hits.isEmpty())
    }

    @Test
    fun noRealTimeOrLargeBlurRemains() {
        val bigBlur = Regex("""\.blur\((\d{2,})""")
        val hits = ArrayList<String>()
        for (file in allMainKotlin()) {
            val text = file.readText()
            bigBlur.find(text)?.let { hits += "${file.name}: ${it.value}" }
        }
        assertTrue("large blur modifiers remain: $hits", hits.isEmpty())
        val glass = source("ui/Glass.kt")
        assertFalse(glass.contains("hazeChild"))
        assertTrue(glass.contains("opaque frost"))
    }

    @Test
    fun noBackgroundPollingOrPeriodicWorkIsScheduled() {
        val deferred = source("DeferredStart.kt")
        assertFalse(deferred.contains("UpdateWatcher"))
        assertFalse(deferred.contains("RemoteControl"))
        assertFalse(deferred.contains("FollowNews"))
        assertFalse(deferred.contains("LoopVideos"))
        assertTrue(deferred.contains("step(\"lyrics\")"))
        assertTrue(deferred.contains("step(\"account\")"))
        assertTrue(deferred.contains("step(\"sync\")"))
        val appText = source("ui/App.kt")
        assertFalse(appText.contains("PeriodicWorkRequest"))
        assertFalse(appText.contains("UpdateWatcher.checkNow"))
        assertFalse(appText.contains("FollowNews.checkNow"))
        assertFalse(appText.contains("RemoteControl.setForeground"))
        val all = allMainKotlin().joinToString("\n") { it.readText() }
        assertFalse(all.contains("PeriodicWorkRequestBuilder"))
        assertFalse(all.contains("WorkManager.getInstance"))
    }

    @Test
    fun youtubeTabAndVideoPlayerAreGoneFromTheShell() {
        val appText = source("ui/App.kt")
        assertFalse(appText.contains("Tab.YouTube"))
        assertFalse(appText.contains("videoOpen"))
        assertFalse(appText.contains("Route.YoutubeLogin ->"))
        assertFalse(appText.contains("Route.Subscriptions ->"))
        assertFalse(appText.contains("Route.YtChannel ->"))
        assertFalse(appText.contains("Route.MomentHome ->"))
        assertTrue(appText.contains("Tab.Music ->"))
        assertTrue(appText.contains("Tab.Search ->"))
        assertTrue(appText.contains("Tab.Library ->"))
        assertTrue(appText.contains("Tab.Me ->"))
        assertTrue(appText.contains("const val TAB_COUNT = 4"))
        assertTrue(appText.contains("fun playVideos(list: List<Track>, index: Int, source: ListenSource = ListenSource.YouTube)"))
        assertTrue(appText.contains("playTracks(list, index, \"YouTube\", single = true, source = source)"))
        val playVideos = appText.substringAfter("fun playVideos(").substringBefore("/**\n     * Plays the day's own mix")
        assertFalse(playVideos.contains("showPending"))
        assertFalse(playVideos.contains("setVideoMode"))
    }

    @Test
    fun searchOffersOnlyMusicLyricsAndPlaylists() {
        val search = source("ui/SearchScreen.kt")
        assertTrue(search.contains("listOf(SearchMode.MUSIC, SearchMode.LYRICS, SearchMode.PLAYLISTS)"))
        assertFalse(search.contains("SearchMode.YOUTUBE, SearchMode.LYRICS"))
        assertFalse(search.contains("youtubeResults("))
        assertFalse(search.contains("LoopEntryCard(onClick"))
        assertTrue(search.contains("musicResults("))
        assertTrue(source("MainViewModel.kt").contains("YouTubeSource.musicSearch(q)"))
        assertTrue(source("net/YouTubeSource.kt").contains("suspend fun musicSearch"))
        assertTrue(source("net/InnerTube.kt").contains("suspend fun musicSearch"))
    }

    @Test
    fun libraryAndMeLoseYoutubeAccountSurfaces() {
        val library = source("ui/LibraryScreen.kt")
        assertFalse(library.contains("LibraryView.YouTube ->"))
        assertFalse(library.contains("YouTube(\"유튜브\")"))
        val me = source("ui/MeScreen.kt")
        assertFalse(me.contains("MomentFlowBanner("))
        assertFalse(me.contains("VeloConnectSheet("))
        assertFalse(me.contains("Moment 보기"))
        val settings = source("ui/SettingsScreen.kt")
        assertFalse(settings.contains("YouTubeAccountCard("))
        assertFalse(settings.contains("RemotePlaybackSection()"))
        assertFalse(settings.contains("CanvasVideoSection()"))
        val onboarding = source("ui/Onboarding.kt")
        assertFalse(onboarding.contains("YoutubePage("))
        assertEquals(5, Regex("const val PAGES = (\\d+)").find(onboarding)!!.groupValues[1].toInt())
    }

    // ---- what was kept ----------------------------------------------------

    @Test
    fun keptCoreModulesAreStillThere() {
        for (path in listOf(
            "player/PlaybackService.kt",
            "player/PlaybackManager.kt",
            "player/EndlessQueue.kt",
            "player/PlaybackCache.kt",
            "player/VeloDataSource.kt",
            "data/LibraryStore.kt",
            "data/VeloSync.kt",
            "data/LkAuth.kt",
            "net/InnerTube.kt",
            "net/YouTubeSource.kt",
            "net/Lrc.kt",
            "ui/PlayerScreen.kt",
            "ui/LibraryScreen.kt"
        )) {
            assertTrue("kept file missing: $path", File(src, path).isFile)
        }
        val sync = source("data/VeloSync.kt")
        assertTrue(sync.contains("LkAuth"))
    }

    @Test
    fun offlineCacheIsStillTheMedia3Cache() {
        val cache = source("player/PlaybackCache.kt")
        assertTrue(cache.contains("SimpleCache"))
        assertTrue(cache.contains("CacheDataSource"))
        assertTrue(cache.contains("media_cache"))
    }

    // ---- data & battery savings ------------------------------------------

    @Test
    fun thumbnailsAreTheCompactStill() {
        assertEquals(
            "https://i.ytimg.com/vi/abc/mqdefault.jpg",
            Thumbs.highRes("https://i.ytimg.com/vi/abc/maxresdefault.jpg")
        )
        assertEquals(
            listOf(
                "https://i.ytimg.com/vi/abc/mqdefault.jpg",
                "https://i.ytimg.com/vi/abc/default.jpg",
                "https://i.ytimg.com/vi/abc/hqdefault.jpg"
            ),
            Thumbs.ladder("https://i.ytimg.com/vi/abc/hqdefault.jpg")
        )
        val ladder = Thumbs.ladder("https://i.ytimg.com/vi/abc/maxresdefault.jpg")
        assertFalse(ladder.any { it.contains("maxresdefault") })
        assertFalse(ladder.any { it.contains("sddefault") })
        assertEquals(
            "https://yt3.ggpht.com/x=s160-c-k-c0x00ffffff-no-rj",
            Thumbs.highRes("https://yt3.ggpht.com/x=s88-c-k-c0x00ffffff-no-rj")
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w320-h320-l80-rj",
            Thumbs.highRes("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj")
        )
    }

    @Test
    fun audioStreamDefaultsToTheCompactOne() {
        val opusHigh = Format(251, "audio/webm; codecs=\"opus\"", 160_000, "https://a", 0, 0, "")
        val mp4Low = Format(139, "audio/mp4; codecs=\"mp4a.40.2\"", 48_000, "https://b", 0, 0, "")
        val mp4Mid = Format(140, "audio/mp4; codecs=\"mp4a.40.2\"", 130_000, "https://c", 0, 0, "")
        val mp4High = Format(141, "audio/mp4; codecs=\"mp4a.40.2\"", 256_000, "https://d", 0, 0, "")
        val data = PlayerData(
            videoId = "dQw4w9WgXcQ",
            title = "t",
            author = "a",
            lengthSec = 200,
            thumbnail = null,
            audio = listOf(mp4High, opusHigh, mp4Mid, mp4Low),
            video = emptyList(),
            progressive = emptyList(),
            captions = emptyList(),
            playable = true,
            reason = null
        )
        val previous = StreamResolver.AudioQuality.current
        try {
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Auto
            assertEquals(139, StreamResolver.chooseAudio(data)?.itag)
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Best
            assertEquals(141, StreamResolver.chooseAudio(data)?.itag)
        } finally {
            StreamResolver.AudioQuality.current = previous
        }
        assertTrue(StreamResolver.AudioQuality.entries.any { it == StreamResolver.AudioQuality.Saver })
    }

    @Test
    fun accentIsTheVeloPurpleInLightAndSpotifyGreenInDark() {
        // Light keeps the Velo purple; the default Spotify dark theme carries #1DB954.
        assertEquals(0xFF7C3AED, MagazineColors.LIGHT_ACCENT)
        assertEquals(0xFF1DB954, MagazineColors.SPOTIFY_GREEN)
        assertEquals(0xFF1DB954, MagazineColors.DARK_ACCENT)
    }

    // ---- v1.1.0: Spotify design, dark default, plain fades -----------------

    @Test
    fun darkThemeIsTheDefaultForAFreshInstall() {
        assertEquals(ThemeMode.Dark, ThemeMode.of(null))
        assertEquals(ThemeMode.Dark, ThemeMode.of("unknown"))
        assertEquals(ThemeMode.Light, ThemeMode.of("Light"))
        assertEquals(ThemeMode.System, ThemeMode.of("System"))
        val store = source("data/SettingsStore.kt")
        assertTrue(store.contains("entries.firstOrNull { it.name == name } ?: Dark"))
        val activity = source("MainActivity.kt")
        assertTrue(activity.contains("MutableStateFlow(ThemeMode.Dark)"))
        assertFalse(activity.contains("MutableStateFlow(ThemeMode.Light)"))
    }

    @Test
    fun spotifyDarkPaletteMatchesTheRequestedColours() {
        assertEquals(0xFF121212, MagazineColors.SPOTIFY_BG)
        assertEquals(0xFF181818, MagazineColors.SPOTIFY_CARD)
        assertEquals(0xFF282828, MagazineColors.SPOTIFY_SUB)
        assertEquals(0xFFB3B3B3, MagazineColors.SPOTIFY_MUTED)
        assertEquals(0xFF1DB954, MagazineColors.SPOTIFY_GREEN)
        assertEquals(0xFF121212, MagazineColors.DARK_BG)
        assertEquals(0xFF181818, MagazineColors.DARK_CARD)
        assertEquals(0xFF282828, MagazineColors.DARK_CARD_INSET)
        assertEquals(0xFFB3B3B3, MagazineColors.DARK_MUTED)
        assertEquals(0xFF1DB954, MagazineColors.DARK_ACCENT)
        assertEquals(0xFFFFFFFF, MagazineColors.DARK_INK)
    }

    @Test
    fun fadesAreShortAndNoSpringsOrInfinitePulsesInTheDesignedScreens() {
        assertEquals(180, Spot.FADE_MS)
        assertEquals(150, Spot.FADE_FAST_MS)
        assertTrue(Spot.FADE_SLOW_MS in 150..220)
        val app = source("ui/App.kt")
        // v1.1.1: a page change is the shared light move - fade plus a small rise from below.
        assertTrue(app.contains("spotEnter(detailRisePx).togetherWith(spotExit())"))
        assertTrue(app.contains("SpotMotion.IN_MS"))
        assertFalse(app.contains("MorphPage("))
        val home = source("ui/MusicHomeScreen.kt")
        assertFalse(home.contains("HeroGlow("))
        assertFalse(home.contains("animateItem("))
        assertFalse(home.contains("blur("))
        val collection = source("ui/CollectionScreen.kt")
        assertFalse(collection.contains("animateItem()"))
        assertFalse(collection.contains("animateContentSize("))
        val artist = source("ui/ArtistScreen.kt")
        assertFalse(artist.contains("blur("))
        val player = source("ui/PlayerScreen.kt")
        assertFalse(player.contains("rememberInfiniteTransition("))
        assertTrue(player.contains("spotEnter(pageRisePx).togetherWith(spotExit())"))
        assertTrue(player.contains("SpotMotion.IN_MS"))
        val seek = source("ui/Seek.kt")
        assertFalse(seek.contains("rememberInfiniteTransition("))
        val components = source("ui/Components.kt")
        val playingBars = components.substringAfter("fun PlayingBars(").substringBefore("fun LoadingBox(")
        assertFalse(playingBars.contains("rememberInfiniteTransition"))
    }

    @Test
    fun homeIsTheSpotifyDarkRedesign() {
        val home = source("ui/MusicHomeScreen.kt")
        assertTrue(home.contains("Spot.bg"))
        assertTrue(home.contains("Spot.sub"))
        assertTrue(home.contains("QuickAccessTile"))
        assertTrue(home.contains("SpotIconKey(VeloIcons.Search"))
        assertTrue(home.contains("SpotIconKey(VeloIcons.Settings"))
        assertTrue(home.contains("HOME_FILTERS"))
        assertTrue(home.contains("homeGreeting("))
        assertTrue(home.contains("SpotSectionBar("))
        assertTrue(home.contains("LazyRow("))
        assertEquals(listOf("전체", "노래", "플레이리스트", "아티스트"), HOME_FILTERS)
        assertEquals("좋은 아침이에요", homeGreeting(8))
        assertEquals("좋은 오후예요", homeGreeting(15))
        assertEquals("좋은 저녁이에요", homeGreeting(20))
        assertEquals("늦은 밤이에요", homeGreeting(2))
        assertTrue(homeSectionMatchesFilter("recent", "노래"))
        assertTrue(homeSectionMatchesFilter("artists", "아티스트"))
        assertTrue(homeSectionMatchesFilter("curated", "플레이리스트"))
        assertTrue(homeSectionMatchesFilter("recent", "전체"))
        assertFalse(homeSectionMatchesFilter("recent", "아티스트"))
        assertFalse(homeSectionMatchesFilter("artists", "노래"))
        // the new quick tiles route to real Lite destinations
        val app = source("ui/App.kt")
        assertTrue(app.contains("card.id == \"liked:\" -> Route.SavedList(\"favorites\", \"all\")"))
        assertTrue(app.contains("card.id == \"recent:\" -> Route.SavedList(\"history\", \"all\")"))
        assertTrue(app.contains("card.id == \"playlists:\" -> Route.Playlists"))
    }

    @Test
    fun playlistArtistAndPlayerUseTheSpotifyLayout() {
        val collection = source("ui/CollectionScreen.kt")
        assertTrue(collection.contains("Spot.green"))
        assertTrue(collection.contains("SpotPlayButton("))
        assertTrue(collection.contains("SpotIconKey(VeloIcons.Download"))
        assertTrue(collection.contains("SpotIconKey(VeloIcons.Shuffle"))
        assertTrue(collection.contains("if (isCurrent) Spot.green else Spot.text"))
        assertTrue(collection.contains("SpotCorners."))

        val artist = source("ui/ArtistScreen.kt")
        assertTrue(artist.contains("height(290.dp)"))
        assertTrue(artist.contains("SpotPlayButton("))
        assertTrue(artist.contains("Spot.green"))
        assertTrue(artist.contains("\"\${index + 1}\""))
        assertTrue(artist.contains("if (following) \"팔로잉\" else \"팔로우\""))

        val player = source("ui/PlayerScreen.kt")
        assertTrue(player.contains("playerSourceLabel(state.queueTitle)"))
        assertTrue(player.contains("SpotifyCoverPage("))
        assertTrue(player.contains("SpotCorners.Card"))
        assertTrue(player.contains("PlaybackManager.toggleShuffle()"))
        assertTrue(player.contains("PlaybackManager.cycleRepeat()"))
        assertTrue(player.contains("VeloIcons.Shuffle, \"셔플\""))
        assertTrue(player.contains("VeloIcons.Repeat"))
        assertTrue(player.contains("formatTime(playhead.second)"))
        assertTrue(player.contains("formatTime(duration.coerceAtLeast(0L))"))
        assertTrue(player.contains("SpotifyBottomKey(VeloIcons.Lyrics, \"가사\")"))
        assertTrue(player.contains("SpotifyBottomKey(VeloIcons.Queue, \"재생목록\")"))
        assertTrue(player.contains("\"가사\""))
        assertTrue(player.contains("전체 화면"))
        assertEquals("플레이리스트", playerSourceLabel("재생"))
        assertEquals("재생 중", playerSourceLabel(""))
        assertEquals("재생 중", playerSourceLabel(null))
        assertEquals("내 보관함", playerSourceLabel("보관함"))
        assertEquals("아이유", playerSourceLabel("아이유"))
    }

    // ---- v1.1.2: medium-round corners, unified bottom bars, Spotify playlist page ---

    @Test
    fun mediumCornerTokensUnifyEveryShapeInTheApp() {
        // v1.1.2: one medium-round scale — chips/thumbs 8dp, cards/tiles/inputs/covers 12dp,
        // biggest containers (sheets, panels, bottom bars) 16dp.
        assertEquals(8f, SpotCorners.THUMB_DP)
        assertEquals(12f, SpotCorners.CARD_DP)
        assertEquals(16f, SpotCorners.PANEL_DP)
        assertTrue(SpotCorners.PANEL_DP <= 16f)
        // Caller radii snap onto the scale: 0 square, up to 8dp thumb, larger card.
        assertEquals(0.dp, SpotCorners.snap(0.dp))
        assertEquals(8.dp, SpotCorners.snap(4.dp))
        assertEquals(8.dp, SpotCorners.snap(6.dp))
        assertEquals(8.dp, SpotCorners.snap(8.dp))
        assertEquals(12.dp, SpotCorners.snap(10.dp))
        assertEquals(12.dp, SpotCorners.snap(14.dp))
        assertEquals(12.dp, SpotCorners.snap(26.dp))
        val ui = source("ui/SpotifyUi.kt")
        assertTrue(ui.contains("object SpotCorners"))
        assertTrue(ui.contains("val Sheet: RoundedCornerShape = RoundedCornerShape(topStart = PANEL_DP.dp, topEnd = PANEL_DP.dp)"))
        assertTrue(ui.contains("fun snap(radius: Dp): Dp = when {"))
        assertTrue(ui.contains("fun of(radius: Dp): RoundedCornerShape = RoundedCornerShape(snap(radius))"))

        // No rounded corner above the 16dp ceiling survives anywhere in the main sources.
        val literal = Regex("""RoundedCornerShape\(\s*(\d+(?:\.\d+)?)\.dp\s*\)""")
        val offenders = ArrayList<String>()
        for (file in allMainKotlin()) {
            for (m in literal.findAll(file.readText())) {
                if (m.groupValues[1].toFloat() > 16f) offenders += "${file.name}: ${m.value}"
            }
        }
        assertTrue("rounded corners above 16dp remain: $offenders", offenders.isEmpty())

        // Every ModalBottomSheet uses the 16dp top-corner sheet shape.
        var sheets = 0
        var sheetShapes = 0
        for (file in allMainKotlin()) {
            val text = file.readText()
            sheets += Regex("""ModalBottomSheet\(\s*$""", RegexOption.MULTILINE).findAll(text).count()
            sheetShapes += text.split("shape = SpotCorners.Sheet").size - 1
        }
        assertTrue("modal sheets found: $sheets", sheets >= 15)
        assertEquals(sheets, sheetShapes)

        // The radius constants behind cards, covers and the player card share the scale.
        assertEquals(12f, MagazineSpec.CARD_RADIUS_DP)
        assertEquals(12f, MagazineSpec.TILE_RADIUS_DP)
        assertEquals(12f, MagazineSpec.COVER_RADIUS_DP)
        assertEquals(16f, WaterFlow.CARD_RADIUS_DP)
        assertEquals(8f, WaterFlow.COVER_RADIUS_DP)
        assertEquals(12f, WaterFlow.PLAYER_COVER_RADIUS_DP)

        // The main screens and artwork route every radius through the token scale.
        assertTrue(source("ui/Components.kt").contains("SpotCorners.of(corner)"))
        assertTrue(source("ui/PlaylistCover.kt").contains("SpotCorners.of(corner)"))
        assertTrue(source("ui/Magazine.kt").contains("shape: androidx.compose.ui.graphics.Shape = SpotCorners.of(radius)"))
        assertTrue(source("ui/Glass.kt").contains("val Card = SpotCorners.Card"))
        assertTrue(source("ui/Glass.kt").contains("val Bar = SpotCorners.Panel"))

        // Pill-shaped text buttons (chips, follow/save, toggles) are 8dp chips now.
        val home = source("ui/MusicHomeScreen.kt")
        assertTrue(home.contains("SpotCorners.Thumb"))
        val artist = source("ui/ArtistScreen.kt")
        assertTrue(artist.contains("SpotCorners.Thumb"))
        val search = source("ui/SearchScreen.kt")
        assertTrue(search.contains("val shape = SpotCorners.Card"))
        // Round controls stay round.
        assertTrue(source("ui/SpotifyUi.kt").contains(".clip(CircleShape)"))
        val player = source("ui/PlayerScreen.kt")
        val transport = player.substringAfter("private fun PlayerTransport(").substringBefore("private fun TransportKey(")
        assertTrue(transport.contains("CircleShape"))
    }

    @Test
    fun bottomBarsUseTheSameCornerTokens() {
        // Bottom navigation bar: the pill capsule is gone; the bar is SpotCorners.Panel
        // (16dp), its selected highlight and tab hit-areas are SpotCorners.Card (12dp).
        val app = source("ui/App.kt")
        val navBar = app.substringAfter("private fun FloatingNavBar(").substringBefore("private fun TrackActionsSheet(")
        assertTrue(navBar.contains(".glass(shape = SpotCorners.Panel, fill = Velo.Glass"))
        assertEquals(2, navBar.split(".clip(SpotCorners.Card)").size - 1)
        assertFalse("the bottom navigation bar is no longer a CircleShape capsule", navBar.contains("CircleShape"))
        // Mini player bar (phone + tablet): the same 16dp Panel token as the nav bar.
        assertTrue(source("ui/Glass.kt").contains("val Bar = SpotCorners.Panel"))
        val mini = source("ui/Components.kt")
        assertTrue(mini.contains("shape = VeloShapes.Bar"))
        assertTrue(app.contains(".magazineCard(fill = Velo.GlassStrong, shape = SpotCorners.Panel)"))
        // The banners that sit right above the bottom bar share the bar shape too.
        assertTrue(app.contains(".glass(shape = VeloShapes.Bar, fill = Velo.GlassStrong"))
        assertTrue(source("ui/SettingsPanels.kt").contains(".glass(shape = VeloShapes.Bar, fill = Velo.GlassStrong"))
        // The player's growing card starts from the same bar radius.
        assertEquals(16f, WaterFlow.CARD_RADIUS_DP)
    }

    @Test
    fun playlistScreensFollowTheSpotifyDetailLayout() {
        val collection = source("ui/CollectionScreen.kt")
        // Header: static gradient stays; the large cover is the 12dp card with a soft shadow.
        assertTrue(collection.contains("shadow("))
        assertTrue(collection.contains("elevation = 14.dp"))
        assertTrue(collection.contains("corner = SpotCorners.CARD_DP.dp"))
        assertFalse(collection.contains("animateContentSize("))
        // Title area: one-line summary, creator row from the active profile, count + length.
        assertTrue(collection.contains("val summaryLine = when"))
        assertTrue(collection.contains("ProfileAvatar(ownerProfile, size = 24.dp)"))
        assertTrue(collection.contains("ownerProfile.name"))
        assertTrue(collection.contains("\"\${allTracks.size}곡\""))
        assertTrue(collection.contains("durationText(totalSec)"))
        // Action bar: save-to-library + offline + search + ⋮ on the left; shuffle + big green play on the right.
        val bar = collection.substringAfter("Spotify action bar (v1.1.2)").substringBefore("SpotPlayButton(")
        assertTrue(bar.contains("SpotIconKey(\n                                    VeloIcons.Library"))
        assertTrue(bar.contains("SpotIconKey(VeloIcons.Download"))
        assertTrue(bar.contains("SpotIconKey(VeloIcons.Search"))
        assertTrue(bar.contains("SpotIconKey(VeloIcons.More, \"더보기\", { menuOpen = true }"))
        assertTrue(bar.contains("SpotIconKey(VeloIcons.Shuffle"))
        assertTrue(collection.contains("SpotPlayButton("))
        // Track rows: 8dp thumbnails and the green current title.
        assertTrue(collection.contains("ArtImage(track.thumbnail, Modifier.size(48.dp), corner = SpotCorners.THUMB_DP.dp)"))
        assertTrue(collection.contains("if (isCurrent) Spot.green else Spot.text"))
        // The old oversized save pill for curated lists was replaced by the action-bar key.
        assertFalse(collection.contains("clickable(enabled = !alreadySaved && allTracks.isNotEmpty())"))
        assertTrue(collection.contains("if (alreadySaved) \"보관함에 있음\" else \"보관함에 추가\""))
        // The playlist list page's back key uses the card token instead of a circle.
        val playlists = source("ui/PlaylistsScreen.kt")
        assertTrue(playlists.contains("SpotCorners.Card"))
        assertFalse(playlists.contains(".clip(CircleShape)"))
    }

    // ---- v1.1.1: low corners, light rise motion, lyrics box removed ---------

    @Test
    fun fadeAndRiseMotionIsShortAndShared() {
        // 16-28dp rise, 180-240ms in, short fade out - FastOutSlowIn, no spring.
        assertTrue(SpotMotion.RISE_DP in 16f..28f)
        assertTrue(SpotMotion.IN_MS in 180..240)
        assertTrue(SpotMotion.OUT_MS in 100..200)
        val ui = source("ui/SpotifyUi.kt")
        assertTrue(ui.contains("fun Modifier.spotRise("))
        assertTrue(ui.contains("slideInVertically(tween(SpotMotion.IN_MS, easing = FastOutSlowInEasing)) { initialRisePx }"))
        assertTrue(ui.contains("fadeIn(tween(SpotMotion.IN_MS, easing = FastOutSlowInEasing)) +"))
        assertTrue(ui.contains("fun spotExit(): ExitTransition = fadeOut(tween(Spot.FADE_FAST_MS))"))
        val rise = ui.substringAfter("fun Modifier.spotRise(").substringBefore("fun playerSourceLabel")
        assertTrue(rise.contains("translationY = (1f - p) * travelDp.dp.toPx()"))
        assertFalse(rise.contains("spring("))

        val app = source("ui/App.kt")
        // Tabs: every switch fades and rises the incoming page; the page stays composed.
        val tabPage = app.substringAfter("private fun TabPage(").substringBefore("object TabKeepAlive")
        assertTrue(tabPage.contains("rise.snapTo(0f)"))
        assertTrue(tabPage.contains("rise.animateTo(1f, tween(SpotMotion.IN_MS, easing = FastOutSlowInEasing))"))
        assertTrue(tabPage.contains("translationY = (1f - rise.value) * risePx"))
        assertTrue(app.contains("spotEnter(detailRisePx).togetherWith(spotExit())"))
        assertTrue(app.contains("slideInVertically("))

        val home = source("ui/MusicHomeScreen.kt")
        assertTrue(home.contains("animationSpec = tween(SpotMotion.IN_MS, easing = FastOutSlowInEasing)"))
        assertTrue(home.contains("translationY = (1f - appear) * SpotMotion.RISE_DP.dp.toPx()"))
        assertTrue(home.contains("spotRise(key = \"bar-\" + title)"))
        assertTrue(home.contains("spotRise(key = \"track-\" + track.id)"))

        val player = source("ui/PlayerScreen.kt")
        assertTrue(player.contains("val appear = remember { Animatable(if (open) 0f else 1f) }"))
        assertTrue(player.contains("appear.animateTo(1f, tween(SpotMotion.IN_MS, easing = FastOutSlowInEasing))"))
        assertTrue(player.contains("appear.animateTo(0f, tween(Spot.FADE_FAST_MS, easing = FastOutSlowInEasing))"))
        assertTrue(player.contains("alpha = appear.value"))
        assertTrue(player.contains("translationY = (1f - appear.value) * SpotMotion.RISE_DP.dp.toPx()"))
        assertTrue(player.contains("spotEnter(pageRisePx).togetherWith(spotExit())"))
    }

    @Test
    fun lyricsHaveNoBackgroundBox() {
        val player = source("ui/PlayerScreen.kt")
        val lyricsView = player.substringAfter("private fun LyricsView(").substringBefore("private fun SwipeToRemove(")
        // The solid rounded box behind the lyrics is gone.
        assertFalse(lyricsView.contains("background(Velo.Surface)"))
        assertFalse(lyricsView.contains("clip(shape)"))
        assertFalse(lyricsView.contains("RoundedCornerShape(if (expanded)"))
        assertFalse(lyricsView.contains("val shape ="))
        // The header stays, box-free, with the full-screen toggle.
        assertTrue(lyricsView.contains("\"가사\""))
        assertTrue(lyricsView.contains("\"전체 화면\""))
        assertTrue(lyricsView.contains("VeloIcons.Info"))
        // The small translation/word toggles are 4dp chips now.
        assertTrue(lyricsView.contains("SpotCorners.Thumb"))
        assertTrue(lyricsView.contains("번역"))
        assertTrue(lyricsView.contains("단어별"))
        // Word-by-word colouring is untouched.
        assertTrue(lyricsView.contains("LyricsPaneBody("))
        assertTrue(player.contains("buildSweep("))
        assertTrue(player.contains("wordMode"))
        // The lyric info panel is an 8dp panel, not an 18dp card.
        assertTrue(player.contains("val panelShape = SpotCorners.Panel"))
        // The tablet lyrics pane was already box-free.
        val tablet = player.substringAfter("private fun TabletPlayer(").substringBefore("private fun LyricsInfoPanel(")
        assertFalse(tablet.contains("background(Velo.Surface)"))
    }

    // ---- heavy animations -------------------------------------------------

    @Test
    fun launchIsInstantAndPlayerAnswersAtOnce() {
        val entry = source("ui/EntryMotion.kt")
        assertTrue(entry.contains("anim.snapTo(1f)"))
        assertFalse(entry.contains("openingFlightMs(speed), easing = FlowLogoEase"))
        val player = source("ui/PlayerScreen.kt")
        assertTrue(player.contains("animated.snapTo(1f)"))
        assertFalse(player.contains("animated.animateTo(1f, playerSpring)"))
        // v1.1.0: the moving-cover canvas backdrop is gone altogether - a static gradient.
        assertFalse(player.contains("settings.canvasMotion"))
        assertFalse(player.contains("BackdropArt"))
        assertTrue(player.contains("static vertical gradient"))
    }

    // ---- lyrics: plain text word highlight --------------------------------

    @Test
    fun lrcStillParsesLineAndWordTimings() {
        val lines = Lrc.parse("[00:10.00]Oh <00:10.50>hello <00:11.20>world\n[00:12.00]next\n[00:14.00]end")
        assertEquals(3, lines.size)
        assertEquals(10_000L, lines[0].startMs)
        val words = lines[0].words
        assertTrue("word timing survives", words.size >= 2)
        assertTrue(Lrc.usesWordSweep(lines[0]))
        val plain = Lrc.parse("[00:01.50]hello\n[00:03.25]world")
        assertEquals(1500L, plain[0].startMs)
        assertFalse(Lrc.usesWordSweep(plain[0]))
    }

    @Test
    fun wordByWordHighlightIsWholeWordPlainText() {
        val line = LyricLine(
            text = "hello world",
            startMs = 10_000L,
            endMs = 12_000L,
            words = listOf(
                LyricWord("hello", 10_500L, 11_200L),
                LyricWord("world", 11_200L, 12_000L)
            )
        )
        val ink = Color(0xFF101010)
        val dim = ink.copy(alpha = 0.30f)

        val early = buildSweep(line, 10_000L, ink)
        assertEquals("hello world", early.text)
        assertTrue("no word lit yet", early.spanStyles.none { it.item.color == ink })

        val mid = buildSweep(line, 10_600L, ink)
        assertEquals("hello world", mid.text)
        val hello = mid.spanStyles.firstOrNull { it.start == 0 }
        assertNotNull(hello)
        assertEquals(ink, hello!!.item.color)
        assertEquals(5, hello.end)
        val world = mid.spanStyles.firstOrNull { it.end == "hello world".length }
        assertNotNull(world)
        assertEquals(dim, world!!.item.color)

        val late = buildSweep(line, 11_500L, ink)
        assertEquals("hello world", late.text)
        // every word is lit; the gap between words may stay dim
        val lateWords = late.spanStyles.filter { late.text.substring(it.start, it.end).isNotBlank() }
        assertTrue(lateWords.isNotEmpty())
        assertTrue(lateWords.all { it.item.color == ink })

        assertEquals("hello world", sweepText(line, 10_600L))
    }

    @Test
    fun lyricsHaveNoStaggerBlurOrGlow() {
        val player = source("ui/PlayerScreen.kt")
        assertFalse(player.contains("riseStaggerMs) / staggerPace"))
        assertFalse(player.contains("arrive.animateTo"))
        assertFalse(player.contains("wave.animateTo"))
        assertFalse(player.contains("blurRadius.dp"))
        assertFalse(player.contains("Shadow(color = ink.copy(alpha = 0.22f)"))
        val sweep = player.substringAfter("internal fun buildSweep(").substringBefore("    val full = line.text")
        assertFalse(sweep.contains("softEdge"))
        assertFalse(sweep.contains("appendChar"))
        assertTrue(sweep.contains("SpanStyle(color = if (litNow) lit else base)"))
        assertTrue(player.contains("blurRadius = 0f"))
    }

    // ---- v1.1.3: song loading speed --------------------------------------

    @Test
    fun audioOnlyResolutionStopsAtTheFirstUsableClient() {
        val audio = Format(139, "audio/mp4; codecs=\"mp4a.40.2\"", 48_000, "https://a", 0, 0, "")
        val video = Format(137, "video/mp4; codecs=\"avc1\"", 2_000_000, "https://v", 0, 1080, "1080p")
        fun data(audioUrl: String?, videoOnly: Boolean, progressive: Boolean = false) = PlayerData(
            videoId = "dQw4w9WgXcQ",
            title = "t",
            author = "a",
            lengthSec = 200,
            thumbnail = null,
            audio = if (audioUrl != null) listOf(audio.copy(url = audioUrl)) else emptyList(),
            video = if (videoOnly) listOf(video) else emptyList(),
            progressive = if (progressive) listOf(video.copy(height = 360)) else emptyList(),
            captions = emptyList(),
            playable = true,
            reason = null
        )
        val audioOnly = data("https://audio", videoOnly = false)
        assertEquals(2, InnerTube.scoreOf(audioOnly))
        assertEquals(1, InnerTube.scoreOf(data(null, videoOnly = true)))
        assertEquals(3, InnerTube.scoreOf(data("https://audio", videoOnly = false, progressive = true)))
        assertTrue(InnerTube.audioReady(audioOnly))
        assertFalse(InnerTube.videoReady(audioOnly))
        assertTrue(InnerTube.videoReady(data("https://audio", videoOnly = false, progressive = true)))
        // Lite plays an audio-only item: the first audio url is enough, so the chain stops
        // after one request instead of asking the remaining clients for a video.
        assertTrue(InnerTube.enoughForPlayback(2, needVideo = false))
        assertFalse(InnerTube.enoughForPlayback(2, needVideo = true))
        assertTrue(InnerTube.enoughForPlayback(3, needVideo = true))
        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("if (enoughForPlayback(score, needVideo)) break"))
        assertFalse(tube.contains("if (score == 3) break"))
        assertTrue(tube.contains("needVideo: Boolean = false"))
        assertTrue(source("player/StreamResolver.kt").contains("needVideo = wantVideo"))
        // The video paths keep asking for a picture-capable answer.
        assertTrue(source("player/PlaybackManager.kt").contains("StreamResolver.player(track.id, needVideo = true)"))
        assertTrue(tube.contains("playerBlocking(videoId, needVideo = true).captions"))
    }

    @Test
    fun streamUrlCacheServesReusesAndInvalidates() {
        val id = "dQw4w9WgXcQ"
        val stream = ResolvedStream("https://rr.googlevideo.com/a", "audio/mp4", 139, 0, "agent-a")
        StreamUrlCache.clear()
        try {
            assertNull(StreamUrlCache.get("audio", id))
            StreamUrlCache.put("audio", id, stream)
            assertEquals(stream, StreamUrlCache.get("audio", id))
            // Video and audio are kept apart
            assertNull(StreamUrlCache.get("video", id))
            // A url older than the TTL is not handed out
            val old = System.currentTimeMillis() - StreamUrlCache.TTL_MS - 1
            StreamUrlCache.put("audio", id, stream, at = old)
            assertNull(StreamUrlCache.get("audio", id))
            StreamUrlCache.put("audio", id, stream)
            // Invalidating a song drops both the audio and the video url
            StreamUrlCache.put("video", id, stream)
            StreamUrlCache.invalidate(id)
            assertNull(StreamUrlCache.get("audio", id))
            assertNull(StreamUrlCache.get("video", id))
            // A 403 from the stream calls rejectAgent -> the stream resolver's invalidate
            // path uses the same cache; a demoted client's entry is not reused.
            StreamResolver.clearRejections()
            StreamResolver.clearDemotions()
        } finally {
            StreamUrlCache.clear()
        }
    }

    @Test
    fun nextSongIsResolvedAheadWithoutDownloadingTheWholeSong() {
        // Only the next two rows get a small head start; everything else is url-only.
        assertEquals(2, Prefetch.AUDIO_AHEAD)
        assertEquals(384_000L, PlaybackCache.PREFETCH_BYTES)
        val cache = source("player/PlaybackCache.kt")
        assertTrue(cache.contains("CacheWriter(source, spec, null, null).cache()"))
        assertTrue(cache.contains(".setLength(PREFETCH_BYTES)"))
        assertTrue(cache.contains("name = \"velo-prefetch-audio\""))
        val prefetch = source("player/Prefetch.kt")
        assertTrue(prefetch.contains("runCatching { StreamResolver.prefetch(playable.id) }"))
        assertTrue(prefetch.contains("if (at < AUDIO_AHEAD) runCatching { PlaybackCache.prefetch(ctx, playable.id) }"))
        // The warm-up stores the ready-to-play url in StreamUrlCache so the player's
        // loading thread finds it at once when the next song starts.
        val resolver = source("player/StreamResolver.kt")
        val prefetchFn = resolver.substringAfter("fun prefetch(videoId: String, wantVideo: Boolean = false): ResolvedStream?")
            .substringBefore("/** \"OPUS\"")
        assertTrue(prefetchFn.contains("StreamUrlCache.put(cacheKind, videoId, resolved)"))
        assertTrue(prefetchFn.contains("if (isDemoted(agent)) return@runCatching null"))
        // A warm-up that fails is silent: it never throws to the caller or loops.
        assertTrue(prefetchFn.contains(".getOrNull()"))
        assertFalse(prefetch.contains("while (true)"))
    }

    @Test
    fun loadControlStartsSoundAt750ms() {
        assertEquals(750, PlaybackTuning.BUFFER_FOR_PLAYBACK_MS)
        assertEquals(1_500, PlaybackTuning.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
        assertEquals(15_000, PlaybackTuning.MIN_BUFFER_MS)
        assertEquals(60_000, PlaybackTuning.MAX_BUFFER_MS)
        assertTrue(PlaybackTuning.MIN_BUFFER_MS >= 10_000)
        assertTrue(PlaybackTuning.MAX_BUFFER_MS > PlaybackTuning.MIN_BUFFER_MS)
        val tuning = source("player/PlaybackTuning.kt")
        assertTrue(tuning.contains("setBufferDurationsMs("))
        val service = source("player/PlaybackService.kt")
        assertTrue(service.contains("val loadControl = PlaybackTuning.newLoadControl()"))
        assertTrue(service.contains(".setLoadControl(loadControl)"))
        assertFalse(service.contains("setBufferDurationsMs(30_000, 120_000, 1_500, 3_000)"))
    }

    @Test
    fun playbackStartDoesNotWaitForSlowWorkOrAnotherWarmUp() {
        val manager = source("player/PlaybackManager.kt")
        val play = manager.substringAfter("    fun play(\n").substringBefore("    fun startRadio(")
        // The player is asked to play before any warm-up, radio or queue decoration starts.
        val playAt = play.indexOf("c.setMediaItems(items, playerStart")
        val warmAt = play.indexOf("prefetchAround(plan.queue, plan.startIndex)")
        val instantAt = play.indexOf("appendQueue(instantQueue(track))")
        assertTrue("play command found", playAt >= 0)
        assertTrue("warm-up runs after the play command", warmAt > playAt)
        assertTrue("instant queue runs after the play command", instantAt > playAt)
        // The tap's path never fetches lyrics, recommendations or player answers itself.
        assertFalse(play.contains("LyricsRepository"))
        assertFalse(play.contains("Radio.related("))
        assertFalse(play.contains("InnerTube."))
        assertFalse(play.contains("ArtworkCache.fetch("))
        // Recommendations run in their own coroutine.
        val radio = manager.substringAfter("    fun startRadio(").substringBefore("    private fun instantQueue(")
        assertTrue(radio.contains("scope.launch"))
        // Warm-ups run on their own quiet threads.
        assertTrue(source("player/Prefetch.kt").contains("Thread(block, name).apply"))
        // A tap's player call is interactive: it is not held behind the 400ms warm-up gap
        // and the gate does not sleep while holding its lock.
        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("fun playerGate(interactive: Boolean = true)"))
        assertTrue(tube.contains("fun reservePlayerSlot(interactive: Boolean, now: Long): Long = synchronized(gateLock)"))
        assertTrue(tube.contains("if (!interactive) lastPlayerAt = maxOf(lastPlayerAt, System.currentTimeMillis())"))
        assertTrue(tube.contains("const val WARM_THREAD_PREFIX = \"velo-prefetch\""))
        assertTrue(source("player/StreamResolver.kt").contains("interactive = !InnerTube.isBackgroundWarmThread()"))
        // The cookie warm-up takes only the response headers; it does not download the page.
        val warm = tube.substringAfter("fun warmUp()").substringBefore("private fun post(")
        assertTrue(warm.contains("Http.get(\"https://www.youtube.com/\").use { }"))
        assertFalse(warm.contains("body?.string()"))
    }

    @Test
    fun streamsUseTheSharedOkHttpConnectionPool() {
        val http = source("net/Http.kt")
        assertTrue(http.contains("ConnectionPool(8, 5, TimeUnit.MINUTES)"))
        assertTrue(http.contains(".connectionPool(pool)"))
        assertTrue(http.contains("val mediaClient: OkHttpClient"))
        assertTrue(http.contains(".callTimeout(0, TimeUnit.SECONDS)"))
        assertTrue(http.contains("client.newBuilder()"))
        val ds = source("player/VeloDataSource.kt")
        assertTrue(ds.contains("OkHttpDataSource.Factory(Http.mediaClient)"))
        assertTrue(ds.contains(".setUserAgent(userAgent)"))
        assertFalse(ds.contains("DefaultHttpDataSource"))
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("androidx.media3:media3-datasource-okhttp:1.5.1"))
    }

    // ---- YouTube audio search (live) --------------------------------------

    @Test
    fun youtubeAudioSearchStillFindsSongs() = runBlocking {
        val rows = runCatching { YouTubeSource.musicSearch("아이유 좋은 날", limit = 10) }
            .getOrElse { error ->
                throw AssertionError("YouTube audio search failed: ${error.javaClass.simpleName}: ${error.message}", error)
            }
        println("YouTube audio search rows=${rows.size}: " + rows.take(3).joinToString { "${it.title} | ${it.artist} | ${it.id}" })
        assertTrue("search returns songs", rows.isNotEmpty())
        assertTrue(rows.all { it.id.length == 11 })
        assertTrue(rows.first().title.isNotBlank())
        val first = rows.first()
        // Diagnostic only: from a datacenter IP YouTube may answer a player request without
        // stream urls (LOGIN_REQUIRED); the search itself is what Lite must keep working.
        val player = runCatching { InnerTube.player(first.id) }.getOrNull()
        val audio = player?.let { StreamResolver.chooseAudio(it) }
        println("player=${player != null} playable=${player?.playable} reason=${player?.reason} audioItag=${audio?.itag}")
        assertNotNull("player answer", player)
    }
}
