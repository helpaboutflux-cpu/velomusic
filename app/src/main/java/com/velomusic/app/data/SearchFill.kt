package com.velomusic.app.data

import com.velomusic.app.net.OfficialAudio

/**
 * The songs a search must not leave out.
 *
 * A store answers one term with the most popular rows that hold its words - twenty-five of
 * them, ordered by its own idea of what the world listens to. Searching "monster" therefore
 * answered with the pop hits named Monster and never with eldon's "Monster", a 2021 Korean
 * release that is only found by typing the artist. The song existed, the listener had it in
 * their library, and the one word that names it did not bring it (the listener's report,
 * v2.10.0).
 *
 * Two rules live here:
 *
 *  - [tastePhrases] - the words typed plus the artist of a row in the listener's own
 *    library that carries those words. A search for "monster" by someone who plays eldon's
 *    "Monster" asks for "Monster eldon" as well, which is the request that finds it.
 *  - [promote] - rows by artists the listener already listens to come first, among results
 *    whose title is the words typed. The song is in the answer now; it must also be where
 *    the listener can see it.
 *
 * Pure, so both rules are checked without the network ([com.velomusic.app.V2100Test]).
 */
object SearchFill {

    /** How many extra requests the taste pass may make for one search. */
    const val MAX_TASTE_PHRASES = 2

    private fun titleKey(text: String): String = SongIdentity.rawTitleKey(text)

    private fun words(text: String): List<String> =
        titleKey(text).split(' ').filter { it.length > 1 }

