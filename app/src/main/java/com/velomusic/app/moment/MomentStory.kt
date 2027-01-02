package com.velomusic.app.moment

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.velomusic.app.ui.lerpF
import kotlin.math.abs

/*
 * The story's clock.
 *
 * One clock runs straight through every page, as in the reference app's yearly story
 * (Mochy Music, GPL-3.0 - see THIRD-PARTY-NOTICES.md): a page that leaves and the one that
 * arrives never cut, because they are both drawn from the same number of seconds. A tap
 * glides the clock quickly to the next beat instead of jumping, so whatever happens on the
 * way is seen rather than skipped.
 */

/** The story's pages, their own lengths, and the beats a tap glides to. */
enum class MomentChapter(val durationSec: Float, val beats: FloatArray) {
    INTRO(13.2f, floatArrayOf(1.4f, 6.8f, 10.8f)),
    MINUTES(10.2f, floatArrayOf(1.6f, 4.4f, 7.2f)),
    ARTIST(10.0f, floatArrayOf(1.4f, 6.6f)),
    ARTIST_LIST(6.4f, floatArrayOf(2.0f)),
    STREAK(6.0f, floatArrayOf(1.8f)),
    SONGS(7.6f, floatArrayOf(1.6f, 5.0f)),
    TOP_SONG(7.4f, floatArrayOf(1.9f)),
    ALBUM_INTRO(5.4f, floatArrayOf(2.2f)),
    TOP_ALBUM(7.2f, floatArrayOf(2.0f)),
    GENRE(9.0f, floatArrayOf(1.6f, 6.2f)),
    OUTRO(6.2f, floatArrayOf(1.9f))
}

/** A page is put together this long before it starts. */
const val MomentLeadSec = 1.0f

/** ... and keeps drawing this long after it ends, where its exit plays over the next page. */
const val MomentTailSec = 1.8f

/** The curves the story's entrances, exits and travels run on. */
object Curves {
    /** Quick off the mark, a long silky settle. */
    val smooth: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** For something travelling from one place to another. */
    val inOut: Easing = CubicBezierEasing(0.42f, 0f, 0.18f, 1f)

    /** Leaving: slow at first, then gone. */
    val exit: Easing = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)
}

/** [t]'s place inside [start]..[end], as 0..1. */
fun seg(t: Float, start: Float, end: Float): Float {
    if (end <= start) return if (t >= end) 1f else 0f
    return ((t - start) / (end - start)).coerceIn(0f, 1f)
}

fun smoothSeg(t: Float, start: Float, end: Float): Float = Curves.smooth.transform(seg(t, start, end))

fun morphSeg(t: Float, start: Float, end: Float): Float = Curves.inOut.transform(seg(t, start, end))

fun exitSeg(t: Float, start: Float, end: Float): Float = Curves.exit.transform(seg(t, start, end))

/** A scene's entrance over [length] seconds from [start]. */
fun inAt(s: Float, start: Float, length: Float = 1f): Float = smoothSeg(s, start, start + length)

/** A scene's exit: slow at first, then gone. */
fun outAt(s: Float, start: Float, length: Float = 0.9f): Float = exitSeg(s, start, start + length)

/** A travel from one place to another. */
fun moveAt(s: Float, start: Float, length: Float = 1f): Float = morphSeg(s, start, start + length)

/** Smoothstep with no kink at either end. */
fun smootherStep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * x * (x * (x * 6f - 15f) + 10f)
}

/** A number easing from 0 to 1 like the story's clock does. */
fun countUp(progress: Float, digits: Int = 0): Float =
    Curves.smooth.transform(progress.coerceIn(0f, 1f))

/**
 * The story's state: where the clock is, whether it is held, and which pages are mounted.
 *
 * The clock is stepped by one frame loop in the story screen (60 times a second while it is
 * visible) so nothing in the scenes has a clock of its own to drift against.
 */
@Stable
class MomentTimeline(private val chapters: List<MomentChapter> = MomentChapter.entries.toList()) {

    private val starts = startsOf(chapters)

    var storySeconds by mutableFloatStateOf(0f)
        private set

    var isPaused by mutableStateOf(false)
    var isShareOpen by mutableStateOf(false)
    var isSheetOpen by mutableStateOf(false)
    var finished by mutableStateOf(false)

    private var glideFrom = 0f
    private var glideTo = 0f
    private var glideElapsed = 0f
    private var glideLength = 0f

    val pages: List<MomentChapter> get() = chapters

    val effectivelyPaused: Boolean
        get() = isPaused || isShareOpen || isSheetOpen

    val totalSeconds: Float
        get() = starts.last() + chapters.last().durationSec

    fun startOf(index: Int): Float = starts.getOrElse(index) { 0f }

    fun indexAt(seconds: Float): Int {
        var found = 0
        for (i in starts.indices) if (seconds >= starts[i]) found = i
        return found
    }

