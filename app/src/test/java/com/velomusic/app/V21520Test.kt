package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricMeta
import com.velomusic.app.net.Lyrics
import com.velomusic.app.ui.PlayerField
import com.velomusic.app.ui.PlayerFullBleed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * v2.15.20 — 4B 앨범 아트 위·양옆 꽉 차게(edge-to-edge), 앨범 커버 대표색을 따르는 하단 필드
 * (라이트 파스텔 / 다크 딥 톤), 가사 페이지 상단 작은 앨범 아트 잘림 수정, 가사 크레딧 필터 보강
 * (`Produced by : The Wavys`, `(Jack Brady/...)`).
 */
class V21520Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21520() {
        assertEquals("2.15.36", BuildConfig.VERSION_NAME)
        assertEquals(91, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 91"))
        assertTrue(gradle.contains("versionName = \"2.15.36\""))
        assertTrue(
            File(app, "release-notes-2.15.33.md").isFile ||
                File("release-notes-2.15.33.md").isFile ||
                File("../release-notes-2.15.33.md").isFile
        )
    }

    // ---- 1. the edge-to-edge artwork + thin top scrim ------------------------------------

    @Test
    fun theHeroIsTheArtworkFromTheVeryTopWithAThinScrimUnderTheHeader() {
        // v2.15.20: the square-under-the-header art and its ambient wash are gone. The
        // artwork itself fills the hero band: y=0 behind the status bar, 0dp left and right.
        assertFalse(File(app, "src/main/java/com/velomusic/app/ui/PlayerScreen.kt").readText()
            .contains("AMBIENT_BLUR_DP"))
        // The 58% hero rule and the 8-stop fade are kept.
        assertEquals(0.58f, PlayerFullBleed.HERO_FRACTION, 0.001f)
        assertEquals(0.66f, PlayerFullBleed.FADE_START, 0.001f)
        assertTrue(PlayerFullBleed.FADE_STOPS.size >= 6)
        assertEquals(1f, PlayerFullBleed.FADE_STOPS.last().second, 0f)
        // The thin black top scrim over status bar + header: 0.46 at the top, gone by the foot.
        assertEquals(0.46f, PlayerFullBleed.TOP_SCRIM_ALPHA, 0.001f)
        val scrim = PlayerFullBleed.TOP_SCRIM_STOPS
        assertEquals(0f, scrim.first().first, 0f)
        assertEquals(1f, scrim.last().first, 0f)
        assertEquals(0f, scrim.last().second, 0f)
        assertTrue(scrim.first().second >= 0.40f)
        val colors = PlayerFullBleed.topScrimStops()
        assertEquals(scrim.size, colors.size)
        colors.forEach { (_, c) ->
            assertEquals(0f, c.red, 0.001f)
            assertEquals(0f, c.green, 0.001f)
            assertEquals(0f, c.blue, 0.001f)
        }
        assertEquals(0f, colors.last().second.alpha, 0.001f)
    }

