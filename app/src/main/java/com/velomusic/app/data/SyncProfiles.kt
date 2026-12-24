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
            queue.take(30).forEach { track ->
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
        now: Long = System.currentTimeMillis(),
        /** v1.1.7: the "erase library" write - Lite's music lists are emptied. */
        wipeMusic: Boolean = false
    ): JSONObject {
        val active = Profiles.normalize(activeId)
        // v1.1.7: Lite only ever writes its music library. YouTube videos, Shorts and YouTube
        // playlists are stripped from what it sends (clean state, music-only queue)...
        val cleanState = LiteSyncFilter.clean(state)
        val mine = buildData(cleanState, taste, LiteSyncFilter.musicOnly(queue), queueTitle, blocks, now)
        val data = profileDataOf(previous)
        val previousShare = data.optJSONObject(active)
            ?: if (previous != null && !hasProfileData(previous) && active == Profiles.DEFAULT_ID) previous else null
        // ...and the share written back is the account's existing one with only the music part
        // merged over it. Regular VeloMusic's YouTube videos, Shorts, mirrored `pl_yt_…`
        // playlists and `ytPlaylists` field stay in the cloud document untouched (and unknown
        // keys of the share are kept as they are).
        val mergedShare = LiteSyncFilter.mergeIntoCloud(previousShare, mine, wipeMusic)
        // Every profile's share that this document already held stays exactly as it was:
        // another profile signed into the same account is not overwritten by this one.
        data.put(active, mergedShare)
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
            // The top of the document is the profile that wrote it: the shape VeloMusic Web
            // 1.6.0 reads, so a browser player still shows the songs and the queue of the
            // profile listening on the phone. It carries the merged share, so regular
            // VeloMusic's top-level YouTube data is kept there too (v1.1.7).
            copyInto(this, mergedShare)
            // v1.1.6: top-level keys this build does not know (written by regular VeloMusic
            // or a newer client) stay in the document - a Lite write never wipes them.
            copyMissing(this, previous)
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
        if (hasProfileData(payload)) return payload.optJSONObject("profileData")?.optJSONObject(id)
        return if (id == Profiles.DEFAULT_ID) payload else null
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

    /** Copies every key of [source] that [target] does not carry yet, as a deep copy. */
    private fun copyMissing(target: JSONObject, source: JSONObject?) {
        if (source == null) return
        val keys = source.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (target.has(key)) continue
            when (val value = source.opt(key)) {
                null -> Unit
                is JSONObject -> target.put(key, JSONObject(value.toString()))
                is JSONArray -> target.put(key, JSONArray(value.toString()))
                else -> target.put(key, value)
            }
        }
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
