package dev.lelonio.square.velo

import dev.lelonio.square.ui.glass.GlassEffectConfig
import dev.lelonio.square.data.GlassProfile
import dev.lelonio.square.ui.glass.GlassStyle
import dev.lelonio.square.ui.glass.shouldUseTranslucentGlassFallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * VeloMusic Glass v1.0.0 — the liquid-glass settings the settings screen offers
 * (profile, blur/refraction/frost, and the light fallback for a slow phone or
 * API < 31) are sane and the fallback rule stays a pure, testable function.
 */
class GlassSettingsTest {

    @Test
    fun defaultConfigIsTheDesignedLiquidGlass() {
        val c = GlassEffectConfig()
        assertTrue(c.globalEnabled)
        assertEquals(GlassStyle.LIQUID, c.style)
        assertEquals(1.2f, c.vibrancy, 0.0001f)
        assertEquals(2f, c.blurRadius, 0.0001f)
        assertEquals(0.4f, c.lensHeight, 0.0001f)
        assertEquals(0.6f, c.lensAmount, 0.0001f)
        assertTrue(c.ios27)
        assertTrue(c.frost)
        assertTrue(c.barBlur)
        assertFalse(c.chromaticAberration)
    }

    @Test
    fun profilesTradeCostForLook() {
        // Light / battery-saving: no backdrop capture, a translucent tint only.
        val perf = GlassProfile.Performance.config()
        assertEquals(GlassStyle.TRANSPARENT, perf.style)
        assertTrue(perf.surfaceOpacity < 1f)

        // Balanced is the app's own look, the default material.
        assertEquals(GlassStyle.LIQUID, GlassProfile.Balanced.config().style)

        // Quality is heavier than balanced on every slider it raises.
        val q = GlassProfile.Quality.config()
        val b = GlassProfile.Balanced.config()
        assertTrue(q.blurRadius > b.blurRadius)
        assertTrue(q.lensAmount > b.lensAmount)
        assertTrue(q.chromaticAberration && !b.chromaticAberration)
    }

    @Test
    fun translucentFallbackIsUsedOnLightModeAndOldApis() {
        // "라이트 모드" / performance profile: refractive shader off.
        assertTrue(shouldUseTranslucentGlassFallback(GlassStyle.TRANSPARENT, renderEffectSupported = true))
        // API 26..32 has no RenderEffect/AGSL backdrop: translucent fallback.
        assertTrue(shouldUseTranslucentGlassFallback(GlassStyle.LIQUID, renderEffectSupported = false))
        assertTrue(shouldUseTranslucentGlassFallback(GlassStyle.BLUR, renderEffectSupported = false))
        // API 33+ (S26) with the liquid style: full AGSL RuntimeShader path.
        assertFalse(shouldUseTranslucentGlassFallback(GlassStyle.LIQUID, renderEffectSupported = true))
        assertFalse(shouldUseTranslucentGlassFallback(GlassStyle.BLUR, renderEffectSupported = true))
    }
}
