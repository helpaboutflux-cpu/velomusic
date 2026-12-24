package com.velomusic.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * VeloMusic Lite v1.1.7 — what the LK account sync (`velomusic:v1`) may touch.
 *
 * Lite is the music-only build. Regular VeloMusic keeps three more kinds of things in the same
 * account document: ordinary YouTube video rows, YouTube Shorts rows, and mirrored YouTube
 * playlists (`pl_yt_…`, 나중에 볼 동영상, and the `ytPlaylists` field). The listener asked that
 * **none of those are synced in Lite at all** - not pulled, not merged, not stored locally, not
 * pushed - while normal music (likes, own playlists such as `Reels에서 가져옴` / `Pure Audio에서
 * 가져옴`, listens, albums, follows) keeps syncing exactly as before.
 *
 * The cloud's copy is the other half of the rule: it belongs to the account, and regular
 * VeloMusic must keep finding its videos, shorts and YouTube playlists there. Lite therefore
 * never writes a bare music-only document over it:
 *
 *  - [pullShare] hands the merge only the music fields, with every video/short row and YouTube
 *    playlist already removed;
 *  - [mergeIntoCloud] starts from the account's existing share (every key Lite does not know
 *    stays untouched) and unions **only the music part** of what Lite has: its favorites,
 *    own playlists, listens, albums. The cloud's video/short rows, YouTube playlists and
 *    anything else regular VeloMusic wrote are kept as they are;
 *  - [clean] removes everything YouTube-video/short/playlist from the device's own library
 *    (the migration of what an earlier Lite build had stored, and every later read/write).
 *
 * Pure: no Android, no network, so the rules are checked in unit tests.
 */
object LiteSyncFilter {

    /** An ordinary YouTube video or a Short: never synced, shown or kept by Lite. */
    fun isYouTubeVideoRow(track: Track): Boolean =
        track.kind == TrackKind.VIDEO || track.kind == TrackKind.SHORT

    /** A listen of a YouTube video / Short (kind recorded on the event). */
    fun isYouTubeVideoEvent(event: PlayEvent): Boolean =
        event.kind == TrackKind.VIDEO.name || event.kind == TrackKind.SHORT.name

    /** A playlist that mirrors a YouTube playlist (`pl_yt_…`, 나중에 볼 동영상 포함). */
    fun isYouTubePlaylist(playlist: Playlist): Boolean = LibraryOrder.isMirror(playlist)

    /** Only the music rows of a list. */
    fun musicOnly(tracks: List<Track>): List<Track> = tracks.filterNot { isYouTubeVideoRow(it) }

    /** The cloud keys Lite never reads or writes: the other build's YouTube fields. */
    val YOUTUBE_CLOUD_KEYS = listOf(
        "ytPlaylists", "youtubePlaylists", "videoPlaylists", "shortsPlaylists",
        "videos", "shorts", "watchLater", "youtubeVideos", "youtubeShorts"
    )

    /**
     * The device's library without YouTube videos, Shorts and YouTube playlists.
     *
     * Music playlists are kept; a video/short row that sat inside one of them is taken out of
     * its rows, and a mirrored YouTube playlist is removed whole. Idempotent: a clean library
     * comes back equal, so the caller can tell whether anything was migrated.
     */
    fun clean(state: LibraryState): LibraryState {
        val playlists = state.playlists
            .filterNot { isYouTubePlaylist(it) }
            .map { p -> if (p.tracks.all { !isYouTubeVideoRow(it) }) p else p.copy(tracks = musicOnly(p.tracks)) }
        val albums = state.albums.map { a -> if (a.tracks.all { !isYouTubeVideoRow(it) }) a else a.copy(tracks = musicOnly(a.tracks)) }
        val next = state.copy(
            favorites = musicOnly(state.favorites),
            recent = musicOnly(state.recent),
            downloads = state.downloads.filterNot { isYouTubeVideoRow(it.track) },
            playlists = playlists,
            playEvents = state.playEvents.filterNot { isYouTubeVideoEvent(it) },
            albums = albums
        )
        return if (next == state) state else next
    }

