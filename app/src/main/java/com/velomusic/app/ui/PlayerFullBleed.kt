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

    /**
     * The thin black scrim behind the header glyphs over the artwork (v2.15.20): black 0.46
     * at the top, thinning to nothing by the header's foot. The artwork itself now runs from
     * the very top of the screen, so the header sits on the raw cover and needs its own
     * contrast on a bright cover as well as a dark one.
     */
    const val TOP_SCRIM_ALPHA = 0.46f

    // ---- the edge-to-edge hero (v2.15.20) ----------------------------------------------
    // The artwork is the hero itself: from the very top of the screen (behind the status bar)
    // down to the hero's foot, and from the left edge to the right edge with no margin. The
    // square cover fills that band (ContentScale.Crop) and its foot melts into the field
    // through the 8-stop fade. The header's keys stay legible on the raw artwork through the
    // thin black top scrim below.

    /**
     * The header scrim's stops: black at [TOP_SCRIM_ALPHA] at the top (v2.15.20), then a
     * long, eased decay to nothing over the whole scrim height (v2.15.30).
     *
     * The listener's capture (attachments/2027-01-01/6354): the old three-stop scrim ran out
     * inside the status bar + header and its bottom edge cut a visible horizontal line across
     * the bright mint artwork. The stops now fall like a quadratic tail - half the ink is
     * gone early, the rest thins out slowly - and the scrim is [TOP_SCRIM_HEIGHT_DP] tall, so
     * no frame shows an edge where the dark band ends.
     */
    const val TOP_SCRIM_HEIGHT_DP = 156f

    val TOP_SCRIM_STOPS: List<Pair<Float, Float>> = listOf(
        0.00f to TOP_SCRIM_ALPHA,
        0.25f to 0.28f,
        0.50f to 0.14f,
        0.75f to 0.04f,
        0.90f to 0.01f,
        1.00f to 0.00f
    )

    // ---- the pages' own header (가사 · 다음 재생 · 아티스트 정보 · 자세히) ---------------------
    // The small cover at the left of a page header used to sit in a 60dp row shifted up 8dp,
    // so its 72dp box reached ~14dp above the status bar and its top edge was clipped. The
    // row now starts under a little air and is as tall as the cover's own touch box.

    /** Air between the status bar and the page header row (v2.15.20). */
    const val PAGE_HEADER_TOP_DP = 14f

    /** The page header row: the 72dp touch box of the small cover sets its height. */
    const val PAGE_HEADER_HEIGHT_DP = 72f

    /** The small cover's tap box on a page header (the artwork inside is 60dp). */
    const val PAGE_ART_BOX_DP = 72f
    const val PAGE_ART_DP = 60f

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
    /** The heart's touch box: 48dp, the smallest comfortable target on the cover's title row (v2.15.19). */
    const val HEART_BOX_DP = 48f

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

    // ---- the drawer's live lyric preview (v2.15.20) -------------------------------------
    // The pill at the foot of the pre-4B player (v2.15.17) showed the line being sung; the
    // 4B drawer replaced it with one fixed caption. The drawer now shows the current line,
    // bold, with the next line trailing under it in a lighter tone - and keeps the caption
    // only while there are no lyrics to show (loading, none found).

    /** Type sizes of the preview: the singing line (Bold) over the next line. */
    const val DRAWER_LYRIC_SP = 15f
    const val DRAWER_LYRIC_LINE_SP = 20f
    const val DRAWER_NEXT_SP = 12.5f
    const val DRAWER_NEXT_LINE_SP = 16f

    /**
     * v2.15.21: the dim tone of a word in the singing line that has not been sung yet.
     * The words already sung - and the word being sung - are drawn in the full ink.
     */
    const val DRAWER_LYRIC_DIM_ALPHA = 0.36f

    /** Air between the handle and the preview, and between the preview and the page dots. */
    const val DRAWER_LYRIC_TOP_DP = 11f
    const val DRAWER_LYRIC_BOTTOM_DP = 6f
    const val DRAWER_LYRIC_GAP_DP = 2f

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

    /** The thin black scrim's stops over the artwork under the header (v2.15.20/30). */
    fun topScrimStops(): List<Pair<Float, Color>> =
        TOP_SCRIM_STOPS.map { (at, alpha) -> at to Color.Black.copy(alpha = alpha) }

    /**
     * v2.15.30: how fast the scrim's ink thins at fraction [t] of its height - the fall is
     * eased (a quadratic tail), never a straight ramp and never a step: each 25% slice
     * sheds less ink than the one before it (0.18, 0.14, 0.10, 0.03, 0.01) so the eye sees
     * no edge. Checked by V21530Test.
     */
    fun topScrimAlphaAt(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        val stops = TOP_SCRIM_STOPS
        if (x <= stops.first().first) return stops.first().second
        for (i in 1 until stops.size) {
            val (at0, a0) = stops[i - 1]
            val (at1, a1) = stops[i]
            if (x <= at1) {
                val f = if (at1 > at0) (x - at0) / (at1 - at0) else 1f
                return a0 + (a1 - a0) * f
            }
        }
        return stops.last().second
    }
}
