package com.velomusic.app.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.velomusic.app.ui.theme.Velo

/**
 * VeloMusic Lite v1.1.0 — the Spotify-style palette and motion.
 *
 * Dark is now the default theme. These helpers read the dark colours straight from
 * [MagazineColors] while the app is in its dark theme, so the mint teal point colour stays
 * #14B8A6 even when a profile's own colour is set. In the light theme every helper falls
 * back to the Velo tokens (deep mint teal accent, off-white canvas), so switching to Light
 * never loses contrast.
 *
 * Motion is deliberately small: a 180ms fade for page/state changes and a plain click for
 * keys. No springs, slides, staggers or endless pulses.
 */
object Spot {
    /** 180ms: the one duration every screen transition and state fade uses. */
    const val FADE_MS = 180
    const val FADE_FAST_MS = 150
    const val FADE_SLOW_MS = 220

    val fade: AnimationSpec<Float> = tween(FADE_MS)

    val bg: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_BG) else Velo.Bg
    val card: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_CARD) else Velo.Surface
    val sub: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_SUB) else Velo.Surface2
    val text: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_TEXT) else Velo.Text
    val muted: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_MUTED) else Velo.Muted
    val muted2: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_MUTED_2) else Velo.Muted2
    val green: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_GREEN) else Velo.Accent
    val line: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_LINE) else Velo.Line

    /** Ink drawn inside the mint teal circle (black on the bright tone, white on the deep tone). */
    val onGreen: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_BLACK) else Color.White

    /** The big round play key of the dark player: white disc, black glyph. */
    val playDisc: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_TEXT) else Velo.Text
    val onPlayDisc: Color @Composable get() = if (Velo.isDark) Color(MagazineColors.SPOTIFY_BLACK) else Velo.Bg
    val dark: Boolean @Composable get() = Velo.isDark
}

/** The circle green play/pause key of the playlist and artist action bars. */
@Composable
fun SpotPlayButton(
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    iconSize: Dp = 24.dp,
    mod: Boolean = false
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (mod) Spot.playDisc else Spot.green)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (playing) VeloIcons.Pause else VeloIcons.Play,
            contentDescription = if (playing) "일시정지" else "재생",
            tint = if (mod) Spot.onPlayDisc else Spot.onGreen,
            modifier = Modifier.size(iconSize)
        )
    }
}

/** A plain round icon key for the Spotify headers (no spring, no animated glyph). */
@Composable
fun SpotIconKey(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    tint: Color = Spot.text
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/**
 * VeloMusic Lite v1.1.2 — one medium-round corner scale for the whole app ("좀 더 둥글게").
 *
 * One step rounder than v1.1.1's low corners: [Thumb] 8dp for chips and thumbnails, [Card]
 * 12dp for tiles, cards, buttons, inputs and covers, and [Panel] / [Sheet] 16dp for the
 * largest containers - bottom sheets, dialogs, banners and the bottom bars (the bottom
 * navigation bar and the mini player bar use the same [Panel] token). It stops at the
 * middle ground: no hard pill capsules, the bottom bars included. Only the controls that
 * were always round (the play/pause disc, round icon keys) keep [CircleShape] and do not
 * use this scale.
 */
object SpotCorners {
    /** Chips, thumbnails, small keys: 8dp. */
    const val THUMB_DP = 8f

    /** Tiles, cards, buttons, inputs, covers: 12dp. */
    const val CARD_DP = 12f

    /** The largest containers (sheet tops, dialogs, panels, bottom bars): 16dp — the ceiling. */
    const val PANEL_DP = 16f

    val Thumb: RoundedCornerShape = RoundedCornerShape(THUMB_DP.dp)
    val Card: RoundedCornerShape = RoundedCornerShape(CARD_DP.dp)
    val Panel: RoundedCornerShape = RoundedCornerShape(PANEL_DP.dp)

    /** The top corners of a modal sheet: 16dp, square at the bottom. */
    val Sheet: RoundedCornerShape = RoundedCornerShape(topStart = PANEL_DP.dp, topEnd = PANEL_DP.dp)

    /**
     * A radius a caller hands in snaps onto the scale: 0dp stays square, up to [THUMB_DP]
     * (the old 4–8dp thumb corners included) is [Thumb], anything larger is [Card].
     */
    fun snap(radius: Dp): Dp = when {
        radius <= 0.dp -> 0.dp
        radius <= THUMB_DP.dp -> THUMB_DP.dp
        else -> CARD_DP.dp
    }

    fun of(radius: Dp): RoundedCornerShape = RoundedCornerShape(snap(radius))
}

/**
 * VeloMusic Lite v1.1.1 — the light motion the listener asked to keep: a short fade plus a
 * small rise from below (16–28dp, 180–240ms, decelerating). No spring, no morph, no endless
 * pulse; every move runs on a graphics layer only.
 */
object SpotMotion {
    /** How far an arriving page, tab or card rises: 22dp. */
    const val RISE_DP = 22f

    /** Enter duration: 200ms (inside 180–240ms). */
    const val IN_MS = 200

    /** Exit duration: 150ms fade-out. */
    const val OUT_MS = 150
}

/** The rise of [SpotMotion.RISE_DP] in pixels, captured for AnimatedContent's transitionSpec. */
@Composable
fun rememberSpotRisePx(): Int = with(LocalDensity.current) { SpotMotion.RISE_DP.dp.roundToPx() }

/** Fade in while rising [initialRisePx] pixels from below (FastOutSlowIn, 200ms). */
fun spotEnter(initialRisePx: Int): EnterTransition =
    fadeIn(tween(SpotMotion.IN_MS, easing = FastOutSlowInEasing)) +
        slideInVertically(tween(SpotMotion.IN_MS, easing = FastOutSlowInEasing)) { initialRisePx }

/** The matching leave: a short fade-out only. */
fun spotExit(): ExitTransition = fadeOut(tween(Spot.FADE_FAST_MS))

/**
 * The one entrance of v1.1.1: fade in while rising [travelDp] from below over [durationMs]
 * on FastOutSlowIn. Runs once per [key]; reads its progress inside the graphics layer, so a
 * frame never recomposes the content.
 */
@Composable
fun Modifier.spotRise(
    key: Any? = Unit,
    travelDp: Float = SpotMotion.RISE_DP,
    durationMs: Int = SpotMotion.IN_MS
): Modifier {
    val rise = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        rise.snapTo(0f)
        rise.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing))
    }
    return this.graphicsLayer {
        val p = rise.value
        alpha = p
        translationY = (1f - p) * travelDp.dp.toPx()
    }
}

/**
 * What the centre of the player's top bar says about where playback came from: the queue's
 * own title when it has one, "플레이리스트" for a list started with the app's generic title,
 * and "재생 중" when there is nothing to name.
 */
fun playerSourceLabel(queueTitle: String?): String {
    val title = queueTitle?.trim().orEmpty()
    return when {
        title.isBlank() -> "재생 중"
        title == "재생" || title == "플레이리스트" -> "플레이리스트"
        title == "보관함" -> "내 보관함"
        else -> title
    }
}
