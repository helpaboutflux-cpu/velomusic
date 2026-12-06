package com.velomusic.app

import com.velomusic.app.ui.FlowBounds
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * What 1.7.4 holds without a screen: the arithmetic of the two moves the listener named
 * "water flow".
 *
 *  - the opening's mark travels from the middle of the screen to the header's measured
 *    rectangle and lands on it *exactly*, on a spring that settles instead of stopping;
 *  - the player's card grows out of the mini player's own measured rectangle into the whole
 *    screen, its corner melts to square, and the small cover becomes the full player's
 *    square while it slides up;
 *  - the closing is the same path run backwards, so the card always ends on the bar it came
 *    from, and every layer's opacity is between nothing and everything at every frame.
 */
class V174Test {

    // ------------------------------------------------------------------
    // The pieces
    // ------------------------------------------------------------------

    private val screen = WfRect(0f, 0f, 1080f, 2340f)
    private val miniCard = WfRect(38f, 1960f, 1042f, 2130f)
    private val miniCover = WfRect(66f, 1986f, 200f, 2120f)
    private val fullCover = WfRect(168f, 300f, 912f, 1044f)

    @Test
    fun theInterpolationHitsBothEndsExactly() {
        val start = WaterFlow.lerpRect(miniCard, screen, 0f)
        val end = WaterFlow.lerpRect(miniCard, screen, 1f)
        assertEquals(miniCard, start)
        assertEquals(screen, end)
    }

    @Test
    fun theInterpolationIsLinearInBetween() {
        val half = WaterFlow.lerpRect(miniCard, screen, 0.5f)
        assertEquals((miniCard.left + screen.left) / 2f, half.left, 0.001f)
        assertEquals((miniCard.top + screen.top) / 2f, half.top, 0.001f)
        assertEquals((miniCard.right + screen.right) / 2f, half.right, 0.001f)
        assertEquals((miniCard.bottom + screen.bottom) / 2f, half.bottom, 0.001f)
    }

    @Test
    fun theCardOnlyEverGrowsOnTheWayUp() {
        var previous = 0f
        var t = 0f
        while (t <= 1f) {
            val rect = WaterFlow.lerpRect(miniCard, screen, t)
            assertTrue("area at $t", rect.width * rect.height >= previous)
            previous = rect.width * rect.height
            t += 0.05f
        }
    }

    @Test
    fun theCoverSlidesUpAndGrowsAtOnce() {
        val start = WaterFlow.lerpRect(miniCover, fullCover, 0f)
        val end = WaterFlow.lerpRect(miniCover, fullCover, 1f)
        assertEquals(miniCover.top, start.top, 0.001f)
        assertEquals(fullCover.top, end.top, 0.001f)
        // Up the screen: the top of the cover only ever moves toward the player's square.
        var previous = start.top
        var t = 0.1f
        while (t <= 1f) {
            val top = WaterFlow.lerpRect(miniCover, fullCover, t).top
            assertTrue("top at $t", top <= previous + 0.001f)
            previous = top
            t += 0.1f
        }
        assertTrue(end.width > start.width * 4f)
        // The cover keeps its square shape the whole way (both ends are squares).
        val half = WaterFlow.lerpRect(miniCover, fullCover, 0.5f)
        assertEquals(half.width, half.height, 0.001f)
    }

    // ------------------------------------------------------------------
    // Corners, glass, field and words
    // ------------------------------------------------------------------

    @Test
    fun theCornerMeltsFromTheBarToThePage() {
        assertEquals(WaterFlow.CARD_RADIUS_DP, WaterFlow.containerRadiusDp(0f), 0.001f)
        assertEquals(0f, WaterFlow.containerRadiusDp(1f), 0.001f)
        val half = WaterFlow.containerRadiusDp(0.5f)
        assertTrue(half > 0f && half < WaterFlow.CARD_RADIUS_DP)
    }

    @Test
    fun theCoverCornerOpensWithTheCover() {
        assertEquals(WaterFlow.COVER_RADIUS_DP, WaterFlow.coverRadiusDp(0f), 0.001f)
        assertEquals(WaterFlow.PLAYER_COVER_RADIUS_DP, WaterFlow.coverRadiusDp(1f), 0.001f)
    }

    @Test
    fun everyLayerStaysBetweenNothingAndEverything() {
        var t = 0f
        while (t <= 1f) {
            listOf(
                WaterFlow.glassAlpha(t),
                WaterFlow.backdropAlpha(t),
                WaterFlow.miniLayerAlpha(t),
                WaterFlow.fullLayerAlpha(t),
                WaterFlow.coverRadiusDp(t) / WaterFlow.PLAYER_COVER_RADIUS_DP
            ).forEach { value ->
                assertTrue("value $value at $t", value >= -0.0001f && value <= 1.0001f)
            }
            t += 0.02f
        }
    }

