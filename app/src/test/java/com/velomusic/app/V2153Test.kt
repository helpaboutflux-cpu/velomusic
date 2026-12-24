package com.velomusic.app

import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.Lyrics
import com.velomusic.app.net.LyricsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.3: the lyric source labels v2.15.1 had removed are back - except Apple Music.
 *
 *  1. Apple Music (Better Lyrics TTML) is the only source whose name stays hidden: the
 *     header reads "준비됨" and the provider is left out of the source list;
 *  2. every other provider (LRCLIB, Netease, KuGou, QQ Music, lyrics.ovh, YouTube) shows
 *     its name again in the header, the tablet strip, the source list and the plain-lyric
 *     suffix, the way v2.15.0 did;
 *  3. the source panel is wired on both the phone and the tablet layouts.
 */
class V2153Test {

    private fun source(path: String): String = listOf(
        "src/main/java/com/velomusic/app/$path",
        "app/src/main/java/com/velomusic/app/$path"
    ).map(::File).firstOrNull { it.isFile }?.readText() ?: error("$path not found")

    private fun gradle(): String = listOf("build.gradle.kts", "app/build.gradle.kts")
        .map(::File).firstOrNull { it.isFile }?.readText() ?: error("gradle not found")

    private fun lyricsOf(source: String) = Lyrics(
        lines = listOf(LyricLine(startMs = 0L, endMs = 1000L, text = "la")),
        source = source,
        synced = true
    )

    private fun offer(name: String, lyrics: Lyrics? = null) = LyricsRepository.SourceOffer(
        name = name,
        lyrics = lyrics,
        state = if (lyrics == null) "가사 없음" else LyricsRepository.stateOf(lyrics),
        label = LyricsRepository.displayName(name)
    )

    // ---- 1. Apple Music alone is hidden ------------------------------------

    @Test
    fun appleMusicIsTheOnlyHiddenSource() {
        assertTrue(LyricsRepository.hidesSource("Apple Music"))
        assertTrue("case does not matter", LyricsRepository.hidesSource("apple music"))
        assertTrue("surrounding spaces do not matter", LyricsRepository.hidesSource("  Apple Music  "))
        assertTrue("a decorated Apple key is still Apple", LyricsRepository.hidesSource("Apple Music (Better Lyrics)"))
        assertFalse(LyricsRepository.hidesSource(null))
        assertFalse(LyricsRepository.hidesSource(""))
        assertFalse(LyricsRepository.hidesSource("   "))
    }

    @Test
    fun everyOtherProviderIsVisible() {
        val shown = listOf(
            "LRCLIB", "Netease", "Kugou", "QQ Music", "lyrics.ovh",
            "YouTube 자막", "YouTube 자동 자막", "YouTube 뮤직", "Musixmatch"
        )
        shown.forEach { assertFalse("$it must stay visible", LyricsRepository.hidesSource(it)) }
        assertEquals("LRCLIB", LyricsRepository.visibleSource("LRCLIB"))
        assertEquals("Netease", LyricsRepository.visibleSource("Netease"))
        assertEquals("Kugou", LyricsRepository.visibleSource("Kugou"))
        assertEquals("QQ Music", LyricsRepository.visibleSource("QQ Music"))
        assertEquals("lyrics.ovh", LyricsRepository.visibleSource("lyrics.ovh"))
        assertEquals("YouTube 자막", LyricsRepository.visibleSource("YouTube 자막"))
    }

    @Test
    fun visibleSourceIsNullForAppleMusicAndEmptyInput() {
        assertNull(LyricsRepository.visibleSource("Apple Music"))
        assertNull(LyricsRepository.visibleSource("apple music"))
        assertNull(LyricsRepository.visibleSource(null))
        assertNull(LyricsRepository.visibleSource(""))
        assertNull(LyricsRepository.visibleSource("   "))
    }

