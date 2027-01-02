package com.velomusic.app

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.Color
import com.velomusic.app.ui.ArtistField
import com.velomusic.app.ui.ArtistSeed
import com.velomusic.app.ui.ArtistSurfaceColors
import com.velomusic.app.ui.GlassBarStyle
import com.velomusic.app.ui.MagazineSpec
import com.velomusic.app.ui.PlayerFullBleed
import com.velomusic.app.ui.PlayerStyleSpec
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.math.abs

/**
 * v2.15.30 — the listener's captures of v2.15.29:
 *
 *  - the close video (`attachments/2027-01-01/6350-...mp4` → work/_vid_6350, frames 19..24):
 *    "애니메이션에서 일단 컨트롤 버튼은 굳이 움직이지 않아도 돼 애니메이션 닫을때를 한번 봐바
 *    위치가 중구난방이야" · "단순화를 하는게 문제가 아니라 접혔을때 가 위치까지 애니메이션이
 *    가게하면 안되는건가"
 *      -> controls never travel: the open page's own keys fade in place with the page layer
 *         and the mini player's own keys fade in place with the bar hand-over; the moving
 *         carrier keys are gone (the words stay); the card and the cover are one continuous
 *         lerp right onto the real measured resting dock rect and thumbnail square (0px error
 *         at p = 0.00); the dock only slides while opening, so the bar stays at rest on a close.
 *  - the top scrim capture (`attachments/2027-01-01/6354-...jpg`): "여기 어두운 부분 부드럽게
 *    나타나게 해줘" -> the 4B top scrim is 156dp tall with an eased 6-stop decay and still
 *    fades with WaterFlow.topScrimAlpha on open/close.
 *  - the lyrics capture (work/_vid_6350/f_04.jpg): the liked heart is pink in the page header
 *    too, and the grey rectangular band behind the singing line (the clickable's ripple) is
 *    gone - emphasis by ink / weight / scale / neighbour blur only.
 *  - the artist captures (`6357-...jpg` Taeyeon, `6362-...jpg` ILLIT): the hero photo runs
 *    from y = 0 behind the transparent app bar, the bottom-edge colour (dark edges included)
 *    becomes the page paper with luminance-chosen ink, and the point colour follows the
 *    picture's vivid hue.
 */
@RunWith(RobolectricTestRunner::class)
class V21530Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21530() {
        assertEquals("2.15.36", BuildConfig.VERSION_NAME)
        assertEquals(91, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 91"))
        assertTrue(gradle.contains("versionName = \"2.15.36\""))
        assertTrue(
            File(app, "release-notes-2.15.33.md").isFile ||
                File("release-notes-2.15.33.md").isFile ||
                File("../release-notes-2.15.33.md").isFile ||
                File("../../release-notes-2.15.33.md").isFile
        )
    }

    // ---- 1. the folded coordinates are the real resting dock / thumbnail ----------------

    private val d = 2.75f
    private val widthPx = 393f * d
    private val heightPx = 851f * d
    private val navPx = 24f * d
    private val screen = WfRect(0f, 0f, widthPx, heightPx)

    /** What MiniPlayer's onGloballyPositioned reports for its own bar and 44dp tile at rest. */
    private fun measuredDock(leftDp: Float, topDp: Float, widthDp: Float, heightDp: Float): Pair<WfRect, WfRect> {
        val dock = WfRect.of(leftDp * d, topDp * d, widthDp * d, heightDp * d)
        val tile = 44f * d
        val cover = WfRect.of(
            dock.left + 12f * d,
            dock.centerY - tile / 2f,
            tile,
            tile
        )
        return dock to cover
    }

    private val dock4B = measuredDock(14f, 744f - 64f, 365f, 64f)
    private val restDock = dock4B.first
    private val restCover = dock4B.second

    private val heroH = PlayerFullBleed.heroHeightDp(851f, 24f) * d
    private val hero = WfRect.of(0f, 0f, widthPx, heroH)
    private val classicSize = MagazineSpec.coverSize(393f, 851f) * d
    private val classic = WfRect.of(
        (widthPx - classicSize) / 2f,
        24f * d + PlayerStyleSpec.CLASSIC_COVER_TOP_DP * d,
        classicSize,
        classicSize
    )
    private val vinyl = WfRect.of(widthPx * 0.39f, heightPx * 0.36f, widthPx * 0.22f, widthPx * 0.22f)
    private val targets = listOf("full-bleed" to hero, "classic" to classic, "vinyl" to vinyl)

    private fun maxEdgeDiffPx(a: WfRect, b: WfRect): Float = maxOf(
        abs(a.left - b.left), abs(a.top - b.top), abs(a.right - b.right), abs(a.bottom - b.bottom)
    )

