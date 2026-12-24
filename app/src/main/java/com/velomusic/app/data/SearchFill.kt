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
            // v1.1.9: a fan's lyric/audio uploader (웅키, 알파…) is the channel that uploaded
            // the video, not the listener's artist. It must not steer the taste rank.
            if (isUploaderCredit(row)) return@forEach
            val key = SongIdentity.artistKey(row.artist)
            if (key.isNotBlank()) out.add(key)
        }
        return out
    }

    /**
     * True when a row's artist is only the channel that uploaded it (v1.1.9).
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

    // ------------------------------------------------------------------
    // v1.1.8: the basic title, so a feat./prod. credit does not hide the song
    // ------------------------------------------------------------------

    /** True when [text] holds a Hangul syllable or jamo (a Korean search). */
    fun containsHangul(text: String): Boolean =
        text.any { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u318E' }

    /** Every bracket group in a title: "(feat. …)", "[가사/Lyrics]", "(Prod. by …)". */
    private val bracketGroup = Regex("""[(\[【]([^)\]】]*)[)\]】]""")

    /**
     * Tags that name another recording of the song: an instrumental, a live take, a backing
     * track, a cover, a remix. They are never stripped and never promoted as the exact title.
     */
    private val protectedTag = Regex(
        "(?i)(^|[^가-힣a-z0-9])(inst\\.?|instrumental|mr|m/r|live|cover|karaoke|remix|acoustic|" +
            "노래방|반주|라이브|커버|무대|concert|stage)([^가-힣a-z0-9]|$)"
    )

    /**
     * The song's own name without the bracket credits around it (v1.1.8).
     *
     * A catalogue and a store name the same song several ways: "눈 (Feat. 이문세) (feat. 이문세)",
     * "눈 (Prod. by 기리보이)", "거리에서 (feat. ASH ISLAND)", "거리에서 (2012 Remastered)".
     * Comparing the whole title with the words typed counted every one of them as *not* the
     * title, so the songs the listener typed ("눈", "거리에서") sat at the bottom of the page
     * behind fifty store rows of other songs. Here every bracket group is taken out first:
     * the featured guest, the producer, the remaster or version note, the translation, the
     * "[가사/Lyrics]" remark. A bracket naming another recording - "(Inst.)", "(Instrumental)",
     * "(MR)", "(Live)", "(Cover)", "(Remix)", "(Acoustic)" - is the exception: its words
     * are kept in the key, so such a row can never pass as the exact title.
     */
    fun baseTitleKey(title: String): String {
        if (title.isBlank()) return ""
        val kept = ArrayList<String>()
        val marked = bracketGroup.replace(title) { m ->
            if (protectedTag.containsMatchIn(m.groupValues[1])) {
                kept.add(m.groupValues[1])
                " "
            } else {
                " "
            }
        }
        var key = SongIdentity.rawTitleKey(marked)
        if (kept.isNotEmpty()) {
            val tail = kept.joinToString(" ") { inner ->
                inner.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
            }.trim()
            if (tail.isNotEmpty()) key = (key + " " + tail).trim()
        }
        return key
    }

    /** True when the title has a bracket tag naming another recording ((Inst.), (Live), (Cover)…). */
    fun hasProtectedTag(title: String): Boolean =
        bracketGroup.findAll(title).any { protectedTag.containsMatchIn(it.groupValues[1]) }

    /**
     * A row that may be lifted to the top: the song itself or a lyric/audio upload - never a
     * music video, a live stage, a backing track, a cover or a rework, and never a title
     * whose bracket names another recording ("(Inst.)", "(Live)").
     */
    private fun promotableRow(row: Track, typed: String): Boolean {
        if (hasProtectedTag(row.title)) return false
        val channel = row.sourceChannel ?: row.artist
        // v1.1.9: an officialised row shows the store's clean title; the upload's own title
        // ([Track.uploadTitle] - "[가사/Lyrics]", "[고등래퍼 3]ㅣLyrics/가사") is what the
        // lyric/audio gate has to read.
        val gateTitle = row.uploadTitle ?: row.title
        if (OfficialAudio.isLyricAudioVideo(gateTitle, channel, typed, row.durationSec)) return true
        if (OfficialAudio.isMusicVideo(gateTitle, typed)) return false
        if (OfficialAudio.isStage(gateTitle, channel, typed)) return false
        if (OfficialAudio.isInstrumental(gateTitle, channel, typed)) return false
        if (OfficialAudio.isRework(gateTitle, channel, typed)) return false
        return true
    }

    enum class TitleMatch { NONE, WORD, PREFIX, EXACT }

    /**
     * How [baseKey] (a [baseTitleKey]) states the typed title: exactly ("눈"), as its start
     * ("눈이 오잖아") or as a whole word inside a longer title ("김광석 거리에서").
     */
    fun titleMatch(baseKey: String, typedKey: String): TitleMatch {
        if (baseKey.isEmpty() || typedKey.isEmpty()) return TitleMatch.NONE
        if (baseKey == typedKey) return TitleMatch.EXACT
        if (baseKey.startsWith(typedKey)) {
            if (baseKey.length == typedKey.length) return TitleMatch.PREFIX
            val next = baseKey[typedKey.length]
            // A Korean particle or verb ending attaches to the name ("눈이", "눈을"): that is
            // the same word. A Latin fragment ("mon" inside "monster") is not.
            if (containsHangul(typedKey) && next in '\uAC00'..'\uD7A3') return TitleMatch.PREFIX
            if (!next.isLetterOrDigit()) return TitleMatch.PREFIX
        }
        if (baseKey.split(' ').contains(typedKey)) return TitleMatch.WORD
        return TitleMatch.NONE
    }

    /**
     * The store's rows, completed with the YouTube catalogue (v2.14.0) - and, since v1.1.8,
     * with the listener's own songs first.
     *
     * The rows whose [baseTitleKey] is the words typed or starts with them come first among
     * the additions: that is the song the listener asked for, and a Korean search lifts the
     * official catalogue rows (a YouTube Music Art Track, a `- Topic` audio, an "Official
     * Audio", a lyric upload) above fifty iTunes US rows of other songs. For a Korean query
     * the official rows whose title holds the typed word as a whole word ("김광석 거리에서",
     * "Zion.T - 눈", "첫 눈") follow: the pure `www.youtube.com` WEB answer carries the songs
     * this way when the YouTube Music catalogue answers nothing from a Korean address. The
     * pure audio ranks ahead of a lyric upload, which ranks ahead of an audio upload. Only a
     * row that is the song itself or an {@link OfficialAudio.isLyricAudioVideo} upload is
     * lifted this way; a music video, a stage or an unvouched re-upload never is.
     *
     * One row per song is kept, by [SongIdentity.key]; a row the store also holds stands at
     * the catalogue's own rank with its playable id (so it needs no lookup to be tapped).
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
        val korean = containsHangul(typed)
        val storeFirst = LinkedHashMap<String, Track>()
        store.forEach { row -> runCatching { storeFirst.putIfAbsent(SongIdentity.key(row), row) } }
        val storeIds = store.mapTo(HashSet()) { it.id }
        val usedStore = HashSet<String>()
        val seenIds = HashSet<String>()
        val exactHead = ArrayList<Track>()
        val prefixHead = ArrayList<Track>()
        val wordOfficial = ArrayList<Track>()
        val wordLyric = ArrayList<Track>()
        val wordAudio = ArrayList<Track>()
        val related = ArrayList<Track>()
        var headRoom = minOf(MAX_EXACT_HEAD, limit)
        var relatedRoom = (limit - headRoom).coerceAtLeast(0)

        fun takeHead(row: Track, into: ArrayList<Track>): Boolean {
            if (headRoom <= 0) return false
            if (row.id in storeIds) {
                // A row the store already holds (a web row webExtras added): lift it.
                if (!usedStore.add(row.id)) return false
                into.add(row)
                headRoom--
                return true
            }
            val sameSong = runCatching { storeFirst[SongIdentity.key(row)] }.getOrNull()
            if (sameSong != null) {
                // The song the store also holds, standing at the catalogue's own rank: the
                // store's cover and album stay, the catalogue's playable id is what the
                // player is handed.
                if (!usedStore.add(sameSong.id)) return false
                into.add(
                    sameSong.copy(
                        id = row.id,
                        durationSec = if (row.durationSec > 0) row.durationSec else sameSong.durationSec,
                        thumbnail = sameSong.thumbnail ?: row.thumbnail,
                        album = sameSong.album ?: row.album,
                        match = null
                    )
                )
            } else {
                into.add(row)
            }
            headRoom--
            return true
        }

        for (row in catalogue) {
            if (row.id.isBlank() || !seenIds.add(row.id)) continue
            val title = titleKey(row.title)
            // The title and the artist, not the album: a row called "Hanggang Kailan" on an
            // album named "Rebels Collection 1" is not a Rebels result.
            val hay = title + " " + SongIdentity.artistKey(row.artist)
            if (!typedWords.any { word -> hay.contains(word) }) continue
            val base = baseTitleKey(row.title)
            val match = if (promotableRow(row, typed)) titleMatch(base, typedKey) else TitleMatch.NONE
            var placed = false
            when (match) {
                TitleMatch.EXACT -> placed = takeHead(row, exactHead)
                TitleMatch.PREFIX -> placed = takeHead(row, prefixHead)
                TitleMatch.WORD -> {
                    if (korean) {
                        // Only an official audio (0), a lyric upload (1) or an audio upload (2)
                        // is lifted by a word of the title; a music video or a stage never is.
                        val channel = row.sourceChannel ?: row.artist
                        val gateRow = if (row.uploadTitle != null) row.copy(title = row.uploadTitle) else row
                        val tier = OfficialAudio.playbackTier(gateRow, channel, "", typed, 0L)
                        placed = when (tier) {
                            0 -> takeHead(row, wordOfficial)
                            1 -> takeHead(row, wordLyric)
                            2 -> takeHead(row, wordAudio)
                            else -> false
                        }
                    }
                }
                TitleMatch.NONE -> {}
            }
            if (placed) continue
            if (match == TitleMatch.EXACT || match == TitleMatch.PREFIX) continue
            if (relatedRoom > 0) {
                if (row.id in storeIds) continue
                if (storeFirst.containsKey(runCatching { SongIdentity.key(row) }.getOrNull())) continue
                related.add(row)
                relatedRoom--
            }
        }
        val rest = if (usedStore.isEmpty()) store else store.filterNot { it.id in usedStore }
        // The songs whose own name is the words typed come first, at the catalogue's own
        // rank; then the official rows that carry the word, the official pure audio before
        // the lyric uploads. Everything the store answered keeps its order behind them, and
        // the catalogue's related rows close the page.
        return exactHead + prefixHead + wordOfficial + wordLyric + wordAudio + rest + related
    }

    /** How many of the catalogue's own-title rows one search may lift to the top. */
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
        // v1.1.10: judged against the row's own title (a song named "… Remix" is a song).
        return OfficialAudio.isOfficialMusic(row.uploadTitle ?: row.title, channel, row.artist, row.title)
    }
}
