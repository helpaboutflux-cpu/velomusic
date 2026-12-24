package dev.lelonio.square.velo.data

import dev.lelonio.square.velo.net.ITunes
import dev.lelonio.square.velo.net.OfficialAudio
import kotlin.math.abs

/**
 * v2.15.12: how a www.youtube.com search answer completes an iTunes answer in memory.
 *
 * The visible search list is the official store answer (iTunes US with Korean lookup, Deezer
 * as the second official store). The www.youtube.com rows are used only in memory to give
 * each store row its playable video id ([matchStoreRows]); a fan lyric upload (웅키, 알파,
 * 트렌디 TRENDY) never becomes a row of the list.
 *
 * When neither store answers, [webCatalogue] is the YouTube fallback: a www.youtube.com row
 * is a playable upload (often a fan's lyric video), not the song's official record. Its id
 * stays the playable video id, but its title, artist, album, cover and length are replaced
 * with the iTunes official ones when the store answered the same song. Uploader channels are
 * never shown as the artist, the same official song is kept once, and a lyric upload the
 * store did not know has its title cleaned in the fallback.
 *
 * Pure, so the merge is checked in tests with real answer rows.
 */
object CatalogueMerge {

    /** The song title and artist parsed from a YouTube upload title. */
    data class Credit(val title: String, val artist: String?)

