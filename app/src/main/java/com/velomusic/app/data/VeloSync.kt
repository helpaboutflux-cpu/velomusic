package com.velomusic.app.data

import android.content.Context
import com.velomusic.app.player.PlaybackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** What the account card in the "나" tab shows. */
data class SyncState(
    val signedIn: Boolean = false,
    val syncing: Boolean = false,
    val lastAt: Long = 0L,
    val error: String? = null,
    /** A short line about what the last sync actually did. */
    val message: String? = null,
    /** How many listens the account holds, for the summary line. */
    val remoteEvents: Int = 0,
    /**
     * The last recovery diagnosis (v2.15.17): the account e-mail, when the row was last
     * written, how many rows each share of the document holds and which server snapshots
     * exist. Null until "복구 진단" was asked for.
     */
    val recovery: RecoveryDiagnosis? = null,
    /** Whether the diagnosis read is in flight. */
    val recoveryLoading: Boolean = false
)

/**
 * Merging two devices' libraries.
 *
 * Every list is merged as a union and nothing is deleted: a like made on the tablet is a
 * like on the phone, a playlist grows with the rows the other device added, and a listen is
 * the same listen (by its event id) even when both devices counted part of the song. The
 * one field that is not unioned is the play time of an event, where the longer count wins.
 * Pure, so the merge can be tested without a network or a phone.
 */
object SyncMerge {

    fun toPayload(state: LibraryState, taste: TasteProfile?, device: String): JSONObject =
        toPayload(state, taste, device, emptyList(), "")

    /**
     * The account's document, with the queue this device is playing.
     *
     * The queue is written under `queue` as the same rows [RemoteControl] publishes per
     * device (`id`, `title`, `artist`, `thumbnail`, `dur`), so a web player reading the
     * account document finds the order without a second interpretation, and a phone
     * signed in on the same account can show what the other one is about to play.
     */
    fun toPayload(
        state: LibraryState,
        taste: TasteProfile?,
        device: String,
        queue: List<Track>,
        queueTitle: String = "",
        /** The songs and artists this listener asked never to hear in a recommendation. */
        blocks: Blocklist = Blocklist()
    ): JSONObject = JSONObject().apply {
        put("v", 2)
        put("savedAt", System.currentTimeMillis())
        put("device", device)
        put("favorites", JSONArray().apply { state.favorites.forEach { put(it.toJson()) } })
        put("hiddenLikes", JSONArray().apply { state.hiddenLikes.forEach { put(it) } })
        put("hiddenLikeTimes", JSONObject().apply { state.hiddenLikeTimes.forEach { (id, at) -> put(id, at) } })
        put("followedArtists", JSONArray().apply { state.followedArtists.forEach { put(it) } })
        put("followedAt", JSONObject().apply { state.followedAt.forEach { (a, at) -> put(a, at) } })
        put("hiddenHistoryArtists", JSONArray().apply { state.hiddenHistoryArtists.forEach { put(it) } })
        put("likedTimes", JSONObject().apply { state.likedTimes.forEach { (id, at) -> put(id, at) } })
        put("playlists", JSONArray().apply { state.playlists.forEach { put(it.toJson()) } })
        put("events", JSONArray().apply { state.playEvents.forEach { put(it.toJson()) } })
        // The albums kept in 보관함, and the ones removed, travel with the profile (v2.15.0).
        put("albums", JSONArray().apply { state.albums.forEach { put(it.toJson()) } })
        put("hiddenAlbums", JSONArray().apply { state.hiddenAlbums.forEach { put(it) } })
        if (taste != null) put("taste", taste.toJson())
        put("queue", JSONArray().apply {
            queue.take(RemoteControl.MAX_QUEUE_ROWS).forEach { track ->
                put(
                    JSONObject()
                        .put("id", track.id)
                        .put("title", track.title)
                        .put("artist", track.artist)
                        .put("dur", track.durationSec)
                        .apply { track.thumbnail?.let { put("thumbnail", it) } }
                )
            }
        })
        if (queueTitle.isNotBlank()) put("queueTitle", queueTitle)
        put("queueAt", System.currentTimeMillis())
        // "이 노래/아티스트 추천 안 함" is a choice about the account, not about this phone:
        // a song blocked on the tablet is blocked on the phone too (v2.5.0).
        if (!blocks.isEmpty) put("blocks", blocks.toJson())
    }

    /** The account's bans, read back from its document. */
    fun remoteBlocks(payload: JSONObject?): Blocklist =
        Blocklist.fromJson(payload?.optJSONObject("blocks"))

