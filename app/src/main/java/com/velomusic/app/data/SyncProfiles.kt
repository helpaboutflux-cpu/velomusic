package com.velomusic.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * The account's document when more than one profile shares it (v2.15.0).
 *
 * The LK account keeps one row per key in `user_sync_data`, and until v2.14.9 that row was
 * one listener: the likes, playlists, listens and taste at the top of the document. With
 * profiles one account can hold several listeners, so the document is written in a shape
 * both sides understand:
 *
 * ```
 * { "v": 3, "device": "…", "savedAt": …,
 *   "profiles": [ { id, name, color, avatarDataUrl, createdAt, updatedAt } ],
 *   "profileData": { "<profileId>": { favorites, hiddenLikes, followedArtists, followedAt,
 *                                     hiddenHistoryArtists, likedTimes, playlists, events,
 *                                     taste, blocks, queue, queueTitle, queueAt, savedAt } },
 *   …the active profile's own fields at the top, as v2 wrote them… }
 * ```
 *
 * The top of the document carries the profile that wrote it last, field for field, which is
 * what VeloMusic Web 1.6.0 and any build before this one read. An account written by v2 has
 * only those top fields, and they are the first profile's (`default`): [dataFor] answers
 * with them, so the phone merges its library over the account's own copy exactly once, and
 * the next write is already v3 with `profileData.default` filled in.
 *
 * Pure: no Android, no network, so the shape and the separation are checked without a
 * device ([com.velomusic.app.V2150Test]).
 */
object SyncProfiles {

    const val VERSION = 3

    /** The library fields of one profile, as the document holds them. */
    fun buildData(
        state: LibraryState,
        taste: TasteProfile?,
        queue: List<Track> = emptyList(),
        queueTitle: String = "",
        blocks: Blocklist = Blocklist(),
        savedAt: Long = System.currentTimeMillis()
    ): JSONObject = JSONObject().apply {
        put("favorites", JSONArray().apply { state.favorites.forEach { put(it.toJson()) } })
        put("hiddenLikes", JSONArray().apply { state.hiddenLikes.forEach { put(it) } })
        // v2.15.21: when each removed like was removed, so the merge can tell an old tombstone
        // from a removal made after a like (last-writer-wins). Older clients ignore the key.
        put("hiddenLikeTimes", JSONObject().apply { state.hiddenLikeTimes.forEach { (id, at) -> put(id, at) } })
        put("followedArtists", JSONArray().apply { state.followedArtists.forEach { put(it) } })
        put("followedAt", JSONObject().apply { state.followedAt.forEach { (a, at) -> put(a, at) } })
        put("hiddenHistoryArtists", JSONArray().apply { state.hiddenHistoryArtists.forEach { put(it) } })
        put("likedTimes", JSONObject().apply { state.likedTimes.forEach { (id, at) -> put(id, at) } })
        put("playlists", JSONArray().apply { state.playlists.forEach { put(it.toJson()) } })
        put("events", JSONArray().apply { state.playEvents.forEach { put(it.toJson()) } })
        // The albums kept in 보관함, and the ones taken out of it, are this profile's share
        // like every other list (v2.15.0).
        put("albums", JSONArray().apply { state.albums.forEach { put(it.toJson()) } })
        put("hiddenAlbums", JSONArray().apply { state.hiddenAlbums.forEach { put(it) } })
        if (taste != null) put("taste", taste.toJson())
        if (!blocks.isEmpty) put("blocks", blocks.toJson())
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
        put("queueAt", savedAt)
        put("savedAt", savedAt)
    }

