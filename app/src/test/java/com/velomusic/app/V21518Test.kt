package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.ui.NavSpec
import com.velomusic.app.ui.PhoneView
import com.velomusic.app.ui.PlayerFullBleed
import com.velomusic.app.ui.PlayerPages
import com.velomusic.app.ui.PlayerPalette
import com.velomusic.app.ui.PlayerPill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.18 — 플레이어 4B 풀블리드 웜 라이트 페이드 개편(#F5F3EF / #0E0F13, 58% 히어로,
 * 8단 페이드, 5키 컨트롤, 하단 쓸어넘기기 드로어·페이지 도트)와 Velo Store 6번 하단
 * 플로팅 글래스 캡슐 바 + 분리형 검색 키.
 */
class V21518Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21518() {
        assertEquals("2.15.18", BuildConfig.VERSION_NAME)
        assertEquals(73, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 73"))
        assertTrue(gradle.contains("versionName = \"2.15.18\""))
        assertTrue(
            File(app, "release-notes-2.15.18.md").isFile ||
                File("release-notes-2.15.18.md").isFile ||
                File("../release-notes-2.15.18.md").isFile ||
                File("../../release-notes-2.15.18.md").isFile
        )
    }

    // ---- 1. the 4B field, play key and fade -----------------------------------------------

    @Test
    fun the4BFieldIsWarmAlabasterLightAndDeepCharcoalDark() {
        assertEquals(0xFFF5F3EF.toLong(), PlayerFullBleed.LIGHT_FIELD)
        assertEquals(0xFF0E0F13.toLong(), PlayerFullBleed.DARK_FIELD)
        assertEquals(Color(0xFFF5F3EF), PlayerPalette.light.Field)
        assertEquals(Color(0xFF0E0F13), PlayerPalette.dark.Field)
        // The solid round play key: #18181B with a white glyph in light, white with a dark
        // glyph in dark.
        assertEquals(Color(0xFF18181B), PlayerPalette.light.PlayFill)
        assertEquals(Color(0xFFFFFFFF), PlayerPalette.light.OnPlay)
        assertEquals(Color(0xFFFFFFFF), PlayerPalette.dark.PlayFill)
        assertEquals(Color(0xFF0E0F13), PlayerPalette.dark.OnPlay)
        assertTrue(PlayerPalette.light.FieldSheet != PlayerPalette.light.Field)
        assertTrue(PlayerPalette.dark.FieldSheet != PlayerPalette.dark.Field)
    }

    @Test
    fun theHeroTakesFiftyEightPercentAndMeltsIntoTheField() {
        assertTrue(PlayerFullBleed.HERO_FRACTION in 0.56f..0.60f)
        // On a tall phone the hero is 58% of the screen.
        assertEquals(830f * PlayerFullBleed.HERO_FRACTION, PlayerFullBleed.heroHeightDp(830f, 27f), 0.01f)
        // A short screen gives up hero height before it lets the title run under the controls.
        val short = PlayerFullBleed.heroHeightDp(640f, 27f)
        assertTrue(short <= 640f - 27f - PlayerFullBleed.RESERVED_BELOW_DP + 0.01f)
        assertTrue(short >= PlayerFullBleed.MIN_HERO_DP)

        // The fade: multi-step, monotonic, starting invisible and ending exactly at the field.
        val stops = PlayerFullBleed.FADE_STOPS
        assertTrue("multi-step gradient", stops.size >= 6)
        assertEquals(0f, stops.first().first, 0f)
        assertEquals(1f, stops.last().first, 0f)
        assertEquals(1f, stops.last().second, 0f)
        assertTrue(stops.first().second < 0.01f)
        var prevAt = -1f
        var prevAlpha = -1f
        stops.forEach { (at, alpha) ->
            assertTrue(at > prevAt)
            assertTrue(alpha >= prevAlpha)
            prevAt = at
            prevAlpha = alpha
        }
        val field = Color(PlayerFullBleed.LIGHT_FIELD)
        val colors = PlayerFullBleed.fadeStops(field)
        assertEquals(stops.size, colors.size)
        assertEquals(field, colors.last().second)
        assertEquals(0f, colors.first().second.alpha, 0.001f)
        assertTrue(PlayerFullBleed.FADE_START > 0.4f && PlayerFullBleed.FADE_START < 0.9f)

        // The header scrim: faint black (0.28) to transparent.
        assertEquals(0.28f, PlayerFullBleed.TOP_SCRIM_ALPHA, 0.001f)
        assertEquals(0f, PlayerFullBleed.TOP_SCRIM_STOPS.last().second, 0.001f)
    }

    // ---- 2. the drawer's gesture ----------------------------------------------------------

    @Test
    fun theDrawerOpensOnAnUpwardPullAndStepsOnASidewaysFlick() {
        assertTrue(PlayerPill.lifts(-PlayerPill.SWIPE_PX - 1f))
        assertFalse(PlayerPill.lifts(-20f))
        assertFalse(PlayerPill.lifts(120f))
        assertEquals(1, PlayerPill.step(-PlayerPill.SWIPE_PX - 1f))
        assertEquals(-1, PlayerPill.step(PlayerPill.SWIPE_PX + 1f))
        assertEquals(0, PlayerPill.step(-20f))
        // The tour still holds all five pages, the player first.
        assertEquals(5, PlayerPages.order.size)
        assertEquals(PhoneView.Player, PlayerPages.order.first())
    }

    // ---- 3. the 4B cover source ------------------------------------------------------------

