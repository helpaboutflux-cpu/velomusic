package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.ui.ArtistField
import com.velomusic.app.ui.GlassBarStyle
import com.velomusic.app.ui.MochySheet
import com.velomusic.app.ui.PageBottomScrim
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.math.abs

/**
 * v2.15.33 — the listener's brief: "도대체 왜 고치지 못하는걸까 MOCHY MUSIC코드를 그래도 사용해봐",
 * plus their follow-up on the artist page ("그냥 뜨고 뜬 뒤에 로딩이 돼도 괜찮을거같아").
 *
 * The phone player is now Mochy-Music's ONE BottomSheet (`work/mochy-ref`:
 * `ui/component/BottomSheet.kt`, `ui/player/BottomSheetPlayer.kt`, `ui/player/MorphingCover.kt`):
 * one container whose clip is the pill's rectangle lerped to the screen on ONE progress, whose
 * collapsed content is the real mini bar (`1 - p/0.3`), whose expanded content fades on
 * `(p - 0.25)/0.60`, whose pill glass is the bar's own frosted glass stretched with the clip
 * and handed to the blurred backdrop from 18% on FastOutSlowIn, whose cover grows and travels
 * on Mochy's `artRect`, and whose spring is Mochy's `spring(0.96, 80)`.
 */
@RunWith(RobolectricTestRunner::class)
class V21533Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21533() {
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

    // ---- 1. Mochy's numbers, verbatim -------------------------------------------------

    @Test
    fun theMochyConstantsAreTheSourceValues() {
        // ui/component/BottomSheet.kt L95-124
        assertEquals(0.96f, MochySheet.SPRING_DAMPING, 0.0001f)
        assertEquals(80f, MochySheet.SPRING_STIFFNESS, 0.0001f)
        assertEquals(8f, MochySheet.SWIPE_COMMIT_DP, 0.0001f)
        assertEquals(900f, MochySheet.CLOSE_FLICK_DP, 0.0001f)
        assertEquals(12f, MochySheet.CLOSE_FLICK_TRAVEL_DP, 0.0001f)
        assertEquals(300f, MochySheet.RELEASE_SPEED_DP, 0.0001f)
        assertEquals(36f, MochySheet.CLOSE_TRAVEL_DP, 0.0001f)
        assertEquals(36f, MochySheet.OPEN_TRAVEL_DP, 0.0001f)
        assertEquals(8.94f, MochySheet.SETTLE_OMEGA, 0.0001f)
        assertEquals(42f, MochySheet.MAX_SETTLE_OMEGA, 0.0001f)
        assertEquals(0.08f, MochySheet.PILL_EDGE_FADE_END, 0.0001f)
        assertEquals(0.25f, MochySheet.CONTENT_START, 0.0001f)
        assertEquals(0.60f, MochySheet.CONTENT_SPAN, 0.0001f)
        assertEquals(0.30f, MochySheet.COLLAPSED_FADE_SPAN, 0.0001f)
        assertEquals(1.10f, MochySheet.BACKDROP_SCALE_FROM, 0.0001f)
        assertEquals(1.00f, MochySheet.BACKDROP_SCALE_TO, 0.0001f)
        // ui/player/MorphingCover.kt L253-264, L1753-1763
        assertEquals(0.18f, MochySheet.BACKDROP_SOLID_AT, 0.0001f)
        assertEquals(0.19f, MochySheet.PILL_GLASS_MOUNT_BELOW, 0.0001f)
        assertEquals(0.21f, MochySheet.PILL_GLASS_UNMOUNT_ABOVE, 0.0001f)
        assertEquals(0.70f, MochySheet.LATE_GROW_FROM, 0.0001f)
        assertEquals(0.50f, MochySheet.MINI_CLUSTER_FADE_END, 0.0001f)
        assertEquals(22f, MochySheet.SQUARED_COVER_CORNER_DP, 0.0001f)

        // The spring is Mochy's own at 1.00x, scaled by the square of the listener's pace.
        assertEquals(80f, MochySheet.springStiffness(1f), 0.0001f)
        assertEquals(80f * 1.5f * 1.5f, MochySheet.springStiffness(1.5f), 0.001f)
    }

