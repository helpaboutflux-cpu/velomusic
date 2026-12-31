package com.velomusic.app

import com.velomusic.app.data.FlowPace
import com.velomusic.app.ui.PlayerFullBleed
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.25 — the device capture of v2.15.24 caught two things the morph got wrong:
 *
 *  1. **닫힐 때 커버·카드가 화면 맨 바닥으로 추락** ("닫을때 애니메이션을 봐바 어디로 접히는지")
 *     - the dock (mini bar + capsule + search key) slides down out of the screen while the
 *       player opens (v2.15.24 `dockExit` translationY), and `onGloballyPositioned` reports the
 *       TRANSLATED rect - so `FlowBounds.miniCard` / `miniCover` became a rect pushed off the
 *       bottom of the screen (behind the system navigation bar), and the closing flight aimed
 *       at it, then jumped to the real bar on the last frame;
 *     - the landing rect is now the bar AT REST: a measurement is only recorded while the dock
 *       is home (`WaterFlow.restingDockRect`), so the flight always lands above the capsule
 *       bar and never under the navigation bar;
 *  2. **커버 우측 갈색 빈 틈** — the 4B cover lerped from the 44dp tile to the hero on its own
 *     while the card was already full width, leaving a third of the card showing the brown
 *     field on the right. The 4B cover now fills the card's width at every frame
 *     (`WaterFlow.coverFlightRect`): `rect.right == card.right` (0px gap) for p in
 *     [0.15, 1.0], `rect == miniCover` at p = 0, the hero exactly at p = 1.
 *
 *  Plus the settings speed dial: the material slider's 4dp x 44dp vertical handle poked out of
 *  the track's left edge at 0.50x — the app's own round 20dp handle travels inside the track.
 */
class V21525Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21525() {
        assertEquals("2.15.25", BuildConfig.VERSION_NAME)
        assertEquals(80, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 80"))
        assertTrue(gradle.contains("versionName = \"2.15.25\""))
        assertTrue(
            File(app, "release-notes-2.15.25.md").isFile ||
                File("release-notes-2.15.25.md").isFile ||
                File("../release-notes-2.15.25.md").isFile ||
                File("../../release-notes-2.15.25.md").isFile
        )
    }

    // ---- 1. the flight lands on the bar at rest, never on the slid-out dock -------------

    /** The real geometry of a 393 x 851dp phone at 2.75x, with a 24dp navigation bar. */
    private val d = 2.75f
    private val widthPx = 393f * d
    private val heightPx = 851f * d
    private val navPx = 24f * d
    private val restCard = WaterFlow.fallbackCard(widthPx, heightPx, d, navPx)
    private val restCover = WaterFlow.fallbackCover(restCard, d)

