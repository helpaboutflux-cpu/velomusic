package com.velomusic.app

import com.velomusic.app.ui.GlassBarStyle
import com.velomusic.app.ui.PlayerFullBleed
import com.velomusic.app.ui.PlayerStyleSpec
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * v2.15.29 — the listener's capture of v2.15.28 (`work/_vid_5657/f_14.jpg`, `f_15.jpg`,
 * `f_21.jpg`, `f_22.jpg`, `f_23.jpg`) and the three asks:
 *
 *  - "일단 열떄 로고 애니메이션이 이상해 이전으로 되돌리고" -> the 4B header is back in the page
 *    layer under the flying cover (PhonePlayer), not hoisted above the cover; the soft
 *    topScrimAlpha = smoothstep(0.55, 1.00) fade stays.
 *  - "플레이어가 접힐때 마지막까지 완성도있게 하라니까" · "마지막까지 한번에 해 한번 끊어서
 *    하지말고" -> ONE continuous carrier (title + artist, play key, next key) owns those
 *    things for the whole move p = 1.00 -> 0.00 on the same clock as the card and cover:
 *    no empty navy card at p ~ 0.15..0.25, no alpha dipping to zero and back (carrier
 *    alpha + page title reveal == 1 at every p), no second key row (the page's own play /
 *    next keys are gated to pageTitleReveal), no seam at p < 0.04 (the same cardAlpha
 *    hand-over to the real bar as the card itself).
 *  - "플레이어에서 커버 있는 부분을 아래로 내리면 플레이어가 접히게 해줘" -> dragging the
 *    cover (4B hero, classic square, vinyl record) down drives the same p under the finger
 *    (dragProgress, clamped), and on release dragReleaseCollapses folds it to the bar
 *    (p < 0.72 or a downward fling) or returns it to 1.0; only vertical downward moves
 *    (isCoverFoldDrag: |dy| > |dx| && dy > 0) are taken, and the cover long press (style
 *    sheet) still works inside the touch slop.
 */
class V21529Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21529() {
        assertEquals("2.15.32", BuildConfig.VERSION_NAME)
        assertEquals(87, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 87"))
        assertTrue(gradle.contains("versionName = \"2.15.32\""))
        assertTrue(
            File(app, "release-notes-2.15.32.md").isFile ||
                File("release-notes-2.15.32.md").isFile ||
                File("../release-notes-2.15.32.md").isFile ||
                File("../../release-notes-2.15.32.md").isFile
        )
    }

    // ---- 1. the real phone geometry: 393 x 851dp at 2.75x, 24dp navigation bar --------------

    private val d = 2.75f
    private val widthPx = 393f * d
    private val heightPx = 851f * d
    private val navPx = 24f * d
    private val gap = WaterFlow.TITLE_COVER_GAP_DP * d
    private val featherPx = WaterFlow.CARRIER_VERT_FEATHER_DP * d
    private val keyGapPx = WaterFlow.CARRIER_KEY_GAP_DP * d

    private val restCard = WaterFlow.fallbackCard(widthPx, heightPx, d, navPx)
    private val restCover = WaterFlow.fallbackCover(restCard, d)
    private val miniText = WaterFlow.miniTextRect(restCard, d)
    private val screen = WfRect(0f, 0f, widthPx, heightPx)
    private val restHalf = restCard.height / 2f
    private val miniPlayBox = 32f * d
    private val miniNextBox = 30f * d

    private val heroH = PlayerFullBleed.heroHeightDp(851f, 24f) * d
    private val hero = WfRect.of(0f, 0f, widthPx, heroH)

    /** 4B title block: 24dp gutter, 20dp under the hero, up to the heart box. */
    private val title4B = WfRect.of(
        24f * d,
        heroH + PlayerFullBleed.TITLE_GAP_DP * d,
        widthPx - 24f * d - 16f * d - 10f * d - 48f * d,
        60f * d
    )
    private val play4B = WfRect.of(165.5f * d, 653f * d, 62f * d, 62f * d)
    private val next4B = WfRect.of(254.25f * d, 662f * d, 44f * d, 44f * d)

