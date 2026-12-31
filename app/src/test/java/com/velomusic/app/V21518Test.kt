package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.Lyrics
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.net.Translate
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.ui.NavSpec
import com.velomusic.app.ui.PhoneView
import com.velomusic.app.ui.PlayerFullBleed
import com.velomusic.app.ui.PlayerPages
import com.velomusic.app.ui.PlayerPalette
import com.velomusic.app.ui.PlayerPill
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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
        assertEquals("2.15.27", BuildConfig.VERSION_NAME)
        assertEquals(82, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 82"))
        assertTrue(gradle.contains("versionName = \"2.15.27\""))
        assertTrue(
            File(app, "release-notes-2.15.27.md").isFile ||
                File("release-notes-2.15.27.md").isFile ||
                File("../release-notes-2.15.27.md").isFile ||
                File("../../release-notes-2.15.27.md").isFile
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

        // The header scrim: thin black (v2.15.20: 0.46 over the artwork from the very top) to
        // transparent by the header's foot.
        assertEquals(0.46f, PlayerFullBleed.TOP_SCRIM_ALPHA, 0.001f)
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
        assertTrue(ui.contains("PlayerFullBleed.topScrimStops()"))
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
        // Water Flow: the flying cover sits above the page and steps aside at LANDED
        // (v2.15.24: one opaque cover on the card's own 0 -> 0.04 alpha, no cross-fade).
        assertTrue(ui.contains("alpha = if (raw >= WaterFlow.LANDED) 0f else WaterFlow.cardAlpha(raw)"))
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
        // v2.15.27: the capsule and the round search key no longer carry their own recipe
        // (#161820E6 / 30dp / 1dp rim). navGlass delegates to the shared glass() modifier at
        // the collapsed mini player's strength (GlassBarStyle), so the two bars are one set.
        assertTrue(appUi.contains("GlassBarStyle.BLUR_RADIUS_DP.dp"))
        assertTrue(appUi.contains("GlassBarStyle.BORDER_WIDTH_DP.dp"))
        assertTrue(appUi.contains("GlassBarStyle.BORDER_ALPHA"))
        assertTrue(appUi.contains("glass(\n        shape = shape,"))
        assertFalse(appUi.contains("0xFF161820"))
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
        // v2.15.19: 탐색 left the capsule (the round search key opens it), so four remain.
        assertEquals(4, NavSpec.TAB_COUNT)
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

    // ---- 5. lyrics: bold words, dots off the words, Hangul over romanised --------------------

    @Test
    fun theLyricsPageShowsBoldWordsAndKeepsTheDotsAboveTheFirstLine() {
        val ui = source("ui/PlayerScreen.kt")
        // v2.15.18: every lyric line is bold - the singing line ExtraBold, the rest Bold -
        // and the translation line follows at SemiBold.
        assertTrue(ui.contains("fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Bold"))
        assertTrue(ui.contains("fontWeight = FontWeight.SemiBold,\n                    maxLines = 4"))
        // The interlude dots live in the empty band above the first line, never at the centre
        // on top of the words (the old centre + 56dp dot landed on the first lyric line).
        assertTrue(ui.contains(".padding(top = (maxHeight * 0.45f - 34.dp).coerceAtLeast(4.dp))"))
        assertFalse(ui.contains(".align(Alignment.Center)\n                                .offset(y = 56.dp)"))
        assertTrue(ui.contains("Translate.skipPage(texts, LyricsRepository.isKoreanTrack(track))"))
    }

    @Test
    fun aKoreanSongTakesHangulLyricsOverARomanisedSpelling() {
        val track = Track(id = "abc", title = "체포하겠어", artist = "아일릿(ILLIT)", kind = TrackKind.MUSIC)
        assertTrue(LyricsRepository.isKoreanTrack(track))
        assertFalse(
            LyricsRepository.isKoreanTrack(
                Track(id = "x", title = "Espresso", artist = "Sabrina Carpenter", kind = TrackKind.MUSIC)
            )
        )

        val roman = Lyrics(
            lines = listOf(
                LyricLine(0, 4000, "Saekki songarak geon"),
                LyricLine(4000, 8000, "yaksogeun an haetjiman"),
                LyricLine(8000, 12000, "Jwotjana crime signs")
            ),
            source = "LRCLIB", synced = true
        )
        val hangul = Lyrics(
            lines = listOf(
                LyricLine(0, 4000, "새끼 손가락 걸은"),
                LyricLine(4000, 8000, "약속은 안 했지만"),
                LyricLine(8000, 12000, "줬잖아 crime signs")
            ),
            source = "Netease", synced = true
        )
        assertEquals(0f, LyricsRepository.hangulShare(roman.lines), 0.001f)
        assertTrue(LyricsRepository.hangulShare(hangul.lines) > 0.4f)
        // Even though LRCLIB's line timing ranks higher on its own, the Hangul file is the
        // one a Korean listener gets - whichever order the two arrive in.
        assertEquals("Netease", LyricsRepository.best(listOf(roman, hangul))?.source)
        assertEquals("Netease", LyricsRepository.best(listOf(hangul, roman))?.source)
        // And the app's own replacement rule agrees with the pick.
        assertTrue(LyricsSync.better(roman, hangul))
        assertFalse(LyricsSync.better(hangul, roman))
        // With only romanised files left, one is still shown as the last fallback.
        assertEquals("LRCLIB", LyricsRepository.best(listOf(roman))?.source)
    }

    @Test
    fun theSourceChainKeepsLookingForHangulAfterARomanisedFirstAnswer() = runBlocking {
        val roman = Lyrics(
            lines = listOf(LyricLine(0, 4000, "Saekki songarak geon")),
            source = "LRCLIB", synced = true
        )
        val hangul = Lyrics(
            lines = listOf(LyricLine(0, 4000, "새끼 손가락 걸은")),
            source = "Netease", synced = true
        )
        // The first source answers at once with a romanised spelling; a slower source has
        // real Hangul. With preferHangul the race waits for the Hangul answer.
        val picked = LyricsRepository.firstAnswer(
            listOf(
                { roman },
                { delay(60); hangul }
            ),
            timeoutMs = 1_500L,
            preferHangul = true
        )
        assertEquals("Netease", picked?.source)
        // No Hangul anywhere: the first answer still comes back as the fallback.
        val fallback = LyricsRepository.firstAnswer(
            listOf({ roman }, { delay(5_000); null }),
            timeoutMs = 200L,
            preferHangul = true
        )
        assertEquals("LRCLIB", fallback?.source)
    }

    @Test
    fun koreanAndRomanisedLyricsAreNeverMachineTranslated() {
        val koreanLines = listOf("새끼 손가락 걸은", "약속은 안 했지만")
        val romanLines = listOf("Saekki songarak geon", "yaksogeun an haetjiman")
        val englishLines = listOf("You know I love you so", "Please don't let me go")
        // The words are already Hangul: nothing to translate.
        assertTrue(Translate.skipPage(koreanLines, koreanTrack = true))
        // A Korean song whose lyrics carry no Hangul at all: a romanised spelling - the
        // machine translation of it came back as "약소근 안햇지만 함께하는 색기송가락".
        assertTrue(Translate.skipPage(romanLines, koreanTrack = true))
        // An English song is translated as before.
        assertFalse(Translate.skipPage(englishLines, koreanTrack = false))
        // A mixed Korean/English Korean song is not skipped as a page: the per-line rule
        // already leaves the Hangul lines alone and translates only the English ones.
        assertFalse(Translate.skipPage(koreanLines + "Baby hold me tight", koreanTrack = true))
    }

    @Test
    fun theHangulPreferenceIsWiredThroughLrclibAndTheChain() {
        val repo = source("net/LyricsRepository.kt")
        assertTrue(repo.contains("fun isKoreanTrack(track: Track?)"))
        assertTrue(repo.contains("fun hangulShare(lines: List<LyricLine>)"))
        assertTrue(repo.contains("fun hangulShareText(raw: String)"))
        assertTrue(repo.contains("wantHangul = korean"))
        assertTrue(repo.contains("val koreanScore = score + 40.0 * share"))
        assertTrue(repo.contains("val chosen = (if (wantHangul) hangulBest ?: best else best) ?: return null"))
        assertTrue(repo.contains("preferHangul = koreanSong"))
        assertTrue(repo.contains("while (firstHangul == null)"))
        assertTrue(repo.contains("val first = firstHangul ?: firstAny"))
        val tr = source("net/Translate.kt")
        assertTrue(tr.contains("fun skipPage(texts: List<String>, koreanTrack: Boolean): Boolean"))
        val sync = source("player/LyricsSync.kt")
        assertTrue(sync.contains("LyricsRepository.hangulShare(candidate.lines)"))
    }

    // ---- 6. the v2.15.17 safeguards are still in place ---------------------------------------

    @Test
    fun theSafeguardsOf21517AreUntouched() {
        assertTrue(File(app, "src/main/java/com/velomusic/app/data/LibraryBackup.kt").isFile)
        assertTrue(source("data/LkAuth.kt").contains(":snap:"))
        assertTrue(source("data/SyncProfiles.kt").contains("remoteShrinkLoss"))
        assertTrue(source("ui/ArtistScreen.kt").contains("clipToBounds()"))
    }
}
