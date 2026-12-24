package dev.lelonio.square.velo.net

/**
 * Who an artist is, when the catalogue spells the name differently from the listener.
 *
 * A Korean release is often listed under its English name (아일릿 is `ILLIT`, 뉴진스 is
 * `NewJeans`), and a library row can spell the same artist as "아일릿 (ILLIT)" or
 * "ILLIT - 아일릿". Comparing the strings as they are throws away every song of such an
 * artist, which is what left an artist page with a name and no songs. The comparisons here
 * work on the name with its spacing, punctuation and brackets taken out, and on each part
 * of a compound name, so any of those spellings finds the others.
 *
 * Nothing here carries a translation table: a Korean name and its English one are linked by
 * the catalogue's own answer for the artist ([ITunes.artistNames]), which [learn] records
 * for the rest of the session. Once a page has been opened for 아일릿 and Apple answered
 * `ILLIT`, the library rows, the catalogue rows and the channel's videos are all one artist.
 */
object ArtistNames {

    /** Names learned to be the same artist, both ways, by normalised name. */
    private val aliases = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()

    /** Records that [other] is another spelling of [name] (Apple's answer for it). */
    fun learn(name: String, others: List<String>) {
        val mine = normalize(name)
        if (mine.isEmpty()) return
        val targets = others.map { normalize(it) }.filter { it.isNotEmpty() && it != mine }
        if (targets.isEmpty()) return
        val set = aliases.getOrPut(mine) { java.util.Collections.synchronizedSet(LinkedHashSet()) }
        set.addAll(targets)
        targets.forEach { other ->
            val back = aliases.getOrPut(other) { java.util.Collections.synchronizedSet(LinkedHashSet()) }
            back.add(mine)
        }
    }

    /** Every spelling this session has learned for [name], original spellings included. */
    fun aliasesOf(name: String): List<String> =
        aliases[normalize(name)]?.toList().orEmpty()

    private fun family(name: String): Set<String> {
        val out = LinkedHashSet<String>()
        fun add(value: String) {
            val n = normalize(value)
            if (n.isEmpty() || !out.add(n)) return
            aliases[n]?.forEach { add(it) }
        }
        add(name)
        return out
    }

    private val NOISE = Regex("[\\s\\p{Punct}·・、。、「」『』《》〈〉（）\\[\\]{}<>《》]+")

    /** A name with its spacing, punctuation and brackets removed, in one case. */
    fun normalize(name: String): String =
        name.lowercase().replace(NOISE, "")
            // The suffix a YouTube channel adds to an artist's own name.
            .removeSuffix("official")
            .removeSuffix("topic")
            .removePrefix("the")

    /** The topic-channel suffix a YouTube uploader name carries: "Mad Clown - Topic". */
    private val TOPIC_SUFFIX = Regex("[\\s\\-–—·:|]+topic\\s*$", RegexOption.IGNORE_CASE)

    /**
     * The name as a listener reads it: a YouTube topic channel's own suffix is dropped.
     *
     * `Mad Clown - Topic` is the auto-generated channel for Mad Clown, not the artist's
     * name. A saved row whose artist came from that channel kept the suffix in the mini
     * player and the notification (v2.9.3); the display name is cleaned while
     * [normalize] keeps matching the same artist either way.
     */
    fun display(name: String): String {
        val clean = name.trim()
        if (clean.isEmpty()) return clean
        val cut = clean.replace(TOPIC_SUFFIX, "").trim()
        return cut.ifEmpty { clean }
    }

    /** The separate names inside "아일릿 (ILLIT)" or "ILLIT - 아일릿". */
    fun parts(name: String): List<String> {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        out.add(cleaned)
        // "아일릿 (ILLIT)" is also "아일릿" and "ILLIT", not only the whole label.
        val firstBracket = cleaned.indexOfAny(BRACKET_OPEN)
        if (firstBracket > 0) {
            cleaned.substring(0, firstBracket).trim()
                .takeIf { it.length >= 2 }?.let { out.add(it) }
        }
        bracketed(cleaned).forEach { part -> if (part.length >= 2) out.add(part) }
        cleaned.split(" - ", " – ", " — ", "/", ",", "&", "·").forEach { piece ->
            piece.trim().takeIf { it.length >= 2 }?.let { out.add(it) }
        }
        // A bracketed part may itself hold "ILLIT" inside a longer "ILLIT (아일릿)" label.
        out.toList().forEach { piece ->
            bracketed(piece).forEach { part -> if (part.length >= 2) out.add(part) }
        }
        return out.toList()
    }

    private val BRACKET_OPEN = charArrayOf('(', '（', '[', '【')
    private val BRACKET_CLOSE = mapOf('(' to ')', '（' to '）', '[' to ']', '【' to '】')

    /** What sits inside each bracket pair, without the brackets themselves. */
    private fun bracketed(label: String): List<String> {
        val out = ArrayList<String>()
        var index = 0
        while (index < label.length) {
            val open = label[index]
            val close = BRACKET_CLOSE[open]
            if (close != null) {
                val end = label.indexOf(close, index + 1)
                if (end > index + 1) {
                    val inside = label.substring(index + 1, end).trim()
                    if (inside.isNotEmpty()) out.add(inside)
                    index = end + 1
                    continue
                }
            }
            index++
        }
        return out
    }

    /** Every query worth trying for this artist, the full label first. */
    fun querySet(name: String): List<String> =
        (parts(name) + dev.lelonio.square.velo.data.ArtistAliases.altNames(name))
            .filter { it.length >= 2 }
            .distinct()

    /**
     * Whether a catalogue row's artist belongs to the artist the page was opened for.
     *
     * Equal after normalising is a match; so is one containing the other, as long as the
     * shorter is at least two characters - "ILLIT" and "ILLIT Official" are the same act,
     * while "IU" is not inside "IU" of some other word by accident (a two-letter name is
     * still compared whole against each part of the row's name).
     */
    fun matches(query: String, artist: String): Boolean {
        // v2.15.12: the same act in the other script (시스템 서울 / System Seoul).
        if (dev.lelonio.square.velo.data.ArtistAliases.same(query, artist)) return true
        val targets = querySet(query).flatMap { family(it) }.filter { it.length >= 2 }
        if (targets.isEmpty()) return false
        val candidates = querySet(artist).flatMap { family(it) }.filter { it.isNotEmpty() }
        if (candidates.isEmpty()) return false
        for (target in targets) {
            for (candidate in candidates) {
                if (target == candidate) return true
                val short = if (target.length <= candidate.length) target else candidate
                val long = if (target.length <= candidate.length) candidate else target
                if (short.length >= 3 && long.contains(short)) return true
            }
        }
        return false
    }

    /** Two labels for the same artist ("아일릿 (ILLIT)" and "ILLIT"). */
    fun same(a: String, b: String): Boolean = matches(a, b)

    /** A key for de-duplicating songs that came from two catalogues. */
    fun songKey(title: String, artist: String): String = normalize(title) + "|" + normalize(artist)
}
