package com.velomusic.app.moment

import com.velomusic.app.data.Genres
import com.velomusic.app.data.ListeningScope
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.Track
import java.util.Calendar
import java.util.Locale

/*
 * The year, told as a story.
 *
 * Everything the Moment 2026 story shows is worked out here, in plain Kotlin, from the
 * listens the app actually recorded - so a scene never counts something the listener did
 * not hear, and every number can be checked in a unit test without a screen.
 */

/** An artist on the year's page. */
data class YearArtist(
    val name: String,
    val art: String?,
    val plays: Int,
    val minutes: Long,
    /** The artist's own most played song, when the library knew one. */
    val topSongId: String = ""
)

/** A song on the year's page. */
data class YearSong(
    val title: String,
    val artist: String,
    val art: String?,
    val plays: Int,
    val minutes: Long,
    val id: String = ""
)

/** An album on the year's page. */
data class YearAlbum(
    val title: String,
    val artist: String,
    val art: String?,
    val plays: Int
)

/** A genre and its share of the year. */
data class YearGenre(val name: String, val share: Float, val minutes: Long, val art: String?)

/** The artist who held number one for months in a row. */
data class YearStreak(
    val artist: String,
    val art: String?,
    val months: Int,
    val firstMonth: Int,
    val lastMonth: Int
)

/**
 * One year of listening, in the shape the story's pages read.
 */
data class YearMoment(
    val year: Int,
    val minutes: Long,
    val plays: Int,
    val songCount: Int,
    val artistCount: Int,
    val distinctDays: Int,
    val biggestDayLabel: String,
    val biggestDayMinutes: Long,
    val topArtists: List<YearArtist>,
    val topSongs: List<YearSong>,
    val topAlbums: List<YearAlbum>,
    val genres: List<YearGenre>,
    val streak: YearStreak?,
    /** The year's covers, as the opening's four rows stream them past. */
    val covers: List<String?>,
    /** A circle for every artist the story floats by. */
    val bubbleArtists: List<String?>,
    /** The two diagonal lanes of the album cascade. */
    val cascadeCovers: List<String?>,
    /** The deck's spare covers, for the songs that have no art of their own. */
    val songCovers: List<String?>
) {
    val isEmpty: Boolean get() = plays == 0 || minutes <= 0L

    /** "2026" as the page prints it. */
    val yearLabel: String get() = year.toString()
}

object YearMomentBuilder {

    /** One month's own winner, for the streak. */
    data class MonthWinner(val month: Int, val artist: String, val art: String?, val ms: Long)

    fun build(events: List<PlayEvent>, year: Int): YearMoment {
        val ofYear = ListeningScope.visible(events).filter { yearOf(it.startedAt) == year && it.listenedMs > 0 }
        val day = ofYear.groupBy { dayKey(it.startedAt) }
            .mapValues { (_, list) -> list.sumOf { it.listenedMs } }
        val biggestDay = day.maxByOrNull { it.value }

        val artists = ofYear.groupBy { it.artist.ifBlank { "알 수 없음" } }
            .map { (name, list) ->
                val topSong = list.groupBy { it.trackId.ifBlank { it.title } }
                    .maxByOrNull { (_, rows) -> rows.sumOf { it.listenedMs } }
                YearArtist(
                    name = name,
                    art = list.firstNotNullOfOrNull { it.thumbnail },
                    plays = list.size,
                    minutes = list.sumOf { it.listenedMs } / 60_000L,
                    topSongId = topSong?.value?.firstOrNull()?.trackId.orEmpty()
                )
            }
            .sortedByDescending { it.minutes }

        val songs = ofYear.groupBy { it.trackId.ifBlank { it.title } }
            .map { (id, list) ->
                YearSong(
                    title = list.first().title,
                    artist = list.first().artist,
                    art = list.firstNotNullOfOrNull { it.thumbnail },
                    plays = list.size,
                    minutes = list.sumOf { it.listenedMs } / 60_000L,
                    id = if (id.length == 11) id else ""
                )
            }
            .sortedByDescending { it.minutes }

        val albums = ofYear.filter { !it.album.isNullOrBlank() }
            .groupBy { it.album.orEmpty() }
            .map { (album, list) ->
                YearAlbum(
                    title = album,
                    artist = list.first().artist,
                    art = list.firstNotNullOfOrNull { it.thumbnail },
                    plays = list.size
                ) to list.sumOf { it.listenedMs }
            }
            .sortedByDescending { it.second }
            .map { it.first }

        val genreTotals = Genres.top(ofYear, 8)
        val totalMs = ofYear.sumOf { it.listenedMs }.coerceAtLeast(1L)
        val genres = genreTotals.map { (name, ms) ->
            YearGenre(
                name = name,
                share = (ms.toFloat() / totalMs).coerceIn(0f, 1f),
                minutes = ms / 60_000L,
                art = ofYear.firstOrNull { Genres.of(it) == name }?.thumbnail
            )
        }

        // Every month's own winner, then the longest run of the same artist at the top that
        // ends with the last month the year has.
        val winners = monthlyWinners(ofYear)
        val streak = runStreak(winners)

        val covers = songs.mapNotNull { it.art }.distinct().take(12)
        val bubbleArtists = artists.mapNotNull { it.art }.distinct().take(12)
        val cascade = (albums.mapNotNull { it.art } + covers).distinct().take(14)
        val songCovers = covers.ifEmpty { listOf(null) }

        return YearMoment(
            year = year,
            minutes = ofYear.sumOf { it.listenedMs } / 60_000L,
            plays = ofYear.size,
            songCount = songs.size,
            artistCount = artists.size,
            distinctDays = day.size,
            biggestDayLabel = biggestDay?.let { dayLabel(it.key) }.orEmpty(),
            biggestDayMinutes = (biggestDay?.value ?: 0L) / 60_000L,
            topArtists = artists.take(10),
            topSongs = songs.take(10),
            topAlbums = albums.take(6),
            genres = genres,
            streak = streak,
            covers = covers.ifEmpty { listOf(null) },
            bubbleArtists = bubbleArtists.ifEmpty { covers.ifEmpty { listOf(null) } },
            cascadeCovers = cascade.ifEmpty { listOf(null) },
            songCovers = songCovers
        )
    }

