package dev.lelonio.square.velo.net

/**
 * Apple Music's lyric TTML, as served by the Better Lyrics API.
 *
 * A TTML document is a list of `<p>` paragraphs (one sung line each) whose `<span>`
 * children carry the syllable timing. Both kinds of timestamp appear in the wild:
 * `00:00:12.345` clock values and plain millisecond attributes (`itunes:start="12345"`),
 * so either is read. Text is XML-escaped and may hold `<br/>` and background-vocal spans;
 * the plain text of the line is what the player draws, and only spans with their own
 * timing become word timings — nothing is invented when the source printed none.
 */
object Ttml {

    private val pTag = Regex(
        "<p\\b([^>]*)>(.*?)</p>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val spanTag = Regex(
        "<span\\b([^>]*)>(.*?)</span>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val xmlTag = Regex("<[^>]+>")
    private val attribute = Regex("([A-Za-z_:][-A-Za-z0-9_:.]*)\\s*=\\s*\"([^\"]*)\"")

    private fun attributes(raw: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (m in attribute.findAll(raw)) out[m.groupValues[1].substringAfter(':').lowercase()] = m.groupValues[2]
        return out
    }

    /** `00:01:02.345`, `01:02.345` or `12345` (milliseconds) as milliseconds. */
    fun time(value: String?): Long? {
        val v = value?.trim().orEmpty()
        if (v.isEmpty()) return null
        if (!v.contains(':')) return v.toLongOrNull()
        val parts = v.split(':')
        var sec = 0.0
        for (p in parts) sec = sec * 60 + (p.toDoubleOrNull() ?: return null)
        return (sec * 1000).toLong()
    }

    fun unescape(text: String): String = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")

    fun parse(xml: String): List<LyricLine> {
        if (xml.isBlank()) return emptyList()
        val lines = ArrayList<LyricLine>()
        for (p in pTag.findAll(xml)) {
            val head = attributes(p.groupValues[1])
            val start = time(head["begin"]) ?: time(head["start"]) ?: continue
            val end = time(head["end"]) ?: (start + 3000L)
            val inner = p.groupValues[2]
            val words = ArrayList<LyricWord>()
            for (s in spanTag.findAll(inner)) {
                val attr = attributes(s.groupValues[1])
                val ws = time(attr["begin"]) ?: time(attr["start"]) ?: continue
                val we = time(attr["end"]) ?: (ws + 200L)
                val text = unescape(s.groupValues[2].replace(xmlTag, "")).trim()
                if (text.isEmpty()) continue
                words.add(LyricWord(text, ws, maxOf(we, ws)))
            }
            val text = unescape(inner.replace(xmlTag, " "))
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isEmpty()) continue
            lines.add(
                LyricLine(
                    startMs = start,
                    endMs = maxOf(end, start + 400L),
                    text = text,
                    words = if (words.size >= 2) words.sortedBy { it.startMs } else emptyList()
                )
            )
        }
        return lines.sortedBy { it.startMs }
    }
}
