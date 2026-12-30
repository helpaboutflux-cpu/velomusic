package com.velomusic.app.net

import com.velomusic.app.data.Track

/**
 * The credit block and the title line that some lyric files carry above the words (v2.15.19).
 *
 * KuGou's Korean files, and the odd LRCLIB / NetEase file, open with the song's own heading
 * (`You're Under Arrest - ILLIT`) and the credits (`작사: "hitman" bang/ Slow Rabbit/ ...`,
 * `詞 : ...`, `Composed by ...`). Those lines are not lyrics: they were shown as the first
 * lyric lines and, worse, an English heading was machine-translated under itself. This object
 * drops them at the normalising step, before anything reaches the screen or the translator.
 *
 * The removals are deliberately narrow:
 *  - a credit line is dropped anywhere in the file, but only when the line *starts* with a
 *    known credit label and a colon (or `… by …`);
 *  - a heading is dropped only from the head of the file, and only when it is a `A - B` pair
 *    that names this song (its title or its artist), or the very first line of a file that
 *    goes straight into credits;
 *  - if that would leave no lines at all, the original lines are kept untouched.
 */
object LyricMeta {

    /** `작사:`, `Lyricist:`, `词：`, `编曲 :` … - a known credit label at the start of a line. */
    private val creditLead = Regex(
        "^\\s*(?:" +
            "작사|작곡|편곡|편곡자|작사자|작곡자|작사\\s*[·/&,]\\s*작곡|프로듀서|프로듀싱|프로듀스|보컬|믹싱|믹스|마스터링|마스터|녹음|기타|베이스|드럼|코러스|화음|" +
            "신디사이저|피아노|키보드|스트링|" +
            "lyricists?|lyrics?|composers?|composed|arrangers?|arranged|producers?|produced|songwriters?|writers?|written|" +
            "music|mixed|mixing|mastered|mastering|recorded|recording|engineers?|engineered|vocals?|guitars?|bass|drums?|" +
            "pianos?|keyboards?|synths?|synthesizers?|strings?|chorus|" +
            "作词|作詞|作词人|作詞人|作曲|作曲人|编曲|編曲|编曲人|編曲人|词曲|詞曲|填词|填詞|制作人|製作人|制作|製作|监制|監製|出品|" +
            "词|詞|曲" +
            ")\\s*(?:人|师|師)?\\s*[:：]",
        RegexOption.IGNORE_CASE
    )

    /** `Written by …`, `Produced by …`, `Lyrics by …` - the same credits without a colon. */
    private val creditBy = Regex(
        "^\\s*(?:written|produced|composed|arranged|lyrics?|music|mixed|mastered|recorded|performed)\\s+by\\s+\\S",
        RegexOption.IGNORE_CASE
    )

    /** The `A - B` separator of a heading line. */
    private val dash = Regex("\\s+[-–—]\\s+")

    /** True when this line is a credit line - dropped wherever it stands in the file. */
    fun isCreditLine(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > 220) return false
        return creditLead.containsMatchIn(t) || creditBy.containsMatchIn(t)
    }

    /** True when this line has the shape of a `<title> - <artist>` heading. */
    fun isDashHeading(text: String): Boolean {
        val t = text.trim()
        if (t.length !in 3..80) return false
        val parts = dash.split(t)
        if (parts.size != 2) return false
        val left = parts[0].trim()
        val right = parts[1].trim()
        if (left.length !in 1..40 || right.length !in 1..40) return false
        if (left.none { it.isLetterOrDigit() } || right.none { it.isLetterOrDigit() }) return false
        // A sentence with a full stop or an exclamation is a lyric, not a heading.
        if (t.any { it == '.' || it == '!' || it == '?' }) return false
        return true
    }

    /**
     * A heading that names this song: one side reads like the title (or the artist's own
     * spelling of it) from the track, the other like the artist.
     */
    fun isNamedHeading(text: String, titles: List<String>, artists: List<String>): Boolean {
        if (!isDashHeading(text)) return false
        val parts = dash.split(text.trim())
        val left = norm(parts.getOrElse(0) { "" })
        val right = norm(parts.getOrElse(1) { "" })
        if (left.isEmpty() || right.isEmpty()) return false
        val titleHit = titles.any { similar(left, norm(it)) || similar(right, norm(it)) }
        val artistHit = artists.any { similar(left, norm(it)) || similar(right, norm(it)) }
        return titleHit || artistHit
    }

    /**
     * The lines without their heading and credits. Everything else - timing, word tokens,
     * source - is kept as it came. When nothing would be left, the original lines return.
     */
    fun cleanLines(
        lines: List<LyricLine>,
        titles: List<String> = emptyList(),
        artists: List<String> = emptyList()
    ): List<LyricLine> {
        if (lines.isEmpty()) return lines
        val out = ArrayList<LyricLine>(lines.size)
        var head = true
        for ((i, line) in lines.withIndex()) {
            val text = line.text.trim()
            if (isCreditLine(text)) continue
            if (head) {
                val named = isNamedHeading(text, titles, artists)
                val bareFirst = isDashHeading(text) &&
                    lines.getOrNull(i + 1)?.let { isCreditLine(it.text) } == true
                if (named || bareFirst) continue
                head = false
            }
            out.add(line)
        }
        return if (out.isEmpty()) lines else out
    }

    /** The same clean for a whole answer; a null track still loses its credit lines. */
    fun clean(lyrics: Lyrics, track: Track?): Lyrics {
        if (lyrics.lines.isEmpty()) return lyrics
        val titles = LinkedHashSet<String>()
        val artists = LinkedHashSet<String>()
        if (track != null) {
            titles.add(track.title)
            track.originalTitle?.let { titles.add(it) }
            track.alias?.let { titles.add(it) }
            artists.add(track.artist)
            track.originalArtist?.let { artists.add(it) }
            runCatching {
                LyricsRepository.candidates(track).forEach { (title, artist) ->
                    titles.add(title)
                    if (artist.isNotBlank()) artists.add(artist)
                }
            }
        }
        val kept = cleanLines(lyrics.lines, titles.filter { it.isNotBlank() }, artists.filter { it.isNotBlank() })
        return if (kept === lyrics.lines) lyrics else lyrics.copy(lines = kept)
    }

    /**
     * The text of each line as it goes to the translator: a credit line that somehow reached
     * the page is sent as an empty string, so its slot stays in place and nothing is asked
     * for it.
     */
    fun translateTexts(lines: List<LyricLine>): List<String> =
        lines.map { if (isCreditLine(it.text)) "" else it.text }

    private fun norm(value: String): String =
        value.lowercase().filter { it.isLetterOrDigit() }

    private fun similar(a: String, b: String): Boolean {
        if (a.isEmpty() || b.length < 2) return false
        return a == b || a.contains(b) || b.contains(a)
    }
}