    // ---- 2. the single sheet: one clip, one progress, 0px at the bar -------------------

    private val d = 2.75f
    private val widthPx = 393f * d
    private val heightPx = 851f * d
    private val screen = WfRect(0f, 0f, widthPx, heightPx)
    /** The resting mini bar: 14dp margins, 64dp tall (10dp padding + 44dp row + 10dp padding). */
    private val pill = WfRect.of(14f * d, (744f - 64f) * d, 365f * d, 64f * d)

    private fun maxEdgeDiffPx(a: WfRect, b: WfRect): Float = maxOf(
        abs(a.left - b.left), abs(a.top - b.top), abs(a.right - b.right), abs(a.bottom - b.bottom)
    )

    @Test
    fun theSheetClipIsThePillLerpedToTheScreenWithZeroErrorAtTheBar() {
        val pillEndInset = screen.width - pill.right
        val pillCornerPx = 24f * d
        val pillTopPx = pill.top

        // The visible rectangle of Mochy's clip (box translated by pillTop * (1 - p), clipped
        // to [0, visibleHeight] from its top) is the plain lerp of the pill to the screen.
        for (p in listOf(0f, 0.001f, 0.05f, 0.1f, 0.25f, 0.5f, 0.75f, 0.9f, 0.999f, 1f)) {
            val top = MochySheet.translationY(p, pillTopPx)
            val visible = WfRect(
                left = MochySheet.clipLeft(p, pill.left),
                top = top,
                right = MochySheet.clipRight(p, pillEndInset, screen.width),
                bottom = top + MochySheet.clipHeight(p, pill.height, screen.height)
            )
            val lerp = MochySheet.sheetVisibleRect(pill, screen, p)
            assertEquals("clip left at $p", lerp.left, visible.left, 0.01f)
            assertEquals("clip top at $p", lerp.top, visible.top, 0.01f)
            assertEquals("clip right at $p", lerp.right, visible.right, 0.01f)
            assertEquals("clip bottom at $p", lerp.bottom, visible.bottom, 0.01f)
        }

        // At p = 0 every edge is the real pill's own edge: 0px error, the last frame of a
        // close and the first frame of an open are the bar itself.
        val atBar = WfRect(
            left = MochySheet.clipLeft(0f, pill.left),
            top = MochySheet.translationY(0f, pillTopPx),
            right = MochySheet.clipRight(0f, pillEndInset, screen.width),
            bottom = MochySheet.translationY(0f, pillTopPx) + MochySheet.clipHeight(0f, pill.height, screen.height)
        )
        assertEquals(0f, maxEdgeDiffPx(atBar, pill), 0.001f)
        assertEquals("corner at the bar is the bar's own", pillCornerPx, MochySheet.clipCorner(0f, pillCornerPx), 0.001f)
        assertEquals("corner opens square", 0f, MochySheet.clipCorner(1f, pillCornerPx), 0.001f)
        assertEquals("at p=1 the clip is the whole screen", 0f, maxEdgeDiffPx(
            WfRect(
                MochySheet.clipLeft(1f, pill.left),
                MochySheet.translationY(1f, pillTopPx),
                MochySheet.clipRight(1f, pillEndInset, screen.width),
                MochySheet.translationY(1f, pillTopPx) + MochySheet.clipHeight(1f, pill.height, screen.height)
            ),
            screen
        ), 0.001f)
    }

