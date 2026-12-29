package com.velomusic.app.net

import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.data.WatchMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the YouTube watch screen reads for one video (v2.15.14).
 *
 * The watch page's own `/next` answer supplies everything above the recommendations: the
 * Korean title, view and date line, description, channel row and YouTube's algorithm
 * related videos. When that call fails (a refused request, no network) the extractor's
 * watch-page shelf is the fallback, so the list under the player is never empty because of
 * one endpoint.
 */
object YouTubeWatch {

    fun mergeRelated(videoId: String, next: List<Track>, fallback: List<Track>, limit: Int): List<Track> {
        val primary = Radio.filterRelatedVideos(videoId, next, limit)
        if (primary.isNotEmpty()) return primary
        return Radio.filterRelatedVideos(videoId, fallback, limit)
    }

    suspend fun load(videoId: String, limit: Int = 20): WatchMeta = withContext(Dispatchers.IO) {
        val meta = runCatching { InnerTube.watchMeta(videoId) }.getOrNull()
        val next = meta?.related.orEmpty()
        var related = Radio.filterRelatedVideos(videoId, next, limit)
        if (related.isEmpty()) {
            val fallback = runCatching { YouTubeSource.related(videoId, limit * 2) }.getOrDefault(emptyList())
            related = Radio.filterRelatedVideos(videoId, fallback, limit)
        }
        // v2.15.16: when the watch page's /next and the extractor both came back empty, the
        // YouTube Music related list is the third door (WEB_REMIX next, www.youtube.com).
        // Its rows are songs: kept as videos here, they fill the list under the player.
        if (related.isEmpty()) {
            val music = runCatching { InnerTube.musicRelated(videoId) }.getOrDefault(emptyList())
                .map { it.copy(kind = TrackKind.VIDEO) }
            related = Radio.filterRelatedVideos(videoId, music, limit)
        }
        (meta ?: WatchMeta(videoId)).copy(related = related)
    }
}