    @Test
    fun theGlassBarGivesWayToTheField() {
        assertEquals(1f, WaterFlow.glassAlpha(0f), 0.001f)
        assertEquals(0f, WaterFlow.glassAlpha(1f), 0.001f)
        assertEquals(0f, WaterFlow.backdropAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.backdropAlpha(1f), 0.001f)
        // The field is in while the glass is still going out: no frame shows neither.
        val t = 0.2f
        assertTrue(WaterFlow.backdropAlpha(t) > 0.2f)
        assertTrue(WaterFlow.glassAlpha(t) > 0.2f)
    }

    @Test
    fun theMiniWordsLeaveBeforeThePlayerWordsArriveAreComplete() {
        assertEquals(1f, WaterFlow.miniLayerAlpha(0f), 0.001f)
        assertEquals(0f, WaterFlow.miniLayerAlpha(1f), 0.001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(1f), 0.001f)
        // They cross rather than both being half-drawn for long.
        assertEquals(0f, WaterFlow.fullLayerAlpha(0.5f), 0.001f)
    }

    @Test
    fun thePlayerPageLandsWithoutAnOffset() {
        assertEquals(0f, WaterFlow.fullLayerRise(1f, 2340f), 0.001f)
        assertTrue(WaterFlow.fullLayerRise(0f, 2340f) > 0f)
        // A small lift, not a slide across the screen.
        assertTrue(WaterFlow.fullLayerRise(0f, 2340f) < 2340f * 0.10f)
    }

    @Test
    fun theSheetIsOnlyTheTruthOnceItHasLanded() {
        assertEquals(0f, WaterFlow.fullCoverAlpha(0.98f), 0.001f)
        assertEquals(1f, WaterFlow.fullCoverAlpha(1f), 0.001f)
        assertEquals(1f, WaterFlow.fullCoverAlpha(WaterFlow.LANDED), 0.001f)
    }

    // ------------------------------------------------------------------
    // The opening's spring
    // ------------------------------------------------------------------

    @Test
    fun theSpringStartsAtRestAndLandsOnOne() {
        assertEquals(0f, WaterFlow.spring(0f), 0.0001f)
        assertEquals(1f, WaterFlow.spring(1f), 0.0001f)
        assertEquals(0f, WaterFlow.spring(-3f), 0.0001f)
        assertEquals(1f, WaterFlow.spring(4f), 0.0001f)
    }

    @Test
    fun theSpringRunsPastTheCornerAndSettles() {
        var peak = 0f
        var t = 0.05f
        while (t < 1f) {
            peak = maxOf(peak, WaterFlow.spring(t))
            t += 0.01f
        }
        // The overshoot is the whole point: a slide without it reads as a tween.
        assertTrue("peak was $peak", peak > 1.01f)
        assertTrue("peak was $peak", peak < 1.12f)
        // And it is a settle, not a bounce: the last stretch creeps to 1 from above.
        assertTrue(WaterFlow.spring(0.99f) > 0.99f)
    }

    @Test
    fun theMarkHoldsFirstAndThenFlows() {
        // Still in the middle while the app finishes its first frame.
        assertEquals(0f, WaterFlow.flightProgress(0f), 0.0001f)
        assertEquals(0f, WaterFlow.flightProgress(WaterFlow.OPENING_HOLD / 2f), 0.0001f)
        // Moving from then on, and landed at the end.
        assertTrue(WaterFlow.flightProgress(0.35f) > 0f)
        assertEquals(1f, WaterFlow.flightProgress(1f), 0.0001f)
        // It never runs backwards on its way out - the little dip at the end is the settle
        // over the corner, so the climb is what is checked, not the last few percent.
        var previous = 0f
        var t = WaterFlow.OPENING_HOLD
        while (t <= 0.55f) {
            val value = WaterFlow.flightProgress(t)
            assertTrue("value $value at $t", value >= previous - 1e-4f)
            previous = value
            t += 0.01f
        }
        // Past the corner it comes back down to exactly one, never below it.
        t = 0.55f
        while (t <= 1f) {
            val value = WaterFlow.flightProgress(t)
            assertTrue("value $value at $t", value >= 0.99f)
            assertTrue("value $value at $t", value <= 1.12f)
            t += 0.01f
        }
    }

    @Test
    fun theMarkLandsOnTheHeadersOwnRectangle() {
        val header = WfRect(56f, 120f, 152f, 216f)
        val from = WaterFlow.openingMarkRect(1080f, 2340f, 440f)
        // The flight's end is not "near the header": it is the header's rectangle.
        val landed = WaterFlow.lerpRect(from, header, WaterFlow.flightProgress(1f))
        assertEquals(header.left, landed.left, 0.001f)
        assertEquals(header.top, landed.top, 0.001f)
        assertEquals(header.width, landed.width, 0.001f)
        assertEquals(header.height, landed.height, 0.001f)
    }