    /** The queue rows the account's document carries back, for a device that has none. */
    fun queueOf(payload: JSONObject?): List<RemoteQueueEntry> {
        val arr = payload?.optJSONArray("queue") ?: return emptyList()
        val out = ArrayList<RemoteQueueEntry>(arr.length())
        for (i in 0 until arr.length()) {
            RemoteQueueEntry.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out
    }

    fun remoteEvents(payload: JSONObject?): Int =
        payload?.optJSONArray("events")?.length() ?: 0

    fun remoteTaste(payload: JSONObject?): TasteProfile? =
        TasteProfile.fromJson(payload?.optJSONObject("taste"))

    /**
     * What a merge would drop from the device's own library (v2.15.16).
     *
     * The merge is a union: every like, playlist, playlist row, follow, kept album and
     * listen of the phone stays, except the ones the listener themselves removed somewhere
     * (the `hidden…` tombstone lists). Anything this returns is a row the phone holds that
     * the merged copy does not - the sign that the local state was NOT the listener's
     * library when the merge was built (the file had not been read yet). The sync then
     * refuses that merge instead of writing it over the listener's file.
     */
    fun lostRows(before: LibraryState, after: LibraryState): List<String> {
        val lost = ArrayList<String>()
        val afterFavorites = after.favorites.mapTo(HashSet()) { it.id }
        before.favorites.forEach { fav ->
            if (fav.id !in afterFavorites && fav.id !in after.hiddenLikes) {
                lost.add("좋아요 ${fav.title.take(24)}")
            }
        }
        val afterPlaylists = after.playlists.associateBy { it.id }
        before.playlists.forEach { playlist ->
            val now = afterPlaylists[playlist.id]
            if (now == null) lost.add("재생목록 ${playlist.name.take(24)}")
            else if (now.tracks.size < playlist.tracks.size) lost.add("재생목록 곡 ${playlist.name.take(24)}")
        }
        val afterFollows = after.followedArtists.mapTo(HashSet()) { it.trim().lowercase() }
        before.followedArtists.forEach { artist ->
            if (artist.trim().lowercase() !in afterFollows) lost.add("팔로우 $artist")
        }
        val afterAlbums = after.albums.mapTo(HashSet()) { it.id }
        before.albums.forEach { album ->
            if (album.id !in afterAlbums && album.id !in after.hiddenAlbums) lost.add("앨범 ${album.title.take(24)}")
        }
        // Older listens above the cap are dropped by the merge's own MAX_EVENTS cut.
        if (after.playEvents.size < LibraryStore.MAX_EVENTS) {
            val afterEvents = after.playEvents.mapTo(HashSet()) { it.id }
            val hiddenArtists = after.hiddenHistoryArtists
            before.playEvents.forEach { event ->
                if (event.id !in afterEvents && hiddenArtists.none { sameArtist(it, event.artist) }) {
                    lost.add("기록 ${event.title.take(24)}")
                }
            }
        }
        return lost
    }

    /** True when a merged copy keeps every row of [before] that should survive (v2.15.16). */
    fun keepsLocalRows(before: LibraryState, after: LibraryState): Boolean =
        lostRows(before, after).isEmpty()

    fun merge(local: LibraryState, remote: JSONObject?): LibraryState {
        if (remote == null) return local

        val remoteSavedAt = remote.optLong("savedAt")
        val remoteFavorites = tracks(remote.optJSONArray("favorites"))
        val remoteLikedTimes = stamps(remote.optJSONObject("likedTimes"))
        val remoteHiddenTimes = stamps(remote.optJSONObject("hiddenLikeTimes"))
        val remoteHidden = ids(remote.optJSONArray("hiddenLikes"))

        // v2.15.21 - hearts are last-writer-wins episodes.
        //
        // The tombstone in `hiddenLikes` is what keeps an unlike from coming back through a
        // sync. It used to be a plain union with no sense of time, and the union was then
        // applied to this phone's own likes: a heart turned on here a moment ago (which lifts
        // the local tombstone) was turned off again on the next sync, because the account's
        // copy still listed the song in its `hiddenLikes` from an earlier unlike - the
        // "플레이어에서 좋아요를 누르고 시간이 지나니까 좋아요가 꺼져" report.
        //
        // Now every like (`likedTimes`) and every removal (`hiddenLikeTimes`) carries the
        // moment it happened. A song is liked after the merge when its newest like is later
        // than its newest removal; a removal wins a tie, as it always did. A tombstone an
        // older build wrote has no stamp: this phone's stays absolute (a removal here is
        // never undone by a sync) and the account's takes the time the document was written.
        val candidates = LinkedHashMap<String, Track>()
        local.favorites.forEach { if (it.id.isNotBlank()) candidates.putIfAbsent(it.id, it) }
        remoteFavorites.forEach { if (it.id.isNotBlank()) candidates.putIfAbsent(it.id, it) }

        val tombstones = LinkedHashSet<String>()
        local.hiddenLikes.forEach { if (it.isNotBlank()) tombstones.add(it) }
        remoteHidden.forEach { if (it.isNotBlank()) tombstones.add(it) }

        /** When the latest removal of [id] happened, or null when nobody has removed it. */
        fun removedAt(id: String): Long? {
            var latest: Long? = null
            if (id in local.hiddenLikes) {
                latest = local.hiddenLikeTimes[id]?.takeIf { it > 0L } ?: Long.MAX_VALUE
            }
            if (id in remoteHidden) {
                val at = remoteHiddenTimes[id]?.takeIf { it > 0L } ?: remoteSavedAt
                if (latest == null || at > latest) latest = at
            }
            return latest
        }

        /** When the newest like of [id] happened (0 when neither copy knows). */
        fun likedAt(id: String): Long {
            val mine = local.likedTimes[id]?.takeIf { it > 0L } ?: 0L
            val theirs = remoteLikedTimes[id]?.takeIf { it > 0L } ?: 0L
            return maxOf(mine, theirs)
        }

        val likedIds = HashSet<String>()
        val favorites = ArrayList<Track>(candidates.size)
        candidates.forEach { (id, track) ->
            val removed = removedAt(id)
            if (removed == null || likedAt(id) > removed) {
                likedIds.add(id)
                favorites.add(track)
            }
        }

        // The tombstones that survive: every removal no later like lifted. A lifted one is
        // dropped here for good, so the account stops carrying it to the next sync.
        val hidden = LinkedHashSet<String>()
        val hiddenTimes = LinkedHashMap<String, Long>()
        tombstones.forEach { id ->
            val removed = removedAt(id) ?: return@forEach
            if (id !in likedIds) {
                hidden.add(id)
                if (removed != Long.MAX_VALUE) hiddenTimes[id] = removed
            }
        }

        val playlists = mergePlaylists(local.playlists, playlists(remote.optJSONArray("playlists")))
        // An artist whose listens were deleted stays deleted across devices: its events are
        // dropped from both copies before they meet again (v2.7.0).
        val hiddenArtists = LinkedHashSet(local.hiddenHistoryArtists)
        remote.optJSONArray("hiddenHistoryArtists")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { hiddenArtists.add(it) }
        }
        val events = mergeEvents(local.playEvents, events(remote.optJSONArray("events")))
            .filterNot { event -> hiddenArtists.any { hidden -> sameArtist(hidden, event.artist) } }
        // Only kept likes keep their like time: a stale time left behind by a like that was
        // removed must not decide a later comparison.
        val likedTimes = mergeLikeTimes(local.likedTimes, remote.optJSONObject("likedTimes"))
            .filterKeys { it in likedIds }

        return local.copy(
            favorites = favorites,
            hiddenLikes = hidden,
            hiddenLikeTimes = hiddenTimes,
            playlists = playlists,
            playEvents = events,
            likedTimes = likedTimes,
            followedArtists = mergeFollows(local.followedArtists, remote.optJSONArray("followedArtists")),
            followedAt = mergeFollowTimes(local.followedAt, remote.optJSONObject("followedAt")),
            hiddenHistoryArtists = hiddenArtists,
            albums = mergeAlbums(local, remote),
            hiddenAlbums = mergedHiddenAlbums(local, remote)
        )
    }