    /**
     * What Lite reads out of the account's share: the music fields only.
     *
     * Video/short rows are dropped from favorites, playlist rows, listens and albums; mirrored
     * YouTube playlists are dropped whole; the YouTube-only keys (`ytPlaylists`, videos, shorts,
     * the live queue) are not carried over at all.
     */
    fun pullShare(share: JSONObject?): JSONObject? {
        if (share == null) return null
        val out = JSONObject()
        out.put("favorites", tracksJson(musicOnly(tracksOf(share.optJSONArray("favorites")))))
        copy(share, "hiddenLikes", out)
        copy(share, "followedArtists", out)
        copy(share, "followedAt", out)
        copy(share, "hiddenHistoryArtists", out)
        copy(share, "likedTimes", out)
        val playlists = playlistsOf(share.optJSONArray("playlists"))
            .filterNot { isYouTubePlaylist(it) }
            .map { it.copy(tracks = musicOnly(it.tracks)) }
        out.put("playlists", playlistsJson(playlists))
        val events = eventsOf(share.optJSONArray("events")).filterNot { isYouTubeVideoEvent(it) }
        out.put("events", eventsJson(events))
        val albums = albumsOf(share.optJSONArray("albums")).map { it.copy(tracks = musicOnly(it.tracks)) }
        out.put("albums", albumsJson(albums))
        copy(share, "hiddenAlbums", out)
        share.optJSONObject("taste")?.let { out.put("taste", JSONObject(it.toString())) }
        share.optJSONObject("blocks")?.let { out.put("blocks", JSONObject(it.toString())) }
        share.optJSONObject("profile")?.let { out.put("profile", JSONObject(it.toString())) }
        return out
    }

