package dev.lelonio.square.velo.data

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How fast the "water flow" moves run, as a multiplier of the measured motion clock.
 *
 * 1.00x is the clock itself: the launch mark holding 150ms and flying in 660ms, the mini
 * player growing into the page on `spring(dampingRatio = 0.96, stiffness = 80)`. Everything
 * the app plays is that clock multiplied by this one number, and the curves never change - a
 * faster setting is the same move in less time, not a different move.
 *
 * The setting is a slider from [MIN] to [MAX] in [STEP] steps, with five named presets to
 * start from. Pure and plain Kotlin, so the arithmetic can be checked without a screen
 * ([dev.lelonio.square.velo.V180Test]).
 */
object FlowPace {

    /** The slowest the slider goes: 0.50x, every move twice as long. */
    const val MIN = 0.5f

    /** The fastest: 2.00x. */
    const val MAX = 2.0f

    /** The slider's own step, a twentieth of a turn. */
    const val STEP = 0.05f

    /** 1.00x: the measured motion's own clock. */
    const val NORMAL = 1.0f

    /**
     * The opening logo's own clock: 0.50x, twice the measured flight.
     *
     * The launch is the one move the listener watches every single time, and the flight to
     * the header at the measured 660ms reads as a jump on a phone. It has its own setting
     * now, so the opening can be slow and dreamy while the player answers the hand at
     * 1.00x and above (v2.8.0).
     */
    const val INTRO_DEFAULT = 0.5f

    /**
     * The pace a fresh install opens with: 1.00x, the measured motion's own clock.
     *
     * v2.4.0 forced 1.80x on every launch and the listener sent the screen recording back:
     * the opening mark crossed to the header in 366ms instead of the reference's 660ms and
     * the app felt like it was skipping. v2.7.0 opens at the measured pace again and leaves
     * the slider (which still reaches 2.00x) to the listener.
     */
    const val DEFAULT = 1.00f

    /**
     * The pace v2.4.0 forced on every existing listener, once. v2.7.0 puts a listener who
     * never moved off it back on the measured clock (see SettingsStore's migration).
     */
    const val FORCED_240 = 1.80f

    /** The slow preset's pace, named for the test and the settings line. */
    const val SLOW = 0.65f

    const val FAST = 1.5f

    data class Option(val value: Float, val label: String, val scale: String) {
        /** The one the app opens with. */
        val isDefault: Boolean get() = abs(value - DEFAULT) < 0.001f
    }

    /**
     * The presets: five moods rather than five numbers.
     *
     * They are only landing points - the slider between them is the real setting - but they
     * are what makes the choice quick: 여운 for the longest of the moves, 물결 and 감성 in the
     * middle, 부드럽게 and 경쾌하게 when the page should hurry.
     */
    val options = listOf(
        Option(0.65f, "여운", "0.65x"),
        Option(0.80f, "물결", "0.80x"),
        Option(1.00f, "감성", "1.00x"),
        Option(1.20f, "부드럽게", "1.20x"),
        Option(1.50f, "경쾌하게", "1.50x"),
        // The fastest preset, kept from v2.4.0 for a listener who liked that pace.
        Option(1.80f, "생동감", "1.80x")
    )

    /** The preset nearest [value], when the value is close enough to be called that preset. */
    fun presetOf(value: Float): Option? {
        val clean = snap(value)
        return options.firstOrNull { abs(it.value - clean) < 0.001f }
    }

    /**
     * A stored or dragged value, put on the slider's own grid.
     *
     * Every move is therefore exactly one of the steps, which is what lets the setting show
     * "1.35x" and mean it: the float a slider hands back (1.3500001) would otherwise be
     * stored and displayed differently from the number under the thumb.
     */
    fun snap(value: Float): Float {
        val clamped = when {
            value.isNaN() -> DEFAULT
            else -> value.coerceIn(MIN, MAX)
        }
        val steps = (clamped / STEP).roundToInt()
        return ((steps * STEP * 100f).roundToInt() / 100f).coerceIn(MIN, MAX)
    }

    /** A stored value is clamped onto the slider, so a bad row cannot freeze a move. */
    fun normalize(value: Float): Float = snap(value)

    /** "1.35x", always two decimals, so the dial reads as one scale. */
    fun scale(value: Float): String = String.format(Locale.US, "%.2fx", snap(value))

    /** The preset's name, or "직접 설정" once the slider has left them. */
    fun label(value: Float): String = presetOf(value)?.label ?: "직접 설정"

    /**
     * The time one move takes at this pace, for a tween's duration.
     *
     * A pace above 1.00x is a hurry: the same move covers the same distance in *less* time,
     * which is what the slider's name promises. (Until v2.4.0 this multiplied the clock,
     * so a fast setting made the launch's own flight crawl while every spring ran sooner.)
     */
    fun duration(ms: Int, speed: Float): Int =
        (ms / normalize(speed)).toInt().coerceAtLeast(40)
}
