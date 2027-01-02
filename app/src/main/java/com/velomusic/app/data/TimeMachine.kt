package com.velomusic.app.data

import java.util.Calendar

/**
 * The 나 탭's time machine, as a pure calculation: the songs that were played a lot once and
 * have not been heard for a while, and the years whose charts are worth going back to.
 *
 * It counts only real listens - the events the player writes while audio plays - so a song
 * that was skipped in the list, or only opened, never becomes a memory. Nothing is invented
 * for a listener who has no history: an empty answer is an empty answer, and the screen says
 * so.
 */
object TimeMachine {

    /** How long a song stays out of the way before it can come back as a memory. */
    const val QUIET_DAYS = 14

    /** A song heard once, months ago, was not "많이 듣던" - two listens is the floor. */
    const val MIN_PLAYS = 2

    /** A memory: the row as it can be played now, and what the history knew about it. */
    data class Memory(
        val track: Track,
        /** How many times it was heard, all of it. */
        val plays: Int,
        /** When it was last heard, epoch millis. */
        val lastAt: Long,
        /** Milliseconds heard across those listens. */
        val listenedMs: Long
    ) {
        val daysSince: Long get() = ((System.currentTimeMillis() - lastAt) / 86_400_000L).coerceAtLeast(0L)
    }

    /**
     * The songs of the time machine, most played first.
     *
     * [known] is what the library holds for an id right now (a downloaded file, a corrected
     * Korean title), used in place of the row the event carried so the song plays the way the
     * rest of the app shows it. A song heard to its end once and never again does not count:
     * the point is what was loved, not what was tried.
     */
    fun memories(
        events: List<PlayEvent>,
        known: Map<String, Track> = emptyMap(),
        now: Long = System.currentTimeMillis(),
        quietDays: Int = QUIET_DAYS,
        minPlays: Int = MIN_PLAYS,
        limit: Int = 30
    ): List<Memory> {
        val events = ListeningScope.visible(events)
        if (events.isEmpty() || limit <= 0) return emptyList()
        val quietBefore = now - quietDays.coerceAtLeast(0) * 86_400_000L
        val plays = HashMap<String, Int>()
        val last = HashMap<String, Long>()
        val heard = HashMap<String, Long>()
        val rows = HashMap<String, Track>()
        for (event in events) {
            val id = event.trackId.takeIf { it.isNotBlank() } ?: continue
            if (event.startedAt <= 0L) continue
            plays[id] = (plays[id] ?: 0) + 1
            last[id] = maxOf(last[id] ?: 0L, event.startedAt)
            heard[id] = (heard[id] ?: 0L) + event.listenedMs.coerceAtLeast(0L)
            if (id !in rows) rows[id] = event.asTrack()
        }
        val out = ArrayList<Memory>()
        for ((id, count) in plays) {
            if (count < minPlays) continue
            val at = last[id] ?: continue
            // Still being listened to: a song from this fortnight is not a memory yet.
            if (at > quietBefore) continue
            val track = known[id] ?: rows[id] ?: continue
            if (track.kind != TrackKind.MUSIC) continue
            out.add(Memory(track = track, plays = count, lastAt = at, listenedMs = heard[id] ?: 0L))
        }
        return out
            .sortedWith(
                compareByDescending<Memory> { it.plays }
                    .thenByDescending { it.listenedMs }
                    .thenBy { it.lastAt }
            )
            .take(limit)
    }

    /**
     * The years the picker offers: last year first, back to [oldest].
     *
     * The chart of a year is a thing that exists after the year has ended, so this year is
     * not in the list. The archive reaches the 1990s now - the listener asked to go back that
     * far - so the default is every finished year from 1990 to last year (v2.12.0).
     */
    fun years(
        now: Long = System.currentTimeMillis(),
        count: Int = 40,
        oldest: Int = 1990
    ): List<Int> {
        val calendar = Calendar.getInstance().apply { timeInMillis = now }
        val thisYear = calendar.get(Calendar.YEAR)
        val from = (thisYear - 1).coerceAtLeast(oldest)
        val to = (from - count + 1).coerceAtLeast(oldest)
        if (from < oldest) return emptyList()
        return (from downTo to).toList()
    }

