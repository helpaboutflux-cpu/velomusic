package com.velomusic.app

import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.LibraryStart
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.MoodPages
import com.velomusic.app.data.PlaylistBackdrop
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.libraryStartView
import com.velomusic.app.ui.CountUp
import com.velomusic.app.ui.SwipeSkip
import com.velomusic.app.ui.savedListTitle
import com.velomusic.app.ui.TOP100_SOURCE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v2.2.0: the library shelves on the playlist page, the mood pages, the swipe skip, the
 * rolling statistics and the per-song lyric pin.
 *
 * The parts that decide what the listener sees are pure functions and one small store, so
 * they are checked here without a phone: the names of the two library pages, the opening
 * shelf, the mood catalogue, how a sideways drag becomes a skip, how a number on its way up
 * is computed, and that a pinned lyric provider is kept for its song.
 */
@RunWith(RobolectricTestRunner::class)
class V220Test {

    // ---- the library shelves ---------------------------------------------

    @Test
    fun everyShelfPageCarriesTheNameItsShelfUses() {
        assertEquals("좋아요한 음악", savedListTitle("liked", "music"))
        assertEquals("좋아요한 동영상", savedListTitle("liked", "video"))
        assertEquals("좋아요", savedListTitle("liked", "all"))
        assertEquals("최근 들은 음악", savedListTitle("history", "music"))
        assertEquals("최근 본 동영상", savedListTitle("history", "video"))
        assertEquals("최근 기록", savedListTitle("history", "all"))
        // The tablet rail opens the same page with a different word for "liked".
        assertEquals("좋아요", savedListTitle("favorites", "all"))
    }

    // ---- settings ---------------------------------------------------------

    @Test
    fun aPlaylistBackdropDefaultsToTheBlurItAlwaysHad() {
        assertEquals(PlaylistBackdrop.Blurred, PlaylistBackdrop.of(null))
        assertEquals(PlaylistBackdrop.Blurred, PlaylistBackdrop.of("nonsense"))
        assertEquals(PlaylistBackdrop.MonoGradient, PlaylistBackdrop.of("MonoGradient"))
    }

    @Test
    fun theLibraryOpensOnTheChosenShelf() {
        assertEquals("Music", libraryStartView(LibraryStart.Music, "YouTube"))
        assertEquals("All", libraryStartView(LibraryStart.All, "Music"))
        // 마지막 탭 유지 follows the saved shelf, and a fresh install starts on 전체.
        assertEquals("YouTube", libraryStartView(LibraryStart.Last, "YouTube"))
        assertEquals("All", libraryStartView(LibraryStart.Last, null))
        assertEquals("All", libraryStartView(LibraryStart.Last, "bogus"))
        assertEquals(LibraryStart.Last, LibraryStart.of(null))
    }

    @Test
    fun theOpeningShelfIsRemembered() {
        val settings = SettingsStore.get(ApplicationProvider.getApplicationContext())
        val before = settings.libraryStart.value
        settings.setLibraryStart(LibraryStart.Music)
        assertEquals(LibraryStart.Music, settings.libraryStart.value)
        settings.setLibraryStart(before)
    }

    // ---- the mood pages ---------------------------------------------------

    @Test
    fun everyMoodHasAStableKeyAndItsOwnPage() {
        val pages = MoodPages.all
        assertTrue(pages.size >= 6)
        assertEquals(pages.size, pages.map { it.key }.distinct().size)
        assertEquals(pages.size, pages.map { it.query }.distinct().size)
        pages.forEach { page ->
            assertTrue(page.label.isNotBlank())
            assertTrue(page.query.isNotBlank())
            assertNotNull(MoodPages.of(page.key))
        }
        assertNull(MoodPages.of("not-a-mood"))
    }

    // ---- the swipe skip ---------------------------------------------------

    @Test
    fun aSmallWobbleNeverChangesTheSong() {
        assertEquals(0, SwipeSkip.direction(0f, 360f))
        assertEquals(0, SwipeSkip.direction(30f, 360f))
        assertEquals(0, SwipeSkip.direction(-30f, 360f))
        // Below a fifth of a narrow bar, the 64dp floor still protects a reach for play.
        assertEquals(0, SwipeSkip.direction(40f, 200f))
    }

    @Test
    fun rightGoesBackAndLeftGoesForward() {
        assertEquals(-1, SwipeSkip.direction(120f, 360f))
        assertEquals(1, SwipeSkip.direction(-120f, 360f))
        assertEquals(-1, SwipeSkip.direction(90f, 300f))
        assertEquals(1, SwipeSkip.direction(-90f, 300f))
        assertEquals(0, SwipeSkip.direction(60f, 300f))
    }

    @Test
    fun theBarFliesOutTheWayTheFingerPushedIt() {
        assertTrue(SwipeSkip.exitOffset(-1, 360f) > 0f)
        assertTrue(SwipeSkip.exitOffset(1, 360f) < 0f)
        assertEquals(0f, SwipeSkip.exitOffset(0, 360f))
    }

    // ---- the rolling numbers ---------------------------------------------

    @Test
    fun aNumberOnItsWayIsTheTruthTimesTheRoll() {
        assertEquals(0L, CountUp.at(120L, 0f))
        assertEquals(60L, CountUp.at(120L, 0.5f))
        assertEquals(120L, CountUp.at(120L, 1f))
        // A frame past the end never shows more than the real number.
        assertEquals(120L, CountUp.at(120L, 1.7f))
        assertEquals(0L, CountUp.at(120L, -1f))
        assertEquals(0L, CountUp.at(-5L, 1f))
    }

    // ---- the pinned lyric provider ---------------------------------------

    @Test
    fun aPinnedProviderIsKeptForItsSong() {
        val store = LibraryStore.get(ApplicationProvider.getApplicationContext())
        val id = "v220-test-" + System.nanoTime()
        assertNull(store.lyricSource(id))
        store.setLyricSource(id, "LRCLIB")
        assertEquals("LRCLIB", store.lyricSource(id))
        store.setLyricSource(id, null)
        assertNull(store.lyricSource(id))
    }

    @Test
    fun aSyncNudgeIsStoredPerSongAndClamped() {
        val store = LibraryStore.get(ApplicationProvider.getApplicationContext())
        val id = "v220-offset-" + System.nanoTime()
        assertEquals(0L, store.lyricOffset(id))
        store.setLyricOffset(id, 700L)
        assertEquals(700L, store.lyricOffset(id))
        store.setLyricOffset(id, 99_000L)
        assertEquals(15_000L, store.lyricOffset(id))
        store.setLyricOffset(id, 0L)
        assertEquals(0L, store.lyricOffset(id))
    }

    @Test
    fun theChartIsKeptOnceUnderOneSource() {
        assertEquals("chart:top100", TOP100_SOURCE)
    }
}
