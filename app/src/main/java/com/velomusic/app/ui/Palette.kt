package com.velomusic.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Three colours taken from the artwork of whatever is playing: the top of the gradient, the
 * middle, and a brighter accent for small highlights. Every player, lyric and queue surface
 * is painted from this so the screen changes colour with the album.
 */
data class ArtworkPalette(
    val top: Color,
    val mid: Color,
    val accent: Color
) {
    fun vertical(): Brush = Brush.verticalGradient(
        0f to top,
        0.42f to mid,
        0.82f to Color(0xFF050508),
        1f to Velo.Bg
    )

    fun glow(): Brush = Brush.radialGradient(
        listOf(accent.copy(alpha = 0.36f), Color.Transparent)
    )

    companion object {
        val Default = ArtworkPalette(
            top = Color(0xFF1A1626),
            mid = Color(0xFF0A0812),
            accent = Velo.Accent
        )
        val Warm = ArtworkPalette(
            top = Color(0xFF241A18),
            mid = Color(0xFF100B0B),
            accent = Color(0xFFFFB38A)
        )
    }
}

/** Bitmap colours are expensive to compute, so keep the last handful by url. */
object ArtworkPaletteCache {

    private val cache = LruCache<String, ArtworkPalette>(64)

    fun cached(url: String?): ArtworkPalette? = url?.let { cache.get(it) }

    suspend fun get(context: Context, url: String?): ArtworkPalette? {
        if (url.isNullOrBlank()) return null
        cache.get(url)?.let { return it }
        val palette = withContext(Dispatchers.IO) {
            runCatching { compute(context, url) }.getOrNull()
        } ?: return null
        cache.put(url, palette)
        return palette
    }

    private suspend fun compute(context: Context, url: String): ArtworkPalette? {
        val request = ImageRequest.Builder(context)
            .data(url)
            .allowHardware(false)
            .size(112, 112)
            .build()
        val result = context.imageLoader.execute(request)
        val bitmap = when (val d = result.drawable) {
            is BitmapDrawable -> d.bitmap
            null -> null
            else -> runCatching { d.toBitmap(48, 48) }.getOrNull()
        } ?: return null
        val palette = Palette.from(bitmap)
            .clearFilters()
            .maximumColorCount(24)
            .generate()
        val swatch = palette.vibrantSwatch
            ?: palette.dominantSwatch
            ?: palette.mutedSwatch
            ?: palette.darkVibrantSwatch
            ?: return null
        return fromColor(swatch.rgb)
    }

    fun fromColor(argb: Int): ArtworkPalette {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        val hue = hsl[0]
        val sat = hsl[1].coerceIn(0.16f, 0.86f)

        val topHsl = floatArrayOf(hue, (sat * 0.92f).coerceIn(0.14f, 0.78f), 0.23f)
        val midHsl = floatArrayOf(hue, (sat * 0.95f).coerceIn(0.14f, 0.82f), 0.11f)
        val accentHsl = floatArrayOf(hue, (sat * 0.62f + 0.12f).coerceIn(0.12f, 0.9f), 0.64f)
        return ArtworkPalette(
            top = Color(ColorUtils.HSLToColor(topHsl)),
            mid = Color(ColorUtils.HSLToColor(midHsl)),
            accent = Color(ColorUtils.HSLToColor(accentHsl))
        )
    }
}

/**
 * Palette for a thumbnail, cross-fading between albums instead of snapping. While a new
 * bitmap is being read the previous colours stay on screen.
 */
@Composable
fun rememberArtworkPalette(url: String?): ArtworkPalette {
    val context = LocalContext.current
    var target by remember { mutableStateOf(ArtworkPaletteCache.cached(url) ?: ArtworkPalette.Default) }

    LaunchedEffect(url) {
        target = ArtworkPaletteCache.get(context, url) ?: ArtworkPalette.Default
    }

    val top by animateColorAsState(target.top, tween(720), label = "paletteTop")
    val mid by animateColorAsState(target.mid, tween(720), label = "paletteMid")
    val accent by animateColorAsState(target.accent, tween(720), label = "paletteAccent")
    return ArtworkPalette(top, mid, accent)
}
