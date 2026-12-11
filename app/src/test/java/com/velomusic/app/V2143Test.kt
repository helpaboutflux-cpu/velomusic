package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.Pages
import com.velomusic.app.ui.TopBand
import com.velomusic.app.ui.TopBlur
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
 * v2.14.3: the band under the status bar belongs to the page in front, and it waits for that
 * page's own title to leave.
 *
 * The listener's report of 2026-12-11, right after installing v2.14.2 - a screenshot of the
 * home at its very top with a `Home` band standing over it:
 *  - "저 위에 바를 없애거나 버그를 수정해줘"
 *
 * On the home the band covered the top of the Velo Connect card the pull had let out: the
 * card sits *above* the page's own `[로고] Home` row, and the band was drawn from the first
 * pixel of scroll at full frost - and it could be drawn even with no scroll at all, because
 * its strength was one number any page could write (pages over the tabs were never gated)
 * and the reading was "is the list's first item off screen", not "has this page's title
 * gone". The rules underneath the fix are here, without a screen.
 */
@RunWith(RobolectricTestRunner::class)
class V2143Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun cleanUp() {
        LibraryStore.resetForTest()
        SettingsStore.resetForTest()
        VeloEffects.setForTest(true)
    }

    private fun source(path: String): String = sequenceOf(
        File("src/main/java/com/velomusic/app/$path"),
        File("app/src/main/java/com/velomusic/app/$path")
    ).firstOrNull { it.isFile }?.readText() ?: error("source not found: $path")

    // ------------------------------------------------------------------
    // 1. The reading: the page's own head, not "has the list moved"
    // ------------------------------------------------------------------

    private val head = 200f          // the home's `[로고] Home` row, in pixels
    private val fade = 100f          // the fade past it

    private fun strength(
        firstIndex: Int,
        offset: Float,
        headIndex: Int = 1,
        headHeight: Float = head
    ) = TopBand.strength(
        headIndex = headIndex,
        headHeightPx = headHeight,
        firstVisibleIndex = firstIndex,
        firstVisibleOffsetPx = offset,
        fadePx = fade
    )

    @Test
    fun `the card above the head never gets a band`() {
        // The Velo Connect card is item 0 and the head row is item 1: while anything above
        // the head is still on the page, the head has not begun to leave it - whatever the
        // offset says. This is the state in the listener's screenshot.
        assertEquals(0f, strength(firstIndex = 0, offset = 0f), 0f)
        assertEquals(0f, strength(firstIndex = 0, offset = 40f), 0f)
        assertEquals(0f, strength(firstIndex = 0, offset = 120f), 0f)
    }

    @Test
    fun `no band while the head is still on the page`() {
        // The head itself at the top, scrolled a little: still nothing to take over, so the
        // band cannot cover the head (or anything above it) on an untouched page.
        assertEquals(0f, strength(firstIndex = 1, offset = 0f), 0f)
        assertEquals(0f, strength(firstIndex = 1, offset = 60f), 0f)
        assertEquals(0f, strength(firstIndex = 1, offset = head - 1f), 0f)
        // A page whose head is its first row behaves the same way.
        assertEquals(0f, strength(firstIndex = 0, offset = 30f, headIndex = 0), 0f)
    }

    @Test
    fun `the band fades in once the head has gone up`() {
        // Where the head leaves the screen the two readings meet at 0: no jump.
        assertEquals(0f, strength(firstIndex = 2, offset = 0f), 0f)
        // Then it comes in over the fade and stays whole.
        assertEquals(0.5f, strength(firstIndex = 2, offset = fade / 2f), 0.001f)
        assertEquals(1f, strength(firstIndex = 2, offset = fade), 0f)
        assertEquals(1f, strength(firstIndex = 2, offset = fade * 6f), 0f)
        // Monotonic all the way: a reading may never step back while the page scrolls on.
        var last = 0f
        var offset = 0f
        while (offset <= head + fade * 2) {
            val now = strength(firstIndex = 2, offset = offset)
            assertTrue("strength fell at $offset", now >= last - 0.0001f)
            last = now
            offset += 5f
        }
    }

    @Test
    fun `an unmeasured head draws nothing and a short page stays clear`() {
        // The head has not been on screen yet (first frame): no band can be invented from a
        // height nobody measured.
        assertEquals(0f, strength(firstIndex = 2, offset = 300f, headHeight = 0f), 0f)
        // A huge fade or a zero-height head is still a 0..1 reading, never a NaN.
        val wide = TopBand.strength(1, head, 2, 40f, fadePx = 0f)
        assertTrue(wide in 0f..1f)
        val tall = TopBand.strength(1, 1f, 2, 0f, fadePx = 44f)
        assertTrue(tall in 0f..1f)
    }

    @Test
    fun `the home reads its own head row, behind the connect card`() {
        val home = source("ui/MusicHomeScreen.kt")
        // The card is the one item above the header, so the header is item 1 when the card is
        // in the list and item 0 when the feature is off.
        assertTrue(home.contains("TrackTopBlur(listState, headIndex = if (connectAllowed) 1 else 0)"))
        assertTrue(home.contains("""item(key = "velo-connect")"""))
        // And the reading itself follows that row.
        val glass = source("ui/Glass.kt")
        assertTrue(glass.contains("fun TrackTopBlur(listState: LazyListState, headIndex: Int = -1)"))
        assertTrue(glass.contains("TopBand.strength("))
    }

    // ------------------------------------------------------------------
    // 2. The band belongs to the page in front
    // ------------------------------------------------------------------

    @Test
    fun `a page that is not in front cannot write the band`() {
        TopBlur.enter(Pages.tab("Music"))
        TopBlur.publish(Pages.tab("Music"), 0.4f)
        assertEquals(0.4f, TopBlur.strengthFor(Pages.tab("Music")), 0f)
        // The page over the tabs, a tab kept alive behind, a page on its way out: none of
        // them is the page in front, so none of them is drawn.
        TopBlur.publish(Pages.ABOVE_TABS, 1f)
        TopBlur.publish(Pages.tab("Library"), 1f)
        assertEquals(0.4f, TopBlur.strengthFor(Pages.tab("Music")), 0f)
        assertEquals(0f, TopBlur.strengthFor(Pages.ABOVE_TABS), 0f)
        assertEquals(0f, TopBlur.strengthFor(Pages.tab("Library")), 0f)
    }

    @Test
    fun `moving to another page drops the reading the last one left`() {
        TopBlur.enter(Pages.tab("Search"))
        TopBlur.publish(Pages.tab("Search"), 1f)
        assertEquals(1f, TopBlur.strengthFor(Pages.tab("Search")), 0f)
        // The search list was scrolled; coming home must not draw its band over the home.
        TopBlur.enter(Pages.tab("Music"))
        assertEquals(0f, TopBlur.strengthFor(Pages.tab("Music")), 0f)
        assertEquals(0f, TopBlur.strengthFor(Pages.tab("Search")), 0f)
        // And the home's own first report is what is drawn from then on.
        TopBlur.publish(Pages.tab("Music"), 0f)
        assertEquals(0f, TopBlur.strengthFor(Pages.tab("Music")), 0f)
        TopBlur.publish(Pages.tab("Music"), 0.25f)
        assertEquals(0.25f, TopBlur.strengthFor(Pages.tab("Music")), 0f)
    }

    @Test
    fun `a page over the tabs owns the band while it is open`() {
        TopBlur.enter(Pages.tab("Music"))
        TopBlur.publish(Pages.tab("Music"), 0f)
        // Opening a card's page: the page is the one in front, the home behind it is not.
        TopBlur.enter(Pages.ABOVE_TABS)
        TopBlur.publish(Pages.ABOVE_TABS, 0.7f)
        TopBlur.publish(Pages.tab("Music"), 0f)
        assertEquals(0.7f, TopBlur.strengthFor(Pages.ABOVE_TABS), 0f)
        // Coming back: the page's reading is dropped with the move.
        TopBlur.enter(Pages.tab("Music"))
        assertEquals(0f, TopBlur.strengthFor(Pages.ABOVE_TABS), 0f)
        assertEquals(0f, TopBlur.strengthFor(Pages.tab("Music")), 0f)
    }

    @Test
    fun `the shell names the page and every tab carries its name`() {
        val app = source("ui/App.kt")
        assertTrue(app.contains("page = if (detail != null) Pages.ABOVE_TABS else Pages.tab(tab.name)"))
        assertTrue(app.contains("LocalPageKey provides Pages.tab(t.name)"))
        // Every page, a tab or a page over them, reports under a name - not a bare number.
        val glass = source("ui/Glass.kt")
        assertFalse(
            "a page still writes the band without a name",
            glass.contains("TopBlur.value =")
        )
        assertTrue(glass.contains("TopBlur.publish(page, fraction)"))
        assertEquals("tab:Music", Pages.tab("Music"))
        assertEquals("page", Pages.ABOVE_TABS)
    }

    // ------------------------------------------------------------------
    // 3. The band comes in with its reading, instead of cutting what is under it
    // ------------------------------------------------------------------

    @Test
    fun `the whole band fades, tint and blur included`() {
        val app = source("ui/App.kt")
        val overlay = app.substring(app.indexOf("private fun TopBlurOverlay("))
        val body = overlay.substring(0, overlay.indexOf("\n}\n"))
        // The frost (a haze tint and a scrim) does not fade by itself: it used to paint at
        // full strength from the smallest reading and read as a slab across the top 96dp.
        assertTrue(body.contains(".graphicsLayer { alpha = strength }"))
        assertFalse("the scrim is still scaled by hand", body.contains("0.50f * strength"))
        assertFalse("the title fades twice", body.contains("alpha = strength\n"))
        // The band's height is what it always was, and it is skipped when it has nothing to
        // say.
        assertTrue(body.contains(".height(96.dp)"))
        assertTrue(body.contains("if (strength <= 0.01f) return"))
    }

    @Test
    fun `the band is read inside itself, and the shell is not rebuilt on a scroll`() {
        val app = source("ui/App.kt")
        val overlay = app.substring(app.indexOf("private fun TopBlurOverlay("))
        val body = overlay.substring(0, overlay.indexOf("\n}\n"))
        assertTrue(body.contains("TopBlur.strengthFor(page)"))
        // The root still hands the overlay a yes/no question, never the offset (v2.13.0).
        assertTrue(app.contains("enabled = !playerOpen && !videoOpen && shorts == null"))
        assertFalse(
            "the shell reads the scroll position again",
            app.substring(0, app.indexOf("private fun TopBlurOverlay("))
                .contains("TopBlur.value")
        )
    }

    @Test
    fun `what the band does for the rest of the app did not change`() {
        // A page without a head row keeps the plain reading it always had: a short scroll and
        // it is there.
        val glass = source("ui/Glass.kt")
        assertTrue(glass.contains("else (firstOffset / 140f).coerceIn(0f, 1f)"))
        // The sticky title is the page's own name, unchanged (the name was never the bug).
        val app = source("ui/App.kt")
        assertTrue(app.contains("internal object StickyTitle"))
        assertTrue(app.contains("title = stickyTitleOf("))
        // And the glass still blurs by default.
        assertTrue(VeloEffects.decide(lowRam = false, sdk = 34, realtime = false))
    }
}
