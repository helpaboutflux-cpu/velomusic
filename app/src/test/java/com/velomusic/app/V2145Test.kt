package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.ChartCache
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.ui.BackdropArt
import com.velomusic.app.ui.Playhead
import com.velomusic.app.ui.SWEEP_STEP_MS
import com.velomusic.app.ui.secondStep
import com.velomusic.app.ui.sweepStep
import kotlinx.coroutines.runBlocking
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
 * v2.14.5: the version the listener asked for after v2.14.4 still answered slowly
 * ("이게 막 짜증날정도로 느려", "정상이었는데 업데이트할수록 이상해져").
 *
 * The audit that came before this build found four stacks of work landing in the same frames:
 * the playhead read in composition (the player redrew at the display's rate for the whole
 * length of a song), the lyric sweep rebuilt letter by letter on every one of those frames,
 * full-screen render-effect blurs in every backdrop, and file reads and library rewrites on
 * the main thread. These tests hold the shapes that stopped each of them, plus the small
 * numbers the shapes depend on.
 */
@RunWith(RobolectricTestRunner::class)
class V2145Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun cleanUp() {
        SettingsStore.resetForTest()
        ChartCache.clear(context)
        BackdropArt.clear()
    }

    private fun source(path: String): String = sequenceOf(
        File("src/main/java/com/velomusic/app/$path"),
        File("app/src/main/java/com/velomusic/app/$path")
    ).firstOrNull { it.isFile }?.readText() ?: error("source not found: $path")

    // ---- the playhead ------------------------------------------------------

    @Test
    fun theSweepStepsThirtyTimesASecondAndTheClockOnceASecond() {
        assertEquals(33L, SWEEP_STEP_MS)
        assertEquals(0L, sweepStep(32L))
        assertEquals(33L, sweepStep(33L))
        assertEquals(33L, sweepStep(65L))
        assertEquals(66L, sweepStep(66L))
        // The clock under the seek line is written as 01:23, so it only has to change when
        // the second does.
        assertEquals(0L, secondStep(999L))
        assertEquals(1_000L, secondStep(1_000L))
        assertEquals(83_000L, secondStep(83_999L))
    }

    @Test
    fun thePlayheadIsAnObjectWithThreeReadersAndTheLyricNudge() {
        val playhead = Playhead()
        playhead.rawState.longValue = 12_345L
        playhead.secondState.longValue = secondStep(12_345L)
        playhead.sweepState.longValue = sweepStep(12_345L)
        assertEquals(12_345L, playhead.ms)
        assertEquals(12_000L, playhead.second)
        assertEquals(12_342L, playhead.sweep)
        // The words move with the nudge, the seek line and the clock never do.
        playhead.offsetMs = 500L
        assertEquals(12_845L, playhead.lyricMs)
        assertEquals(12_345L, playhead.ms)
        assertEquals(12_000L, playhead.second)
    }

    @Test
    fun thePlayerHandsTheClockDownInsteadOfReadingIt() {
        val player = source("ui/PlayerScreen.kt")
        // The overlay no longer samples the position itself: the panes take the object, and
        // nothing in the player's own composition reads a number that changes per frame.
        assertFalse(player.contains("rememberPlaybackPosition("))
        assertTrue(player.contains("val playhead = rememberPlayhead("))
        assertTrue(player.contains("playhead = playhead"))
        // The seek line and the clock read it where they draw.
        assertTrue(player.contains("position = { playhead.ms }"))
        assertTrue(player.contains("formatTime(playhead.second)"))
        // Only the line that is singing reads the sweep, and it reads its own step.
        assertTrue(player.contains("buildSweep(line, playhead.sweep, Velo.PlayerInk)"))
        assertFalse(player.contains("buildSweep(line, positionMs, Velo.PlayerInk)"))
    }

    @Test
    fun theVideoScreenHandsItDownToo() {
        val video = source("ui/VideoScreen.kt")
        assertFalse(video.contains("rememberPlaybackPosition("))
        assertTrue(video.contains("val playhead = rememberPlayhead("))
        assertTrue(video.contains("position = { playhead.ms }"))
    }

    @Test
    fun bothSeekBarsReadThePlayheadInTheirOwnDrawPass() {
        val seek = source("ui/Seek.kt")
        // A `Long` parameter is read where it is passed - in composition. A function is read
        // where the bar draws, which is the only thing a frame of playback has to touch.
        assertTrue(seek.contains("fun MochySeekBar(\n    /**"))
        assertTrue(seek.contains("position: () -> Long,"))
        assertTrue(seek.contains("fun VeloSeekBar(\n    /**"))
        // The canvas, not a Box whose width is a fraction of the playhead.
        assertTrue(seek.contains("Canvas(Modifier.fillMaxSize()) {"))
        assertFalse(seek.contains(".fillMaxWidth(fraction)"))
    }

    // ---- the backdrops -----------------------------------------------------

    @Test
    fun theBackdropsAreBakedOnceInsteadOfBlurredEveryFrame() {
        val player = source("ui/PlayerScreen.kt")
        val loop = source("ui/LoopScreen.kt")
        // The two full-screen render-effect blurs behind the player's words are gone: the
        // wash is made once per song by BackdropArt.
        assertFalse(player.contains(".blur(64.dp)"))
        assertFalse(player.contains(".blur(48.dp)"))
        assertTrue(player.contains("BackdropArt.get(context, art)"))
        // And the Loop page - three of them composed at once by the pager - draws the same
        // baked picture instead of a 60dp and a 48dp live blur.
        assertFalse(loop.contains(".blur(60.dp)"))
        assertFalse(loop.contains(".blur(48.dp)"))
        assertTrue(loop.contains("BackdropArt.get(context, track.thumbnail, BackdropArt.RADIUS_WIDE)"))
    }

    @Test
    fun theBakedWashIsKeptBySong() {
        // Nothing is baked without a picture, and the cache starts empty and lets go.
        BackdropArt.clear()
        assertNull(BackdropArt.cached(null))
        assertNull(BackdropArt.cached("https://example.invalid/a.jpg"))
        assertEquals(18, BackdropArt.RADIUS)
        assertEquals(24, BackdropArt.RADIUS_WIDE)
    }

    // ---- the chart cache ---------------------------------------------------

    @Test
    fun theChartCacheIsReadAndWrittenOffTheMainThread() {
        val rows = listOf(track("a"))
        runBlocking {
            ChartCache.putOnIo(context, "top:Melon", rows, now = 5_000L)
            val read = ChartCache.getOnIo(context, "top:Melon", now = 5_000L + 60_000L)
            assertEquals(1, read?.size)
            assertEquals("a", read?.first()?.id)
        }
    }

    @Test
    fun theChartCacheKeepsTheParsedFileBetweenReadsAndForgetsItWhenItChanges() {
        ChartCache.clear(context)
        ChartCache.put(context, "genre:51", listOf(track("b")), now = 1_000L)
        assertNotNull(ChartCache.get(context, "genre:51", now = 2_000L))
        // The file goes away behind the cache's back (another process, a clear): the stamp
        // no longer matches and the next read is empty, not a stale answer.
        val file = File(context.filesDir, "chart_cache.json")
        assertTrue(file.exists())
        file.delete()
        ChartCache.invalidate()
        assertNull(ChartCache.get(context, "genre:51", now = 2_000L))
    }

    // ---- the library's own writes -----------------------------------------

    @Test
    fun theListenCountIsFlushedEveryThirtySecondsInsteadOfEveryTen() {
        val player = source("player/PlaybackManager.kt")
        assertTrue(player.contains("private const val LISTEN_FLUSH_MS = 30_000L"))
        // v2.15.8 renamed the pending amount to listenPending (the ticker now stops on pause).
        assertTrue(player.contains("listenPending >= LISTEN_FLUSH_MS || !hearing"))
        assertFalse(player.contains("listenPending >= 10_000L"))
    }

    // ---- the pages behind the front one -----------------------------------

    @Test
    fun aPageBehindAnotherDoesNotFollowTheLibrary() {
        val home = source("ui/MusicHomeScreen.kt")
        val library = source("ui/LibraryScreen.kt")
        val search = source("ui/SearchScreen.kt")
        val helper = source("ui/ActiveLibrary.kt")
        assertTrue(helper.contains("fun rememberLibraryWhileActive("))
        assertTrue(home.contains("rememberLibraryWhileActive(active)"))
        assertTrue(library.contains("rememberLibraryWhileActive()"))
        assertTrue(search.contains("rememberLibraryWhileActive(searchActive)"))
        // The home's two heavy derivations keep what they built while the page is away.
        assertTrue(home.contains("if (!active) lastDerived.artists"))
        assertTrue(home.contains("if (!active) lastDerived.similar"))
    }

    // ---- the settings and the fade ---------------------------------------

    @Test
    fun theCanvasVideoIsOffUntilTheListenerAsksForIt() {
        SettingsStore.resetForTest()
        val settings = SettingsStore.get(context)
        assertFalse(settings.canvasVideoFallback)
        settings.canvasVideoFallback = true
        assertTrue(settings.canvasVideoFallback)
        settings.canvasVideoFallback = false
        assertFalse(settings.canvasVideoFallback)
    }

    @Test
    fun thePictureFadeIsAThirdOfWhatItWas() {
        val components = source("ui/Components.kt")
        assertTrue(components.contains("fun rememberImageRequest(model: Any?, crossfadeMs: Int = 90, lightweight: Boolean = false): ImageRequest"))
        assertFalse(components.contains("crossfadeMs: Int = 220"))
    }

    // ---- the release ------------------------------------------------------

    @Test
    fun theReleaseCarriesItsOwnBaselineProfile() {
        val gradle = sequenceOf(File("build.gradle.kts"), File("app/build.gradle.kts"))
            .firstOrNull { it.isFile }?.readText() ?: error("build.gradle.kts not found")
        assertTrue(gradle.contains("versionCode = 67"))
        assertTrue(gradle.contains("versionName = \"2.15.12\""))
        // v2.14.6 is the first build with R8 on (V2146Test holds the keep-rule invariants);
        // the profile still has to ride along in the release.
        assertTrue(gradle.contains("isMinifyEnabled = true"))

        val profile = sequenceOf(
            File("src/main/baseline-prof.txt"),
            File("app/src/main/baseline-prof.txt")
        ).firstOrNull { it.isFile } ?: error("baseline-prof.txt not found")
        val text = profile.readText()
        // The app's own classes, not only the dependencies' bundled rules. A class rule
        // carries no flags (the profile compiler refuses them); a method rule carries HSP.
        assertTrue(text.contains("Lcom/velomusic/app/MainActivity;"))
        assertTrue(text.contains("HSPLcom/velomusic/app/MainActivity;->onCreate(Landroid/os/Bundle;)V"))
        assertTrue(text.contains("Lcom/velomusic/app/VeloApp;"))
        assertTrue(text.contains("Lcom/velomusic/app/ui/PlayerScreenKt;"))
        assertTrue(text.contains("Lcom/velomusic/app/ui/MusicHomeScreenKt;"))
        assertTrue(text.contains("Lcom/velomusic/app/data/LibraryStore;"))
        assertTrue(text.contains("Lcom/velomusic/app/player/PlaybackManager;"))
        assertTrue(text.lines().count { it.startsWith("Lcom/velomusic") } > 300)
    }

    private fun track(id: String) = Track(
        id = id,
        title = "Song $id",
        artist = "Artist $id",
        thumbnail = null,
        durationSec = 200
    )
}