    @Test
    fun atProgressZeroThereIsNoGreyResidueAndNoJumpAnywhere() {
        // p = 0: only the real bar (collapsedContent alpha 1, its own pill glass). The sheet
        // backdrop (the old grey card) is invisible, the expanded page is invisible.
        assertEquals(1f, MochySheet.collapsedAlpha(0f), 0.0001f)
        assertEquals(0f, MochySheet.contentAlpha(0f), 0.0001f)
        assertEquals(0f, MochySheet.backdropAlpha(0f), 0.0001f)
        assertEquals("the sheet backdrop is the pill's own frosted glass at the bar", 0f, MochySheet.backdropAlpha(0.0001f), 0.0001f)
        // The backdrop takes over before the bar has finished fading: no frame where the card
        // is half-grey (both gone) - it is solid from 18% on FastOutSlowIn.
        assertEquals(1f, MochySheet.backdropAlpha(MochySheet.BACKDROP_SOLID_AT), 0.0001f)
        assertEquals(1f, MochySheet.backdropAlpha(0.5f), 0.0001f)

        // The pill glass is mounted below 0.19 and unmounted above 0.21 (Mochy hysteresis).
        assertTrue(MochySheet.pillGlassMounted(0f, false))
        assertTrue(MochySheet.pillGlassMounted(0.18f, false))
        assertTrue("held mounted in between", MochySheet.pillGlassMounted(0.20f, true))
        assertFalse("held unmounted in between", MochySheet.pillGlassMounted(0.20f, false))
        assertFalse(MochySheet.pillGlassMounted(0.22f, true))

        // No jump: stepping p by 0.001 never changes an alpha by more than the curve's own
        // slope allows (the backdrop's fast-out-slow-in at most ~0.04 per step, the content
        // and collapsed fades at most 0.002 per step).
        var prevBackdrop = MochySheet.backdropAlpha(0f)
        var prevContent = MochySheet.contentAlpha(0f)
        var prevCollapsed = MochySheet.collapsedAlpha(0f)
        var prevScale = MochySheet.backdropScale(0f)
        var p = 0.001f
        while (p <= 1.0001f) {
            val b = MochySheet.backdropAlpha(p)
            val c = MochySheet.contentAlpha(p)
            val k = MochySheet.collapsedAlpha(p)
            val s = MochySheet.backdropScale(p)
            assertTrue("backdrop step at $p: ${b - prevBackdrop}", b - prevBackdrop <= 0.045f)
            assertTrue("content step at $p", c - prevContent <= 0.0025f)
            assertTrue("collapsed step at $p", prevCollapsed - k <= 0.004f)
            assertTrue("scale step at $p", prevScale - s <= 0.0002f)
            assertTrue("backdrop never falls back at $p", b >= prevBackdrop)
            assertTrue("content never falls back at $p", c >= prevContent)
            assertTrue("collapsed never rises again at $p", k <= prevCollapsed)
            prevBackdrop = b
            prevContent = c
            prevCollapsed = k
            prevScale = s
            p += 0.001f
        }
        // The sheet's spring is Mochy's damped spring: no bounce past the ends (damping 0.96).
        assertTrue(MochySheet.SPRING_DAMPING > 0.9f && MochySheet.SPRING_DAMPING < 1f)
    }