    @Test
    fun theLandingRectIsTheBarAtRestNeverTheSlidOutDock() {
        // The dock is ~180dp tall on the phone: mini bar 62 + gap 9 + capsule 64 + search key.
        val dockHeightPx = 180f * d

        // At rest (expand = 0) a measurement is the bar, exactly as measured.
        val measuredAtRest = restCard
        assertEquals(restCard, WaterFlow.restingDockRect(null, measuredAtRest, 0f))
        assertTrue(WaterFlow.dockMeasuredAtRest(0f))
        assertFalse(WaterFlow.dockMeasuredAtRest(0.01f))

        // While the player opens, the dock slides down and the layout pass reports the
        // translated rects - off the bottom of the screen. None of them may become the
        // landing rect: the flight keeps the last rect seen at rest.
        var card: WfRect? = restCard
        var cover: WfRect? = restCover
        var p = 0f
        while (p <= 1.0001f) {
            val slide = WaterFlow.dockSlide(p, dockHeightPx, d)
            val measuredCard = WfRect(restCard.left, restCard.top + slide, restCard.right, restCard.bottom + slide)
            val measuredCover = WfRect(restCover.left, restCover.top + slide, restCover.right, restCover.bottom + slide)
            card = WaterFlow.restingDockRect(card, measuredCard, p)
            cover = WaterFlow.restingDockRect(cover, measuredCover, p)

            // Fixed at the resting bar: the exact same rect from start to finish.
            assertEquals("card top stays at rest ($p)", restCard.top, card!!.top, 0.001f)
            assertEquals("card bottom stays at rest ($p)", restCard.bottom, card.bottom, 0.001f)
            assertEquals("cover top stays at rest ($p)", restCover.top, cover!!.top, 0.001f)
            assertEquals("cover bottom stays at rest ($p)", restCover.bottom, cover.bottom, 0.001f)

            // The cover's foot stays above the capsule bar, which itself sits above the
            // navigation bar: never at screenHeight, never inside the navigation bar.
            val capsuleTop = heightPx - navPx - 10f * d - 64f * d
            val barTop = capsuleTop - 9f * d - 62f * d
            assertTrue("cover is above the navigation bar ($p)", cover.bottom < heightPx - navPx)
            assertTrue("cover is above the capsule bar ($p)", cover.bottom <= capsuleTop)
            assertTrue("card sits on the bar above the capsule ($p)", card.bottom <= capsuleTop - 9f * d)
            assertTrue("card top is at the bar's own top ($p)", card.top >= barTop)
            p += 0.01f
        }
        assertEquals(restCard, card)
        assertEquals(restCover, cover)

        // The slide really does push the bar off the screen - the bug the gate exists for.
        val fullySlid = WaterFlow.dockSlide(1f, dockHeightPx, d)
        assertEquals(dockHeightPx + 24f * d, fullySlid, 0.01f)
        assertTrue("the slid-out bar is below the screen", restCard.bottom + fullySlid > heightPx)
        assertTrue("the slid-out cover is inside the navigation bar area", restCover.bottom + fullySlid > heightPx - navPx)

        // Nothing measured at rest yet + a move in progress: stay null, so the caller falls
        // back to the documented bar place (above the capsule) instead of a slid rect.
        assertNull(WaterFlow.restingDockRect(null, WfRect(0f, heightPx - 10f, widthPx, heightPx), 0.4f))

        // And the documented fallback itself sits above the navigation bar.
        assertTrue(restCover.bottom < restCard.bottom)
        assertTrue(restCard.bottom <= heightPx - navPx - 10f * d)
        assertTrue(restCover.bottom <= heightPx - navPx - 10f * d - 64f * d)
    }