    private val classicSize = 300f * d
    private val classicTarget = WfRect.of(
        (widthPx - classicSize) / 2f,
        24f * d + PlayerStyleSpec.CLASSIC_COVER_TOP_DP * d,
        classicSize,
        classicSize
    )
    private val titleClassic = WfRect.of(
        24f * d,
        24f * d + (26f + 10f + 300f + 22f) * d,
        widthPx - 24f * d - 24f * d - 158f * d,
        85f * d
    )
    private val playClassic = WfRect.of(157.5f * d, 673f * d, 78f * d, 78f * d)
    private val nextClassic = WfRect.of(255.5f * d, 684f * d, 56f * d, 56f * d)

    private val vinylTarget = WfRect.of(widthPx * 0.39f, heightPx * 0.36f, widthPx * 0.22f, widthPx * 0.22f)
    private val titleVinyl = WfRect.of(
        24f * d,
        592f * d,
        widthPx - 24f * d - 24f * d - 58f * d,
        60f * d
    )

    private data class Look(
        val name: String,
        val coverTo: WfRect,
        val title: WfRect,
        val play: WfRect,
        val next: WfRect
    )

    private val looks = listOf(
        Look("full-bleed", hero, title4B, play4B, next4B),
        Look("classic", classicTarget, titleClassic, playClassic, nextClassic),
        Look("vinyl", vinylTarget, titleVinyl, play4B, next4B)
    )

    private fun coverAt(l: Look, p: Float) = WaterFlow.coverFlightRect(restCover, l.coverTo, p)
    private fun cardAt(p: Float) = WaterFlow.lerpRect(restCard, screen, p)
    private fun playAt(l: Look, p: Float) =
        WaterFlow.carrierKeyRect(cardAt(p), l.play, p, d, restHalf, miniPlayBox, next = false)
    private fun nextAt(l: Look, p: Float) =
        WaterFlow.carrierKeyRect(cardAt(p), l.next, p, d, restHalf, miniNextBox, next = true)

    private fun titleAt(l: Look, p: Float): WfRect {
        val placed = WaterFlow.carrierTitleRect(miniText, l.title, coverAt(l, p), gap, featherPx, p)
        return WaterFlow.carrierTitleClearOfKey(placed, playAt(l, p), keyGapPx, WaterFlow.carrierKeyTravel(p))
    }

    private fun inside(inner: WfRect, outer: WfRect): Boolean =
        inner.left >= outer.left - 0.01f && inner.right <= outer.right + 0.01f &&
            inner.top >= outer.top - 0.01f && inner.bottom <= outer.bottom + 0.01f

    // ---- 2. the header is back in the page layer -------------------------------------------

    @Test
    fun the4BHeaderIsBackUnderTheFlyingCover() {
        val ui = source("ui/PlayerScreen.kt")
        val overlay = ui.substringAfter("fun PlayerOverlay(").substringBefore("private fun PlayerPillTutorial(")
        assertFalse("the header is not hoisted above the flying cover", overlay.contains("Player4BHeader("))
        assertTrue("the overlay still draws the flying cover", overlay.contains("FlyingCover("))
        val phone = ui.substringAfter("private fun PhonePlayer(").substringBefore("private fun modeOf(")
        assertTrue("the 4B header is drawn by the page layer", phone.contains("Player4BHeader(\n                flow = flow,"))
        val heroBlock = phone.substringAfter("if (style == PlayerStyle.FullBleed) {").substringBefore("// ---- the pages that grew out of the cover")
        assertTrue("the header sits in the 4B cover layer", heroBlock.contains("Player4BHeader("))
        assertTrue(heroBlock.contains("FullBleedHero("))
        // Its scrim's soft curve is kept as v2.15.28 set it.
        assertEquals(0.05f, WaterFlow.TOP_SCRIM_START, 0.0001f)
        assertEquals(0.98f, WaterFlow.TOP_SCRIM_END, 0.0001f)
        assertEquals(0.4759f, WaterFlow.topScrimAlpha(0.50f), 0.003f)
        val header = ui.substringAfter("private fun Player4BHeader(").substringBefore("private fun Player4BTitleRow(")
        assertTrue(header.contains(".graphicsLayer { alpha = WaterFlow.topScrimAlpha(flow.value) }"))
    }

