package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.net.Format
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.Lrc
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricWord
import com.velomusic.app.net.PlayerData
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.ui.MagazineColors
import com.velomusic.app.ui.Thumbs
import com.velomusic.app.ui.buildSweep
import com.velomusic.app.ui.sweepText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        assertEquals("1.0.0", BuildConfig.VERSION_NAME)
        assertEquals(1, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("applicationId = \"com.velomusic.lite\""))
        assertTrue(gradle.contains("versionName = \"1.0.0\""))
        assertTrue(gradle.contains("versionCode = 1"))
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
    fun accentIsTheVeloPurple() {
        assertEquals(0xFF7C3AED, MagazineColors.LIGHT_ACCENT)
        assertEquals(0xFF8B5CF6, MagazineColors.DARK_ACCENT)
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
        assertTrue(player.contains("val animate = false"))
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
