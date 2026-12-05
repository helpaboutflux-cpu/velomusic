package com.velomusic.app.net

import com.velomusic.app.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * More free lyric sources, each checked against its real endpoint before it was added.
 *
 *  - **Kugou (酷狗)** answers Korean, Chinese and Western songs with a real LRC file,
 *    timestamps included, without a key. It is the most reliable extra source for K-pop:
 *    its catalogue carries the official lyric file of the Korean release.
 *  - **lyrics.ovh** is a small public API with plain (untimed) lyrics, strongest on
 *    Western pop. It answers 404 for most Korean releases, which is a normal miss, not a
 *    failure: the other sources cover those.
 *
 * Both are asked in parallel with LRCLIB and Netease; whichever has the words first is
 * shown, and a timed answer always wins over an untimed one.
 */
object LyricsSources {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Mobile Safari/537.36"

    private val cache = ConcurrentHashMap<String, Lyrics?>()

    data class KugouHit(
        val id: String,
        val accessKey: String,
        val title: String,
        val artist: String,
        val durationMs: Long,
        val official: Boolean
    )

    private data class KugouSong(val hash: String, val durationMs: Long)

    // ------------------------------------------------------------------
    // Kugou
    // ------------------------------------------------------------------

    suspend fun kugou(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        val key = "kg|" + track.id + "|" + track.title
        if (cache.containsKey(key)) return@withContext cache[key]
        val result = runCatching { kugouFetch(track) }.getOrNull()
        cache[key] = result
        result
    }

    private fun kugouFetch(track: Track): Lyrics? {
        val candidates = LyricsRepository.candidates(track).take(3)
        val want = LyricsAlign.normalize(track.title)
        for ((title, artist) in candidates) {
            if (title.isBlank()) continue
            val query = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
            val songs = kugouSearch(query)
            for (song in songs.take(4)) {
                if (song.hash.isBlank()) continue
                val lyricHit = kugouLyricCandidates(query, song, want, track.durationSec) ?: continue
                val text = kugouDownload(lyricHit) ?: continue
                val lines = Lrc.parse(text)
                if (lines.size >= 3) {
                    return Lyrics(
                        lines = lines,
                        source = "Kugou",
                        synced = true,
                        confidence = if (lyricHit.official) 0.68f else 0.55f,
                        sourceDurationMs = lyricHit.durationMs
                    )
                }
            }
        }
        return null
    }

    private fun kugouSearch(query: String): List<KugouSong> {
        return try {
            val url = "http://mobilecdn.kugou.com/api/v3/search/song?format=json" +
                "&keyword=" + URLEncoder.encode(query, "UTF-8") + "&page=1&pagesize=5"
            val text = Http.get(url, mapOf("Accept" to "application/json"), userAgent = UA).use { resp ->
                if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
            }
            parseSearch(text).map { KugouSong(it.id, it.durationMs) }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    /** `data.info[]` of the public search endpoint. Pure for the tests. */
    fun parseSearch(text: String): List<KugouHit> {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val info = root.optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        val out = ArrayList<KugouHit>(info.length())
        for (i in 0 until info.length()) {
            val o = info.optJSONObject(i) ?: continue
            val hash = o.optString("hash")
            if (hash.length < 8) continue
            out.add(
                KugouHit(
                    id = hash,
                    accessKey = "",
                    title = o.optString("songname"),
                    artist = o.optString("singername"),
                    durationMs = o.optLong("duration") * 1000L,
                    official = false
                )
            )
        }
        return out
    }

    /** Picks the lyric file whose title and length match the song that is playing. */
    fun pickCandidate(text: String, wantTitle: String, wantSec: Long): KugouHit? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val arr: JSONArray = root.optJSONArray("candidates") ?: return null
        var best: KugouHit? = null
        var bestScore = -1.0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val key = o.optString("accesskey")
            if (id.isBlank() || key.isBlank()) continue
            val title = o.optString("song")
            val got = LyricsAlign.normalize(title)
            val match = when {
                got.isEmpty() || wantTitle.isEmpty() -> 0.0
                got == wantTitle -> 10.0
                got.startsWith(wantTitle) || wantTitle.startsWith(got) -> 7.0
                got.contains(wantTitle) || wantTitle.contains(got) -> 5.0
                else -> 0.0
            }
            if (match <= 0.0) continue
            val duration = o.optLong("duration")
            val drift = if (wantSec > 0 && duration > 0) abs(duration / 1000 - wantSec) else 0L
            if (wantSec > 0 && duration > 0 && drift > 40) continue
            val official = o.optInt("krctype", 0) in 1..2
            val score = match + (if (official) 4.0 else 0.0) - drift / 20.0
            if (score > bestScore) {
                bestScore = score
                best = KugouHit(
                    id = id,
                    accessKey = key,
                    title = title,
                    artist = o.optString("singer"),
                    durationMs = duration,
                    official = official
                )
            }
        }
        return best
    }

