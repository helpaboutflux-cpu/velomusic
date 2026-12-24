package com.velomusic.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.AppShortcut
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.DailyMix
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.ui.Route
import com.velomusic.app.ui.routeForCard
import com.velomusic.app.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v2.15.2: the three actions VeloMusic offers as static shortcuts - and the ones Samsung
 * Modes and Routines lists under "앱 동작 실행".
 *
 *  1. 프로필 변경 opens the profile picker over the shell;
 *  2. 오늘의 믹스 재생 loads today's mix and starts it at once, cold start and onNewIntent;
 *  3. 검색 opens the search tab with the field focused.
 *
 * The shortcut XML, the manifest routing (including the media button receiver) and the
 * intent parsing are checked here.
 */
@RunWith(RobolectricTestRunner::class)
class V2152Test {

    private fun source(path: String): String = listOf(
        "src/main/java/com/velomusic/app/$path",
        "app/src/main/java/com/velomusic/app/$path"
    ).map(::File).firstOrNull { it.isFile }?.readText() ?: error("$path not found")

    private fun resource(path: String): String = listOf(
        "src/main/res/$path",
        "app/src/main/res/$path"
    ).map(::File).firstOrNull { it.isFile }?.readText() ?: error("$path not found")

    private fun manifest(): String = listOf(
        "src/main/AndroidManifest.xml",
        "app/src/main/AndroidManifest.xml"
    ).map(::File).firstOrNull { it.isFile }?.readText() ?: error("manifest not found")

    private fun gradle(): String = listOf("build.gradle.kts", "app/build.gradle.kts")
        .map(::File).firstOrNull { it.isFile }?.readText() ?: error("gradle not found")

    private fun track(id: String, title: String, artist: String = "가수"): Track = Track(
        id = id,
        title = title,
        artist = artist,
        kind = TrackKind.MUSIC
    )

    // ---- 1. the three ids and links --------------------------------------

    @Test
    fun eachShortcutHasItsOwnIdAndLink() {
        assertEquals("profile", AppShortcut.Action.Profile.id)
        assertEquals("mix", AppShortcut.Action.TodayMix.id)
        assertEquals("search", AppShortcut.Action.Search.id)
        assertEquals("velomusic://action/profile", AppShortcut.uriOf(AppShortcut.Action.Profile))
        assertEquals("velomusic://action/mix", AppShortcut.uriOf(AppShortcut.Action.TodayMix))
        assertEquals("velomusic://action/search", AppShortcut.uriOf(AppShortcut.Action.Search))
    }

    @Test
    fun aShortcutLinkNamesItsAction() {
        assertEquals(AppShortcut.Action.Profile, AppShortcut.parse("android.intent.action.VIEW", "velomusic://action/profile"))
        assertEquals(AppShortcut.Action.TodayMix, AppShortcut.parse("android.intent.action.VIEW", "velomusic://action/mix"))
        assertEquals(AppShortcut.Action.Search, AppShortcut.parse("android.intent.action.VIEW", "velomusic://action/search"))
        // The scheme and host are matched case-insensitively, as Android matches a VIEW data URI.
        assertEquals(AppShortcut.Action.Search, AppShortcut.parse("android.intent.action.VIEW", "VELOMUSIC://ACTION/SEARCH"))
        // Trailing slash and a query spelling of the id.
        assertEquals(AppShortcut.Action.TodayMix, AppShortcut.parse("android.intent.action.VIEW", "velomusic://action/mix/"))
        assertEquals(AppShortcut.Action.Search, AppShortcut.parse("android.intent.action.VIEW", "velomusic://action?action=search"))
        assertEquals(AppShortcut.Action.Profile, AppShortcut.parse("android.intent.action.VIEW", "velomusic://action?id=profile"))
    }

    @Test
    fun anExplicitActionOrExtraAlsoNamesTheShortcut() {
        assertEquals(AppShortcut.Action.Profile, AppShortcut.parse(AppShortcut.ACTION_PROFILE, null))
        assertEquals(AppShortcut.Action.TodayMix, AppShortcut.parse(AppShortcut.ACTION_TODAY_MIX, null))
        assertEquals(AppShortcut.Action.Search, AppShortcut.parse(AppShortcut.ACTION_SEARCH, null))
        assertEquals(AppShortcut.Action.TodayMix, AppShortcut.parse("android.intent.action.MAIN", null, "mix"))
        assertEquals(AppShortcut.Action.Profile, AppShortcut.parse(null, null, " profile "))
        assertEquals(AppShortcut.Action.Search, AppShortcut.parse("android.intent.action.VIEW", null, "search"))
    }

