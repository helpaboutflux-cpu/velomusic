package dev.lelonio.square.velo.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Home-shelf exposure tracking (v2.15.13).
 *
 * A recommendation shelf that keeps offering the same song and is never chosen is telling
 * the listener something too: the song is not tempting today. Every time a recommendation
 * shelf (빠르게 선택, Daylist, 새로 들어보기) is drawn the songs it showed get one exposure;
 * pressing the song (it starts playing) removes its record. A song shown
 * [Impressions.IGNORE_AFTER] times without ever being chosen loses a little weight in the
 * ranking ([Impressions.penalty]) and moves down the shelf.
 *
 * Everything stays on the device: a small preferences file, written after the shelf has
 * settled (debounced), capped at the [Impressions.MAX_SONGS] most recently shown songs and
 * forgetting anything not shown for [Impressions.STALE_DAYS] days. No server is called.
 *
 * The arithmetic is pure ([Impressions]), so the rule can be checked without a phone.
 */
data class ExposureRecord(
    /** How many times a recommendation shelf has shown the song since it was last played. */
    val shown: Int = 0,
    /** When it was last shown, used for the debounce and the LRU cap. */
    val lastShownAt: Long = 0L
)

data class ExposureState(
    /** Song key (video id, or the normalised title when there is no id) -> record. */
    val songs: Map<String, ExposureRecord> = emptyMap()
) {
    fun record(track: Track): ExposureRecord? = songs[Impressions.keyOf(track)]

    /** How many times the song was shown on a shelf without being chosen. */
    fun shown(track: Track): Int = record(track)?.shown ?: 0

    /** True when the song has been shown [Impressions.IGNORE_AFTER] times and never chosen. */
    fun ignored(track: Track): Boolean = shown(track) >= Impressions.IGNORE_AFTER

    /** The ignored songs with their shown counts, the shape [Satisfaction.compute] reads. */
    fun ignoredCounts(): Map<String, Int> =
        songs.mapNotNull { (key, record) ->
            if (record.shown >= Impressions.IGNORE_AFTER) key to record.shown else null
        }.toMap()

    fun toJson(): JSONObject = JSONObject().apply {
        put("v", 1)
        val out = JSONObject()
        songs.forEach { (key, record) ->
            out.put(key, JSONObject().apply {
                put("n", record.shown)
                put("at", record.lastShownAt)
            })
        }
        put("songs", out)
    }

    companion object {
        fun fromJson(o: JSONObject?): ExposureState {
            if (o == null) return ExposureState()
            val obj = o.optJSONObject("songs") ?: return ExposureState()
            val out = HashMap<String, ExposureRecord>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val row = obj.optJSONObject(key) ?: continue
                val shown = row.optInt("n", 0)
                if (shown > 0) out[key] = ExposureRecord(shown = shown, lastShownAt = row.optLong("at", 0L))
            }
            return ExposureState(out)
        }
    }
}

object Impressions {

    private const val DAY_MS = 86_400_000L

    /** Shown this many times on a shelf without a click: the song starts to sink. */
    const val IGNORE_AFTER = 5

    /** The exposure record holds at most this many songs, the most recently shown kept (LRU). */
    const val MAX_SONGS = 250

    /** An exposure not renewed for this many days is forgotten: a month-old shelf draw is no signal. */
    const val STALE_DAYS = 14

    /**
     * The same song on the same shelf re-drawn inside this window (a stage publish, a
     * recomposition, a quick relaunch) is one exposure, not two.
     */
    const val SHOW_DEBOUNCE_MS = 10 * 60_000L

    /** Light demotion of an ignored song: 0.4 at five shows, +0.15 a show, at most 1.5. */
    const val PENALTY_BASE = 0.4
    const val PENALTY_PER_EXTRA = 0.15
    const val PENALTY_MAX = 1.5

    fun keyOf(track: Track): String =
        if (track.id.isNotBlank()) track.id else TasteProfile.normalize(track.title)

    /** How much score an ignored song loses; 0 below [IGNORE_AFTER] shows. */
    fun penalty(shown: Int): Double {
        if (shown < IGNORE_AFTER) return 0.0
        val extra = shown - IGNORE_AFTER
        return (PENALTY_BASE + PENALTY_PER_EXTRA * extra).coerceAtMost(PENALTY_MAX)
    }

