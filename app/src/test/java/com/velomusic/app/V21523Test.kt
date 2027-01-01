package com.velomusic.app

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.Color
import com.velomusic.app.ui.ArtistField
import com.velomusic.app.ui.ArtistSeed
import com.velomusic.app.ui.CoverSeed
import com.velomusic.app.ui.LyricRollSpec
import com.velomusic.app.ui.PlayerFullBleed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v2.15.24 — the v2.15.22 artist-page crash (emergency fix) and the 2-line rolling lyric's
 * blink:
 *
 *  1. **crash**: `ArtistScreen`'s hero `AsyncImage onSuccess` read pixels straight from Coil's
 *     result bitmap. On Android 8+ Coil decodes to `Bitmap.Config.HARDWARE` by default, and
 *     `createScaledBitmap` / `getPixels` throw on a hardware bitmap - the artist page closed
 *     about a second after it opened, the moment the hero photo arrived. The hero is now
 *     decoded with `allowHardware(false)` and the seed is read through [ArtistSeed], which
 *     copies a hardware bitmap into software ARGB_8888 first and guards every step: any
 *     unreadable, recycled or empty bitmap answers null and never throws.
 *  2. **violet dot**: `FanDaysBar` (「2일 동안 팬이에요」) wore the app-wide `Velo.Accent`
 *     (the profile colour, violet in light). It now takes the artist page's own accent.
 *  3. **lyric blink**: the rolling preview gets a fog (extra room + `BlendMode.DstIn` vertical
 *     mask in an offscreen layer), the leaving line fades on its own slow-start curve with a
 *     light whole-step blur and a 1 -> 0.96 shrink, and the first composed frame of a line
 *     change is already at the roll's start (no 1-frame flash at the top slot).
 */
@RunWith(RobolectricTestRunner::class)
class V21523Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21523() {
        assertEquals("2.15.31", BuildConfig.VERSION_NAME)
        assertEquals(86, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 86"))
        assertTrue(gradle.contains("versionName = \"2.15.31\""))
        assertTrue(
            File(app, "release-notes-2.15.31.md").isFile ||
                File("release-notes-2.15.31.md").isFile ||
                File("../release-notes-2.15.31.md").isFile ||
                File("../../release-notes-2.15.31.md").isFile
        )
    }

    // ---- 1. the crash: hardware bitmaps are copied to software and never read raw ------

    @Test
    fun theHeroIsDecodedAsSoftwareAndItsSeedIsReadThroughTheGuardedSeed() {
        val screen = source("ui/ArtistScreen.kt")
        // The hero request asks Coil for a software bitmap (allowHardware(false)).
        assertTrue(screen.contains("allowHardware = false"))
        assertTrue(screen.contains("allowHardware = false\n            )"))
        val comp = source("ui/Components.kt")
        assertTrue(comp.contains("allowHardware: Boolean = true"))
        assertTrue(comp.contains("if (!allowHardware) allowHardware(false)"))
        // onSuccess no longer touches the bitmap itself.
        val hero = screen.substringAfter("private fun ArtistHero(").substringBefore("private fun ArtistVerifiedBadge(")
        assertFalse("no raw getPixels in the hero", hero.contains("getPixels"))
        assertFalse("no raw createScaledBitmap in the hero", hero.contains("createScaledBitmap"))
        assertFalse("no raw toBitmap in the hero", hero.contains("toBitmap"))
        assertTrue(hero.contains("ArtistSeed.sampleFromDrawable(state.result.drawable)"))
        // And the page still recolours whenever a different picture finishes loading.
        assertTrue(screen.contains("if (url != null && colors != null) {"))
        assertTrue(screen.contains("var sample by remember { mutableStateOf<ArtistSample?>(null) }"))
        assertTrue(screen.contains("val artistColors = rememberArtistField(seed, Velo.isDark)"))

        val accent = source("ui/ArtistAccent.kt")
        // The hardware bitmap is copied into a software ARGB_8888 bitmap before any pixel
        // read, and every step of the read is guarded.
        assertTrue(accent.contains("fun toSoftware(source: Bitmap?): Bitmap?"))
        assertTrue(accent.contains("source.config == Bitmap.Config.HARDWARE"))
        assertTrue(accent.contains("source.copy(Bitmap.Config.ARGB_8888, false)"))
        assertTrue(accent.contains("if (source.isRecycled || source.width <= 0 || source.height <= 0)"))
        assertTrue(accent.contains("fun fromBitmap(bitmap: Bitmap?): Color? = runCatching {"))
        assertTrue(accent.contains("fun fromDrawable(drawable: Drawable?): Color? = runCatching {"))
        assertTrue(accent.contains("is BitmapDrawable -> drawable.bitmap"))
        assertTrue(accent.contains("else -> runCatching { drawable.toBitmap() }"))
        // The pixel read itself is guarded too.
        val sample = accent.substringAfter("fun sample(bitmap: Bitmap?, maxSide: Int = MAX_SIDE): Sample? {")
            .substringBefore("fun fromBitmap(")
        assertTrue(sample.contains("val soft = toSoftware(bitmap) ?: return null"))
        assertTrue(sample.contains("runCatching {"))
        assertTrue(sample.contains("small.getPixels(pixels, 0, w, 0, 0, w, h)"))
        assertTrue(sample.contains("Bitmap.createScaledBitmap(soft, w, h, true)"))
    }

