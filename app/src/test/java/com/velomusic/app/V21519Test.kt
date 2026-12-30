package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricMeta
import com.velomusic.app.net.Lyrics
import com.velomusic.app.ui.NavSpec
import com.velomusic.app.ui.PlayerFullBleed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.19 — 4B 앨범 아트 상단 잘림 수정, 가사 크레딧·헤더 줄 필터, 하단 플로팅 바 스크림,
 * 캡슐 바 4탭(탐색 제거), 나 탭 LK 카드 슬림화 + 백업 및 복구 페이지, 풀 플레이어 좋아요 터치 수정.
 */
class V21519Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21519() {
        assertEquals("2.15.19", BuildConfig.VERSION_NAME)
        assertEquals(74, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 74"))
        assertTrue(gradle.contains("versionName = \"2.15.19\""))
        assertTrue(
            File(app, "release-notes-2.15.19.md").isFile ||
                File("release-notes-2.15.19.md").isFile ||
                File("../release-notes-2.15.19.md").isFile ||
                File("../../release-notes-2.15.19.md").isFile
        )
    }

    // ---- 1. the whole square artwork under the header --------------------------------------

    @Test
    fun theSquareArtworkStartsUnderTheHeaderAndIsNeverCut() {
        // 360 x 800 phone: the hero is the short-screen rule 453dp (58% would be 464).
        val hero = PlayerFullBleed.heroHeightDp(800f, 24f)
        val inset = PlayerFullBleed.artTopInsetDp(24f)
        assertEquals(24f + 52f + 4f, inset, 0.01f)
        val side = PlayerFullBleed.artSideDp(360f, hero, 24f)
        assertEquals(360f, side, 0.01f)
        val top = PlayerFullBleed.artTopDp(360f, hero, 24f)
        assertEquals(hero - side, top, 0.01f)
        assertTrue("the artwork's top stays below the header", top >= inset)

        // A short screen: the square shrinks to the room under the header, never above it.
        val shortHero = PlayerFullBleed.heroHeightDp(640f, 24f)
        val shortSide = PlayerFullBleed.artSideDp(360f, shortHero, 24f)
        assertTrue(shortSide in 1f..360f)
        assertEquals(shortHero - inset, shortSide, 0.01f)
        assertEquals(inset, PlayerFullBleed.artTopDp(360f, shortHero, 24f), 0.01f)

        // The ambient veil: strongest at the top (header contrast), thinner downward.
        val veil = PlayerFullBleed.AMBIENT_VEIL_STOPS
        assertEquals(0f, veil.first().first, 0f)
        assertEquals(1f, veil.last().first, 0f)
        assertTrue(veil.first().second >= 0.8f)
        var prevAt = -1f
        var prevAlpha = 2f
        veil.forEach { (at, a) ->
            assertTrue(at > prevAt)
            assertTrue(a <= prevAlpha)
            prevAt = at
            prevAlpha = a
        }
        val colors = PlayerFullBleed.veilStops(Color(PlayerFullBleed.LIGHT_FIELD))
        assertEquals(veil.size, colors.size)
        assertEquals(0f, PlayerFullBleed.headerScrimStops(Color(PlayerFullBleed.LIGHT_FIELD)).last().second.alpha, 0.001f)
    }