    val currentIndex: Int get() = indexAt(storySeconds)

    val currentChapter: MomentChapter get() = chapters[currentIndex]

    /** How far the page on screen is, for its bar along the top. */
    fun progressOf(index: Int): Float {
        val chapter = chapters.getOrNull(index) ?: return 0f
        return ((storySeconds - startOf(index)) / chapter.durationSec).coerceIn(0f, 1f)
    }

    /** The page's own local second, which every scene is drawn from. */
    fun localOf(index: Int): Float = storySeconds - startOf(index)

    /** The pages being drawn now, packed as first * 32 + last. */
    fun mountedRange(): Int {
        val t = storySeconds
        var first = -1
        var last = -1
        for (i in chapters.indices) {
            val start = starts[i]
            if (t >= start - MomentLeadSec && t <= start + chapters[i].durationSec + MomentTailSec) {
                if (first < 0) first = i
                last = i
            }
        }
        if (first < 0) {
            first = currentIndex
            last = first
        }
        return first * 32 + last
    }

    fun step(dtSec: Float) {
        val dt = dtSec.coerceIn(0f, 0.05f)
        if (glideLength > 0f) {
            glideElapsed += dt
            val f = (glideElapsed / glideLength).coerceAtMost(1f)
            storySeconds = lerpF(glideFrom, glideTo, Curves.inOut.transform(f))
            if (f >= 1f) {
                glideLength = 0f
                // v2.15.35: a glide that was asked to run to the very end finishes there,
                // so the final slide (the outro's big year and "Moment 27은 여기까지") is shown
                // in full instead of the story stopping at its last beat.
                if (storySeconds >= totalSeconds - 0.001f) finished = true
            }
            return
        }
        if (effectivelyPaused || finished) return
        storySeconds = (storySeconds + dt).coerceAtMost(totalSeconds)
    }

    /** Plays on quickly to the next beat; past the last one the story ends. */
    fun tapNext(): Boolean {
        if (isShareOpen || isSheetOpen) return false
        isPaused = false
        val from = if (glideLength > 0f) glideTo else storySeconds
        val next = nextAnchor(from)
        if (next == null) {
            // v2.15.35 ("마지막 부분이 안나오고 끊겨"): the last tap used to stop the clock
            // dead at the outro's last beat (1.9s of 6.2s), so the ending of the final slide
            // was never drawn. Now it glides the outro to its very end and finishes there.
            if (storySeconds < totalSeconds - 0.001f && glideLength <= 0f) {
                glide(totalSeconds)
                return true
            }
            if (glideLength > 0f && glideTo < totalSeconds - 0.001f) {
                glide(totalSeconds)
                return true
            }
            finished = true
            return true
        }
        glide(next)
        return true
    }

    /** Rewinds to where this page settled, or to the page before when it only just settled. */
    fun tapPrevious(): Boolean {
        if (isShareOpen || isSheetOpen) return false
        isPaused = false
        val from = if (glideLength > 0f) glideTo else storySeconds
        val index = indexAt(from)
        val settled = starts[index] + chapters[index].beats.first()
        val target = when {
            from > settled + 0.7f -> settled
            index > 0 -> starts[index - 1] + chapters[index - 1].beats.first()
            else -> 0f
        }
        glide(target)
        return true
    }

    fun togglePause(): Boolean {
        if (isShareOpen || isSheetOpen) return false
        isPaused = !isPaused
        return isPaused
    }

    /** The next press of play after the story ran out starts it again. */
    fun restart() {
        finished = false
        isPaused = false
        storySeconds = 0f
        glideLength = 0f
    }

    fun seekTo(seconds: Float) {
        storySeconds = seconds.coerceIn(0f, totalSeconds)
        glideLength = 0f
    }

    private fun nextAnchor(after: Float): Float? {
        for (i in chapters.indices) {
            for (beat in chapters[i].beats) {
                val at = starts[i] + beat
                if (at > after + 0.05f) return at
            }
        }
        return null
    }

    private fun glide(target: Float) {
        glideFrom = storySeconds
        glideTo = target
        glideElapsed = 0f
        glideLength = (0.45f + 0.06f * abs(target - storySeconds)).coerceIn(0.5f, 1.1f)
    }

    private companion object {
        fun startsOf(chapters: List<MomentChapter>): FloatArray {
            val out = FloatArray(chapters.size.coerceAtLeast(1))
            var at = 0f
            for (i in chapters.indices) {
                out[i] = at
                at += chapters[i].durationSec
            }
            return out
        }
    }
}

/** The story's frame: the concept's 401 x 874 design, put on the real screen. */
data class Mock(val w: Float, val h: Float) {
    fun x(v: Float): Float = v / 401f * w
    fun y(v: Float): Float = v / 874f * h
    fun s(v: Float): Float = v / 401f * w
}

/** How much white the story's quiet labels sit at. */
const val SoftInk = 0.72f
