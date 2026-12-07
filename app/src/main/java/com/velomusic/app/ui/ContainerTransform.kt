package com.velomusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.Playlist
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * The container transform: a playlist or an album opens out of the very card that was
 * pressed, and closes back into its place.
 *
 * Ported from the reference app's `ContainerTransform.kt` (Mochy Music, GPL-3.0 - see
 * THIRD-PARTY-NOTICES.md): the card's own measured bounds and corner radius are the start,
 * the whole screen is the end, opening runs on the reference's soft spring
 * (`dampingRatio = 0.88`, `stiffness = 150`, about 0.6s) and closing on its fixed 560ms
 * `cubic-bezier(0.4, 0, 0.1, 1)` - a curve that starts gently, so the shrink tracks a back
 * gesture instead of jumping away in the first frames. VeloMusic's cards report their
 * bounds; the page is scaled from the card's width about its top centre, exactly the
 * reference's `scaleToBounds(FillWidth, TopCenter)`.
 */

/** Every card in VeloMusic is drawn with this radius unless it says otherwise. */
var HomeCardRadius by mutableStateOf(25.dp)

/** The soft spring a page grows out of its card on (~0.6s). */
const val ContainerOpenDamping = 0.88f
const val ContainerOpenStiffness = 150f

/** The way back: a fixed length ease, not a spring. */
const val ContainerCloseMillis = 560
val ContainerCloseEasing = CubicBezierEasing(0.4f, 0f, 0.1f, 1f)

/** The size the opened page settles at (the screen it is drawn on). */
object ContainerTarget {
    var widthPx = 0f
}

/** Where each page key's card sits right now, in root pixels. */
private val origins = HashMap<String, CardOrigin>()

/** What the tapped card looked like: its rectangle and its corner. */
data class CardOrigin(val rect: WfRect, val radiusPx: Float) {
    val width: Float get() = rect.width
}

/** The morph key of a route: only a playlist or an album page morphs. */
fun morphKeyOf(route: Route): String? = when (route) {
    is Route.LocalPlaylist -> "playlist:${route.id}"
    is Route.MusicBrowse -> "browse:${route.id}"
    is Route.YtPlaylist -> "ytpl:${route.url}"
    is Route.Playlists -> "playlists:all"
    else -> null
}

/** The same key seen from a card. */
fun morphKeyOf(card: BrowseCard): String? = when {
    card.id.startsWith("artist:") -> null
    card.id.startsWith("ytpl:") -> "ytpl:${card.id.removePrefix("ytpl:")}"
    // The day's own mix is a real playlist, and opens as one.
    card.id.startsWith("mix:") -> "playlist:${card.id.removePrefix("mix:")}"
    else -> "browse:${card.id}"
}

fun morphKeyOf(playlist: Playlist): String = "playlist:${playlist.id}"

/**
 * The card's side of the move: it reports its own place every layout pass, so the page
 * starts exactly where the card is - a scrolled shelf, a rail, a DeX window included.
 */
@Composable
fun Modifier.containerOrigin(key: String?, radius: Dp = HomeCardRadius): Modifier {
    if (key == null) return this
    val density = LocalDensity.current
    return this.onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInRoot()
        origins[key] = CardOrigin(
            WfRect(bounds.left, bounds.top, bounds.right, bounds.bottom),
            with(density) { radius.toPx() }
        )
    }
}

/**
 * The geometry of the move, pure so it can be checked without a screen.
 *
 * [t] runs 0 (the card) to 1 (the screen) and is not clamped: the open spring runs a hair
 * past 1 as it lands, exactly as the reference's does.
 */
object ContainerMorph {

    /** The corner: the card's own radius melts to the screen's (0 on a square-cornered phone). */
    fun radiusPx(origin: CardOrigin, t: Float, screenRadiusPx: Float = 0f): Float =
        lerpF(origin.radiusPx, screenRadiusPx, t.coerceIn(0f, 1f))

    /** The page is drawn at screen size and scaled towards the card's width. */
    fun scale(origin: CardOrigin, screenWidthPx: Float, t: Float): Float {
        if (screenWidthPx <= 0f) return 1f
        val from = (origin.width / screenWidthPx).coerceIn(0.05f, 1f)
        return lerpF(from, 1f, t.coerceIn(0f, 1f))
    }

    /** Scaled about its top centre, the page's top edge stays where the card's is. */
    fun translationY(origin: CardOrigin, t: Float): Float =
        lerpF(origin.rect.top, 0f, t.coerceIn(0f, 1f))

    /** The window the page is revealed through: the card's rectangle growing to the screen. */
    fun windowRect(origin: CardOrigin, screenWidthPx: Float, screenHeightPx: Float, t: Float): WfRect {
        val k = t.coerceIn(0f, 1f)
        return WfRect(
            left = lerpF(origin.rect.left, 0f, k),
            top = lerpF(origin.rect.top, 0f, k),
            right = lerpF(origin.rect.right, screenWidthPx, k),
            bottom = lerpF(origin.rect.bottom, screenHeightPx, k)
        )
    }
}

