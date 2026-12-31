package com.velomusic.app.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.ui.graphics.Color

/**
 * The numbers of the player's three looks (v2.15.22).
 *
 * A listener switches the phone player's look by holding a finger on the cover (or from
 * 설정 > 화면·모션 > 플레이어 스타일):
 *
 *  1. FullBleed - the 4B full-bleed cover of v2.15.18~21 (the default);
 *  2. Classic   - the v2.15.17 cover: airy margins, the large square artwork, the lyric hint
 *                 pill and the three round transport keys;
 *  3. Vinyl     - the turntable: a black LP with concentric grooves, the album art as the
 *                 centre label, turning with the song, a clean tonearm and the 4B controls.
 *
 * Plain Kotlin, away from any composable, so the geometry, the rotation and the colour of
 * the record can be checked in a unit test without a device.
 */
object PlayerStyleSpec {

    /**
     * Top of the classic square cover below the status bar: the drag handle (26dp) and the
     * 10dp gap under it. The overlay's flying cover lands on the same line the page lays the
     * cover out on (v2.15.17's PhoneGeometry).
     */
    const val CLASSIC_COVER_TOP_DP = 36f

    /** The gap between the handle and the cover, and between the cover and the title row. */
    const val CLASSIC_HANDLE_GAP_DP = 10f
    const val CLASSIC_TITLE_GAP_DP = 22f

    /** One row of the three-card style chooser (sheet and settings). */
    const val CARD_RADIUS_DP = 16f
    const val SHEET_RADIUS_DP = 28f

    /** The cover tone the small preview drawings use for the album artwork. */
    val PREVIEW_COVER = Color(0xFF8E7CD8)
}

/**
 * The vinyl record (v2.15.22).
 *
 * The disc turns with the song itself: the angle is the playhead's position in the song over
 * one slow turn, read inside the record's graphics layer. So the record turns smoothly at
 * the display's pace while the music plays and stands still the moment it pauses - no extra
 * clock runs at all, and a seek lands the record where the song now is.
 */
object VinylSpec {

    /** The label (the album art at the centre of the record) as a share of the disc's side. */
    const val LABEL_FRACTION = 0.36f

    /** The black disc as a share of the square it is drawn in (a little air for the gloss). */
    const val DISC_FRACTION = 0.94f

    /** One slow turn: 16 seconds a revolution - gentle, not a 33rpm blur. */
    const val ROTATION_PERIOD_MS = 16_000L

    /** How many concentric groove rings are drawn on the record. */
    const val GROOVE_COUNT = 16

    /** Innermost and outermost groove, as a share of the disc's radius (outside the label). */
    const val GROOVE_INNER = 0.44f
    const val GROOVE_OUTER = 0.96f

    /** The spindle hole at the very centre, as a share of the disc's side. */
    const val SPINDLE_FRACTION = 0.024f

    /** The record's own black, its label ring and the fixed gloss highlight. */
    val DISC_COLOR = Color(0xFF141416)
    val LABEL_RING = Color(0xFF0A0A0C)
    val GLOSS = Color(0xFFFFFFFF)

    /** The tonearm's pivot, as a share of the square the record is drawn in. */
    const val PIVOT_X = 0.93f
    const val PIVOT_Y = 0.10f

    /** The direction (degrees, screen coordinates) from the disc's centre to the stylus. */
    const val STYLUS_ANGLE_DEG = -40f

    /** Where the stylus sits on the record at the start and the end of a song, share of radius. */
    const val STYLUS_OUTER = 0.82f
    const val STYLUS_INNER = 0.46f

    /** The record's angle in degrees for a position of [positionMs] in the song. */
    fun rotationDeg(positionMs: Long): Float {
        val at = if (positionMs < 0L) 0L else positionMs % ROTATION_PERIOD_MS
        return at * 360f / ROTATION_PERIOD_MS
    }

    /** The share of the disc's radius where groove [index] of [GROOVE_COUNT] sits. */
    fun grooveFraction(index: Int): Float {
        if (GROOVE_COUNT <= 1) return GROOVE_OUTER
        val t = index.coerceIn(0, GROOVE_COUNT - 1).toFloat() / (GROOVE_COUNT - 1)
        return GROOVE_INNER + (GROOVE_OUTER - GROOVE_INNER) * t
    }

    /** How far through the song the playhead is (0..1); 0 when the length is unknown. */
    fun progressOf(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    /** Where the stylus rests on the record, as a share of the radius, at [progress] 0..1. */
    fun stylusFraction(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return STYLUS_OUTER + (STYLUS_INNER - STYLUS_OUTER) * p
    }
}

/**
 * The rolling lyric preview of the 4B drawer (and the vinyl cover's drawer) - v2.15.22.
 *
 * The drawer shows two lines: the line being sung on top and the next line under it. When
 * the song moves on, the two lines no longer cross-fade apart. One fixed-height clipped
 * window holds three rows and one progress [0..1] moves them:
 *
 *  - the line that was being sung leaves upward and fades (`outgoing*`);
 *  - the line that was waiting under it is the same row that rises into the top slot, grows
 *    from the next line's 12.5sp to the singing line's 15sp (`PROMOTE_SCALE` = 12.5 / 15) and
 *    turns from half ink to full ink (`active*`);
 *  - a new next line rolls up from below the window to the second slot (`incoming*`).
 *
 * The rising row's centre travels from the second row's centre (30dp) to the first row's
 * (10dp): a rise of one line height ([ACTIVE_LINE_DP]), with the growth around its own
 * centre so the hand-over at progress 0 matches the resting second row to a third of a dp.
 */
object LyricRollSpec {

