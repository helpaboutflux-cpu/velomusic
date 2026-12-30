package com.velomusic.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Songs and artists the listener told the app never to recommend again.
 *
 * The list is what the listener said, not a guess: a song chosen with "이 노래 추천 안 함"
 * disappears from every recommendation path - the radio behind a seed, the automatic
 * refill of a queue, the home shelves and today's mix - and stays out until it is removed
 * in the settings. A blocked artist works the same way for every song of that artist.
 *
 * Pure, so the filtering can be tested without a phone.
 */
data class Blocklist(
    /** Track id -> the row's "제목|아티스트", kept so the settings can name what was blocked. */
    val tracks: Map<String, String> = emptyMap(),
    /** Normalised artist names. */
    val artists: Set<String> = emptySet()
) {
    val isEmpty: Boolean get() = tracks.isEmpty() && artists.isEmpty()

    fun keyOf(name: String): String = TasteProfile.normalize(name)

    fun blocksArtist(name: String): Boolean =
        name.isNotBlank() && artists.contains(keyOf(name))

    fun blocksTrack(track: Track): Boolean =
        track.id.isNotBlank() && tracks.containsKey(track.id)

    fun blocks(track: Track): Boolean =
        blocksTrack(track) || blocksArtist(track.artist)

    /** The list without anything the listener asked never to hear from a recommendation. */
    fun filter(list: List<Track>): List<Track> =
        if (isEmpty) list else list.filterNot { blocks(it) }

    /** "제목 — 아티스트", for the settings rows. */
    fun titleOf(id: String): String = tracks[id]?.substringBefore('|').orEmpty().ifBlank { id }

    fun artistOf(id: String): String = tracks[id]?.substringAfter('|', "").orEmpty()

    fun rows(): List<Pair<String, String>> =
        tracks.entries.sortedBy { it.value.lowercase() }.map { it.key to it.value }

    fun toJson(): JSONObject = JSONObject().apply {
        put("tracks", JSONArray().apply {
            tracks.forEach { (id, label) ->
                put(JSONObject().put("id", id).put("label", label))
            }
        })
        put("artists", JSONArray().apply { artists.forEach { put(it) } })
    }

    companion object {
        fun fromJson(o: JSONObject?): Blocklist {
            if (o == null) return Blocklist()
            val rows = LinkedHashMap<String, String>()
            o.optJSONArray("tracks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    val id = row.optString("id")
                    if (id.isNotBlank()) rows[id] = row.optString("label")
                }
            }
            val names = LinkedHashSet<String>()
            o.optJSONArray("artists")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.let { names.add(it) }
                }
            }
            return Blocklist(tracks = rows, artists = names)
        }

        fun labelOf(track: Track): String =
            track.title.trim() + "|" + track.artist.trim()
    }
}

/**
 * The blocklist as the app actually uses it: one observable value, written to its own
 * preferences file so a wipe of the library never brings a blocked song back into a mix.
 */
class BlockStore private constructor(context: Context) {

    private val app = context.applicationContext

    /**
     * The profile whose bans these are (v2.15.0). Every profile has its own file, so a
     * song told never to play again under one profile still plays under another.
     */
    @Volatile private var profileId: String = Profiles.normalize(
        runCatching { ProfileStore.get(app).activeId.value }.getOrDefault(Profiles.DEFAULT_ID)
    )

    @Volatile private var prefs = app.getSharedPreferences(
        Profiles.blocksPrefsName(profileId),
        Context.MODE_PRIVATE
    )

    private val _state = MutableStateFlow(read())
    val state: StateFlow<Blocklist> = _state.asStateFlow()

    private fun read(): Blocklist = runCatching {
        Blocklist.fromJson(JSONObject(prefs.getString("list", "{}").orEmpty()))
    }.getOrDefault(Blocklist())

    /** Switches to another profile's list (v2.15.0). */
    fun useProfile(id: String) {
        val target = Profiles.normalize(id)
        if (target == profileId) return
        profileId = target
        prefs = app.getSharedPreferences(Profiles.blocksPrefsName(target), Context.MODE_PRIVATE)
        _state.value = read()
    }

    private fun write(next: Blocklist) {
        _state.value = next
        prefs.edit().putString("list", next.toJson().toString()).apply()
    }

    fun blockTrack(track: Track) {
        if (track.id.isBlank()) return
        val current = _state.value
        write(current.copy(tracks = current.tracks + (track.id to Blocklist.labelOf(track))))
        push()
    }

    fun blockArtist(name: String) {
        val key = Blocklist().keyOf(name)
        if (key.isBlank()) return
        val current = _state.value
        write(current.copy(artists = current.artists + key))
        push()
    }

    fun unblockTrack(id: String) {
        val current = _state.value
        if (!current.tracks.containsKey(id)) return
        write(current.copy(tracks = current.tracks - id))
        push()
    }

    fun unblockArtist(name: String) {
        val key = Blocklist().keyOf(name)
        val current = _state.value
        if (!current.artists.contains(key)) return
        write(current.copy(artists = current.artists - key))
        push()
    }

    /**
     * Writes a list merged in from the LK account (v2.5.0).
     *
     * Only what the account adds is taken; a ban lifted on this phone is not put back by
     * another device's older copy. Returns whether anything changed.
     */
    fun mergeFrom(remote: Blocklist): Boolean {
        if (remote.isEmpty) return false
        val current = _state.value
        val tracks = LinkedHashMap(current.tracks).apply { putAll(remote.tracks) }
        val artists = LinkedHashSet(current.artists).apply { addAll(remote.artists) }
        val next = Blocklist(tracks = tracks, artists = artists)
        if (next == current) return false
        write(next)
        return true
    }

    /**
     * Replaces the whole list (v2.15.17): a backup file whose bans are taken as they were.
     * Unlike [mergeFrom] this may take a ban away - the listener chose to restore that file.
     */
    fun replaceAll(next: Blocklist) {
        write(next)
        push()
    }

    /** A ban is a preference of the account, so it is published the way the library is. */
    private fun push() {
        runCatching { VeloSync.blockChanged() }
    }

    fun isTrackBlocked(id: String): Boolean = _state.value.tracks.containsKey(id)

    fun isArtistBlocked(name: String): Boolean = _state.value.blocksArtist(name)

    companion object {
        @Volatile private var instance: BlockStore? = null

        fun get(context: Context): BlockStore =
            instance ?: synchronized(this) {
                instance ?: BlockStore(context.applicationContext).also { instance = it }
            }

        /** The current list without needing a Context (already-read preferences). */
        fun current(context: Context): Blocklist = get(context).state.value

        /** Drops the cached store; the tests each read their own file. */
        @Synchronized
        internal fun resetForTest() {
            instance = null
        }

        /**
         * The list for the recommendation paths that have no Context at hand (the radio
         * behind a queue). Before any screen opened the store it is simply empty.
         */
        fun currentOrEmpty(): Blocklist = instance?.state?.value ?: Blocklist()
    }
}
