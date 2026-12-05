package com.velomusic.app.player

import com.velomusic.app.data.Track

/**
 * Turns the list the listener tapped into the list the player may be handed.
 *
 * A catalogue row (iTunes) carries a catalogue id and only becomes playable once it has
 * been matched to a YouTube video. Handing that id to ExoPlayer means a `velo://audio/itunes:…`
 * uri, a failed resolve in the loading thread and a queue whose index no longer lines up
 * with the list on screen - the old app closed on exactly that path. So the plan keeps the
 * full list for the UI and gives the player only the rows that can actually play, together
 * with the index that row has in that shorter list.
 *
 * Pure on purpose: the mapping rules are unit-tested without a player.
 */
object QueuePlan {

    /** A YouTube video id. Anything else (a catalogue id, a browse id, blank) cannot play. */
    private val videoId = Regex("^[A-Za-z0-9_-]{11}$")

    fun isPlayableId(id: String): Boolean = videoId.matches(id)

    /** A local file or a row whose stream is already located on YouTube. */
    fun isPlayable(track: Track): Boolean =
        track.id.isNotBlank() && (track.isLocal || (!track.needsMatch && isPlayableId(track.id)))

    data class Plan(
        /** What the queue pane shows: the full list, one row per id. */
        val queue: List<Track>,
        /** Index of the row that was asked for, in [queue]. */
        val startIndex: Int,
        /** Index of that row among the playable rows handed to the player, or -1. */
        val playerStartIndex: Int
    ) {
        val startTrack: Track? get() = queue.getOrNull(startIndex)
        val empty: Boolean get() = queue.isEmpty()
    }

    fun of(list: List<Track>, startIndex: Int): Plan {
        val queue = list.filterIndexed { index, track ->
            track.id.isNotBlank() && list.indexOfFirst { it.id == track.id } == index
        }
        if (queue.isEmpty()) return Plan(emptyList(), 0, -1)
        val wanted = list.getOrNull(startIndex)?.id
        val start = queue.indexOfFirst { it.id == wanted }.let { if (it >= 0) it else 0 }
        val playableBefore = queue.take(start).count { isPlayable(it) }
        val playerStart = if (isPlayable(queue[start])) playableBefore else -1
        return Plan(queue, start, playerStart)
    }

    /**
     * Where a newly resolved row belongs in the player timeline: the number of playable
     * rows above it. Rows that are resolved one after another land in list order, so this
     * is exact as long as earlier rows were resolved first.
     */
    fun playerPositionOf(queue: List<Track>, index: Int): Int =
        queue.take(index.coerceIn(0, queue.size)).count { isPlayable(it) }

    /** What the player shows behind the current row: recommendations, or the list itself. */
    fun recommendationsFor(queue: List<Track>, index: Int): List<Track> {
        val current = queue.getOrNull(index) ?: return emptyList()
        return queue.drop(index + 1).filter { isPlayable(it) && it.id != current.id }
    }
}
