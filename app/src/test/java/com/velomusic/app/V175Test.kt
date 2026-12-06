package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.ui.FlowCloseEase
import com.velomusic.app.ui.FlowLogoEase
import com.velomusic.app.ui.FlowOpenEase
import com.velomusic.app.ui.VeloLogo
import com.velomusic.app.ui.WaterFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * What 1.7.5 holds without a screen: the water flow moves run on the reference recording's
 * own clock.
 *
 * The listener sent a 29.97fps capture of the animation and said its speed was exactly
 * right. These are the numbers measured off it, frame by frame - one frame every 33.33ms -
 * and the curves fitted to them. If a later change to the easing makes the app faster than
 * the video or slower than it, one of the tests below fails and says by how much.
 *
 *  - the opening holds the mark ~150ms and then crosses in 277ms;
 *  - the player opens in 395ms and closes in 227ms;
 *  - none of the three overshoots: the reference settles, it does not bounce.
 */
class V175Test {

    private val frameMs = 33.333f

    /** The reference opening: the mark's distance travelled, frame by frame. */
    private val openingFrames = listOf(0.0, 0.072, 0.215, 0.527, 0.743, 0.856, 0.907, 0.968, 0.989, 0.999)
    private val openingMs = 277f

    /** The reference expand: the cover's growth from the bar's tile to the player's square. */
    private val expandFrames = listOf(0.0, 0.079, 0.368, 0.553, 0.711, 0.816, 0.868, 0.921, 0.947, 0.974, 0.974, 1.0)
    private val expandMs = 395f

    /** The reference close: the same square going back into the card. */
    private val closeFrames = listOf(0.0, 0.13, 0.39, 0.61, 0.79, 0.89, 0.97)
    private val closeMs = 227f

    // ------------------------------------------------------------------
    // The clock
    // ------------------------------------------------------------------

    @Test
    fun theMovesRunForTheTimeTheVideoTakes() {
        // Five frames of stillness, then the flight.
        assertEquals(150, WaterFlow.OPENING_HOLD_MS)
        assertEquals(280, WaterFlow.OPENING_FLIGHT_MS)
        // Four hundred milliseconds up, a quarter of a second back down.
        assertEquals(400, WaterFlow.OPEN_MS)
        assertEquals(240, WaterFlow.CLOSE_MS)
        // The video's own durations, which the constants round to a frame.
        assertTrue(abs(WaterFlow.OPENING_FLIGHT_MS - openingMs) <= 3f)
        assertTrue(abs(WaterFlow.OPEN_MS - expandMs) <= 5f)
        assertTrue(abs(WaterFlow.CLOSE_MS - closeMs) <= 15f)
    }

    // ------------------------------------------------------------------
    // The curves, frame for frame
    // ------------------------------------------------------------------

    @Test
    fun theMarkCrossesAtTheVideosSpeedEachFrame() {
        openingFrames.forEachIndexed { index, measured ->
            val x = index * frameMs / openingMs
            val ours = if (x >= 1f) 1f else WaterFlow.flightProgress(x)
            assertTrue(
                "frame $index: the video is at $measured, the app at $ours",
                abs(ours - measured) < 0.03f
            )
        }
    }

    @Test
    fun theCoverGrowsAtTheVideosSpeedEachFrame() {
        expandFrames.forEachIndexed { index, measured ->
            val x = index * frameMs / expandMs
            val ours = if (x >= 1f) 1f else WaterFlow.openProgress(x)
            assertTrue(
                "frame $index: the video is at $measured, the app at $ours",
                abs(ours - measured) < 0.03f
            )
        }
    }

    @Test
    fun theCoverGoesBackAtTheVideosSpeedEachFrame() {
        closeFrames.forEachIndexed { index, measured ->
            val x = index * frameMs / closeMs
            val ours = if (x >= 1f) 1f else WaterFlow.closeProgress(x)
            assertTrue(
                "frame $index: the video is at $measured, the app at $ours",
                abs(ours - measured) < 0.03f
            )
        }
    }

    @Test
    fun everyMoveStartsAtNothingAndEndsExactlyThere() {
        listOf<Pair<String, (Float) -> Float>>(
            "opening" to WaterFlow::flightProgress,
            "open" to WaterFlow::openProgress,
            "close" to WaterFlow::closeProgress
        ).forEach { (name, curve) ->
            assertEquals("$name start", 0f, curve(0f), 0.0001f)
            assertEquals("$name end", 1f, curve(1f), 0.0001f)
            assertEquals("$name below", 0f, curve(-1f), 0.0001f)
            assertEquals("$name above", 1f, curve(2f), 0.0001f)
        }
    }

