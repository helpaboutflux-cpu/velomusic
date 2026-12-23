package com.velomusic.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The colours of the playing screen, separate from the colours of the app.
 *
 * The player is the one place that can be dark while the rest of the app stays light: a
 * listener who reads the magazine pages on white can still want the words of a song on a
 * dark stage at night. Every token here mirrors a [com.velomusic.app.ui.theme.Velo] token,
 * so the player's code reads the same names whichever field it is drawn on; [LocalPlayerPalette]
 * is what decides which field that is.
 *
 * The values are the same two palettes the app uses light and dark, so a dark player on a
 * light app is the app's own dark design, not a third look.
 */
class PlayerPalette(
    val isDark: Boolean,
    val Bg: Color,
    val BgSoft: Color,
    val Surface: Color,
    val Surface2: Color,
    val Surface3: Color,
    val Glass: Color,
    val GlassSoft: Color,
    val GlassStrong: Color,
    val GlassLine: Color,
    val Accent: Color,
    val AccentSoft: Color,
    val Teal: Color,
    val Text: Color,
    val Muted: Color,
    val Muted2: Color,
    val Line: Color,
    val Danger: Color,
    val Wash: Color,
    val Shadow: Color,
    val PlayerInk: Color,
    val PlayerChip: Color,
    val PlayerChipStrong: Color,
    /**
     * The round control keys of the player (heart, more, collapse, previous/play/next and
     * the queue tools): the same translucent ink tone the liked heart has always worn, so
     * the keys sit on the blurred artwork as glass instead of white discs (v2.15.5).
     */
    val PlayerControl: Color,
    /** The lyrics settings/info sheet: a translucent frosted panel over the blurred field. */
    val PlayerPanel: Color
) {
    /** Text and icons that sit on artwork stay white in both themes. */
    val OnArt: Color = Color(0xFFFFFFFF)

    fun wash(alpha: Float): Color = Wash.copy(alpha = alpha)

    companion object {
        val light = PlayerPalette(
            isDark = false,
            Bg = Color(MagazineColors.LIGHT_BG),
            BgSoft = Color(MagazineColors.LIGHT_BG_DEEP),
            Surface = Color(MagazineColors.LIGHT_CARD),
            Surface2 = Color(MagazineColors.LIGHT_CARD_INSET),
            Surface3 = Color(MagazineColors.LIGHT_CARD_DEEP),
            Glass = Color(0xE8FFFFFF),
            GlassSoft = Color(0xD9FFFFFF),
            GlassStrong = Color(0xF7FFFFFF),
            GlassLine = Color(0x14000000),
            Accent = Color(MagazineColors.LIGHT_ACCENT),
            AccentSoft = Color(MagazineColors.LIGHT_ACCENT),
            Teal = Color(MagazineColors.TEAL_LIGHT),
            Text = Color(MagazineColors.LIGHT_INK),
            Muted = Color(MagazineColors.LIGHT_MUTED),
            Muted2 = Color(MagazineColors.LIGHT_MUTED_2),
            Line = Color(MagazineColors.LIGHT_LINE),
            Danger = Color(MagazineColors.DANGER_LIGHT),
            Wash = Color(0xFF000000),
            Shadow = Color(MagazineColors.LIGHT_SHADOW),
            PlayerInk = Color(MagazineColors.LIGHT_INK),
            PlayerChip = Color(0xF2FFFFFF),
            PlayerChipStrong = Color(MagazineColors.LIGHT_CARD_INSET),
            // 12% of LIGHT_INK over the blurred artwork - the liked heart's own tone.
            PlayerControl = Color(0x1F0D0D12),
            PlayerPanel = Color(0x85FFFFFF)
        )

        val dark = PlayerPalette(
            isDark = true,
            Bg = Color(MagazineColors.SPOTIFY_BG),
            BgSoft = Color(MagazineColors.DARK_BG_DEEP),
            Surface = Color(MagazineColors.SPOTIFY_CARD),
            Surface2 = Color(MagazineColors.SPOTIFY_SUB),
            Surface3 = Color(MagazineColors.DARK_CARD_DEEP),
            Glass = Color(0xF2181818),
            GlassSoft = Color(0xE6242424),
            GlassStrong = Color(0xFF282828),
            GlassLine = Color(0x14FFFFFF),
            Accent = Color(MagazineColors.SPOTIFY_GREEN),
            AccentSoft = Color(0xFFFFFFFF),
            Teal = Color(MagazineColors.TEAL_DARK),
            Text = Color(MagazineColors.SPOTIFY_TEXT),
            Muted = Color(MagazineColors.SPOTIFY_MUTED),
            Muted2 = Color(MagazineColors.SPOTIFY_MUTED_2),
            Line = Color(MagazineColors.SPOTIFY_LINE),
            Danger = Color(MagazineColors.DANGER_DARK),
            Wash = Color(0xFFFFFFFF),
            Shadow = Color(MagazineColors.DARK_SHADOW),
            PlayerInk = Color(0xFFFFFFFF),
            PlayerChip = Color(MagazineColors.SPOTIFY_SUB),
            PlayerChipStrong = Color(0xFF333333),
            PlayerControl = Color(MagazineColors.SPOTIFY_SUB),
            PlayerPanel = Color(0xFF181818)
        )
    }
}

/**
 * Which field the player is drawn on. The app theme provides it; the player replaces it with
 * [PlayerPalette.dark] when "플레이어만 다크모드" is on and the app itself is light.
 */
val LocalPlayerPalette = staticCompositionLocalOf { PlayerPalette.light }