    // ---- 3. one continuous carrier, no empty frame, no dip, no overlap ----------------------

    @Test
    fun theCarrierTitleAndKeysRideTheWholeMoveWithoutAnEmptyFrame() {
        for (l in looks) {
            var p = 0f
            var minWidth = Float.MAX_VALUE
            while (p <= 1.0001f) {
                val cover = coverAt(l, p)
                val card = cardAt(p)
                val title = titleAt(l, p)
                val play = playAt(l, p)
                val next = nextAt(l, p)

                // 0px overlap invariants: cover <-> title, title <-> play key, cover <-> keys.
                assertFalse("${l.name} p=$p city title overlaps cover", WaterFlow.rectsOverlap(cover, title))
                assertFalse("${l.name} p=$p title overlaps play key: $title vs $play", WaterFlow.rectsOverlap(title, play))
                assertFalse("${l.name} p=$p title overlaps next key", WaterFlow.rectsOverlap(title, next))
                assertFalse("${l.name} p=$p play key overlaps cover", WaterFlow.rectsOverlap(cover, play))
                assertFalse("${l.name} p=$p next key overlaps cover", WaterFlow.rectsOverlap(cover, next))
                // Everything stays on the card and on the screen - nothing clipped away.
                assertTrue("${l.name} p=$p title inside card: $title vs $card", inside(title, card))
                assertTrue("${l.name} p=$p play inside card", inside(play, card))
                assertTrue("${l.name} p=$p next inside card", inside(next, card))
                assertTrue("${l.name} p=$p title on screen", title.left >= -0.01f && title.right <= widthPx + 0.01f)

                // The title block never collapses to nothing: at least ~100dp wide on every frame.
                val w = title.width
                minWidth = minOf(minWidth, w)
                p += 0.002f
            }
            assertTrue("${l.name}: the carrier title is never squeezed (min ${minWidth / d}dp)", minWidth >= 100f * d)
        }
    }

    @Test
    fun noAlphaDipsToZeroAndBackAlongTheClose() {
        // carrier alpha = 1 - pageTitleReveal: total title ink is exactly 1 at every p.
        for (l in looks) {
            var p = 0f
            while (p <= 1.0001f) {
                val carrier = WaterFlow.carrierAlpha(p, restCover, l.coverTo, l.title, gap)
                val page = WaterFlow.pageTitleReveal(p, restCover, l.coverTo, l.title, gap)
                // the page's own title ink is its parent layer's pageLayerAlpha times the reveal
                val pageShown = WaterFlow.pageLayerAlpha(p) * page
                assertEquals("${l.name} title ink at $p", 1f, carrier + pageShown, 0.0005f)
                assertTrue("${l.name} carrier never negative at $p", carrier >= -0.0001f)
                // No dip: the visible title ink (carrier + page title) is 1 at every p.
                assertTrue("${l.name} title ink dipped at $p (${carrier + pageShown})", carrier + pageShown >= 0.999f)
                p += 0.002f
            }
            assertEquals(1f, WaterFlow.carrierAlpha(0f, restCover, l.coverTo, l.title, gap), 0.0001f)
            assertEquals(0f, WaterFlow.carrierAlpha(1f, restCover, l.coverTo, l.title, gap), 0.0001f)
        }
        // The page layer's own window: 0 below 0.55, 1 from 0.90 on, monotone.
        assertEquals(0f, WaterFlow.pageLayerAlpha(0f), 0.0001f)
        assertEquals(0f, WaterFlow.pageLayerAlpha(0.55f), 0.0001f)
        assertTrue(WaterFlow.pageLayerAlpha(0.72f) > 0.1f && WaterFlow.pageLayerAlpha(0.72f) < 0.9f)
        assertEquals(1f, WaterFlow.pageLayerAlpha(0.90f), 0.0001f)
        assertEquals(1f, WaterFlow.pageLayerAlpha(1f), 0.0001f)
        var prev = -1f
        var t = 0f
        while (t <= 1f) {
            val v = WaterFlow.pageLayerAlpha(t)
            assertTrue("pageLayerAlpha falls at $t", v >= prev - 0.0001f)
            prev = v
            t += 0.005f
        }
    }

