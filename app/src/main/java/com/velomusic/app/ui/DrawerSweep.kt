package com.velomusic.app.ui

import com.velomusic.app.net.LyricLine

/**
 * Word-by-word karaoke for the 4B drawer's live lyric preview (v2.15.21).
 *
 * The lyrics page and the old foot pill lit the words of the line being sung through
 * `buildSweep` - an [androidx.compose.ui.text.AnnotatedString] rebuilt at the sweep clock's
 * 33ms step. The drawer preview is a single centred line that is on screen the whole time a
 * song plays, so it paints the same idea a different way: the line is drawn twice - once in
 * the dim "not sung yet" tone and once in the full ink - and the full-ink copy is clipped to
 * the edge the singing has reached. The edge is worked out from the playhead inside the draw
 * lambda, so a frame only redraws that one text (no recomposition, no AnnotatedString built)
 * and the ink sweeps at the display's own pace through the word being sung.
 *
 * Plain Kotlin, so where the ink stands and where its edge falls can be checked in a unit test
 * without a device.
 */
object DrawerSweep {

    /**
     * Where the karaoke ink stands inside one line of `line.text`:
     *  - [wordStart]..[wordEnd) is the timed word being sung, at [fraction] (0..1) of it;
     *  - [fullChars] is the character index the current word begins at (everything before it
     *    is already sung);
     *  - [done] means the whole line is lit.
     * Before the first word starts, [fraction] is 0 and the edge rests at the line's start.
     */
    data class Place(
        val fullChars: Int,
        val wordStart: Int,
        val wordEnd: Int,
        val fraction: Float,
        val done: Boolean
    )

    /**
     * The character ranges of the timed words inside `line.text`, in order, or null when the
     * line has no usable word timing or its tokens do not spell `line.text` in order (then
     * the drawer keeps the line-level bold preview rather than guessing).
     *
     * KRC files split a line into syllable tokens that are trimmed on parse (`새로`, `움이` of
     * `새로움이`), and enhanced LRC keeps whatever spacing it had, so each token is looked up
     * in the line's own text from where the last one ended - the same walk `buildSweep` does.
     */
    fun ranges(line: LyricLine): List<IntRange>? {
        val full = line.text
        if (full.isEmpty() || line.words.size < 2) return null
        val out = ArrayList<IntRange>(line.words.size)
        var cursor = 0
        for (word in line.words) {
            if (word.text.isBlank()) continue
            val found = full.indexOf(word.text, cursor)
            if (found < 0) return null
            out.add(found until found + word.text.length)
            cursor = found + word.text.length
        }
        return if (out.size >= 2) out else null
    }

    /**
     * Where the ink stands at [positionMs]. The same lead the lyrics page gives its words
     * ([LyricsSpec.WORD_LEAD_MS]) is applied so the ink lands with the beat rather than
     * trailing it. Null when [line] has no usable word timing.
     */
    fun place(line: LyricLine, positionMs: Long, leadMs: Long = LyricsSpec.WORD_LEAD_MS): Place? {
        val ranges = ranges(line) ?: return null
        val words = line.words.filter { it.text.isNotBlank() }
        if (words.size != ranges.size) return null
        val at = positionMs + leadMs
        val last = words.last()
        if (at >= last.endMs) {
            val end = ranges.last()
            return Place(line.text.length, end.first, end.last + 1, 1f, done = true)
        }
        var current = -1
        for (i in words.indices) {
            if (words[i].startMs <= at) current = i else break
        }
        if (current < 0) {
            // Before the first word: nothing is sung yet.
            return Place(0, ranges[0].first, ranges[0].first, 0f, done = false)
        }
        val word = words[current]
        val span = (word.endMs - word.startMs).coerceAtLeast(1L)
        val fraction = ((at - word.startMs).toFloat() / span).coerceIn(0f, 1f)
        val range = ranges[current]
        return Place(range.first, range.first, range.last + 1, fraction, done = false)
    }

    /**
     * The right edge (px) of the lit ink for [place] on a line [width] px wide: everything
     * before the current word, then that word's own span times its progress. [left] and
     * [right] give a character's horizontal bounds in the laid-out text.
     */
    fun edgePx(place: Place, left: (Int) -> Float, right: (Int) -> Float, width: Float): Float {
        if (width <= 0f) return 0f
        if (place.done) return width
        if (place.wordEnd <= place.wordStart) {
            val at = if (place.fullChars > 0) right(place.fullChars - 1) else left(place.wordStart)
            return at.coerceIn(0f, width)
        }
        val start = left(place.wordStart)
        val end = right(place.wordEnd - 1)
        val edge = start + (end - start) * place.fraction.coerceIn(0f, 1f)
        return edge.coerceIn(0f, width)
    }
}
