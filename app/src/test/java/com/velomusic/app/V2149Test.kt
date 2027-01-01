package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.ArtistPhotos
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.HomeCache
import com.velomusic.app.data.HomeMerge
import com.velomusic.app.data.HomeSession
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.MusicSection
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.StatsMemo
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.OfficialAudio
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v2.14.9: the stutter when the app is reopened ("처음 키면 괜찮은데 앱을 껐다가 다시 들어가면
 * 버벅거려").
 *
 * The diagnosis found seven places where a re-entry repeated work the first launch had never
 * had to do. These tests pin each fix: the word rules compiled once and remembered, the
 * one-shot intents cleared after use, the cached page awaited instead of raced over, the
 * process page reused inside its window, the bounded shelf cache, the mini player's
 * playhead read removed, the month digest never computed on the caller's thread, and the
 * service's loops stopped with the service.
 */
@RunWith(RobolectricTestRunner::class)
class V2149Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun file(vararg names: String): String = sequenceOf(*names)
        .map(::File)
        .firstOrNull { it.isFile }?.readText() ?: error("${names.first()} not found")

    private fun source(path: String): String = file(
        "src/main/java/com/velomusic/app/$path",
        "app/src/main/java/com/velomusic/app/$path"
    )

    private fun track(id: String, title: String, artist: String = "가수"): Track = Track(
        id = id,
        title = title,
        artist = artist,
        kind = TrackKind.MUSIC
    )

    @After
    fun cleanUp() {
        OfficialAudio.clearMemoForTest()
        HomeCache.clear(context)
        HomeSession.resetForTest()
        ArtistPhotos.resetForTest()
        StatsMemo.clearForTest()
        AppIntents.openSettings.value = 0
        AppIntents.openUpdate.value = 0
        AppIntents.openMoment.value = 0
        AppIntents.start.value = null
        AppIntents.report.value = null
        AppIntents.creamImport.value = null
        AppIntents.musicLink.value = null
        AppIntents.audioFile.value = null
        AppIntents.playFromSearch.value = null
    }

    // ------------------------------------------------------------------
    // 1. The word rules: precompiled patterns, same answers, remembered per row
    // ------------------------------------------------------------------

    @Test
    fun `the word rules give the same answers with precompiled patterns`() {
        assertTrue(OfficialAudio.isInstrumental("Song (Instrumental)", "", "Song"))
        assertTrue(OfficialAudio.isInstrumental("Song (MR)", "", "Song"))
        assertFalse(OfficialAudio.isInstrumental("Instrumental Love", "", "Instrumental Love"))
        assertTrue(OfficialAudio.isStage("Live Forever (Live at Wembley)", "", "Live Forever"))
        assertFalse(OfficialAudio.isStage("Live Forever", "", "Live Forever"))
        assertFalse(OfficialAudio.isStage("Olive Tree", "", ""))
        assertTrue(OfficialAudio.isRework("Song (Acoustic)", "", "Song"))
        assertTrue(OfficialAudio.isNonMusic("Song (Reaction)", "Song"))
        assertTrue(OfficialAudio.isLocalized("Song (Japanese Ver.)", "Song"))
        assertTrue(OfficialAudio.isForeignVersion("하루하루 (Japanese Ver.)", "", "하루하루"))
        assertFalse(OfficialAudio.isForeignVersion("하루하루", "Stand Up", "하루하루"))
        assertFalse(OfficialAudio.isLocalized("Japanese", "Japanese"))

        assertTrue(OfficialAudio.isOfficialMusic("Song", "", "Artist"))
        assertTrue(OfficialAudio.isOfficialMusic("Live Forever", "Oasis - Topic", "Oasis", "Live Forever"))
        assertFalse(
            OfficialAudio.isOfficialMusic(
                "ILLIT - 체포하겠어 [잇츠라이브]", "MBCkpop", "ILLIT", "체포하겠어"
            )
        )
        assertTrue(OfficialAudio.isOfficialMusic("체포하겠어 Official Video", "HYBE LABELS", "ILLIT", "체포하겠어"))

        // The latin words still match only as whole words: "live" is not in "Olive Tree".
        assertEquals("song", OfficialAudio.titleShape("Song"))
        assertEquals("haruharu", OfficialAudio.titleShape("하루하루"))
    }

    @Test
    fun `the word patterns are built once and the gate is remembered per row`() {
        val src = source("net/OfficialAudio.kt")
        val countBody = src.substringAfter("private fun countWord(").substringBefore("// The other patterns")
        assertTrue(countBody.contains("val regex = latinWordRegex[word]"))
        assertFalse(countBody.contains("val escaped = Regex.escape(word)"))
        // The word patterns are built once, lazily, from the constant lists.
        assertTrue(src.contains("private val latinWordRegex: Map<String, Regex> by lazy {"))

        OfficialAudio.clearMemoForTest()
        assertEquals(0, OfficialAudio.memoSizeForTest())
        val row = track("video00001", "Song (Instrumental)", "가수").copy(sourceChannel = "가수")
        assertTrue(OfficialAudio.isInstrumentalRow(row))
        assertEquals(1, OfficialAudio.memoSizeForTest())
        // The second call reads the remembered answer instead of growing the map.
        assertTrue(OfficialAudio.isInstrumentalRow(row))
        assertEquals(1, OfficialAudio.memoSizeForTest())

        assertTrue(OfficialAudio.isOfficialMusic("체포하겠어", "", "ILLIT"))
        assertEquals(2, OfficialAudio.memoSizeForTest())
        // The song's own title is part of the question: "Live" is a stage for an unnamed
        // song but the song "Live" itself when the title is given.
        OfficialAudio.clearMemoForTest()
        assertFalse(OfficialAudio.isOfficialMusic("Live", "Artist", "Artist", ""))
        assertTrue(OfficialAudio.isOfficialMusic("Live", "Artist", "Artist", "Live"))
        // The map is bounded.
        assertTrue(src.contains("private const val MEMO_LIMIT = 4096"))
    }

    // ------------------------------------------------------------------
    // 2. AppIntents: handled once, not replayed by a recreated Activity
    // ------------------------------------------------------------------

    @Test
    fun `a handled request is cleared from the process flows`() {
        AppIntents.openSettings.value = 1
        AppIntents.consumeOpenSettings(1)
        assertEquals(0, AppIntents.openSettings.value)

        AppIntents.openUpdate.value = 2
        AppIntents.consumeOpenUpdate(2)
        assertEquals(0, AppIntents.openUpdate.value)

        AppIntents.openMoment.value = 3
        AppIntents.consumeOpenMoment(3)
        assertEquals(0, AppIntents.openMoment.value)

        AppIntents.requestStart("mix")
        AppIntents.consumeStart()
        assertNull(AppIntents.start.value)

        val song = track("video00002", "노래")
        AppIntents.requestReport(song, "sync")
        AppIntents.consumeReport()
        assertNull(AppIntents.report.value)

        AppIntents.requestCreamImport("payload")
        AppIntents.consumeCream()
        assertNull(AppIntents.creamImport.value)

        AppIntents.requestMusicLink("https://music.youtube.com/watch?v=abc")
        AppIntents.consumeMusicLink()
        assertNull(AppIntents.musicLink.value)

        AppIntents.requestAudioFile("content://media/1")
        AppIntents.consumeAudioFile()
        assertNull(AppIntents.audioFile.value)

        AppIntents.requestPlayFromSearch("여행")
        AppIntents.consumePlayFromSearch()
        assertNull(AppIntents.playFromSearch.value)
    }

    @Test
    fun `an older request's cleanup does not wipe a newer one`() {
        AppIntents.requestMusicLink("https://youtu.be/first")
        val first = AppIntents.musicLink.value
        AppIntents.requestMusicLink("https://youtu.be/second")
        AppIntents.consumeMusicLink(first)
        val still = AppIntents.musicLink.value
        assertNotNull(still)
        assertEquals("https://youtu.be/second", still!!.url)

        AppIntents.openSettings.value = 1
        AppIntents.openSettings.value = 2
        AppIntents.consumeOpenSettings(1)
        assertEquals(2, AppIntents.openSettings.value)
        AppIntents.consumeOpenSettings(2)
        assertEquals(0, AppIntents.openSettings.value)
    }

    @Test
    fun `every intent consumer in the shell clears what it handled`() {
        val app = source("ui/App.kt")
        for (call in listOf(
            "consumeOpenSettings", "consumeOpenUpdate", "consumeCream", "consumeReport",
            "consumeOpenMoment", "consumeMusicLink", "consumeAudioFile",
            "consumePlayFromSearch", "consumeStart"
        )) {
            assertTrue("$call missing", app.contains("AppIntents.$call("))
        }
        // The two suspending handlers run their work in the composition's scope so clearing
        // the key does not cancel the work it just started.
        val update = app.substringAfter("val openUpdateSignal by").substringBefore("// A playlist handed over")
        assertTrue(update.contains("AppIntents.consumeOpenUpdate(signal)"))
        assertTrue(update.contains("scope.launch {"))
        val cream = app.substringAfter("val creamRequest by").substringBefore("val reportRequest by")
        assertTrue(cream.contains("AppIntents.consumeCream(request)"))
        assertTrue(cream.contains("scope.launch {"))
    }

    // ------------------------------------------------------------------
    // 3 & 4. The cache race, the process page, the bounded shelves
    // ------------------------------------------------------------------

    @Test
    fun `the cached page is awaited once instead of raced over`() {
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("private var cacheJob: kotlinx.coroutines.Deferred<List<MusicSection>>?"))
        assertTrue(vm.contains("private suspend fun awaitCachedHome()"))
        // Both paths read through the same deferred.
        assertTrue(vm.contains("val cached = awaitCachedHome()"))
        // The placeholders are only published after the cache was awaited into _home.
        val load = vm.substringAfter("fun loadHome(force: Boolean = false)").substringBefore("private suspend fun buildHome")
        val cacheAt = load.indexOf("awaitCachedHome()")
        val placeholderAt = load.indexOf("publish(HomeRows.placeholders())")
        assertTrue(cacheAt in 0 until placeholderAt)
    }

    @Test
    fun `an Activity recreated inside the window reuses the page the process built`() {
        HomeSession.resetForTest()
        HomeSession.remember(listOf(MusicSection("빠르게 선택", tracks = listOf(track("v1", "곡")))), now = 1_000L)
        assertTrue(HomeSession.isFresh(1_000L))
        assertTrue(HomeSession.isFresh(1_000L + HomeSession.REBUILD_MS - 1))
        assertFalse(HomeSession.isFresh(1_000L + HomeSession.REBUILD_MS))
        assertNotNull(HomeSession.recent(1_000L))
        assertNull(HomeSession.recent(1_000L + HomeSession.REBUILD_MS))

        HomeSession.rememberCharts(listOf(MusicSection("차트", tracks = emptyList())), now = 1_000L)
        assertTrue(HomeSession.chartsFresh(1_000L + 1_000L))
        assertFalse(HomeSession.chartsFresh(1_000L + HomeSession.CHARTS_MS))

        HomeSession.forget()
        assertNull(HomeSession.sections)
        assertFalse(HomeSession.isFresh(1_000L))

        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("if (!force && HomeSession.isFresh())"))
        assertTrue(vm.contains("HomeSession.remember(reducedFinal)"))
        assertTrue(vm.contains("HomeSession.rememberCharts(it)"))
        assertTrue(vm.contains("HomeSession.recent()?.let { UiState.Ready(it) } ?: UiState.Loading"))
    }

    @Test
    fun `the saved page is capped and old shelves are dropped first`() {
        HomeCache.clear(context)
        val many = (1..(HomeCache.MAX_SECTIONS + 4)).map { i ->
            MusicSection("선반 $i", tracks = listOf(track("v$i", "곡 $i")))
        }
        HomeCache.save(context, many)
        val read = HomeCache.load(context)
        assertEquals(HomeCache.MAX_SECTIONS, read.size)
        assertEquals("선반 1", read.first().title)
        assertEquals("선반 ${HomeCache.MAX_SECTIONS}", read.last().title)

        // fill(): a stale shelf the new answer no longer names leaves from the end first,
        // and a shelf that arrived with this answer always stays.
        val shown = (1..HomeCache.MAX_SECTIONS).map { i ->
            MusicSection("옛 선반 $i", tracks = listOf(track("o$i", "옛 곡 $i")))
        }
        val fresh = MusicSection("새 선반", tracks = listOf(track("n1", "새 곡")))
        val filled = HomeMerge.fill(shown, listOf(fresh))
        assertEquals(HomeCache.MAX_SECTIONS, filled.size)
        assertTrue(filled.any { it.title == "새 선반" })
        assertFalse(filled.any { it.title == "옛 선반 ${HomeCache.MAX_SECTIONS}" })

        val cards = (1..(HomeCache.MAX_SECTIONS + 2)).map { i ->
            MusicSection("카드 $i", cards = listOf(BrowseCard(id = "c$i", title = "t", subtitle = "s", thumbnail = null, pageType = "YT")))
        }
        HomeCache.save(context, cards)
        assertEquals(HomeCache.MAX_SECTIONS, HomeCache.load(context).size)
    }

    // ------------------------------------------------------------------
    // 5. The mini player and the playhead
    // ------------------------------------------------------------------

    @Test
    fun `the mini player does not read the playhead`() {
        val components = source("ui/Components.kt")
        val miniWhole = components.substringAfter("fun MiniPlayer(\n").substringBefore("fun MiniPlayerRow")
        // Code lines only: the comment above records why the playhead is not read here.
        val mini = miniWhole.lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")
        assertTrue(mini.isNotBlank() && miniWhole.length < components.length)
        assertFalse(mini.contains("rememberPlaybackPosition"))
        assertFalse(mini.contains("val position ="))
        assertFalse(mini.contains("val duration ="))

        val app = source("ui/App.kt")
        assertTrue(app.contains("private data class MiniBar("))
        assertTrue(app.contains(".distinctUntilChanged()"))
        val live = app.substringAfter("private fun LiveMiniPlayer(").substringBefore("private fun LiveTabletNowPlayingBar")
        assertTrue(live.contains("miniPlayerBars()"))
        assertFalse(live.contains("PlaybackManager.state.collectAsStateWithLifecycle()"))
        // The mini player itself still draws the same row (design unchanged).
        assertTrue(components.contains("MiniPlayerRow("))
        // v2.15.27: the collapsed mini player's glass reads its strength from GlassBarStyle
        // (36dp blur), the same object the bottom capsule bar is built from.
        assertTrue(components.contains("blurRadius = GlassBarStyle.BLUR_RADIUS_DP.dp"))
    }

    // ------------------------------------------------------------------
    // 6. The month digest is not computed on the composition thread
    // ------------------------------------------------------------------

    @Test
    fun `lastMonth never walks the library on the caller's thread`() {
        StatsMemo.clearForTest()
        val now = 1_767_000_000_000L
        val library = LibraryState(
            playEvents = listOf(
                PlayEvent(
                    id = "e1",
                    trackId = "yt:aaaaaaaaaaa",
                    title = "여행",
                    artist = "가수",
                    thumbnail = null,
                    startedAt = now - 10_000L,
                    listenedMs = 180_000L
                )
            )
        )
        val empty = StatsMemo.lastMonth(library, now)
        assertEquals(0, empty.plays)
        assertEquals("", empty.key)
        assertNull("lastMonth computed the digest", StatsMemo.peekMonth(library, now))

        val computed = StatsMemo.monthOf(library, now)
        assertTrue(computed.plays >= 0)
        assertNotNull(StatsMemo.peekMonth(library, now))
        assertEquals(computed.key, StatsMemo.lastMonth(library, now).key)

        val src = source("data/StatsMemo.kt")
        val body = src.substringAfter("fun lastMonth(").substringBefore("@Synchronized\n    fun clearForTest")
        assertFalse(body.contains("Monthly.of("))
        assertTrue(body.contains("monthValue ?: MonthDigest()"))
    }

    // ------------------------------------------------------------------
    // 7. detach stops the service loops
    // ------------------------------------------------------------------

    @Test
    fun `detach cancels the watchdog the listen ticker and the session writer`() {
        val pm = source("player/PlaybackManager.kt")
        val detach = pm.substringAfter("fun detach() {").substringBefore("fun ensureController(")
        assertTrue(detach.contains("watchdog?.cancel()"))
        assertTrue(detach.contains("watchdog = null"))
        assertTrue(detach.contains("listenJob?.cancel()"))
        assertTrue(detach.contains("listenJob = null"))
        assertTrue(detach.contains("sessionJob?.cancel()"))
        assertTrue(detach.contains("sessionJob = null"))
        // The warm-up of the first play is not repeated by a recreated Activity.
        assertTrue(pm.contains("private const val WARM_FIRST_PLAY_MS = 60_000L"))
        val warm = pm.substringAfter("fun warmFirstPlay(").substringBefore("fun onForeground(")
        assertTrue(warm.contains("now - lastWarmPlayAt < WARM_FIRST_PLAY_MS"))
    }

    // ------------------------------------------------------------------
    // The rest of the hot path and the re-entry guards
    // ------------------------------------------------------------------

    @Test
    fun `the heavy home work runs off the main thread and the shelves are filtered once`() {
        val vm = source("MainViewModel.kt")
        // publish() orders, merges and filters on the Default lanes.
        val publish = vm.substringAfter("suspend fun publish(stage: List<MusicSection>)").substringBefore("if (shown.isEmpty()) publish(HomeRows.placeholders())")
        assertTrue(publish.contains("withContext(Dispatchers.Default)"))
        // quickPickSongs and freshPickSongs are dispatched to Default.
        assertTrue(vm.contains("private suspend fun quickPickSongs(network: Boolean = true): List<Track> = withContext(Dispatchers.Default)"))
        assertTrue(vm.contains("private suspend fun freshPickSongs(): List<Track> = withContext(Dispatchers.Default)"))
        // recSections remembers each section by identity.
        assertTrue(vm.contains("recSectionCache"))
        assertTrue(vm.contains("recSectionCache[section]?.let { return it }"))
        // The curation search is shared between the build and the foreground refresh.
        assertTrue(vm.contains("private suspend fun loadCurationCards(maxAgeMs: Long)"))
        assertTrue(vm.contains("curationDeferred"))
        assertTrue(vm.contains("loadCurationCards(15_000L)"))
        // VeloSync does not sync again on every Activity recreation.
        val sync = source("data/VeloSync.kt")
        assertTrue(sync.contains("lastStartSyncAt"))
        assertTrue(sync.contains("now - lastStartSyncAt >= MIN_INTERVAL_MS"))

        val taste = source("data/Taste.kt")
        assertTrue(taste.contains("private val whitespace = Regex(\"\\\\s+\")"))
        assertTrue(taste.contains("raw.orEmpty().trim().lowercase().replace(whitespace, \" \")"))
        assertTrue(taste.contains("val combined = DoubleArray(tracks.size)"))
        val order = taste.substringAfter("fun orderTracks(").substringBefore("fun orderCards(")
        assertFalse(order.contains("profile!!.trackScore(it.value) / best"))

        val home = source("ui/MusicHomeScreen.kt")
        val similar = home.substringAfter("internal fun similarTracks(").substringBefore("@Composable\nprivate fun RecommendCard")
        assertTrue(similar.contains("fun artistKey(name: String)"))
        assertTrue(similar.contains("affinity[artist]?.let { return it }"))
        assertFalse(similar.contains("affinity.entries.firstOrNull"))
    }

    @Test
    fun `the artist faces are remembered across launches`() {
        ArtistPhotos.resetForTest()
        ArtistPhotos.attach(context)
        ArtistPhotos.put("IU", "https://yt/iu.jpg")
        ArtistPhotos.markAsked("IU")
        ArtistPhotos.markAsked("없는가수")
        assertEquals("https://yt/iu.jpg", ArtistPhotos.get("IU"))
        assertTrue(ArtistPhotos.wasAsked("IU"))

        // A new process: memory is gone, the preferences come back.
        ArtistPhotos.reloadForTest()
        assertEquals("https://yt/iu.jpg", ArtistPhotos.get("IU"))
        assertTrue(ArtistPhotos.wasAsked("IU"))
        assertTrue(ArtistPhotos.wasAsked("없는가수"))
        // A miss is forgotten so a later launch can try again.
        ArtistPhotos.forgetAsked("없는가수")
        ArtistPhotos.reloadForTest()
        assertFalse(ArtistPhotos.wasAsked("없는가수"))
        assertEquals("https://yt/iu.jpg", ArtistPhotos.get("IU"))

        // The start-up thread and the photo lookup attach it, and the photo lookup persists.
        assertTrue(source("VeloApp.kt").contains("ArtistPhotos.attach(this)"))
        assertTrue(source("MainViewModel.kt").contains("ArtistPhotos.attach(context)"))
    }

    @Test
    fun `the release is 2_15_0`() {
        val gradle = file("build.gradle.kts", "app/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 87"))
        assertTrue(gradle.contains("versionName = \"2.15.32\""))
        // The blur and the thumbnail sizing the listener asked to keep are untouched.
        val glass = source("ui/Glass.kt")
        assertTrue(glass.contains("const val GlassBlurScale: Float = 0.6f"))
    }
}