    private fun kugouLyricCandidates(
        query: String,
        song: KugouSong,
        wantTitle: String,
        wantSec: Long
    ): KugouHit? {
        return try {
            val url = "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi" +
                "&keyword=" + URLEncoder.encode(query, "UTF-8") +
                "&duration=" + (if (wantSec > 0) wantSec else song.durationMs / 1000) +
                "&hash=" + song.hash
            val text = Http.get(url, mapOf("Accept" to "application/json"), userAgent = UA).use { resp ->
                if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
            }
            pickCandidate(text, wantTitle, wantSec)
        } catch (t: Throwable) {
            null
        }
    }

    private fun kugouDownload(hit: KugouHit): String? {
        return try {
            val url = "https://lyrics.kugou.com/download?ver=1&client=pc" +
                "&id=" + hit.id + "&accesskey=" + hit.accessKey + "&fmt=lrc&charset=utf8"
            val text = Http.get(url, mapOf("Accept" to "application/json"), userAgent = UA).use { resp ->
                if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
            }
            decodeDownload(text)
        } catch (t: Throwable) {
            null
        }
    }

    /** The download endpoint answers `content` as base64 of the LRC text. */
    fun decodeDownload(text: String): String? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val content = root.optString("content")
        if (content.isBlank()) return null
        return runCatching {
            String(java.util.Base64.getDecoder().decode(content), Charsets.UTF_8)
        }.getOrNull()?.takeIf { it.contains("[") }
    }

    // ------------------------------------------------------------------
    // lyrics.ovh
    // ------------------------------------------------------------------

    suspend fun ovh(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        val key = "ovh|" + track.id + "|" + track.title
        if (cache.containsKey(key)) return@withContext cache[key]
        val result = runCatching { ovhFetch(track) }.getOrNull()
        cache[key] = result
        result
    }

    private fun ovhFetch(track: Track): Lyrics? {
        val artist = LyricsRepository.cleanTitle(track.artist).trim()
        val title = LyricsRepository.cleanTitle(track.title).trim()
        if (artist.isBlank() || title.isBlank()) return null
        return try {
            val url = "https://api.lyrics.ovh/v1/" +
                URLEncoder.encode(artist, "UTF-8") + "/" + URLEncoder.encode(title, "UTF-8")
            val text = Http.get(url, mapOf("Accept" to "application/json"), userAgent = UA).use { resp ->
                if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
            }
            val body = parse(text) ?: return null
            val lines = Lrc.plain(body)
            if (lines.size < 3) null else Lyrics(lines, "lyrics.ovh", false, body)
        } catch (t: Throwable) {
            null
        }
    }

    /** `{"lyrics": "..."}` of lyrics.ovh. Pure for the tests. */
    fun parse(text: String): String? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val body = root.optString("lyrics")
            .replace("\r\n", "\n")
            .trim()
        return body.takeIf { it.isNotBlank() }
    }

    fun clear() = cache.clear()
}
