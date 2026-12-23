package com.velomusic.app.data

/**
 * How the library's playlists are grouped and ordered (v2.9.3).
 *
 * A playlist can arrive three ways: made by hand, mirrored from the YouTube account
 * (`pl_yt_…`, kept in step with it), or saved from somewhere else - a chart, a curation
 * page, search results, Cream ai Hub. The third kind used to be mistaken for the second:
 * `isSynced` answered yes for any playlist that carried a `sourceId`, so a chart saved with
 * "보관함에 추가" was taken off `내 재생목록` and filed under 유튜브, where a saved list does
 * not belong and was not found by the library's own search either. The listener's report -
 * "추가한 플리도 위로 보여줘" - was this: the list was not on the shelf at all.
 *
 * The distinction is the id, not the source: only the account mirror is created with the
 * `pl_yt_` prefix ([LibraryStore.syncYouTubePlaylist]), while every save from a page, a
 * chart or a search is a `pl_` playlist of the listener's own, whatever source it remembers.
 *
 * Everything here is pure, so the grouping, the order and the search are checked without a
 * screen ([com.velomusic.app.V293Test]).
 */
object LibraryOrder {

    /** The prefix [LibraryStore.syncYouTubePlaylist] gives a playlist it mirrors. */
    const val MIRROR_PREFIX = "pl_yt_"

    /** 나중에 볼 동영상 is the account's own list, mirrored under its own source. */
    const val WATCH_LATER_SOURCE = "WL"

    /** A playlist kept in step with the YouTube account. */
    fun isMirror(playlist: Playlist): Boolean = playlist.id.startsWith(MIRROR_PREFIX)

    /** A playlist the listener saved or made: it belongs on `내 재생목록`. */
    fun isOwn(playlist: Playlist): Boolean =
        !isMirror(playlist) && !DailyMix.isMix(playlist.id)

    /** When the playlist last arrived or changed: what 최신순 sorts on. */
    fun stamp(playlist: Playlist): Long = maxOf(playlist.updatedAt, playlist.createdAt)

    /** Newest first, the way the shelf is read: the list just saved sits on top. */
    fun newestFirst(playlists: List<Playlist>): List<Playlist> =
        playlists.sortedByDescending { stamp(it) }

    /** 내 재생목록: everything the listener owns, newest first, the day's mix left out. */
    fun own(playlists: List<Playlist>): List<Playlist> = newestFirst(playlists.filter { isOwn(it) })

    /** The YouTube shelf: the lists that mirror the account, newest first. */
    fun mirrored(playlists: List<Playlist>): List<Playlist> =
        newestFirst(playlists.filter { isMirror(it) })

    /**
     * The YouTube shelf narrowed by the library's search words (v1.1.6).
     *
     * Regular VeloMusic mirrors the account's YouTube playlists into the library as `pl_yt_…`
     * rows (and 나중에 볼 동영상 as `pl_yt_WL`); they sync through the LK account like every
     * other playlist. Lite only lists 내 재생목록 on its shelves, so these were stored and
     * never shown - this is what the YouTube playlist section lists.
     */
    fun searchMirrored(playlists: List<Playlist>, query: String): List<Playlist> {
        val q = query.trim()
        val lists = mirrored(playlists)
        if (q.isEmpty()) return lists
        return lists.filter { playlist ->
            playlist.name.contains(q, true) || playlist.tracks.any { matches(it, q) }
        }
    }

    /** 나중에 볼 동영상, when the account sync has brought it. */
    fun watchLater(playlists: List<Playlist>): Playlist? =
        playlists.firstOrNull { it.sourceId == WATCH_LATER_SOURCE }

    /**
     * One row matches the library's search words.
     *
     * A saved song keeps the spelling it was found under as its alias, so a song saved from
     * a search for "내꺼 하는 법" is still found after it was localised to another spelling -
     * and the other way round. Without the alias the row a listener had just saved was the
     * one the library's search could not find.
     */
    fun matches(track: Track, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return track.title.contains(q, true) ||
            track.artist.contains(q, true) ||
            (track.album?.contains(q, true) == true) ||
            (track.alias?.contains(q, true) == true) ||
            track.match?.let { it.contains(q, true) } == true
    }

    /** The playlist rows the library's search shows: every saved list, matched by name or song. */
    fun search(playlists: List<Playlist>, query: String): List<Playlist> {
        val q = query.trim()
        val own = own(playlists)
        if (q.isEmpty()) return own
        return own.filter { playlist ->
            playlist.name.contains(q, true) || playlist.tracks.any { matches(it, q) }
        }
    }

    /** The song rows the library's search shows, in their own order. */
    fun searchTracks(tracks: List<Track>, query: String): List<Track> =
        if (query.isBlank()) tracks else tracks.filter { matches(it, query) }
}
