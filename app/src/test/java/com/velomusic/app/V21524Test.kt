package com.velomusic.app

import com.velomusic.app.data.FlowPace
import com.velomusic.app.ui.LyricRollSpec
import com.velomusic.app.ui.PlayerFullBleed
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * v2.15.24 — the player's open/close move, rebuilt as a physical morph instead of a fade.
 *
 * The listener sent a device capture of v2.15.23 and said "애니메이션이 너무 어색해", then
 * "페이드 자체도 너무 어색해", and finally "앨범 커버 크기를 조절해서 마지막에 탁 바뀌지 않게
 * 해줘 닫을때부터 크기를 조절하면서 닫는거야" with "블러도 닫을때부터 처음부터 블러로 한다거나".
 *
 * What this holds:
 *
 *  1. **the clock**: one 420ms tween on `cubic-bezier(0.22, 1, 0.36, 1)` - a crisp leave and a
 *     long settle - instead of the old low spring with its near-second tail;
 *  2. **the opaque card**: alpha is 0 at the very bar and 1 from 0.04 on (the only
 *     transparent sliver); the frosted glass tint stays on the whole move and the blurred
 *     album field comes over an opaque base, so the home can never show through the middle;
 *  3. **the cover**: ONE opaque picture that follows a plain continuous lerp of its rectangle
 *     and corner from the mini tile (p = 0) to the look's landing rectangle (p = 1) - the
 *     midpoint is the exact midpoint, no late snap, no holdback, no cross-fade;
 *  4. **the two rows**: the bar's row leaves inside 0 -> 0.12, the page's controls enter over
 *     0.15 -> 0.50 rising 16dp - the windows never overlap;
 *  5. **the dock and the dim**: the floating dock slides physically down off the screen with
 *     the move's progress, and the page behind dims at most 0.25;
 *  6. **the regressions stay fixed**: v2.15.23's artist crash (ArtistSeed / allowHardware),
 *     the violet-dot removal and the lyric-roll fog, and v2.15.22's three styles and the
 *     floating bar's double-tap menu.
 */
class V21524Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21524() {
        assertEquals("2.15.37", BuildConfig.VERSION_NAME)
        assertEquals(92, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 92"))
        assertTrue(gradle.contains("versionName = \"2.15.37\""))
        assertTrue(
            File(app, "release-notes-2.15.33.md").isFile ||
                File("release-notes-2.15.33.md").isFile ||
                File("../release-notes-2.15.33.md").isFile ||
                File("../../release-notes-2.15.33.md").isFile
        )
    }

    // ---- 1. the clock: 420ms on the soft-leave curve -----------------------------------

    @Test
    fun theMoveIsACrisp420MsTweenOnTheSoftLeaveCurve() {
        assertTrue("380..420ms", WaterFlow.PLAYER_FLOW_MS in 380..420)
        assertEquals(WaterFlow.PLAYER_FLOW_MS, WaterFlow.openMs(FlowPace.NORMAL))
        assertEquals(WaterFlow.openMs(FlowPace.NORMAL), WaterFlow.closeMs(FlowPace.NORMAL))
        assertEquals(WaterFlow.playerFlowMs(FlowPace.NORMAL, 1f), WaterFlow.openMs(FlowPace.NORMAL))

        // The pace divides the time, like every other tween in the app.
        assertTrue(WaterFlow.playerFlowMs(FlowPace.SLOW, 1f) > WaterFlow.playerFlowMs(FlowPace.NORMAL, 1f))
        assertTrue(WaterFlow.playerFlowMs(FlowPace.FAST, 1f) < WaterFlow.playerFlowMs(FlowPace.NORMAL, 1f))
        // An interrupted move only spends the time it has left - never a full 420ms restart.
        assertTrue(WaterFlow.playerFlowMs(FlowPace.NORMAL, 0.5f) < WaterFlow.playerFlowMs(FlowPace.NORMAL, 1f))
        assertTrue(WaterFlow.playerFlowMs(FlowPace.NORMAL, 0f) >= 1)

        // cubic-bezier(0.22, 1, 0.36, 1): a fast leave (most of the way by a fifth of the
        // clock) and a long quiet settle - not a slow crawl.
        val ease = WaterFlow.PLAYER_FLOW_EASE
        assertEquals(0f, ease.transform(0f), 0.0001f)
        assertEquals(1f, ease.transform(1f), 0.0001f)
        assertTrue("fast leave", ease.transform(0.1f) > 0.30f)
        assertTrue("well underway at a fifth", ease.transform(0.2f) > 0.6f)
        assertTrue("settling at halfway", ease.transform(0.5f) > 0.9f)
        var previous = 0f
        var x = 0f
        while (x <= 1f) {
            val v = ease.transform(x)
            assertTrue("monotonic at $x", v >= previous - 0.0001f)
            previous = v
            x += 0.01f
        }
    }

