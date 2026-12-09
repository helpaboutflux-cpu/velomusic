package com.velomusic.app.player

/**
 * What the player may do when a song fails, and when a queue runs out (v2.9.2).
 *
 * Until v2.9.1 both events ended the session: an error that survived one retry set
 * `playing = false` and stopped there, and a queue that reached its last item either had a
 * refill to hand or fell silent. The listener heard "두 곡 나오면 더 안 나오고 끊긴다":
 * the player had played everything its own timeline held, and the songs the app still showed
 * behind them were never given to it. Pressing play then did nothing at all, because on an
 * ended player `play()` alone starts nothing.
 *
 * So a failure no longer means silence. The rules, in order: try the same stream again with
 * a fresh url once; then move to the next item the player holds; then lay the app's own queue
 * back into the player at the next song that can play; and only when there is nothing left
 * ask for more rows. Four songs in a row that cannot play is the one case that stops, because
 * that is a broken network rather than one broken stream.
 *
 * Pure on purpose: the order is checked without a player ([com.velomusic.app.V292Test]).
 */
object PlaybackGuard {

    /** How many songs in a row may fail before the session stops and says why. */
    const val MAX_CONSECUTIVE_FAILURES = 4

    /** What to do next after one song could not play. */
    enum class Recovery {
        /** Ask for the same stream again: a fresh url, the same place in the song. */
        RetrySame,

        /** Move to the next item the player already holds. */
        NextItem,

        /** Give the player the app's queue again, starting at the next song that can play. */
        ReloadQueue,

        /** Ask for more rows, then continue with them. */
        Refill,

        /** Nothing is left to try: stop and say what happened. */
        Stop
    }

    /**
     * The next step after a failure.
     *
     * @param consecutiveFailures songs in a row that failed, this one included
     * @param canRetrySame the same stream may be asked for once more
     * @param hasNextItem the player's own timeline holds a row after this one
     * @param hasNextRow the app's queue holds a playable row after the one that failed
     */
    fun onError(
        consecutiveFailures: Int,
        canRetrySame: Boolean,
        hasNextItem: Boolean,
        hasNextRow: Boolean,
        max: Int = MAX_CONSECUTIVE_FAILURES
    ): Recovery = when {
        consecutiveFailures >= max -> Recovery.Stop
        canRetrySame -> Recovery.RetrySame
        hasNextItem -> Recovery.NextItem
        hasNextRow -> Recovery.ReloadQueue
        else -> Recovery.Refill
    }

    /**
     * The next step when the queue reached its end with repeat off.
     *
     * A refill is only asked for when neither list has a song left, so the ordinary case - a
     * timeline shorter than the queue on screen - continues with the queue's own next song
     * instead of waiting for the network.
     */
    fun onEnded(hasNextItem: Boolean, hasNextRow: Boolean): Recovery = when {
        hasNextItem -> Recovery.NextItem
        hasNextRow -> Recovery.ReloadQueue
        else -> Recovery.Refill
    }

    /** Whether this failure still counts as one more to ride out. */
    fun counts(failures: Int, max: Int = MAX_CONSECUTIVE_FAILURES): Boolean = failures < max

    /**
     * How many empty refills in a row are retried before the session stops. A refill that
     * comes back with nothing twice is a network that has nothing to give; a third try only
     * keeps the listener waiting in silence.
     */
    const val MAX_EMPTY_REFILLS = 2
}
