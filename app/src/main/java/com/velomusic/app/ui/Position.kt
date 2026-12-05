package com.velomusic.app.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
    var position by remember(key) { mutableLongStateOf(PlaybackManager.currentPosition()) }
    val playingNow = rememberUpdatedState(playing)

    LaunchedEffect(key, playing, smooth) {
        var anchorPos = PlaybackManager.currentPosition()
        var anchorAt = SystemClock.elapsedRealtime()
        var lastSample = anchorAt

        fun sample(now: Long) {
            if (now - lastSample < SAMPLE_MS) return
            lastSample = now
            val real = PlaybackManager.currentPosition()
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
                position = if (playingNow.value) anchorPos + (now - anchorAt) else PlaybackManager.currentPosition()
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
                    anchorPos = PlaybackManager.currentPosition()
                    anchorAt = now
                    position = anchorPos
                }
            }
        }
    }
    return position
}

private const val SAMPLE_MS = 240L
private const val DRIFT_MS = 450L
