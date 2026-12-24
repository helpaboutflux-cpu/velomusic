package dev.lelonio.square.velo.data

/**
 * The few HTML entities a song's name can carry, turned back into the character they stand
 * for.
 *
 * Melon's chart page writes an apostrophe as `&#x27;`, so "롤린 (Rollin&#x27;)" was shown to
 * the listener with the code in it (v2.9.0). YouTube's own answers carry `&amp;` the same
 * way. Decoding happens where the row is read, so the title is the title everywhere it is
 * drawn, stored, searched for and matched.
 *
 * Pure, so a unit test can check every form.
 */
object HtmlText {

    private val named = mapOf(
        "amp" to "&",
        "quot" to "\"",
        "apos" to "'",
        "lt" to "<",
        "gt" to ">",
        "nbsp" to " ",
        "#39" to "'",
        "#x27" to "'",
        "#x2F" to "/",
        "#47" to "/",
        "#039" to "'",
        "#8217" to "’",
        "#x2019" to "’",
        "#8216" to "‘",
        "#x2018" to "‘"
    )

    private val entity = Regex("&(#[0-9]{1,6}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,10});")

    /** [raw] with its entities decoded and its whitespace tidied. */
    fun decode(raw: String?): String {
        val text = raw.orEmpty()
        val out = if (!text.contains('&')) {
            text
        } else {
            entity.replace(text) { m ->
                val key = m.groupValues[1]
                named[key] ?: named[key.lowercase()] ?: numeric(key) ?: m.value
            }
        }
        return out.replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()
    }

    /** `#39`, `#x27` and their longer forms, as the character a font draws. */
    private fun numeric(key: String): String? {
        if (!key.startsWith("#")) return null
        val code = runCatching {
            if (key.startsWith("#x") || key.startsWith("#X")) {
                key.drop(2).toInt(16)
            } else {
                key.drop(1).toInt()
            }
        }.getOrNull() ?: return null
        if (code <= 0) return null
        return runCatching { String(Character.toChars(code)) }.getOrNull()
    }

    /** True when the text still carries an entity the decoder did not know. */
    fun hasEntity(text: String): Boolean = entity.containsMatchIn(text)
}
