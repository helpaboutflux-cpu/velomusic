package com.velomusic.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class LibraryState(
    val favorites: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val recent: List<Track> = emptyList(),
    val downloads: List<DownloadRecord> = emptyList(),
    /** Per-song lyric sync nudges in milliseconds, remembered across restarts. */
    val lyricOffsets: Map<String, Long> = emptyMap(),
    /**
     * The lyric provider the listener pinned for a song, remembered across restarts. A
     * pinned song always opens on that provider instead of the app's own pick (v2.2.0).
     */
    val lyricSources: Map<String, String> = emptyMap(),
    /** When each liked song was liked, so a month can report the likes it collected. */
    val likedTimes: Map<String, Long> = emptyMap(),
    /** Every real listen, newest first. The source of the statistics and the recap. */
    val playEvents: List<PlayEvent> = emptyList(),
    /**
     * Likes the listener removed here that the account still holds. A sync must not put
     * them back: the heart that was turned off stays off until it is turned on again.
     */
    val hiddenLikes: Set<String> = emptySet(),
    /**
     * When each removal in [hiddenLikes] happened (v2.15.21).
     *
     * A removal is a tombstone that keeps the account's copy from putting a heart back. It
     * used to carry no time at all, so a sync could not tell an old removal from one made a
     * moment ago: an account still holding this song in its `hiddenLikes` turned a heart that
     * had just been turned on here off again on the next sync. With the stamp the merge is
     * last-writer-wins - a like newer than the removal keeps the heart on and lifts the
     * tombstone, a removal newer than the like still spreads from device to device. A removal
     * from an older build has no entry here and keeps its old absolute rule.
     */
    val hiddenLikeTimes: Map<String, Long> = emptyMap(),
    /** Artists the listener follows, in the order they were followed. */
    val followedArtists: List<String> = emptyList(),
    /** When each followed artist was followed, for the day counter on the page (v2.7.0). */
    val followedAt: Map<String, Long> = emptyMap(),
    /**
     * The newest release already seen for a followed artist, as a short signature.
     * A check compares the catalogue's newest row with this; a different signature is a new
     * release and is announced once (v2.7.0).
     */
    val releaseWatch: Map<String, String> = emptyMap(),
    /**
     * Artists whose listens the listener deleted from the statistics. Their events are
     * dropped on this device and never merged back from the account, so the deletion holds
     * (v2.7.0).
     */
    val hiddenHistoryArtists: Set<String> = emptySet(),
    /** The albums kept in 보관함, newest save first (v2.15.0). */
    val albums: List<SavedAlbum> = emptyList(),
    /**
     * Albums removed from the library here. A sync must not put them back: the removal is the
     * listener's own action, as with a hidden like (v2.15.0).
     */
    val hiddenAlbums: Set<String> = emptySet()
) { 
    fun stats(): ListeningStats = Listening.aggregate(playEvents)

    fun isFavorite(id: String): Boolean = favorites.any { it.id == id }

    fun follows(name: String): Boolean = followedArtists.any { it.equals(name.trim(), true) }

    /** The day the listener followed [name], or 0 when it predates the counter. */
    fun followedOn(name: String): Long {
        val key = followedArtists.firstOrNull { it.equals(name.trim(), true) } ?: return 0L
        return followedAt[key] ?: followedAt.entries.firstOrNull { it.key.equals(key, true) }?.value ?: 0L
    }

    /** Whole days as a fan, counting the day of the follow as day one. */
    fun followDays(name: String, now: Long = System.currentTimeMillis()): Int {
        val at = followedOn(name)
        if (at <= 0L) return 0
        val days = (now - at) / 86_400_000L
        return (days + 1).toInt().coerceAtLeast(1)
    }

    fun playlistsWith(trackId: String): List<Playlist> = playlists.filter { p -> p.tracks.any { it.id == trackId } }

    /** Whether this album is already kept in 보관함. */
    fun isAlbumSaved(albumId: String): Boolean = albums.any { it.id == albumId }
}

/**
 * Everything that belongs to the listener is kept on the device: liked songs,
 * playlists, the play history and offline downloads. One JSON file, written off the
 * main thread.
 */