/**
 * The state of the one morph the shell is running: which page it belongs to, the card it
 * grows from, and its progress.
 */
@Stable
class NavMorphState {
    var key by mutableStateOf<String?>(null)
    var origin by mutableStateOf<CardOrigin?>(null)
    val progress = Animatable(0f)

    /** The page is on its way back into its card; the shell keeps it composed meanwhile. */
    var closing by mutableStateOf(false)

    suspend fun begin(key: String?) {
        this.key = key
        origin = key?.let { origins[it] }
        progress.snapTo(if (origin == null) 1f else 0f)
        closing = false
    }

    /**
     * Takes the card's newest measured rectangle again, right before a close.
     *
     * The rectangle a page grows from is measured when it opens; by the time it closes the
     * shelf may have been re-laid out (a rotation, a DeX window, a restored scroll), so the
     * page would shrink towards where the card used to be. The home is composed under the
     * exiting page for exactly this reason: one frame after the exit begins its cards have
     * reported themselves, and this reads those numbers.
     */
    fun refreshOrigin() {
        key?.let { k -> origins[k]?.let { origin = it } }
    }

    suspend fun open(pace: Float) {
        if (origin == null) {
            progress.snapTo(1f)
            return
        }
        progress.animateTo(
            1f,
            androidx.compose.animation.core.spring(
                dampingRatio = ContainerOpenDamping,
                stiffness = ContainerOpenStiffness * pace * pace
            )
        )
    }

    /** Shrinks back into the card on the reference's clock, then hands back to the shell. */
    suspend fun close(then: () -> Unit) {
        closing = true
        refreshOrigin()
        if (origin == null) {
            then()
            return
        }
        progress.animateTo(0f, tween(ContainerCloseMillis, easing = ContainerCloseEasing))
        then()
        closing = false
    }
}

@Composable
fun rememberNavMorph(): NavMorphState = remember { NavMorphState() }

/**
 * The opened page itself: laid out at the screen's size, scaled and clipped to the card's
 * shape at the start of the move, and to the whole screen by the end. The home stays
 * composed underneath, so what the window reveals first is the very card that was pressed.
 */
@Composable
fun MorphPage(
    morph: NavMorphState,
    leaving: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    // The way back is the reference's fixed 560ms ease: the page stays composed through its
    // own exit and shrinks into the card, with the home already drawing underneath.
    LaunchedEffect(leaving) {
        if (leaving) {
            // The home draws under the exiting page from the first frame; one layout pass
            // lets its cards report their real place (a shelf scrolled back, a rotated
            // window) before the shrink picks its target, so the page lands on the card
            // that was pressed instead of on an old rectangle.
            androidx.compose.runtime.withFrameNanos { }
            morph.refreshOrigin()
            morph.progress.animateTo(
                0f,
                tween(ContainerCloseMillis, easing = ContainerCloseEasing)
            )
        }
    }
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val screenW = with(density) { maxWidth.toPx() }
        val screenH = with(density) { maxHeight.toPx() }
        val origin = morph.origin
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // The progress is read here, in the layer, and not in composition: the
                    // page is a heavy screen and must not be recomposed sixty times a second
                    // while it grows.
                    ContainerTarget.widthPx = size.width
                    if (origin != null) {
                        val t = morph.progress.value
                        val s = ContainerMorph.scale(origin, screenW, t)
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        translationY = ContainerMorph.translationY(origin, t)
                    }
                }
                .then(
                    if (origin != null) Modifier.drawWithContent {
                        val t = morph.progress.value
                        // The window is in screen coordinates; this content is scaled about
                        // its top centre and shifted down, so the window is mapped back into
                        // the content's own space before it becomes the clip.
                        val window = ContainerMorph.windowRect(origin, screenW, screenH, t)
                        val s = ContainerMorph.scale(origin, screenW, t).coerceAtLeast(0.01f)
                        val shift = ContainerMorph.translationY(origin, t)
                        fun invX(x: Float) = (x - screenW / 2f) / s + screenW / 2f
                        fun invY(y: Float) = (y - shift) / s
                        val radius = lerpF(origin.radiusPx, 0f, t.coerceIn(0f, 1f)) / s
                        val path = Path().apply {
                            addRoundRect(
                                RoundRect(
                                    left = invX(window.left),
                                    top = invY(window.top),
                                    right = invX(window.right),
                                    bottom = invY(window.bottom),
                                    cornerRadius = CornerRadius(radius, radius)
                                )
                            )
                        }
                        clipPath(path) { this@drawWithContent.drawContent() }
                    } else Modifier
                )
        ) {
            content()
        }
    }
}

/** Rounded to a whole pixel, for a path built every frame. */
internal fun Float.px(): Int = roundToInt()