    @Test
    fun theFinalFrameLandsOnTheRealRestingDockAndThumbnailWithinOnePixel() {
        // The resting gate: a measurement taken at rest is kept; one taken while the dock
        // slides (expand > epsilon) never replaces it.
        val offscreenWhileSliding = WfRect.of(restDock.left, restDock.top + 400f, restDock.right, restDock.bottom + 400f)
        assertEquals(restDock, WaterFlow.restingDockRect(null, restDock, 0f))
        assertEquals(restCover, WaterFlow.restingCoverRect(null, restCover, 0f))
        assertEquals(restDock, WaterFlow.restingDockRect(restDock, offscreenWhileSliding, 0.4f))
        assertEquals(restCover, WaterFlow.restingCoverRect(restCover, offscreenWhileSliding, 0.4f))
        assertNull(WaterFlow.restingDockRect(null, offscreenWhileSliding, 0.4f))

        for ((name, target) in targets) {
            // p = 0.00: the last frame of the closing move is the folded bar / tile itself.
            val card0 = WaterFlow.foldCardRect(restDock, screen, 0f)
            val cover0 = WaterFlow.coverFlightRect(restCover, target, 0f)
            val cardErr = maxEdgeDiffPx(card0, restDock)
            val coverErr = maxEdgeDiffPx(cover0, restCover)
            assertTrue("$name card p=0 error ${cardErr}px", cardErr < 1f)
            assertTrue("$name cover p=0 error ${coverErr}px", coverErr < 1f)
            assertEquals(0f, cardErr, 0.01f)
            assertEquals(0f, coverErr, 0.01f)
            // The card's corner at the bar is the bar's own 24dp.
            assertEquals(24f, WaterFlow.containerRadiusDp(0f), 0.001f)
            // p = 1.00: the open page is the screen and the cover its landing rectangle.
            assertTrue(maxEdgeDiffPx(WaterFlow.foldCardRect(restDock, screen, 1f), screen) < 0.01f)
            assertTrue(maxEdgeDiffPx(WaterFlow.coverFlightRect(restCover, target, 1f), target) < 0.01f)
            // Out-of-range p is clamped: the fold never overshoots its resting rect.
            assertEquals(restDock, WaterFlow.foldCardRect(restDock, screen, -0.2f))
            assertEquals(restDock, WaterFlow.foldCardRect(restDock, screen, -4f))
            assertTrue(maxEdgeDiffPx(WaterFlow.foldCardRect(restDock, screen, 1.4f), screen) < 0.01f)
            assertEquals(restCover, WaterFlow.coverFlightRect(restCover, target, -0.2f))
        }

        // Any plausible measured bar (other phones, font scales): the landing is exact, not a
        // constant - it is the measured rect that the card is a lerp towards.
        val docks = listOf(
            measuredDock(14f, 700f, 365f, 64f),
            measuredDock(10f, 610f, 373f, 62f),
            measuredDock(24f, 820f, 320f, 72f)
        )
        for ((dock, tile) in docks) {
            assertEquals(0f, maxEdgeDiffPx(WaterFlow.foldCardRect(dock, screen, 0f), dock), 0.01f)
            assertEquals(0f, maxEdgeDiffPx(WaterFlow.coverFlightRect(tile, hero, 0f), tile), 0.01f)
        }
    }

    @Test
    fun theCardAndCoverMoveContinuouslyWithoutATallElongatedIntermediate() {
        // One continuous move: over a 0.002 p step no edge jumps (the card's top edge is the
        // longest edge of the move: 851dp * 0.002 = 1.7dp = 4.7px at 2.75x).
        var prevCard = WaterFlow.foldCardRect(restDock, screen, 0f)
        var prevCover = WaterFlow.coverFlightRect(restCover, hero, 0f)
        var prevCoverAspect = prevCover.width / prevCover.height
        var p = 0.002f
        while (p <= 1.0001f) {
            val card = WaterFlow.foldCardRect(restDock, screen, p)
            val cover = WaterFlow.coverFlightRect(restCover, hero, p)
            val dc = maxEdgeDiffPx(card, prevCard)
            val dv = maxEdgeDiffPx(cover, prevCover)
            assertTrue("card jumped ${dc}px at $p", dc < 5f)
            assertTrue("cover jumped ${dv}px at $p", dv < 5f)
            // Both move monotonically towards the page: no overshoot, no zigzag.
            assertTrue("card top fell at $p", card.top <= prevCard.top + 0.001f)
            assertTrue("card bottom rose at $p", card.bottom >= prevCard.bottom - 0.001f)
            assertTrue("card width shrank at $p", card.width >= prevCard.width - 0.001f)
            assertTrue("cover width shrank at $p", cover.width >= prevCover.width - 0.001f)
            assertTrue("cover rises at $p", cover.centerY <= prevCover.centerY + 0.001f)

            // The cover's aspect runs monotonically from the square tile (1.0) to the landing
            // rectangle's own aspect - it is never more elongated than the look it lands on.
            val aspect = cover.width / cover.height
            val targetAspect = hero.width / hero.height
            val lo = minOf(1f, targetAspect) - 0.001f
            val hi = maxOf(1f, targetAspect) + 0.001f
            assertTrue("cover aspect $aspect out of [$lo, $hi] at $p", aspect in lo..hi)
            assertTrue("cover aspect rose again at $p ($aspect > $prevCoverAspect)", aspect <= prevCoverAspect + 0.0005f)

            prevCard = card
            prevCover = cover
            prevCoverAspect = aspect
            p += 0.002f
        }
        // The 4B hero is the tallest landing shape: 393dp wide, heroH tall (aspect ~0.8), so
        // no intermediate frame of the cover is a sliver taller than the hero itself.
        val heroAspect = hero.width / hero.height
        assertTrue(heroAspect in 0.70f..0.90f)

        // The card itself: its height grows monotonically from the bar's 64dp to the 851dp
        // screen through the lerp - one straight move to the folded place, never sideways.
        assertEquals(64f, WaterFlow.foldCardRect(restDock, screen, 0f).height / d, 0.01f)
        assertEquals(851f, WaterFlow.foldCardRect(restDock, screen, 1f).height / d, 0.01f)
        var prevHeight = -1f
        p = 0f
        while (p <= 1.0001f) {
            val h = WaterFlow.foldCardRect(restDock, screen, p).height
            assertTrue("card height fell at $p", h >= prevHeight - 0.001f)
            prevHeight = h
            p += 0.01f
        }
    }