class LibraryStore private constructor(
    private val context: Context,
    initialProfile: String = Profiles.DEFAULT_ID
) {

    /**
     * Every write goes through this one lane. Two saves running at the same time used to
     * race for `library.json.tmp` (one renamed it away under the other), which is how a
     * whole library could end up empty after a fast burst of likes.
     */
    private val writes = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    /**
     * The profile this library belongs to (v2.15.0).
     *
     * Every profile keeps its own file - the first one keeps `library.json`, so the library
     * that was on the phone before this build is its own, unchanged - and [useProfile] swaps
     * the whole file and the state that is published from it. Nothing that reads
     * [state] has to know: a switch is a new state on the same flow.
     */
    @Volatile var profileId: String = Profiles.normalize(initialProfile)
        private set

    @Volatile private var file = Profiles.libraryFile(context, profileId)

    /**
     * The state's own lock, and the file's.
     *
     * They used to be one. A change made from a screen waited on the same lock the writer
     * held while it serialised and wrote the whole library - up to two thousand listens -
     * so a heart, a like or the end of a song could stand still for the length of a file
     * write (v2.13.0). A screen now only ever waits for the microsecond the copy takes.
     */
    private val stateLock = Any()
    private val fileLock = Any()

    /** A snapshot waiting to be written, and which profile's file it belongs to. */
    private class Pending(val state: LibraryState, val file: File, val profileId: String)

    /** The newest snapshot waiting to be written, and whether the lane is already on it. */
    @Volatile private var queued: Pending? = null
    private val lane = Any()
    private var writing = false

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    /**
     * Whether the file on disk has been read into [state] yet (v2.14.1).
     *
     * The read used to happen in the constructor, and the constructor runs inside
     * `Application.onCreate`: library.json carries the play history - up to two thousand
     * listens - and a phone paid for reading and parsing it before it could draw its first
     * frame. It is now read on a thread of its own at the same moment, while the launch gets
     * on with the opening, and every screen that shows the library simply fills in when the
     * answer arrives (a [StateFlow], so there is nothing to wait for).
     */
    @Volatile private var loaded = false

    /** Whether this profile's file has been read into [state] yet (v2.15.16). A sync waits for it: a merge built over the empty state a launch starts with would wipe the file. */
    val isLoaded: Boolean get() = loaded

    /**
     * Mutations asked for before the file was read, replayed over it in order.
     *
     * A tap that lands inside the first few milliseconds - a widget's like key, a song that
     * ends while the launch is still reading - used to build on the library it could see. It
     * still does, and the same change is replayed onto the file's own state when that
     * arrives, so the device's history is neither lost nor written over with an empty one.
     */
    private val earlyOps = ArrayList<(LibraryState) -> LibraryState>()

    /** Released once the first read has landed; a background caller may wait for it. */
    @Volatile private var ready = java.util.concurrent.CountDownLatch(1)

    init {
        startRead(ready, profileId, file)
    }

    /**
     * Reads one profile's file on a thread of its own.
     *
     * A thread the phone refuses (its pid limit is reached on a low-memory launch) must not
     * close the app before any screen exists: the file is read on this thread instead, which
     * is what the store did before the read moved off the launch (v2.14.7).
     */
    private fun startRead(latch: java.util.concurrent.CountDownLatch, forProfile: String, target: File) {
        val started = runCatching {
            Thread({ readInBackground(latch, forProfile, target) }, "library-read").apply {
                priority = Thread.MIN_PRIORITY
                isDaemon = true
            }.start()
        }.isSuccess
        if (!started) runCatching { readInBackground(latch, forProfile, target) }
    }

    private fun readInBackground(
        latch: java.util.concurrent.CountDownLatch,
        forProfile: String,
        target: File
    ) {
        val fromDisk = runCatching { read(target) }.getOrDefault(LibraryState())
        var replay = false
        var accepted = false
        synchronized(stateLock) {
            // A switch that happened while this file was being read owns the state now: the
            // answer is the library of a profile that is no longer on screen, and it must not
            // be published over the one that is (v2.15.0).
            if (!loaded && forProfile == profileId) {
                var next = fromDisk
                for (op in earlyOps) {
                    next = runCatching { op(next) }.getOrDefault(next)
                }
                replay = earlyOps.isNotEmpty()
                earlyOps.clear()
                _state.value = next
                loaded = true
                accepted = true
            }
        }
        latch.countDown()
        // A change made while the file was being read is written back now, once, with the
        // whole library - the early change is already inside it.
        if (replay && accepted) enqueue(_state.value)
    }

    /**
     * Switches the library to another profile (v2.15.0).
     *
     * Whatever the current profile has is written to its own file first, so a like made a
     * second before the switch is not lost; then the new profile's file is read and its
     * library published on the same flow. Call it off the main thread ([wait] is for a
     * background caller that must have the answer before it continues, such as a test).
     */
    fun useProfile(id: String, wait: Boolean = false) {
        val target = Profiles.normalize(id)
        val oldState: LibraryState
        val oldFile: File
        synchronized(stateLock) {
            if (target == profileId && loaded) return
            oldState = _state.value
            oldFile = file
        }
        // The listen that was open belongs to the profile that was listening.
        endListen()
        if (loaded) {
            runCatching { synchronized(fileLock) { write(oldState, oldFile) } }
        }
        val latch = java.util.concurrent.CountDownLatch(1)
        val targetFile = Profiles.libraryFile(context, target)
        synchronized(stateLock) {
            profileId = target
            file = targetFile
            loaded = false
            earlyOps.clear()
            ready = latch
            _state.value = LibraryState()
        }
        startRead(latch, target, targetFile)
        if (wait) runCatching { latch.await(4_000L, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }

    /**
     * Waits for the first read, from a background thread only (v2.14.1).
     *
     * The start-up path uses it to run its one migration pass over a library that is really
     * there. Nothing on the main thread may call it: the point of the background read is that
     * no screen ever waits for it.
     */
    fun awaitLoaded(timeoutMs: Long = 2_000L): Boolean =
        runCatching { ready.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
            .getOrDefault(false) && loaded

    private fun read(target: File = file): LibraryState {
        if (!target.exists()) return LibraryState()
        return runCatching {
            val root = JSONObject(target.readText())
            LibraryState(
                favorites = tracks(root.optJSONArray("favorites")),
                playlists = playlists(root.optJSONArray("playlists")),
                recent = tracks(root.optJSONArray("recent")),
                downloads = downloads(root.optJSONArray("downloads")),
                lyricOffsets = offsets(root.optJSONObject("lyricOffsets")),
                lyricSources = strings(root.optJSONObject("lyricSources")),
                likedTimes = offsets(root.optJSONObject("likedTimes")),
                playEvents = events(root.optJSONArray("playEvents")),
                hiddenLikes = stringSet(root.optJSONArray("hiddenLikes")),
                hiddenLikeTimes = offsets(root.optJSONObject("hiddenLikeTimes")),
                followedArtists = stringList(root.optJSONArray("followedArtists")),
                followedAt = offsets(root.optJSONObject("followedAt")),
                releaseWatch = strings(root.optJSONObject("releaseWatch")),
                hiddenHistoryArtists = stringSet(root.optJSONArray("hiddenHistoryArtists")),
                albums = albums(root.optJSONArray("albums")),
                hiddenAlbums = stringSet(root.optJSONArray("hiddenAlbums"))
            )
        }.getOrDefault(LibraryState())
    }

    private fun albums(arr: JSONArray?): List<SavedAlbum> {
        if (arr == null) return emptyList()
        val out = ArrayList<SavedAlbum>(arr.length())
        for (i in 0 until arr.length()) SavedAlbum.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        return out
    }

    private fun offsets(obj: JSONObject?): Map<String, Long> {
        if (obj == null) return emptyMap()
        val out = HashMap<String, Long>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            out[key] = obj.optLong(key)
        }
        return out
    }

    private fun strings(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = HashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            obj.optString(key).takeIf { it.isNotBlank() }?.let { out[key] = it }
        }
        return out
    }

    private fun tracks(arr: JSONArray?): List<Track> {
        if (arr == null) return emptyList()
        val out = ArrayList<Track>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(Track.fromJson(it)) }
        return out
    }

    private fun playlists(arr: JSONArray?): List<Playlist> {
        if (arr == null) return emptyList()
        val out = ArrayList<Playlist>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(Playlist.fromJson(it)) }
        return out
    }

    private fun stringSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        val out = LinkedHashSet<String>(arr.length())
        for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotEmpty() }?.let { out.add(it) }
        return out
    }

    private fun stringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
        return out
    }

    // ---- followed artists ------------------------------------------------

    /** Follow or unfollow an artist; the name is the key the artist pages use. */
    fun toggleFollow(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        mutate { st ->
            val known = st.followedArtists.firstOrNull { it.equals(clean, true) }
            val already = known != null
            val times = st.followedAt.toMutableMap()
            if (already) {
                known?.let { times.remove(it) }
                st.copy(
                    followedArtists = st.followedArtists.filterNot { it.equals(clean, true) },
                    followedAt = times
                )
            } else {
                times[clean] = System.currentTimeMillis()
                st.copy(
                    followedArtists = listOf(clean) + st.followedArtists,
                    followedAt = times
                )
            }
        }
    }

    fun isFollowing(name: String): Boolean = state.value.follows(name)

    /**
     * Recomputes the taste profile and the radio's own flow from the history as it is.
     *
     * The 설정 > 홈·추천 switch for YouTube videos changes what counts; the profile is built
     * off the library's flow, so it has to be asked again instead of waiting for the next
     * listen (v2.7.0).
     */
    fun refreshTaste() {
        TasteCenter.refresh(state.value)
    }

    /**
     * Deletes an artist's listens from this device's statistics, and keeps them deleted.
     *
     * The rows leave the play events and the recent history; the artist is remembered as
     * hidden so the next account sync, which would otherwise carry the same events back,
     * drops them again. The like list is untouched - this is about the listening records
     * the statistics are built from, not about what the listener saved (v2.7.0).
     */
    fun removeArtistHistory(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        mutate { st ->
            val same = { artist: String ->
                artist.equals(clean, true) || com.velomusic.app.net.ArtistNames.matches(clean, artist)
            }
            st.copy(
                playEvents = st.playEvents.filterNot { same(it.artist) },
                recent = st.recent.filterNot { same(it.artist) },
                hiddenHistoryArtists = st.hiddenHistoryArtists + clean
            )
        }
    }

    /** Someone the listener deleted by mistake can be counted again. */
    fun restoreArtistHistory(name: String) {
        mutate { st ->
            st.copy(hiddenHistoryArtists = st.hiddenHistoryArtists.filterNot { it.equals(name.trim(), true) }.toSet())
        }
    }

    /** Stores the newest release seen for an artist; returns true when it changed. */
    fun noteRelease(artist: String, signature: String): Boolean {
        val clean = artist.trim()
        if (clean.isBlank() || signature.isBlank()) return false
        val known = state.value.releaseWatch[clean]
        if (known == signature) return false
        mutate { st -> st.copy(releaseWatch = st.releaseWatch + (clean to signature)) }
        return true
    }

    private fun events(arr: JSONArray?): List<PlayEvent> {
        if (arr == null) return emptyList()
        val out = ArrayList<PlayEvent>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(PlayEvent.fromJson(it)) }
        return out
    }

    private fun downloads(arr: JSONArray?): List<DownloadRecord> {
        if (arr == null) return emptyList()
        val out = ArrayList<DownloadRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val t = o.optJSONObject("track") ?: continue
            out.add(
                DownloadRecord(
                    track = Track.fromJson(t),
                    jobId = o.optLong("jobId"),
                    path = o.optString("path"),
                    status = o.optString("status", "pending")
                )
            )
        }
        return out
    }

    /**
     * The library as the JSON file holds it.
     *
     * One writer, one shape: the file of the profile it belongs to, whichever profile that
     * is by the time the write runs (v2.15.0).
     */
    private fun document(snapshot: LibraryState): JSONObject {
        val root = JSONObject().apply {
            put("favorites", JSONArray().apply { snapshot.favorites.forEach { put(it.toJson()) } })
            put("playlists", JSONArray().apply { snapshot.playlists.forEach { put(it.toJson()) } })
            put("recent", JSONArray().apply { snapshot.recent.forEach { put(it.toJson()) } })
            put(
                "downloads", JSONArray().apply {
                    snapshot.downloads.forEach { d ->
                        put(
                            JSONObject().apply {
                                put("track", d.track.toJson())
                                put("jobId", d.jobId)
                                put("path", d.path)
                                put("status", d.status)
                            }
                        )
                    }
                }
            )
            put("lyricOffsets", JSONObject().apply {
                snapshot.lyricOffsets.forEach { (id, ms) -> put(id, ms) }
            })
            put("lyricSources", JSONObject().apply {
                snapshot.lyricSources.forEach { (id, source) -> put(id, source) }
            })
            put("likedTimes", JSONObject().apply {
                snapshot.likedTimes.forEach { (id, at) -> put(id, at) }
            })
            put("playEvents", JSONArray().apply { snapshot.playEvents.forEach { put(it.toJson()) } })
            put("hiddenLikes", JSONArray().apply { snapshot.hiddenLikes.forEach { put(it) } })
            put("hiddenLikeTimes", JSONObject().apply {
                snapshot.hiddenLikeTimes.forEach { (id, at) -> put(id, at) }
            })
            put("followedArtists", JSONArray().apply { snapshot.followedArtists.forEach { put(it) } })
            put("followedAt", JSONObject().apply {
                snapshot.followedAt.forEach { (artist, at) -> put(artist, at) }
            })
            put("releaseWatch", JSONObject().apply {
                snapshot.releaseWatch.forEach { (artist, signature) -> put(artist, signature) }
            })
            put("hiddenHistoryArtists", JSONArray().apply { snapshot.hiddenHistoryArtists.forEach { put(it) } })
            put("albums", JSONArray().apply { snapshot.albums.forEach { put(it.toJson()) } })
            put("hiddenAlbums", JSONArray().apply { snapshot.hiddenAlbums.forEach { put(it) } })
        }
        return root
    }

    /** Serialises one snapshot into one profile's file, atomically. */
    private fun write(snapshot: LibraryState, target: File) {
        val root = document(snapshot)
        synchronized(fileLock) {
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(root.toString())
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                target.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    /**
     * Queues [snapshot] for the one write lane.
     *
     * A burst of changes - a song ending writes three of them at once - collapses into the
     * newest snapshot: the lane writes what is current and never a queue of older copies.
     */
    private fun enqueue(snapshot: LibraryState) {
        // The file is taken with the snapshot: a write that is still queued when the listener
        // switches profiles must land in the file it was made for, not in the new one
        // (v2.15.0).
        queued = Pending(snapshot, file, profileId)
        synchronized(lane) {
            if (writing) return
            writing = true
        }
        writes.launch {
            while (true) {
                val next = queued
                if (next == null) {
                    // Nothing left: give the flag back, unless something arrived in the
                    // moment between the read and the flag - then the next pass writes it.
                    synchronized(lane) {
                        if (queued == null) {
                            writing = false
                            return@launch
                        }
                    }
                    continue
                }
                queued = null
                // Nothing is written before the file has been read: the state an early write
                // came from is the empty one a launch starts with, and writing it would erase
                // the listener's whole history (v2.14.1). A save that is already out of date
                // never rewrites the file: the next one, queued behind it, carries the newer
                // state.
                if (next.profileId != profileId || next.state.equals(_state.value)) {
                    write(next.state, next.file)
                }
            }
        }
    }

    /**
     * Rewrites every saved copy of a row through [transform], one pass, one write.
     *
     * The official-source migration uses this: a liked song, the same song in three
     * playlists and the same song in the history all move to the one official upload at
     * once, so opening any of them afterwards plays the same recording.
     */
    fun rewriteTracks(transform: (Track) -> Track) {
        mutate { st ->
            fun rows(list: List<Track>): List<Track> {
                var changed = false
                val out = list.map { row ->
                    val next = transform(row)
                    if (next !== row) changed = true
                    next
                }
                return if (changed) out else list
            }
            val favorites = rows(st.favorites)
            val recent = rows(st.recent)
            val playlists = st.playlists.map { playlist ->
                val tracks = rows(playlist.tracks).distinctBy { if (it.isLocal) "local:" + it.localPath else it.id }
                if (tracks === playlist.tracks) playlist
                else playlist.copy(tracks = tracks, updatedAt = System.currentTimeMillis())
            }
            val downloads = st.downloads.map { record ->
                val track = transform(record.track)
                if (track === record.track) record else record.copy(track = track)
            }
            st.copy(
                favorites = favorites,
                recent = recent,
                playlists = playlists,
                downloads = downloads
            )
        }
    }

    private fun mutate(block: (LibraryState) -> LibraryState) {
        var early = false
        val next = synchronized(stateLock) {
            block(_state.value).also { _state.value = it }
            if (!loaded) {
                earlyOps.add(block)
                early = true
            }
            _state.value
        }
        // A change made before the read is written by [readInBackground], over the library
        // it learned; one made after it has a whole library to write.
        if (!early) enqueue(next)
    }

    /**
     * Rewrites the title/artist of a row that was saved under another spelling.
     *
     * A catalogue row was stored with the US store's English title ("How to be mine") before
     * the Korean metadata was known; when the same recording later turns out to be
     * "내꺼 하는 법" / "아야츠노 유니" the saved copies in likes, playlists, recent plays and
     * downloads are updated in place. The id never changes, so nothing is un-liked, removed
     * from a playlist or duplicated by the correction.
     */
    fun retitle(id: String, title: String, artist: String, album: String? = null, thumbnail: String? = null) {
        if (id.isBlank() || title.isBlank()) return
        val fixed = { track: Track ->
            if (track.id == id && (track.title != title || track.artist != artist)) {
                track.copy(
                    title = title,
                    artist = artist.ifBlank { track.artist },
                    album = album ?: track.album,
                    thumbnail = thumbnail ?: track.thumbnail,
                    match = if (track.match != null) listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ") else null,
                    // The spelling this row had before it was localised stays as a second
                    // search key: YouTube may only know the song by its original name.
                    alias = track.alias ?: listOf(track.title, track.artist)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .takeIf { it.isNotBlank() && it != listOf(title, artist).filter { s -> s.isNotBlank() }.joinToString(" ") }
                )
            } else {
                track
            }
        }
        mutate { st ->
            st.copy(
                favorites = st.favorites.map(fixed),
                recent = st.recent.map(fixed),
                playlists = st.playlists.map { p -> p.copy(tracks = p.tracks.map(fixed)) },
                downloads = st.downloads.map { d -> d.copy(track = fixed(d.track)) }
            )
        }
    }

    // ---- favorites -------------------------------------------------------

    fun toggleFavorite(track: Track) {
        val now = System.currentTimeMillis()
        mutate { st ->
            if (st.isFavorite(track.id)) {
                st.copy(
                    favorites = st.favorites.filterNot { it.id == track.id },
                    hiddenLikes = st.hiddenLikes + track.id,
                    // v2.15.21: the removal carries its own time, so a sync can tell it from
                    // the account's older copy instead of guessing.
                    hiddenLikeTimes = st.hiddenLikeTimes + (track.id to now),
                    likedTimes = st.likedTimes - track.id
                )
            } else {
                val times = st.likedTimes.toMutableMap()
                times[track.id] = now
                st.copy(
                    favorites = listOf(track) + st.favorites,
                    // v2.15.21: turning the heart on lifts the tombstone here AND its stamp,
                    // and the like is stamped after the removal it replaces.
                    hiddenLikes = st.hiddenLikes - track.id,
                    hiddenLikeTimes = st.hiddenLikeTimes - track.id,
                    likedTimes = times
                )
            }
        }
    }

    /**
     * Folds the account's liked songs into the app's own likes.
     *
     * The listener likes a song in the YouTube app or in YouTube Music and expects to find
     * it here: the two used to be separate lists, so a like made outside the app was
     * invisible. Rows that are already liked keep their place and their local copy (a
     * downloaded file, for example); new ones are added at the end in the account's own
     * order, oldest like first, so the newest like is on top. Nothing is ever removed here:
     * un-liking is the listener's own action.
     */
    fun mergeFavorites(incoming: List<Track>) {
        if (incoming.isEmpty()) return
        mutate { st ->
            val known = st.favorites.mapTo(HashSet()) { it.id }
            val added = incoming
                .filter { it.id.isNotBlank() && it.id !in st.hiddenLikes && known.add(it.id) }
                .reversed()
            if (added.isEmpty()) st else {
                val now = System.currentTimeMillis()
                val times = st.likedTimes.toMutableMap()
                added.forEach { times.putIfAbsent(it.id, now) }
                st.copy(favorites = added + st.favorites, likedTimes = times)
            }
        }
    }

    /**
     * Makes the local playlist that mirrors a YouTube playlist match it.
     *
     * The playlist is found by [sourceId], never by name, so a playlist the listener made
     * by hand is never taken over. A first sync creates it; later ones keep its local id
     * and replace its rows with the account's current order, adding anything new. Returns
     * the local playlist's row count after the sync.
     */
    fun syncYouTubePlaylist(sourceId: String, name: String, tracks: List<Track>): Int {
        if (sourceId.isBlank()) return 0
        val existing = _state.value.playlists.firstOrNull { it.sourceId == sourceId }
        if (tracks.isEmpty()) return existing?.tracks?.size ?: 0
        if (existing == null) {
            val playlist = Playlist(
                id = "pl_yt_" + sourceId.take(10),
                name = name.trim().ifEmpty { "유튜브 재생목록" },
                tracks = tracks.distinctBy { it.id },
                sourceId = sourceId
            )
            // A playlist with that id can already be there from an interrupted sync.
            mutate { st ->
                if (st.playlists.any { it.id == playlist.id }) st
                else st.copy(playlists = st.playlists + playlist)
            }
            return playlist.tracks.size
        }
        val merged = tracks.distinctBy { it.id }
        mutate { st ->
            st.copy(
                playlists = st.playlists.map { p ->
                    if (p.sourceId != sourceId) p
                    else p.copy(
                        name = name.trim().ifEmpty { p.name },
                        tracks = merged,
                        updatedAt = System.currentTimeMillis()
                    )
                }
            )
        }
        return merged.size
    }

    /** How many playlists this account already mirrors, for the sync progress line. */
    fun syncedPlaylistCount(): Int = _state.value.playlists.count { it.isSynced }

    // ---- history ---------------------------------------------------------

    fun addRecent(track: Track) {
        mutate { st ->
            val next = (listOf(track) + st.recent.filterNot { it.id == track.id }).take(80)
            st.copy(recent = next)
        }
    }

    fun clearRecent() = mutate { it.copy(recent = emptyList()) }

    /** Drops one song from the play history; older copies of it go too. */
    fun removeHistory(trackId: String) = mutate { st ->
        st.copy(recent = st.recent.filterNot { it.id == trackId })
    }

    /** Empties the play history in one go. */
    fun clearHistory() = mutate { it.copy(recent = emptyList()) }

    // ---- playlists -------------------------------------------------------

    fun createPlaylist(name: String, first: Track? = null): Playlist {
        val now = System.currentTimeMillis()
        val playlist = Playlist(
            id = "pl_" + UUID.randomUUID().toString().take(8),
            name = name.trim().ifEmpty { "새 재생목록" },
            tracks = first?.let { listOf(it) } ?: emptyList(),
            createdAt = now,
            updatedAt = now,
            savedAt = now
        )
        mutate { it.copy(playlists = it.playlists + playlist) }
        return playlist
    }

    /**
     * Saves a playlist that came from a page, a chart or a search (v2.9.3).
     *
     * The row is written the moment the key is pressed - name, source and time - so the
     * list is already on top of `내 재생목록` before its songs have travelled, and the
     * screen can say it was saved without waiting for a network answer. The rows are filled
     * afterwards by [fillPlaylist] under the same id, so the saved list is never a second
     * copy of itself. A source that is already saved returns that playlist instead.
     */
    fun savePlaylist(name: String, sourceId: String? = null): Playlist {
        val key = sourceId?.trim()?.takeIf { it.isNotEmpty() }
        val existing = key?.let { id -> _state.value.playlists.firstOrNull { it.sourceId == id } }
        if (existing != null) return existing
        val now = System.currentTimeMillis()
        val playlist = Playlist(
            id = "pl_" + UUID.randomUUID().toString().take(8),
            name = PlaylistSources.nameOf(name),
            tracks = emptyList(),
            createdAt = now,
            updatedAt = now,
            savedAt = now,
            sourceId = key
        )
        mutate { it.copy(playlists = listOf(playlist) + it.playlists) }
        return playlist
    }

    /**
     * Puts the songs of a saved playlist in, keeping its id and its place.
     *
     * Only a real change moves the playlist's `updatedAt`, so a list saved a moment ago is
     * still the newest one when its songs arrive (v2.9.3).
     */
    fun fillPlaylist(playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val rows = tracks.filter { it.id.isNotBlank() }.distinctBy { it.id }
        if (rows.isEmpty()) return
        mutate { st ->
            st.copy(
                playlists = st.playlists.map { p ->
                    if (p.id != playlistId) p
                    else if (p.tracks.map { it.id } == rows.map { it.id }) p
                    else p.copy(tracks = rows, updatedAt = System.currentTimeMillis())
                }
            )
        }
    }

    /**
     * Writes a generated day's mix as a real playlist under its date id
     * (`mix_2026-12-06`). The same day written again replaces the rows but keeps the
     * playlist's own creation time, so it never looks like a new list.
     */
    fun saveDailyMix(id: String, name: String, tracks: List<Track>) {
        if (!DailyMix.isMix(id) || tracks.isEmpty()) return
        mutate { st ->
            val existing = st.playlists.firstOrNull { it.id == id }
            val playlist = Playlist(
                id = id,
                name = name.trim().ifEmpty { DailyMix.name(DailyMix.keyOfId(id)) },
                tracks = tracks.distinctBy { it.id },
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                cover = existing?.cover
            )
            if (existing == null) {
                st.copy(playlists = listOf(playlist) + st.playlists)
            } else {
                st.copy(playlists = st.playlists.map { if (it.id == id) playlist else it })
            }
        }
    }

    /** The playlist a kept mix became, or null when that mix was never kept. */
    fun savedMix(mixId: String): Playlist? =
        state.value.playlists.firstOrNull { it.sourceId == mixId }

    /**
     * Keeps the day's mix as a playlist of the listener's own.
     *
     * The generated mix is rewritten every day and the ones older than two weeks are
     * pruned, so the day's songs would otherwise be gone. This copies the rows into a
     * normal playlist (`pl_` id, no expiry) named after its day, remembers the mix it came
     * from so the same mix is never kept twice, and the LK account picks the playlist up on
     * the next sync like any other. Returns the playlist, or null when the mix is empty.
     */
    fun saveMixAsPlaylist(mix: Playlist): Playlist? {
        if (!DailyMix.isMix(mix.id) || mix.tracks.isEmpty()) return null
        savedMix(mix.id)?.let { return it }
        val playlist = Playlist(
            id = "pl_" + UUID.randomUUID().toString().take(8),
            name = DailyMix.savedName(DailyMix.keyOfId(mix.id)),
            tracks = mix.tracks.distinctBy { it.id },
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            savedAt = System.currentTimeMillis(),
            sourceId = mix.id
        )
        mutate { it.copy(playlists = it.playlists + playlist) }
        return playlist
    }

    fun addToPlaylist(playlistId: String, track: Track) {
        mutate { st ->
            st.copy(playlists = st.playlists.map { p ->
                if (p.id != playlistId) p
                else if (p.tracks.any { it.id == track.id }) p
                else p.copy(tracks = p.tracks + track, updatedAt = System.currentTimeMillis())
            })
        }
    }

    fun removeFromPlaylist(playlistId: String, trackId: String) {
        mutate { st ->
            st.copy(playlists = st.playlists.map { p ->
                if (p.id != playlistId) p
                else p.copy(tracks = p.tracks.filterNot { it.id == trackId }, updatedAt = System.currentTimeMillis())
            })
        }
    }

    fun deletePlaylist(playlistId: String) {
        mutate { st -> st.copy(playlists = st.playlists.filterNot { it.id == playlistId }) }
    }

    /**
     * Remembers which YouTube playlist a kept playlist came from, so the same playlist is
     * not offered for saving twice.
     */
    fun markSource(playlistId: String, sourceId: String) {
        if (sourceId.isBlank()) return
        mutate { st ->
            st.copy(
                playlists = st.playlists.map {
                    if (it.id == playlistId) it.copy(sourceId = sourceId, updatedAt = System.currentTimeMillis())
                    else it
                }
            )
        }
    }

    /**
     * Records that this list was saved now (v2.12.0): the stamp the 세부 정보 sheet and a
     * kept chart's title line print. Called when a list is kept, and again when a chart is
     * refreshed, because a chart's save is its newest, not its first.
     */
    fun stampSaved(playlistId: String, at: Long = System.currentTimeMillis()) {
        if (playlistId.isBlank()) return
        mutate { st ->
            st.copy(
                playlists = st.playlists.map {
                    if (it.id == playlistId) it.copy(savedAt = at) else it
                }
            )
        }
    }

    /**
     * Replaces a kept chart's songs with the list on screen and stamps the save.
     *
     * A chart moves: the same saved playlist is refreshed instead of a second copy of the
     * chart appearing beside it, which is what the listener asked for ("이미 추가했더라도
     * 계속 추가할 수는 있게"). Its id and place in the library stay.
     */
    fun refreshChart(playlistId: String, tracks: List<Track>, at: Long = System.currentTimeMillis()) {
        val rows = tracks.filter { it.id.isNotBlank() }.distinctBy { it.id }
        if (rows.isEmpty()) return
        mutate { st ->
            st.copy(
                playlists = st.playlists.map {
                    if (it.id == playlistId) it.copy(tracks = rows, savedAt = at, updatedAt = at) else it
                }
            )
        }
    }

    /** Saves a cover chosen from the gallery; null restores the cover drawn from the songs. */
    fun setPlaylistCover(playlistId: String, cover: String?) {
        mutate { st ->
            st.copy(
                playlists = st.playlists.map {
                    if (it.id == playlistId) {
                        it.copy(cover = cover?.takeIf { path -> path.isNotBlank() }, updatedAt = System.currentTimeMillis())
                    } else it
                }
            )
        }
    }

    /** Adds several songs at once (a whole curation playlist, or a multi-selection). */
    fun addTracksToPlaylist(playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        mutate { st ->
            st.copy(
                playlists = st.playlists.map { p ->
                    if (p.id != playlistId) p
                    else {
                        val known = p.tracks.mapTo(HashSet()) { it.id }
                        val added = tracks.filter { it.id.isNotBlank() && known.add(it.id) }
                        if (added.isEmpty()) p else p.copy(
                            tracks = p.tracks + added,
                            updatedAt = System.currentTimeMillis(),
                            // A bulk save is a save: the list's own stamp moves with it, so
                            // 세부 정보 can say when these songs went in (v2.12.0).
                            savedAt = System.currentTimeMillis()
                        )
                    }
                }
            )
        }
    }

    /** Drops several songs from one playlist (the multi-selection delete). */
    fun removeTracksFromPlaylist(playlistId: String, trackIds: Set<String>) {
        if (trackIds.isEmpty()) return
        mutate { st ->
            st.copy(
                playlists = st.playlists.map { p ->
                    if (p.id != playlistId) p
                    else p.copy(tracks = p.tracks.filterNot { it.id in trackIds }, updatedAt = System.currentTimeMillis())
                }
            )
        }
    }

    /**
     * The songs that are in both a playlist and the library's own order: moving a
     * selection to another playlist keeps the order they had on screen.
     */
    fun tracksOf(playlistId: String, ids: Set<String>): List<Track> =
        _state.value.playlists.firstOrNull { it.id == playlistId }
            ?.tracks?.filter { it.id in ids }.orEmpty()

    fun renamePlaylist(playlistId: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        mutate { st ->
            st.copy(
                playlists = st.playlists.map {
                    if (it.id == playlistId) it.copy(name = clean, updatedAt = System.currentTimeMillis()) else it
                }
            )
        }
    }

    // ---- downloads -------------------------------------------------------

    fun addDownload(track: Track, jobId: Long, path: String) {
        mutate { st ->
            st.copy(
                downloads = listOf(DownloadRecord(track, jobId, path, "pending")) +
                    st.downloads.filterNot { it.track.id == track.id }
            )
        }
    }

    fun updateDownload(trackId: String, status: String?, path: String?, localPath: String? = null) {
        mutate { st ->
            st.copy(
                downloads = st.downloads.map { d ->
                    if (d.track.id != trackId) d
                    else d.copy(
                        status = status ?: d.status,
                        path = path ?: d.path,
                        track = if (localPath != null) d.track.copy(localPath = localPath) else d.track
                    )
                }
            )
        }
    }

    fun removeDownload(trackId: String) {
        mutate { st -> st.copy(downloads = st.downloads.filterNot { it.track.id == trackId }) }
    }

    fun downloadedTrack(trackId: String): Track? = _state.value.downloads.firstOrNull { it.track.id == trackId }?.track

    // ---- listening history -----------------------------------------------

    /** The event being counted right now, so ticks know which record to grow. */
    @Volatile private var liveEventId: String? = null

    /**
     * Opens a new listen for [track]. Called when the player actually moves onto a track;
     * the event then grows with [addListened] while audio plays.
     */
    fun beginListen(track: Track, source: ListenSource = ListenSource.Other): String {
        // v2.15.13: a song the listener chose to play is no longer an ignored shelf row.
        runCatching { ImpressionStore.recordClick(context, track) }
        val event = PlayEvent.begin(
            track = track,
            source = source,
            durationMs = track.durationSec * 1000L
        )
        liveEventId = event.id
        mutate { st -> st.copy(playEvents = (listOf(event) + st.playEvents).take(MAX_EVENTS)) }
        return event.id
    }

    fun currentListenId(): String? = liveEventId

    /** Adds heard milliseconds to the open event (or the last one when none is open). */
    fun addListened(ms: Long) {
        if (ms <= 0L) return
        val id = liveEventId ?: return
        mutate { st ->
            st.copy(
                playEvents = st.playEvents.map { e ->
                    if (e.id == id) e.copy(listenedMs = e.listenedMs + ms) else e
                }
            )
        }
    }

    /** Ends the open listen: a pause longer than a tick should not keep adding time. */
    fun endListen() {
        liveEventId = null
    }

    /**
     * Records how the listen ended: heard to the end, or skipped on purpose. The player
     * calls this as it moves onto the next song, so the completion and skip ratios are
     * built from what really happened, not from a guess made later.
     */
    fun finishListen(completed: Boolean, skipped: Boolean) {
        val id = liveEventId ?: return
        liveEventId = null
        mutate { st ->
            st.copy(
                playEvents = st.playEvents.map { e ->
                    if (e.id != id) e
                    else e.copy(
                        completed = e.completed || completed,
                        skipped = e.skipped || (skipped && !completed)
                    )
                }
            )
        }
    }

    /** The length the player reported for the open listen, 0 when unknown. */
    fun currentListenDuration(): Long {
        val id = liveEventId ?: return 0L
        return _state.value.playEvents.firstOrNull { it.id == id }?.durationMs ?: 0L
    }

    /** Updates the open listen's duration once the player knows it. */
    fun setListenDuration(durationMs: Long) {
        if (durationMs <= 0L) return
        val id = liveEventId ?: return
        mutate { st ->
            st.copy(
                playEvents = st.playEvents.map { e ->
                    if (e.id == id && e.durationMs <= 0L) e.copy(durationMs = durationMs) else e
                }
            )
        }
    }

    /**
     * An automatic copy of this profile's library on the device (v2.15.17).
     *
     * Taken right before a backup file is imported (and before anything else that could
     * replace the library), so the library that was on the phone a moment ago is never
     * gone: `files/backups/library-<tag>-<yyyyMMdd-HHmmss>.json`. The newest [KEEP_SNAPSHOTS]
     * copies of one tag are kept; the oldest are dropped. Nothing leaves the device and no
     * network is touched, so it works in airplane mode too. Null when the file is not in
     * memory yet or could not be written.
     */
    fun snapshotNow(tag: String = "auto"): File? {
        if (!loaded) awaitLoaded(2_000L)
        if (!loaded) return null
        val dir = File(context.filesDir, "backups")
        if (!dir.exists()) runCatching { dir.mkdirs() }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.KOREA)
            .format(java.util.Date())
        val target = File(dir, "library-$tag-$stamp.json")
        return runCatching {
            write(_state.value, target)
            dir.listFiles()
                ?.filter { it.isFile && it.name.startsWith("library-$tag-") }
                ?.sortedByDescending { it.name }
                ?.drop(KEEP_SNAPSHOTS)
                ?.forEach { runCatching { it.delete() } }
            target
        }.getOrNull()
    }

    /** The automatic snapshots on disk, newest first (for the diagnostics line). */
    fun snapshotFiles(tag: String = "auto"): List<File> {
        val dir = File(context.filesDir, "backups")
        return dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("library-$tag-") }
            ?.sortedByDescending { it.name }
            .orEmpty()
    }

    /** Whether a library holds anything worth keeping (v2.15.16). */
    private fun hasRows(st: LibraryState): Boolean =
        st.favorites.isNotEmpty() || st.playlists.isNotEmpty() || st.playEvents.isNotEmpty() ||
            st.followedArtists.isNotEmpty() || st.albums.isNotEmpty()

    /** Replaces the whole library with a merged snapshot (used by the LK sync). */
    fun replaceAll(next: LibraryState, forProfile: String = profileId) {
        // A sync runs on its own thread, and its merge is built from what it can see: it
        // waits for the file here so it merges over the listener's own library rather than
        // over an empty one (v2.14.1). A merge for a profile that is no longer listening is
        // dropped: its account answered after the switch, and it belongs to that profile's
        // file, not to the one on screen (v2.15.0).
        if (!loaded) awaitLoaded()
        if (Profiles.normalize(forProfile) != profileId) return
        synchronized(stateLock) {
            // v2.15.16: the merge can only add. A replacement that would turn a library with
            // rows into an empty one (a merge built before the file was read) is refused: the
            // listener's library is never written over with nothing.
            if (hasRows(_state.value) && !hasRows(next)) return
            _state.value = next
            // A whole library handed over supersedes the file on disk: a read that is still
            // running must not put the old one back.
            loaded = true
            earlyOps.clear()
        }
        ready.countDown()
        enqueue(next)
    }

    fun clearListening() = mutate { it.copy(playEvents = emptyList()) }

    // ---- albums ---------------------------------------------------------

    /**
     * Keeps an album in 보관함 (v2.15.0).
     *
     * The rows are the album's own songs as the page found them, stored beside the records
     * already kept so it opens from 보관함 without a search. Keeping the same album twice
     * replaces its rows instead of doubling it, and an album removed before is kept again
     * from the same tap (its removal tombstone is lifted here).
     */
    fun saveAlbum(album: SavedAlbum) {
        if (album.id.isBlank() || album.title.isBlank()) return
        mutate { st ->
            val rows = album.tracks.filter { it.id.isNotBlank() }.distinctBy { it.id }
            val kept = album.copy(tracks = rows, savedAt = System.currentTimeMillis())
            val others = st.albums.filterNot { it.id == album.id }
            st.copy(
                albums = listOf(kept) + others,
                hiddenAlbums = st.hiddenAlbums - album.id
            )
        }
    }

    /** Takes an album out of 보관함, and keeps it out of a sync that would carry it back. */
    fun removeAlbum(albumId: String) {
        if (albumId.isBlank()) return
        mutate { st ->
            st.copy(
                albums = st.albums.filterNot { it.id == albumId },
                hiddenAlbums = st.hiddenAlbums + albumId
            )
        }
    }

    /** 저장 / 저장됨: what the album page's own key does. Returns whether it is now kept. */
    fun toggleAlbum(album: SavedAlbum): Boolean {
        val saved = state.value.isAlbumSaved(album.id)
        if (saved) removeAlbum(album.id) else saveAlbum(album)
        return !saved
    }

    fun isAlbumSaved(albumId: String): Boolean = state.value.isAlbumSaved(albumId)

    fun savedAlbum(albumId: String): SavedAlbum? = state.value.albums.firstOrNull { it.id == albumId }

    // ---- data reset ------------------------------------------------------

    /**
     * Clears what the listener has heard and loved: the play history (the short list and
     * every counted listen behind the statistics) and the liked songs. Playlists, offline
     * saves and settings are left alone.
     */
    fun clearHistoryAndLikes() = mutate { st ->
        st.copy(
            favorites = emptyList(),
            recent = emptyList(),
            playEvents = emptyList(),
            likedTimes = emptyMap(),
            hiddenLikes = emptySet(),
            hiddenLikeTimes = emptyMap()
        )
    }

    /**
     * Empties the whole library: likes, history, playlists, offline downloads, follows and
     * the lyric nudges. The caller deletes the downloaded files themselves (they are on
     * disk, not in this file).
     */
    fun clearAllData() = mutate {
        LibraryState()
    }

    // ---- lyric sync ------------------------------------------------------

    fun lyricOffset(trackId: String): Long = _state.value.lyricOffsets[trackId] ?: 0L

    fun setLyricOffset(trackId: String, ms: Long) {
        mutate { st ->
            val next = st.lyricOffsets.toMutableMap()
            if (ms == 0L) next.remove(trackId) else next[trackId] = ms.coerceIn(-15_000L, 15_000L)
            st.copy(lyricOffsets = next)
        }
    }

    /**
     * Moves the song's lyric offset by [delta] from whatever it is at the instant of the
     * call. A press-and-hold key fires many times while the finger is down; adding to the
     * snapshot value rather than a value captured at composition keeps every step (v2.15.5).
     */
    fun nudgeLyricOffset(trackId: String, delta: Long) {
        mutate { st ->
            val now = st.lyricOffsets[trackId] ?: 0L
            val ms = (now + delta).coerceIn(-15_000L, 15_000L)
            val next = st.lyricOffsets.toMutableMap()
            if (ms == 0L) next.remove(trackId) else next[trackId] = ms
            st.copy(lyricOffsets = next)
        }
    }

    /** The provider the listener pinned for this song, or null when it follows the app. */
    fun lyricSource(trackId: String): String? = _state.value.lyricSources[trackId]

    /** Pins one provider to a song (null unpins it and returns the song to the app's pick). */
    fun setLyricSource(trackId: String, source: String?) {
        mutate { st ->
            val next = st.lyricSources.toMutableMap()
            if (source.isNullOrBlank()) next.remove(trackId) else next[trackId] = source
            st.copy(lyricSources = next)
        }
    }

    companion object {
        /** Two thousand listens is months of history at a few hundred bytes each. */
        const val MAX_EVENTS = 2000

        /** How many automatic local snapshots of one kind are kept on disk (v2.15.17). */
        const val KEEP_SNAPSHOTS = 5

        @Volatile private var instance: LibraryStore? = null

        /** Drops the cached store; used by the tests so each one starts from its own file. */
        internal fun resetForTest() {
            synchronized(this) { instance = null }
        }

        /**
         * The one store of the process, filed under the profile that is listening now
         * (v2.15.0). The first profile keeps `library.json`, so a phone that has been
         * listening before this build finds its own library there.
         */
        fun get(context: Context): LibraryStore =
            instance ?: synchronized(this) {
                val active = runCatching { ProfileStore.get(context).activeId.value }
                    .getOrDefault(Profiles.DEFAULT_ID)
                instance ?: LibraryStore(context.applicationContext, active).also { instance = it }
            }
    }
}