    /** The year's months, each with its own most listened artist. */
    fun monthlyWinners(events: List<PlayEvent>): List<MonthWinner> {
        val byMonth = LinkedHashMap<Int, MutableMap<String, Long>>()
        val artOf = HashMap<String, String?>()
        for (e in events) {
            val cal = Calendar.getInstance().apply { timeInMillis = e.startedAt }
            val month = cal.get(Calendar.MONTH)
            val artist = e.artist.ifBlank { "알 수 없음" }
            byMonth.getOrPut(month) { LinkedHashMap() }[artist] =
                (byMonth[month]?.get(artist) ?: 0L) + e.listenedMs
            if (!artOf.containsKey(artist)) artOf[artist] = e.thumbnail
        }
        return byMonth.entries.sortedBy { it.key }.map { (month, sum) ->
            val top = sum.entries.maxByOrNull { it.value }!!
            MonthWinner(month, top.key, artOf[top.key], top.value)
        }
    }

    /**
     * The longest run of consecutive months with the same artist at the top, somewhere in
     * the year, and only when it is at least two months (one month is not a streak).
     */
    fun runStreak(winners: List<MonthWinner>): YearStreak? {
        if (winners.size < 2) return null
        var bestStart = -1
        var bestLength = 0
        var start = 0
        for (i in 1..winners.size) {
            val continues = i < winners.size &&
                winners[i].artist == winners[start].artist &&
                winners[i].month == winners[i - 1].month + 1
            if (!continues) {
                val length = i - start
                // The longest run of months wins; a later run wins a tie, since the most
                // recent streak is the one the listener remembers.
                if (length >= bestLength) {
                    bestLength = length
                    bestStart = start
                }
                start = i
            }
        }
        if (bestStart < 0 || bestLength < 2) return null
        val first = winners[bestStart]
        val last = winners[bestStart + bestLength - 1]
        return YearStreak(
            artist = first.artist,
            art = first.art,
            months = bestLength,
            firstMonth = first.month + 1,
            lastMonth = last.month + 1
        )
    }

    fun yearOf(at: Long): Int = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR)

    /** A day of the local calendar as `month * 100 + day`, so two listens on one evening share it. */
    fun dayKey(at: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        return (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
    }

    /** "5.01" from that key. */
    fun dayLabel(key: Int): String =
        "${key / 100}." + (key % 100).toString().padStart(2, '0')

    /** A playable track for a story selection, when one can be rebuilt from the year. */
    fun trackOf(song: YearSong): Track? =
        if (song.id.isBlank()) null
        else Track(id = song.id, title = song.title, artist = song.artist, thumbnail = song.art)

    /** "1,234" with the locale's own grouping. */
    fun number(value: Long): String = java.text.NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)
}

/**
 * The story's short tag for a year, e.g. "Moment 27" (v2.15.35).
 *
 * Every place the story prints its own name (intro band, hero mark, outro, receipt, saved
 * film) reads this from the year it describes instead of a hardcoded "26", so 2027 opens
 * as Moment 27 and every later year rolls on its own.
 */
fun momentTag(year: Int): String = "Moment ${((year % 100) + 100) % 100}"
