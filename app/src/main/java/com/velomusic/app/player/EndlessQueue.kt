package com.velomusic.app.player

import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind

/**
 * What is appended behind a queue so the music never stops.
 *
 * The sources of "next" are not equal: the song's own radio is the best row, the same
 * artist and the listener's own likes are next, and anything at all will do before the
 * player runs dry. So the candidates arrive as an ordered list of pools, and a pool is
 * either strict or a last resort:
 *
 *  - a **strict** pool only contributes rows that are not already queued and not among the
 *    songs just played, so the queue grows without repeating;
 *  - a **last resort** pool may repeat a row that was already heard. When everything the
 *    device knows is already in the queue, a repeat is what "never stops" means.
 *
 * Pure, so the rule can be tested without a network or a player.
 */
object EndlessQueue {

    /** One source of rows and how strictly its rows are filtered against the queue. */
    data class Pool(val tracks: List<Track>, val strict: Boolean = true)

    /** How many rows one refill asks for at most. */
    const val REFILL_SIZE = 10

    /**
     * The rows to append, in pool order, without repeats until the last resort is reached.
     *
     * A row that cannot play (a catalogue row still waiting for its stream, a blank id, a
     * short) never goes in, because handing it to the player is exactly how a queue used to
     * fall over. The seed itself is never appended: a radio that keeps playing the same
     * song is not a queue.
     */
    fun pick(
        pools: List<Pool>,
        queuedIds: Set<String>,
        recentIds: Set<String>,
        seedId: String?,
        limit: Int = REFILL_SIZE
    ): List<Track> {
        if (limit <= 0) return emptyList()
        val out = ArrayList<Track>()
        val taken = HashSet<String>(queuedIds)
        // One row per song, whatever upload the answer arrived on: a radio that hands back
        // the same song under another video id used to put it in the queue twice, and a
        // Korean and an English answer for one song counted as two (v2.10.0).
        val takenSongs = HashSet<String>()
        for (pool in pools) {
            for (track in pool.tracks) {
                if (out.size >= limit) return out
                if (track.id.isBlank()) continue
                if (!QueuePlan.isPlayable(track)) continue
                if (track.kind == TrackKind.SHORT) continue
                if (track.id == seedId) continue
                if (out.any { it.id == track.id }) continue
                if (pool.strict) {
                    if (track.id in taken) continue
                    if (track.id in recentIds) continue
                }
                // Marked only once the row is really taken: a row the strict pools skipped
                // is still available to the last resort (v2.10.0).
                if (!takenSongs.add(QueuePlan.songKey(track))) continue
                out.add(track)
                taken.add(track.id)
            }
        }
        return out
    }

    /**
     * The pools of one refill, most related first and the last resort last: what the song's
     * own radio answered, what the other recent rows answered, and then the music this
     * device already holds (liked, heard, charted) which plays even when every network
     * answer came back empty.
     */
    fun pools(
        radio: List<Track>,
        neighbourRadio: List<Track>,
        library: List<Track>,
        chart: List<Track>,
        lastResort: List<Track>
    ): List<Pool> = listOf(
        Pool(radio),
        Pool(neighbourRadio),
        Pool(library),
        Pool(chart),
        Pool(lastResort, strict = false)
    )
}
