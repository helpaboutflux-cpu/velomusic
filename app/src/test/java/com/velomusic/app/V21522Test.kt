package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.data.PlayerStyle
import com.velomusic.app.ui.ArtistField
import com.velomusic.app.ui.LyricRollSpec
import com.velomusic.app.ui.NavSpec
import com.velomusic.app.ui.PlayerField
import com.velomusic.app.ui.VinylSpec
import com.velomusic.app.ui.WaterFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * v2.15.22 — 플레이어를 길게 눌러 3종 디자인 전환(풀블리드 · 클래식 · 바이닐), 하단 2줄 가사
 * 미리보기의 롤링 승격 전환, 하단 플로팅 바 더블 탭 전체 메뉴 패널, 플레이어 닫힘 → 미니
 * 플레이어 '탁/팍' 스냅 수정, 아티스트 페이지의 프로필 색 기반 동적 배경 · 보라 제거 · 하트 통일.
 */
class V21522Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21522() {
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

    // ---- 1. the three player looks ------------------------------------------------------

    @Test
    fun thereAreThreePlayerStylesWithFullBleedAsTheDefault() {
        assertEquals(3, PlayerStyle.entries.size)
        assertEquals(listOf("풀블리드", "클래식", "바이닐"), PlayerStyle.entries.map { it.label })
        assertEquals(PlayerStyle.FullBleed, PlayerStyle.of(null))
        assertEquals(PlayerStyle.FullBleed, PlayerStyle.of("nonsense"))
        assertEquals(PlayerStyle.Classic, PlayerStyle.of("Classic"))
        assertEquals(PlayerStyle.Vinyl, PlayerStyle.of("Vinyl"))
    }

    @Test
    fun theStyleIsSavedUnderThePlayerStyleKeyAndReadBack() {
        val store = source("data/SettingsStore.kt")
        assertTrue(store.contains("enum class PlayerStyle(val label: String, val detail: String)"))
        assertTrue(store.contains("prefs.getString(\"playerStyle\", null)"))
        assertTrue(store.contains("prefs.edit().putString(\"playerStyle\", style.name).apply()"))
        assertTrue(store.contains("val playerStyle: StateFlow<PlayerStyle> = _playerStyle.asStateFlow()"))
        assertTrue(store.contains("fun setPlayerStyle(style: PlayerStyle)"))
    }

    @Test
    fun aLongPressOnTheCoverOpensTheStyleSheetInTree() {
        val ui = source("ui/PlayerScreen.kt")
        // The long press: its own pointer node with detectTapGestures(onLongPress) and haptics.
        assertTrue(ui.contains("private fun rememberStyleLongPress(onLongPress: () -> Unit): Modifier"))
        assertTrue(ui.contains("detectTapGestures(onLongPress = { current() })"))
        assertTrue(ui.contains("haptics.performHapticFeedback(HapticFeedbackType.LongPress)"))
        // It is attached to the cover page's own canvas only while the player view is on:
        assertTrue(ui.contains("if (view == PhoneView.Player) rememberStyleLongPress(openStyleSheet) else Modifier"))
        // The sheet is an in-tree AnimatedVisibility overlay under a scrim (no dialog/popup).
        assertTrue(ui.contains("PlayerStyleSheetPanel("))
        assertTrue(ui.contains("styleSheetOpen = false"))
        val panel = source("ui/PlayerStyleUi.kt")
        assertFalse("no dialog", panel.contains("AlertDialog") || panel.contains("Dialog("))
        assertTrue(panel.contains("PlayerStyle.entries.forEach"))
        assertTrue(panel.contains("PlayerStylePreview("))
        assertTrue(panel.contains("settings.setPlayerStyle(option)"))
        // The settings page carries the same three cards.
        val settings = source("ui/SettingsScreen.kt")
        assertTrue(settings.contains("PlayerStyleSection()"))
        assertTrue(settings.contains("title = \"플레이어 스타일\""))
    }

