package com.velomusic.app.net

import com.velomusic.app.data.SettingsStore.ChartSource
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * The chart the app shows, from whichever service the listener chose.
 *
 * Melon is read from its public TOP 100 page: the same list a Korean listener sees on
 * melon.com, rank for rank, with the album art the page already draws. Apple's feed is
 * the one [ITunes] has always used. Whichever source refuses or comes back empty falls
 * back to the other, so the chart is never a blank shelf because one service changed its
 * markup; the fallback is reported in the answer so the screen can say where it came from.
 */
object Charts {

    data class Answer(val tracks: List<Track>, val source: ChartSource, val fallback: Boolean)

    private data class Cached(val at: Long, val answer: Answer)

    private val cache = ConcurrentHashMap<String, Cached>()
    private const val TTL_MS = 30L * 60 * 1000

    private const val MELON_URL = "https://www.melon.com/chart/index.htm"

    /**
     * Melon's 시대별 차트, the list fragment the page's own script loads into its table.
     *
     * The page itself is a column about the year; the ranked songs live behind this second
     * request (`moved=Y`), which is the same table markup as the live TOP 100 and so is read
     * by the same [parseMelon]. [genre] is `KPOP` for the Korean chart and `POP` for the
     * overseas one.
     */
    private const val MELON_YEAR_URL =
        "https://www.melon.com/chart/age/list.htm?idx=1&chartType=YE&chartGenre=%s&chartDate=%d&moved=Y"
    /** The desktop page answers in one request; the mobile host redirects and empties. */
    private const val DESKTOP_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** The chart, cached for half an hour so every home frame does not re-read Melon. */
    suspend fun top(source: ChartSource, limit: Int = 100, force: Boolean = false): Answer =
        withContext(Dispatchers.IO) {
            val key = "${source.name}:$limit"
            cache[key]?.let { row ->
                if (!force && System.currentTimeMillis() - row.at < TTL_MS) return@withContext row.answer
            }
            // A chart that will not answer in ten seconds is a chart that is not coming:
            // the other service is asked instead, so a home screen never waits on a page.
            val primary = runCatching {
                kotlinx.coroutines.withTimeout(10_000) { fetch(source, limit) }
            }.getOrDefault(emptyList())
            val answer = if (primary.isNotEmpty()) {
                Answer(primary, source, false)
            } else {
                val other = if (source == ChartSource.Melon) ChartSource.AppleMusic else ChartSource.Melon
                val second = runCatching {
                    kotlinx.coroutines.withTimeout(8_000) { fetch(other, limit) }
                }.getOrDefault(emptyList())
                if (second.isNotEmpty()) Answer(second, other, true) else Answer(emptyList(), source, false)
            }
            if (answer.tracks.isNotEmpty()) cache[key] = Cached(System.currentTimeMillis(), answer)
            answer
        }

    /** Drops every cached chart: asked when the listener changes the chart source. */
    fun invalidate() = cache.clear()

    /**
     * A finished year's chart, from Melon's own 시대별 차트.
     *
     * The time machine asks for a year the listener picks (2014, 2015, …) and this is the
     * only public path that still answers for it: Apple's feed and every TOP 100 endpoint are
     * about today. The rows come back in the app's usual catalogue shape - a Melon song id and
     * a `match` phrase - so the first tap resolves them to a playable stream like any chart
     * row. A year is read once and kept for the session; Melon does not change a finished
     * year.
     */
    suspend fun year(year: Int, genre: String = "KPOP", limit: Int = 100): List<Track> =
        withContext(Dispatchers.IO) {
            val key = "year:$genre:$year:$limit"
            cache[key]?.let { return@withContext it.answer.tracks }
            val html = runCatching {
                kotlinx.coroutines.withTimeout(12_000) {
                    Http.get(
                        MELON_YEAR_URL.format(genre, year),
                        mapOf(
                            "Accept" to "text/html,application/xhtml+xml",
                            "Accept-Language" to "ko-KR,ko;q=0.9",
                            "Referer" to "https://www.melon.com/chart/age/index.htm"
                        ),
                        DESKTOP_AGENT
                    ).use { resp -> if (!resp.isSuccessful) "" else resp.body?.string().orEmpty() }
                }
            }.getOrDefault("")
            val rows = parseMelon(html, limit)
            if (rows.isNotEmpty()) {
                cache[key] = Cached(
                    System.currentTimeMillis(),
                    Answer(rows, ChartSource.Melon, false)
                )
            }
            rows
        }

