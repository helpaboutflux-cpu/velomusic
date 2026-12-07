package com.velomusic.app.data

/**
 * A mood, as a set of words that name it.
 *
 * Search used to be literal: 크리스마스 matched only a title that carried the word, so the
 * songs that actually sound like the day were buried under a literal hit. A mood turns the
 * query into a feeling: every song that belongs to it comes first, and the literal rows
 * follow in their own order. The same rule moves the queue: the song after a Christmas
 * song is another Christmas song before it is anything else.
 */
object Moods {

    data class Mood(
        val key: String,
        val label: String,
        /** Words that, anywhere in a title, artist or album, put a song in this mood. */
        val words: List<String>,
        /** The query that finds more of it when the catalogue has too few literal rows. */
        val search: String
    )

    val christmas = Mood(
        key = "christmas",
        label = "크리스마스",
        words = listOf(
            "크리스마스", "christmas", "xmas", "캐롤", "carol", "jingle", "santa", "산타",
            "성탄", "겨울", "winter", "snow", "눈", "holiday", "feliz navidad",
            "white christmas", "루돌프", "rudolph", "실버벨", "silver bell"
        ),
        search = "크리스마스 캐롤"
    )

    val list = listOf(christmas)

    /** The mood a query is asking for, if it is asking for one at all. */
    fun ofQuery(query: String): Mood? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        return list.firstOrNull { mood -> mood.words.any { word -> q.contains(word) } }
    }

    /** The mood a song belongs to, from its own text. */
    fun of(track: Track): Mood? = of(track.title, track.artist, track.album)

    fun of(title: String, artist: String, album: String?): Mood? {
        val haystack = listOfNotNull(title, artist, album).joinToString(" ").lowercase()
        if (haystack.isBlank()) return null
        return list.firstOrNull { mood -> mood.words.any { word -> haystack.contains(word) } }
    }

    fun isMood(track: Track): Boolean = of(track) != null

    /**
     * A query that wants a mood gets its mood first: songs of that mood in the source's own
     * order, then everything else exactly as the catalogue sent it. Order only - no row is
     * dropped, so a literal title the listener typed is still on the page.
     */
    fun reorder(query: String, tracks: List<Track>): List<Track> {
        val mood = ofQuery(query) ?: return tracks
        if (tracks.size < 2) return tracks
        val (inside, outside) = tracks.partition { mood == of(it) }
        return if (inside.isEmpty()) tracks else inside + outside
    }

    /**
     * Songs of the mood that the catalogue already knows, for a queue that is running out.
     * The list is filtered to the mood before it is returned, so an unrelated answer can
     * never slip into the Christmas queue.
     */
    fun keep(mood: Mood, tracks: List<Track>): List<Track> = tracks.filter { mood == of(it) }
}