    private val remark = Regex("""[(（\[【]([^)）\]】]*)[)）\]】]""")
    private val trailingBracket = Regex("""^(.+?)\s*[(（\[【]([^)）\]】]*)[)）\]】]\s*$""")
    private val separator = Regex("""\s+[-–—]\s+""")
    private val emoji = Regex("""[\uD83C-\uDBFF\uDC00-\uDFFF\u2600-\u27BF\u2B00-\u2BFF]""")
    private val lyricTail = Regex("""\s*[ㅣ｜|]\s*(lyrics?|가사).*$""", RegexOption.IGNORE_CASE)
    private val trailingRemark = Regex(
        """\s+(official\s*(audio|video|music\s*video|mv|m/v|lyric\s*video)|lyric\s*video|lyrics?\s*(video)?|가사|audio\s*only|audio|m/v|mv|music\s*video|뮤직비디오)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val uploadRemarkWords = listOf(
        "lyric", "lyrics", "가사", "번역", "color coded", "han/rom/eng", "han rom eng",
        "자막", "lrc", "official audio", "official video", "official music video",
        "official mv", "official m/v", "music video", "m/v", "뮤직비디오", "audio only",
        "lyric video", "official lyric", "remaster", "remastered", "eng", "jpn", "chn",
        "kor", "hd", "4k"
    )

    private fun isUploadRemark(inner: String): Boolean {
        val lower = inner.lowercase().trim()
        if (lower.isEmpty()) return false
        // Keep a guest/producer credit and the song's own parenthetical title.
        if (lower.startsWith("feat") || lower.startsWith("ft.") || lower.startsWith("prod") ||
            lower.startsWith("with ")
        ) return false
        return uploadRemarkWords.any { word -> lower == word || lower.contains(word) }
    }

    /**
     * The song title and artist inside a YouTube upload title.
     *
     * `릴러말즈 (Leellamarz) - 거리에서 (Feat. ASH ISLAND) [거리에서]ㅣLyrics/가사` becomes
     * `거리에서 (Feat. ASH ISLAND)` by `릴러말즈 (Leellamarz)`. `🖤…🖤 | 릴러말즈 - 거리에서 ...`
     * keeps what follows the `|`. Only upload remarks are removed: `[가사/Lyrics]`,
     * `ㅣLyrics/가사`, `(Official Audio)`, `(2022 Remastered)`, language notes.
     */
    fun cleanCredit(raw: String): Credit {
        var text = raw.trim()
        if (text.contains('|') || text.contains('｜')) {
            val after = text.substringAfterLast('|').substringAfterLast('｜').trim()
            if (after.isNotEmpty()) text = after
        }
        text = lyricTail.replace(text, " ")
        text = remark.replace(text) { m -> if (isUploadRemark(m.groupValues[1])) " " else m.value }
        var previous = ""
        while (previous != text) {
            previous = text
            text = trailingRemark.replace(text, " ").trim()
        }
        text = text.replace(Regex("\\s+"), " ").trim().trim('-', '–', '—', '|', '·').trim()
        var artist: String? = null
        var title = text
        val sep = separator.find(text)
        if (sep != null) {
            val left = text.substring(0, sep.range.first).trim()
            val right = text.substring(sep.range.last + 1).trim()
            if (left.isNotEmpty() && right.isNotEmpty() && left.length <= 60) {
                artist = left
                title = right
            }
        }
        // A bracket that repeats the song's own name ("거리에서 [거리에서]") comes off.
        val key = SongIdentity.rawTitleKey(title)
        if (key.isNotEmpty()) {
            title = remark.replace(title) { m ->
                val inner = SongIdentity.rawTitleKey(m.groupValues[1])
                if (inner.isNotEmpty() && inner == key) " " else m.value
            }
            title = title.replace(Regex("\\s+"), " ").trim()
        }
        return Credit(title = title, artist = artist?.replace(Regex("\\s+"), " ")?.trim())
    }

    /** An emotional hook with no song credit in it ("🖤여태껏 쓴 곡이 모두 한 …"). */
    fun looksEmotionalPhrase(raw: String): Boolean {
        val text = raw.trim()
        val hook = text.substringBefore('|').substringBefore('｜').trim()
        if (hook.isEmpty()) return false
        val hasCredit = separator.containsMatchIn(hook)
        if (emoji.containsMatchIn(hook) && !hasCredit) return true
        return hook != text && !hasCredit && hook.length >= 12
    }

    /** `김광석 (Kim Kwang Seok)` → `김광석`, when the bracket is the other script. */
    fun koreanLead(text: String): String {
        val trimmed = text.trim()
        val m = trailingBracket.matchEntire(trimmed) ?: return trimmed
        val outer = m.groupValues[1].trim()
        val inner = m.groupValues[2].trim()
        return if (SearchFill.containsHangul(outer) && !SearchFill.containsHangul(inner)) outer else trimmed
    }

    /**
     * The iTunes official row of [store] for this upload, or null when none is clearly the
     * same song.
     *
     * An exact title (brackets and guest credits taken out by [SearchFill.baseTitleKey]) is
     * required. Several singers have a song called `거리에서`, so the artist has to agree
     * (the parsed credit, the store name inside the upload title, or the same act) or the
     * length has to within 5 seconds. Pure, so the choice is checked in tests.
     */
    fun matchStore(
        title: String,
        artist: String?,
        durationSec: Long,
        rawTitle: String,
        store: List<Track>
    ): Track? {
        if (store.isEmpty() || title.isBlank()) return null
        val webKeys = listOf(SearchFill.baseTitleKey(title), SongIdentity.rawTitleKey(title))
            .filter { it.isNotEmpty() }.toSet()
        if (webKeys.isEmpty()) return null
        val lead = artist?.trim()?.takeIf { it.isNotEmpty() }?.let { SongIdentity.artistKey(koreanLead(it)) }.orEmpty()
        val artistKey = artist?.trim()?.takeIf { it.isNotEmpty() }?.let { SongIdentity.artistKey(it) }.orEmpty()
        var best: Track? = null
        var bestScore = -1
        var bestDiff = Long.MAX_VALUE
        for (row in store) {
            val storeKeys = listOf(SearchFill.baseTitleKey(row.title), SongIdentity.rawTitleKey(row.title))
            if (storeKeys.none { it.isNotEmpty() && it in webKeys }) continue
            val storeArtistKey = SongIdentity.artistKey(row.artist)
            val artistScore = when {
                lead.isNotEmpty() && storeArtistKey.isNotEmpty() &&
                    (lead == storeArtistKey || lead.contains(storeArtistKey) || storeArtistKey.contains(lead)) -> 50
                artistKey.isNotEmpty() && artistKey == storeArtistKey -> 50
                // v2.15.12 한글↔영문 아티스트 표: "시스템 서울" upload ↔ "System Seoul" store row.
                artist != null && artist.isNotBlank() &&
                    ArtistAliases.same(row.artist, artist) -> 50
                lead.isNotEmpty() && ArtistAliases.same(row.artist, lead) -> 50
                OfficialAudio.titleNamesArtist(row.artist, rawTitle) -> 45
                !artist.isNullOrBlank() && OfficialAudio.sameArtist(row.artist, artist) -> 45
                else -> 0
            }
            val diff = if (durationSec > 0L && row.durationSec > 0L) abs(durationSec - row.durationSec) else Long.MAX_VALUE
            val durationScore = when {
                diff <= 2L -> 30
                diff <= 5L -> 20
                diff <= 15L -> 8
                else -> 0
            }
            if (artistScore == 0 && durationScore < 20) continue
            val score = 60 + artistScore + durationScore
            if (score > bestScore || (score == bestScore && diff < bestDiff)) {
                best = row
                bestScore = score
                bestDiff = diff
            }
        }
        return best
    }

    /** The official title: a Korean upload title beats an English translation from the store. */
    fun officialTitle(cleanTitle: String, storeTitle: String): String {
        val store = storeTitle.trim()
        val clean = cleanTitle.trim()
        if (store.isEmpty()) return clean
        return if (!SearchFill.containsHangul(store) && SearchFill.containsHangul(clean)) clean else store
    }

    /** The official artist: never the uploader channel; Korean spelling kept over a translation. */
    fun officialArtist(cleanArtist: String?, storeArtist: String): String {
        val store = storeArtist.trim()
        val clean = cleanArtist?.trim().orEmpty()
        if (store.isEmpty()) return if (clean.isEmpty()) "" else koreanLead(clean)
        return if (!SearchFill.containsHangul(store) && SearchFill.containsHangul(clean)) koreanLead(clean) else store
    }

    /**
     * A YouTube row rewritten to the official metadata of the same song in [store], or its
     * cleaned credit when the store does not know it. Never returns the uploader channel as
     * the artist; an emotional hook with no song credit in it is not a result row (null).
     */
    fun officialize(row: Track, store: List<Track>): Track? {
        val credit = cleanCredit(row.title)
        val matched = matchStore(credit.title, credit.artist, row.durationSec, row.title, store)
        val evidence = row.copy(
            uploadTitle = row.uploadTitle ?: row.title,
            uploadArtist = row.uploadArtist ?: row.artist,
            match = null
        )
        if (matched != null) {
            return evidence.copy(
                title = officialTitle(credit.title, matched.title),
                artist = officialArtist(credit.artist, matched.artist),
                album = matched.album ?: row.album,
                thumbnail = matched.thumbnail ?: row.thumbnail,
                durationSec = if (matched.durationSec > 0L) matched.durationSec else row.durationSec
            )
        }
        if (credit.title.isBlank()) return null
        // An emotional hook with no song credit in it is not a result row.
        if ((credit.artist == null || credit.artist.isBlank()) && looksEmotionalPhrase(row.title)) return null
        // Fallback: the cleaned title and the artist parsed from the title. The uploader
        // channel is never shown as the artist (v2.15.12).
        val artist = credit.artist?.let { koreanLead(it) }.orEmpty()
        return evidence.copy(title = credit.title, artist = artist)
    }

    /**
     * Each store row that is still waiting for its stream gets the official upload chosen from
     * [web] by [ITunes.pick] (the label's own M/V / `- Topic` audio, never a stage, a cover or
     * a random re-upload). Rows that do not match stay as they are.
     *
     * v2.15.12: this is the only use of the www.youtube.com rows when the store answered —
     * the visible list stays the official store rows.
     */
    fun matchStoreRows(store: List<Track>, web: List<Track>): List<Track> {
        if (store.isEmpty() || web.isEmpty()) return store
        return store.map { row ->
            if (!row.needsMatch) row
            else runCatching { ITunes.pick(row, web) }.getOrNull() ?: row
        }
    }

    /**
     * The `www.youtube.com` search rows that may stand as a song answer on their own:
     * the official pure audio (priority 0), a lyric/audio video (1) or another official
     * upload (2). A music video, a stage, a fancam, a cover or an unvouched re-upload is not
     * one. Used only when both official stores answered nothing.
     *
     * Each row is rewritten to the official metadata of the same song in [store] (its YouTube
     * id stays), duplicates of one official song are kept once (the official audio first),
     * and the official pure audio rows lead the lyric uploads.
     */
    fun webCatalogue(
        q: String,
        web: List<Track>,
        store: List<Track> = emptyList(),
        maxTier: Int = 2
    ): List<Track> {
        if (web.isEmpty()) return emptyList()
        data class Held(val index: Int, val row: Track, val tier: Int, val matched: Boolean)
        val held = LinkedHashMap<String, Held>()
        for ((index, row) in web.withIndex()) {
            val channel = row.sourceChannel ?: row.artist
            if (!OfficialAudio.isSearchableSong(row.title, channel, q)) continue
            val tier = OfficialAudio.searchPriority(row, q)
            if (tier > maxTier) continue
            val enriched = officialize(row, store) ?: continue
            val key = SongIdentity.key(enriched).takeIf { it != "|" } ?: ("id:" + row.id)
            val candidate = Held(index, enriched, tier, enriched.album != null)
            val old = held[key]
            if (old == null) {
                held[key] = candidate
            } else if (candidate.tier < old.tier ||
                (candidate.tier == old.tier && candidate.matched && !old.matched)
            ) {
                // The better upload of the same song takes the first song's place.
                held[key] = candidate.copy(index = old.index)
            }
        }
        return held.values
            .sortedWith(compareBy<Held> { it.tier }.thenBy { it.index })
            .map { it.row }
    }

    /**
     * v2.15.12: any YouTube answer rows rewritten so the uploader channel is never shown as
     * the artist (the last-resort YouTube fallback of a search). Rows with no song credit at
     * all are dropped; order is kept.
     */
    fun officializeRows(rows: List<Track>, store: List<Track> = emptyList()): List<Track> =
        rows.mapNotNull { runCatching { officialize(it, store) }.getOrNull() }
}