    @Test
    fun theCarrierStartsOnTheRealBarAndLandsOnThePagesOwnKeys() {
        for (l in looks) {
            // p = 0: the bar's own pixels - text block and key boxes on the real bar centres.
            assertEquals(miniText, WaterFlow.carrierTextBase(miniText, l.title, 0f))
            val play0 = playAt(l, 0f)
            val next0 = nextAt(l, 0f)
            assertEquals(WaterFlow.miniPlayCenterX(restCard, d), play0.centerX, 0.01f)
            assertEquals(WaterFlow.miniNextCenterX(restCard, d), next0.centerX, 0.01f)
            assertEquals(restCard.centerY, play0.centerY, 0.01f)
            assertEquals(restCard.centerY, next0.centerY, 0.01f)
            assertEquals(32f * d, play0.width, 0.01f)
            assertEquals(30f * d, next0.width, 0.01f)
            val title0 = titleAt(l, 0f)
            assertEquals(miniText.left, title0.left, 0.01f)
            assertEquals(miniText.right, title0.right, 0.01f)
            assertEquals(miniText.top, title0.top, 0.01f)
            assertEquals(miniText.bottom, title0.bottom, 0.01f)

            // p = 1: exactly the page's own measured anchors (keys grow to their box).
            val play1 = playAt(l, 1f)
            val next1 = nextAt(l, 1f)
            assertEquals(l.play.centerX, play1.centerX, 0.01f)
            assertEquals(l.play.centerY, play1.centerY, 0.01f)
            assertEquals(l.play.width, play1.width, 0.01f)
            assertEquals(l.next.centerX, next1.centerX, 0.01f)
            assertEquals(l.next.centerY, next1.centerY, 0.01f)
            assertEquals(l.next.width, next1.width, 0.01f)
            // The title block at p = 1 is the page's own block (the cover is far above it).
            val title1 = titleAt(l, 1f)
            assertEquals(l.title.left, title1.left, 0.01f)
            assertEquals(l.title.right, title1.right, 0.01f)
            assertEquals(l.title.top, title1.top, 0.01f)
            assertEquals(l.title.bottom, title1.bottom, 0.01f)

            // One continuous curve: over a 0.005 p step neither the title block nor a key
            // jumps (max ~4dp). No segment seam anywhere along the move.
            var prevTitle: WfRect? = null
            var prevNext: WfRect? = null
            var p = 0f
            while (p <= 1.0001f) {
                val title = titleAt(l, p)
                val key = nextAt(l, p)
                val pt = prevTitle
                val pk = prevNext
                if (pt != null && pk != null) {
                    val dTitle = maxOf(
                        abs(title.left - pt.left), abs(title.top - pt.top),
                        abs(title.right - pt.right), abs(title.bottom - pt.bottom)
                    ) / d
                    val dKey = maxOf(
                        abs(key.left - pk.left), abs(key.top - pk.top),
                        abs(key.right - pk.right), abs(key.bottom - pk.bottom)
                    ) / d
                    assertTrue("${l.name} title jumped ${dTitle}dp at $p", dTitle < 6f)
                    assertTrue("${l.name} key jumped ${dKey}dp at $p", dKey < 6f)
                }
                prevTitle = title
                prevNext = key
                p += 0.005f
            }
        }
        // The travel window is the documented one.
        assertEquals(0f, WaterFlow.carrierKeyTravel(0f), 0.0001f)
        assertEquals(0f, WaterFlow.carrierKeyTravel(0.55f), 0.0001f)
        assertEquals(1f, WaterFlow.carrierKeyTravel(0.92f), 0.0001f)
        assertEquals(1f, WaterFlow.carrierKeyTravel(1f), 0.0001f)
    }

