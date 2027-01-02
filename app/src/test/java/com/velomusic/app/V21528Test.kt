package com.velomusic.app

import com.velomusic.app.ui.GlassBarStyle
import com.velomusic.app.ui.MagazineSpec
import com.velomusic.app.ui.PlayerFullBleed
import com.velomusic.app.ui.PlayerStyleSpec
import com.velomusic.app.ui.MochySheet
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.28 — the listener's capture of v2.15.27 (`work/_vid_5648/f_15.jpg`, `f_39.jpg`, and the
 * 30fps frames n=144..165, n=49..64):
 *
 *  - "커버가 제목을 덮어 잘라 버림" (f_15/f_39 "...tmas Is You", f_16 "Want for Christmas Is You"
 *    and f_14 the page's own title cut by the cover's bottom edge):
 *    -> the morphing mini title is pushed ahead of the cover (clusterTitleRect: left never left
 *       of cover.right + 12dp) and the cluster exits inside 0.22 (morphExit); the open page's
 *       own title block is shown only once the cover has cleared it (pageTitleReveal).
 *       The invariant is checked on the exact functions the screen draws with: for every
 *       p = 0.00, 0.05 .. 1.00, whenever a title has alpha > 0.02 its rect shares no pixel
 *       with the cover's rect.
 *  - "오른쪽 절반이 텅 빈 어두운 갈색 박스 + 허공의 || >| 키" (f_15/f_39):
 *    -> flightFrostAlpha thins the 0.78/0.88 frost to a light veil over the blurred album wash
 *       while the card is in flight (the bar's own glass at p = 0), and the keys leave with the
 *       words.
 *  - "맨 마지막 접히는 부분(f_16 -> f_17)이 쾅/스냅" -> the closing move is an ease-out of the
 *    distance home (closeProgress = 1 - E(x)): the last tenth of the clock moves ~0 px while
 *    the first tenth moves 0.40 of the move, and the hand-over title is no longer cut.
 *  - "열릴 때 위에 어두운 부분이 부드럽게" -> topScrimAlpha = smoothstep(0.55, 1.00) and the 4B
 *    header is drawn above the flying cover so the dim fades in over the cover instead of
 *    popping on at LANDED.
 */
class V21528Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21528() {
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

    // ---- the real phone geometry: 393 x 851dp at 2.75x, 24dp navigation bar --------------

    private val d = 2.75f
    private val widthPx = 393f * d
    private val heightPx = 851f * d
    private val navPx = 24f * d
    private val gap = WaterFlow.TITLE_COVER_GAP_DP * d

    private val restCard = WaterFlow.fallbackCard(widthPx, heightPx, d, navPx)
    private val restCover = WaterFlow.fallbackCover(restCard, d)
    private val miniText = WaterFlow.miniTextRect(restCard, d)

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

    /** 4B title block: 24dp gutter, 20dp under the hero, up to the heart box (48dp + 10dp + 16dp). */
    private val title4B = WfRect.of(
        24f * d,
        heroH + PlayerFullBleed.TITLE_GAP_DP * d,
        widthPx - 24f * d - 16f * d - 10f * d - 48f * d,
        60f * d
    )

    /** Classic title row: 24dp gutter, under the handle+cover+gap, up to the three round keys. */
    private val titleClassic = WfRect.of(
        24f * d,
        24f * d + (26f + 10f + classicSize / d + 22f) * d,
        widthPx - 24f * d - 24f * d - 158f * d,
        85f * d
    )

    /** Vinyl: the 4B title row under the turntable. */
    private val titleVinyl = WfRect.of(
        24f * d,
        592f * d,
        widthPx - 24f * d - 24f * d - 58f * d,
        60f * d
    )

    private val looks = listOf(
        Triple("full-bleed", hero, title4B),
        Triple("classic", classicTarget, titleClassic),
        Triple("vinyl", vinylTarget, titleVinyl)
    )

    private val samplePs = (0..20).map { it / 20f } // 0.00, 0.05, ..., 1.00

    // ---- 1. the zero-overlap invariant ---------------------------------------------------

    @Test
    fun theTitleNeverSitsUnderTheFlyingCoverAtAnySample() {
        // v2.15.29: the title is now carried by the ONE carrier cluster (carrierTitleRect),
        // visible on its own until the page's own title takes over (carrierAlpha =
        // 1 - pageTitleReveal). Both title owners are checked against the cover at every
        // frame: whenever a title has alpha > 0.02 its rect shares no pixel with the cover.
        var carrierVisible = 0
        var pageVisible = 0
        for ((name, target, title) in looks) {
            var p = 0f
            while (p <= 1.0001f) {
                val cover = WaterFlow.coverFlightRect(restCover, target, p)
                val carrierRect = WaterFlow.carrierTitleRect(
                    miniText, title, cover, gap, WaterFlow.CARRIER_VERT_FEATHER_DP * d, p
                )
                val carrierAlpha = WaterFlow.carrierAlpha(p, restCover, target, title, gap)
                if (carrierAlpha > 0.02f) {
                    carrierVisible++
                    assertFalse(
                        "$name p=$p: carrier title (alpha $carrierAlpha) overlaps cover $cover: $carrierRect",
                        WaterFlow.rectsOverlap(cover, carrierRect)
                    )
                    // The block stays inside the screen's width too (never pushed off-screen).
                    assertTrue("$name p=$p carrier left " + carrierRect.left, carrierRect.left >= 0f)
                    assertTrue("$name p=$p carrier right " + carrierRect.right, carrierRect.right <= widthPx + 0.01f)
                }
                val pageAlpha = WaterFlow.pageLayerAlpha(p) *
                    WaterFlow.pageTitleReveal(p, restCover, target, title, gap)
                if (pageAlpha > 0.02f) {
                    pageVisible++
                    assertFalse(
                        "$name p=$p: page title (alpha $pageAlpha) overlaps cover $cover: $title",
                        WaterFlow.rectsOverlap(cover, title)
                    )
                }
                p += 0.002f
            }
        }
        // Not vacuous: the carrier title is on screen along the whole move, the page's own
        // takes over only once the cover has cleared it.
        assertTrue("carrier title shown along the move (" + carrierVisible + ")", carrierVisible >= 450)
        assertTrue("page title shown once the cover has landed (" + pageVisible + ")", pageVisible >= 10)
        assertEquals(1f, WaterFlow.carrierAlpha(0f, restCover, hero, title4B, gap), 0.0001f)
        assertEquals(0f, WaterFlow.carrierAlpha(1f, restCover, hero, title4B, gap), 0.0001f)
        assertEquals(1f, WaterFlow.pageTitleReveal(1f, restCover, hero, title4B, gap), 0.0001f)
    }

    @Test
    fun theOldUnclampedBlockReallyWouldHaveBeenSliced() {
        // The v2.15.27 defect, reproduced: a plain travelling block (carrierTextBase, no
        // clearance rule) lies under the cover while it is still visible - "...tmas Is You"
        // at f_15/f_39 - and the page's own title sits under the still-travelling cover
        // (f_14). The clearance rules are what remove both.
        var sliced = 0
        for ((name, target, title) in looks) {
            for (p in samplePs) {
                val cover = WaterFlow.coverFlightRect(restCover, target, p)
                val base = WaterFlow.carrierTextBase(miniText, title, p)
                if (WaterFlow.carrierAlpha(p, restCover, target, title, gap) > 0.02f &&
                    WaterFlow.rectsOverlap(cover, base)
                ) sliced++
                if (WaterFlow.pageLayerAlpha(p) > 0.02f && WaterFlow.rectsOverlap(cover, title)) sliced++
            }
        }
        assertTrue("the old geometry overlapped at many samples (got " + sliced + ")", sliced >= 6)
    }

    @Test
    fun theCarrierOwnsTheTitleAndKeysForTheWholeMove() {
        // v2.15.29: one carrier (title + artist, play, next) for the whole move.
        assertEquals(1f, WaterFlow.carrierAlpha(0f, restCover, hero, title4B, gap), 0.0001f)
        assertEquals(0f, WaterFlow.carrierAlpha(1f, restCover, hero, title4B, gap), 0.0001f)
        var prev = 2f
        var p = 0f
        while (p <= 1.0001f) {
            val a = WaterFlow.carrierAlpha(p, restCover, hero, title4B, gap)
            assertTrue("carrier alpha never rises at " + p, a <= prev + 0.0001f)
            prev = a
            // carrier alpha and the page's own title reveal are an exact complement: the sum
            // is 1 at every p - never a dip to zero and back.
            val sum = a + WaterFlow.pageTitleReveal(p, restCover, hero, title4B, gap) * WaterFlow.pageLayerAlpha(p)
            assertEquals("title ink sum at " + p, 1f, sum, 0.0001f)
            p += 0.01f
        }
        // At the bar the title block starts on the real row's own pixels - untouched.
        val at0 = WaterFlow.carrierTitleRect(miniText, title4B, restCover, gap, WaterFlow.CARRIER_VERT_FEATHER_DP * d, 0f)
        assertEquals(miniText.left, at0.left, 0.01f)
        assertEquals(miniText.right, at0.right, 0.01f)
        assertEquals(miniText.top, at0.top, 0.01f)
        assertEquals(miniText.bottom, at0.bottom, 0.01f)

        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33: the carrier cluster is retired - the phone player is ONE Mochy BottomSheet
        // whose collapsed content is the real mini bar (Mochy alpha 1 - p/0.3), whose page
        // fades on ((p - 0.25)/0.60) and whose ONE cover moves on Mochy's artRect. The pure
        // carrier maths stays in WaterFlow for the record (pinned above).
        assertFalse(ui.contains("WaterFlow.carrierTitleRect("))
        assertFalse(ui.contains("WaterFlow.carrierKeyRect(cur, MorphBounds.fullPlay"))
        assertFalse(ui.contains("private fun MorphingMiniRow("))
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("fun collapsedAlpha(p: Float): Float = (1f - clamp01(p) / COLLAPSED_FADE_SPAN).coerceIn(0f, 1f)"))
        assertTrue(sheet.contains("fun contentAlpha(p: Float): Float = ((clamp01(p) - CONTENT_START) / CONTENT_SPAN).coerceIn(0f, 1f)"))
        val coverLayer = ui.substringAfter("private fun PhoneCoverLayer(").substringBefore("private fun ExpandedPlayerSheetContent(")
        assertTrue(coverLayer.contains("MochySheet.artRect(miniLocal, target, raw, growLate)"))
        assertTrue(ui.contains("MochySheet.pageTitleReveal("))
    }

    // ---- 2. the page's own title waits for the cover to clear it --------------------------

    @Test
    fun thePageTitleOnlyFadesInOnceTheCoverHasClearedIt() {
        // 4B: the cover's bottom edge leaves the title block (+12dp air) at
        // (restCover.bottom - (title.top - gap)) / (restCover.bottom - hero.bottom) = 0.9669.
        val clear4B = (restCover.bottom - (title4B.top - gap)) / (restCover.bottom - hero.bottom)
        assertEquals(clear4B, WaterFlow.coverClearProgress(restCover, hero, title4B, gap), 0.002f)
        assertTrue(clear4B in 0.95f..0.98f)
        // Classic: the same bottom-edge clearance under the square cover, 0.9697.
        val clearClassic = (restCover.bottom - (titleClassic.top - gap)) / (restCover.bottom - classicTarget.bottom)
        assertEquals(clearClassic, WaterFlow.coverClearProgress(restCover, classicTarget, titleClassic, gap), 0.002f)
        // Vinyl: the label is small and high, the title clears much earlier (0.453).
        val clearVinyl = (restCover.bottom - (titleVinyl.top - gap)) / (restCover.bottom - vinylTarget.bottom)
        assertEquals(clearVinyl, WaterFlow.coverClearProgress(restCover, vinylTarget, titleVinyl, gap), 0.002f)
        assertTrue(clearVinyl < 0.6f)

        for ((name, target, title) in looks) {
            val clear = WaterFlow.coverClearProgress(restCover, target, title, gap)
            var prev = -1f
            var p = 0f
            while (p <= 1.0001f) {
                val r = WaterFlow.pageTitleReveal(p, restCover, target, title, gap)
                assertTrue("$name reveal rises at $p", r >= prev - 0.0001f)
                prev = r
                if (p < clear - 0.002f) assertEquals("$name reveal before clear at $p", 0f, r, 0.0001f)
                if (p >= clear) {
                    assertFalse("$name cover still overlaps at $p", WaterFlow.rectsOverlap(
                        WaterFlow.coverFlightRect(restCover, target, p), title
                    ))
                }
                p += 0.005f
            }
            assertEquals("$name reveal lands whole", 1f, WaterFlow.pageTitleReveal(1f, restCover, target, title, gap), 0.0001f)
            // Halfway the page title is still almost fully held back (vinyl clears earliest).
            assertTrue("$name reveal at 0.5", WaterFlow.pageTitleReveal(0.5f, restCover, target, title, gap) < 0.05f)
            if (clear > 0.9f) {
                // 4B and classic: the cover's bottom edge is still over the title at 0.9.
                assertEquals("$name reveal at 0.9", 0f, WaterFlow.pageTitleReveal(0.9f, restCover, target, title, gap), 0.0001f)
            } else {
                // vinyl: the label is small and high - the title is almost whole again at 0.9.
                assertTrue("$name reveal at 0.9", WaterFlow.pageTitleReveal(0.9f, restCover, target, title, gap) > 0.9f)
            }
        }

        // Any title block at all: the reveal is computed from the measured rectangle itself, so
        // the invariant holds for a whole grid of plausible blocks (phones, font scales).
        for (topDp in 30..90 step 6) {
            val arbitrary = WfRect.of(20f * d, topDp * 10f * d, widthPx - 120f * d, 60f * d)
            for (p in samplePs) {
                val cover = WaterFlow.coverFlightRect(restCover, hero, p)
                val alpha = WaterFlow.fullLayerAlpha(p) * WaterFlow.pageTitleReveal(p, restCover, hero, arbitrary, gap)
                if (alpha > 0.02f) assertFalse("arbitrary block at $topDp dp, p=$p", WaterFlow.rectsOverlap(cover, arbitrary))
            }
        }

        val ui = source("ui/PlayerScreen.kt")
        val row4B = ui.substringAfter("private fun Player4BTitleRow(").substringBefore("private fun Player4BDrawer(")
        assertTrue(row4B.contains("MochySheet.pageTitleReveal(f.value, from, to, r, coverGrowLate, WaterFlow.TITLE_COVER_GAP_DP * d)"))
        val classic = ui.substringAfter("private fun ClassicTitleRow(").substringBefore("private fun ClassicLikeButton(")
        assertTrue(classic.contains("MochySheet.pageTitleReveal(f.value, from, to, r, coverGrowLate, WaterFlow.TITLE_COVER_GAP_DP * d)"))
        // The 4B row, classic row and vinyl's row all hand the cover's tile and landing rect in.
        assertTrue(Regex("coverTo = coverTo").findAll(ui).count() >= 3)
        assertTrue(ui.contains("coverFrom = coverFromLocal,"))
        assertTrue(Regex("coverFrom = coverFromLocal,").findAll(ui).count() >= 1)
    }

    // ---- 3. the wash in flight, not a flat dark box ---------------------------------------

    @Test
    fun theCardShowsTheBlurredAlbumWashInFlightInsteadOfAFlatDarkBox() {
        assertEquals(0.24f, WaterFlow.FLIGHT_FROST_DARK_SHARE, 0.0001f)
        assertEquals(0.34f, WaterFlow.FLIGHT_FROST_LIGHT_SHARE, 0.0001f)
        assertEquals(0.22f, WaterFlow.FLIGHT_FROST_SETTLE, 0.0001f)
        assertEquals(0.60f, WaterFlow.BAR_GLASS_ALPHA_DARK, 0.001f)
        // At the bar: the mini player's own glass (0.60 dark, 0.92 light) - the same pixels.
        assertEquals(0.60f, WaterFlow.flightFrostAlpha(0f, true, WaterFlow.GLASS_TINT_DARK), 0.001f)
        assertEquals(0.92f, WaterFlow.flightFrostAlpha(0f, false, WaterFlow.GLASS_TINT_LIGHT), 0.001f)
        // In flight: 24% of the 0.78 dark frost / 34% of the 0.88 light one - the wash shines.
        assertEquals(0.78f * 0.24f, WaterFlow.flightFrostAlpha(0.22f, true, WaterFlow.GLASS_TINT_DARK), 0.001f)
        assertEquals(0.88f * 0.34f, WaterFlow.flightFrostAlpha(0.22f, false, WaterFlow.GLASS_TINT_LIGHT), 0.001f)
        assertEquals(WaterFlow.flightFrostAlpha(0.22f, true, WaterFlow.GLASS_TINT_DARK),
            WaterFlow.flightFrostAlpha(0.5f, true, WaterFlow.GLASS_TINT_DARK), 0.0001f)
        assertEquals(WaterFlow.flightFrostAlpha(0.22f, true, WaterFlow.GLASS_TINT_DARK),
            WaterFlow.flightFrostAlpha(1f, true, WaterFlow.GLASS_TINT_DARK), 0.0001f)
        assertTrue(
            "the flight keeps less than half of the old 0.78 frost",
            WaterFlow.flightFrostAlpha(0.5f, true, WaterFlow.GLASS_TINT_DARK) < WaterFlow.GLASS_TINT_DARK * 0.5f
        )
        for (dark in listOf(true, false)) {
            val tint = if (dark) WaterFlow.GLASS_TINT_DARK else WaterFlow.GLASS_TINT_LIGHT
            var prev = 2f
            var t = 0f
            while (t <= 1f) {
                val v = WaterFlow.flightFrostAlpha(t, dark, tint)
                assertTrue("frost rises at $t (dark=$dark)", v <= prev + 0.0001f)
                prev = v
                t += 0.01f
            }
        }
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("WaterFlow.flightFrostAlpha(animated.value, playerPalette.isDark, glassTintAlpha)"))
        assertTrue(ui.contains("WaterFlow.GLASS_TINT_DARK"))
        assertTrue(ui.contains("WaterFlow.GLASS_TINT_LIGHT"))
    }

    // ---- 4. the closing decelerates into the dock on its own balanced curve (v2.15.31) ----

    @Test
    fun theClosingDeceleratesIntoTheDock() {
        // v2.15.31: the close runs WaterFlow.CLOSE_FLOW_EASE (cubic-bezier(0.25, 0.55, 0.40, 1)),
        // a balanced decelerating fold -> closeProgress(x) = 1 - C(x).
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
        assertEquals(1f, WaterFlow.closeProgress(0f), 0.0001f)
        assertEquals(0f, WaterFlow.closeProgress(1f), 0.0001f)
        // Samples of the fold (clock fractions of the move): the card is still visibly moving
        // at 40% (p = 0.256) and the hand-over band (p < 0.005) is only the last ~10%.
        assertEquals(0.566f, WaterFlow.closeProgress(0.2f), 0.003f)
        assertEquals(0.256f, WaterFlow.closeProgress(0.4f), 0.003f)
        assertEquals(0.092f, WaterFlow.closeProgress(0.6f), 0.003f)
        assertEquals(0.0194f, WaterFlow.closeProgress(0.8f), 0.002f)
        assertEquals(0.00448f, WaterFlow.closeProgress(0.9f), 0.0015f)
        // Slow arrival: the last tenth of the clock moves only 0.0045, the first tenth 0.22.
        val firstTenth = kotlin.math.abs(WaterFlow.closeProgress(0f) - WaterFlow.closeProgress(0.1f))
        val lastTenth = kotlin.math.abs(WaterFlow.closeProgress(0.9f) - WaterFlow.closeProgress(1f))
        assertTrue("last tenth ($lastTenth) must be slower than the first ($firstTenth)", lastTenth < firstTenth)
        assertTrue(firstTenth > 0.2f)
        // The step shrinks all the way down: no late kick, no snap.
        var prevStep = Float.MAX_VALUE
        var t = 0f
        while (t <= 0.99f) {
            val step = kotlin.math.abs(WaterFlow.closeProgress(t) - WaterFlow.closeProgress(t + 0.01f))
            assertTrue("close step rose at $t: $step > $prevStep", step <= prevStep + 0.0005f)
            prevStep = step
            t += 0.01f
        }
        // Opening is the mirror: the distance covered still rises into the page (p = E(x)).
        assertEquals(0.4011f, WaterFlow.PLAYER_FLOW_EASE.transform(0.1f), 0.002f)
        assertEquals(0.96138f, WaterFlow.PLAYER_FLOW_EASE.transform(0.5f), 0.002f)

        val ui = source("ui/PlayerScreen.kt")
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        // v2.15.33: the move is Mochy's own spring (dampingRatio 0.96, stiffness 80 at 1.00x)
        // on the sheet's one progress - opening and closing are the same spring, from either
        // end, with a drag's let-go velocity handed in as initialVelocity.
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("const val SPRING_DAMPING = 0.96f"))
        assertTrue(sheet.contains("const val SPRING_STIFFNESS = 80f"))
        assertTrue(host.contains("animated.animateTo(1f, MochySheet.springSpec(flowSpeed), initialVelocity = v)"))
        assertTrue(host.contains("animated.animateTo(0f, MochySheet.springSpec(flowSpeed), initialVelocity = v)"))
        assertFalse("the fixed 420ms tween is gone from the player", host.contains("WaterFlow.CLOSE_FLOW_EASE"))
    }

    // ---- 5. the top dark band fades in over the cover (no pop at LANDED) -------------------

    @Test
    fun theTopDarkBandFadesInSoftlyOverTheCover() {
        // v2.15.29: the fade curve stays (smoothstep(0.55, 1.00)); the header's position is
        // reverted to the page layer, under the flying cover, as before v2.15.28.
        assertEquals(0.05f, WaterFlow.TOP_SCRIM_START, 0.0001f)
        assertEquals(0.98f, WaterFlow.TOP_SCRIM_END, 0.0001f)
        assertEquals(0f, WaterFlow.topScrimAlpha(0f), 0.0001f)
        assertEquals(0f, WaterFlow.topScrimAlpha(0.05f), 0.0001f)
        assertEquals(0.0696f, WaterFlow.topScrimAlpha(0.20f), 0.002f)
        assertEquals(0.4759f, WaterFlow.topScrimAlpha(0.50f), 0.003f)
        assertEquals(0.979f, WaterFlow.topScrimAlpha(0.90f), 0.003f)
        assertEquals(1f, WaterFlow.topScrimAlpha(1f), 0.0001f)

        val ui = source("ui/PlayerScreen.kt")
        val phone = ui.substringAfter("private fun PhonePlayer(").substringBefore("private fun modeOf(")
        assertTrue("the 4B header is drawn by the page layer", phone.contains("Player4BHeader(\n                flow = flow,"))
        assertTrue(phone.contains("FullBleedHero("))
        // v2.15.33: the scrim lives ONCE - in the sheet's cover layer above the cover and the
        // page, on the same progress (and * (1 - header) so an opened page takes it away).
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("overlayContent = {"))
        assertTrue(host.contains("PhoneCoverLayer("))
        val coverLayer = ui.substringAfter("private fun PhoneCoverLayer(").substringBefore("private fun ExpandedPlayerSheetContent(")
        assertTrue(coverLayer.contains("WaterFlow.topScrimAlpha(flow.value) * (1f - headerProgress()).coerceIn(0f, 1f)"))
        assertTrue(coverLayer.contains("PlayerFullBleed.topScrimStops()"))
        val header = ui.substringAfter("private fun Player4BHeader(").substringBefore("private fun Player4BTitleRow(")
        assertFalse("the page header has no second scrim any more", header.contains("topScrimStops()"))
    }

    // ---- 6. everything the earlier rounds fixed stays --------------------------------------

    @Test
    fun theEarlierFixesStayInPlace() {
        // GlassBarStyle (v2.15.27) untouched.
        assertEquals(36f, GlassBarStyle.BLUR_RADIUS_DP, 0.001f)
        assertEquals(0.8f, GlassBarStyle.BORDER_WIDTH_DP, 0.001f)
        assertEquals(0.14f, GlassBarStyle.BORDER_ALPHA, 0.001f)
        // The resting-dock gate (v2.15.25).
        assertEquals(restCard, WaterFlow.restingDockRect(restCard, WfRect(0f, heightPx, widthPx, heightPx), 0.4f))
        // One straight diagonal cover (v2.15.26) for every look.
        for ((name, target, _) in looks) {
            var p = 0f
            while (p <= 1.0001f) {
                assertTrue("$name diagonal at $p", WaterFlow.coverDiagonalErrorPx(restCover, target, p) < 0.5f)
                p += 0.05f
            }
        }
        val ui = source("ui/PlayerScreen.kt")
        val phone = ui.substringAfter("private fun PhonePlayer(").substringBefore("private fun modeOf(")
        assertEquals(2, Regex("PlayerHintPill\\(").findAll(phone).count())
        assertTrue(phone.contains("} else if (view != PhoneView.Player) {"))
        assertTrue(ui.contains("ClassicTitleRow("))
        assertTrue(ui.contains("Player4BTitleRow("))
        // The v2.15.27 windows in the middle of the move are unchanged.
        assertEquals(0.25f, WaterFlow.FULL_LAYER_START, 0.0001f)
        assertEquals(0.60f, WaterFlow.FULL_LAYER_SPAN, 0.0001f)
        assertEquals(0f, WaterFlow.fieldBackdropAlpha(0.55f), 0.0001f)
        assertEquals(1f, WaterFlow.fieldBackdropAlpha(0.94f), 0.0001f)
        assertEquals(0.94f, WaterFlow.behindScale(1f), 0.0001f)
        assertEquals(0f, WaterFlow.behindAlpha(1f), 0.0001f)
        assertEquals(420, WaterFlow.PLAYER_FLOW_MS)
        val artist = source("ui/ArtistScreen.kt")
        assertTrue(artist.contains("allowHardware = false"))
    }
}