    @Test
    fun theHeroDrawsTheArtworkItselfEdgeToEdge() {
        val ui = source("ui/PlayerScreen.kt")
        val art = ui.substringAfter("private fun FullBleedArt(").substringBefore("/**\n * The full-bleed hero")
        // One artwork layer that fills the whole band: ArtImage is ContentScale.Crop.
        assertTrue(art.contains("ArtImage(url, Modifier.fillMaxSize(), corner = 0.dp, iconSize = 52.dp, lightweight = false)"))
        assertTrue(art.contains("FullBleedFade(field, Modifier.fillMaxSize())"))
        assertFalse(art.contains("artSideDp"))
        assertFalse(art.contains("artTopDp"))
        assertFalse(art.contains("offset("))
        // Header: white ink over the thin black scrim (legible on a bright cover too).
        val header = ui.substringAfter("private fun Player4BHeader(").substringBefore("private fun Player4BTitleRow(")
        assertTrue(header.contains("val ink = Color.White"))
        // v2.15.33: the scrim is drawn once, in the sheet's cover layer above the cover.
        val coverLayer = ui.substringAfter("private fun PhoneCoverLayer(").substringBefore("private fun ExpandedPlayerSheetContent(")
        assertTrue(coverLayer.contains("PlayerFullBleed.topScrimStops()"))
        assertFalse(header.contains("PlayerFullBleed.topScrimStops()"))
        assertTrue(header.contains("statusBarsPadding()"))
        // The cover band starts at the very top of the screen with no padding around it.
        assertTrue(ui.contains("val fullHero = WfRect.of(0f, 0f, widthPx, heroHeightPx)"))
        // The flying cover is the same artwork and the same foot fade (v2.15.24: the fade
        // comes on over coverFadeAlpha), so LANDED hands over pixel for pixel.
        val flying = ui.substringAfter("private fun PhoneCoverLayer(").substringBefore("private fun ExpandedPlayerSheetContent(")
        assertTrue(flying.contains("ArtImage(track.thumbnail, Modifier.fillMaxSize(), corner = 0.dp, iconSize = 52.dp, lightweight = false)"))
        assertTrue(flying.contains("FullBleedFade("))
        assertTrue(flying.contains("WaterFlow.coverFadeAlpha(flow.value)"))
    }

    // ---- 2. the field takes the cover's dominant colour -----------------------------------

    @Test
    fun theFieldFollowsTheCoverHueLightPastelAndDarkDeep() {
        val seed = Color(0xFF5A7FC0) // the pale blue cover (It's Me)
        val light = PlayerField.field(seed, dark = false)
        val dark = PlayerField.field(seed, dark = true)

        // Hue is kept in both modes.
        assertEquals(PlayerField.hueOf(seed), PlayerField.hueOf(light), 3f)
        assertEquals(PlayerField.hueOf(seed), PlayerField.hueOf(dark), 3f)

        // Light: a light tint with a clear chroma (v2.15.22: L 0.87, was 0.945); dark: a deep
        // rich tone instead of pure black (L 0.17, was 0.115).
        assertEquals(PlayerField.LIGHT_L, PlayerField.hsl(light)[2], 0.002f)
        assertEquals(PlayerField.DARK_L, PlayerField.hsl(dark)[2], 0.002f)
        assertTrue("light field is light enough for dark ink", luminance(light) > 0.45f)
        assertTrue("dark field is deep, not black", luminance(dark) in 0.01f..0.09f)
        assertTrue("light field keeps a clear tint", PlayerField.hsl(light)[1] in 0.30f..0.62f)
        assertTrue("dark field keeps a clear tint", PlayerField.hsl(dark)[1] in 0.25f..0.60f)

        // Contrast: dark ink on the light field, white ink on the dark field (WCAG).
        val darkInk = Color(0xFF0D0D12)
        assertTrue("light field vs dark ink", contrast(light, darkInk) >= 7f)
        assertTrue("dark field vs white ink", contrast(dark, Color.White) >= 7f)
        // And the drawer's sheet is a hair off the field, still readable.
        val lightSheet = PlayerField.sheet(seed, dark = false)
        val darkSheet = PlayerField.sheet(seed, dark = true)
        assertNotEquals(light, lightSheet)
        assertNotEquals(dark, darkSheet)
        assertEquals(PlayerField.hueOf(seed), PlayerField.hueOf(lightSheet), 3f)
        assertEquals(PlayerField.hueOf(seed), PlayerField.hueOf(darkSheet), 3f)
        assertTrue(luminance(lightSheet) > luminance(light))
        assertTrue(luminance(darkSheet) > luminance(dark))
        assertTrue(contrast(lightSheet, darkInk) >= 7f)
        assertTrue(contrast(darkSheet, Color.White) >= 7f)
    }