    /**
     * The document to write: the roster, every profile's own share (the ones this phone
     * knows from [previous] kept as they are), and the active profile's fields at the top.
     */
    fun toPayload(
        roster: List<Profile>,
        activeId: String,
        state: LibraryState,
        taste: TasteProfile?,
        device: String,
        queue: List<Track> = emptyList(),
        queueTitle: String = "",
        blocks: Blocklist = Blocklist(),
        previous: JSONObject? = null,
        now: Long = System.currentTimeMillis()
    ): JSONObject {
        val active = Profiles.normalize(activeId)
        val mine = buildData(state, taste, queue, queueTitle, blocks, now)
        val data = profileDataOf(previous)
        // v2.15.16: the flat top-level rows of the document read so far are a share too - an
        // older build wrote the writer's own rows there, the web the first profile's. They
        // are folded into `default` BEFORE anything is replaced, so a richer top level is
        // never lost by writing a new one (the account's copy is a union, never thinner).
        val flatRoot = flatRootOf(previous)
        if (flatRoot != null) {
            val existing = data.optJSONObject(Profiles.DEFAULT_ID)
            if (existing == null || rowCount(flatRoot) > rowCount(existing)) {
                unionShares(existing, flatRoot)?.let { data.put(Profiles.DEFAULT_ID, it) }
            }
        }
        // Every profile's share that this document already held stays exactly as it was:
        // another profile signed into the same account is not overwritten by this one.
        data.put(active, mine)
        // A v2 document answered for the first profile out of its top fields; that answer is
        // now that profile's own share.
        if (previous != null && !hasProfileData(previous) && active != Profiles.DEFAULT_ID &&
            data.optJSONObject(Profiles.DEFAULT_ID) == null
        ) {
            data.put(Profiles.DEFAULT_ID, previous)
        }
        val rosterJson = JSONArray()
        val known = LinkedHashMap<String, Profile>()
        parseProfiles(previous?.optJSONArray("profiles")).forEach { known[it.id] = it }
        roster.forEach { known[it.id] = it }
        if (known[Profiles.DEFAULT_ID] == null) {
            known[Profiles.DEFAULT_ID] = Profile(
                id = Profiles.DEFAULT_ID,
                name = Profiles.DEFAULT_NAME,
                color = Profiles.PALETTE.first()
            )
        }
        known.values.forEach { rosterJson.put(it.toJson()) }

        return JSONObject().apply {
            put("v", VERSION)
            put("savedAt", now)
            put("device", device)
            put("profiles", rosterJson)
            put("profileData", data)
            // The top of the document carries the first profile's rows in the old flat shape
            // (v2.15.15). VeloMusic Web 1.6.0 folds the top level into `default` whenever the
            // top `savedAt` is newer than `profileData.default.savedAt`; mirroring the active
            // profile there (and its fresh `savedAt`) made the web pour one profile's library
            // into another's share. With the first profile's own share copied here the two
            // timestamps agree, so nothing is folded and an older client still reads `default`.
            // When the account holds no first profile's share yet, the writer's own is the
            // only one there is.
            val root = data.optJSONObject(Profiles.DEFAULT_ID) ?: mine
            copyInto(this, root)
        }
    }

    /** The shares in a document; an empty object when it holds none (a v2 account). */
    fun profileDataOf(payload: JSONObject?): JSONObject {
        val data = payload?.optJSONObject("profileData")
        if (data != null) return JSONObject(data.toString())
        return JSONObject()
    }

    fun hasProfileData(payload: JSONObject?): Boolean = payload?.optJSONObject("profileData") != null

    /**
     * The document one profile reads and writes.
     *
     * A v3 document answers with that profile's share, or null when it holds none yet. A v2
     * document (no `profileData` at all) is the first profile's library, which is what makes
     * the migration lossless: the first profile merges over everything the account kept,
     * and no other profile reads any of it.
     */
    fun dataFor(payload: JSONObject?, profileId: String): JSONObject? {
        if (payload == null) return null
        val id = Profiles.normalize(profileId)
        if (!hasProfileData(payload)) return if (id == Profiles.DEFAULT_ID) payload else null
        val share = payload.optJSONObject("profileData")?.optJSONObject(id)
        if (id != Profiles.DEFAULT_ID) return share
        // v2.15.16 rescue: a build before v2.15.15 mirrored the WRITING profile's own rows at
        // the top level, and the web and older clients keep the first profile's rows there.
        // When those flat rows hold more than the stored `default` share (or the share is
        // gone), the top is a fuller copy of this profile's library: union it in instead of
        // dropping it (and instead of later overwriting it with the thinner copy).
        val root = flatRootOf(payload)
        if (root == null) return share
        if (share == null || rowCount(root) > rowCount(share)) return unionShares(share, root)
        return share
    }

    /** The library fields the top of the document carried before profiles existed (v2.15.16). */
    private val FLAT_KEYS = listOf(
        "favorites", "playlists", "events", "followedArtists", "likedTimes", "hiddenLikes", "albums"
    )

    /** The flat top-level rows of a document as a share, or null when the top holds none. */
    fun flatRootOf(payload: JSONObject?): JSONObject? {
        val p = payload ?: return null
        val has = FLAT_KEYS.any { key ->
            val v = p.opt(key)
            v is JSONArray || v is JSONObject
        }
        if (!has) return null
        val out = JSONObject()
        FLAT_KEYS.forEach { key -> p.opt(key)?.let { out.put(key, it) } }
        listOf(
            "hiddenHistoryArtists", "followedAt", "hiddenAlbums", "hiddenLikeTimes", "taste", "blocks",
            "queue", "queueTitle", "queueAt", "savedAt"
        ).forEach { key -> p.opt(key)?.let { out.put(key, it) } }
        return out
    }

