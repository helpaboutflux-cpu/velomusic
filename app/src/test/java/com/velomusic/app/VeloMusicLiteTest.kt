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
import com.velomusic.app.player.PlayRequestGate
import com.velomusic.app.player.TrackGap
import com.velomusic.app.player.CacheIntegrity
import com.velomusic.app.player.ChunkedStream
import com.velomusic.app.player.PlaybackErrors
import com.velomusic.app.player.QueueNext
import com.velomusic.app.player.PlayerState
import com.velomusic.app.data.LibraryOrder
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.ListenSource
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Profile
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.SyncProfiles
import com.velomusic.app.data.ThemeMode
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.SavedAlbum
import com.velomusic.app.data.LiteSyncFilter
import com.velomusic.app.data.Blocklist
import com.velomusic.app.data.ArtistAliases
import com.velomusic.app.data.ArtistCatalog
import com.velomusic.app.data.ArtistDiversity
import com.velomusic.app.data.DayBand
import com.velomusic.app.data.Daylist
import com.velomusic.app.data.ExploreMix
import com.velomusic.app.data.ListenFlow
import com.velomusic.app.data.Satisfaction
import com.velomusic.app.data.Taste
import com.velomusic.app.data.TasteProfile
import com.velomusic.app.player.EarlyStop
import org.json.JSONArray
import org.json.JSONObject
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.Deezer
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.player.CachePolicy
import com.velomusic.app.player.PrefetchPolicy
import com.velomusic.app.ui.HOME_FILTERS
import com.velomusic.app.ui.LyricsSpec
import androidx.compose.ui.graphics.lerp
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
import kotlinx.coroutines.cancel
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
        assertEquals("1.1.10", BuildConfig.VERSION_NAME)
        assertEquals(12, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("applicationId = \"com.velomusic.lite\""))
        assertTrue(gradle.contains("versionName = \"1.1.10\""))
        assertTrue(gradle.contains("versionCode = 12"))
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
    fun artworkTierPicksHighResolutionForBigCoversAndLightStillsForRows() {
        // Large artwork (hero, playlist/album cover, player cover): the 1280x720 master first,
        // stepping down to sddefault (640x480) then hqdefault only when the server refuses it.
        assertEquals(
            "https://i.ytimg.com/vi/abc/maxresdefault.jpg",
            Thumbs.highRes("https://i.ytimg.com/vi/abc/hqdefault.jpg")
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc/maxresdefault.jpg",
            Thumbs.highRes("https://i.ytimg.com/vi/abc/hqdefault.jpg", Thumbs.Tier.LARGE)
        )
        assertEquals(
            listOf(
                "https://i.ytimg.com/vi/abc/maxresdefault.jpg",
                "https://i.ytimg.com/vi/abc/sddefault.jpg",
                "https://i.ytimg.com/vi/abc/hqdefault.jpg"
            ),
            Thumbs.ladder("https://i.ytimg.com/vi/abc/mqdefault.jpg", Thumbs.Tier.LARGE)
        )
        // Google's photo CDN: a 1080 square for a cover (1080 -> 512 -> 240 fallback).
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1080-h1080-l90-rj",
            Thumbs.highRes("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj", Thumbs.Tier.LARGE)
        )
        assertEquals(
            "https://yt3.ggpht.com/x=s1080-c-k-c0x00ffffff-no-rj",
            Thumbs.highRes("https://yt3.ggpht.com/x=s88-c-k-c0x00ffffff-no-rj", Thumbs.Tier.LARGE)
        )
        val avatarLadder = Thumbs.ladder("https://yt3.ggpht.com/x=s88-c-k-c0x00ffffff-no-rj", Thumbs.Tier.LARGE)
        assertEquals("https://yt3.ggpht.com/x=s1080-c-k-c0x00ffffff-no-rj", avatarLadder.first())
        assertEquals("https://yt3.ggpht.com/x=s512-c-k-c0x00ffffff-no-rj", avatarLadder[1])
        assertEquals("https://yt3.ggpht.com/x=s240-c-k-c0x00ffffff-no-rj", avatarLadder[2])

        // Small rows (44-58dp): the light 480px still and a 240px avatar - sharp, not wasteful.
        assertEquals(
            "https://i.ytimg.com/vi/abc/hqdefault.jpg",
            Thumbs.highRes("https://i.ytimg.com/vi/abc/maxresdefault.jpg", Thumbs.Tier.LIST)
        )
        assertEquals(
            listOf(
                "https://i.ytimg.com/vi/abc/hqdefault.jpg",
                "https://i.ytimg.com/vi/abc/mqdefault.jpg"
            ),
            Thumbs.ladder("https://i.ytimg.com/vi/abc/maxresdefault.jpg", Thumbs.Tier.LIST)
        )
        assertEquals(
            "https://yt3.ggpht.com/x=s240-c-k-c0x00ffffff-no-rj",
            Thumbs.highRes("https://yt3.ggpht.com/x=s88-c-k-c0x00ffffff-no-rj", Thumbs.Tier.LIST)
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w240-h240-l90-rj",
            Thumbs.highRes("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj", Thumbs.Tier.LIST)
        )
        // An untouched foreign url (a gallery cover, a news photo) is left as it is.
        assertEquals("https://example.com/a.jpg", Thumbs.highRes("https://example.com/a.jpg", Thumbs.Tier.LARGE))

        val thumbs = source("ui/Thumbs.kt")
        assertTrue(thumbs.contains("Tier.LARGE -> \"maxresdefault\""))
        assertTrue(thumbs.contains("Tier.LIST -> \"hqdefault\""))
        assertTrue(thumbs.contains("Tier.LARGE -> \"=s1080-c-k-c0x00ffffff-no-rj\""))
        assertTrue(thumbs.contains("Tier.LARGE -> \"=w1080-h1080-l90-rj\""))
    }

    @Test
    fun coverCacheKeysKeepTheSmallStillOutOfTheLargeCoverSlot() {
        val still = "https://i.ytimg.com/vi/abc/hqdefault.jpg"
        val largeKey = Thumbs.cacheKey(still, Thumbs.Tier.LARGE)
        val listKey = Thumbs.cacheKey(still, Thumbs.Tier.LIST)
        assertEquals("https://i.ytimg.com/vi/abc/maxresdefault.jpg", largeKey)
        assertEquals("https://i.ytimg.com/vi/abc/hqdefault.jpg", listKey)
        assertFalse("the two tiers must not share a cache key", largeKey == listKey)
        // No v1.1.4 low-resolution url (mqdefault / =s160 / =w320) is asked for by a large cover.
        val large = Thumbs.ladder(still, Thumbs.Tier.LARGE)
        assertFalse(large.any { it.contains("mqdefault") })
        val small = Thumbs.ladder(still, Thumbs.Tier.LIST)
        assertFalse(small.any { it.contains("maxresdefault") || it.contains("sddefault") })
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1080-h1080-l90-rj",
            Thumbs.cacheKey("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj", Thumbs.Tier.LARGE)
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w240-h240-l90-rj",
            Thumbs.cacheKey("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj", Thumbs.Tier.LIST)
        )

        // ArtImage hands the tier's own address to Coil as both memory and disk key.
        val components = source("ui/Components.kt")
        assertTrue(components.contains("fun rememberImageRequest("))
        assertTrue(components.contains("lightweight: Boolean = false"))
        assertTrue(components.contains("memoryCacheKey(cacheKey)"))
        assertTrue(components.contains("diskCacheKey(cacheKey)"))
        assertTrue(components.contains("tier: Thumbs.Tier = Thumbs.Tier.LIST"))
        assertTrue(components.contains("remember(url, tier) { Thumbs.ladder(url, tier) }"))
        assertTrue(components.contains("cacheKey = Thumbs.cacheKey(url, tier),"))
        assertTrue(components.contains("lightweight = tier == Thumbs.Tier.LIST"))
        assertTrue(components.contains("contentScale = ContentScale.Crop"))
        // The collage tiles of a big playlist cover go through the same ladder.
        val cover = source("ui/PlaylistCover.kt")
        assertTrue(cover.contains("ArtImage(url, modifier, corner = 0.dp, iconSize = 18.dp, tier = tier)"))
    }

    @Test
    fun artistHeroAndBigCoversRequestTheLargeArtwork() {
        val artist = source("ui/ArtistScreen.kt")
        assertTrue(artist.contains("ArtImage(art ?: page?.avatar, Modifier.fillMaxSize(), corner = 0.dp, iconSize = 56.dp, tier = Thumbs.Tier.LARGE)"))
        assertTrue(artist.contains("ArtImage(track.thumbnail, Modifier.size(150.dp), corner = 16.dp, tier = Thumbs.Tier.LARGE)"))
        assertTrue(artist.contains("ArtImage(album.thumbnail, Modifier.size(146.dp), corner = 6.dp, tier = Thumbs.Tier.LARGE)"))
        assertTrue(artist.contains("iconSize = 26.dp,\n            tier = Thumbs.Tier.LARGE"))
        val collection = source("ui/CollectionScreen.kt")
        assertTrue(collection.contains("iconSize = 40.dp,\n                                tier = Thumbs.Tier.LARGE"))
        assertTrue(collection.contains("iconSize = 34.dp,\n                                tier = Thumbs.Tier.LARGE"))
        val player = source("ui/PlayerScreen.kt")
        assertTrue(player.contains("corner = MagazineSpec.COVER_RADIUS_DP.dp,\n                iconSize = 52.dp,\n                tier = Thumbs.Tier.LARGE"))
        assertTrue(player.contains("ArtImage(track?.thumbnail, Modifier.fillMaxSize(), corner = 10.dp, iconSize = 52.dp, tier = Thumbs.Tier.LARGE)"))
        val home = source("ui/MusicHomeScreen.kt")
        assertTrue(home.contains("ArtImage(slide.thumbnail, Modifier.size(size), corner = 4.dp, iconSize = 34.dp, tier = Thumbs.Tier.LARGE)"))
        assertTrue(home.contains("Thumbs.highRes(known?.takeIf { it.isNotBlank() } ?: cover, Thumbs.Tier.LIST)"))
        // Rows keep the default light tier (no tier argument on 44-58dp thumbnails).
        assertTrue(collection.contains("ArtImage(track.thumbnail, Modifier.size(48.dp), corner = SpotCorners.THUMB_DP.dp)"))
        assertTrue(player.contains("ArtImage(track?.thumbnail, Modifier.size(48.dp), corner = 12.dp, iconSize = 20.dp)"))
        // The media-session / notification artwork still walks the large ladder.
        val artwork = source("player/ArtworkCache.kt")
        assertTrue(artwork.contains("fun highRes(url: String?): String? = Thumbs.highRes(url)"))
        assertTrue(artwork.contains("val candidates = Thumbs.ladder(url).ifEmpty { listOf(url) }"))
        val playback = source("player/PlaybackManager.kt")
        assertTrue(playback.contains("val highRes = ArtworkCache.highRes(track.thumbnail)"))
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
        val previousWifi = StreamResolver.AudioQuality.onWifi
        try {
            // v1.1.10 음질 개선: Auto follows the connection - mobile data takes the light
            // 48-64kbps stream (itag 139), Wi-Fi and 최고 음질 take the best stream the song
            // has: Opus itag 251 (~160kbps) before the AAC 141/140 it used to stop at.
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Auto
            StreamResolver.AudioQuality.onWifi = false
            assertEquals(139, StreamResolver.chooseAudio(data)?.itag)
            StreamResolver.AudioQuality.onWifi = true
            assertEquals(251, StreamResolver.chooseAudio(data)?.itag)
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Best
            StreamResolver.AudioQuality.onWifi = false
            assertEquals(251, StreamResolver.chooseAudio(data)?.itag)
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Saver
            StreamResolver.AudioQuality.onWifi = true
            assertEquals(139, StreamResolver.chooseAudio(data)?.itag)
        } finally {
            StreamResolver.AudioQuality.current = previous
            StreamResolver.AudioQuality.onWifi = previousWifi
        }
        assertTrue(StreamResolver.AudioQuality.entries.any { it == StreamResolver.AudioQuality.Saver })
    }

    @Test
    fun accentIsMintTealInBothThemes() {
        // v1.1.4: one point colour for the whole app - mint teal #14B8A6. The light theme
        // uses its deeper tone so text and controls keep contrast on white.
        assertEquals(0xFF14B8A6, MagazineColors.MINT_TEAL)
        assertEquals(0xFF14B8A6, MagazineColors.SPOTIFY_GREEN)
        assertEquals(0xFF14B8A6, MagazineColors.DARK_ACCENT)
        assertEquals(MagazineColors.MINT_TEAL_DEEP, MagazineColors.LIGHT_ACCENT)
        assertEquals(MagazineColors.MINT_TEAL_DEEP, MagazineColors.TEAL_LIGHT)
        assertEquals(MagazineColors.MINT_TEAL_LIGHT, MagazineColors.TEAL_DARK)
        // The deeper tone is a mint teal family colour (green and blue lead red).
        val r = (MagazineColors.MINT_TEAL_DEEP shr 16) and 0xFF
        val g = (MagazineColors.MINT_TEAL_DEEP shr 8) and 0xFF
        val b = MagazineColors.MINT_TEAL_DEEP and 0xFF
        assertTrue(g > r && b > r)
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
        assertEquals(0xFF14B8A6, MagazineColors.SPOTIFY_GREEN)
        assertEquals(0xFF121212, MagazineColors.DARK_BG)
        assertEquals(0xFF181818, MagazineColors.DARK_CARD)
        assertEquals(0xFF282828, MagazineColors.DARK_CARD_INSET)
        assertEquals(0xFFB3B3B3, MagazineColors.DARK_MUTED)
        assertEquals(0xFF14B8A6, MagazineColors.DARK_ACCENT)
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
    fun wordByWordSweepColoursCharactersAsTheWordIsSung() {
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

        // Before the first word starts every letter stays dim.
        val early = buildSweep(line, 10_000L, ink)
        assertEquals("hello world", early.text)
        assertTrue("no word lit yet", early.spanStyles.all { it.item.color == dim })

        // Mid-word the first letter is part-way between dim and lit (smooth soft-edge sweep),
        // the last letter is still dim - not a whole word switching on at its start stamp.
        val mid = buildSweep(line, 10_560L, ink)
        assertEquals("hello world", mid.text)
        val firstChar = mid.spanStyles.firstOrNull { it.start == 0 && it.end == 1 }
        assertNotNull(firstChar)
        assertTrue("first letter is partway lit", firstChar!!.item.color != dim && firstChar.item.color != ink)
        val lastChar = mid.spanStyles.firstOrNull { it.start == 4 && it.end == 5 }
        assertNotNull(lastChar)
        assertEquals(dim, lastChar!!.item.color)
        // The space between the words stays dim.
        val gap = mid.spanStyles.firstOrNull { it.start == 5 && it.end == 6 }
        assertNotNull(gap)
        assertEquals(dim, gap!!.item.color)

        // Once the word's span has passed every letter is lit: the first letters at full ink
        // and the last one brightening on main's soft edge, none of them dim any more.
        val late = buildSweep(line, 12_300L, ink)
        assertEquals("hello world", late.text)
        val lateHello = late.spanStyles.filter { it.end <= 5 }
        assertTrue(lateHello.isNotEmpty())
        assertEquals(ink, lateHello.first { it.start == 0 }.item.color)
        assertTrue(lateHello.none { it.item.color == dim })
        // The space between the words is never lit.
        val lateGap = late.spanStyles.firstOrNull { it.start == 5 && it.end == 6 }
        assertNotNull(lateGap)
        assertEquals(dim, lateGap!!.item.color)

        assertEquals("hello world", sweepText(line, 10_560L))
    }

    @Test
    fun wordLyricsUseTheMainVeloMusicFormat() {
        val player = source("ui/PlayerScreen.kt")
        // The general VeloMusic word sweep: each character fades in with a smooth edge.
        val sweep = player.substringAfter("internal fun buildSweep(").substringBefore("val full = line.text")
        assertTrue(sweep.contains("fun softEdge(t: Float): Float"))
        assertTrue(sweep.contains("fun appendChar(ch: Char, centerFraction: Float, widthFraction: Float, progress: Float)"))
        assertTrue(sweep.contains("withStyle(SpanStyle(color = lerp(base, lit, local))) { append(ch) }"))
        assertTrue(sweep.contains("val span = (word.endMs - word.startMs).coerceAtLeast(1)"))
        assertTrue(sweep.contains("val raw = ((at - word.startMs).toFloat() / span)"))
        assertTrue(sweep.contains("if (raw <= 0f) {"))
        assertTrue(sweep.contains("appendChar(ch, center, 1f / count, frac)"))
        assertFalse(sweep.contains("fade"))

        // Current-line emphasis (spring 1.15x), line alpha tween, 55ms stagger wave, 흐름
        // arrive slide, depth-of-field blur and the active line's shadow - all as in VeloMusic.
        assertTrue(player.contains("animationSpec = spring(dampingRatio = 0.72f, stiffness = 300f)"))
        assertTrue(player.contains("animationSpec = spring(dampingRatio = 0.78f, stiffness = 260f)"))
        assertTrue(player.contains(".then(if (blurRadius > 0.05f) Modifier.blur(blurRadius.dp) else Modifier)"))
        assertTrue(player.contains("Shadow(color = ink.copy(alpha = 0.22f), blurRadius = 18f)"))
        assertTrue(player.contains("targetValue = if (isActive) LyricsSpec.ACTIVE_SCALE else 1f"))
        assertTrue(player.contains("animationSpec = spring(dampingRatio = 0.78f, stiffness = 320f)"))
        assertTrue(player.contains("animationSpec = tween(420, easing = FastOutSlowInEasing)"))
        assertTrue(player.contains("val wave = remember { Animatable(1f) }"))
        assertTrue(player.contains("wave.animateTo(1f, spring(dampingRatio = 1f, stiffness = 160f))"))
        assertTrue(player.contains("val arrive = remember { Animatable(0f) }"))
        assertTrue(player.contains("arrive.animateTo(0f, tween(520, easing = FastOutSlowInEasing))"))
        assertTrue(player.contains("val arriveY = if (flowStyle) arrive.value * 34f else 0f"))
        assertTrue(player.contains("blurRadius = if (flowStyle) depth * 0.6f else depth"))
        assertTrue(player.contains("offsetY = lift + waveY + arriveY"))
        assertTrue(player.contains("buildSweep(line, playhead.sweep, Velo.PlayerInk)"))
        assertTrue(player.contains("const val ACTIVE_SCALE = 1.15f"))
        // The hint bar uses the same sweep.
        val hint = player.substringAfter("private fun LyricsHintLine(").substringBefore("private fun LyricsView(")
        assertTrue(hint.contains("buildSweep(line, playhead.sweep, Velo.PlayerInk)"))

        // v1.1.4's whole-word 100ms fade helper is gone; main's per-character sweep replaces it.
        assertFalse(player.contains("WordFade"))
        assertFalse(player.contains("WORD_FADE_MS"))
        assertFalse(player.contains("rememberWordFade"))
        assertFalse(player.contains("activeWordIndex"))

        // The box stays gone and the mint teal single theme is kept (no purple/green back).
        val lyricsView = player.substringAfter("private fun LyricsView(").substringBefore("private fun SwipeToRemove(")
        assertFalse(lyricsView.contains("background(Velo.Surface)"))
        assertTrue(lyricsView.contains("단어별"))
        assertFalse(player.contains("7C3AED"))
        assertFalse(player.contains("1DB954"))
        assertFalse(player.contains("8465EC"))
        // No forbidden module came back with the lyric restore.
        for (token in listOf("dev.chrisbanes.haze", "hazeChild", "androidx.work.", "com.google.android.gms.cast")) {
            assertFalse("forbidden module: $token", player.contains(token))
        }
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
        val warm = tube.substringAfter("fun warmUp()").substringBefore("private fun postBlocking(")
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

    // ---- v1.1.4: mint teal theme, icons, dual-TTL smart cache, network audio, word fade, official audio ----

    @Test
    fun mintTealIsTheSingleThemeColourAndNoGreenPurpleRemains() {
        // One point colour everywhere: mint teal #14B8A6 (light uses the deep tone).
        assertEquals(0xFF14B8A6, MagazineColors.MINT_TEAL)
        val banned = listOf("1DB954", "7C3AED", "8465EC", "9C8CFF", "8B5CF6", "54D6C0", "VeloViolet")
        val hits = ArrayList<String>()
        val files = allMainKotlin() + main.resolve("res").walkTopDown()
            .filter { it.isFile && (it.extension == "xml" || it.extension == "kt") }.toList()
        for (file in files) {
            // data/Profiles.kt keeps one lowercase legacy key ("#7c3aed" -> palette entry 0)
            // so a profile saved under the old purple is migrated to mint teal, not painted.
            if (file.name == "Profiles.kt") continue
            val text = file.readText()
            for (token in banned) {
                if (text.contains(token, ignoreCase = true)) hits += "${file.name}: $token"
            }
        }
        assertTrue("old green/purple point colours remain: $hits", hits.isEmpty())
        // The profile palette's first colour moved from lavender to mint teal as well.
        val profiles = source("data/Profiles.kt")
        assertTrue(profiles.contains("ProfileGradient(\"민트 틸\", \"#CCFBF1\", \"#F0FDFA\", \"#14B8A6\")"))
        // The theme tokens are the mint teal family.
        assertTrue(MagazineColors.MINT_TEAL_LIGHT != MagazineColors.MINT_TEAL)
        assertTrue(MagazineColors.MINT_TEAL_DEEP != MagazineColors.MINT_TEAL)
        val ui = source("ui/VeloUiKit.kt")
        assertTrue(ui.contains("val VeloMint = Color(MagazineColors.MINT_TEAL)"))
        assertTrue(source("ui/EntryMotion.kt").contains("val ACCENT = Color(MagazineColors.MINT_TEAL)"))
    }

    @Test
    fun launcherAndStoreIconsCarryMintTeal() {
        val fg = File(main, "res/drawable/ic_launcher_foreground.xml").readText()
        assertTrue(fg.contains("#14B8A6"))
        assertFalse(fg.contains("#8465EC"))
        val themes = File(main, "res/values/themes.xml").readText()
        assertTrue(themes.contains("#14B8A6"))
        // Every legacy mipmap PNG has the mint teal bar and no purple pixels left.
        val mipmaps = File(main, "res").listFiles().orEmpty()
            .filter { it.isDirectory && it.name.startsWith("mipmap-") && it.name != "mipmap-anydpi-v26" }
            .flatMap { dir -> dir.listFiles().orEmpty().filter { it.extension == "png" } }
        assertTrue("mipmap pngs found", mipmaps.size >= 8)
        for (png in mipmaps) {
            val pixels = pngPixels(png)
            var mint = 0
            var purple = 0
            for (argb in pixels) {
                val r = (argb shr 16) and 0xFF
                val g = (argb shr 8) and 0xFF
                val b = argb and 0xFF
                val a = (argb ushr 24) and 0xFF
                if (a < 200) continue
                if (g > 150 && b > 120 && r < 60) mint++
                if (b > 200 && r > 100 && g < 140) purple++
            }
            assertTrue("${png.name}: mint teal bar missing", mint > 0)
            assertEquals("${png.name}: purple remains", 0, purple)
        }
    }

    @Test
    fun dualTtlSmartCacheSeparatesQueuePrefetchFromPlayedSongs() {
        val day = CachePolicy.DAY_MS
        assertEquals(7L * day, CachePolicy.AUTO_TTL_MS)
        assertEquals(30L * day, CachePolicy.USER_TTL_MS)
        assertEquals(500L * 1024 * 1024, CachePolicy.CAP_BYTES)
        val now = 1_800_000_000_000L
        val id = "dQw4w9WgXcQ"

        // A queue prefetch alone is AUTO: 7 days after it was fetched it is gone.
        val auto = CachePolicy.markPrefetched(null, id, now - 6L * day)
        assertEquals(CachePolicy.Origin.AUTO, auto.origin)
        assertFalse(CachePolicy.isExpired(auto, now))
        assertTrue(CachePolicy.isExpired(auto, now + 1L * day))
        assertTrue(CachePolicy.isExpired(auto.copy(prefetchedAt = now - 8L * day), now))

        // A played song is USER: still kept after 7 days, gone only after 30 days from play.
        val played = CachePolicy.markPlayed(auto, id, now)
        assertEquals(CachePolicy.Origin.USER, played.origin)
        assertEquals(now, played.lastPlayedAt)
        assertFalse(CachePolicy.isExpired(played, now + 29L * day))
        assertTrue(CachePolicy.isExpired(played, now + 30L * day))
        // Playing it again refreshes the 30-day timer.
        val replayed = CachePolicy.markPlayed(played, id, now + 29L * day)
        assertFalse(CachePolicy.isExpired(replayed, now + 50L * day))
        // A later queue prefetch never downgrades a played song back to AUTO.
        val afterPrefetch = CachePolicy.markPrefetched(played, id, now + 2L * day)
        assertEquals(CachePolicy.Origin.USER, afterPrefetch.origin)
        assertEquals(now, afterPrefetch.lastPlayedAt)
        assertEquals(now + 2L * day, afterPrefetch.prefetchedAt)
    }

    @Test
    fun smartCacheSweepDropsExpiredThenOldestAutoBeforeUserOverCap() {
        val now = 1_800_000_000_000L
        val day = CachePolicy.DAY_MS
        val autoOld = CachePolicy.Entry("aaaaaaaaaaa", CachePolicy.Origin.AUTO, prefetchedAt = now - 2 * day, bytes = 60)
        val autoNew = CachePolicy.Entry("bbbbbbbbbbb", CachePolicy.Origin.AUTO, prefetchedAt = now - 1 * day, bytes = 60)
        val userOld = CachePolicy.Entry("ccccccccccc", CachePolicy.Origin.USER, lastPlayedAt = now - 5 * day, bytes = 60)
        val userNew = CachePolicy.Entry("ddddddddddd", CachePolicy.Origin.USER, lastPlayedAt = now - 1 * day, bytes = 60)
        val expiredAuto = CachePolicy.Entry("eeeeeeeeeee", CachePolicy.Origin.AUTO, prefetchedAt = now - 8 * day, bytes = 50)
        val expiredUser = CachePolicy.Entry("fffffffffff", CachePolicy.Origin.USER, lastPlayedAt = now - 31 * day, bytes = 50)
        val entries = listOf(autoOld, autoNew, userOld, userNew, expiredAuto, expiredUser)
        val total = entries.sumOf { it.bytes }
        // First: both expired rows go regardless of room.
        val plan = CachePolicy.plan(entries, now, total, capBytes = 500)
        assertEquals(setOf("eeeeeeeeeee", "fffffffffff"), plan.remove.map { it.videoId }.toSet())
        assertEquals(4, plan.keep.size)
        // Over the cap: the oldest AUTO is dropped before any USER.
        // total 340 with the 100 expired bytes gone leaves 240 over the 200 cap: the
        // oldest AUTO (autoOld, 60) is dropped first and 180 fits, so autoNew / USER stay.
        val tight = CachePolicy.plan(entries, now, totalBytes = 340, capBytes = 200)
        assertTrue(tight.remove.any { it.videoId == autoOld.videoId })
        assertFalse(tight.remove.any { it.videoId == autoNew.videoId })
        assertFalse(tight.remove.any { it.videoId == userOld.videoId })
        // When only USER entries are over the cap, the oldest played goes first.
        val users = CachePolicy.plan(listOf(userOld, userNew), now, totalBytes = 120, capBytes = 60)
        assertEquals(listOf(userOld.videoId), users.remove.map { it.videoId })
        assertTrue(CachePolicy.videoIdOf(CachePolicy.keyOf("dQw4w9WgXcQ")) == "dQw4w9WgXcQ")
    }

    @Test
    fun smartCacheIsWiredToStartupAndPlaybackWithoutAnyPolling() {
        val smart = source("player/SmartCache.kt")
        assertTrue(smart.contains("velo-cache-sweep"))
        assertTrue(smart.contains("Thread({" ))
        assertFalse(smart.contains("while (true)"))
        assertFalse(smart.contains("WorkManager"))
        assertFalse(smart.contains("PeriodicWorkRequest"))
        val deferred = source("DeferredStart.kt")
        assertTrue(deferred.contains("step(\"cache\") { com.velomusic.app.player.SmartCache.sweepAsync(app) }"))
        val manager = source("player/PlaybackManager.kt")
        assertTrue(manager.contains("SmartCache.markPlayed(app, track.id)"))
        assertTrue(manager.contains("SmartCache.sweepAsync(app)"))
        val cache = source("player/PlaybackCache.kt")
        assertTrue(cache.contains("SmartCache.markPrefetched(context, videoId)"))
        assertTrue(cache.contains("SmartCache.clear(context)"))
        assertTrue(cache.contains("fun prefetch(context: Context, videoId: String, full: Boolean = false)"))
        assertTrue(cache.contains("WIFI_PREFETCH_BYTES"))
        assertTrue(cache.contains("fun cachedBytesByKey(context: Context)"))
    }

    @Test
    fun prefetchFollowsTheNetworkAndTheMobileDataToggle() {
        // Wi-Fi: queue behind cached up to 20 songs; mobile default only the next 1-2.
        assertEquals(20, PrefetchPolicy.WIFI_QUEUE_COUNT)
        assertEquals(2, PrefetchPolicy.MOBILE_QUEUE_COUNT)
        assertTrue(PrefetchPolicy.WIFI_QUEUE_COUNT in 15..20)
        assertEquals(20, PrefetchPolicy.queueCount(unmetered = true, allowMobile = false))
        assertEquals(2, PrefetchPolicy.queueCount(unmetered = false, allowMobile = false))
        assertEquals(20, PrefetchPolicy.queueCount(unmetered = false, allowMobile = true))
        assertTrue(PrefetchPolicy.fullAudio(unmetered = true, allowMobile = false))
        assertFalse(PrefetchPolicy.fullAudio(unmetered = false, allowMobile = false))
        assertTrue(PrefetchPolicy.fullAudio(unmetered = false, allowMobile = true))

        val prefetch = source("player/Prefetch.kt")
        assertTrue(prefetch.contains("SettingsStore.mobileQueuePrefetchNow()"))
        assertTrue(prefetch.contains("val limit = PrefetchPolicy.queueCount(unmetered, allowMobile)"))
        assertTrue(prefetch.contains("if (at >= limit) return@start"))
        assertTrue(prefetch.contains("PlaybackCache.prefetch(ctx, playable.id, full = true)"))
        // The v1.1.3 mobile / light head start line is still there.
        assertTrue(prefetch.contains("if (at < AUDIO_AHEAD) runCatching { PlaybackCache.prefetch(ctx, playable.id) }"))
        assertTrue(source("player/PlaybackManager.kt").contains("private val PREFETCH_QUEUE = 20"))

        // The settings toggle: default OFF, persisted, and shown in Settings under 저장 공간.
        val store = source("data/SettingsStore.kt")
        assertTrue(store.contains("prefs.getBoolean(\"mobile_queue_prefetch\", false)"))
        assertTrue(store.contains("fun setMobileQueuePrefetch(on: Boolean)"))
        assertTrue(store.contains("fun mobileQueuePrefetchNow(): Boolean = instance?._mobilePrefetch?.value ?: false"))
        val panels = source("ui/SettingsPanels.kt")
        assertTrue(panels.contains("\"모바일 데이터에서도 대기열 미리 받기\""))
        assertTrue(panels.contains("fun MobilePrefetchSection("))
        assertTrue(source("ui/SettingsScreen.kt").contains("MobilePrefetchSection()"))
        // Cache description states the two lifetimes.
        assertTrue(panels.contains("30일") && panels.contains("7일"))
    }

    @Test
    fun audioQualityAutoFollowsTheNetwork() {
        assertEquals(48_000L, StreamResolver.LIGHT_BITRATE_MIN)
        assertEquals(64_000L, StreamResolver.LIGHT_BITRATE_MAX)
        fun format(itag: Int, bitrate: Long, mime: String = "audio/mp4; codecs=\"mp4a.40.2\"") =
            Format(itag, mime, bitrate, "https://x/$itag", 0, 0, "")
        val data = PlayerData(
            videoId = "dQw4w9WgXcQ",
            title = "t", author = "a", lengthSec = 200, thumbnail = null,
            audio = listOf(
                format(141, 256_000),
                format(250, 70_000, "audio/webm; codecs=\"opus\""),
                format(140, 130_000),
                format(139, 48_000),
                format(251, 160_000, "audio/webm; codecs=\"opus\"")
            ),
            video = emptyList(), progressive = emptyList(), captions = emptyList(),
            playable = true, reason = null
        )
        val previous = StreamResolver.AudioQuality.current
        val previousWifi = StreamResolver.AudioQuality.onWifi
        try {
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Auto
            StreamResolver.AudioQuality.onWifi = true
            assertEquals(251, StreamResolver.chooseAudio(data)?.itag)   // v1.1.10 Wi-Fi: Opus 251 first
            StreamResolver.AudioQuality.onWifi = false
            assertEquals(139, StreamResolver.chooseAudio(data)?.itag)   // mobile: 48kbps light stream
            // If nothing sits in 48-64kbps, the lowest bitrate is the fallback.
            val heavier = data.copy(audio = listOf(format(140, 130_000), format(250, 70_000, "audio/webm; codecs=\"opus\"")))
            assertEquals(250, StreamResolver.chooseAudio(heavier)?.itag)
        } finally {
            StreamResolver.AudioQuality.current = previous
            StreamResolver.AudioQuality.onWifi = previousWifi
        }
        val resolver = source("player/StreamResolver.kt")
        assertTrue(resolver.contains("AudioQuality.onWifi = wifi"))
        assertTrue(resolver.contains("if (flipped) StreamUrlCache.clear()"))
        assertTrue(resolver.contains("AudioQuality.Saver -> lightAudio(withUrl)"))
        assertTrue(resolver.contains("AudioQuality.Auto -> if (AudioQuality.onWifi) bestAudio(withUrl) else lightAudio(withUrl)"))
        val sheet = source("ui/PlayerScreen.kt")
        assertTrue(sheet.contains("StreamResolver.AudioQuality.entries.forEach"))
    }

    @Test
    fun officialArtTrackOutranksMusicVideoAndUnofficialUploads() {
        // Video types speak first: ATV / MUSIC_AUDIO is the released audio, OMV is the video.
        assertTrue(OfficialAudio.isArtTrackType("MUSIC_VIDEO_TYPE_ATV"))
        assertTrue(OfficialAudio.isArtTrackType("MUSIC_AUDIO"))
        assertFalse(OfficialAudio.isArtTrackType("MUSIC_VIDEO_TYPE_OMV"))
        assertTrue(OfficialAudio.isMusicVideoType("MUSIC_VIDEO_TYPE_OMV"))
        assertEquals(0, InnerTube.musicVideoRank("MUSIC_VIDEO_TYPE_ATV"))
        assertEquals(0, InnerTube.musicVideoRank("MUSIC_AUDIO"))
        assertEquals(1, InnerTube.musicVideoRank(null))
        assertEquals(2, InnerTube.musicVideoRank("MUSIC_VIDEO_TYPE_OMV"))

        // The bug fixed in v1.1.4: a general YouTube row carries its uploader in BOTH artist
        // and sourceChannel; handing that artist to isOfficialMusic made every upload the
        // artist's own channel (channelIsArtist compared the channel with itself).
        val random = Track(
            id = "aaaaaaaaaaa", title = "좋은 날", artist = "Random Uploads",
            sourceChannel = "Random Uploads", kind = TrackKind.VIDEO, durationSec = 230
        )
        assertFalse(OfficialAudio.isOfficialRecording(random))
        // A title that merely claims "Official Audio" is not a Topic / label upload: it
        // earns no ownedAudio bonus, so the real recording still ranks ahead of it.
        val claiming = random.copy(title = "좋은 날 (Official Audio)")
        assertFalse(OfficialAudio.ownedAudio(claiming.title, "Random Uploads", ""))
        val topic = Track(
            id = "bbbbbbbbbbb", title = "좋은 날", artist = "IU - Topic",
            sourceChannel = "IU - Topic", kind = TrackKind.VIDEO, durationSec = 230
        )
        assertTrue(OfficialAudio.isOfficialRecording(topic))
        val mv = Track(
            id = "ccccccccccc", title = "좋은 날 (Official Music Video)", artist = "IU",
            sourceChannel = "IU", kind = TrackKind.VIDEO, durationSec = 230
        )
        assertTrue(OfficialAudio.isOfficialRecording(mv))

        // Ranking by musicScore: Topic audio > official MV > unofficial re-upload.
        assertTrue(YouTubeSource.musicScore(topic) > YouTubeSource.musicScore(mv))
        assertTrue(YouTubeSource.musicScore(mv) > YouTubeSource.musicScore(random))
        assertTrue(YouTubeSource.musicScore(topic) > YouTubeSource.musicScore(claiming))

        // A YouTube Music catalogue row: ATV beats the OMV of the same song.
        val atv = Track(
            id = "ddddddddddd", title = "좋은 날", artist = "아이유", kind = TrackKind.MUSIC,
            durationSec = 230, videoType = "MUSIC_VIDEO_TYPE_ATV"
        )
        val omv = Track(
            id = "eeeeeeeeeee", title = "좋은 날", artist = "아이유", kind = TrackKind.MUSIC,
            durationSec = 230, videoType = "MUSIC_VIDEO_TYPE_OMV"
        )
        assertTrue(OfficialAudio.isArtTrackRow(atv))
        assertTrue(OfficialAudio.isMusicVideoRow(omv))
        assertEquals(0, OfficialAudio.sourceTierOf(atv, "", "아이유"))
        assertEquals(1, OfficialAudio.sourceTierOf(omv, "", "아이유"))
        assertTrue(ITunes.matchScore(atv, atv) > ITunes.matchScore(omv, omv))
        assertTrue(YouTubeSource.musicScore(atv) > YouTubeSource.musicScore(omv))

        // v1.1.4 regression: Korean syllables with final ㅎ (좋…, jongseong index 27) used to
        // crash the title shape used by every match score.
        assertTrue(OfficialAudio.romanize("좋은 날").startsWith("j"))

        // The matching pickers rank Art Tracks first and MVs never ahead of the audio.
        val source = source("data/OfficialSources.kt")
        assertTrue(source.contains("if (OfficialAudio.isArtTrackRow(track)) return true"))
        assertTrue(source.contains("OfficialAudio.playbackTier(row, channelOf(row), song.artist, song.title, song.durationSec)"))
        assertTrue(source.contains("OfficialAudio.isMusicVideoRow(row, song.title)"))
        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("if (OfficialAudio.isArtTrackRow(candidate)) score += 30"))
        assertTrue(itunes.contains("OfficialAudio.playbackTier(row, channelOf(row), song.artist, song.title, song.durationSec)"))
        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("val ranked = rows.sortedBy { musicVideoRank(it.videoType) }"))
        assertTrue(tube.contains("val audio = ranked.filter { musicVideoRank(it.videoType) < 2 }"))
        val yt = source("net/YouTubeSource.kt")
        assertTrue(yt.contains("val official = OfficialAudio.isOfficialMusic(track.title, channel, \"\", \"\")"))
        assertTrue(yt.contains("if (!official && !lyric)"))
        assertTrue(yt.contains("if (OfficialAudio.isArtTrackRow(track)) score += 60"))
        // v2.15.7 artist/length gates stay in place untouched.
        val official = source("net/OfficialAudio.kt")
        assertTrue(official.contains("fun contradictedBy(song: Track, candidate: Track): Boolean"))
        assertTrue(official.contains("if (farApart(songDurationSec, candidateDurationSec)) return true"))
        assertTrue(official.contains("val who = uploaderArtist(candidate)"))
        assertFalse(official.contains("score += 999"))
    }

    // ---- v1.1.5: playlist loading fix (ILLIT ON AIR) + lavender profile colour ----

    private fun testTrack(id: String, title: String = "t") = Track(id = id, title = title, artist = "a")

    private fun musicPlaylistRow(videoId: String, title: String, artist: String, duration: String = "3:05"): JSONObject {
        fun run(text: String) = JSONArray().put(JSONObject().put("text", text))
        fun column(text: String) = JSONObject().put(
            "musicResponsiveListItemFlexColumnRenderer",
            JSONObject().put("text", JSONObject().put("runs", run(text)))
        )
        return JSONObject()
            .put("flexColumns", JSONArray().put(column(title)).put(column(artist)))
            .put(
                "fixedColumns",
                JSONArray().put(
                    JSONObject().put(
                        "musicResponsiveListItemFixedColumnRenderer",
                        JSONObject().put("text", JSONObject().put("runs", run(duration)))
                    )
                )
            )
            .put("navigationEndpoint", JSONObject().put("watchEndpoint", JSONObject().put("videoId", videoId)))
            .put(
                "thumbnail",
                JSONObject().put(
                    "musicThumbnailRenderer",
                    JSONObject().put(
                        "thumbnail",
                        JSONObject().put(
                            "thumbnails",
                            JSONArray().put(
                                JSONObject()
                                    .put("url", "https://i.ytimg.com/vi/$videoId/hqdefault.jpg")
                                    .put("width", 480)
                                    .put("height", 360)
                            )
                        )
                    )
                )
            )
    }

    @Test
    fun playlistBrowseIdNeverDoublesTheVlPrefix() {
        assertEquals("VLPLabc123", InnerTube.playlistBrowseId("PLabc123"))
        assertEquals("VLPLabc123", InnerTube.playlistBrowseId("VLPLabc123"))
        assertEquals("VLPLabc123", InnerTube.playlistBrowseId("  VLPLabc123  "))
        assertEquals("PLabc123", InnerTube.plainPlaylistId("VLPLabc123"))
        assertEquals("PLabc123", InnerTube.plainPlaylistId("PLabc123"))
        assertFalse(InnerTube.playlistBrowseId("VLPLabc123").startsWith("VLVL"))
        assertEquals("", InnerTube.playlistBrowseId("  "))
        val tube = source("net/InnerTube.kt")
        // Both browse pages get the single-prefix id.
        assertTrue(tube.contains("fun playlistBrowseId(playlistId: String): String"))
        assertTrue(tube.contains("playlistId.trim().removePrefix(\"VL\").trim()"))
        assertTrue(tube.contains(".put(\"browseId\", playlistBrowseId(playlistId))"))
        assertFalse(tube.contains("\"VL\$playlistId\""))
    }

    @Test
    fun musicPlaylistParserReadsMusicResponsiveListItems() {
        // A www.youtube.com page: playlistVideoRenderer rows.
        val webRow = JSONObject()
            .put("videoId", "dQw4w9WgXcQ")
            .put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "첫 곡"))))
            .put("shortBylineText", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "아일릿"))))
            .put("lengthText", JSONObject().put("simpleText", "3:05"))
            .put("thumbnail", JSONObject().put("thumbnails", JSONArray().put(JSONObject().put("url", "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"))))
        val web = JSONObject().put("contents", JSONObject().put("items", JSONArray().put(JSONObject().put("playlistVideoRenderer", webRow))))
        val webRows = InnerTube.parseWebPlaylistPage(web)
        assertEquals(1, webRows.size)
        assertEquals("dQw4w9WgXcQ", webRows[0].id)
        assertEquals("첫 곡", webRows[0].title)
        assertEquals(185L, webRows[0].durationSec)

        // A music.youtube.com page: musicResponsiveListItemRenderer rows inside musicPlaylistShelfRenderer.
        val shelf = JSONObject().put(
            "musicPlaylistShelfRenderer",
            JSONObject().put(
                "contents",
                JSONArray()
                    .put(JSONObject().put("musicResponsiveListItemRenderer", musicPlaylistRow("dQw4w9WgXcQ", "첫 곡", "아일릿")))
                    .put(JSONObject().put("musicResponsiveListItemRenderer", musicPlaylistRow("9bZkp7q19f0", "둘째 곡", "아일릿", "4:12")))
                    .put(JSONObject().put("musicResponsiveListItemRenderer", musicPlaylistRow("dQw4w9WgXcQ", "중복", "아일릿")))
            )
        )
        // A header row outside the shelf (no shelf match) must not be mistaken for a song.
        val headerRow = JSONObject().put("musicResponsiveListItemRenderer", musicPlaylistRow("aaaaaaaaaaa", "머리말", "아일릿"))
        val music = JSONObject().put(
            "contents",
            JSONObject().put("items", JSONArray().put(headerRow).put(shelf))
        )
        val musicRows = InnerTube.parseMusicPlaylistPage(music)
        assertEquals(listOf("dQw4w9WgXcQ", "9bZkp7q19f0"), musicRows.map { it.id })
        assertEquals("첫 곡", musicRows[0].title)
        assertEquals("아일릿", musicRows[0].artist)
        assertEquals(185L, musicRows[0].durationSec)
        assertEquals(252L, musicRows[1].durationSec)
    }

    @Test
    fun playlistTracksFallsBackFromWebToMusicToTheExtractor() {
        runBlocking {
            // 1. Web page answers: the Music page and the extractor are never asked, and the
            //    VL prefix handed in is removed before the id reaches the sources.
            val calls = ArrayList<String>()
            val webRows = InnerTube.playlistTracksFrom(
                playlistId = "VLPLabc123",
                limit = 50,
                web = { calls += "web:$it"; listOf(testTrack("vid00000001")) },
                music = { calls += "music:$it"; listOf(testTrack("vid00000002")) },
                extractor = { calls += "extractor:$it"; listOf(testTrack("vid00000003")) }
            )
            assertEquals(listOf("web:PLabc123"), calls)
            assertEquals("vid00000001", webRows[0].id)

            // 2. The web page is empty (a public YouTube Music playlist such as ILLIT ON AIR):
            //    the Music browse page is tried with the plain id and its rows win.
            calls.clear()
            val musicRows = InnerTube.playlistTracksFrom(
                playlistId = "PLabc123",
                limit = 50,
                web = { calls += "web:$it"; emptyList() },
                music = { calls += "music:$it"; listOf(testTrack("vid00000002"), testTrack("vid00000004")) },
                extractor = { calls += "extractor:$it"; listOf(testTrack("vid00000003")) }
            )
            assertEquals(listOf("web:PLabc123", "music:PLabc123"), calls)
            assertEquals(listOf("vid00000002", "vid00000004"), musicRows.map { it.id })

            // 3. Both browse pages fail: the NewPipe / YouTubeSource extractor is the last try.
            calls.clear()
            val extracted = InnerTube.playlistTracksFrom(
                playlistId = "PLabc123",
                limit = 50,
                web = { calls += "web:$it"; throw IllegalStateException("InnerTube browse 400") },
                music = { calls += "music:$it"; emptyList() },
                extractor = { calls += "extractor:$it"; listOf(testTrack("vid00000003")) }
            )
            assertEquals(listOf("web:PLabc123", "music:PLabc123", "extractor:PLabc123"), calls)
            assertEquals("vid00000003", extracted[0].id)

            // 4. The limit is respected and a blank id asks nobody.
            calls.clear()
            val limited = InnerTube.playlistTracksFrom(
                playlistId = "PLabc123",
                limit = 1,
                web = { calls += "web:$it"; listOf(testTrack("vid00000001"), testTrack("vid00000002")) },
                music = { emptyList() },
                extractor = { emptyList() }
            )
            assertEquals(1, limited.size)
            calls.clear()
            val blank = InnerTube.playlistTracksFrom("  ", 50, { calls += "web"; emptyList() }, { calls += "music"; emptyList() }, { calls += "extractor"; emptyList() })
            assertTrue(blank.isEmpty())
            assertTrue(calls.isEmpty())
        }

        // The wiring: web -> music (musicPost browse, WEB_REMIX context) -> extractor.
        val tube = source("net/InnerTube.kt")
        val fn = tube.substringAfter("suspend fun playlistTracks(playlistId: String, limit: Int = 500): List<Track> =").substringBefore("private suspend fun playlistTracksWeb")
        assertTrue(fn.contains("web = { id -> playlistTracksWeb(id, limit) }"))
        assertTrue(fn.contains("music = { id -> playlistTracksMusic(id, limit) }"))
        assertTrue(fn.contains("YouTubeSource.playlist(\"https://www.youtube.com/playlist?list=\$id\").tracks"))
        val musicFn = tube.substringAfter("private suspend fun playlistTracksMusic(").substringBefore("private fun playlistVideoTrack")
        assertTrue(musicFn.contains("musicPost("))
        assertTrue(musicFn.contains("context(remixClient)"))
        assertTrue(musicFn.contains("parseMusicPlaylistPage(json)"))
        assertTrue(musicFn.contains("continuationToken(json)"))
        assertTrue(tube.contains("fun parseMusicPlaylistPage(json: JSONObject, limit: Int = Int.MAX_VALUE): List<Track>"))
        assertTrue(tube.contains("collect(json, \"musicResponsiveListItemRenderer\", items)"))
    }

    @Test
    fun publicPlaylistHeaderNamesTheUploaderInsteadOfMe() {
        val collection = source("ui/CollectionScreen.kt")
        // A public YouTube playlist (YtPlaylist / MusicBrowse) is not the listener's own list.
        assertTrue(collection.contains("val externalCreator = local == null && (route is Route.YtPlaylist || route is Route.MusicBrowse)"))
        assertTrue(collection.contains("?: \"YouTube\""))
        assertTrue(collection.contains("if (externalCreator) {"))
        // Its own local playlists keep the local profile row.
        assertTrue(collection.contains("} else if (ownerProfile != null) {"))
        assertTrue(collection.contains("ProfileAvatar(ownerProfile, size = 24.dp)"))
    }

    @Test
    fun oldLavenderProfileColourBecomesMintTeal() {
        val mint = Profiles.GRADIENTS[0]
        assertEquals("민트 틸", mint.name)
        assertEquals("#CCFBF1-#F0FDFA", mint.spec)
        assertEquals("#14B8A6", mint.accent)
        // v1.0.0-v1.1.3 saved the first profile as the old lavender pair (the main app's first
        // gradient); it now reads as the mint teal gradient - avatar, brush, ring and accent.
        val old = "#D9CDFF-#F8D8F2"
        assertEquals(mint.spec, Profiles.canonicalColor(old))
        assertEquals(mint.spec, Profiles.canonicalColor(old.lowercase()))
        assertEquals(mint.accent, Profiles.accentOf(old))
        assertEquals(mint.start to mint.end, Profiles.stopsOf(old))
        assertEquals(mint, Profiles.gradientOf(old))
        assertFalse(Profiles.canonicalColor(old).lowercase().contains("d9cdff"))
        // A single old violet still maps to the first shelf colour, the current palette stays.
        assertEquals(mint.spec, Profiles.canonicalColor("#7c3aed"))
        assertEquals("#C9E2FF-#E2F1FF", Profiles.canonicalColor("#C9E2FF-#E2F1FF"))
        assertEquals("#FFD4CB-#FFE9DA", Profiles.stopsOf("#FFD4CB-#FFE9DA").let { it.first + "-" + it.second })
    }


    // ---- v1.1.6: play requests, screen position, ghost bar --------------------

    @Test
    fun stalePlayGenerationCanNeverOverwriteANewerTrack() {
        // Track A is tapped: its lookup gets generation 1.
        val genA = PlayRequestGate.nextGeneration(PlayRequestGate.NO_REQUEST)
        assertEquals(1L, genA)
        // Track B is tapped while A is still resolving: B gets generation 2.
        val genB = PlayRequestGate.nextGeneration(genA)
        assertEquals(2L, genB)
        assertTrue(PlayRequestGate.accepts(genB, genB))
        // A's late answer carries generation 1: refused against the active generation 2.
        assertFalse(PlayRequestGate.accepts(genA, genB))
        assertFalse(PlayRequestGate.allows(genA, genB))
        assertFalse(PlayRequestGate.accepts(PlayRequestGate.NO_REQUEST, genB))
        // A fresh request (no tag) always applies, and a generation never stays 0.
        assertTrue(PlayRequestGate.allows(PlayRequestGate.NO_REQUEST, genB))
        assertEquals(1L, PlayRequestGate.nextGeneration(Long.MAX_VALUE))
        assertEquals(Long.MAX_VALUE, PlayRequestGate.nextGeneration(Long.MAX_VALUE - 1))

        // The pending state shows B; A's resolvePending cannot replace it.
        val trackA = testTrack("aaaaaaaaaaa", "하얀 그리움").copy(artist = "fromis_9", durationSec = 181)
        val trackB = testTrack("bbbbbbbbbbb", "Ling Ling").copy(artist = "검정치마", durationSec = 229)
        val pendingB = PlayRequestGate.Pending(genB, listOf(trackB), 0, "검색 결과", true, ListenSource.Search)
        val shown = PlayRequestGate.pendingState(PlayerState(current = trackA, positionMs = 120_000L), pendingB)
        assertEquals(trackB.id, shown.current?.id)
        assertEquals(0L, shown.positionMs)

        // Wired into the player and the screen:
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("fun showPending("))
        assertTrue(pm.contains("): Long {"))
        assertTrue(pm.contains("val generation = PlayRequestGate.nextGeneration(playGeneration)"))
        assertTrue(pm.contains("requestGeneration: Long = PlayRequestGate.NO_REQUEST"))
        assertTrue(pm.contains("if (!PlayRequestGate.allows(requestGeneration, playGeneration)) return"))
        assertTrue(pm.contains("fun resolvePending("))
        assertTrue(pm.contains("if (!PlayRequestGate.accepts(generation, playGeneration)) return false"))
        assertTrue(pm.contains("fun abandonPending("))
        assertTrue(pm.contains("fun isCurrentRequest(generation: Long)"))
        assertTrue(pm.contains("pendingJob?.cancel()"))
        val app = source("ui/App.kt")
        assertTrue(app.contains("resolveJobRef.getAndSet(null)?.cancel()"))
        assertTrue(app.contains("val generation = PlaybackManager.showPending("))
        assertTrue(app.contains("if (!PlaybackManager.isCurrentRequest(generation)) return@launch"))
        assertTrue(app.contains("PlaybackManager.resolvePending("))
        assertTrue(app.contains("PlaybackManager.abandonPending("))
        assertFalse(app.contains("playSeq"))
    }

    @Test
    fun pendingAndSwitchedTrackStartAtZeroWithTheirOwnDuration() {
        // The recording: Ling Ling paused at 0:13 (and 2:58) -> the screen flipped to
        // 하얀 그리움 with 0:13 / 3:01. Neither the old position nor the old length may survive.
        val ling = testTrack("bbbbbbbbbbb", "Ling Ling").copy(artist = "검정치마", durationSec = 229)
        val hayan = testTrack("ccccccccccc", "하얀 그리움").copy(artist = "fromis_9", durationSec = 181)
        val before = PlayerState(current = ling, positionMs = 258_000L, durationMs = 229_000L, playing = true)
        val pending = PlayRequestGate.Pending(1L, listOf(hayan), 0, "검색 결과", true, ListenSource.Search)
        val shown = PlayRequestGate.pendingState(before, pending)
        assertEquals("하얀 그리움", shown.current?.title)
        assertEquals(0L, shown.positionMs)
        assertEquals(181_000L, shown.durationMs)
        assertTrue(shown.buffering)
        assertTrue(shown.playing)
        assertFalse(shown.videoMode)
        // A real switch (play) resets the same way.
        val switched = PlayRequestGate.switchedState(before, listOf(hayan), 0, hayan, "검색 결과", video = false, playing = true)
        assertEquals(0L, switched.positionMs)
        assertEquals(181_000L, switched.durationMs)
        // A restore point is kept; a negative one is clamped.
        assertEquals(120_000L, PlayRequestGate.positionAfterSwitch(120_000L))
        assertEquals(0L, PlayRequestGate.positionAfterSwitch(-5L))
        // The clock reads the state's own 0:00 while the player still holds the old song.
        assertTrue(PlayRequestGate.useStatePosition("ccccccccccc", "bbbbbbbbbbb", true))
        assertTrue(PlayRequestGate.useStatePosition("ccccccccccc", "bbbbbbbbbbb", false))
        assertFalse(PlayRequestGate.useStatePosition("ccccccccccc", "ccccccccccc", false))

        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("PlayRequestGate.pendingState(_state.value, pending, video = video)"))
        assertTrue(pm.contains("PlayRequestGate.switchedState("))
        assertTrue(pm.contains("positionMs = PlayRequestGate.positionAfterSwitch(0L)"))
        assertTrue(pm.contains("PlayRequestGate.useStatePosition(st.current?.id, liveId"))
        assertTrue(pm.contains("durationMs = PlayRequestGate.durationAfterSwitch(track).takeIf { it > 0L }"))
        // A pending song is preserved when an event from the old song arrives.
        assertTrue(pm.contains("val pendingNow = activePending()"))
        assertTrue(pm.contains("if (pendingNow != null && id != pendingNow.trackId)"))
        assertTrue(pm.contains("if (activePending() != null) return\n            ensureAutoPlay(player)"))
        // The old song is paused the moment a pending song replaces it on screen.
        assertTrue(pm.contains("runCatching { controller?.pause() }"))
    }

    @Test
    fun playPauseActsOnTheSongOnScreenNotOnTheStalePlayerItem() {
        // g06 -> g08: screen shows 하얀 그리움 (pending), player still holds Ling Ling.
        assertEquals(
            PlayRequestGate.PlayDecision.RESUME_PENDING,
            PlayRequestGate.decidePlay("ccccccccccc", "bbbbbbbbbbb", pending = true)
        )
        // Displayed song differs from the loaded item without a pending flag: start the shown one.
        assertEquals(
            PlayRequestGate.PlayDecision.START_DISPLAYED,
            PlayRequestGate.decidePlay("ccccccccccc", "bbbbbbbbbbb", pending = false)
        )
        // The same song on screen and in the player: an ordinary play/pause.
        assertEquals(
            PlayRequestGate.PlayDecision.TOGGLE,
            PlayRequestGate.decidePlay("bbbbbbbbbbb", "bbbbbbbbbbb", pending = false)
        )
        // An empty (cold) player restores from the session as before.
        assertEquals(
            PlayRequestGate.PlayDecision.TOGGLE,
            PlayRequestGate.decidePlay("bbbbbbbbbbb", null, pending = false)
        )

        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("PlayRequestGate.decidePlay(shown?.id, liveId, pending != null)"))
        assertTrue(pm.contains("PlayRequestGate.PlayDecision.RESUME_PENDING ->"))
        assertTrue(pm.contains("PlayRequestGate.PlayDecision.START_DISPLAYED ->"))
        assertTrue(pm.contains("if (activePending() != null) {\n            toggle()\n            return\n        }"))
        assertTrue(pm.contains("if (activePending() != null) return"))
    }

    @Test
    fun miniPlayerIsSingleAndContentStopsAboveTheSystemNavBar() {
        val app = source("ui/App.kt")
        // One mini player (its definition + its one call) and one floating capsule.
        assertEquals(1, Regex("fun LiveMiniPlayer\\(").findAll(app).count())
        assertEquals(1, Regex("(?<!fun )LiveMiniPlayer\\(").findAll(app).count())
        assertEquals(1, Regex("fun FloatingNavBar\\(").findAll(app).count())
        assertEquals(1, Regex("(?<!fun )FloatingNavBar\\(").findAll(app).count())
        val miniBars = app.substringAfter("private fun miniPlayerBars()").substringBefore("private fun LiveTabletNowPlayingBar")
        assertTrue(miniBars.contains("PlaybackManager.state"))
        assertTrue(miniBars.contains(".distinctUntilChanged()"))
        val comps = source("ui/Components.kt")
        assertEquals(1, Regex("fun MiniPlayer\\(").findAll(comps).count())
        // f02's 하얀 그리움 "ghost bar" was the search result list (곡 20개 row) drawn under
        // the transparent 3-button navigation bar. The tab pages and detail pages now stop
        // above the system navigation bar; the floating capsule keeps its own inset.
        assertTrue(app.contains("Box(Modifier.fillMaxSize().navigationBarsPadding().graphicsLayer { alpha = underAlpha })"))
        assertTrue(app.contains("modifier = Modifier.fillMaxSize().navigationBarsPadding(),"))
        assertTrue(app.contains(".align(Alignment.BottomCenter)\n                    .navigationBarsPadding()"))
    }

    // ---- v1.1.6: search speed ------------------------------------------------

    @Test
    fun searchCacheNormalizesKeysAndExpiresAfterFiveMinutes() {
        assertEquals(SearchCache.TTL_MS, 5 * 60_000L)
        assertEquals(SearchCache.MAX_ENTRIES, 20)
        assertEquals("하얀 그리움", SearchCache.normalize("  하얀   그리움  "))
        val k = SearchCache.key("music", "itunes_match", "  하얀   그리움 ")
        assertEquals("MUSIC|ITUNES_MATCH|하얀 그리움", k)
        assertEquals(k, SearchCache.key("MUSIC", "ITUNES_MATCH", "하얀 그리움"))
        assertEquals(
            SearchCache.key("MUSIC", "ITUNES_MATCH", "IU good day"),
            SearchCache.key("MUSIC", "ITUNES_MATCH", "iu  Good   Day")
        )
        assertTrue(SearchCache.key("MUSIC", "ITUNES_MATCH", "a") != SearchCache.key("MUSIC", "YOUTUBE_MUSIC", "a"))
        assertTrue(SearchCache.key("MUSIC", "ITUNES_MATCH", "a") != SearchCache.key("PLAYLISTS", "ITUNES_MATCH", "a"))

        SearchCache.clear()
        val payload = SearchPayload(music = listOf(testTrack("aaaaaaaaaaa", "하얀 그리움")))
        val t0 = 1_000_000L
        SearchCache.put(k, payload, t0)
        assertTrue(SearchCache.get(k, t0 + 1_000L) === payload)
        // Still valid exactly at five minutes, gone one millisecond after.
        assertTrue(SearchCache.get(k, t0 + SearchCache.TTL_MS) === payload)
        assertNull(SearchCache.get(k, t0 + SearchCache.TTL_MS + 1))
        assertNull(SearchCache.get(k, t0 + 1_000L))

        // Bounded at 20 entries: the least recently used is dropped first.
        SearchCache.clear()
        for (i in 0 until 25) SearchCache.put("k$i", SearchPayload(), t0 + i)
        assertEquals(SearchCache.MAX_ENTRIES, SearchCache.size())
        assertNull(SearchCache.get("k0", t0 + 100L))
        assertNotNull(SearchCache.get("k24", t0 + 100L))
        SearchCache.clear()

        // Wired into the search (v1.1.7): the debounce is split (0 / 120 / 180ms) and the
        // jobs run through SearchScheduler, which cancels the previous search on each word.
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("private val SEARCH_DEBOUNCE_MS = SearchPipeline.API_DEBOUNCE_MS"))
        assertTrue(vm.contains("private val SEARCH_SUGGEST_DEBOUNCE_MS = SearchPipeline.SUGGEST_DEBOUNCE_MS"))
        assertTrue(vm.contains("SearchPipeline.debounceMs(surface)"))
        assertTrue(vm.contains("private val searchScheduler = SearchScheduler()"))
        assertTrue(vm.contains("searchScheduler.submit("))
        assertTrue(vm.contains("SearchCache.key(mode.name, method.name, q)"))
        assertTrue(vm.contains("SearchCache.get(cacheKey)?.let { cached ->"))
        assertTrue(vm.contains("SearchCache.put(cacheKey, payload)"))
        assertTrue(vm.contains("val artistsDeferred = async {"))
        assertTrue(vm.contains("private val SEARCH_MUSIC_TIMEOUT_MS = SearchPipeline.MUSIC_CATALOGUE_BUDGET_MS"))
        assertTrue(vm.contains("private val SEARCH_STORE_TIMEOUT_MS = 6_000L"))
        assertTrue(vm.contains("private val SEARCH_ARTIST_TIMEOUT_MS = 2_500L"))
        assertTrue(vm.contains("private val SEARCH_DEEZER_TIMEOUT_MS = 3_000L"))
        val artistsPos = vm.indexOf("val artistsDeferred = async {")
        val musicPos = vm.indexOf("withTimeoutOrNull(SEARCH_MUSIC_TIMEOUT_MS) { InnerTube.musicSearch(q) }")
        assertTrue(artistsPos in 0 until musicPos)
        assertTrue(vm.contains("// Progressive rendering: the primary answer is on screen now"))
        assertTrue(vm.contains("publishSearch(q, UiState.Ready(SearchPayload(music = early, forQuery = q)))"))
        assertFalse(vm.contains("withTimeout(15_000) { ITunes.search(q, 50) }"))
        assertFalse(vm.contains("withTimeout(15_000) { YouTubeSource.musicSearch(q) }"))
    }

    // ---- v1.1.6: LK sync keeps regular VeloMusic's YouTube playlists ---------

    // ---- v1.1.7: YouTube videos / Shorts / YouTube playlists are not synced in Lite -------

    private fun trackJson(t: Track): JSONObject = t.toJson()

    private fun videoTrack(id: String, title: String) =
        Track(id = id, title = title, artist = "Some Channel", kind = TrackKind.VIDEO, durationSec = 180)

    private fun shortTrack(id: String, title: String) =
        Track(id = id, title = title, artist = "Some Channel", kind = TrackKind.SHORT, durationSec = 45)

    @Test
    fun youtubeVideosShortsAndPlaylistsAreNeverSyncedOrKeptInLite() {
        // The cloud share regular VeloMusic wrote: music + YouTube videos + Shorts + mirrored
        // YouTube playlist + its own music playlists that hold a video row too.
        val music1 = testTrack("aaaaaaaaaaa", "하얀 그리움").copy(artist = "fromis_9", durationSec = 181)
        val music2 = testTrack("bbbbbbbbbbb", "Ling Ling").copy(artist = "검정치마", durationSec = 229)
        val music3 = testTrack("ccccccccccc", "Only").copy(artist = "이하이", durationSec = 240)
        val video = videoTrack("ddddddddddd", "Some YouTube Video")
        val short = shortTrack("eeeeeeeeeee", "A Short")
        val mirror = Playlist(
            id = "pl_yt_PL1234567", name = "YouTube 좋아요", tracks = listOf(music1, video),
            sourceId = "PL1234567890", createdAt = 1_000L, updatedAt = 2_000L
        )
        val reels = Playlist(
            id = "pl_reels", name = "Reels에서 가져옴", tracks = listOf(music2, video),
            createdAt = 1_500L, updatedAt = 1_600L
        )
        val pure = Playlist(
            id = "pl_pure", name = "Pure Audio에서 가져옴", tracks = listOf(music3),
            createdAt = 1_700L, updatedAt = 1_800L
        )
        val videoEvent = PlayEvent(
            id = "ev-video", trackId = video.id, title = video.title, artist = video.artist,
            thumbnail = null, startedAt = 5_000L, listenedMs = 30_000L, kind = TrackKind.VIDEO.name
        )
        val shortEvent = PlayEvent(
            id = "ev-short", trackId = short.id, title = short.title, artist = short.artist,
            thumbnail = null, startedAt = 4_000L, listenedMs = 20_000L, kind = TrackKind.SHORT.name
        )
        val musicEvent = PlayEvent(
            id = "ev-music", trackId = music1.id, title = music1.title, artist = music1.artist,
            thumbnail = null, startedAt = 6_000L, listenedMs = 181_000L
        )
        val share = JSONObject()
            .put("favorites", JSONArray().put(music1.toJson()).put(video.toJson()).put(short.toJson()))
            .put("playlists", JSONArray().put(mirror.toJson()).put(reels.toJson()).put(pure.toJson()))
            .put("events", JSONArray().put(videoEvent.toJson()).put(shortEvent.toJson()).put(musicEvent.toJson()))
            .put("queue", JSONArray().put(JSONObject().put("id", video.id).put("title", video.title)))
            .put("albums", JSONArray().put(SavedAlbum("TWICE|Summer Nights", "Summer Nights", "TWICE", null, listOf(music1, video), 1_000L).toJson()))
            .put("ytPlaylists", JSONArray().put(mirror.toJson()))
        val remote = JSONObject()
            .put("v", 3)
            .put("profiles", JSONArray().put(Profile("default", "기본", Profiles.PALETTE.first()).toJson()))
            .put("profileData", JSONObject().put("default", share))
            .put("ytPlaylists", JSONArray().put(mirror.toJson()))

        // Pull: Lite receives only the music. No YouTube video, Short, mirrored playlist, video
        // listen or the YouTube-only field comes in.
        val pulled = LiteSyncFilter.pullShare(SyncProfiles.dataFor(remote, "default"))
        assertNotNull(pulled)
        assertNull(pulled!!.optJSONArray("ytPlaylists"))
        val merged = SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(remote, "default"))
        assertEquals(listOf(music1.id), merged.favorites.map { it.id })
        assertTrue(merged.playlists.none { it.id == mirror.id })
        val gotReels = merged.playlists.first { it.id == reels.id }
        assertEquals("Reels에서 가져옴", gotReels.name)
        assertEquals(listOf(music2.id), gotReels.tracks.map { it.id })
        assertEquals(listOf(music3.id), merged.playlists.first { it.id == pure.id }.tracks.map { it.id })
        assertEquals(listOf("ev-music"), merged.playEvents.map { it.id })
        assertEquals(listOf(music1.id), merged.albums.first().tracks.map { it.id })
        // Lite has nowhere at all to hold the video/short rows or the mirrored playlist.
        assertTrue(merged.favorites.none { LiteSyncFilter.isYouTubeVideoRow(it) })
        assertTrue(merged.playlists.flatMap { it.tracks }.none { LiteSyncFilter.isYouTubeVideoRow(it) })
        assertTrue(merged.playEvents.none { LiteSyncFilter.isYouTubeVideoEvent(it) })
        assertTrue(merged.playlists.none { LiteSyncFilter.isYouTubePlaylist(it) })
        assertTrue(LiteSyncFilter.isYouTubeVideoRow(video))
        assertTrue(LiteSyncFilter.isYouTubeVideoRow(short))
        assertTrue(LiteSyncFilter.isYouTubePlaylist(mirror))
        assertFalse(LiteSyncFilter.isYouTubeVideoRow(music1))
        assertFalse(LiteSyncFilter.isYouTubePlaylist(reels))
        assertTrue(LiteSyncFilter.isYouTubeVideoEvent(videoEvent))
        assertTrue(LiteSyncFilter.isYouTubeVideoEvent(shortEvent))
        assertFalse(LiteSyncFilter.isYouTubeVideoEvent(musicEvent))

        // Local migration: a library an earlier Lite build stored with YouTube rows and
        // mirrored playlists is cleaned (and cleaning again changes nothing).
        val dirty = LibraryState(
            favorites = listOf(music1, video, short),
            recent = listOf(video, music2),
            playlists = listOf(mirror, reels.copy(tracks = listOf(music2, video)), pure),
            playEvents = listOf(videoEvent, musicEvent),
            albums = listOf(SavedAlbum("A|B", "B", "A", null, listOf(video, music1), 1L)),
            downloads = emptyList()
        )
        val cleaned = LiteSyncFilter.clean(dirty)
        assertEquals(listOf(music1.id), cleaned.favorites.map { it.id })
        assertEquals(listOf(music2.id), cleaned.recent.map { it.id })
        assertEquals(listOf(reels.id, pure.id), cleaned.playlists.map { it.id })
        assertEquals(listOf(music2.id), cleaned.playlists.first().tracks.map { it.id })
        assertEquals(listOf("ev-music"), cleaned.playEvents.map { it.id })
        assertEquals(listOf(music1.id), cleaned.albums.first().tracks.map { it.id })
        assertEquals(cleaned, LiteSyncFilter.clean(cleaned))
        // A sync with nothing to pull (remote null) still cleans the local library.
        assertEquals(cleaned, SyncMerge.merge(dirty, null))

        // Wired into the sync, the local store and the screens.
        val sync = source("data/VeloSync.kt")
        assertTrue(sync.contains("val local = LiteSyncFilter.clean(localState)"))
        assertTrue(sync.contains("val pulled = LiteSyncFilter.pullShare(remote) ?: return local"))
        assertTrue(sync.contains("return LiteSyncFilter.clean(mergeMusic(local, pulled))"))
        val profiles = source("data/SyncProfiles.kt")
        assertTrue(profiles.contains("val cleanState = LiteSyncFilter.clean(state)"))
        assertTrue(profiles.contains("LiteSyncFilter.musicOnly(queue)"))
        assertTrue(profiles.contains("val mergedShare = LiteSyncFilter.mergeIntoCloud(previousShare, mine, wipeMusic)"))
        val store = source("data/LibraryStore.kt")
        assertTrue(store.contains("val cleaned = LiteSyncFilter.clean(fromDisk)"))
        assertTrue(store.contains("replay = earlyOps.isNotEmpty() || cleaned != fromDisk"))
        assertTrue(store.contains("val cleaned = LiteSyncFilter.clean(next)"))
        val addYt = store.substringAfter("fun syncYouTubePlaylist(").substringBefore("/** How many playlists")
        assertTrue(addYt.contains("return 0"))
        assertFalse(addYt.contains("playlists + playlist"))
        val vm = source("MainViewModel.kt")
        val loadYt = vm.substringAfter("fun loadYouTubeLibrary(").substringBefore("/**\n     * Copies every playlist")
        assertTrue(loadYt.contains("_ytLibrary.value = UiState.Idle"))
        assertFalse(loadYt.contains("syncYouTubePlaylist"))
        val library = source("ui/LibraryScreen.kt")
        assertFalse(library.contains("youtubePlaylistShelf"))
        assertFalse(library.contains("유튜브 플레이리스트"))
        assertFalse(library.contains("SavedYouTubePlaylistRow"))
        assertFalse(library.contains("youtubeAccountSection"))
    }

    @Test
    fun litePushPreservesRegularVeloMusicYoutubeCloudData() {
        val music1 = testTrack("aaaaaaaaaaa", "하얀 그리움").copy(artist = "fromis_9", durationSec = 181)
        val music2 = testTrack("bbbbbbbbbbb", "Ling Ling").copy(artist = "검정치마", durationSec = 229)
        val music3 = testTrack("ccccccccccc", "Only").copy(artist = "이하이", durationSec = 240)
        val music4 = testTrack("fffffffffff", "새 노래").copy(artist = "아이유", durationSec = 210)
        val video = videoTrack("ddddddddddd", "Some YouTube Video")
        val short = shortTrack("eeeeeeeeeee", "A Short")
        val mirror = Playlist(
            id = "pl_yt_PL1234567", name = "YouTube 좋아요", tracks = listOf(music1, video),
            sourceId = "PL1234567890", createdAt = 1_000L, updatedAt = 2_000L
        )
        val reels = Playlist(
            id = "pl_reels", name = "Reels에서 가져옴", tracks = listOf(music2), createdAt = 1_500L, updatedAt = 1_600L
        )
        val cloudReels = reels.copy(tracks = listOf(music2, video), updatedAt = 1_400L)
        val cloudEvent = PlayEvent("ev-video", video.id, video.title, video.artist, null, 5_000L, 30_000L, kind = TrackKind.VIDEO.name)
        val cloudMusicEvent = PlayEvent("ev-music", music1.id, music1.title, music1.artist, null, 6_000L, 181_000L)
        val liteEvent = PlayEvent("ev-lite", music3.id, music3.title, music3.artist, null, 7_000L, 240_000L)
        val cloudAlbum = SavedAlbum("TWICE|Summer Nights", "Summer Nights", "TWICE", null, listOf(music1, video), 1_000L)
        val cloudShare = JSONObject()
            .put("favorites", JSONArray().put(music1.toJson()).put(video.toJson()).put(short.toJson()))
            .put("playlists", JSONArray().put(mirror.toJson()).put(cloudReels.toJson()))
            .put("events", JSONArray().put(cloudEvent.toJson()).put(cloudMusicEvent.toJson()))
            .put("albums", JSONArray().put(cloudAlbum.toJson()))
            .put("ytPlaylists", JSONArray().put(mirror.toJson()))
            .put("youtubeShorts", JSONArray().put(short.id))
            .put("studioField", "keep")
            .put("savedAt", 100L)
        val cloud = JSONObject()
            .put("v", 3)
            .put("profiles", JSONArray().put(Profile("default", "기본", Profiles.PALETTE.first()).toJson()))
            .put("profileData", JSONObject().put("default", cloudShare))
            .put("ytPlaylists", JSONArray().put(mirror.toJson()))
            .put("savedAt", 100L)
            .put("studioTop", "keep-top")

        // What Lite has after a sync: music only, with its own new song/playlist/listen.
        val liteState = LibraryState(
            favorites = listOf(music1, music4),
            playlists = listOf(mirror, reels.copy(tracks = listOf(music2, music3, video)), Playlist("pl_pure", "Pure Audio에서 가져옴", listOf(music4), 1_700L, updatedAt = 1_800L)),
            playEvents = listOf(cloudMusicEvent, liteEvent, cloudEvent),
            albums = listOf(cloudAlbum)
        )
        val payload = SyncProfiles.toPayload(
            roster = listOf(Profile("default", "기본", Profiles.PALETTE.first())),
            activeId = "default",
            state = liteState,
            taste = null,
            device = "Android",
            queue = listOf(music4, video),
            queueTitle = "재생",
            blocks = Blocklist(),
            previous = cloud,
            now = 5_000L
        )
        val share = payload.getJSONObject("profileData").getJSONObject("default")
        // 1. Regular VeloMusic's YouTube originals in the cloud are untouched.
        assertEquals(1, share.getJSONArray("ytPlaylists").length())
        assertEquals("keep", share.getString("studioField"))
        assertEquals(short.id, share.getJSONArray("youtubeShorts").getString(0))
        assertEquals(1, payload.getJSONArray("ytPlaylists").length())
        assertEquals("keep-top", payload.getString("studioTop"))
        // 2. Mirrored YouTube playlist is still in the cloud, with its rows.
        val cloudPlaylists = share.getJSONArray("playlists")
        fun playlistsOf(arr: JSONArray): List<Playlist> =
            (0 until arr.length()).map { Playlist.fromJson(arr.getJSONObject(it)) }
        val listed = playlistsOf(cloudPlaylists)
        val keptMirror = listed.first { it.id == mirror.id }
        assertEquals(listOf(music1.id, video.id), keptMirror.tracks.map { it.id })
        assertEquals("PL1234567890", keptMirror.sourceId)
        // 3. Own music playlists merged: video rows already in the cloud stay, Lite's new songs added.
        val mergedReels = listed.first { it.id == reels.id }
        assertEquals(listOf(music2.id, video.id, music3.id), mergedReels.tracks.map { it.id })
        assertEquals("Reels에서 가져옴", mergedReels.name)
        assertTrue(listed.any { it.id == "pl_pure" && it.name == "Pure Audio에서 가져옴" && it.tracks.map { t -> t.id } == listOf(music4.id) })
        // A playlist the cloud had that Lite does not know survives too.
        // 4. Favorites: cloud's video/short rows preserved, Lite's likes added.
        val favs = (0 until share.getJSONArray("favorites").length()).map { Track.fromJson(share.getJSONArray("favorites").getJSONObject(it)) }
        assertTrue(favs.any { it.id == video.id })
        assertTrue(favs.any { it.id == short.id })
        assertTrue(favs.any { it.id == music4.id })
        assertTrue(favs.any { it.id == music1.id })
        // 5. Listens: the cloud's video listen is kept, Lite's listens are added.
        val events = (0 until share.getJSONArray("events").length()).map { share.getJSONArray("events").getJSONObject(it).getString("id") }
        assertTrue(events.contains("ev-video"))
        assertTrue(events.contains("ev-lite"))
        assertTrue(events.contains("ev-music"))
        // 6. Albums: the cloud's album keeps its video row; Lite's rows are unioned.
        val albumTracks = Track.fromJson(share.getJSONArray("albums").getJSONObject(0).getJSONArray("tracks").getJSONObject(1)).id
        assertTrue(share.getJSONArray("albums").getJSONObject(0).getJSONArray("tracks").let { arr ->
            (0 until arr.length()).any { arr.getJSONObject(it).getString("id") == video.id }
        })
        assertNotNull(albumTracks)
        // 7. The live queue Lite wrote holds music only (the video row in its queue is dropped).
        val queue = share.getJSONArray("queue")
        assertEquals(1, queue.length())
        assertEquals(music4.id, queue.getJSONObject(0).getString("id"))
        // 8. The top level carries the same merged share (regular VeloMusic reads top-level).
        val topPlaylists = playlistsOf(payload.getJSONArray("playlists"))
        assertTrue(topPlaylists.any { it.id == mirror.id })
        assertTrue(topPlaylists.any { it.id == "pl_pure" })
        // 9. What a *Lite* device reads back from the pushed document is music only, again.
        val rePulled = LiteSyncFilter.pullShare(share)!!
        val rePlaylists = playlistsOf(rePulled.getJSONArray("playlists"))
        assertTrue(rePlaylists.none { it.id == mirror.id })
        assertTrue(rePlaylists.flatMap { it.tracks }.none { it.id == video.id })
        val reFavs = (0 until rePulled.getJSONArray("favorites").length()).map { rePulled.getJSONArray("favorites").getJSONObject(it).getString("id") }
        assertFalse(reFavs.contains(video.id))
        assertFalse(reFavs.contains(short.id))
        assertTrue(reFavs.contains(music4.id))

        // 10. Erase-library write: Lite's music lists are emptied but the cloud's YouTube
        // originals (videos, Shorts, mirrored playlists, video listens) are still preserved.
        val wiped = SyncProfiles.toPayload(
            listOf(Profile("default", "기본", Profiles.PALETTE.first())),
            "default",
            LibraryState(),
            null,
            "Android",
            emptyList(), "", Blocklist(), cloud, now = 6_000L, wipeMusic = true
        ).getJSONObject("profileData").getJSONObject("default")
        assertEquals(1, wiped.getJSONArray("ytPlaylists").length())
        val wipedFavs = (0 until wiped.getJSONArray("favorites").length()).map { wiped.getJSONArray("favorites").getJSONObject(it).getString("id") }
        assertEquals(listOf(video.id, short.id), wipedFavs)
        val wipedPlaylists = playlistsOf(wiped.getJSONArray("playlists"))
        assertTrue(wipedPlaylists.any { it.id == mirror.id })
        val wipedReels = wipedPlaylists.first { it.id == reels.id }
        assertEquals(listOf(video.id), wipedReels.tracks.map { it.id })
        val wipedEvents = (0 until wiped.getJSONArray("events").length()).map { wiped.getJSONArray("events").getJSONObject(it).getString("id") }
        assertEquals(listOf("ev-video"), wipedEvents)
    }

    @Test
    fun midSongEndIsTreatedAsCutStreamAndRecovered() {
        // v1.1.7: "노래가 안 끝났는데도 다음 노래로 넘어가" - more than 10 seconds still to play
        // when the player reports the end is a cut stream (dropped googlevideo connection or a
        // range boundary taken as EOF), not an ending.
        assertEquals(10_000L, EarlyStop.MIN_REMAINING_MS)
        assertTrue(EarlyStop.cutShort(60_000L, 200_000L))     // 140s left
        assertTrue(EarlyStop.cutShort(188_000L, 200_000L))    // 12s left > 10s
        assertFalse(EarlyStop.cutShort(191_000L, 200_000L))   // 9s left: the real ending
        assertFalse(EarlyStop.cutShort(196_000L, 200_000L))   // 4s left
        assertTrue(EarlyStop.cutShort(0L, 200_000L))          // ended before it played
        assertFalse(EarlyStop.cutShort(60_000L, 0L))
        assertFalse(EarlyStop.cutShort(60_000L, androidx.media3.common.C.TIME_UNSET))
        // Short clips keep the small near-end margin (not the 10s rule).
        assertFalse(EarlyStop.cutShort(22_000L, 25_000L))     // 3s left of a 25s clip
        assertTrue(EarlyStop.cutShort(15_000L, 25_000L))      // 10s left of a 25s clip

        // The chunked reader resumes a cut connection at the current byte, up to 3 times,
        // and throws (player retry keeps the position) rather than returning EOF.
        assertEquals(3, ChunkedStream.MAX_RESUMES)
        assertTrue(ChunkedStream.canResume(500_000L, 2_500_000L, 0))
        assertTrue(ChunkedStream.canResume(500_000L, 2_500_000L, 2))
        assertFalse(ChunkedStream.canResume(500_000L, 2_500_000L, 3))
        assertFalse(ChunkedStream.canResume(2_500_000L, 2_500_000L, 0))
        assertEquals(500_000L..1_548_575L, ChunkedStream.resumeRange(500_000L, 2_500_000L))
        val reader = source("player/ChunkedStreamDataSource.kt")
        assertTrue(reader.contains("ChunkedStream.canResume(position, totalLength, resumes)"))
        assertTrue(reader.contains("resumes++"))
        assertTrue(reader.contains("throw IOException(\"스트림이 중간에 끊겼습니다"))
        assertTrue(reader.contains("if (position >= totalLength) {"))

        // The player restarts the same position with a fresh url/cache (up to 3 times)
        // instead of advancing to the next song.
        val pm = source("player/PlaybackManager.kt")
        val earlyBlock = pm.substringAfter("val at = runCatching { player.currentPosition }.getOrDefault(0L)").substringBefore("_state.value = _state.value.copy(playing = false)\n                // The queue reached its end.")
        assertTrue(earlyBlock.contains("val endedEarly = EarlyStop.cutShort(at, total)"))
        assertTrue(earlyBlock.contains("if (PlaybackErrors.shouldRetry(attempt))"))
        assertTrue(earlyBlock.contains("performAggressiveCacheClear(itemId, PlaybackErrors.Kind.EXPIRED_URL)"))
        assertTrue(earlyBlock.contains("p.seekTo(at)"))
        assertTrue(earlyBlock.contains("p.prepare()"))
        assertTrue(earlyBlock.contains("p.play()"))
        assertTrue(earlyBlock.contains("mainHandler.postDelayed("))
        assertTrue(earlyBlock.contains("errorRetries[itemId] = PlaybackErrors.nextAttempt(attempt)"))
    }

    @Test
    fun playNextInsertsRightAfterCurrentAndNextPlaysIt() {
        val a = testTrack("aaaaaaaaaaa", "Ling Ling").copy(durationSec = 229)
        val b = testTrack("bbbbbbbbbbb", "다음 곡")
        val c = testTrack("ccccccccccc", "그 다음 곡")
        val x = testTrack("xxxxxxxxxxx", "하얀 그리움").copy(artist = "fromis_9", durationSec = 181)

        // A new song goes directly behind the one that is playing.
        val plan = QueueNext.plan(listOf(a, b, c), a.id, 0, x)
        assertTrue(plan is QueueNext.Action.Insert)
        val insert = plan as QueueNext.Action.Insert
        assertEquals(listOf(a.id, x.id, b.id, c.id), insert.queue.map { it.id })
        assertEquals(1, insert.row)
        assertEquals(1, insert.playerIndex)

        // The Next key follows the pinned song wherever the timeline puts it (shuffle too).
        val live = insert.queue.map { it.id }
        assertEquals(1, QueueNext.pinnedIndex(live, 0, x.id))
        assertEquals(2, QueueNext.pinnedIndex(listOf(x.id, b.id, a.id, c.id), 0, a.id))
        assertNull(QueueNext.pinnedIndex(live, 1, x.id)) // already playing
        assertNull(QueueNext.pinnedIndex(live, 0, "zzzzzzzzzzz"))

        // A song already right behind stays there and is pinned.
        assertTrue(QueueNext.plan(listOf(a, b, c), a.id, 0, b) is QueueNext.Action.AlreadyNext)
        // A song further down is moved right behind the current one.
        val moved = QueueNext.plan(listOf(a, b, c), a.id, 0, c) as QueueNext.Action.Move
        assertEquals(listOf(a.id, c.id, b.id), moved.queue.map { it.id })
        assertEquals(1, moved.to)
        assertEquals(2, moved.playerFrom)
        assertEquals(1, moved.playerTo)
        // A song above the current row also lands right after it.
        val fromAbove = QueueNext.plan(listOf(x, a, b), a.id, 1, x) as QueueNext.Action.Move
        assertEquals(listOf(a.id, x.id, b.id), fromAbove.queue.map { it.id })
        assertEquals(listOf(0, 1), listOf(fromAbove.playerFrom, fromAbove.playerTo))
        // A row the player cannot open yet (catalogue row) does not shift the timeline index.
        val pendingRow = testTrack("itunes:1", "미해결").copy(match = "미해결")
        val ins2 = QueueNext.plan(listOf(a, pendingRow, b), a.id, 0, x) as QueueNext.Action.Insert
        assertEquals(listOf(a.id, x.id, pendingRow.id, b.id), ins2.queue.map { it.id })
        assertEquals(1, ins2.playerIndex)
        // Such a catalogue row is resolved first instead of being refused.
        assertEquals(QueueNext.Action.NotPlayable, QueueNext.plan(listOf(a, b), a.id, 0, pendingRow))
        assertEquals(QueueNext.Action.AlreadyPlaying, QueueNext.plan(listOf(a, b), a.id, 0, a))
        // With nothing playing yet the song is the first row and is started right away.
        val first = QueueNext.plan(emptyList(), null, 0, x) as QueueNext.Action.Insert
        assertEquals(listOf(x.id), first.queue.map { it.id })
        assertEquals(0, first.row)

        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("QueueNext.plan(st.queue, st.current?.id, st.index, track)"))
        assertTrue(pm.contains("QueueNext.Action.NotPlayable ->"))
        assertTrue(pm.contains("QueueNext.pinnedIndex(ids, c.currentMediaItemIndex, pin)"))
        assertTrue(pm.contains("pinnedNextId = track.id"))
        assertTrue(pm.contains("c.addMediaItem(position, buildItem(track, video = st.videoMode && !track.isLocal))"))
        assertTrue(pm.contains("prefetchAround(action.queue,"))
        assertTrue(pm.contains("play(ctx, listOf(track), 0, \"\", source = ListenSource.Other)"))
        assertTrue(pm.contains("val pin = pinnedNextId"))
        assertTrue(pm.contains("reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO"))
        assertTrue(source("ui/App.kt").contains("SheetAction(VeloIcons.Next, \"다음 순서로 재생\", Velo.Text) {\n                    PlaybackManager.playNext(track)"))
    }

    /** Minimal 8-bit RGB/RGBA PNG decoder (java.util.zip only - the unit-test JVM has no java.desktop). */
    private fun pngPixels(file: File): IntArray {
        val bytes = file.readBytes()
        fun intAt(i: Int): Int =
            ((bytes[i].toInt() and 0xFF) shl 24) or ((bytes[i + 1].toInt() and 0xFF) shl 16) or
                ((bytes[i + 2].toInt() and 0xFF) shl 8) or (bytes[i + 3].toInt() and 0xFF)
        var pos = 8
        var w = 0
        var h = 0
        var colorType = 6
        var bitDepth = 8
        val idat = java.io.ByteArrayOutputStream()
        while (pos + 8 <= bytes.size) {
            val len = intAt(pos)
            val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
            val data = pos + 8
            if (type == "IHDR") {
                w = intAt(data)
                h = intAt(data + 4)
                bitDepth = bytes[data + 8].toInt() and 0xFF
                colorType = bytes[data + 9].toInt() and 0xFF
            } else if (type == "IDAT") {
                idat.write(bytes, data, len)
            } else if (type == "IEND") break
            pos = data + len + 4
        }
        require(bitDepth == 8 && (colorType == 6 || colorType == 2)) { "unsupported png: ${file.name}" }
        val bpp = if (colorType == 6) 4 else 3
        val total = (w * bpp + 1) * h
        val inflated = ByteArray(total)
        val inflater = java.util.zip.Inflater()
        inflater.setInput(idat.toByteArray())
        var got = 0
        while (got < total) {
            val n = inflater.inflate(inflated, got, total - got)
            if (n <= 0) break
            got += n
        }
        val out = IntArray(w * h)
        val stride = w * bpp
        val prev = ByteArray(stride)
        val cur = ByteArray(stride)
        var p = 0
        for (y in 0 until h) {
            val filter = inflated[p++].toInt() and 0xFF
            for (x in 0 until stride) {
                val raw = inflated[p++].toInt() and 0xFF
                val a = if (x >= bpp) cur[x - bpp].toInt() and 0xFF else 0
                val b = prev[x].toInt() and 0xFF
                val c = if (x >= bpp) prev[x - bpp].toInt() and 0xFF else 0
                val v = when (filter) {
                    0 -> raw
                    1 -> raw + a
                    2 -> raw + b
                    3 -> raw + ((a + b) / 2)
                    4 -> {
                        val pp = a + b - c
                        val pa = kotlin.math.abs(pp - a)
                        val pb = kotlin.math.abs(pp - b)
                        val pc = kotlin.math.abs(pp - c)
                        raw + if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
                    }
                    else -> 0
                } and 0xFF
                cur[x] = v.toByte()
            }
            for (x in 0 until w) {
                val r = cur[x * bpp].toInt() and 0xFF
                val g = cur[x * bpp + 1].toInt() and 0xFF
                val bl = cur[x * bpp + 2].toInt() and 0xFF
                val al = if (bpp == 4) cur[x * bpp + 3].toInt() and 0xFF else 255
                out[y * w + x] = (al shl 24) or (r shl 16) or (g shl 8) or bl
            }
            System.arraycopy(cur, 0, prev, 0, stride)
        }
        return out
    }

    // ---- v1.1.7: Mochy pipeline, search speed, Korea (no VPN), What Is Love ------------

    @Test
    fun chunkedStreamReadsGoogleVideoInOneMebibyteRanges() {
        // 1 MiB chunks, only for googlevideo urls whose length is known from `clen`.
        assertEquals(1024L * 1024L, ChunkedStream.CHUNK_LENGTH)
        val url = "https://rr1---sn-a5mekn7s.googlevideo.com/videoplayback?id=1&itag=139&clen=2500000&mime=audio%2Fmp4"
        assertTrue(ChunkedStream.isGoogleVideo(url))
        assertTrue(ChunkedStream.isGoogleVideo("https://googlevideo.com/x"))
        assertFalse(ChunkedStream.isGoogleVideo("https://i.ytimg.com/vi/abc/hqdefault.jpg"))
        assertFalse(ChunkedStream.isGoogleVideo("https://notgooglevideo.com.evil.example/x"))
        assertEquals(2_500_000L, ChunkedStream.clenOf(url))
        assertEquals(0L, ChunkedStream.clenOf("https://rr1.googlevideo.com/videoplayback?itag=139"))
        assertEquals(2_500_000L, ChunkedStream.knownLength(url))
        assertEquals(0L, ChunkedStream.knownLength("https://example.com/a.mp3?clen=100"))
        // A confirmed length from the resolver is accepted too, and wins over clen.
        assertEquals(4_000_000L, ChunkedStream.knownLength(url, confirmed = 4_000_000L))
        // Qualifies only when the length is known and the position is inside the file.
        assertTrue(ChunkedStream.qualifies(url, 0L))
        assertTrue(ChunkedStream.qualifies(url, 2_500_000L))
        assertFalse(ChunkedStream.qualifies(url, 2_500_001L))
        assertFalse(ChunkedStream.qualifies("https://example.com/song.m4a", 0L))

        // The ranges: 1 MiB each, the last one clamped to the final byte (no 416 past the end).
        assertEquals(0L..1_048_575L, ChunkedStream.rangeFor(0L, 2_500_000L))
        assertEquals(1_048_576L..2_097_151L, ChunkedStream.rangeFor(1_048_576L, 2_500_000L))
        assertEquals(2_097_152L..2_499_999L, ChunkedStream.rangeFor(2_097_152L, 2_500_000L))
        assertEquals(LongRange.EMPTY, ChunkedStream.rangeFor(2_500_000L, 2_500_000L))
        assertEquals(LongRange.EMPTY, ChunkedStream.rangeFor(0L, 0L))
        assertEquals(3, ChunkedStream.chunkCount(2_500_000L))
        assertEquals(1, ChunkedStream.chunkCount(100L))
        assertEquals(0, ChunkedStream.chunkCount(0L))
        assertEquals(1_048_576L, ChunkedStream.nextChunkLength(0L, 2_500_000L, 2_500_000L))
        assertEquals(402_848L, ChunkedStream.nextChunkLength(2_097_152L, 2_500_000L, 2_500_000L))
        assertEquals(100L, ChunkedStream.nextChunkLength(0L, 2_500_000L, 100L))
        assertEquals(500L, ChunkedStream.remainingBytes(2_499_500L, -1L, 2_500_000L))
        assertEquals(300L, ChunkedStream.remainingBytes(2_499_700L, 300L, 2_500_000L))
        assertEquals(0L, ChunkedStream.remainingBytes(2_500_000L, -1L, 2_500_000L))

        // Wired: the stream data source asks the chunked reader first and keeps the pass-through
        // fallback for unknown lengths; the reader opens the next chunk at a boundary.
        val ds = source("player/VeloDataSource.kt")
        assertTrue(ds.contains("if (ChunkedStream.qualifies(url, spec.position)) {"))
        assertTrue(ds.contains("val reader = ChunkedStreamDataSource(spec, total) { newHttpSource(userAgent) }"))
        assertTrue(ds.contains("val http = newHttpSource(userAgent)"))
        val reader = source("player/ChunkedStreamDataSource.kt")
        assertTrue(reader.contains("class ChunkedStreamDataSource("))
        assertTrue(reader.contains("val child = rootSpec.buildUpon().setPosition(start).setLength(len).build()"))
        assertTrue(reader.contains("// A range boundary is not the end of the stream: ask for the next 1 MiB"))
        assertTrue(reader.contains("openChunk()"))
    }

    @Test
    fun cacheIntegrityDropsMixedItagsAndTruncatedEntries() {
        // Different itag (Wi-Fi best vs mobile light) is never read under the same key.
        assertEquals(
            CacheIntegrity.Verdict.STALE_ITAG,
            CacheIntegrity.judge(recordedItag = 139, currentItag = 141, recordedLength = 0L, currentLength = 0L, cachedBytes = 500_000L, completed = false)
        )
        // Same itag but another file length is another stream too.
        assertEquals(
            CacheIntegrity.Verdict.STALE_LENGTH,
            CacheIntegrity.judge(139, 139, recordedLength = 2_000_000L, currentLength = 2_400_000L, cachedBytes = 400_000L, completed = false)
        )
        // A completed entry with fewer bytes on disk was cut short -> drop it.
        assertEquals(
            CacheIntegrity.Verdict.TRUNCATED,
            CacheIntegrity.judge(139, 139, 2_000_000L, 2_000_000L, cachedBytes = 1_200_000L, completed = true)
        )
        // A partial (not completed) entry of the same stream is a normal cache-in-progress.
        assertEquals(
            CacheIntegrity.Verdict.OK,
            CacheIntegrity.judge(139, 139, 2_000_000L, 2_000_000L, cachedBytes = 1_200_000L, completed = false)
        )
        assertEquals(CacheIntegrity.Verdict.OK, CacheIntegrity.judge(0, 139, 0L, 2_000_000L, 0L, false))
        assertTrue(CacheIntegrity.holdsWhole(2_000_000L, 2_000_000L))
        assertFalse(CacheIntegrity.holdsWhole(2_000_000L, 1_999_999L))
        assertTrue(CacheIntegrity.isTruncated(2_000_000L, 1_000_000L, completed = true))
        assertFalse(CacheIntegrity.isTruncated(2_000_000L, 2_000_000L, completed = true))
        assertTrue(CacheIntegrity.shouldDrop(CacheIntegrity.Verdict.STALE_ITAG))
        assertFalse(CacheIntegrity.shouldDrop(CacheIntegrity.Verdict.OK))

        // Ledger fields with defaults keep the old entries readable; the guard is wired into open.
        val blank = CachePolicy.Entry("aaaaaaaaaaa", CachePolicy.Origin.AUTO, prefetchedAt = 1L)
        assertEquals(0, blank.itag)
        assertEquals(0L, blank.contentLength)
        assertFalse(blank.completed)
        val smart = source("player/SmartCache.kt")
        assertTrue(smart.contains(".put(\"itag\", e.itag)"))
        assertTrue(smart.contains(".put(\"contentLength\", e.contentLength)"))
        assertTrue(smart.contains(".put(\"completed\", e.completed)"))
        assertTrue(smart.contains("itag = o.optInt(\"itag\")"))
        assertTrue(smart.contains("fun noteStream("))
        assertTrue(smart.contains("CacheIntegrity.judge("))
        assertTrue(smart.contains("fun markCompletedIfWhole("))
        val ds = source("player/VeloDataSource.kt")
        assertTrue(ds.contains("val verdict = SmartCache.noteStream(context, target.videoId, target.itag, target.contentLength)"))
        assertTrue(ds.contains("PlaybackCache.removeKey(context, CachePolicy.keyOf(target.videoId))"))
        val cache = source("player/PlaybackCache.kt")
        assertTrue(cache.contains("VeloDataSourceFactory(context.applicationContext)"))
        assertTrue(cache.contains("fun dropCachedBytes(context: Context, videoId: String)"))
        assertTrue(cache.contains("SmartCache.markCompletedIfWhole(app, videoId)"))
    }

    @Test
    fun playbackErrorsClassifyAndRetryUpToThreeTimes() {
        assertEquals(3, PlaybackErrors.MAX_RETRY_PER_SONG)
        assertEquals(1000L, PlaybackErrors.RETRY_DELAY_MS)
        assertEquals(PlaybackErrors.Kind.RANGE_NOT_SATISFIABLE, PlaybackErrors.classify(416))
        assertEquals(PlaybackErrors.Kind.EXPIRED_URL, PlaybackErrors.classify(403))
        assertEquals(PlaybackErrors.Kind.EXPIRED_URL, PlaybackErrors.classify(410))
        assertEquals(PlaybackErrors.Kind.OTHER, PlaybackErrors.classify(500))
        assertTrue(PlaybackErrors.retryable(PlaybackErrors.Kind.RANGE_NOT_SATISFIABLE))
        assertTrue(PlaybackErrors.retryable(PlaybackErrors.Kind.EXPIRED_URL))
        assertFalse(PlaybackErrors.retryable(PlaybackErrors.Kind.OTHER))
        assertTrue(PlaybackErrors.shouldRetry(0))
        assertTrue(PlaybackErrors.shouldRetry(2))
        assertFalse(PlaybackErrors.shouldRetry(3))
        assertEquals(1, PlaybackErrors.nextAttempt(0))
        assertEquals(3, PlaybackErrors.nextAttempt(2))
        assertTrue(PlaybackErrors.clearsCache(PlaybackErrors.Kind.RANGE_NOT_SATISFIABLE))
        assertFalse(PlaybackErrors.clearsCache(PlaybackErrors.Kind.EXPIRED_URL))
        assertTrue(PlaybackErrors.forcesNewUrl(PlaybackErrors.Kind.EXPIRED_URL))
        // The cause chain's own messages are read too (wrapped IOExceptions).
        assertEquals(PlaybackErrors.Kind.RANGE_NOT_SATISFIABLE, PlaybackErrors.classify(RuntimeException("HTTP 416 Range Not Satisfiable")))
        assertEquals(PlaybackErrors.Kind.EXPIRED_URL, PlaybackErrors.classify(RuntimeException("스트림 요청이 거부되었습니다 (HTTP 403)")))

        // Wired into the error recovery: 3 attempts with a 1s pause, the cache clear before each.
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("val kind = PlaybackErrors.classify(error)"))
        assertTrue(pm.contains("PlaybackErrors.shouldRetry(attempt)"))
        assertTrue(pm.contains("errorRetries[id!!] = PlaybackErrors.nextAttempt(attempt)"))
        assertTrue(pm.contains("performAggressiveCacheClear(id, kind)"))
        assertTrue(pm.contains("PlaybackErrors.RETRY_DELAY_MS"))
        assertTrue(pm.contains("PlaybackCache.dropCachedBytes(ctx, videoId)"))
        assertTrue(pm.contains("SmartCache.forget(ctx, videoId)"))
        assertTrue(pm.contains("StreamResolver.invalidate(videoId)"))
        // 416 also drops the cached bytes and re-resolves inside the data source.
        val ds = source("player/VeloDataSource.kt")
        assertTrue(ds.contains("val rangeError = e.responseCode == 416"))
        assertTrue(ds.contains("PlaybackCache.removeKey(ctx, CachePolicy.keyOf(videoId))"))
    }

    @Test
    fun searchDebounceSplitStaleGuardAndViewStateMapWork() {
        // 0ms local / 120ms suggestion / 180ms external API (was one 220ms).
        assertEquals(0L, SearchPipeline.LOCAL_DEBOUNCE_MS)
        assertEquals(120L, SearchPipeline.SUGGEST_DEBOUNCE_MS)
        assertEquals(180L, SearchPipeline.API_DEBOUNCE_MS)
        assertEquals(0L, SearchPipeline.debounceMs(SearchPipeline.Surface.LOCAL))
        assertEquals(120L, SearchPipeline.debounceMs(SearchPipeline.Surface.SUGGEST))
        assertEquals(180L, SearchPipeline.debounceMs(SearchPipeline.Surface.API))
        assertEquals(SearchPipeline.Surface.API, SearchPipeline.surfaceFor(SearchMode.MUSIC, submitted = true))
        assertEquals(SearchPipeline.Surface.SUGGEST, SearchPipeline.surfaceFor(SearchMode.MUSIC, submitted = false))
        assertEquals(SearchPipeline.Surface.API, SearchPipeline.surfaceFor(SearchMode.LYRICS, submitted = false))

        // Stale UI guard: a payload for an older word may not overwrite the newer screen.
        val forIu = SearchPayload(music = listOf(testTrack("aaaaaaaaaaa", "좋은 날")), forQuery = "IU")
        val forIua = forIu.copy(forQuery = "IUA")
        assertTrue(SearchGuard.isCurrent("IU", " IU "))
        assertFalse(SearchGuard.isCurrent("IU", "IUA"))
        assertTrue(SearchGuard.gate(UiState.Ready(forIua), "IUA") is UiState.Ready)
        assertEquals(UiState.Loading, SearchGuard.gate(UiState.Ready(forIu), "IUA"))
        assertEquals(UiState.Loading, SearchGuard.gate(UiState.Loading, "IUA"))
        assertEquals(UiState.Failed("x"), SearchGuard.gate(UiState.Failed("x"), "IUA"))

        // Tab/query view state memory: instant restore of the answer and its scroll row.
        SearchViewStates.clear()
        val payload = SearchPayload(music = listOf(testTrack("bbbbbbbbbbb", "하얀 그리움")), forQuery = "하얀 그리움")
        SearchViewStates.put("MUSIC", "ITUNES_MATCH", "하얀 그리움", payload, scrollIndex = 5, now = 1_000L)
        val back = SearchViewStates.get("MUSIC", "ITUNES_MATCH", "  하얀   그리움 ")
        assertNotNull(back)
        assertEquals("하얀 그리움", back!!.payload.forQuery)
        assertEquals(5, back.scrollIndex)
        SearchViewStates.rememberScroll("MUSIC", "ITUNES_MATCH", "하얀 그리움", 9)
        assertEquals(9, SearchViewStates.scrollFor("MUSIC", "ITUNES_MATCH", "하얀 그리움"))
        assertNull(SearchViewStates.get("PLAYLISTS", "ITUNES_MATCH", "하얀 그리움"))
        // Bounded at 24 entries (least recently used first).
        for (i in 0 until 30) SearchViewStates.put("MUSIC", "ITUNES_MATCH", "q$i", SearchPayload(forQuery = "q$i"))
        assertEquals(SearchViewStates.MAX_ENTRIES, SearchViewStates.size())
        SearchViewStates.clear()

        // Wired: the view model checks the memory before the cache and the network, and the
        // screen gates on forQuery and restores the scroll row.
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("SearchViewStates.get(mode.name, method.name, q)?.let { remembered ->"))
        assertTrue(vm.contains("SearchViewStates.put(mode.name, method.name, q, payload)"))
        assertTrue(vm.contains("if (!SearchGuard.isCurrent(query, _query.value)) return"))
        assertTrue(vm.contains("fun savedSearchScroll(query: String): Int ="))
        val search = source("ui/SearchScreen.kt")
        assertTrue(search.contains("com.velomusic.app.SearchGuard.gate(rawState, query)"))
        assertTrue(search.contains("listState.scrollToItem(saved)"))
        assertTrue(search.contains("vm.rememberSearchScroll(it)"))
    }

    @Test
    fun consecutiveSearchesStayFastAndConsistent() {
        // 1st -> 2nd -> 3rd search each finish in their own budget: the scheduler cancels the
        // previous job, nothing accumulates between searches, and an older answer arriving
        // late is dropped instead of overwriting the newer one.
        kotlinx.coroutines.runBlocking {
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
            try {
                val scheduler = SearchScheduler()
                val delivered = java.util.concurrent.CopyOnWriteArrayList<String>()
                suspend fun timed(query: String, latencyMs: Long, debounceMs: Long = 0L): Long {
                    val done = kotlinx.coroutines.CompletableDeferred<Unit>()
                    val started = System.nanoTime()
                    scheduler.submit(
                        scope, query, debounceMs,
                        search = { kotlinx.coroutines.delay(latencyMs); query.uppercase() },
                        onResult = { delivered.add(it); done.complete(Unit) }
                    )
                    kotlinx.coroutines.withTimeout(3_000L) { done.await() }
                    return (System.nanoTime() - started) / 1_000_000L
                }
                val first = timed("눈", 40L)
                val second = timed("IU 좋은 날", 40L)
                val third = timed("What Is Love", 40L)
                assertEquals(listOf("눈", "IU 좋은 날", "WHAT IS LOVE"), delivered)
                assertTrue("1st search took ${first}ms", first < 900L)
                assertTrue("2nd search took ${second}ms", second < 900L)
                assertTrue("3rd search took ${third}ms", third < 900L)
                // The same three again (a warm cache / breaker path must not be slower either).
                delivered.clear()
                val again1 = timed("눈", 30L)
                val again2 = timed("IU 좋은 날", 30L)
                val again3 = timed("What Is Love", 30L)
                assertEquals(listOf("눈", "IU 좋은 날", "WHAT IS LOVE"), delivered)
                assertTrue(again1 < 900L && again2 < 900L && again3 < 900L)

                // A new word cancels the request still running for the older word.
                delivered.clear()
                scheduler.submit(
                    scope, "slow", 0L,
                    search = { kotlinx.coroutines.delay(500L); "SLOW" },
                    onResult = { delivered.add(it) }
                )
                kotlinx.coroutines.delay(30L)
                val fastDone = kotlinx.coroutines.CompletableDeferred<Unit>()
                val fastStart = System.nanoTime()
                scheduler.submit(
                    scope, "fast", 0L,
                    search = { kotlinx.coroutines.delay(20L); "FAST" },
                    onResult = { delivered.add(it); fastDone.complete(Unit) }
                )
                kotlinx.coroutines.withTimeout(1_000L) { fastDone.await() }
                val fastMs = (System.nanoTime() - fastStart) / 1_000_000L
                kotlinx.coroutines.delay(600L)
                assertEquals(listOf("FAST"), delivered)
                assertTrue("cancelled search answered in ${fastMs}ms", fastMs < 400L)

                // The debounce is honoured (120ms suggestion) and a cancelled one never runs.
                delivered.clear()
                scheduler.submit(scope, "drop", 0L, search = { kotlinx.coroutines.delay(200L); "DROP" }, onResult = { delivered.add(it) })
                scheduler.submit(scope, "kept", 120L, search = { "KEPT" }, onResult = { delivered.add(it) })
                kotlinx.coroutines.delay(350L)
                assertEquals(listOf("KEPT"), delivered)
                assertFalse(scheduler.isCurrent(0L))
                assertEquals("kept", scheduler.latestQuery)
            } finally {
                scope.cancel()
            }
        }
        // Wired: each new word cancels the previous search AND its background match/localise
        // jobs, and the first search takes the same path as the tenth.
        val vm = source("MainViewModel.kt")
        val schedule = vm.substringAfter("private fun scheduleSearch(").substringBefore("private suspend fun musicSearch(")
        assertTrue(schedule.contains("matchJob?.cancel()"))
        assertTrue(schedule.contains("localizeSearchJob?.cancel()"))
        assertTrue(schedule.contains("searchScheduler.submit("))
        assertFalse(schedule.contains("SEARCH_MUSIC_RETRY_TIMEOUT_MS"))
        assertTrue(vm.contains(".take(SearchPipeline.MATCH_TOP)"))
        assertTrue(vm.contains(".chunked(SearchPipeline.MATCH_CONCURRENCY)"))
    }

    @Test
    fun koreaSearchUsesItunesAndWwwYoutubeFirstWithoutVpn() {
        // YouTube Music is restricted in Korea: iTunes and www.youtube.com are the primaries,
        // music.youtube.com only an optional extra behind a short budget and a breaker.
        val vm = source("MainViewModel.kt")
        val music = vm.substringAfter("private suspend fun musicSearch(").substringBefore("The one order and filter every music answer")
        val storePos = music.indexOf("val storeDeferred = async")
        val webPos = music.indexOf("val webDeferred = async")
        val musicPos = music.indexOf("val musicDeferred = async")
        val storeAwait = music.indexOf("val store = storeDeferred.await()")
        val webAwait = music.indexOf("val webRows = webDeferred.await()")
        val musicAwait = music.indexOf("val musicRows = musicDeferred.await()")
        assertTrue("iTunes store request", storePos in 0 until musicPos)
        assertTrue("www.youtube.com request", webPos in 0 until musicPos)
        assertTrue("primary answers awaited before the optional YouTube Music", storeAwait in 0 until musicAwait)
        assertTrue(webAwait in 0 until musicAwait)
        assertTrue(music.contains("withTimeout(SEARCH_WEB_TIMEOUT_MS) { InnerTube.webSearch(q, limit = 30) }"))
        assertTrue(music.contains("if (!InnerTube.musicAllowed()) emptyList()"))
        assertTrue(music.contains("withTimeoutOrNull(SEARCH_MUSIC_TIMEOUT_MS) { InnerTube.musicSearch(q) }"))
        // v1.1.9 final design: official store rows are the list; www.youtube.com only supplies
        // each store row's playable video id in memory. Fan uploads never join the list.
        assertTrue(music.contains("val base = CatalogueMerge.matchStoreRows(fromStore, webRows)"))
        assertTrue(music.contains("val pool = webRows + musicRows + extra"))
        assertTrue(music.contains("val completed = CatalogueMerge.matchStoreRows(base, pool)"))
        assertFalse("webExtras must not add YouTube rows to the list", music.contains("webExtras("))
        assertFalse("no YouTube mergeCatalogue into the visible list", music.contains("mergeCatalogue("))
        assertFalse(music.contains("CatalogueMerge.webCatalogue(q, webRows, fromStore)"))
        // Deezer is the second official store, before the YouTube fallback (both 0 only).
        val elsePart = music.substringAfter("} else {", "")
        val deezerAt = music.indexOf("com.velomusic.app.net.Deezer.search(q, 25)")
        val lastMusicAwait = music.lastIndexOf("val musicRows = musicDeferred.await()")
        assertTrue("Deezer before the YouTube fallback", deezerAt > 0 && lastMusicAwait > deezerAt)
        assertTrue(music.contains("val fallback = musicRows.ifEmpty { webFallback }"))
        assertTrue(music.contains("withTimeout(SEARCH_WEB_TIMEOUT_MS) { InnerTube.webSearch(phrase, limit = 12) }"))
        assertFalse(vm.contains("musicProxy"))
        assertEquals(1_200L, SearchPipeline.MUSIC_CATALOGUE_BUDGET_MS)

        // The breaker: one failed/timed-out YouTube Music call opens it for 10 minutes, and
        // musicSearch answers empty at once while it is open (no wait, no retry storm).
        InnerTube.clearMusicBreaker()
        val t0 = 1_000_000L
        try {
            assertTrue(InnerTube.musicAllowed(t0))
            InnerTube.noteMusicFailure(t0)
            assertFalse(InnerTube.musicAllowed(t0 + 1L))
            assertFalse(InnerTube.musicAllowed(t0 + InnerTube.MUSIC_COOLDOWN_MS - 1L))
            assertTrue(InnerTube.musicAllowed(t0 + InnerTube.MUSIC_COOLDOWN_MS))
            InnerTube.noteMusicSuccess()
            assertTrue(InnerTube.musicAllowed(t0 + 2L))
        } finally {
            InnerTube.clearMusicBreaker()
        }
        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("if (!musicAllowed()) return@withContext emptyList()"))
        assertTrue(tube.contains("noteMusicFailure()"))
        assertTrue(tube.contains("const val MUSIC_COOLDOWN_MS = 10L * 60 * 1000"))
        // officialSongSearch asks www.youtube.com first and gives YouTube Music a short budget.
        val official = tube.substringAfter("suspend fun officialSongSearch(").substringBefore("const val MUSIC_SEARCH_BUDGET_MS")
        assertTrue(official.indexOf("webSearch(q, limit = limit * 2)") in 0 until official.indexOf("musicSearch(q, SONGS)"))
        assertTrue(tube.contains("withTimeoutOrNull(MUSIC_SEARCH_BUDGET_MS) { musicSearch(q, SONGS) }"))
        assertEquals(1_200L, InnerTube.MUSIC_SEARCH_BUDGET_MS)
        // Korean region/language parameters stay on every client and the headers Korean.
        assertTrue(tube.contains(".put(\"hl\", \"ko\")"))
        assertTrue(tube.contains(".put(\"gl\", \"KR\")"))
        assertTrue(tube.contains("c.put(\"hl\", \"ko\")"))
        assertTrue(source("net/Http.kt").contains("builder.header(ACCEPT_LANGUAGE, \"ko-KR,ko;q=0.9,en;q=0.7\")"))
        // iTunes answers from a Korean address: KR then US storefront, lang=ko_kr.
        val itunesUrl = ITunes.searchUrl("What Is Love?", 25)
        assertTrue(itunesUrl.startsWith("https://itunes.apple.com/search?term="))
        assertTrue(itunesUrl.contains("country=KR"))
        assertTrue(itunesUrl.contains("lang=ko_kr"))
        assertTrue(itunesUrl.contains("%3F"))
        // Requests are cancellable coroutine calls now, so a replaced search closes its socket;
        // the shared client's per-host ceiling is raised so a burst is not queued.
        val http = source("net/Http.kt")
        assertTrue(http.contains("suspend fun getSuspend("))
        assertTrue(http.contains("suspend fun postJsonSuspend("))
        assertTrue(http.contains("invokeOnCancellation"))
        assertTrue(http.contains("maxRequestsPerHost = 16"))
        assertTrue(tube.contains("private fun postBlocking("))
        assertTrue(tube.contains("Http.postJsonSuspend(url, body.toString()"))
        assertTrue(source("net/ITunes.kt").contains("Http.getSuspend(searchUrl(term, limit, country))"))
        assertTrue(source("net/ITunes.kt").contains("withTimeoutOrNull(MATCH_PHRASE_TIMEOUT_MS) { find(phrase) }"))
    }

    @Test
    fun searchFillsSongsMissingFromTheStoreWithWwwYoutube() {
        // A song the store does not carry is added from the www.youtube.com answer, and a store
        // row gets its official upload id in memory (no second request).
        val song = Track(
            id = "itunes:1449079161", title = "What Is Love?", artist = "TWICE", album = "Summer Nights",
            durationSec = 228, kind = TrackKind.MUSIC, match = "What Is Love? TWICE"
        )
        val store = listOf(song)
        val web = listOf(
            Track(id = "i0p1bmr0EmE", title = "TWICE \"What is Love?\" M/V", artist = "JYP Entertainment", sourceChannel = "JYP Entertainment", kind = TrackKind.VIDEO, durationSec = 224),
            Track(id = "WhHEQ-W3x5Y", title = "TWICE \"What is Love?\" Dance Video", artist = "TWICE", sourceChannel = "TWICE", kind = TrackKind.VIDEO, durationSec = 216),
            Track(id = "KWZ-ytC9Uyk", title = "TWICE (트와이스) - What is Love? [MP3 Audio] [5th Mini Album]", artist = "Music On Top Channel", sourceChannel = "Music On Top Channel", kind = TrackKind.VIDEO, durationSec = 211)
        )
        val matched = CatalogueMerge.matchStoreRows(store, web)
        assertEquals(1, matched.size)
        assertEquals("i0p1bmr0EmE", matched[0].id)
        assertFalse(matched[0].needsMatch)
        // Another song only YouTube carries is added for the typed words (not the same song,
        // not a dance/unofficial upload): an Art Track by another artist of the same name.
        val other = Track(id = "zzzzzzzzzzz", title = "What Is Love? (Unreleased)", artist = "Another Artist - Topic", sourceChannel = "Another Artist - Topic", kind = TrackKind.VIDEO, durationSec = 200)
        val extras = CatalogueMerge.webExtras("what is love", store, web + other)
        assertTrue(extras.none { it.id == "WhHEQ-W3x5Y" })   // dance video is not a song row
        assertTrue(extras.none { it.id == "KWZ-ytC9Uyk" })   // random re-upload is contradicted
        assertTrue(extras.none { it.id == "i0p1bmr0EmE" })   // already the store's song (TWICE + title)
        assertTrue(extras.any { it.id == "zzzzzzzzzzz" })    // a new song the store lacks is added
        // An unrelated title never joins the page.
        val unrelated = Track(id = "yyyyyyyyyyy", title = "Other Song", artist = "TWICE - Topic", sourceChannel = "TWICE - Topic", kind = TrackKind.VIDEO, durationSec = 200)
        assertTrue(CatalogueMerge.webExtras("what is love", store, listOf(unrelated)).isEmpty())
        // A one-syllable Korean query ("눈") keeps the songs only YouTube has.
        val eyeStore = listOf(Track(id = "itunes:1", title = "눈", artist = "아이유", durationSec = 200, kind = TrackKind.MUSIC))
        val eyeWeb = listOf(
            Track(id = "aaaaaaaaaab", title = "눈 (Prod. by 기리보이)", artist = "다른가수 - Topic", sourceChannel = "다른가수 - Topic", kind = TrackKind.VIDEO, durationSec = 190),
            Track(id = "aaaaaaaaaac", title = "IU - 눈 Official Audio", artist = "IU - Topic", sourceChannel = "IU - Topic", kind = TrackKind.VIDEO, durationSec = 200)
        )
        val eyeExtras = CatalogueMerge.webExtras("눈", eyeStore, eyeWeb)
        assertTrue(eyeExtras.any { it.id == "aaaaaaaaaab" })
        assertTrue(eyeExtras.none { it.id == "aaaaaaaaaac" })

        // Question marks and punctuation are normalised the same way everywhere.
        assertEquals("what is love", ITunes.normalize("What Is Love?"))
        assertEquals("what is love", ITunes.normalize("  “What   Is Love?” "))
        assertEquals("what is love", com.velomusic.app.data.SongIdentity.rawTitleKey("What Is Love?"))
        assertEquals("what is love", com.velomusic.app.data.SongIdentity.rawTitleKey("What Is Love"))
        assertTrue(source("net/ITunes.kt").contains("itunes.apple.com/search"))
    }

    // ---- v1.1.8: Korean song search, www.youtube.com WEB_REMIX, lyric videos over M/V ----

    private fun fixtureText(name: String): String =
        File(app, "src/test/resources/fixtures/$name").readText()

    private fun webRowsFromFixture(name: String): List<Track> {
        val arr = JSONObject(fixtureText(name)).getJSONArray("videos")
        val out = ArrayList<Track>()
        for (i in 0 until arr.length()) InnerTube.videoRendererTrack(arr.getJSONObject(i))?.let { out.add(it) }
        return out
    }

    private fun remixRowsFromFixture(name: String): List<Track> {
        val root = JSONObject(fixtureText(name))
        val arr = root.getJSONArray("items")
        for (i in 0 until arr.length()) {
            assertNotNull("remix row $i parsed", InnerTube.musicItemToTrack(arr.getJSONObject(i)))
        }
        // Wrap the items the way the search answer carries them
        // (contents → sectionListRenderer → contents[] → musicResponsiveListItemRenderer).
        val items = JSONArray()
        for (i in 0 until arr.length()) items.put(JSONObject().put("musicResponsiveListItemRenderer", arr.getJSONObject(i)))
        val wrapped = JSONObject().put("contents", JSONObject().put("sectionListRenderer", JSONObject().put("contents", items)))
        return InnerTube.parseMusicSearch(wrapped, root.optString("query"))
    }

    /** The live iTunes US answer for "눈" (KR storefront answers 0 rows), 2026-12-24. */
    private fun itunesUsRowsForNun(): List<Track> = listOf(
        Track(id = "itunes:1", title = "SNOW (feat. Lee Moon Sae)", artist = "Zion.T", durationSec = 240, kind = TrackKind.MUSIC),
        Track(id = "itunes:2", title = "Snow", artist = "Lil tachi & HOTCHKISS", durationSec = 205, kind = TrackKind.MUSIC),
        Track(id = "itunes:3", title = "Winter", artist = "SE SO NEON", durationSec = 232, kind = TrackKind.MUSIC),
        Track(id = "itunes:4", title = "I Will Go To You Like the First Snow", artist = "Ailee", durationSec = 229, kind = TrackKind.MUSIC),
        Track(id = "itunes:5", title = "EYE (feat. BIG Naughty & JUSTHIS)", artist = "DON MALIK", durationSec = 234, kind = TrackKind.MUSIC),
        Track(id = "itunes:6", title = "The First Snow", artist = "EXO", durationSec = 207, kind = TrackKind.MUSIC),
        Track(id = "itunes:7", title = "Snow", artist = "SURL", durationSec = 274, kind = TrackKind.MUSIC)
    )

    /** The live iTunes US answer for "거리에서" (KR storefront answers 0 rows), 2026-12-24. */
    private fun itunesUsRowsForGeori(): List<Track> = listOf(
        Track(id = "itunes:11", title = "거리에서", artist = "Sung Si Kyung", durationSec = 279, kind = TrackKind.MUSIC),
        Track(id = "itunes:12", title = "On the street (feat. ASH ISLAND)", artist = "Leellamarz", durationSec = 209, kind = TrackKind.MUSIC),
        Track(id = "itunes:13", title = "거리에서 (2012 Remastered)", artist = "Kim Kwang Seok", durationSec = 345, kind = TrackKind.MUSIC),
        Track(id = "itunes:14", title = "On the Street", artist = "Zoo", durationSec = 297, kind = TrackKind.MUSIC),
        Track(id = "itunes:15", title = "거리에서", artist = "Yoon Jong Shin", durationSec = 378, kind = TrackKind.MUSIC)
    )

    @Test
    fun musicHostsAsksWwwYoutubeFirstAndTheBreakerOpensOnlyWhenBothFail() {
        assertEquals(listOf("www.youtube.com", "music.youtube.com"), InnerTube.musicHosts())
        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("fun musicHosts(): List<String> = listOf(\"www.youtube.com\", \"music.youtube.com\")"))
        val post = tube.substringAfter("private suspend fun musicPost(").substringBefore("const val MUSIC_COOLDOWN_MS")
        assertTrue(post.contains("for (host in musicHosts())"))
        assertTrue(post.contains("return post(host, path, body, remixHeaders, Http.USER_AGENT, withAuth = auth)"))
        assertTrue(post.contains("throw last ?: IllegalStateException(\"YouTube Music 요청에 실패했습니다\")"))
        // The music search records a failure only when musicPost threw (both hosts failed);
        // a success from www.youtube.com closes the breaker at once.
        val search = tube.substringAfter("suspend fun musicSearch(").substringBefore("internal fun parseMusicSearch(")
        assertTrue(search.contains("musicPost(\"search\", body).also { noteMusicSuccess() }"))
        assertTrue(search.contains("noteMusicFailure()"))
        assertTrue(search.contains("if (!musicAllowed()) return@withContext emptyList()"))
        InnerTube.clearMusicBreaker()
        val t0 = 5_000_000L
        try {
            InnerTube.noteMusicFailure(t0)
            assertFalse(InnerTube.musicAllowed(t0 + 1L))
            assertTrue(InnerTube.musicAllowed(t0 + InnerTube.MUSIC_COOLDOWN_MS))
            InnerTube.noteMusicSuccess()
            assertTrue(InnerTube.musicAllowed(t0 + 2L))
        } finally {
            InnerTube.clearMusicBreaker()
        }
    }

    @Test
    fun webRemixJsonForNunAndGeoriParsesEveryKoreanSong() {
        // Live www.youtube.com WEB_REMIX SONGS answer for "눈" (hl=ko, gl=KR): 25 rows.
        val nun = remixRowsFromFixture("webremix_nun.json")
        assertEquals(25, nun.size)
        assertEquals("m4L0_kwPpso", nun[0].id)
        assertTrue(nun[0].title.startsWith("눈 (Feat. 이문세)"))
        assertTrue(nun[0].artist.contains("자이언티"))
        assertEquals("MUSIC_VIDEO_TYPE_ATV", nun[0].videoType)
        assertEquals(240L, nun[0].durationSec)
        val nunIds = nun.map { it.id }
        assertTrue("-ZZ90fD86ok" in nunIds)   // 눈 (Prod. by 기리보이) 강현준·김호진
        assertTrue("Q8a1Im3LIQo" in nunIds)   // 눈이 오잖아 (feat. 헤이즈) 이무진
        assertTrue("h0b4nw7NDhA" in nunIds)   // 첫 눈 The First Snow EXO
        // OfficialAudio.isStage does not drop the official catalog rows for the query "눈".
        assertTrue(nun.none { OfficialAudio.isStage(it.title, it.artist, "눈") })
        assertTrue(nun.all { it.durationSec > 0L })

        // Live www.youtube.com WEB_REMIX SONGS answer for "거리에서": 20 rows.
        val geori = remixRowsFromFixture("webremix_geori.json")
        assertEquals(20, geori.size)
        val byId = geori.associateBy { it.id }
        assertTrue(byId["oPVxdNe1hrk"]!!.title.startsWith("거리에서 (feat. ASH ISLAND)"))
        assertTrue(byId["oPVxdNe1hrk"]!!.artist.contains("Leellamarz"))
        assertEquals("거리에서", byId["mLwfuskNDOo"]!!.title)
        assertTrue(byId["mLwfuskNDOo"]!!.artist.contains("성시경"))
        assertEquals("거리에서", byId["8K8Zn8g3-Kc"]!!.title)
        assertTrue(byId["8K8Zn8g3-Kc"]!!.artist.contains("김광석"))
    }

    @Test
    fun koreanSearchLiftsTheCatalogueSongsAboveFiftyItunesUsRows() {
        assertEquals(20, com.velomusic.app.data.SearchFill.MAX_EXACT_HEAD)
        assertEquals(30, com.velomusic.app.data.SearchFill.MAX_CATALOGUE_ROWS)

        // "눈": the WEB_REMIX answer (www.youtube.com) against the iTunes US rows.
        val nunStore = itunesUsRowsForNun()
        val nunMerge = com.velomusic.app.data.SearchFill.mergeCatalogue(
            "눈",
            store = nunStore,
            catalogue = remixRowsFromFixture("webremix_nun.json")
        )
        assertEquals("m4L0_kwPpso", nunMerge[0].id)   // 눈 (Feat. 이문세) - 자이언티
        assertEquals("-ZZ90fD86ok", nunMerge[1].id)  // 눈 (Prod. by 기리보이) - 강현준·김호진
        val firstItunesNun = nunMerge.indexOfFirst { it.id.startsWith("itunes:") }
        assertTrue("the Korean songs lead ($firstItunesNun rows)", firstItunesNun >= 10)
        assertTrue("눈이 오잖아 - 이무진 in head", nunMerge.take(firstItunesNun).any { it.id == "Q8a1Im3LIQo" })
        assertTrue("첫 눈 - EXO in head", nunMerge.take(firstItunesNun).any { it.id == "h0b4nw7NDhA" })
        assertTrue("자이언티 눈 before iTunes US", nunMerge.indexOfFirst { it.id == "m4L0_kwPpso" } in 0 until firstItunesNun)
        assertTrue("강현준 눈 before iTunes US", nunMerge.indexOfFirst { it.id == "-ZZ90fD86ok" } in 0 until firstItunesNun)
        assertTrue("iTunes US rows stay behind them", nunMerge.drop(firstItunesNun).any { it.id == "itunes:1" })

        // "거리에서": 성시경, Leellamarz, 김광석 at the top, ahead of the store's rows.
        val georiMerge = com.velomusic.app.data.SearchFill.mergeCatalogue(
            "거리에서",
            store = itunesUsRowsForGeori(),
            catalogue = remixRowsFromFixture("webremix_geori.json")
        )
        val firstItunesGeori = georiMerge.indexOfFirst { it.id.startsWith("itunes:") }
        assertTrue("의 head", firstItunesGeori > 0)
        val top = georiMerge.take(firstItunesGeori)
        assertTrue("성시경 거리에서 in head", top.any { it.id == "mLwfuskNDOo" && it.artist.contains("성시경") })
        assertTrue("Leellamarz 거리에서 in head", top.any { it.id == "oPVxdNe1hrk" })
        assertTrue("김광석 거리에서 in head", top.any { it.id == "8K8Zn8g3-Kc" && it.artist.contains("김광석") })
        assertEquals("oPVxdNe1hrk", georiMerge[0].id)  // 거리에서 (feat. ASH ISLAND) - Leellamarz

        // The store row of the same song takes the catalogue's playable id instead of a copy.
        val store = listOf(
            Track(id = "itunes:100", title = "거리에서", artist = "성시경", durationSec = 280, kind = TrackKind.MUSIC, match = "거리에서 성시경")
        )
        val merged = com.velomusic.app.data.SearchFill.mergeCatalogue("거리에서", store, remixRowsFromFixture("webremix_geori.json"))
        assertTrue("성시경's row carries the catalogue id", merged.any { it.id == "mLwfuskNDOo" && it.title == "거리에서" })
        assertTrue("the old store id is consumed", merged.none { it.id == "itunes:100" })
        assertEquals(1, merged.count { it.id == "mLwfuskNDOo" })
    }

    @Test
    fun wwwYoutubeWebSearchAlonePlacesKoreanLyricVideosAboveItunesUs() {
        // "눈": the plain www.youtube.com WEB answer - no WEB_REMIX at all (the worst case on
        // a Korean IP where the WEB_REMIX context may be restricted).
        val webNun = webRowsFromFixture("web_nun.json")
        assertEquals(20, webNun.size)
        assertTrue(webNun.any { it.id == "u9Hr8g7cKzc" })
        assertTrue(webNun.any { it.id == "X9UTOEcO-1s" })
        assertTrue(webNun.any { it.id == "fiGSDywrX1Y" })  // YG M/V
        val searchableNun = webNun.filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, "눈") }
        val keptIds = searchableNun.map { it.id }.toSet()
        assertTrue("릴타치·호치키스 Lyrics/가사 kept", "u9Hr8g7cKzc" in keptIds)
        assertTrue("Zion.T 가사/Lyrics kept", "X9UTOEcO-1s" in keptIds)
        assertTrue("던말릭 Lyrics/가사 kept", "Vu0gReIaqBk" in keptIds)
        assertTrue("SMTM broadcast clip dropped", "tC7S9REcDGE" !in keptIds)
        assertTrue("SMTM EP.8 dropped", "67KfXKU3OAw" !in keptIds)
        assertTrue("schoolrapper dropped", "QpP03dxjJTg" !in keptIds)
        assertTrue("TJ karaoke dropped", "Xrbb07-89mw" !in keptIds)
        assertTrue("TJ karaoke (던말릭) dropped", "neWuazNoF-E" !in keptIds)
        assertTrue("Live Clip dropped", "RhV3khg_gYA" !in keptIds)
        // The lyric videos are the accepted www.youtube.com rows; the YG M/V is not one.
        val acceptedNun = CatalogueMerge.webCatalogue("눈", searchableNun)
        val acceptedNunIds = acceptedNun.map { it.id }
        assertTrue("u9Hr8g7cKzc" in acceptedNunIds)
        assertTrue("X9UTOEcO-1s" in acceptedNunIds)
        assertTrue("Vu0gReIaqBk" in acceptedNunIds)
        assertTrue("YG M/V is not a lyric/audio row", "fiGSDywrX1Y" !in acceptedNunIds)
        // Merged over the iTunes US rows, the Korean lyric videos stand on top.
        val mergedNun = com.velomusic.app.data.SearchFill.mergeCatalogue(
            "눈", store = itunesUsRowsForNun(), catalogue = acceptedNun
        )
        assertEquals("u9Hr8g7cKzc", mergedNun[0].id)   // 릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사
        assertEquals("X9UTOEcO-1s", mergedNun[1].id)   // Zion.T(자이언티) - 눈 (Feat. 이문세) [가사/Lyrics]
        assertEquals("Vu0gReIaqBk", mergedNun[2].id)   // 던말릭 - 눈 (EYE) ... Lyrics/가사
        assertEquals(3, mergedNun.indexOfFirst { it.id.startsWith("itunes:") })
        assertEquals(206L, mergedNun[0].durationSec)
        // v1.1.9: an upload the store did not carry is shown by the singer parsed from its
        // title, never by the fan lyric channel (알파).
        assertEquals("릴타치, 호치키스", mergedNun[0].artist)
        assertTrue(mergedNun.none { it.artist == "알파" || it.artist == "웅키" })

        // "거리에서": the official audio rows first, then the lyric uploads, then the store rows.
        val webGeori = webRowsFromFixture("web_geori.json")
        val searchableGeori = webGeori.filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, "거리에서") }
        val keptGeori = searchableGeori.map { it.id }.toSet()
        assertTrue("XEfle_XvYiw" in keptGeori)  // 릴러말즈 ... Lyrics/가사
        assertTrue("8WYz-UEcLks" in keptGeori)  // 성시경 - 거리에서 [가사/Lyrics]
        assertTrue("fuz2F8GGQKI" in keptGeori)  // Leellamarz [Official Audio]
        assertTrue("oy9BSiKIY4E" in keptGeori)  // 김광석 [Official Audio]
        for (dropped in listOf("hH2DHxxrfPA", "S_y1kP-Suu4", "7pz-sl0-OVw", "GrauOfzADlU", "MKf9CK1Y2-s", "R0DA_t_mWk8", "Deqmx6ndOn4", "bsnVLTPbNT4")) {
            assertTrue("stage/cover/karaoke $dropped dropped", dropped !in keptGeori)
        }
        val acceptedGeori = CatalogueMerge.webCatalogue("거리에서", searchableGeori)
        val acceptedGeoriIds = acceptedGeori.map { it.id }
        assertTrue("fuz2F8GGQKI" in acceptedGeoriIds)
        assertTrue("oy9BSiKIY4E" in acceptedGeoriIds)
        assertTrue("XEfle_XvYiw" in acceptedGeoriIds)
        assertTrue("8WYz-UEcLks" in acceptedGeoriIds)
        // A fan re-upload, the artist channel's concert clip and the Soribada M/V are not accepted rows.
        for (notAccepted in listOf("qx4xDFP2WDU", "v_K4tnMYsn4", "RUd6LLIr-Wg", "TEKkvPQlO9M", "y51bUqdbhBk")) {
            assertTrue("not an accepted web row: $notAccepted", notAccepted !in acceptedGeoriIds)
        }
        val mergedGeori = com.velomusic.app.data.SearchFill.mergeCatalogue(
            "거리에서", store = itunesUsRowsForGeori(), catalogue = acceptedGeori
        )
        assertEquals("fuz2F8GGQKI", mergedGeori[0].id)  // Leellamarz - 거리에서 [Official Audio]
        assertEquals("oy9BSiKIY4E", mergedGeori[1].id)  // 김광석 - 거리에서 (Official Audio)
        val georiTop = mergedGeori.take(6).map { it.id }.toSet()
        assertTrue("XEfle_XvYiw" in georiTop)
        assertTrue("8WYz-UEcLks" in georiTop)
        assertEquals(4, mergedGeori.indexOfFirst { it.id.startsWith("itunes:") })
    }

    @Test
    fun baseTitleKeyStripsCreditsAndKeepsAlternateTakesOutOfExact() {
        val fill = com.velomusic.app.data.SearchFill
        assertEquals("눈", fill.baseTitleKey("눈 (Feat. 이문세) (feat. 이문세)"))
        assertEquals("눈", fill.baseTitleKey("눈 (Prod. by 기리보이)"))
        assertEquals("거리에서", fill.baseTitleKey("거리에서 (feat. ASH ISLAND)"))
        assertEquals("거리에서", fill.baseTitleKey("거리에서 (2012 Remastered)"))
        assertEquals("거리에서", fill.baseTitleKey("거리에서 (On The Street)"))
        assertEquals("눈이 오잖아", fill.baseTitleKey("눈이 오잖아 (feat. 헤이즈)"))
        assertTrue(fill.baseTitleKey("Leellamarz - 거리에서 (feat. ASH ISLAND) [Official Audio]").endsWith(" 거리에서"))
        // A tag naming another recording stays in the key, so it is never the exact title.
        assertTrue(fill.baseTitleKey("눈의 꽃 (Inst.)").contains("inst"))
        assertTrue(fill.baseTitleKey("눈의 꽃 (Inst.)") != "눈의 꽃")
        assertTrue(fill.baseTitleKey("거리에서 (Instrumental)").contains("instrumental"))
        assertTrue(fill.baseTitleKey("거리에서 (Live Version)").contains("live"))
        assertTrue(fill.baseTitleKey("거리에서 (Live Version)") != "거리에서")
        assertTrue(fill.baseTitleKey("너의 노래 (MR)").contains("mr"))
        assertTrue(fill.baseTitleKey("너의 노래 (Cover)").contains("cover"))
        assertTrue(fill.hasProtectedTag("눈의 꽃 (Inst.)"))
        assertTrue(fill.hasProtectedTag("거리에서 (Live)"))
        assertFalse(fill.hasProtectedTag("눈 (Feat. 이문세)"))
        assertFalse(fill.hasProtectedTag("거리에서 (2012 Remastered)"))
        // Title match: exact, Korean-particle prefix, whole word.
        assertEquals(com.velomusic.app.data.SearchFill.TitleMatch.EXACT, fill.titleMatch("눈", "눈"))
        assertEquals(com.velomusic.app.data.SearchFill.TitleMatch.PREFIX, fill.titleMatch("눈이 오잖아", "눈"))
        assertEquals(com.velomusic.app.data.SearchFill.TitleMatch.WORD, fill.titleMatch("김광석 거리에서", "거리에서"))
        assertEquals(com.velomusic.app.data.SearchFill.TitleMatch.WORD, fill.titleMatch("첫 눈 the first snow", "눈"))
        assertEquals(com.velomusic.app.data.SearchFill.TitleMatch.NONE, fill.titleMatch("monster", "mon"))
        assertTrue(fill.containsHangul("눈"))
        assertFalse(fill.containsHangul("What Is Love"))
    }

    @Test
    fun instLiveCoverRowsAreNeverLiftedToTheTop() {
        val fill = com.velomusic.app.data.SearchFill
        val store = itunesUsRowsForGeori()
        val catalogue = listOf(
            Track(id = "AAAAAAAAAAA", title = "거리에서 (Inst.)", artist = "박시환", durationSec = 300, kind = TrackKind.MUSIC, videoType = "MUSIC_VIDEO_TYPE_ATV"),
            Track(id = "AAAAAAAAAAB", title = "거리에서 (Live Version)", artist = "박강성, 위일청", durationSec = 250, kind = TrackKind.MUSIC, videoType = "MUSIC_VIDEO_TYPE_ATV"),
            Track(id = "AAAAAAAAAAC", title = "거리에서 (Cover)", artist = "어떤 가수", durationSec = 240, kind = TrackKind.MUSIC, videoType = "MUSIC_VIDEO_TYPE_ATV"),
            Track(id = "AAAAAAAAAAD", title = "거리에서 (2012 Remastered)", artist = "김광석", durationSec = 345, kind = TrackKind.MUSIC, videoType = "MUSIC_VIDEO_TYPE_ATV")
        )
        val merged = fill.mergeCatalogue("거리에서", store, catalogue)
        assertEquals("AAAAAAAAAAD", merged[0].id)   // the studio recording is the one lifted
        val firstItunes = merged.indexOfFirst { it.id.startsWith("itunes:") }
        assertTrue(firstItunes > 0)
        val top = merged.take(firstItunes).map { it.id }.toSet()
        assertTrue("(Inst.) not lifted", "AAAAAAAAAAA" !in top)
        assertTrue("(Live Version) not lifted", "AAAAAAAAAAB" !in top)
        assertTrue("(Cover) not lifted", "AAAAAAAAAAC" !in top)
        assertFalse(OfficialAudio.isLyricAudioVideo("거리에서 (Live)", "어떤 가수", "거리에서", 250L, 250L))
        assertFalse(OfficialAudio.isLyricAudioVideo("거리에서 (Inst.) [가사]", "어떤 가수", "거리에서", 250L, 250L))
        assertFalse(OfficialAudio.isLyricAudioVideo("거리에서 (Instrumental) Lyrics", "어떤 가수", "거리에서", 250L, 250L))
    }

    @Test
    fun webSearchSamplesPickTheRightVideoForNunAndGeori() {
        // The same live www.youtube.com WEB samples, through the pickers a tap runs.
        val webNun = webRowsFromFixture("web_nun.json")
        val nunSong = Track(id = "itunes:nun", title = "눈", artist = "자이언티", durationSec = 241, kind = TrackKind.MUSIC)
        // Zion.T's lyric video is chosen; the YG M/V (7:14, far from 4:01) and another artist's
        // lyric video (릴타치·호치키스) are not his recording.
        assertEquals("X9UTOEcO-1s", ITunes.pick(nunSong, webNun)?.id)
        assertEquals("X9UTOEcO-1s", com.velomusic.app.data.OfficialSources.pick(nunSong, webNun)?.id)
        val nunById = webNun.associateBy { it.id }
        assertTrue(OfficialAudio.isMusicVideo(nunById["fiGSDywrX1Y"]!!.title, "눈"))
        assertTrue(OfficialAudio.contradictedBy(nunSong, nunById["u9Hr8g7cKzc"]!!))
        assertTrue(OfficialAudio.contradictedBy(nunSong, nunById["fiGSDywrX1Y"]!!))
        assertFalse(OfficialAudio.isOfficialMusic(byIdOrNull(nunById, "uUt4lwddk8U")?.title.orEmpty(), "J-TWO music", "자이언티", "눈"))

        val webGeori = webRowsFromFixture("web_geori.json")
        val georiById = webGeori.associateBy { it.id }
        val sungSong = Track(id = "itunes:sung", title = "거리에서", artist = "성시경", durationSec = 279, kind = TrackKind.MUSIC)
        // 성시경's lyric video (4:40); the Soribada M/V (6:52) and the 6:20 concert clip are not chosen.
        assertEquals("8WYz-UEcLks", ITunes.pick(sungSong, webGeori)?.id)
        assertEquals("8WYz-UEcLks", com.velomusic.app.data.OfficialSources.pick(sungSong, webGeori)?.id)
        assertTrue(OfficialAudio.isMusicVideo(georiById["qx4xDFP2WDU"]!!.title, "거리에서"))
        assertTrue(OfficialAudio.contradictedBy(sungSong, georiById["qx4xDFP2WDU"]!!))
        assertTrue(OfficialAudio.contradictedBy(sungSong, georiById["v_K4tnMYsn4"]!!))
        assertTrue(OfficialAudio.contradictedBy(sungSong, georiById["XEfle_XvYiw"]!!))
        // 김광석 has the official audio on his own channel: the official audio outranks lyrics.
        val kimSong = Track(id = "itunes:kim", title = "거리에서", artist = "김광석", durationSec = 346, kind = TrackKind.MUSIC)
        assertEquals("oy9BSiKIY4E", ITunes.pick(kimSong, webGeori)?.id)
        assertEquals(0, OfficialAudio.playbackTier(georiById["oy9BSiKIY4E"]!!, "김광석", "김광석", "거리에서", 346))
        assertTrue(OfficialAudio.contradictedBy(kimSong, georiById["8WYz-UEcLks"]!!))
        // Leellamarz: his label's Official Audio (3:30) is chosen over the fan lyric uploads of him.
        val leelSong = Track(id = "itunes:leel", title = "거리에서", artist = "Leellamarz", durationSec = 210, kind = TrackKind.MUSIC)
        assertEquals("fuz2F8GGQKI", ITunes.pick(leelSong, webGeori)?.id)
    }

    private fun byIdOrNull(map: Map<String, Track>, id: String): Track? = map[id]

    @Test
    fun whatIsLovePrefersTheLyricVideoOverTheLabelMusicVideoAndBlocksStages() {
        // The live www.youtube.com WEB answer for "What Is Love? TWICE" (2026-12-24):
        // 0 i0p1bmr0EmE JYP M/V 3:44, 1 ipOih_lghwo Color Coded Lyrics 3:29,
        // 2 WhHEQ-W3x5Y Dance Video, 4 KWZ-ytC9Uyk [MP3 Audio] by a fan channel,
        // 5 Stage mix, 6 Dance Practice, 8 ZBkSqlUz4OM 가사/Lyrics, 10 Music Bank stage,
        // 12 M COUNTDOWN, 13 직캠, 15 I2OLe8xhhsQ Lyrics 3:27, 17/18 Music Bank ...
        val song = Track(
            id = "itunes:1449079161", title = "What Is Love?", artist = "TWICE", album = "Summer Nights",
            durationSec = 228, kind = TrackKind.MUSIC, match = "What Is Love? TWICE"
        )
        val web = webRowsFromFixture("web_whatislove.json")
        val byId = web.associateBy { it.id }
        // The lyric video is the accepted second rank; the label's M/V is a music video.
        assertTrue(
            OfficialAudio.isLyricVideo(
                byId["ipOih_lghwo"]!!.title, byId["ipOih_lghwo"]!!.sourceChannel!!, "What Is Love?", 209, 228
            )
        )
        assertTrue(OfficialAudio.isMusicVideo(byId["i0p1bmr0EmE"]!!.title, "What Is Love?"))
        assertEquals(1, OfficialAudio.playbackTier(byId["ipOih_lghwo"]!!, "krystalized", "TWICE", "What Is Love?", 228))
        assertEquals(3, OfficialAudio.playbackTier(byId["i0p1bmr0EmE"]!!, "JYP Entertainment", "TWICE", "What Is Love?", 228))
        // The pickers choose the lyric video (3:29), not the label's M/V (3:44) and not the dance/stage clips.
        for (spelling in listOf("What Is Love?", "What Is Love", "TWICE What Is Love")) {
            val typed = song.copy(title = spelling, match = spelling)
            assertEquals("lyric video for '$spelling'", "ipOih_lghwo", ITunes.pick(typed, web)?.id)
            assertEquals("lyric video for '$spelling'", "ipOih_lghwo", com.velomusic.app.data.OfficialSources.pick(typed, web)?.id)
        }
        // The dance video, the stage mix, the dance practice, the broadcast stages, the fancam,
        // the Japanese version and the fan [MP3 Audio] re-upload are never chosen.
        for (bad in listOf(
            "WhHEQ-W3x5Y", "qY22HPfafSQ", "_pcI1dvoL-k", "r0g3wa9cJPs", "y9DxUmPM8pQ",
            "UZRvsNXDKBk", "x8FSmn4oWiw", "8FiRcFUurNE", "M83nVWOlQ0k", "3zQXMPbK5jU", "KWZ-ytC9Uyk"
        )) {
            assertTrue("not chosen: $bad", ITunes.pick(song, listOf(byId[bad]!!)) == null)
        }
        // A lyric video whose length is far from the song's own (207s vs 228s = 21s > 20s) is out.
        assertFalse(
            OfficialAudio.isLyricVideo(
                byId["I2OLe8xhhsQ"]!!.title, byId["I2OLe8xhhsQ"]!!.sourceChannel!!, "What Is Love?", 207, 228
            )
        )
        assertNull(ITunes.pick(song, listOf(byId["I2OLe8xhhsQ"]!!)))
        assertNull(ITunes.pick(song, listOf(byId["Bq9MV6YoD5w"]!!)))
        // Another artist's lyric video of the same title (Haddaway) is not TWICE's song.
        val haddaway = Track(
            id = "G8RY_XOqJf4", title = "Haddaway - What Is Love (lyrics)", artist = "Wind Music",
            sourceChannel = "Wind Music", kind = TrackKind.VIDEO, durationSec = 278
        )
        assertNull(ITunes.pick(song, listOf(haddaway)))
        // Without any lyric/audio upload the label's official M/V is still the last resort.
        assertEquals("i0p1bmr0EmE", ITunes.pick(song, listOf(byId["i0p1bmr0EmE"]!!))?.id)
    }

    @Test
    fun listThumbnailsDecodeAsRgb565WhileCoversKeepFullQuality() {
        // Search guide §3.5: list rows have no alpha channel -> RGB_565; the hero/player cover
        // and transparent icons keep ARGB_8888 and the disk cache.
        val components = source("ui/Components.kt")
        assertTrue(components.contains("bitmapConfig(if (lightweight) android.graphics.Bitmap.Config.RGB_565 else android.graphics.Bitmap.Config.ARGB_8888)"))
        assertTrue(components.contains("diskCachePolicy(coil.request.CachePolicy.ENABLED)"))
        assertTrue(components.contains("lightweight = tier == Thumbs.Tier.LIST"))
        assertTrue(components.contains("memoryCacheKey(cacheKey)"))
        assertTrue(components.contains("diskCacheKey(cacheKey)"))
        val app = source("VeloApp.kt")
        assertTrue(app.contains("DiskCache.Builder()"))
        assertTrue(app.contains("128L * 1024 * 1024"))
    }

    @Test
    fun earlyPaginationPrefetchStartsFourRowsBeforeTheEnd() {
        assertEquals(4, PagerPrefetch.EARLY_ITEMS)
        assertEquals(20, SearchPipeline.PAGE_SIZE)
        assertFalse(PagerPrefetch.isNearEnd(10, 20))
        assertFalse(PagerPrefetch.isNearEnd(15, 20))
        assertTrue(PagerPrefetch.isNearEnd(16, 20))      // 4 items left
        assertTrue(PagerPrefetch.isNearEnd(19, 20))
        assertFalse(PagerPrefetch.isNearEnd(0, 0))
        assertFalse(PagerPrefetch.isNearEnd(-1, 20))
        assertEquals(20, PagerPrefetch.firstShown(45))
        assertEquals(8, PagerPrefetch.firstShown(8))
        assertEquals(40, PagerPrefetch.nextShown(20, 45))
        assertEquals(45, PagerPrefetch.nextShown(40, 45))
        assertEquals(45, PagerPrefetch.nextShown(45, 45))
        val search = source("ui/SearchScreen.kt")
        assertTrue(search.contains("shownLimit = shownRows"))
        assertTrue(search.contains("com.velomusic.app.PagerPrefetch.isNearEnd(last, totalItems)"))
        assertTrue(search.contains("com.velomusic.app.PagerPrefetch.nextShown(shownRows, rows)"))
        assertTrue(search.contains("val page = filtered.take(shownLimit.coerceAtLeast(1))"))
    }

    // ---- v1.1.9: official title / artist / cover on the lyric upload rows ----

    /** The live Korean-localised iTunes rows for "거리에서" (lookup id=…&country=KR, 2026-12-24). */
    private fun itunesLocalizedRowsForGeori(): List<Track> {
        val cover = { name: String -> "https://is1-ssl.mzstatic.com/image/thumb/$name/600x600bb.jpg" }
        return listOf(
            Track(id = "itunes:1543850904", title = "거리에서", artist = "성시경", album = "The Ballads",
                durationSec = 279, kind = TrackKind.MUSIC, match = "거리에서 성시경",
                thumbnail = cover("Music124/217c88ed.jpg")),
            Track(id = "itunes:1702123117", title = "거리에서 (feat. ASH ISLAND)", artist = "릴러말즈",
                album = "거리에서 (feat. ASH ISLAND) - Single", durationSec = 209, kind = TrackKind.MUSIC,
                match = "거리에서 (feat. ASH ISLAND) 릴러말즈", thumbnail = cover("Music116/eea730c4.jpg")),
            Track(id = "itunes:1501134457", title = "거리에서 (2012 Remastered)", artist = "김광석",
                album = "김광석 '나의 노래' BOX SET (Remastered) [2012 Remastered]", durationSec = 345,
                kind = TrackKind.MUSIC, match = "거리에서 (2012 Remastered) 김광석",
                thumbnail = cover("Music124/0313b2b9.jpg")),
            Track(id = "itunes:1638682751", title = "거리에서", artist = "동물원", album = "동물원 1집",
                durationSec = 300, kind = TrackKind.MUSIC, match = "거리에서 동물원",
                thumbnail = cover("Music112/5c543f3b.jpg")),
            Track(id = "itunes:1264979916", title = "거리에서", artist = "조장혁", album = "나는 가수다 2",
                durationSec = 233, kind = TrackKind.MUSIC, match = "거리에서 조장혁",
                thumbnail = cover("Music126/ba49a697.jpg")),
            Track(id = "itunes:1754932836", title = "거리에서", artist = "윤종신", album = "Monthly Project 2013",
                durationSec = 378, kind = TrackKind.MUSIC, match = "거리에서 윤종신",
                thumbnail = cover("Music221/3b1bdb9d.jpg"))
        )
    }

    @Test
    fun georiLyricRowsTakeOfficialMetadataAndDuplicatesCollapse() {
        val webGeori = webRowsFromFixture("web_geori.json")
        val searchable = webGeori.filter {
            OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, "거리에서")
        }
        val store = itunesLocalizedRowsForGeori()
        val accepted = CatalogueMerge.webCatalogue("거리에서", searchable, store)
        val byId = accepted.associateBy { it.id }

        // 김광석: the official audio id stays, the row shows the store's title/artist/cover.
        val kim = byId["oy9BSiKIY4E"]
        assertNotNull(kim)
        assertEquals("거리에서 (2012 Remastered)", kim!!.title)
        assertEquals("김광석", kim.artist)
        assertEquals("김광석 '나의 노래' BOX SET (Remastered) [2012 Remastered]", kim.album)
        assertEquals(store.first { it.artist == "김광석" }.thumbnail, kim.thumbnail)
        assertTrue(kim.thumbnail!!.endsWith("600x600bb.jpg"))
        assertEquals(345L, kim.durationSec)
        assertEquals("김광석", kim.sourceChannel)
        assertTrue("upload evidence stays", kim.uploadTitle.orEmpty().contains("Official Audio"))

        // 성시경: the lyric video on 웅키 becomes the official 성시경 / 거리에서 row.
        val sung = byId["8WYz-UEcLks"]
        assertNotNull(sung)
        assertEquals("거리에서", sung!!.title)
        assertEquals("성시경", sung.artist)
        assertEquals(store.first { it.artist == "성시경" }.thumbnail, sung.thumbnail)
        assertEquals(279L, sung.durationSec)

        // 릴러말즈: 알파·웅키·트렌디 TRENDY uploads collapse into the one official-audio row.
        assertEquals(1, accepted.count { it.artist == "릴러말즈" })
        val lee = accepted.first { it.artist == "릴러말즈" }
        assertEquals("fuz2F8GGQKI", lee.id)
        assertEquals("거리에서 (feat. ASH ISLAND)", lee.title)
        assertEquals("거리에서 (feat. ASH ISLAND) - Single", lee.album)
        assertEquals(store.first { it.artist == "릴러말즈" }.thumbnail, lee.thumbnail)
        assertEquals(209L, lee.durationSec)
        for (dup in listOf("XEfle_XvYiw", "YV0oAeRoVbc", "He8K2zlYOO4")) {
            assertTrue("duplicate lyric upload $dup collapsed", dup !in byId)
        }
        // No uploader channel (알파, 웅키, 트렌디 TRENDY) is left as the artist.
        for (bad in listOf("알파", "웅키", "트렌디 TRENDY", "Ambition Musik")) {
            assertTrue("no $bad artist", accepted.none { it.artist == bad })
        }
        // Every row is still playable: its YouTube id is untouched.
        assertTrue(accepted.all { it.id.length == 11 })
        assertEquals(3, accepted.size)

        // The whole search merge: store rows + web extras + catalogue rows.
        val base = CatalogueMerge.matchStoreRows(store, searchable) +
            CatalogueMerge.webExtras("거리에서", store, searchable)
        assertTrue("store songs are not repeated as extras", CatalogueMerge.webExtras("거리에서", store, searchable).isEmpty())
        val merged = com.velomusic.app.data.SearchFill.mergeCatalogue(
            "거리에서", store = base, catalogue = accepted
        )
        assertEquals(1, merged.count { it.artist == "릴러말즈" })
        for (bad in listOf("알파", "웅키", "트렌디 TRENDY")) {
            assertTrue("$bad gone from merged rows", merged.none { it.artist == bad })
        }
        val top = merged.take(3)
        assertEquals(setOf("fuz2F8GGQKI", "oy9BSiKIY4E", "8WYz-UEcLks"), top.map { it.id }.toSet())
        assertTrue(top.all { it.id.length == 11 && !it.album.isNullOrBlank() })
        assertTrue(top.all { it.thumbnail.orEmpty().endsWith("600x600bb.jpg") })
        // What the player / lyrics lookup receives is the official title and artist.
        val sungRow = merged.first { it.id == "8WYz-UEcLks" }
        assertEquals("성시경", sungRow.artist)
        assertEquals("거리에서", sungRow.title)
        val lyricQueries = com.velomusic.app.net.LyricsRepository.candidates(sungRow)
        assertTrue("lyrics asks 성시경 / 거리에서", lyricQueries.any { (t, a) -> t == "거리에서" && a == "성시경" })
        assertTrue("lyrics never asks the uploader", lyricQueries.none { it.second == "웅키" || it.second == "알파" })
    }

    @Test
    fun unmatchedLyricUploadsAreCleanedAndUploaderIsNeverAnArtist() {
        // The store answered nothing: the row is cleaned and the parsed singer is used.
        val sung = Track(
            id = "AAAAAAAAAA1", title = "성시경 - 거리에서 [가사/Lyrics]", artist = "웅키",
            sourceChannel = "웅키", kind = TrackKind.VIDEO, durationSec = 280,
            thumbnail = "https://i.ytimg.com/vi/AAAAAAAAAA1/hqdefault.jpg"
        )
        val cleaned = CatalogueMerge.webCatalogue("거리에서", listOf(sung))
        assertEquals(1, cleaned.size)
        assertEquals("AAAAAAAAAA1", cleaned[0].id)
        assertEquals("거리에서", cleaned[0].title)
        assertEquals("성시경", cleaned[0].artist)
        assertTrue("unmatched keeps the YouTube cover until the store answers", cleaned[0].thumbnail!!.contains("ytimg.com"))
        assertEquals("성시경 - 거리에서 [가사/Lyrics]", cleaned[0].uploadTitle)

        // An emotional hook with no song credit is not a result row.
        val emotional = Track(
            id = "AAAAAAAAAA2",
            title = "🖤여태껏 쓴 곡이 모두 한 사람을 위한 것이었다는 애쉬🖤",
            artist = "트렌디 TRENDY", sourceChannel = "트렌디 TRENDY", kind = TrackKind.VIDEO, durationSec = 200
        )
        assertTrue(CatalogueMerge.looksEmotionalPhrase(emotional.title))
        assertTrue(CatalogueMerge.webCatalogue("거리에서", listOf(emotional)).isEmpty())

        // A hook with the song credit after `|` is still that song, by its parsed artist.
        val piped = Track(
            id = "AAAAAAAAAA3",
            title = "🖤여태껏 쓴 곡이 모두 한 사람을 위한 것이었다는 애쉬🖤 | 릴러말즈 (Leellamarz) - 거리에서 (Feat. ASH ISLAND) [Lyrics/가사/번역]",
            artist = "트렌디 TRENDY", sourceChannel = "트렌디 TRENDY", kind = TrackKind.VIDEO, durationSec = 209
        )
        val pipedOut = CatalogueMerge.webCatalogue("거리에서", listOf(piped))
        assertEquals(1, pipedOut.size)
        assertEquals("거리에서 (Feat. ASH ISLAND)", pipedOut[0].title)
        assertEquals("릴러말즈", pipedOut[0].artist)

        // No `가수 - 제목` in the title: the uploader channel is NOT written as the artist.
        val noCredit = Track(
            id = "AAAAAAAAAA4", title = "거리에서 [가사/Lyrics]", artist = "krystalized",
            sourceChannel = "krystalized", kind = TrackKind.VIDEO, durationSec = 279
        )
        val noCreditOut = CatalogueMerge.webCatalogue("거리에서", listOf(noCredit))
        assertEquals("noCredit rows=$noCreditOut", 1, noCreditOut.size)
        assertEquals("거리에서", noCreditOut[0].title)
        assertEquals("", noCreditOut[0].artist)

        // The search artist row, taste keys and library recommendations never see uploaders.
        val artists = com.velomusic.app.data.SearchArrangement.artists(
            emptyList(), listOf(emotional, noCredit, sung)
        )
        assertTrue(artists.none { it.name in setOf("트렌디 TRENDY", "krystalized", "웅키") })
        assertTrue(com.velomusic.app.data.SearchArrangement.artists(emptyList(), cleaned).any { it.name == "성시경" })
        assertTrue(com.velomusic.app.data.SearchFill.isUploaderCredit(noCredit))
        assertFalse(com.velomusic.app.data.SearchFill.isUploaderCredit(cleaned[0]))
        val taste = com.velomusic.app.data.SearchFill.tasteKeys(listOf(noCredit, emotional), emptyList())
        assertTrue("uploader taste key skipped", taste.isEmpty())

        // Store gives the English artist (US storefront): the Korean name in the upload title wins.
        val usStore = itunesUsRowsForGeori()
        val usRow = usStore.first { it.artist == "Sung Si Kyung" }.copy(
            album = "The Ballads",
            thumbnail = "https://is1-ssl.mzstatic.com/image/thumb/Music124/217c88ed.jpg/600x600bb.jpg"
        )
        val usOut = CatalogueMerge.webCatalogue("거리에서", listOf(sung), listOf(usRow))
        assertEquals(1, usOut.size)
        assertEquals("성시경", usOut[0].artist)
        assertEquals("거리에서", usOut[0].title)
        assertEquals(usRow.thumbnail, usOut[0].thumbnail)
        assertEquals(279L, usOut[0].durationSec)
    }

    @Test
    fun searchEnrichesUnmatchedUploadsInTheBackgroundWithoutHoldingTheAnswer() {
        val vm = source("MainViewModel.kt")
        val musicBlock = vm.substringAfter("private suspend fun musicSearch(")
            .substringBefore("The one order and filter every music answer")
        assertTrue(musicBlock.contains("CatalogueMerge.matchStoreRows(fromStore, webRows)"))
        assertFalse(musicBlock.contains("webExtras("))
        assertTrue(vm.contains("enrichSearchRows(q, payload.music)"))
        assertTrue(vm.contains("officialSearchJob?.cancel()"))
        assertTrue(vm.contains("ITunes.searchQuick(term, limit = 5, timeoutMs = SEARCH_ENRICH_TIMEOUT_MS)"))
        assertTrue(vm.contains("SEARCH_ENRICH_TIMEOUT_MS = 1_200L"))
        assertTrue(vm.contains(".take(6)"))
        assertTrue(vm.contains("CatalogueMerge.matchStore("))
        // The gate reads the upload's own title after the row was renamed to the official one.
        assertTrue(source("data/SearchFill.kt").contains("val gateTitle = row.uploadTitle ?: row.title"))
        assertTrue(source("data/SearchFill.kt").contains("fun isUploaderCredit(row: Track): Boolean"))
        assertTrue(source("data/SearchArrangement.kt").contains("SearchFill.isUploaderCredit(track)"))
        // The play path hands the row's own (official) title/artist to the player and lyrics.
        val app = source("ui/App.kt")
        assertTrue(app.contains("PlaybackManager.play(context, queue, queueStart, title, radio = single, source = source)"))
        val sync = source("player/LyricsSync.kt")
        assertTrue(sync.contains("LyricsRepository.load(track, captions, want)"))
        // The enrichment matches the same official song only.
        val store = itunesLocalizedRowsForGeori()
        val shadow = Track(
            id = "AAAAAAAAAA9", title = "거리에서", artist = "성시경", sourceChannel = "웅키",
            kind = TrackKind.VIDEO, durationSec = 279, uploadTitle = "성시경 - 거리에서 [가사/Lyrics]"
        )
        val hit = CatalogueMerge.matchStore(shadow.title, shadow.artist, shadow.durationSec, shadow.uploadTitle!!, store)
        assertEquals("성시경", hit?.artist)
        // Another titled song of a different length and artist is not matched.
        val other = Track(id = "AAAAAAAAAAB", title = "거리에서", artist = "누군가", kind = TrackKind.VIDEO, durationSec = 120)
        assertNull(CatalogueMerge.matchStore(other.title, other.artist, other.durationSec, other.title, store))
    }

    // ---- v1.1.9 urgent crash fixes (v1.1.8 reports, 2026-12-24 17:05) ----

    @Test
    fun upcomingQueueNeverHandsThePlayerDuplicateLazyKeys() {
        val current = Track(id = "curren00001", title = "현재 곡", artist = "가수", kind = TrackKind.MUSIC)
        // The same video id twice with different title/artist: the song key differs, so the
        // old dedupe let both through and LazyColumn crashed with duplicate "up-<id>".
        val dupA = Track(id = "k6vOOHIZhvw", title = "거리에서", artist = "성시경", kind = TrackKind.MUSIC)
        val dupB = Track(id = "k6vOOHIZhvw", title = "거리에서 (2012 Remastered)", artist = "김광석", kind = TrackKind.MUSIC)
        val next = Track(id = "nextnext001", title = "다음 곡", artist = "가수", kind = TrackKind.MUSIC)
        val upcoming = com.velomusic.app.player.QueuePlan.visibleUpcoming(listOf(current, dupA, dupB, next), 0, 80)
        val ids = upcoming.map { it.second.id }
        assertEquals(ids.distinct(), ids)
        assertEquals(2, upcoming.size)
        assertTrue("k6vOOHIZhvw" in ids && "nextnext001" in ids)

        // The composable keys are unique and still follow a row when it is dragged.
        val player = source("ui/PlayerScreen.kt")
        assertTrue(player.contains("val cleanUpcoming = remember(upcoming) { upcoming.distinctBy { it.second.id } }"))
        assertTrue(player.contains("val base = \"up-\" + pair.second.id + \"-\" + pair.first"))
        assertTrue(player.contains("items(order.size, key = { rowKeys[it] })"))
        assertFalse(player.contains("key = { \"up-\" + order[it].second.id }"))
    }

    @Test
    fun mainViewModelInitialisesHomeStateBeforeBootStarts() {
        val vm = source("MainViewModel.kt")
        val homeFlow = vm.indexOf("private val _home = MutableStateFlow")
        val initBlock = vm.lastIndexOf("init {")
        assertTrue("_home is declared in MainViewModel", homeFlow > 0)
        assertTrue("init block exists at the end of the class", initBlock > homeFlow)
        assertTrue(vm.indexOf("bootHome()") > homeFlow)
        // No eager boot from the top of the class (before _home exists).
        assertFalse(vm.substring(0, homeFlow).contains("bootHome()"))
        assertTrue(vm.substring(initBlock).contains("bootHome()"))
        assertTrue(vm.contains("which ran publishCachedHome() synchronously"))
    }

    @Test
    fun officialSearchListIsItunesStoreRowsAndYoutubeOnlyMatchesIds() {
        val store = itunesLocalizedRowsForGeori()
        val webGeori = webRowsFromFixture("web_geori.json")
            .filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, "거리에서") }
        val matched = CatalogueMerge.matchStoreRows(store, webGeori)
        // Every visible row is the official store answer: same count, official metadata.
        assertEquals(store.size, matched.size)
        for (uploader in listOf("알파", "웅키", "트렌디 TRENDY", "Ambition Musik")) {
            assertTrue("$uploader never appears as a row artist", matched.none { it.artist == uploader })
        }
        assertTrue(matched.none { it.title.contains("가사") || it.title.contains("Lyrics") || it.title.contains("Official Audio") })
        assertTrue(matched.none { it.album.isNullOrBlank() || it.thumbnail.isNullOrBlank() })
        assertTrue(matched.all { it.thumbnail!!.endsWith("600x600bb.jpg") })
        // The match only fills the playable video id; the store title/artist stay.
        val kim = matched.first { it.artist == "김광석" }
        assertEquals("거리에서 (2012 Remastered)", kim.title)
        assertEquals("oy9BSiKIY4E", kim.id)
        val sung = matched.first { it.artist == "성시경" }
        assertEquals("거리에서", sung.title)
        assertEquals("8WYz-UEcLks", sung.id)
        val lee = matched.first { it.artist == "릴러말즈" }
        assertEquals("거리에서 (feat. ASH ISLAND)", lee.title)
        assertTrue(lee.id.length == 11 && lee.id != "itunes:1702123117")
        // The source (fan upload id) is evidence only; it is not shown as the artist.
        assertTrue(matched.all { it.title != it.uploadTitle })
        for (row in matched.filter { !it.needsMatch }) assertTrue(row.id.length == 11)
    }

    @Test
    fun liveAndVarietyStagesAreBlockedEvenWhenTheTitleSaysLyrics() {
        // v1.1.9: the listener reported YouTube live/variety stages replacing the official audio.
        val blocked = listOf(
            "릴러말즈 - 거리에서 | 딩고 킬링보이스",
            "성시경 - 거리에서 | 리무진서비스",
            "Leellamarz - 거리에서 | it's Live",
            "성시경 - 거리에서 | 더 시즌즈",
            "거리에서 | THE FIRST TAKE",
            "거리에서 - 온스테이지 ONSTAGE",
            "거리에서 (Live at 콘서트)",
            "거리에서 [가사/Lyrics] | 뮤직뱅크",
            "거리에서 - 엠카운트다운",
            "거리에서 | 복면가왕",
            "거리에서 | 비긴어게인 Begin Again",
            "거리에서 | 가요대전",
            "거리에서 | 골든디스크",
            "거리에서 | 쇼케이스 Showcase",
            "거리에서 | 직캠 Fancam",
            "거리에서 | 앵콜 Encore",
            "거리에서 | 떼창",
            "거리에서 | 방송",
            "거리에서 | 노래자랑",
            "거리에서 | 페스티벌 Festival"
        )
        for (title in blocked) {
            val channel = "어떤 채널"
            assertTrue("stage: $title", OfficialAudio.isStage(title, channel, "거리에서"))
            assertFalse("not a lyric row: $title", OfficialAudio.isLyricAudioVideo(title, channel, "거리에서", 210))
            val row = Track(id = "AAAAAAAAAAA", title = title, artist = channel, sourceChannel = channel, kind = TrackKind.VIDEO, durationSec = 210)
            assertTrue("tier 4: $title", OfficialAudio.playbackTier(row, channel, "릴러말즈", "거리에서", 210) >= 4)
            assertFalse("not searchable: $title", OfficialAudio.isSearchableSong(title, channel, "거리에서"))
        }
        // The variety channels themselves are stage channels.
        for (channel in listOf("딩고 킬링보이스", "Dingo Music", "리무진서비스", "it's Live", "THE FIRST TAKE", "온스테이지", "더 시즌즈")) {
            assertTrue("stage channel: $channel", OfficialAudio.isStageChannel(channel))
        }
        // The lyric/studio upload the listener asked for ([고등래퍼 3]ㅣLyrics/가사) still passes.
        val lyric = "릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사"
        assertTrue(OfficialAudio.isLyricAudioVideo(lyric, "알파", "눈", 206))
        assertTrue(OfficialAudio.isSearchableSong(lyric, "알파", "눈"))
        val lyricRow = Track(id = "u9Hr8g7cKzc", title = lyric, artist = "알파", sourceChannel = "알파", kind = TrackKind.VIDEO, durationSec = 206)
        assertEquals(1, OfficialAudio.playbackTier(lyricRow, "알파", "", "눈", 0))
        // A plain official audio stays tier 0.
        val official = Track(id = "oy9BSiKIY4E", title = "김광석 - 거리에서 (Official Audio)", artist = "김광석", sourceChannel = "김광석", kind = TrackKind.VIDEO, durationSec = 346)
        assertEquals(0, OfficialAudio.playbackTier(official, "김광석", "김광석", "거리에서", 345))
    }

    // ---- v1.1.10: on-device recommendation upgrades (satisfaction proxy · 70/30 · diversity · daylist) ----

    @Test
    fun satisfactionProxyScoresListensCompletionSavesAndEarlySkips() {
        val now = 1_800_000_000_000L
        fun event(id: String, trackId: String, title: String, artist: String, listened: Long, completed: Boolean = false, skipped: Boolean = false, ageDays: Int = 0) = PlayEvent(
            id = id, trackId = trackId, title = title, artist = artist, thumbnail = null,
            startedAt = now - ageDays * 86_400_000L, listenedMs = listened, durationMs = 210_000L,
            completed = completed, skipped = skipped
        )
        val events = listOf(
            event("1", "goodsong001", "Good Song", "Artist One", 210_000, completed = true),
            event("2", "heard40001", "Heard Song", "Artist Two", 40_000),
            event("3", "skipsong001", "Skip Song", "Artist Three", 8_000, skipped = true),
            // An old skip has faded by now, while a recent one still counts at full weight.
            event("4", "oldskip0001", "Old Skip", "Artist Six", 5_000, skipped = true, ageDays = 120)
        )
        val liked = Track(id = "likedsong01", title = "Liked Song", artist = "Artist Four", kind = TrackKind.MUSIC)
        val saved = Track(id = "savedsong01", title = "Saved Song", artist = "Artist Five", kind = TrackKind.MUSIC)
        val profile = Satisfaction.compute(events, favorites = listOf(liked), saved = listOf(saved), now = now)
        val good = Track(id = "goodsong001", title = "Good Song", artist = "Artist One", kind = TrackKind.MUSIC)
        val heard = Track(id = "heard40001", title = "Heard Song", artist = "Artist Two", kind = TrackKind.MUSIC)
        val skip = Track(id = "skipsong001", title = "Skip Song", artist = "Artist Three", kind = TrackKind.MUSIC)
        val oldSkip = Track(id = "oldskip0001", title = "Old Skip", artist = "Artist Six", kind = TrackKind.MUSIC)
        assertTrue("30s+ and finished > 30s+ heard", profile.song(good) > profile.song(heard))
        assertTrue("30s+ heard is positive", profile.song(heard) > 0.0)
        assertTrue("30s under skip is negative", profile.song(skip) < 0.0)
        assertTrue("an old skip fades", profile.song(oldSkip) > profile.song(skip) && profile.song(oldSkip) < 0.0)
        assertTrue("a like is a strong positive", profile.song(liked) >= Satisfaction.LIKE)
        assertTrue("a playlist save is positive", profile.song(saved) >= Satisfaction.PLAYLIST_SAVE)
        assertTrue(profile.artist("Artist One") > profile.artist("Artist Two"))
        assertTrue(profile.artist("Artist Two") > profile.artist("Artist Three"))
        // A never-heard song still inherits its artist's satisfaction.
        val other = Track(id = "other000001", title = "Other Song", artist = "Artist One", kind = TrackKind.MUSIC)
        assertTrue(profile.score(other) > 0.0)
        // The same song finds its signal by its normalised title too.
        val byTitle = Track(id = "", title = " good  song ", artist = "Artist One", kind = TrackKind.MUSIC)
        assertEquals(profile.song(good), profile.song(byTitle), 0.0001)
        // The home shelf ranking puts the finished song first and the early skip last.
        val ordered = Taste.orderTracks(null, listOf(skip, heard, good), null, profile)
        assertEquals(listOf("goodsong001", "heard40001", "skipsong001"), ordered.map { it.id })
        // The queue ranking is nudged the same way.
        val queued = ListenFlow.rank(null, listOf(skip, good), null, null, profile)
        assertEquals("goodsong001", queued.first().id)
        // Sources: the centers refresh it and the home/queue read it.
        assertTrue(source("data/VeloSync.kt").contains("SatisfactionCenter.refresh(state)"))
        assertTrue(source("data/VeloSync.kt").contains("SatisfactionCenter.clear()"))
        assertTrue(source("data/Taste.kt").contains("satisfaction: SatisfactionProfile? = null"))
        assertTrue(source("data/QuickPicks.kt").contains("ArtistDiversity.WINDOW"))
    }

    @Test
    fun exploreMixKeepsSeventyThirtyAndArtistDiversitySpacesOneArtist() {
        fun t(i: Int, artist: String) = Track(id = "e%010d".format(i), title = "Song $i", artist = artist, kind = TrackKind.MUSIC)
        val familiar = (1..40).map { t(it, "Fam$it") }
        val explore = (1..40).map { t(100 + it, "Exp$it") }
        assertEquals(21 to 9, ExploreMix.quota(30))
        assertEquals(7 to 3, ExploreMix.quota(10))
        assertEquals(70, ExploreMix.FAMILIAR_PERCENT)
        assertEquals(30, ExploreMix.EXPLORE_PERCENT)
        val mixed = ExploreMix.mix(familiar, explore, 30)
        assertEquals(30, mixed.size)
        assertEquals(21, mixed.count { it.artist.startsWith("Fam") })
        assertEquals(9, mixed.count { it.artist.startsWith("Exp") })
        // Exploration sits in the 3rd, 6th and 10th slot of every block of ten.
        assertTrue(mixed[2].artist.startsWith("Exp"))
        assertTrue(mixed[5].artist.startsWith("Exp"))
        assertTrue(mixed[9].artist.startsWith("Exp"))
        assertFalse(ExploreMix.isExploreSlot(0))
        // One side empty fills from the other; duplicates are kept once.
        assertEquals(familiar.take(10).map { it.id }, ExploreMix.mix(familiar, emptyList(), 10).map { it.id })
        assertEquals(explore.take(5).map { it.id }, ExploreMix.mix(emptyList(), explore, 5).map { it.id })
        val dup = ExploreMix.mix(familiar.take(4), explore.take(1), 10)
        assertEquals(dup.map { it.id }.distinct().size, dup.size)

        // Artist diversity: one artist per five rows, three songs per row at most.
        val same = (1..10).map { t(200 + it, "Same Artist") }
        val others = (1..12).map { t(300 + it, "Other $it") }
        val spaced = ArtistDiversity.fill(same.take(3) + others.take(1) + same.drop(3) + others.drop(1), 12)
        assertTrue(spaced.size >= 5)
        for (i in spaced.indices) {
            val artist = TasteProfile.normalize(spaced[i].artist)
            val back = spaced.subList((i - ArtistDiversity.WINDOW).coerceAtLeast(0), i)
            assertFalse("artist repeated inside the window at $i", back.any { TasteProfile.normalize(it.artist) == artist })
        }
        assertTrue(spaced.count { TasteProfile.normalize(it.artist) == TasteProfile.normalize("Same Artist") } <= ArtistDiversity.MAX_TOTAL)
        // Home quick picks, fresh picks, the daily mix and the automatic queue all carry the rules.
        assertTrue(source("data/QuickPicks.kt").contains("recentArtists.any { it == artistKey }"))
        assertTrue(source("data/QuickPicks.kt").contains("while (recentArtists.size > ArtistDiversity.WINDOW)"))
        assertTrue(source("data/DailyMix.kt").contains("ArtistDiversity.fill((head + shuffled)"))
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("ExploreMix.quota(QuickPicks.PAGE)"))
        assertTrue(vm.contains("ExploreMix.mix(fam, exp, limit = QuickPicks.PAGE)"))
        assertTrue(vm.contains("ArtistDiversity.fill(picked, FreshPicks.LIMIT)"))
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("ExploreMix.mix(familiar, explore, need)"))
        assertTrue(pm.contains("ArtistDiversity.fill(rows, need, leading = recentArtists)"))
        assertTrue(pm.contains("SatisfactionCenter.current()"))
        assertTrue(source("data/ListenFlow.kt").contains("0.5 * sat"))
        assertTrue(source("data/Taste.kt").contains("0.5 * m"))
        assertTrue(source("net/Radio.kt").contains("SatisfactionCenter.current()"))
    }

    @Test
    fun daylistSlotTitleAndOfflineMixFollowTheDeviceClock() {
        val zone = java.util.TimeZone.getTimeZone("Asia/Seoul")
        fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long =
            java.util.Calendar.getInstance(zone).apply {
                set(y, m - 1, d, h, min, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
        val thuMorning = Daylist.slot(at(2026, 12, 24, 9), zone)
        assertEquals(DayBand.Morning, thuMorning.band)
        assertFalse(thuMorning.weekend)
        assertEquals("목", thuMorning.weekdayName)
        assertEquals("2026-12-24", thuMorning.dayKey)
        assertEquals("목요일 아침 · 하루를 여는 가벼운 믹스", Daylist.title(thuMorning))

        val satLate = Daylist.slot(at(2026, 12, 26, 23), zone)
        assertEquals(DayBand.LateNight, satLate.band)
        assertTrue(satLate.weekend)
        assertEquals("토", satLate.weekdayName)
        assertEquals("토요일 심야 · 주말 심야, 감성에 잠기는 믹스", Daylist.title(satLate))

        val sunEvening = Daylist.slot(at(2026, 12, 27, 20), zone)
        assertEquals(DayBand.Evening, sunEvening.band)
        assertTrue(sunEvening.weekend)
        assertEquals("일요일 저녁 · 주말 저녁, 들뜨는 믹스", Daylist.title(sunEvening))

        val monAfternoon = Daylist.slot(at(2026, 12, 28, 14), zone)
        assertEquals(DayBand.Afternoon, monAfternoon.band)
        assertFalse(monAfternoon.weekend)
        assertEquals("월요일 오후 · 오후를 달래는 나른한 믹스", Daylist.title(monAfternoon))

        // Hour boundaries: 0-4 심야, 5-11 아침, 12-17 오후, 18-21 저녁, 22-23 심야.
        assertEquals(DayBand.LateNight, Daylist.bandOf(4))
        assertEquals(DayBand.Morning, Daylist.bandOf(5))
        assertEquals(DayBand.Morning, Daylist.bandOf(11))
        assertEquals(DayBand.Afternoon, Daylist.bandOf(12))
        assertEquals(DayBand.Afternoon, Daylist.bandOf(17))
        assertEquals(DayBand.Evening, Daylist.bandOf(18))
        assertEquals(DayBand.Evening, Daylist.bandOf(21))
        assertEquals(DayBand.LateNight, Daylist.bandOf(22))
        assertEquals(DayBand.LateNight, Daylist.bandOf(0))
        val buckets = DayBand.entries.flatMap { b -> listOf("${b.name}_weekday", "${b.name}_weekend") }.toSet()
        assertEquals(8, buckets.size)

        // The mix is deterministic for one slot/day, changes with the slot, and mixes 70/30.
        fun trk(prefix: Char, i: Int) = Track(id = "$prefix%010d".format(i), title = "$prefix Song $i", artist = "$prefix Artist $i", kind = TrackKind.MUSIC)
        val favs = (1..20).map { trk('f', it) }
        val rest = (1..20).map { trk('r', it) }
        val morning = Daylist.compose(thuMorning, favs, emptyList(), rest, 20)
        val morningAgain = Daylist.compose(thuMorning, favs, emptyList(), rest, 20)
        assertEquals("same slot and day is the same order", morning.map { it.id }, morningAgain.map { it.id })
        assertEquals(20, morning.size)
        assertEquals(14, morning.count { it.artist.startsWith("f Artist") })
        assertEquals(6, morning.count { it.artist.startsWith("r Artist") })
        assertEquals("first song stays the familiar favourite", favs[0].id, morning[0].id)
        val afternoon = Daylist.compose(monAfternoon, favs, emptyList(), rest, 20)
        assertEquals(morning.map { it.id }.toSet(), afternoon.map { it.id }.toSet())
        assertFalse("another slot rotates the order", morning.map { it.id } == afternoon.map { it.id })
        // One artist is spaced out by ArtistDiversity even when all songs are theirs.
        val oneArtist = (1..10).map { Track(id = "s%010d".format(it), title = "Same $it", artist = "Only Artist", kind = TrackKind.MUSIC) }
        val spaced = Daylist.compose(thuMorning, oneArtist, emptyList(), emptyList(), 20)
        assertTrue(spaced.size <= ArtistDiversity.MAX_TOTAL)
        // The home's day list runs on the device only: no store, no YouTube request in it.
        val vm = source("MainViewModel.kt")
        val daylistFn = vm.substringAfter("private suspend fun daylistSongs(").substringBefore("/**\n     * The songs of 새로 들어보기")
        assertTrue(daylistFn.contains("Daylist.compose("))
        assertFalse("daylist must not call the store", daylistFn.contains("ITunes"))
        assertFalse("daylist must not call YouTube", daylistFn.contains("InnerTube"))
        assertTrue(vm.contains("private fun daylistTitle(now: Long = System.currentTimeMillis()): String =\n        Daylist.title(Daylist.slot(now))"))
        assertTrue(vm.contains("if (daylist.isNotEmpty()) out.add(minOf(1, out.size), MusicSection(dayTitle, tracks = daylist))"))
    }

    // ---- v1.1.10: Korean artist names find the English catalogue spelling ----

    @Test
    fun koreanArtistNamesFindEnglishArtistsThroughItunesAndCatalogue() {
        val pairs = mapOf(
            "시스템 서울" to "System Seoul",
            "뉴진스" to "NewJeans",
            "르세라핌" to "LE SSERAFIM",
            "아일릿" to "ILLIT",
            "방탄소년단" to "BTS",
            "트와이스" to "TWICE",
            "블랙핑크" to "BLACKPINK",
            "데이식스" to "DAY6",
            "스트레이 키즈" to "Stray Kids",
            "세븐틴" to "SEVENTEEN",
            "에스파" to "aespa",
            "아이브" to "IVE"
        )
        for ((ko, en) in pairs) {
            assertEquals(en, ArtistAliases.latin(ko))
            assertEquals(ko, ArtistAliases.korean(en))
            assertTrue("same artist $ko/$en", ArtistAliases.same(ko, en))
            assertTrue("alias term for $ko", ArtistAliases.dictionaryTerms(ko).any { it == en.lowercase() })
        }
        assertEquals(listOf("system seoul"), ArtistAliases.dictionaryTerms("시스템 서울"))
        assertTrue("artist + song keeps the song words", ArtistAliases.dictionaryTerms("뉴진스 하이프 보이").any { it.contains("newjeans") && it.contains("하이프 보이") })
        assertTrue(ArtistAliases.isPureAlias("시스템 서울"))
        assertFalse(ArtistAliases.isPureAlias("시스템 서울 공연"))
        assertNotNull(ArtistAliases.romanTerm("시스템 서울"))
        assertTrue(ArtistAliases.searchTerms("뉴진스").contains("newjeans"))
        assertNull(ArtistAliases.romanTerm("System Seoul"))
        assertFalse(ArtistAliases.same("system seoul", "김광석"))

        // The official-audio gate and the catalogue merge treat both spellings as one act.
        assertTrue(OfficialAudio.sameArtist("System Seoul", "시스템 서울"))
        assertTrue(OfficialAudio.sameArtist("시스템 서울", "system seoul"))
        assertTrue(OfficialAudio.titleNamesArtist("system seoul", "시스템 서울 - WISH YOU 행복"))
        assertTrue(com.velomusic.app.net.ArtistNames.matches("시스템 서울", "system seoul"))
        assertTrue(com.velomusic.app.net.ArtistNames.querySet("시스템 서울").contains("System Seoul"))
        assertEquals("System Seoul", ITunes.latinArtist("시스템 서울"))
        assertEquals("뉴진스", ITunes.koreanArtist("NewJeans"))

        // A Korean upload matches the English store row; the uploader is never the artist.
        val store = listOf(
            Track(id = "itunes:7001", title = "WISH YOU 행복", artist = "system seoul, ycs & sn7", durationSec = 215, kind = TrackKind.MUSIC, match = "WISH YOU 행복 system seoul"),
            Track(id = "itunes:7002", title = "Summer Time : D", artist = "system seoul & ycs", durationSec = 198, kind = TrackKind.MUSIC, match = "Summer Time : D system seoul")
        )
        val upload = "시스템 서울 - WISH YOU 행복"
        val credit = CatalogueMerge.cleanCredit(upload)
        assertEquals("WISH YOU 행복", credit.title)
        assertEquals("시스템 서울", credit.artist)
        val matched = CatalogueMerge.matchStore(credit.title, credit.artist, 215, upload, store)
        assertNotNull("Korean spelling matches the English store artist", matched)
        assertEquals("itunes:7001", matched!!.id)

        // Search paths ask the alias term: iTunes primary + alias in the same round, YouTube too.
        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("ArtistAliases.dictionaryTerms(q)"))
        assertTrue(itunes.contains("fetchAnswer(alias, limit)"))
        assertTrue(itunes.contains("ArtistAliases.isPureAlias(q)"))
        assertTrue(itunes.contains("ArtistAliases.romanTerm(q)"))
        assertTrue(itunes.contains("hits(q, songs, limit, aliases)"))
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("ArtistAliases.dictionaryTerms(q)"))
        assertTrue(vm.contains("InnerTube.webSearch(term, limit = 20)"))
        val merge = source("SearchPipeline.kt")
        assertTrue(merge.contains("ArtistAliases.same(row.artist, artist)"))
        assertTrue(merge.contains("ArtistAliases.forms(name).map { SongIdentity.rawTitleKey(it) }"))
        assertTrue(source("net/OfficialAudio.kt").contains("ArtistAliases.same(one, other)"))
        // The visible list is still official store rows only (YouTube = videoId matching only).
        val music = vm.substringAfter("private suspend fun musicSearch(").substringBefore("The one order and filter every music answer")
        assertFalse(music.contains("webExtras("))
        assertFalse(music.contains("mergeCatalogue("))

        // Live check (iTunes US, 2026-12-24): the Korean name finds system seoul, English rows first.
        runBlocking {
            val rows = ITunes.search("시스템 서울", 12)
            println("시스템 서울 -> " + rows.take(3).joinToString { "${it.artist} | ${it.title}" })
            assertTrue("Korean query returns system seoul rows", rows.isNotEmpty() && rows.take(5).any { it.artist.lowercase().contains("system seoul") })
            assertTrue("the English alias rows lead", rows.first().artist.lowercase().contains("system seoul"))
        }
    }

    // ---- v1.1.10: audio quality (itag 251 → AAC 140, low-quality uploads) ----

    @Test
    fun wifiHighQualityTakesOpus251ThenAac140AndBlocksLowQualityUploads() {
        fun fmt(itag: Int, bitrate: Long, mime: String) = Format(itag, mime, bitrate, "https://x/$itag", 0, 0, "")
        val opus251 = fmt(251, 160_000, "audio/webm; codecs=\"opus\"")
        val opus250 = fmt(250, 70_000, "audio/webm; codecs=\"opus\"")
        val aac141 = fmt(141, 256_000, "audio/mp4; codecs=\"mp4a.40.2\"")
        val aac140 = fmt(140, 130_000, "audio/mp4; codecs=\"mp4a.40.2\"")
        val aac139 = fmt(139, 48_000, "audio/mp4; codecs=\"mp4a.40.2\"")
        fun data(formats: List<Format>) = PlayerData(
            videoId = "ipOih_lghwo", title = "What Is Love?", author = "TWICE", lengthSec = 209,
            thumbnail = null, audio = formats, video = emptyList(), progressive = emptyList(),
            captions = emptyList(), playable = true, reason = null
        )
        val previous = StreamResolver.AudioQuality.current
        val previousWifi = StreamResolver.AudioQuality.onWifi
        try {
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Auto
            StreamResolver.AudioQuality.onWifi = true
            assertEquals(251, StreamResolver.chooseAudio(data(listOf(aac139, aac140, opus250, opus251)))?.itag)
            assertEquals(251, StreamResolver.chooseAudio(data(listOf(aac141, opus251)))?.itag)
            assertEquals(140, StreamResolver.chooseAudio(data(listOf(aac139, aac140)))?.itag)
            assertEquals(141, StreamResolver.chooseAudio(data(listOf(aac139, aac141)))?.itag)
            assertEquals(140, StreamResolver.chooseAudio(data(listOf(aac139, aac140, opus250)))?.itag)
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Best
            StreamResolver.AudioQuality.onWifi = false
            assertEquals(251, StreamResolver.chooseAudio(data(listOf(aac139, aac140, opus251)))?.itag)
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Auto
            StreamResolver.AudioQuality.onWifi = false
            assertEquals(139, StreamResolver.chooseAudio(data(listOf(aac139, aac140, opus251)))?.itag)
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Saver
            StreamResolver.AudioQuality.onWifi = true
            assertEquals(139, StreamResolver.chooseAudio(data(listOf(aac139, aac140, opus251)))?.itag)
        } finally {
            StreamResolver.AudioQuality.current = previous
            StreamResolver.AudioQuality.onWifi = previousWifi
        }
        val resolver = source("player/StreamResolver.kt")
        assertTrue(resolver.contains("const val ITAG_OPUS_160 = 251"))
        assertTrue(resolver.contains("const val ITAG_AAC_128 = 140"))
        assertTrue(resolver.contains("pool.filter { it.itag == ITAG_OPUS_160 }"))
        assertFalse("Wi-Fi must not be limited to the mp4/AAC pool", resolver.contains("val mp4 = withUrl.filter { it.mime.contains(\"mp4\") }"))
        // Changing the quality drops the urls worked out for the old quality.
        assertTrue(source("data/SettingsStore.kt").contains("if (changed) com.velomusic.app.player.StreamUrlCache.clear()"))
        // A low-quality upload is never chosen while a real recording or lyric video exists.
        assertTrue(OfficialAudio.isLowQualityUpload("TWICE - What Is Love? (저음질)"))
        assertTrue(OfficialAudio.isLowQualityUpload("What Is Love (low quality audio)"))
        val song = Track(
            id = "itunes:1449079161", title = "What Is Love?", artist = "TWICE", album = "Summer Nights",
            durationSec = 228, kind = TrackKind.MUSIC, match = "What Is Love? TWICE"
        )
        val web = webRowsFromFixture("web_whatislove.json")
        val low = Track(id = "LLLLLLLLLLL", title = "TWICE - What Is Love? (저음질)", artist = "TWICE", sourceChannel = "TWICE", kind = TrackKind.VIDEO, durationSec = 228)
        assertEquals(4, OfficialAudio.playbackTier(low, "TWICE", "TWICE", "What Is Love?", 228))
        assertEquals("ipOih_lghwo", ITunes.pick(song, web + low)?.id)
    }

    // ---- v1.1.10: Luo Lei (Douyin Remix) / DJ XS — a version-titled song can be played ----

    @Test
    fun luoLeiDouyinRemixIsMatchedToItsYoutubeUploadAndVersionWordsRule() {
        // The listener's report: "Luo Lei (Douyin Remix)" / DJ XS, 1:46 — a song whose own
        // title carries "Remix". The live www.youtube.com WEB answer (2026-12-24) has fan
        // uploads only: 6sRa2paEz74 (1:48, Brydid), yXzF9ZzK-tU (1:45, CryingAudio),
        // FDPLFuIW-8s (1:46, "Chaotic Edit"), plus slowed/sped-up/8D/1-hour versions.
        val song = Track(
            id = "itunes:luolei0001", title = "Luo Lei (Douyin Remix)", artist = "DJ XS",
            durationSec = 106, kind = TrackKind.MUSIC, match = "Luo Lei (Douyin Remix) DJ XS"
        )
        // The word the target title already has is not a version difference.
        assertTrue(OfficialAudio.isVersionTitled(song.title))
        assertFalse("Remix in the song's own title is not an extra rework", OfficialAudio.isRework("Luo Lei (Douyin Remix) - DJ XS", "Brydid", song.title))
        assertTrue("a Remix upload is blocked when the original is asked for", OfficialAudio.isRework("Luo Lei (Douyin Remix) - DJ XS", "Brydid", "Luo Lei"))
        assertFalse(OfficialAudio.isStage("Luo Lei (Live) - DJ XS", "x", "Luo Lei (Live)"))
        assertTrue(OfficialAudio.isStage("Luo Lei (Live) - DJ XS", "x", "Luo Lei"))
        assertFalse(OfficialAudio.isInstrumental("Luo Lei (Inst.)", "x", "Luo Lei (Inst.)"))
        assertTrue(OfficialAudio.isInstrumental("Luo Lei (Inst.)", "x", "Luo Lei"))
        // Extra versions of the remix are still refused.
        assertTrue(OfficialAudio.isRework("Luo Lei (Douyin Remix) - DJ XS (slowed + reverbed)", "x", song.title))
        assertTrue(OfficialAudio.isInstrumental("Luo Lei (Douyin Remix) 8D Audio", "x", song.title))

        val good = Track(
            id = "6sRa2paEz74", title = "Luo Lei (Douyin Remix) - DJ XS | How It Feels To Cook A Yummy Meal As A Boy |",
            artist = "Brydid", sourceChannel = "Brydid", kind = TrackKind.VIDEO, durationSec = 108
        )
        val alt = Track(
            id = "yXzF9ZzK-tU", title = "Luo Lei (DOUYIN REMIX) của DJ XS",
            artist = "CryingAudio", sourceChannel = "CryingAudio", kind = TrackKind.VIDEO, durationSec = 105
        )
        val edit = Track(id = "FDPLFuIW-8s", title = "LUO LEI (Douyin Remix) - Chaotic Edit", artist = "APYZZ", sourceChannel = "APYZZ", kind = TrackKind.VIDEO, durationSec = 106)
        val slowed = Track(id = "jJj7KCRfkAk", title = "Luo Lei (Douyin Remix) - DJ XS (slowed + reverbed)", artist = "aidan", sourceChannel = "aidan", kind = TrackKind.VIDEO, durationSec = 119)
        val spedUp = Track(id = "PeBJeld2-0I", title = "Dj XS - Luo Lei (Douyin remix speed up)", artist = "bebo gamer", sourceChannel = "bebo gamer", kind = TrackKind.VIDEO, durationSec = 157)
        val eightD = Track(id = "rBfVV61XuFY", title = "Luo Lei (Douyin Remix) 8D Audio", artist = "Fleya", sourceChannel = "Fleya", kind = TrackKind.VIDEO, durationSec = 106)
        val long = Track(id = "2I7Pc2pZ0aQ", title = "Luo Lei 落淚 (Super Slowed) 1 hour", artist = "Tlend2", sourceChannel = "Tlend2", kind = TrackKind.VIDEO, durationSec = 3633)

        assertTrue(OfficialAudio.allowsVersionUpload(song, good))
        assertFalse(OfficialAudio.contradictedBy(song, good))
        assertTrue(OfficialAudio.allowsVersionUpload(song, alt))
        assertFalse(OfficialAudio.allowsVersionUpload(song, edit))
        assertFalse(OfficialAudio.allowsVersionUpload(song, slowed))
        assertFalse(OfficialAudio.allowsVersionUpload(song, spedUp))
        assertFalse(OfficialAudio.allowsVersionUpload(song, eightD))
        assertFalse(OfficialAudio.allowsVersionUpload(song, long))
        // The picker chooses the same Douyin Remix upload; the slowed/8D/1-hour versions are out.
        val picked = ITunes.pick(song, listOf(long, eightD, spedUp, slowed, edit, alt, good))
        assertNotNull("Luo Lei (Douyin Remix) must be playable", picked)
        assertTrue(picked!!.id in setOf("6sRa2paEz74", "yXzF9ZzK-tU"))
        assertEquals("Luo Lei (Douyin Remix)", picked.title)
        assertEquals("DJ XS", picked.artist)
        assertNull(ITunes.pick(song, listOf(slowed, spedUp, eightD, long)))
        assertNull(ITunes.pick(song, listOf(edit)))
        // The official-sources picker follows the same rule.
        val sources = com.velomusic.app.data.OfficialSources.pick(song, listOf(edit, slowed, good))
        assertNotNull(sources)
        assertEquals("6sRa2paEz74", sources!!.id)
        // Assist: the remix title is not filtered out of recommendations or the search gate.
        assertTrue(OfficialAudio.isSearchableSong(good.title, good.sourceChannel!!, song.title))
        assertTrue(OfficialAudio.isOfficialMusic(good.title, "", "DJ XS", song.title))
        assertTrue(source("net/OfficialAudio.kt").contains("fun allowsVersionUpload(song: Track, candidate: Track): Boolean"))
        assertTrue(source("net/ITunes.kt").contains("OfficialAudio.allowsVersionUpload(song, it)"))
        assertTrue(source("data/OfficialSources.kt").contains("OfficialAudio.allowsVersionUpload(song, it)"))
    }

    @Test
    fun repeatedIoUnspecifiedSwitchesToAnotherVideoIdInsteadOfLooping() {
        // v1.1.10: the main-app log showed ERROR_CODE_IO_UNSPECIFIED twice on the same
        // videoId (retry 1/4 → NextItem), then skipping the song. Lite now demotes the client
        // and, on the second failure of the same id, asks for another upload of the song.
        assertTrue(PlaybackErrors.isIoUnspecified("ERROR_CODE_IO_UNSPECIFIED"))
        assertFalse(PlaybackErrors.isIoUnspecified("ERROR_CODE_IO_BAD_HTTP_STATUS"))
        assertFalse(PlaybackErrors.shouldSwitchVideo("ERROR_CODE_IO_UNSPECIFIED", 1))
        assertTrue(PlaybackErrors.shouldSwitchVideo("ERROR_CODE_IO_UNSPECIFIED", 2))
        assertFalse(PlaybackErrors.shouldSwitchVideo("ERROR_CODE_IO_BAD_HTTP_STATUS", 3))
        assertEquals(2, PlaybackErrors.ALTERNATE_AFTER)
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("PlaybackErrors.shouldSwitchVideo(error.errorCodeName, streak) && tryAlternateVideo(id)"))
        assertTrue(pm.contains("StreamResolver.penalizeAgent(it)"))
        assertTrue(pm.contains("ITunes.matchAlternate(row, exclude)"))
        assertTrue(pm.contains("skipToNextItem(id, \"대체 음원 없음\")"))
        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("suspend fun matchAlternate("))
        assertTrue(itunes.contains("it.id !in excludeIds"))
        assertTrue(source("player/PlaybackErrors.kt").contains("const val ALTERNATE_AFTER = 2"))
    }

    @Test
    fun nextSongGapIsCountedBeforeTheFirstSoundInsteadOfCuttingTheSong() {
        // v1.1.10: "다음 노래 자동 재생 간격"(1초) used to pause right after the next song
        // had started to sound. The gap is now counted at the end of the finished item, with
        // ExoPlayer's pauseAtEndOfMediaItems, before the next song's first sound.
        assertTrue(TrackGap.countsBeforeNext(1))
        assertTrue(TrackGap.countsBeforeNext(3))
        assertFalse(TrackGap.countsBeforeNext(0))
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("private fun applyGapPolicy()"))
        assertTrue(pm.contains("instance.setPauseAtEndOfMediaItems(want)"))
        assertTrue(pm.contains("Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM"))
        assertTrue(pm.contains("runCatching { beginGapAtEndOfItem() }"))
        val gapFn = pm.substringAfter("private fun beginGapAtEndOfItem()").substringBefore("private fun holdForGap()")
        assertTrue(gapFn.contains("delay(gap * 1000L)"))
        assertTrue(gapFn.contains("runCatching { p.play() }"))
        assertFalse("the gap must not pause a song that already started", gapFn.contains("pause()"))
        val hold = pm.substringAfter("private fun holdForGap()").substringBefore("// ------------------------------------------------------------------\n    // Listeners")
        assertTrue("the old post-transition pause stands down when the pre-gap holds", hold.contains("if (runCatching { exo?.pauseAtEndOfMediaItems }.getOrNull() == true) return"))
        assertTrue(pm.contains("runCatching { applyGapPolicy() }"))
        // The setting exists in Lite (설정 0~3초, 기본 0) and is read live by the manager.
        assertTrue(source("data/SettingsStore.kt").contains("var autoPlayGapSec: Int"))
        assertTrue(source("ui/SettingsV201.kt").contains("settings.autoPlayGapSec = seconds"))
    }

    // ---- v1.1.10: Korean song lyrics fall back to the English iTunes US spelling ----

    @Test
    fun koreanLyricsFindEnglishAliasAndSplitArtistQueries() {
        // The listener's screenshot: 눈 / 릴타치 & 호치키스 (206s) - every provider said 가사 없음.
        // Live: LRCLIB "눈 + 릴타치 & 호치키스" = 0, but "q=Lil tachi Snow" = 6 files, 206.0s exact.
        val track = Track(id = "u9Hr8g7cKzc", title = "눈", artist = "릴타치 & 호치키스", durationSec = 206, kind = TrackKind.MUSIC)
        assertEquals(listOf("릴타치", "호치키스"), ITunes.splitArtistNames("릴타치 & 호치키스"))
        assertEquals(listOf("Lil tachi", "HOTCHKISS"), ITunes.splitArtistNames("Lil tachi & HOTCHKISS"))
        assertEquals(listOf("Lil tachi", "HOTCHKISS"), ITunes.splitArtistNames("Lil tachi feat. HOTCHKISS"))
        val roman = ITunes.artistRomanQueries("릴타치 & 호치키스")
        assertTrue("riltachi is tried on the US store", roman.contains("riltachi"))
        assertTrue(roman.none { it.contains("릴") || it.contains("호") })

        // The US answer Snow / Lil tachi & HOTCHKISS at the same length is the alias.
        val snow = Track(id = "itunes:1638101788", title = "Snow", artist = "Lil tachi & HOTCHKISS", durationSec = 206, kind = TrackKind.MUSIC)
        val names = ITunes.alternateNames(track, listOf(snow))
        assertTrue("눈 → Snow / Lil tachi & HOTCHKISS", names.any { it.first == "Snow" && it.second.contains("HOTCHKISS", true) })
        // A different length is not the same recording.
        assertTrue(ITunes.alternateNames(track, listOf(snow.copy(durationSec = 185))).isEmpty())

        // Lyric candidates now include the split artist (Lil tachi Snow).
        val alt = track.copy(title = "Snow", artist = "Lil tachi & HOTCHKISS", id = "u9Hr8g7cKzc#alt:Snow")
        val cands = LyricsRepository.candidates(alt)
        assertTrue("full credit", cands.any { it.first == "Snow" && it.second == "Lil tachi & HOTCHKISS" })
        assertTrue("split artist", cands.any { it.first == "Snow" && it.second == "Lil tachi" })
        assertTrue("split artist 2", cands.any { it.first == "Snow" && it.second == "HOTCHKISS" })
        assertTrue(LyricsRepository.freeSearchQueries(alt).any { it == "Snow Lil tachi" })
        assertTrue(LyricsRepository.candidates(track).any { it.first == "눈" && it.second == "릴타치 & 호치키스" })

        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("private suspend fun storeLookupEnglish("))
        assertTrue(itunes.contains("country=us&lang=en_us"))
        assertTrue(itunes.contains("artistRomanQueries(track.artist)"))
        assertTrue(itunes.contains("abs(it.durationSec - seconds) <= 3"))
        assertTrue(source("net/LyricsRepository.kt").contains("ITunes.splitArtistNames(track.artist)"))

        // Live (iTunes US, 2026-12-24): the Korean row finds its English spelling.
        runBlocking {
            val live = ITunes.alternateTitles(track, 206_000L)
            println("눈 -> " + live.joinToString { "${it.first} / ${it.second}" })
            assertTrue("Snow / Lil tachi & HOTCHKISS", live.any { it.first.equals("Snow", true) && it.second.lowercase().contains("hotchkiss") })
            val byId = ITunes.alternateTitles(track.copy(id = "itunes:1638101788"), 206_000L)
            assertTrue("by Apple id", byId.any { it.first.equals("Snow", true) })
        }
    }

    // ---- v1.1.10: 비슷한 아티스트 comes from real relations, not the listener's library ----

    @Test
    fun similarArtistsUseRealRelationsNotListenersHistory() {
        val library = LibraryState(
            favorites = listOf(Track(id = "f1", title = "SUPADOPA", artist = "아야츠노 유니", kind = TrackKind.MUSIC)),
            recent = listOf(
                Track(id = "r1", title = "Magnetic", artist = "아일릿", kind = TrackKind.MUSIC),
                Track(id = "r2", title = "Mine", artist = "이오몽", kind = TrackKind.MUSIC)
            ),
            playlists = listOf(
                Playlist(
                    id = "p1", name = "내 플리",
                    tracks = listOf(
                        Track(id = "p2", title = "y", artist = "이오몽", kind = TrackKind.MUSIC),
                        Track(id = "p3", title = "눈", artist = "릴타치", kind = TrackKind.MUSIC)
                    )
                )
            )
        )
        val rows = listOf(
            Track(id = "s1", title = "눈 (feat. 기리보이)", artist = "릴타치", kind = TrackKind.MUSIC),
            Track(id = "s2", title = "Camp", artist = "릴타치 & 호치키스", kind = TrackKind.MUSIC),
            Track(id = "s3", title = "Some", artist = "Leellamarz", kind = TrackKind.MUSIC)
        )
        val related = listOf(ArtistCatalog.ArtistRef("pH-1", null, "비슷한 아티스트"))
        val result = ArtistCatalog.similarArtists("릴타치", library, rows, related = related)
        val names = result.map { it.name }
        assertEquals("external related leads", "pH-1", names.first())
        assertTrue("featured artist: $names", "기리보이" in names)
        assertTrue("collaboration credit split: $names", "호치키스" in names)
        assertTrue("other official artist: $names", "Leellamarz" in names)
        assertFalse("own listening history must never fill the shelf: $names", names.any { it.contains("아야츠노") || it.contains("아일릿") || it.contains("이오몽") })
        assertTrue(result.all { it.reason == "비슷한 아티스트" })
        // With no real relation the list is empty and the page hides the section.
        assertTrue(ArtistCatalog.similarArtists("릴타치", library, emptyList(), related = emptyList()).isEmpty())
        val cat = source("data/ArtistCatalog.kt")
        val sim = cat.substringAfter("fun similarArtists(").substringBefore("data class Collaborator")
        assertFalse("no playlist fallback", sim.contains("library.playlists"))
        assertFalse("no favorites fallback", sim.contains("library.favorites"))
        assertFalse("no recent fallback", sim.contains("library.recent"))
        assertFalse("no 함께 듣는 아티스트 label", cat.contains("함께 듣는 아티스트"))
        assertTrue(cat.contains("fun collaborators(artist: String, rows: List<Track>): List<Collaborator>"))
        assertTrue(source("ui/ArtistScreen.kt").contains("if (similar.isNotEmpty())"))
        assertTrue(source("ui/ArtistScreen.kt").contains("others = page?.songs.orEmpty() + page?.videos.orEmpty()"))

        // Deezer /artist/{id}/related is the first real relation.
        val deezer = source("net/Deezer.kt")
        assertTrue(deezer.contains("/artist/\$id/related?limit=\$limit"))
        assertTrue(deezer.contains("suspend fun relatedArtists(name: String, limit: Int = 8): List<Related>"))
        assertTrue(source("MainViewModel.kt").contains("com.velomusic.app.net.Deezer.relatedArtists(key, 8)"))
        assertTrue(source("MainViewModel.kt").contains("ArtistRef(ref.name, ref.image, \"비슷한 아티스트\")"))
        val rel = Deezer.parseRelated(
            """{"data":[{"name":"pH-1","picture_medium":"https://x/p.jpg"},{"name":"Penomeco","picture_medium":"https://x/q.jpg"}]}""",
            8
        )
        assertEquals(listOf("pH-1", "Penomeco"), rel.map { it.name })
        assertEquals("https://x/p.jpg", rel.first().image)
        assertEquals(61582522L, Deezer.parseArtistId("""{"data":[{"id":1,"name":"Ritchie Valens"},{"id":61582522,"name":"Lil tachi"}]}""") { it.contains("Lil tachi") })

        // Live (Deezer, 2026-12-24): Leellamarz → pH-1, Penomeco, Giriboy…
        runBlocking {
            val live = Deezer.relatedArtists("Leellamarz", 5)
            println("Deezer related: " + live.joinToString { it.name })
            assertTrue(live.isNotEmpty())
            assertTrue(live.any { it.name.equals("pH-1", true) })
        }
    }
}