    /**
     * The share Lite writes back into `profileData[<active>]` (and the document's top level).
     *
     * [previous] is the share the account already held for this profile (from before this
     * write). Lite's cleaned share ([lite]) is merged **over** it field by field:
     *
     *  - every unknown key of [previous] (regular VeloMusic's `ytPlaylists`, its videos, shorts,
     *    anything a newer build writes) stays exactly as it was;
     *  - favorites, listens and albums are unions: the cloud's own rows (video/short included)
     *    stay, Lite's music rows are added;
     *  - playlists: the cloud's YouTube mirrored playlists and the video/short rows inside any
     *    playlist stay; Lite's own music playlists are added/merged by id (never a `pl_yt_…`);
     *  - the queue, taste and blocks are replaced only by what Lite really has (an empty queue
     *    leaves the cloud's queue alone);
     *  - [wipeMusic] is the "erase library" write: Lite's music lists are emptied while the
     *    cloud's YouTube videos, shorts and YouTube playlists are still preserved.
     */
    fun mergeIntoCloud(previous: JSONObject?, lite: JSONObject?, wipeMusic: Boolean = false): JSONObject {
        val mine = pullShare(lite) ?: JSONObject()
        if (previous == null) return mine
        // Start from the account's own share: anything this build does not manage (YouTube
        // fields of regular VeloMusic, future keys) survives untouched.
        val out = JSONObject(previous.toString())

        val cloudFavorites = tracksOf(previous.optJSONArray("favorites"))
        val liteFavorites = musicOnly(tracksOf(mine.optJSONArray("favorites")))
        val favorites = if (wipeMusic) cloudFavorites.filter { isYouTubeVideoRow(it) }
        else unionTracks(cloudFavorites, liteFavorites)
        out.put("favorites", tracksJson(favorites))

        out.put("hiddenLikes", unionStrings(previous.optJSONArray("hiddenLikes"), mine.optJSONArray("hiddenLikes"), keep = !wipeMusic))
        out.put("followedArtists", unionStrings(previous.optJSONArray("followedArtists"), mine.optJSONArray("followedArtists"), keep = !wipeMusic))
        out.put("followedAt", unionTimes(previous.optJSONObject("followedAt"), mine.optJSONObject("followedAt"), keep = !wipeMusic))
        out.put("hiddenHistoryArtists", unionStrings(previous.optJSONArray("hiddenHistoryArtists"), mine.optJSONArray("hiddenHistoryArtists"), keep = true))
        out.put("likedTimes", unionTimes(previous.optJSONObject("likedTimes"), mine.optJSONObject("likedTimes"), keep = !wipeMusic))

        val cloudPlaylists = playlistsOf(previous.optJSONArray("playlists"))
        val litePlaylists = playlistsOf(mine.optJSONArray("playlists"))
            .filterNot { isYouTubePlaylist(it) }
            .map { it.copy(tracks = musicOnly(it.tracks)) }
        out.put("playlists", playlistsJson(mergeCloudPlaylists(cloudPlaylists, litePlaylists, wipeMusic)))

        val cloudEvents = eventsOf(previous.optJSONArray("events"))
        val liteEvents = eventsOf(mine.optJSONArray("events")).filterNot { isYouTubeVideoEvent(it) }
        out.put(
            "events",
            eventsJson(
                if (wipeMusic) cloudEvents.filter { isYouTubeVideoEvent(it) }
                else mergeEvents(cloudEvents, liteEvents)
            )
        )

        val cloudAlbums = albumsOf(previous.optJSONArray("albums"))
        val liteAlbums = albumsOf(mine.optJSONArray("albums")).map { it.copy(tracks = musicOnly(it.tracks)) }
        out.put("albums", albumsJson(mergeCloudAlbums(cloudAlbums, liteAlbums, wipeMusic)))
        out.put("hiddenAlbums", unionStrings(previous.optJSONArray("hiddenAlbums"), mine.optJSONArray("hiddenAlbums"), keep = true))

        val liteTaste = mine.optJSONObject("taste")
        if (liteTaste != null) out.put("taste", JSONObject(liteTaste.toString()))
        else if (wipeMusic) out.remove("taste")

        val liteBlocks = mine.optJSONObject("blocks")
        if (liteBlocks != null) out.put("blocks", mergeBlocksJson(previous.optJSONObject("blocks"), liteBlocks))
        else if (wipeMusic) out.remove("blocks")

        // The live queue is not "original data": Lite writes its own (music-only) queue when it
        // has one, and leaves the account's queue alone when it does not (or on a wipe). The
        // queue is taken from the raw share because [pullShare] does not carry the cloud's own
        // queue; the caller already filtered Lite's queue to music rows.
        val liteQueue = lite?.optJSONArray("queue")
        if (!wipeMusic && liteQueue != null && liteQueue.length() > 0) {
            out.put("queue", JSONArray(liteQueue.toString()))
            lite?.optString("queueTitle").orEmpty().takeIf { it.isNotBlank() }?.let { out.put("queueTitle", it) }
            out.put("queueAt", lite?.optLong("queueAt") ?: 0L)
        }

        // Strip nothing, add nothing else: the document's savedAt only moves forward.
        out.put("savedAt", maxOf(previous.optLong("savedAt"), mine.optLong("savedAt")))
        return out
    }

    // ---- internal helpers ---------------------------------------------------------------