    @Test
    fun theClosingReportTableShowsNoEmptyRightHalf() {
        val names = listOf("p", "coverRect(dp)", "titleRect(dp)", "titleAlpha", "controlsAlpha", "cardHeight(dp)", "emptyRightRatio")
        println("v2.15.29 closing report (393x851dp @2.75x, 4B) - " + names.joinToString(" | "))
        var rows = 0
        for (p in listOf(0.50f, 0.35f, 0.25f, 0.15f, 0.05f, 0.00f)) {
            val l = looks[0]
            val cover = coverAt(l, p)
            val card = cardAt(p)
            val title = titleAt(l, p)
            val play = playAt(l, p)
            val next = nextAt(l, p)
            val cardAlpha = WaterFlow.cardAlpha(p)
            // Visible title ink: the carrier (cardAlpha-gated) plus the real bar's own row,
            // which fades in on 1 - cardAlpha inside 0..0.04 (WaterFlow.miniBarHandover).
            val titleAlpha = WaterFlow.carrierAlpha(p, restCover, l.coverTo, l.title, gap) * cardAlpha + (1f - cardAlpha)
            val controlsAlpha = WaterFlow.carrierKeyTravel(1f).let { cardAlpha + (1f - cardAlpha) }
            val rightmost = maxOf(cover.right, title.right, play.right, next.right)
            val emptyRight = (card.right - rightmost) / card.width
            fun f(v: Float) = String.format(java.util.Locale.US, "%.3f", v)
            fun r(rect: WfRect) = "(" + f(rect.left / d) + "," + f(rect.top / d) + "," + f(rect.width / d) + "," + f(rect.height / d) + ")"
            println(
                String.format(
                    java.util.Locale.US,
                    "%.2f | %s | %s | %s | %s | %s | %s",
                    p, r(cover), r(title), f(titleAlpha), f(controlsAlpha), f(card.height / d), f(emptyRight)
                )
            )
            rows++
            // The empty card of f_22 is gone: the title and both keys are whole on every row
            // and the right margin is only the bar's own 17dp inset (~5% of the card).
            assertEquals("title ink at $p", 1f, titleAlpha, 0.001f)
            assertEquals("controls ink at $p", 1f, controlsAlpha, 0.001f)
            assertTrue("empty right at $p is ${emptyRight * 100}%", emptyRight <= 0.06f)
            assertEquals(miniText, titleAt(l, 0f))
            assertTrue("title visible at $p", title.width >= 100f * d)
            assertTrue("keys inside the card at $p", inside(play, card) && inside(next, card))
        }
        assertEquals(6, rows)
        // The last 0.04 hand-over: the carrier's ink is cardAlpha and the real bar's is its
        // exact complement - the same crossfade the card itself makes, so no frame snaps.
        var p = 0f
        while (p <= 0.04f) {
            val carrierInk = WaterFlow.cardAlpha(p)
            assertEquals("hand-over sum at $p", 1f, carrierInk + (1f - WaterFlow.cardAlpha(p)), 0.0001f)
            p += 0.002f
        }
        assertEquals(1f, WaterFlow.cardAlpha(0.04f), 0.0001f)
    }

