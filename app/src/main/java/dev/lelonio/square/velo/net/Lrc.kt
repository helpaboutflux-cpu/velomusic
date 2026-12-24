package dev.lelonio.square.velo.net

import org.json.JSONObject

data class LyricWord(val text: String, val startMs: Long, val endMs: Long)

data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList()
) {
    val end: Long
        get() = when {
            endMs > startMs -> endMs
            else -> startMs + 4000
        }

    val hasWords: Boolean get() = words.size >= 2 && words.all { it.endMs >= it.startMs }
}

data class Lyrics(
    val lines: List<LyricLine>,
    val source: String,
    val synced: Boolean,
    val plain: String? = null,
    /** Millisecond shift that lines the file up with the recording that is playing. */
    val autoOffsetMs: Long = 0L,
    /** How much the timing was trusted: 0 when nothing could be cross-checked. */
    val confidence: Float = 0f,
    /** Length of the lyric source, when the provider reports one. */
    val sourceDurationMs: Long = 0L,
    /** True when the only words available were YouTube's own speech recognition. */
    val asr: Boolean = false
) {
    val isEmpty: Boolean get() = lines.isEmpty()

    val hasWordTiming: Boolean get() = lines.any { it.words.size >= 2 }
}

/**
 * LRC and YouTube caption parsing. Both feed the same line model; when a line carries
 * per-word times the player sweeps word by word, otherwise it estimates a smooth sweep
 * from the character layout between line timestamps.
 */
/**
 * KuGou's `krc` lyric file: the same words as an LRC, with a timestamp per syllable.
 *
 * The download endpoint hands the file back base64-encoded; the bytes are the four ASCII
 * letters `krc1` followed by a zlib stream that has been XOR-ed with a fixed 16-byte key.
 * Inside, a line is `[start,duration]<offset,duration,0>word` repeated, offset counted from
 * the line's own start. A file that only carries plain `[mm:ss.xx]` lines is read by the
 * ordinary LRC parser instead, so one entry point covers both shapes.
 */
object Krc {

    private val key = intArrayOf(
        0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47,
        0x51, 0x36, 0x31, 0x2d, 0xce, 0xd2, 0x6e, 0x69
    )

    private val lineTag = Regex("^\\[(\\d+),(\\d+)](.*)$")
    private val wordTag = Regex("<(\\d+),(\\d+),\\d+>([^<]*)")
    /** The tag alone, so the line's own text (with its spaces) can be read back. */
    private val wordMark = Regex("<\\d+,\\d+,\\d+>")

    /** The UTF-8 text inside a downloaded krc file, or null when it is not one. */
    fun decode(raw: ByteArray): String? = runCatching {
        if (raw.size < 12) return null
        if (String(raw, 0, 4, Charsets.US_ASCII) != "krc1") return null
        val body = ByteArray(raw.size - 4)
        for (i in 4 until raw.size) {
            body[i - 4] = (raw[i].toInt() xor key[(i - 4) % key.size]).toByte()
        }
        java.util.zip.InflaterInputStream(java.io.ByteArrayInputStream(body)).use {
            it.readBytes().toString(Charsets.UTF_8)
        }
    }.getOrNull()

