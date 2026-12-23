package com.velomusic.app.player

import android.content.Context
import com.velomusic.app.data.Track
import kotlinx.coroutines.runBlocking

/**
 * Loads the songs behind what is playing before they are asked for (v2.9.3).
 *
 * v2.9.2 warmed exactly one row - `index + 1` - and only when that row was already
 * playable: a chart or a search answer is mostly catalogue rows still waiting for their
 * stream, so the list the listener was looking at was never warmed at all, and every song
 * change paid for a fresh player answer. The report - "추천 대기열에 있는 음악을 자동으로
 * 불러와줘" - is about that wait.
 *
 * The next few rows are now warmed in order on one quiet thread: a catalogue row is matched
 * to its recording first, then its stream url and the first chunk of audio are fetched, so
 * the next song starts on its first beat. The window stays small ([AHEAD]) and the requests
 * are sequential with a short gap: a burst of them is what gets this phone's address
 * bot-checked, and then nothing plays at all.
 */
object Prefetch {

    /** How many rows behind the playing one are kept warm by a single call. */
    const val AHEAD = 4

    /**
     * How many of a long window are given a short head start of audio, not only a stream url.
     * v2.15.9 (from Lite v1.1.3): the head start is the nearest rows only (the next song and
     * the one after it) and a small first chunk ([PlaybackCache.PREFETCH_BYTES]), not a
     * megabyte per row - the warm-up's job is a fast first beat without spending data on
     * songs that may never play.
     */
    const val AUDIO_AHEAD = 2

    /** How many rows of the first home shelf are warmed for the first tap. */
    const val HOME_ROWS = 3

    /**
     * The rows to warm, in order: the next ones that can play, the current song and local
     * files left out, nothing twice. A row waiting for its match is included - matching it
     * is the point.
     */
    fun upcoming(list: List<Track>, index: Int, count: Int = AHEAD): List<Track> {
        if (count <= 0 || list.isEmpty()) return emptyList()
        val current = list.getOrNull(index)?.id
        val seen = HashSet<String>()
        val out = ArrayList<Track>(count)
        for (i in (index + 1)..list.lastIndex) {
            if (out.size >= count) break
            val row = list[i]
            if (row.isLocal || row.id.isBlank()) continue
            if (row.id == current) continue
            if (!seen.add(row.id)) continue
            out.add(row)
        }
        return out
    }

    /** The first few rows of a shelf, for the first tap after a cold start. */
    fun firstRows(rows: List<Track>, count: Int = HOME_ROWS): List<Track> {
        if (count <= 0) return emptyList()
        val seen = HashSet<String>()
        return rows.asSequence()
            .filter { !it.isLocal && it.id.isNotBlank() }
            .filter { seen.add(it.id) }
            .take(count)
            .toList()
    }

    /**
     * Warms [rows] now, on one daemon thread. A newer call replaces the work of an older
     * one: the rows of the queue the listener is on are the ones worth warming.
     *
     * The first [AUDIO_AHEAD] rows are matched, given a stream url and a first chunk of
     * audio with a short gap between them; the rest of a long window (the queue's own
     * thirty) are only matched and given their url, at a slower pace. A queued song's url is
     * the expensive half, and its bytes would be spent again when it actually plays - so the
     * wide walk stays cheap and the near rows stay instant (v2.11.0).
     *
     * [resolve] turns a catalogue row into a playable one (the app's own playback resolver);
     * without it a catalogue row is only asked for its player answer, which is still the
     * expensive half.
     */
    fun warm(
        context: Context,
        rows: List<Track>,
        resolve: (suspend (Track) -> Track?)? = null
    ) = warmOn(CHANNEL_SHELF, context, rows, resolve)

    /**
     * Warms the songs behind the one that is playing (v2.15.7).
     *
     * The playing queue has its own generation from the shelves (home's first rows, the
     * launch's first play). With one generation for everything, a shelf warm that fired a
     * moment after the tap - the home's delayed warm-up, or the launch's - replaced the
     * queue's warm-up, and from that point nothing kept the next songs warm. A list played
     * from the library (no radio answer, no refill re-warm) then went into its next song
     * cold: the stream url had to be resolved and the first buffer fetched at the moment the
     * new song started, which is heard as the first second of the song cutting out.
     */
    fun warmQueue(
        context: Context,
        rows: List<Track>,
        resolve: (suspend (Track) -> Track?)? = null
    ) = warmOn(CHANNEL_QUEUE, context, rows, resolve)

    private fun warmOn(
        channel: Int,
        context: Context,
        rows: List<Track>,
        resolve: (suspend (Track) -> Track?)?
    ) {
        if (rows.isEmpty()) return
        val ctx = context.applicationContext
        val token = nextToken(channel)
        start(if (channel == CHANNEL_QUEUE) "velo-prefetch-queue" else "velo-prefetch") {
            rows.forEachIndexed { at, row ->
                if (!current(channel, token)) return@start
                var playable = row
                if (row.needsMatch && resolve != null) {
                    playable = runCatching { runBlocking { resolve(row) } }.getOrNull() ?: row
                }
                runCatching { ArtworkCache.request(playable.thumbnail) }
                if (!playable.isLocal && playable.id.isNotBlank() && !playable.needsMatch) {
                    // The stream url is worked out now and kept in StreamUrlCache, so the
                    // song starts on its first beat instead of waiting for an InnerTube
                    // round trip when it is due (v2.15.9, from Lite v1.1.3).
                    runCatching { StreamResolver.prefetch(playable.id) }
                    if (at < AUDIO_AHEAD) runCatching { PlaybackCache.prefetch(ctx, playable.id) }
                }
                if (at < rows.lastIndex) runCatching { Thread.sleep(if (at < AUDIO_AHEAD) 180L else 900L) }
            }
        }
    }

    /** The same, a moment later: a cold start is already spending its first seconds on the home. */
    fun warmLater(
        context: Context,
        rows: List<Track>,
        delayMs: Long = 900L,
        resolve: (suspend (Track) -> Track?)? = null
    ) {
        if (rows.isEmpty()) return
        val ctx = context.applicationContext
        start("velo-prefetch-later") {
            runCatching { Thread.sleep(delayMs.coerceAtLeast(0L)) }
            warm(ctx, rows, resolve)
        }
    }

    // ---- quiet thread with one live generation per channel ---------------------------

    /** The channel of the song that is playing and the queue behind it. */
    internal const val CHANNEL_QUEUE = 0

    /** The channel of shelves (home's first rows, the launch's first play). */
    internal const val CHANNEL_SHELF = 1

    @Volatile private var queueGeneration: Int = 0
    @Volatile private var shelfGeneration: Int = 0

    @Synchronized
    internal fun nextToken(channel: Int): Int {
        if (channel == CHANNEL_QUEUE) {
            queueGeneration += 1
            return queueGeneration
        }
        shelfGeneration += 1
        return shelfGeneration
    }

    internal fun current(channel: Int, token: Int): Boolean =
        if (channel == CHANNEL_QUEUE) queueGeneration == token else shelfGeneration == token

    private fun start(name: String, block: () -> Unit) {
        runCatching {
            Thread(block, name).apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }.start()
        }
    }
}
