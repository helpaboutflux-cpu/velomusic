package com.velomusic.app.data

import java.util.Calendar

/**
 * The four periods the listening statistics page opens with (v2.15.35).
 *
 * The listener asked for exactly these four clean tabs - 전체 · 연도 · 월 · 오늘 - and for
 * the month's own numbers to stay apart from a single day's: inside 월 a picked date shows
 * ONLY that date, and the month's card is never mixed into the same screen.
 */
enum class StatsPeriod(val label: String) {
    ALL("전체"),
    YEAR("연도"),
    MONTH("월"),
    TODAY("오늘");

    companion object {
        fun of(name: String?): StatsPeriod = entries.firstOrNull { it.name == name } ?: ALL
    }
}

/**
 * Pure period arithmetic for the statistics page: which listens belong to a period, which
 * years the picker offers and what day a timestamp falls on. Kept out of the screen so a
 * unit test can check the isolation rules without a composition.
 */
object StatsScope {

    const val DAY_MS = 24L * 60 * 60 * 1000L

    /** Local midnight of the day [at] falls on. */
    fun startOfDay(at: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = at
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun yearOf(at: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Int {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = at
        return c.get(Calendar.YEAR)
    }

    fun monthOf(at: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Int {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = at
        return c.get(Calendar.MONTH)
    }

    /** True when [at] is inside the local calendar day that begins at [dayStart]. */
    fun inDay(at: Long, dayStart: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Boolean {
        val next = startOfDay(dayStart + 36L * 60 * 60 * 1000L, zone)
        return at >= dayStart && at < next
    }

    /**
     * The listens one period shows.
     *
     *  - ALL: every listen.
     *  - YEAR: the chosen year (the current year when none is chosen).
     *  - MONTH: when [dayStart] is set, ONLY that day's listens - never the whole month's;
     *    otherwise every listen of the month [now] falls in.
     *  - TODAY: the calendar day of [now] only.
     */
    fun eventsFor(
        period: StatsPeriod,
        events: List<PlayEvent>,
        now: Long,
        year: Int? = null,
        dayStart: Long? = null,
        zone: java.util.TimeZone = java.util.TimeZone.getDefault()
    ): List<PlayEvent> {
        val visible = ListeningScope.visible(events)
        return when (period) {
            StatsPeriod.ALL -> visible
            StatsPeriod.YEAR -> {
                val y = year ?: yearOf(now, zone)
                visible.filter { yearOf(it.startedAt, zone) == y }
            }
            StatsPeriod.MONTH -> {
                if (dayStart != null) {
                    visible.filter { inDay(it.startedAt, dayStart, zone) }
                } else {
                    val y = yearOf(now, zone)
                    val m = monthOf(now, zone)
                    visible.filter {
                        yearOf(it.startedAt, zone) == y && monthOf(it.startedAt, zone) == m
                    }
                }
            }
            StatsPeriod.TODAY -> {
                val start = startOfDay(now, zone)
                visible.filter { inDay(it.startedAt, start, zone) }
            }
        }
    }

    /** The years that actually have listens, newest first (the current year included). */
    fun years(events: List<PlayEvent>, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): List<Int> {
        val found = LinkedHashSet<Int>()
        found.add(yearOf(now, zone))
        ListeningScope.visible(events)
            .filter { it.startedAt > 0L }
            .map { yearOf(it.startedAt, zone) }
            .forEach { found.add(it) }
        return found.sortedDescending()
    }

    /** A short label for a chosen day: "오늘", "어제" or "1/2 (금)". */
    fun dayChipLabel(dayStart: Long, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val today = startOfDay(now, zone)
        if (dayStart == today) return "오늘"
        val yesterday = startOfDay(today - 36L * 60 * 60 * 1000L, zone)
        if (dayStart == yesterday) return "어제"
        val c = Calendar.getInstance(zone)
        c.timeInMillis = dayStart
        val week = listOf("일", "월", "화", "수", "목", "금", "토")
        return "${c.get(Calendar.MONTH) + 1}/${c.get(Calendar.DAY_OF_MONTH)} " +
            "(${week[c.get(Calendar.DAY_OF_WEEK) - 1]})"
    }
}
