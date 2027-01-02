package com.velomusic.app.net

import com.velomusic.app.data.ArtistHit
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.util.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Apple's public iTunes Search API. It answers from a Korean IP without a VPN or a key,
 * carries the artist, album, length and a square cover for every song, and has no
 * per-address limit worth worrying about. The catalogue only supplies metadata: the
 * stream still comes from YouTube, so a song found here is matched to a video before it
 * plays ([match]).
 */
object ITunes {

    private val cache = ConcurrentHashMap<String, List<Track>>()
    /**
     * The answer of [match] per title/artist. A map cannot hold a null value, so a song
     * with no playable version is remembered as [NO_MATCH] instead: writing the null
     * answer straight into this map used to throw a NullPointerException from the
     * background row resolve of a started playlist, which closed the app.
     */
    private val matched = ConcurrentHashMap<String, Track>()
    private val NO_MATCH = Track(id = "itunes:nomatch", title = "", artist = "")

    /**
     * When a song was last found to have no playable upload.
     *
     * "Nothing found" was remembered for the whole session, so one minute of a bad network
     * or a bot check left a song unplayable until the app was killed - a tap said 재생할 음원을
     * 찾지 못했습니다 although the song was right there. The answer stands for a few minutes
     * (a search costs a request, and a listener tapping a broken row twice should not pay
     * for it twice), and a tap on the song always asks once more.
     */
    private val noMatchAt = ConcurrentHashMap<String, Long>()
    private const val NO_MATCH_TTL_MS = 4L * 60 * 1000

    /** v2.15.12: the budget of one phrase in an alternate-upload lookup. */
    private const val ALTERNATE_PHRASE_TIMEOUT_MS = 4_000L

    /** iTunes serves the cover at whatever square size the url asks for. */
    fun artwork(url100: String?, size: Int = 600): String? {
        if (url100.isNullOrBlank()) return null
        // The square size in the path is whatever the feed asked for (100, 170, ...).
        val square = Regex("\\d+x\\d+(bb)?")
        return square.replace(url100) { match -> "${size}x$size" + (match.groupValues[1]) }
    }

