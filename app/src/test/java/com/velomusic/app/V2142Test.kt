package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.HomeStage
import com.velomusic.app.ui.TabKeepAlive
import com.velomusic.app.ui.VeloEffects
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v2.14.2: the tabs stop being thrown away, and the first frame stops paying for the page.
 *
 * The listener's report of 2026-12-11, after v2.14.1:
 *  - "속도가 그대로야 나 탭에서 홈 탭으로 바꿀때도 그래"
 *  - "또 문제가 있는지 싹 다 봐바" / "기능과 디자인은 건들지말고"
 *
 * What a phone has to show - the frame that draws, the screens that stay - is named in the
 * release notes. The rules underneath it are here, without a screen: which tab pages are held,
 * which one is drawn, when the page under an open page is let go, and how much of the home is
 * on its first frame.
 */
@RunWith(RobolectricTestRunner::class)
class V2142Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun cleanUp() {
        LibraryStore.resetForTest()
        SettingsStore.resetForTest()
        VeloEffects.setForTest(true)
        File(context.filesDir, "library.json").delete()
    }

    private fun source(path: String): String = sequenceOf(
        File("src/main/java/com/velomusic/app/$path"),
        File("app/src/main/java/com/velomusic/app/$path")
    ).firstOrNull { it.isFile }?.readText() ?: error("source not found: $path")

    // ------------------------------------------------------------------
    // 1. The tabs: opened once, kept, drawn one at a time
    // ------------------------------------------------------------------

    @Test
    fun `a tab that has been opened is never dropped again`() {
        // 나 -> 홈, 홈 -> 검색, 검색 -> 나: every page ever opened stays in the set, so the
        // composition of the home survives the whole round trip.
        var open = TabKeepAlive.mount(emptySet(), "Music")
        open = TabKeepAlive.mount(open, "Me")
        open = TabKeepAlive.mount(open, "Music")
        open = TabKeepAlive.mount(open, "Search")
        open = TabKeepAlive.mount(open, "Me")
        assertEquals(setOf("Music", "Me", "Search"), open)
        // Coming back to a page that is already held changes nothing: no second mount, and no
        // frame where the shell has to build it again.
        assertEquals(open, TabKeepAlive.mount(open, "Music"))
    }

    @Test
    fun `only the page in front is laid out and drawn`() {
        assertTrue(TabKeepAlive.shown(active = "Music", page = "Music", placed = true))
        assertFalse(TabKeepAlive.shown(active = "Music", page = "Me", placed = true))
        // Under an open page the tabs are not drawn at all, not even the one that was in front.
        assertFalse(TabKeepAlive.shown(active = "Music", page = "Music", placed = false))
    }

    @Test
    fun `the page under a just-opened page is kept for the move and let go after it`() {
        // Closed: the tabs are the screen.
        assertTrue(TabKeepAlive.placedUnder(pageOpen = false, settled = false))
        // Opening: still drawn, so the page slides in over the home instead of over a blank.
        assertTrue(TabKeepAlive.placedUnder(pageOpen = true, settled = false))
        // Landed: dropped from the layout, so a scroll on the page is not painted twice.
        assertFalse(TabKeepAlive.placedUnder(pageOpen = true, settled = true))
        // The page's own move is 300ms at most; the tabs may not outlive it by much.
        assertTrue(TabKeepAlive.UNDER_PAGE_MS in 300L..420L)
    }

    @Test
    fun `a page grown out of a card keeps the shelf behind it longer than a slide does`() {
        val app = source("ui/App.kt")
        // The morph page's window grows for nearly 700ms: dropping the tabs at a slide's 360ms
        // would show the page's background around the growing card instead of the shelf it
        // came from.
        assertTrue(app.contains("if (openRoute != null && morphKeyOf(openRoute) != null) 900L"))
        // And the tab leaves from under an arriving page on the same clock it always did.
        assertTrue(app.contains("tween(durationMillis = 220, delayMillis = 540)"))
        assertTrue(app.contains("tween(160)"))
    }

    @Test
    fun `the shell holds its pages instead of animating one tab into another`() {
        val app = source("ui/App.kt")
        // The old shape: an AnimatedContent keyed on the tab, which disposes the page it
        // leaves and composes the one it enters from its first line.
        assertFalse(
            "AnimatedContent(targetState = tab) is what rebuilt the home on every switch",
            Regex("""AnimatedContent\(\s*modifier = Modifier\.fillMaxSize\(\),\s*targetState = tab""")
                .containsMatchIn(app)
        )
        assertTrue(app.contains("TabHostFrame("))
        // A held page must not answer the back gesture of the page in front.
        assertTrue(source("ui/SearchScreen.kt").contains("LocalTabActive.current"))
        assertTrue(source("ui/LibraryScreen.kt").contains("LocalTabActive.current"))
    }

    @Test
    fun `the shell no longer collects the library for the rail and the title`() {
        val app = source("ui/App.kt")
        // The root used to read the library and hand two of its fields down; every like,
        // playlist rename or finished download recomposed the tabs and the overlays with it.
        val rootStart = app.indexOf("fun VeloRoot(")
        val rest = app.substring(rootStart)
        // The function ends at the first closing brace of its own column.
        val rootBody = rest.substring(0, rest.indexOf("\n}\n"))
        assertFalse(
            "VeloRoot collects the library itself",
            rootBody.contains("vm.library.state.collectAsStateWithLifecycle()")
        )
        assertTrue(app.contains("TabletRailLive("))
    }

    // ------------------------------------------------------------------
    // 2. The home's first frames
    // ------------------------------------------------------------------

    @Test
    fun `the home draws its head first and the rest of itself on the next frames`() {
        val total = 9
        val first = HomeStage.sectionsOn(frame = 0, total = total)
        val second = HomeStage.sectionsOn(frame = 1, total = total)
        val third = HomeStage.sectionsOn(frame = 2, total = total)
        val after = HomeStage.sectionsOn(frame = 3, total = total)
        // The banner and the first shelf are on the first frame - nothing a finger can reach
        // before then is missing.
        assertEquals(HomeStage.FIRST_FRAME, first)
        // The rest arrives in order, and the whole page is there three frames later.
        assertTrue(first < second && second < third && third < after)
        assertEquals(total, after)
        // Never a row more than the page has, never a negative count, and a short page is
        // simply whole.
        assertEquals(0, HomeStage.sectionsOn(frame = 0, total = 0))
        assertEquals(1, HomeStage.sectionsOn(frame = 0, total = 1))
        assertEquals(2, HomeStage.sectionsOn(frame = 7, total = 2))
        assertEquals(total, HomeStage.sectionsOn(frame = 99, total = total))
    }

    @Test
    fun `the home builds its page through that rule`() {
        val home = source("ui/MusicHomeScreen.kt")
        assertTrue(home.contains("HomeStage.sectionsOn(bodyFrames, order.size)"))
        assertTrue(home.contains("sectionIndex >= mountedSections"))
        // The staging is counted after the opening's gate: behind the curtain it would be
        // over before the page it belongs to was drawn.
        assertTrue(
            home.indexOf("HomeStage.sectionsOn") > home.indexOf("if (!mounted) {")
        )
    }

    // ------------------------------------------------------------------
    // 3. The work every frame was doing for nothing
    // ------------------------------------------------------------------

    @Test
    fun `a paused equaliser stops waking the screen up`() {
        val bars = source("ui/Components.kt")
        val function = bars.substring(bars.indexOf("fun PlayingBars("))
        val body = function.substring(0, function.indexOf("\n}\n"))
        // The infinite transition lives inside the branch that animates: a paused row holds
        // four still bars and no clock.
        assertTrue(body.contains("val heights = if (animate) {"))
        assertTrue(
            body.indexOf("rememberInfiniteTransition") > body.indexOf("if (animate) {")
        )
    }

    @Test
    fun `a cover request is remembered instead of built on every recomposition`() {
        val components = source("ui/Components.kt")
        // 90ms since v2.14.5: a quick scroll asks for a few dozen pictures at once, and 220ms
        // of fade on each of them was work on frames the list was already paying for.
        assertTrue(components.contains("fun rememberImageRequest(model: Any?, crossfadeMs: Int = 90, lightweight: Boolean = false): ImageRequest"))
        assertTrue(components.contains("model = rememberImageRequest(model, lightweight = lightweight)"))
        // The player's own covers and the fanned tiles use the same remembered request.
        assertTrue(source("ui/PlayerScreen.kt").contains("rememberImageRequest(art, 220)"))
        assertTrue(source("ui/PlaylistCover.kt").contains("rememberImageRequest(url, 180)"))
    }

    @Test
    fun `a stream of covers behind another tab holds still`() {
        val banner = source("ui/MomentBanner.kt")
        assertTrue(banner.contains("val animate = active && !VeloEffects.lite"))
        assertTrue(banner.contains("if (!animate) 0.14f + offset * 0.72f"))
    }

    @Test
    fun `the page saved for the next launch is written beside the frame`() {
        val vm = source("MainViewModel.kt")
        val at = vm.indexOf("HomeCache.save(context, sections)")
        assertTrue(at > 0)
        val before = vm.substring(maxOf(0, at - 400), at)
        assertTrue(
            "HomeCache.save still runs on the thread that draws",
            before.contains("withContext(Dispatchers.IO)")
        )
    }

    @Test
    fun `a page behind another one keeps its own work to itself`() {
        // The band the scroll used to feed is gone (v2.14.4), but the question it was gated
        // by is the one every kept page still asks: am I the one in front?
        val glass = source("ui/Glass.kt")
        assertTrue(glass.contains("val LocalTabActive = androidx.compose.runtime.staticCompositionLocalOf { true }"))
        assertFalse("a scroll still reports to a band that no longer exists", glass.contains("TopBlur"))
        // The search tab uses it for the one thing a hidden page must never do - take the
        // keys (v2.14.4: the keyboard stood over the home).
        val search = source("ui/SearchScreen.kt")
        assertTrue(search.contains("val searchActive = LocalTabActive.current"))
        assertTrue(search.contains("active = searchActive,"))
    }

    // ------------------------------------------------------------------
    // 4. What did not change
    // ------------------------------------------------------------------

    @Test
    fun `the glass still blurs by default and the pages still keep their design`() {
        assertTrue(VeloEffects.decide(lowRam = false, sdk = 34, realtime = false))
        // The banner's own turn, the crossfades and the flows are all still there: this
        // version changed what the app keeps, not what the listener sees.
        val home = source("ui/MusicHomeScreen.kt")
        assertTrue(home.contains("autoTurn = bannerAuto && active"))
        assertTrue(home.contains("HeroCarousel("))
        assertTrue(source("ui/Components.kt").contains("crossfade(crossfadeMs)"))
    }
}
