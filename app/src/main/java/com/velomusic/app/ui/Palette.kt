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
    val accent: Color,
    /**
     * The dominant swatch of the cover itself (v2.15.20), the seed the 4B field's hue comes
     * from. Null when the cover has not been read (or there is none): the 4B field then keeps
     * its own fixed warm alabaster / charcoal fallback.
     */
    val seed: Color? = null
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
        // v2.15.21: the field's seed is no longer the first Palette swatch - on a mostly
        // white, black or grey cover even "vibrant" is a washed-out grey and the field lost
        // the cover's colour. Read the pixels instead: the fullest hue of the cover, the
        // bottom band (where the artwork fades into the field) counting most. A cover with
        // no chroma at all answers null and the field keeps its own fallback tone.
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        runCatching { bitmap.getPixels(pixels, 0, w, 0, 0, w, h) }
        val picked = if (w > 0 && h > 0) CoverSeed.pick(pixels, w, h) else null
        if (picked == null && swatch == null) return null
        return fromColor(picked ?: swatch!!.rgb, seed = picked?.let { Color(it) })
    }

    fun fromColor(argb: Int, seed: Color? = Color(argb)): ArtworkPalette {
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
            accent = Color(ColorUtils.HSLToColor(accentHsl)),
            // v2.15.20/21: the cover's own colour, so the 4B field can wear its hue; null when
            // the cover is achromatic (the field then keeps its own fallback tone).
            seed = seed
        )
    }
}

/**
 * The colours of several covers at once, one per picture.
 *
 * A playlist's page is painted from the colours of the songs it holds, so its four-up cover
 * turns into four soft glows instead of one flat tone. Each url is read the same way a
 * single cover is, and the answers are kept in order; a url that cannot be read is skipped
 * rather than stopping the others.
 */
object MultiPaletteCache {

    private val cache = LruCache<String, List<Color>>(48)

    fun cached(urls: List<String?>): List<Color>? {
        val key = urls.filterNotNull().joinToString("|")
        if (key.isEmpty()) return null
        return cache.get(key)
    }

    suspend fun get(context: Context, urls: List<String?>): List<Color> {
        val clean = urls.filterNotNull().filter { it.isNotBlank() }.distinct().take(4)
        if (clean.isEmpty()) return emptyList()
        val key = clean.joinToString("|")
        cache.get(key)?.let { return it }
        val colors = withContext(Dispatchers.IO) {
            clean.mapNotNull { url -> runCatching { computeColor(context, url) }.getOrNull() }
        }
        if (colors.isNotEmpty()) cache.put(key, colors)
        return colors
    }

    private suspend fun computeColor(context: Context, url: String): Color? {
        val request = ImageRequest.Builder(context)
            .data(url)
            .allowHardware(false)
            .size(96, 96)
            .build()
        val result = context.imageLoader.execute(request)
        val bitmap = when (val d = result.drawable) {
            is BitmapDrawable -> d.bitmap
            null -> null
            else -> runCatching { d.toBitmap(32, 32) }.getOrNull()
        } ?: return null
        val palette = Palette.from(bitmap).clearFilters().maximumColorCount(16).generate()
        val swatch = palette.vibrantSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch ?: return null
        return Color(swatch.rgb)
    }
}

/**
 * The colours of a playlist's four covers, animated in when the page opens. Empty while
 * nothing has been read yet, so the caller can keep its single-colour fallback.
 */
@Composable
fun rememberCoverColors(urls: List<String?>): List<Color> {
    val context = LocalContext.current
    var colors by remember(urls) { mutableStateOf(MultiPaletteCache.cached(urls).orEmpty()) }
    LaunchedEffect(urls) {
        colors = MultiPaletteCache.get(context, urls)
    }
    return colors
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
    return ArtworkPalette(top, mid, accent, target.seed)
}

/**
 * The 4B field for the playing cover (v2.15.20): the album's dominant colour turned into the
 * light or dark field of [PlayerField], cross-fading when the song changes instead of snapping.
 * A cover with no colour yet (or none at all) keeps 4B's own warm alabaster / charcoal.
 */
@Composable
fun rememberPlayerField(seed: Color?, dark: Boolean): Pair<Color, Color> {
    val field by animateColorAsState(
        if (seed == null) PlayerField.fallbackField(dark) else PlayerField.field(seed, dark),
        tween(620),
        label = "playerField"
    )
    val sheet by animateColorAsState(
        if (seed == null) PlayerField.fallbackSheet(dark) else PlayerField.sheet(seed, dark),
        tween(620),
        label = "playerFieldSheet"
    )
    return field to sheet
}
