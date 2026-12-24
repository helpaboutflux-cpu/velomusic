package dev.lelonio.square.velo.net

import dev.lelonio.square.velo.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.abs

/**
 * QQ Music's public lyric endpoints (v2.0.2).
 *
 * Its search answers a Korean title with the released recording, and its lyric endpoint
 * returns the label's LRC for it without a key - which is why the Korean and Chinese
 * catalogues agree on this source. It is the one extra provider added in this release: the
 * endpoints were checked against the live service before they were wired in, and the search
 * answer is scored against the song's own length so a same-titled cover is not taken for
 * the recording.
 *
 * Like the other providers it is only asked for its own file: line timing is used as line
 * timing, and a miss is a miss.
 */
object QqMusic {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Mobile Safari/537.36"

    data class Hit(
        val mid: String,
        val title: String,
        val artist: String,
        val durationMs: Long
    )

    /** Per song, including a miss: a synchronized map because it has to hold null. */
    private val cache = java.util.Collections.synchronizedMap(HashMap<String, Lyrics?>())

    suspend fun lyrics(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        val key = "qq|" + track.id + "|" + track.title
        if (cache.containsKey(key)) return@withContext cache[key]
        val result = runCatching { fetch(track) }.getOrNull()
        cache[key] = result
        result
    }

    private fun fetch(track: Track): Lyrics? {
        for ((title, artist) in LyricsRepository.candidates(track).take(3)) {
            if (title.isBlank()) continue
            val hit = searchHit(title, artist, track.durationSec, track.artist) ?: continue
            val lrc = lyricText(hit.mid) ?: continue
            val lines = Lrc.parse(lrc)
            if (lines.size >= 3) {
                return Lyrics(
                    lines = lines,
                    source = "QQ Music",
                    synced = true,
                    confidence = 0.60f,
                    sourceDurationMs = hit.durationMs
                )
            }
        }
        return null
    }

    private fun searchHit(
        title: String,
        artist: String,
        durationSec: Long,
        wantArtist: String = artist
    ): Hit? {
        val query = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        val url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&n=8&p=1&w=" +
            InnerTube.urlEncode(query)
        val body = get(url) ?: return null
        val hits = parseSearch(body)
        if (hits.isEmpty()) return null
        val want = LyricsAlign.normalize(title)
        return hits
            .filter { hit ->
                val got = LyricsAlign.normalize(hit.title)
                got == want || (got.startsWith(want) && got.length <= want.length + 8) ||
                    (want.startsWith(got) && want.length <= got.length + 8)
            }
            // v2.15.7: another artist's song of the same title is not this song's lyrics.
            .filter { hit ->
                LyricsRepository.lyricsMatches(
                    wantArtist.ifBlank { artist },
                    durationSec,
                    hit.artist,
                    hit.durationMs / 1000
                )
            }
            .minByOrNull { hit ->
                if (durationSec > 0 && hit.durationMs > 0) abs(hit.durationMs / 1000 - durationSec) else 0L
            }
    }

    private fun lyricText(mid: String): String? {
        val url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=$mid" +
            "&format=json&nobase64=1&g_tk=5381"
        val body = get(url) ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        return root.optString("lyric").takeIf { it.isNotBlank() }
    }

    private fun get(url: String): String? = runCatching {
        Http.get(
            url,
            mapOf(
                "Accept" to "application/json",
                "Referer" to "https://y.qq.com/",
                "User-Agent" to UA
            ),
            userAgent = UA
        ).use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }.getOrNull()

    /** `data.song.list[]` of the search answer. Pure, so the shape is checked in a test. */
    fun parseSearch(text: String): List<Hit> {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val list = root.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("list")
            ?: return emptyList()
        val out = ArrayList<Hit>(list.length())
        for (i in 0 until list.length()) {
            val row = list.optJSONObject(i) ?: continue
            val mid = row.optString("songmid")
            val title = row.optString("songname")
            if (mid.isBlank() || title.isBlank()) continue
            val singers = row.optJSONArray("singer")
            val artist = if (singers == null) "" else (0 until singers.length())
                .mapNotNull { singers.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
                .joinToString(", ")
            // `interval` is the song's length in seconds.
            val durationMs = row.optLong("interval", 0L).let { if (it > 0) it * 1000 else 0L }
            out.add(Hit(mid, title, artist, durationMs))
        }
        return out
    }
}
