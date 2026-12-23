package com.velomusic.app.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.velomusic.app.ui.theme.Velo

/**
 * VeloMusic Lite v1.1.0 — the Spotify-style palette and motion.
 *
 * Dark is now the default theme. These helpers read the six Spotify colours straight from
 * [MagazineColors] while the app is in its dark theme, so the green point colour stays
 * #1DB954 even when a profile's own colour is set. In the light theme every helper falls
 * back to the Velo tokens (purple accent, off-white canvas), so switching to Light never
 * loses contrast.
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

    /** Ink drawn inside the green circle (black on Spotify green, white on the light purple). */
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