    /** The ids of one JSON array of strings, blanks dropped. */
    private fun ids(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
        return out
    }

    /** One JSON object of `id -> time` stamps, positive values only. */
    private fun stamps(obj: JSONObject?): Map<String, Long> {
        if (obj == null) return emptyMap()
        val out = HashMap<String, Long>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val at = obj.optLong(key)
            if (at > 0L) out[key] = at
        }
        return out
    }

    /** The albums removed here and there, as one set: a removal is never undone by a sync. */
    fun mergedHiddenAlbums(local: LibraryState, remote: JSONObject?): Set<String> {
        val hidden = LinkedHashSet(local.hiddenAlbums)
        remote?.optJSONArray("hiddenAlbums")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { hidden.add(it) }
        }
        return hidden
    }

    /**
     * Kept albums are a union by their key, newest save first; an album removed on either
     * side is not put back by the other copy (v2.15.0).
     */
    fun mergeAlbums(local: LibraryState, remote: JSONObject?): List<SavedAlbum> {
        if (remote == null) return local.albums
        val hidden = LinkedHashSet(local.hiddenAlbums)
        remote.optJSONArray("hiddenAlbums")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { hidden.add(it) }
        }
        val byId = LinkedHashMap<String, SavedAlbum>()
        local.albums.forEach { if (it.id !in hidden) byId[it.id] = it }
        remote.optJSONArray("albums")?.let { arr ->
            for (i in 0 until arr.length()) {
                val other = SavedAlbum.fromJson(arr.optJSONObject(i)) ?: continue
                if (other.id in hidden) continue
                val mine = byId[other.id]
                byId[other.id] = if (mine == null) other
                else if (other.tracks.size > mine.tracks.size) other.copy(savedAt = minOf(mine.savedAt, other.savedAt).takeIf { it > 0 } ?: other.savedAt)
                else mine
            }
        }
        return byId.values.sortedByDescending { it.savedAt }
    }

    /**
     * Bans are a union as well - but a ban has no "undo" on the other device, so the
     * merge is only ever additive: a row that exists on either copy stays banned until
     * the listener lifts it where they made it.
     */
    fun mergeBlocks(local: Blocklist, remote: Blocklist): Blocklist {
        if (remote.isEmpty) return local
        if (local.isEmpty) return remote
        return Blocklist(
            tracks = LinkedHashMap(local.tracks).apply { putAll(remote.tracks) },
            artists = LinkedHashSet(local.artists).apply { addAll(remote.artists) }
        )
    }

    /** The earlier follow time wins; a follow with no time on either side stays unknown. */
    fun mergeFollowTimes(local: Map<String, Long>, remote: JSONObject?): Map<String, Long> {
        if (remote == null) return local
        val out = HashMap<String, Long>(local)
        val keys = remote.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val at = remote.optLong(key)
            if (at <= 0L) continue
            val mine = out[key]
            out[key] = if (mine == null || mine <= 0L) at else minOf(mine, at)
        }
        return out
    }

    /** Two artist spellings that mean the same act (case, spaces and punctuation aside). */
    fun sameArtist(a: String, b: String): Boolean =
        a.equals(b, true) || com.velomusic.app.net.ArtistNames.matches(a, b)

    /** Followed artists are a union: following on one device follows on both. */
    fun mergeFollows(local: List<String>, remote: JSONArray?): List<String> {
        if (remote == null || remote.length() == 0) return local
        val out = LinkedHashSet<String>(local)
        for (i in 0 until remote.length()) {
            remote.optString(i).trim().takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        return out.toList()
    }

    /** The earlier like time wins: it is when the listener liked it, not when we learned. */
    fun mergeLikeTimes(local: Map<String, Long>, remote: JSONObject?): Map<String, Long> {
        if (remote == null) return local
        val out = HashMap<String, Long>(local)
        val keys = remote.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val at = remote.optLong(key)
            if (at <= 0L) continue
            val mine = out[key]
            out[key] = if (mine == null || mine <= 0L) at else minOf(mine, at)
        }
        return out
    }

    /**
     * A playlist on both devices becomes one playlist: its rows are unioned in local order
     * first, and the name of the copy that changed last wins. A locally created playlist is
     * never taken over by a remote one with the same name; only the id is the key.
     */
    fun mergePlaylists(local: List<Playlist>, remote: List<Playlist>): List<Playlist> {
        if (remote.isEmpty()) return local
        val byId = LinkedHashMap<String, Playlist>()
        local.forEach { byId[it.id] = it }
        remote.forEach { other ->
            if (other.id.isBlank()) return@forEach
            val mine = byId[other.id]
            byId[other.id] = if (mine == null) other else {
                val rows = ArrayList<Track>(mine.tracks)
                val seen = rows.mapTo(HashSet()) { it.id }
                other.tracks.forEach { if (it.id.isNotBlank() && seen.add(it.id)) rows.add(it) }
                val newer = if (other.updatedAt > mine.updatedAt) other else mine
                mine.copy(
                    name = newer.name,
                    tracks = rows,
                    createdAt = minOf(mine.createdAt, other.createdAt),
                    sourceId = mine.sourceId ?: other.sourceId,
                    updatedAt = maxOf(mine.updatedAt, other.updatedAt),
                    savedAt = maxOf(mine.savedAt, other.savedAt)
                )
            }
        }
        return byId.values.toList()
    }

    /**
     * One listen is one event: the copies share an id, so a song counted on both devices
     * is not double-counted. The longer play time wins and a completion on either side
     * stays a completion.
     */
    fun mergeEvents(local: List<PlayEvent>, remote: List<PlayEvent>): List<PlayEvent> {
        if (remote.isEmpty()) return local
        val byId = LinkedHashMap<String, PlayEvent>()
        local.forEach { byId[it.id] = it }
        remote.forEach { other ->
            if (other.id.isBlank()) return@forEach
            val mine = byId[other.id]
            byId[other.id] = if (mine == null) other else {
                val keep = if (other.listenedMs > mine.listenedMs) other else mine
                keep.copy(
                    durationMs = maxOf(mine.durationMs, other.durationMs),
                    completed = mine.completed || other.completed,
                    skipped = (mine.skipped || other.skipped) && !(mine.completed || other.completed),
                    thumbnail = keep.thumbnail ?: mine.thumbnail ?: other.thumbnail,
                    album = keep.album ?: mine.album ?: other.album,
                    source = if (keep.source == ListenSource.Other.key) {
                        if (mine.source != ListenSource.Other.key) mine.source else other.source
                    } else keep.source
                )
            }
        }
        return byId.values
            .sortedByDescending { it.startedAt }
            .take(LibraryStore.MAX_EVENTS)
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

    private fun events(arr: JSONArray?): List<PlayEvent> {
        if (arr == null) return emptyList()
        val out = ArrayList<PlayEvent>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(PlayEvent.fromJson(it)) }
        return out
    }
}