    /** The decades the years fall into, newest first: 2020, 2010, …, 1990. */
    fun decades(years: List<Int>): List<Int> =
        years.map { it / 10 * 10 }.distinct().sortedDescending()

    /** The years inside one decade, newest first. */
    fun yearsIn(years: List<Int>, decade: Int): List<Int> =
        years.filter { it / 10 * 10 == decade }

    /** "1990년대" - a decade chip's own word. */
    fun decadeLabel(decade: Int): String = "${decade}년대"

    /** The playlist a kept time machine becomes: its own name, with the month it was saved. */
    fun saveName(now: Long = System.currentTimeMillis()): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = now }
        return "그때 많이 듣던 노래 · ${calendar.get(Calendar.MONTH) + 1}월"
    }

    /** "2015년 차트" - the name a year's playlist is saved under. */
    fun chartName(year: Int): String = "${year}년 차트"

    /** "12월 8일" - the quiet second line of the very first row. */
    fun dateLabel(at: Long): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = at }
        return "${calendar.get(Calendar.MONTH) + 1}월 ${calendar.get(Calendar.DAY_OF_MONTH)}일"
    }

    /** v2.15.35: how many Time Machine rows stand on the page before 더보기. */
    const val PREVIEW_COUNT = 5

    /** The rows the Time Machine shows: at most [PREVIEW_COUNT] until 더보기 is pressed. */
    fun visibleCount(total: Int, expanded: Boolean, limit: Int = PREVIEW_COUNT): Int =
        if (expanded) total.coerceAtLeast(0) else total.coerceIn(0, limit.coerceAtLeast(0))

    /** Whether the list has more rows than the collapsed page holds. */
    fun hasMore(total: Int, limit: Int = PREVIEW_COUNT): Boolean = total > limit.coerceAtLeast(0)

    /**
     * A finished year's chart built from the device's own listens (v2.15.35).
     *
     * The public era archive (Melon's 시대별 차트) only carries years it has finished
     * publishing - on 2027-01-02 it answered up to 2025 and returned an empty table for
     * 2026, which is the "2026이 안 불러와진다" report. When the public chart has nothing for
     * a year, the rows come from what the listener actually heard that year instead of an
     * error: most listened first, one row per track, playable like any chart row.
     */
    fun localYearChart(events: List<PlayEvent>, year: Int, limit: Int = 60): List<Track> {
        if (limit <= 0) return emptyList()
        val ofYear = ListeningScope.visible(events).filter {
            it.startedAt > 0L && it.listenedMs > 0L && yearOf(it.startedAt) == year &&
                it.trackId.length == 11
        }
        if (ofYear.isEmpty()) return emptyList()
        return ofYear
            .groupBy { it.trackId }
            .map { (id, rows) ->
                val first = rows.first()
                val ms = rows.sumOf { it.listenedMs }
                Triple(ms, rows.size, Track(
                    id = id,
                    title = first.title,
                    artist = first.artist,
                    album = first.album,
                    thumbnail = first.thumbnail,
                    durationSec = if (first.durationMs > 0L) first.durationMs / 1000L else 0L,
                    kind = runCatching { TrackKind.valueOf(first.kind) }.getOrDefault(TrackKind.MUSIC)
                ))
            }
            .sortedWith(compareByDescending<Triple<Long, Int, Track>> { it.first }
                .thenByDescending { it.second }
                .thenBy { it.third.title })
            .map { it.third }
            .take(limit)
    }

    /** The local calendar year of one timestamp. */
    private fun yearOf(at: Long): Int =
        Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR)
}

/** The row a listen describes, as it was when it played. */
fun PlayEvent.asTrack(): Track = Track(
    id = trackId,
    title = title,
    artist = artist,
    album = album,
    thumbnail = thumbnail,
    durationSec = if (durationMs > 0) durationMs / 1000L else 0L,
    kind = runCatching { TrackKind.valueOf(kind) }.getOrDefault(TrackKind.MUSIC),
    releasedAt = startedAt
)