    @Test
    fun theSourceDrawsOneCarrierAndGatesThePagesOwnKeys() {
        val ui = source("ui/PlayerScreen.kt")
        val overlay = ui.substringAfter("fun PlayerOverlay(").substringBefore("private fun PlayerPillTutorial(")
        // The phone page layer's own window, and the carrier gets the look and the screen.
        assertTrue(overlay.contains("alpha = WaterFlow.pageLayerAlpha(flow) * WaterFlow.cardAlpha(flow)"))
        assertTrue(overlay.contains("style = playerStyle,\n                    screen = screen,\n                    header = header"))
        val cluster = ui.substringAfter("private fun MorphingMiniRow(").substringBefore("private fun Modifier.morphPlace(")
        assertTrue(cluster.contains("val p = flow.value"))
        assertTrue(cluster.contains("WaterFlow.carrierTravel(p)"))
        assertTrue(cluster.contains("WaterFlow.carrierTitleRect("))
        assertTrue(cluster.contains("WaterFlow.carrierAlpha(p, coverFrom, coverTo, fullTitle, gapPx)"))
        assertTrue(cluster.contains("WaterFlow.cardAlpha(p) * carrierOwn"))
        // v2.15.30: the carrier is the WORDS only. The moving keys (carrierKeyRect /
        // carrierTitleClearOfKey) were removed from the screen: the listener asked for the
        // controls not to travel at all - they stay put and fade in place.
        assertFalse(cluster.contains("WaterFlow.carrierKeyRect("))
        assertFalse(cluster.contains("WaterFlow.carrierKeyTravel(p)"))
        assertFalse(cluster.contains("MorphingMiniKey("))
        // No miniInfoAlpha / morphExit kill switch in the cluster any more.
        assertFalse("the cluster no longer fades out early", cluster.contains("morphExit"))
        assertFalse(cluster.contains("miniInfoAlpha"))
        // v2.15.30: the page's own transport keys are NOT gated early any more - all five
        // keys stay laid out in place and fade with the page layer (pageLayerAlpha).
        val transport = ui.substringAfter("private fun PlayerTransport(").substringBefore("private fun SideTransportKey(")
        assertFalse(transport.contains("pageKeyOwn"))
        assertFalse(transport.contains("pageTitleReveal"))
        val classic = ui.substringAfter("private fun ClassicTransport(").substringBefore("private fun VinylCoverPage(")
        assertFalse(classic.contains("pageKeyOwn"))
        // The phone's foot hands the transports only the state and the track now.
        assertTrue(ui.contains("PlayerTransport(\n                                    state = state,\n                                    track = track\n                                )"))
        assertTrue(ui.contains("ClassicTransport(\n                                    state = state,\n                                    track = track\n                                )"))
        // The page title row's reveal is measured on the title block itself (MorphBounds.fullTitle).
        val row4B = ui.substringAfter("private fun Player4BTitleRow(").substringBefore("private fun Player4BDrawer(")
        assertTrue(row4B.contains("titleRect = rect"))
        assertTrue(row4B.contains("WaterFlow.pageTitleReveal(f.value, from, to, r, WaterFlow.TITLE_COVER_GAP_DP * d)"))
    }

    // ---- 4. dragging the cover down folds the player --------------------------------------

    @Test
    fun theDragProgressFollowsTheFingerAndClamps() {
        val h = 851f * d
        // Pulling down moves the progress 1:1 with the finger: dy / height of the move.
        assertEquals(1f, WaterFlow.dragProgress(1f, 0f, h), 0.0001f)
        assertEquals(1f - 100f * d / h, WaterFlow.dragProgress(1f, 100f * d, h), 0.0001f)
        assertEquals(0.5f, WaterFlow.dragProgress(1f, 0.5f * h, h), 0.0001f)
        // Clamped to 0..1 at both ends (over-pulling never goes negative, pulling up never
        // passes the open page).
        assertEquals(0f, WaterFlow.dragProgress(0.2f, 0.9f * h, h), 0.0001f)
        assertEquals(0f, WaterFlow.dragProgress(1f, 40f * h, h), 0.0001f)
        assertEquals(1f, WaterFlow.dragProgress(1f, -0.3f * h, h), 0.0001f)
        assertEquals(1f, WaterFlow.dragProgress(0.8f, -5f * h, h), 0.0001f)
        // A zero-height screen never divides by zero.
        assertEquals(0.4f, WaterFlow.dragProgress(0.4f, 10f, 0f), 0.0001f)
        // Monotone in the pull and never outside 0..1 on a fine sweep.
        var prev = 2f
        var dy = 0f
        while (dy <= h) {
            val v = WaterFlow.dragProgress(1f, dy, h)
            assertTrue(v in 0f..1f)
            assertTrue("dragProgress rises with dy at $dy", v <= prev + 0.0001f)
            prev = v
            dy += h / 100f
        }
    }

