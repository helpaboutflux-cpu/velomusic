package dev.lelonio.square.backend.velo

import android.content.Context
import android.util.Log
import androidx.media3.common.Player
import dev.lelonio.square.backend.BackendAuthState
import dev.lelonio.square.backend.BackendId
import dev.lelonio.square.backend.HomeChip
import dev.lelonio.square.backend.HomeFeed
import dev.lelonio.square.backend.HomeRow
import dev.lelonio.square.backend.MusicBackend
import dev.lelonio.square.backend.PlaybackHost
import dev.lelonio.square.backend.SearchLabels
import dev.lelonio.square.data.CatalogArtist
import dev.lelonio.square.data.CatalogPlaylist
import dev.lelonio.square.data.CatalogTrack
import dev.lelonio.square.data.LyricLine
import dev.lelonio.square.data.LyricWord
import dev.lelonio.square.data.Lyrics
import dev.lelonio.square.data.SearchItem
import dev.lelonio.square.data.SearchResults
import dev.lelonio.square.velo.VeloUris
import dev.lelonio.square.velo.data.CatalogueMerge
import dev.lelonio.square.velo.data.DailyMix
import dev.lelonio.square.velo.data.Daylist
import dev.lelonio.square.velo.data.LibraryStore
import dev.lelonio.square.velo.data.Moods
import dev.lelonio.square.velo.data.OfficialSources
import dev.lelonio.square.velo.data.SearchFill
import dev.lelonio.square.velo.data.SettingsStore
import dev.lelonio.square.velo.data.SongIdentity
import dev.lelonio.square.velo.data.Track
import dev.lelonio.square.velo.data.TrackKind
import dev.lelonio.square.velo.data.VeloStations
import dev.lelonio.square.velo.data.QueueFill
import kotlinx.coroutines.awaitAll
import dev.lelonio.square.velo.net.Deezer
import dev.lelonio.square.velo.net.ITunes
import dev.lelonio.square.velo.net.InnerTube
import dev.lelonio.square.velo.net.LyricsRepository
import dev.lelonio.square.velo.net.OfficialAudio
import dev.lelonio.square.velo.net.YouTubeSource
import dev.lelonio.square.velo.player.VeloPlaybackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * VeloMusic Glass's music source: VeloMusic v2.15.13's VPN-free Korean pipeline
 * (iTunes/Deezer official catalogue + youtube.com WEB video-id matching, the
 * live/variety and instrumental gates, Luo Lei version gate, itag 251 audio
 * stream resolution, word-by-word lyrics with the Korean→English US alias
 * fallback, on-device recommendations and the LK `velomusic:v1` library sync),
 * wearing Square's Liquid Glass UI.
 *
 * It speaks Square's [MusicBackend] seam and reports [BackendId.YOUTUBE_MUSIC],
 * which is the "not Spotify" side of every screen: no account is needed, home is
 * assembled here, and playback is an ordinary Media3 player (this app ships no
 * librespot / Rust / NDK core).
 */
class VeloBackend(private val app: Context) : MusicBackend {

    override val id = BackendId.YOUTUBE_MUSIC

    private val _authState = MutableStateFlow<BackendAuthState>(BackendAuthState.LoggedIn("VeloMusic"))
    override val authState: StateFlow<BackendAuthState> = _authState.asStateFlow()

    override val isReady = true

    override suspend fun refreshAuth() {
        // LK account state is read by LkAuth itself; nothing to revalidate here.
    }

    override suspend fun logOut() {
        runCatching { dev.lelonio.square.velo.data.LkAuth.signOut() }
        _authState.value = BackendAuthState.LoggedIn("VeloMusic")
    }

    private val library get() = LibraryStore.get(app)

    /** Every track this backend has handed out, by uri, so a playlist write knows what it adds. */
    private val known = java.util.concurrent.ConcurrentHashMap<String, Track>()

    init {
        lookupTrack = { uri ->
            known[uri] ?: VeloUris.videoIdOfAudio(uri)?.let {
                Track(id = it, title = "", artist = "")
            } ?: VeloUris.decodeTrack(uri)
        }
    }

    // ---------------------------------------------------------------------
    // Search — VeloMusic v2.15.13 ITUNES_MATCH
    // ---------------------------------------------------------------------

