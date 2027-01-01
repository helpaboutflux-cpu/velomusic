package com.velomusic.app

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.TransitionDrawable
import androidx.compose.ui.graphics.Color
import com.velomusic.app.ui.ArtistField
import com.velomusic.app.ui.ArtistSample
import com.velomusic.app.ui.ArtistSeed
import com.velomusic.app.ui.ArtistSurfaceCache
import com.velomusic.app.ui.FlowBounds
import com.velomusic.app.ui.PlayerFullBleed
import com.velomusic.app.ui.MochySheet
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
import org.robolectric.RuntimeEnvironment
import java.io.File
import kotlin.math.abs

/**
 * v2.15.31 — the listener's report on v2.15.30:
 *
 *  - "열때는 괜찮은거 같은데 닫을때 접힌 플레이어의 요소 위치보다 더 가 안맞고 마지막에 페이드로
 *    바껴 한번 너가 코드를 봐바":
 *      -> the close runs its own balanced decelerating curve (CLOSE_FLOW_EASE = cubic-bezier(0.25,
 *         0.55, 0.40, 1)) so p(0.4) = 0.256 is still travelling (the old opening curve left
 *         p = 0.083 by then and sat under 0.04 for the rest of the move); the hand-over
 *         constant is 0.005 (a single end-frame crossing) instead of 0.04, so the long ghost
 *         fade is gone;
 *      -> the flying title's p = 0 rectangle is the bar's OWN measured title/artist Column
 *         (FlowBounds.miniText, onGloballyPositioned boundsInRoot with the restingDockRect gate)
 *         instead of the WaterFlow.miniTextRect estimate (0px at p = 0);
 *      -> phone and tablet bars keep separate FlowBounds slots (tabletLayout) so neither
 *         overwrites the other's card / cover / text, and the card, cover and title all run on
 *         the exact same p (coverProgress's identity indirection removed from coverFlightRect).
 *  - "색을 못불러올때거 있어" (ILLIT page: white paper below a black logo, black icons on black):
 *      -> the root cause was Coil's crossfade wrapper: onSuccess handed a CrossfadeDrawable
 *         (TransitionDrawable) whose picture layer is still alpha 0, so drawable.toBitmap()
 *         sampled an all-transparent bitmap and every colour fell back to null/white;
 *      -> ArtistSeed unwraps TransitionDrawable / LayerDrawable / DrawableWrapper to the real
 *         picture bitmap (bitmapOf), samples seed + bottom band + top band in one guarded pass,
 *         falls back to imageLoader.execute(allowHardware=false) when the drawable is still
 *         unreadable, and ArtistSurfaceCache remembers the sample per url for an instant
 *         re-entry; the top 18% band's brightness picks the bar ink (#F5F5F7 on dark, #111116
 *         on bright), switching to the paper ink once compact.
 */
@RunWith(RobolectricTestRunner::class)
class V21531Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21531() {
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

    // ---- 1. the closing curve ----------------------------------------------------------

    @Test
    fun theCloseCurveIsPhysicalPastFortyPercentAndLeavesTheFadeBandEarly() {
        // CLOSE_FLOW_EASE = cubic-bezier(0.25, 0.55, 0.40, 1); closeProgress = 1 - C(x).
        var x = 0f
        while (x <= 1.0001f) {
            assertEquals(
                "closeProgress matches 1 - CLOSE_FLOW_EASE at $x",
                1f - WaterFlow.CLOSE_FLOW_EASE.transform(x),
                WaterFlow.closeProgress(x),
                0.0001f
            )
            x += 0.02f
        }
        val samples = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 0.95f, 1f).map { it to WaterFlow.closeProgress(it) }
        println("V21531 closeProgress samples: " + samples.joinToString { (t, p) -> "t=$t p=${"%.4f".format(p)}" })
        assertEquals(1f, WaterFlow.closeProgress(0f), 0.0001f)
        assertEquals(0f, WaterFlow.closeProgress(1f), 0.0001f)

        // At 40% of the clock the card is still visibly travelling down: p in 0.15..0.35.
        val at40 = WaterFlow.closeProgress(0.4f)
        assertTrue("p(0.4) = $at40 must still be in 0.15..0.35", at40 in 0.15f..0.35f)
        assertEquals(0.256f, at40, 0.004f)
        // ... and it is still covering real distance between 0.4 and 0.5 (not stuck).
        val step45 = abs(WaterFlow.closeProgress(0.4f) - WaterFlow.closeProgress(0.5f))
        assertTrue("the card still moves between 0.4 and 0.5 ($step45)", step45 > 0.05f)