    @Test
    fun theSeedOfASoftwarePictureStillReadsTheSameColour() {
        // A plain software bitmap works exactly as before: pure red -> red seed.
        val red = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val redPixels = IntArray(16 * 16) { AndroidColor.RED }
        red.setPixels(redPixels, 0, 16, 0, 0, 16, 16)
        assertEquals(Color(0xFFFF0000), ArtistSeed.fromBitmap(red))

        // A picture bigger than MAX_SIDE is shrunk and read: pure blue -> blue seed.
        val blue = Bitmap.createBitmap(240, 180, Bitmap.Config.ARGB_8888)
        val bluePixels = IntArray(240 * 180) { AndroidColor.BLUE }
        blue.setPixels(bluePixels, 0, 240, 0, 0, 240, 180)
        val sample = ArtistSeed.sample(blue)
        assertNotNull(sample)
        assertTrue(maxOf(sample!!.width, sample.height) <= ArtistSeed.MAX_SIDE)
        assertEquals(Color(0xFF0000FF), ArtistSeed.fromBitmap(blue))

        // Through the drawable Coil hands back (a BitmapDrawable).
        assertEquals(Color(0xFFFF0000), ArtistSeed.fromDrawable(BitmapDrawable(null, red)))

        // A grey picture has no chroma: the page keeps its neutral paper.
        val grey = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        grey.setPixels(IntArray(64) { AndroidColor.GRAY }, 0, 8, 0, 0, 8, 8)
        assertNull(ArtistSeed.fromBitmap(grey))
    }

    @Test
    fun anUnreadableOrRecycledBitmapNeverThrows() {
        // Nothing at all.
        assertNull(ArtistSeed.fromBitmap(null))
        assertNull(ArtistSeed.fromDrawable(null))
        assertNull(ArtistSeed.toSoftware(null))
        assertNull(ArtistSeed.sample(null))

        // A recycled bitmap: no exception, just no colour.
        val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        bmp.setPixels(IntArray(64) { AndroidColor.RED }, 0, 8, 0, 0, 8, 8)
        bmp.recycle()
        assertNull(ArtistSeed.toSoftware(bmp))
        assertNull(ArtistSeed.fromBitmap(bmp))

        // A hardware (Bitmap.Config.HARDWARE) bitmap - what Coil returns on Android 8+ -
        // is copied into a software bitmap before anything reads it, and reading it through
        // fromBitmap never throws. (Robolectric may refuse to build one; then the copy rule
        // above is covered by the source assertions.)
        val hardware = runCatching { Bitmap.createBitmap(8, 8, Bitmap.Config.HARDWARE) }.getOrNull()
        if (hardware != null) {
            val soft = ArtistSeed.toSoftware(hardware)
            assertNotNull("hardware bitmap is copied to software", soft)
            assertEquals(Bitmap.Config.ARGB_8888, soft!!.config)
            ArtistSeed.fromBitmap(hardware) // must not throw
        }

        // A pixel array that is empty / too small / overflowing answers null, not a crash.
        assertNull(ArtistSeed.pick(IntArray(0), 0, 0))
        assertNull(ArtistSeed.pick(IntArray(4), 2, 3))
        assertNull(ArtistSeed.pick(IntArray(4), Int.MAX_VALUE, 2))
        assertNull(CoverSeed.pick(IntArray(4), 2, 3))
    }

