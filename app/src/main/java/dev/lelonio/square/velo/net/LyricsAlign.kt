package dev.lelonio.square.velo.net

import kotlin.math.abs

/**
 * Cross-checks a line-timed lyric file against the caption track of the exact video that
 * is playing.
 *
 * LRCLIB is timed to the recording it was written for. A music video usually has an intro,
 * a cold open or an extra verse, so the file's first line can sit several seconds away from
 * where the singer actually starts, and the whole song then reads "late" or "early" by that
 * constant. The caption track is cut to this video, so comparing the two gives that shift:
 * lines whose words can be recognised in the captions vote, and the median of the votes is
 * the offset applied to every line. Caption words are also attached to the matching lines,
 * which upgrades a character sweep to real word timing.
 *
 * Everything here is pure and unit-tested; it never throws on odd input.
 */
object LyricsAlign {

    private const val MIN_SIMILARITY = 0.42
    private const val SEARCH_WINDOW_MS = 7000L
    private const val MAX_OFFSET_MS = 20000L

    fun normalize(text: String): String =
        text.lowercase()
            .replace(Regex("[^0-9a-z가-힣ぁ-んァ-ヶ一-龥 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Character-bigram Jaccard similarity; order-insensitive and script-agnostic. */
    fun similarity(a: String, b: String): Double {
        val x = normalize(a)
        val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        val gx = bigrams(x)
        val gy = bigrams(y)
        if (gx.isEmpty() || gy.isEmpty()) return 0.0
        var shared = 0
        val counts = HashMap<String, Int>()
        for (g in gx) counts[g] = (counts[g] ?: 0) + 1
        for (g in gy) {
            val c = counts[g] ?: continue
            if (c > 0) {
                shared++
                counts[g] = c - 1
            }
        }
        return (2.0 * shared) / (gx.size + gy.size)
    }

    private fun bigrams(s: String): List<String> {
        val compact = s.replace(" ", "")
        if (compact.length < 2) return if (compact.isEmpty()) emptyList() else listOf(compact)
        return (0 until compact.length - 1).map { compact.substring(it, it + 2) }
    }

    /**
     * The best guess at how far the lyric file sits from the video, in milliseconds.
     * Positive means the lines must be pushed later. Null when there is not enough
     * agreement to justify touching the file at all.
     */
    fun estimateOffset(lines: List<LyricLine>, captions: List<LyricLine>): Long? {
        if (lines.size < 3 || captions.size < 3) return null
        val votes = ArrayList<Long>(lines.size)
        for (line in lines) {
            val near = captions.filter { abs(it.startMs - line.startMs) <= SEARCH_WINDOW_MS }
            if (near.isEmpty()) continue
            val best = near.maxByOrNull { similarity(it.text, line.text) } ?: continue
            if (similarity(best.text, line.text) < MIN_SIMILARITY) continue
            votes.add(best.startMs - line.startMs)
        }
        if (votes.size < 3) return null
        votes.sort()
        val median = votes[votes.size / 2]
        // A handful of lines already agreeing at zero needs no shift.
        if (abs(median) < 250) return 0L
        if (abs(median) > MAX_OFFSET_MS) return null
        return median
    }

    /**
     * Rebuilds [lines] with the caption track's word times attached wherever a line can be
     * matched, shifted into the lyric file's own time base.
     */
    fun attachWords(lines: List<LyricLine>, captions: List<LyricLine>, offsetMs: Long): List<LyricLine> {
        if (captions.isEmpty()) return lines
        return lines.map { line ->
            if (line.words.size >= 2) return@map line
            // The caption times are the truth; remove the offset to speak in file time.
            val windowStart = line.startMs + offsetMs
            val windowEnd = line.endMs + offsetMs
            val near = captions.filter { it.startMs in (windowStart - 400)..(windowEnd + 400) }
            if (near.isEmpty()) return@map line
            val best = near.maxByOrNull { similarity(it.text, line.text) } ?: return@map line
            if (similarity(best.text, line.text) < 0.5) return@map line
            if (best.words.size < 2) return@map line
            val shifted = best.words.map { w ->
                w.copy(startMs = w.startMs - offsetMs, endMs = w.endMs - offsetMs)
            }
            if (shifted.first().startMs < line.startMs - 600) return@map line
            // Only the rhythm is borrowed: the words on screen are always the database
            // line's own text, so a speech-recognised caption can never replace a correct
            // lyric with its own misspelling.
            val words = spread(line.text, shifted.first().startMs, shifted.last().endMs)
            if (words.isEmpty()) return@map line
            line.copy(words = words, endMs = maxOf(line.endMs, words.last().endMs))
        }
    }

    /**
     * Splits [text] into words whose times span [startMs]..[endMs], weighted by length.
     * The line's text is kept exactly as the database wrote it; only the timing comes
     * from elsewhere.
     */
    fun spread(text: String, startMs: Long, endMs: Long): List<LyricWord> {
        val tokens = text.split(' ').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        val span = (endMs - startMs).coerceAtLeast(tokens.size * 120L)
        val total = tokens.sumOf { it.length + 1 }.coerceAtLeast(1)
        var cursor = startMs
        return tokens.mapIndexed { index, token ->
            val part = span * (token.length + 1) / total
            val withSpace = if (index < tokens.lastIndex) "$token " else token
            LyricWord(withSpace, cursor, cursor + part).also { cursor += part }
        }
    }

    /** How strongly the lyric timing agrees with the video, 0..1. */
    fun confidence(lines: List<LyricLine>, captions: List<LyricLine>): Float {
        if (lines.isEmpty() || captions.isEmpty()) return 0f
        var hits = 0
        var checked = 0
        for (line in lines.take(30)) {
            val near = captions.filter { abs(it.startMs - line.startMs) <= SEARCH_WINDOW_MS }
            if (near.isEmpty()) continue
            checked++
            val best = near.maxByOrNull { similarity(it.text, line.text) } ?: continue
            if (similarity(best.text, line.text) >= MIN_SIMILARITY) hits++
        }
        if (checked == 0) return 0f
        return hits.toFloat() / checked
    }
}
