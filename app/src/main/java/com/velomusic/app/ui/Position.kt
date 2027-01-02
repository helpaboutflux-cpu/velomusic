package com.velomusic.app.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.velomusic.app.data.TvLinkState
import com.velomusic.app.data.TvNowBar
import com.velomusic.app.player.PlaybackManager
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * The playhead, sampled from the player every few hundred milliseconds and interpolated
 * with the monotonic clock in between.
 *
 * Asking the player on every frame would mean 60 binder calls a second, and asking it only
 * a couple of times a second makes the clock and the lyric sweep step in jumps. One sample
 * per [SAMPLE_MS] plus interpolation gives a smooth value while the number the player
 * reports always wins within a frame or two. A seek shows up as a disagreement bigger than
 * [DRIFT_MS] and re-anchors immediately.
 *
 * [smooth] drives the update rate: a frame clock while the lyric line is sweeping, and a
 * relaxed timer when nothing needs per-frame precision (paused, or the cover/queue panes).
 */
@Composable
fun rememberPlaybackPosition(playing: Boolean, key: Any?, smooth: Boolean = true): Long {
    // v2.15.9: the playhead belongs to the track with [key]: while the player still holds
    // another song (a pending tap, a track change in flight) the clock starts at 0:00 instead
    // of borrowing the previous song's position.
    var position by remember(key) { mutableLongStateOf(PlaybackManager.positionFor(key)) }
    val playingNow = rememberUpdatedState(playing)
    // v2.15.8: the paused half-second timer wakes the main thread; it has no business
    // running while the screen is in the background / off.
    val screenActive = rememberScreenActive()

    LaunchedEffect(key, playing, smooth, screenActive) {
        if (!screenActive) return@LaunchedEffect
        var anchorPos = PlaybackManager.positionFor(key)
        var anchorAt = SystemClock.elapsedRealtime()
        var lastSample = anchorAt

        fun sample(now: Long) {
            if (now - lastSample < SAMPLE_MS) return
            lastSample = now
            val real = PlaybackManager.positionFor(key)
            val isPlaying = playingNow.value
            val predicted = if (isPlaying) anchorPos + (now - anchorAt) else anchorPos
            if (!isPlaying || abs(real - predicted) > DRIFT_MS) {
                anchorPos = real
                anchorAt = now
            }
        }

        if (!playing || !smooth) {
            // Nothing needs a frame clock here: a quiet timer keeps the number right
            // without waking the display pipeline sixty times a second.
            while (true) {
                val now = SystemClock.elapsedRealtime()
                sample(now)
                position = if (playingNow.value) anchorPos + (now - anchorAt) else PlaybackManager.positionFor(key)
                delay(if (playingNow.value) 100 else 500)
            }
        }

        while (true) {
            withFrameNanos { _ ->
                val now = SystemClock.elapsedRealtime()
                sample(now)
                val isPlaying = playingNow.value
                if (isPlaying) {
                    // Keep the reported value from running past the end of the track.
                    position = anchorPos + (now - anchorAt)
                } else {
                    anchorPos = PlaybackManager.positionFor(key)
                    anchorAt = now
                    position = anchorPos
                }
            }
        }
    }
    return position
}

/**
 * The same clock as [rememberPlaybackPosition], handed down as an object instead of a number.
 *
 * A `Long` parameter is read where it is passed, which is the *composition*: the player read
 * its own playhead in `PlayerOverlay` and in every pane under it, so a song that was playing
 * recomposed the cover, the seek line, the times, the words and the queue sixty to a hundred
 * and twenty times a second. What the listener felt was every touch answering a frame or two
 * late - the main thread was never idle.
 *
 * The clock therefore lives in three snapshot states that only the readers subscribe to:
 *
 *  - [ms] changes every frame and is meant to be read inside a draw or layout lambda (a
 *    seek bar's `Canvas`, a `graphicsLayer`), where it invalidates the drawing alone;
 *  - [second] changes once a second, for anything written as `01:23`;
 *  - [sweep] is the playhead rounded to [SWEEP_STEP_MS], for the word-by-word lyric colour:
 *    the line's spans are rebuilt at that pace instead of at the display's.
 *
 * [layoutMs] changes only when the playhead crosses a value the layout asks about, so a
 * condition such as "before the first line" is evaluated once per crossing rather than per
 * frame. [offsetMs] is the lyric nudge (`autoOffset + userOffset`) applied on top of all of
 * them, written by the player when the song or the nudge changes.
 */
@Stable
class Playhead internal constructor() {

    internal val rawState = mutableLongStateOf(0L)
    internal val secondState = mutableLongStateOf(0L)
    internal val sweepState = mutableLongStateOf(0L)

    /** The lyric nudge of the song on screen: the automatic offset plus the listener's own. */
    var offsetMs by mutableLongStateOf(0L)

    /** The position, to be read in a draw or layout lambda. */
    val ms: Long get() = rawState.longValue

    /** The position including the lyric nudge. */
    val lyricMs: Long get() = rawState.longValue + offsetMs

    /** The whole second the playhead is in: 0, 1000, 2000, ... */
    val second: Long get() = secondState.longValue

