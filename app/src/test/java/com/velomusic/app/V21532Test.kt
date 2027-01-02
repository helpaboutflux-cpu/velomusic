package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.ui.ArtistField
import com.velomusic.app.ui.GlassBarStyle
import com.velomusic.app.ui.PageBottomScrim
import com.velomusic.app.ui.PlayerFullBleed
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
 * v2.15.32 — the listener's three notes on v2.15.31 (video `work/_vid_5675`, 2027-01-01):
 *
 *  1. "아티스트 페이지를 들어갈때 1초정도 딜레이가 있어" — the artist page opened on a blank
 *     white hero: loadArtist only published inside a coroutine started from the screen's
 *     LaunchedEffect, its first page had no picture, and the channel portrait the home shelf
 *     already knew (ArtistPhotos) was ignored; sampling ran on the main thread and the surface
 *     glided for 560ms. Now openArtist pre-loads synchronously, the known face seeds the hero
 *     on the first frame, sampling runs on Dispatchers.Default and the surface glides in
 *     280ms; on dark papers the muted tones (subscribers, 셔플, chips, 전체보기) are brighter
 *     (0.80 / 0.64 / 0.26) and the dock's bottom scrim + status strip wear the artist paper
 *     (no white band under the mini bar).
 *  2. "애니메이션이 끝나도 탁 한번 끊기면서 끝나잖아 ... 접힌 플레이어에 정확히 맞게" — the
 *     video showed NO keys on the folding card from p 0.55 on, then play/next popping in at
 *     the last frames; plus a rimless card whose album wash cleared only at the end. Now the
 *     folded bar's own two keys ride the card for the whole move (WaterFlow.barKeyRect /
 *     barKeyAlpha, MorphingBarKeys) landing on the real keys' pixels (0px), the card carries
 *     the bar's hairline rim and the wash recedes before the bar is reached.
 *  3. "플레이어를 펼칠때 위쪽에 흐림 효과가 아직도 부드럽게 나타나지가 않아" — topScrimAlpha
 *     was smoothstep(0.55, 1.00) inside a page layer gated by pageLayerAlpha(0.55, 0.90), all
 *     spent in ~100ms of the opening, and the dark band was UNDER the flying cover so it
 *     popped onto the hero at LANDED. Now topScrimAlpha = smoothstep(0.05, 0.98) across the
 *     whole move and the flying cover itself carries the same scrim, so the landing swaps two
 *     identical layers and nothing changes on screen.
 */
@RunWith(RobolectricTestRunner::class)
class V21532Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21532() {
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

    // ---- 1. artist page: instant entry, dark-surface contrast, no white cut -------------

    private fun over(ink: Color, bg: Color, alpha: Float): Color = Color(
        red = ink.red * alpha + bg.red * (1f - alpha),
        green = ink.green * alpha + bg.green * (1f - alpha),
        blue = ink.blue * alpha + bg.blue * (1f - alpha)
    )

    @Test
    fun theDarkArtistSurfaceGetsBrighterMutedTonesThatStayReadable() {
        assertEquals(0.64f, ArtistField.LIGHT_MUTED_ALPHA, 0.0001f)
        assertEquals(0.44f, ArtistField.LIGHT_MUTED2_ALPHA, 0.0001f)
        assertEquals(0.14f, ArtistField.LIGHT_LINE_ALPHA, 0.0001f)
        assertEquals(0.80f, ArtistField.DARK_MUTED_ALPHA, 0.0001f)
        assertEquals(0.64f, ArtistField.DARK_MUTED2_ALPHA, 0.0001f)
        assertEquals(0.26f, ArtistField.DARK_LINE_ALPHA, 0.0001f)

        // Light paper keeps exactly the old tones.
        val pink = Color(0xFFF2C4C6)
        val light = ArtistField.surface(pink, themeDark = false)
        assertEquals(0.64f, light.muted.alpha, 0.003f)
        assertEquals(0.44f, light.muted2.alpha, 0.003f)
        assertEquals(0.14f, light.line.alpha, 0.003f)

        // Dark papers (the Alan Walker charcoal / brown edge, the ILLIT black field): the
        // muted ink, the muted2 ink (inactive keys, 셔플 on a short catalogue) and the line
        // all stay above WCAG 4.5:1 against the paper.
        for (bg in listOf(Color(0xFF000000), Color(0xFF14161E), Color(0xFF1B1A1D), Color(0xFF3A2620))) {
            val s = ArtistField.surface(bg, themeDark = false)
            assertTrue(ArtistField.isDarkSurface(bg))
            assertEquals(0.80f, s.muted.alpha, 0.003f)
            assertEquals(0.64f, s.muted2.alpha, 0.003f)
            assertEquals(0.26f, s.line.alpha, 0.003f)
            val cMuted = ArtistField.contrast(over(s.ink, s.background, s.muted.alpha), bg)
            val cMuted2 = ArtistField.contrast(over(s.ink, s.background, s.muted2.alpha), bg)
            assertTrue("muted contrast on $bg was $cMuted", cMuted >= 4.5f)
            assertTrue("muted2 contrast on $bg was $cMuted2", cMuted2 >= 4.5f)
            assertTrue(s.muted2.alpha < s.muted.alpha && s.line.alpha < s.muted2.alpha)
        }
    }