    @Test
    fun noMoveOvershootsItsDestination() {
        // The reference settles into place - it does not pass the header corner, or the
        // player's square, and come back. A spring that ran 6% past it was what the listener
        // heard as a bounce, so this is the test that keeps it gone.
        listOf<Pair<String, (Float) -> Float>>(
            "opening" to WaterFlow::flightProgress,
            "open" to WaterFlow::openProgress,
            "close" to WaterFlow::closeProgress
        ).forEach { (name, curve) ->
            var peak = 0f
            var previous = 0f
            var x = 0f
            while (x <= 1f) {
                val value = curve(x)
                assertTrue("$name runs backwards at $x", value >= previous - 1e-5f)
                peak = maxOf(peak, value)
                previous = value
                x += 0.002f
            }
            assertTrue("$name peaked at $peak", peak <= 1.0005f)
        }
    }

    @Test
    fun theStartIsSoftAndTheEndIsALongSettle() {
        // The whole complaint about 1.7.4 was the front-loaded spring: 70% of the distance in
        // the first fifth of the time. The measured moves are gentler than that at the start
        // and spend their last third of the clock settling.
        assertTrue(WaterFlow.flightProgress(0.2f) < 0.20f)
        assertTrue(WaterFlow.openProgress(0.2f) < 0.50f)
        assertTrue(WaterFlow.openProgress(0.5f) > 0.80f)
        assertTrue(WaterFlow.openProgress(1f) - WaterFlow.openProgress(0.75f) < 0.10f)
        assertTrue(WaterFlow.flightProgress(1f) - WaterFlow.flightProgress(0.75f) < 0.08f)
    }

    @Test
    fun theEasingsHandTheSameCurveToCompose() {
        assertEquals(WaterFlow.flightProgress(0.37f), FlowLogoEase.transform(0.37f), 0.0001f)
        assertEquals(WaterFlow.openProgress(0.61f), FlowOpenEase.transform(0.61f), 0.0001f)
        assertEquals(WaterFlow.closeProgress(0.44f), FlowCloseEase.transform(0.44f), 0.0001f)
        assertEquals(0f, FlowOpenEase.transform(0f), 0.0001f)
        assertEquals(1f, FlowCloseEase.transform(1f), 0.0001f)
    }

    // ------------------------------------------------------------------
    // The mark is the app's own icon
    // ------------------------------------------------------------------

    @Test
    fun theMarkIsTheLauncherIconsThreeBars() {
        assertEquals(3, VeloLogo.BARS.size)
        val left = VeloLogo.BARS[0]
        val middle = VeloLogo.BARS[1]
        val right = VeloLogo.BARS[2]
        // The icon's two outer bars are its ink, the middle one carries the app's purple.
        assertEquals(VeloLogo.INK, left.color)
        assertEquals(VeloLogo.ACCENT, middle.color)
        assertEquals(VeloLogo.INK, right.color)
        assertTrue(VeloLogo.ACCENT != VeloLogo.INK)
        assertTrue(VeloLogo.PAPER != VeloLogo.INK)
        // The staggered "V": the right bar is the tallest, the middle one hangs lowest.
        assertTrue(right.height > left.height)
        assertTrue(left.height > middle.height)
        assertTrue(middle.top + middle.height > left.top + left.height)
        assertTrue(right.top < left.top)
    }

    @Test
    fun theBarsSitInsideThePlateAndStayCentered() {
        VeloLogo.BARS.forEach { bar ->
            assertTrue("left ${bar.left}", bar.left > 0f)
            assertTrue("top ${bar.top}", bar.top > 0f)
            assertTrue("right ${bar.left + bar.width}", bar.left + bar.width < 1f)
            assertTrue("bottom ${bar.top + bar.height}", bar.top + bar.height < 1f)
            // Capsules: the bars of the icon are round-ended, never sharp tiles.
            assertTrue("width ${bar.width}", bar.width in 0.09f..0.11f)
        }
        val leftEdge = VeloLogo.BARS.minOf { it.left }
        val rightEdge = VeloLogo.BARS.maxOf { it.left + it.width }
        assertEquals(0.5f, (leftEdge + rightEdge) / 2f, 0.01f)
        val topEdge = VeloLogo.BARS.minOf { it.top }
        val bottomEdge = VeloLogo.BARS.maxOf { it.top + it.height }
        assertEquals(0.5f, (topEdge + bottomEdge) / 2f, 0.01f)
    }

    @Test
    fun theMarksColoursAreTheIconsOwn() {
        // Cream paper, near-black ink, the one purple - taken off the rendered launcher icon.
        assertEquals(Color(0xFFFDFCF9), VeloLogo.PAPER)
        assertEquals(Color(0xFF22252C), VeloLogo.INK)
        assertEquals(Color(0xFF8465EC), VeloLogo.ACCENT)
    }
}