    @Test
    fun visibleSourcesLeavesAppleMusicOutOfTheList() {
        val offers = LyricsRepository.providerOrder.map { offer(it) }
        val listed = LyricsRepository.visibleSources(offers)
        assertFalse(listed.any { it.name == "Apple Music" })
        assertEquals(LyricsRepository.providerOrder.size - 1, listed.size)
        assertEquals(
            listOf("LRCLIB", "Netease", "Kugou", "QQ Music", "lyrics.ovh", "YouTube 자막", "YouTube 뮤직"),
            listed.map { it.name }
        )
        // An Apple Music offer that answered (word timing) is filtered out just the same.
        val answered = offers.map {
            if (it.name == "Apple Music") offer(it.name, lyricsOf("Apple Music")) else it
        }
        assertTrue(answered.any { it.name == "Apple Music" && it.lyrics != null })
        assertFalse(LyricsRepository.visibleSources(answered).any { it.name == "Apple Music" })
        // The list is untouched when Apple Music was never in it.
        val others = offers.filter { it.name != "Apple Music" }
        assertEquals(others, LyricsRepository.visibleSources(others))
    }

    // ---- 2. the lyrics UI shows the provider again -------------------------

    @Test
    fun providerHeaderPinAndSourceListAreBack() {
        val ui = source("ui/PlayerScreen.kt")
        assertTrue("provider header", ui.contains("\"가사 제공처\""))
        assertTrue("source pin", ui.contains("\"출처 고정\""))
        assertTrue("pinned source pin", ui.contains("\"출처 고정됨\""))
        assertTrue("source list heading", ui.contains("\"소스\""))
        assertTrue("other-sources list", ui.contains("\"다른 출처\""))
        assertTrue("source row", ui.contains("private fun LyricsSourceRow("))
        assertTrue("auto row names its provider", ui.contains("\"자동 (\${LyricsRepository.displayName(shownSource)})\""))
        assertTrue("source list hides Apple Music", ui.contains("LyricsRepository.visibleSources(sources)"))
        assertTrue("header reads the visible source", ui.contains("LyricsRepository.visibleSource(lyrics?.source)"))
    }

    @Test
    fun appleMusicReadsReadyInsteadOfItsName() {
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("val shownSource = LyricsRepository.visibleSource(lyrics?.source)"))
        assertTrue("Apple Music never shows its name in the header", ui.contains("shownSource == null -> \"준비됨\""))
        assertTrue("the header label stays plain for Apple Music", ui.contains("if (appleSource) \"가사\" else \"가사 제공처\""))
        assertTrue("the tablet strip falls back to 가사 for Apple Music", ui.contains("LyricsRepository.visibleSource(source) ?: \"가사\""))
        assertTrue("the auto row never names Apple Music", !ui.contains("\"자동 (\${LyricsRepository.displayName(lyrics.source)})\""))
    }

    @Test
    fun plainLyricSuffixNamesTheProviderExceptAppleMusic() {
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("val plainSource = LyricsRepository.visibleSource(lyrics.source)"))
        assertTrue(ui.contains("if (plainSource != null) \"시간 정보가 없는 가사입니다 · \$plainSource\""))
        assertTrue(ui.contains("else \"시간 정보가 없는 가사입니다\""))
    }

    @Test
    fun sourcePanelIsWiredOnPhoneAndTablet() {
        val ui = source("ui/PlayerScreen.kt")
        val wired = Regex(
            "sources = sources,\\s*\\n\\s*lockedSource = lockedSource,\\s*\\n\\s*onChooseSource = onChooseSource,\\s*\\n\\s*onChooseAuto = onChooseAuto,"
        ).findAll(ui).count()
        assertTrue("both LyricsInfoPanel call sites receive the source list (found $wired)", wired >= 2)
        assertTrue("the tablet strip receives the source", ui.contains("LyricsInfoStrip(\n                    source = lyrics?.source,"))
        assertTrue("the strip takes a source", ui.contains("private fun LyricsInfoStrip(\n    source: String?,"))
        assertTrue("the strip keeps the pin", ui.contains("SyncStep(if (pinned != null) \"고정됨\" else \"고정\")"))
    }

    @Test
    fun phoneLyricsHeaderShowsTheProviderBesideTheArtist() {
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("val headerSource = LyricsRepository.visibleSource(lyrics?.source)"))
        assertTrue(ui.contains("if (view == PhoneView.Lyrics && headerSource != null)"))
        assertTrue(ui.contains("Text(\n                                        headerSource,"))
    }

    // ---- version -----------------------------------------------------------

    @Test
    fun thisBuildIs2153() {
        val text = gradle()
        assertTrue(text.contains("versionCode = 67"))
        assertTrue(text.contains("versionName = \"2.15.12\""))
    }
}
