package com.velomusic.app.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl

/**
 * The player's buffering numbers (v1.1.3).
 *
 * Lite plays the light m4a stream straight into the audio sink, and the only buffering
 * wait before the first sound is how much audio ExoPlayer insists on having before it
 * starts. The old numbers (1.5s before playback, 3s after a rebuffer, 30s/120s window)
 * made a song that was already resolved - and often already partly in the disk cache -
 * still sit silent for a second and a half.
 *
 * The start threshold is now 750ms of audio and a rebuffer resumes at 1.5s; the window
 * stays comfortably large (15s kept, 60s at most) so a mobile connection that dips
 * mid-song still has seconds of audio in hand and does not cut in and out. On the light
 * stream 750ms is only a handful of kilobytes, and the prefetched head start covers it.
 */
@OptIn(UnstableApi::class)
object PlaybackTuning {

    /** Audio kept buffered once it is there (the floor after a rebuffer). */
    const val MIN_BUFFER_MS = 15_000

    /** The most audio buffered ahead. */
    const val MAX_BUFFER_MS = 60_000

    /** How much audio must be ready before the first sound plays. */
    const val BUFFER_FOR_PLAYBACK_MS = 750

    /** How much audio must be ready to resume after the buffer ran dry. */
    const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 1_500

    fun newLoadControl(): DefaultLoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            MIN_BUFFER_MS,
            MAX_BUFFER_MS,
            BUFFER_FOR_PLAYBACK_MS,
            BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
        )
        .build()
}