    /**
     * The release date a store row carries, in epoch milliseconds.
     *
     * Apple writes `"2025-11-20T08:00:00Z"`; the date alone (`"2025-11-20"`) is read too,
     * because the chart feeds are not always the same shape. Anything unreadable is 0 -
     * an unknown date never moves a song to the top of a list (v2.1.0).
     */
    fun releaseMillis(text: String?): Long {
        val raw = text?.trim().orEmpty()
        if (raw.length < 10) return 0L
        val date = raw.substring(0, 10)
        val parsed = runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }.parse(date)?.time ?: 0L
        }.getOrDefault(0L)
        return parsed
    }

    fun searchUrl(term: String, limit: Int = 25, country: String = "KR", lang: String = "ko_kr"): String {
        val q = URLEncoder.encode(term, "UTF-8")
        return "https://itunes.apple.com/search" +
            "?term=$q&country=$country&media=music&entity=song&limit=$limit&lang=$lang"
    }

    // ------------------------------------------------------------------
    // v2.15.12: the English official name of a Korean song (for lyrics)
    // ------------------------------------------------------------------

    /**
     * 한글 곡의 영문 공식 제목·아티스트 (v2.15.12).
     *
     * A Korean release is often stored in the lyrics databases under its English name only:
     * `눈` / `릴타치 & 호치키스` (206초) is `Snow` / `Lil tachi & HOTCHKISS` (205.7초), and
     * asking LRCLIB with the Korean words answered 0 while the English name answered 6.
     * The US storefront knows both: a row that came from iTunes carries its numeric id, so
     * one lookup answers the English name; a row from anywhere else is searched by the words
     * it has, and only a row of the same length (±3초) is taken.
     */
    private val englishMeta = ConcurrentHashMap<String, Track>()
    private val ENGLISH_MISSING = Track(id = "itunes:en-missing", title = "", artist = "")

    /** The US (English) store row of the same recording, or null when the store does not know it. */
    suspend fun englishCredit(track: Track, timeoutMs: Long = 2_000L): Track? = withContext(Dispatchers.IO) {
        if (track.title.isBlank()) return@withContext null
        val key = (numericId(track) ?: "") + "|" + track.title.trim().lowercase() + "|" +
            track.artist.trim().lowercase() + "|" + track.durationSec
        englishMeta[key]?.let { hit -> return@withContext if (hit === ENGLISH_MISSING) null else hit }
        val found = runCatching {
            withTimeoutOrNull(timeoutMs) {
                val byId = numericId(track)?.let { id ->
                    runCatching {
                        Http.get("https://itunes.apple.com/lookup?id=$id&country=US").use { resp ->
                            if (!resp.isSuccessful) emptyList() else parse(resp.body?.string().orEmpty())
                        }
                    }.getOrDefault(emptyList())
                        .firstOrNull { !hangul.containsMatchIn(it.title) && it.title.isNotBlank() }
                }
                if (byId != null) return@withTimeoutOrNull byId
                val terms = LinkedHashSet<String>()
                listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ").let { terms.add(it) }
                track.artist.takeIf { it.isNotBlank() }?.let { terms.add(it) }
                for (term in terms) {
                    val rows = fetch(term, 10, "US", "en_us").rows
                    pickEnglish(track, rows)?.let { return@withTimeoutOrNull it }
                }
                null
            }
        }.getOrNull()
        englishMeta[key] = found ?: ENGLISH_MISSING
        found
    }

    /**
     * The English row for [track] out of the US store answer: a non-Korean title, the same
     * length within ±3 seconds when the row's length is known, the artist agreeing when it
     * can be compared. Closest length wins. Pure, so the choice is checked in a test.
     */
    fun pickEnglish(track: Track, usRows: List<Track>): Track? {
        val candidates = usRows.filter { it.title.isNotBlank() && !hangul.containsMatchIn(it.title) }
        if (candidates.isEmpty()) return null
        val sameLength = candidates.filter { row ->
            track.durationSec <= 0L || row.durationSec <= 0L || abs(row.durationSec - track.durationSec) <= 3L
        }
        val pool = sameLength.ifEmpty {
            // No length to compare (or none close): only the same artist and album count.
            candidates.filter { row ->
                artistAgrees(track.artist, row.artist) && albumAgrees(track, row)
            }
        }
        if (pool.isEmpty()) return null
        return pool.sortedWith(
            compareBy<Track> { row ->
                if (track.durationSec > 0L && row.durationSec > 0L) abs(row.durationSec - track.durationSec) else 999L
            }.thenByDescending { row -> if (artistAgrees(track.artist, row.artist)) 1 else 0 }
        ).firstOrNull()
    }

    private fun albumAgrees(track: Track, row: Track): Boolean {
        val mine = OfficialAudio.albumShape(track.album)
        return mine.isNotEmpty() && mine == OfficialAudio.albumShape(row.album)
    }

    private fun artistAgrees(one: String, other: String): Boolean {
        if (one.isBlank() || other.isBlank()) return false
        if (OfficialAudio.sameArtist(one, other)) return true
        val a = normalize(one)
        val b = normalize(other)
        if (a.isNotEmpty() && b.isNotEmpty() && (a.contains(b) || b.contains(a))) return true
        val partsA = OfficialAudio.creditParts(one).map { normalize(it) }.filter { it.length >= 2 }
        val partsB = OfficialAudio.creditParts(other).map { normalize(it) }.filter { it.length >= 2 }
        return partsA.any { p -> partsB.any { q -> p == q || p.contains(q) || q.contains(p) } }
    }

    /**
     * The lyric lookup pairs for an English credit: the full artist first, then each part
     * of an artist credit (`Lil tachi & HOTCHKISS` -> `Lil tachi`, `HOTCHKISS`). Pure.
     */
    fun lyricAliasPairs(title: String, artist: String): List<Pair<String, String>> {
        val t = title.trim()
        if (t.isEmpty()) return emptyList()
        val out = LinkedHashSet<Pair<String, String>>()
        val full = artist.trim()
        if (full.isNotEmpty()) out.add(t to full)
        val split = Regex("\\s*(?:&|,|/|\\+|·|\\bfeat\\.?|\\bft\\.?|\\bwith\\b)\\s*", RegexOption.IGNORE_CASE)
        full.split(split).map { it.trim() }.filter { it.length >= 2 }.forEach { part -> out.add(t to part) }
        return out.toList()
    }

    /**
     * Reads the `results` array. A song with no preview artwork still counts: the row is
     * useful, and the matcher will use the video's own still for it.
     */
    fun parse(json: String): List<Track> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("results") ?: return emptyList()
        val out = ArrayList<Track>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("trackName").trim()
            val artist = o.optString("artistName").trim()
            if (title.isEmpty()) continue
            val trackId = o.optLong("trackId").takeIf { it > 0 }
                ?: (title + artist).hashCode().toLong().let { if (it < 0) -it else it }
            // v2.15.36: remember which artist the row belongs to, so a US-store answer can be
            // asked for the Korean spelling of that same artist (see koreanArtistLookup).
            rememberArtistId(o.optLong("trackId"), o.optLong("artistId"))
            val album = o.optString("collectionName").takeIf { it.isNotBlank() }
            // The same recording is listed on the single and the album; one row is enough.
            val key = (title + "|" + artist).lowercase()
            if (!seen.add(key)) continue
            out.add(
                Track(
                    id = "itunes:$trackId",
                    title = title,
                    artist = artist.ifEmpty { "Various Artists" },
                    album = album,
                    thumbnail = artwork(o.optString("artworkUrl100").takeIf { it.isNotBlank() }),
                    durationSec = (o.optLong("trackTimeMillis") / 1000L).coerceAtLeast(0L),
                    kind = TrackKind.MUSIC,
                    explicit = o.optString("trackExplicitness") == "explicit",
                    match = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" "),
                    releasedAt = releaseMillis(o.optString("releaseDate"))
                )
            )
        }
        return out
    }

    /**
     * The Korean iTunes storefront has no music catalogue (Apple Music kr is streaming only),
     * so a `country=KR` search answers an empty list. The same song is in the US store, so
     * KR is tried first and the US store answers when KR has nothing. Once KR came back
     * empty it is not asked again in this process.
     */
    @Volatile private var krStorefrontHasMusic: Boolean? = null

    fun storefronts(krWorks: Boolean?): List<String> =
        if (krWorks == false) listOf("US") else listOf("KR", "US")

    /**
     * The stores to ask for an **artist**, in this order.
     *
     * The Korean storefront carries no music catalogue, so an `artistTerm` there is always
     * an empty answer - a round trip that also costs the page time. Until a Korean answer
     * has ever had music, the US store is asked first and KR only as a fallback.
     */
    /**
     * [search] on a hard time budget (v2.15.5).
     *
     * The store's request is blocking, so a coroutine timeout cannot interrupt a slow or
     * hung connection: the search sat for the whole 20-second call timeout while the screen
     * waited. This runs the lookup on a daemon thread and hands back what has answered when
     * the budget ends (null = nothing in time), so the search can move to the next catalogue
     * at once.
     */
    suspend fun searchQuick(term: String, limit: Int = 25, timeoutMs: Long = 7_000L): List<Track>? =
        withContext(Dispatchers.IO) {
            val q = term.trim()
            if (q.isEmpty()) return@withContext emptyList()
            val future = quickPool.submit(java.util.concurrent.Callable {
                kotlinx.coroutines.runBlocking { search(q, limit) }
            })
            runCatching { future.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
                .getOrNull()
                .also { if (it == null) future.cancel(true) }
        }

    private val quickPool: java.util.concurrent.ExecutorService by lazy {
        java.util.concurrent.Executors.newCachedThreadPool { r ->
            Thread(r, "velo-itunes-search").apply { isDaemon = true }
        }
    }

    fun artistStorefronts(krWorks: Boolean?): List<String> =
        if (krWorks == true) listOf("KR", "US") else listOf("US", "KR")

    suspend fun search(term: String, limit: Int = 25): List<Track> = withContext(Dispatchers.IO) {
        val q = term.trim()
        if (q.isEmpty()) return@withContext emptyList()
        // One answer for one search, whatever case it was typed in: the store does not care
        // about case, and two cache rows for `rebels` and `REBELS` only made the second look
        // like a different search (v2.13.0).
        val cacheKey = "$limit|${q.lowercase()}"
        cache[cacheKey]?.let { return@withContext it }
        // v2.15.12 한글↔영문 아티스트 검색: "시스템 서울" is listed in the store as
        // "system seoul". A Korean artist name with a known English spelling asks both in the
        // same round (no added wait), and the English rows lead because they are the artist
        // the listener named; a Korean query with no table entry asks its romanisation only
        // when the store itself held nothing for it.
        val aliasTerms = com.velomusic.app.data.ArtistAliases.dictionaryTerms(q)
        var result: List<Track>
        var failure: Throwable?
        if (aliasTerms.isEmpty()) {
            val primary = fetchAnswer(q, limit)
            result = primary.rows
            failure = primary.failure
            if (result.isEmpty() && failure == null) {
                val roman = com.velomusic.app.data.ArtistAliases.romanTerm(q)
                if (roman != null) {
                    val fallback = fetchAnswer(roman, limit)
                    result = fallback.rows
                    failure = fallback.failure ?: failure
                }
            }
        } else {
            val answers: List<Fetched> = coroutineScope {
                val primary = async { fetchAnswer(q, limit) }
                val aliases = aliasTerms.map { alias -> async { fetchAnswer(alias, limit) } }
                (listOf(primary) + aliases).map { it.await() }
            }
            val primaryAnswer = answers.first()
            val aliasAnswers = answers.drop(1)
            val aliasRows = aliasAnswers.flatMap { it.rows }
            failure = primaryAnswer.failure ?: aliasAnswers.firstNotNullOfOrNull { it.failure }
            result = when {
                aliasRows.isEmpty() -> primaryAnswer.rows
                // A query that is only the Korean artist name: the alias answer is the
                // artist; the store's own answer for the Korean letters is unrelated songs,
                // so it is left out.
                com.velomusic.app.data.ArtistAliases.isPureAlias(q) -> aliasRows
                else -> (aliasRows + primaryAnswer.rows)
                    .distinctBy { it.title.lowercase().trim() + "|" + it.artist.lowercase().trim() }
            }
        }
        if (result.isNotEmpty()) cache[cacheKey] = result
        // Nothing found and every store failed: that is a failure the caller may fall back
        // from (to YouTube, which is where the song plays from anyway). Nothing found and
        // the stores answered: that is simply an empty search.
        if (result.isEmpty() && failure != null) {
            throw IllegalStateException("iTunes 검색이 응답하지 않습니다", failure)
        }
        result
    }

    private data class Fetched(val rows: List<Track>, val failure: Throwable?)

    /** One term over the storefronts (KR first, US when KR holds no music), already localised. */
    private suspend fun fetchAnswer(q: String, limit: Int): Fetched {
        var failure: Throwable? = null
        for (country in storefronts(krStorefrontHasMusic)) {
            val answer = fetch(q, limit, country)
            if (!answer.ok) {
                // A request that did not come back says nothing about what the store holds,
                // and it must not say anything about the Korean storefront either: that
                // flag used to be set from a failed request, after which every later search
                // in the session skipped KR without asking it once.
                failure = answer.error
                continue
            }
            if (country == "KR") krStorefrontHasMusic = answer.rows.isNotEmpty()
            if (answer.rows.isNotEmpty()) {
                // The Korean release before its Japanese version: both are in the store,
                // and a search for the song means the original (v2.8.0).
                return Fetched(OfficialAudio.preferOriginal(localize(answer.rows)), null)
            }
        }
        return Fetched(emptyList(), failure)
    }

    // ------------------------------------------------------------------
    // Korean metadata for the same recording
    // ------------------------------------------------------------------

    /**
     * The Korean store answers a search for many non-Korean artists with nothing, while it
     * does hold the same recording under its Korean title: searching "Ayatsuno Yuni" or
     * "내꺼 하는 법" returns 0 rows from the KR storefront, the US storefront answers
     * "How to be mine", and a KR lookup of that exact US track id answers "내꺼 하는 법" /
     * "아야츠노 유니". So every row that came from the US store is looked up by its numeric
     * id in the Korean store once, and the Korean spelling replaces the English one.
     */
    private val koreanMeta = ConcurrentHashMap<String, Track>()

    /**
     * The English spelling an artist was listed under, and the Korean one it turned out to
     * be. Home screens use it to draw one artist bubble instead of two for the same person
     * (Ayatsuno Yuni / 아야츠노 유니).
     */
    val artistAliases = ConcurrentHashMap<String, String>()

    /**
     * The other direction of [artistAliases]: the spelling an artist's Korean name is saved
     * under. A row named "코코" and a channel named "COCO" are the same artist, and both
     * directions are needed for a row to be recognised on either side (v2.4.0).
     */
    val artistLatin = ConcurrentHashMap<String, String>()

    /** The Korean spelling of an artist name, when one was learned. */
    fun koreanArtist(name: String): String {
        val key = name.trim().lowercase().replace(Regex("\\s+"), " ")
        // The store's own answer first, then the names this build already knows: a row from
        // YouTube never goes through a lookup, and without the second step the same artist
        // stood twice on the home - "SUPADOPA" by 아야츠노 유니 and by Ayatsuno Yuni (v2.9.1).
        artistAliases[key]?.let { return it }
        val known = com.velomusic.app.data.ArtistNames.korean(name)
        if (known != name) return known
        // v2.15.12: the Korean↔English artist table (NewJeans → 뉴진스, System Seoul → 시스템 서울).
        return com.velomusic.app.data.ArtistAliases.korean(name) ?: name
    }

    /** The Latin spelling an artist's Korean name was learned with, when there is one. */
    fun latinArtist(name: String): String {
        val key = name.trim().lowercase().replace(Regex("\\s+"), " ")
        return artistLatin[key] ?: com.velomusic.app.data.ArtistAliases.latin(name) ?: name
    }

    /**
     * Remembers that two spellings name one artist.
     *
     * The store teaches this whenever it answers one recording under a Latin and a Korean
     * name; the pair is also what lets a queue hold one row for a song whose two shelves
     * named its artist in two languages (v2.10.0).
     */
    fun learnArtistPair(one: String, other: String) {
        val a = one.trim()
        val b = other.trim()
        if (a.length < 2 || b.length < 2) return
        if (a.equals(b, ignoreCase = true)) return
        artistAliases[a.lowercase().replace(Regex("\\s+"), " ")] = b
        artistLatin[b.lowercase().replace(Regex("\\s+"), " ")] = a
    }

    /** The alias tables, emptied by a test so one case cannot colour the next. */
    fun clearArtistPairsForTest() {
        artistAliases.clear()
        artistLatin.clear()
    }

    fun numericId(track: Track): String? {
        val raw = track.id.removePrefix("itunes:")
        return raw.takeIf { it.isNotEmpty() && it.all { c -> c.isDigit() } }
    }

    fun lookupUrl(ids: List<String>, country: String = "KR"): String =
        "https://itunes.apple.com/lookup?id=${ids.joinToString(",")}&country=$country&lang=ko_kr"

    /** One request for a whole page; rows with no Korean release stay as they are. */
    suspend fun localize(list: List<Track>): List<Track> = withContext(Dispatchers.IO) {
        val wanted = list.mapNotNull { numericId(it) }
            .filter { !koreanMeta.containsKey(it) }
            .distinct()
        if (wanted.isNotEmpty()) {
            val answered = HashSet<String>()
            for (chunk in wanted.chunked(40)) {
                runCatching {
                    Http.get(lookupUrl(chunk)).use { resp ->
                        if (!resp.isSuccessful) return@use
                        val root = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull()
                            ?: return@use
                        val arr = root.optJSONArray("results") ?: return@use
                        answered.addAll(chunk)
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val id = o.optLong("trackId").toString()
                            if (id !in chunk) continue
                            if (!o.optString("country").equals("KOR", true)) continue
                            rememberArtistId(o.optLong("trackId"), o.optLong("artistId"))
                            val title = o.optString("trackName").trim()
                            val artist = o.optString("artistName").trim()
                            if (title.isEmpty() || artist.isEmpty()) continue
                            koreanMeta[id] = Track(
                                id = "itunes:$id",
                                title = title,
                                artist = artist,
                                album = o.optString("collectionName").takeIf { it.isNotBlank() },
                                thumbnail = artwork(o.optString("artworkUrl100").takeIf { it.isNotBlank() }),
                                durationSec = (o.optLong("trackTimeMillis") / 1000L).coerceAtLeast(0L),
                                kind = TrackKind.MUSIC,
                                explicit = o.optString("trackExplicitness") == "explicit",
                                match = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" "),
                                releasedAt = releaseMillis(o.optString("releaseDate"))
                            )
                        }
                    }
                }
            }
            // An id the Korean store does not know is marked too, so it is asked once.
            // Only ids whose lookup really came back are marked: a network failure must
            // not freeze a song in its English spelling for the rest of the session.
            answered.forEach { if (!koreanMeta.containsKey(it)) koreanMeta[it] = MISSING }
        }
        val mapped = list.map { track ->
            val hit = numericId(track)?.let { koreanMeta[it] }
            if (hit != null && hit !== MISSING) {
                if (hit.artist.isNotBlank() && !hit.artist.equals(track.artist, true)) {
                    artistAliases[track.artist.trim().lowercase().replace(Regex("\\s+"), " ")] = hit.artist
                    artistLatin[hit.artist.trim().lowercase().replace(Regex("\\s+"), " ")] = track.artist.trim()
                }
                // The two spellings are one song from now on: whichever shelf a later row
                // comes from, its key is the same one (v2.10.0).
                if (hit.title.isNotBlank() && !hit.title.equals(track.title, true)) {
                    com.velomusic.app.data.SongIdentity.learnTitles(
                        track.title,
                        hit.title,
                        track.artist,
                        hit.artist
                    )
                }
                track.copy(
                    title = hit.title,
                    artist = hit.artist,
                    album = hit.album ?: track.album,
                    thumbnail = track.thumbnail ?: hit.thumbnail,
                    match = hit.match
                )
            } else {
                track
            }
        }
        // v2.15.36: a row whose artist is still in English (a US-store answer, or a Korean
        // lookup that named this one song in English) is asked about by its artistId, which
        // the Korean storefront answers with the Hangul name for every song of the artist.
        localizeArtists(mapped)
    }

    // ------------------------------------------------------------------
    // v2.15.36: Korean artist names by artistId (US answer -> KR lookup)
    // ------------------------------------------------------------------

    /**
     * Why by artist and not by track: `search?term=이세계아이돌&country=KR` answers 0 rows (the
     * KR storefront has no searchable music catalogue), `country=US&lang=ko_kr` answers the
     * same artist as `ISEGYE IDOL` (artistId 1599900374), and a KR `lookup` by that artist id
     * with `entity=song` answers its songs named `이세계아이돌`. Looking a track up by its
     * trackId gets the Korean name for most rows but not all ("Another World" stays
     * `ISEGYE IDOL`), which left one artist as two entries in a list. The artist lookup names
     * every song of the artist at once.
     *
     * Answers are cached by artistId - a hit for [ARTIST_NAME_TTL_MS], a miss (the storefront
     * has no Hangul name for this artist) for [ARTIST_NAME_MISS_TTL_MS] - so a repeated search
     * costs no request. The lookup is bounded by [ARTIST_LOOKUP_TIMEOUT_MS]: a slow store
     * leaves the row in English this time instead of holding the search.
     */
    private data class KoreanArtist(val korean: String?, val at: Long)

    private const val ARTIST_NAME_TTL_MS = 6L * 60 * 60 * 1000
    private const val ARTIST_NAME_MISS_TTL_MS = 15L * 60 * 1000
    private const val ARTIST_LOOKUP_TIMEOUT_MS = 1_500L

    /** trackId (digits) -> the artistId the store's own row paired it with. Bounded. */
    private val artistIdByTrack = ConcurrentHashMap<String, Long>()

    /** artistId -> the Korean artistName (null = asked and there is no Hangul name). */
    private val koreanArtistBy = ConcurrentHashMap<Long, KoreanArtist>()

    private fun rememberArtistId(trackId: Long, artistId: Long) {
        if (trackId <= 0L || artistId <= 0L) return
        if (artistIdByTrack.size > 4000) artistIdByTrack.clear()
        artistIdByTrack[trackId.toString()] = artistId
    }

    /** The Apple artistId a parsed iTunes row carried; 0 when the row did not say. */
    fun artistIdOf(track: Track): Long = numericId(track)?.let { artistIdByTrack[it] } ?: 0L

    /** The artistIds of [rows] whose artist is not Hangul yet. */
    private fun pendingArtistIds(rows: List<Track>): List<Long> = rows
        .filter { it.artist.isNotBlank() && !hangul.containsMatchIn(it.artist) }
        .map { artistIdOf(it) }
        .filter { it > 0L }
        .distinct()

    /**
     * Rewrites the English artist of [rows] to the Korean name of the same artistId, keeping
     * the row's own id and title: `ISEGYE IDOL` -> `이세계아이돌`.
     *
     * The pair is also taught to [learnArtistPair] and [ArtistNames.learn], so every later
     * comparison in the app (library grouping, official-audio gate, artist page) treats the
     * two spellings as one artist instead of splitting them. Pure apart from those tables,
     * so it is unit tested directly.
     */
    fun applyKoreanArtistNames(rows: List<Track>, names: Map<Long, String>): List<Track> = rows.map { row ->
        if (row.artist.isBlank() || hangul.containsMatchIn(row.artist)) return@map row
        val korean = names[artistIdOf(row)] ?: return@map row
        if (korean == row.artist || korean.isBlank()) return@map row
        learnArtistPair(row.artist, korean)
        ArtistNames.learn(row.artist, listOf(korean))
        row.copy(artist = korean)
    }

    /**
     * The `artistId -> Korean artistName` pairs read from a KR lookup answer.
     *
     * `lookup?id=<artistIds>&country=KR&lang=ko_kr&entity=song&limit=1` answers an `artist` row
     * (often still the US spelling: `ISEGYE IDOL`) and one `track` row per artist whose
     * `artistName` is the Hangul spelling (`이세계아이돌`). Only Hangul names count, and a song
     * row wins over the bare artist row. Pure, so a real answer can be a test fixture.
     */
    fun koreanArtistNames(json: String): Map<Long, String> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyMap()
        val arr = root.optJSONArray("results") ?: return emptyMap()
        val songs = LinkedHashMap<Long, String>()
        val artists = LinkedHashMap<Long, String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("artistId")
            if (id <= 0L) continue
            val name = o.optString("artistName").trim()
            if (name.isEmpty() || !hangul.containsMatchIn(name)) continue
            if (o.optString("wrapperType") == "artist") artists.putIfAbsent(id, name)
            else songs.putIfAbsent(id, name)
        }
        return artists + songs
    }

    /** The one lookup URL the cached artist localization asks; pure for the tests. */
    fun koreanArtistLookupUrl(ids: List<Long>): String =
        "https://itunes.apple.com/lookup?id=${ids.joinToString(",")}&country=KR&lang=ko_kr&entity=song&limit=1"

    /** Whether an artist-name answer of [ageMs] is still fresh: hits last longer than misses. */
    fun artistNameFresh(korean: String?, ageMs: Long): Boolean =
        ageMs in 0..(if (korean != null) ARTIST_NAME_TTL_MS else ARTIST_NAME_MISS_TTL_MS)

    /**
     * Korean artist names for [ids]: the cache first, then one KR lookup for the rest. A
     * lookup that did not answer is not cached (a bad network must not freeze an artist in
     * English), and a miss is cached for the short TTL so a name-less artist is asked once.
     */
    private suspend fun koreanArtistLookup(ids: Collection<Long>): Map<Long, String> {
        val now = System.currentTimeMillis()
        val out = LinkedHashMap<Long, String>()
        val wanted = ArrayList<Long>()
        for (id in ids) {
            if (id <= 0L || id in wanted) continue
            val hit = koreanArtistBy[id]
            if (hit != null && artistNameFresh(hit.korean, now - hit.at)) {
                hit.korean?.let { out[id] = it }
            } else {
                wanted.add(id)
            }
        }
        if (wanted.isEmpty()) return out
        val ask = wanted.take(40)
        val answers = runCatching {
            // Cancellable so the 1.5s budget really ends the HTTP call on the socket: a
            // blocking execute() would keep waiting for the store's full timeout.
            withTimeoutOrNull(ARTIST_LOOKUP_TIMEOUT_MS) {
                Http.getCancellable(koreanArtistLookupUrl(ask)).use { resp ->
                    if (!resp.isSuccessful) null else koreanArtistNames(resp.body?.string().orEmpty())
                }
            }
        }.getOrNull() ?: return out
        val at = System.currentTimeMillis()
        for (id in ask) {
            val name = answers[id]
            koreanArtistBy[id] = KoreanArtist(name, at)
            name?.let { out[id] = it }
        }
        return out
    }

    /** Applies the cached Korean artist names to [rows] that still carry an English artist. */
    private suspend fun localizeArtists(rows: List<Track>): List<Track> {
        val pending = pendingArtistIds(rows)
        if (pending.isEmpty()) return rows
        val names = runCatching { koreanArtistLookup(pending) }.getOrDefault(emptyMap())
        return if (names.isEmpty()) rows else applyKoreanArtistNames(rows, names)
    }

    /** Forgets the cached artist answers (a test resets the session's tables). */
    fun forgetKoreanArtistsForTest() {
        artistIdByTrack.clear()
        koreanArtistBy.clear()
    }

    /** The Korean spelling of one saved row, or null when it is already Korean / unknown. */
    suspend fun koreanVersion(track: Track): Track? {
        if (numericId(track) == null) return null
        val localized = localize(listOf(track)).firstOrNull() ?: return null
        return if (localized.title != track.title || localized.artist != track.artist) localized else null
    }

    private val hangul = Regex("[\\uAC00-\\uD7A3]")

    /**
     * The Korean spelling of [track], whichever shelf it came from.
     *
     * A YouTube search answer or a video from a recommendation carries the upload's English
     * title; the Korean store knows the same recording under its Korean name. This asks the
     * store by title and artist and keeps only a row that is the same artist and about the
     * same length, so a cover band's Korean upload is not taken for the song.
     */
    suspend fun koreanFor(track: Track): Track? {
        if (track.title.isBlank() || hangul.containsMatchIn(track.title)) return null
        val term = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")
        val rows = runCatchingCancellable { search(term, limit = 12) }.getOrDefault(emptyList())
        if (rows.isEmpty()) return null
        val mine = normalize(track.artist)
        val sameArtist = rows.filter { row ->
            val theirs = normalize(row.artist)
            mine.isNotEmpty() && theirs.isNotEmpty() &&
                (theirs.contains(mine) || mine.contains(theirs))
        }
        val korean = sameArtist.filter { hangul.containsMatchIn(it.title) }
        if (korean.isEmpty()) return null
        val best = korean.minByOrNull { row ->
            when {
                track.durationSec <= 0 || row.durationSec <= 0 -> 20L
                else -> abs(track.durationSec - row.durationSec)
            }
        } ?: return null
        if (track.durationSec > 0 && best.durationSec > 0 &&
            abs(track.durationSec - best.durationSec) > 15
        ) return null
        return best
    }

    private val MISSING = Track(id = "itunes:missing", title = "", artist = "")

    /** One store's answer: the rows, and whether the request came back at all. */
    data class StoreAnswer(val rows: List<Track>, val ok: Boolean, val error: Throwable? = null)

    private suspend fun fetch(term: String, limit: Int, country: String, lang: String = "ko_kr"): StoreAnswer = runCatching {
        // Cancellable (v2.15.10): a search that times out or is replaced by a newer query
        // cancels its HTTP call on the socket instead of leaving it running for 20s.
        Http.getCancellable(searchUrl(term, limit, country, lang)).use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("iTunes 검색 ${resp.code}")
            StoreAnswer(parse(body), true)
        }
    }.getOrElse { error ->
        // A cancellation of the coroutine is not a store failure; let it end the search.
        if (error is kotlinx.coroutines.CancellationException && error !is kotlinx.coroutines.TimeoutCancellationException) throw error
        StoreAnswer(emptyList(), false, error)
    }

    // ------------------------------------------------------------------
    // Charts (home screen without a VPN)
    // ------------------------------------------------------------------

    /**
     * Apple's public chart feeds. Both answer from a Korean IP without a key or a VPN and
     * carry the same metadata as a search - title, artist, album, square cover - so the
     * home screen has real popular songs even when YouTube Music refuses the request.
     * The stream is still found on YouTube when a song is played, as with any search row.
     */
    private data class CachedChart(val at: Long, val tracks: List<Track>)

    private val charts = ConcurrentHashMap<String, CachedChart>()
    private const val CHART_TTL_MS = 30L * 60 * 1000

    /** "지금 인기": the most played songs of the Korean store. */
    suspend fun topSongs(limit: Int = 30): List<Track> = chart("top:$limit") {
        val url = "https://rss.marketingtools.apple.com/api/v2/kr/music/most-played/" +
            "$limit/songs.json"
        val fromApple = runCatching {
            Http.get(url, mapOf("Accept" to "application/json")).use { resp ->
                if (!resp.isSuccessful) emptyList() else parseChart(resp.body?.string().orEmpty())
            }
        }.getOrDefault(emptyList())
        if (fromApple.isNotEmpty()) fromApple
        else fetchChartRss("https://itunes.apple.com/kr/rss/topsongs/limit=$limit/json")
    }

    /** A genre's popular songs, e.g. 51 K-Pop, 14 Pop. Empty when the store has none. */
    suspend fun genreSongs(genreId: Int, limit: Int = 20): List<Track> = chart("genre:$genreId:$limit") {
        fetchChartRss("https://itunes.apple.com/kr/rss/topsongs/limit=$limit/genre=$genreId/json")
    }

    private suspend fun chart(key: String, load: suspend () -> List<Track>): List<Track> =
        withContext(Dispatchers.IO) {
            charts[key]?.let { cached ->
                if (System.currentTimeMillis() - cached.at < CHART_TTL_MS) return@withContext cached.tracks
            }
            val tracks = runCatchingCancellable { load() }.getOrDefault(emptyList())
            if (tracks.isNotEmpty()) charts[key] = CachedChart(System.currentTimeMillis(), tracks)
            tracks
        }

    private fun fetchChartRss(url: String): List<Track> = runCatching {
        Http.get(url, mapOf("Accept" to "application/json")).use { resp ->
            if (!resp.isSuccessful) emptyList() else parseRssChart(resp.body?.string().orEmpty())
        }
    }.getOrDefault(emptyList())

    /** The `rss.marketingtools.apple.com` shape: `feed.results[]`. Pure for the tests. */
    fun parseChart(json: String): List<Track> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val results = root.optJSONObject("feed")?.optJSONArray("results") ?: return emptyList()
        val out = ArrayList<Track>(results.length())
        for (i in 0 until results.length()) {
            val o = results.optJSONObject(i) ?: continue
            val title = o.optString("name").trim()
            val artist = o.optString("artistName").trim()
            if (title.isEmpty()) continue
            val id = o.optString("id").trim()
            out.add(
                Track(
                    id = "itunes:" + (id.ifEmpty { title + artist }),
                    title = title,
                    artist = artist.ifEmpty { "Various Artists" },
                    thumbnail = artwork(o.optString("artworkUrl100").takeIf { it.isNotBlank() }),
                    durationSec = 0L,
                    kind = TrackKind.MUSIC,
                    match = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
                )
            )
        }
        return out
    }

    /** The legacy `itunes.apple.com/kr/rss/topsongs/.../json` shape: `feed.entry[]`. */
    fun parseRssChart(json: String): List<Track> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val feed = root.optJSONObject("feed") ?: return emptyList()
        val entries = feed.optJSONArray("entry") ?: JSONArray().apply { feed.optJSONObject("entry")?.let { put(it) } }
        val out = ArrayList<Track>(entries.length())
        val seen = HashSet<String>()
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            val title = e.optJSONObject("im:name")?.optString("label").orEmpty().trim()
            val artist = e.optJSONObject("im:artist")?.optString("label").orEmpty().trim()
            if (title.isEmpty()) continue
            val key = (title + "|" + artist).lowercase()
            if (!seen.add(key)) continue
            val imId = e.optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id").orEmpty()
            val images = e.optJSONArray("im:image")
            var cover: String? = null
            if (images != null) {
                var bestHeight = -1
                for (j in 0 until images.length()) {
                    val img = images.optJSONObject(j) ?: continue
                    val h = img.optJSONObject("attributes")?.optString("height")?.toIntOrNull() ?: 0
                    if (h >= bestHeight) {
                        bestHeight = h
                        cover = img.optString("label").takeIf { it.isNotBlank() }
                    }
                }
            }
            out.add(
                Track(
                    id = "itunes:" + (imId.ifEmpty { title + artist }),
                    title = title,
                    artist = artist.ifEmpty { "Various Artists" },
                    album = e.optJSONObject("im:collection")?.optJSONObject("im:name")?.optString("label")
                        ?.takeIf { it.isNotBlank() },
                    thumbnail = artwork(cover),
                    durationSec = 0L,
                    kind = TrackKind.MUSIC,
                    match = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
                )
            )
        }
        return out
    }

    // ------------------------------------------------------------------
    // Artists (search row + the artist page)
    // ------------------------------------------------------------------

    /**
     * The artist rows under a music search.
     *
     * One request answers both questions: songs are searched with the name as the artist
     * (`attribute=artistTerm`), then grouped by artist, so every row already has the
     * artist's cover (their best song's artwork) and their most popular songs without a
     * second round trip. `lang=ko_kr` keeps the Korean names the way the listener knows
     * them instead of the English store's translation.
     */
    fun artistSearchUrl(term: String, limit: Int = 40, country: String = "KR"): String {
        val q = URLEncoder.encode(term, "UTF-8")
        return "https://itunes.apple.com/search" +
            "?term=$q&country=$country&media=music&entity=song&attribute=artistTerm" +
            "&limit=$limit&lang=ko_kr"
    }

    suspend fun artistSearch(term: String, limit: Int = 8): List<ArtistHit> = withContext(Dispatchers.IO) {
        val q = term.trim()
        if (q.length < 2) return@withContext emptyList()
        // v2.15.12: the same query in the other script (시스템 서울 → system seoul) is asked
        // in parallel, so an artist chip shows up for the Korean spelling too.
        val aliases = com.velomusic.app.data.ArtistAliases.dictionaryTerms(q)
        var songs = coroutineScope {
            val primary = async {
                runCatching {
                    Http.get(artistSearchUrl(q)).use { resp ->
                        if (!resp.isSuccessful) emptyList() else parse(resp.body?.string().orEmpty())
                    }
                }.getOrDefault(emptyList())
            }
            val others = aliases.map { alias ->
                async {
                    runCatching {
                        Http.get(artistSearchUrl(alias)).use { resp ->
                            if (!resp.isSuccessful) emptyList() else parse(resp.body?.string().orEmpty())
                        }
                    }.getOrDefault(emptyList())
                }
            }
            primary.await() + others.awaitAll().flatten()
        }
        // v2.15.36: the KR storefront answers 0 rows for a Korean artist name (no searchable
        // music catalogue there), while the US storefront answers the same act as
        // `ISEGYE IDOL`. Asked second so nothing is added to the fast path, then the artistId
        // lookup renames the rows to the Korean spelling (이세계아이돌) - one chip that matches
        // the Korean query, not an English and a Korean entry for one artist.
        if (songs.isEmpty()) {
            songs = (listOf(q) + aliases).distinct().flatMap { term ->
                runCatching {
                    Http.get(artistSearchUrl(term, limit = 40, country = "US")).use { resp ->
                        if (!resp.isSuccessful) emptyList() else parse(resp.body?.string().orEmpty())
                    }
                }.getOrDefault(emptyList())
            }
        }
        songs = runCatching { localizeArtists(songs) }.getOrDefault(songs)
        hits(q, songs, limit, aliases)
    }

    /** Groups catalogue songs into artist rows. Pure, so the matching can be tested. */
    fun hits(query: String, songs: List<Track>, limit: Int = 8, aliases: List<String> = emptyList()): List<ArtistHit> {
        val needles = (listOf(query) + aliases).map { normalize(it) }.filter { it.isNotEmpty() }
        val needle = needles.firstOrNull().orEmpty()
        val byArtist = LinkedHashMap<String, MutableList<Track>>()
        songs.forEach { song ->
            val name = song.artist.trim()
            if (name.isBlank() || name.equals("Various Artists", true)) return@forEach
            byArtist.getOrPut(name) { ArrayList() }.add(song)
        }
        return byArtist.entries
            .filter { (name, list) ->
                val key = normalize(name)
                // The endpoint already filtered by artist; this keeps the exact and
                // near-exact names ahead of the rest of the answer.
                key.isNotEmpty() && (needles.any { n -> key.contains(n) || n.contains(key) } || list.size >= 2)
            }
            .sortedByDescending { it.value.size }
            .take(limit)
            .map { (name, list) ->
                ArtistHit(
                    id = "itunes_artist:" + normalize(name),
                    name = name,
                    thumbnail = artwork(list.firstOrNull()?.thumbnail, 400) ?: list.firstOrNull()?.thumbnail,
                    subtitle = list.firstOrNull()?.album.orEmpty(),
                    songs = list.take(10)
                )
            }
    }

    /**
     * [koreanFor] on a hard time budget (v2.15.5).
     *
     * Tapping a song must start it at once: the store's Korean-title check is a nicety, and
     * a slow store answer used to hold the whole play request open for many seconds, so the
     * player sat on the tapped song doing nothing. The lookup runs on its own daemon thread
     * and whatever has not answered in [timeoutMs] is simply left out.
     */
    fun koreanForQuick(track: Track, timeoutMs: Long = 1_200L): Track? {
        if (track.title.isBlank() || hangul.containsMatchIn(track.title)) return null
        val pool = koreanPool
        val future = pool.submit(java.util.concurrent.Callable {
            kotlinx.coroutines.runBlocking {
                runCatching { koreanFor(track) }.getOrNull()
            }
        })
        return runCatching { future.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
            .getOrNull()
            .also { if (it == null) future.cancel(true) }
    }

    private val koreanPool: java.util.concurrent.ExecutorService by lazy {
        java.util.concurrent.Executors.newCachedThreadPool { r ->
            Thread(r, "velo-itunes-korean").apply { isDaemon = true }
        }
    }

    /**
     * One blocking store lookup for a chart row's artwork and running time (v2.15.5).
     *
     * Billboard's feed carries neither, so the chart asks the store by the song and the
     * artist, keeps the row whose artist is really the same act, and hands back just the
     * missing fields. It runs on a short-budget pool from the chart, so it is plain and
     * synchronous.
     */
    fun quickLookup(title: String, artist: String): Track? {
        val t = title.trim()
        val a = artist.trim()
        if (t.isEmpty()) return null
        val term = listOf(t, a).filter { it.isNotBlank() }.joinToString(" ")
        val url = searchUrl(term, limit = 5, country = "US")
        val rows = runCatching {
            Http.get(url).use { resp -> if (!resp.isSuccessful) emptyList() else parse(resp.body?.string().orEmpty()) }
        }.getOrDefault(emptyList())
        if (rows.isEmpty()) return null
        val mine = normalize(a)
        val hit = rows.firstOrNull { row ->
            val theirs = normalize(row.artist)
            mine.isNotEmpty() && theirs.isNotEmpty() &&
                (theirs == mine || theirs.contains(mine) || mine.contains(theirs))
        } ?: rows.firstOrNull { row -> normalize(row.title) == normalize(t) }
        return hit
    }

    /** The artist's popular songs, from the catalogue's artist index. */
    /**
     * An artist's songs for the artist page.
     *
     * A name alone is not enough any more. The Korean release of an act is listed under its
     * English name (아일릿 is `ILLIT`), a library row can carry "아일릿 (ILLIT)", and an
     * `artistTerm` search answers nothing for a spelling the store does not use - which is
     * how an artist page could show its name and not one song. The page is now built from
     * three answers in order, each only when the one before it came back thin:
     *
     *  1. the artefact's own rows for the name we were given (artistTerm);
     *  2. the same for the catalogue's own spelling of the artist (`musicArtist` lookup),
     *     which links 아일릿 to ILLIT without a translation table in the app;
     *  3. a plain song search for every spelling, kept only where the row's artist really
     *     is one of those spellings.
     *
     * Korean titles are fetched afterwards and their failure is contained: an unfinished
     * translation used to empty the whole list, because it ran inside the caller's timeout.
     */
    suspend fun artistSongs(name: String, limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val q = name.trim()
        if (q.length < 2) return@withContext emptyList()
        val cacheKey = "artist:$q:$limit"
        cache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }

        val queries = ArtistNames.querySet(q)
        var found = songsByArtistTerm(queries, limit)

        // The catalogue's spelling of the artist, when our own answered little.
        val canonical = if (found.size < 3) {
            runCatching { artistNames(q) }.getOrDefault(emptyList())
        } else emptyList()
        // The catalogue's spelling is learned for this session: the library, the catalogue
        // and the channel's videos are then one artist for every comparison in the app.
        if (canonical.isNotEmpty()) ArtistNames.learn(q, canonical)
        if (canonical.isNotEmpty()) {
            found = (found + songsByArtistTerm(canonical, limit))
                .distinctBy { ArtistNames.songKey(it.title, it.artist) }
        }

        if (found.size < 3) {
            val allQueries = (queries + canonical).distinct()
            val broad = runCatching { broadSongs(allQueries, limit) }.getOrDefault(emptyList())
            found = (found + broad.filter { row -> allQueries.any { ArtistNames.matches(it, row.artist) } })
                .distinctBy { ArtistNames.songKey(it.title, it.artist) }
        }

        val rows = found.take(limit)
        if (rows.isEmpty()) return@withContext emptyList()
        // Localising is a bonus: the English rows stand when the Korean lookup is slow.
        val localized = runCatching { localize(rows) }.getOrDefault(rows)
        cache[cacheKey] = localized
        localized
    }

    /**
     * The artist's newest releases, as the store dates them.
     *
     * A search answers by how well a row matches the name, not by when it came out, so the
     * newest single could sit far below the limit and never reach the artist page - the
     * one place it is most looked for (v2.1.0). This asks the same `artistTerm` index with a
     * wider limit, keeps only rows really by the artist and sorts them by the release date
     * the store carries. A row without a date is left out: an unknown date cannot make a
     * song the newest one.
     */
    suspend fun artistNewest(name: String, limit: Int = 6): List<Track> = withContext(Dispatchers.IO) {
        val q = name.trim()
        if (q.length < 2) return@withContext emptyList()
        val key = "newest:$q:$limit"
        cache[key]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        val names = listOf(q) + ArtistNames.aliasesOf(q).take(2)
        val rows = runCatching { songsByArtistTerm(names, limit = 50) }.getOrDefault(emptyList())
        val mine = rows
            .filter { row -> row.artist.isNotBlank() && names.any { ArtistNames.matches(it, row.artist) } }
            .filter { it.releasedAt > 0L }
            .sortedByDescending { it.releasedAt }
            .distinctBy { ArtistNames.songKey(it.title, it.artist) }
            .take(limit)
        if (mine.isEmpty()) return@withContext emptyList()
        val localized = runCatching { localize(mine) }.getOrDefault(mine)
        cache[key] = localized
        localized
    }

    /** Rows of an `artistTerm` search, over every storefront, for every spelling. */
    private suspend fun songsByArtistTerm(queries: List<String>, limit: Int): List<Track> = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<String, Track>()
        for (country in artistStorefronts(krStorefrontHasMusic)) {
            for (query in queries) {
                val term = URLEncoder.encode(query, "UTF-8")
                val found = runCatching {
                    Http.get(
                        "https://itunes.apple.com/search?term=$term&country=$country&media=music" +
                            "&entity=song&attribute=artistTerm&limit=$limit&lang=ko_kr"
                    ).use { resp ->
                        if (!resp.isSuccessful) emptyList() else parse(resp.body?.string().orEmpty())
                    }
                }.getOrDefault(emptyList())
                found.forEach { row ->
                    if (row.id.isNotBlank() && out.size < limit * 2) {
                        out.putIfAbsent(ArtistNames.songKey(row.title, row.artist), row)
                    }
                }
                if (out.size >= limit) break
            }
            if (out.size >= limit) break
        }
        out.values.toList()
    }

    /** A plain song search for a spelling, unfiltered; the caller keeps the right rows. */
    private suspend fun broadSongs(queries: List<String>, limit: Int): List<Track> = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<String, Track>()
        for (country in artistStorefronts(krStorefrontHasMusic)) {
            for (query in queries) {
                val term = URLEncoder.encode(query, "UTF-8")
                val found = runCatching {
                    Http.get(
                        "https://itunes.apple.com/search?term=$term&country=$country&media=music" +
                            "&entity=song&limit=$limit&lang=ko_kr"
                    ).use { resp ->
                        if (!resp.isSuccessful) emptyList() else parse(resp.body?.string().orEmpty())
                    }
                }.getOrDefault(emptyList())
                found.forEach { row -> out.putIfAbsent(ArtistNames.songKey(row.title, row.artist), row) }
            }
            if (out.size >= limit * 2) break
        }
        out.values.toList()
    }

    /** The catalogue's own name for an artist, e.g. `ILLIT` for a search of 아일릿. */
    suspend fun artistNames(term: String, limit: Int = 6): List<String> = withContext(Dispatchers.IO) {
        val q = term.trim()
        if (q.length < 2) return@withContext emptyList()
        val encoded = URLEncoder.encode(q, "UTF-8")
        val out = LinkedHashSet<String>()
        for (country in artistStorefronts(krStorefrontHasMusic)) {
            runCatching {
                Http.get(
                    "https://itunes.apple.com/search?term=$encoded&country=$country" +
                        "&media=music&entity=musicArtist&limit=$limit&lang=ko_kr"
                ).use { resp ->
                    if (!resp.isSuccessful) return@use
                    val root = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull()
                        ?: return@use
                    val arr = root.optJSONArray("results") ?: return@use
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        o.optString("artistName").trim().takeIf { it.isNotEmpty() }?.let { out.add(it) }
                    }
                }
            }
            if (out.isNotEmpty()) break
        }
        out.toList()
    }

    /** The artist's albums, as the cards the artist page shows. */
    suspend fun artistAlbums(name: String, limit: Int = 12): List<BrowseCard> = withContext(Dispatchers.IO) {
        val q = name.trim()
        if (q.length < 2) return@withContext emptyList()
        val term = URLEncoder.encode(q, "UTF-8")
        for (country in artistStorefronts(krStorefrontHasMusic)) {
            val url = "https://itunes.apple.com/search?term=$term&country=$country&media=music" +
                "&entity=album&attribute=artistTerm&limit=$limit&lang=ko_kr"
            val body = runCatching {
                Http.get(url).use { resp -> if (!resp.isSuccessful) "" else resp.body?.string().orEmpty() }
            }.getOrDefault("")
            val cards = parseAlbums(body, name)
            if (cards.isNotEmpty()) return@withContext cards
        }
        emptyList()
    }

    /** `results[]` of an album search. Pure for the tests. */
    fun parseAlbums(json: String, artist: String = ""): List<BrowseCard> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("results") ?: return emptyList()
        val out = ArrayList<BrowseCard>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("collectionName").trim()
            if (title.isEmpty()) continue
            val key = title.lowercase()
            if (!seen.add(key)) continue
            out.add(
                BrowseCard(
                    id = "itunes_album:" + o.optLong("collectionId"),
                    title = title,
                    subtitle = o.optString("artistName").ifBlank { artist },
                    thumbnail = artwork(o.optString("artworkUrl100").takeIf { it.isNotBlank() }),
                    pageType = "ALBUM"
                )
            )
        }
        return out
    }

    /**
     * The same song under another name.
     *
     * A Korean release is often in the lyric databases only under its English title (아일릿
     * "체포하겠어" is `ILLIT – NOT CUTE ANYMORE`), so the Korean search answers nothing while
     * the English one has a synced file. The US storefront spells the same recording with
     * its English title, so its answer is used as a second set of lyric queries.
     */
    /** The other names of [track] that were already looked up, so a retry pays nothing. */
    private val alternateCache = ConcurrentHashMap<String, List<Pair<String, String>>>()

    suspend fun alternateTitles(track: Track, durationMs: Long = 0L): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val seconds = (if (track.durationSec > 0) track.durationSec * 1000 else durationMs) / 1000
            val key = track.id + "|" + track.title + "|" + track.artist + "|" + seconds
            alternateCache[key]?.let { return@withContext it }
            val numeric = track.id.removePrefix("itunes:").takeIf { it.all { c -> c.isDigit() } }
            val term = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")
            // Four questions, none of them depending on another, all asked at the same time.
            // This lookup sits in front of the lyrics of a new song, so a second spent here
            // is a second without words on screen.
            val answers = coroutineScope {
                // 1. The record's own Apple id, read from the US storefront: its spelling of
                //    the same recording is the English original.
                val byId = numeric?.let { id -> async { storeLookup(listOf(id)) } }
                // 2. A US search with the same words; the store reads a Korean artist name.
                val byName = async { if (term.isBlank()) emptyList() else storeSearch(term, "us") }
                // 3. The artist's own shelf, sorted by length. "체포하겠어" (2:12) is
                //    `NOT CUTE ANYMORE` (2:12) by the same artist, and a title in another
                //    language cannot be matched by words - the length can.
                val byArtist = async {
                    if (track.artist.isBlank()) emptyList() else sameLength(
                        seconds,
                        storeSearch(track.artist, "us", limit = 50, attribute = "artistTerm")
                    )
                }
                // 4. When the row does not carry an Apple id: the Korean store names the
                //    record, and the US storefront then spells that id in English.
                val byKoreanId = async {
                    if (numeric != null) emptyList() else {
                        storeSearch(term, "kr").mapNotNull { numericId(it) }.take(2).let { ids ->
                            if (ids.isEmpty()) emptyList() else storeLookup(ids)
                        }
                    }
                }
                byArtist.await() + byId?.await().orEmpty() + byKoreanId.await() + byName.await()
            }
            return@withContext alternateNames(track, answers).also { names ->
                if (names.isNotEmpty()) alternateCache[key] = names
            }
        }

    /**
     * Of an artist's rows, the ones that are the same recording as [seconds]: a title in
     * another language cannot be matched by its words, its length can. A row with no length
     * is left in. Pure, so the rule can be tested.
     */
    fun sameLength(seconds: Long, rows: List<Track>): List<Track> {
        if (seconds <= 0) return emptyList()
        return rows.filter { it.durationSec <= 0 || abs(it.durationSec - seconds) <= 3 }
    }

    /** The rows the store answers for these Apple ids (the US storefront's spelling). */
    private fun storeLookup(ids: List<String>): List<Track> = runCatching {
        Http.get("https://itunes.apple.com/lookup?id=" + ids.joinToString(",") + "&country=us&lang=ko_kr")
            .use { resp -> if (resp.isSuccessful) parse(resp.body?.string().orEmpty()) else emptyList() }
    }.getOrDefault(emptyList())

    private fun storeSearch(
        term: String,
        country: String,
        limit: Int = 12,
        attribute: String? = null
    ): List<Track> = runCatching {
        val url = buildString {
            append("https://itunes.apple.com/search?term=")
            append(URLEncoder.encode(term, "UTF-8"))
            append("&country=").append(country)
            append("&media=music&entity=song&limit=").append(limit)
            if (attribute != null) append("&attribute=").append(attribute)
            append("&lang=ko_kr")
        }
        Http.get(url).use { resp ->
            if (resp.isSuccessful) parse(resp.body?.string().orEmpty()) else emptyList()
        }
    }.getOrDefault(emptyList())

    /**
     * The other names of [track] among the US store's rows for it. Pure, so the choice can
     * be tested without the network.
     */
    fun alternateNames(original: Track, storeRows: List<Track>): List<Pair<String, String>> {
        val out = LinkedHashSet<Pair<String, String>>()
        // The row's own earlier spelling comes first: it was this song's name before the
        // app localised it, so a lyric database is likelier to hold it than the store's
        // other-language title (v2.5.0).
        original.originalTitle?.takeIf { it.length >= 2 }?.let { old ->
            out.add(old to (original.originalArtist ?: original.artist))
        }
        storeRows.forEach { song -> addAlternate(out, original, song) }
        return out.toList().take(4)
    }

    private fun addAlternate(out: MutableSet<Pair<String, String>>, original: Track, song: Track) {
        if (song.title.isBlank()) return
        if (song.title.equals(original.title, true)) return
        // Only a row that is plausibly the same recording: the artist spelled in either
        // language ("아일릿(ILLIT)" against "ILLIT"), and a length that is not a different
        // edit of the song. A blank artist would otherwise pass the contains check.
        val mine = normalize(original.artist)
        val theirs = normalize(song.artist)
        val sameArtist = mine.isNotEmpty() && theirs.isNotEmpty() &&
            (theirs.contains(mine) || mine.contains(theirs))
        if (!sameArtist) return
        if (original.durationSec > 0 && song.durationSec > 0 &&
            abs(original.durationSec - song.durationSec) > 40
        ) return
        out.add(song.title to song.artist)
    }

    // ------------------------------------------------------------------
    // Matching a catalogue song to a playable video
    // ------------------------------------------------------------------

    private val noise = Regex(
        "\\b(official|video|music video|mv|m/v|lyric|lyrics|audio|visualizer|" +
            "remaster(ed)?|live|performance|version|ver\\.?|feat\\.?|ft\\.?|prod\\.?)\\b",
        RegexOption.IGNORE_CASE
    )

    fun normalize(value: String): String =
        value.lowercase()
            .replace(noise, " ")
            .replace(Regex("[\\[\\](){}'\"`,.!~·?/:;×‘’“”…&-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /**
     * How likely [candidate] is the video of [song]. Higher is better; a negative score
     * means "not this song". Pure so the choice can be tested without the network.
     */
    fun matchScore(song: Track, candidate: Track): Int {
        // The title is compared as letters, with Hangul read as Latin (v2.14.7): the store
        // names the Korean recording "Haru Haru" and the catalogue names it "하루하루",
        // and comparing the two spellings as they stand left the Korean original as no
        // match at all - which is how its Japanese rendition, titled "하루하루 Haru Haru",
        // became the only answer to the store's own name for the song.
        val songTitle = OfficialAudio.titleShape(normalize(song.title))
        val candTitle = OfficialAudio.titleShape(normalize(candidate.title))
        if (songTitle.isEmpty() || candTitle.isEmpty()) return -100
        var score = 0
        // Compared at whole words (v2.15.4): "눈" is the song in "눈 (Prod. by 기리보이)" and is
        // not the letters "nun" sitting inside "첫눈이 와 First Snow", which is another song.
        val relation = OfficialAudio.titleRelation(normalize(song.title), normalize(candidate.title))
        when (relation) {
            OfficialAudio.TitleRelation.WHOLE -> score += 60
            OfficialAudio.TitleRelation.PREFIX -> score += 40
            OfficialAudio.TitleRelation.CONTAINS -> score += 28
            OfficialAudio.TitleRelation.NONE -> {
                // Every meaningful word of the title has to be in the video title.
                val words = normalize(song.title).split(' ').filter { it.length > 1 }
                    .map { OfficialAudio.titleShape(it) }
                    .filter { it.isNotEmpty() }
                val hit = words.count { candTitle.contains(it) }
                if (words.isEmpty() || hit * 2 < words.size) return -100
                score += hit * 12
            }
        }
        // The album is the second witness that this upload is the row's own recording: the
        // Korean 하루하루 is on "Stand Up", the Japanese rendition the catalogue files under
        // "ALIVE", and the titles say the same words either way (v2.14.7).
        if (OfficialAudio.albumShape(song.album).isNotEmpty() &&
            OfficialAudio.albumShape(song.album) == OfficialAudio.albumShape(candidate.album)
        ) {
            score += 10
        }
        val artist = normalize(song.artist)
        if (artist.isNotEmpty()) {
            val uploader = normalize(candidate.artist)
            when {
                uploader.contains(artist) || artist.contains(uploader) -> score += 22
                OfficialAudio.sameArtistCredit(song.artist, candidate.artist) -> score += 22
                artist.split(' ').any { part -> part.length > 2 && uploader.contains(part) } -> score += 10
                else -> score -= 8
            }
        }
        // The upload itself: the official audio of the song, or a stage. A music show stage,
        // a fancam or a concert cut matches the title exactly (the stage words are even
        // stripped from the normalized title), which is how one of them used to be played
        // instead of the recording. It is now pushed far below every official upload.
        // v2.15.11: a studio-length lyric/audio video whose title names the artist is the
        // accepted second rank (after the released audio), not an unvouched upload.
        val gateTitle = candidate.uploadTitle ?: candidate.title
        val lyricVideo = OfficialAudio.lyricVideoForSong(song, candidate)
        score += if (lyricVideo) {
            OfficialAudio.lyricVideoScore(gateTitle)
        } else {
            OfficialAudio.score(
                gateTitle,
                uploaderOf(candidate),
                song.title,
                song.artist
            )
        }
        if (lyricVideo && artist.isNotEmpty() && OfficialAudio.titleNamesArtist(song.artist, gateTitle)) {
            score += 18
        }
        // v1.1.4: the YouTube Music catalogue's own video type — an Art Track (ATV /
        // MUSIC_AUDIO) is the released audio and beats everything at the same title match;
        // an official music video (OMV) is the video of the song, never the audio itself.
        if (OfficialAudio.isArtTrackRow(candidate)) score += 30
        if (OfficialAudio.isMusicVideoType(candidate.videoType)) score -= 18
        // The title is not the song: another artist's upload of the same name scored as the
        // exact match and played instead of it ("Monster", v2.10.0). An upload that names
        // somebody else is pushed below every answer rather than ranked below them. A
        // lyric/audio video's channel is the lyrics channel, so its artist was already
        // checked by its title in [OfficialAudio.lyricVideoForSong] (v2.15.11).
        if (!lyricVideo && OfficialAudio.contradictedBy(song, candidate)) score -= 140
        // A lyric video, a cover or a reaction is the same song but not the recording the
        // catalogue row describes; they were winning on a title match alone. (v2.15.11: a
        // lyric video that passed [lyricVideoForSong] is the accepted second rank, not
        // penalised.)
        if (!lyricVideo && (gateTitle.contains("가사", true) || gateTitle.contains("lyrics", true))) score -= 18
        if (candidate.title.contains("커버", true) || candidate.title.contains("cover", true)) score -= 14
        if (candidate.title.contains("리액션", true) || candidate.title.contains("reaction", true)) score -= 30
        if (candidate.title.contains("1시간", true) || candidate.title.contains("hour", true)) score -= 30
        if (candidate.kind == TrackKind.SHORT) score -= 60
        // The Japanese BAD is not the Korean BAD: another-language versions of the same
        // song scored exactly like the original and won whenever they happened to be the
        // sharper title match, so the listener heard a Japanese recording of a Korean
        // release (v2.8.0).
        if (OfficialAudio.isLocalized(candidate.title, song.title) &&
            !OfficialAudio.isLocalized(song.title)
        ) {
            score -= 45
        }
        if (song.durationSec > 0 && candidate.durationSec > 0) {
            val diff = abs(song.durationSec - candidate.durationSec)
            score += when {
                diff <= 3 -> 20
                diff <= 8 -> 12
                diff <= 20 -> 4
                diff > 90 -> -25
                else -> 0
            }
        }
        return score
    }

    /**
     * The uploader of a candidate, for the official-audio gate.
     *
     * A YouTube Music catalogue row carries no uploader at all ([Track.sourceChannel] is null):
     * its id is a released song and its artist column is the credit the label wrote, which
     * often spells a name differently from the store (v2.15.4: "강현준(Lil tachi), 김호진(HOTCHKISS)"
     * for the store's "릴타치 & 호치키스"). Handing that credit to the gate as if it were a
     * channel made the label's own recording look like an unvouched upload and dropped it.
     * Whether the row belongs to this song's artist is [OfficialAudio.contradictedBy]'s question.
     */
    fun uploaderOf(row: Track): String {
        val channel = row.sourceChannel
        if (!channel.isNullOrBlank()) return channel
        // A row built by a test or saved without a separate uploader may still carry the
        // channel's own name in the artist column ("아일릿 - Topic"): that is the uploader the
        // gate has to see, so the artist's topic suffix is still handed on.
        val artist = row.artist.trim()
        return if (OfficialAudio.isTopicChannel(artist)) artist else ""
    }

    /** The best candidate for [song], or null when nothing scores well enough. */
    fun pick(song: Track, candidates: List<Track>): Track? {
        // The uploader when the source knew it, and nothing at all when the row is a
        // catalogue's own released song - a row with no uploader that carries the song's own
        // artist is the catalogue's row, and its id is a released song, not an upload of one
        // (v2.14.4). Passing the artist name as if it were a channel made such a row look
        // like the artist's own upload, which is the tier a live clip shares.
        fun channelOf(row: Track): String = uploaderOf(row)
        val scored = candidates
            .filter { it.id.length == 11 && it.kind != TrackKind.SHORT }
            // The artist has to be this song's artist. A pop hit named "Monster" is not
            // eldon's "Monster", however exactly its title and its official audio match
            // (v2.10.0). A lyric/audio video's channel is the lyrics channel, not the
            // singer, so its artist is witnessed by its title instead (v2.15.11).
            .filterNot { OfficialAudio.contradictedBy(song, it) && !OfficialAudio.lyricVideoForSong(song, it) }
            // A stage recording is never the song: when the only uploads of it are stages,
            // the row is left unmatched and the queue moves on rather than playing a fan
            // recording of the song. The same goes for a backing track and, since 2.0.2,
            // for anything the app cannot vouch for at all - a cover, a re-upload, a clip
            // about the song. "유튜브에서 공식 음원만" is a filter, not a ranking: a live
            // stage used to be the fallback whenever the official audio was missing or
            // second in the list. v2.15.11: a studio-length lyric/audio video whose title
            // names the artist is accepted (second rank, below the released audio).
            .filter {
                OfficialAudio.isOfficialMusic(
                    it.title,
                    channelOf(it),
                    song.artist,
                    song.title
                ) || OfficialAudio.lyricVideoForSong(song, it) ||
                    // v2.15.12: for a version-titled song ("Luo Lei (Douyin Remix)") its
                    // re-upload of that same version is allowed too.
                    OfficialAudio.allowsVersionUpload(song, it)
            }
            // The original recording of the song, not its Japanese or English release: a
            // translation is only the answer when the row itself is one (v2.8.0). The album
            // and kana count too (v2.14.4): "하루하루" was playing from a Japanese rendition
            // whose title carried no English tag at all.
            .filter {
                !OfficialAudio.isForeignVersion(it.title, it.album.orEmpty(), song.title) ||
                    OfficialAudio.isLocalized(song.title)
            }
            .map { it to matchScore(song, it) }
            .filter { it.second >= 26 }
            // What can be vouched for as the recording first: the catalogue's own row, a
            // `- Topic` channel, an upload that says it is the audio, a distributor's
            // channel; then the label's or the artist's own video of it (v2.14.4). Only
            // then does the score decide. Passing the gate used to be enough, and an
            // artist-channel upload named after the song - a live clip, a performance cut -
            // passed it and scored above the plain audio of another upload.
            // v2.15.11: the released audio (0) > a studio-length lyric/audio video (1) >
            // another official upload (2) > the rest (3); a music video is never above them.
            .sortedWith(
                compareBy<Pair<Track, Int>> { (row, _) ->
                    OfficialAudio.searchPriority(row, song.title)
                }
                    .thenBy { (row, _) ->
                        OfficialAudio.sourceTierOf(row, channelOf(row), song.artist)
                    }
                    // v1.1.4: an Art Track (MUSIC_VIDEO_TYPE_ATV / MUSIC_AUDIO) leads its tier.
                    .thenByDescending { (row, _) -> OfficialAudio.isArtTrackRow(row) }
                    .thenByDescending {
                        // v2.15.7: only an uploader that may claim the recording (the artist's own
                        // channel, a Topic channel, a label) earns the audio word tie-break.
                        OfficialAudio.ownedAudio(it.first.title, channelOf(it.first), song.artist)
                    }
                    // A music video (its own OMV type or its title) never outranks the audio
                    // at the same tier (v2.15.5, video type added v1.1.4).
                    .thenBy { (row, _) -> if (OfficialAudio.isMusicVideoRow(row, song.title)) 1 else 0 }
                    .thenByDescending { it.second }
            )
        val best = scored.firstOrNull() ?: return null
        val chosen = best.first
        // Keep the catalogue's own cover and length: those are exact. Only the id has to
        // become a YouTube id so the stream resolver can play it.
        return chosen.copy(
            title = song.title,
            artist = song.artist,
            album = song.album ?: chosen.album,
            thumbnail = song.thumbnail ?: chosen.thumbnail,
            durationSec = if (song.durationSec > 0) song.durationSec else chosen.durationSec,
            kind = TrackKind.MUSIC,
            match = null,
            // The uploader's own words are kept beside the name the app shows, so a
            // remembered upload that turns out to be a performance can be recognised as one
            // (v2.14.4), and the candidate's own credit is kept for the remembered answer
            // to be judged by (v2.15.5).
            uploadTitle = chosen.title.takeIf { it.isNotBlank() },
            uploadArtist = chosen.artist.takeIf { it.isNotBlank() }
        )
    }

    /**
     * Finds the playable version of a catalogue song. Cached per title/artist.
     *
     * A song with no playable upload is an answer too and is remembered as [NO_MATCH], so
     * the search is not repeated for it. [find] is the phrase lookup, so a test can drive
     * the search without the network.
     */
    suspend fun match(
        song: Track,
        /** A tap on the song itself: a previous "nothing found" is asked about again. */
        ignoreNegative: Boolean = false,
        find: suspend (String) -> List<Track> = { phrase -> searchPhrase(phrase) }
    ): Track? = withContext(Dispatchers.IO) {
        if (!song.needsMatch) return@withContext song
        val key = (song.match ?: (song.title + " " + song.artist)).lowercase()
        matched[key]?.let { hit ->
            if (hit !== NO_MATCH) return@withContext hit
            val at = noMatchAt[key] ?: 0L
            if (!ignoreNegative && at > 0L && System.currentTimeMillis() - at < NO_MATCH_TTL_MS) {
                return@withContext null
            }
        }
        // The row is shown in Korean but the recording may only be uploaded under its
        // original name: every phrase the row knows is searched, and the best candidate of
        // all the answers wins. One request is still the common case.
        var answered = true
        val found = runCatchingCancellable {
            val candidates = ArrayList<Track>()
            var best: Track? = null
            for (phrase in matchPhrases(song)) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                candidates += find(phrase)
                best = pick(song, candidates)
                // A confident answer ends the search: no second request for the same song. A
                // remix or an acoustic version is not confident even when it scores well - the
                // other phrases are asked for the plain recording before settling on it.
                if (best != null && matchScore(song, best) >= 46 &&
                    !OfficialAudio.isRework(best.title, best.artist, song.title)
                ) break
            }
            best
        }.onFailure { answered = false }.getOrNull()
        // A lookup that failed is not an answer: only a search that ran to the end is kept,
        // so a network hiccup does not leave the song permanently unplayable.
        if (answered) {
            if (found != null) {
                matched[key] = found
                noMatchAt.remove(key)
            } else {
                matched[key] = NO_MATCH
                noMatchAt[key] = System.currentTimeMillis()
            }
        }
        found
    }

    /**
     * One phrase asked of YouTube, official catalogue first.
     *
     * YouTube Music only ever answers with released songs, so its `SONGS` search is the
     * first place the recording of a title can be; the general YouTube search is the second
     * chance, and the extractor the third. The general search is also where the stages and
     * the fancams live, which is why [pick] no longer accepts them as an answer (v2.0.2).
     */
    private suspend fun searchPhrase(phrase: String): List<Track> =
        InnerTube.officialSongSearch(phrase, limit = 12) { YouTubeSource.videoCandidates(phrase, limit = 12) }

    /**
     * Every phrase worth asking YouTube for this row, most specific first.
     *
     * The localised name, the original name the row came in under, and the name without
     * the bracket remarks are all real search keys; deduplicated so the usual row asks once.
     */
    fun matchPhrases(song: Track): List<String> {
        val out = LinkedHashSet<String>()
        song.match?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        listOf(song.title, song.artist).filter { it.isNotBlank() }.joinToString(" ").let { out.add(it) }
        song.alias?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        // The last phrase asks for the plain recording by name, which is the one query that
        // reliably surfaces an official audio upload over a remix of the same song.
        if (song.title.isNotBlank()) {
            out.add((song.title + " " + song.artist + " official audio").trim())
        }
        return out.toList().take(4)
    }

    /**
     * v2.15.12: another playable upload of the same song, leaving [excludeIds] out.
     *
     * When one videoId keeps failing with ERROR_CODE_IO_UNSPECIFIED the player asks for a
     * different upload instead of retrying the same broken id for ever. It searches the same
     * phrases as [match] and picks the best candidate that is not one of the ids already
     * tried, so a version-titled song can fall back to its other re-uploads.
     */
    suspend fun matchAlternate(
        song: Track,
        excludeIds: Set<String>,
        find: suspend (String) -> List<Track> = { phrase -> searchPhrase(phrase) }
    ): Track? = withContext(Dispatchers.IO) {
        val candidates = ArrayList<Track>()
        var best: Track? = null
        for (phrase in matchPhrases(song)) {
            val rows = kotlinx.coroutines.withTimeoutOrNull(ALTERNATE_PHRASE_TIMEOUT_MS) { find(phrase) }.orEmpty()
                .filter { it.id !in excludeIds }
            candidates += rows
            best = pick(song, candidates)
            if (best != null && matchScore(song, best) >= 46 &&
                !OfficialAudio.isRework(best.title, best.artist, song.title)
            ) break
        }
        best?.takeIf { it.id !in excludeIds }
    }

    fun forgetMatches() {
        matched.clear()
        noMatchAt.clear()
        cache.clear()
        charts.clear()
        alternateCache.clear()
    }
}