    // ---- 2. the dock stays at rest on close; the measurement is never polluted ------------

    @Test
    fun theDockOnlySlidesWhileOpeningAndTheMiniBarKeepsItsOwnRestingGeometry() {
        val appUi = source("ui/App.kt")
        // The slide is for the opening only: on a close the dock stays home at the exact
        // resting rect the card lands on (no translationY wrinkle in the closing coordinates).
        assertTrue(appUi.contains("val exit = if (playerOpen) WaterFlow.dockExit(playerExpand.value) else 0f"))
        assertTrue(appUi.contains("translationY = (1f - rise) * 22.dp.toPx() + exit * (size.height + 24.dp.toPx())"))
        // v2.15.33: the dock no longer draws the bar at all - a 64dp slot measures the pill's
        // resting rectangle and the real bar is the sheet's collapsed content (Mochy).
        assertFalse(appUi.contains("WaterFlow.miniBarHandover(playerExpand.value)"))
        assertTrue(appUi.contains("FlowBounds.miniCard = com.velomusic.app.ui.WaterFlow.restingDockRect("))
        assertTrue(appUi.contains(".height(64.dp)"))

        val comp = source("ui/Components.kt")
        assertTrue(comp.contains("FlowBounds.miniCard = WaterFlow.restingDockRect("))
        assertTrue(comp.contains("FlowBounds.miniCover = WaterFlow.restingDockRect("))
        val mini = comp.substringAfter("fun MiniPlayer(").substringBefore("fun MiniPlayerRow(")
        // The row only slides sideways with a swipe; no vertical offset / translation of its own.
        assertFalse("the mini row carries no vertical translation", mini.contains("translationY"))
        assertFalse("the mini row is not offset", mini.contains(".offset("))
        assertTrue(mini.contains("translationX = swipeOffset.value"))
        // The bar's own play and next keys are still its own, fixed in place (IconAction).
        val row = comp.substringAfter("fun MiniPlayerRow(")
        assertTrue(row.contains("IconAction("))
        assertTrue(row.contains("VeloIcons.Next"))

        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33: the sheet reads the resting pill measurement (its clip at p = 0) with the
        // measured fallback; the clip is the pill lerped to the screen and the cover is
        // Mochy's artRect (target = the look's resting rectangle).
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("val pill = FlowBounds.miniCard ?: WaterFlow.fallbackCard(widthPx, heightPx, d, navBottomPx)"))
        assertTrue(host.contains("MochyBottomSheet("))
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("clipShape.left = MochySheet.clipLeft(now, pill.left)"))
        assertTrue(ui.contains("MochySheet.artRect(miniLocal, target, raw, growLate)"))
        // The floating dock fade stays as v2.15.27 wrote it.
        assertEquals(1f, WaterFlow.dockAlpha(0f), 0.0001f)
        assertEquals(0f, WaterFlow.dockAlpha(0.6f), 0.0001f)
    }

    // ---- 3. controls do not travel - they fade in place -----------------------------------

    @Test
    fun controlsStayPutAndFadeInPlaceWithoutOverlapping() {
        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33: no moving carrier keys anywhere - the moving cluster is retired. The real
        // mini bar (keys included) is the sheet's collapsed content (alpha 1 - p/0.3) and the
        // page's own controls fade in with the page on ((p - 0.25) / 0.60).
        assertFalse(ui.contains("private fun MorphingMiniKey("))
        assertFalse(ui.contains("WaterFlow.carrierKeyRect(cur"))
        assertFalse(ui.contains("private fun MorphingMiniRow("))
        assertFalse(ui.contains("private fun MorphingBarKeys("))
        assertFalse(ui.contains("WaterFlow.carrierTitleRect("))
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("fun collapsedAlpha(p: Float): Float = (1f - clamp01(p) / COLLAPSED_FADE_SPAN).coerceIn(0f, 1f)"))
        assertTrue(sheet.contains("fun contentAlpha(p: Float): Float = ((clamp01(p) - CONTENT_START) / CONTENT_SPAN).coerceIn(0f, 1f)"))
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("PhoneMiniBar("))
        assertTrue(ui.contains("MiniPlayerRow("))
        assertTrue(host.contains("onPlayPause = { PlaybackManager.playPause(context) }"))

        // The open page's own five keys stay laid out in place - no flow gating, no per-key
        // alpha layer, no translation/scale of their own beyond the press spring.
        val transport = ui.substringAfter("private fun PlayerTransport(").substringBefore("private fun SideTransportKey(")
        assertFalse(transport.contains("pageKeyOwn"))
        assertFalse(transport.contains("pageTitleReveal"))
        assertFalse(transport.contains("graphicsLayer { alpha = pageKeyOwn"))
        assertFalse(transport.contains("translationX"))
        assertFalse(transport.contains("translationY"))
        assertTrue(transport.contains("VeloIcons.Shuffle"))
        assertTrue(transport.contains("VeloIcons.PreviousFill"))
        assertTrue(transport.contains("VeloIcons.NextFill"))
        assertTrue(transport.contains("VeloIcons.Repeat"))
        val classic = ui.substringAfter("private fun ClassicTransport(").substringBefore("private fun VinylCoverPage(")
        assertFalse(classic.contains("pageKeyOwn"))
        assertFalse(classic.contains("pageTitleReveal"))
        assertTrue(classic.contains("VeloIcons.Previous"))
        assertTrue(classic.contains("VeloIcons.Next"))
        // Both transports are called with no clock at all: nothing in them can read p.
        assertTrue(ui.contains("PlayerTransport(\n                                    state = state,\n                                    track = track\n                                )"))
        assertTrue(ui.contains("ClassicTransport(\n                                    state = state,\n                                    track = track\n                                )"))

        // The two fade windows never overlap: the page's keys (pageLayerAlpha, 0.55 -> 0.90)
        // and the mini bar's own keys (miniBarHandover = 1 - cardAlpha, 0 .. 0.04).
        var maxProduct = 0f
        var p = 0f
        while (p <= 1.0001f) {
            val pageKeys = WaterFlow.pageLayerAlpha(p)
            val barKeys = WaterFlow.miniBarHandover(p)
            maxProduct = maxOf(maxProduct, pageKeys * barKeys)
            p += 0.001f
        }
        assertEquals("page keys and bar keys never both visible", 0f, maxProduct, 0.0001f)
        assertEquals(1f, WaterFlow.pageLayerAlpha(1f), 0.0001f)
        assertEquals(0f, WaterFlow.pageLayerAlpha(0f), 0.0001f)
        assertEquals(1f, WaterFlow.miniBarHandover(0f), 0.0001f)
        assertEquals(0f, WaterFlow.miniBarHandover(WaterFlow.CARD_HANDOVER_FLOW), 0.0001f)

        // v2.15.33: the real bar is the sheet's collapsed content (Mochy alpha 1 - p/0.3) and
        // the page's content fades on Mochy's ((p - 0.25) / 0.60) - the two windows overlap
        // only 0.25..0.30 while the bar's row already fades out (no copied keys anywhere).
        val sheet2 = source("ui/MochySheet.kt")
        assertTrue(sheet2.contains("fun collapsedAlpha(p: Float): Float = (1f - clamp01(p) / COLLAPSED_FADE_SPAN).coerceIn(0f, 1f)"))
        assertTrue(sheet2.contains("fun contentAlpha(p: Float): Float = ((clamp01(p) - CONTENT_START) / CONTENT_SPAN).coerceIn(0f, 1f)"))
        val appUi = source("ui/App.kt")
        assertFalse("App.kt no longer cross-fades a copied bar", appUi.contains("WaterFlow.miniBarHandover(playerExpand.value)"))
        assertEquals(36f, GlassBarStyle.BLUR_RADIUS_DP, 0.001f)
        assertEquals(0.92f, GlassBarStyle.LIGHT_TINT_ALPHA, 0.001f)
    }

    // ---- 4. the top scrim has no edge -----------------------------------------------------

    @Test
    fun theTopScrimDecaysSmoothlyToZeroWithoutAnEdge() {
        val stops = PlayerFullBleed.TOP_SCRIM_STOPS
        assertTrue("multi-stop scrim", stops.size >= 5)
        assertEquals(0f, stops.first().first, 0.0001f)
        assertEquals(1f, stops.last().first, 0.0001f)
        assertEquals(PlayerFullBleed.TOP_SCRIM_ALPHA, stops.first().second, 0.0001f)
        assertTrue(stops.first().second >= 0.40f)
        assertEquals(0f, stops.last().second, 0.0001f)
        assertTrue("the scrim is tall enough to melt out", PlayerFullBleed.TOP_SCRIM_HEIGHT_DP >= 120f)

        var prevAt = -1f
        var prevAlpha = 2f
        for ((at, a) in stops) {
            assertTrue("stops rise in position", at > prevAt)
            assertTrue("stops fall in alpha at $at", a <= prevAlpha + 0.0001f)
            prevAt = at
            prevAlpha = a
        }
        // The fall is eased (quadratic tail): each equal slice of distance sheds less ink
        // than the slice before it - never a straight ramp, never a step at the end.
        val slices = (1 until stops.size).map { stops[it - 1].second - stops[it].second }
        for (i in 1 until slices.size) {
            assertTrue("slice $i (${slices[i]}) must shed less than ${slices[i - 1]}", slices[i] <= slices[i - 1] + 0.0001f)
        }
        assertTrue("the last slice is almost nothing", slices.last() < 0.02f)
        // Continuous as a function: no sample jumps, and it ends at zero at the foot.
        var prev = PlayerFullBleed.topScrimAlphaAt(0f)
        assertEquals(PlayerFullBleed.TOP_SCRIM_ALPHA, prev, 0.0001f)
        var t = 0f
        while (t <= 1.0001f) {
            val a = PlayerFullBleed.topScrimAlphaAt(t)
            assertTrue("scrim alpha rose at $t", a <= prev + 0.0001f)
            assertTrue("scrim alpha step at $t", prev - a < 0.06f)
            prev = a
            t += 0.01f
        }
        assertEquals(0f, PlayerFullBleed.topScrimAlphaAt(1f), 0.0001f)
        // The layer is still the whole scrim: white ink over the thin black veil.
        val colors = PlayerFullBleed.topScrimStops()
        assertEquals(stops.size, colors.size)
        assertTrue(colors.first().second.alpha >= 0.40f)
        assertEquals(0f, colors.last().second.alpha, 0.0001f)

        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33: the scrim is drawn ONCE, by the sheet's cover layer above the cover and the
        // page (the page header carries no second copy).
        val coverLayer = ui.substringAfter("private fun PhoneCoverLayer(").substringBefore("private fun ExpandedPlayerSheetContent(")
        assertTrue(coverLayer.contains(".height(PlayerFullBleed.TOP_SCRIM_HEIGHT_DP.dp)"))
        assertTrue(coverLayer.contains("PlayerFullBleed.topScrimStops()"))
        assertTrue(coverLayer.contains("WaterFlow.topScrimAlpha(flow.value) * (1f - headerProgress()).coerceIn(0f, 1f)"))
        val header = ui.substringAfter("private fun Player4BHeader(").substringBefore("private fun Player4BTitleRow(")
        assertFalse(header.contains("topScrimStops()"))
        // Open/close fade curve (v2.15.32: smoothstep(0.05, 0.98) over the whole move).
        assertEquals(0.05f, WaterFlow.TOP_SCRIM_START, 0.0001f)
        assertEquals(0.98f, WaterFlow.TOP_SCRIM_END, 0.0001f)
        assertEquals(0f, WaterFlow.topScrimAlpha(0.05f), 0.0001f)
        assertEquals(0.0696f, WaterFlow.topScrimAlpha(0.20f), 0.002f)
        assertEquals(0.4759f, WaterFlow.topScrimAlpha(0.50f), 0.003f)
        assertEquals(1f, WaterFlow.topScrimAlpha(1f), 0.0001f)
    }

    // ---- 5. lyrics: pink heart in the pages' header, no grey band -------------------------

    @Test
    fun thePagesHeaderHeartIsTheSamePinkAndTheLyricLineHasNoGreyBand() {
        val ui = source("ui/PlayerScreen.kt")
        // The full player's three hearts already use this pink; the pages' shared header and
        // the queue pane's header now do too when liked.
        val pink = "tint = if (favorite) Color(0xFFE0577C) else Velo.PlayerInk"
        assertTrue(Regex(Regex.escape(pink)).findAll(ui).count() >= 5)
        val header = ui.substringAfter("RoundGlassButton(\n                                if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline,").take(420)
        assertTrue("the pages' header heart wears the like pink", header.contains(pink))
        val queue = ui.substringAfter("RoundGlassButton(\n                if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline,").take(360)
        assertTrue("the queue pane's header heart wears the like pink", queue.contains(pink))

        // The singing line: no ripple / background box - only ink, weight, scale and blur.
        val lyric = ui.substringAfter("private fun LyricText(").substringBefore("private fun SyncedLyrics(")
        assertTrue(lyric.contains(".clickable(interactionSource = interaction, indication = null, onClick = onClick)"))
        assertFalse("no ripple clickable behind the active line", lyric.contains(".clickable(onClick = onClick)"))
        assertFalse("no background box behind the lyric line", lyric.contains(".background("))
        assertTrue(lyric.contains("fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Bold"))
        assertTrue(lyric.contains("color = ink.copy(alpha = if (active) 1f else alpha)"))
        assertTrue(lyric.contains(".then(if (blurRadius > 0.05f) Modifier.blur(blurRadius.dp) else Modifier)"))
        // Neighbours sit a little quieter than before so the active line reads without a box.
        assertTrue(ui.contains("distance == 1 -> 0.42f"))
        assertTrue(ui.contains("distance <= 3 -> 0.30f"))
        assertTrue(ui.contains("else -> 0.22f"))
    }

    // ---- 6. the artist page: hero from y = 0, bottom-edge colour carries the page ---------

    private fun argb(a: Int, r: Int, g: Int, b: Int) = AndroidColor.argb(a, r, g, b)

    @Test
    fun theBottomBandColourIsReadDarkEdgesIncludedAndNeverThrows() {
        // Bottom 18% of a 100-row picture starting at row (100 - 18) = 82.
        val w = 10
        val h = 100
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val c = if (y < 82) argb(255, 250, 250, 250) else argb(255, 40, 90, 210)
            for (x in 0 until w) px[y * w + x] = c
        }
        val blue = ArtistSeed.bottomColor(px, w, h)
        assertNotNull(blue)
        assertEquals(40f / 255f, blue!!.red, 0.01f)
        assertEquals(90f / 255f, blue.green, 0.01f)
        assertEquals(210f / 255f, blue.blue, 0.01f)
        assertEquals(1f, blue.alpha, 0.001f)

        // A dark edge (the ILLIT logo's black field) is kept - NOT discarded for a fallback.
        val dark = IntArray(w * h)
        for (y in 0 until h) {
            val c = if (y < 82) argb(255, 250, 250, 250) else argb(255, 8, 8, 10)
            for (x in 0 until w) dark[y * w + x] = c
        }
        val black = ArtistSeed.bottomColor(dark, w, h)
        assertNotNull("dark bottom edge is kept", black)
        assertTrue(black!!.red < 0.05f && black.green < 0.05f && black.blue < 0.05f)

        // Transparent rows are skipped; a fully transparent band answers null.
        val clear = IntArray(w * h) { argb(0, 255, 255, 255) }
        assertNull(ArtistSeed.bottomColor(clear, w, h))
        // Bad inputs answer null, never throw.
        assertNull(ArtistSeed.bottomColor(IntArray(0), 0, 0))
        assertNull(ArtistSeed.bottomColor(IntArray(4), 2, 3))
        assertNull(ArtistSeed.bottomColor(IntArray(4), Int.MAX_VALUE, 2))
        assertNull(ArtistSeed.bottomColor(IntArray(100), -4, 10))
        // Band clamps: a 0 band still reads the last row, a 2x band is the whole picture.
        val twoBand = ArtistSeed.bottomColor(px, w, h, band = 5f)
        assertNotNull(twoBand)

        // Robolectric: a software bitmap / drawable round trip gives the same bottom colour.
        val bmp = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        val bp = IntArray(400) { i ->
            val y = i / 20
            if (y < 16) AndroidColor.WHITE else AndroidColor.BLUE
        }
        bmp.setPixels(bp, 0, 20, 0, 0, 20, 20)
        val fromBitmap = ArtistSeed.edgeFromBitmap(bmp)
        assertNotNull(fromBitmap)
        assertEquals(0f, fromBitmap!!.red, 0.02f)
        assertEquals(0f, fromBitmap.green, 0.02f)
        assertEquals(1f, fromBitmap.blue, 0.02f)
        assertEquals(fromBitmap, ArtistSeed.edgeFromDrawable(BitmapDrawable(null, bmp)))

        // The v2.15.22 safety stays: null / recycled / hardware bitmaps never throw.
        assertNull(ArtistSeed.edgeFromBitmap(null))
        assertNull(ArtistSeed.edgeFromDrawable(null))
        val recycled = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        recycled.setPixels(IntArray(64) { AndroidColor.BLACK }, 0, 8, 0, 0, 8, 8)
        recycled.recycle()
        assertNull(ArtistSeed.edgeFromBitmap(recycled))
        val hardware = runCatching { Bitmap.createBitmap(8, 8, Bitmap.Config.HARDWARE) }.getOrNull()
        if (hardware != null) {
            ArtistSeed.edgeFromBitmap(hardware) // must not throw
            ArtistSeed.edgeFromDrawable(BitmapDrawable(null, hardware))
        }

        val accent = source("ui/ArtistAccent.kt")
        assertTrue(accent.contains("const val BOTTOM_BAND_FRACTION = 0.18f"))
        assertTrue(accent.contains("fun bottomColor(pixels: IntArray, width: Int, height: Int, band: Float = BOTTOM_BAND_FRACTION): Color?"))
        assertTrue(accent.contains("fun edgeFromBitmap(bitmap: Bitmap?): Color? = runCatching {"))
        assertTrue(accent.contains("fun edgeFromDrawable(drawable: Drawable?): Color? = runCatching {"))
        // The v2.15.23 guard strings are untouched.
        assertTrue(accent.contains("source.copy(Bitmap.Config.ARGB_8888, false)"))
        assertTrue(accent.contains("val soft = toSoftware(bitmap) ?: return null"))
    }

    @Test
    fun thePageSurfaceIsTheEdgeColourWithLuminanceChosenInk() {
        // Light edge (the Taeyeon pink): dark ink, sharp contrast.
        val pink = Color(0xFFF2C4C6)
        val lightSurf = ArtistField.surface(pink, themeDark = false)
        assertEquals(pink, lightSurf.background)
        assertEquals(ArtistField.DARK_INK_ON_LIGHT, lightSurf.ink)
        assertTrue("dark ink on a light edge", ArtistField.contrast(lightSurf.ink, pink) >= 4.5f)
        assertFalse(ArtistField.isDarkSurface(pink))

        // Dark edge (the ILLIT black field): the edge is kept and the ink turns light.
        for (bg in listOf(Color(0xFF000000), Color(0xFF0A0A0C), Color(0xFF14161E), Color(0xFF1E2F6E))) {
            val surf = ArtistField.surface(bg, themeDark = false)
            assertEquals("the dark edge itself is the paper", bg, surf.background)
            assertTrue("light ink on a dark edge: $bg", ArtistField.isDarkSurface(bg))
            assertEquals(ArtistField.LIGHT_INK_ON_DARK, surf.ink)
            assertTrue("contrast on $bg", ArtistField.contrast(surf.ink, bg) >= 4.5f)
        }

        // Any luminance the edge takes: the chosen ink is always the higher-contrast one.
        val samples = listOf(
            0xFF000000, 0xFF1A1A1A, 0xFF333333, 0xFF555555, 0xFF777777, 0xFF999999,
            0xFFBBBBBB, 0xFFDDDDDD, 0xFFFFFFFF, 0xFFF2C4C6, 0xFF2050D0, 0xFF10A060,
            0xFFF2C230, 0xFFFF8A2B, 0xFF8E4EC6, 0xFFE75B9A
        )
        for (argb in samples) {
            val bg = Color(argb.toInt())
            val surf = ArtistField.surface(bg, themeDark = false)
            assertEquals(bg, surf.background)
            val chosen = ArtistField.contrast(surf.ink, bg)
            val other = if (surf.ink == ArtistField.LIGHT_INK_ON_DARK) {
                ArtistField.contrast(ArtistField.DARK_INK_ON_LIGHT, bg)
            } else {
                ArtistField.contrast(ArtistField.LIGHT_INK_ON_DARK, bg)
            }
            assertTrue("the chosen ink is the sharper one on $bg", chosen >= other - 0.001f)
            assertTrue("ink contrast on $bg was $chosen", chosen >= 4.0f)
            // The muted tones are the same ink at lower alpha (same hue, still readable).
            assertEquals(surf.ink.red, surf.muted.red, 0.001f)
            assertTrue(surf.muted.alpha < surf.ink.alpha)
            assertTrue(surf.muted2.alpha < surf.muted.alpha)
            assertTrue(surf.line.alpha < surf.muted2.alpha)
        }

        // No picture yet: the theme's plain paper exactly as before.
        val plainLight = ArtistField.surface(null, false)
        assertEquals(Color(0xFFFFFFFF), plainLight.background)
        assertEquals(VelLightInk, plainLight.ink)
        val plainDark = ArtistField.surface(null, true)
        assertEquals(Color(0xFF0D0E12), plainDark.background)
        assertEquals(ArtistField.LIGHT_INK_ON_DARK, plainDark.ink)
        assertTrue(ArtistField.contrast(plainDark.ink, plainDark.background) >= 4.5f)

        // The point colour follows the picture's vivid hue (blue on the ILLIT logo) with the
        // tone picked for the surface: light accent on a dark page, deep accent on a light one.
        val seed = Color(0xFF2F7BE8)
        val accentOnDark = ArtistField.accent(seed, dark = true)
        val inkOnAccentDark = ArtistField.onAccent(seed, dark = true)
        assertTrue("light accent contrasts with the black page", ArtistField.contrast(accentOnDark, Color(0xFF000000)) >= 4.5f)
        assertTrue("ink on the accent", ArtistField.contrast(inkOnAccentDark, accentOnDark) >= 4.5f)
        val accentOnLight = ArtistField.accent(seed, dark = false)
        val inkOnAccentLight = ArtistField.onAccent(seed, dark = false)
        assertTrue("deep accent contrasts with the light page", ArtistField.contrast(accentOnLight, pink) >= 4.5f)
        assertTrue("ink on the accent", ArtistField.contrast(inkOnAccentLight, accentOnLight) >= 4.5f)
        // Blue seed keeps its hue on both pages (never the old violet).
        assertFalse(accentOnDark == Color(0xFF7C3AED))
        assertFalse(accentOnDark == accentOnLight)
    }

    private val VelLightInk = Color(0xFF111116)

    @Test
    fun theArtistHeroRunsFromTheTopAndTheSurfaceFillsTheWholePage() {
        val screen = source("ui/ArtistScreen.kt")
        // The hero is read for both its vivid seed and its bottom-edge colour through the
        // guarded seed functions (the v2.15.22 crash fix stays).
        // v2.15.31: one guarded sample pass over the loaded software bitmap (crossfade wrapper
        // unwrapped) with a loader fallback and the per-url colour cache.
        assertTrue(screen.contains("ArtistSeed.sampleFromDrawable(loaded)"))
        assertTrue(screen.contains("onSample(art, direct)"))
        assertTrue(screen.contains("ArtistSeed.sampleFromDrawable(again)"))
        assertTrue(screen.contains("ArtistSurfaceCache.get(art)"))
        assertTrue(screen.contains("val artistColors = rememberArtistField(seed, Velo.isDark)"))
        assertTrue(screen.contains("val surface = rememberArtistSurface(edge, Velo.isDark)"))
        assertTrue(screen.contains("val paper = surface.background"))
        assertTrue(screen.contains("Box(Modifier.fillMaxSize().background(paper).blockTaps())"))
        assertTrue(screen.contains("LocalArtistSurface provides surface"))
        assertTrue(screen.contains("LocalSectionSurface provides surface"))
        // Point colour picked against the surface's darkness.
        assertTrue(screen.contains("val darkSurface = ArtistField.isDarkSurface(surface.background)"))
        assertTrue(screen.contains("val accent = ArtistField.accent(seed, darkSurface)"))
        assertTrue(screen.contains("val onAccent = ArtistField.onAccent(seed, darkSurface)"))

        val hero = screen.substringAfter("private fun ArtistHero(").substringBefore("private fun ArtistVerifiedBadge(")
        // The old paper band over the top of the picture is gone: the image runs from y=0.
        assertFalse("no paper top scrim over the hero", hero.contains("0f to paper,"))
        assertFalse("no fixed 108dp paper band", hero.contains("bleed + 108.dp"))
        // The bottom melts into the page colour on a multi-stop eased curve (no edge).
        assertTrue(hero.contains("0.83f to paper.copy(alpha = 0.68f)"))
        assertTrue(hero.contains("0.91f to paper.copy(alpha = 0.88f)"))
        assertTrue(hero.contains("1.00f to paper"))
        assertTrue(hero.contains("color = pageInk()"))
        assertTrue(hero.contains("color = pageMuted()"))
        // The v2.15.17 hero geometry stays (pinned by V21517Test too).
        assertTrue(screen.contains(".height(photoHeight + bleed).clipToBounds()"))
        assertTrue(screen.contains("transformOrigin = TransformOrigin(0.5f, 0f)"))

        val bar = screen.substringAfter("private fun ArtistTopBar(").substringBefore("private fun ArtistFilledButton(")
        // The app bar floats transparent over the hero: no opaque paper top band any more,
        // only a faint veil whose alpha starts at solid = 0, and a paper background that
        // fades in once the hero has scrolled away (compact).
        assertTrue(bar.contains("val solid by animateFloatAsState(if (compact) 1f else 0f"))
        assertTrue(bar.contains(".graphicsLayer { alpha = solid }"))
        assertTrue(bar.contains(".graphicsLayer { alpha = (1f - solid).coerceIn(0f, 1f) }"))
        assertTrue(bar.contains("veil.copy(alpha = 0.26f)"))
        assertTrue(bar.contains("veil.copy(alpha = 0.03f)"))
        assertTrue(bar.contains("Color.Transparent"))
        assertTrue(bar.contains("VeloIconGlyph(VeloIcons.Back, barInk"))
        assertFalse(bar.contains("VeloIconGlyph(VeloIcons.Back, Velo.Text"))
        // The page's own sections / rows read the surface ink, not the fixed theme tokens.
        assertTrue(screen.contains("IconAction(VeloIcons.More, \"더보기\", onMore, size = 18.dp, tint = pageMuted2())"))
        assertTrue(screen.contains("color = pageMuted2()"))
        assertTrue(screen.contains("private fun pageInk(): Color = LocalArtistSurface.current?.ink ?: Velo.Text"))
        assertTrue(screen.contains("private fun pageMuted(): Color = LocalArtistSurface.current?.muted ?: Velo.Muted"))
        // Panel sheets keep their own solid surface tokens (they are not on the photo paper).
        assertTrue(screen.contains("containerColor = Velo.Surface"))
        // SectionBar on the artist page reads the provided surface ink.
        val magazine = source("ui/Magazine.kt")
        assertTrue(magazine.contains("val surf = LocalSectionSurface.current"))
        assertTrue(magazine.contains("val titleInk = surf?.ink ?: Velo.Text"))
        assertTrue(magazine.contains("val actionInk = surf?.muted ?: Velo.Muted"))
        assertTrue(magazine.contains("val quietInk = surf?.muted2 ?: Velo.Muted2"))
        // The plain fallback paper constants stay for the old tests and the no-colour page.
        assertTrue(screen.contains("ArtistPaperLight = Color(0xFFFFFFFF)"))
        assertTrue(screen.contains("ArtistPaperDark = Color(0xFF0D0E12)"))
        assertFalse(screen.contains("0xFF7C3AED"))
    }
}