    @Test
    fun theArtistPageIsSeededBeforeItIsDrawnAndSamplesOffTheMainThread() {
        // App.kt: every way into an artist page pre-loads it before the route changes.
        val appUi = source("ui/App.kt")
        assertTrue(appUi.contains("val openArtist: (String) -> Unit = { artistName ->"))
        val helper = appUi.substringAfter("val openArtist: (String) -> Unit = { artistName ->").substringBefore("}")
        assertTrue("loadArtist is called before the route", helper.indexOf("vm.loadArtist(artistName)") < helper.indexOf("detail = Route.Artist(artistName)"))
        assertTrue(appUi.contains("onOpenArtist = openArtist"))
        assertFalse("no artist navigation bypasses the pre-load", appUi.contains("detail = Route.Artist(name)"))
        assertFalse(appUi.contains("detail = Route.Artist(other)"))

        // MainViewModel: the first frame is published synchronously, before the job starts.
        val vm = source("MainViewModel.kt")
        val load = vm.substringAfter("fun loadArtist(name: String, force: Boolean = false)")
            .substringBefore("fun openArtist(name: String)")
        val seedAt = load.indexOf("val knownFace = com.velomusic.app.data.ArtistPhotos.get(key)")
        val publishAt = load.indexOf("_artist.value = UiState.Ready(")
        val jobAt = load.indexOf("artistJob = viewModelScope.launch {")
        assertTrue("known face is read before the job", seedAt in 0 until jobAt)
        assertTrue("the seeded page is published before the job", publishAt in 0 until jobAt)
        assertTrue("the seed carries the artist page with the known face", load.contains("ArtistPage(name = key, avatar = knownFace, banner = knownFace, songs = localRows)"))
        assertTrue(vm.contains("artistJob?.cancel()\n        artistLoadingKey = key"))

        // ArtistScreen: the seed is used on the first frame, a stale other-artist page ignored.
        val screen = source("ui/ArtistScreen.kt")
        assertTrue(screen.contains("val rawPage = (state as? UiState.Ready)?.data"))
        assertTrue(screen.contains("val page = rawPage?.takeIf { it.name.trim().equals(name.trim(), ignoreCase = true) }"))
        assertTrue(screen.contains("val knownFace = photos[ArtistPhotos.key(artistName)] ?: photos[ArtistPhotos.key(name)]"))
        assertTrue(screen.contains("val art = page?.banner ?: knownFace ?: page?.avatar"))

        // Sampling is off the main thread (Default) - no synchronous sampling in onSuccess,
        // and the cache still serves a revisited url from the first frame.
        val hero = screen.substringAfter("private fun ArtistHero(").substringBefore("private fun ArtistVerifiedBadge(")
        assertFalse(
            "no synchronous sample on the frame",
            hero.contains("val direct = ArtistSeed.sampleFromDrawable(state.result.drawable)")
        )
        assertTrue(hero.contains("val loaded = state.result.drawable"))
        assertTrue(hero.contains("scope.launch {"))
        assertTrue(hero.contains("withContext(Dispatchers.Default) {"))
        assertTrue(hero.contains("ArtistSeed.sampleFromDrawable(loaded)"))
        assertTrue(hero.contains("withContext(Dispatchers.IO) {"))
        assertTrue(hero.contains("ArtistSeed.sampleFromDrawable(again)"))
        assertTrue(screen.contains("val cachedSample = remember(art) { ArtistSurfaceCache.get(art) }"))

        // 280ms surface glide.
        val accent = source("ui/ArtistAccent.kt")
        val surface = accent.substringAfter("fun rememberArtistSurface(").substringBefore("fun rememberArtistField(")
        assertTrue(surface.contains("tween(280, easing = ease)"))
        assertFalse(surface.contains("tween(560"))
    }

