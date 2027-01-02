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
        // One row per id, and one row per song: the radio can hand over the same track as a
        // finished YouTube row and as a catalogue row still waiting for its stream, and the
        // queue then showed the song twice - once playing and once as "음원 찾는 중"
        // (v2.9.0). The resolved row wins, because it is the one that can play.
        val unique = list.filter { it.id.isNotBlank() }.distinctBy { it.id }
        val playableKeys = unique.filter { isPlayable(it) }.mapTo(HashSet()) { songKey(it) }
        // One row per song, played rows included: a queue built from two shelves - an
        // English title from the store and its Korean spelling from YouTube - held one song
        // twice, and the list showed it twice (v2.10.0). The first row of a song is kept, and
        // the row that was tapped is found by its song when its own copy was the second one.
        val queue = ArrayList<Track>(unique.size)
        val seen = HashSet<String>(unique.size)
        for (row in unique) {
            val key = songKey(row)
            if (isPlayable(row)) {
                if (!seen.add(key)) continue
            } else if (key in playableKeys) {
                continue
            }
            queue.add(row)
        }
        if (queue.isEmpty()) return Plan(emptyList(), 0, -1)
        val wanted = list.getOrNull(startIndex)
        val start = queue.indexOfFirst { it.id == wanted?.id }
            .takeIf { it >= 0 }
            ?: wanted?.let { row -> queue.indexOfFirst { songKey(it) == songKey(row) } }
                ?.takeIf { it >= 0 }
            ?: 0
        val playableBefore = queue.take(start).count { isPlayable(it) }
        val playerStart = if (isPlayable(queue[start])) playableBefore else -1
        return Plan(queue, start, playerStart)
    }

    /**
     * A row's song, spelled the same way whatever store or upload named it: the title and
     * the artist as [com.velomusic.app.data.SongIdentity] keys them, so a title the store
     * taught in Korean and the same title in English are one song (v2.10.0).
     */
    fun songKey(track: Track): String = com.velomusic.app.data.SongIdentity.key(track)

    /**
     * The rows a queue screen should draw, with the index each one has in the player's own
     * queue. A pending row that is the same song as a resolved row (or as what is playing)
     * is left out, so the list never shows one song twice.
     */
    fun visibleUpcoming(queue: List<Track>, index: Int, count: Int = 60): List<Pair<Int, Track>> {
        val currentKey = queue.getOrNull(index)?.let { songKey(it) }
        val resolved = queue.withIndex()
            .filter { isPlayable(it.value) }
            .mapTo(HashSet()) { songKey(it.value) }
        val out = ArrayList<Pair<Int, Track>>(count)
        // v2.15.12: one Lazy key per row. Two queue entries can carry the same video id with
        // different title/artist (a settled row and a catalogue copy), which the song key
        // alone did not collapse - and the player then crashed with a duplicate "up-<id>" key.
        val seenIds = HashSet<String>()
        for (i in (index + 1) until queue.size) {
            if (out.size >= count) break
            val row = queue[i]
            if (!isPlayable(row) && (songKey(row) in resolved || songKey(row) == currentKey)) continue
            if (!seenIds.add(row.id)) continue
            // The same song listed twice within the rows still to come collapses too.
            if (out.any { songKey(it.second) == songKey(row) }) continue
            out.add(i to row)
        }
        return out
    }

    /**
     * The queue as one playlist (v2.15.36): the song playing now, then every upcoming row
     * the queue screen shows, each song once (by track id). The `대기열을 재생목록에 추가` key
     * hands this list to the playlist picker; pure, so the selection is unit tested.
     */
    fun tracksForPlaylist(current: Track?, queue: List<Track>, index: Int, count: Int = 200): List<Track> {
        val out = LinkedHashMap<String, Track>()
        fun add(t: Track?) {
            if (t != null && t.id.isNotBlank()) out.putIfAbsent(t.id, t)
        }
        add(current ?: queue.getOrNull(index))
        for ((_, row) in visibleUpcoming(queue, index, count)) add(row)
        return out.values.toList()
    }

    /**
     * Where a newly resolved row belongs in the player timeline: the number of playable
     * rows above it. Rows that are resolved one after another land in list order, so this
     * is exact as long as earlier rows were resolved first.
     */
    fun playerPositionOf(queue: List<Track>, index: Int): Int =
        queue.take(index.coerceIn(0, queue.size)).count { isPlayable(it) }

    /**
     * The first row after [index] that can play, or -1 when nothing behind it can.
     *
     * The app's queue is longer than the player's timeline whenever it still holds a
     * catalogue row waiting for its stream, and until v2.9.2 nothing looked at the queue when
     * the timeline ended: the music stopped while the screen still showed songs behind it.
     * This is how the player finds the row it should lay back in (v2.9.2).
     */
    fun nextPlayableIndex(queue: List<Track>, index: Int): Int {
        if (queue.isEmpty()) return -1
        val from = (index + 1).coerceAtLeast(0)
        if (from >= queue.size) return -1
        for (i in from until queue.size) if (isPlayable(queue[i])) return i
        return -1
    }

    /**
     * The first row after [index] that still has to be turned into a playable song, or -1.
     *
     * A chart row from the catalogue carries an id the player cannot open until it is matched
     * to a stream. When such a row is the next one in the queue, the player asks the screen to
     * resolve it instead of ending there (v2.9.2).
     */
    fun nextPendingIndex(queue: List<Track>, index: Int): Int {
        if (queue.isEmpty()) return -1
        val from = (index + 1).coerceAtLeast(0)
        if (from >= queue.size) return -1
        for (i in from until queue.size) {
            val row = queue[i]
            if (isPlayable(row)) return -1
            if (row.id.isNotBlank() && !row.isLocal) return i
        }
        return -1
    }

    /** What the player shows behind the current row: recommendations, or the list itself. */
    fun recommendationsFor(queue: List<Track>, index: Int): List<Track> {
        val current = queue.getOrNull(index) ?: return emptyList()
        return queue.drop(index + 1).filter { isPlayable(it) && it.id != current.id }
    }
}
