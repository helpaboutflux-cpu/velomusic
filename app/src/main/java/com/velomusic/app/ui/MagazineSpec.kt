package com.velomusic.app.ui

/**
 * The numbers behind the "clean magazine" design and the large-screen layout.
 *
 * They live in plain Kotlin, away from any composable, so the breakpoints, the column
 * counts and the exact colours of the reference can be checked in a unit test without a
 * device. [com.velomusic.app.ui.theme.Velo] reads these values for its live tokens.
 */
object MagazineColors {
    // Light: a soft off-white canvas with pure white cards and near-black type.
    const val LIGHT_BG = 0xFFF8F8FA
    const val LIGHT_BG_DEEP = 0xFFF1F1F5
    const val LIGHT_CARD = 0xFFFFFFFF
    const val LIGHT_CARD_INSET = 0xFFF3F3F7
    const val LIGHT_CARD_DEEP = 0xFFE8E8EF
    const val LIGHT_LINE = 0xFFE9E9EF
    const val LIGHT_INK = 0xFF0D0D12
    const val LIGHT_MUTED = 0xFF5F5F6A
    const val LIGHT_MUTED_2 = 0xFF9494A0
    const val LIGHT_ACCENT = 0xFF111116
    const val LIGHT_SHADOW = 0x14000000

    // Dark: the same structure, with a near-black canvas and dark surface cards.
    const val DARK_BG = 0xFF0A0A0E
    const val DARK_BG_DEEP = 0xFF060609
    const val DARK_CARD = 0xFF141418
    const val DARK_CARD_INSET = 0xFF1C1C22
    const val DARK_CARD_DEEP = 0xFF26262D
    const val DARK_LINE = 0xFF26263066
    const val DARK_INK = 0xFFF5F5F7
    const val DARK_MUTED = 0xFF9B9BA6
    const val DARK_MUTED_2 = 0xFF6E6E7A
    const val DARK_ACCENT = 0xFFF2F2F5
    const val DARK_SHADOW = 0x66000000

    const val TEAL_LIGHT = 0xFF0E7C72
    const val TEAL_DARK = 0xFF4FD1C5
    const val DANGER_LIGHT = 0xFFC93A3A
    const val DANGER_DARK = 0xFFFF6B6B
}

object MagazineSpec {

    /** At or above this width the app switches to the sidebar layout. */
    const val TABLET_MIN_WIDTH_DP = 600f

    /** At or above this width the sidebar and the content gutters grow. */
    const val WIDE_MIN_WIDTH_DP = 840f

    const val RAIL_WIDTH_DP = 208f
    const val WIDE_RAIL_WIDTH_DP = 248f

    /** Gutter of the magazine layout (wide screens keep a little more air). */
    const val PHONE_PAD_DP = 20f
    const val TABLET_PAD_DP = 32f

    const val CARD_RADIUS_DP = 22f
    const val TILE_RADIUS_DP = 18f
    const val COVER_RADIUS_DP = 26f
    const val ROW_HEIGHT_DP = 72f

    const val TITLE_SIZE_SP = 40f
    const val TABLET_TITLE_SIZE_SP = 46f

    fun isTablet(widthDp: Float): Boolean = widthDp >= TABLET_MIN_WIDTH_DP

    fun railWidth(widthDp: Float): Float =
        if (widthDp >= WIDE_MIN_WIDTH_DP) WIDE_RAIL_WIDTH_DP else RAIL_WIDTH_DP

    /** Width left for content once the sidebar is taken out. */
    fun contentWidth(windowDp: Float): Float =
        if (isTablet(windowDp)) (windowDp - railWidth(windowDp)).coerceAtLeast(0f) else windowDp

    fun pad(widthDp: Float): Float =
        if (isTablet(widthDp)) TABLET_PAD_DP else PHONE_PAD_DP

    fun titleSize(widthDp: Float): Float =
        if (isTablet(widthDp)) TABLET_TITLE_SIZE_SP else TITLE_SIZE_SP

    /** Quick picks stay two across in every size, as in the reference. */
    fun quickPickColumns(widthDp: Float): Int = 2

    /** Playlists and other grids open up on the bigger screens. */
    fun playlistColumns(widthDp: Float): Int = when {
        widthDp >= 1000f -> 4
        widthDp >= TABLET_MIN_WIDTH_DP -> 3
        else -> 2
    }

    fun gridCellWidth(availableDp: Float, columns: Int, gapDp: Float): Float {
        if (columns <= 0) return availableDp
        return ((availableDp - gapDp * (columns - 1)) / columns).coerceAtLeast(1f)
    }

    /**
     * The wide curated cards: a peek of the next card is always left on screen so the row
     * reads as scrollable. On a tablet three cards share the width without a peek.
     */
    fun curatedCardWidth(contentDp: Float): Float = when {
        contentDp >= 900f -> gridCellWidth(contentDp - 2 * TABLET_PAD_DP, 4, 16f)
        contentDp >= TABLET_MIN_WIDTH_DP -> gridCellWidth(contentDp - 2 * TABLET_PAD_DP, 3, 16f)
        else -> (contentDp * 0.64f).coerceIn(220f, 340f)
    }

    /** Height of a curated card: a little taller than wide, like the magazine cover. */
    fun curatedCardHeight(contentDp: Float): Float = curatedCardWidth(contentDp) * 1.18f

    /** The big square cover of the phone player: never taller than the room it has. */
    fun coverSize(widthDp: Float, heightDp: Float): Float =
        minOf(widthDp - 48f, heightDp * 0.44f).coerceAtLeast(140f)

    fun isPlayerSplit(widthDp: Float): Boolean = isTablet(widthDp)
}