    @Test
    fun theDockScrimAndStatusStripWearTheArtistPaper() {
        PageBottomScrim.resetForTest()
        try {
            assertNull(PageBottomScrim.tint)
            val a = Any()
            val b = Any()
            PageBottomScrim.show(a, Color(0xFF3A2620))
            assertEquals(Color(0xFF3A2620), PageBottomScrim.tint)
            // Another page may take over...
            PageBottomScrim.show(b, Color(0xFFFFFFFF))
            assertEquals(Color(0xFFFFFFFF), PageBottomScrim.tint)
            // ...and the earlier page leaving must not clear the newer one's paper.
            PageBottomScrim.hide(a)
            assertEquals(Color(0xFFFFFFFF), PageBottomScrim.tint)
            PageBottomScrim.hide(b)
            assertNull(PageBottomScrim.tint)
        } finally {
            PageBottomScrim.resetForTest()
        }

        val appUi = source("ui/App.kt")
        val scrim = appUi.substringAfter("private fun BottomNavScrim(").substringBefore("private fun FloatingNavBar(")
        // v2.15.37: the dock reads the artist paper through the shell's route (visibleTo),
        // not straight from the screen that is still composed through its exit, and the
        // colour glides to the canvas over the exit's own 200ms instead of snapping.
        assertTrue(scrim.contains("animateColorAsState("))
        assertTrue(scrim.contains("targetValue = tint ?: Velo.Bg"))
        assertTrue(appUi.contains("tint = PageBottomScrim.visibleTo(detail is Route.Artist)"))

        val screen = source("ui/ArtistScreen.kt")
        assertTrue(screen.contains("PageBottomScrim.show(scrimOwner, paper)"))
        assertTrue(screen.contains("PageBottomScrim.hide(scrimOwner)"))
        assertTrue("the status-bar strip wears the page paper", screen.contains(".offset(y = -statusBleed)"))
        assertTrue(screen.contains(".background(paper)"))
    }

    // ---- 2. the folded bar's own keys ride the card the whole way -----------------------

    private val d = 2.75f
    private val widthPx = 393f * d
    private val heightPx = 851f * d
    private val screen = WfRect(0f, 0f, widthPx, heightPx)
    // The resting mini bar: 14dp margins, 64dp tall (10dp padding + 44dp row + 10dp padding).
    private val dock = WfRect.of(14f * d, (744f - 64f) * d, 365f * d, 64f * d)

    private fun maxEdgeDiffPx(a: WfRect, b: WfRect): Float = maxOf(
        abs(a.left - b.left), abs(a.top - b.top), abs(a.right - b.right), abs(a.bottom - b.bottom)
    )

    @Test
    fun theBarKeysRideTheCardAndLandExactlyOnTheRealKeys() {
        // At rest the card is the bar: the two keys are MiniPlayerRow's own IconAction boxes
        // (40dp box, 12dp padding, next box then play box, centred vertically).
        val play = WaterFlow.barKeyRect(dock, d, next = false)
        val next = WaterFlow.barKeyRect(dock, d, next = true)
        assertEquals(40f * d, play.width, 0.01f)
        assertEquals(40f * d, play.height, 0.01f)
        assertEquals(40f * d, next.width, 0.01f)
        assertEquals(dock.right - 72f * d, play.centerX, 0.01f)
        assertEquals(dock.right - 32f * d, next.centerX, 0.01f)
        assertEquals("the keys sit on the bar's centre line at rest", dock.centerY, play.centerY, 0.01f)
        assertEquals(dock.centerY, next.centerY, 0.01f)
        assertEquals("play and next boxes touch (no gap)", 0f, next.left - play.right, 0.01f)
        assertEquals("the next box ends 12dp in from the bar's right edge", dock.right - 12f * d, next.right, 0.01f)
        assertEquals("the key row is 10dp above the bar's foot + half the row", dock.bottom - 32f * d, play.centerY, 0.01f)

        // Across the move every key box stays wholly inside the card and 0px on the real bar
        // when the card reaches it.
        for (p in listOf(0f, 0.01f, 0.25f, 0.55f, 0.9f)) {
            val card = WaterFlow.foldCardRect(dock, screen, p)
            for (nextKey in listOf(false, true)) {
                val r = WaterFlow.barKeyRect(card, d, nextKey)
                assertTrue("key inside the card at $p", r.left >= card.left - 0.01f && r.right <= card.right + 0.01f)
                assertTrue("key inside the card foot at $p", r.top >= card.top - 0.01f && r.bottom <= card.bottom + 0.01f)
            }
        }
        assertEquals(
            "at p = 0 the carrier key is the bar's key to the pixel",
            0f, maxEdgeDiffPx(WaterFlow.barKeyRect(WaterFlow.foldCardRect(dock, screen, 0f), d, false), play), 0.01f
        )
        assertEquals(0f, maxEdgeDiffPx(WaterFlow.barKeyRect(WaterFlow.foldCardRect(dock, screen, 0f), d, true), next), 0.01f)
    }

