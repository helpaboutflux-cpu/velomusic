package dev.lelonio.square.velo.data

import dev.lelonio.square.velo.VeloUris

/**
 * What goes behind a song that was played on its own (v1.0.1).
 *
 * Search, recent searches, home cards, the New tab, an artist's one song, a
 * station: a tap on a single row gives the queue exactly one track, and the
 * music stopped when it finished. This picks the songs that follow it —
 * related artists' catalogue, the artist's other songs, similar store rows —
 * de-duplicated, without the seed itself, without anything already waiting in
 * the queue, without the last few listens and without the songs in their
 * skipping/tired cooldown. Pure, so the rules are tested without a phone.
 */
object QueueFill {

    /** How many songs are appended behind a single song when the queue runs thin. */
    const val DEFAULT_COUNT = 10

    /** How many of the most recent listens are kept out of the auto-queue. */
    const val RECENT_COOLDOWN = 8

    fun pick(
        seed: Track?,
        candidates: List<Track>,
        /** URIs already in the player's queue. */
        queuedUris: Set<String> = emptySet(),
        /** Normalised song keys already in the queue (for rows without a uri yet). */
        queuedKeys: Set<String> = emptySet(),
        /** The library's recent listens, newest first. */
        recent: List<Track> = emptyList(),
        satisfaction: SatisfactionProfile? = null,
        limit: Int = DEFAULT_COUNT,
    ): List<Track> {
        if (limit <= 0) return emptyList()
        val seen = HashSet<String>()
        seed?.let { seen.add(SongIdentity.key(it)) }
        val recentKeys = recent.take(RECENT_COOLDOWN).mapTo(HashSet()) { SongIdentity.key(it) }
        val queued = queuedKeys
        val out = ArrayList<Track>()
        for (track in candidates) {
            if (track.title.isBlank() || track.artist.isBlank()) continue
            val key = SongIdentity.key(track)
            if (key in seen) continue
            if (key in recentKeys) continue
            if (key in queued) continue
            if (satisfaction?.cooling(track) == true) continue
            seen.add(key)
            out.add(track)
        }
        val ranked = satisfaction?.rank(out) ?: out
        val uriFiltered = if (queuedUris.isEmpty()) ranked else ranked.filter { VeloUris.of(it) !in queuedUris }
        return uriFiltered.take(limit)
    }
}