    override suspend fun search(query: String, labels: SearchLabels, offset: Int): SearchResults {
        if (offset > 0) return SearchResults()
        val q = query.trim()
        if (q.isEmpty()) return SearchResults()
        return withContext(Dispatchers.IO) {
            coroutineScope {
                val artistsD = async {
                    runCatching { withTimeoutOrNull(4_000) { ITunes.artistSearch(q, 6) } }.getOrNull().orEmpty()
                }
                val peopleD = async {
                    runCatching {
                        withTimeoutOrNull(4_000) { YouTubeSource.search(q, YouTubeSource.Filter.PLAYLISTS) }
                    }.getOrNull()?.playlists.orEmpty()
                }
                val mood = runCatching { Moods.ofQuery(q) }.getOrNull()
                val moodD = if (mood == null) null else async {
                    runCatching { withTimeoutOrNull(4_000) { ITunes.search(mood.search, 15) } }.getOrNull().orEmpty()
                }

                val storeD = async {
                    runCatching { withTimeoutOrNull(ITUNES_TIMEOUT_MS) { ITunes.search(q, 50) } }.getOrNull().orEmpty()
                }
                val webD = async {
                    runCatching { withTimeoutOrNull(WEB_TIMEOUT_MS) { InnerTube.webSearch(q, limit = 30) } }
                        .getOrNull().orEmpty()
                }
                val musicD = async {
                    runCatching { withTimeoutOrNull(MUSIC_CATALOGUE_FAST_MS) { InnerTube.musicSearch(q) } }
                        .getOrNull().orEmpty()
                }

                val store = storeD.await()
                val webRows = webD.await()
                    .filter { it.id.length == 11 && it.kind != TrackKind.SHORT }
                    .filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, q) }
                    .distinctBy { it.id }

                val tracks: List<Track> = if (store.isNotEmpty()) {
                    // The visible list is the official store answer (iTunes US with
                    // Korean lookup, Deezer as the second official store); the
                    // www.youtube.com WEB rows only complete each store row's
                    // playable video id in memory. A fan lyric uploader never
                    // becomes a row of the list.
                    val base = CatalogueMerge.matchStoreRows(store, webRows)
                    val musicRows = musicD.await()
                        .filter { it.id.length == 11 && it.kind != TrackKind.SHORT }
                        .filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, q) }
                    CatalogueMerge.matchStoreRows(base, webRows + musicRows)
                } else {
                    val deezer = runCatching {
                        withTimeoutOrNull(DEEZER_TIMEOUT_MS) { Deezer.search(q, 25) }
                    }.getOrNull().orEmpty()
                    if (deezer.isNotEmpty()) {
                        CatalogueMerge.matchStoreRows(deezer, webRows)
                    } else {
                        val musicRows = musicD.await()
                        val webFallback = CatalogueMerge.webCatalogue(q, webRows)
                        val fallback = if (musicRows.isNotEmpty()) musicRows else webFallback
                        if (fallback.isNotEmpty()) fallback
                        else runCatching { YouTubeSource.musicSearch(q) }.getOrDefault(emptyList())
                            .let { CatalogueMerge.officializeRows(it) }
                    }
                }

                val moodRows = moodD?.await().orEmpty()
                val shaped = shape(q, tracks, moodRows)

                val catalog = shaped.map(::toCatalogTrack)
                val albumSeen = LinkedHashSet<String>()
                val albums = shaped.mapNotNull { row ->
                    val album = row.album?.trim().orEmpty()
                    if (album.isEmpty()) return@mapNotNull null
                    val key = row.artist.trim().lowercase() + "|" + album.lowercase()
                    if (!albumSeen.add(key)) return@mapNotNull null
                    SearchItem(
                        uri = VeloUris.album(row.artist, album),
                        title = album,
                        subtitle = row.artist,
                        artworkUrl = row.thumbnail,
                    )
                }.take(6)

                SearchResults(
                    top = catalog.take(3).map { dev.lelonio.square.data.SearchHit(track = it) },
                    tracks = catalog,
                    artists = artistsD.await().map { hit ->
                        SearchItem(
                            uri = VeloUris.artist(hit.name),
                            title = hit.name,
                            subtitle = hit.subtitle.ifBlank { labels.artist },
                            artworkUrl = hit.thumbnail,
                        )
                    },
                    albums = albums,
                    playlists = peopleD.await().map { card ->
                        SearchItem(
                            uri = VeloUris.ytPlaylist(card.url),
                            title = card.title,
                            subtitle = card.uploader?.takeIf { it.isNotBlank() } ?: labels.playlist,
                            artworkUrl = card.thumbnail,
                        )
                    },
                )
            }
        }
    }

    /** The same gates VeloMusic v2.15.13 applies to a music search answer. */
    private fun shape(q: String, rows: List<Track>, moodRows: List<Track>): List<Track> {
        val base = when {
            moodRows.isEmpty() -> rows
            rows.isEmpty() -> emptyList()
            else -> Moods.reorder(
                q,
                (moodRows + rows).distinctBy { it.title.lowercase().trim() + "|" + it.artist.lowercase().trim() },
            )
        }
        val st = runCatching { library.state.value }.getOrNull()
        val taste = runCatching {
            SearchFill.tasteKeys(st?.favorites.orEmpty(), st?.recent.orEmpty())
        }.getOrDefault(emptySet())
        return base
            .filter {
                !OfficialAudio.isStage(it.title, it.artist, q) &&
                    !OfficialAudio.isInstrumental(it.title, it.artist, q)
            }
            .let { OfficialAudio.preferOriginal(it) }
            .let { SongIdentity.distinct(it) }
            .let { SearchFill.promote(it, q, taste) }
    }

    // ---------------------------------------------------------------------
    // Catalogue mapping
    // ---------------------------------------------------------------------

    private fun toCatalogTrack(track: Track): CatalogTrack {
        val uri = VeloUris.of(track)
        known[uri] = track
        val artistUri = track.artist.takeIf { it.isNotBlank() }?.let(VeloUris::artist)
        return CatalogTrack(
            uri = uri,
            name = track.title,
            artist = track.artist,
            artistUri = artistUri,
            artists = if (track.artist.isBlank()) emptyList() else {
                listOf(CatalogArtist(track.artist, artistUri))
            },
            album = track.album.orEmpty(),
            albumUri = track.album?.takeIf { it.isNotBlank() }?.let { VeloUris.album(track.artist, it) },
            year = if (track.releasedAt > 0L) {
                java.util.Calendar.getInstance().apply { timeInMillis = track.releasedAt }
                    .get(java.util.Calendar.YEAR).toString()
            } else "",
            durationMs = track.durationSec * 1000L,
            explicit = track.explicit,
            artworkUrl = track.thumbnail ?: ITunes.artwork(null),
        )
    }

    /** A track from a uri, from what this backend already handed out or the uri itself. */
    private fun trackOf(uri: String): Track? {
        known[uri]?.let { return it }
        VeloUris.videoIdOfAudio(uri)?.let { video ->
            return Track(id = video, title = "", artist = "", durationSec = 0)
        }
        if (VeloUris.isResolve(uri)) return VeloUris.decodeTrack(uri)
        return null
    }

    // ---------------------------------------------------------------------
    // Home / New / Radio
    // ---------------------------------------------------------------------

    override suspend fun homeFeed(cursor: String?, params: String?): HomeFeed =
        withContext(Dispatchers.IO) {
            if (cursor != null) return@withContext HomeFeed()
            val rows = ArrayList<HomeRow>()
            val st = runCatching { library.state.value }.getOrNull()
            val favorites = st?.favorites.orEmpty()
            val recent = st?.recent.orEmpty()
            val top = runCatching { withTimeoutOrNull(7_000) { ITunes.topSongs(30) } }
                .getOrNull().orEmpty()

            if (favorites.isNotEmpty()) {
                rows += HomeRow(title = "좋아요", tracks = favorites.take(30).map(::toCatalogTrack))
            }
            if (recent.isNotEmpty()) {
                rows += HomeRow(title = "최근 들은 곡", tracks = recent.distinctBy { it.id }.take(30).map(::toCatalogTrack))
            }
            // On-device daily mix (VeloMusic DailyMix.compose): loved + recent first,
            // then the top artists' catalogue songs.
            runCatching {
                val key = DailyMix.key()
                val topArtists = favorites.take(3).map { it.artist }.filter { it.isNotBlank() }.distinct()
                val artistSongs = topArtists.flatMap { artist ->
                    runCatching { withTimeoutOrNull(3_500) { ITunes.artistSongs(artist, 8) } }.getOrNull().orEmpty()
                }
                val mix = DailyMix.compose(
                    key = key,
                    profile = null,
                    recent = recent,
                    favorites = favorites,
                    artistSongs = artistSongs,
                    newSongs = top,
                    limit = 25,
                )
                Triple(key, DailyMix.name(key), mix)
            }.getOrNull()?.let { (key, name, mix) ->
                if (mix.isNotEmpty()) {
                    rows += HomeRow(title = name, tracks = mix.map(::toCatalogTrack))
                }
            }
            // Daylist: the time-of-day mix from the listener's own library (70/30 mix).
            runCatching {
                val slot = Daylist.slot()
                val famKeys = (favorites + recent).map { SongIdentity.key(it) }.toSet()
                val rest = top.filter { SongIdentity.key(it) !in famKeys }
                val list = Daylist.compose(slot, favorites, recent, libraryRest = rest, limit = Daylist.LIMIT)
                if (list.size >= Daylist.MIN_TRACKS) Daylist.title(slot) to list else null
            }.getOrNull()?.let { (title, list) ->
                rows += HomeRow(title = title, tracks = list.map(::toCatalogTrack))
            }

            if (top.isNotEmpty()) {
                rows += HomeRow(title = "인기 차트", strapline = "iTunes", tracks = top.map(::toCatalogTrack))
            }
            // Genre and mood stations as openable cards with a real cover: the
            // first song's album art, loaded once and cached by the catalogues.
            val cards = runCatching {
                kotlinx.coroutines.coroutineScope {
                    VeloStations.ALL.take(8).map { station ->
                        async {
                            val first = withTimeoutOrNull(4_000) { VeloStations.load(station, 4) }
                                .orEmpty().firstOrNull()
                            if (first == null) null
                            else CatalogPlaylist(
                                uri = VeloStations.uri(station.key),
                                name = station.name,
                                subtitle = station.strapline,
                                artworkUrl = first.thumbnail,
                            )
                        }
                    }.awaitAll().filterNotNull()
                }
            }.getOrDefault(emptyList())
            if (cards.isNotEmpty()) rows += HomeRow(title = "장르 · 무드", items = cards)
            HomeFeed(rows = rows.filterNot { it.isEmpty })
        }

    override suspend fun newRows(): List<HomeRow> = withContext(Dispatchers.IO) {
        val rows = ArrayList<HomeRow>()
        coroutineScope {
            val kr = async { runCatching { withTimeoutOrNull(7_000) { ITunes.topSongsIn("kr", 30) } }.getOrNull().orEmpty() }
            val us = async { runCatching { withTimeoutOrNull(7_000) { ITunes.topSongsIn("us", 30) } }.getOrNull().orEmpty() }
            val jp = async { runCatching { withTimeoutOrNull(5_000) { ITunes.topSongsIn("jp", 20) } }.getOrNull().orEmpty() }
            val dTracks = async { runCatching { withTimeoutOrNull(5_000) { Deezer.chartTracks(0, 30) } }.getOrNull().orEmpty() }
            val krAlbums = async { runCatching { withTimeoutOrNull(6_000) { ITunes.topAlbumsIn("kr", 16) } }.getOrNull().orEmpty() }
            val usAlbums = async { runCatching { withTimeoutOrNull(6_000) { ITunes.topAlbumsIn("us", 16) } }.getOrNull().orEmpty() }
            val dAlbums = async { runCatching { withTimeoutOrNull(5_000) { Deezer.chartAlbums(0, 20) } }.getOrNull().orEmpty() }

            val korea = kr.await()
            val global = us.await()
            val japan = jp.await()
            val deezerTracks = dTracks.await()

            if (korea.isNotEmpty()) rows += HomeRow(title = "한국 인기 차트", strapline = "Apple Music", tracks = korea.map(::toCatalogTrack))
            if (global.isNotEmpty()) rows += HomeRow(title = "글로벌 인기 차트", strapline = "Apple Music", tracks = global.map(::toCatalogTrack))
            if (deezerTracks.isNotEmpty()) rows += HomeRow(title = "Deezer 차트", strapline = "글로벌", tracks = deezerTracks.map(::toCatalogTrack))
            if (japan.isNotEmpty()) rows += HomeRow(title = "J-Pop 차트", strapline = "Japan", tracks = japan.map(::toCatalogTrack))

            val albums = LinkedHashMap<String, CatalogPlaylist>()
            (krAlbums.await() + usAlbums.await()).forEach { card ->
                val key = card.title.lowercase() + "|" + card.subtitle.lowercase()
                albums.putIfAbsent(
                    key,
                    CatalogPlaylist(
                        uri = VeloUris.album(card.subtitle, card.title),
                        name = card.title,
                        subtitle = card.subtitle,
                        artworkUrl = card.thumbnail,
                    ),
                )
            }
            if (albums.isNotEmpty()) rows += HomeRow(title = "최신 앨범", strapline = "Apple Music", items = albums.values.take(16).toList())

            val dAlbumCards = dAlbums.await().map { album ->
                CatalogPlaylist(
                    uri = VeloUris.album(album.artist, album.title),
                    name = album.title,
                    subtitle = album.artist,
                    artworkUrl = album.cover,
                )
            }
            if (dAlbumCards.isNotEmpty()) rows += HomeRow(title = "인기 앨범", strapline = "Deezer", items = dAlbumCards)

            val st = runCatching { library.state.value }.getOrNull()
            val followed = st?.followedArtists.orEmpty()
            if (followed.isNotEmpty()) {
                val rows2 = followed.take(6).flatMap { artist ->
                    runCatching { withTimeoutOrNull(4_000) { ITunes.artistNewest(artist, 4) } }.getOrNull().orEmpty()
                }
                if (rows2.isNotEmpty()) {
                    rows += HomeRow(title = "팔로우한 아티스트 신곡", tracks = rows2.distinctBy { it.id }.map(::toCatalogTrack))
                }
            }
        }
        rows
    }

    override suspend fun radioRows(): List<HomeRow> = withContext(Dispatchers.IO) {
        coroutineScope {
            val loaded = VeloStations.ALL.map { station ->
                async {
                    val list = runCatching { withTimeoutOrNull(7_000) { VeloStations.load(station, 20) } }
                        .getOrNull().orEmpty()
                    station to list
                }
            }.awaitAll()
            val rows = ArrayList<HomeRow>()
            val cards = loaded.mapNotNull { (station, list) ->
                if (list.isEmpty()) return@mapNotNull null
                CatalogPlaylist(
                    uri = VeloStations.uri(station.key),
                    name = station.name,
                    subtitle = station.strapline,
                    artworkUrl = list.firstOrNull()?.thumbnail,
                )
            }
            if (cards.isNotEmpty()) rows += HomeRow(title = "스테이션", items = cards)
            loaded.forEach { (station, list) ->
                if (list.isNotEmpty()) {
                    rows += HomeRow(
                        title = station.name,
                        strapline = station.strapline,
                        tracks = list.map(::toCatalogTrack),
                    )
                }
            }
            rows
        }
    }

    /**
     * The artist page VeloMusic v2.15.13 builds: official songs first, then a
     * "비슷한 아티스트" shelf from Deezer's related list and the artist's own
     * featured/collaborating credits only — the listener's listening history is
     * never read as a similarity signal (v2.15.12).
     */
    suspend fun artistPage(uri: String): dev.lelonio.square.data.YouTubeArtistPage? {
        if (!uri.startsWith(VeloUris.ARTIST)) return null
        val name = VeloUris.artistName(uri)
        if (name.isBlank()) return null
        return withContext(Dispatchers.IO) {
            kotlinx.coroutines.coroutineScope {
            val photoD = async {
                runCatching { withTimeoutOrNull(3_500) { Deezer.artistPhoto(name) } }.getOrNull()
            }
            val songs = runCatching { withTimeoutOrNull(8_000) { ITunes.artistSongs(name, 30) } }
                .getOrNull().orEmpty()
            val related = runCatching {
                withTimeoutOrNull(5_000) {
                    dev.lelonio.square.velo.net.Deezer.relatedArtists(name, 8)
                        .map { ref -> dev.lelonio.square.velo.data.ArtistCatalog.ArtistRef(ref.name, ref.image, "Deezer") }
                }
            }.getOrNull().orEmpty()
            val state = runCatching { library.state.value }.getOrNull() ?: dev.lelonio.square.velo.data.LibraryState()
            val similar = runCatching {
                dev.lelonio.square.velo.data.ArtistCatalog.similarArtists(
                    artist = name,
                    library = state,
                    others = songs,
                    related = related,
                    limit = 8,
                )
            }.getOrDefault(emptyList())
            val albums = runCatching { withTimeoutOrNull(6_000) { ITunes.artistAlbums(name, 12) } }
                .getOrNull().orEmpty()

            val shelves = listOf(
                dev.lelonio.square.data.ArtistShelf(
                    title = "비슷한 아티스트",
                    items = similar.map { ref ->
                        SearchItem(
                            uri = VeloUris.artist(ref.name),
                            title = ref.name,
                            subtitle = ref.reason,
                            artworkUrl = ref.image,
                        )
                    },
                ),
                dev.lelonio.square.data.ArtistShelf(
                    title = "앨범",
                    items = albums.map { card ->
                        SearchItem(
                            uri = VeloUris.album(name, card.title),
                            title = card.title,
                            subtitle = card.subtitle,
                            artworkUrl = card.thumbnail,
                        )
                    },
                ),
            ).filter { it.items.isNotEmpty() }

            val photo = runCatching { photoD.await() }.getOrNull()
            dev.lelonio.square.data.YouTubeArtistPage(
                name = name,
                // The artist's own picture when Deezer files one, else the best song's sleeve.
                artworkUrl = photo ?: songs.firstOrNull()?.thumbnail ?: albums.firstOrNull()?.thumbnail,
                description = null,
                subscribers = null,
                monthlyListeners = null,
                topSongs = songs.map(::toCatalogTrack),
                topSongsMoreUri = null,
                shelves = shelves,
            )
            }
        }
    }

    /**
     * Songs to put behind [seedUri] when it was played on its own (v1.0.1):
     * the artist's other songs, related artists' catalogue and a plain search
     * for the same sound, picked and ranked by [QueueFill] against what is
     * already queued and the listener's recent listens and cooldowns.
     */
    suspend fun queueTracks(
        seedUri: String,
        title: String,
        artist: String,
        queuedUris: Set<String> = emptySet(),
        queuedKeys: Set<String> = emptySet(),
        limit: Int = QueueFill.DEFAULT_COUNT,
    ): List<CatalogTrack> = withContext(Dispatchers.IO) {
        val seed = known[seedUri]?.takeIf { it.title.isNotBlank() }
            ?: VeloUris.decodeTrack(seedUri)
            ?: Track(id = seedUri.substringAfterLast('/'), title = title, artist = artist)
        val name = artist.ifBlank { seed.artist }
        val songTitle = title.ifBlank { seed.title }
        val state = runCatching { library.state.value }.getOrNull() ?: dev.lelonio.square.velo.data.LibraryState()
        val phrase = listOf(songTitle, name).filter { it.isNotBlank() }.joinToString(" ")
        coroutineScope {
            val byArtist = async {
                if (name.isBlank()) emptyList() else runCatching {
                    withTimeoutOrNull(5_000) { ITunes.artistSongs(name, 15) }
                }.getOrNull().orEmpty()
            }
            val similar = async {
                if (phrase.isBlank()) emptyList() else runCatching {
                    withTimeoutOrNull(5_000) { ITunes.search(phrase, 15) }
                }.getOrNull().orEmpty()
            }
            val deezer = async {
                if (phrase.isBlank()) emptyList() else runCatching {
                    withTimeoutOrNull(4_000) { Deezer.search(phrase, 15) }
                }.getOrNull().orEmpty()
            }
            val related = async {
                if (name.isBlank()) emptyList() else {
                    val refs = runCatching { withTimeoutOrNull(3_500) { Deezer.relatedArtists(name, 4) } }
                        .getOrNull().orEmpty()
                    refs.take(3).flatMap { ref ->
                        runCatching { withTimeoutOrNull(3_000) { ITunes.artistSongs(ref.name, 5) } }
                            .getOrNull().orEmpty()
                    }
                }
            }
            val satisfaction = dev.lelonio.square.velo.data.SatisfactionCenter.current()
                ?: runCatching {
                    dev.lelonio.square.velo.data.Satisfaction.compute(
                        state.playEvents,
                        dev.lelonio.square.velo.data.Satisfaction.likedFrom(state.favorites),
                        dev.lelonio.square.velo.data.Satisfaction.savedFrom(state.playlists),
                        System.currentTimeMillis(),
                        emptyMap(),
                    )
                }.getOrNull()
            val pool = byArtist.await() + related.await() + similar.await() + deezer.await()
            val picked = QueueFill.pick(
                seed = seed,
                candidates = pool,
                queuedUris = queuedUris,
                queuedKeys = queuedKeys,
                recent = state.recent,
                satisfaction = satisfaction,
                limit = limit,
            )
            picked.map(::toCatalogTrack)
        }
    }

    override suspend fun savedAlbums(): List<CatalogPlaylist> = emptyList()

    override suspend fun followedArtists(): List<SearchItem> = withContext(Dispatchers.IO) {
        val names = runCatching { library.state.value.followedArtists }.getOrDefault(emptyList())
        if (names.isEmpty()) return@withContext emptyList()
        // A picture for each, from the catalogue that files artist photos; a
        // handful in parallel and on a short budget, so the library never waits.
        val photos: List<String?> = coroutineScope {
            names.take(8).map { name ->
                async {
                    runCatching { withTimeoutOrNull(2_500) { Deezer.artistPhoto(name) } }.getOrNull()
                }
            }.awaitAll() + List((names.size - 8).coerceAtLeast(0)) { null }
        }
        names.mapIndexed { index, name ->
            SearchItem(uri = VeloUris.artist(name), title = name, subtitle = "아티스트", artworkUrl = photos.getOrNull(index))
        }
    }

    override suspend fun savedShows(): List<CatalogPlaylist> = emptyList()

    override suspend fun newEpisodes(): List<CatalogTrack> = emptyList()

    override suspend fun playlists(): List<CatalogPlaylist> = withContext(Dispatchers.IO) {
        // The library file is read on a thread of its own at launch (VeloMusic v2.15.0):
        // asking before that read lands answered with an empty library, which is what a
        // fresh launch or a sign-in looked like until this wait (Haze v1.1.1).
        runCatching { library.awaitLoaded(2_000) }
        val st = runCatching { library.state.value }.getOrNull()
        val liked = CatalogPlaylist(
            uri = VeloUris.LIKED,
            name = "좋아요",
            artworkUrl = st?.favorites?.firstOrNull()?.thumbnail,
            mine = true,
        )
        val lists = st?.playlists.orEmpty().map(::toCatalogPlaylist)
        listOf(liked) + lists
    }

    private fun toCatalogPlaylist(p: dev.lelonio.square.velo.data.Playlist): CatalogPlaylist =
        CatalogPlaylist(
            uri = VeloUris.playlist(p.id),
            name = p.name,
            artworkUrl = coverOf(p.tracks),
            mine = true,
        )

    override suspend fun tracksOf(uri: String): List<CatalogTrack> = withContext(Dispatchers.IO) {
        try {
            when {
                uri == VeloUris.LIKED -> runCatching { library.state.value.favorites }
                    .getOrDefault(emptyList()).map(::toCatalogTrack)

                uri.startsWith(VeloUris.PLAYLIST) -> {
                    val id = VeloUris.playlistId(uri)
                    runCatching { library.state.value.playlists.firstOrNull { it.id == id }?.tracks }
                        .getOrNull().orEmpty().map(::toCatalogTrack)
                }

                uri.startsWith(VeloUris.ARTIST) -> {
                    val name = VeloUris.artistName(uri)
                    val rows = runCatching { withTimeoutOrNull(8_000) { ITunes.artistSongs(name, 30) } }
                        .getOrNull().orEmpty()
                    rows.map(::toCatalogTrack)
                }

                uri.startsWith(VeloUris.ALBUM) -> {
                    val (artist, album) = VeloUris.albumParts(uri)
                    val rows = runCatching { withTimeoutOrNull(8_000) { ITunes.search("$artist $album", 35) } }
                        .getOrNull().orEmpty()
                    rows.filter { it.album?.trim().equals(album, ignoreCase = true) }
                        .ifEmpty { rows.take(15) }
                        .map(::toCatalogTrack)
                }

                uri.startsWith(VeloUris.MIX) -> {
                    val station = VeloStations.of(uri) ?: return@withContext emptyList()
                    runCatching { withTimeoutOrNull(9_000) { VeloStations.load(station, 25) } }
                        .getOrNull().orEmpty().map(::toCatalogTrack)
                }

                uri.startsWith(VeloUris.GENRE) -> {
                    val id = VeloUris.genreId(uri) ?: return@withContext emptyList()
                    // Apple's genre RSS is empty now; the station it maps to fills it.
                    val station = VeloStations.LEGACY_GENRES[id]?.let(VeloStations::byKey)
                    val rows = if (station != null) {
                        runCatching { withTimeoutOrNull(9_000) { VeloStations.load(station, 25) } }
                            .getOrNull().orEmpty()
                    } else emptyList()
                    rows.ifEmpty {
                        runCatching { withTimeoutOrNull(8_000) { ITunes.genreSongs(id, 25) } }
                            .getOrNull().orEmpty()
                    }.map(::toCatalogTrack)
                }

                uri.startsWith(VeloUris.CHART) -> {
                    runCatching { withTimeoutOrNull(8_000) { ITunes.topSongs(30) } }
                        .getOrNull().orEmpty().map(::toCatalogTrack)
                }

                uri.startsWith(VeloUris.YT_PLAYLIST) -> {
                    val url = VeloUris.ytPlaylistUrl(uri)
                    runCatching { withTimeoutOrNull(12_000) { YouTubeSource.playlist(url) } }
                        .getOrNull()?.tracks.orEmpty().map(::toCatalogTrack)
                }

                VeloUris.isAudio(uri) || VeloUris.isResolve(uri) -> emptyList()
                else -> emptyList()
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.w(TAG, "tracksOf($uri) failed: ${t.message}")
            emptyList()
        }
    }

    // ---------------------------------------------------------------------
    // Lyrics — VeloMusic LyricsRepository (word-by-word + Korean→English alias)
    // ---------------------------------------------------------------------

    override suspend fun lyrics(uri: String, title: String, artist: String, durationMs: Long): Lyrics? {
        val base = trackOf(uri) ?: Track(id = uri, title = title, artist = artist)
        val track = base.copy(
            title = title.ifBlank { base.title },
            artist = artist.ifBlank { base.artist },
            durationSec = if (durationMs > 0) durationMs / 1000 else base.durationSec,
        )
        val found = runCatching { LyricsRepository.load(track, emptyList(), durationMs) }.getOrNull() ?: return null
        if (found.lines.isEmpty()) return null
        return Lyrics(
            lines = found.lines.map { line ->
                LyricLine(
                    startTimeMs = line.startMs.takeIf { found.synced },
                    text = line.text,
                    words = if (line.hasWords) {
                        line.words.map { LyricWord(startMs = it.startMs, endMs = it.endMs, text = it.text) }
                    } else emptyList(),
                    endTimeMs = line.endMs.takeIf { found.synced },
                )
            },
            synced = found.synced,
            source = found.source,
        )
    }

    // ---------------------------------------------------------------------
    // Library writes — VeloMusic LibraryStore
    // ---------------------------------------------------------------------

    override val canEditPlaylists: Boolean get() = true

    override suspend fun createPlaylist(name: String, description: String, public: Boolean): CatalogPlaylist =
        withContext(Dispatchers.IO) {
            val created = library.createPlaylist(name)
            toCatalogPlaylist(created)
        }

    override suspend fun renamePlaylist(uri: String, name: String) {
        withContext(Dispatchers.IO) { library.renamePlaylist(VeloUris.playlistId(uri), name) }
    }

    override suspend fun deletePlaylist(uri: String) {
        withContext(Dispatchers.IO) { library.deletePlaylist(VeloUris.playlistId(uri)) }
    }

    override suspend fun writablePlaylists(): List<CatalogPlaylist> = playlists()

    override fun canWriteTo(playlistUri: String): Boolean = playlistUri.startsWith(VeloUris.PLAYLIST)

    override suspend fun addToPlaylist(playlistUri: String, trackUri: String) {
        withContext(Dispatchers.IO) {
            val track = trackOf(trackUri)?.takeIf { it.title.isNotBlank() } ?: return@withContext
            if (playlistUri == VeloUris.LIKED) {
                if (library.state.value.favorites.none { it.id == track.id }) library.toggleFavorite(track)
            } else {
                library.addToPlaylist(VeloUris.playlistId(playlistUri), track)
            }
        }
    }

    override suspend fun removeFromPlaylist(playlistUri: String, trackUri: String) {
        withContext(Dispatchers.IO) {
            val track = trackOf(trackUri) ?: return@withContext
            if (playlistUri == VeloUris.LIKED) {
                if (library.state.value.favorites.any { it.id == track.id }) library.toggleFavorite(track)
            } else {
                library.removeFromPlaylist(VeloUris.playlistId(playlistUri), track.id)
            }
        }
    }

    override suspend fun isFollowing(artistUri: String): Boolean? = withContext(Dispatchers.IO) {
        if (!artistUri.startsWith(VeloUris.ARTIST)) return@withContext null
        runCatching { library.isFollowing(VeloUris.artistName(artistUri)) }.getOrNull()
    }

    override suspend fun setFollowing(artistUri: String, follow: Boolean) {
        withContext(Dispatchers.IO) {
            if (!artistUri.startsWith(VeloUris.ARTIST)) return@withContext
            val name = VeloUris.artistName(artistUri)
            if (library.isFollowing(name) != follow) library.toggleFollow(name)
        }
    }

    override fun owns(uri: String): Boolean = uri.startsWith(VeloUris.PREFIX)

    override fun createPlayer(host: PlaybackHost): Player = VeloPlayerFactory.create(host, app)

    companion object {
        private const val TAG = "VeloBackend"

        /** The first song with a sleeve stands in for a playlist's own cover. Pure. */
        fun coverOf(tracks: List<Track>): String? =
            tracks.firstNotNullOfOrNull { it.thumbnail?.takeIf(String::isNotBlank) }

        /** Lets the player factory name a playing media id for history and LK sync. */
        @Volatile
        var lookupTrack: ((String) -> Track?)? = null
            private set
        private const val ITUNES_TIMEOUT_MS = 7_000L
        private const val WEB_TIMEOUT_MS = 5_000L
        private const val MUSIC_CATALOGUE_FAST_MS = 3_000L
        private const val DEEZER_TIMEOUT_MS = 4_000L

        /** iTunes genre ids VeloMusic's chart reads: K-Pop lives under Pop, plus the big ones. */
        val GENRES = listOf(
            14 to "K-Pop · Pop",
            18 to "힙합 · R&B",
            21 to "락",
            17 to "댄스",
            7 to "일렉트로닉",
            11 to "재즈",
        )
    }
}