    @Test
    fun theOverlayRunsOnTheTweenAndNoLongerOnTheSpring() {
        // v2.15.33: the listener sent the app back to Mochy-Music's own code - the player's
        // move is Mochy's spring again (dampingRatio 0.96, stiffness 80 at 1.00x), on the
        // sheet's one progress, from either end, with a drag's let-go velocity handed in.
        val ui = source("ui/PlayerScreen.kt")
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("const val SPRING_DAMPING = 0.96f"))
        assertTrue(sheet.contains("const val SPRING_STIFFNESS = 80f"))
        assertTrue(host.contains("animated.animateTo(1f, MochySheet.springSpec(flowSpeed), initialVelocity = v)"))
        assertTrue(host.contains("animated.animateTo(0f, MochySheet.springSpec(flowSpeed), initialVelocity = v)"))
        assertFalse("the fixed 420ms tween is gone from the player host", host.contains("WaterFlow.playerFlowMs("))
    }

    // ---- 2. the opaque card + the glass that is there from the first closing frame -----

    @Test
    fun theCardIsOpaqueTheWholeMoveWithOnlyTheFirstSliverTransparent() {
        // v2.15.31: the hand-over sliver is 0.005 (a single end-frame crossing).
        assertEquals(0.005f, WaterFlow.CARD_HANDOVER_FLOW, 0.0005f)
        assertEquals(0f, WaterFlow.cardAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.cardAlpha(0.04f), 0.001f)
        var t = 0.04f
        while (t <= 1f) {
            assertEquals("card is fully opaque at $t", 1f, WaterFlow.cardAlpha(t), 0.0001f)
            assertEquals("glass tint stays on at $t", 1f, WaterFlow.glassAlpha(t), 0.0001f)
            t += 0.01f
        }
        // The hand-over from the real mini player is the exact complement, in the sliver only.
        for (i in 0..100) {
            val p = i / 100f
            assertEquals(1f, WaterFlow.playerHandover(p) + WaterFlow.miniBarHandover(p), 0.0001f)
            assertEquals(1f, WaterFlow.cardAlpha(p) + WaterFlow.miniTileHandover(p), 0.0001f)
        }
        assertEquals(1f, WaterFlow.miniBarHandover(0f), 0.001f)
        assertEquals(0f, WaterFlow.miniBarHandover(0.04f), 0.001f)

        // The blurred album field is over the opaque base within the first quarter.
        assertEquals(0f, WaterFlow.backdropAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.backdropAlpha(1f), 0.001f)
        assertTrue(WaterFlow.backdropAlpha(0.22f) > 0.99f)

        // The frost is thick enough that no text behind the card can be read through it.
        assertTrue(WaterFlow.GLASS_TINT_DARK in 0.72f..0.88f)
        assertTrue(WaterFlow.GLASS_TINT_LIGHT in 0.72f..0.88f)

        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33 (Mochy): the sheet's own backdrop - the opaque player base + the blurred
        // album field - fades in on FastOutSlowIn(p / 0.18); under it at the bar is the pill's
        // own frosted glass (Mochy SheetPillGlass), never a translucent copied card.
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("alpha = MochySheet.backdropAlpha(animated.value)"))
        assertTrue(host.contains("AlbumBackdrop(track, palette, playing = bar.playing)"))
        assertTrue(host.contains("MochyPillGlass(progress = animated, pill = pill, screen = screen)"))
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("fun backdropAlpha(p: Float): Float = fastOutSlowIn(clamp01(p) / BACKDROP_SOLID_AT)"))
        assertFalse(ui.contains("WaterFlow.miniSurfaceAlpha"))
        assertFalse(ui.contains("WaterFlow.flyingCoverHandover"))
    }

    // ---- 3. the cover: one opaque lerp from the first closing frame to the tile ----------

    @Test
    fun theCoverIsOneContinuousLerpFromTheHeroToTheTile() {
        // The real geometry of a 393 x 851dp phone at 2.75x.
        val d = 2.75f
        val widthPx = 393f * d
        val heightPx = 851f * d
        val cardFrom = WaterFlow.fallbackCard(widthPx, heightPx, d, 24f * d)
        val mini = WaterFlow.fallbackCover(cardFrom, d)
        val heroH = PlayerFullBleed.heroHeightDp(851f, 24f) * d
        val hero = WfRect.of(0f, 0f, widthPx, heroH)

        // p = 0 is the mini player's own tile, pixel for pixel.
        val at0 = WaterFlow.lerpRect(mini, hero, WaterFlow.coverProgress(0f))
        assertEquals(mini.left, at0.left, 0.001f)
        assertEquals(mini.top, at0.top, 0.001f)
        assertEquals(mini.width, at0.width, 0.001f)
        assertEquals(mini.height, at0.height, 0.001f)
        // p = 1 is the hero at its exact place and size.
        val at1 = WaterFlow.lerpRect(mini, hero, WaterFlow.coverProgress(1f))
        assertEquals(hero.left, at1.left, 0.001f)
        assertEquals(hero.top, at1.top, 0.001f)
        assertEquals(hero.width, at1.width, 0.001f)
        assertEquals(hero.height, at1.height, 0.001f)
        // p = 0.5 is exactly halfway in left, top, width and height.
        val mid = WaterFlow.lerpRect(mini, hero, WaterFlow.coverProgress(0.5f))
        assertEquals((mini.left + hero.left) / 2f, mid.left, 0.001f)
        assertEquals((mini.top + hero.top) / 2f, mid.top, 0.001f)
        assertEquals((mini.width + hero.width) / 2f, mid.width, 0.001f)
        assertEquals((mini.height + hero.height) / 2f, mid.height, 0.001f)

        // Continuous and moving on every step of the way down, from the first closing frame
        // (p = 1) to the tile (p = 0): no holdback, no late snap, nothing clamped flat.
        var prevW = Float.MAX_VALUE
        var prevH = Float.MAX_VALUE
        var prevTop = -1f
        var p = 1f
        while (p >= 0f) {
            val r = WaterFlow.lerpRect(mini, hero, WaterFlow.coverProgress(p))
            assertTrue("width shrinks at $p", r.width <= prevW + 0.0001f)
            assertTrue("height shrinks at $p", r.height <= prevH + 0.0001f)
            assertTrue("top descends at $p", r.top >= prevTop - 0.0001f)
            if (p < 1f) {
                val next = WaterFlow.lerpRect(mini, hero, WaterFlow.coverProgress(p + 0.02f))
                assertTrue("nothing is held still near the bar at $p", abs(r.width - next.width) > 0.5f)
                assertTrue("nothing is held still near the hero at $p", abs(r.height - next.height) > 0.5f)
            }
            prevW = r.width
            prevH = r.height
            prevTop = r.top
            p -= 0.02f
        }

        // The corner lerps on the same clock: 10dp at the tile, 5dp halfway, 0dp at the hero.
        assertEquals(WaterFlow.COVER_RADIUS_DP, WaterFlow.lerp(WaterFlow.COVER_RADIUS_DP, PlayerFullBleed.HERO_RADIUS_DP, 0f), 0.001f)
        assertEquals(5f, WaterFlow.lerp(WaterFlow.COVER_RADIUS_DP, PlayerFullBleed.HERO_RADIUS_DP, 0.5f), 0.01f)
        assertEquals(0f, WaterFlow.lerp(WaterFlow.COVER_RADIUS_DP, PlayerFullBleed.HERO_RADIUS_DP, 1f), 0.001f)
        assertEquals(0f, PlayerFullBleed.HERO_RADIUS_DP, 0.001f)
    }

    @Test
    fun theFlyingCoverIsOneOpaquePictureThatNeverCrossFades() {
        val ui = source("ui/PlayerScreen.kt")
        val flying = ui.substringAfter("private fun PhoneCoverLayer(").substringBefore("private fun ExpandedPlayerSheetContent(")
        // Opaque from the bar to the hero, then steps aside at LANDED (the page's own hero
        // takes over on the same pixels).
        assertTrue(flying.contains("alpha = if (raw >= WaterFlow.LANDED) 0f else 1f"))
        // v2.15.33: ONE cover on Mochy's artRect (MorphingCover.kt L285-306) - edge-to-edge
        // grows on p directly, boxed looks grow late.
        assertTrue(flying.contains("MochySheet.artRect(miniLocal, target, raw, growLate)"))
        assertFalse(flying.contains("fullBleedCoverRect"))
        assertFalse(flying.contains("MorphSpec.coverRect("))
        // The artwork is the same Crop picture in every look; the 4B foot fade comes on over
        // coverFadeAlpha so the tile end is the plain thumbnail the bar draws.
        assertTrue(flying.contains("ArtImage(track.thumbnail, Modifier.fillMaxSize(), corner = 0.dp, iconSize = 52.dp, lightweight = false)"))
        assertTrue(flying.contains("WaterFlow.coverFadeAlpha(flow.value)"))
        assertEquals(0f, WaterFlow.coverFadeAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.coverFadeAlpha(1f), 0.001f)
        assertEquals(0f, WaterFlow.COVER_RADIUS_DP - 10f, 0.001f)
        // The three looks keep their own resting corner.
        assertTrue(ui.contains("PlayerStyle.FullBleed -> PlayerFullBleed.HERO_RADIUS_DP"))
        assertTrue(ui.contains("PlayerStyle.Classic -> MagazineSpec.COVER_RADIUS_DP"))
        assertTrue(ui.contains("PlayerStyle.Vinyl -> (coverTarget.width / d) / 2f"))
        // The page's own hero still takes over at LANDED on the same rectangle.
        assertTrue(ui.contains("WaterFlow.fullCoverAlpha(flow.value)"))
    }

    // ---- 4. the two rows swap in short windows that never overlap -----------------------

    @Test
    fun theBarRowLeavesBeforeThePageContentArrives() {
        // v2.15.27 (Mochy morph): the mini cluster (words + keys) is the same element from the
        // bar to the page's own place: alpha 1 - p / 0.5 (gone by half open), the keys growing
        // 1 + p. The page's own content fades in on Mochy's (p - 0.25) / 0.60 -> 0.25 .. 0.85
        // and its opaque field only from 0.55 (fieldBackdropAlpha), so the flying card never
        // shows the page's field or controls at a wrong place.
        assertEquals(1f, WaterFlow.miniLayerAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.miniRowAlpha(0f), 0.001f)
        assertEquals(0.5f, WaterFlow.miniLayerAlpha(0.25f), 0.001f)
        assertEquals(0f, WaterFlow.miniLayerAlpha(0.5f), 0.001f)
        assertEquals(0f, WaterFlow.miniRowAlpha(0.5f), 0.001f)
        assertEquals(1f, WaterFlow.miniButtonAlpha(0f), 0.001f)
        assertEquals(0f, WaterFlow.miniButtonAlpha(0.5f), 0.001f)
        assertEquals(1f, WaterFlow.miniButtonScale(0f), 0.001f)
        assertEquals(1.5f, WaterFlow.miniButtonScale(0.5f), 0.001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0f), 0.001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0.25f), 0.001f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(0.85f), 0.001f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(1f), 0.001f)
        assertEquals(0f, WaterFlow.fieldBackdropAlpha(0f), 0.001f)
        assertEquals(0f, WaterFlow.fieldBackdropAlpha(0.55f), 0.001f)
        assertEquals(1f, WaterFlow.fieldBackdropAlpha(0.94f), 0.001f)
        assertEquals(1f, WaterFlow.fieldBackdropAlpha(1f), 0.001f)
        // The cluster is gone by 0.5 before the page's content is whole (0.85): they only
        // meet while the cluster is fading toward the page's own anchors (0.25 -> 0.5).
        var t = 0f
        while (t <= 1f) {
            if (t >= 0.5f) assertEquals("cluster still shows at $t", 0f, WaterFlow.miniRowAlpha(t), 0.0001f)
            if (t >= 0.85f) {
                // Once the page is whole the cluster is long gone - no ghost at any place.
                assertEquals("cluster under the whole page at $t", 0f, WaterFlow.miniRowAlpha(t), 0.0001f)
            }
            t += 0.005f
        }
        assertTrue(WaterFlow.miniRowAlpha(0.25f) > 0f && WaterFlow.fullLayerAlpha(0.25f) == 0f)

        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33 (Mochy): the real bar is the sheet's collapsed content (1 - p/0.3) and
        // the page the sheet's content ((p - 0.25)/0.60); the copied cluster and the old
        // pageLayerAlpha cross-fade are gone.
        assertFalse(ui.contains("private fun MorphingMiniRow("))
        assertFalse(ui.contains("val clusterAlpha = WaterFlow.cardAlpha(p) * carrierOwn"))
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertFalse(host.contains("WaterFlow.pageLayerAlpha"))
        assertFalse(host.contains("WaterFlow.cardAlpha"))
        assertTrue(ui.contains("WaterFlow.topScrimAlpha(flow.value)"))
        assertFalse("the bar's old vanishing row is gone", ui.contains("private fun SheetBarRow("))
        assertFalse("the page no longer rises", ui.contains("WaterFlow.fullLayerRise"))
        assertFalse(ui.contains("smoothstep(0.02f, 0.45f"))
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("alpha = MochySheet.collapsedAlpha(progress.value)"))
        assertTrue(sheet.contains("alpha = MochySheet.contentAlpha(progress.value)"))
    }

    // ---- 5. the dock drops out physically, the page behind dims at most 0.25 ------------

    @Test
    fun theDockSlidesOutAndThePageBehindDimmsUpToAQuarter() {
        assertEquals(0.25f, WaterFlow.SCRIM_MAX, 0.001f)
        assertEquals(0f, WaterFlow.scrimAlpha(0f), 0.001f)
        assertEquals(0.25f, WaterFlow.scrimAlpha(1f), 0.001f)
        var prev = -1f
        var t = 0f
        while (t <= 1f) {
            val v = WaterFlow.scrimAlpha(t)
            assertTrue("scrim never exceeds 0.25", v <= 0.25f + 0.0001f)
            assertTrue("scrim is monotonic", v >= prev - 0.0001f)
            prev = v
            t += 0.01f
        }
        // The dock: 0 at rest, 1 (wholly below the screen) once the card has landed.
        assertEquals(0f, WaterFlow.dockExit(0f), 0.001f)
        assertEquals(1f, WaterFlow.dockExit(1f), 0.001f)
        assertEquals(0.5f, WaterFlow.dockExit(0.5f), 0.001f)

        val appUi = source("ui/App.kt")
        // The scrim behind the card, read in a layer.
        assertTrue(appUi.contains("WaterFlow.scrimAlpha(playerExpand.value)"))
        // The whole dock (mini bar, capsule, search key) is one Column that slides down off
        // the screen by its own height - not an alpha fade. v2.15.30: only while OPENING;
        // on a close the dock stays at rest under the landing card.
        assertTrue(appUi.contains("val exit = if (playerOpen) WaterFlow.dockExit(playerExpand.value) else 0f"))
        assertTrue(appUi.contains("translationY = (1f - rise) * 22.dp.toPx() + exit * (size.height + 24.dp.toPx())"))
        assertFalse("the dock no longer fades out", appUi.contains("alpha = miniFade"))
        assertFalse(appUi.contains("val miniFade by remember"))
        // v2.15.33: the dock no longer draws a copied bar - a 64dp slot measures the pill and
        // the real bar IS the sheet's collapsed content.
        assertFalse(appUi.contains("WaterFlow.miniBarHandover(playerExpand.value)"))
        assertTrue(appUi.contains("FlowBounds.miniCard = com.velomusic.app.ui.WaterFlow.restingDockRect("))
    }

    // ---- 6. the earlier fixes stay fixed -----------------------------------------------

    @Test
    fun theEarlierFixesStayInPlace() {
        // v2.15.23: artist crash (software copy + allowHardware(false)), no violet dot, roll fog.
        val artist = source("ui/ArtistScreen.kt")
        assertTrue(artist.contains("allowHardware = false"))
        assertTrue(artist.contains("ArtistSeed.sampleFromDrawable(loaded)"))
        assertFalse(artist.contains("0xFF7C3AED"))
        val confetti = source("ui/Confetti.kt")
        assertTrue(confetti.contains("fun FanDaysBar(days: Int, modifier: Modifier = Modifier, accent: Color = Velo.Text)"))
        assertFalse(confetti.contains(".background(Velo.Accent)"))
        assertTrue(LyricRollSpec.FADE_TOP_DP > 0f && LyricRollSpec.FADE_BOTTOM_DP > 0f)
        assertTrue(LyricRollSpec.OUTGOING_BLUR_STEPS >= 2)

        // v2.15.22: three styles, the double-tap full menu, the unified heart.
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("PlayerStyle.FullBleed -> "))
        assertTrue(ui.contains("ClassicCoverPage("))
        assertTrue(ui.contains("VinylCoverPage("))
        assertTrue(ui.contains("private fun rememberStyleLongPress(onLongPress: () -> Unit): Modifier"))
        val appUi = source("ui/App.kt")
        assertTrue(appUi.contains("awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)"))
        assertTrue(appUi.contains("onToggleMenu = { navMenuOpen = !navMenuOpen }"))
        assertTrue(appUi.contains("private fun NavMenuPanel("))
        assertTrue(ui.contains("if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline"))
    }
}
