package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.ui.GlassBarStyle
import com.velomusic.app.ui.PlayerFullBleed
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.27 — the listener's capture of v2.15.26 (`f_55.jpg`) and the two follow-up asks:
 *
 *  "아직 좀 어색하잖아 mochy music코드를 참고해볼래" · "속도 숫자가 아니라, mochy가 어떻게 하는건지
 *  원리를 봐바" · "플레이어 열릴때 위쪽에 어둡게 하는거도 페이드 효과를 넣어줘" · "하단 바랑
 *  접힌 플레이어 배경 블러 강도가 다른거같은데? 접힌 플레이어의 강도로 통일해줘"
 *
 * What this holds (all read from Mochy-Music's own structure — BottomSheet, MorphingCover,
 * MainActivity — and re-implemented in VeloMusic's own code):
 *  1. the mini words + keys are ONE morphing cluster: they travel to the open page's measured
 *     anchors (MorphBounds) and fade on 1 - p / 0.5, the keys growing 1 + p;
 *  2. the open page's own content fades in on (p - 0.25) / 0.60 (0.25 -> 0.85) and its opaque
 *     field only from 0.55 -> 0.94 — no empty coloured half, no ghost button at a stale place;
 *  3. the blurred album backdrop breathes 1.10 -> 1.00 and is solid by 0.18;
 *  4. the app behind zooms out 1.00 -> 0.94 and fades on (1 - p) / 0.25; the dock fades on
 *     1 - p / 0.6 alongside its slide;
 *  5. the 4B top scrim fades on smoothstep(0.30, 0.95, p);
 *  6. one glass recipe (GlassBarStyle, the collapsed mini player's strength) for both the
 *     bottom capsule + search key and the mini player bar.
 */
class V21527Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21527() {
        assertEquals("2.15.29", BuildConfig.VERSION_NAME)
        assertEquals(84, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 84"))
        assertTrue(gradle.contains("versionName = \"2.15.29\""))
        assertTrue(
            File(app, "release-notes-2.15.29.md").isFile ||
                File("release-notes-2.15.29.md").isFile ||
                File("../release-notes-2.15.29.md").isFile ||
                File("../../release-notes-2.15.29.md").isFile
        )
    }

    // ---- 1. the morphing mini cluster (Mochy MiniSongInfo + MiniPlayerButton) ----------

    @Test
    fun theMiniClusterFadesOverTheFirstHalfAndItsKeysGrow() {
        // Mochy: alpha = 1 - p / 0.5, scale = 1 + p about the centre.
        assertEquals(0.5f, WaterFlow.MINI_CLUSTER_FADE_END, 0.0001f)
        assertEquals(1f, WaterFlow.miniInfoAlpha(0f), 0.0001f)
        assertEquals(0.75f, WaterFlow.miniInfoAlpha(0.125f), 0.001f)
        assertEquals(0.5f, WaterFlow.miniInfoAlpha(0.25f), 0.001f)
        assertEquals(0.1f, WaterFlow.miniInfoAlpha(0.45f), 0.001f)
        assertEquals(0f, WaterFlow.miniInfoAlpha(0.5f), 0.0001f)
        assertEquals(0f, WaterFlow.miniInfoAlpha(0.75f), 0.0001f)
        assertEquals(0f, WaterFlow.miniInfoAlpha(1f), 0.0001f)
        var prev = 2f
        var t = 0f
        while (t <= 1f) {
            val v = WaterFlow.miniButtonAlpha(t)
            assertEquals(WaterFlow.miniInfoAlpha(t), v, 0.0001f)
            assertTrue("cluster alpha never rises at $t", v <= prev + 0.0001f)
            prev = v
            t += 0.01f
        }
        assertEquals(1f, WaterFlow.miniButtonScale(0f), 0.0001f)
        assertEquals(1.25f, WaterFlow.miniButtonScale(0.25f), 0.001f)
        assertEquals(1.5f, WaterFlow.miniButtonScale(0.5f), 0.001f)
        assertEquals(2f, WaterFlow.miniButtonScale(1f), 0.001f)
    }

    @Test
    fun theMiniTextBlockStartsOnTheRealBarAndTravelsToThePagesTitleBlock() {
        val d = 2.75f
        val widthPx = 393f * d
        val heightPx = 851f * d
        val card = WaterFlow.fallbackCard(widthPx, heightPx, d, 24f * d)
        // The bar's own layout (MiniPlayerRow): 12dp inset, 44dp tile, 12dp gap, 40dp keys.
        val mini = WaterFlow.miniTextRect(card, d)
        assertEquals(card.left + 68f * d, mini.left, 0.01f)
        assertEquals(card.width - 160f * d, mini.width, 0.01f)
        assertEquals(card.centerY, mini.centerY, 0.01f)
        assertEquals(card.right - 72f * d, WaterFlow.miniPlayCenterX(card, d), 0.01f)
        assertEquals(card.right - 32f * d, WaterFlow.miniNextCenterX(card, d), 0.01f)

        val full = WfRect.of(24f * d, 120f * d, widthPx - 40f * d, 70f * d)
        val at0 = WaterFlow.clusterTextRect(mini, full, 0f)
        assertEquals(mini.left, at0.left, 0.001f)
        assertEquals(mini.top, at0.top, 0.001f)
        assertEquals(mini.width, at0.width, 0.001f)
        assertEquals(mini.height, at0.height, 0.001f)
        val at1 = WaterFlow.clusterTextRect(mini, full, 1f)
        assertEquals(full.left, at1.left, 0.001f)
        assertEquals(full.top, at1.top, 0.001f)
        assertEquals(full.width, at1.width, 0.001f)
        // Mochy's MiniSongInfo keeps the pill's own height while the box moves and widens.
        assertEquals(mini.height, at1.height, 0.001f)
        val half = WaterFlow.clusterTextRect(mini, full, 0.5f)
        assertEquals((mini.left + full.left) / 2f, half.left, 0.001f)
        assertEquals((mini.top + full.top) / 2f, half.top, 0.001f)
        assertEquals((mini.width + full.width) / 2f, half.width, 0.001f)
        // Monotonic travel: no frame goes backwards on either axis (up and to the left).
        var lastX = mini.left
        var lastY = mini.top
        var p = 0f
        while (p <= 1.0001f) {
            val r = WaterFlow.clusterTextRect(mini, full, p)
            assertTrue(r.left <= lastX + 0.001f)
            assertTrue(r.top <= lastY + 0.001f)
            lastX = r.left
            lastY = r.top
            p += 0.02f
        }
    }

    @Test
    fun theMorphingClusterIsReadFromTheOpenPagesOwnAnchors() {
        val ui = source("ui/PlayerScreen.kt")
        val cluster = ui.substringAfter("private fun MorphingMiniRow(").substringBefore("private fun MorphingMiniKey(")
        assertTrue(cluster.contains("WaterFlow.miniTextRect(card, density)"))
        assertTrue(cluster.contains("WaterFlow.miniTextRect(card, density)"))
        // v2.15.29: the cluster is the one continuous carrier - it travels on the same p to
        // the page's measured anchors (carrierTitleRect / carrierKeyRect) and its opacity is
        // the exact complement of the page's own title reveal (carrierAlpha), not a fade out.
        assertTrue(cluster.contains("WaterFlow.carrierTitleRect("))
        assertTrue(cluster.contains("WaterFlow.carrierKeyRect(cur, MorphBounds.fullPlay, p, density, restHalf, miniPlayBox, next = false)"))
        assertTrue(cluster.contains("WaterFlow.carrierKeyRect(cur, MorphBounds.fullNext, p, density, restHalf, miniNextBox, next = true)"))
        assertTrue(cluster.contains("WaterFlow.carrierAlpha(p, coverFrom, coverTo, fullTitle, gapPx)"))
        assertTrue(cluster.contains("MorphBounds.fullTitle"))
        val key = ui.substringAfter("private fun MorphingMiniKey(").substringBefore("private fun Modifier.morphPlace(")
        assertTrue(key.contains("val boxDp = with(LocalDensity.current) { rect.width.toDp() }"))
        assertTrue(key.contains(".offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }"))
        assertTrue(key.contains("VeloIconGlyph("))
        assertTrue(key.contains("contentDescription = label"))
        // The open page reports its own anchors (title block, play key, next key).
        assertTrue(ui.contains("MorphBounds.fullTitle = WfRect(b.left, b.top, b.right, b.bottom)"))
        assertTrue(ui.contains("MorphBounds.fullPlay = WfRect(b.left, b.top, b.right, b.bottom)"))
        assertTrue(ui.contains("MorphBounds.fullNext = WfRect(b.left, b.top, b.right, b.bottom)"))
        // Both a 4B/바이닐 and a 클래식 title block report it.
        assertEquals(2, Regex("MorphBounds\\.fullTitle = WfRect").findAll(ui).count())
        // The old copy that vanished at 0.10 is gone; the page no longer rises.
        assertFalse(ui.contains("private fun SheetBarRow("))
        assertFalse(ui.contains("WaterFlow.miniRowLeave"))
        assertFalse(ui.contains("WaterFlow.fullLayerRise"))
        assertFalse(ui.contains("WaterFlow.FULL_CONTENT_RISE_DP"))
        // The overlay draws the cluster in place of the old row and the page at its own size.
        val overlay = ui.substringAfter("fun PlayerOverlay(").substringBefore("private fun PlayerPillTutorial(")
        assertTrue(overlay.contains("MorphingMiniRow(\n                    state = state,"))
        // v2.15.29: the phone page layer's own window is pageLayerAlpha (0.55 -> 0.90).
        assertTrue(overlay.contains("alpha = WaterFlow.pageLayerAlpha(flow) * WaterFlow.cardAlpha(flow)"))
    }

    // ---- 2. clean windows: Mochy's (p - 0.25) / 0.60 and the late field -----------------

    @Test
    fun theWindowsDontLeaveAnEmptyColouredHalfOrAGhostButton() {
        assertEquals(0.25f, WaterFlow.FULL_LAYER_START, 0.0001f)
        assertEquals(0.60f, WaterFlow.FULL_LAYER_SPAN, 0.0001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0f), 0.0001f)
        assertEquals(0f, WaterFlow.fullLayerAlpha(0.25f), 0.0001f)
        // Mochy's own lookFade: (p - 0.25) / 0.60 reaches 1 at 0.85.
        assertTrue(WaterFlow.fullLayerAlpha(0.55f) > 0.1f && WaterFlow.fullLayerAlpha(0.55f) < 0.9f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(0.85f), 0.0001f)
        assertEquals(1f, WaterFlow.fullLayerAlpha(1f), 0.0001f)

        // The page's opaque field comes in only after 0.55 and is whole at 0.94.
        assertEquals(0f, WaterFlow.fieldBackdropAlpha(0f), 0.0001f)
        assertEquals(0f, WaterFlow.fieldBackdropAlpha(0.54f), 0.0001f)
        assertTrue(WaterFlow.fieldBackdropAlpha(0.75f) > 0.1f && WaterFlow.fieldBackdropAlpha(0.75f) < 0.95f)
        assertEquals(1f, WaterFlow.fieldBackdropAlpha(0.94f), 0.0001f)
        assertEquals(1f, WaterFlow.fieldBackdropAlpha(1f), 0.0001f)

        // The mini cluster is gone by 0.5, the page content begins at 0.25: the two overlap
        // only while the cluster is fading toward the page's own anchors, and the cluster is
        // fully gone long before the page is whole - never a ghost at another place.
        assertEquals(0f, WaterFlow.miniRowAlpha(0.5f), 0.0001f)
        var t = 0f
        while (t <= 1f) {
            if (t >= 0.5f) assertEquals("cluster shows at $t", 0f, WaterFlow.miniRowAlpha(t), 0.0001f)
            if (t <= 0.25f) assertEquals("page content before 0.25 at $t", 0f, WaterFlow.fullLayerAlpha(t), 0.0001f)
            if (t < 0.55f) assertEquals("field in the flight at $t", 0f, WaterFlow.fieldBackdropAlpha(t), 0.0001f)
            t += 0.005f
        }

        // The page's own field is its own late layer in all three looks, and the page's own
        // cover art still waits for LANDED (fullCoverAlpha).
        val ui = source("ui/PlayerScreen.kt")
        assertEquals(2, Regex("WaterFlow\\.fieldBackdropAlpha\\(flow\\.value\\)").findAll(ui).count())
        assertTrue(ui.contains("WaterFlow.fullCoverAlpha(flow.value)"))
    }

    // ---- 3. the blurred backdrop breathes (Mochy SheetBackdrop) -------------------------

    @Test
    fun theBackdropScaleAndAlphaMatchMochy() {
        assertEquals(1.10f, WaterFlow.BACKDROP_SCALE_FROM, 0.0001f)
        assertEquals(0.18f, WaterFlow.BACKDROP_SOLID_AT, 0.0001f)
        assertEquals(1.10f, WaterFlow.backdropScale(0f), 0.0001f)
        assertEquals(1.04f, WaterFlow.backdropScale(0.6f), 0.0001f)
        assertEquals(1f, WaterFlow.backdropScale(1f), 0.0001f)
        assertEquals(0f, WaterFlow.backdropAlpha(0f), 0.0001f)
        assertEquals(1f, WaterFlow.backdropAlpha(0.18f), 0.0001f)
        assertEquals(1f, WaterFlow.backdropAlpha(0.22f), 0.0001f)
        assertEquals(1f, WaterFlow.backdropAlpha(1f), 0.0001f)
        // FastOutSlowIn: ahead of linear at the start of its short window.
        assertTrue(WaterFlow.backdropAlpha(0.07f) > 0.07f / 0.18f)
        var prev = -1f
        var t = 0f
        while (t <= 1f) {
            val v = WaterFlow.backdropAlpha(t)
            assertTrue(v >= prev - 0.0001f)
            prev = v
            t += 0.01f
        }
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("alpha = WaterFlow.backdropAlpha(animated.value)"))
        assertTrue(ui.contains("val s = WaterFlow.backdropScale(animated.value)"))
    }

    // ---- 4. the app behind zooms out, the dock fades on p / 0.6 -------------------------

    @Test
    fun theAppBehindZoomsOutAndTheDockLeavesOnProgressOver06() {
        assertEquals(0.94f, WaterFlow.BEHIND_SCALE_TO, 0.0001f)
        assertEquals(1f, WaterFlow.behindScale(0f), 0.0001f)
        assertEquals(0.97f, WaterFlow.behindScale(0.5f), 0.0001f)
        assertEquals(0.94f, WaterFlow.behindScale(1f), 0.0001f)
        assertEquals(1f, WaterFlow.behindAlpha(0f), 0.0001f)
        assertEquals(1f, WaterFlow.behindAlpha(0.5f), 0.0001f)
        assertEquals(1f, WaterFlow.behindAlpha(0.75f), 0.0001f)
        // Mochy: (1 - p) / 0.25 -> the app behind fades over the last quarter of the open.
        assertEquals(0.5f, WaterFlow.behindAlpha(0.875f), 0.001f)
        assertEquals(0f, WaterFlow.behindAlpha(1f), 0.0001f)
        assertEquals(1f, WaterFlow.dockAlpha(0f), 0.0001f)
        assertEquals(0.5f, WaterFlow.dockAlpha(0.3f), 0.001f)
        assertEquals(0f, WaterFlow.dockAlpha(0.6f), 0.0001f)
        assertEquals(0f, WaterFlow.dockAlpha(1f), 0.0001f)
        var prev = 2f
        var t = 0f
        while (t <= 1f) {
            val v = WaterFlow.dockAlpha(t)
            assertTrue(v <= prev + 0.0001f)
            prev = v
            t += 0.01f
        }

        val appUi = source("ui/App.kt")
        assertTrue(appUi.contains("val scale = WaterFlow.behindScale(expand)"))
        assertTrue(appUi.contains("alpha = (0.12f + 0.88f * rise) * WaterFlow.behindAlpha(expand)"))
        assertTrue(appUi.contains("compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen"))
        assertTrue(appUi.contains("alpha = (0.12f + 0.88f * rise) * WaterFlow.dockAlpha(playerExpand.value)"))
        // The v2.15.24 dock slide stays.
        assertTrue(appUi.contains("translationY = (1f - rise) * 22.dp.toPx() + exit * (size.height + 24.dp.toPx())"))
        assertTrue(appUi.contains("val exit = WaterFlow.dockExit(playerExpand.value)"))
    }

    // ---- 5. the top scrim fades on a smoothstep tied to the progress --------------------

    @Test
    fun theTopScrimFadesOnASmoothstepCurve() {
        // v2.15.28: the window moved later at the listener's ask ("열릴때도 위에 어두운 부분
        // 있잖아 그게 부드럽게 나타나게 해줘") - smoothstep(0.55, 1.00), ending at the landing.
        assertEquals(0f, WaterFlow.topScrimAlpha(0f), 0.0001f)
        assertEquals(0f, WaterFlow.topScrimAlpha(0.30f), 0.0001f)
        assertEquals(0f, WaterFlow.topScrimAlpha(0.55f), 0.0001f)
        assertEquals(0.5f, WaterFlow.topScrimAlpha(0.775f), 0.001f)
        assertEquals(1f, WaterFlow.topScrimAlpha(1f), 0.0001f)
        var prev = -1f
        var t = 0f
        while (t <= 1f) {
            val v = WaterFlow.topScrimAlpha(t)
            // A smoothstep: same value at symmetric points of its window, monotonic, S-shaped.
            assertTrue(v >= prev - 0.0001f)
            prev = v
            t += 0.005f
        }
        // S-shape: slow at the edges, fastest at the middle.
        val a = WaterFlow.topScrimAlpha(0.60f)
        val b = WaterFlow.topScrimAlpha(0.90f)
        assertTrue("slow start", a < 0.2f)
        assertTrue("slow finish", b > 0.7f && b < 0.95f)

        val ui = source("ui/PlayerScreen.kt")
        val header = ui.substringAfter("private fun Player4BHeader(").substringBefore("private fun Player4BTitleRow(")
        assertTrue(header.contains("flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,"))
        assertTrue(header.contains(".graphicsLayer { alpha = WaterFlow.topScrimAlpha(flow.value) }"))
        assertTrue(header.contains("PlayerFullBleed.topScrimStops()"))
        // v2.15.29: the 4B header is back in the phone page layer (PhonePlayer), under the
        // flying cover, as before v2.15.28.
        assertTrue(ui.contains("Player4BHeader(\n                flow = flow,"))
    }

    // ---- 6. one glass recipe: the collapsed mini player's strength for every floating bar

    @Test
    fun everyFloatingBarReadsOneGlassRecipeAtTheMiniPlayersStrength() {
        assertEquals(36f, GlassBarStyle.BLUR_RADIUS_DP, 0.0001f)
        assertEquals(0.8f, GlassBarStyle.BORDER_WIDTH_DP, 0.0001f)
        assertEquals(0.14f, GlassBarStyle.BORDER_ALPHA, 0.0001f)
        assertEquals(0.92f, GlassBarStyle.LIGHT_TINT_ALPHA, 0.0001f)
        assertEquals(0.32f, GlassBarStyle.DARK_TINT_MIN, 0.0001f)
        assertEquals(0.62f, GlassBarStyle.DARK_TINT_MAX, 0.0001f)
        // Light canvas: white frost at 0.92; dark canvas: the fill clamped 0.32 .. 0.62.
        // (Compose packs colour channels to 8 bits, hence the 0.01 slack.)
        val light = GlassBarStyle.frost(Color(0xE8FFFFFF), dark = false)
        assertEquals(1f, light.red, 0.001f)
        assertEquals(0.92f, light.alpha, 0.01f)
        val dark = GlassBarStyle.frost(Color(0x99141418), dark = true)
        assertEquals(0.60f, dark.alpha, 0.01f)
        assertEquals(0.32f, GlassBarStyle.frost(Color(0x10141418), dark = true).alpha, 0.01f)
        assertEquals(0.62f, GlassBarStyle.frost(Color(0xFFFFFFFF), dark = true).alpha, 0.01f)
        assertEquals(0.14f, GlassBarStyle.rimAlpha(dark = true), 0.0001f)
        assertEquals(0.14f * 0.7f, GlassBarStyle.rimAlpha(dark = false), 0.0001f)

        val glass = source("ui/Glass.kt")
        assertTrue(glass.contains("object GlassBarStyle"))
        assertTrue(glass.contains("borderAlpha: Float = GlassBarStyle.BORDER_ALPHA"))
        assertTrue(glass.contains("borderWidth: Dp = GlassBarStyle.BORDER_WIDTH_DP.dp"))
        assertTrue(glass.contains("blurRadius: Dp = GlassBarStyle.BLUR_RADIUS_DP.dp"))
        assertTrue(glass.contains("val frost = GlassBarStyle.frost(fill, Velo.isDark)"))
        assertTrue(glass.contains("val rimAlpha = GlassBarStyle.rimAlpha(Velo.isDark, borderAlpha)"))

        // The bottom capsule and the round search key (navGlass) are the shared glass.
        val appUi = source("ui/App.kt")
        val nav = appUi.substringAfter("private fun Modifier.navGlass(").substringBefore("private fun BottomNavScrim(")
        assertTrue(nav.contains("glass("))
        assertTrue(nav.contains("shape = shape"))
        assertTrue(nav.contains("blurRadius = GlassBarStyle.BLUR_RADIUS_DP.dp"))
        assertTrue(nav.contains("borderWidth = GlassBarStyle.BORDER_WIDTH_DP.dp"))
        assertTrue(nav.contains("borderAlpha = GlassBarStyle.BORDER_ALPHA"))
        // Its old own recipe (heavy 0x161820 / 0xE6 tint, 30dp blur, 1dp rim at 0.18) is gone.
        assertFalse(nav.contains("0xFF161820"))
        assertFalse(nav.contains("30.dp,"))
        assertFalse(nav.contains("width = 1.dp"))
        assertTrue(appUi.contains(".navGlass(CircleShape)"))
        assertTrue(appUi.contains(".navGlass(shape)"))

        // The collapsed mini player bar is the reference strength, read from the same object.
        val comp = source("ui/Components.kt")
        val mini = comp.substringAfter("fun MiniPlayer(").substringBefore("fun MiniPlayerRow(")
        assertTrue(mini.contains("blurRadius = GlassBarStyle.BLUR_RADIUS_DP.dp"))
        assertTrue(mini.contains("borderWidth = GlassBarStyle.BORDER_WIDTH_DP.dp"))
        assertTrue(mini.contains("borderAlpha = GlassBarStyle.BORDER_ALPHA"))
    }

    // ---- 7. the earlier fixes stay ------------------------------------------------------

    @Test
    fun theEarlierFixesStayInPlace() {
        val comp = source("ui/Components.kt")
        val mini = comp.substringAfter("fun MiniPlayer(").substringBefore("fun MiniPlayerRow(")
        assertTrue(mini.contains("FlowBounds.miniCard = WaterFlow.restingDockRect("))
        assertTrue(mini.contains("FlowBounds.miniCover = WaterFlow.restingDockRect("))
        val ui = source("ui/PlayerScreen.kt")
        val phone = ui.substringAfter("private fun PhonePlayer(").substringBefore("private fun modeOf(")
        assertEquals(2, Regex("PlayerHintPill\\(").findAll(phone).count())
        assertTrue(phone.contains("} else if (view != PhoneView.Player) {"))
        // v2.15.26: FlyingCover keeps its single straight diagonal lerp and opaque hand-over.
        val flying = ui.substringAfter("private fun FlyingCover(").substringBefore("private fun FlyingWords(")
        assertTrue(flying.contains("WaterFlow.coverFlightRect(miniCover, fullCover, raw)"))
        assertTrue(flying.contains("alpha = if (raw >= WaterFlow.LANDED) 0f else WaterFlow.cardAlpha(raw)"))
        assertFalse(ui.contains("fullBleedCoverRect"))
        // The 420ms clock and the speed-slider coupling stay.
        assertEquals(420, WaterFlow.PLAYER_FLOW_MS)
        assertTrue(ui.contains("durationMillis = WaterFlow.playerFlowMs(flowSpeed, 1f - animated.value)"))
        assertTrue(ui.contains("durationMillis = WaterFlow.playerFlowMs(flowSpeed, animated.value)"))
        // v2.15.23 artist crash fix.
        val artist = source("ui/ArtistScreen.kt")
        assertTrue(artist.contains("allowHardware = false"))
        // All three looks still exist.
        assertTrue(ui.contains("ClassicCoverPage("))
        assertTrue(ui.contains("VinylCoverPage("))
        assertTrue(ui.contains("Player4BTitleRow("))
        // The full-bleed hero band constant is unchanged (the landing rectangle of the cover).
        assertEquals(0f, PlayerFullBleed.HERO_RADIUS_DP, 0.0001f)
    }
}