    private suspend fun fetch(source: ChartSource, limit: Int): List<Track> = when (source) {
        ChartSource.Melon -> melon(limit)
        ChartSource.AppleMusic -> ITunes.topSongs(limit)
    }

    /**
     * Melon's TOP 100. The page is one table; each song is a `tr` whose first cell carries
     * `data-song-no`, then the rank, the album image, the title (`rank01`), the artist
     * (`rank02`) and the album name (`rank03`). Reading it with a few narrow expressions
     * keeps the parser independent of the rest of the markup.
     */
    suspend fun melon(limit: Int = 100): List<Track> {
        val html = Http.get(
            MELON_URL,
            mapOf("Accept" to "text/html,application/xhtml+xml", "Accept-Language" to "ko-KR,ko;q=0.9"),
            DESKTOP_AGENT
        ).use { resp ->
            if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
        }
        return parseMelon(html, limit)
    }

    /** Pure: the page's text in, the rows out. Kept apart so a test can hold it still. */
    fun parseMelon(html: String, limit: Int = 100): List<Track> {
        if (html.isBlank() || !html.contains("rank01")) return emptyList()
        val rows = Regex("""<tr[^>]*class="[^"]*lst\d*[^"]*"[^>]*>""").findAll(html).toList()
        if (rows.isEmpty()) return emptyList()
        val out = ArrayList<Track>(limit)
        rows.forEachIndexed { index, match ->
            if (out.size >= limit) return@forEachIndexed
            val start = match.range.first
            val end = rows.getOrNull(index + 1)?.range?.first ?: (start + 9000).coerceAtMost(html.length)
            val block = html.substring(start, end)
            val songNo = Regex("""data-song-no="(\d+)"""").find(block)?.groupValues?.getOrNull(1).orEmpty()
            val title = Regex("""class="ellipsis rank01"[^>]*>[\s\S]*?<a[^>]*>([^<]+)</a>""")
                .find(block)?.groupValues?.getOrNull(1)?.clean()?.takeIf { it.isNotBlank() }
                ?: return@forEachIndexed
            val artist = Regex("""class="ellipsis rank02"[^>]*>[\s\S]*?<a[^>]*>([^<]+)</a>""")
                .find(block)?.groupValues?.getOrNull(1)?.clean().orEmpty()
            val album = Regex("""class="ellipsis rank03"[^>]*>[\s\S]*?<a[^>]*>([^<]+)</a>""")
                .find(block)?.groupValues?.getOrNull(1)?.clean()?.takeIf { it.isNotBlank() }
            val picture = Regex("""<img[^>]*src="(https://cdnimg\.melon\.co\.kr/[^"]+)"""")
                .find(block)?.groupValues?.getOrNull(1)
                ?.replace(Regex("""/melon/resize/\d+/quality/\d+/optimize"""), "")
                ?.replace("/melon/resize/120/quality/80/optimize", "")
            out.add(
                Track(
                    id = "melon:" + songNo.ifBlank { "$index-$title" },
                    title = title,
                    artist = artist.ifBlank { "Various Artists" },
                    album = album,
                    thumbnail = picture,
                    durationSec = 0L,
                    kind = TrackKind.MUSIC,
                    match = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
                )
            )
        }
        return out
    }

    /**
     * The cell's text as a font draws it. Melon writes an apostrophe as a hex entity
     * (`&#x27;`), which used to reach the title row as those eight characters (v2.9.0);
     * the shared decoder knows every form the page uses.
     */
    private fun String.clean(): String = com.velomusic.app.data.HtmlText.decode(this)

    /**
     * The words under 인기 검색어, taken from the chart that is actually shown: the artists
     * of the top rows and the names of the songs at number one, in chart order. Nothing is
     * invented, and nothing comes from this device's own history.
     */
    fun popularTerms(tracks: List<Track>, limit: Int = 6): List<String> {
        val out = LinkedHashSet<String>()
        tracks.take(20).forEach { track ->
            val artist = track.artist.trim()
            if (artist.isNotBlank() && !artist.equals("Various Artists", true)) out.add(artist)
            if (out.size >= limit) return@forEach
        }
        tracks.take(10).forEach { track ->
            val title = track.title.trim()
            if (title.isNotBlank() && title.length <= 24) out.add(title)
        }
        return out.take(limit)
    }
}