    @Test
    fun theMiniPlayerRecordsItsRectsOnlyThroughTheRestingGate() {
        val comp = source("ui/Components.kt")
        val mini = comp.substringAfter("fun MiniPlayer(").substringBefore("fun MiniPlayerRow(")
        // Both the card and the cover tile are recorded through the resting gate.
        assertTrue(mini.contains("FlowBounds.miniCard = WaterFlow.restingDockRect("))
        assertTrue(mini.contains("FlowBounds.miniCover = WaterFlow.restingDockRect("))
        assertTrue(mini.contains("val expand = expandProgress?.value ?: 0f"))
        // The raw translated rect is never stored directly any more.
        assertFalse(mini.contains("FlowBounds.miniCard = WfRect(bounds.left, bounds.top, bounds.right, bounds.bottom)"))
        assertFalse(mini.contains("FlowBounds.miniCover =\n                                    WfRect(bounds.left, bounds.top, bounds.right, bounds.bottom)"))
        // The dock still slides out with the player's own move (App.kt, v2.15.24) - the fix
        // is in what is measured, not in the slide.
        val appUi = source("ui/App.kt")
        assertTrue(appUi.contains("val exit = WaterFlow.dockExit(playerExpand.value)"))
        // The overlay reads the landing rect from the resting measurement (or the fallback).
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("val cardFrom = FlowBounds.miniCard"))
        assertTrue(ui.contains("val coverFrom = FlowBounds.miniCover ?: WaterFlow.fallbackCover(cardFrom, d)"))
    }

    // ---- 2. the 4B cover fills the card - right gap 0px --------------------------------

    private val heroH = PlayerFullBleed.heroHeightDp(851f, 24f) * d
    private val hero = WfRect.of(0f, 0f, widthPx, heroH)
    private val screen = WfRect(0f, 0f, widthPx, heightPx)

    @Test
    fun theFullBleedCoverFillsTheCardAtEveryFrame() {
        val mini = restCover

        // p = 0: the mini player's own tile, pixel for pixel.
        val at0 = WaterFlow.coverFlightRect(mini, hero, restCard, 0f, fullBleed = true)
        assertEquals(mini.left, at0.left, 0.001f)
        assertEquals(mini.top, at0.top, 0.001f)
        assertEquals(mini.width, at0.width, 0.001f)
        assertEquals(mini.height, at0.height, 0.001f)

        // p = 1: the hero itself.
        val at1 = WaterFlow.coverFlightRect(mini, hero, screen, 1f, fullBleed = true)
        assertEquals(hero.left, at1.left, 0.01f)
        assertEquals(hero.top, at1.top, 0.01f)
        assertEquals(hero.width, at1.width, 0.01f)
        assertEquals(hero.height, at1.height, 0.01f)

        // Every frame from 0.15 on: the cover's left and right edges sit on the card's own
        // edges - the right-hand gap that showed the brown field in the listener's capture
        // is 0px at every one of them.
        var p = 0.15f
        var prevWidth = -1f
        var prevTop = Float.MAX_VALUE
        while (p <= 1.0001f) {
            val card = WaterFlow.lerpRect(restCard, screen, p)
            val rect = WaterFlow.coverFlightRect(mini, hero, card, p, fullBleed = true)
            val gapRight = card.right - rect.right
            val gapLeft = rect.left - card.left
            assertEquals("right gap is 0 at $p", 0f, gapRight, 0.01f)
            assertEquals("left gap is 0 at $p", 0f, gapLeft, 0.01f)
            assertEquals("cover width is the card's width at $p", card.width, rect.width, 0.01f)
            // The picture is scaled uniformly (the hero's aspect kept): no squashed frames.
            assertEquals("hero aspect kept at $p", hero.width / hero.height, rect.width / rect.height, 0.002f)
            // It scales with the card and rises with its top edge as the sheet opens.
            assertTrue("width follows the card at $p", rect.width >= prevWidth - 0.01f)
            assertTrue("top rises with the card at $p", rect.top <= prevTop + 0.01f)
            // The card's clip keeps the cover inside the card's own horizontal band.
            assertTrue("cover stays inside the card's width at $p", rect.left >= card.left - 0.01f && rect.right <= card.right + 0.01f)
            prevWidth = rect.width
            prevTop = rect.top
            p += 0.01f
        }

        // The hand-over from the strip to the mini tile is continuous: just below 0.15 the
        // right edge is already (within a fraction of a pixel) on the card's right edge.
        val cardAt149 = WaterFlow.lerpRect(restCard, screen, 0.149f)
        val at149 = WaterFlow.coverFlightRect(mini, hero, cardAt149, 0.149f, fullBleed = true)
        assertTrue("no jump at the hand-over", cardAt149.right - at149.right < 0.5f)
        // And below it the cover shrinks all the way into the tile.
        val at05 = WaterFlow.coverFlightRect(mini, hero, WaterFlow.lerpRect(restCard, screen, 0.05f), 0.05f, fullBleed = true)
        assertTrue(at05.width < at149.width)
        assertTrue(at05.width > mini.width)

        // Classic and vinyl keep their own plain lerp to their landing rect.
        val classicTarget = WfRect.of((widthPx - 300f * d) / 2f, 60f * d, 300f * d, 300f * d)
        for (t in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val card = WaterFlow.lerpRect(restCard, screen, t)
            val r = WaterFlow.coverFlightRect(mini, classicTarget, card, t, fullBleed = false)
            val lerped = WaterFlow.lerpRect(mini, classicTarget, WaterFlow.coverProgress(t))
            assertEquals(lerped.left, r.left, 0.001f)
            assertEquals(lerped.top, r.top, 0.001f)
            assertEquals(lerped.right, r.right, 0.001f)
            assertEquals(lerped.bottom, r.bottom, 0.001f)
        }
    }

    @Test
    fun theFlyingCoverDrawsTheFullBleedRectFromTheCardPath() {
        val ui = source("ui/PlayerScreen.kt")
        val flying = ui.substringAfter("private fun FlyingCover(").substringBefore("private fun FlyingWords(")
        assertTrue(flying.contains("cardFrom: WfRect"))
        assertTrue(flying.contains("screen: WfRect"))
        assertTrue(flying.contains("val fullBleed = style == PlayerStyle.FullBleed"))
        assertTrue(flying.contains("val card = WaterFlow.lerpRect(cardFrom, screen, raw)"))
        assertTrue(flying.contains("WaterFlow.coverFlightRect(miniCover, fullCover, card, raw, fullBleed)"))
        // Opaque the whole move, steps aside at LANDED (v2.15.24).
        assertTrue(flying.contains("alpha = if (raw >= WaterFlow.LANDED) 0f else WaterFlow.cardAlpha(raw)"))
        // The call site hands the card path over.
        val call = ui.substringAfter("FlyingCover(\n                    track = track,").substringBefore("field = Velo.Field,")
        assertTrue(call.contains("cardFrom = cardFrom"))
        assertTrue(call.contains("screen = screen"))
    }

    // ---- 3. the speed dial keeps its round handle inside the track ---------------------

    @Test
    fun theSpeedDialKeepsItsRoundHandleInsideTheTrack() {
        val range = FlowPace.MIN..FlowPace.MAX
        val width = 320f * d
        val r = WaterFlow.DIAL_THUMB_DP / 2f * d

        // At the slow end the handle's LEFT edge is the track's left edge (x = 0), at the
        // fast end its RIGHT edge is the dial's width: never outside, never a vertical bar.
        assertEquals(r, WaterFlow.dialThumbX(FlowPace.MIN, range, width, d), 0.01f)
        assertEquals(width - r, WaterFlow.dialThumbX(FlowPace.MAX, range, width, d), 0.01f)
        assertEquals(width / 2f, WaterFlow.dialThumbX(1.25f, range, width, d), 0.01f)

        var v = FlowPace.MIN
        while (v <= FlowPace.MAX + 0.0001f) {
            val cx = WaterFlow.dialThumbX(v, range, width, d)
            assertTrue("handle stays inside on the left at $v", cx - r >= -0.01f)
            assertTrue("handle stays inside on the right at $v", cx + r <= width + 0.01f)
            v += FlowPace.STEP
        }

        // A finger at the left/right edge picks the range's ends; the middle picks the middle,
        // snapped to the 0.05x steps.
        assertEquals(FlowPace.MIN, WaterFlow.dialValueAt(0f, range, width, d, FlowPace.STEP), 0.001f)
        assertEquals(FlowPace.MIN, WaterFlow.dialValueAt(r, range, width, d, FlowPace.STEP), 0.001f)
        assertEquals(FlowPace.MAX, WaterFlow.dialValueAt(width - r, range, width, d, FlowPace.STEP), 0.001f)
        assertEquals(FlowPace.MAX, WaterFlow.dialValueAt(width, range, width, d, FlowPace.STEP), 0.001f)
        assertEquals(1.25f, WaterFlow.dialValueAt(width / 2f, range, width, d, FlowPace.STEP), 0.001f)
        val offStep = WaterFlow.dialValueAt(r + (width - 2f * r) * 0.333f, range, width, d, FlowPace.STEP)
        assertEquals(0f, ((offStep - FlowPace.MIN) / FlowPace.STEP) - Math.round((offStep - FlowPace.MIN) / FlowPace.STEP), 0.001f)

        // Both settings rows use the app's own dial; the material slider (whose vertical-bar
        // handle poked out of the track at 0.50x) is gone from the settings screen.
        val settings = source("ui/SettingsV17.kt")
        assertTrue(settings.contains("FlowSpeedSlider(\n            value = speed,\n            onChange = { settings.setFlowSpeed(it) },"))
        assertTrue(settings.contains("FlowSpeedSlider(\n            value = speed,\n            onChange = { settings.setIntroSpeed(it) },"))
        assertFalse(settings.contains("import androidx.compose.material3.Slider"))
        assertFalse(settings.contains("SliderDefaults.colors("))
        assertTrue(settings.contains("private fun FlowSpeedSlider("))
        assertTrue(settings.contains("WaterFlow.dialThumbX(value, range, size.width, density)"))
        assertTrue(settings.contains("drawCircle(color = Velo.Text, radius = r, center = Offset(cx, cy))"))
    }

    // ---- 4. the v2.15.24 morph stays -----------------------------------------------

    @Test
    fun theEarlierMorphStays() {
        // The one 420ms clock, the opaque card, the two non-overlapping rows, the dock exit.
        assertEquals(0f, WaterFlow.cardAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.cardAlpha(0.04f), 0.001f)
        assertEquals(1f, WaterFlow.cardAlpha(0.5f), 0.001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0.15f), 0.001f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(0.5f), 0.001f)
        assertEquals(0f, WaterFlow.dockExit(0f), 0.001f)
        assertEquals(1f, WaterFlow.dockExit(1f), 0.001f)
        assertEquals(0.25f, WaterFlow.SCRIM_MAX, 0.001f)
        assertTrue(WaterFlow.PLAYER_FLOW_MS == 420)
        // The lyric credit filter was left exactly as it was (the listener: "크레딧 노출은 괜찮아").
        val meta = source("net/LyricMeta.kt")
        assertTrue(meta.contains("object LyricMeta"))
    }
}