    private fun mergeCloudPlaylists(cloud: List<Playlist>, lite: List<Playlist>, wipeMusic: Boolean): List<Playlist> {
        val byId = LinkedHashMap<String, Playlist>()
        if (wipeMusic) {
            // Erase library: the account's YouTube playlists stay whole; another build's own
            // playlists keep only their video/short rows (so no YouTube row is deleted).
            cloud.forEach { p ->
                if (isYouTubePlaylist(p)) byId[p.id] = p
                else {
                    val kept = p.tracks.filter { isYouTubeVideoRow(it) }
                    if (kept.isNotEmpty()) byId[p.id] = p.copy(tracks = kept)
                }
            }
            return byId.values.toList()
        }
        cloud.forEach { byId[it.id] = it }
        lite.forEach { mine ->
            if (mine.id.isBlank() || isYouTubePlaylist(mine)) return@forEach
            val existing = byId[mine.id]
            byId[mine.id] = if (existing == null) mine else {
                val rows = ArrayList<Track>(existing.tracks)
                val seen = rows.mapTo(HashSet()) { it.id }
                mine.tracks.forEach { if (it.id.isNotBlank() && seen.add(it.id)) rows.add(it) }
                val newer = if (mine.updatedAt > existing.updatedAt) mine else existing
                existing.copy(
                    name = newer.name,
                    tracks = rows,
                    createdAt = minOf(existing.createdAt, mine.createdAt),
                    sourceId = existing.sourceId ?: mine.sourceId,
                    updatedAt = maxOf(existing.updatedAt, mine.updatedAt),
                    savedAt = maxOf(existing.savedAt, mine.savedAt),
                    cover = existing.cover ?: mine.cover
                )
            }
        }
        return byId.values.toList()
    }

    private fun mergeCloudAlbums(cloud: List<SavedAlbum>, lite: List<SavedAlbum>, wipeMusic: Boolean): List<SavedAlbum> {
        val byId = LinkedHashMap<String, SavedAlbum>()
        cloud.forEach { byId[it.id] = it }
        if (wipeMusic) {
            return byId.values.map { a ->
                a.copy(tracks = a.tracks.filter { isYouTubeVideoRow(it) })
            }.filter { it.tracks.isNotEmpty() }.sortedByDescending { it.savedAt }
        }
        lite.forEach { mine ->
            if (mine.id.isBlank()) return@forEach
            val existing = byId[mine.id]
            byId[mine.id] = if (existing == null) mine else {
                val rows = ArrayList<Track>(existing.tracks)
                val seen = rows.mapTo(HashSet()) { it.id }
                mine.tracks.forEach { if (it.id.isNotBlank() && seen.add(it.id)) rows.add(it) }
                existing.copy(
                    tracks = rows,
                    cover = existing.cover ?: mine.cover,
                    savedAt = maxOf(existing.savedAt, mine.savedAt)
                )
            }
        }
        return byId.values.sortedByDescending { it.savedAt }
    }

    private fun unionTracks(cloud: List<Track>, lite: List<Track>): List<Track> {
        val out = ArrayList<Track>(cloud.size + lite.size)
        val seen = HashSet<String>()
        cloud.forEach { if (it.id.isBlank() || seen.add(it.id)) out.add(it) }
        lite.forEach { if (it.id.isNotBlank() && seen.add(it.id)) out.add(it) }
        return out
    }

    private fun mergeEvents(cloud: List<PlayEvent>, lite: List<PlayEvent>): List<PlayEvent> {
        val byId = LinkedHashMap<String, PlayEvent>()
        cloud.forEach { byId[it.id] = it }
        lite.forEach { other ->
            if (other.id.isBlank()) return@forEach
            val mine = byId[other.id]
            byId[other.id] = if (mine == null) other else {
                val keep = if (other.listenedMs > mine.listenedMs) other else mine
                keep.copy(
                    durationMs = maxOf(mine.durationMs, other.durationMs),
                    completed = mine.completed || other.completed,
                    skipped = (mine.skipped || other.skipped) && !(mine.completed || other.completed)
                )
            }
        }
        return byId.values.sortedByDescending { it.startedAt }.take(LibraryStore.MAX_EVENTS)
    }

