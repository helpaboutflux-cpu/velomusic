package dev.lelonio.square.velo

/** What page a VeloMusic address opens: an artist, an album, or a list. */
enum class VeloKind { ARTIST, ALBUM, PLAYLIST, OTHER }

/**
 * The routing rule for `velo:` addresses (v1.0.1).
 *
 * Kept apart from the view model so it can be checked without a phone: an
 * `velo:artist:` card that was classified as a playlist opened the artist's
 * songs under a "플레이리스트" heading with no cover and no follow button, which
 * was the "artist search does not work" report.
 */
object VeloRoute {
    fun kindOf(uri: String): VeloKind = when {
        uri.startsWith(VeloUris.ARTIST) -> VeloKind.ARTIST
        uri.startsWith(VeloUris.ALBUM) -> VeloKind.ALBUM
        uri.startsWith(VeloUris.PLAYLIST) ||
            uri.startsWith(VeloUris.MIX) ||
            uri.startsWith(VeloUris.GENRE) ||
            uri.startsWith(VeloUris.CHART) ||
            uri.startsWith(VeloUris.YT_PLAYLIST) -> VeloKind.PLAYLIST
        else -> VeloKind.OTHER
    }
}