    @Test
    fun theBarKeyLayerIsTheExactComplementOfThePageKeysWithNoDip() {
        // alpha = cardAlpha * (1 - pageLayerAlpha): every p has exactly one set of keys
        // (1.0 of ink) - the old gap p 0.55..0.005 had none.
        assertEquals(1f, WaterFlow.barKeyAlpha(0.005f), 0.0001f)
        assertEquals(1f, WaterFlow.barKeyAlpha(0.55f), 0.0001f)
        assertEquals(0f, WaterFlow.barKeyAlpha(0.90f), 0.0001f)
        assertEquals(0f, WaterFlow.barKeyAlpha(1f), 0.0001f)
        assertEquals(0f, WaterFlow.barKeyAlpha(0f), 0.0001f)
        var p = 0.005f
        while (p <= 0.9999f) {
            val card = WaterFlow.cardAlpha(p)
            val pageKeys = WaterFlow.pageLayerAlpha(p) * card
            val barKeys = WaterFlow.barKeyAlpha(p)
            val total = pageKeys + barKeys
            assertTrue("keys ink never dips at $p ($total)", total >= 0.999f)
            assertTrue("keys ink never doubles at $p ($total)", total <= 1.001f)
            p += 0.005f
        }
        // The real bar's keys hand over on the card's own complement (miniBarHandover).
        assertEquals(1f, WaterFlow.miniBarHandover(0f), 0.0001f)
        assertEquals(0f, WaterFlow.miniBarHandover(WaterFlow.CARD_HANDOVER_FLOW), 0.0001f)
    }

    @Test
    fun theCardCarriesTheBarKeysRimAndLosesTheWashBeforeLanding() {
        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33: the copied key layer is retired. The real mini bar IS the sheet's
        // collapsed content (its keys included, alpha 1 - p/0.3), so at p = 0 the keys are
        // the bar's own pixels and there is nothing to pop in or fade over.
        assertFalse(ui.contains("private fun MorphingBarKeys("))
        assertFalse(ui.contains("WaterFlow.barKeyRect("))
        assertFalse(ui.contains("WaterFlow.barKeyAlpha(flow.value)"))
        assertFalse(ui.contains("WaterFlow.foldCardRect(card, screen, flow.value)"))
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("collapsedContent = {"))
        assertTrue(host.contains("PhoneMiniBar("))
        val bar = host.substringAfter("private fun PhoneMiniBar(").let { ui.substringAfter("private fun PhoneMiniBar(") }
        assertTrue(bar.contains("MiniPlayerRow("))
        assertTrue(bar.contains("onPlayPause = onPlayPause"))
        // The pill's own glass surface (Mochy SheetPillGlass) - the bar's hairline rim and
        // frosted blur at its own strength (GlassBarStyle), stretched with the clip shape.
        assertTrue(ui.contains("private fun MochyPillGlass("))
        assertTrue(ui.contains("GlassBarStyle.BORDER_ALPHA"))
        assertTrue(ui.contains("GlassBarStyle.BORDER_WIDTH_DP.dp"))
        assertTrue(ui.contains("GlassBarStyle.BLUR_RADIUS_DP.dp"))
        assertTrue(ui.contains("shape = cornerShape"))