    /**
     * Counts one shelf draw for every song in [tracks]. A song already shown inside the
     * debounce window is left as it is. The result is pruned to the LRU cap and the stale
     * window, so the record can never grow without bound.
     */
    fun recordShown(
        state: ExposureState,
        tracks: List<Track>,
        now: Long = System.currentTimeMillis()
    ): ExposureState {
        if (tracks.isEmpty()) return state
        val next = HashMap<String, ExposureRecord>(state.songs)
        var changed = false
        for (track in tracks) {
            val key = keyOf(track)
            if (key.isBlank()) continue
            val old = next[key]
            if (old != null && now - old.lastShownAt in 0 until SHOW_DEBOUNCE_MS) continue
            next[key] = ExposureRecord(shown = (old?.shown ?: 0) + 1, lastShownAt = now)
            changed = true
        }
        if (!changed) return state
        return prune(ExposureState(next), now)
    }

    /** A song was chosen (started playing): its ignored record is cleared at once. */
    fun recordClick(state: ExposureState, track: Track): ExposureState {
        val key = keyOf(track)
        if (key.isBlank() || !state.songs.containsKey(key)) return state
        return ExposureState(state.songs - key)
    }

    /** Drops stale exposures and keeps only the [MAX_SONGS] most recently shown (LRU). */
    fun prune(state: ExposureState, now: Long = System.currentTimeMillis()): ExposureState {
        val fresh = state.songs.filterValues { now - it.lastShownAt <= STALE_DAYS * DAY_MS }
        if (fresh.size <= MAX_SONGS) return ExposureState(fresh)
        val kept = fresh.entries
            .sortedByDescending { it.value.lastShownAt }
            .take(MAX_SONGS)
            .associate { it.key to it.value }
        return ExposureState(kept)
    }
}

/**
 * Keeps the [ExposureState] on the device, one small preferences file per profile.
 *
 * In memory the state is always current, so the ranking sees a shelf draw or a click at
 * once; the file is written at most once per burst ([SAVE_DEBOUNCE_MS]) on the IO lane, so
 * drawing the home page never waits on the disk. No network call is ever made.
 */
object ImpressionStore {

    private const val PREF_FILE = "velo_impressions"
    private const val KEY = "list"
    private const val SAVE_DEBOUNCE_MS = 1_200L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var app: Context? = null
    @Volatile private var profileId: String = Profiles.DEFAULT_ID
    @Volatile private var prefs: SharedPreferences? = null
    private var saveJob: Job? = null

    private val _state = MutableStateFlow(ExposureState())
    val state: StateFlow<ExposureState> = _state.asStateFlow()

    fun get(context: Context): ImpressionStore {
        if (app == null) synchronized(this) {
            if (app == null) {
                val a = context.applicationContext
                app = a
                profileId = Profiles.normalize(
                    runCatching { ProfileStore.get(a).activeId.value }.getOrDefault(Profiles.DEFAULT_ID)
                )
                prefs = a.getSharedPreferences(Profiles.impressionsPrefsName(profileId), Context.MODE_PRIVATE)
                _state.value = read()
            }
        }
        return this
    }

    private fun read(): ExposureState = runCatching {
        ExposureState.fromJson(JSONObject(prefs?.getString(KEY, "{}").orEmpty()))
    }.getOrDefault(ExposureState())

    /** Switches to another profile's exposure record (v2.15.0 multi-profile). */
    fun useProfile(id: String) {
        val a = app ?: return
        val target = Profiles.normalize(id)
        if (target == profileId) return
        profileId = target
        prefs = a.getSharedPreferences(Profiles.impressionsPrefsName(target), Context.MODE_PRIVATE)
        _state.value = read()
        scope.launch { runCatching { SatisfactionCenter.recompute() } }
    }

    /** One home-shelf draw: the songs the recommendation shelves showed. */
    fun recordShown(context: Context, tracks: List<Track>, now: Long = System.currentTimeMillis()) {
        get(context)
        val next = Impressions.recordShown(_state.value, tracks, now)
        if (next === _state.value) return
        _state.value = next
        scheduleSave()
    }

    /** A song was chosen: clear its ignored record. */
    fun recordClick(context: Context?, track: Track) {
        if (context == null) return
        get(context)
        val next = Impressions.recordClick(_state.value, track)
        if (next == _state.value) return
        _state.value = next
        scheduleSave()
    }

    fun ignoredCounts(): Map<String, Int> = _state.value.ignoredCounts()

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            runCatching { SatisfactionCenter.recompute() }
            delay(SAVE_DEBOUNCE_MS)
            val p = prefs ?: return@launch
            val json = runCatching { _state.value.toJson().toString() }.getOrNull() ?: return@launch
            runCatching { p.edit().putString(KEY, json).apply() }
        }
    }
}