/**
 * The taste profile the app actually uses: computed from this device's listens, merged with
 * whatever the account carries, and refreshed when the library changes. Radio and the home
 * shelves read [profile] instead of recomputing on every recomposition.
 */
object TasteCenter {
    private val _profile = MutableStateFlow<TasteProfile?>(null)
    val profile: StateFlow<TasteProfile?> = _profile.asStateFlow()

    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun observe(store: LibraryStore) {
        job?.cancel()
        job = scope.launch {
            store.state.collect {
                // A song change writes the library several times in one breath, and a tick
                // of the play counter rewrites one event every ten seconds. The profile only
                // has to be right, not instant, so one pass runs after a short pause and
                // reads whatever the library is by then - instead of three scoring passes
                // over the whole history per song (v2.13.0).
                delay(COALESCE_MS)
                val state = store.state.value
                _profile.value = Taste.compute(state.playEvents)
                // The sharper picture of the same listens: completion, early skips and how
                // recently each song was played (v2.11.0).
                RecommendCenter.refresh(state.playEvents)
                // The hour and the last two hours move with the same history, so the radio
                // answers the session the listener is actually in (v2.6.0).
                FlowCenter.refresh(state.playEvents)
                // v2.15.12 만족도 프록시: 30초 이상 청취·완청·좋아요·플레이리스트 저장(+),
                // 30초 미만 조기 스킵(-)을 곡·아티스트 가중치로 (온디바이스, 로컬 저장분만).
                SatisfactionCenter.refresh(state)
            }
        }
    }