    /** The lyric colour's own step: [SWEEP_STEP_MS] at a time. */
    val sweep: Long get() = sweepState.longValue
}

/** How far the lyric sweep steps. 33ms is thirty colour changes a second on one line. */
const val SWEEP_STEP_MS = 33L

/** [ms] rounded down to the sweep's own step. */
internal fun sweepStep(ms: Long): Long = ms / SWEEP_STEP_MS * SWEEP_STEP_MS

/** [ms] rounded down to the whole second a clock is written as. */
internal fun secondStep(ms: Long): Long = (ms / 1000L) * 1000L

/**
 * A playhead that changes at the display's pace while a song plays.
 *
 * The same interpolation as [rememberPlaybackPosition]; the difference is what the number is
 * handed to. Nothing in the player's composition holds the value itself.
 */
@Composable
fun rememberPlayhead(playing: Boolean, key: Any?, smooth: Boolean = true): Playhead {
    val playhead = remember(key) { Playhead() }
    val playingNow = rememberUpdatedState(playing)
    val screenActive = rememberScreenActive()

    LaunchedEffect(key, playing, smooth, screenActive) {
        if (!screenActive) return@LaunchedEffect
        var anchorPos = PlaybackManager.positionFor(key)
        var anchorAt = SystemClock.elapsedRealtime()
        var lastSample = anchorAt
        playhead.rawState.longValue = anchorPos
        playhead.secondState.longValue = secondStep(anchorPos)
        playhead.sweepState.longValue = sweepStep(anchorPos)

        fun sample(now: Long) {
            if (now - lastSample < SAMPLE_MS) return
            lastSample = now
            val real = PlaybackManager.positionFor(key)
            val isPlaying = playingNow.value
            val predicted = if (isPlaying) anchorPos + (now - anchorAt) else anchorPos
            if (!isPlaying || abs(real - predicted) > DRIFT_MS) {
                anchorPos = real
                anchorAt = now
            }
        }

        /** Writes the three readers' states, each only when its own number moved. */
        fun publish(ms: Long) {
            playhead.rawState.longValue = ms
            val second = secondStep(ms)
            if (playhead.secondState.longValue != second) playhead.secondState.longValue = second
            val sweep = sweepStep(ms + playhead.offsetMs)
            if (playhead.sweepState.longValue != sweep) playhead.sweepState.longValue = sweep
        }

        if (!playing || !smooth) {
            // Nothing needs a frame clock here: a quiet timer keeps the number right
            // without waking the display pipeline sixty times a second.
            while (true) {
                val now = SystemClock.elapsedRealtime()
                sample(now)
                publish(if (playingNow.value) anchorPos + (now - anchorAt) else PlaybackManager.positionFor(key))
                delay(if (playingNow.value) 100 else 500)
            }
        }

        while (true) {
            withFrameNanos { _ ->
                val now = SystemClock.elapsedRealtime()
                sample(now)
                if (playingNow.value) {
                    publish(anchorPos + (now - anchorAt))
                } else {
                    anchorPos = PlaybackManager.positionFor(key)
                    anchorAt = now
                    publish(anchorPos)
                }
            }
        }
    }
    return playhead
}

private const val SAMPLE_MS = 240L
private const val DRIFT_MS = 450L

/**
 * v2.15.37 Spotify Connect: the playhead of the TV's live state while the expanded player
 * mirrors the TV's song.
 *
 * The TV broadcasts its `state` every few seconds; between broadcasts the position is carried
 * on from the last reported anchor ([TvNowBar.positionMs]) at the display's pace, exactly like
 * the phone's own [rememberPlayhead] does from the local player. A new broadcast (a new
 * [TvLinkState.lastStateAt]) restarts the loop from the new anchor.
 */
@Composable
fun rememberTvPlayhead(link: TvLinkState, playing: Boolean, key: Any?, smooth: Boolean = true): Playhead {
    val playhead = remember(key) { Playhead() }
    val screenActive = rememberScreenActive()
    val playingNow = rememberUpdatedState(playing)
    val state = link.state
    val anchorPos = state?.positionMs ?: 0L
    val anchorAt = link.lastStateAt
    LaunchedEffect(key, playing, anchorPos, anchorAt, smooth, screenActive) {
        if (!screenActive) return@LaunchedEffect
        fun publish(pos: Long) {
            playhead.rawState.longValue = pos
            val second = secondStep(pos)
            if (playhead.secondState.longValue != second) playhead.secondState.longValue = second
            val sweep = sweepStep(pos + playhead.offsetMs)
            if (playhead.sweepState.longValue != sweep) playhead.sweepState.longValue = sweep
        }
        val current = link.state
        val at = link.lastStateAt
        if (!playing || !smooth) {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                publish(TvNowBar.positionMs(current, at, System.currentTimeMillis()))
                delay(if (playingNow.value) 100 else 500)
            }
        }
        while (true) {
            withFrameNanos { _ ->
                publish(TvNowBar.positionMs(current, at, System.currentTimeMillis()))
            }
        }
    }
    return playhead
}
