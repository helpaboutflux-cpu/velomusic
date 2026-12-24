package dev.lelonio.square.velo.net

import dev.lelonio.square.velo.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.abs

/**
 * Netease Cloud Music's public lyric endpoints.
 *
 * They answer from a Korean IP without a key, cover a lot of K-pop that LRCLIB does not,
 * and are the one free source besides YouTube captions that sometimes carries real
 * per-word timing (`yrc`). Only timing that the source actually printed is used: a line
 * file is shown as lines, never stretched into a guessed word sweep.
 */
object Netease {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Mobile Safari/537.36"

    data class Hit(val id: Long, val title: String, val artist: String, val durationMs: Long)

    /**
     * Per song, including "this song has no lyrics here": a map that must hold a null
     * answer is a synchronized HashMap - a ConcurrentHashMap refuses a null value with a
     * NullPointerException, which is what this cache used to throw for every song Netease
     * did not know.
     */
    private val cache = java.util.Collections.synchronizedMap(HashMap<String, Lyrics?>())

    suspend fun lyrics(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        val key = track.id + "|" + track.title
        if (cache.containsKey(key)) return@withContext cache[key]
        val result = runCatching { fetch(track) }.getOrNull()
        cache[key] = result
        result
    }

    private fun fetch(track: Track): Lyrics? {
        val candidates = LyricsRepository.candidates(track).take(3)
        for ((title, artist) in candidates) {
            val hit = searchHit(title, artist, track.durationSec, track.artist) ?: continue
            val body = lyricBody(hit.id) ?: continue
            val yrc = body.optJSONObject("yrc")?.optString("lyric").orEmpty()
            if (candidates.isNotEmpty()) {
                val words = parseYrc(yrc)
                if (words.count { it.words.size >= 2 } >= 4) {
                    return Lyrics(
                        lines = words,
                        source = "Netease",
                        synced = true,
                        confidence = 0.72f,
                        sourceDurationMs = hit.durationMs
                    )
                }
            }
            val lrc = body.optJSONObject("lrc")?.optString("lyric").orEmpty()
            val lines = Lrc.parse(lrc)
            if (lines.size >= 3) {
                return Lyrics(
                    lines = lines,
                    source = "Netease",
                    synced = true,
                    confidence = 0.62f,
                    sourceDurationMs = hit.durationMs
                )
            }
            val plain = body.optJSONObject("klyric")?.optString("lyric").orEmpty()
            if (plain.isNotBlank()) {
                val parsed = Lrc.plain(plain)
                if (parsed.size >= 3) return Lyrics(parsed, "Netease", false, plain)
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
        if (query.isBlank()) return null
        val url = "https://music.163.com/api/search/get?s=" + InnerTube.urlEncode(query) +
            "&type=1&limit=8&offset=0"
        val body = get(url) ?: return null
        val hits = parseSearch(body)
        if (hits.isEmpty()) return null
        val want = LyricsAlign.normalize(title)
        return hits
            // The exact song first: a same-named cover or a remix is not the recording
            // that is playing, and its timing would be wrong from the first line.
            .filter { hit ->
                val got = LyricsAlign.normalize(hit.title)
                got == want || got.startsWith(want) && got.length <= want.length + 6
            }
            // v2.15.7: the singer has to agree - a same-title hit by another artist (G-DRAGON's
            // HOME SWEET HOME for 빌런의 앨범's Home Sweet Home) is not this song's lyrics.
            .filter { hit ->
                LyricsRepository.lyricsMatches(
                    wantArtist.ifBlank { artist },
                    durationSec,
                    hit.artist,
                    hit.durationMs / 1000
                )
            }
            .minByOrNull { hit ->
                val drift = if (durationSec > 0 && hit.durationMs > 0) {
                    abs(hit.durationMs / 1000 - durationSec)
                } else 0L
                drift
            }
    }

    private fun lyricBody(songId: Long): JSONObject? {
        val url = "https://music.163.com/api/song/lyric?os=pc&id=$songId&lv=-1&kv=-1&tv=-1"
        return get(url)?.let { runCatching { JSONObject(it) }.getOrNull() }
    }

    private fun get(url: String): String? = runCatching {
        Http.get(
            url,
            mapOf(
                "Accept" to "application/json",
                "Referer" to "https://music.163.com/",
                "User-Agent" to UA
            ),
            userAgent = UA
        ).use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }.getOrNull()

    /** `result.songs[]` of the search answer. Pure for the tests. */
    fun parseSearch(text: String): List<Hit> {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val songs = root.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        val out = ArrayList<Hit>(songs.length())
        for (i in 0 until songs.length()) {
            val song = songs.optJSONObject(i) ?: continue
            val id = song.optLong("id", 0L)
            if (id <= 0L) continue
            val title = song.optString("name").trim()
            if (title.isEmpty()) continue
            val artists = song.optJSONArray("artists")
            val artist = buildString {
                if (artists != null) {
                    for (a in 0 until artists.length()) {
                        val name = artists.optJSONObject(a)?.optString("name").orEmpty()
                        if (name.isBlank()) continue
                        if (isNotEmpty()) append(", ")
                        append(name)
                    }
                }
            }
            out.add(Hit(id, title, artist, song.optLong("duration", 0L)))
        }
        return out
    }

    /**
     * `yrc` is `[lineStart,lineLength](wordStart,wordLength,0)word…` per line, all in
     * milliseconds from the start of the song. Every word time is the source's own.
     */
    fun parseYrc(text: String): List<LyricLine> {
        if (text.isBlank()) return emptyList()
        val lineHead = Regex("^\\[(\\d+),(\\d+)]")
        val wordTag = Regex("\\((\\d+),(\\d+),\\d+\\)")
        val lines = ArrayList<LyricLine>()
        for (raw in text.replace("\r\n", "\n").split('\n')) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val head = lineHead.find(line) ?: continue
            val start = head.groupValues[1].toLongOrNull() ?: continue
            val span = head.groupValues[2].toLongOrNull() ?: 0L
            val body = line.substring(head.range.last + 1)
            val marks = wordTag.findAll(body).toList()
            if (marks.isEmpty()) {
                val plain = body.trim()
                if (plain.isEmpty()) continue
                lines.add(LyricLine(start, start + span.coerceAtLeast(1200L), plain))
                continue
            }
            val words = ArrayList<LyricWord>(marks.size)
            for ((i, m) in marks.withIndex()) {
                val ws = m.groupValues[1].toLongOrNull() ?: continue
                val wl = m.groupValues[2].toLongOrNull() ?: 0L
                val textStart = m.range.last + 1
                val textEnd = marks.getOrNull(i + 1)?.range?.first ?: body.length
                val word = body.substring(textStart, textEnd)
                if (word.isEmpty()) continue
                words.add(LyricWord(word, ws, ws + wl.coerceAtLeast(60L)))
            }
            if (words.isEmpty()) continue
            val joined = words.joinToString("") { it.text }.trim()
            if (joined.isEmpty()) continue
            lines.add(
                LyricLine(
                    startMs = start,
                    endMs = maxOf(start + span, words.last().endMs),
                    text = joined,
                    words = words
                )
            )
        }
        return lines.sortedBy { it.startMs }
    }

    fun clear() = cache.clear()
}
