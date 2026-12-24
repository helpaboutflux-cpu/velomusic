package dev.lelonio.square.velo.data

import java.util.Calendar

/**
 * What this month looked like, and what the library has never forgotten.
 *
 * Every field is read from real records: the [PlayEvent]s that were counted while audio
 * played, the like timestamps that were stored the moment a heart was pressed, and the
 * creation time of each playlist. The summary is pure, so the statistics screen, the "나"
 * tab and the tests all read the same numbers.
 */
data class MonthDigest(
    /** "2026-12". */
    val key: String = "",
    /** "12월". */
    val label: String = "",
    /** The first song this month, and when it was heard. */
    val firstListen: PlayEvent? = null,
    /** The last song this month, and when. */
    val lastListen: PlayEvent? = null,
    /** This month's most played songs. */
    val topTracks: List<ListenCount> = emptyList(),
    /** Distinct songs heard this month. */
    val distinctTracks: Int = 0,
    val plays: Int = 0,
    val totalMs: Long = 0L,
    /** The first song ever heard on this account, and the day it was heard. */
    val firstEverListen: PlayEvent? = null,
    /** Songs liked during this month, newest first. */
    val liked: List<Track> = emptyList(),
    /** Playlists made during this month, newest first. */
    val newPlaylists: List<Playlist> = emptyList(),
    val allLiked: Int = 0,
    val allTracks: Int = 0,
    val allPlays: Int = 0,
    val allPlaylists: Int = 0
) {
    val hasMonth: Boolean get() = firstListen != null || lastListen != null || plays > 0
}

object Monthly {

    fun monthKey(now: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        return "%04d-%02d".format(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
    }

    fun monthLabel(now: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        return "${cal.get(Calendar.MONTH) + 1}월"
    }

    /** Local midnight on the first of the month [at] belongs to. */
    fun monthStart(at: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = at
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun of(state: LibraryState, now: Long = System.currentTimeMillis()): MonthDigest {
        val start = monthStart(now)
        val listened = ListeningScope.visible(state.playEvents).filter { it.listenedMs > 0 }
        val thisMonth = listened.filter { it.startedAt >= start }
        val first = thisMonth.minByOrNull { it.startedAt }
        val last = thisMonth.maxByOrNull { it.startedAt }

        val byTrack = LinkedHashMap<String, ListenCount>()
        for (e in thisMonth) {
            // Only official music is ranked; a general YouTube video is not this month's song.
            if (!OfficialMusic.isSong(e)) continue
            val key = e.trackId.ifBlank { e.title }
            val current = byTrack[key]
            byTrack[key] = if (current == null) {
                ListenCount(
                    name = e.title,
                    ms = e.listenedMs,
                    thumbnail = e.thumbnail,
                    count = 1,
                    trackId = e.trackId,
                    artist = e.artist
                )
            } else {
                current.copy(ms = current.ms + e.listenedMs, count = current.count + 1)
            }
        }
        val top = byTrack.values.sortedByDescending { it.ms }.take(5)

        val liked = state.favorites
            .filter { (state.likedTimes[it.id] ?: 0L) >= start }
            // 좋아하는 곡은 공식 음악만: a YouTube video that was liked is the listener's
            // bookmark, not a song of this month's list (v2.10.0).
            .filter { OfficialMusic.isSong(it) }
            .sortedByDescending { state.likedTimes[it.id] ?: 0L }
        val newPlaylists = state.playlists
            .filter { it.createdAt >= start }
            .sortedByDescending { it.createdAt }

        val allTrackKeys = listened.mapTo(HashSet()) { it.trackId.ifBlank { it.title } }

        return MonthDigest(
            key = monthKey(now),
            label = monthLabel(now),
            firstListen = first,
            lastListen = last,
            topTracks = top,
            distinctTracks = byTrack.size,
            plays = thisMonth.size,
            totalMs = thisMonth.sumOf { it.listenedMs },
            firstEverListen = listened.minByOrNull { it.startedAt },
            liked = liked,
            newPlaylists = newPlaylists,
            allLiked = state.favorites.size,
            allTracks = allTrackKeys.size,
            allPlays = listened.size,
            allPlaylists = state.playlists.size
        )
    }
}