        // Monotonic, smooth, decelerating to the end (no late kick).
        var prev = 2f
        var prevStep = Float.MAX_VALUE
        var t = 0f
        while (t <= 0.99f) {
            val p = WaterFlow.closeProgress(t)
            assertTrue("closeProgress rose at $t", p <= prev + 0.0001f)
            prev = p
            val step = abs(WaterFlow.closeProgress(t) - WaterFlow.closeProgress(t + 0.01f))
            assertTrue("close step rose at $t: $step > $prevStep", step <= prevStep + 0.0005f)
            prevStep = step
            t += 0.01f
        }

        // How long the sheet sits in the fade band p < 0.005: only the tail of the move.
        fun fadeBandShare(progress: (Float) -> Float): Float {
            val n = 4000
            var inside = 0
            for (i in 0..n) if (progress(i / n.toFloat()) < WaterFlow.CARD_HANDOVER_FLOW) inside++
            return inside / (n + 1f)
        }
        val newBand = fadeBandShare { WaterFlow.closeProgress(it) }
        val oldBand = fadeBandShare { 1f - WaterFlow.PLAYER_FLOW_EASE.transform(it) }
        println("V21531 fade band (p<${WaterFlow.CARD_HANDOVER_FLOW}): new=$newBand old=$oldBand")
        assertTrue("the fade band lasts under 15% of the close ($newBand)", newBand < 0.15f)
        assertTrue("the new close leaves the fade band sooner than the old one ($newBand vs $oldBand)", newBand < oldBand * 0.5f)

