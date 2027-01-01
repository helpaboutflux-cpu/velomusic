package com.velomusic.app

import com.velomusic.app.ui.MagazineSpec
import com.velomusic.app.ui.PlayerFullBleed
import com.velomusic.app.ui.PlayerStyleSpec
import com.velomusic.app.ui.MochySheet
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/**
 * v2.15.26 — the listener's device capture of v2.15.25 (6324) and classic-style screenshot (6325):
 *
 *  - the 4B cover's full-width lock (v2.15.25 `fullBleedCoverRect`) made the cover a huge banner
 *    that went straight down with the card and swept left to the 44dp tile only in its last
 *    0.15 - an L-shaped path with a late snap. The listener: "그냥 처음부터 대각선으로 내려갔다
 *    올라갔다 하면 되지"
 *    -> every look now flies ONE plain `lerpRect(miniCover, target, p)`: the cover's centre lies on
 *    the straight diagonal between the two centres at every frame (`coverDiagonalErrorPx == 0`);
 *  - the card is the same `lerpRect(miniCard, screen, p)` on the same clock;
 *  - the interior text windows are clean: mini row 0 -> 0.10, page controls 0.25 -> 0.60;
 *  - classic style: the hint pill ("I'm not cute anymore >") was drawn twice and its duplicate
 *    pushed the title row (제목 · 아티스트 · 좋아요) out of the clipped top area.
 */
class V21526Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21526() {
        assertEquals("2.15.33", BuildConfig.VERSION_NAME)
        assertEquals(88, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 88"))
        assertTrue(gradle.contains("versionName = \"2.15.33\""))
        assertTrue(
            File(app, "release-notes-2.15.33.md").isFile ||
                File("release-notes-2.15.33.md").isFile ||
                File("../release-notes-2.15.33.md").isFile ||
                File("../../release-notes-2.15.33.md").isFile
        )
    }

    // ---- shared phone geometry: 393 x 851dp at 2.75x, 24dp navigation bar ----------------

    private val d = 2.75f
    private val widthPx = 393f * d
    private val heightPx = 851f * d
    private val navPx = 24f * d
    private val restCard = WaterFlow.fallbackCard(widthPx, heightPx, d, navPx)
    private val restCover = WaterFlow.fallbackCover(restCard, d)
    private val screen = WfRect(0f, 0f, widthPx, heightPx)
    private val heroH = PlayerFullBleed.heroHeightDp(851f, 24f) * d
    private val hero = WfRect.of(0f, 0f, widthPx, heroH)
    private val classicSize = MagazineSpec.coverSize(393f, 851f) * d
    private val classicTarget = WfRect.of(
        (widthPx - classicSize) / 2f,
        24f * d + PlayerStyleSpec.CLASSIC_COVER_TOP_DP * d,
        classicSize,
        classicSize
    )
    private val vinylTarget = WfRect.of(widthPx * 0.39f, heightPx * 0.36f, widthPx * 0.22f, widthPx * 0.22f)

    // ---- 1. one straight diagonal flight for every look ---------------------------------

    @Test
    fun theCoverFliesOneStraightDiagonalForEveryLook() {
        val looks = listOf("full-bleed" to hero, "classic" to classicTarget, "vinyl" to vinylTarget)
        for ((name, target) in looks) {
            val mini = restCover
            // p = 0 is the mini tile; p = 1 is the landing rect, pixel for pixel.
            assertEquals(mini, WaterFlow.coverFlightRect(mini, target, 0f))
            val at1 = WaterFlow.coverFlightRect(mini, target, 1f)
            assertEquals(target.left, at1.left, 0.001f)
            assertEquals(target.top, at1.top, 0.001f)
            assertEquals(target.width, at1.width, 0.001f)
            assertEquals(target.height, at1.height, 0.001f)

            // Every frame is the single linear lerp - no look is ever locked to the card.
            var p = 0f
            while (p <= 1.0001f) {
                val r = WaterFlow.coverFlightRect(mini, target, p)
                val l = WaterFlow.lerpRect(mini, target, p)
                assertEquals("$name left at $p", l.left, r.left, 0.001f)
                assertEquals("$name top at $p", l.top, r.top, 0.001f)
                assertEquals("$name right at $p", l.right, r.right, 0.001f)
                assertEquals("$name bottom at $p", l.bottom, r.bottom, 0.001f)
                // The centre lies on the straight line between the two centres (< 0.5px).
                val err = WaterFlow.coverDiagonalErrorPx(mini, target, p)
                assertTrue("$name centre off the diagonal at $p: $err px", err < 0.5f)
                p += 0.01f
            }
        }
    }