    /** The lines of a decoded krc file, with word timing where it has any. */
    fun parse(text: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        val plain = StringBuilder()
        for (raw in text.split('\n')) {
            val line = raw.trim('\r', ' ', '\uFEFF')
            if (line.isEmpty()) continue
            val match = lineTag.find(line)
            if (match == null) {
                plain.append(line).append('\n')
                continue
            }
            val start = match.groupValues[1].toLongOrNull() ?: continue
            val duration = match.groupValues[2].toLongOrNull() ?: 0L
            val body = match.groupValues[3]
            if (body.contains("[language:") || body.startsWith("[id:")) continue
            val words = wordTag.findAll(body).mapNotNull { word ->
                val offset = word.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val length = word.groupValues[2].toLongOrNull() ?: 0L
                val text = word.groupValues[3].trim()
                if (text.isEmpty()) null else LyricWord(text, start + offset, start + offset + length)
            }.toList()
            // The line as it is written, with the tags taken out and nothing else changed:
            // a syllable-level file splits one word into several tokens (새로 / 움이), and
            // joining the tokens with spaces would have broken the word in the line that
            // is not playing. The tokens only carry the timing of each piece.
            val lineText = body.replace(wordMark, "").replace(Regex("[ \\t]+"), " ").trim()
            val koText = LyricCredits.ko(lineText)
            when {
                words.size >= 2 -> out.add(
                    if (koText != lineText) {
                        // A credit line's Chinese label was translated; its syllable tokens
                        // still carry the Chinese label, so the line is shown as a plain one.
                        LyricLine(startMs = start, endMs = start + duration, text = koText)
                    } else {
                        LyricLine(
                            startMs = start,
                            endMs = start + duration,
                            text = lineText.ifBlank { words.joinToString(" ") { it.text } },
                            words = words
                        )
                    }
                )
                body.isNotBlank() && !words.any { it.text.isNotBlank() } -> {
                    val clean = LyricCredits.ko(body.replace(wordTag, " ").trim())
                    // A Chinese translation line wears a different brace pair; it is kept
                    // as the line's text only when no Korean/English line came with it.
                    if (clean.isNotEmpty()) out.add(LyricLine(start, start + duration, clean))
                }
                words.size == 1 -> {
                    val single = LyricCredits.ko(words[0].text)
                    if (single != words[0].text) out.add(LyricLine(start, start + duration, single))
                    else out.add(LyricLine(start, start + duration, words[0].text, words))
                }
            }
        }
        if (out.isEmpty()) return Lrc.parse(text)
        val extra = if (plain.isNotBlank()) Lrc.parse(plain.toString()) else emptyList()
        return (out + extra).distinctBy { it.startMs }.sortedBy { it.startMs }
    }
}

/**
 * The credit labels of the Chinese lyric files (v2.15.5).
 *
 * Kugou, QQ Music and NetEase write a song's credits as `词 : 이름`, `曲 : 이름`,
 * `编曲 : 이름`: the labels are Chinese whatever language the song is in, so a K-pop
 * track's credits page read `词 : 정중식 / 曲 : 정중식 / 编曲 : 우주비`. The label before the
 * colon at the start of a line is translated to the Korean word the listener expects; the
 * names after it and every other line - Chinese or Japanese lyrics included - are left
 * exactly as they are. A line is only rewritten when every label on its left is known.
 */
object LyricCredits {

    private val map: Map<String, String> = mapOf(
        "词" to "작사", "詞" to "작사", "作词" to "작사", "作詞" to "작사", "填词" to "작사", "填詞" to "작사",
        "作词人" to "작사", "作詞人" to "작사",
        "曲" to "작곡", "作曲" to "작곡", "作曲人" to "작곡",
        "词曲" to "작사·작곡", "詞曲" to "작사·작곡",
        "编曲" to "편곡", "編曲" to "편곡", "编曲人" to "편곡", "編曲人" to "편곡",
        "制作" to "프로듀싱", "製作" to "프로듀싱", "制作人" to "프로듀싱", "製作人" to "프로듀싱",
        "监制" to "프로듀싱", "監製" to "프로듀싱", "出品" to "프로듀싱",
        "混音" to "믹싱", "混音师" to "믹싱", "混音師" to "믹싱", "混音工程师" to "믹싱",
        "母带" to "마스터링", "母帶" to "마스터링", "母带处理" to "마스터링", "母帶處理" to "마스터링",
        "母带工程师" to "마스터링", "母帶工程師" to "마스터링",
        "吉他" to "기타", "贝斯" to "베이스", "貝斯" to "베이스", "鼓" to "드럼", "架子鼓" to "드럼",
        "和声" to "코러스", "和聲" to "코러스", "和音" to "코러스", "伴唱" to "코러스",
        "录音" to "녹음", "錄音" to "녹음", "录音师" to "녹음", "錄音師" to "녹음", "录音室" to "녹음",
        "人声" to "보컬", "人聲" to "보컬", "主唱" to "보컬",
        "弦乐" to "스트링", "弦樂" to "스트링", "钢琴" to "피아노", "鋼琴" to "피아노",
        "键盘" to "키보드", "鍵盤" to "키보드", "合成器" to "신디사이저"
    )

    /** A line that begins `label : text`, where the label is a few Han characters or separators. */
    private val lead = Regex("^\\s*([\u4e00-\u9fff\u3400-\u4dbf\u00b7/&、,，\\s]{1,16}?)\\s*[:：]\\s*(.*)$")

    private val split = Regex("\\s*[/&、,，]\\s*")

