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

    // ---- v1.1.10: real related artists (Deezer /artist/{id}/related) ----

    private const val API = "https://api.deezer.com"

    /** One related artist as Deezer answers it: name and a square image. */
    data class Related(val name: String, val image: String?)

    /**
     * Deezer's own related artists of [name].
     *
     * The 비슷한 아티스트 shelf used to fall back to the listener's own favourites and recent
     * listens (아야츠노 유니·아일릿·이오몽 on 릴타치's page), which are not neighbours of this
     * artist at all. This is evidence from the catalogue: Deezer's `/artist/{id}/related`.
     * The artist's Korean name is also tried as English and romanised queries (릴타치 →
     * riltachi), since the search only reads Latin names for most K-pop/rap artists.
     */
    suspend fun relatedArtists(name: String, limit: Int = 8): List<Related> = withContext(Dispatchers.IO) {
        val id = artistId(name) ?: return@withContext emptyList()
        val url = "$API/artist/$id/related?limit=$limit"
        val body = runCatching {
            Http.get(url, mapOf("Accept" to "application/json"), Http.USER_AGENT)
                .use { resp -> if (resp.isSuccessful) resp.body?.string().orEmpty() else "" }
        }.getOrDefault("")
        parseRelated(body, limit)
    }

    /** The names tried for a Deezer artist search: the name, table aliases, split parts, romanised. */
    fun artistQueries(name: String): List<String> {
        val q = name.trim()
        if (q.length < 2) return emptyList()
        val out = LinkedHashSet<String>()
        fun add(value: String) {
            val v = value.trim()
            if (v.length >= 2) out.add(v)
        }
        add(q)
        com.velomusic.app.data.ArtistAliases.forms(q).forEach { add(it) }
        val parts = q.split('&', ',', ';', '/').map { it.trim() }.filter { it.length >= 2 }
        parts.forEach { part ->
            add(part)
            com.velomusic.app.data.ArtistAliases.forms(part).forEach { add(it) }
            val roman = OfficialAudio.romanize(part).lowercase().filter { it.isLetterOrDigit() }
            if (roman.length >= 3) add(roman)
        }
        val wholeRoman = OfficialAudio.romanize(q).lowercase().filter { it.isLetterOrDigit() }
        if (wholeRoman.length >= 3) add(wholeRoman)
        return out.toList().take(6)
    }

    private fun compact(value: String): String =
        OfficialAudio.romanize(value.lowercase()).filter { it.isLetterOrDigit() }

    private fun closeEnough(query: String, found: String): Boolean {
        if (com.velomusic.app.net.ArtistNames.matches(query, found)) return true
        val a = compact(query)
        val b = compact(found)
        if (a.length < 3 || b.length < 3) return false
        if (a == b || a.contains(b) || b.contains(a)) return true
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        return editDistance(a, b) <= 1
    }

    private fun editDistance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    /** Deezer's numeric id for [name], from the first search answer whose name really matches. */
    suspend fun artistId(name: String): Long? = withContext(Dispatchers.IO) {
        for (query in artistQueries(name)) {
            val url = "$API/search/artist?q=" + java.net.URLEncoder.encode(query, "UTF-8") + "&limit=5"
            val body = runCatching {
                Http.get(url, mapOf("Accept" to "application/json"), Http.USER_AGENT)
                    .use { resp -> if (resp.isSuccessful) resp.body?.string().orEmpty() else "" }
            }.getOrDefault("")
            val id = parseArtistId(body) { found -> closeEnough(query, found) || closeEnough(name, found) }
            if (id != null) return@withContext id
        }
        null
    }

    /** Pure: the first artist in a `/search/artist` answer accepted by [accept]. */
    fun parseArtistId(json: String, accept: (String) -> Boolean): Long? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val arr = root.optJSONArray("data") ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("id", 0L)
            val found = HtmlText.decode(o.optString("name")).trim()
            if (id > 0L && found.isNotEmpty() && accept(found)) return id
        }
        return null
    }

    /** Pure: `/artist/{id}/related` JSON in, the related artists out. */
    fun parseRelated(json: String, limit: Int = 8): List<Related> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Related>(limit)
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            if (out.size >= limit) break
            val o = arr.optJSONObject(i) ?: continue
            val name = HtmlText.decode(o.optString("name")).trim()
            if (name.length < 2) continue
            val key = name.lowercase()
            if (!seen.add(key)) continue
            val img = listOf("picture_medium", "picture_big", "picture").firstNotNullOfOrNull { k ->
                o.optString(k).takeIf { it.isNotBlank() }
            }
            out.add(Related(name, img))
        }
        return out
    }
}