    @Test
    fun theCentreMovesTheSameDistanceEveryStepAlongTheLine() {
        // A straight, constant-speed (in p) diagonal: the centre's step is the same for every
        // 0.02 of p. An L-shaped path (straight down, then sweeping left) would have a long
        // vertical step at first and a sideways jump at the end.
        for (target in listOf(hero, classicTarget, vinylTarget)) {
            val dx = target.centerX - restCover.centerX
            val dy = target.centerY - restCover.centerY
            val expected = hypot(dx, dy) * 0.02f
            var p = 0f
            while (p <= 0.98f + 0.0001f) {
                val a = WaterFlow.coverFlightRect(restCover, target, p)
                val b = WaterFlow.coverFlightRect(restCover, target, p + 0.02f)
                val step = hypot(b.centerX - a.centerX, b.centerY - a.centerY)
                assertEquals("constant diagonal step at $p", expected, step, 0.01f)
                p += 0.02f
            }
        }
    }

    @Test
    fun theFullBleedCoverIsNoLongerAVerticalBanner() {
        // v2.15.25 locked the 4B cover to the card's width: its centre x stayed at the card's
        // centre (screen centre) the whole way down and only swept left in the last 0.15.
        // Now at p = 0.5 the centre is the midpoint of the two centres, not the hero's centre.
        val mid = WaterFlow.coverFlightRect(restCover, hero, 0.5f)
        val midX = (restCover.centerX + hero.centerX) / 2f
        val midY = (restCover.centerY + hero.centerY) / 2f
        assertEquals(midX, mid.centerX, 0.01f)
        assertEquals(midY, mid.centerY, 0.01f)
        // The cover is already noticeably left of the hero's centre halfway down.
        assertTrue("the cover is on its way left by halfway", mid.centerX < hero.centerX - 40f * d)
        // And left/top/width/height all change from the very first step - no late snap.
        val a = WaterFlow.coverFlightRect(restCover, hero, 0.80f)
        val b = WaterFlow.coverFlightRect(restCover, hero, 0.82f)
        assertTrue(abs(a.centerX - b.centerX) > 0.5f)
        assertTrue(abs(a.width - b.width) > 0.5f)
        assertTrue(abs(a.top - b.top) > 0.5f)

        // The banner maths is gone from the app and the screen.
        val flow = source("ui/WaterFlow.kt")
        assertFalse(flow.contains("fun fullBleedCoverRect("))
        assertFalse(flow.contains("FULLBLEED_COVER_LOCK"))
        val ui = source("ui/PlayerScreen.kt")
        assertFalse(ui.contains("fullBleedCoverRect"))
        assertFalse(ui.contains("FULLBLEED_COVER_LOCK"))
    }

