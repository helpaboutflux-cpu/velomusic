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
        assertEquals(1f, c.frost, 0.0001f)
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
    fun frostIsStoredInHundredths() {
        // v1.0.1: the frost dial 0.00..1.00 snaps to 0.01 and keeps that precision.
        assertEquals(0.15f, dev.lelonio.square.data.GlassFrost.quantize(0.153f), 0.00001f)
        assertEquals(0.32f, dev.lelonio.square.data.GlassFrost.quantize(0.32f), 0.00001f)
        assertEquals(0.48f, dev.lelonio.square.data.GlassFrost.quantize(0.4812f), 0.00001f)
        assertEquals(1f, dev.lelonio.square.data.GlassFrost.quantize(1.4f), 0.00001f)
        assertEquals(0f, dev.lelonio.square.data.GlassFrost.quantize(-0.2f), 0.00001f)
        // An older build stored a boolean: it reads as 0 or 1, never a crash.
        assertEquals(1f, dev.lelonio.square.data.GlassFrost.stored(true, 0f), 0.00001f)
        assertEquals(0f, dev.lelonio.square.data.GlassFrost.stored(false, 1f), 0.00001f)
        assertEquals(0.15f, dev.lelonio.square.data.GlassFrost.stored(0.15f, 1f), 0.00001f)
        assertEquals(0f, dev.lelonio.square.data.GlassFrost.stored(null, 0f), 0.00001f)
        assertEquals(1f, dev.lelonio.square.data.GlassFrost.stored(null, 1f), 0.00001f)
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