    /** The line with its leading credit labels in Korean, or the line itself when it is not one. */
    fun ko(line: String): String {
        val m = lead.matchEntire(line) ?: return line
        val labels = m.groupValues[1].trim()
        val rest = m.groupValues[2]
        if (labels.isEmpty()) return line
        val parts = labels.split(split).filter { it.isNotBlank() }
        if (parts.isEmpty()) return line
        val mapped = parts.map { map[it.trim()] ?: return line }
        // "词 / 曲" keeps its slash; a lone label stands as it is. The colon becomes a Korean one.
        val out = mapped.distinct().joinToString(" / ")
        return if (rest.isBlank()) "$out:" else "$out: $rest"
    }
}

object Lrc {

    /** `[mm:ss]`, `[mm:ss.x]`, `[mm:ss.xx]` and `[mm:ss.xxx]`, plus the `mm:ss:xx` variant. */
    private val timeTag = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")

    /** Enhanced LRC word tag `<mm:ss.xx>`. */
    private val wordTag = Regex("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>")

    /** `[offset:-250]` is a global shift in milliseconds, positive meaning "show later". */
    private val offsetTag = Regex("\\[offset:\\s*([+-]?\\d+)\\s*]", RegexOption.IGNORE_CASE)

    private val metaTag = Regex("^\\[(ar|ti|al|by|re|ve|length|au|offset|tool):.*]$", RegexOption.IGNORE_CASE)