    // ---- 2. the violet dot on 「2일 동안 팬이에요」 -------------------------------------

    @Test
    fun theFanDaysBarWearsTheArtistAccentNotTheVioletAppAccent() {
        val confetti = source("ui/Confetti.kt")
        assertTrue(confetti.contains("fun FanDaysBar(days: Int, modifier: Modifier = Modifier, accent: Color = Velo.Text)"))
        assertTrue(confetti.contains(".background(accent)"))
        assertFalse("the fan bar no longer wears the app-wide (violet) accent", confetti.contains(".background(Velo.Accent)"))
        assertTrue(confetti.contains("accent: Color = Velo.Text"))

        val screen = source("ui/ArtistScreen.kt")
        assertTrue(screen.contains("FanDaysBar(days = library.followDays(artistName), accent = accent)"))
        assertFalse("no violet point left on the artist page", screen.contains("VeloViolet"))
        assertFalse(screen.contains("0xFF7C3AED"))
        // The neutral ink is the fallback when the picture gives no colour.
        assertFalse(ArtistField.accent(null, false) == Color(0xFF7C3AED))
        assertFalse(ArtistField.accent(null, true) == Color(0xFF7C3AED))
    }

    // ---- 3. the lyric roll: fog mask, slow-start leaving fade, no 1-frame flash --------

