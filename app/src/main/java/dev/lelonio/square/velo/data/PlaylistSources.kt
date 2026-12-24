package dev.lelonio.square.velo.data

/**
 * The identity of a playlist that came from a page, so the same one is never saved twice.
 *
 * A search answer, a chart and a curation page all hand over a URL, and the same list can
 * come back with a different query string (a timestamp, a tracking parameter, the row it
 * was found in). The key is the playlist id the URL carries - `list=` on YouTube - and only
 * the address itself when the page is not YouTube's. Pure, so the rule is checked without a
 * network ([dev.lelonio.square.velo.V293Test]).
 */
object PlaylistSources {

    /** The source key remembered on a saved playlist. */
    fun keyOf(url: String?): String {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty()) return ""
        val listId = queryValue(clean, "list")
        if (listId.isNotBlank()) return listId
        // Any other page: its address without the tracking parameters a card can carry, so
        // the same list found twice is one source.
        return clean
            .substringBefore('?')
            .substringBefore('#')
            .trimEnd('/')
    }

    /** One query parameter's value, without pulling in a URL parser that a page name can break. */
    fun queryValue(url: String, name: String): String {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isBlank()) return ""
        return query.split('&')
            .mapNotNull { pair ->
                val at = pair.indexOf('=')
                if (at <= 0) null else pair.substring(0, at) to pair.substring(at + 1)
            }
            .firstOrNull { (key, _) -> key.equals(name, true) }
            ?.second
            ?.trim()
            .orEmpty()
    }

    /** The name a card's own title gives a saved playlist. */
    fun nameOf(title: String?): String = title?.trim().orEmpty().ifEmpty { "재생목록" }
}
