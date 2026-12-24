package dev.lelonio.square.velo.data

/**
 * A YouTube Music address the Android system handed to the app.
 *
 * The app is registered for `music.youtube.com` (v2.9.0), so the system's "사용할
 * 애플리케이션" sheet lists it beside YouTube Music and Mochy. A link is read here, apart
 * from the activity, so the shapes are pure and a unit test can hold them still.
 *
 * Only the parts a link can actually name are understood: a song, a playlist, a channel and
 * a browse page (YouTube Music's own id for an artist, an album or a mood).
 */
sealed interface MusicLink {
    /** `watch?v=ID` - one song, played at once. */
    data class Song(val videoId: String) : MusicLink

    /** `playlist?list=ID` - a playlist, opened as itself. */
    data class Playlist(val listId: String) : MusicLink

    /** `channel/UC…` or `@handle` - a channel, opened on its own page. */
    data class Channel(val url: String, val name: String = "") : MusicLink

    /** `browse/ID` - an artist, an album or a mood of YouTube Music. */
    data class Browse(val browseId: String) : MusicLink

    /** Anything else, or an address that named nothing playable. */
    data object Unknown : MusicLink

    companion object {

        private val hosts = setOf(
            "music.youtube.com",
            "www.music.youtube.com",
            "youtube.com",
            "www.youtube.com",
            "m.youtube.com",
            "youtu.be"
        )

        private fun query(raw: String, key: String): String {
            val q = raw.substringAfter('?', "").substringBefore('#')
            if (q.isEmpty()) return ""
            for (part in q.split('&')) {
                val at = part.indexOf('=')
                if (at <= 0) continue
                if (part.substring(0, at) != key) continue
                return java.net.URLDecoder.decode(part.substring(at + 1), "UTF-8")
            }
            return ""
        }

        /** The address without scheme, query and fragment, as `host/path`. */
        private fun address(raw: String): String =
            raw.substringAfter("://", raw).substringBefore('?').substringBefore('#')

        /**
         * Reads [raw] as one of the four shapes. A blank, malformed or unrelated address
         * reads as [Unknown]: the app never guesses a song from a link that did not name one.
         */
        fun parse(raw: String?): MusicLink {
            val link = raw?.trim().orEmpty()
            if (link.isEmpty()) return Unknown
            val lower = link.lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return Unknown
            val host = address(lower).substringBefore('/')
            if (host !in hosts) return Unknown
            val path = address(lower).substringAfter('/', "").substringBefore('/')

            if (host == "youtu.be") {
                val id = address(lower).substringAfter('/', "").substringBefore('/')
                return if (id.length == 11) Song(id) else Unknown
            }
            return when {
                path == "watch" -> query(link, "v").takeIf { it.length == 11 }?.let { Song(it) } ?: Unknown
                path == "playlist" -> query(link, "list").takeIf { it.isNotBlank() }?.let { Playlist(it) }
                    ?: Unknown
                path == "shorts" || path == "embed" || path == "live" -> {
                    val id = address(lower).substringAfter("/$path/", "").substringBefore('/')
                    if (id.length == 11) Song(id) else Unknown
                }
                path == "channel" -> {
                    val id = address(link).substringAfter("/channel/", "").substringBefore('/')
                    if (id.isBlank()) Unknown
                    else Channel("https://www.youtube.com/channel/$id")
                }
                path.startsWith("@") -> {
                    val handle = address(link).substringAfter('/', "").substringBefore('/')
                    if (handle.isBlank()) Unknown
                    else Channel("https://www.youtube.com/$handle", handle.removePrefix("@"))
                }
                path == "browse" -> {
                    val id = address(link).substringAfter("/browse/", "").substringBefore('/')
                    when {
                        id.isBlank() -> Unknown
                        // A browse id that carries a playlist is still that playlist.
                        id.startsWith("VL") -> Playlist(id.removePrefix("VL"))
                        else -> Browse(id)
                    }
                }
                else -> Unknown
            }
        }
    }
}
