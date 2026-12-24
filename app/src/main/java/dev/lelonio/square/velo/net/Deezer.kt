package dev.lelonio.square.velo.net

import dev.lelonio.square.velo.data.HtmlText
import dev.lelonio.square.velo.data.Track
import dev.lelonio.square.velo.data.TrackKind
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

    // ------------------------------------------------------------------
    // v1.0.1: charts - /chart/{genre}/tracks and /chart/0/albums, no key
    // ------------------------------------------------------------------

    private suspend fun getJson(url: String): String = runCatching {
        Http.get(url, mapOf("Accept" to "application/json"), Http.USER_AGENT).use { resp ->
            if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
        }
    }.getOrDefault("")

    private val chartCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()
    private const val CHART_TTL_MS = 30L * 60 * 1000

    private suspend fun cachedJson(url: String): String {
        chartCache[url]?.let { (at, body) ->
            if (System.currentTimeMillis() - at < CHART_TTL_MS) return body
        }
        val body = getJson(url)
        if (body.isNotBlank()) chartCache[url] = System.currentTimeMillis() to body
        return body
    }

    /** The global top tracks, or one genre's (`116` Rap, `152` Rock, ...). */
    suspend fun chartTracks(genreId: Int = 0, limit: Int = 25): List<Track> =
        parse(cachedJson("https://api.deezer.com/chart/$genreId/tracks?limit=$limit"), limit)

    /** The same for albums, as cards. */
    suspend fun chartAlbums(genreId: Int = 0, limit: Int = 20): List<DeezerAlbum> =
        parseAlbums(cachedJson("https://api.deezer.com/chart/$genreId/albums?limit=$limit"), limit)

    /** Albums from a plain search, for a shelf a chart has none for (city pop, ...). */
    suspend fun searchAlbums(term: String, limit: Int = 12): List<DeezerAlbum> {
        val q = term.trim()
        if (q.isEmpty()) return emptyList()
        val url = "https://api.deezer.com/search/album?q=" + java.net.URLEncoder.encode(q, "UTF-8") + "&limit=$limit"
        return parseAlbums(cachedJson(url), limit)
    }

    /** One album card: its name, its artist and its cover. */
    data class DeezerAlbum(val id: Long, val title: String, val artist: String, val cover: String?)

    /** The `data[]` of a chart or search answer, as tracks. Pure. */
    fun parseAlbums(json: String, limit: Int = 20): List<DeezerAlbum> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<DeezerAlbum>(limit)
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            if (out.size >= limit) break
            val o = arr.optJSONObject(i) ?: continue
            val title = HtmlText.decode(o.optString("title")).trim()
            if (title.isEmpty()) continue
            val artist = HtmlText.decode(
                o.optJSONObject("artist")?.optString("name").orEmpty().ifBlank { o.optString("artist_name") }
            ).trim()
            if (!seen.add(title.lowercase() + "|" + artist.lowercase())) continue
            val cover = listOf("cover_xl", "cover_big", "cover_medium", "cover")
                .firstNotNullOfOrNull { key -> o.optString(key).takeIf { it.isNotBlank() } }
            out.add(DeezerAlbum(o.optLong("id", 0L), title, artist.ifBlank { "Various Artists" }, cover))
        }
        return out
    }

    // ------------------------------------------------------------------
    // v2.15.12: related artists (/artist/{id}/related) - free, no key
    // ------------------------------------------------------------------

    /** An artist Deezer names as related to this one. */
    data class RelatedArtist(val name: String, val image: String?)

    private const val SEARCH_ARTIST = "https://api.deezer.com/search/artist"
    private const val ARTIST = "https://api.deezer.com/artist"

    private fun norm(value: String): String =
        value.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")

    /** The Deezer artist id of [name] in the search answer, or null when none is really this act. */
    fun parseArtistId(json: String, name: String): Long? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val arr = root.optJSONArray("data") ?: return null
        val wanted = norm(name)
        if (wanted.isEmpty()) return null
        var fallback: Long? = null
        var first: Long? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("id", 0L).takeIf { it > 0L } ?: continue
            if (first == null) first = id
            val rawName = HtmlText.decode(o.optString("name")).trim()
            val got = norm(rawName)
            if (got.isEmpty()) continue
            if (got == wanted) return id
            // The Korean spelling of an artist Deezer lists in English (릴타치 → Lil tachi,
            // 뉴진스 → NewJeans) is the same act.
            if (dev.lelonio.square.velo.data.ArtistAliases.same(name, rawName) ||
                dev.lelonio.square.velo.net.OfficialAudio.sameArtist(name, rawName)
            ) return id
            if (fallback == null && (got.contains(wanted) || wanted.contains(got))) fallback = id
        }
        // One answer for the name is the artist (Deezer answers '릴타치' with one row: Lil tachi).
        return fallback ?: if (arr.length() == 1) first else null
    }

    /** The related artists of the `artist/{id}/related` answer. Pure. */
    fun parseRelated(json: String, limit: Int = 8): List<RelatedArtist> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<RelatedArtist>(limit)
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            if (out.size >= limit) break
            val o = arr.optJSONObject(i) ?: continue
            val name = HtmlText.decode(o.optString("name")).trim()
            if (name.isEmpty() || !seen.add(norm(name))) continue
            val image = listOf("picture_xl", "picture_big", "picture_medium")
                .firstNotNullOfOrNull { key -> o.optString(key).takeIf { it.isNotBlank() } }
            out.add(RelatedArtist(name, image))
        }
        return out
    }

    /**
     * The artists Deezer says belong beside [name] (v2.15.12).
     *
     * The artist page's "비슷한 아티스트" shelf used to fill itself from the listener's own
     * library when YouTube Music's related list was empty, which put unrelated acts (a
     * vtuber next to a rapper) under the label "함께 듣는 아티스트". This is a real list from
     * the artist's own neighbour graph instead; an empty answer means the shelf stays hidden.
     */
    /** The artist's own picture in a `/search/artist` answer, matched by name. Pure. */
    fun parseArtistPhoto(json: String, name: String): String? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val arr = root.optJSONArray("data") ?: return null
        val wanted = norm(name)
        if (wanted.isEmpty()) return null
        var fallback: String? = null
        var first: String? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val picture = listOf("picture_xl", "picture_big", "picture_medium", "picture")
                .firstNotNullOfOrNull { key -> o.optString(key).takeIf { it.isNotBlank() } }
            if (first == null) first = picture
            val rawName = HtmlText.decode(o.optString("name")).trim()
            val got = norm(rawName)
            if (got.isEmpty()) continue
            if (got == wanted) return picture
            if (dev.lelonio.square.velo.data.ArtistAliases.same(name, rawName) ||
                dev.lelonio.square.velo.net.OfficialAudio.sameArtist(name, rawName)
            ) return picture
            if (fallback == null && (got.contains(wanted) || wanted.contains(got))) fallback = picture
        }
        return fallback ?: if (arr.length() == 1) first else null
    }

    /** The artist's picture for the artist page; null when Deezer has none. */
    suspend fun artistPhoto(name: String): String? = withContext(Dispatchers.IO) {
        val q = name.trim()
        if (q.length < 2) return@withContext null
        val json = runCatching {
            Http.get(
                "$SEARCH_ARTIST?q=" + java.net.URLEncoder.encode(q, "UTF-8") + "&limit=5",
                mapOf("Accept" to "application/json"),
                Http.USER_AGENT,
            ).use { resp -> if (!resp.isSuccessful) "" else resp.body?.string().orEmpty() }
        }.getOrDefault("")
        parseArtistPhoto(json, q)
    }

    suspend fun relatedArtists(name: String, limit: Int = 8): List<RelatedArtist> = withContext(Dispatchers.IO) {
        val q = name.trim()
        if (q.length < 2) return@withContext emptyList()
        val headers = mapOf("Accept" to "application/json")
        fun getOrEmpty(url: String): String = runCatching {
            Http.get(url, headers, Http.USER_AGENT).use { resp -> if (!resp.isSuccessful) "" else resp.body?.string().orEmpty() }
        }.getOrDefault("")
        val search = getOrEmpty("$SEARCH_ARTIST?q=" + java.net.URLEncoder.encode(q, "UTF-8") + "&limit=5")
        val id = parseArtistId(search, q) ?: return@withContext emptyList()
        val related = getOrEmpty("$ARTIST/$id/related?limit=" + limit.coerceIn(1, 25))
        parseRelated(related, limit)
    }
}