    /** How long a burst of library writes is allowed to collect before one pass reads it. */
    private const val COALESCE_MS = 350L

    fun refresh(events: List<PlayEvent>) {
        _profile.value = Taste.compute(events)
        RecommendCenter.refresh(events)
        FlowCenter.refresh(events)
        SatisfactionCenter.refresh(events)
    }

    /** The same pass with the library's own likes and playlists for the satisfaction score. */
    fun refresh(state: LibraryState) {
        _profile.value = Taste.compute(state.playEvents)
        RecommendCenter.refresh(state.playEvents)
        FlowCenter.refresh(state.playEvents)
        SatisfactionCenter.refresh(state)
    }

    /**
     * A profile switch (v2.15.1): everything this process computed from the listens of the
     * profile that left is dropped, so not one recommendation, flow or taste value stands
     * in until the new profile's library has been read.
     */
    fun reset() {
        _profile.value = null
        RecommendCenter.clear()
        FlowCenter.clear()
        SatisfactionCenter.clear()
    }

    fun mergeRemote(remote: TasteProfile?) {
        if (remote == null || remote.isEmpty) return
        val local = _profile.value
        _profile.value = if (local == null || local.isEmpty) remote else Taste.merge(local, remote)
    }
}

/**
 * Keeps the library in step with the LK account.
 *
 * One JSON document per account holds the likes, the playlists, every listen and the taste
 * profile. The device writes it four seconds after a change (and never more than once a
 * minute for a burst of ticks), reads the account's copy first, unions the two, applies the
 * result locally and writes it back. The merge is [SyncMerge], so nothing that either
 * device knows is lost.
 */
object VeloSync {

    private const val DEBOUNCE_MS = 4_000L
    private const val MIN_INTERVAL_MS = 45_000L

    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var scheduled: Job? = null
    private var watching: Job? = null
    private var lastAt = 0L
    private var lastStartSyncAt = 0L
    private var applying = false
    private var store: LibraryStore? = null
    private var context: Context? = null
    private var deviceName: String = "Android"

    /** The account's document as last read, and its snapshot rows - the input of the recovery restore (v2.15.17). */
    @Volatile private var lastRemote: JSONObject? = null
    @Volatile private var lastSnapshotDocs: List<JSONObject> = emptyList()

    fun start(context: Context) {
        LkAuth.init(context)
        val lib = LibraryStore.get(context)
        store = lib
        this.context = context.applicationContext
        deviceName = runCatching { android.os.Build.MODEL }.getOrDefault("Android")
        _state.value = _state.value.copy(signedIn = LkAuth.isSignedIn, lastAt = lastAt)
        if (watching == null) {
            watching = scope.launch {
                lib.state.collect { if (!applying && LkAuth.isSignedIn) schedule() }
            }
        }
        TasteCenter.observe(lib)
        // A recreated Activity calls start() again in the same process. The last sync of a
        // moment ago is not repeated: the watch above already schedules the next change
        // (v2.14.9).
        val now = System.currentTimeMillis()
        if (LkAuth.isSignedIn && (lastStartSyncAt == 0L || now - lastStartSyncAt >= MIN_INTERVAL_MS)) {
            lastStartSyncAt = now
            syncNow()
        }
    }

    /** Called after a successful sign-in. */
    fun onSignedIn() {
        _state.value = _state.value.copy(signedIn = true, error = null)
        syncNow()
    }

    fun signOut() {
        LkAuth.signOut()
        scheduled?.cancel()
        _state.value = SyncState(signedIn = false, lastAt = lastAt)
    }

    /**
     * Runs right after the listener erased the library.
     *
     * The account's copy is written as an empty document at once. The sync unions what
     * this device and the account hold, so without this write the very next sync would read
     * the account's old copy and put every erased like and listen back on the screen. A
     * different device that still holds the old rows publishes them again on its own next
     * sync; that is that device's own library, which this wipe cannot reach.
     *
     * Only this profile's share is emptied (v2.15.0): the other profiles on the same account
     * keep theirs.
     */
    fun afterWipe(lib: LibraryStore) {
        if (!LkAuth.isSignedIn) return
        val profileId = Profiles.normalize(lib.profileId)
        val roster = profileRoster()
        scope.launch {
            runCatching {
                val previous = LkAuth.fetchState()
                val payload = SyncProfiles.toPayload(
                    roster,
                    profileId,
                    lib.state.value,
                    null,
                    deviceName,
                    emptyList(),
                    "",
                    blocksOf(),
                    previous
                )
                LkAuth.putState(payload)
            }
        }
    }

    /** A ban or its undo: publish it on the account in the same quiet rhythm as a like. */
    fun blockChanged() {
        if (!LkAuth.isSignedIn) return
        schedule()
    }

    private fun profileRoster(): List<Profile> =
        context?.let { runCatching { ProfileStore.get(it).profiles.value }.getOrNull() } ?: emptyList()