        // The album wash recedes before the bar is reached: 0 at the bar, 0 through 0.04,
        // nearly gone by 0.05, full from 0.18 on.
        assertEquals(0f, WaterFlow.backdropAlpha(0f), 0.0001f)
        assertEquals(0f, WaterFlow.backdropAlpha(0.03f), 0.0001f)
        assertEquals(0f, WaterFlow.backdropAlpha(WaterFlow.BACKDROP_WASH_START), 0.0001f)
        val at05 = WaterFlow.backdropAlpha(0.05f)
        assertTrue("wash nearly gone at p=0.05 ($at05)", at05 < 0.06f)
        assertTrue("wash full by 0.18", WaterFlow.backdropAlpha(0.18f) > 0.99f)
        assertTrue(WaterFlow.backdropAlpha(0.22f) > 0.99f)
        assertEquals(1f, WaterFlow.backdropAlpha(1f), 0.0001f)
        var prev = -1f
        var t = 0f
        while (t <= 1f) {
            val v = WaterFlow.backdropAlpha(t)
            assertTrue("wash monotonic at $t", v >= prev - 0.0005f)
            prev = v
            t += 0.005f
        }
    }

    // ---- 3. the top scrim eases in over the whole move, on the cover itself -------------

    @Test
    fun theTopScrimRisesOverTheWholeMoveAndRidesTheFlyingCover() {
        assertEquals(0.05f, WaterFlow.TOP_SCRIM_START, 0.0001f)
        assertEquals(0.98f, WaterFlow.TOP_SCRIM_END, 0.0001f)
        assertEquals(0f, WaterFlow.topScrimAlpha(0f), 0.0001f)
        assertEquals(0f, WaterFlow.topScrimAlpha(0.05f), 0.0001f)
        assertEquals(0.0696f, WaterFlow.topScrimAlpha(0.20f), 0.002f)
        assertEquals(0.4759f, WaterFlow.topScrimAlpha(0.50f), 0.003f)
        assertEquals(0.979f, WaterFlow.topScrimAlpha(0.90f), 0.003f)
        assertEquals(1f, WaterFlow.topScrimAlpha(1f), 0.0001f)

        // Monotonic and smooth: no step over p 0.05..0.98 is sharper than the smoothstep's own
        // slope (1.5 / 0.93 per unit p), i.e. no sudden ramp anywhere.
        var prev = -1f
        var prevStep = 0f
        var p = 0f
        while (p <= 1f) {
            val v = WaterFlow.topScrimAlpha(p)
            assertTrue("scrim rose at $p", v >= prev - 0.0001f)
            prev = v
            p += 0.005f
        }
        p = 0.055f
        while (p <= 0.98f) {
            val step = WaterFlow.topScrimAlpha(p) - WaterFlow.topScrimAlpha(p - 0.005f)
            assertTrue("scrim step too sharp at $p ($step)", step <= 0.012f)
            prevStep = step
            p += 0.005f
        }
        assertTrue(prevStep >= 0f)

        // On the real opening clock (420ms, PLAYER_FLOW_EASE): the dim is already rising in
        // the first frames of the open (not held back to the last ~100ms), and no 60fps frame
        // turns it up by more than a third of its full strength.
        var maxFrameStep = 0f
        var before = WaterFlow.topScrimAlpha(WaterFlow.PLAYER_FLOW_EASE.transform(0f))
        var firstNonZeroAt = -1
        val frames = 25 // 420ms at 60fps (16.8ms a frame)
        for (i in 1..frames) {
            val x = i / frames.toFloat()
            val a = WaterFlow.topScrimAlpha(WaterFlow.PLAYER_FLOW_EASE.transform(x))
            maxFrameStep = maxOf(maxFrameStep, a - before)
            if (a > 0.01f && firstNonZeroAt < 0) firstNonZeroAt = i
            before = a
        }
        assertTrue("the dim starts within the first 4 frames (got frame $firstNonZeroAt)", firstNonZeroAt in 1..4)
        assertTrue("no single frame jumps the dim ($maxFrameStep)", maxFrameStep < 0.32f)
        assertEquals(1f, WaterFlow.topScrimAlpha(WaterFlow.PLAYER_FLOW_EASE.transform(1f)), 0.0001f)

        // v2.15.33: the scrim lives ONCE - in the sheet's own cover layer above the cover and
        // the page (PhoneCoverLayer), on the sheet's one progress; the page header carries no
        // second copy, so nothing doubles in flight and nothing swaps at the landing.
        val ui = source("ui/PlayerScreen.kt")
        val cover = ui.substringAfter("private fun PhoneCoverLayer(").substringBefore("private fun ExpandedPlayerSheetContent(")
        assertTrue(cover.contains("PlayerFullBleed.TOP_SCRIM_HEIGHT_DP.dp"))
        assertTrue(cover.contains("WaterFlow.topScrimAlpha(flow.value) * (1f - headerProgress()).coerceIn(0f, 1f)"))
        assertTrue(cover.contains("PlayerFullBleed.topScrimStops()"))
        val header = ui.substringAfter("private fun Player4BHeader(").substringBefore("private fun Player4BTitleRow(")
        assertFalse("no second scrim in the page header", header.contains("topScrimStops()"))
        // The stops themselves are untouched (6-stop eased decay, 156dp).
        assertEquals(0.46f, PlayerFullBleed.TOP_SCRIM_ALPHA, 0.0001f)
        assertEquals(156f, PlayerFullBleed.TOP_SCRIM_HEIGHT_DP, 0.0001f)
        assertTrue(PlayerFullBleed.TOP_SCRIM_STOPS.size >= 5)
        // Glass remains one recipe.
        assertEquals(0.8f, GlassBarStyle.BORDER_WIDTH_DP, 0.0001f)
        assertEquals(0.14f, GlassBarStyle.BORDER_ALPHA, 0.0001f)
    }
}
