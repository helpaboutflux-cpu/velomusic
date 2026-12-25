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
            // v2.15.12: a fan's lyric/audio uploader (웅키, 알파…) is the channel that uploaded
            // the video, not the listener's artist. It must not steer the taste rank.
            if (isUploaderCredit(row)) return@forEach
            val key = SongIdentity.artistKey(row.artist)
            if (key.isNotBlank()) out.add(key)
        }
        return out
    }

    /**
     * True when a row's artist is only the channel that uploaded it (v2.15.12).
     *
     * A general YouTube row carries the uploader in both `artist` and `sourceChannel` and
     * has no store album. That name is never the singer: the search artist row, the taste
     * rank and the library's recommendations read [Track.artist], so this keeps 웅키·알파·
     * 트렌디 TRENDY out of them. A row that was given its iTunes official metadata has the
     * store album, and a parsed `가수 - 제목` row has the singer's own name, so neither is it.
     */
    fun isUploaderCredit(row: Track): Boolean {
        val channel = row.sourceChannel?.trim().orEmpty()
        if (channel.isEmpty()) return false
        if (!row.artist.trim().equals(channel, ignoreCase = true)) return false
        return row.album.isNullOrBlank()
    }

    /**
     * v2.15.12: the row a lyric lookup should read. A lyric/audio upload saved with its
     * uploader channel as the artist (웅키, 알파, 트렌디 TRENDY) must never send that channel
     * to the lyric databases as the singer; its title's own `가수 - 제목` credit is used.
     */
    fun lyricsTrack(row: Track): Track {
        if (!isUploaderCredit(row)) return row
        val credit = runCatching { CatalogueMerge.cleanCredit(row.title) }.getOrNull() ?: return row
        val artist = credit.artist?.let { CatalogueMerge.koreanLead(it) }.orEmpty()
        return row.copy(title = credit.title.ifBlank { row.title }, artist = artist)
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
    // ------------------------------------------------------------------
    // v2.15.11: the song's own name, the Korean songs the US store buries
    // ------------------------------------------------------------------

    /** "Artist - Title": the dash a YouTube upload puts between the two. */
    private val titleSeparator = Regex("\\s+[-–—]\\s+")

    /** Words left over from a lyric/audio upload's description, never part of a song's name. */
    private val uploadNoiseTokens = setOf(
        "lyrics", "lyric", "ㅣ", "|", "han", "rom", "eng", "kor", "가사", "번역", "해석"
    )

    private const val EXACT = 0
    private const val PREFIX = 1
    private const val RELATED = 2

    /** Hangul in the typed words (the Korean songs a Korean listener is looking for). */
    fun containsHangul(text: String): Boolean =
        text.any { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u318E' }

    /**
     * The song's own name as a key (v2.15.11): the artist credit before " - ", the bracket
     * subtitles a release carries (`(feat. X)`, `(Prod. by X)`, `(with X)`, `(ft. X)`,
     * `(Remastered)`, `(Ver. 2)`) and the words a lyrics/audio upload adds (`[가사/Lyrics]`,
     * `[HAN|ROM|ENG Color Coded Lyrics]`) are all taken out, leaving the name itself.
     *
     *  - `"눈 (Feat. 이문세) (feat. 이문세)"` -> `"눈"`
     *  - `"눈 (Prod. 기리보이)"` -> `"눈"`
     *  - `"거리에서 (feat. ASH ISLAND)"` -> `"거리에서"`
     *  - `"릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사"` -> `"눈"`
     *  - `"성시경 - 거리에서 [가사/Lyrics]"` -> `"거리에서"`
     *
     * The blocking tags (`(Inst.)`, `(Live)`, `(Cover)`, `(MR)`) are refused before this key
     * decides anything ([com.velomusic.app.net.OfficialAudio.isSearchableSong]), so they are
     * never promoted to an exact match just because the bracket came off here.
     */
    fun baseTitleKey(title: String): String {
        val parts = titleSeparator.split(title, limit = 2)
        val core = if (parts.size == 2 && parts[1].isNotBlank()) parts[1] else title
        val key = titleKey(core)
        if (key.isEmpty()) return key
        // "ㅣLyrics/가사" leaves the bar joined to the word ("ㅣlyrics"): the bar is spacing,
        // and the leftover lyric words are not part of the song's name.
        return key
            .replace(Regex("[ㅣ|]"), " ")
            .split(' ')
            .filter { it.isNotEmpty() && it !in uploadNoiseTokens }
            .joinToString(" ")
            .replace(Regex("\\b(lyrics?|color|coded|han|rom|eng|kor)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /** How the song's own name meets the words typed: whole, a prefix, or just related. */
    private fun titleMatchRank(typedKey: String, base: String): Int {
        if (base.isEmpty()) return RELATED
        if (base == typedKey) return EXACT
        // A multi-word title written without a dash ("TWICE "What is Love?" M/V") is still
        // the same song when it ends in the words typed. A one-word title is not: "첫 눈"
        // is a different song from "눈".
        if (typedKey.contains(' ') && base.endsWith(" $typedKey")) return EXACT
        if (base.startsWith("$typedKey ")) return PREFIX
        return RELATED
    }

    /** Whether a row's title or artist holds one of the words typed (the relevance gate). */
    fun isRelevant(query: String, title: String, artist: String): Boolean {
        val typedKey = titleKey(query)
        if (typedKey.isEmpty()) return false
        val typedWords = typedKey.split(' ').filter { it.isNotBlank() }
        if (typedWords.isEmpty()) return false
        val hay = titleKey(title) + " " + baseTitleKey(title) + " " + SongIdentity.artistKey(artist)
        return typedWords.any { word -> hay.contains(word) }
    }

    /**
     * The catalogue rows in the listener's order (v2.15.11): the released audio first, then
     * studio-length lyric/audio videos, then everything else, and among one rank the rows
     * whose own name is the words typed. The sort is stable, so the catalogue's own order
     * stays inside one rank. Used for the early rows and for the general WEB fallback.
     */
    fun rankCatalogue(query: String, rows: List<Track>): List<Track> {
        if (rows.size < 2) return rows
        val typedKey = titleKey(query)
        if (typedKey.isEmpty()) return rows
        // The song's own name first (an exact match of the words typed), then the released
        // audio before a lyric/audio video. A different song that merely shares a word
        // ("What's Love??" by Rod Wave for "What Is Love") never leads the page.
        // v2.15.14: a Japanese-styled upload (kana in the title/channel) never leads a
        // Korean/English search - "KISS N TELL" must not open on "aespa エスパ" uploads.
        val japaneseQuery = OfficialAudio.hasKana(query)
        return rows.sortedWith(
            compareBy<Track> {
                if (!japaneseQuery && OfficialAudio.japaneseStylingPenalty(
                        it.title, it.sourceChannel.orEmpty(), query, ""
                    ) < 0
                ) 1 else 0
            }
                .thenBy { titleMatchRank(typedKey, baseTitleKey(it.title)) }
                .thenBy { OfficialAudio.searchPriority(it, query) }
        )
    }

    /** The match rank of one row's title as a number for [rankCatalogue] and tests. */
    fun titleRank(query: String, title: String): Int {
        val typedKey = titleKey(query)
        if (typedKey.isEmpty()) return RELATED
        return titleMatchRank(typedKey, baseTitleKey(title))
    }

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
        val head = ArrayList<Triple<Track, Int, Int>>()
        val related = ArrayList<Triple<Track, Int, Int>>()
        var headRoom = minOf(MAX_EXACT_HEAD, limit)
        var relatedRoom = (limit - headRoom).coerceAtLeast(0)
        for (row in catalogue) {
            if (row.id.isBlank() || row.id in storeIds || !seenIds.add(row.id)) continue
            // v2.15.11: a live stage, a broadcast/audition clip, a backing track, a cover, a
            // rework and a music video are never among the catalogue's songs.
            val channel = row.sourceChannel.orEmpty()
            if (!OfficialAudio.isSearchableSong(row.title, channel, typed)) continue
            if (OfficialAudio.isMusicVideoRow(row, typed)) continue
            val title = titleKey(row.title)
            // The title and the artist, not the album: a row called "Hanggang Kailan" on an
            // album named "Rebels Collection 1" is not a Rebels result.
            val hay = title + " " + baseTitleKey(row.title) + " " + SongIdentity.artistKey(row.artist)
            if (!typedWords.any { word -> hay.contains(word) }) continue
            val base = baseTitleKey(row.title)
            val matchRank = titleMatchRank(typedKey, base)
            // The listener's order (v2.15.11): the released audio (0) and a studio-length
            // lyric/audio video (1) lead; an upload nobody can vouch for closes the page.
            val priority = OfficialAudio.searchPriority(row, typed)
            val strong = priority <= 1 && matchRank <= PREFIX
            if (strong && headRoom <= 0) continue
            if (!strong && relatedRoom <= 0) continue
            var added: Track? = null
            if (strong) {
                val sameSong = runCatching { storeFirst[SongIdentity.key(row)] }.getOrNull()
                if (sameSong != null) {
                    // The song the store also holds, standing at the catalogue's own rank:
                    // the store's cover and album stay, the catalogue's playable id is what
                    // the player is handed (so the row needs no lookup to be tapped).
                    if (usedStore.add(sameSong.id)) {
                        added = sameSong.copy(
                            id = row.id,
                            durationSec = if (row.durationSec > 0) row.durationSec else sameSong.durationSec,
                            thumbnail = sameSong.thumbnail ?: row.thumbnail,
                            album = sameSong.album ?: row.album,
                            match = null
                        )
                    }
                } else {
                    added = row
                }
            } else {
                if (!storeFirst.containsKey(runCatching { SongIdentity.key(row) }.getOrNull())) added = row
            }
            if (added == null) continue
            if (strong) {
                head.add(Triple(added, priority, matchRank))
                headRoom--
            } else {
                related.add(Triple(added, priority, matchRank))
                relatedRoom--
            }
        }
        // Within the lead rows the released audio comes before a lyric/audio video, and the
        // song's own name before a title that only begins with it.
        head.sortWith(compareBy({ it.second }, { it.third }))
        related.sortWith(compareBy({ it.second }, { it.third }))
        val rest = if (usedStore.isEmpty()) store else store.filterNot { it.id in usedStore }
        // The songs whose own name is the words typed come first, at the Korean catalogue's
        // own rank: a search for "rebels" is 이세계아이돌's REBELS for this listener, not the
        // eleventh most played "Rebels" of the US store (v2.14.4). Everything the store
        // answered keeps its order behind them, and the catalogue's related rows close the
        // page.
        return head.map { it.first } + rest + related.map { it.first }
    }

    /** How many of the catalogue's exact-name rows one search may lift to the top. */
    const val MAX_EXACT_HEAD = 20

    /** How many catalogue rows one search may add to the store's own answer. */
    const val MAX_CATALOGUE_ROWS = 30

    /**
     * A row the app should not show as a song result at all: a video about a song, a stage,
     * a backing track.
     */
    fun isPlayableSong(row: Track): Boolean {
        if (row.isLocal) return true
        if (row.kind == TrackKind.SHORT) return false
        val channel = row.sourceChannel ?: row.artist
        return OfficialAudio.isOfficialMusic(row.title, channel, row.artist, row.title)
    }
}