    @Test
    fun theCoverIsThe4BFullBleedLayout() {
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("PlayerFullBleed.heroHeightDp("))
        assertTrue(ui.contains(".background(Velo.Field)"))
        assertTrue(ui.contains("FullBleedHero("))
        assertTrue(ui.contains("FullBleedFade("))
        assertTrue(ui.contains("PlayerFullBleed.fadeStops(field)"))
        assertTrue(ui.contains("PlayerFullBleed.TOP_SCRIM_STOPS"))
        assertTrue(ui.contains("Player4BHeader("))
        assertTrue(ui.contains("\"VeloMusic\""))
        assertTrue(ui.contains("Player4BTitleRow("))
        assertTrue(ui.contains("VeloIcons.HeartOutline"))
        // The bottom handle drawer: caption, page dots and the existing gestures.
        assertTrue(ui.contains("Player4BDrawer("))
        assertTrue(ui.contains("위로 쓸어올려 가사 · 대기열"))
        assertTrue(ui.contains("PlayerPages.order"))
        assertTrue(ui.contains("PlayerPill.lifts(travelledY)"))
        // The solid round play key and the five key row.
        assertTrue(ui.contains(".background(Velo.PlayFill)"))
        assertTrue(ui.contains("tint = Velo.OnPlay"))
        assertTrue(ui.contains("VeloIcons.Shuffle"))
        assertTrue(ui.contains("VeloIcons.PreviousFill"))
        assertTrue(ui.contains("VeloIcons.NextFill"))
        assertTrue(ui.contains("VeloIcons.RepeatOne"))
        assertTrue(ui.contains("PlaybackManager.toggleShuffle()"))
        assertTrue(ui.contains("PlaybackManager.cycleRepeat()"))
        // The seek line prints the total time, not the remainder.
        assertTrue(ui.contains("formatTime(duration)"))
        assertFalse(ui.contains("(\"-\" + formatTime((duration - playhead.second)"))
        // The artist name is never underlined.
        assertFalse(ui.contains("TextDecoration.Underline"))
        // Water Flow: the flying cover sits above the page and steps aside at LANDED.
        assertTrue(ui.contains("alpha = if (raw >= WaterFlow.LANDED) 0f else 1f"))
        assertTrue(ui.contains("WaterFlow.fullCoverAlpha(flow.value)"))
        // Tablet gets the same field and hero.
        assertTrue(ui.contains("Modifier.fillMaxSize().background(Velo.Field)"))
        // The old page hint pill still serves the other pages.
        assertTrue(ui.contains("PlayerHintPill("))
        // The audio sheet (음질 · 음량) is still reachable: the 노래 정보 page's 음질 row
        // and a key on the tablet cover.
        assertTrue(ui.contains("InfoLine(\"음질\", codec ?: \"확인 중\", onClick = onOpenAudio)"))
        assertTrue(ui.contains("label = \"음질 설정\""))
        // No emoji anywhere in the player.
        assertTrue(ui.all { it.code < 0x1F000 })
    }

    @Test
    fun theSolidSkipIconsExist() {
        val icons = source("ui/VeloIcons.kt")
        assertTrue(icons.contains("val NextFill by lazy"))
        assertTrue(icons.contains("val PreviousFill by lazy"))
    }

    // ---- 4. the Velo Store 6 floating navigation bar ----------------------------------------

    @Test
    fun theFloatingNavBarIsVeloStoreSix() {
        val appUi = source("ui/App.kt")
        assertTrue(appUi.contains("private fun FloatingNavBar("))
        assertTrue(appUi.contains("private fun Modifier.navGlass("))
        assertTrue(appUi.contains("0xFF161820"))
        assertTrue(appUi.contains("0xE6 / 255f"))
        assertTrue(appUi.contains("NavSpec.ACCENT"))
        assertTrue(appUi.contains("NavSpec.SEARCH_SIZE_DP"))
        assertTrue(appUi.contains("VeloIcons.Search"))
        assertTrue(appUi.contains("onSelect(Tab.Search)"))
        assertTrue(appUi.contains("SearchFocus.bump()"))
        assertTrue(appUi.contains("Text(\n                                t.label,"))
        assertTrue(appUi.contains(".height(NavSpec.BAR_HEIGHT_DP.dp)"))
        assertTrue(appUi.contains("TapTrigger()"))
        // The design's violet and the search key's size.
        assertEquals(0xFF7C3AED.toInt(), NavSpec.ACCENT)
        assertEquals(5, NavSpec.TAB_COUNT)
        assertTrue(NavSpec.SHOW_LABELS)
        assertEquals(56f, NavSpec.SEARCH_SIZE_DP, 0.01f)
        // The five destinations are the real tabs, none removed.
        val enumBlock = appUi.substring(appUi.indexOf("private enum class Tab("), appUi.indexOf("object NavSpec"))
        listOf("\"홈\"", "\"탐색\"", "\"보관함\"", "\"유튜브\"", "\"나\"").forEach {
            assertTrue(it, enumBlock.contains(it))
        }
        // The list keeps clear of the floating bar stack.
        assertTrue(appUi.contains("NavStackInset = if (tablet) 24.dp else 208.dp"))
    }

    // ---- 5. the v2.15.17 safeguards are still in place ---------------------------------------

    @Test
    fun theSafeguardsOf21517AreUntouched() {
        assertTrue(File(app, "src/main/java/com/velomusic/app/data/LibraryBackup.kt").isFile)
        assertTrue(source("data/LkAuth.kt").contains(":snap:"))
        assertTrue(source("data/SyncProfiles.kt").contains("remoteShrinkLoss"))
        assertTrue(source("ui/ArtistScreen.kt").contains("clipToBounds()"))
    }
}
