package dev.lelonio.square.velo.net

import dev.lelonio.square.velo.data.PlaylistCard
import dev.lelonio.square.velo.data.Track

/**
 * The public playlists of YouTube that already hold a song or an artist.
 *
 * The artist page's "이 노래가 들어간 플레이리스트" used to be only the listener's own
 * library, which is a short shelf on a small account. The listener asked for the other
 * people's playlists too (v2.9.0). A search answers with playlists whose titles look
 * related, so each candidate is opened and its rows read: only a playlist that really holds
 * the artist - and the song, when the page named one - is returned. A playlist whose rows
 * cannot be read is left out rather than shown as a guess.
 *
 * Pure rules and the network calls are kept in one place; the page caches the answer per
 * artist, so a page reopened all day asks once.
 */
object PublicPlaylists {

    /** How many playlists are opened to check them, at most. */
    private const val CANDIDATES = 6

    suspend fun containing(artist: String, seed: Track? = null, limit: Int = 6): List<PlaylistCard> {
        val name = artist.trim()
        if (name.length < 2) return emptyList()
        val query = listOfNotNull(seed?.title?.takeIf { it.isNotBlank() }, name)
            .joinToString(" ")
            .trim()
        val found = runCatching {
            YouTubeSource.search(query, YouTubeSource.Filter.PLAYLISTS).playlists
        }.getOrDefault(emptyList())
        val out = ArrayList<PlaylistCard>(limit)
        var opened = 0
        for (card in found.distinctBy { it.url }) {
            if (out.size >= limit || opened >= CANDIDATES) break
            val id = InnerTube.playlistIdOf(card.url)
            if (id.isBlank()) continue
            opened += 1
            val rows = runCatching { InnerTube.playlistTracks(id, 120) }.getOrDefault(emptyList())
            if (rows.isEmpty()) continue
            val hasArtist = rows.any { ArtistNames.matches(name, it.artist) }
            if (!hasArtist) continue
            // The page is about a song: a playlist of the artist that does not hold this
            // song is a different shelf, and belongs behind the artist's own page.
            val hasSong = seed == null || rows.any { row ->
                dev.lelonio.square.velo.net.RadioFilter.isSameSong(row, seed)
            }
            if (!hasSong) continue
            out.add(card)
        }
        return out
    }
}
