package com.velomusic.app.ui

/** Where the app currently is. Simple state navigation, no navigation library. */
sealed interface Route {
    data object Music : Route
    data object YouTube : Route
    data object Search : Route
    data object Library : Route

    /** The one settings screen the whole app shares. */
    data object Settings : Route

    /**
     * 백업 및 복구 (v2.15.19): cloud sync, recovery from the account's rows, the server
     * snapshots and the offline JSON backup file - all in one sub page with a back key.
     */
    data object BackupRestore : Route

    data class MusicBrowse(
        val id: String,
        val title: String,
        val subtitle: String,
        val thumbnail: String?
    ) : Route

    data class YtPlaylist(
        val url: String,
        /** The title the card that opened it already knew ("플레리", "K-POP ESSENTIAL"). */
        val title: String = "",
        val thumbnail: String? = null
    ) : Route
    data class YtChannel(val url: String, val name: String) : Route
    data class LocalPlaylist(val id: String) : Route

    /** Every channel the account subscribes to. */
    data object Subscriptions : Route

    /** Real listening numbers, built from what was actually played. */
    data object Stats : Route

    /** The story-style playback of those numbers, now called Moment. */
    data object Moment : Route

    /**
     * Moment's own home: the year's card, the period's shelf and the time machine on one
     * page (v2.6.0). The story itself stays on [Moment].
     */
    data object MomentHome : Route

    /** Every cover of the Moment shelf, behind its 더 보기 (v2.6.0). */
    data class MomentShelfPage(val range: String, val sort: String) : Route

    /**
     * The 나 탭's time machine: the songs that were heard a lot once and the chart of a
     * finished year, both kept as playlists of this library (v2.3.0).
     */
    data object TimeMachine : Route

    /** The music files already on this device, played from their own `content://` address. */
    data object LocalFiles : Route

    /** The whole real TOP 100 chart, all hundred rows. */
    data object Top100 : Route

    /** 저장 공간: the cache, the images, the covers and the downloads, with their sizes. */
    data object Storage : Route

    /** The artist shelf: followed artists and the ones listened to most. */
    data object Artists : Route

    /** Every playlist of this app on one page, with the key that makes a new one. */
    data object Playlists : Route

    /** The full list behind a home row: "quick" or "curated". */
    data class BrowseList(val which: String) : Route

    /**
     * 새로 들어보기: the never-heard songs of the home (v2.15.2). The home banner's
     * `처음 듣는 곡 N곡` card and the row behind 전체 보기 are the same list. Before this
     * route the banner card's `fresh:` key fell through to [MusicBrowse] and was asked of
     * InnerTube as a browse id, which answered `browse 400`.
     */
    data object Fresh : Route

    /** Full screen Google sign-in for YouTube (no popup, its own route). */
    data object YoutubeLogin : Route

    /** An artist, opened from the player, a song row or a search result. */
    data class Artist(val name: String) : Route

    /**
     * Every song the artist page holds, on the playlist design page: the artist's name as
     * the title, the whole discography as the list (v2.1.0).
     */
    data class ArtistSongs(val name: String) : Route

    /**
     * One of an artist's albums, opened from the album shelf: the same playlist design page,
     * with the album's own tracks (v2.7.0). The album is matched by its title, which is what
     * the catalogue gave both the card and the songs.
     */
    data class Album(val artist: String, val album: String) : Route

    /**
     * One album, opened from the song on the player or from 보관함 (v2.15.0).
     *
     * The existing [Album] page reaches an album through its artist's rows; this page reaches
     * it through the song that was playing - its own catalogue answer, with the whole record
     * and the key that keeps it in 보관함.
     */
    data class AlbumView(val artist: String, val album: String) : Route

    /** Everything behind a library shelf's "모두 보기": liked songs, or the play history. */
    data class SavedList(val kind: String, val media: String) : Route

    /**
     * A mood of the search home, on its own page: its music and its playlists together
     * (v2.2.0). The key is one of [com.velomusic.app.data.MoodPages.all].
     */
    data class Mood(val key: String) : Route

    /** Every mood on one page, behind the 탐색 tab's "모두 보기" (v2.5.0). */
    data object Moods : Route

    /** Loop: the music video feed of the 탐색 tab (v2.5.0). */
    data object Loop : Route
}