    /**
     * The listener switched profiles (v2.15.0).
     *
     * The account in hand is now the new profile's ([LkAuth.useProfile] ran first), and its
     * own share of that account is what this device is about to read and write. A sync that
     * was queued for the old profile is dropped.
     */
    fun onProfileSwitched() {
        scheduled?.cancel()
        _state.value = SyncState(signedIn = LkAuth.isSignedIn, lastAt = lastAt)
        if (LkAuth.isSignedIn) syncNow()
    }

    private fun blocksOf(): Blocklist =
        context?.let { runCatching { BlockStore.current(it) }.getOrNull() }
            ?: BlockStore.currentOrEmpty()

    /** A manual "지금 동기화" from the account card. */
    fun syncNow() {
        runSync(rescue = false)
    }

    /**
     * "보관함 복구" (v2.15.16): reads the account's document again and merges it into this
     * profile's library without ever removing a row the phone holds (the union of
     * [SyncMerge]); the first profile also folds back the flat top-level rows an older build
     * or the web may have left there. The same safe path as a normal sync, offered apart so
     * a listener who thinks rows went missing has a key that says so.
     */
    fun recoverNow() {
        runSync(rescue = true)
    }

    /**
     * "복구 진단" (v2.15.17): reads the account's library row and the server snapshot rows
     * and publishes a read-only [RecoveryDiagnosis] on [state]. Touches nothing on the account.
     */
    fun inspectNow() {
        if (!LkAuth.isSignedIn) {
            _state.value = _state.value.copy(
                signedIn = false,
                recoveryLoading = false,
                recovery = RecoveryDiagnosis(
                    error = "로그인하지 않아 계정의 보관함을 확인할 수 없습니다 · 아래 백업 파일 가져오기로는 로그인 없이 복구할 수 있습니다"
                )
            )
            return
        }
        if (_state.value.recoveryLoading) return
        _state.value = _state.value.copy(recoveryLoading = true)
        scope.launch {
            val fetched = LkAuth.fetchStateResult()
            when (fetched) {
                is LkAuth.RowResult.Failed -> {
                    _state.value = _state.value.copy(
                        recoveryLoading = false,
                        recovery = RecoveryDiagnosis(
                            email = LkAuth.email,
                            error = "계정에서 보관함을 읽지 못했습니다 " + detail(fetched)
                        )
                    )
                }
                is LkAuth.RowResult.Ok -> {
                    val remote = fetched.rows.firstOrNull()
                    val snaps = LkAuth.fetchSnapshots()
                    lastRemote = remote
                    lastSnapshotDocs = snaps
                    val profileId = Profiles.normalize(store?.profileId ?: Profiles.DEFAULT_ID)
                    _state.value = _state.value.copy(
                        recoveryLoading = false,
                        recovery = SyncRecovery.diagnose(remote, snaps, profileId, email = LkAuth.email)
                    )
                }
            }
        }
    }

    /** Restores another profile's share of the account's document into this profile (adds only). */
    fun restoreRemoteShare(shareId: String) {
        val remote = lastRemote
        if (remote == null) {
            _state.value = _state.value.copy(message = "복구 정보를 먼저 불러옵니다. 잠시 후 다시 눌러 주세요")
            inspectNow()
            return
        }
        val id = Profiles.normalize(shareId)
        val share = if (id == Profiles.DEFAULT_ID) SyncProfiles.rescueShare(remote, Profiles.DEFAULT_ID)
        else remote.optJSONObject("profileData")?.optJSONObject(id)
        if (share == null) {
            _state.value = _state.value.copy(error = "그 프로필 몫을 계정 문서에서 찾지 못했습니다")
            return
        }
        val name = SyncProfiles.profilesOf(remote).firstOrNull { it.id == id }?.name?.takeIf { it.isNotBlank() } ?: id
        applyRestoreShare(share, "‘" + name + "’ 프로필 몫")
    }

    /** Restores one server snapshot row into this profile (adds only, then saves back). */
    fun restoreSnapshot(key: String) {
        val doc = lastSnapshotDocs.firstOrNull { it.optString("__key") == key }
        if (doc == null) {
            _state.value = _state.value.copy(message = "스냅샷을 찾지 못했습니다. 복구 진단을 다시 눌러 주세요")
            inspectNow()
            return
        }
        val profileId = Profiles.normalize(store?.profileId ?: Profiles.DEFAULT_ID)
        val share = SyncProfiles.rescueShare(doc, profileId) ?: SyncProfiles.flatRootOf(doc)
        if (share == null) {
            _state.value = _state.value.copy(error = "그 스냅샷에는 이 프로필의 보관함이 없습니다")
            return
        }
        applyRestoreShare(share, "스냅샷 " + SyncRecovery.stampOf(key))
    }

