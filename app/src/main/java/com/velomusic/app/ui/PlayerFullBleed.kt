package com.velomusic.app.ui

import androidx.compose.ui.graphics.Color

/**
 * The numbers of the player's 4B cover page (v2.15.18): the full-bleed artwork, the warm
 * light fade and the solid round keys of the chosen design.
 *
 * Plain Kotlin, away from any composable, so the colours, the share of the screen the
 * artwork takes, the fade's stops and the height rule can be checked in a unit test
 * without a device.
 */
object PlayerFullBleed {

    /** Warm alabaster matte of the light field the artwork fades into. */
    const val LIGHT_FIELD = 0xFFF5F3EF

    /** Deep charcoal field in dark mode. */
    const val DARK_FIELD = 0xFF0E0F13

    /** The bottom swipe drawer's sheet: a hair lifted off the field. */
    const val LIGHT_SHEET = 0xFFF9F7F3
    const val DARK_SHEET = 0xFF17181D

    /** The solid circular play key: #18181B with a white glyph in light, white with a dark glyph in dark. */
    const val LIGHT_PLAY_FILL = 0xFF18181B
    const val DARK_PLAY_FILL = 0xFFFFFFFF
    const val LIGHT_ON_PLAY = 0xFFFFFFFF
    const val DARK_ON_PLAY = 0xFF0E0F13

    /** The faint scrim behind the header glyphs over the artwork: black 0.28 -> transparent. */
    const val TOP_SCRIM_ALPHA = 0.28f

    /** Share of the screen height the full-bleed artwork fills at most: 4B's 56~60%. */
    const val HERO_FRACTION = 0.58f

    /** The smallest the hero may shrink to on a short screen. */
    const val MIN_HERO_DP = 240f

    /**
     * Room the title row and the bottom controls (seek, transport, drawer, navigation bar)
     * need under the hero, in 4B's own proportions. The hero never takes more than the
     * screen minus this, so the title can never slide under the controls on a short phone.
     */
    const val RESERVED_BELOW_DP = 323f

    /** Where the fade to the field begins, as a share of the hero's height. */
    const val FADE_START = 0.66f

    /** The hero's corners: edge to edge and square (the bar's tile carries its own 10dp). */
    const val HERO_RADIUS_DP = 0f

    /**
     * The fade's stops over its band (share of the band -> alpha of the field colour).
     * Multi-step so the artwork melts into the field instead of a two-point ramp.
     */
    val FADE_STOPS: List<Pair<Float, Float>> = listOf(
        0.00f to 0.00f,
        0.14f to 0.06f,
        0.30f to 0.18f,
        0.48f to 0.36f,
        0.64f to 0.56f,
        0.78f to 0.76f,
        0.90f to 0.92f,
        1.00f to 1.00f
    )

    /** The header scrim's stops: faint black at the top, gone by the header's foot. */
    val TOP_SCRIM_STOPS: List<Pair<Float, Float>> = listOf(
        0.00f to TOP_SCRIM_ALPHA,
        0.55f to 0.10f,
        1.00f to 0.00f
    )

    // ---- the cover header ---------------------------------------------------------
    const val HEADER_HEIGHT_DP = 52f
    const val HEADER_PAD_DP = 16f
    const val HEADER_KEY_DP = 44f
    const val HEADER_ICON_DP = 24f
    const val HEADER_TITLE_SP = 17f

    // ---- the title row --------------------------------------------------------------
    const val TITLE_GAP_DP = 20f
    const val TITLE_SIZE_SP = 27f
    const val TITLE_LINE_SP = 34f
    const val ARTIST_GAP_DP = 4f
    const val ARTIST_SIZE_SP = 15f
    const val HEART_DP = 26f
    const val HEART_BOX_DP = 46f

    // ---- the transport --------------------------------------------------------------
    const val PLAY_DP = 62f
    const val PLAY_ICON_DP = 28f
    const val SIDE_KEY_DP = 44f
    const val SIDE_ICON_DP = 24f
    const val SKIP_ICON_DP = 28f
    const val ACTIVE_DOT_DP = 4f

    // ---- the bottom handle drawer ---------------------------------------------------
    const val DRAWER_RADIUS_DP = 28f
    const val DRAWER_TOP_DP = 8f
    const val DRAWER_HANDLE_W_DP = 36f
    const val DRAWER_HANDLE_H_DP = 4f
    const val DRAWER_CAPTION_SP = 14.5f
    const val DRAWER_BOTTOM_DP = 10f
    const val DOT_ACTIVE_DP = 6f
    const val DOT_IDLE_DP = 5f
    const val DOT_BOX_DP = 20f

    /**
     * The height of the full-bleed hero on a screen [heightDp] tall with [navDp] of
     * navigation bar: 58% of the screen, cut back only when that would push the title
     * under the bottom controls.
     */
    fun heroHeightDp(heightDp: Float, navDp: Float): Float {
        val share = heightDp * HERO_FRACTION
        val floorRoom = heightDp - navDp - RESERVED_BELOW_DP
        return maxOf(MIN_HERO_DP, minOf(share, floorRoom))
    }

    /** The fade band's stops for a field colour: (fraction of the band -> colour). */
    fun fadeStops(field: Color): List<Pair<Float, Color>> =
        FADE_STOPS.map { (at, alpha) -> at to field.copy(alpha = alpha) }
}
