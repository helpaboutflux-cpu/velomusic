package dev.lelonio.square.ui.haze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Haze v1.1.0 — the motion numbers White Labs' first work is built on:
 * the 660 ms launch intro, the 0.96 / 80 sheet spring, the 55 ms lyrics
 * stagger wave and the four-element cover morph path.
 */
class HazeMotionTest {

    @Test
    fun launchIntroIs660msWithSplitEasings() {
        assertEquals(660, HazeMotion.LAUNCH_INTRO_MS)
        assertNotEquals(HazeMotion.LAUNCH_MOVE, HazeMotion.LAUNCH_SCALE)
        assertEquals(0f, HazeMotion.launchMove(0f), 0.0001f)
        assertEquals(1f, HazeMotion.launchMove(1f), 0.0001f)
        assertEquals(0f, HazeMotion.launchSize(0f), 0.0001f)
        assertEquals(1f, HazeMotion.launchSize(1f), 0.0001f)
        // An exponential settle gets most of the way early.
        assertTrue(HazeMotion.launchSize(0.5f) > 0.75f)
        var previous = 0f
        for (step in 1..20) {
            val now = HazeMotion.launchMove(step / 20f)
            assertTrue("launch move must not go back", now >= previous)
            previous = now
        }
        assertEquals(100f, HazeMotion.launchSizeAt(0f, 100f, 20f), 0.001f)
        assertEquals(20f, HazeMotion.launchSizeAt(1f, 100f, 20f), 0.001f)
        assertEquals(1f, HazeMotion.launchBackdrop(0f), 0.001f)
        assertEquals(0f, HazeMotion.launchBackdrop(1f), 0.001f)
    }

    @Test
    fun sheetSpringIs096And80() {
        assertEquals(0.96f, HazeMotion.SHEET_DAMPING, 0.0001f)
        assertEquals(80f, HazeMotion.SHEET_STIFFNESS, 0.0001f)
        assertTrue(HazeMotion.SHEET_SPRING is androidx.compose.animation.core.FloatSpringSpec)
    }

    @Test
    fun lyricsStaggerIs55msPerLine() {
        assertEquals(55L, HazeMotion.LYRICS_STAGGER_MS)
        assertEquals(0L, HazeMotion.lyricsStaggerDelay(4, 4))
        assertEquals(55L, HazeMotion.lyricsStaggerDelay(5, 4))
        assertEquals(110L, HazeMotion.lyricsStaggerDelay(2, 4))
        assertEquals(600L, HazeMotion.lyricsStaggerDelay(0, 30))
        assertEquals(600L, HazeMotion.lyricsStaggerDelay(30, 0))
        assertEquals(0L, HazeMotion.lyricsScrollDelay(0))
        assertEquals(165L, HazeMotion.lyricsScrollDelay(3))
        assertEquals(55L, HazeMotion.lyricsScrollDelay(13))
    }

    @Test
    fun morphElementsFlyInAndOut() {
        assertEquals(0f, HazeMorphMath.elementTravel(0f), 0.001f)
        assertEquals(1f, HazeMorphMath.elementTravel(1f), 0.001f)
        assertEquals(0f, HazeMorphMath.elementAlpha(0f), 0.001f)
        assertEquals(1f, HazeMorphMath.elementAlpha(0.2f), 0.001f)
        assertEquals(0f, HazeMorphMath.elementAlpha(1f), 0.001f)
        val from = floatArrayOf(0f, 0f, 100f, 50f)
        val to = floatArrayOf(200f, 100f, 500f, 300f)
        val mid = HazeMorphMath.lerpRect(from, to, 0.5f)
        assertEquals(100f, mid[0], 0.001f)
        assertEquals(50f, mid[1], 0.001f)
        assertEquals(300f, mid[2], 0.001f)
        assertEquals(175f, mid[3], 0.001f)
        assertEquals(200f, HazeMorphMath.centerX(mid), 0.001f)
        assertEquals(112.5f, HazeMorphMath.centerY(mid), 0.001f)
        assertEquals(125f, HazeMorphMath.height(mid), 0.001f)
        assertEquals(200f, HazeMorphMath.width(mid), 0.001f)
    }

    @Test
    fun containerCornerGoesFromCardToPage() {
        assertEquals(20f, HazeMotion.containerCorner(20f, 0f, 0f), 0.001f)
        assertEquals(0f, HazeMotion.containerCorner(20f, 0f, 1f), 0.001f)
        val mid = HazeMotion.containerCorner(20f, 0f, 0.5f)
        assertTrue(mid > 0f && mid < 20f)
        assertFalse(mid.isNaN())
    }

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/$path"),
            File("app/src/main/java/$path"),
            File("../app/src/main/java/$path"),
        )
        return candidates.firstOrNull { it.exists() }?.readText()
            ?: error("could not find $path from ${File(".").absolutePath}")
    }

    @Test
    fun playerAndLyricsUseHazeMotion() {
        val morph = source("dev/lelonio/square/ui/player/PlayerMorph.kt")
        assertTrue(morph.contains("HazeMotion.SHEET_SPRING"))
        assertTrue(morph.contains("dampingRatio 0.96f, stiffness 80f"))
        val lyrics = source("dev/lelonio/square/ui/player/LyricsView.kt")
        assertTrue(lyrics.contains("HazeMotion.lyricsStaggerDelay"))
        assertTrue(lyrics.contains("HazeMotion.lyricsScrollDelay"))
        val sheet = source("dev/lelonio/square/ui/player/NowPlayingSheet.kt")
        assertTrue(sheet.contains("HazeMorphOverlay"))
        assertTrue(sheet.contains("HazeMorph.progress"))
    }
}
