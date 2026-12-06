package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.data.FlowPace
import com.velomusic.app.ui.FlowHomeEase
import com.velomusic.app.ui.FlowLogoEase
import com.velomusic.app.ui.FlowLogoSizeEase
import com.velomusic.app.ui.VeloLogo
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * What the water flow is, without a screen.
 *
 * 1.8.0 moved the moves onto the motion the listener compared against Mochy-Music: a quiet
 * low-stiffness spring for the player and a long geometric flight for the mark. These tests
 * hold the numbers of that specification - the timings, the two curves, the exponential
 * resizing and the rising home - so a later edit cannot quietly change the feel.
 *
 *  - the mark holds 150ms, then flies 660ms on `cubic-bezier(0.55, 0, 0.1, 1)`;
 *  - its size shrinks on `cubic-bezier(0.45, 0, 0.1, 1)` by a ratio, not by a difference;
 *  - the home rises from 80ms into the flight, over 520ms;
 *  - the player is `spring(dampingRatio = 0.96, stiffness = 80)` at 1.00x.
 */
class V175Test {

    // ------------------------------------------------------------------
    // The clock
    // ------------------------------------------------------------------

    @Test
    fun theMovesRunOnTheMochyClock() {
        assertEquals(150, WaterFlow.OPENING_HOLD_MS)
        assertEquals(660, WaterFlow.OPENING_FLIGHT_MS)
        assertEquals(80, WaterFlow.HOME_RISE_DELAY_MS)
        assertEquals(520, WaterFlow.HOME_RISE_MS)
        // The player's spring, exactly as specified at the default pace.
        assertEquals(0.96f, WaterFlow.PLAYER_DAMPING, 0.0001f)
        assertEquals(80f, WaterFlow.PLAYER_STIFFNESS, 0.0001f)
        assertEquals(80f, WaterFlow.playerStiffness(FlowPace.NORMAL), 0.0001f)
    }

    @Test
    fun theSpringIsScaledByTheSquaredPace() {
        // A spring's frequency is the square root of its stiffness: squaring the pace keeps
        // the tail and the damping identical and only shortens the move.
        assertEquals(80f * 1.5f * 1.5f, WaterFlow.playerStiffness(1.5f), 0.01f)
        assertEquals(80f * 0.65f * 0.65f, WaterFlow.playerStiffness(0.65f), 0.01f)
        // The time to settle follows the frequency: slower pace, longer tail.
        assertTrue(WaterFlow.openMs(0.65f) > WaterFlow.openMs(1f))
        assertTrue(WaterFlow.openMs(1f) > WaterFlow.openMs(1.5f))
        // Near a second at the default: the long soft tail the listener asked for.
        val settle = WaterFlow.openMs(1f)
        assertTrue("settle $settle", settle in 420..700)
        // Opening and closing are the same spring, so they take the same time.
        assertEquals(WaterFlow.openMs(1f), WaterFlow.closeMs(1f))
    }

    // ------------------------------------------------------------------
    // The curves, frame by frame
    // ------------------------------------------------------------------

    @Test
    fun theMarkCrossesOnTheSpecifiedCurve() {
        // `cubic-bezier(0.55, 0, 0.1, 1)`: a slow leave, a fast middle, a settle.
        assertTrue(WaterFlow.flightProgress(0.10f) < 0.05f)
        assertTrue(WaterFlow.flightProgress(0.25f) < 0.20f)
        assertTrue(WaterFlow.flightProgress(0.50f) > 0.75f)
        assertTrue(WaterFlow.flightProgress(0.80f) > 0.96f)
    }

    @Test
    fun theMarkShrinksOnItsOwnCurveAheadOfTheFlight() {
        // `cubic-bezier(0.45, 0, 0.1, 1)` is a touch ahead of the position curve, so the
        // mark has already given up its size when it nears the corner.
        assertEquals(WaterFlow.sizeProgress(0f), 0f, 0.0001f)
        assertEquals(WaterFlow.sizeProgress(1f), 1f, 0.0001f)
        var x = 0.05f
        while (x < 1f) {
            assertTrue(
                "size is ahead of position at $x",
                WaterFlow.sizeProgress(x) >= WaterFlow.flightProgress(x) - 0.0001f
            )
            x += 0.05f
        }
    }

