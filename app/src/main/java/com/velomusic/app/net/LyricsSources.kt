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

    /**
     * A provider's answer per song, including "this provider has no words for it". The map
     * has to hold a null answer, which a ConcurrentHashMap refuses with a
     * NullPointerException, so it is a synchronized HashMap: the store used to throw on
     * every miss and the miss was never cached, which is why a retry asked again.
     */
    private val cache = java.util.Collections.synchronizedMap(HashMap<String, Lyrics?>())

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
        // A line-timed file that was already found, kept until a syllable-timed one turns up
        // among the other candidates of the same song.
        var lineTimed: Lyrics? = null
        var extraTries = 0
        for ((title, artist) in candidates) {
            if (title.isBlank()) continue
            val queries = LinkedHashSet<String>()
            listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ").let { queries.add(it) }
            // A Korean title finds nothing in KuGou's mostly Chinese/Western catalogue, so
            // the bare title and the English spelling of the same row are asked too.
            queries.add(title)
            for (query in queries) {
                val songs = kugouSearch(query)
                for (song in songs.take(6)) {
                    if (song.hash.isBlank()) continue
                    // Once a line-timed file is in hand, only one more song is asked for a
                    // syllable-timed one: the search must not turn into a download spree.
                    if (lineTimed != null) {
                        if (extraTries >= 1) break
                        extraTries++
                    }
                    val lyricHit = kugouLyricCandidates(query, song, want, track.durationSec) ?: continue
                    // The word-timed file first: the same song with syllable timing is what
                    // the lyrics page can sweep, the plain LRC is only the fallback.
                    val krc = kugouDownloadRaw(lyricHit, "krc")?.let { Krc.decode(it) }
                    val fromKrc = krc?.let { Krc.parse(it) }.orEmpty()
                    if (fromKrc.size >= 3) {
                        return Lyrics(
                            lines = fromKrc,
                            source = "Kugou",
                            synced = true,
                            confidence = if (lyricHit.official) 0.72f else 0.58f,
                            sourceDurationMs = lyricHit.durationMs
                        )
                    }
                    val text = kugouDownloadRaw(lyricHit, "lrc")?.let { String(it, Charsets.UTF_8) } ?: continue
                    val lines = Lrc.parse(text)
                    if (lines.size >= 3) {
                        val found = Lyrics(
                            lines = lines,
                            source = "Kugou",
                            synced = true,
                            confidence = if (lyricHit.official) 0.68f else 0.55f,
                            sourceDurationMs = lyricHit.durationMs
                        )
                        // One more candidate is worth a try when it may carry the syllable
                        // timing; the line-timed file is the answer if none does.
                        if (lineTimed == null) lineTimed = found
                        if (!found.hasWordTiming) continue
                        return found
                    }
                }
            }
        }
        return lineTimed
    }

    /**
     * KuGou's public song search.
     *
     * `mobilecdn.kugou.com` answers over plain HTTP only, and Android has refused
     * cleartext traffic since API 28 - which is why KuGou never had a single line for any
     * song in this app. The same search is served over HTTPS by `mobileservice.kugou.com`,
     * with the same `data.info[]` answer.
     */
    private fun kugouSearch(query: String): List<KugouSong> {
        return try {
            val url = "https://mobileservice.kugou.com/api/v3/search/song?format=json" +
                "&keyword=" + URLEncoder.encode(query, "UTF-8") + "&page=1&pagesize=8"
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

    private fun kugouDownloadRaw(hit: KugouHit, fmt: String): ByteArray? {
        return try {
            val url = "https://lyrics.kugou.com/download?ver=1&client=pc" +
                "&id=" + hit.id + "&accesskey=" + hit.accessKey + "&fmt=$fmt&charset=utf8"
            val text = Http.get(url, mapOf("Accept" to "application/json"), userAgent = UA).use { resp ->
                if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
            }
            decodeBytes(text)
        } catch (t: Throwable) {
            null
        }
    }

    /** The download endpoint answers `content` as base64 of the file itself. */
    fun decodeBytes(text: String): ByteArray? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val content = root.optString("content")
        if (content.isBlank()) return null
        return runCatching { java.util.Base64.getDecoder().decode(content) }.getOrNull()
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

/**
 * Apple Music's lyrics through the Better Lyrics API (`lyrics-api.boidu.dev`).
 *
 * Apple's own catalogue has the best timing there is — syllable-level TTML — and this
 * public service serves it without a key for anything it already has cached. A cache miss
 * is refused with `401 API key required`, which is reported as [AppleAnswer.needsKey] so
 * the source list can say so instead of pretending the song has no lyrics. No key is
 * shipped in the app: a query that is not cached is simply a miss.
 */
object AppleLyrics {

    const val SOURCE = "Apple Music"

    data class AppleAnswer(val lyrics: Lyrics?, val needsKey: Boolean = false)

    private val cache = ConcurrentHashMap<String, AppleAnswer>()

    private const val BASE = "https://lyrics-api.boidu.dev"

    suspend fun fetch(track: Track): AppleAnswer = withContext(Dispatchers.IO) {
        val key = "apple|" + track.title + "|" + track.artist
        cache[key]?.let { return@withContext it }
        val answer = runCatching { request(track) }.getOrNull() ?: AppleAnswer(null)
        cache[key] = answer
        answer
    }

    private fun request(track: Track): AppleAnswer {
        // The cache key of that service is the song name plus the artist, without an album
        // or a length: asking with more fields moves the request to a key nobody filled.
        for ((title, artist) in LyricsRepository.candidates(track).take(2)) {
            if (title.isBlank() || artist.isBlank()) continue
            for (path in listOf("/getLyrics", "/ttml/getLyrics")) {
                val url = "$BASE$path?s=" + InnerTube.urlEncode(title) +
                    "&a=" + InnerTube.urlEncode(artist)
                val resp = runCatching {
                    Http.get(url, mapOf("Accept" to "application/json")).use { r ->
                        r to (if (r.isSuccessful) r.body?.string().orEmpty() else "")
                    }
                }.getOrNull() ?: continue
                val (response, body) = resp
                if (response.code == 401) return AppleAnswer(null, needsKey = true)
                if (!response.isSuccessful || body.isBlank()) continue
                val json = runCatching { JSONObject(body) }.getOrNull() ?: continue
                val ttml = json.optString("ttml").ifBlank { json.optString("lyrics") }
                if (ttml.isBlank()) continue
                val lines = Ttml.parse(ttml)
                if (lines.isEmpty()) continue
                return AppleAnswer(
                    Lyrics(
                        lines = lines,
                        source = SOURCE,
                        synced = true,
                        confidence = 0.8f
                    )
                )
            }
        }
        return AppleAnswer(null)
    }

    fun clear() = cache.clear()
}