    fun parse(input: String): List<LyricLine> {
        val raw = input.replace("\r\n", "\n").replace('\r', '\n')
        val globalOffset = offsetTag.find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        if (!timeTag.containsMatchIn(raw)) return emptyList()

        data class Row(val start: Long, val text: String)

        val rows = ArrayList<Row>()
        for (line in raw.split('\n')) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || metaTag.matches(trimmed)) continue
            val matches = timeTag.findAll(line).toList()
            if (matches.isEmpty()) continue
            var lastEnd = 0
            for (m in matches) lastEnd = m.range.last + 1
            val body = LyricCredits.ko(line.substring(lastEnd).trim())
            if (body.isEmpty()) continue
            // `[00:12.34][01:23.45]same words` repeats one line at several times.
            for (m in matches) {
                rows.add(
                    Row(
                        timeMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3]) + globalOffset,
                        body
                    )
                )
            }
        }
        if (rows.isEmpty()) return emptyList()

        rows.sortBy { it.start }

        // A file that repeats the same timestamp twice would otherwise make a zero-length
        // line whose sweep divides by zero.
        val unique = ArrayList<Row>(rows.size)
        for (row in rows) {
            val last = unique.lastOrNull()
            if (last != null && last.start == row.start && last.text == row.text) continue
            unique.add(row)
        }

        val lines = ArrayList<LyricLine>(unique.size)
        for ((index, row) in unique.withIndex()) {
            val next = unique.getOrNull(index + 1)?.start
            val words = parseWords(row.text, row.start, next)
            val text = if (words.isNotEmpty()) words.joinToString("") { it.text }.trim() else row.text
            val end = next ?: (row.start + 4000)
            lines.add(LyricLine(row.start, end, text, words))
        }
        return lines
    }

    private fun parseWords(body: String, lineStart: Long, lineEnd: Long?): List<LyricWord> {
        val marks = wordTag.findAll(body).toList()
        if (marks.isEmpty()) return emptyList()
        val words = ArrayList<LyricWord>()

        // Anything before the first word tag belongs to the line start; dropping it used to
        // silently shorten the line and shift every later word.
        val lead = body.substring(0, marks.first().range.first)
        if (lead.isNotBlank()) {
            words.add(LyricWord(lead, lineStart, marks.first().let { timeMillis(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }))
        }
        for ((i, m) in marks.withIndex()) {
            val start = timeMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3])
            val textStart = m.range.last + 1
            val textEnd = marks.getOrNull(i + 1)?.range?.first ?: body.length
            val text = body.substring(textStart, textEnd)
            if (text.isEmpty()) continue
            val end = marks.getOrNull(i + 1)?.let {
                timeMillis(it.groupValues[1], it.groupValues[2], it.groupValues[3])
            } ?: lineEnd ?: (start + 2000)
            words.add(LyricWord(text, start, maxOf(end, start + 60)))
        }
        // A word that starts before the previous one ended makes the sweep run backwards.
        return words.sortedBy { it.startMs }.mapIndexed { index, word ->
            val nextStart = words.getOrNull(index + 1)?.startMs
            word.copy(endMs = if (nextStart != null) maxOf(nextStart, word.startMs + 40) else word.endMs)
        }
    }

    private fun timeMillis(min: String, sec: String, frac: String?): Long {
        val m = min.toLongOrNull() ?: 0
        val s = sec.toLongOrNull() ?: 0
        val f = when {
            frac.isNullOrEmpty() -> 0L
            // `.5` is half a second and `.50` is 500ms: a two-digit fraction is
            // hundredths, a three-digit one is milliseconds. Reading `.50` as 50ms was
            // the reason every line landed slightly early.
            frac.length == 1 -> frac.toLong() * 100
            frac.length == 2 -> frac.toLong() * 10
            else -> frac.take(3).toLong()
        }
        return m * 60_000 + s * 1_000 + f
    }

    /**
     * YouTube timedtext json3, which carries per-word offsets.
     *
     * The events are already cut to this exact video, so they are the best timing the app
     * can get; the text is what the caption track says. Two quirks are handled: `aAppend`
     * events continue the previous line instead of starting one, and a segment without a
     * `tOffsetMs` continues from the end of the word before it rather than jumping to the
     * line start.
     */
    fun parseJson3(json: String): List<LyricLine> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val events = root.optJSONArray("events") ?: return emptyList()

        val lines = ArrayList<LyricLine>()
        var appendTarget: Int = -1

        for (i in 0 until events.length()) {
            val e = events.optJSONObject(i) ?: continue
            val segs = e.optJSONArray("segs") ?: continue
            val append = e.optInt("aAppend", 0) == 1
            val base = e.optLong("tStartMs", -1L)
            val duration = e.optLong("dDurationMs", 0L)

            // Words of this event, in absolute time.
            val words = ArrayList<LyricWord>()
            var cursor = if (base >= 0) base else (lines.lastOrNull()?.end ?: 0L)
            for (j in 0 until segs.length()) {
                val s = segs.optJSONObject(j) ?: continue
                val t = s.optString("utf8")
                if (t.isEmpty()) continue
                val offset = if (s.has("tOffsetMs")) s.optLong("tOffsetMs") else -1L
                val start = if (offset >= 0) (if (base >= 0) base else cursor) + offset else cursor
                if (t == "\n") {
                    // A newline inside an event starts a new line at that word's time.
                    if (words.isNotEmpty()) {
                        flush(words, lines, base, duration)
                        words.clear()
                    }
                    cursor = start
                    continue
                }
                words.add(LyricWord(t, start, 0))
                cursor = start + 200
            }
            if (words.isEmpty()) continue

            if (append && appendTarget >= 0) {
                val target = lines[appendTarget]
                val merged = target.words + words
                val start = target.startMs
                val text = merged.joinToString("") { it.text }.trim()
                lines[appendTarget] = LyricLine(start, maxOf(target.endMs, words.last().startMs + 400), text, merged)
                appendTarget = appendTarget
            } else {
                val before = lines.size
                flush(words, lines, base, duration)
                if (lines.size > before) appendTarget = lines.size - 1
            }
        }

        val out = ArrayList<LyricLine>(lines.size)
        val seen = HashSet<String>()
        for (line in lines.sortedBy { it.startMs }) {
            val key = line.text.lowercase().trim() + "|" + (line.startMs / 1200)
            if (!seen.add(key)) continue
            out.add(line)
        }
        return out
    }

    private fun flush(words: List<LyricWord>, into: ArrayList<LyricLine>, base: Long, duration: Long) {
        if (words.isEmpty()) return
        val start = words.first().startMs
        val text = words.joinToString("") { it.text }.trim()
        if (text.isEmpty()) return
        val naturalEnd = if (duration > 0 && base >= 0) base + duration else words.last().startMs + 1800
        val end = maxOf(naturalEnd, words.last().startMs + 350)
        val filled = words.mapIndexed { index, w ->
            val nextStart = words.getOrNull(index + 1)?.startMs ?: end
            w.copy(endMs = maxOf(nextStart, w.startMs + 40))
        }
        into.add(LyricLine(start, end, text, filled))
    }

    fun plain(text: String): List<LyricLine> =
        text.replace("\r\n", "\n").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            .map { LyricLine(0L, 0L, it) }

    /**
     * The line only sweeps word by word when the source printed real word times (enhanced
     * LRC, Netease `yrc`, YouTube json3). A line-timed file is painted as a whole line: a
     * sweep estimated from character widths runs ahead of a slow singer and behind a fast
     * one, which is what made the words look out of sync while the line itself was right.
     */
    fun usesWordSweep(line: LyricLine): Boolean = line.hasWords

    /**
     * Index of the line whose time has been reached, or -1 before the first one. A binary
     * search, because this runs on every frame while a song plays.
     */
    fun activeIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var low = 0
        var high = lines.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) / 2
            if (lines[mid].startMs <= positionMs) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }
}