    @Test
    fun theFlyingCoverIsOneOpaquePictureOnTheDiagonal() {
        val ui = source("ui/PlayerScreen.kt")
        val flying = ui.substringAfter("private fun PhoneCoverLayer(").substringBefore("private fun ExpandedPlayerSheetContent(")
        // v2.15.33: ONE rect on the sheet's own progress - Mochy's artRect - read in the layer
        // and in the draw pass.
        assertTrue(flying.contains("MochySheet.artRect(miniLocal, target, raw, growLate)"))
        assertTrue(flying.contains("MochySheet.artRect(miniLocal, target, p, growLate)"))
        // Opaque the whole move, steps aside at LANDED.
        assertTrue(flying.contains("alpha = if (raw >= WaterFlow.LANDED) 0f else 1f"))
        // The corner follows Mochy's coverGrowth: lerp(10dp, the look's resting corner, grow).
        assertTrue(flying.contains("MochySheet.artCornerDp(p, growLate, restRadiusDp)"))
        assertEquals(10f, WaterFlow.COVER_RADIUS_DP, 0.001f)
        assertEquals(10f, MochySheet.THUMBNAIL_CORNER_DP, 0.001f)
        assertTrue(ui.contains("PlayerStyle.FullBleed -> PlayerFullBleed.HERO_RADIUS_DP"))
        assertTrue(ui.contains("PlayerStyle.Classic -> MagazineSpec.COVER_RADIUS_DP"))
        assertTrue(ui.contains("PlayerStyle.Vinyl -> (coverTarget.width / d) / 2f"))
        // No card path handed to the cover any more.
        assertFalse(flying.contains("cardFrom"))
        // The artwork is the same Crop picture in every look.
        assertTrue(flying.contains("ArtImage(track.thumbnail, Modifier.fillMaxSize(), corner = 0.dp"))
        // The sheet hands the cover its tile (in the sheet box's coords) and its target.
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("miniLocal = miniCoverLocal,"))
        assertTrue(host.contains("target = coverTarget,"))
    }

    // ---- 2. the card and the cover run on one clock ------------------------------------

    @Test
    fun theCardGrowsOnTheSameDiagonalClock() {
        // The card is the same lerpRect(cardFrom, screen, p): its centre lies on the line
        // between the mini bar's centre and the screen's centre at every frame.
        val x0 = restCard.centerX
        val y0 = restCard.centerY
        val x1 = screen.centerX
        val y1 = screen.centerY
        val dx = x1 - x0
        val dy = y1 - y0
        val length = hypot(dx, dy)
        var p = 0f
        while (p <= 1.0001f) {
            val card = WaterFlow.lerpRect(restCard, screen, p)
            val err = abs(dy * (card.centerX - x0) - dx * (card.centerY - y0)) / length
            assertTrue("card centre off the diagonal at $p: $err px", err < 0.5f)
            p += 0.01f
        }
        assertEquals(restCard, WaterFlow.lerpRect(restCard, screen, 0f))
        assertEquals(screen, WaterFlow.lerpRect(restCard, screen, 1f))

        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("val card = WaterFlow.lerpRect(cardFrom, screen, flow)"))
        assertTrue(ui.contains("val radius = WaterFlow.containerRadiusDp(flow) * d"))
        assertTrue(ui.contains("alpha = WaterFlow.cardAlpha(animated.value)"))
        // Opaque from 0.04 on, the glass tint and the blurred album field on from the start.
        assertEquals(0f, WaterFlow.cardAlpha(0f), 0.001f)
        assertEquals(1f, WaterFlow.cardAlpha(0.04f), 0.001f)
        assertEquals(1f, WaterFlow.cardAlpha(1f), 0.001f)
        assertEquals(1f, WaterFlow.glassAlpha(0.5f), 0.001f)
    }

    // ---- 3. the clock: 420ms on cubic-bezier(0.22, 1, 0.36, 1) -------------------------

    @Test
    fun theClockIsTheCrisp420MsCurve() {
        assertTrue("400..440ms", WaterFlow.PLAYER_FLOW_MS in 400..440)
        assertEquals(420, WaterFlow.PLAYER_FLOW_MS)
        assertEquals(WaterFlow.PLAYER_FLOW_MS, WaterFlow.openMs(1f))
        assertEquals(WaterFlow.openMs(1f), WaterFlow.closeMs(1f))
        val ease = WaterFlow.PLAYER_FLOW_EASE
        var x = 0f
        while (x <= 1.0001f) {
            assertEquals(
                "ease matches cubic-bezier(0.22, 1, 0.36, 1) at $x",
                WaterFlow.cubicBezier(0.22f, 1f, 0.36f, 1f, x),
                ease.transform(x),
                0.002f
            )
            x += 0.02f
        }
        assertEquals(0f, ease.transform(0f), 0.0001f)
        assertEquals(1f, ease.transform(1f), 0.0001f)
        assertTrue("fast leave", ease.transform(0.1f) > 0.3f)
        assertTrue("settling at halfway", ease.transform(0.5f) > 0.9f)
    }

    // ---- 4. v2.15.27 (Mochy morph): the mini cluster travels to the page's anchors ------

    @Test
    fun theInteriorIsEmptyDuringTheFlight() {
        // v2.15.27: Mochy-Music's morphing cluster replaces the old two-row hand-over.
        //  - the mini words and keys are ONE element that fades on 1 - p / 0.5 (gone at half
        //    open), the keys growing 1 + p while they travel to the page's measured anchors;
        //  - the page's own content fades in on Mochy's (p - 0.25) / 0.60 -> 0.25 .. 0.85;
        //  - the page's opaque field waits until 0.55 .. 0.94, so the flying card never
        //    shows the empty coloured half of f_55.jpg.
        assertEquals(1f, WaterFlow.miniInfoAlpha(0f), 0.001f)
        assertEquals(0.5f, WaterFlow.miniInfoAlpha(0.25f), 0.001f)
        assertEquals(0f, WaterFlow.miniInfoAlpha(0.5f), 0.001f)
        assertEquals(0f, WaterFlow.miniInfoAlpha(1f), 0.001f)
        assertEquals(WaterFlow.miniInfoAlpha(0.3f), WaterFlow.miniButtonAlpha(0.3f), 0.0001f)
        assertEquals(1f, WaterFlow.miniButtonScale(0f), 0.001f)
        assertEquals(1.5f, WaterFlow.miniButtonScale(0.5f), 0.001f)
        assertEquals(0f, WaterFlow.miniRowAlpha(0.5f), 0.001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0f), 0.001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0.25f), 0.001f)
        assertTrue(WaterFlow.fullLayerAlpha(0.55f) in 0.05f..0.95f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(0.85f), 0.001f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(1f), 0.001f)
        assertEquals(0f, WaterFlow.fieldBackdropAlpha(0f), 0.001f)
        assertEquals(0f, WaterFlow.fieldBackdropAlpha(0.55f), 0.001f)
        assertEquals(1f, WaterFlow.fieldBackdropAlpha(0.94f), 0.001f)
        assertEquals(1f, WaterFlow.fieldBackdropAlpha(1f), 0.001f)
        var t = 0f
        while (t <= 1f) {
            // The cluster is gone by 0.5 and the page is whole from 0.85: no frame shows the
            // page's own content full while the mini cluster is still on screen.
            if (t >= 0.5f) assertEquals("cluster shows at $t", 0f, WaterFlow.miniRowAlpha(t), 0.0001f)
            if (t >= 0.85f) {
                assertEquals("cluster under the whole page at $t", 0f, WaterFlow.miniRowAlpha(t) * WaterFlow.fullLayerAlpha(t), 0.0001f)
            }
            // The page's opaque field never arrives before the cover is nearly home.
            if (t < 0.55f) assertEquals("field in the flight at $t", 0f, WaterFlow.fieldBackdropAlpha(t), 0.0001f)
            t += 0.005f
        }

        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33 (Mochy): the real bar is the sheet's collapsed content and the page its
        // content; the copied cluster is gone.
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertFalse(host.contains("WaterFlow.pageLayerAlpha"))
        assertFalse(ui.contains("private fun MorphingMiniRow("))
        assertFalse(ui.contains("val clusterAlpha = WaterFlow.cardAlpha(p) * carrierOwn"))
        assertFalse(ui.contains("WaterFlow.carrierKeyRect(cur, MorphBounds.fullPlay"))
        assertFalse(ui.contains("WaterFlow.carrierTitleRect("))
        assertTrue(ui.contains("MorphBounds.fullTitle"))
        assertTrue(ui.contains("MorphBounds.fullPlay"))
        assertTrue(ui.contains("MorphBounds.fullNext"))
        assertFalse("the old vanishing row is gone", ui.contains("private fun SheetBarRow("))
        assertFalse("the page no longer rises", ui.contains("WaterFlow.fullLayerRise"))
        // The page's field is its own late layer in all three looks.
        assertTrue(ui.contains("WaterFlow.fieldBackdropAlpha(flow.value)"))
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("alpha = MochySheet.collapsedAlpha(progress.value)"))
        assertTrue(sheet.contains("alpha = MochySheet.contentAlpha(progress.value)"))
    }

    // ---- 5. the resting-dock gate stays (no fall under the navigation bar) --------------

    @Test
    fun theLandingRectIsStillTheBarAtRest() {
        val dockHeightPx = 180f * d
        var card: WfRect? = restCard
        var cover: WfRect? = restCover
        var p = 0f
        while (p <= 1.0001f) {
            val slide = WaterFlow.dockSlide(p, dockHeightPx, d)
            val measuredCard = WfRect(restCard.left, restCard.top + slide, restCard.right, restCard.bottom + slide)
            val measuredCover = WfRect(restCover.left, restCover.top + slide, restCover.right, restCover.bottom + slide)
            card = WaterFlow.restingDockRect(card, measuredCard, p)
            cover = WaterFlow.restingDockRect(cover, measuredCover, p)
            assertEquals(restCard, card)
            assertEquals(restCover, cover)
            assertTrue(cover!!.bottom < heightPx - navPx)
            p += 0.02f
        }
        assertNull(WaterFlow.restingDockRect(null, WfRect(0f, heightPx - 10f, widthPx, heightPx), 0.4f))
        assertFalse(WaterFlow.dockMeasuredAtRest(0.01f))
        assertTrue(WaterFlow.DOCK_REST_EPSILON <= 0.001f)

        val comp = source("ui/Components.kt")
        val mini = comp.substringAfter("fun MiniPlayer(").substringBefore("fun MiniPlayerRow(")
        assertTrue(mini.contains("FlowBounds.miniCard = WaterFlow.restingDockRect("))
        assertTrue(mini.contains("FlowBounds.miniCover = WaterFlow.restingDockRect("))
        val ui = source("ui/PlayerScreen.kt")
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("val pill = FlowBounds.miniCard ?: WaterFlow.fallbackCard(widthPx, heightPx, d, navBottomPx)"))
        assertTrue(source("ui/App.kt").contains("FlowBounds.miniCard = com.velomusic.app.ui.WaterFlow.restingDockRect("))
        // The landing rect is always the resting bar above the capsule / navigation bar.
        assertTrue(restCover.bottom < heightPx - navPx)
    }

    // ---- 6. classic style: one hint pill, and the title row is back --------------------

    @Test
    fun theClassicCoverShowsOneHintPillOnly() {
        val ui = source("ui/PlayerScreen.kt")
        val phone = ui.substringAfter("private fun PhonePlayer(").substringBefore("private fun modeOf(")
        // Two call sites in total: the classic foot's own pill, and the pages' pill.
        assertEquals(2, Regex("PlayerHintPill\\(").findAll(phone).count())
        // The classic foot branch has exactly one pill.
        val classicFoot = phone.substringAfter("if (view == PhoneView.Player && style == PlayerStyle.Classic) {")
            .substringBefore("} else {")
        assertEquals("the classic foot draws its own single pill", 1, Regex("PlayerHintPill\\(").findAll(classicFoot).count())
        assertTrue(classicFoot.contains("ClassicSeek("))
        assertTrue(classicFoot.contains("ClassicTransport("))
        // The pages' pill branch is gated to pages: it no longer runs on the classic cover,
        // which used to draw the pill a second time ("I'm not cute anymore >" twice).
        assertTrue(
            phone.contains("onPick = { page -> callbacks.onView(modeOf(page)) }\n                            )\n                        } else if (view != PhoneView.Player) {")
        )
        assertFalse(
            "the old else branch that duplicated the pill is gone",
            phone.contains(") } else {\n                            Spacer(Modifier.height(12.dp))")
        )
        // Three columns in the classic foot: seek -> transport -> pill (not seek -> transport -> pill -> pill).
        assertTrue(classicFoot.indexOf("ClassicSeek(") < classicFoot.indexOf("ClassicTransport("))
        assertTrue(classicFoot.indexOf("ClassicTransport(") < classicFoot.indexOf("PlayerHintPill("))
    }

    @Test
    fun theClassicTitleRowSitsBetweenTheCoverAndTheSeekBar() {
        val ui = source("ui/PlayerScreen.kt")
        val classic = ui.substringAfter("private fun ClassicCoverPage(").substringBefore("private fun ClassicTitleRow(")
        // Cover -> title row in the same column, the v2.15.17 layout.
        assertTrue(classic.contains("PlayerHandle("))
        assertTrue(classic.contains("PlayerCoverArt("))
        assertTrue(classic.contains("PlayerStyleSpec.CLASSIC_TITLE_GAP_DP.dp"))
        assertTrue(classic.contains("ClassicTitleRow("))
        assertTrue("cover comes before the title row", classic.indexOf("PlayerCoverArt(") < classic.indexOf("ClassicTitleRow("))
        assertTrue("handle comes before the cover", classic.indexOf("PlayerHandle(") < classic.indexOf("PlayerCoverArt("))

        val row = ui.substringAfter("private fun ClassicTitleRow(").substringBefore("private fun ClassicLikeButton(")
        assertTrue("song title", row.contains("track?.title"))
        assertTrue("artist name", row.contains("track?.artist"))
        assertTrue("quality badge", row.contains("QualityBadge("))
        assertTrue("like heart", row.contains("ClassicLikeButton(favorite)"))
        assertTrue("heart toggles favourite", row.contains("onToggleFavorite"))
        assertTrue("artist opens the artist page", row.contains("onOpenArtist(artist)"))
        val like = ui.substringAfter("private fun ClassicLikeButton(").substringBefore("private fun ClassicSeek(")
        assertTrue(like.contains("if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline"))
        assertTrue(like.contains("contentDescription = \"좋아요\""))
    }
}