    @Test
    fun collapsedAndExpandedContentHandOverWithNoEmptyFrame() {
        // collapsedContent = (1 - p/0.3); expandedContent = (p - 0.25)/0.60. They overlap
        // 0.25..0.30: at every p at least one of the bar's row or the page is on screen.
        assertEquals(1f - 0.25f / 0.30f, MochySheet.collapsedAlpha(0.25f), 0.0001f)
        assertEquals("the page starts at 25% (Mochy)", 0f, MochySheet.contentAlpha(0.25f), 0.0001f)
        assertTrue(MochySheet.contentAlpha(0.30f) > 0f)
        assertTrue("the bar is still there when the page starts", MochySheet.collapsedAlpha(0.25f) > 0f)
        assertEquals("the bar is gone at 30%", 0f, MochySheet.collapsedAlpha(0.30f), 0.0001f)
        assertEquals("the page is whole at 85%", 1f, MochySheet.contentAlpha(0.85f), 0.0001f)
        assertEquals(1f, MochySheet.contentAlpha(1f), 0.0001f)
        var p = 0f
        while (p <= 1.0001f) {
            val total = MochySheet.collapsedAlpha(p) + MochySheet.contentAlpha(p)
            assertTrue("no empty frame at $p (total $total)", total > 0.0f)
            p += 0.005f
        }
        // The non-pill formula Mochy also carries is kept for the record.
        assertEquals(1f, MochySheet.collapsedAlphaNonPill(0f), 0.0001f)
        assertEquals(0f, MochySheet.collapsedAlphaNonPill(0.25f), 0.0001f)

        // The mini cluster fade and the key growth (MorphingCover MiniSongInfo/MiniPlayerButton).
        assertEquals(1f, MochySheet.miniClusterAlpha(0f), 0.0001f)
        assertEquals(0f, MochySheet.miniClusterAlpha(0.5f), 0.0001f)
        assertEquals(1f, MochySheet.miniButtonScale(0f), 0.0001f)
        assertEquals(2f, MochySheet.miniButtonScale(1f), 0.0001f)
    }

    // ---- 3. the cover: Mochy's artRect (grow + travel) ----------------------------------