    @Test
    fun aGreyCoverGivesANeutralFieldAndNoCoverKeepsTheWarmFallback() {
        // A black-and-white sleeve has no hue to carry: the field stays almost neutral.
        val grey = PlayerField.field(Color(0xFF808080), dark = false)
        assertTrue(PlayerField.hsl(grey)[1] <= 0.02f)
        val greyDark = PlayerField.field(Color(0xFF808080), dark = true)
        assertTrue(PlayerField.hsl(greyDark)[1] <= 0.02f)
        // A dark or a bright cover never pulls the field's lightness with it.
        assertEquals(PlayerField.LIGHT_L, PlayerField.hsl(PlayerField.field(Color(0xFF101018), false))[2], 0.002f)
        assertEquals(PlayerField.LIGHT_L, PlayerField.hsl(PlayerField.field(Color(0xFFF8F5EC), false))[2], 0.002f)

        // No cover colour: 4B's own warm alabaster light / deep charcoal dark fallback.
        assertEquals(Color(0xFFF5F3EF), PlayerField.fallbackField(false))
        assertEquals(Color(0xFF0E0F13), PlayerField.fallbackField(true))
        assertEquals(Color(0xFFF9F7F3), PlayerField.fallbackSheet(false))
        assertEquals(Color(0xFF17181D), PlayerField.fallbackSheet(true))
    }