    @Test
    fun theSizeChangesByARatioNotByADifference() {
        // At halfway a shrinking 160dp mark is the geometric mean of its two sizes, not the
        // average: 78dp, not 99dp. That is what makes it read as moving away from the eye.
        val half = WaterFlow.geometric(160f, 38f, 0.5f)
        assertEquals(77.974f, half, 0.01f)
        assertEquals(160f, WaterFlow.geometric(160f, 38f, 0f), 0.001f)
        assertEquals(38f, WaterFlow.geometric(160f, 38f, 1f), 0.001f)
        // Growing uses the same rule, and a degenerate size falls back to a plain lerp.
        assertEquals(160f, WaterFlow.geometric(38f, 160f, 1f), 0.001f)
        assertEquals(10f, WaterFlow.geometric(0f, 10f, 1f), 0.001f)
    }

    @Test
    fun theFlightRectangleLandsExactlyOnTheHeader() {
        val from = WaterFlow.openingMarkRect(1080f, 2340f, 440f)
        val header = WfRect(56f, 120f, 152f, 216f)
        val landed = WaterFlow.flightRect(from, header, 1f)
        assertEquals(header.centerX, landed.centerX, 0.01f)
        assertEquals(header.centerY, landed.centerY, 0.01f)
        assertEquals(header.width, landed.width, 0.01f)
        assertEquals(header.height, landed.height, 0.01f)
        // And it starts exactly as the big mark, centred where the reference opens.
        val start = WaterFlow.flightRect(from, header, 0f)
        assertEquals(from.centerX, start.centerX, 0.01f)
        assertEquals(from.width, start.width, 0.01f)
    }

    @Test
    fun theHomeRisesEightMillisecondsAfterTheFlightStarts() {
        // Nothing has moved 80ms in, and everything has arrived 520ms later.
        assertEquals(0f, WaterFlow.homeProgress(0f), 0.001f)
        assertEquals(0f, WaterFlow.homeProgress(80f / 660f), 0.001f)
        assertEquals(1f, WaterFlow.homeProgress(600f / 660f), 0.001f)
        assertEquals(1f, WaterFlow.homeProgress(1f), 0.001f)
        // Monotonic in between: a rise, never a bounce.
        var previous = 0f
        var x = 0f
        while (x <= 1f) {
            val value = WaterFlow.homeProgress(x)
            assertTrue(value >= previous - 1e-4f)
            previous = value
            x += 0.01f
        }
    }

    @Test
    fun everyMoveStartsAtNothingAndEndsExactlyThere() {
        listOf<Pair<String, (Float) -> Float>>(
            "flight" to WaterFlow::flightProgress,
            "size" to WaterFlow::sizeProgress,
            "home" to WaterFlow::homeProgress
        ).forEach { (name, curve) ->
            assertEquals("$name start", 0f, curve(0f), 0.0001f)
            assertEquals("$name end", 1f, curve(1f), 0.0001f)
            assertEquals("$name below", 0f, curve(-1f), 0.0001f)
            assertEquals("$name above", 1f, curve(2f), 0.0001f)
        }
    }

    @Test
    fun noMoveOversehootsItsDestination() {
        // A settle, not a bounce: the mark does not pass the header corner and come back.
        listOf<Pair<String, (Float) -> Float>>(
            "flight" to WaterFlow::flightProgress,
            "size" to WaterFlow::sizeProgress,
            "home" to WaterFlow::homeProgress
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
        // The whole complaint behind this spec was a spring that jumped and then crawled.
        // The flight leaves slowly and spends its last fifth arriving.
        assertTrue(WaterFlow.flightProgress(0.2f) < 0.10f)
        assertTrue(WaterFlow.flightProgress(0.5f) > 0.75f)
        assertTrue(WaterFlow.flightProgress(1f) - WaterFlow.flightProgress(0.8f) < 0.05f)
        assertEquals(0f, FlowHomeEase.transform(0f), 0.001f)
        assertEquals(1f, FlowHomeEase.transform(1f), 0.001f)
    }

    @Test
    fun theEasingsHandTheSameCurveToCompose() {
        assertEquals(WaterFlow.flightProgress(0.37f), FlowLogoEase.transform(0.37f), 0.0001f)
        assertEquals(WaterFlow.sizeProgress(0.61f), FlowLogoSizeEase.transform(0.61f), 0.0001f)
        assertEquals(WaterFlow.homeProgress(0.44f), FlowHomeEase.transform(0.44f), 0.0001f)
        assertEquals(0f, FlowLogoEase.transform(0f), 0.0001f)
        assertEquals(1f, FlowLogoSizeEase.transform(1f), 0.0001f)
        assertTrue(abs(WaterFlow.flightProgress(0.9f) - 1f) < 0.01f)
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