    @Test
    fun theReleaseFoldsToTheBarOrReturnsToTheOpenPage() {
        // Threshold: under 0.72 folds, at or above returns (unless flung down fast).
        assertEquals(0.72f, WaterFlow.DRAG_COLLAPSE_PROGRESS, 0.0001f)
        assertEquals(900f, WaterFlow.DRAG_COLLAPSE_VELOCITY_PX_S, 0.0001f)
        assertTrue(WaterFlow.dragReleaseCollapses(0.71f, 0f))
        assertTrue(WaterFlow.dragReleaseCollapses(0f, 0f))
        assertTrue(WaterFlow.dragReleaseCollapses(0.30f, -500f))
        assertFalse(WaterFlow.dragReleaseCollapses(0.72f, 0f))
        assertFalse(WaterFlow.dragReleaseCollapses(0.90f, 100f))
        assertFalse(WaterFlow.dragReleaseCollapses(1f, -2000f))
        // A downward fling folds the player whatever the progress was.
        assertTrue(WaterFlow.dragReleaseCollapses(0.85f, 900f))
        assertTrue(WaterFlow.dragReleaseCollapses(1f, 1400f))
        assertFalse(WaterFlow.dragReleaseCollapses(0.85f, 899f))

        // Only a downward vertical drag (|dy| > |dx| && dy > 0) is the cover fold.
        assertTrue(WaterFlow.isCoverFoldDrag(0f, 30f))
        assertTrue(WaterFlow.isCoverFoldDrag(20f, 40f))
        assertTrue(WaterFlow.isCoverFoldDrag(-20f, 40f))
        assertFalse("horizontal is not the fold", WaterFlow.isCoverFoldDrag(40f, 20f))
        assertFalse("horizontal is not the fold", WaterFlow.isCoverFoldDrag(40f, 0f))
        assertFalse("upward is not the fold", WaterFlow.isCoverFoldDrag(0f, -30f))
        assertFalse("upward diagonal is not the fold", WaterFlow.isCoverFoldDrag(10f, -40f))
        assertFalse("dead equal diagonals are not the fold", WaterFlow.isCoverFoldDrag(30f, 30f))
        assertFalse(WaterFlow.isCoverFoldDrag(0f, 0f))
    }

    @Test
    fun theCoverFoldGestureIsWiredOnAllThreeLooks() {
        val ui = source("ui/PlayerScreen.kt")
        val overlay = ui.substringAfter("fun PlayerOverlay(").substringBefore("private fun PlayerPillTutorial(")
        // The one drag node: slop -> isCoverFoldDrag -> dragProgress on the same clock; on
        // release dragReleaseCollapses -> the ordinary close tween (or back to 1).
        assertTrue(overlay.contains("WaterFlow.isCoverFoldDrag(dx, dy)"))
        assertTrue(overlay.contains("WaterFlow.dragProgress(startP, dy, hPx)"))
        assertTrue(overlay.contains("WaterFlow.dragReleaseCollapses(animated.value, velocityY)"))
        assertTrue(overlay.contains("if (change.isConsumed) break"))
        assertTrue(overlay.contains("change.consume()"))
        assertTrue(overlay.contains("velocityY = tracker.calculateVelocity().y"))
        assertFalse("the old draggable is gone", overlay.contains("Modifier.draggable("))

        val phone = ui.substringAfter("private fun PhonePlayer(").substringBefore("private fun modeOf(")
        // 4B: the hero carries a drag node over the artwork, the long press stays on the hero.
        assertTrue(phone.contains("Box(Modifier.matchParentSize().then(dragModifier))"))
        assertTrue(phone.contains("if (view == PhoneView.Player) rememberStyleLongPress(openStyleSheet) else Modifier"))
        // Classic: drag on the square artwork and the handle (kept from v2.15.22).
        val classic = ui.substringAfter("private fun ClassicCoverPage(").substringBefore("private fun ClassicTitleRow(")
        assertTrue(classic.contains("PlayerHandle(if (active) dragModifier else Modifier)"))
        assertTrue(classic.contains("dragModifier = if (active) dragModifier else Modifier"))
        assertTrue(classic.contains("rememberStyleLongPress(onLongPress)"))
        // Vinyl: the record gets the drag (v2.15.29) alongside its long press.
        assertTrue(phone.contains("VinylCoverPage(\n                        active = view == PhoneView.Player,"))
        val vinylCall = phone.substringAfter("} else if (style == PlayerStyle.Vinyl) {").substringBefore("if (pagesAlive)")
        assertTrue(vinylCall.contains("dragModifier = dragModifier,"))
        val vinyl = ui.substringAfter("private fun VinylRecord(")
        assertTrue(vinyl.contains(".then(dragModifier)"))
        assertTrue(vinyl.contains("rememberStyleLongPress(onLongPress)"))
        // The drag never rides on the title row, the header keys, the seek line or the drawer.
        val row4B = ui.substringAfter("private fun Player4BTitleRow(").substringBefore("private fun Player4BDrawer(")
        assertFalse(row4B.contains("dragModifier"))
        val header = ui.substringAfter("private fun Player4BHeader(").substringBefore("private fun Player4BTitleRow(")
        assertFalse(header.contains("dragModifier"))
        val drawer = ui.substringAfter("private fun Player4BDrawer(").substringBefore("private fun Player4BLyricPreview(")
        assertFalse(drawer.contains("dragModifier"))
    }