    @Test
    fun the4BHeroDrawsTheWholeArtworkWithAnAmbientWash() {
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("private fun FullBleedArt("))
        assertTrue(ui.contains("PlayerFullBleed.artSideDp("))
        assertTrue(ui.contains("PlayerFullBleed.artTopDp("))
        assertTrue(ui.contains("PlayerFullBleed.veilStops(field)"))
        assertTrue(ui.contains("PlayerFullBleed.AMBIENT_BLUR_DP.dp"))
        assertTrue(ui.contains("PlayerFullBleed.headerScrimStops(Velo.Field)"))
        // The header and the tablet close key now wear the field's own ink.
        assertTrue(ui.contains("val ink = Velo.PlayerInk"))
        // The flying cover draws the same hero picture, so the LANDED hand-over has no step.
        assertTrue(ui.contains("FullBleedArt(track?.thumbnail, field, Modifier.fillMaxSize())"))
        assertTrue(ui.contains("FullBleedArt(\n                old,"))
        // The 4B numbers that did not change.
        assertEquals(0.58f, PlayerFullBleed.HERO_FRACTION, 0.01f)
        assertEquals(0.66f, PlayerFullBleed.FADE_START, 0.01f)
        assertEquals(0xFFF5F3EF.toLong(), PlayerFullBleed.LIGHT_FIELD)
        assertEquals(0xFF0E0F13.toLong(), PlayerFullBleed.DARK_FIELD)
    }

    // ---- 2. the heart that did not press ---------------------------------------------------

    @Test
    fun theHeartOnTheCoverAndThePageHeaderIsClickable() {
        val ui = source("ui/PlayerScreen.kt")
        assertEquals(48f, PlayerFullBleed.HEART_BOX_DP, 0.01f)
        // The page-area pointerInput only exists while a page is open - on the cover page it
        // used to cover the title row and take the heart's touches (v2.15.19).
        assertTrue(ui.contains("if (pagesAlive) Modifier.pointerInput(view)"))
        // Both hearts are wired to the same callback and the header keys keep 48dp targets.
        assertTrue(ui.contains("track?.let(callbacks.onToggleFavorite)"))
        assertTrue(ui.contains("onToggleFavorite = callbacks.onToggleFavorite"))
        assertTrue(ui.contains("hitSize = 48.dp"))
        assertTrue(ui.contains("hitSize: Dp = size"))
        // The drag-down-to-cover gesture left the whole header row (words only now).
        assertTrue(ui.contains("// v2.15.19: the drag-down-to-cover gesture lives on the words"))
    }

    // ---- 3. lyric credits and the title heading --------------------------------------------

    @Test
    fun lyricCreditsAndTheHeadingAreDropped() {
        val lines = listOf(
            LyricLine(0, 3000, "You're Under Arrest - ILLIT"),
            LyricLine(3000, 6000, "작사: \"hitman\" bang/ Slow Rabbit/ Estratosfera/Qiri/"),
            LyricLine(6000, 9000, "作曲 : slow rabbit"),
            LyricLine(9000, 12000, "Lyrics by \"hitman\" bang"),
            LyricLine(12000, 15000, "체포하겠어 crime signs"),
            LyricLine(15000, 18000, "Hold up - don't say a word"),
            LyricLine(18000, 21000, "체포하겠어")
        )
        val track = Track(id = "illit", title = "체포하겠어", artist = "아일릿(ILLIT)", kind = TrackKind.MUSIC)
        val kept = LyricMeta.clean(Lyrics(lines, "Kugou", true), track).lines
        assertEquals(
            listOf("체포하겠어 crime signs", "Hold up - don't say a word", "체포하겠어"),
            kept.map { it.text }
        )
        assertEquals(12000L, kept.first().startMs)

        // A bare heading at the very top followed by credits is dropped even without the name.
        val bare = listOf(
            LyricLine(0, 2000, "Some Other Title - SOMEONE"),
            LyricLine(2000, 4000, "작사: 홍길동"),
            LyricLine(4000, 8000, "real lyric")
        )
        assertEquals(listOf("real lyric"), LyricMeta.cleanLines(bare).map { it.text })

        // A lyrical first line with a dash is not a heading and is kept.
        val lyric = listOf(LyricLine(0, 2000, "Hold up - don't say a word"), LyricLine(2000, 4000, "체포하겠어"))
        assertEquals(2, LyricMeta.cleanLines(lyric, listOf("체포하겠어"), listOf("아일릿(ILLIT)")).size)

        // A file that holds nothing but credits keeps its original lines.
        val onlyMeta = listOf(LyricLine(0, 1000, "작사: 누군가"), LyricLine(1000, 2000, "Lyrics by someone"))
        assertEquals(onlyMeta, LyricMeta.cleanLines(onlyMeta))

        // The translator never receives a credit line; its slot stays empty.
        assertEquals(
            listOf("", "Hello"),
            LyricMeta.translateTexts(listOf(LyricLine(0, 1, "작사: A"), LyricLine(1, 2, "Hello")))
        )
        assertTrue(LyricMeta.isCreditLine("词：某"))
        assertTrue(LyricMeta.isCreditLine("Produced by slow rabbit"))
        assertFalse(LyricMeta.isCreditLine("체포하겠어"))
    }

    @Test
    fun everyLyricAnswerIsCleanedBeforeItIsShown() {
        val repo = source("net/LyricsRepository.kt")
        assertTrue(repo.contains("val cleaned = LyricMeta.clean(result, track)"))
        assertTrue(repo.contains("?.let { LyricMeta.clean(it, track) }"))
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("LyricMeta.translateTexts(current.lines)"))
    }

    // ---- 4. four tabs, the search key, and the way back ---------------------------------------

    @Test
    fun theCapsuleCarriesFourTabsAndTheSearchKeyKeepsWorking() {
        val ui = source("ui/App.kt")
        assertEquals(4, NavSpec.TAB_COUNT)
        assertTrue(ui.contains("private val ShellTabs = listOf(Tab.Music, Tab.Library, Tab.YouTube, Tab.Me)"))
        assertTrue(ui.contains("val tabs = ShellTabs"))
        assertTrue(ui.contains("val index = tabs.indexOf(current)"))
        assertTrue(ui.contains("if (index >= 0) {"))
        assertTrue(ui.contains("onSelect(Tab.Search)"))
        assertTrue(ui.contains("SearchFocus.bump()"))
        // Back from the search page returns to the home tab instead of leaving the app.
        assertTrue(ui.contains("|| tab == Tab.Search"))
        assertTrue(ui.contains("tab == Tab.Search -> tab = Tab.Music"))
        // The search destination itself still renders the search screen.
        assertTrue(ui.contains("Tab.Search -> SearchScreen("))
        val shellTabs = ui.substringAfter("private val ShellTabs = listOf(").substringBefore(")\n")
        assertFalse(shellTabs.contains("Tab.Search"))
    }

    @Test
    fun theFloatingBarHasABottomScrimThatLetsTouchesThrough() {
        val ui = source("ui/App.kt")
        assertTrue(ui.contains("private fun BottomNavScrim("))
        assertTrue(ui.contains("BottomNavScrim(\n                rise = WaterFlow.homeProgress(intro.value),"))
        assertEquals(224f, NavSpec.SCRIM_HEIGHT_DP, 0.01f)
        val stops = NavSpec.SCRIM_STOPS
        assertEquals(0f, stops.first().second, 0.001f)
        assertEquals(1f, stops.last().second, 0.001f)
        var prevAt = -1f
        var prevA = -1f
        stops.forEach { (at, a) ->
            assertTrue(at > prevAt)
            assertTrue(a >= prevA)
            prevAt = at
            prevA = a
        }
        val scrim = ui.substringAfter("private fun BottomNavScrim(")
            .substringBefore("The main shell's floating navigation")
        assertFalse(scrim.contains("pointerInput"))
        assertFalse(scrim.contains("clickable"))
    }

    // ---- 5. the slim account card and the backup & recovery page -------------------------------

    @Test
    fun theNaTabAccountCardIsSlimAndBackupHasItsOwnPage() {
        val route = source("ui/Route.kt")
        assertTrue(route.contains("data object BackupRestore : Route"))
        val ui = source("ui/App.kt")
        assertTrue(ui.contains("route is Route.BackupRestore -> BackupRestoreScreen("))
        assertTrue(ui.contains("onOpenBackup = {"))

        val me = source("ui/MeScreen.kt")
        assertTrue(me.contains("백업 · 복구 >"))
        assertTrue(me.contains("지금 동기화"))
        assertFalse(me.contains("LibraryBackupCard"))
        assertFalse(me.contains("RecoveryPanel"))
        assertFalse(me.contains("VeloSync.recoverNow()"))
        assertFalse(me.contains("VeloSync.inspectNow()"))
        assertTrue(me.contains("private fun AccountKey("))
        assertTrue(me.contains("modifier = Modifier.weight(1f)"))

        val page = source("ui/BackupRestoreScreen.kt")
        assertTrue(page.contains("fun BackupRestoreScreen("))
        assertTrue(page.contains("SettingGroup(title = \"클라우드 동기화 · 보관함 복구\")"))
        assertTrue(page.contains("SettingGroup(title = \"오프라인 백업 파일\")"))
        assertTrue(page.contains("SettingGroup(title = \"서버 스냅샷 · 복구 진단\")"))
        assertTrue(page.contains("VeloSync.syncNow()"))
        assertTrue(page.contains("VeloSync.recoverNow()"))
        assertTrue(page.contains("VeloSync.inspectNow()"))
        assertTrue(page.contains("LibraryBackupCard(vm.library, lk?.email.orEmpty())"))
        assertTrue(page.contains("복구 진단"))
        assertTrue(page.contains("이 시점 합치기"))

        val settings = source("ui/SettingsScreen.kt")
        assertTrue(settings.contains("onOpenBackup: () -> Unit = {}"))
        assertTrue(settings.contains("onClick = onOpenBackup"))
    }

    // ---- 6. the safeguards of the previous releases stay -----------------------------------------

    @Test
    fun theSafeguardsOf21517And21518AreUntouched() {
        assertTrue(File(app, "src/main/java/com/velomusic/app/data/LibraryBackup.kt").isFile)
        assertTrue(source("data/LkAuth.kt").contains(":snap:"))
        assertTrue(source("data/SyncProfiles.kt").contains("remoteShrinkLoss"))
        assertTrue(source("net/Translate.kt").contains("fun skipPage("))
        assertTrue(source("player/LyricsSync.kt").contains("LyricsRepository.hangulShare(candidate.lines)"))
    }
}
