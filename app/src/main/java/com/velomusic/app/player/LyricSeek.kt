package com.velomusic.app.player

import androidx.media3.common.C
import androidx.media3.common.Player

/**
 * Safe seeking from a lyric line or the progress bar (v2.15.9).
 *
 * The report: "노래가 대기중일때 가사 뒷부분을 누르면 다른 노래로 넘어가버려".
 *
 * What happened: while a tapped song was still loading (the player BUFFERING with
 * `duration` still `C.TIME_UNSET`, or the player still holding the previous song while the
 * screen already showed the new one) a tap on a late lyric line called `seekTo(target)`
 * on a player that had no duration to bound it. The target was past what the stream had,
 * the player reported `STATE_ENDED` right after preparing, and the app's end-of-track
 * handler did what it is meant to do at the end of a song - it moved to the next song.
 *
 * The rules here are pure so they can be checked without a player:
 *
 *  - a seek only moves the playhead of the track the player actually holds and only once
 *    it is READY with a known duration;
 *  - a seek asked for while the song loads (or while the player still holds the previous
 *    song) is queued against that exact track id and applied when that track is READY;
 *  - a seek never lands closer than [END_MARGIN_MS] to the end of the track, so even the
 *    very last lyric line cannot end the song and advance to the next one;
 *  - a queued seek is dropped when the track changes or it belongs to another track.
 */
object LyricSeek {

    /** A seek never lands closer than this to the end of the track. */
    const val END_MARGIN_MS = 1_000L

    /** A seek waiting for the player to be READY on its own track. */
    data class Pending(val trackId: String, val targetMs: Long)

    /** What a requested seek should do right now. */
    sealed class Decision {
        /** Move the playhead to [positionMs] now (already clamped inside the track). */
        data class Apply(val positionMs: Long) : Decision()
        /** The track is not ready yet: keep the seek for when it is READY. */
        data class Queue(val pending: Pending) : Decision()
        /** Nothing sensible to do (no song, or a READY player with no track length). */
        object Ignore : Decision()
    }

    /** Whether [playerTrackId] is the track the seek belongs to. */
    fun belongsTo(playerTrackId: String?, trackId: String): Boolean =
        !playerTrackId.isNullOrBlank() && playerTrackId == trackId

    /** Whether [durationMs] is a real length a seek can be clamped against. */
    fun knownDuration(durationMs: Long): Boolean =
        durationMs > 0L && durationMs != C.TIME_UNSET && durationMs != C.TIME_END_OF_SOURCE

    /**
     * The position inside a track of [durationMs] for a seek to [targetMs]:
     * `0 .. (durationMs - END_MARGIN_MS)`, or null when the length is not known.
     */
    fun clamp(targetMs: Long, durationMs: Long): Long? {
        if (!knownDuration(durationMs)) return null
        val max = (durationMs - END_MARGIN_MS).coerceAtLeast(0L)
        return targetMs.coerceAtLeast(0L).coerceAtMost(max)
    }

    /**
     * What a seek to [targetMs] on [trackId] should do, given the player right now.
     *
     * [playerTrackId] is the media id of the item the player currently holds,
     * [playerItemCount] how many items it holds, [playbackState] its
     * [Player.STATE_*] and [durationMs] its reported duration (`C.TIME_UNSET` while it is
     * still preparing).
     */
    fun decide(
        trackId: String?,
        targetMs: Long,
        playerTrackId: String?,
        playerItemCount: Int,
        playbackState: Int,
        durationMs: Long
    ): Decision {
        if (trackId.isNullOrBlank()) return Decision.Ignore
        val target = targetMs.coerceAtLeast(0L)
        // Nothing loaded yet, or the player still holds another song (the tapped song is
        // on screen but the player has not moved to it yet): queue for that exact track.
        if (playerItemCount <= 0 || !belongsTo(playerTrackId, trackId)) {
            return Decision.Queue(Pending(trackId, target))
        }
        // Loading / buffering / paused mid-open: a seek now is what ended the song.
        if (playbackState != Player.STATE_READY) {
            return Decision.Queue(Pending(trackId, target))
        }
        // READY with no usable length: never hand the player an unbounded target.
        val position = clamp(target, durationMs) ?: return Decision.Ignore
        return Decision.Apply(position)
    }

    /** Whether a queued seek still belongs to the item that became READY. */
    fun appliesTo(pending: Pending, readyTrackId: String?): Boolean =
        belongsTo(readyTrackId, pending.trackId)

    /** The clamped position a queued seek lands on when its own track is READY, or null. */
    fun resolvePending(pending: Pending, readyTrackId: String?, durationMs: Long): Long? {
        if (!appliesTo(pending, readyTrackId)) return null
        return clamp(pending.targetMs, durationMs)
    }

    /** Whether the track has moved on from the queued seek (so the queue must be dropped). */
    fun isStale(pending: Pending?, currentTrackId: String?): Boolean =
        pending != null && pending.trackId != currentTrackId
}