    private fun mergeBlocksJson(cloud: JSONObject?, lite: JSONObject): JSONObject {
        if (cloud == null) return JSONObject(lite.toString())
        val out = JSONObject(cloud.toString())
        // tracks: an array of {id,label}; artists: an array of names. Union only, no removal.
        lite.optJSONArray("tracks")?.let { la ->
            val byId = LinkedHashMap<String, JSONObject>()
            fun add(arr: JSONArray?) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    val id = row.optString("id")
                    if (id.isNotBlank() && !byId.containsKey(id)) byId[id] = JSONObject(row.toString())
                }
            }
            add(out.optJSONArray("tracks"))
            add(la)
            out.put("tracks", JSONArray(byId.values.toList()))
        }
        lite.optJSONArray("artists")?.let { la ->
            val merged = LinkedHashSet<String>()
            out.optJSONArray("artists")?.let { ca -> for (i in 0 until ca.length()) ca.optString(i).takeIf { it.isNotBlank() }?.let { merged.add(it) } }
            for (i in 0 until la.length()) la.optString(i).takeIf { it.isNotBlank() }?.let { merged.add(it) }
            out.put("artists", JSONArray(merged.toList()))
        }
        return out
    }

    private fun copy(from: JSONObject, key: String, to: JSONObject) {
        val value = from.opt(key) ?: return
        when (value) {
            is JSONObject -> to.put(key, JSONObject(value.toString()))
            is JSONArray -> to.put(key, JSONArray(value.toString()))
            else -> to.put(key, value)
        }
    }

    private fun unionStrings(cloud: JSONArray?, lite: JSONArray?, keep: Boolean): JSONArray {
        val out = LinkedHashSet<String>()
        if (keep && cloud != null) for (i in 0 until cloud.length()) cloud.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
        if (lite != null) for (i in 0 until lite.length()) lite.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
        return JSONArray(out.toList())
    }

    private fun unionTimes(cloud: JSONObject?, lite: JSONObject?, keep: Boolean): JSONObject {
        val out = JSONObject()
        fun merge(from: JSONObject?, earlier: Boolean) {
            if (from == null) return
            val keys = from.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val at = from.optLong(key)
                if (at <= 0L) continue
                val mine = if (out.has(key)) out.optLong(key) else 0L
                out.put(key, if (mine <= 0L) at else if (earlier) minOf(mine, at) else maxOf(mine, at))
            }
        }
        if (keep) merge(cloud, earlier = true)
        merge(lite, earlier = true)
        return out
    }

    private fun tracksJson(list: List<Track>): JSONArray = JSONArray().apply { list.forEach { put(it.toJson()) } }

    private fun playlistsJson(list: List<Playlist>): JSONArray = JSONArray().apply { list.forEach { put(it.toJson()) } }

    private fun eventsJson(list: List<PlayEvent>): JSONArray = JSONArray().apply { list.forEach { put(it.toJson()) } }

    private fun albumsJson(list: List<SavedAlbum>): JSONArray = JSONArray().apply { list.forEach { put(it.toJson()) } }

    private fun tracksOf(arr: JSONArray?): List<Track> {
        if (arr == null) return emptyList()
        val out = ArrayList<Track>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { o -> runCatching { Track.fromJson(o) }.getOrNull()?.let { out.add(it) } }
        return out
    }

    private fun playlistsOf(arr: JSONArray?): List<Playlist> {
        if (arr == null) return emptyList()
        val out = ArrayList<Playlist>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { o -> runCatching { Playlist.fromJson(o) }.getOrNull()?.let { out.add(it) } }
        return out
    }

    private fun eventsOf(arr: JSONArray?): List<PlayEvent> {
        if (arr == null) return emptyList()
        val out = ArrayList<PlayEvent>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { o -> runCatching { PlayEvent.fromJson(o) }.getOrNull()?.let { out.add(it) } }
        return out
    }

    private fun albumsOf(arr: JSONArray?): List<SavedAlbum> {
        if (arr == null) return emptyList()
        val out = ArrayList<SavedAlbum>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { o -> SavedAlbum.fromJson(o)?.let { out.add(it) } }
        return out
    }
}