        // The hand-over is a single end-frame crossing (0.005), not the old 0.04 window.
        assertEquals(0.005f, WaterFlow.CARD_HANDOVER_FLOW, 0.0001f)
        assertEquals(0f, WaterFlow.cardAlpha(0f), 0.0001f)
        assertEquals(1f, WaterFlow.cardAlpha(WaterFlow.CARD_HANDOVER_FLOW), 0.0001f)
        assertEquals(1f, WaterFlow.cardAlpha(0.04f), 0.0001f)
        assertEquals(0f, WaterFlow.miniBarHandover(WaterFlow.CARD_HANDOVER_FLOW), 0.0001f)
        assertEquals(0f, WaterFlow.miniBarHandover(0.04f), 0.0001f)
        assertTrue(WaterFlow.miniBarHandover(0.001f) > 0f)
        // Opening still uses the original crisp curve.
        assertEquals(0.4011f, WaterFlow.PLAYER_FLOW_EASE.transform(0.1f), 0.002f)
        assertEquals(0.96138f, WaterFlow.PLAYER_FLOW_EASE.transform(0.5f), 0.002f)
        assertEquals(0.94f, WaterFlow.behindScale(1f), 0.0001f)

        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33: the move is Mochy's own spring (0.96, 80) on the sheet's one progress -
        // opening and closing are the same spring, from either end.
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("const val SPRING_DAMPING = 0.96f"))
        assertTrue(sheet.contains("const val SPRING_STIFFNESS = 80f"))
        assertTrue(host.contains("animated.animateTo(1f, MochySheet.springSpec(flowSpeed), initialVelocity = v)"))
        assertTrue(host.contains("animated.animateTo(0f, MochySheet.springSpec(flowSpeed), initialVelocity = v)"))
        assertFalse("the player host uses no fixed clock", host.contains("WaterFlow.playerFlowMs("))
        assertFalse("nor the old close curve", host.contains("WaterFlow.CLOSE_FLOW_EASE"))
    }

    // ---- 2. the flying title's p = 0 is the real measured bar text, gated at rest ------

    private val d = 2.75f
    private val widthPx = 393f * d
    private val heightPx = 851f * d
    private val screen = WfRect(0f, 0f, widthPx, heightPx)
    private val dock = WfRect.of(14f * d, (744f - 64f) * d, 365f * d, 64f * d)
    private val tileSize = 44f * d
    private val restCover = WfRect.of(dock.left + 12f * d, dock.centerY - tileSize / 2f, tileSize, tileSize)
    // The bar's real title/artist Column: after the tile and its 12dp gap, ending before the keys.
    private val restText = WfRect(
        restCover.right + 12f * d,
        dock.centerY - 19f * d,
        dock.right - 12f * d - 88f * d,
        dock.centerY + 19f * d
    )

    private fun maxEdgeDiffPx(a: WfRect, b: WfRect): Float = maxOf(
        abs(a.left - b.left), abs(a.top - b.top), abs(a.right - b.right), abs(a.bottom - b.bottom)
    )

    private fun <T> withBounds(block: () -> T): T {
        FlowBounds.resetForTest()
        try {
            return block()
        } finally {
            FlowBounds.resetForTest()
        }
    }

    @Test
    fun theMiniTextIsMeasuredFromTheRealBarWithTheSameRestingGate() {
        // The resting gate: a measurement taken at rest replaces the stored text rect; one taken
        // while the dock slides (expand > epsilon) keeps the last resting one.
        assertEquals(restText, WaterFlow.restingDockRect(null, restText, 0f))
        val sliding = WfRect(restText.left, restText.top + 400f, restText.right, restText.bottom + 400f)
        assertEquals(restText, WaterFlow.restingDockRect(restText, sliding, 0.4f))
        assertEquals(restText, WaterFlow.restingDockRect(restText, sliding, 1f))
        assertNull(WaterFlow.restingDockRect(null, sliding, 0.4f))

        withBounds {
            FlowBounds.miniText = WaterFlow.restingDockRect(FlowBounds.miniText, restText, 0f)
            assertEquals(restText, FlowBounds.miniText)
            FlowBounds.miniText = WaterFlow.restingDockRect(FlowBounds.miniText, sliding, 0.4f)
            assertEquals("the sliding measurement must not replace the resting text", restText, FlowBounds.miniText)
        }

        // Source: MiniPlayer's row reports the real title/artist Column through
        // onGloballyPositioned { boundsInRoot() } and stores it gated as FlowBounds.miniText.
        val comp = source("ui/Components.kt")
        val row = comp.substringAfter("fun MiniPlayerRow(")
        assertTrue(row.contains("onTextBounds: ((WfRect) -> Unit)? = null"))
        assertTrue(row.contains(".onGloballyPositioned { coordinates ->"))
        assertTrue(row.contains("val b = coordinates.boundsInRoot()"))
        assertTrue(row.contains("onTextBounds(WfRect(b.left, b.top, b.right, b.bottom))"))
        val mini = comp.substringAfter("fun MiniPlayer(").substringBefore("fun MiniPlayerRow(")
        assertTrue(mini.contains("onTextBounds = { measured ->"))
        assertTrue(mini.contains("FlowBounds.miniText = WaterFlow.restingDockRect("))
        assertTrue(mini.contains("measured,"))
        assertTrue(mini.contains("val expand = expandProgress?.value ?: 0f"))

        // v2.15.33: the flying title (and its measured text rect) is retired with the carrier.
        // The sheet's collapsed content is the REAL bar row (MiniPlayerRow); the ONE cover
        // starts on the pill's own tile geometry (12dp inset, 44dp tile) in the sheet box.
        val ui = source("ui/PlayerScreen.kt")
        assertFalse(ui.contains("private fun MorphingMiniRow("))
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("val miniCoverLocal = WfRect.of("))
        assertTrue(host.contains("pill.left + 12f * d"))
        assertTrue(host.contains("(pill.height - 44f * d) / 2f"))
        assertTrue(ui.contains("MiniPlayerRow("))

        // p = 0: the travelling title starts on the measured bar text within 1px, for any
        // measured column (the cover is the resting tile at p = 0, the gap is 12dp).
        val fullTitle = WfRect.of(24f * d, 120f * d, widthPx - 40f * d, 70f * d)
        val gapPx = WaterFlow.TITLE_COVER_GAP_DP * d
        val feather = WaterFlow.CARRIER_VERT_FEATHER_DP * d
        val at0 = WaterFlow.carrierTitleRect(restText, fullTitle, restCover, gapPx, feather, 0f)
        val err = maxEdgeDiffPx(at0, restText)
        println("V21531 carrierTitleRect p=0 error = ${err}px")
        assertTrue("p=0 title error ${err}px must be under 1px", err < 1f)
        // And the card / cover at p = 0 are the measured resting rects themselves.
        assertEquals(0f, maxEdgeDiffPx(WaterFlow.foldCardRect(dock, screen, 0f), dock), 0.01f)
        assertEquals(0f, maxEdgeDiffPx(WaterFlow.coverFlightRect(restCover, fullTitle, 0f), restCover), 0.01f)
    }

    // ---- 3. one p for the card, the cover and the title --------------------------------

    @Test
    fun theCardTheCoverAndTheTitleAllRunOnTheSameProgressP() {
        val target = WfRect.of(0f, 0f, widthPx, PlayerFullBleed.heroHeightDp(851f, 24f) * d)
        val fullTitle = WfRect.of(24f * d, 120f * d, widthPx - 40f * d, 70f * d)
        val gapPx = WaterFlow.TITLE_COVER_GAP_DP * d
        val feather = WaterFlow.CARRIER_VERT_FEATHER_DP * d
        var p = 0f
        while (p <= 1.0001f) {
            // coverProgress is the identity and coverFlightRect is a plain lerp on the same p.
            assertEquals("coverProgress must be the identity at $p", p, WaterFlow.coverProgress(p), 0.0001f)
            val cover = WaterFlow.coverFlightRect(restCover, target, p)
            val directCover = WaterFlow.lerpRect(restCover, target, p)
            assertEquals(0f, maxEdgeDiffPx(cover, directCover), 0.001f)
            // The card runs the same p.
            val card = WaterFlow.foldCardRect(dock, screen, p)
            val directCard = WaterFlow.lerpRect(dock, screen, p)
            assertEquals(0f, maxEdgeDiffPx(card, directCard), 0.001f)
            // The title block travels on the same p (carrierTravel is a function of p alone and
            // carrierTitleRect with t = p returns the cover-cleared block for that p).
            val title = WaterFlow.carrierTitleRect(restText, fullTitle, cover, gapPx, feather, p)
            val again = WaterFlow.carrierTitleRect(restText, fullTitle, cover, gapPx, feather, p)
            assertEquals(title, again)
            // The title never overlaps the cover on the way (except the p = 0 hand-over where
            // the block starts on the bar's own pixels beside the tile).
            if (p > 0.02f) assertFalse("title overlaps the cover at $p", WaterFlow.rectsOverlap(title, cover))
            p += 0.01f
        }
        // The cover's progress is clamped like the card's; out-of-range p never overshoots.
        assertEquals(restCover, WaterFlow.coverFlightRect(restCover, target, -0.2f))
        assertEquals(0f, maxEdgeDiffPx(WaterFlow.coverFlightRect(restCover, target, 1.4f), target), 0.01f)

        val flow = source("ui/WaterFlow.kt")
        val flight = flow.substringAfter("fun coverFlightRect(").substringBefore("fun coverDiagonalErrorPx(")
        assertTrue(flight.contains("lerpRect(miniCover, target, clamp01(p))"))
        assertFalse("no separate cover clock in the flight", flight.contains("coverProgress("))
        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33: card (clip), cover (artRect) and page alpha all read the ONE progress the
        // Mochy sheet carries - no carrier, no second clock.
        assertFalse(ui.contains("WaterFlow.carrierTitleRect("))
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("MochyBottomSheet("))
        val cover = ui.substringAfter("private fun PhoneCoverLayer(").substringBefore("private fun ExpandedPlayerSheetContent(")
        assertTrue(cover.contains("val raw = flow.value"))
        assertTrue(cover.contains("MochySheet.artRect(miniLocal, target, raw, growLate)"))
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("translationY = MochySheet.translationY(now, pillTopPx)"))
        assertTrue(sheet.contains("clipShape.visibleHeight = MochySheet.clipHeight(now, pill.height, screen.height)"))
    }

    @Test
    fun phoneAndTabletBarsKeepTheirOwnFlowBoundsSlots() {
        withBounds {
            FlowBounds.tabletLayout = false
            val phoneCard = WfRect.of(14f * d, 700f * d, 365f * d, 64f * d)
            val phoneCover = WfRect.of(26f * d, 710f * d, 44f * d, 44f * d)
            val phoneText = WfRect.of(82f * d, 720f * d, 220f * d, 38f * d)
            FlowBounds.miniCard = phoneCard
            FlowBounds.miniCover = phoneCover
            FlowBounds.miniText = phoneText

            // Switch to the tablet layout and write the tablet bar (86dp tall, 58dp cover).
            FlowBounds.tabletLayout = true
            assertNull("the tablet layout never inherits the phone's rects", FlowBounds.miniCard)
            assertNull(FlowBounds.miniCover)
            assertNull(FlowBounds.miniText)
            val tabletCard = WfRect.of(0f, 900f * d, 900f * d, 86f * d)
            val tabletCover = WfRect.of(12f * d, 914f * d, 58f * d, 58f * d)
            val tabletText = WfRect.of(84f * d, 915f * d, 300f * d, 40f * d)
            FlowBounds.miniCard = tabletCard
            FlowBounds.miniCover = tabletCover
            FlowBounds.miniText = tabletText
            assertEquals(tabletCard, FlowBounds.miniCard)
            assertEquals(tabletCover, FlowBounds.miniCover)
            assertEquals(tabletText, FlowBounds.miniText)

            // Back on the phone: the phone's own measurements are untouched.
            FlowBounds.tabletLayout = false
            assertEquals("the tablet bar must not overwrite the phone card", phoneCard, FlowBounds.miniCard)
            assertEquals("the tablet bar must not overwrite the phone cover", phoneCover, FlowBounds.miniCover)
            assertEquals("the tablet bar must not overwrite the phone text", phoneText, FlowBounds.miniText)
            // ... and the tablet's own slot is still intact when the layout flips back.
            FlowBounds.tabletLayout = true
            assertEquals(tabletCard, FlowBounds.miniCard)
            assertEquals(tabletCover, FlowBounds.miniCover)
            assertEquals(tabletText, FlowBounds.miniText)
        }
        // App.kt tells FlowBounds which layout is on screen before the bars measure / the
        // player reads the rects in the same composition pass.
        val appUi = source("ui/App.kt")
        assertTrue(appUi.contains("FlowBounds.tabletLayout = tablet"))
        assertTrue("tabletLayout is set before the bars measure", appUi.indexOf("FlowBounds.tabletLayout = tablet") < appUi.indexOf("LiveMiniPlayer("))
        val flow = source("ui/WaterFlow.kt")
        assertTrue(flow.contains("var tabletLayout: Boolean = false"))
        assertTrue(flow.contains("var miniText: WfRect?"))
        assertTrue(flow.contains("if (tabletLayout) tabletCard else phoneCard"))
        assertTrue(flow.contains("if (tabletLayout) tabletText else phoneText"))
    }

    // ---- 4. the artist picture's colours: crossfade wrapper, top band, cache ------------

    private val res get() = RuntimeEnvironment.getApplication().resources

    private fun argb(r: Int, g: Int, b: Int, a: Int = 255) = AndroidColor.argb(a, r, g, b)

    /** An ILLIT-like picture: black top band with a blue logo, white middle, black bottom edge. */
    private fun illitLikeBitmap(): Bitmap {
        val w = 20
        val h = 100
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val c = when {
                y < 18 -> argb(6, 6, 8)         // top 18%: dark bar field
                y < 82 -> if (y in 40..60) argb(30, 120, 240) else argb(250, 250, 250)
                else -> argb(8, 8, 10)          // bottom 18%: dark page edge
            }
            for (x in 0 until w) px[y * w + x] = c
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, w, 0, 0, w, h)
        return bmp
    }

    /** A Taeyeon-like picture: bright pink top and bottom edges. */
    private fun brightPinkBitmap(): Bitmap {
        val w = 12
        val h = 60
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(argb(242, 196, 198))
        return bmp
    }

    @Test
    fun theTopBandColourIsReadDarkAndLightEdgesIncluded() {
        val w = 10
        val h = 100
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val c = if (y < 18) argb(10, 10, 12) else argb(240, 240, 240)
            for (x in 0 until w) px[y * w + x] = c
        }
        val top = ArtistSeed.topColor(px, w, h)
        assertNotNull("top 18% is read", top)
        assertTrue("dark top", top!!.red < 0.06f && top.green < 0.06f && top.blue < 0.06f)

        // Only the top 18% (rows 0..17): a dark row just below the band does not leak in.
        val px2 = IntArray(w * h) { i -> if (i / w < 18) argb(10, 10, 12) else argb(250, 250, 250) }
        val band = ArtistSeed.topColor(px2, w, h)
        assertNotNull(band)
        assertTrue("the band is the first 18 rows only", band!!.red < 0.06f)

        // Transparent pixels are skipped; a fully transparent band answers null.
        val clear = IntArray(w * h) { argb(255, 255, 255, 0) }
        assertNull(ArtistSeed.topColor(clear, w, h))
        // Bad inputs answer null, never throw.
        assertNull(ArtistSeed.topColor(IntArray(0), 0, 0))
        assertNull(ArtistSeed.topColor(IntArray(4), 2, 3))
        assertNull(ArtistSeed.topColor(IntArray(4), Int.MAX_VALUE, 2))
        assertNull(ArtistSeed.topColor(IntArray(100), -4, 10))
        // The bottom band is unchanged (symmetric helper).
        val bottom = ArtistSeed.bottomColor(px, w, h)
        assertNotNull(bottom)
        assertTrue("light bottom", bottom!!.red > 0.9f)
        // A custom band: 10% of the rows are all inside the dark top band.
        val half = ArtistSeed.topColor(px2, w, h, band = 0.1f)
        assertNotNull(half)
        assertTrue(half!!.red < 0.06f)
    }

    @Test
    fun theBarInkIsWhiteOnADarkTopAndDarkOnALightOneWithContrast() {
        val fallback = Color(0xFF111116)
        // The ILLIT top band: light ink #F5F5F7 over black.
        val darkTop = Color(0xFF060608)
        val darkInk = ArtistField.barInk(darkTop, fallback)
        assertEquals(ArtistField.LIGHT_INK_ON_DARK, darkInk)
        assertEquals(Color(0xFFF5F5F7), darkInk)
        assertTrue("white bar ink on dark contrast", ArtistField.contrast(darkInk, darkTop) >= 4.5f)
        assertTrue(ArtistField.isDarkSurface(darkTop))

        // The Taeyeon top band: dark ink #111116 over bright pink.
        val lightTop = Color(0xFFF2C4C6)
        val lightInk = ArtistField.barInk(lightTop, fallback)
        assertEquals(ArtistField.DARK_INK_ON_LIGHT, lightInk)
        assertEquals(Color(0xFF111116), lightInk)
        assertTrue("dark bar ink on light contrast", ArtistField.contrast(lightInk, lightTop) >= 4.5f)
        assertFalse(ArtistField.isDarkSurface(lightTop))

        // Every brightness in between: the chosen bar ink is the higher-contrast one.
        for (argb in listOf(0xFF000000, 0xFF1A1A1A, 0xFF555555, 0xFF777777, 0xFF999999, 0xFFFFFFFF, 0xFF2050D0, 0xFFF2C230)) {
            val bg = Color(argb.toInt())
            val ink = ArtistField.barInk(bg, fallback)
            assertTrue("bar ink is white or dark", ink == ArtistField.LIGHT_INK_ON_DARK || ink == ArtistField.DARK_INK_ON_LIGHT)
            // Mid grey (#777) sits near the crossing point of the two inks (~4.3): 4.0 is the floor there.
            assertTrue("bar ink contrast on $bg", ArtistField.contrast(ink, bg) >= 4.0f)
        }
        // No top sample yet: the page's own ink (fallback).
        assertEquals(fallback, ArtistField.barInk(null, fallback))

        // The ILLIT bitmap end to end: top band black -> white bar ink; bottom edge black ->
        // light body ink on a black page, both with WCAG contrast.
        val bmp = illitLikeBitmap()
        val sample = ArtistSeed.sampleFromBitmap(bmp)
        assertNotNull(sample)
        assertNotNull(sample!!.top)
        assertNotNull(sample.edge)
        assertTrue("the blue logo gives the vivid seed", sample.seed != null)
        assertEquals(ArtistField.LIGHT_INK_ON_DARK, ArtistField.barInk(sample.top, fallback))
        val surf = ArtistField.surface(sample.edge, themeDark = false)
        assertTrue("black bottom edge is the paper", surf.background.red < 0.05f && surf.background.green < 0.05f)
        assertEquals(ArtistField.LIGHT_INK_ON_DARK, surf.ink)
        assertTrue(ArtistField.contrast(surf.ink, surf.background) >= 4.5f)

        // The bright pink bitmap: dark bar ink and dark body ink.
        val pink = ArtistSeed.sampleFromBitmap(brightPinkBitmap())
        assertNotNull(pink)
        assertEquals(ArtistField.DARK_INK_ON_LIGHT, ArtistField.barInk(pink!!.top, fallback))
        assertEquals(ArtistField.DARK_INK_ON_LIGHT, ArtistField.surface(pink.edge, themeDark = false).ink)
    }

    @Test
    fun theCrossfadeWrapperIsUnwrappedToItsRealPictureLayer() {
        // v2.15.31 root cause: Coil's crossfade hands onSuccess a CrossfadeDrawable
        // (TransitionDrawable: [transparent colour, picture]) whose picture layer is still at
        // alpha 0 - drawing the wrapper produced an all-transparent bitmap, every colour read
        // null, and the page fell back to white paper / neutral ink (ILLIT).
        val bmp = illitLikeBitmap()
        val wrapper = TransitionDrawable(
            arrayOf<android.graphics.drawable.Drawable>(
                ColorDrawable(AndroidColor.TRANSPARENT),
                BitmapDrawable(res, bmp)
            )
        )
        // Not started: exactly the state onSuccess sees on the first load.
        val unwrapped = ArtistSeed.bitmapOf(wrapper)
        assertNotNull("the crossfade wrapper is unwrapped", unwrapped)
        assertEquals(bmp.width, unwrapped!!.width)
        assertEquals(bmp.height, unwrapped.height)

        val seed = ArtistSeed.fromDrawable(wrapper)
        assertNotNull("seed from the wrapper", seed)
        val edge = ArtistSeed.edgeFromDrawable(wrapper)
        assertNotNull("bottom edge from the wrapper", edge)
        assertTrue("black bottom edge kept", edge!!.red < 0.06f && edge.green < 0.06f && edge.blue < 0.06f)
        val top = ArtistSeed.topFromDrawable(wrapper)
        assertNotNull("top band from the wrapper", top)
        assertTrue("black top band kept", top!!.red < 0.06f && top.green < 0.06f && top.blue < 0.06f)

        val sample = ArtistSeed.sampleFromDrawable(wrapper)
        assertNotNull(sample)
        assertTrue("one pass gives all three colours", sample!!.hasAny)
        assertNotNull(sample.seed)
        assertNotNull(sample.edge)
        assertNotNull(sample.top)
        assertTrue(abs(sample.edge!!.red - sample.top!!.red) < 0.03f)

        // A plain BitmapDrawable still works, and the original v2.15.30 walk stays.
        val plain = ArtistSeed.sampleFromDrawable(BitmapDrawable(res, bmp))
        assertNotNull(plain)
        assertEquals(sample.edge, plain!!.edge)
        assertEquals(sample.top, plain!!.top)

        // The old toBitmap() of an unstarted wrapper drew nothing (transparent) - the sample
        // of a fully transparent bitmap has nothing to apply (and the screen falls back to the
        // loader re-extraction).
        val transparent = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        transparent.eraseColor(AndroidColor.TRANSPARENT)
        val empty = ArtistSeed.sampleFromBitmap(transparent)
        assertNotNull(empty)
        assertFalse("a transparent bitmap gives nothing", empty!!.hasAny)

        // Null / recycled / hardware bitmaps never throw (v2.15.22 safety stays).
        assertNull(ArtistSeed.bitmapOf(null))
        assertNull(ArtistSeed.sampleFromBitmap(null))
        assertNull(ArtistSeed.sampleFromDrawable(null))
        val recycled = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        recycled.recycle()
        assertNull(ArtistSeed.sampleFromBitmap(recycled))
        val hardware = runCatching { Bitmap.createBitmap(8, 8, Bitmap.Config.HARDWARE) }.getOrNull()
        if (hardware != null) {
            ArtistSeed.sampleFromBitmap(hardware)
            ArtistSeed.bitmapOf(BitmapDrawable(res, hardware))
        }

        // Source: the hero samples from the drawable, falls back to imageLoader.execute with
        // allowHardware(false), and the page caches per url + reads the cache on first frame.
        val screenSrc = source("ui/ArtistScreen.kt")
        val hero = screenSrc.substringAfter("private fun ArtistHero(").substringBefore("private fun ArtistVerifiedBadge(")
        assertTrue(hero.contains("allowHardware = false"))
        assertTrue(hero.contains("ArtistSeed.sampleFromDrawable(loaded)"))
        assertTrue(hero.contains("imageLoader.execute(req)"))
        assertTrue(hero.contains(".allowHardware(false)"))
        assertTrue(hero.contains("onSample(art, direct)"))
        assertTrue(hero.contains("sampleFromDrawable(again)"))
        assertTrue(screenSrc.contains("ArtistSurfaceCache.put(url, colors)"))
        assertTrue(screenSrc.contains("val cachedSample = remember(art) { ArtistSurfaceCache.get(art) }"))
        assertTrue(screenSrc.contains("val activeSample = if (sampledUrl != null && sampledUrl == art) sample else cachedSample"))
        assertTrue(screenSrc.contains("val seed = activeSample?.seed"))
        assertTrue(screenSrc.contains("val edge = activeSample?.edge"))
        assertTrue(screenSrc.contains("val top = activeSample?.top"))

        val accent = source("ui/ArtistAccent.kt")
        assertTrue(accent.contains("fun topColor(pixels: IntArray, width: Int, height: Int, band: Float = TOP_BAND_FRACTION): Color?"))
        assertTrue(accent.contains("const val TOP_BAND_FRACTION = 0.18f"))
        assertTrue(accent.contains("is TransitionDrawable -> bestLayerBitmap(drawable)"))
        assertTrue(accent.contains("fun sampleFromDrawable(drawable: Drawable?): ArtistSample? = runCatching {"))
        assertTrue(accent.contains("fun barInk(top: Color?, fallback: Color): Color"))
    }

    @Test
    fun theArtistSurfaceCacheRemembersEachUrlForAnInstantReentry() {
        ArtistSurfaceCache.clearForTest()
        try {
            assertEquals(0, ArtistSurfaceCache.size())
            val sample = ArtistSample(seed = Color(0xFF2F7BE8), edge = Color(0xFF08080A), top = Color(0xFF060608))
            ArtistSurfaceCache.put("https://example.com/illit.jpg", sample)
            assertEquals(sample, ArtistSurfaceCache.get("https://example.com/illit.jpg"))
            assertNull(ArtistSurfaceCache.get("https://example.com/other.jpg"))
            assertNull(ArtistSurfaceCache.get(null))
            assertNull(ArtistSurfaceCache.get(""))
            // An unreadable (empty) sample is never cached.
            ArtistSurfaceCache.put("https://example.com/empty.jpg", ArtistSample(null, null, null))
            assertNull(ArtistSurfaceCache.get("https://example.com/empty.jpg"))
            ArtistSurfaceCache.put("", sample)
            assertEquals(1, ArtistSurfaceCache.size())
            // Bounded: at most MAX urls are kept.
            for (i in 0 until ArtistSurfaceCache.MAX + 20) {
                ArtistSurfaceCache.put("https://example.com/p$i.jpg", sample)
            }
            assertTrue("cache is bounded (${ArtistSurfaceCache.size()})", ArtistSurfaceCache.size() <= ArtistSurfaceCache.MAX)
            assertNotNull("the newest entry is kept", ArtistSurfaceCache.get("https://example.com/p${ArtistSurfaceCache.MAX + 19}.jpg"))
        } finally {
            ArtistSurfaceCache.clearForTest()
        }
        assertEquals(0, ArtistSurfaceCache.size())
    }

    // ---- 5. the top bar's ink switches with the top band and the paper ------------------

    @Test
    fun theTopBarIconsAndTextFollowTheTopBandThenThePaper() {
        val screenSrc = source("ui/ArtistScreen.kt")
        val bar = screenSrc.substringAfter("private fun ArtistTopBar(").substringBefore("private fun ArtistFilledButton(")
        assertTrue(bar.contains("top: Color? = null,"))
        assertTrue(bar.contains("val topInk = ArtistField.barInk(top, pageInk())"))
        assertTrue(bar.contains("val barInk by animateColorAsState(if (compact) pageInk() else topInk, tween(220), label = \"barInk\")"))
        // Every key and label of the bar uses barInk (not the paper ink directly).
        assertTrue(bar.contains("VeloIconGlyph(VeloIcons.Back, barInk"))
        assertTrue(bar.contains("VeloIconGlyph(VeloIcons.Search, barInk"))
        assertTrue(bar.contains("VeloIconGlyph(VeloIcons.More, barInk"))
        assertFalse(bar.contains("VeloIconGlyph(VeloIcons.Back, pageInk()"))
        assertFalse(bar.contains("VeloIconGlyph(VeloIcons.Search, pageInk()"))
        assertFalse(bar.contains("VeloIconGlyph(VeloIcons.More, pageInk()"))
        assertEquals(2, Regex("color = barInk,").findAll(bar).count())
        // The veil contrasts with the ink: black behind light ink, white behind dark ink.
        assertTrue(bar.contains("val veil = if (ArtistField.luminance(barInk) > 0.5f) Color.Black else Color.White"))
        // The call site hands the top-band colour to the bar.
        assertTrue(screenSrc.contains("top = top,"))
        assertTrue(screenSrc.contains("ArtistTopBar(\n            title = artistName,"))
    }
}