    @Test
    fun otherLinksAndExtrasAreNotTakenForAShortcut() {
        assertNull(AppShortcut.parse("android.intent.action.MAIN", null))
        assertNull(AppShortcut.parse("android.intent.action.VIEW", "velomusic://import?d=abc"))
        assertNull(AppShortcut.parse("android.intent.action.VIEW", "velomusic://moment"))
        assertNull(AppShortcut.parse("android.intent.action.VIEW", "velomusic://actions/profile"))
        assertNull(AppShortcut.parse("android.intent.action.VIEW", "https://music.youtube.com/watch?v=abc"))
        assertNull(AppShortcut.parse("android.intent.action.VIEW", "velomusic://action/unknown"))
        assertNull(AppShortcut.parse("com.velomusic.app.action.OTHER", null, "other"))
        assertNull(AppShortcut.parse(null, null, null))
    }

    @Test
    fun aShortcutIntentParsesThroughMainActivity() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("velomusic://action/mix"))
            .setClass(org.robolectric.RuntimeEnvironment.getApplication(), MainActivity::class.java)
        assertEquals(AppShortcut.Action.TodayMix, MainActivity.shortcutOf(intent))

        val explicit = Intent(AppShortcut.ACTION_SEARCH)
        assertEquals(AppShortcut.Action.Search, MainActivity.shortcutOf(explicit))

        val plain = Intent(Intent.ACTION_MAIN)
        assertNull(MainActivity.shortcutOf(plain))
        assertNull(MainActivity.shortcutOf(null))
    }

    @Test
    fun aShortcutRequestIsCountedAndConsumedOnce() {
        // Start from a clear state for this test.
        AppIntents.consumeShortcut()
        val before = AppIntents.shortcut.value
        assertNull(before)

        AppIntents.requestShortcut(AppShortcut.Action.Profile)
        val first = AppIntents.shortcut.value
        assertNotNull(first)
        assertEquals(AppShortcut.Action.Profile, first!!.action)

        // The same action again is a new request with a new counter.
        AppIntents.requestShortcut(AppShortcut.Action.Profile)
        val second = AppIntents.shortcut.value!!
        assertEquals(AppShortcut.Action.Profile, second.action)
        assertTrue(second.n != first.n)

        // Consuming the stale one must not wipe the newer request.
        AppIntents.consumeShortcut(first)
        assertEquals(second, AppIntents.shortcut.value)

        AppIntents.consumeShortcut(second)
        assertNull(AppIntents.shortcut.value)
    }

    // ---- 2. static shortcuts XML -----------------------------------------

    @Test
    fun threeStaticShortcutsAreDeclaredWithTheRightIntents() {
        val xml = resource("xml/shortcuts.xml")
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = factory.newDocumentBuilder()
            .parse(File(listOf("src/main/res/xml/shortcuts.xml", "app/src/main/res/xml/shortcuts.xml").first { File(it).isFile }))
        val shortcuts = doc.getElementsByTagName("shortcut")
        assertEquals("profile, mix and search", 3, shortcuts.length)
        val ns = "http://schemas.android.com/apk/res/android"
        val expected = mapOf(
            "profile" to AppShortcut.uriOf(AppShortcut.Action.Profile),
            "mix" to AppShortcut.uriOf(AppShortcut.Action.TodayMix),
            "search" to AppShortcut.uriOf(AppShortcut.Action.Search)
        )
        for (i in 0 until shortcuts.length) {
            val node = shortcuts.item(i) as org.w3c.dom.Element
            val id = node.getAttributeNS(ns, "shortcutId")
            assertTrue("unexpected shortcut id: $id", expected.containsKey(id))
            assertEquals("true", node.getAttributeNS(ns, "enabled"))
            assertEquals("true", node.getAttributeNS(ns, "exported"))
            assertTrue(node.getAttributeNS(ns, "shortcutShortLabel").startsWith("@string/"))
            assertTrue(node.getAttributeNS(ns, "shortcutLongLabel").startsWith("@string/"))
            assertTrue(node.getAttributeNS(ns, "icon").startsWith("@drawable/"))
            val intents = node.getElementsByTagName("intent")
            assertEquals(1, intents.length)
            val intent = intents.item(0) as org.w3c.dom.Element
            assertEquals("android.intent.action.VIEW", intent.getAttributeNS(ns, "action"))
            assertEquals(expected[id], intent.getAttributeNS(ns, "data"))
            assertEquals("com.velomusic.app", intent.getAttributeNS(ns, "targetPackage"))
            assertEquals("com.velomusic.app.MainActivity", intent.getAttributeNS(ns, "targetClass"))
        }
        assertTrue(xml.contains("android:shortcutId=\"profile\""))
        assertTrue(xml.contains("android:shortcutId=\"mix\""))
        assertTrue(xml.contains("android:shortcutId=\"search\""))
    }

    @Test
    fun theShortcutLabelsAndIconsAreResources() {
        val strings = resource("values/strings.xml")
        assertTrue(strings.contains("<string name=\"shortcut_profile_short\">프로필 변경</string>"))
        assertTrue(strings.contains("<string name=\"shortcut_mix_short\">오늘의 믹스</string>"))
        assertTrue(strings.contains("<string name=\"shortcut_mix_long\">오늘의 믹스 재생</string>"))
        assertTrue(strings.contains("<string name=\"shortcut_search_short\">검색</string>"))
        listOf("ic_shortcut_profile.xml", "ic_shortcut_mix.xml", "ic_shortcut_search.xml").forEach { name ->
            assertTrue("missing drawable $name", resource("drawable/$name").contains("<vector"))
        }
    }

    // ---- 3. manifest: shortcuts meta-data, routing, media player --------

    @Test
    fun theLauncherActivityPointsAtTheShortcutsAndRoutesThem() {
        val text = manifest()
        assertTrue(
            "the activity must declare its static shortcuts",
            text.contains("android:name=\"android.app.shortcuts\"") &&
                text.contains("android:resource=\"@xml/shortcuts\"")
        )
        assertTrue(
            "a velomusic://action link reaches MainActivity",
            Regex("""android:scheme="velomusic"\s+android:host="action"""").containsMatchIn(text)
        )
    }

    @Test
    fun theMediaDoorsAreCompleteForSamsungModesAndRoutines() {
        val text = manifest()
        // The media session service is the player the system sees.
        assertTrue(text.contains("androidx.media3.session.MediaSessionService"))
        // Headset, Bluetooth and routine MEDIA_BUTTON keys reach that service.
        assertTrue(text.contains("androidx.media3.session.MediaButtonReceiver"))
        assertTrue(text.contains("android.intent.action.MEDIA_BUTTON"))
        assertTrue(text.contains("android.media.action.MEDIA_PLAY_FROM_SEARCH"))
        assertTrue(text.contains("android.intent.category.APP_MUSIC"))
        // The receiver must be exported so the system's media button broadcast can reach it.
        val receiver = Regex("""<receiver\s+android:name="androidx\.media3\.session\.MediaButtonReceiver"[^>]*>""")
            .find(text)?.value.orEmpty()
        assertTrue("MediaButtonReceiver must be exported", receiver.contains("android:exported=\"true\""))
        assertTrue("MediaButtonReceiver needs the MEDIA_BUTTON filter", text.contains("android.intent.action.MEDIA_BUTTON"))
    }

    // ---- 4. MainActivity: intent parsing and no duplicate runs -----------

    @Test
    fun mainActivityReadsTheShortcutOnceAndClearsItFromTheIntent() {
        val main = source("MainActivity.kt")
        assertTrue(main.contains("object AppIntents"))
        assertTrue(main.contains("data class ShortcutRequest"))
        assertTrue(main.contains("fun requestShortcut("))
        assertTrue(main.contains("fun consumeShortcut("))
        val handle = main.substringAfter("private fun handleIntent(intent: Intent?)")
            .substringBefore("override fun onUserLeaveHint")
        assertTrue("the shortcut is parsed from the intent", handle.contains("shortcutOf(intent)"))
        assertTrue(handle.contains("AppIntents.requestShortcut(shortcut)"))
        // After it is taken, the intent no longer names it: a recreated Activity sees nothing.
        assertTrue(handle.contains("intent.action = Intent.ACTION_MAIN"))
        assertTrue(handle.contains("intent.data = null"))
        assertTrue(handle.contains("intent.removeExtra(com.velomusic.app.data.AppShortcut.EXTRA_ACTION)"))
        // Both the cold start and an intent arriving while open go through handleIntent.
        val onCreate = main.substringAfter("override fun onCreate(")
            .substringBefore("override fun onNewIntent")
        assertTrue(onCreate.contains("handleIntent(intent)"))
        val onNew = main.substringAfter("override fun onNewIntent(")
            .substringBefore("private fun handleIntent")
        assertTrue(onNew.contains("handleIntent(intent)"))
        assertTrue(main.contains("fun shortcutOf(intent: Intent?)"))
        assertTrue(main.contains("AppShortcut.parse("))
    }

    @Test
    fun appShortcutReadsActionDataAndExtra() {
        val parse = source("data/AppShortcut.kt")
        assertTrue(parse.contains("fun parse(action: String?, data: String?, extra: String? = null)"))
        assertTrue(parse.contains("fun actionOf("))
        assertTrue(parse.contains("fun fromId("))
        assertTrue(parse.contains("ACTION_TODAY_MIX"))
        assertTrue(parse.contains("velomusic"))
    }

    // ---- 5. The shell handles each action ---------------------------------

    @Test
    fun theShellRoutesProfileMixAndSearch() {
        val ui = source("ui/App.kt")
        assertTrue(ui.contains("val shortcutRequest by AppIntents.shortcut.collectAsStateWithLifecycle()"))
        assertTrue(ui.contains("AppIntents.consumeShortcut(request)"))
        val block = ui.substringAfter("val shortcutRequest by AppIntents.shortcut")
            .substringBefore("// The story is its own screen")
        assertTrue(block.contains("AppShortcut.Action.Profile ->"))
        assertTrue(block.contains("AppShortcut.Action.TodayMix ->"))
        assertTrue(block.contains("AppShortcut.Action.Search ->"))
        // Profile: the picker over the shell, dismissible.
        val profile = block.substringAfter("AppShortcut.Action.Profile ->").substringBefore("AppShortcut.Action.TodayMix ->")
        assertTrue(profile.contains("profilePickerOpen = true"))
        assertTrue(profile.contains("profilePickerRequired = false"))
        // Today's mix: the shared player, which builds the mix if missing and starts it.
        val mix = block.substringAfter("AppShortcut.Action.TodayMix ->").substringBefore("AppShortcut.Action.Search ->")
        assertTrue(mix.contains("playTodayMix()"))
        assertTrue(mix.contains("tab = Tab.Music"))
        // Search: the search tab in front and the field focused.
        val search = block.substringAfter("AppShortcut.Action.Search ->")
        assertTrue(search.contains("tab = Tab.Search"))
        assertTrue(search.contains("SearchFocus.bump()"))
        assertTrue(search.contains("vm.setMode(SearchMode.MUSIC)"))
    }

    @Test
    fun playTodayMixWaitsForTheLibraryBuildsIfNeededAndStartsTodaysMix() {
        val ui = source("ui/App.kt")
        val fn = ui.substringAfter("suspend fun playTodayMix()").substringBefore("// A press on a widget's play key")
        assertTrue("waits for the library read off the main thread", fn.contains("vm.library.awaitLoaded("))
        assertTrue("asks the view model to build the day's mix if missing", fn.contains("vm.ensureDailyMixAndWait()"))
        assertTrue("uses today's mix id", fn.contains("DailyMix.playlistId(DailyMix.key())"))
        assertTrue("starts the mix itself", fn.contains("playTracks(mix.tracks, 0, mix.name"))
        assertTrue("a failed day still plays the newest mix", fn.contains("DailyMix.isMix(it.id)"))
        // The widget's mix key uses the same path.
        val widget = ui.substringAfter("val startRequest by AppIntents.start")
            .substringBefore("// A static launcher shortcut")
        assertTrue(widget.contains("\"mix\" -> playTodayMix()"))
    }

    @Test
    fun theViewModelJoinsTheDailyMixJobAndWaits() {
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("suspend fun ensureDailyMixAndWait("))
        val fn = vm.substringAfter("suspend fun ensureDailyMixAndWait(").substringBefore("The curated shelf without YouTube Music")
        assertTrue(fn.contains("DailyMix.playlistId(DailyMix.key())"))
        assertTrue(fn.contains("if (!settings.dailyMixEnabled) return null"))
        assertTrue(fn.contains("ensureDailyMix()"))
        assertTrue(fn.contains("job.join()"))
        assertTrue(fn.contains("withTimeoutOrNull(timeoutMs)"))
        assertFalse(fn.contains("Thread.sleep"))
    }

    // ---- 6. cancelled search jobs never draw an error (v2.15.2) ---------

    @Test
    fun runCatchingCancellableLetsJobCancellationThroughAndKeepsTimeoutAsFailure() = runBlocking {
        val timeout = runCatchingCancellable {
            withTimeout(30L) { delay(5_000L) }
        }
        assertTrue("a withTimeout still counts as a failed attempt", timeout.isFailure)
        assertTrue(timeout.exceptionOrNull() is TimeoutCancellationException)

        // A real failure is still a Result.failure.
        val failed = runCatchingCancellable { error("network down") }
        assertTrue(failed.isFailure)
        assertEquals("network down", failed.exceptionOrNull()?.message)

        // Cancelling the coroutine throws out of the helper instead of becoming a failure.
        var seen: Throwable? = null
        var failureCalled = false
        val job = launch(Dispatchers.Default) {
            try {
                runCatchingCancellable {
                    delay(10_000L)
                }.onFailure { failureCalled = true }
            } catch (e: CancellationException) {
                seen = e
                throw e
            }
        }
        delay(80L)
        job.cancel()
        job.join()
        assertTrue("the cancellation reached the caller", seen is CancellationException)
        assertFalse("a cancelled job is not a failure", failureCalled)
    }

    @Test
    fun aCancelledSearchJobDoesNotWriteTheCancelledErrorIntoTheSearchState() = runBlocking {
        var state: String? = null
        var failureCalled = false
        val job = launch(Dispatchers.Default) {
            runCatchingCancellable {
                delay(10_000L)
                "done"
            }.onFailure {
                failureCalled = true
                state = it.message ?: "검색에 실패했습니다"
            }
        }
        delay(80L)
        job.cancel() // a newer search or a changed query
        job.join()
        assertNull("no '… was cancelled' state is written", state)
        assertFalse(failureCalled)
    }

    @Test
    fun theSearchPathUsesTheCancellationSafeCatching() {
        val vm = source("MainViewModel.kt")
        val helper = source("util/Cancellable.kt")
        assertTrue(helper.contains("TimeoutCancellationException"))
        assertTrue(helper.contains("catch (e: CancellationException) {\n        throw e"))
        assertTrue(helper.contains("fun Throwable.rethrowIfCancellation()"))

        val schedule = vm.substringAfter("private fun scheduleSearch(")
            .substringBefore("private suspend fun youtubeMusicSearch")
        assertTrue("the search job's own catching lets cancellation through", schedule.contains("runCatchingCancellable {"))
        assertTrue(schedule.contains("error.rethrowIfCancellation()"))
        val searchBlock = schedule.substringAfter("searchJob = viewModelScope.launch")
        assertFalse("no plain runCatching left around the search awaits", searchBlock.contains("runCatching {"))
        // v2.15.12: the store and the www.youtube.com rows are asked in parallel (async), still
        // cancellation-safe.
        assertTrue(schedule.contains("val store = async {\n                                    runCatchingCancellable {"))
        assertTrue(schedule.contains("val webDeferred = async {"))
        assertTrue(schedule.contains("val musicDeferred = async {"))

        val lyrics = vm.substringAfter("fun searchLyrics(")
            .substringBefore("private fun scheduleSearch")
        assertTrue(lyrics.contains("runCatchingCancellable {"))

        val youtubeSearch = vm.substringAfter("private suspend fun youtubeMusicSearch")
            .substringBefore("private fun tasteLibrary")
        assertTrue(youtubeSearch.contains("runCatchingCancellable {"))
        val ytTwo = vm.substringAfter("private suspend fun youtubeSearch")
            .substringBefore("private fun startMatching")
        assertTrue(ytTwo.contains("runCatchingCancellable {"))
        val matching = vm.substringAfter("private fun startMatching")
            .substringBefore("fun localizeSavedTitles")
        assertTrue(matching.contains("runCatchingCancellable { ITunes.match(song) }"))

        val official = source("net/InnerTube.kt").substringAfter("suspend fun officialSongSearch")
            .substringBefore("suspend fun musicHome")
        assertTrue(official.contains("runCatchingCancellable { musicSearch(q, SONGS) }"))
        assertTrue(official.contains("runCatchingCancellable { webSearch(q, limit = limit * 2) }"))
        assertTrue(official.contains("runCatchingCancellable { fallback() }"))
        assertFalse(official.contains("runCatching {"))

        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("runCatchingCancellable { search(term, limit = 12) }"))
        assertTrue(itunes.contains("runCatchingCancellable {\n            val candidates"))
        assertTrue(itunes.contains("runCatchingCancellable { load() }"))

        val lyricSearch = source("net/LyricsSearch.kt")
        assertTrue(lyricSearch.contains("runCatchingCancellable { fromLrclib(phrase, q, limit) }"))
        assertTrue(lyricSearch.contains("runCatchingCancellable {\n            YouTubeSource.search(\"\$q 가사\""))
    }

    // ---- 7. the home banner's 처음 듣는 곡 card opens its own list ---------

    @Test
    fun theFreshBannerCardOpensTheAppsOwnListNotAnInnerTubeBrowse() {
        val card = BrowseCard(
            id = "fresh:",
            title = "처음 듣는 곡 12곡",
            subtitle = "좋아하는 아티스트에서, 아직 들어보지 않은 노래",
            thumbnail = null,
            pageType = "HERO"
        )
        assertEquals("the banner's fresh: key is this app's own list", Route.Fresh, routeForCard(card))
        // A real catalogue browse id still opens the catalogue page.
        val browse = routeForCard(card.copy(id = "VLPL1234567890"))
        assertTrue(browse is Route.MusicBrowse)
        assertEquals("VLPL1234567890", (browse as Route.MusicBrowse).id)
        // The other banner keys still land where they did.
        assertEquals(Route.Stats, routeForCard(card.copy(id = "stats:")))
        assertTrue(routeForCard(card.copy(id = "pl:pl_abc")) is Route.LocalPlaylist)
        assertTrue(routeForCard(card.copy(id = "mix:mix_2026-12-18")) is Route.LocalPlaylist)

        val ui = source("ui/App.kt")
        assertTrue(ui.contains("onOpenCard = { card -> detail = routeForCard(card) }"))
        assertTrue(ui.contains("internal fun routeForCard(card: com.velomusic.app.data.BrowseCard): Route"))
        val freshBranch = ui.substringAfter("internal fun routeForCard").substringBefore("else -> Route.MusicBrowse")
        assertTrue(freshBranch.contains("card.id.startsWith(\"fresh:\") -> Route.Fresh"))

        val collection = source("ui/CollectionScreen.kt")
        val fresh = collection.substringAfter("is Route.Fresh ->")
            .substringBefore("// 아티스트 page's")
        assertTrue("reads the home's own 새로 들어보기 section", fresh.contains("vm.home.value"))
        assertTrue(fresh.contains("FreshPicks.TITLE"))
        assertTrue(fresh.contains("Collection("))
        assertTrue(fresh.contains("tracks = rows"))
        assertFalse("never asks InnerTube for fresh:", fresh.contains("musicBrowse"))
        assertTrue(collection.contains("val fallbackTitle = when (route) {\n        is Route.MusicBrowse -> route.title\n        is Route.Fresh ->"))
        assertTrue(source("ui/Route.kt").contains("data object Fresh : Route"))
    }

    // ---- 8. a kept mix is only that day's; next days are not added by themselves --

    @Test
    fun thePlaylistPageListsOnlyTodaysUnkeptMix() {
        val day15 = Playlist("mix_2026-12-15", "12월 15일의 선곡", listOf(track("a", "노래")))
        val day16 = Playlist("mix_2026-12-16", "12월 16일의 선곡", listOf(track("b", "노래")))
        val today = Playlist("mix_2026-12-17", "12월 17일의 선곡", listOf(track("c", "노래")))
        val all = listOf(day15, day16, today)
        val listed = DailyMix.listed(all, todayKey = "2026-12-17")
        assertEquals("only today's mix is listed, not older dates", listOf("mix_2026-12-17"), listed.map { it.id })

        // Once today's mix is kept as the listener's own, the suggestion leaves the row and
        // the kept snapshot stands alone in the library.
        val kept = Playlist("pl_kept1617", "오늘의 믹스 (12월 17일)", today.tracks, sourceId = "mix_2026-12-17")
        assertTrue(DailyMix.listed(all + kept, todayKey = "2026-12-17").isEmpty())
        // A saved copy of another day never hides today's or adds another date.
        val oldKept = Playlist("pl_kept15", "오늘의 믹스 (12월 15일)", day15.tracks, sourceId = "mix_2026-12-15")
        assertEquals(
            listOf("mix_2026-12-17"),
            DailyMix.listed(all + oldKept, todayKey = "2026-12-17").map { it.id }
        )
        // A day with no generated mix yet lists nothing.
        assertTrue(DailyMix.listed(listOf(day15, day16), todayKey = "2026-12-17").isEmpty())
    }

    @Test
    fun savingOneDaysMixOnlyAddsThatDaysSnapshot() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = LibraryStore.get(context)
        val rows = listOf(track("mixrow00001", "오늘의 곡"), track("mixrow00002", "두 번째 곡"))
        val day15 = "mix_2026-12-15"
        val day16 = "mix_2026-12-16"
        fun cleanup() {
            listOf(day15, day16).forEach { store.deletePlaylist(it) }
            store.state.value.playlists
                .filter { it.sourceId == day15 || it.sourceId == day16 }
                .forEach { store.deletePlaylist(it.id) }
        }
        cleanup()
        try {
            store.saveDailyMix(day15, "12월 15일의 선곡", rows)
            val kept15 = store.saveMixAsPlaylist(store.state.value.playlists.first { it.id == day15 })!!
            assertEquals(day15, kept15.sourceId)
            assertEquals("오늘의 믹스 (12월 15일)", kept15.name)
            assertEquals(1, store.state.value.playlists.count { it.sourceId == day15 && it.id.startsWith("pl_") })

            // Next day: a new generated mix is written, and nothing is auto-added for the 16th.
            store.saveDailyMix(day16, "12월 16일의 선곡", rows)
            assertNull("the next day's mix is not saved automatically", store.savedMix(day16))
            assertEquals(0, store.state.value.playlists.count { it.sourceId == day16 && !DailyMix.isMix(it.id) })

            // Pruning the generated mixes keeps only today's generated mix; the kept 15th stays.
            val stale = DailyMix.stale(store.state.value.playlists.map { it.id }, keep = 1)
            assertTrue(stale.contains(day15))
            stale.forEach { store.deletePlaylist(it) }
            assertNull(store.state.value.playlists.firstOrNull { it.id == day15 })
            assertTrue("the kept 15th mix remains in the library", store.state.value.playlists.any { it.id == kept15.id })
            assertTrue(store.state.value.playlists.any { it.id == day16 })

            // Pressing save on the 16th's mix adds only that day's snapshot.
            val kept16 = store.saveMixAsPlaylist(store.state.value.playlists.first { it.id == day16 })!!
            assertEquals(day16, kept16.sourceId)
            assertEquals("오늘의 믹스 (12월 16일)", kept16.name)
            assertEquals(1, store.state.value.playlists.count { it.sourceId == day16 && it.id.startsWith("pl_") })
            assertEquals(1, store.state.value.playlists.count { it.sourceId == day15 && it.id.startsWith("pl_") })
            // Pressing it again keeps nothing new.
            assertEquals(kept16.id, store.saveMixAsPlaylist(store.state.value.playlists.first { it.id == day16 })?.id)
        } finally {
            cleanup()
        }
    }

    @Test
    fun generatedMixesArePrunedAndThePlaylistPageUsesTheTodayOnlyList() {
        val vm = source("MainViewModel.kt")
        val ensure = vm.substringAfter("fun ensureDailyMix()").substringBefore("suspend fun ensureDailyMixAndWait")
        assertTrue(ensure.contains("DailyMix.stale(library.state.value.playlists.map { it.id }, keep = 1)"))

        val playlists = source("ui/PlaylistsScreen.kt")
        assertTrue(playlists.contains("val mixes = DailyMix.listed(library.playlists)"))
        assertFalse(playlists.contains("library.playlists.filter { DailyMix.isMix(it.id) }.sortedByDescending { it.id }"))

        val daily = source("data/DailyMix.kt")
        assertTrue(daily.contains("fun listed(playlists: List<Playlist>, todayKey: String = key())"))
        assertTrue(daily.contains("playlists.any { it.sourceId == today.id }"))
    }

    // ---- version ----------------------------------------------------------

    @Test
    fun thisBuildIs2152() {
        val text = gradle()
        assertTrue(text.contains("versionCode = 68"))
        assertTrue(text.contains("versionName = \"2.15.13\""))
    }
}