    @Test
    fun theThreeCoverPagesAreWiredInThePhonePlayer() {
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("if (style == PlayerStyle.FullBleed) {"))
        assertTrue(ui.contains("ClassicCoverPage("))
        assertTrue(ui.contains("VinylCoverPage("))
        // Classic: the v2.15.17 pieces restored - handle, square cover, title row with the
        // three glass keys, the remaining-time seek and the classic three-key transport.
        assertTrue(ui.contains("private fun ClassicSeek("))
        assertTrue(ui.contains("private fun ClassicTransport("))
        assertTrue(ui.contains("private fun ClassicTitleRow("))
        assertTrue(ui.contains("private fun ClassicLikeButton("))
        assertTrue(ui.contains("PlayerCoverArt("))
        assertTrue(ui.contains("QualityBadge(track.id, onOpenAudio)"))
        // The classic seek prints the time left, and still avoids the old expression the 4B
        // total-time test forbids.
        assertTrue(ui.contains("val left = (duration - playhead.second).coerceAtLeast(0L)"))
        assertFalse(ui.contains("(\"-\" + formatTime((duration - playhead.second)"))
        // Classic's grace note: the heart keeps a 48dp target.
        assertTrue(ui.contains("Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {"))
        // Vinyl: the whole record is its own composable with the long press too.
        assertTrue(ui.contains("private fun VinylRecord("))
        assertTrue(ui.contains("VinylSpec.rotationDeg(playhead.ms)"))
        assertTrue(ui.contains("VinylSpec.stylusFraction(progress)"))
        assertTrue(ui.contains("VinylSpec.GROOVE_COUNT"))
        assertTrue(ui.contains("onLabelRect("))
        // The flying cover lands where each look draws its artwork.
        assertTrue(ui.contains("val classicCoverRect = WfRect.of("))
        assertTrue(ui.contains("PlayerStyle.Classic -> classicCoverRect"))
        assertTrue(ui.contains("PlayerStyle.Vinyl -> vinylLabel ?:"))
        assertTrue(ui.contains("style = playerStyle"))
    }

    @Test
    fun theVinylRecordTurnsWithTheSongAndStopsWhenItPauses() {
        // One slow turn (16 s): 0 deg at the start, half a turn after 8 s, and whole again.
        assertEquals(0f, VinylSpec.rotationDeg(0L), 0.001f)
        assertEquals(180f, VinylSpec.rotationDeg(VinylSpec.ROTATION_PERIOD_MS / 2), 0.001f)
        assertEquals(0f, VinylSpec.rotationDeg(VinylSpec.ROTATION_PERIOD_MS), 0.001f)
        // The angle is a pure function of the position in the song: paused (the position
        // does not move) the record stands still; a seek lands where the song now is.
        val a = VinylSpec.rotationDeg(1_000L)
        assertEquals(a, VinylSpec.rotationDeg(1_000L), 0f)
        assertEquals(a, VinylSpec.rotationDeg(1_000L + VinylSpec.ROTATION_PERIOD_MS), 0.001f)
        assertTrue(VinylSpec.rotationDeg(-5L) >= 0f)
        // Grooves sit between the label and the rim, in order.
        val inner = VinylSpec.grooveFraction(0)
        val outer = VinylSpec.grooveFraction(VinylSpec.GROOVE_COUNT - 1)
        assertEquals(VinylSpec.GROOVE_INNER, inner, 0.001f)
        assertEquals(VinylSpec.GROOVE_OUTER, outer, 0.001f)
        assertTrue(inner > VinylSpec.LABEL_FRACTION / 2f)
        for (i in 1 until VinylSpec.GROOVE_COUNT) {
            assertTrue(VinylSpec.grooveFraction(i) > VinylSpec.grooveFraction(i - 1))
        }
        // The tonearm's stylus walks inward with the song and clamps at both ends.
        assertEquals(VinylSpec.STYLUS_OUTER, VinylSpec.stylusFraction(0f), 0.001f)
        assertEquals(VinylSpec.STYLUS_INNER, VinylSpec.stylusFraction(1f), 0.001f)
        assertEquals(VinylSpec.STYLUS_INNER, VinylSpec.stylusFraction(2.5f), 0.001f)
        assertTrue(VinylSpec.stylusFraction(0.5f) < VinylSpec.STYLUS_OUTER)
        assertEquals(0f, VinylSpec.progressOf(1000L, 0L), 0.001f)
        assertEquals(0.5f, VinylSpec.progressOf(1500L, 3000L), 0.001f)
    }

    // ---- 2. the rolling lyric preview ---------------------------------------------------

    @Test
    fun theRollMovesTheNextLineUpIntoTheSingingSlot() {
        assertEquals(20f, LyricRollSpec.ACTIVE_LINE_DP, 0.01f)
        assertEquals(16f, LyricRollSpec.NEXT_LINE_DP, 0.01f)
        assertEquals(2f, LyricRollSpec.GAP_DP, 0.01f)
        assertEquals(38f, LyricRollSpec.HEIGHT_DP, 0.01f)
        assertEquals(460, LyricRollSpec.DURATION_MS)
        assertNotNull(LyricRollSpec.EASING)

        // At progress 0 the promoting row sits one singing-line height lower (the second
        // slot), at the next line's scale and half ink; by 1 it is the singing line.
        assertEquals(20f, LyricRollSpec.activeRiseDp(0f), 0.001f)
        assertEquals(0f, LyricRollSpec.activeRiseDp(1f), 0.001f)
        assertEquals(12.5f / 15f, LyricRollSpec.activeScale(0f), 0.001f)
        assertEquals(1f, LyricRollSpec.activeScale(1f), 0.001f)
        assertEquals(0.50f, LyricRollSpec.activeAlpha(0f), 0.001f)
        assertEquals(1f, LyricRollSpec.activeAlpha(1f), 0.001f)
        // The new next line starts one next-line height lower, invisible, and arrives at 0.50.
        assertEquals(16f, LyricRollSpec.incomingRiseDp(0f), 0.001f)
        assertEquals(0f, LyricRollSpec.incomingRiseDp(1f), 0.001f)
        assertEquals(0f, LyricRollSpec.incomingAlpha(0f), 0.001f)
        assertEquals(0.50f, LyricRollSpec.incomingAlpha(1f), 0.001f)
        // The leaving line travels one singing line up and fades to nothing.
        assertEquals(0f, LyricRollSpec.outgoingRiseDp(0f), 0.001f)
        assertEquals(-20f, LyricRollSpec.outgoingRiseDp(1f), 0.001f)
        assertEquals(1f, LyricRollSpec.outgoingAlpha(0f), 0.001f)
        assertEquals(0f, LyricRollSpec.outgoingAlpha(1f), 0.001f)
        // Both ends are continuous with the resting two lines: at 0 the promoting row is the
        // old second line, at 1 the singing line is whole and the next sits under it.
        for (i in 0..10) {
            val p = i / 10f
            val sc = LyricRollSpec.activeScale(p)
            val al = LyricRollSpec.activeAlpha(p)
            assertTrue(sc in LyricRollSpec.PROMOTE_SCALE - 0.001f..1.001f)
            assertTrue(al in 0.499f..1.001f)
        }
        // The growth around the row's centre: at 0 the scaled box's centre is the second
        // slot's centre (10 + 20 = 30dp), at 1 the first slot's (10dp).
        assertEquals(30f, 10f + LyricRollSpec.activeRiseDp(0f), 0.01f)
        assertEquals(10f, 10f + LyricRollSpec.activeRiseDp(1f), 0.01f)
        assertTrue(abs(LyricRollSpec.activeScale(0.5f) - (LyricRollSpec.PROMOTE_SCALE + 1f) / 2f) < 0.001f)
    }

    @Test
    fun thePreviewRollsOneFixedWindowInsteadOfCrossFading() {
        val ui = source("ui/PlayerScreen.kt")
        val preview = ui.substringAfter("private fun Player4BLyricPreview(").substringBefore("private fun QualityBadge(")
        assertTrue(preview.contains("val roll = remember { Animatable(1f) }"))
        assertTrue(preview.contains("roll.animateTo(1f, tween(LyricRollSpec.DURATION_MS, easing = LyricRollSpec.EASING))"))
        assertTrue(preview.contains("val from = settled"))
        assertTrue(preview.contains(".height(LyricRollSpec.WINDOW_DP.dp)"))
        assertTrue(preview.contains(".clipToBounds()"))
        // key(index) rows: the leaving line, the singing line, the next line.
        assertTrue(preview.contains("key(old) {"))
        assertTrue(preview.contains("key(shown) {"))
        assertTrue(preview.contains("key(nextIndex) {"))
        // The progress is read only inside the rows' graphics layers - no recomposition per
        // frame of the roll.
        assertTrue(preview.contains("translationY = LyricRollSpec.activeRiseDp(p) * density"))
        assertTrue(preview.contains("val sc = LyricRollSpec.activeScale(p)"))
        assertTrue(preview.contains("alpha = LyricRollSpec.activeAlpha(p)"))
        assertTrue(preview.contains("translationY = LyricRollSpec.incomingRiseDp(p) * density"))
        assertTrue(preview.contains("alpha = LyricRollSpec.incomingAlpha(p)"))
        assertTrue(preview.contains("translationY = LyricRollSpec.outgoingRiseDp(p) * density"))
        assertTrue(preview.contains("alpha = LyricRollSpec.outgoingAlpha(fade)"))
        // The word sweep still takes the singing row once landed, and the drawer's gesture
        // is untouched (no clickable / pointerInput in the preview).
        assertTrue(preview.contains("DrawerWordLine(line = line, playhead = playhead, ink = ink, style = style)"))
        assertFalse(preview.contains("clickable"))
        assertFalse(preview.contains("pointerInput"))
        // Classic shares the single-line hint pill; the drawer itself is not changed.
        assertTrue(ui.contains("PlayerHintPill("))
    }

    // ---- 3. the double tap on the floating bar and the full-menu panel -----------------

    @Test
    fun theFloatingBarDoubleTapUnfoldsTheFullMenu() {
        assertEquals(280L, NavSpec.DOUBLE_TAP_MS)
        assertEquals(4, NavSpec.MENU_COLUMNS)
        assertTrue(NavSpec.MENU_CELL_DP >= 48f)
        assertEquals(4, NavSpec.TAB_COUNT)
        val appUi = source("ui/App.kt")
        // The double tap is only observed (Initial pass, nothing consumed) so a single tap
        // still selects its tab at once.
        assertTrue(appUi.contains("awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)"))
        assertTrue(appUi.contains("val up = waitForUpOrCancellation(PointerEventPass.Initial)"))
        assertTrue(appUi.contains("now - lastUp in 1..NavSpec.DOUBLE_TAP_MS"))
        assertTrue(appUi.contains("currentToggle()"))
        assertTrue(appUi.contains("menuOpen = navMenuOpen"))
        assertTrue(appUi.contains("onToggleMenu = { navMenuOpen = !navMenuOpen }"))
        // The panel is an inline frosted glass sheet that springs up above the capsule.
        assertTrue(appUi.contains("private fun NavMenuPanel("))
        assertTrue(appUi.contains(".navGlass(shape)"))
        assertTrue(appUi.contains("slideInVertically("))
        assertTrue(appUi.contains("spring(dampingRatio = 0.86f, stiffness = 380f"))
        assertFalse("not a dialog", appUi.contains("AlertDialog"))
        // Every shell screen and a real shortcut for each existing page.
        listOf("\"홈\"", "\"탐색\"", "\"보관함\"", "\"유튜브\"", "\"나\"").forEach {
            assertTrue(it, appUi.contains(it))
        }
        listOf(
            "NavShortcut(\"좋아요\", VeloIcons.Heart, Route.SavedList(\"liked\", \"all\"))",
            "NavShortcut(\"재생목록\", VeloIcons.Queue, Route.Playlists)",
            "NavShortcut(\"기록\", VeloIcons.Clock, Route.SavedList(\"history\", \"all\"))",
            "NavShortcut(\"통계\", VeloIcons.Chart, Route.Stats)",
            "NavShortcut(\"Moment\", VeloIcons.Sparkle, Route.MomentHome)",
            "NavShortcut(\"백업 · 복구\", VeloIcons.Cloud, Route.BackupRestore)",
            "NavShortcut(\"저장 공간\", VeloIcons.Download, Route.Storage)",
            "NavShortcut(\"로컬 파일\", VeloIcons.Music, Route.LocalFiles)",
            "NavShortcut(\"설정\", VeloIcons.Settings, Route.Settings)"
        ).forEach { assertTrue(it, appUi.contains(it)) }
        // Closing: scrim tap, item tap, back key, or the bar again.
        assertTrue(appUi.contains("BackHandler(enabled = navMenuOpen) { navMenuOpen = false }"))
        assertTrue(appUi.contains(".heightIn(min = NavSpec.MENU_CELL_DP.dp)"))
        // The indicator and the search key are untouched.
        assertTrue(appUi.contains("NavSpec.indicatorLeftDp(maxWidth.value, itemWidth.value, position)"))
        assertTrue(appUi.contains("NavSpec.SEARCH_SIZE_DP.dp"))
    }

    // ---- 4. the close -> mini player hand-over (no '탁', no blur '팍') ------------------

    @Test
    fun theHandOverIsAComplementaryCrossFade() {
        // v2.15.24: the hand-over lives inside the first 0.04 only. The card's own alpha
        // crosses 0 -> 1 there and the real bar is its exact complement; from 0.04 on the
        // card is fully opaque (no translucent middle).
        // v2.15.31: the hand-over is now a single end-frame crossing (0.005) instead of 0.04.
        assertEquals(0.005f, WaterFlow.CARD_HANDOVER_FLOW, 0.0005f)
        assertEquals(0f, WaterFlow.playerHandover(0f), 0.001f)
        assertEquals(1f, WaterFlow.playerHandover(WaterFlow.CARD_HANDOVER_FLOW), 0.001f)
        assertEquals(1f, WaterFlow.playerHandover(1f), 0.001f)
        assertEquals(1f, WaterFlow.miniBarHandover(0f), 0.001f)
        assertEquals(0f, WaterFlow.miniBarHandover(WaterFlow.CARD_HANDOVER_FLOW), 0.001f)
        assertEquals(0f, WaterFlow.miniBarHandover(1f), 0.001f)
        for (i in 0..100) {
            val t = i / 100f
            assertEquals(1f, WaterFlow.playerHandover(t) + WaterFlow.miniBarHandover(t), 0.001f)
            assertEquals(1f, WaterFlow.cardAlpha(t) + WaterFlow.miniTileHandover(t), 0.001f)
        }
        // Monotonic, and continuous where the overlay leaves (t -> 0): no step.
        var prev = -1f
        for (i in 0..44) {
            val v = WaterFlow.playerHandover(i / 200f)
            assertTrue(v >= prev - 0.0001f)
            prev = v
        }
        // The real tile is whole at rest and gone with the bar as soon as the card is opaque.
        assertEquals(1f, WaterFlow.miniTileHandover(0f), 0.001f)
        assertEquals(0f, WaterFlow.miniTileHandover(WaterFlow.CARD_HANDOVER_FLOW), 0.001f)
        assertEquals(0f, WaterFlow.miniTileHandover(1f), 0.001f)

        val ui = source("ui/PlayerScreen.kt")
        // v2.15.33 (Mochy's single BottomSheet): the copied card and its hand-over are gone.
        // The REAL bar is the sheet's collapsed content (alpha 1 - p/0.3), the page is its
        // content (alpha (p - 0.25)/0.60), and the pill surface is the bar's own frosted
        // glass stretched with the clip until the backdrop takes over at 18%.
        val host0 = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertFalse(host0.contains("WaterFlow.cardAlpha(animated.value)"))
        assertFalse(host0.contains("WaterFlow.pageLayerAlpha"))
        assertFalse(ui.contains("private fun MorphingMiniRow("))
        assertFalse(ui.contains("val clusterAlpha = WaterFlow.cardAlpha(p) * carrierOwn"))
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("MochyBottomSheet("))
        assertTrue(host.contains("PhoneMiniBar("))
        assertTrue(host.contains("MochyPillGlass(progress = animated, pill = pill, screen = screen)"))
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("fun collapsedAlpha(p: Float): Float = (1f - clamp01(p) / COLLAPSED_FADE_SPAN).coerceIn(0f, 1f)"))
        assertTrue(sheet.contains("fun contentAlpha(p: Float): Float = ((clamp01(p) - CONTENT_START) / CONTENT_SPAN).coerceIn(0f, 1f)"))
        assertTrue(ui.contains("alpha = if (raw >= WaterFlow.LANDED) 0f else 1f"))
        val appUi = source("ui/App.kt")
        assertFalse(appUi.contains("WaterFlow.miniBarHandover(playerExpand.value)"))
        assertTrue(appUi.contains("FlowBounds.miniCard = com.velomusic.app.ui.WaterFlow.restingDockRect("))
    }

    // ---- 5. the artist page follows the picture ------------------------------------------

    @Test
    fun theArtistTonesFollowThePictureHueWithoutViolet() {
        // No picture colour: the plain paper and a neutral ink - never violet.
        assertEquals(Color(0xFFFFFFFF), ArtistField.paper(null, false))
        assertEquals(Color(0xFF0D0E12), ArtistField.paper(null, true))
        assertFalse("no violet accent", ArtistField.accent(null, false) == Color(0xFF7C3AED))
        assertTrue(ArtistField.contrast(ArtistField.accent(null, false), ArtistField.onAccent(null, false)) >= 4.5f)

        val seeds = listOf(0xFF2F6BD8, 0xFFE75B9A, 0xFF2FA35C, 0xFFF2C230, 0xFFFF8A2B, 0xFF8E4EC6)
        seeds.forEach { argb ->
            val seed = Color(argb.toInt())
            for (dark in listOf(false, true)) {
                val paper = ArtistField.paper(seed, dark)
                val accent = ArtistField.accent(seed, dark)
                val onAccent = ArtistField.onAccent(seed, dark)
                // The paper keeps the picture's hue (as PlayerField does).
                assertTrue(PlayerField.hueOf(paper) - PlayerField.hueOf(seed) < 6f || PlayerField.hueOf(paper) > 354f)
                // The accent is a harmonious tone of the same hue - not the violet brand colour.
                assertFalse(accent == Color(0xFF7C3AED))
                val dh = abs(PlayerField.hueOf(accent) - PlayerField.hueOf(seed))
                assertTrue("hue follows the seed", dh < 6f || dh > 354f)
                // Readability: page ink on the paper, accent on the paper, and the accent's
                // own ink on the accent - all at least 4.5:1 (the tones keep 7:1 and 9:1).
                val pageInk = if (dark) Color(0xFFFFFFFF) else Color(0xFF0D0D12)
                assertTrue("paper ink contrast", ArtistField.contrast(pageInk, paper) >= 4.5f)
                assertTrue("accent on paper", ArtistField.contrast(accent, paper) >= 4.5f)
                assertTrue("ink on accent", ArtistField.contrast(onAccent, accent) >= 4.5f)
            }
        }
    }

    @Test
    fun theArtistPageRecoloursFromTheLoadedBitmapAndDropsViolet() {
        val screen = source("ui/ArtistScreen.kt")
        // The seed comes from the bitmap that really loaded, again whenever the loaded url
        // changes (thumbnail -> real profile picture). v2.15.31: one guarded sample pass
        // (sampleFromDrawable) covers seed + bottom edge + top band, cached per url.
        assertTrue(screen.contains("var sample by remember { mutableStateOf<ArtistSample?>(null) }"))
        assertTrue(screen.contains("var sampledUrl by remember { mutableStateOf<String?>(null) }"))
        assertTrue(screen.contains("if (url != null && colors != null) {"))
        assertTrue(screen.contains("ArtistSeed.sampleFromDrawable(loaded)"))
        assertTrue(screen.contains("onSuccess = { state ->"))
        assertTrue(screen.contains("val artistColors = rememberArtistField(seed, Velo.isDark)"))
        val accent = source("ui/ArtistAccent.kt")
        assertTrue(accent.contains("fun rememberArtistField(seed: Color?, dark: Boolean): ArtistFieldColors"))
        assertTrue(accent.contains("CubicBezierEasing(0.22f, 1f, 0.36f, 1f)"))
        assertTrue(accent.contains("tween(560, easing = ease)"))
        assertTrue(accent.contains("PlayerField.field(seed, dark)"))
        assertTrue(accent.contains("CoverSeed.pick(pixels, width, height)"))
        // No violet point left anywhere on the artist page.
        assertFalse(screen.contains("VeloViolet"))
        assertFalse(screen.contains("0xFF7C3AED"))
        // The follow heart is the player's own heart vector, square 1:1 at 21dp.
        assertTrue(screen.contains("if (following) VeloIcons.Heart else VeloIcons.HeartOutline"))
        assertTrue(screen.contains(".size(21.dp)"))
        assertTrue(screen.contains(".size(48.dp)"))
        // (the classic heart uses the very same vectors on the player's side)
        assertTrue(source("ui/PlayerScreen.kt").contains("if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline"))
    }
}