    @Test
    fun thePlayerFieldIsWiredThroughThePaletteAndAnimates() {
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("val fieldPair = rememberPlayerField(palette.seed, basePalette.isDark)"))
        assertTrue(ui.contains("basePalette.copy(Field = fieldPair.first, FieldSheet = fieldPair.second)"))
        assertTrue(ui.contains("LocalPlayerPalette provides playerPalette"))
        val palette = source("ui/Palette.kt")
        assertTrue(palette.contains("val seed: Color? = null"))
        // v2.15.22: the seed is the cover's own picked colour (CoverSeed) and is null when the
        // cover has no chroma at all, so the field falls back to its warm tone.
        assertTrue(palette.contains("CoverSeed.pick(pixels, w, h)"))
        assertTrue(palette.contains("fromColor(picked ?: swatch!!.rgb, seed = picked?.let { Color(it) })"))
        assertTrue(palette.contains("fun rememberPlayerField(seed: Color?, dark: Boolean)"))
        assertTrue(palette.contains("animateColorAsState("))
        // PlayerPalette is a data class so the player can copy its palette with the field.
        assertTrue(File(app, "src/main/java/com/velomusic/app/ui/PlayerPalette.kt").readText()
            .contains("data class PlayerPalette("))
        // The field still paints the pages' background, the drawer's sheet and the fade target.
        assertTrue(ui.contains(".background(Velo.Field)"))
        assertTrue(ui.contains(".background(Velo.FieldSheet)"))
        assertTrue(ui.contains("val field = Velo.Field"))
    }

    // ---- 3. the small cover of the page header is no longer clipped ------------------------

    @Test
    fun thePageHeaderKeepsTheSmallArtworkBelowTheStatusBar() {
        assertEquals(14f, PlayerFullBleed.PAGE_HEADER_TOP_DP, 0.01f)
        assertEquals(72f, PlayerFullBleed.PAGE_HEADER_HEIGHT_DP, 0.01f)
        assertEquals(72f, PlayerFullBleed.PAGE_ART_BOX_DP, 0.01f)
        assertEquals(60f, PlayerFullBleed.PAGE_ART_DP, 0.01f)
        val ui = source("ui/PlayerScreen.kt")
        // The old header row was 60dp tall and lifted 8dp: the 72dp box of the small cover
        // reached ~14dp above the status bar and its top was cut.
        assertFalse(ui.contains(".offset(y = (-8).dp)"))
        assertTrue(ui.contains("Spacer(Modifier.height(PlayerFullBleed.PAGE_HEADER_TOP_DP.dp))"))
        assertTrue(ui.contains(".height(PlayerFullBleed.PAGE_HEADER_HEIGHT_DP.dp)"))
        assertTrue(ui.contains(".size(PlayerFullBleed.PAGE_ART_BOX_DP.dp)"))
        assertTrue(ui.contains("Modifier.size(PlayerFullBleed.PAGE_ART_DP.dp)"))
        // The header still sits under statusBarsPadding, and the 48dp heart / close targets
        // of the page header are untouched (they were confirmed working on device).
        assertTrue(ui.contains(".statusBarsPadding()\n                    .padding(horizontal = 24.dp)"))
        assertTrue(ui.contains("hitSize = 48.dp"))
        assertTrue(ui.contains("track?.let(callbacks.onToggleFavorite)"))
    }

    // ---- 4. lyric credits: the colon after "by" and the bracketed name list ----------------

    @Test
    fun producedByWithAColonAndTheBracketedNameListAreDropped() {
        val lines = listOf(
            LyricLine(0, 25, "It's Me - ILLIT (아일릿)"),
            LyricLine(26, 25, "词：Jack Brady/Jordan Roman/Sorana/Rollo/The Deep/youra"),
            LyricLine(52, 25, "曲：Jack Brady/Jordan Roman/Sorana/Rollo/The Deep/youra"),
            LyricLine(79, 19, "Produced by：The Wavys"),
            LyricLine(98, 25, "(Jack Brady/Jordan Roman/Sorana/Rollo/The Deep/유라(youra))"),
            LyricLine(124, 19, "Keyboard：Jack Brady/Jordan Roman"),
            LyricLine(144, 19, "Piano：Jack Brady/Jordan Roman"),
            LyricLine(164, 19, "Synthesizer：Jack Brady/Jordan Roman"),
            LyricLine(183, 25, "Drum Programming：Jack Brady/Jordan Roman"),
            LyricLine(209, 12, "Background Vocals：MINJU/Sorana/Rollo"),
            LyricLine(223, 25, "Gang Vocals：Jack Brady/Jordan Roman/Sorana/Rollo"),
            LyricLine(249, 19, "Vocal Arrangement：dyvahh/Slow Rabbit/신쿵"),
            LyricLine(268, 45, "Digital Editing：dyvahh @ diver studio/Slow Rabbit @ Carrot Express/신쿵"),
            LyricLine(314, 45, "Recording Engineers：김수정/손유정/양하정/이동근 @ HYBE Studio/Slow Rabbit @ Carrot Express"),
            LyricLine(360, 72, "Mix Engineer：Tom Norris @ Snackworld, Los Angeles, CA (Assisted by Victor Verpillat)"),
            LyricLine(433, 729, "Who's your bias?"),
            LyricLine(1162, 731, "I'm your bias")
        )
        val track = Track(id = "itsme", title = "It's Me", artist = "아일릿", kind = TrackKind.MUSIC)
        val kept = LyricMeta.clean(Lyrics(lines, "Kugou", true), track).lines
        assertEquals(listOf("Who's your bias?", "I'm your bias"), kept.map { it.text })

        // The half-width colon with spaces around it: "Produced by : The Wavys".
        assertTrue(LyricMeta.isCreditLine("Produced by : The Wavys"))
        assertTrue(LyricMeta.isCreditLine("Produced by：The Wavys"))
        assertTrue(LyricMeta.isCreditLine("Produced by The Wavys"))
        assertTrue(LyricMeta.isCreditLine("Arranged by : Someone"))
        // A credit label with spaces around its colon.
        assertTrue(LyricMeta.isCreditLine("Mix Engineer : Tom Norris"))
        assertTrue(LyricMeta.isCreditLine("Keyboard : Jack Brady"))
        assertTrue(LyricMeta.isCreditLine("Drum Programming : Jack Brady"))

        // The bracketed slash list, on its own and straight after a credit line.
        assertTrue(LyricMeta.isParenNameList("(Jack Brady/Jordan Roman/Sorana/Rollo/The Deep/유라(youra))"))
        assertTrue(LyricMeta.isParenNameList("(Jack Brady/Jordan Roman)"))
        assertFalse(LyricMeta.isParenNameList("(Oh, I love you)"))
        assertFalse(LyricMeta.isParenNameList("I love you (so much)"))
        assertFalse(LyricMeta.isParenNameList("(Hold up - don't say a word.)"))
        val afterCredit = listOf(
            LyricLine(0, 1000, "Produced by : The Wavys"),
            LyricLine(1000, 2000, "(Someone Without A Slash)"),
            LyricLine(2000, 3000, "real lyric")
        )
        assertEquals(listOf("real lyric"), LyricMeta.cleanLines(afterCredit).map { it.text })

        // The translator never receives them either: their slots go out empty.
        val sent = LyricMeta.translateTexts(
            listOf(
                LyricLine(0, 1, "Produced by : The Wavys"),
                LyricLine(1, 2, "(Jack Brady/Jordan Roman/Sorana/Rollo)"),
                LyricLine(2, 3, "Who's your bias?"),
                LyricLine(3, 4, "I'm your bias")
            )
        )
        assertEquals(listOf("", "", "Who's your bias?", "I'm your bias"), sent)
    }

    @Test
    fun the21519CreditRegressionsStillHold() {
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
        // A lyrical first line with a dash is not a heading and is kept.
        val lyric = listOf(LyricLine(0, 2000, "Hold up - don't say a word"), LyricLine(2000, 4000, "체포하겠어"))
        assertEquals(2, LyricMeta.cleanLines(lyric, listOf("체포하겠어"), listOf("아일릿(ILLIT)")).size)
        // A file that holds nothing but credits keeps its original lines.
        val onlyMeta = listOf(LyricLine(0, 1000, "작사: 누군가"), LyricLine(1000, 2000, "Lyrics by someone"))
        assertEquals(onlyMeta, LyricMeta.cleanLines(onlyMeta))
        assertFalse(LyricMeta.isCreditLine("체포하겠어"))
        assertFalse(LyricMeta.isCreditLine("Who's your bias?"))
        assertFalse(LyricMeta.isCreditLine("I'm your bias"))
    }

    // ---- 5. the live lyric preview on the 4B drawer ----------------------------------------

    @Test
    fun theCoverDrawerShowsTheLiveLyricPreviewAgain() {
        val ui = source("ui/PlayerScreen.kt")
        // The preview composable and its wiring into the 4B drawer.
        assertTrue(ui.contains("private fun Player4BLyricPreview("))
        assertTrue(ui.contains("Player4BLyricPreview(lines = previewLines, playhead = playhead)"))
        assertTrue(ui.contains("val previewLines = lyrics?.lines?.takeIf { it.isNotEmpty() }"))
        // The drawer is handed the lyrics that were already cleaned (LyricMeta.clean runs in
        // LyricsRepository before LyricsSync hands them over) and the playhead.
        val call = ui.substringAfter("Player4BDrawer(\n                                view = view,")
            .substringBefore(")")
        assertTrue(call.contains("lyrics = lyrics,"))
        assertTrue(call.contains("playhead = playhead,"))
        assertTrue(ui.contains("private fun Player4BDrawer(\n    view: PhoneView,\n    lyrics: Lyrics?,\n    playhead: Playhead,"))
        // The caption stands only when there are no lyrics (fallback).
        val drawer = ui.substringAfter("private fun Player4BDrawer(").substringBefore("private fun Player4BLyricPreview(")
        assertTrue(drawer.contains("if (previewLines != null) {"))
        assertTrue(drawer.contains("위로 쓸어올려 가사 · 대기열"))
        val fallback = drawer.substringAfter("} else {").substringBefore("Spacer(Modifier.height(10.dp))")
        assertTrue(fallback.contains("위로 쓸어올려 가사 · 대기열"))
        // The preview is plain text on the drawer's own gesture: no clickable of its own.
        val preview = ui.substringAfter("private fun Player4BLyricPreview(").substringBefore("private fun QualityBadge(")
        assertFalse(preview.contains("clickable"))
        assertFalse(preview.contains("pointerInput"))
        // Current line bold at full ink, the next line lighter; the field's own ink.
        assertTrue(preview.contains("fontWeight = FontWeight.Bold"))
        assertTrue(preview.contains("color = ink.copy(alpha = 0.94f)"))
        assertTrue(preview.contains("color = ink.copy(alpha = 0.50f)"))
        assertTrue(preview.contains("Lrc.activeIndex(lines, playhead.lyricMs)"))
        // v2.15.22: the two lines no longer cross-fade apart - one clipped window rolls them
        // (LyricRollSpec): the next line rises into the singing slot and is promoted.
        assertTrue(preview.contains("LyricRollSpec.WINDOW_DP.dp"))
        assertTrue(preview.contains("LyricRollSpec.activeRiseDp(p)"))
        // The page dots still follow the preview in the same drawer.
        assertTrue(drawer.contains("PlayerPages.order"))
        // Sizes: the preview's constants stay inside the drawer's old height budget.
        assertEquals(15f, PlayerFullBleed.DRAWER_LYRIC_SP, 0.01f)
        assertEquals(12.5f, PlayerFullBleed.DRAWER_NEXT_SP, 0.01f)
        assertTrue(PlayerFullBleed.DRAWER_LYRIC_TOP_DP + PlayerFullBleed.DRAWER_LYRIC_LINE_SP +
            PlayerFullBleed.DRAWER_LYRIC_GAP_DP + PlayerFullBleed.DRAWER_NEXT_LINE_SP +
            PlayerFullBleed.DRAWER_LYRIC_BOTTOM_DP <= 60f)

        // The clean lyrics are what the preview walks: after the filter the first line sung is
        // the opening line, not the credit block.
        val cleaned = LyricMeta.clean(
            Lyrics(
                listOf(
                    LyricLine(0, 25, "It's Me - ILLIT (아일릿)"),
                    LyricLine(79, 19, "Produced by：The Wavys"),
                    LyricLine(98, 25, "(Jack Brady/Jordan Roman/Sorana/Rollo/The Deep/유라(youra))"),
                    LyricLine(433, 729, "Who's your bias?"),
                    LyricLine(1162, 731, "I'm your bias")
                ),
                "Kugou", true
            ),
            Track(id = "itsme", title = "It's Me", artist = "아일릿", kind = TrackKind.MUSIC)
        ).lines
        val index = com.velomusic.app.net.Lrc.activeIndex(cleaned, 1000L)
        assertEquals(0, index)
        assertEquals("Who's your bias?", cleaned[index].text)
        assertEquals("I'm your bias", cleaned.getOrNull(index + 1)?.text)
    }

    // ---- 6. settings typo 끔리면 -> 끊기면 --------------------------------------------------

    @Test
    fun theRealtimeBlurSettingReadsTheRightWord() {
        val panels = source("ui/SettingsPanels.kt")
        // The string is written as unicode escapes in the source.
        assertFalse(panels.contains("\\ub054\\ub9ac\\uba74"))
        assertTrue(panels.contains("\\uc2a4\\ud06c\\ub864\\uc774 \\ub04a\\uae30\\uba74"))
        assertFalse(source("ui/PlayerScreen.kt").contains("\\ub054\\ub9ac\\uba74"))
    }

    // ---- helpers -------------------------------------------------------------------------

    private fun channel(c: Float): Double {
        val v = c.toDouble()
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Float {
        val r = channel(color.red)
        val g = channel(color.green)
        val b = channel(color.blue)
        return (0.2126 * r + 0.7152 * g + 0.0722 * b).toFloat()
    }

    private fun contrast(a: Color, b: Color): Float {
        val la = luminance(a).toDouble()
        val lb = luminance(b).toDouble()
        val hi = max(la, lb)
        val lo = min(la, lb)
        return ((hi + 0.05) / (lo + 0.05)).toFloat()
    }

    @Suppress("unused")
    private fun sameHue(a: Color, b: Color, tol: Float): Boolean = abs(PlayerField.hueOf(a) - PlayerField.hueOf(b)) <= tol
}