    @Test
    fun theCoverGrowsAndTravelsOnMochysArtRect() {
        val mini = WfRect.of(pill.left + 12f * d, (pill.height - 44f * d) / 2f, 44f * d, 44f * d)
        val full = WfRect.of(0f, 0f, widthPx, heightPx * 0.58f)

        // Edge-to-edge (4B): grow = travel = p.
        assertEquals(0f, maxEdgeDiffPx(MochySheet.artRect(mini, full, 0f, growLate = false), mini), 0.001f)
        assertEquals(0f, maxEdgeDiffPx(MochySheet.artRect(mini, full, 1f, growLate = false), full), 0.001f)
        for (p in listOf(0f, 0.1f, 0.33f, 0.5f, 0.77f, 1f)) {
            val r = MochySheet.artRect(mini, full, p, growLate = false)
            // Centre on the straight diagonal between the two centres, size lerped on p.
            assertEquals(mini.centerX + (full.centerX - mini.centerX) * p, r.centerX, 0.01f)
            assertEquals(mini.centerY + (full.centerY - mini.centerY) * p, r.centerY, 0.01f)
            assertEquals(mini.width + (full.width - mini.width) * p, r.width, 0.01f)
            assertEquals(mini.height + (full.height - mini.height) * p, r.height, 0.01f)
        }

        // Boxed looks (classic square, vinyl label): Mochy's late growth - the tile keeps its
        // size until LateGrowFrom (0.7) and grows on smoothstep after, while its middle eases
        // out on 1 - (1 - p)^2.
        assertEquals(0f, MochySheet.coverGrowth(0.5f, growLate = true), 0.0001f)
        assertEquals(0f, MochySheet.coverGrowth(0.7f, growLate = true), 0.0001f)
        assertEquals(1f, MochySheet.coverGrowth(1f, growLate = true), 0.0001f)
        assertEquals(0.5f, MochySheet.coverGrowth(0.85f, growLate = true), 0.0001f)
        assertEquals(0.75f, MochySheet.coverTravel(0.5f, growLate = true), 0.0001f)
        val mid = MochySheet.artRect(mini, full, 0.5f, growLate = true)
        assertEquals("late cover keeps the tile's size at half way", mini.width, mid.width, 0.01f)
        assertEquals("late cover's middle has already travelled 75%", mini.centerY + (full.centerY - mini.centerY) * 0.75f, mid.centerY, 0.01f)
        assertEquals(0f, maxEdgeDiffPx(MochySheet.artRect(mini, full, 1f, growLate = true), full), 0.001f)

        // Corner: lerp(ThumbnailCornerRadius, expanded, coverGrowth).
        assertEquals(10f, MochySheet.artCornerDp(0f, growLate = false, expandedRadiusDp = 0f), 0.001f)
        assertEquals(0f, MochySheet.artCornerDp(1f, growLate = false, expandedRadiusDp = 0f), 0.001f)
        assertEquals(22f, MochySheet.artCornerDp(1f, growLate = true, expandedRadiusDp = 22f), 0.001f)
        assertEquals(10f, MochySheet.artCornerDp(0.5f, growLate = true, expandedRadiusDp = 22f), 0.001f)

        // The backdrop zoom: 1.10 -> 1.00.
        assertEquals(1.10f, MochySheet.backdropScale(0f), 0.0001f)
        assertEquals(1.00f, MochySheet.backdropScale(1f), 0.0001f)

        // The page title stays hidden while the cover crosses it (Mochy artRect sampled).
        val title = WfRect.of(24f * d, heightPx * 0.62f, widthPx - 40f * d, heightPx * 0.70f)
        // Mochy's artRect lives in the sheet box's own coordinates (the page rides the same
        // box), so the 4B title block below the hero is never crossed by the cover: whole.
        assertEquals(1f, MochySheet.pageTitleReveal(0f, mini, full, title, growLate = false, gapPx = 12f * d), 0.0001f)
        assertEquals(1f, MochySheet.pageTitleReveal(1f, mini, full, title, growLate = false, gapPx = 12f * d), 0.0001f)
        assertEquals(0f, MochySheet.coverClearProgress(mini, full, title, growLate = false, gapPx = 12f * d), 0.0001f)
        // A block sitting on the tile's own place is crossed at the start and cleared as the
        // cover leaves: hidden at p = 0, whole again once it has cleared.
        // A boxed look's late cover keeps the tile's size and leaves the tile's place: a
        // block there is crossed at the start and cleared as the cover moves on.
        val square = WfRect.of(widthPx / 2f - 100f * d, 120f * d, 200f * d, 200f * d)
        val crossing = WfRect.of(mini.left, mini.top, mini.right, mini.bottom)
        val clear = MochySheet.coverClearProgress(mini, square, crossing, growLate = true, gapPx = 4f * d)
        assertTrue("the cover leaves the tile's place ($clear)", clear in 0.05f..0.95f)
        assertEquals(0f, MochySheet.pageTitleReveal(0f, mini, square, crossing, growLate = true, gapPx = 4f * d), 0.0001f)
        assertEquals(1f, MochySheet.pageTitleReveal(1f, mini, square, crossing, growLate = true, gapPx = 4f * d), 0.0001f)
    }

    // ---- 4. Mochy's drag and release rules ----------------------------------------------