    /**
     * Unions [share] into this profile's library without ever removing a row (the same rule
     * as 보관함 복구), then publishes the merged library to the account. The PUT takes a
     * snapshot of the account's current value first and is refused if it would shrink it.
     */
    private fun applyRestoreShare(share: JSONObject, label: String) {
        val lib = store
        if (lib == null) {
            _state.value = _state.value.copy(error = "보관함을 아직 읽지 못했습니다. 잠시 후 다시 시도해 주세요")
            return
        }
        if (!LkAuth.isSignedIn) {
            _state.value = _state.value.copy(error = "로그인하지 않아 계정의 스냅샷을 불러올 수 없습니다")
            return
        }
        if (_state.value.syncing) {
            _state.value = _state.value.copy(message = "동기화가 진행 중입니다. 끝나면 다시 눌러 주세요")
            return
        }
        _state.value = _state.value.copy(syncing = true, error = null, message = null)
        scope.launch {
            var added = 0
            val applied = runCatching {
                if (!lib.awaitLoaded(4_000L)) throw SyncFailed("보관함을 읽는 중입니다. 잠시 후 다시 시도해 주세요")
                val profileId = Profiles.normalize(lib.profileId)
                val before = lib.state.value
                val merged = SyncMerge.merge(before, share)
                val lost = SyncMerge.lostRows(before, merged)
                if (lost.isNotEmpty()) throw SyncFailed("이 기기의 보관함을 지키려고 복원을 멈췄습니다 (" + lost.size + "건)")
                if (merged != before) {
                    applying = true
                    try {
                        lib.replaceAll(merged, profileId)
                    } finally {
                        applying = false
                    }
                }
                TasteCenter.refresh(merged)
                context?.let { ctx ->
                    runCatching { BlockStore.get(ctx).mergeFrom(SyncMerge.remoteBlocks(share)) }
                }
                added = addedRows(before, merged)
            }
            if (applied.isFailure) {
                val err = applied.exceptionOrNull()
                _state.value = _state.value.copy(
                    syncing = false,
                    error = err?.message ?: "복원하지 못했습니다"
                )
                return@launch
            }
            // Publish the restored rows too (the PUT snapshots the account first).
            val synced = runCatching { syncOnce(lib, rescue = true) }
            synced.onSuccess { report ->
                lastAt = System.currentTimeMillis()
                _state.value = _state.value.copy(
                    signedIn = true,
                    syncing = false,
                    lastAt = lastAt,
                    error = null,
                    remoteEvents = report.events,
                    message = label + "에서 " + added + "건을 합치고 계정과 맞췄습니다"
                )
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    syncing = false,
                    message = null,
                    error = label + "에서 " + added + "건을 합쳤습니다 · 계정에는 아직 저장하지 못했습니다 (" +
                        (err.message ?: "오류") + ")"
                )
            }
        }
    }

    private fun runSync(rescue: Boolean) {
        val lib = store
        if (lib == null) {
            // v2.15.17: a press that did nothing showed nothing at all. Every way a sync
            // cannot run now says so on the account card.
            _state.value = _state.value.copy(error = "보관함을 아직 읽지 못했습니다. 잠시 후 다시 시도해 주세요")
            return
        }
        if (!LkAuth.isSignedIn) {
            _state.value = _state.value.copy(
                signedIn = false,
                error = "로그인하지 않아 계정 보관함을 읽을 수 없습니다 · 로그인하거나 아래 백업 파일 가져오기로 복구할 수 있습니다"
            )
            return
        }
        if (_state.value.syncing) {
            _state.value = _state.value.copy(message = "동기화가 진행 중입니다. 끝나면 다시 눌러 주세요")
            return
        }
        _state.value = _state.value.copy(syncing = true, error = null, message = null)
        scope.launch {
            runCatching { syncOnce(lib, rescue) }
                .onSuccess { report ->
                    lastAt = System.currentTimeMillis()
                    _state.value = _state.value.copy(
                        signedIn = true,
                        syncing = false,
                        lastAt = lastAt,
                        error = null,
                        remoteEvents = report.events,
                        message = if (rescue) {
                            "계정의 보관함을 다시 읽어 " + report.restored + "건을 채웠습니다"
                        } else {
                            "기록 ${report.events}건이 계정과 맞춰졌습니다"
                        }
                    )
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(
                        syncing = false,
                        error = err.message ?: "동기화하지 못했습니다",
                        lastAt = lastAt
                    )
                }
        }
    }

    /** What one sync did: the listens the account holds, and rows the merge added (v2.15.16). */
    data class SyncReport(val events: Int, val restored: Int = 0)

    private suspend fun syncOnce(lib: LibraryStore, rescue: Boolean = false): SyncReport {
        val profileId = Profiles.normalize(lib.profileId)
        // v2.15.16: the merge reads this phone's library, so the file must be IN it first.
        // Right after a process start (or an Activity recreated by the web sign-in) the
        // background read may still be running: merging over the empty state a launch starts
        // with replaced the phone's own library with the account's copy - the "이전 데이터가
        // 다 사라졌습니다" report. The sync waits for the read; a read that did not finish
        // stops the sync instead of guessing.
        if (!lib.awaitLoaded(4_000L)) {
            throw SyncFailed("보관함을 읽는 중입니다. 잠시 후 다시 동기화해 주세요")
        }
        // Read first, and stop when the account did not answer (v2.15.15). A failed read used
        // to be swallowed into "no document": the merge then saw nothing, this phone's library
        // was written over the cloud copy, and the card still said it synced. Now a failed
        // read leaves both copies untouched and a failed write is reported.
        val fetched = LkAuth.fetchStateResult()
        if (fetched is LkAuth.RowResult.Failed) {
            throw SyncFailed("계정에서 보관함을 읽지 못했습니다 ${detail(fetched)}")
        }
        val remote = (fetched as LkAuth.RowResult.Ok).rows.firstOrNull()
        // Kept for the recovery diagnostics panel (v2.15.17): "복구 진단" and its restore
        // keys read what this sync just saw instead of asking the account again.
        lastRemote = remote
        // A profile switch while the account was answering: this document belongs to the
        // profile that left. Nothing of it may touch the new profile's library, bans, taste
        // or the account slot the new profile is signed in to (v2.15.1).
        if (Profiles.normalize(lib.profileId) != profileId) return SyncReport(0)
        if (!lib.isLoaded) throw SyncFailed("보관함을 읽는 중입니다. 잠시 후 다시 동기화해 주세요")
        // Only this profile's share of the account is read: a song liked under another
        // profile on the same LK ID is not this profile's like (v2.15.0). The first profile
        // also rescues the flat top-level rows a build before v2.15.15 mirrored there.
        // "보관함 복구" additionally unions the document's flat top-level rows whatever the
        // profile: the listener asked to get back what the account still holds.
        val mine = if (rescue) SyncProfiles.rescueShare(remote, profileId) else SyncProfiles.dataFor(remote, profileId)
        val remoteTaste = SyncMerge.remoteTaste(mine)
        val before = lib.state.value
        val merged = SyncMerge.merge(before, mine)
        // v2.15.16: a union can only add. If the merged copy would lose a row the phone
        // holds (a like, a playlist, a listen), this merge was built over something that was
        // not the listener's library: keep the phone's copy untouched and say so.
        val lost = SyncMerge.lostRows(before, merged)
        if (lost.isNotEmpty()) {
            throw SyncFailed("이 기기의 보관함을 지키려고 동기화를 멈췄습니다 (" + lost.size + "건)")
        }
        if (merged != before) {
            applying = true
            try {
                lib.replaceAll(merged, profileId)
            } finally {
                applying = false
            }
        }
        // The roster travels with the document: a profile made on the other device is added
        // here, and one made here is added there on its next sync.
        runCatching { SyncProfiles.profilesOf(remote) }.getOrNull()?.let { roster ->
            context?.let { ctx -> runCatching { ProfileStore.get(ctx).mergeRemote(roster) } }
        }
        if (Profiles.normalize(lib.profileId) != profileId) return SyncReport(0)
        TasteCenter.refresh(merged)
        TasteCenter.mergeRemote(remoteTaste)
        // The queue goes along with the library: it is what the web player and any other
        // signed-in device reads to draw what this one is playing next.
        val playing = PlaybackManager.state.value
        // The account's bans are read before this device's library is published: a ban is
        // a preference of the listener, and both copies end up as one list (v2.5.0).
        context?.let { ctx ->
            if (Profiles.normalize(lib.profileId) != profileId) return SyncReport(0)
            val blockStore = BlockStore.get(ctx)
            val remoteBlocks = SyncMerge.remoteBlocks(mine)
            blockStore.mergeFrom(remoteBlocks)
        }
        if (Profiles.normalize(lib.profileId) != profileId) return SyncReport(0)
        val payload = SyncProfiles.toPayload(
            profileRoster(),
            profileId,
            merged,
            TasteCenter.profile.value,
            deviceName,
            playing.queue,
            playing.queueTitle,
            blocksOf(),
            remote
        )
        // v2.15.17: the account's copy is the one that cannot be rebuilt once written over.
        // A payload that would lose a row the account holds - this profile's share or any
        // other profile's share - is refused before the PUT, and the card says why.
        val shrink = SyncProfiles.remoteShrinkLoss(remote, payload, profileId)
        if (shrink.isNotEmpty()) {
            throw SyncFailed("계정의 보관함이 줄어드는 저장을 막았습니다 · " + shrink.take(3).joinToString(", "))
        }
        val saved = LkAuth.putStateResult(payload)
        if (saved is LkAuth.RowResult.Failed) {
            throw SyncFailed("계정에 저장하지 못했습니다 ${detail(saved)}")
        }
        return SyncReport(merged.playEvents.size, addedRows(before, merged))
    }

    /** Rows a merge brought in that the phone did not have (for the 복구 message). */
    private fun addedRows(before: LibraryState, after: LibraryState): Int {
        val favorites = (after.favorites.size - before.favorites.size).coerceAtLeast(0)
        val playlists = (after.playlists.size - before.playlists.size).coerceAtLeast(0)
        val events = (after.playEvents.size - before.playEvents.size).coerceAtLeast(0)
        val follows = (after.followedArtists.size - before.followedArtists.size).coerceAtLeast(0)
        return favorites + playlists + events + follows
    }

    /** A sync that did not happen, with the reason the account card shows. */
    class SyncFailed(message: String) : IllegalStateException(message)

    private fun detail(failed: LkAuth.RowResult.Failed): String =
        (if (failed.status > 0) "(${failed.status}) " else "") + failed.message

    private fun schedule() {
        scheduled?.cancel()
        scheduled = scope.launch {
            delay(DEBOUNCE_MS)
            val wait = MIN_INTERVAL_MS - (System.currentTimeMillis() - lastAt)
            if (wait > 0) delay(wait)
            syncNow()
        }
    }
}
