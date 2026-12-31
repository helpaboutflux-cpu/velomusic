package com.velomusic.app

import com.velomusic.app.ui.FlowBounds
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        // v2.15.24: the card is an opaque panel the whole way. Its own alpha is 0 at the
        // very bar and 1 from 0.04 on - never translucent through the middle; the glass
        // tint stays on for the whole move and the blurred album field comes over the opaque
        // base within the first quarter. No frame is without either.
        assertEquals(1f, WaterFlow.glassAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.glassAlpha(1f), 0.001f)
        var t = 0f
        while (t <= 1f) {
            assertEquals("glass stays on at $t", 1f, WaterFlow.glassAlpha(t), 0.001f)
            t += 0.02f
        }
        t = 0.04f
        while (t <= 1f) {
            assertEquals("glass stays on at $t", 1f, WaterFlow.glassAlpha(t), 0.001f)
            assertEquals("card is opaque at $t", 1f, WaterFlow.cardAlpha(t), 0.001f)
            t += 0.02f
        }
        assertEquals(0f, WaterFlow.cardAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.cardAlpha(0.04f), 0.001f)
        assertEquals(0f, WaterFlow.backdropAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.backdropAlpha(1f), 0.001f)
        // The blurred field is in while the card is already opaque: the pair never leaves a
        // transparent frame.
        val q = 0.2f
        assertTrue(WaterFlow.backdropAlpha(q) > 0.2f)
        assertEquals(1f, WaterFlow.cardAlpha(q), 0.001f)
    }

    @Test
    fun theMiniWordsLeaveBeforeThePlayerWordsArriveAreComplete() {
        // v2.15.27 (Mochy morph): the mini cluster travels to the page's own place and is
        // gone by half open (alpha = 1 - p / 0.5); the page's own content fades in on
        // Mochy's (p - 0.25) / 0.60 window (0.25 -> 0.85). The two converge in place.
        assertEquals(1f, WaterFlow.miniLayerAlpha(0f), 0.001f)
        assertEquals(0.5f, WaterFlow.miniLayerAlpha(0.25f), 0.001f)
        assertEquals(0f, WaterFlow.miniLayerAlpha(0.5f), 0.001f)
        assertEquals(0f, WaterFlow.miniLayerAlpha(1f), 0.001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0f), 0.001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0.25f), 0.001f)
        assertTrue(WaterFlow.fullLayerAlpha(0.425f) > 0.1f && WaterFlow.fullLayerAlpha(0.425f) < 0.9f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(0.85f), 0.001f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(1f), 0.001f)
        var t = 0f
        while (t <= 1f) {
            assertEquals(WaterFlow.miniLayerAlpha(t), WaterFlow.miniRowAlpha(t), 0.0001f)
            // The page's own content never arrives before the mini cluster is on its way out.
            if (t <= 0.25f) assertEquals("page content at $t", 0f, WaterFlow.fullLayerAlpha(t), 0.0001f)
            t += 0.005f
        }
    }

    @Test
    fun thePlayerPageLandsWithoutAnOffset() {
        // v2.15.27: the page no longer rises into place - its content fades in at its own
        // coordinates on Mochy's 0.25 -> 0.85 window, so the anchors the flying cluster aims
        // at are the page's final ones.
        assertEquals(0.25f, WaterFlow.FULL_LAYER_START, 0.001f)
        assertEquals(0.60f, WaterFlow.FULL_LAYER_SPAN, 0.001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0.25f), 0.001f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(0.85f), 0.001f)
        val app = java.io.File(if (java.io.File("src/main").isDirectory) "." else "app")
        val ui = java.io.File(app, "src/main/java/com/velomusic/app/ui/PlayerScreen.kt").readText()
        assertFalse("the page no longer rises", ui.contains("WaterFlow.fullLayerRise"))
    }

    @Test
    fun theSheetIsOnlyTheTruthOnceItHasLanded() {
        assertEquals(0f, WaterFlow.fullCoverAlpha(0.98f), 0.001f)
        assertEquals(1f, WaterFlow.fullCoverAlpha(1f), 0.001f)
        assertEquals(1f, WaterFlow.fullCoverAlpha(WaterFlow.LANDED), 0.001f)
    }

    // ------------------------------------------------------------------
    // The opening's curve
    // ------------------------------------------------------------------

    @Test
    fun theFlightStartsAtRestAndLandsOnOne() {
        assertEquals(0f, WaterFlow.flightProgress(0f), 0.0001f)
        assertEquals(1f, WaterFlow.flightProgress(1f), 0.0001f)
        assertEquals(0f, WaterFlow.flightProgress(-2f), 0.0001f)
        assertEquals(1f, WaterFlow.flightProgress(3f), 0.0001f)
    }

    @Test
    fun theFlightOnlyEverMovesForward() {
        var previous = 0f
        var x = 0f
        while (x <= 1f) {
            val value = WaterFlow.flightProgress(x)
            assertTrue("value $value at $x", value >= previous - 1e-5f)
            assertTrue("value $value at $x", value <= 1.0005f)
            previous = value
            x += 0.005f
        }
    }

    @Test
    fun theMarkHoldsFirstAndThenFlows() {
        // The beat of stillness is the delay before the flight starts, so the flight's own
        // clock begins already moving - but gently: the reference covers 7% in its first
        // frame, so a tenth of the way into the move the mark is barely under way.
        assertEquals(0f, WaterFlow.flightProgress(0f), 0.0001f)
        assertTrue(WaterFlow.flightProgress(0.1f) > 0f)
        assertTrue(WaterFlow.flightProgress(0.1f) < 0.12f)
        // Halfway through the clock the mark has most of the way to go behind it, and the
        // last third of the time is the settle.
        assertTrue(WaterFlow.flightProgress(0.5f) > 0.7f)
        assertTrue(WaterFlow.flightProgress(0.8f) > 0.94f)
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
        // Until v2.6.0 the cover's clock ran ahead and it stopped at 0.88, while the spring
        // still had a tail; the listener saw the growth stop around 90% and the overlay then
        // go away. v2.7.0 gives the cover the sheet's own clock: it keeps moving to the last
        // frame and lands exactly on the player's cover rectangle there.
        assertEquals(0f, WaterFlow.coverProgress(0f), 0.001f)
        assertEquals(0.88f, WaterFlow.coverProgress(0.88f), 0.001f)
        assertEquals(1f, WaterFlow.coverProgress(1f), 0.001f)
        val atEnd = WaterFlow.lerpRect(miniCover, fullCover, WaterFlow.coverProgress(1f))
        assertEquals(fullCover, atEnd)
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