    @Test
    fun theSheetFollowsTheFingerAndLetGoOnMochysRules() {
        // dragHeld: 1:1 with the finger over the sheet's own travel (expanded - collapsed = pillTop px).
        assertEquals(0.5f, MochySheet.dragProgress(0f, -322f, 644f), 0.0001f)
        assertEquals(0f, MochySheet.dragProgress(0.1f, 500f, 644f), 0.0001f)
        assertEquals(1f, MochySheet.dragProgress(0.9f, -500f, 644f), 0.0001f)

        // closes(): past the release speed the sheet goes the way the finger went.
        assertTrue(MochySheet.closesOnRelease(301f, 0f))
        assertFalse(MochySheet.closesOnRelease(-301f, 100f))
        // A slow let-go: closes once pulled more than 36dp down, opens once pulled more than 36dp up.
        assertTrue(MochySheet.closesOnRelease(100f, 37f))
        assertFalse(MochySheet.closesOnRelease(100f, 35f))
        assertTrue(MochySheet.opensOnRelease(-100f, -37f))
        assertFalse(MochySheet.opensOnRelease(-100f, -35f))
        // From the mini player, letting go decides whether it opens: a slow pull under 36dp falls back.
        assertTrue(MochySheet.closesOnReleaseFromMini(100f, -35f))
        assertFalse(MochySheet.closesOnReleaseFromMini(100f, -37f))
        assertFalse("a quick flick up opens", MochySheet.closesOnReleaseFromMini(-400f, -5f))
        assertTrue("a quick flick down closes", MochySheet.closesOnReleaseFromMini(400f, 5f))

        // release(): the critically damped settle's omega is at least SettleOmega and at most
        // MaxSettleOmega, faster for a faster finger.
        assertEquals(8.94f, MochySheet.releaseOmega(100f, 0f), 0.0001f)
        assertEquals(8.94f, MochySheet.releaseOmega(100f, 400f), 0.0001f) // 400/100 = 4 < 8.94
        assertEquals(20f, MochySheet.releaseOmega(10f, 200f), 0.0001f)
        assertEquals(42f, MochySheet.releaseOmega(1f, 400f), 0.0001f)

        // Sideways on the pill: the resistance falls to 0.2 at the half width, and a swipe
        // past a third of the width (or 50px fast) skips.
        assertEquals(1f, MochySheet.horizontalResistance(0f, 1000f), 0.0001f)
        assertEquals(0.2f, MochySheet.horizontalResistance(500f, 1000f), 0.0001f)
        assertTrue(MochySheet.shouldSkip(400f, 0f, 1000f))
        assertFalse(MochySheet.shouldSkip(40f, 1f, 1000f))
        assertTrue(MochySheet.shouldSkip(60f, 2.5f, 1000f))

        // The pill glass's box over the sheet's clip shape (Mochy's sheetShapeLayout).
        val r = MochySheet.shapeRect(0f, pill.left, screen.width - pill.right, pill.height, screen.width, screen.height)
        assertEquals(pill.left, r.left, 1.01f)
        assertEquals(screen.width - (screen.width - pill.right), r.right, 1.01f)
        assertEquals(pill.height, r.height, 1.01f)
        val r1 = MochySheet.shapeRect(1f, pill.left, screen.width - pill.right, pill.height, screen.width, screen.height)
        assertEquals(0f, r1.left, 0.01f)
        assertEquals(screen.width, r1.right, 1.01f)
        assertEquals(screen.height, r1.height, 1.01f)
    }

    // ---- 5. the wiring: ONE sheet, the real bar collapsed, the page inside --------------