    @Test
    fun theRollWindowKeepsItsAirSoTheDrawerHeightDoesNotChange() {
        assertEquals(38f, LyricRollSpec.HEIGHT_DP, 0.01f)
        assertTrue(LyricRollSpec.FADE_TOP_DP > 0f)
        assertTrue(LyricRollSpec.FADE_BOTTOM_DP > 0f)
        assertEquals(
            LyricRollSpec.HEIGHT_DP + LyricRollSpec.FADE_TOP_DP + LyricRollSpec.FADE_BOTTOM_DP,
            LyricRollSpec.WINDOW_DP,
            0.01f
        )
        // The drawer's own spacers give the fog's air back, so the total stays the same and
        // neither spacer goes negative.
        assertTrue(PlayerFullBleed.DRAWER_LYRIC_TOP_DP >= LyricRollSpec.FADE_TOP_DP)
        assertTrue(PlayerFullBleed.DRAWER_LYRIC_BOTTOM_DP >= LyricRollSpec.FADE_BOTTOM_DP)
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("Spacer(Modifier.height((PlayerFullBleed.DRAWER_LYRIC_TOP_DP - LyricRollSpec.FADE_TOP_DP).dp))"))
        assertTrue(ui.contains("Spacer(Modifier.height((PlayerFullBleed.DRAWER_LYRIC_BOTTOM_DP - LyricRollSpec.FADE_BOTTOM_DP).dp))"))
    }

    @Test
    fun theLeavingLineFadesSlowlyWithAPointingCurveAndAWholeStepBlur() {
        // The fade still runs 1 -> 0 and never goes back up.
        assertEquals(1f, LyricRollSpec.outgoingAlpha(0f), 0.001f)
        assertEquals(0f, LyricRollSpec.outgoingAlpha(1f), 0.001f)
        var prev = 2f
        for (i in 0..40) {
            val a = LyricRollSpec.outgoingAlpha(i / 40f)
            assertTrue("monotonic", a <= prev + 0.0001f)
            assertTrue(a in 0f..1f)
            prev = a
        }
        // Slow start: the old straight 1 - p had spent 10% of the ink by p = 0.1; the new
        // curve keeps almost all of it (no abrupt drop in the first frames = no blink).
        assertTrue(LyricRollSpec.outgoingAlpha(0.1f) > 0.90f)
        assertTrue(LyricRollSpec.outgoingAlpha(0.25f) > 0.60f)
        assertTrue(LyricRollSpec.outgoingAlpha(0.95f) < 0.03f)
        assertNotNull(LyricRollSpec.OUTGOING_EASING)

        // The line also shrinks a hair as it melts into the fog.
        assertEquals(1f, LyricRollSpec.outgoingScale(0f), 0.001f)
        assertEquals(LyricRollSpec.OUTGOING_SCALE_END, LyricRollSpec.outgoingScale(1f), 0.001f)
        assertTrue(LyricRollSpec.OUTGOING_SCALE_END in 0.94f..1f)

        // The blur is quantised into whole steps (0 .. OUTGOING_BLUR_MAX_DP), never per frame.
        assertEquals(0f, LyricRollSpec.outgoingBlurDp(0f), 0.001f)
        assertEquals(LyricRollSpec.OUTGOING_BLUR_MAX_DP, LyricRollSpec.outgoingBlurDp(1f), 0.001f)
        val steps = (0..40).map { LyricRollSpec.outgoingBlurDp(it / 40f) }.distinct()
        assertTrue(steps.size <= LyricRollSpec.OUTGOING_BLUR_STEPS + 1)
        assertTrue(steps.size >= 2)
        assertTrue(LyricRollSpec.OUTGOING_BLUR_MAX_DP in 2f..8f)
        // The rest of the roll keeps v2.15.22's numbers exactly.
        assertEquals(20f, LyricRollSpec.activeRiseDp(0f), 0.001f)
        assertEquals(LyricRollSpec.PROMOTE_SCALE, LyricRollSpec.activeScale(0f), 0.001f)
        assertEquals(0.50f, LyricRollSpec.activeAlpha(0f), 0.001f)
        assertEquals(0.50f, LyricRollSpec.incomingAlpha(1f), 0.001f)
        assertEquals(460, LyricRollSpec.DURATION_MS)
    }

    @Test
    fun thePreviewDrawsTheFogMaskTheVeilAndNeverFlashesAFrameAtTheTopSlot() {
        val ui = source("ui/PlayerScreen.kt")
        val preview = ui.substringAfter("private fun Player4BLyricPreview(").substringBefore("private fun FlyingCover(")

        // The fog: extra room, clipped, drawn offscreen with a vertical DstIn gradient mask.
        assertTrue(preview.contains(".height(LyricRollSpec.WINDOW_DP.dp)"))
        assertTrue(preview.contains("CompositingStrategy.Offscreen"))
        assertTrue(preview.contains("BlendMode.DstIn"))
        assertTrue(preview.contains("Brush.verticalGradient("))
        assertTrue(preview.contains("LyricRollSpec.FADE_TOP_DP / LyricRollSpec.WINDOW_DP to Color.Black"))
        assertTrue(preview.contains("(LyricRollSpec.FADE_TOP_DP + LyricRollSpec.HEIGHT_DP) / LyricRollSpec.WINDOW_DP to Color.Black"))
        assertTrue(preview.contains(".padding(top = LyricRollSpec.FADE_TOP_DP.dp)"))

        // The leaving line: its own linear veil (the curve lives in outgoingAlpha), the shrink
        // and the whole-step blur.
        assertTrue(preview.contains("val veil = remember { Animatable(0f) }"))
        assertTrue(preview.contains("veil.animateTo(1f, tween(LyricRollSpec.DURATION_MS, easing = LinearEasing))"))
        assertTrue(preview.contains("val sc = LyricRollSpec.outgoingScale(fade)"))
        assertTrue(preview.contains("alpha = LyricRollSpec.outgoingAlpha(fade)"))
        assertTrue(preview.contains(".blur(leavingBlur.dp, BlurredEdgeTreatment.Unbounded)"))
        assertTrue(preview.contains("LyricRollSpec.outgoingBlurDp(if (settled != shownNow.value) 0f else veil.value)"))

        // No 1-frame flash: a changed `shown` reads as the roll's start before the effect
        // snaps the clocks, for the leaving row and for every row's layer.
        assertTrue(preview.contains("val starting = settled != shown"))
        assertTrue(preview.contains("val leavingLine = if (starting) settled else leaving"))
        assertTrue(preview.contains("leavingLine?.let { old ->"))
        assertEquals(
            "every row's layer falls back to progress 0 while the roll starts",
            3,
            Regex(Regex.escape("val p = if (settled != shown) 0f else roll.value")).findAll(preview).count()
        )
        // The veil is read in the layer only, never in composition every frame.
        assertFalse(preview.contains("val fade = veil.value\n"))

        // The promoted row / next line / word sweep of v2.15.22 are intact.
        assertTrue(preview.contains("if (line != null && line.hasWords && DrawerSweep.ranges(line) != null) {"))
        assertTrue(preview.contains("DrawerWordLine(line = line, playhead = playhead, ink = ink, style = style)"))
        assertFalse(preview.contains("clickable"))
        assertFalse(preview.contains("pointerInput"))
    }
}
