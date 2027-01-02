package com.velomusic.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.14.8: the glass keeps its blur and stops paying full resolution for it.
 *
 * The listener asked for the blur back in 2.14.1 and has never asked for less of it, so this
 * release does not touch what the bar looks like: the same live RenderEffect, the same tint,
 * the same radius. What it changes is the resolution the blur is *worked out at* - Haze draws
 * the strip behind each bar into its own effect layer, and that layer is now built at part of
 * the screen's pixels instead of all of them.
 *
 * The second half of the release is the R8 optimizer (`proguard-android-optimize.txt`), which
 * v2.14.6/7 could not use on the machine that built them. Everything that decides the shape
 * of the release is pinned here so a later change to either half fails this file.
 */
class V2148Test {

    private fun file(vararg names: String): String = sequenceOf(*names)
        .map(::File)
        .firstOrNull { it.isFile }?.readText() ?: error("${names.first()} not found")

    private fun glass(): String = file(
        "src/main/java/com/velomusic/app/ui/Glass.kt",
        "app/src/main/java/com/velomusic/app/ui/Glass.kt"
    )

    private fun gradle(): String = file("build.gradle.kts", "app/build.gradle.kts")

    // ---- the glass ---------------------------------------------------------

    @Test
    fun `the blur is worked out on a fraction of the pixels`() {
        val glass = glass()
        // One number for every bar, so the mini player and the tab capsule cannot drift apart.
        assertTrue(glass.contains("const val GlassBlurScale: Float = 0.6f"))
        // The scan of `hazeChild` that can carry the scale is the block overload, and the
        // scale reaches it through the modifier's own parameter.
        assertTrue(glass.contains("inputScale = HazeInputScale.Fixed("))
        assertTrue(glass.contains("blurScale: Float = GlassBlurScale"))
        assertTrue(glass.contains("HazeInputScale.Fixed(blurScale.coerceIn(0.1f, 1f))"))
        // 0.6 is past the point where a 28-36dp radius shows the sampling (Haze picks a third
        // by itself above 7dp), and still a large cut: 36% of the pixels, and the radius Haze
        // derives from them, of what the bar used before.
        val scale = 0.6f
        assertEquals(0.36f, scale * scale, 0.0001f)
        assertTrue(scale > 0.1f && scale <= 1f)
    }

    @Test
    fun `the glass still blurs for real`() {
        val glass = glass()
        // The live backdrop blur is kept: same state, same tints, same radius, no noise.
        assertTrue(glass.contains("val blur = state != null && !VeloEffects.lite"))
        assertTrue(glass.contains("tints = listOf(HazeTint(frost))"))
        assertTrue(glass.contains("blurRadius = radius"))
        assertTrue(glass.contains("noiseFactor = 0f"))
        // The frost the bar shows in both themes is untouched - and now comes from the one
        // shared recipe GlassBarStyle (v2.15.27), so every floating bar reads the same values.
        assertTrue(glass.contains("Color.White.copy(alpha = LIGHT_TINT_ALPHA)"))
        assertTrue(glass.contains("fill.copy(alpha = fill.alpha.coerceIn(DARK_TINT_MIN, DARK_TINT_MAX))"))
        assertTrue(glass.contains("object GlassBarStyle"))
    }

    @Test
    fun `the shape is clipped once, before the child`() {
        val glass = glass()
        // The block overload of `hazeChild` does not clip to the shape; the deprecated shape
        // overload it replaced was only `clip(shape).hazeChild(state, style)`. Dropping the
        // clip would let a 28dp blur spill outside the bar's rounded edge.
        // The comment above the call names both modifiers, so only the code lines count.
        val head = glass.substringAfter("val base = if (blur) {")
            .substringBefore("} else {")
            .lines()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")
        assertTrue(head.contains(".clip(shape)"))
        assertTrue(head.indexOf(".clip(shape)") < head.indexOf(".hazeChild("))
        // No shape argument left inside the child call itself.
        assertFalse(head.contains("shape = shape"))
    }

    // ---- the release -------------------------------------------------------

    @Test
    fun `the release is shrunk and optimized`() {
        val gradle = gradle()
        assertTrue(gradle.contains("versionCode = 92"))
        assertTrue(gradle.contains("versionName = \"2.15.37\""))
        assertTrue(gradle.contains("isMinifyEnabled = true"))
        assertTrue(gradle.contains("isShrinkResources = true"))
        // The optimizer pass is the difference from v2.14.6/7: the -optimize defaults, plus
        // this app's own keep rules (a default file alone would shrink with none of them).
        assertTrue(gradle.contains("getDefaultProguardFile(\"proguard-android-optimize.txt\")"))
        assertTrue(gradle.contains("proguard-rules.pro"))
        assertFalse(gradle.contains("getDefaultProguardFile(\"proguard-android.txt\")"))
    }
}
