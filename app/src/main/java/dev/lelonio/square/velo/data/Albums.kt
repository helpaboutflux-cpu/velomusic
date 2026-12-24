package dev.lelonio.square.velo.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * An album the listener kept in the library (v2.15.0).
 *
 * An album is not a playlist: it is the record the song on the player belongs to, kept so it
 * can be opened and played again from 보관함 without searching for it. Its rows are the
 * album's own songs as the catalogue answered them, and it is filed per profile like every
 * other piece of the library.
 */
data class SavedAlbum(
    /** The album's key: `아티스트|앨범`, its identity across devices and the catalogue. */
    val id: String,
    val title: String,
    val artist: String,
    val cover: String? = null,
    val tracks: List<Track> = emptyList(),
    val savedAt: Long = 0L
) {
    val trackCount: Int get() = tracks.size

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        if (!cover.isNullOrBlank()) put("cover", cover)
        put("savedAt", savedAt)
        put("tracks", JSONArray().apply { tracks.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(o: JSONObject?): SavedAlbum? {
            if (o == null) return null
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
            val tracks = ArrayList<Track>()
            o.optJSONArray("tracks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { row ->
                        runCatching { Track.fromJson(row) }.getOrNull()
                            ?.takeIf { it.id.isNotBlank() }
                            ?.let { tracks.add(it) }
                    }
                }
            }
            return SavedAlbum(
                id = id,
                title = o.optString("title"),
                artist = o.optString("artist"),
                cover = o.optString("cover").takeIf { it.isNotBlank() && it != "null" },
                tracks = tracks,
                savedAt = o.optLong("savedAt")
            )
        }
    }
}

/** What an album page shows: the record, its songs and the artist. */
data class AlbumPage(
    val title: String,
    val artist: String,
    val cover: String? = null,
    val tracks: List<Track> = emptyList(),
    val year: String? = null,
    /** Whether the rows came from a catalogue answer, or only from rows already on this phone. */
    val fromCatalogue: Boolean = false
) {
    val key: String get() = Albums.keyOf(artist, title)

    fun asSaved(now: Long = System.currentTimeMillis()): SavedAlbum = SavedAlbum(
        id = key,
        title = title,
        artist = artist,
        cover = cover,
        tracks = tracks,
        savedAt = now
    )
}

/**
 * Albums: the key they are filed under, and the page of one.
 *
 * The player knows a song's album by name (and sometimes not at all), so opening it asks the
 * store the app already searches with for that album's rows - the same iTunes catalogue the
 * music search and the artist pages read - and falls back to the rows this phone already
 * holds for the album when the catalogue cannot answer. Nothing is invented: an album the
 * catalogue and the library both do not know opens as the one song that named it.
 */
object Albums {

    /** `아티스트|앨범`, case and spacing aside, is the album's identity. */
    fun keyOf(artist: String, album: String): String =
        normalize(artist) + "|" + normalize(album)

    fun normalize(text: String?): String =
        (text ?: "").lowercase().replace(Regex("\\s+"), " ").trim()

    fun sameAlbum(one: String?, other: String?): Boolean =
        normalize(one).isNotEmpty() && normalize(one) == normalize(other)

    /**
     * The songs of an album: the rows the library already holds for it, and the catalogue's
     * answer, with the catalogue's order kept when it answered.
     */
    fun mergeRows(
        album: String,
        artist: String,
        catalogue: List<Track>,
        saved: List<Track>
    ): List<Track> {
        val fromStore = catalogue.filter { sameAlbum(it.album, album) }
        val known = saved.filter { sameAlbum(it.album, album) }
        if (fromStore.isNotEmpty()) {
            // The store's own order is the album's order; a row the store did not answer for
            // and this phone already has follows it instead of being lost.
            return fromStore + known.filter { row ->
                fromStore.none { it.id == row.id || (it.title.equals(row.title, true) && it.artist.equals(row.artist, true)) }
            }
        }
        return known.distinctBy { it.id }
    }

    /** The album the player's song belongs to, as a page of its own. */
    suspend fun load(artist: String, album: String, seed: Track? = null): AlbumPage {
        val title = album.trim().ifEmpty { seed?.album?.trim().orEmpty() }
        val singer = artist.trim().ifEmpty { seed?.artist.orEmpty() }
        if (title.isEmpty() && seed == null) {
            return AlbumPage(title = "앨범", artist = singer)
        }
        if (title.isBlank()) {
            // The row knows no album: its own song is the page, rather than an invented one.
            return AlbumPage(
                title = seed?.title.orEmpty().ifBlank { "앨범" },
                artist = singer.ifBlank { seed?.artist.orEmpty() },
                cover = seed?.thumbnail,
                tracks = listOfNotNull(seed)
            )
        }
        val term = listOf(singer, title).filter { it.isNotBlank() }.joinToString(" ")
        val found = runCatching { dev.lelonio.square.velo.net.ITunes.search(term, limit = 50) }
            .getOrDefault(emptyList())
        val rows = found.filter { sameAlbum(it.album, title) }
        val cover = rows.firstOrNull()?.thumbnail
            ?: found.firstOrNull { sameAlbum(it.album, title) }?.thumbnail
            ?: seed?.thumbnail
        val tracks = if (rows.isNotEmpty()) {
            rows.distinctBy { it.id }
        } else {
            listOfNotNull(seed)
        }
        val page = AlbumPage(
            title = title,
            artist = rows.firstOrNull()?.artist?.takeIf { it.isNotBlank() } ?: singer,
            cover = cover,
            tracks = tracks,
            fromCatalogue = rows.isNotEmpty()
        )
        // The album's own spellings, so a saved copy reads in Korean where the store knows it.
        return page
    }
}
