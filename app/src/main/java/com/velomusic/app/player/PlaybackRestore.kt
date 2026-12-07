package com.velomusic.app.player

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind

/**
 * Rebuilds the app's own queue from the player timeline.
 *
 * When the activity is recreated — the app was closed, the system took the screen away, the
 * process was restarted — the player service still holds the real queue: the song that is
 * playing now, not the one that was on screen before. The information the app needs is put
 * into every media item's metadata and extras when the item is built, so this class can
 * read the timeline back into [Track]s without any of the old in-memory maps.
 *
 * Pure and testable: it only reads the metadata it was given.
 */
object PlaybackRestore {

    const val EX_ARTIST = "velo.artist"
    const val EX_ALBUM = "velo.album"
    const val EX_THUMB = "velo.thumb"
    const val EX_DURATION_SEC = "velo.durationSec"
    const val EX_LOCAL = "velo.local"
    const val EX_KIND = "velo.kind"

    /** The extras that carry everything a [Track] needs across a restart. */
    fun extrasOf(track: Track): Bundle = Bundle().apply {
        putString(EX_ARTIST, track.artist)
        track.album?.let { putString(EX_ALBUM, it) }
        track.thumbnail?.let { putString(EX_THUMB, it) }
        putLong(EX_DURATION_SEC, track.durationSec)
        track.localPath?.let { putString(EX_LOCAL, it) }
        putString(EX_KIND, track.kind.name)
    }

    /** One media item back into a track, or null when the item carries no id. */
    fun trackOf(item: MediaItem?, isVideo: Boolean = false): Track? {
        val id = item?.mediaId?.takeIf { it.isNotBlank() } ?: return null
        val meta: MediaMetadata? = item.mediaMetadata
        val extras = meta?.extras
        val durationSec = extras?.getLong(EX_DURATION_SEC, 0L)?.takeIf { it > 0L }
            ?: ((meta?.durationMs ?: 0L) / 1000L).takeIf { it > 0L }
            ?: 0L
        val kind = runCatching {
            TrackKind.valueOf(extras?.getString(EX_KIND) ?: TrackKind.MUSIC.name)
        }.getOrDefault(TrackKind.MUSIC)
        return Track(
            id = id,
            title = meta?.title?.toString().orEmpty().ifBlank { id },
            artist = extras?.getString(EX_ARTIST)?.takeIf { it.isNotBlank() }
                ?: meta?.artist?.toString().orEmpty(),
            album = extras?.getString(EX_ALBUM)?.takeIf { it.isNotBlank() }
                ?: meta?.albumTitle?.toString()?.takeIf { it.isNotBlank() },
            thumbnail = extras?.getString(EX_THUMB)?.takeIf { it.isNotBlank() }
                ?: meta?.artworkUri?.toString(),
            durationSec = durationSec,
            kind = if (isVideo) TrackKind.VIDEO else kind,
            localPath = extras?.getString(EX_LOCAL)?.takeIf { it.isNotBlank() }
        )
    }

    /** The whole timeline in order. Rows without a playable id are dropped. */
    fun queueOf(items: List<MediaItem>, video: Boolean = false): List<Track> =
        items.mapNotNull { trackOf(it, video) }

    /**
     * Where the playing item sits in the queue the app knows. By id, never by index: the
     * app's queue may hold catalogue rows that the player timeline skipped.
     */
    /**
     * Where the playing item sits in the queue the app knows. By id first, then by the same
     * song under another upload.
     *
     * The title alone is not enough (v2.4.0): two different songs can share a title, and a
     * queue row was being selected for the wrong one that way. A row is matched only when its
     * title *and* artist agree.
     */
    fun indexOf(queue: List<Track>, currentId: String?): Int {
        if (currentId.isNullOrBlank()) return -1
        val byId = queue.indexOfFirst { it.id == currentId }
        if (byId >= 0) return byId
        val same = queue.firstOrNull { it.title == currentId }
        if (same == null) return -1
        return queue.indexOfFirst {
            it.title.equals(same.title, ignoreCase = true) &&
                it.artist.equals(same.artist, ignoreCase = true)
        }
    }

    /** True when the player's timeline and the app's queue describe the same songs. */
    fun matches(queue: List<Track>, items: List<MediaItem>): Boolean {
        if (queue.size != items.size) return false
        for (i in queue.indices) {
            if (queue[i].id != items[i].mediaId) return false
        }
        return true
    }
}