    @Test
    fun thePlayerIsOneMochySheetWithTheRealBarAsItsCollapsedContent() {
        val screen = source("ui/PlayerScreen.kt")
        val appUi = source("ui/App.kt")
        val sheet = source("ui/MochySheet.kt")

        // The single container and its slots.
        assertTrue(screen.contains("MochyBottomSheet("))
        assertTrue(screen.contains("progress = animated,"))
        assertTrue(screen.contains("collapsedContent = {"))
        assertTrue(screen.contains("PhoneMiniBar("))
        assertTrue(screen.contains("MiniPlayerRow("))
        assertTrue(screen.contains("MochyPillGlass(progress = animated, pill = pill, screen = screen)"))
        assertTrue(screen.contains("ExpandedPlayerSheetContent("))
        assertTrue(screen.contains("PhoneCoverLayer("))
        assertTrue(screen.contains("background(if (playerOwnsDark) Color(0xFF0A0A0D) else Velo.Bg)"))
        assertTrue(screen.contains("AlbumBackdrop(track, palette, playing = bar.playing)"))

        // Mochy's spring drives the one progress; a drag's let-go speed is handed in.
        assertTrue(screen.contains("MochySheet.springSpec(flowSpeed)"))
        assertTrue(screen.contains("initialVelocity = v"))
        assertTrue(screen.contains("onRelease = { wantOpen, velocity ->"))
        // v2.15.37: a sideways skip on the bar goes to the TV while the TV is the output, and
        // to the phone's own player otherwise (the local path is unchanged).
        assertTrue(screen.contains("if (previous) TvConnect.prev() else TvConnect.next()"))
        assertTrue(screen.contains("} else if (previous) PlaybackManager.previous() else PlaybackManager.next()"))

        // The pill glass wears the one glass recipe (GlassBarStyle): the bar's own blur strength.
        val glass = screen.substringAfter("private fun MochyPillGlass(").substringBefore("private fun PhoneCoverLayer(")
        assertTrue(glass.contains("GlassBarStyle.BORDER_ALPHA"))
        assertTrue(glass.contains("GlassBarStyle.BORDER_WIDTH_DP.dp"))
        assertTrue(glass.contains("GlassBarStyle.BLUR_RADIUS_DP.dp"))
        assertTrue(glass.contains("fill = Velo.Glass"))

        // The old patchwork is gone from the player: no copied mini row, no copied keys, no
        // carrier words, no morphPlace.
        assertFalse(screen.contains("private fun MorphingMiniRow("))
        assertFalse(screen.contains("private fun MorphingBarKeys("))
        assertFalse(screen.contains("private fun FlyingWords("))
        assertFalse(screen.contains("private fun FlyingKeys("))
        assertFalse(screen.contains("private fun FlyingCover("))
        assertFalse(screen.contains("fun Modifier.morphPlace("))
        assertFalse(screen.contains("MorphingMiniRow("))
        assertFalse(screen.contains("MorphingBarKeys("))
        assertFalse(screen.contains("WaterFlow.barKeyRect("))
        assertFalse(screen.contains("WaterFlow.carrierTitleRect("))

        // ONE top scrim: the sheet's own layer above the cover and the page, on the same
        // progress - the header no longer carries a second copy.
        val header = screen.substringAfter("private fun Player4BHeader(").substringBefore("private fun Player4BTitleRow(")
        assertFalse("the header has no scrim of its own any more", header.contains("topScrimStops()"))
        val cover = screen.substringAfter("private fun PhoneCoverLayer(").substringBefore("private fun ExpandedPlayerSheetContent(")
        assertTrue(cover.contains("WaterFlow.topScrimAlpha(flow.value)"))
        assertTrue(cover.contains("topScrimStops()"))
        assertTrue(cover.contains("(1f - headerProgress())"))

        // The MochySheet container itself: one clipped box, one translation, one progress.
        assertTrue(sheet.contains("clipShape.left = MochySheet.clipLeft(now, pill.left)"))
        assertTrue(sheet.contains("clipShape.right = MochySheet.clipRight(now, screen.width - pill.right, screen.width)"))
        assertTrue(sheet.contains("clipShape.visibleHeight = MochySheet.clipHeight(now, pill.height, screen.height)"))
        assertTrue(sheet.contains("translationY = MochySheet.translationY(now, pillTopPx)"))
        assertTrue(sheet.contains("alpha = MochySheet.collapsedAlpha(progress.value)"))
        assertTrue(sheet.contains("alpha = MochySheet.contentAlpha(progress.value)"))
        assertTrue(sheet.contains("MochySheet.backdropScale(progress.value)"))

        // App.kt: the dock slot only measures the pill; the real bar is the sheet's.
        val dock = appUi.substringAfter("if (shellPlayer.present) {").substringBefore("Spacer(Modifier.height(9.dp))")
        assertFalse("the dock no longer draws a copy of the bar", dock.contains("LiveMiniPlayer("))
        assertTrue(dock.contains(".height(64.dp)"))
        assertTrue(dock.contains("FlowBounds.miniCard = com.velomusic.app.ui.WaterFlow.restingDockRect("))
        assertTrue(appUi.contains("onOpen = {"))
        assertTrue(appUi.contains("CompositionLocalProvider(LocalHazeState provides hazeState) {"))
    }

