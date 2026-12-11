package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.StartupLoadMode
import com.velomusic.app.data.Track
import com.velomusic.app.ui.HomeMount
import com.velomusic.app.ui.VeloEffects
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v2.14.1: the glass blurs again, and the launch stops paying for its own files.
 *
 * The listener's report of 2026-12-11, after v2.14.0:
 *  - "블러가 없어졌어 수정해줘"
 *  - "앱 처음 로딩이 너무 느려 빠른 시작으로 설정했음에도 불구하고 느야"
 *
 * Both are pinned here where they can be: the glass rule, and the two reads a launch used to
 * do on the thread that draws - library.json in `Application.onCreate` and the cached home in
 * the view model's constructor - which now happen beside the opening instead of in front of
 * it. The launch's own order is in the release notes; the rules underneath it are these.
 */
@RunWith(RobolectricTestRunner::class)
class V2141Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun cleanUp() {
        LibraryStore.resetForTest()
        SettingsStore.resetForTest()
        VeloEffects.setForTest(true)
        File(context.filesDir, "library.json").delete()
    }

    private fun track(id: String, title: String) = Track(
        id = id,
        title = title,
        artist = "이세계아이돌",
        durationSec = 200
    )

    /** A library file as an older build left it: liked songs and a long play history. */
    private fun seedLibrary(context: Context, likes: Int = 2, events: Int = 60) {
        val tracks = JSONArray()
        for (i in 1..likes) {
            tracks.put(
                JSONObject().apply {
                    put("id", "file${i.toString().padStart(7, '0')}")
                    put("title", "저장된 곡 $i")
                    put("artist", "이세계아이돌")
                    put("duration", 200)
                    put("kind", "MUSIC")
                }
            )
        }
        val plays = JSONArray()
        for (i in 1..events) {
            plays.put(
                JSONObject().apply {
                    put("id", "ev$i")
                    put("trackId", "file0000001")
                    put("title", "저장된 곡 1")
                    put("artist", "이세계아이돌")
                    put("at", System.currentTimeMillis() - i * 60_000L)
                    put("ms", 120_000L)
                }
            )
        }
        val root = JSONObject().apply {
            put("favorites", tracks)
            put("playlists", JSONArray())
            put("recent", tracks)
            put("downloads", JSONArray())
            put("playEvents", plays)
            put("hiddenLikes", JSONArray())
        }
        File(context.filesDir, "library.json").writeText(root.toString())
    }

    // ------------------------------------------------------------------
    // 1. The glass blurs again
    // ------------------------------------------------------------------

    @Test
    fun `the glass blurs on a fresh install`() {
        SettingsStore.resetForTest()
        val settings = SettingsStore.get(context)
        // v2.14.0 shipped this off and the listener saw it at once ("블러가 없어졌어").
        assertTrue("a fresh install blurs", settings.realtimeBlur)
        // And the device decides with the setting on unless it says otherwise.
        assertFalse(VeloEffects.decide(lowRam = false, sdk = 34))
        assertTrue("a low-RAM phone keeps the frosted sheet", VeloEffects.decide(lowRam = true, sdk = 34))
        assertTrue("before RenderEffect the sheet is the only shape", VeloEffects.decide(lowRam = false, sdk = 30))
    }

    @Test
    fun `a listener who turned the blur off keeps it off`() {
        SettingsStore.resetForTest()
        val settings = SettingsStore.get(context)
        settings.realtimeBlur = false
        // The preference, not the default, is what the next launch reads.
        assertFalse(SettingsStore.get(context).realtimeBlur)
        assertTrue(VeloEffects.decide(lowRam = false, sdk = 34, realtime = false))
        settings.realtimeBlur = true
        assertFalse(VeloEffects.decide(lowRam = false, sdk = 34, realtime = true))
    }

    // ------------------------------------------------------------------
    // 2. The library is read beside the launch, not in front of it
    // ------------------------------------------------------------------

    @Test
    fun `the launch is not held by the library file`() {
        LibraryStore.resetForTest()
        // Two thousand listens is the file's own cap: months of history, and the biggest
        // thing a launch used to parse before it could draw.
        seedLibrary(context, likes = 30, events = 2_000)
        val started = System.currentTimeMillis()
        val store = LibraryStore.get(context)
        val spent = System.currentTimeMillis() - started
        assertTrue("get() must not read library.json on its caller ($spent ms)", spent < 150L)
        // The state arrives on its own, and it is the whole file.
        assertTrue("the read lands in the background", store.awaitLoaded(5_000))
        assertEquals(30, store.state.value.favorites.size)
        assertEquals(2_000, store.state.value.playEvents.size)
    }

    @Test
    fun `a change made while the library is being read keeps the file's own songs`() {
        LibraryStore.resetForTest()
        seedLibrary(context, likes = 2, events = 40)
        val store = LibraryStore.get(context)
        // A widget's like key, or a song ending, in the first milliseconds of a launch.
        val early = track("early000001", "먼저 누른 곡")
        store.toggleFavorite(early)
        assertTrue(store.awaitLoaded(5_000))
        val ids = store.state.value.favorites.map { it.id }
        assertTrue("the file's own likes are still there", ids.contains("file0000001"))
        assertTrue("the tap made before the read is there", ids.contains(early.id))
        assertEquals("and the history was not written over", 40, store.state.value.playEvents.size)

        // The write that follows carries both, once.
        val file = File(context.filesDir, "library.json")
        var saved: JSONObject? = null
        var tries = 0
        while (tries++ < 300) {
            saved = runCatching { JSONObject(file.readText()) }.getOrNull()
            if ((saved?.optJSONArray("favorites")?.length() ?: 0) >= 3) break
            Thread.sleep(10)
        }
        val savedLikes = saved?.optJSONArray("favorites")?.length() ?: 0
        assertTrue("the file on disk holds the whole library ($savedLikes likes)", savedLikes >= 3)
        assertEquals(40, saved?.optJSONArray("playEvents")?.length())
    }

    @Test
    fun `a whole library handed over from the account is not undone by the read`() {
        LibraryStore.resetForTest()
        seedLibrary(context, likes = 2, events = 40)
        val store = LibraryStore.get(context)
        // The account's restore may land before the disk has answered.
        val restored = com.velomusic.app.data.LibraryState(
            favorites = listOf(track("restore0001", "계정에서 온 곡")),
            recent = listOf(track("restore0001", "계정에서 온 곡"))
        )
        store.replaceAll(restored)
        assertTrue(store.awaitLoaded(5_000))
        val ids = store.state.value.favorites.map { it.id }
        assertEquals(1, ids.size)
        assertEquals("restore0001", ids.first())
        // The read that finished afterwards must not put the old file back.
        Thread.sleep(120)
        assertEquals(1, store.state.value.favorites.size)
    }

    // ------------------------------------------------------------------
    // 3. The page is composed under the mark, not after it
    // ------------------------------------------------------------------

    @Test
    fun `quick start composes the page while the mark is still`() {
        // 빠른 시작: the home tree is measured during the hold, when the mark is not moving,
        // so it is already there under the curtain that clears around it.
        assertEquals(0f, HomeMount.at(StartupLoadMode.Progressive))
        assertTrue(HomeMount.ready(0f, HomeMount.at(StartupLoadMode.Progressive)))
        assertTrue(HomeMount.ready(0.2f, HomeMount.at(StartupLoadMode.Progressive)))
        // 한 번에 모두 keeps the v2.6.0 rule: one page, composed when the flight has landed.
        assertEquals(0.985f, HomeMount.at(StartupLoadMode.Together))
        assertFalse(HomeMount.ready(0.5f, HomeMount.at(StartupLoadMode.Together)))
        assertTrue(HomeMount.ready(0.985f, HomeMount.at(StartupLoadMode.Together)))
    }

    @Test
    fun `a quick start publishes rows before every source has answered`() {
        // The mode itself still means what the setting says it means.
        assertTrue(com.velomusic.app.data.StartupLoad.publishesEarly(StartupLoadMode.Progressive))
        assertFalse(com.velomusic.app.data.StartupLoad.publishesEarly(StartupLoadMode.Together))
        // A fresh install opens in 빠른 시작.
        assertEquals(StartupLoadMode.Progressive, StartupLoadMode.of(null))
    }

    @Test
    fun `the cached page is read as it is written`() {
        // What the launch now reads on a background lane is the same page a previous launch
        // saved: the round trip has to keep the rows, or "fast start" would open empty.
        val rows = listOf(
            com.velomusic.app.data.MusicSection(
                title = "빠르게 선택",
                tracks = (1..6).map { track("quick${it.toString().padStart(7, '0')}", "빠른 곡 $it") }
            )
        )
        com.velomusic.app.data.HomeCache.clear(context)
        com.velomusic.app.data.HomeCache.save(context, rows)
        val read = com.velomusic.app.data.HomeCache.load(context)
        assertEquals(1, read.size)
        assertEquals("빠르게 선택", read.first().title)
        assertEquals(6, read.first().tracks.size)
        assertNotNull(read.first().tracks.first().title)
        com.velomusic.app.data.HomeCache.clear(context)
    }
}
