package com.velomusic.app.data

import org.json.JSONArray
import org.json.JSONObject

enum class TrackKind { MUSIC, VIDEO, SHORT }

/**
 * A playable item. Music tracks and YouTube videos share the same shape so a single
 * queue can hold both.
 */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val thumbnail: String? = null,
    val durationSec: Long = 0L,
    val kind: TrackKind = TrackKind.MUSIC,
    val localPath: String? = null,
    val explicit: Boolean = false,
    /**
     * For a song found in a music catalogue (iTunes) the id is not a YouTube id yet: this
     * holds the "title artist" phrase that still has to be matched to a playable video. It
     * is cleared once [id] is a real YouTube video id.
     */
    val match: String? = null
) {
    val isLocal: Boolean get() = !localPath.isNullOrEmpty()

    /** A catalogue song whose stream has not been located on YouTube yet. */
    val needsMatch: Boolean get() = !match.isNullOrBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        if (album != null) put("album", album)
        if (thumbnail != null) put("thumbnail", thumbnail)
        put("duration", durationSec)
        put("kind", kind.name)
        if (localPath != null) put("local", localPath)
        put("explicit", explicit)
        if (match != null) put("match", match)
    }

    companion object {
        fun fromJson(o: JSONObject): Track = Track(
            id = o.optString("id"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            album = o.optString("album").takeIf { it.isNotEmpty() },
            thumbnail = o.optString("thumbnail").takeIf { it.isNotEmpty() },
            durationSec = o.optLong("duration"),
            kind = runCatching { TrackKind.valueOf(o.optString("kind", "MUSIC")) }.getOrDefault(TrackKind.MUSIC),
            localPath = o.optString("local").takeIf { it.isNotEmpty() },
            explicit = o.optBoolean("explicit"),
            match = o.optString("match").takeIf { it.isNotEmpty() }
        )
    }
}

data class Playlist(
    val id: String,
    val name: String,
    val tracks: List<Track> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    /**
     * The YouTube playlist this one mirrors, when it was imported from the account. The id
     * is what keeps a re-sync from adding the same playlist twice, and it survives a rename.
     */
    val sourceId: String? = null,
    /** Last time a row of this playlist changed, used to merge two devices' copies. */
    val updatedAt: Long = createdAt
) {
    /** A playlist that came from the YouTube account and is kept in step with it. */
    val isSynced: Boolean get() = !sourceId.isNullOrBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        if (sourceId != null) put("sourceId", sourceId)
        put("tracks", JSONArray().apply { tracks.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(o: JSONObject): Playlist {
            val arr = o.optJSONArray("tracks") ?: JSONArray()
            val items = ArrayList<Track>(arr.length())
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { items.add(Track.fromJson(it)) }
            }
            return Playlist(
                id = o.optString("id"),
                name = o.optString("name"),
                tracks = items,
                createdAt = o.optLong("createdAt"),
                sourceId = o.optString("sourceId").takeIf { it.isNotEmpty() },
                updatedAt = o.optLong("updatedAt", o.optLong("createdAt"))
            )
        }
    }
}

data class DownloadRecord(
    val track: Track,
    val jobId: Long,
    val path: String,
    val status: String = "pending"
)

/** A card that opens a browse page (album, playlist, artist). */
data class BrowseCard(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnail: String?,
    val pageType: String
)

data class MusicSection(
    val title: String,
    val tracks: List<Track> = emptyList(),
    val cards: List<BrowseCard> = emptyList()
)

data class ChannelCard(
    val name: String,
    val url: String,
    val thumbnail: String?,
    val subscribers: Long = -1L,
    /** The subscriber line exactly as YouTube printed it ("구독자 12.4만명"), when known. */
    val subscribersText: String? = null
)

/** One tab of a channel page: its title and whatever the extractor returned for it. */
data class ChannelTab(
    val title: String,
    val kind: ChannelTabKind,
    val tracks: List<Track> = emptyList(),
    val playlists: List<PlaylistCard> = emptyList()
)

enum class ChannelTabKind { VIDEOS, SHORTS, PLAYLISTS, OTHER }

/** Everything the channel screen shows above and behind its lists. */
data class ChannelDetails(
    val url: String,
    val name: String,
    val avatar: String?,
    val banner: String?,
    val subscriberText: String,
    val description: String,
    val tabs: List<ChannelTab>
)

/** What the signed-in YouTube account contributes to the library screens. */
data class YouTubeLibrary(
    val subscriptions: List<ChannelCard> = emptyList(),
    val playlists: List<PlaylistCard> = emptyList(),
    val liked: List<Track> = emptyList()
)

data class PlaylistCard(
    val title: String,
    val url: String,
    val thumbnail: String?,
    val streamCount: Long = -1L,
    val uploader: String? = null
)

/** Everything the artist page shows, built from the catalogue and YouTube. */
data class ArtistPage(
    val name: String,
    val avatar: String? = null,
    /** The official channel banner, when YouTube exposes one. */
    val banner: String? = null,
    val channelUrl: String? = null,
    val subscribers: Long = -1L,
    val songs: List<Track> = emptyList(),
    val albums: List<BrowseCard> = emptyList(),
    val videos: List<Track> = emptyList()
) {
    val isEmpty: Boolean get() = songs.isEmpty() && albums.isEmpty() && videos.isEmpty()
}

data class SearchResults(
    val videos: List<Track> = emptyList(),
    val channels: List<ChannelCard> = emptyList(),
    val playlists: List<PlaylistCard> = emptyList()
)

/**
 * An artist found by a search or reached from the player. One shape for both the search
 * row and the artist page, so a tap never has to guess what it is opening.
 */
data class ArtistHit(
    val id: String,
    val name: String,
    val thumbnail: String? = null,
    /** "K-POP" or the album a song came from; shown as the quiet second line. */
    val subtitle: String = "",
    val songs: List<Track> = emptyList()
)

/** A browsable collection shown on its own screen. */
data class Collection(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnail: String?,
    val tracks: List<Track>
)
