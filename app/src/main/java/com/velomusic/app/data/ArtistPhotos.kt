package com.velomusic.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The faces the home's artist row draws, kept by name.
 *
 * The row used to take whatever cover the artist's last played song happened to carry, so an
 * artist whose rows arrived without artwork (a chart row, a video, a local file) showed an
 * empty circle - and the next redraw, once another screen had resolved the artist, filled it
 * in. A name's official channel portrait is looked up once, remembered here for the session,
 * and the row falls back to it whenever the song has no cover. The same rectangle is what the
 * artist page itself uses, so the two screens show one face.
 */
object ArtistPhotos {

    private val _images = MutableStateFlow<Map<String, String>>(emptyMap())
    val images: StateFlow<Map<String, String>> = _images.asStateFlow()

    /** Names already asked about, answered or not, so a redraw does not ask again. */
    private val asked = java.util.Collections.synchronizedSet(HashSet<String>())

    fun key(name: String): String = name.trim().lowercase().replace(Regex("\\s+"), " ")

    fun get(name: String): String? = _images.value[key(name)]

    fun put(name: String, url: String?) {
        if (name.isBlank() || url.isNullOrBlank()) return
        _images.value = _images.value + (key(name) to url)
    }

    fun wasAsked(name: String): Boolean = key(name) in asked

    fun markAsked(name: String) {
        if (name.isNotBlank()) asked.add(key(name))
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

    fun resetForTest() {
        _images.value = emptyMap()
        asked.clear()
    }
}
