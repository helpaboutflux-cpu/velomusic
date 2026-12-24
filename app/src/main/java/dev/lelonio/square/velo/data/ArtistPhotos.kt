package dev.lelonio.square.velo.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * The faces the home's artist row draws, kept by name.
 *
 * The row used to take whatever cover the artist's last played song happened to carry, so an
 * artist whose rows arrived without artwork (a chart row, a video, a local file) showed an
 * empty circle - and the next redraw, once another screen had resolved the artist, filled it
 * in. A name's official channel portrait is looked up once, remembered here for the session,
 * and the row falls back to it whenever the song has no cover. The same rectangle is what the
 * artist page itself uses, so the two screens show one face.
 *
 * v2.14.9: the answers are also written to the app's preferences. They used to live only in
 * memory, so every cold launch asked YouTube for the channel of up to ten artists again - ten
 * sequential searches, each allowed seven seconds - while the home was on screen. A face that
 * was found once now stays found until it is pushed out by newer ones.
 */
object ArtistPhotos {

    private const val PREFS = "velo_artist_photos"
    private const val KEY_IMAGES = "images"
    private const val KEY_ASKED = "asked"
    private const val MAX_IMAGES = 200

    private val whitespace = Regex("\\s+")

    private val _images = MutableStateFlow<Map<String, String>>(emptyMap())
    val images: StateFlow<Map<String, String>> = _images.asStateFlow()

    /** Names already asked about, answered or not, so a redraw does not ask again. */
    private val asked = java.util.Collections.synchronizedSet(HashSet<String>())

    @Volatile
    private var prefs: android.content.SharedPreferences? = null

    /**
     * Reads the remembered answers once per process and keeps the preferences for writing.
     * Called from a background lane (start-up thread, photo lookup); idempotent.
     */
    fun attach(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val p = runCatching {
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            }.getOrNull() ?: return
            prefs = p
            runCatching { readStored(p) }
        }
    }

    private fun readStored(p: android.content.SharedPreferences) {
        val stored = HashMap<String, String>()
        p.getString(KEY_IMAGES, null)?.let { text ->
            val o = JSONObject(text)
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = o.optString(k)
                if (k.isNotBlank() && v.isNotBlank()) stored[k] = v
            }
        }
        if (stored.isNotEmpty()) {
            _images.value = stored + _images.value
        }
        p.getStringSet(KEY_ASKED, null)?.let { names ->
            asked.addAll(names)
        }
    }

    /** For the unit tests: forget the memory answers and read the stored ones again. */
    internal fun reloadForTest() {
        _images.value = emptyMap()
        asked.clear()
        prefs?.let { p -> runCatching { readStored(p) } }
    }

    fun key(name: String): String = name.trim().lowercase().replace(whitespace, " ")

    fun get(name: String): String? = _images.value[key(name)]

    fun put(name: String, url: String?) {
        if (name.isBlank() || url.isNullOrBlank()) return
        val next = _images.value + (key(name) to url)
        _images.value = if (next.size > MAX_IMAGES) bounded(next, MAX_IMAGES) else next
        persistImages()
    }

    fun wasAsked(name: String): Boolean = key(name) in asked

    fun markAsked(name: String) {
        if (name.isBlank()) return
        if (!asked.add(key(name))) return
        persistAsked()
    }

    /** A name that was asked about and found nothing: tried again on a later launch. */
    fun forgetAsked(name: String) {
        if (name.isBlank()) return
        if (!asked.remove(key(name))) return
        persistAsked()
    }

    /** A name's portrait, or its last cover; artist rows use both in that order. */
    fun portraitOr(name: String, cover: String?): String? {
        val known = get(name)
        return when {
            known.isNullOrBlank() -> cover
            // A channel avatar is the face; keep it sharp for an 84dp circle.
            else -> known
        }
    }

    private fun bounded(map: Map<String, String>, limit: Int): Map<String, String> {
        val keep = LinkedHashMap<String, String>(limit)
        val drop = map.size - limit
        var i = 0
        map.forEach { (k, v) ->
            if (i >= drop) keep[k] = v
            i++
        }
        return keep
    }

    private fun persistImages() {
        val p = prefs ?: return
        runCatching {
            val o = JSONObject()
            _images.value.forEach { (k, v) -> o.put(k, v) }
            p.edit().putString(KEY_IMAGES, o.toString()).apply()
        }
    }

    private fun persistAsked() {
        val p = prefs ?: return
        runCatching {
            val copy = synchronized(asked) { HashSet(asked) }
            p.edit().putStringSet(KEY_ASKED, copy).apply()
        }
    }

    fun resetForTest() {
        _images.value = emptyMap()
        asked.clear()
        prefs?.edit()?.clear()?.apply()
    }

    /** For the unit tests: forget only the in-memory answers, keeping what was attached. */
    internal fun resetMemoryForTest() {
        _images.value = emptyMap()
        asked.clear()
    }
}