    /** How many library rows a share carries - which of two copies is the fuller one. */
    fun rowCount(share: JSONObject?): Int {
        if (share == null) return 0
        var n = 0
        listOf("favorites", "playlists", "events", "followedArtists", "albums", "hiddenLikes").forEach { key ->
            n += share.optJSONArray(key)?.length() ?: 0
        }
        return n
    }

    /**
     * The union of two shares (v2.15.16): every row of either copy, nothing removed. The
     * fields [SyncMerge] does not carry (taste, queue, blocks, savedAt) come from the newer.
     */
    fun unionShares(a: JSONObject?, b: JSONObject?): JSONObject? {
        if (a == null) return b
        if (b == null) return a
        val merged = SyncMerge.merge(SyncMerge.merge(LibraryState(), a), b)
        val out = buildData(merged, null, savedAt = maxOf(a.optLong("savedAt"), b.optLong("savedAt")))
        val newer = if (b.optLong("savedAt") >= a.optLong("savedAt")) b else a
        listOf("taste", "queue", "queueTitle", "queueAt", "blocks").forEach { key ->
            val v = newer.opt(key) ?: return@forEach
            if (v != JSONObject.NULL) out.put(key, v)
        }
        return out
    }

    /** "보관함 복구": the profile's share unioned with the document's flat top-level rows. */
    fun rescueShare(payload: JSONObject?, profileId: String): JSONObject? =
        unionShares(dataFor(payload, profileId), flatRootOf(payload))

    /**
     * What writing [payload] over [previous] would take away from the account (v2.15.17).
     *
     * An empty list means the write is safe. Otherwise every entry names rows the account
     * holds now that the new document would no longer carry:
     *  - the active profile's own share, row by row, through the same [SyncMerge.lostRows]
     *    the phone's copy is checked with (a like, a playlist row, a follow, a kept album, a
     *    listen that no tombstone marks as removed);
     *  - every OTHER profile's share in `profileData`: a key that disappears or a share that
     *    comes out thinner than it was.
     *
     * This is the remote half of the "a union can only add" rule. The phone's own library
     * was already guarded in v2.15.16; the account's copy - the one that cannot be rebuilt
     * once it is gone - is guarded here, right before the PUT.
     */
    fun remoteShrinkLoss(previous: JSONObject?, payload: JSONObject, activeId: String): List<String> {
        if (previous == null) return emptyList()
        val id = Profiles.normalize(activeId)
        val loss = ArrayList<String>()
        val oldShare = dataFor(previous, id) ?: flatRootOf(previous)
        if (oldShare != null) {
            val before = SyncMerge.merge(LibraryState(), oldShare)
            val after = SyncMerge.merge(LibraryState(), profileDataOf(payload).optJSONObject(id))
            val lost = SyncMerge.lostRows(before, after)
            if (lost.isNotEmpty()) loss.add("이 프로필 몫 " + lost.size + "행")
        }
        val oldData = profileDataOf(previous)
        val newData = profileDataOf(payload)
        val keys = oldData.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (Profiles.normalize(key) == id) continue
            val other = oldData.optJSONObject(key) ?: continue
            val kept = newData.optJSONObject(key)
            if (kept == null) {
                loss.add("‘" + key + "’ 프로필 몫 " + rowCount(other) + "행")
            } else if (rowCount(kept) < rowCount(other)) {
                loss.add("‘" + key + "’ 프로필 몫 " + (rowCount(other) - rowCount(kept)) + "행")
            }
        }
        return loss
    }

    /** The roster the document carries; empty when it carries none. */
    fun profilesOf(payload: JSONObject?): List<Profile> =
        parseProfiles(payload?.optJSONArray("profiles"))

    /**
     * Whether the document needs writing back without a change: an account from before this
     * build has no `profileData`, and the first sync turns it into the v3 shape.
     */
    fun needsMigration(payload: JSONObject?): Boolean =
        payload != null && !hasProfileData(payload)

    private fun parseProfiles(arr: JSONArray?): List<Profile> {
        if (arr == null) return emptyList()
        val out = ArrayList<Profile>(arr.length())
        for (i in 0 until arr.length()) Profile.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        return out.distinctBy { it.id }
    }

    private fun copyInto(target: JSONObject, from: JSONObject) {
        val keys = from.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key == "profiles" || key == "profileData" || key == "v") continue
            target.put(key, from.opt(key))
        }
    }
}