    @Test
    fun theMarkStartsBigAndCentered() {
        val from = WaterFlow.openingMarkRect(1080f, 2340f, 440f)
        assertEquals(1080f / 2f, from.centerX, 0.001f)
        assertEquals(440f, from.width, 0.001f)
        assertEquals(440f, from.height, 0.001f)
        // A little above the middle, the way the reference opens.
        assertTrue(from.centerY < 2340f / 2f)
        assertTrue(from.centerY > 2340f * 0.4f)
    }

    @Test
    fun theCurtainIsGoneBeforeTheMarkHasSettled() {
        assertEquals(1f, WaterFlow.curtainAlpha(0f), 0.001f)
        assertEquals(0f, WaterFlow.curtainAlpha(1f), 0.001f)
        // Halfway through the flight the page is already showing through.
        assertTrue(WaterFlow.curtainAlpha(0.55f) < 0.35f)
    }

    @Test
    fun theCoverSettlesBeforeTheSheetDoes() {
        // The cover's own clock runs ahead, so it is already in the player's slot while the
        // sheet is still finishing - the two covers then sit on the same rectangle.
        assertEquals(0f, WaterFlow.coverProgress(0f), 0.001f)
        assertEquals(1f, WaterFlow.coverProgress(0.88f), 0.001f)
        assertEquals(1f, WaterFlow.coverProgress(1f), 0.001f)
        val landedEarly = WaterFlow.lerpRect(miniCover, fullCover, WaterFlow.coverProgress(0.9f))
        assertEquals(fullCover, landedEarly)
    }

    // ------------------------------------------------------------------
    // The measured bar
    // ------------------------------------------------------------------

    @Test
    fun theFallbackBarSitsWhereTheRealOneDoes() {
        val density = 2.75f
        val card = WaterFlow.fallbackCard(1080f, 2340f, density, 60f)
        assertEquals(14f * density, card.left, 0.001f)
        assertEquals(1080f - 14f * density, card.right, 0.001f)
        assertEquals(62f * density, card.height, 0.001f)
        // Well above the bottom edge: the tab bar and the gesture inset sit under it.
        assertTrue(card.bottom < 2340f - 60f)
        val cover = WaterFlow.fallbackCover(card, density)
        assertEquals(44f * density, cover.width, 0.001f)
        // Inside the card, on the left, the way the real row lays it out.
        assertTrue(cover.left > card.left)
        assertTrue(cover.top > card.top)
        assertTrue(cover.bottom < card.bottom)
    }

    @Test
    fun theMiniRowGrowsWithTheCard() {
        // The geometric mean of the two ratios: the row's area fills the card's area.
        val across = 1080f / miniCard.width
        val down = 2340f / miniCard.height
        val expected = kotlin.math.sqrt(across * down).coerceIn(1f, 2.4f)
        assertEquals(expected, WaterFlow.miniRowScale(screen, miniCard), 0.001f)
        // At the very start of the move it is exactly the bar's own size.
        assertEquals(1f, WaterFlow.miniRowScale(miniCard, miniCard), 0.001f)
        // Nothing measured yet: the row is drawn at its own size rather than blown up.
        assertEquals(1f, WaterFlow.miniRowScale(screen, WfRect.Zero), 0.001f)
        // It never runs away, whatever the screen.
        assertTrue(WaterFlow.miniRowScale(WfRect(0f, 0f, 4000f, 8000f), miniCover) <= 2.4f)
    }

    @Test
    fun theMeasuredRectanglesAreHandedOverBetweenScreens() {
        FlowBounds.resetForTest()
        assertNull(FlowBounds.miniCard)
        assertNull(FlowBounds.miniCover)
        assertNull(FlowBounds.headerLogo)
        FlowBounds.miniCard = miniCard
        FlowBounds.miniCover = miniCover
        FlowBounds.headerLogo = WfRect(56f, 120f, 152f, 216f)
        // The player is composed after the bar has left the screen: the rectangle survives.
        assertNotNull(FlowBounds.miniCard)
        assertEquals(miniCard, FlowBounds.miniCard)
        assertEquals(miniCover, FlowBounds.miniCover)
        FlowBounds.resetForTest()
    }

    @Test
    fun aClosingCardEndsOnTheBarItCameFrom() {
        // Opening and closing are the same lerp, so the last frame of a collapse is the bar.
        val closing = WaterFlow.lerpRect(screen, miniCard, 1f)
        assertEquals(miniCard, closing)
        val nearlyThere = WaterFlow.lerpRect(screen, miniCard, 0.98f)
        assertTrue(abs(nearlyThere.width - miniCard.width) < miniCard.width * 0.03f)
        assertTrue(abs(nearlyThere.top - miniCard.top) < miniCard.height * 0.35f)
    }
}
