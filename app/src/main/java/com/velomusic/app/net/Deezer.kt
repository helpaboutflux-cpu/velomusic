package com.velomusic.app.net

import com.velomusic.app.data.HtmlText
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Deezer's public search (v2.15.5): an official catalogue that needs no key or login.
 *
 * It is the second catalogue behind YouTube Music when the iTunes store is not answering:
 * its rows carry the real artist, album, cover and running time, so a search stays a list
 * of released songs instead of dropping to uploaders' videos. Each row keeps its
 * "song artist" phrase as the match key, so a tap resolves a playable stream the same way
 * every other catalogue row does.
 */
object Deezer {

    private const val ENDPOINT = "https://api.deezer.com/search"

    suspend fun search(term: String, limit: Int = 25): List<Track> = withContext(Dispatchers.IO) {
        val q = term.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val url = "$ENDPOINT?q=" + java.net.URLEncoder.encode(q, "UTF-8") + "&limit=$limit"
        val json = runCatching {
            Http.get(
                url,
                mapOf("Accept" to "application/json"),
                Http.USER_AGENT
            ).use { resp -> if (!resp.isSuccessful) "" else resp.body?.string().orEmpty() }
        }.getOrDefault("")
        parse(json, limit)
    }

    /** Pure: the search answer's JSON in, the rows out. */
    fun parse(json: String, limit: Int = 25): List<Track> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Track>(limit)
        for (i in 0 until arr.length()) {
            if (out.size >= limit) break
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("id", 0L).takeIf { it > 0L } ?: continue
            val title = HtmlText.decode(o.optString("title")).trim()
            if (title.isBlank()) continue
            val artist = HtmlText.decode(o.optJSONObject("artist")?.optString("name").orEmpty()).trim()
            val albumObj = o.optJSONObject("album")
            val album = HtmlText.decode(albumObj?.optString("title").orEmpty()).takeIf { it.isNotBlank() }
            val cover = listOf("cover_xl", "cover_big", "cover")
                .firstNotNullOfOrNull { key -> albumObj?.optString(key)?.takeIf { it.isNotBlank() } }
            out.add(
                Track(
                    id = "deezer:$id",
                    title = title,
                    artist = artist.ifBlank { "Various Artists" },
                    album = album,
                    thumbnail = cover,
                    durationSec = o.optLong("duration", 0L),
                    kind = TrackKind.MUSIC,
                    explicit = o.optBoolean("explicit_lyrics", false),
                    match = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
                )
            )
        }
        return out
    }
}