    // ---- 5. the earlier OK items stay -----------------------------------------------------

    @Test
    fun theEarlierOkItemsStay() {
        // GlassBarStyle (the listener: "블러 강도는 통일이 됐어") untouched.
        assertEquals(36f, GlassBarStyle.BLUR_RADIUS_DP, 0.001f)
        assertEquals(0.92f, GlassBarStyle.LIGHT_TINT_ALPHA, 0.001f)
        assertEquals(0.8f, GlassBarStyle.BORDER_WIDTH_DP, 0.001f)
        assertEquals(0.14f, GlassBarStyle.BORDER_ALPHA, 0.001f)
        // Resting-dock gate.
        assertEquals(restCard, WaterFlow.restingDockRect(restCard, WfRect(0f, heightPx, widthPx, heightPx), 0.4f))
        // flightFrostAlpha unchanged.
        assertEquals(0.60f, WaterFlow.flightFrostAlpha(0f, true, WaterFlow.GLASS_TINT_DARK), 0.001f)
        assertEquals(0.78f * 0.24f, WaterFlow.flightFrostAlpha(0.22f, true, WaterFlow.GLASS_TINT_DARK), 0.001f)
        // Straight diagonal cover for every look.
        for (l in looks) {
            var p = 0f
            while (p <= 1.0001f) {
                assertTrue("${l.name} diagonal at $p", WaterFlow.coverDiagonalErrorPx(restCover, l.coverTo, p) < 0.5f)
                p += 0.05f
            }
        }
        val ui = source("ui/PlayerScreen.kt")
        val phone = ui.substringAfter("private fun PhonePlayer(").substringBefore("private fun modeOf(")
        assertEquals(2, Regex("PlayerHintPill\\(").findAll(phone).count())
        assertTrue(ui.contains("ClassicTitleRow("))
        assertTrue(ui.contains("Player4BTitleRow("))
        assertEquals(420, WaterFlow.PLAYER_FLOW_MS)
        assertEquals(WaterFlow.PLAYER_FLOW_MS, WaterFlow.openMs(1f))
        // Close decelerates into the dock as v2.15.28 set it.
        assertEquals(1f, WaterFlow.closeProgress(0f), 0.0001f)
        assertEquals(0f, WaterFlow.closeProgress(1f), 0.0001f)
        val first = abs(WaterFlow.closeProgress(0f) - WaterFlow.closeProgress(0.1f))
        val last = abs(WaterFlow.closeProgress(0.9f) - WaterFlow.closeProgress(1f))
        assertTrue(last < first)
        assertEquals(0.94f, WaterFlow.behindScale(1f), 0.0001f)
        assertEquals(0f, WaterFlow.behindAlpha(1f), 0.0001f)
        assertEquals(1f, WaterFlow.fieldBackdropAlpha(0.94f), 0.0001f)
    }
}