    /**
     * The requests worth making on top of the words typed: "the title you already have, by
     * the artist who sings it".
     *
     * Only a library row whose title *is* the words typed (or holds every one of them) is
     * used, so a search for "christmas" does not start asking for every artist in the
     * library. The artist's own spelling of the row is kept, so a Korean artist is asked for
     * in Korean.
     */
    fun tastePhrases(query: String, library: List<Track>, limit: Int = MAX_TASTE_PHRASES): List<String> {
        val typed = titleKey(query)
        if (typed.isEmpty()) return emptyList()
        val typedWords = words(query)
        if (typedWords.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        for (row in library) {
            if (out.size >= limit) break
            if (row.title.isBlank() || row.artist.isBlank()) continue
            val key = titleKey(row.title)
            if (key.isEmpty()) continue
            val titleIsTheWords = key == typed ||
                (typedWords.size > 1 && typedWords.all { word -> key.split(' ').contains(word) })
            if (!titleIsTheWords) continue
            out.add(row.title.trim() + " " + row.artist.trim())
        }
        return out.toList()
    }

    /**
     * The rows of [extra] whose own title is exactly the words typed and that [rows] does not
     * already hold - one copy per song, the store's own order kept.
     *
     * This is the "monster" answer completed with eldon's "Monster": a row is added only when
     * its title is the search itself, so a related song pulled in by the extra request is
     * never mixed into the results.
     */
    fun exactTitle(query: String, rows: List<Track>, extra: List<Track>, limit: Int = 6): List<Track> {
        if (extra.isEmpty()) return emptyList()
        val typed = titleKey(query)
        if (typed.isEmpty()) return emptyList()
        val knownTitles = rows.mapTo(HashSet()) { SongIdentity.key(it) }
        val knownIds = rows.mapTo(HashSet()) { it.id }
        val out = ArrayList<Track>()
        for (row in extra) {
            if (out.size >= limit) break
            if (row.id.isBlank() || row.id in knownIds) continue
            if (titleKey(row.title) != typed) continue
            if (!knownTitles.add(SongIdentity.key(row))) continue
            out.add(row)
        }
        return out
    }

    /**
     * Rows that are the words typed and sung by an artist the listener plays, moved to the
     * front of the list. Everything else keeps its order.
     */
    fun promote(rows: List<Track>, query: String, tasteArtists: Set<String>): List<Track> {
        if (rows.size < 2 || tasteArtists.isEmpty()) return rows
        val typed = titleKey(query)
        if (typed.isEmpty()) return rows
        fun wanted(row: Track): Boolean {
            val key = titleKey(row.title)
            val sameTitle = key == typed || key.startsWith(typed) || key.contains(typed)
            if (!sameTitle) return false
            val artist = SongIdentity.artistKey(row.artist)
            return tasteArtists.any { it.isNotBlank() && (artist == it || artist.contains(it)) }
        }
        val front = rows.filter { wanted(it) }
        if (front.isEmpty()) return rows
        val rest = rows.filterNot { wanted(it) }
        return front + rest
    }

    /**
     * The listener's artists, as keys: the ones they liked and the ones they played, most
     * recent first.
     */
    fun tasteKeys(liked: List<Track>, recent: List<Track>, limit: Int = 24): Set<String> {
        val out = LinkedHashSet<String>()
        (liked + recent).forEach { row ->
            if (out.size >= limit) return@forEach
            val key = SongIdentity.artistKey(row.artist)
            if (key.isNotBlank()) out.add(key)
        }
        return out
    }

    /**
     * The store's rows, completed with the YouTube Music catalogue (v2.14.0).
     *
     * The store is asked first because it carries the cover, the album and the length the app
     * shows - but a store is a catalogue too, and it does not hold everything that is on
     * YouTube. Searching "rebels" answered with Tom Petty and eleven other Rebels and never
     * with 이세계아이돌's REBELS, which is the song of that name the listener meant; searching
     * "eldon monster" missed releases the Korean store has never carried (the v2.14.0 report:
     * "안뜨는 노래가 너무 많아"). The catalogue's own `SONGS` rows are added after the store's,
     * and only when they are about the words typed: their title, artist or album has to hold
     * one of them, so a related song dragged in by the request never joins the page.
     *
     * The rows whose title *is* the words typed come first among the additions - that is the
     * song the listener asked for - and one row per song is kept, by [SongIdentity.key].
     */
    fun mergeCatalogue(
        typed: String,
        store: List<Track>,
        catalogue: List<Track>,
        limit: Int = MAX_CATALOGUE_ROWS
    ): List<Track> {
        if (catalogue.isEmpty()) return store
        val typedKey = titleKey(typed)
        if (typedKey.isEmpty()) return store
        val typedWords = typedKey.split(' ').filter { it.isNotBlank() }
        if (typedWords.isEmpty()) return store
        val storeFirst = LinkedHashMap<String, Track>()
        store.forEach { row -> runCatching { storeFirst.putIfAbsent(SongIdentity.key(row), row) } }
        val storeIds = store.mapTo(HashSet()) { it.id }
        val usedStore = HashSet<String>()
        val seenIds = HashSet<String>()
        val head = ArrayList<Track>()
        val related = ArrayList<Track>()
        var headRoom = minOf(MAX_EXACT_HEAD, limit)
        var relatedRoom = (limit - headRoom).coerceAtLeast(0)
        for (row in catalogue) {
            if (row.id.isBlank() || row.id in storeIds || !seenIds.add(row.id)) continue
            val title = titleKey(row.title)
            // The title and the artist, not the album: a row called "Hanggang Kailan" on an
            // album named "Rebels Collection 1" is not a Rebels result.
            val hay = title + " " + SongIdentity.artistKey(row.artist)
            if (!typedWords.any { word -> hay.contains(word) }) continue
            val exact = title == typedKey
            if (exact) {
                if (headRoom <= 0) continue
                val sameSong = runCatching { storeFirst[SongIdentity.key(row)] }.getOrNull()
                if (sameSong != null) {
                    // The song the store also holds, standing at the catalogue's own rank:
                    // the store's cover and album stay, the catalogue's playable id is what
                    // the player is handed (so the row needs no lookup to be tapped).
                    if (!usedStore.add(sameSong.id)) continue
                    head.add(
                        sameSong.copy(
                            id = row.id,
                            durationSec = if (row.durationSec > 0) row.durationSec else sameSong.durationSec,
                            thumbnail = sameSong.thumbnail ?: row.thumbnail,
                            album = sameSong.album ?: row.album,
                            match = null
                        )
                    )
                } else {
                    head.add(row)
                }
                headRoom--
            } else if (relatedRoom > 0) {
                if (storeFirst.containsKey(runCatching { SongIdentity.key(row) }.getOrNull())) continue
                related.add(row)
                relatedRoom--
            }
        }
        val rest = if (usedStore.isEmpty()) store else store.filterNot { it.id in usedStore }
        // The songs whose own name is the words typed come first, at the Korean catalogue's
        // own rank: a search for "rebels" is 이세계아이돌's REBELS for this listener, not the
        // eleventh most played "Rebels" of the US store (v2.14.4). Everything the store
        // answered keeps its order behind them, and the catalogue's related rows close the
        // page.
        return head + rest + related
    }

    /** How many of the catalogue's exact-name rows one search may lift to the top. */
    const val MAX_EXACT_HEAD = 6

    /** How many catalogue rows one search may add to the store's own answer. */
    const val MAX_CATALOGUE_ROWS = 14

    /**
     * A row the app should not show as a song result at all: a video about a song, a stage,
     * a backing track.
     */
    fun isPlayableSong(row: Track): Boolean {
        if (row.isLocal) return true
        if (row.kind == TrackKind.SHORT) return false
        val channel = row.sourceChannel ?: row.artist
        return OfficialAudio.isOfficialMusic(row.title, channel, row.artist, "")
    }
}
