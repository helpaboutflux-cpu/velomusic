package dev.lelonio.square.velo.net

import dev.lelonio.square.velo.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
                    val lyricHit = kugouLyricCandidates(query, song, want, track.durationSec, artist.ifBlank { track.artist }) ?: continue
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

    /**
     * Picks the lyric file whose title and length match the song that is playing.
     *
     * v2.15.7: the singer has to agree too. The search answers the popular song of that
     * title first in the other artist's country (G-DRAGON's HOME SWEET HOME for 빌런의 앨범's
     * Home Sweet Home), and its length is within the old 40-second window, so its credits
     * and words were shown on the other song.
     */
    fun pickCandidate(
        text: String,
        wantTitle: String,
        wantSec: Long,
        wantArtist: String = ""
    ): KugouHit? {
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
            val singer = o.optString("singer")
            if (wantArtist.isNotBlank() &&
                !LyricsRepository.lyricsMatches(wantArtist, wantSec, singer, duration / 1000)
            ) continue
            val official = o.optInt("krctype", 0) in 1..2
            val score = match + (if (official) 4.0 else 0.0) - drift / 20.0
            if (score > bestScore) {
                bestScore = score
                best = KugouHit(
                    id = id,
                    accessKey = key,
                    title = title,
                    artist = singer,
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
        wantSec: Long,
        wantArtist: String
    ): KugouHit? {
        return try {
            val url = "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi" +
                "&keyword=" + URLEncoder.encode(query, "UTF-8") +
                "&duration=" + (if (wantSec > 0) wantSec else song.durationMs / 1000) +
                "&hash=" + song.hash
            val text = Http.get(url, mapOf("Accept" to "application/json"), userAgent = UA).use { resp ->
                if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
            }
            pickCandidate(text, wantTitle, wantSec, wantArtist)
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
 * Apple Music's lyrics through the Better Lyrics API (`api.betterlyrics.org`).
 *
 * Apple's own catalogue has the best timing there is — syllable-level TTML — and this
 * public service serves it without a key for anything it already has cached. A cache miss
 * is refused with `401 API key required`, which is reported as [AppleAnswer.needsKey] so
 * a lookup can tell a miss from a refusal. No key is shipped in the app: a query that is
 * not cached is simply a miss.
 *
 * v2.15.1 — why Apple Music never worked before:
 *
 *  - the cache key of the service is `song artist album duration` (normalised). The app
 *    sent only `s` and `a`, so every single request built a different, shorter key that no
 *    cached entry matched, and without an issued API key every one of them answered 401;
 *  - the first 401 was returned at once, so the other spelling of the song and the second
 *    endpoint were never even asked;
 *  - the service has moved to `api.betterlyrics.org` (the old `lyrics-api.boidu.dev` host
 *    still answers, so it is kept as the fallback).
 *
 * Now all four parts are sent (album and length from the row itself, when it knows them),
 * a 401 only skips the attempt instead of ending the lookup, and the old host is asked only
 * after the new one came back empty.
 */
object AppleLyrics {

    const val SOURCE = "Apple Music"

    data class AppleAnswer(val lyrics: Lyrics?, val needsKey: Boolean = false)

    private val cache = ConcurrentHashMap<String, AppleAnswer>()

    /** The new home of the public service first; the old host is the fallback. */
    private val HOSTS = listOf("https://api.betterlyrics.org", "https://lyrics-api.boidu.dev")

    private data class Answer(val code: Int, val body: String)

    /**
     * The key shapes of one song are asked at the same time (v2.15.1).
     *
     * The service's cache key is `song artist album duration`, and it also holds entries
     * cached under shorter keys from before that rule. A row here often knows no album or a
     * length that is a little off, so waiting on the full key before asking the bare one
     * made Apple the slowest source of the race - the lined lyrics of another database
     * arrived first even though Apple had word-timed TTML all along. The shapes race each
     * other and the first words win. The attempts run on one small pool of three daemon
     * threads shared by the whole object, so a lookup never grows the process's threads.
     */
    private val racePool: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newFixedThreadPool(3) { r ->
            Thread(r, "velo-apple-lyrics").apply { isDaemon = true }
        }

    suspend fun fetch(track: Track): AppleAnswer = withContext(Dispatchers.IO) {
        val key = "apple|" + track.title + "|" + track.artist + "|" +
            track.album.orEmpty() + "|" + track.durationSec
        cache[key]?.let { return@withContext it }
        val answer = runCatching { request(track) }.getOrNull() ?: AppleAnswer(null)
        cache[key] = answer
        answer
    }

    private suspend fun request(track: Track): AppleAnswer {
        val album = track.album?.trim().orEmpty()
        val seconds = track.durationSec
        // A YouTube video id links the query to the song for the service's own caches.
        val videoId = track.id.takeIf { it.length == 11 && it.none { c -> c == ':' } }
        val pairs = LyricsRepository.candidates(track)
            .filter { it.first.isNotBlank() && it.second.isNotBlank() }
            .ifEmpty { listOf(track.title.trim() to track.artist.trim()) }
            .filter { it.first.isNotBlank() }
            .distinct()
            .take(2)
        val miss = java.util.concurrent.atomic.AtomicBoolean(false)
        val primary = HOSTS.first()
        for ((title, artist) in pairs) {
            raceShapes(primary, title, artist, album, seconds, videoId, miss)?.let { return AppleAnswer(it) }
        }
        // The old host, once, with the best candidate in hand.
        pairs.firstOrNull()?.let { (title, artist) ->
            raceShapes(HOSTS.last(), title, artist, album, seconds, videoId, miss)?.let { return AppleAnswer(it) }
        }
        return AppleAnswer(null, needsKey = miss.get())
    }

    /**
     * Asks the key shapes for one title/artist at once: the full key (song, artist, album,
     * length), the album-less key, and the bare song+artist key. The first words win.
     */
    private suspend fun raceShapes(
        host: String,
        title: String,
        artist: String,
        album: String,
        seconds: Long,
        videoId: String?,
        miss: java.util.concurrent.atomic.AtomicBoolean
    ): Lyrics? = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        data class Shape(val album: String, val seconds: Long, val videoId: String?)
        val shapes = LinkedHashSet<Shape>().apply {
            add(Shape(album, seconds, videoId))
            if (album.isNotBlank() && seconds > 0) add(Shape("", seconds, videoId))
            if (album.isNotBlank() || seconds > 0) add(Shape("", 0L, null))
        }.toList()
        val lock = Any()
        var answered = false
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        fun settle(result: Lyrics?) {
            val first = synchronized(lock) {
                if (answered) false else {
                    answered = true
                    true
                }
            }
            if (first) runCatching { cont.resumeWith(Result.success(result)) }
        }
        shapes.forEach { shape ->
            racePool.execute {
                runCatching {
                    val ans = attempt(host, "/getLyrics", title, artist, shape.album, shape.seconds, shape.videoId)
                    if (ans.code == 401) miss.set(true)
                    lyricsFrom(ans)?.let { settle(it) }
                }
                if (done.incrementAndGet() == shapes.size) settle(null)
            }
        }
    }

    private fun attempt(
        host: String,
        path: String,
        title: String,
        artist: String,
        album: String,
        seconds: Long,
        videoId: String?
    ): Answer {
        val url = buildString {
            append(host).append(path)
            append("?s=").append(InnerTube.urlEncode(title))
            append("&a=").append(InnerTube.urlEncode(artist))
            if (album.isNotBlank()) append("&al=").append(InnerTube.urlEncode(album))
            if (seconds > 0) append("&d=").append(seconds)
            if (!videoId.isNullOrBlank()) append("&v=").append(videoId)
        }
        return runCatching {
            Http.get(url, mapOf("Accept" to "application/json")).use { r ->
                Answer(r.code, r.body?.string().orEmpty())
            }
        }.getOrElse { Answer(-1, "") }
    }

    /** The TTML of `/getLyrics` (`ttml`) or a provider endpoint (`lyrics`), as lines. */
    private fun lyricsFrom(answer: Answer): Lyrics? {
        if (answer.code !in 200..299 || answer.body.isBlank()) return null
        val json = runCatching { JSONObject(answer.body) }.getOrNull() ?: return null
        val ttml = json.optString("ttml").ifBlank { json.optString("lyrics") }
        if (ttml.isBlank()) return null
        val lines = Ttml.parse(ttml)
        if (lines.isEmpty()) return null
        return Lyrics(
            lines = lines,
            source = SOURCE,
            synced = true,
            confidence = 0.8f
        )
    }

    fun clear() = cache.clear()
}
