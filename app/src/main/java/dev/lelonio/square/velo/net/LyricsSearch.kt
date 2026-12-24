package dev.lelonio.square.velo.net

import dev.lelonio.square.velo.data.Track
import dev.lelonio.square.velo.util.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** One song found by a line of its lyrics. */
data class LyricHit(
    val title: String,
    val artist: String,
    /** The line the query matched, with a little of the line before it. */
    val excerpt: String,
    val thumbnail: String?,
    /** The song as it is played in the app (a YouTube id). */
    val track: Track,
    val source: String
)

/**
 * Searching the words themselves.
 *
 * Two paths run together: LRCLIB's database is searched for the phrase and every candidate
 * it returns is checked to actually contain the line (its search also matches titles), and
 * YouTube is searched for the phrase, which finds lyric videos and lyric pages. The row the
 * listener taps is a real song: its title and artist come from the database, and its
 * playable id from a YouTube match of "title artist".
 */
object LyricsSearch {

    private const val UA = "VeloMusic/1.6.0 (personal Android app)"

    suspend fun search(query: String, limit: Int = 20): List<LyricHit> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()
        val phrase = normalize(q)

        val fromDb = runCatchingCancellable { fromLrclib(phrase, q, limit) }.getOrDefault(emptyList())
        val fromYt = runCatchingCancellable {
            YouTubeSource.search("$q 가사", YouTubeSource.Filter.VIDEOS).videos.take(8).map { video ->
                LyricHit(
                    title = video.title,
                    artist = video.artist,
                    excerpt = "",
                    thumbnail = video.thumbnail,
                    track = video,
                    source = "YouTube"
                )
            }
        }.getOrDefault(emptyList())

        (fromDb + fromYt)
            .distinctBy { it.title.lowercase() + "|" + it.artist.lowercase() }
            .take(limit)
    }

    private suspend fun fromLrclib(phrase: String, raw: String, limit: Int): List<LyricHit> =
        coroutineScope {
            val arr = runCatching {
                Http.get(
                    "https://lrclib.net/api/search?q=" + InnerTube.urlEncode(raw),
                    mapOf("Accept" to "application/json", "User-Agent" to UA)
                ).use { resp ->
                    if (!resp.isSuccessful) JSONArray() else JSONArray(resp.body?.string().orEmpty())
                }
            }.getOrDefault(JSONArray())

            val candidates = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .filter { it.optString("trackName").isNotBlank() }
                .take(6)

            val checked = candidates.map { o ->
                async {
                    val synced = o.optString("syncedLyrics")
                    val plain = o.optString("plainLyrics")
                    val body = if (synced.isNotBlank()) synced else plain
                    if (body.isBlank()) return@async null
                    if (!normalize(body).contains(phrase)) return@async null
                    val line = excerpt(body, phrase)
                    val title = o.optString("trackName")
                    val artist = o.optString("artistName")
                    val track = playableTrack(title, artist) ?: return@async null
                    LyricHit(
                        title = title,
                        artist = artist,
                        excerpt = line,
                        thumbnail = track.thumbnail,
                        track = track,
                        source = "LRCLIB"
                    )
                }
            }.awaitAll().filterNotNull()
            checked.take(limit)
        }

    /** "title artist" on YouTube, narrowed to the first result that really plays. */
    private suspend fun playableTrack(title: String, artist: String): Track? {
        val q = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        val rows = runCatchingCancellable {
            YouTubeSource.search(q, YouTubeSource.Filter.VIDEOS).videos
        }.getOrDefault(emptyList())
        return rows.firstOrNull { it.id.length == 11 }
            ?: InnerTube.musicSearch(q).firstOrNull()
    }

    private fun excerpt(body: String, phrase: String): String {
        val lines = body.split('\n').filter { it.isNotBlank() && !it.trim().startsWith("[") }
        val found = lines.indexOfFirst { normalize(it).contains(phrase) }
        if (found < 0) return lines.take(2).joinToString(" / ").take(120)
        val from = (found - 1).coerceAtLeast(0)
        return lines.subList(from, (found + 2).coerceAtMost(lines.size))
            .joinToString(" / ")
            .take(140)
    }

    /** Lower case, no spaces or punctuation: a line typed from memory still matches. */
    fun normalize(text: String): String =
        text.lowercase().replace(Regex("[^0-9a-z가-힣ぁ-んァ-ン一-龥]"), "")
}
