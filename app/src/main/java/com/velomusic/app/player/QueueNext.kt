package com.velomusic.app.player

import com.velomusic.app.data.Track

/**
 * "다음 순서로 재생" as a pure plan (v1.1.6).
 *
 * The song sheet's 다음 순서로 재생 puts one song directly behind the one that is playing,
 * whether that song is already in the queue (moved) or new (inserted). The row number on
 * screen and the index in the player's own timeline differ whenever the queue still holds
 * catalogue rows the player cannot open, so both are worked out here and checked in tests.
 */
object QueueNext {

    sealed class Action {
        /** A new row right after the current one. [playerIndex] is its place in the timeline. */
        data class Insert(val queue: List<Track>, val row: Int, val playerIndex: Int) : Action()

        /** A row already in the queue, moved right after the current one. */
        data class Move(
            val queue: List<Track>,
            val from: Int,
            val to: Int,
            val playerFrom: Int,
            val playerTo: Int
        ) : Action()

        object AlreadyNext : Action()
        object AlreadyPlaying : Action()
        object NotPlayable : Action()
    }

    fun plan(queue: List<Track>, currentId: String?, currentIndex: Int, track: Track): Action {
        if (!QueuePlan.isPlayable(track)) return Action.NotPlayable
        if (currentId == null || queue.isEmpty()) {
            return Action.Insert(listOf(track), 0, 0)
        }
        if (currentId == track.id) return Action.AlreadyPlaying
        val current = currentIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        val existing = queue.indexOfFirst { it.id == track.id }
        if (existing >= 0) {
            if (existing == current + 1) return Action.AlreadyNext
            // Removing a row above the playing one moves the playing one up by a place, so
            // the row lands right after it either way.
            val target = if (existing < current) current else current + 1
            val moved = QueuePolicy.moved(queue, existing, target)
            return Action.Move(
                queue = moved,
                from = existing,
                to = target,
                playerFrom = QueuePlan.playerPositionOf(queue, existing),
                playerTo = QueuePlan.playerPositionOf(moved, target)
            )
        }
        val next = queue.toMutableList().also { it.add((current + 1).coerceAtMost(it.size), track) }
        val row = (current + 1).coerceAtMost(queue.size)
        return Action.Insert(next, row, QueuePlan.playerPositionOf(next, row))
    }

    /**
     * The item index the Next key has to jump to for the pinned "next" song, or null when it
     * is already playing or no longer in the timeline (the ordinary next applies then).
     *
     * Looking the id up in the timeline works the same in shuffle mode, where ExoPlayer's
     * own next follows the shuffle order and would otherwise skip the pinned song.
     */
    fun pinnedIndex(liveIds: List<String>, currentIndex: Int, pinnedId: String?): Int? {
        val pin = pinnedId ?: return null
        val index = liveIds.indexOf(pin)
        if (index < 0 || index == currentIndex) return null
        return index
    }
}
