package dev.lelonio.square.velo.data

import java.util.Calendar

/**
 * When a playlist was saved, and how that time is written (v2.12.0).
 *
 * The listener asked to see the day and hour a list went into the library - "저장한 날짜와
 * 시간" - and to have it printed small under the title of a kept chart. A chart is saved
 * again whenever it changes, so the stamp is the last save, not the first.
 *
 * Every list saved before this record existed has no time of its own. Rather than invent
 * one, the app answers with the month the statistics remember for its songs: "2015년 3월
 * 무렵", which is what the listener said would be enough for the old lists.
 *
 * Pure, so a test can hold the wording still.
 */
object PlaylistStamp {

    /** The marker of a chart kept in the library ("chart:top100", "chart:year:2015"). */
    const val CHART_PREFIX = "chart:"

    /** The marker of the TOP 100 chart, the one that is refreshed as it changes. */
    const val TOP100 = "chart:top100"

    /** The marker of one finished year's chart ("chart:year:1995"). */
    fun yearSource(year: Int): String = "chart:year:$year"

    /** True for a chart of the public service, whichever year it belongs to. */
    fun isChart(playlist: Playlist): Boolean =
        playlist.sourceId?.startsWith(CHART_PREFIX) == true

    /** True for the live TOP 100 list, the one a save refreshes in place. */
    fun isTop100(playlist: Playlist): Boolean = playlist.sourceId == TOP100

    /** The year a kept year chart belongs to, or null for any other list. */
    fun chartYear(playlist: Playlist): Int? {
        val source = playlist.sourceId ?: return null
        if (!source.startsWith(CHART_PREFIX + "year:")) return null
        return source.removePrefix(CHART_PREFIX + "year:").toIntOrNull()
    }

    /**
     * The moment this list was last saved: its own record, or its creation for a list that
     * never had one, or 0 when neither is known.
     */
    fun savedAt(playlist: Playlist): Long = when {
        playlist.savedAt > 0L -> playlist.savedAt
        playlist.createdAt > 0L -> playlist.createdAt
        else -> 0L
    }

    /** "12월 10일 14:32" - the small line under a saved chart's title. */
    fun short(at: Long): String {
        if (at <= 0L) return ""
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        return "%d월 %d일 %02d:%02d".format(
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )
    }

    /** "2026년 12월 10일 14:32" - the 세부 정보 sheet's own line. */
    fun full(at: Long): String {
        if (at <= 0L) return ""
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        return "%d년 %d월 %d일 %02d:%02d".format(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )
    }

    /** "2026년 3월" - the month a list with no record is remembered by. */
    fun month(at: Long): String {
        if (at <= 0L) return ""
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        return "%d년 %d월".format(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
    }

    /**
     * The earliest listen the statistics hold for any song of this list, or 0.
     *
     * A list saved before the app kept a time still has its songs, and those songs were
     * heard: the first of them is a month the listener can recognise. Nothing is returned
     * for a list with no listen at all.
     */
    fun historyMonth(playlist: Playlist, events: List<PlayEvent>): Long {
        val ids = playlist.tracks.mapTo(HashSet()) { it.id }.filter { it.isNotBlank() }.toSet()
        if (ids.isEmpty() || events.isEmpty()) return 0L
        return events.asSequence()
            .filter { it.trackId in ids && it.startedAt > 0L }
            .minOfOrNull { it.startedAt } ?: 0L
    }

    /**
     * The words a saved chart carries under its title: the day and hour of the save, or -
     * for a list that predates the record - the month its songs were first heard.
     */
    fun chartNote(playlist: Playlist, events: List<PlayEvent> = emptyList()): String {
        val at = savedAt(playlist)
        if (at > 0L) return "${short(at)} 저장"
        val heard = historyMonth(playlist, events)
        return if (heard > 0L) "${month(heard)} 무렵 저장" else ""
    }
}
