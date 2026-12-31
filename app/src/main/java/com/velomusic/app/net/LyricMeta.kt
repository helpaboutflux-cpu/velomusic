package com.velomusic.app.net

import com.velomusic.app.data.Track

/**
 * The credit block and the title line that some lyric files carry above the words (v2.15.19,
 * broadened v2.15.20).
 *
 * KuGou's Korean files, and the odd LRCLIB / NetEase file, open with the song's own heading
 * (`You're Under Arrest - ILLIT`) and the credits (`작사: "hitman" bang/ Slow Rabbit/ ...`,
 * `詞 : ...`, `Composed by ...`, `Produced by：The Wavys`, `Keyboard：...`). Those lines are
 * not lyrics: they were shown as the first lyric lines and, worse, an English heading was
 * machine-translated under itself. This object drops them at the normalising step, before
 * anything reaches the screen or the translator.
 *
 * v2.15.20: a KuGou krc file (It's Me - ILLIT) still leaked two kinds of credit line:
 *  - `Produced by：The Wavys` / `Produced by : The Wavys`: the "… by …" form with a colon
 *    (full-width or not, with or without spaces) right after `by` never matched;
 *  - `(Jack Brady/Jordan Roman/Sorana/Rollo/The Deep/유라(youra))`: the parenthesised list of
 *    names that follows the credits. It is now dropped on its own (a bracketed slash list)
 *    and also when it directly follows a credit line;
 *  - compound roles such as `Drum Programming：`, `Background Vocals：`, `Vocal Arrangement：`,
 *    `Digital Editing：`, `Recording Engineers：`, `Mix Engineer：` are recognised as credit
 *    labels too.
 *
 * The removals stay deliberately narrow:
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
            // v2.15.20: the compound roles a KuGou krc credits block uses.
            "drum\\s+programming|background\\s+vocals?|gang\\s+vocals?|" +
            "vocal\\s+(?:arrangement|production|director|editing|engineers?)|" +
            "digital\\s+editing|recording\\s+engineers?|mix(?:ing)?\\s+engineers?|mastering\\s+engineers?|" +
            "executive\\s+producers?|a&r|artwork|photography|creative\\s+direction|choreography|" +
            "作词|作詞|作词人|作詞人|作曲|作曲人|编曲|編曲|编曲人|編曲人|词曲|詞曲|填词|填詞|制作人|製作人|制作|製作|监制|監製|出品|" +
            "词|詞|曲" +
            ")\\s*(?:人|师|師)?\\s*[:：]\\s*",
        RegexOption.IGNORE_CASE
    )

    /**
     * `Written by …`, `Produced by …`, `Produced by：…`, `Produced by : …` - the same credits
     * without (or with) a colon after `by`. v2.15.20: the colon and any spaces around it are
     * optional, so the full-width `Produced by：The Wavys` is a credit line too.
     */
    private val creditBy = Regex(
        "^\\s*(?:written|produced|composed|arranged|lyrics?|music|mixed|mastered|recorded|performed)\\s+by\\s*[:：]?\\s*\\S",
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

    /**
     * True when this line is a parenthesised list of names separated by slashes - the line
     * that follows a credits block (`(Jack Brady/Jordan Roman/Sorana/Rollo/The Deep/유라(youra))`).
     * Every slash-separated piece has to be short and there is no sentence punctuation, so a
     * lyric that happens to sit in brackets with a slash is not taken by mistake (v2.15.20).
     */
    fun isParenNameList(text: String): Boolean {
        val t = text.trim()
        if (t.length !in 3..220) return false
        if (!t.startsWith("(") || !t.endsWith(")")) return false
        val inner = t.substring(1, t.length - 1)
        if (!inner.contains('/')) return false
        if (inner.any { it == '.' || it == '!' || it == '?' }) return false
        val parts = inner.split('/')
        if (parts.size < 2) return false
        return parts.all { it.trim().length in 1..40 }
    }

    /** A line wrapped in parentheses, e.g. the name list that directly follows a credit line. */
    private fun isParenWrapped(text: String): Boolean {
        val t = text.trim()
        if (t.length !in 3..220) return false
        if (!t.startsWith("(") || !t.endsWith(")")) return false
        return t.none { it == '.' || it == '!' || it == '?' }
    }

    /**
     * The meta lines of a lyric file in order: whether each line is dropped, given whether
     * the line before it was a credit/meta line. Shared by [cleanLines] and [translateTexts]
     * so the screen and the translator always agree on which lines are not words.
     */
    private fun metaFlags(lines: List<LyricLine>): BooleanArray {
        val out = BooleanArray(lines.size)
        var prevCredit = false
        for ((i, line) in lines.withIndex()) {
            val text = line.text.trim()
            val credit = isCreditLine(text)
            val afterCredit = prevCredit && isParenWrapped(text)
            out[i] = credit || isParenNameList(text) || afterCredit
            // A run of bracketed lines after a credit block stays part of that block.
            prevCredit = credit || afterCredit
        }
        return out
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
        val meta = metaFlags(lines)
        val out = ArrayList<LyricLine>(lines.size)
        var head = true
        for ((i, line) in lines.withIndex()) {
            val text = line.text.trim()
            if (meta[i]) continue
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
     * the page - and the parenthesised name list that follows it - is sent as an empty
     * string, so its slot stays in place and nothing is asked for it (v2.15.20).
     */
    fun translateTexts(lines: List<LyricLine>): List<String> {
        val meta = metaFlags(lines)
        return lines.mapIndexed { i, line -> if (meta[i]) "" else line.text }
    }

    private fun norm(value: String): String =
        value.lowercase().filter { it.isLetterOrDigit() }

    private fun similar(a: String, b: String): Boolean {
        if (a.isEmpty() || b.length < 2) return false
        return a == b || a.contains(b) || b.contains(a)
    }
}
