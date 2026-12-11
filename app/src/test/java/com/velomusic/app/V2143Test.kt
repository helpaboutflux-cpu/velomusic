package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.VeloEffects
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v2.14.3 drew a band under the status bar; v2.14.4 removes it.
 *
 * The listener's reports of 2026-12-11, one after another:
 *  - "저 위에 바를 없애거나 버그를 수정해줘" (v2.14.3 fixed the reading)
 *  - "이것도 수정이 안돼 아예 위에 바 없애줘" (a screenshot of the 나 tab with the band
 *    standing over the page's own `나` title)
 *
 * v2.14.3 made the band follow the page's head row and belong to the page in front; it still
 * appeared over pages whose top row is their title, and the listener asked for it to be gone
 * rather than tuned. So the overlay, its reading, its names and every call that fed it are
 * removed - and this file now holds the rules that keep it removed, plus what of that version
 * has to stay.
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

    private fun exists(path: String): Boolean = sequenceOf(
        File("src/main/java/com/velomusic/app/$path"),
        File("app/src/main/java/com/velomusic/app/$path")
    ).any { it.isFile }

    // ------------------------------------------------------------------
    // 1. The bar is gone, not tuned
    // ------------------------------------------------------------------

    @Test
    fun `nothing draws a band over the status bar any more`() {
        val app = source("ui/App.kt")
        assertFalse("the overlay is still called", app.contains("TopBlurOverlay"))
        assertFalse("the overlay is still declared", app.contains("stickyTitleOf"))
        assertFalse("the page names are still handed out", app.contains("LocalPageKey"))
        // The home, the tabs and every detail page stopped reporting a scroll to it.
        assertFalse(source("ui/Glass.kt").contains("TrackTopBlur"))
        assertFalse(source("ui/Glass.kt").contains("TopBand"))
        assertFalse(source("ui/MusicHomeScreen.kt").contains("TrackTopBlur"))
        assertFalse(source("ui/MeScreen.kt").contains("TrackTopBlur"))
        // The file that held the reading is gone with it.
        assertFalse("TopBand.kt still exists", exists("ui/TopBand.kt"))
    }

    @Test
    fun `the pages keep their own titles and the glass keeps its blur`() {
        // Only the floating bar went: the big title each page writes in its own list is what
        // the listener reads, and it is untouched.
        val home = source("ui/MusicHomeScreen.kt")
        assertTrue(home.contains("""MagazineTitle(title = "Home", leading = { BrandMark() })"""))
        assertTrue(home.contains("""item(key = "velo-connect")"""))
        // The tabs are still kept, and a page still knows whether it is the one in front.
        assertTrue(source("ui/Glass.kt").contains(
            "val LocalTabActive = androidx.compose.runtime.staticCompositionLocalOf { true }"
        ))
        assertTrue(VeloEffects.decide(lowRam = false, sdk = 34, realtime = false))
    }
}