/** One share's row counts, as the recovery diagnostics panel shows them. */
data class ShareSummary(
    val id: String,
    val favorites: Int,
    val playlists: Int,
    val events: Int,
    val follows: Int,
    val albums: Int,
    /** The profile roster's name for this share, when the account carries one. */
    val name: String = ""
) {
    val rows: Int get() = favorites + playlists + events + follows + albums

    fun line(): String =
        "좋아요 $favorites · 재생목록 $playlists · 기록 $events · 팔로우 $follows · 앨범 $albums"
}

/** One server snapshot row (`velomusic:v1:snap:<stamp>`), counted for the profile in hand. */
data class SnapshotSummary(
    val key: String,
    val stamp: String,
    val updatedAt: String,
    val share: ShareSummary
)

/** The read-only picture of the account's library that "복구 진단" draws (v2.15.17). */
data class RecoveryDiagnosis(
    val email: String = "",
    val updatedAt: String = "",
    val docVersion: Int = 0,
    val device: String = "",
    val flat: ShareSummary? = null,
    val shares: List<ShareSummary> = emptyList(),
    val snapshots: List<SnapshotSummary> = emptyList(),
    val error: String? = null,
    /** True when there is a row, a share or a snapshot anything could be read from. */
    val hasCloud: Boolean = false
)

/**
 * Builds the recovery diagnosis from what the account answered (v2.15.17).
 *
 * Pure on purpose: the counts, the order (roster first, then the rest) and the snapshot
 * list are checked without a network in [com.velomusic.app.V21517Test].
 */
object SyncRecovery {

    fun summarize(id: String, share: JSONObject?, name: String = ""): ShareSummary {
        val s = share ?: JSONObject()
        fun n(key: String): Int = when (val v = s.opt(key)) {
            is JSONArray -> v.length()
            is JSONObject -> v.length()
            else -> 0
        }
        return ShareSummary(
            id = id,
            favorites = n("favorites"),
            playlists = n("playlists"),
            events = n("events"),
            follows = n("followedArtists"),
            albums = n("albums"),
            name = name
        )
    }

    /** The stamp inside a snapshot key (`velomusic:v1:snap:20261230-011502`), or the key itself. */
    fun stampOf(key: String): String =
        key.removePrefix(LkAuth.SNAPSHOT_KEY_PREFIX).takeIf { it.length != key.length } ?: key

    fun diagnose(
        remote: JSONObject?,
        snapshots: List<JSONObject>,
        activeId: String,
        email: String = ""
    ): RecoveryDiagnosis {
        val id = Profiles.normalize(activeId)
        val roster = SyncProfiles.profilesOf(remote).associateBy { it.id }
        val flatRaw = SyncProfiles.flatRootOf(remote)
        val flat = flatRaw?.let { summarize("맨 위(flat)", it) }
        val shares = ArrayList<ShareSummary>()
        val data = remote?.optJSONObject("profileData")
        if (data != null) {
            // The profile in hand first, the first profile next, then the rest by key.
            val order = ArrayList<String>()
            order.add(id)
            if (id != Profiles.DEFAULT_ID) order.add(Profiles.DEFAULT_ID)
            val keys = data.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k !in order) order.add(k)
            }
            order.forEach { k ->
                val share = data.optJSONObject(k) ?: return@forEach
                shares.add(summarize(k, share, roster[k]?.name.orEmpty()))
            }
        }
        val snaps = snapshots.mapNotNull { snap ->
            val key = snap.optString("__key").takeIf { it.startsWith(LkAuth.SNAPSHOT_KEY_PREFIX) } ?: return@mapNotNull null
            val share = SyncProfiles.rescueShare(snap, id) ?: SyncProfiles.flatRootOf(snap)
            SnapshotSummary(
                key = key,
                stamp = stampOf(key),
                updatedAt = snap.optString("_remoteUpdatedAt"),
                share = summarize(key, share)
            )
        }.sortedByDescending { it.key }
        val hasCloud = remote != null || snaps.isNotEmpty()
        return RecoveryDiagnosis(
            email = email,
            updatedAt = remote?.optString("_remoteUpdatedAt").orEmpty(),
            docVersion = remote?.optInt("v", 0) ?: 0,
            device = remote?.optString("device").orEmpty(),
            flat = flat,
            shares = shares,
            snapshots = snaps,
            error = if (remote == null && snaps.isEmpty()) "계정에 저장된 보관함이 아직 없습니다" else null,
            hasCloud = hasCloud
        )
    }
}
