package dev.lelonio.square.backend.lyrics

/**
 * The automatic lyric translation (v1.0.1).
 *
 * A foreign sheet is put through VeloMusic's cached translator (memory plus a
 * small on-device file, Korean target, Korean lines skipped), with this app's
 * own endpoint as a fallback when that one does not answer. A sheet that is
 * already mostly Korean costs no request at all. The result is one entry per
 * original line so a line can never stand under the wrong line, and an empty
 * string means "left as it is" — a failed translation never touches the
 * original words.
 */
object LyricsTranslation {

    /** True when at least one line is in a language other than Korean. */
    fun needsTranslation(lines: List<String>): Boolean =
        lines.any { dev.lelonio.square.velo.net.Translate.needsTranslation(it) }

    /** One entry per line, blank where nothing (or the same words) came back. */
    fun align(lines: List<String>, translated: Map<Int, String>?): List<String> =
        lines.mapIndexed { index, original ->
            val candidate = translated?.get(index).orEmpty()
            if (candidate.isBlank() || candidate.trim().equals(original.trim(), ignoreCase = true)) "" else candidate
        }

    /**
     * One translation per line of [lines], or null when no endpoint answered at all.
     * Korean-only sheets return blanks without a request.
     */
    suspend fun translate(lines: List<String>, target: String = "ko"): List<String>? {
        if (lines.isEmpty()) return emptyList()
        if (!needsTranslation(lines)) return List(lines.size) { "" }
        val velo = runCatching { dev.lelonio.square.velo.net.Translate.lines(lines) }.getOrNull()
        if (velo != null && velo.isNotEmpty()) return align(lines, velo)
        val square = runCatching { Translate.lines(lines, target) }.getOrNull() ?: return null
        return lines.mapIndexed { index, original ->
            val text = square.getOrNull(index).orEmpty()
            if (text.isBlank() || text.trim().equals(original.trim(), ignoreCase = true)) "" else text
        }
    }
}