    /** Length of one roll: long enough to finish its deceleration, short enough to feel live. */
    const val DURATION_MS = 460

    /** Soft start, long settling tail. */
    val EASING: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** The singing line's box, the gap, and the next line's box (dp). */
    const val ACTIVE_LINE_DP = 20f
    const val GAP_DP = 2f
    const val NEXT_LINE_DP = 16f
    const val HEIGHT_DP = ACTIVE_LINE_DP + GAP_DP + NEXT_LINE_DP

    /** The next line's size (12.5sp) over the singing line's (15sp): the promoting row's start. */
    const val PROMOTE_SCALE = 12.5f / 15f

    /** The next line's resting ink share; the singing line is at full ink. */
    const val NEXT_ALPHA = 0.50f

    /**
     * v2.15.23 - the fog around the window. The two lines keep their 38dp, but the window
     * adds [FADE_TOP_DP] of air above the singing line and [FADE_BOTTOM_DP] below the next
     * line, and a vertical `BlendMode.DstIn` mask fades both edges to nothing. A line leaving
     * upward melts into the top fog instead of hitting a hard clip edge and vanishing at once.
     */
    const val FADE_TOP_DP = 8f
    const val FADE_BOTTOM_DP = 5f
    const val WINDOW_DP = HEIGHT_DP + FADE_TOP_DP + FADE_BOTTOM_DP

    /**
     * The leaving line's own fade curve (v2.15.23): slow to start, quick through the middle,
     * soft landing (`CubicBezierEasing(0.35, 0, 0.25, 1)`). v2.15.22 faded it as `1 - p` on
     * the roll's fast-out clock, which spent most of the ink in the first frames and read as a
     * blink. Now it is driven over the whole roll with this curve.
     */
    val OUTGOING_EASING: Easing = CubicBezierEasing(0.35f, 0f, 0.25f, 1f)

    /** The leaving line also shrinks a hair (1 -> 0.96) as it melts into the fog. */
    const val OUTGOING_SCALE_END = 0.96f

    /**
     * The leaving line's blur, in whole steps from 0 to [OUTGOING_BLUR_MAX_DP] dp. Quantised
     * so the render effect behind `Modifier.blur` is rebuilt at most [OUTGOING_BLUR_STEPS]
     * times per roll instead of every frame (a render effect rebuilt per frame drops frames).
     */
    const val OUTGOING_BLUR_STEPS = 3
    const val OUTGOING_BLUR_MAX_DP = 6f

    /** Downward offset (dp) of the promoting row at progress [p]: second row's centre -> first's. */
    fun activeRiseDp(p: Float): Float = (1f - p.coerceIn(0f, 1f)) * ACTIVE_LINE_DP

    /** Scale of the promoting row at [p]: 0.833 -> 1. */
    fun activeScale(p: Float): Float {
        val t = p.coerceIn(0f, 1f)
        return PROMOTE_SCALE + (1f - PROMOTE_SCALE) * t
    }

    /** Ink of the promoting row at [p]: 0.50 -> 1. */
    fun activeAlpha(p: Float): Float {
        val t = p.coerceIn(0f, 1f)
        return NEXT_ALPHA + (1f - NEXT_ALPHA) * t
    }

    /** Offset (dp) of the new next line below its slot at [p]: one next line height -> 0. */
    fun incomingRiseDp(p: Float): Float = (1f - p.coerceIn(0f, 1f)) * NEXT_LINE_DP

    /** Ink of the new next line at [p]: 0 -> 0.50. */
    fun incomingAlpha(p: Float): Float = NEXT_ALPHA * p.coerceIn(0f, 1f)

    /** Offset (dp) of the leaving line at [p]: one singing line height upward -> 0. */
    fun outgoingRiseDp(p: Float): Float = -p.coerceIn(0f, 1f) * ACTIVE_LINE_DP

    /** Ink of the leaving line at [p] (0..1 over the roll): 1 -> 0 on [OUTGOING_EASING]. */
    fun outgoingAlpha(p: Float): Float = 1f - OUTGOING_EASING.transform(p.coerceIn(0f, 1f))

    /** Scale of the leaving line at [p]: 1 -> 0.96. */
    fun outgoingScale(p: Float): Float = 1f - (1f - OUTGOING_SCALE_END) * p.coerceIn(0f, 1f)

    /** Blur (dp) of the leaving line at [p], in [OUTGOING_BLUR_STEPS] whole steps. */
    fun outgoingBlurDp(p: Float): Float {
        val t = p.coerceIn(0f, 1f)
        val step = (t * OUTGOING_BLUR_STEPS).toInt().coerceIn(0, OUTGOING_BLUR_STEPS)
        return OUTGOING_BLUR_MAX_DP * step / OUTGOING_BLUR_STEPS
    }
}