    // ---- 6. the artist page: v2.15.32 kept, and it opens at 0ms without waiting ----------

    @Test
    fun theArtistPageOpensAtZeroMsAndFillsInBehind() {
        // v2.15.32 regression: dark-surface muted tones, known face first, PageBottomScrim.
        assertEquals(0.80f, ArtistField.DARK_MUTED_ALPHA, 0.0001f)
        assertEquals(0.64f, ArtistField.DARK_MUTED2_ALPHA, 0.0001f)
        assertEquals(0.26f, ArtistField.DARK_LINE_ALPHA, 0.0001f)
        PageBottomScrim.resetForTest()
        try {
            val a = Any()
            PageBottomScrim.show(a, Color(0xFF3A2620))
            assertEquals(Color(0xFF3A2620), PageBottomScrim.tint)
            PageBottomScrim.hide(a)
            assertNull(PageBottomScrim.tint)
        } finally {
            PageBottomScrim.resetForTest()
        }

        val appUi = source("ui/App.kt")
        assertTrue(appUi.contains("val openArtist: (String) -> Unit = { artistName ->"))
        val helper = appUi.substringAfter("val openArtist: (String) -> Unit = { artistName ->").substringBefore("}")
        assertTrue(helper.indexOf("vm.loadArtist(artistName)") < helper.indexOf("detail = Route.Artist(artistName)"))

        // Steering (v2.15.33): "그냥 뜨고 뜬 뒤에 로딩이 돼도 괜찮을거같아" - loadArtist ALWAYS
        // publishes a Ready page synchronously on the caller's thread (name + whatever face
        // and device rows are known), never a blank UiState.Loading screen.
        val vm = source("MainViewModel.kt")
        val load = vm.substringAfter("fun loadArtist(name: String, force: Boolean = false)")
            .substringBefore("fun openArtist(name: String)")
        assertFalse("no blank Loading page for a tapped artist", load.contains("_artist.value = UiState.Loading"))
        val seedAt = load.indexOf("_artist.value = UiState.Ready(")
        val jobAt = load.indexOf("artistJob = viewModelScope.launch {")
        assertTrue("the Ready seed is published before the job starts", seedAt in 0 until jobAt)
        assertTrue(load.contains("ArtistPage(name = key, avatar = knownFace, banner = knownFace, songs = localRows)"))
        assertTrue("the loading hint flag is raised", load.contains("_artistLoading.value = true"))
        assertTrue("and cleared when the job ends", load.contains("if (artistLoadingKey == key) _artistLoading.value = false"))
        assertTrue(vm.contains("val artistLoading: StateFlow<Boolean> = _artistLoading.asStateFlow()"))
        assertTrue("an entry's pre-load is not cancelled and restarted by the screen", load.contains("if (!force && artistLoadingKey == key && artistJob?.isActive == true) return"))

        // ArtistScreen: no full-page spinner; a small skeleton below the already drawn page.
        val screen = source("ui/ArtistScreen.kt")
        assertTrue(screen.contains("val artistLoading by vm.artistLoading.collectAsStateWithLifecycle()"))
        assertTrue(screen.contains("ArtistLoadingHint()"))
        assertFalse(screen.contains("is UiState.Loading -> item(key = \"loading\") { LoadingBox() }"))
        val hint = screen.substringAfter("private fun ArtistLoadingHint(").substringBefore("internal fun artistMetaLine(")
        assertTrue(hint.contains("불러오는 중"))
        assertFalse("the skeleton does not block the page with a spinner", hint.contains("CircularProgressIndicator"))
        assertTrue("the hero and name come from the seed on the first frame", screen.contains("val rawPage = (state as? UiState.Ready)?.data"))
        assertTrue(screen.contains("val page = rawPage?.takeIf { it.name.trim().equals(name.trim(), ignoreCase = true) }"))
    }
}
