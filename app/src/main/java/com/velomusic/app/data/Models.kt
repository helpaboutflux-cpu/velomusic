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
    val match: String? = null,
    /**
     * The title and artist this row was first known by, when they were later localised.
     *
     * A Korean store row can carry "내꺼 하는 법 / 아야츠노 유니" while YouTube's own audio of
     * the same recording is uploaded under its English title. The row is shown in Korean but
     * the original spelling stays here as a second search key, so the stream and the lyrics
     * are found under either name.
     */
    val alias: String? = null,
    /**
     * When the record was released, in epoch milliseconds, when the catalogue said so.
     *
     * A store answer carries the album's release date for every song. The artist page needs
     * it to put the newest work first: a list sorted by how well a search matched the name
     * has no idea which song is new, which is why the newest release could be missing from
     * an artist page while the same song sat in a search answer (v2.1.0). 0 means unknown.
     */
    val releasedAt: Long = 0L,
    /**
     * The YouTube channel this row was uploaded by, when the source could tell it apart
     * from the artist name.
     *
     * A YouTube Music catalogue row has no channel: its id is a released song and the
     * `artist` column is the artist. A row from YouTube's own search holds the uploader in
     * `artist`, which for a stage cut is the broadcaster, not the singer. The official-audio
     * gate needs that difference to tell "the artist's own upload" from "a channel that
     * happened to match the name" (v2.0.2).
     */
    val sourceChannel: String? = null,
    /**
     * The uploader's YouTube channel page, when the source gave it (v2.15.14).
     *
     * A video row opened from the YouTube tab goes to the channel's own YouTube page
     * (videos, shorts, playlists), never to the music artist page. Both `/channel/UC…`
     * and the `/@handle` form are accepted.
     */
    val channelUrl: String? = null,
    /**
     * How many people watched it, when the source said (v2.7.0). Zero means the source did
     * not say; the YouTube search's 인기 order reads this and never invents it.
     */
    val views: Long = 0L,
    /** When the video went up, epoch millis, when the source said (v2.7.0). */
    val uploadedAt: Long = 0L,
    /**
     * The upload's own title, when this row was resolved to a video and then renamed to the
     * song's title (v2.14.4).
     *
     * The app shows a row by the song's name, so a stage, a broadcast cut or a live clip that
     * was picked by mistake looked exactly like the recording - and the remembered upload
     * could never be recognised as the wrong one again. The evidence stays here: the title the
     * uploader wrote, which is what tells a performance from the audio.
     */
    val uploadTitle: String? = null,
    /**
     * The upload's own artist credit (or channel) when this row was resolved to a video and
     * then renamed to the song's artist (v2.15.5).
     *
     * The song's row says the artist the listener asked for; a wrong remembered upload kept
     * that same artist and so could never be told apart from the right one. The credit the
     * candidate really carried stays here and is what a remembered answer is judged by.
     */
    val uploadArtist: String? = null,
    /**
     * YouTube Music's own classification of the row: `MUSIC_VIDEO_TYPE_ATV` is the official
     * audio track, `MUSIC_VIDEO_TYPE_OMV` its music video (v2.15.5). Null when the source
     * does not say.
     */
    val videoType: String? = null
) {
    val isLocal: Boolean get() = !localPath.isNullOrEmpty()

    /**
     * The title this row was known by before it was localised, read off [alias].
     *
     * The alias is written "original title original artist", so the artist's own spelling
     * is cut off the end when it is still there; when the artist was localised too, the
     * whole phrase stands in. It is the second key every lookup uses when the Korean name
     * finds nothing - the stream, the artist, and now the lyrics (v2.5.0).
     */
    val originalTitle: String?
        get() {
            val phrase = alias?.trim().orEmpty()
            if (phrase.isEmpty()) return null
            val by = artist.trim()
            if (by.isNotEmpty() && phrase.endsWith(by, ignoreCase = true)) {
                val cut = phrase.dropLast(by.length).trim().trimEnd('-', '–', '—', '·').trim()
                if (cut.isNotEmpty()) return cut
            }
            return phrase.takeIf { !it.equals(title, ignoreCase = true) }
        }

    /** The artist's original spelling, when [alias] still ends with it. */
    val originalArtist: String?
        get() {
            val phrase = alias?.trim().orEmpty()
            val by = artist.trim()
            if (phrase.isEmpty() || by.isEmpty()) return null
            return by.takeIf { phrase.endsWith(it, ignoreCase = true) }
        }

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
        if (alias != null) put("alias", alias)
        if (sourceChannel != null) put("ch", sourceChannel)
        if (channelUrl != null) put("curl", channelUrl)
        if (releasedAt > 0L) put("rel", releasedAt)
        if (views > 0L) put("views", views)
        if (uploadedAt > 0L) put("up", uploadedAt)
        if (uploadTitle != null) put("upt", uploadTitle)
        if (uploadArtist != null) put("upa", uploadArtist)
        if (videoType != null) put("vtype", videoType)
    }

    companion object {
        /**
         * A row read back from a session, a playlist, a cache or the library file.
         *
         * The words are decoded here, and not only where a row arrives from the network:
         * a row saved by a build that did not yet decode them is read again on every
         * launch, so `롤린 (Rollin&#x27;)` would come back in the queue for ever. Decoding at
         * this one door means every stored row - the session the app reopens on, the
         * queues, the playlists, the home cache and the synced copy - is clean (v2.9.1).
         */
        fun fromJson(o: JSONObject): Track = Track(
            id = o.optString("id"),
            title = HtmlText.decode(o.optString("title")),
            // A YouTube topic channel is named after its artist with the suffix the system
            // gives it ("Mad Clown - Topic"). A row saved or restored by an older build
            // kept that suffix in the mini player and the notification, so the name is
            // cleaned here, at the one door every stored row comes through (v2.9.3).
            artist = com.velomusic.app.net.ArtistNames.display(HtmlText.decode(o.optString("artist"))),
            album = HtmlText.decode(o.optString("album")).takeIf { it.isNotEmpty() },
            thumbnail = o.optString("thumbnail").takeIf { it.isNotEmpty() },
            durationSec = o.optLong("duration"),
            kind = runCatching { TrackKind.valueOf(o.optString("kind", "MUSIC")) }.getOrDefault(TrackKind.MUSIC),
            localPath = o.optString("local").takeIf { it.isNotEmpty() },
            explicit = o.optBoolean("explicit"),
            match = o.optString("match").takeIf { it.isNotEmpty() },
            alias = HtmlText.decode(o.optString("alias")).takeIf { it.isNotEmpty() },
            sourceChannel = HtmlText.decode(o.optString("ch")).takeIf { it.isNotEmpty() },
            channelUrl = o.optString("curl").takeIf { it.isNotEmpty() },
            releasedAt = o.optLong("rel", 0L),
            views = o.optLong("views", 0L),
            uploadedAt = o.optLong("up", 0L),
            uploadTitle = HtmlText.decode(o.optString("upt")).takeIf { it.isNotEmpty() },
            uploadArtist = HtmlText.decode(o.optString("upa")).takeIf { it.isNotEmpty() },
            videoType = o.optString("vtype").takeIf { it.isNotEmpty() }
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
    val updatedAt: Long = createdAt,
    /**
     * When the listener last saved this list into the library: the moment a chart was kept,
     * a mix was stored, or a curated playlist was copied. A chart is saved again as it
     * changes, so this moves with each refresh while [createdAt] stays the first save
     * (v2.12.0). Zero means the list predates the record, and the sheet says the month the
     * statistics remember instead.
     */
    val savedAt: Long = 0L,
    /**
     * A cover the listener chose from the gallery (a file path in this app's own storage).
     * When it is null the cover is drawn from the playlist's own songs, four at a time.
     */
    val cover: String? = null
) {
    /**
     * A playlist that came from the YouTube account and is kept in step with it.
     *
     * This used to answer yes for any playlist that remembered a source, which filed a
     * chart or a curation page saved into the library under 유튜브 instead of 내 재생목록
     * (v2.9.3). Only the account's own mirror is created with the `pl_yt_` id; a saved list
     * is the listener's own whatever source it keeps.
     */
    val isSynced: Boolean get() = id.startsWith(LibraryOrder.MIRROR_PREFIX)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("savedAt", savedAt)
        if (sourceId != null) put("sourceId", sourceId)
        if (cover != null) put("cover", cover)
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
                // The playlist's name comes from a page as often as from a hand: "&amp;" and
                // an encoded apostrophe belong in the store, not matched against the screen.
                name = HtmlText.decode(o.optString("name")),
                tracks = items,
                createdAt = o.optLong("createdAt"),
                sourceId = o.optString("sourceId").takeIf { it.isNotEmpty() },
                updatedAt = o.optLong("updatedAt", o.optLong("createdAt")),
                savedAt = o.optLong("savedAt", 0L),
                cover = o.optString("cover").takeIf { it.isNotEmpty() }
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
    val cards: List<BrowseCard> = emptyList(),
    /**
     * A row whose place on the page is kept while its answer is still travelling (v2.9.2).
     *
     * The home used to draw only the shelves that had already answered, so a slow network
     * meant a page that was short and then jumped as rows appeared. A placeholder carries the
     * row's own title and nothing else; the row is filled the moment its songs arrive, and a
     * row that ends up with nothing is taken off the page when the load finishes.
     */
    val loading: Boolean = false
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
    val tabs: List<ChannelTab>,
    /** The channel's `@handle`, when YouTube printed one (v2.15.14). */
    val handle: String? = null,
    /** The `UC…` id, which the channel's own browse endpoint takes. */
    val channelId: String? = null
)

/**
 * The YouTube watch page's own information for a video (v2.15.14): what the /next answer
 * carries above the related videos — the title, view and date line, description and the
 * channel that uploaded it — plus the algorithm's related videos.
 */
data class WatchMeta(
    val videoId: String,
    val title: String = "",
    val viewsText: String = "",
    val dateText: String = "",
    val description: String = "",
    val channelName: String = "",
    val channelUrl: String? = null,
    val channelAvatar: String? = null,
    val subscriberText: String = "",
    val related: List<Track> = emptyList()
)

/** The channel header YouTube's browse answer prints: name, handle, subscribers, banner. */
data class ChannelHeaderInfo(
    val channelId: String,
    val name: String,
    val handle: String? = null,
    val avatar: String? = null,
    val banner: String? = null,
    val subscriberText: String = "",
    val description: String = "",
    val url: String? = null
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
    val videos: List<Track> = emptyList(),
    /**
     * The artist's newest releases, newest first, as the store dates them.
     *
     * Kept beside [songs] because the two orders answer different questions: [songs] is
     * the discography as it is played (this device's rows, then the catalogue), and this
     * list is what came out most recently, which is the first thing the artist page now
     * shows (v2.1.0).
     */
    val latest: List<Track> = emptyList(),
    /**
     * The artists YouTube Music lists beside this one ("팬이 좋아할 만한 다른 아티스트",
     * v2.15.5): the service's own neighbours, ahead of anything guessed from this device.
     */
    val related: List<ArtistCatalog.ArtistRef> = emptyList(),
    /** YouTube Music's public playlists for the artist (v2.15.5). */
    val playlists: List<PlaylistCard> = emptyList()
) {
    val isEmpty: Boolean get() = songs.isEmpty() && albums.isEmpty() && videos.isEmpty()
}

/** YouTube Music's own page for an artist, as the browse answer reads it (v2.15.5). */
data class ArtistMusic(
    val name: String = "",
    val avatar: String? = null,
    val subscribersText: String? = null,
    val songs: List<Track> = emptyList(),
    /** `VLOLAK5uy_…`: the playlist behind "모든 노래", opened for the full list. */
    val allSongsId: String? = null,
    val albums: List<BrowseCard> = emptyList(),
    val videos: List<Track> = emptyList(),
    val related: List<RelatedArtist> = emptyList(),
    val playlists: List<PlaylistCard> = emptyList()
)

data class RelatedArtist(val name: String, val channelId: String, val image: String?)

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
