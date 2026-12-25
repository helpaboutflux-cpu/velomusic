package com.velomusic.app.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.Collection
import com.velomusic.app.data.DailyMix
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.PlaylistBackdrop
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A playlist, album, artist or channel page.
 *
 * The whole page is one soft field of the artwork's colour: the still sits behind everything,
 * blurred and scaled, and a colour gradient keeps that tone from the status bar down to the
 * last row. A playlist of this app instead shows its own four-up cover at the top and the
 * colours of those four covers, blended and blurred, down to the bottom of the screen. There
 * is no dark header that stops at a line and no white sheet underneath; in light mode the
 * field turns into a pastel version of the same colours and the rows become white glass
 * cards, so the type stays dark and readable without breaking the surface.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(
    route: Route,
    vm: MainViewModel,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit,
    /** Opens another playlist of this app: a kept mix opens the playlist it became. */
    onOpenPlaylist: (String) -> Unit = {},
    /** A shelf of videos plays on the video screen; by default a list plays as music. */
    onPlayVideo: ((List<Track>, Int) -> Unit)? = null
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val player = rememberNowPlaying()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { SettingsStore.get(context) }
    val backdrop by settings.playlistBackdrop.collectAsStateWithLifecycle()

    var reload by remember { mutableStateOf(0) }

    val async by produceState<Result<Collection>?>(initialValue = null, route, reload) {
        value = null
        value = runCatching {
            kotlinx.coroutines.withTimeout(20_000L) {
                when (route) {
                    // An account playlist only opens with the session attached; without it the
                    // browse call answered an empty page and the spinner never resolved.
                    is Route.MusicBrowse -> InnerTube.musicBrowse(
                        route.id,
                        signedIn = YouTubeAuth.isSignedIn()
                    )
                    is Route.YtPlaylist -> {
                        // v2.15.14 (ported from Lite v1.1.5): every playlist goes through
                        // InnerTube.playlistTracks first - the web page (signed in when the
                        // app is), then the Music browse page (public YouTube Music playlists
                        // answer the web page with no rows - the search playlist that would
                        // not play), then the NewPipe extractor. The same chain runs
                        // anonymously when signed out.
                        val id = InnerTube.playlistIdOf(route.url)
                        val browsed = if (id.isNotBlank()) {
                            val rows = runCatching { InnerTube.playlistTracks(id) }.getOrDefault(emptyList())
                            if (rows.isEmpty()) null else {
                                val known = (vm.ytLibrary.value as? UiState.Ready)?.data
                                    ?.playlists?.firstOrNull { InnerTube.playlistIdOf(it.url) == id }
                                Collection(
                                    id = id,
                                    // A curated card already knows the playlist's real
                                    // name even before the account's library has answered;
                                    // without this the page was headed "재생목록" for a
                                    // playlist whose card said its name (v2.0.0).
                                    title = known?.title?.takeIf { it.isNotBlank() }
                                        ?: route.title.takeIf { it.isNotBlank() }
                                        ?: "재생목록",
                                    subtitle = "${rows.size}곡",
                                    thumbnail = rows.firstOrNull()?.thumbnail
                                        ?: known?.thumbnail
                                        ?: route.thumbnail,
                                    tracks = rows
                                )
                            }
                        } else null
                        browsed ?: YouTubeSource.playlist(route.url)
                    }
                    is Route.YtChannel -> YouTubeSource.channel(route.url)
                    is Route.LocalPlaylist -> {
                        val playlist = vm.library.state.value.playlists.firstOrNull { it.id == route.id }
                        Collection(
                            id = route.id,
                            title = playlist?.name ?: "재생목록",
                            subtitle = "${playlist?.tracks?.size ?: 0}곡",
                            thumbnail = playlist?.cover ?: playlist?.tracks?.firstOrNull()?.thumbnail,
                            tracks = playlist?.tracks.orEmpty()
                        )
                    }
                    // 새로 들어보기 (v2.15.2): the home's own never-heard list. The banner
                    // card's `fresh:` key used to reach InnerTube.musicBrowse as a browse
                    // id and came back `browse 400`; it is this app's list, read from the
                    // same home section the row and the banner draw from.
                    is Route.Fresh -> {
                        fun freshRows(): List<Track> {
                            val home = vm.home.value as? UiState.Ready ?: return emptyList()
                            return home.data
                                .firstOrNull { it.title == com.velomusic.app.data.FreshPicks.TITLE }
                                ?.tracks.orEmpty().distinctBy { it.id }
                        }
                        var rows = freshRows()
                        if (rows.isEmpty()) {
                            vm.loadHome()
                            var waited = 0
                            while (rows.isEmpty() && waited < 60) {
                                kotlinx.coroutines.delay(150)
                                waited++
                                rows = freshRows()
                            }
                        }
                        Collection(
                            id = "fresh:",
                            title = com.velomusic.app.data.FreshPicks.TITLE,
                            subtitle = "${rows.size}곡",
                            thumbnail = rows.firstOrNull()?.thumbnail,
                            tracks = rows
                        )
                    }
                    // 아티스트 page's `모든 노래`: the discography on the playlist design,
                    // headed by the artist. The artist page has already loaded it, so the
                    // first frame is usually the finished list; a page opened cold asks
                    // for the artist and waits for that answer instead of an empty list.
                    // The library shelves are read from the library itself, not fetched:
                    // this branch only answers "there is a page" (v2.2.0).
                    is Route.SavedList -> Collection("", "", "", null, emptyList())
                    // An album: the artist's own rows whose album matches the card's title.
                    // The page is the playlist design, so it plays, shuffles and saves like
                    // any other list (v2.7.0).
                    is Route.Album -> {
                        var page = (vm.artist.value as? UiState.Ready)?.data
                            ?.takeIf { it.name == route.artist }
                        if (page == null) {
                            vm.loadArtist(route.artist)
                            var waited = 0
                            while (page == null && waited < 120) {
                                kotlinx.coroutines.delay(120)
                                waited++
                                page = (vm.artist.value as? UiState.Ready)?.data
                                    ?.takeIf { it.name == route.artist }
                            }
                        }
                        val rows = (page?.songs.orEmpty() + page?.latest.orEmpty())
                            .filter { it.album?.trim().equals(route.album.trim(), true) }
                            .distinctBy { it.id }
                        Collection(
                            id = "album:" + route.artist + ":" + route.album,
                            title = route.album,
                            subtitle = "${route.artist} · ${rows.size}곡",
                            thumbnail = rows.firstOrNull()?.thumbnail ?: page?.avatar,
                            tracks = rows
                        )
                    }
                    is Route.ArtistSongs -> {
                        var page = (vm.artist.value as? UiState.Ready)?.data
                            ?.takeIf { it.name == route.name }
                        if (page == null) {
                            vm.loadArtist(route.name)
                            var waited = 0
                            while (page == null && waited < 120) {
                                kotlinx.coroutines.delay(120)
                                waited++
                                page = (vm.artist.value as? UiState.Ready)?.data
                                    ?.takeIf { it.name == route.name }
                            }
                        }
                        val rows = page?.songs.orEmpty()
                        Collection(
                            id = "artist:" + route.name,
                            title = route.name,
                            subtitle = "${rows.size}곡",
                            thumbnail = page?.avatar ?: rows.firstOrNull()?.thumbnail,
                            tracks = rows
                        )
                    }
                    else -> Collection("", "", "", null, emptyList())
                }
            }
        }.recoverCatching { error ->
            throw IllegalStateException(
                when (error) {
                    is kotlinx.coroutines.TimeoutCancellationException ->
                        "시간이 초과되었습니다. 비공개 목록이거나 네트워크가 느립니다"
                    else -> error.message ?: "불러오지 못했습니다"
                },
                error
            )
        }
    }

    val local = (route as? Route.LocalPlaylist)?.let { r -> library.playlists.firstOrNull { it.id == r.id } }
    val savedRoute = route as? Route.SavedList
    val historyShelf = savedRoute?.kind == "history"
    val videoShelf = savedRoute?.media == "video"
    // The liked songs and the play history are live views of the library: a heart turned
    // off, a history cleared or a song played updates the page immediately.
    val savedTracks = when {
        savedRoute == null -> null
        else -> {
            val source = if (historyShelf) library.recent else library.favorites
            source.filter {
                when (savedRoute.media) {
                    "music" -> it.kind == com.velomusic.app.data.TrackKind.MUSIC
                    "video" -> it.kind != com.velomusic.app.data.TrackKind.MUSIC
                    else -> true
                }
            }
        }
    }

    // The songs that fit this playlist, kept by the view model for the page's lifetime.
    // The little spinner on the section's header is only shown while the first answer is
    // on its way; a list that came back empty says so and offers a refresh.
    val suggestionMap by vm.playlistSuggestions.collectAsStateWithLifecycle()
    val requestedSuggestions = remember { mutableStateMapOf<String, Boolean>() }
    fun suggestionsFor(id: String): List<Track> = suggestionMap[id].orEmpty()
    fun suggestLoadingFor(id: String): Boolean = suggestionMap[id].isNullOrEmpty() && requestedSuggestions[id] == true
    LaunchedEffect(local?.id, local?.tracks?.size) {
        val playlist = local ?: return@LaunchedEffect
        if (playlist.tracks.isEmpty()) return@LaunchedEffect
        requestedSuggestions[playlist.id] = true
        vm.loadPlaylistSuggestions(playlist.id, playlist.tracks)
    }
    val fallbackTitle = when (route) {
        is Route.MusicBrowse -> route.title
        is Route.Fresh -> com.velomusic.app.data.FreshPicks.TITLE
        is Route.YtChannel -> route.name
        is Route.YtPlaylist -> route.title.ifBlank { "재생목록" }
        is Route.LocalPlaylist -> local?.name ?: "재생목록"
        is Route.ArtistSongs -> route.name
        is Route.Album -> route.album
        is Route.SavedList -> savedListTitle(route.kind, route.media)
        else -> ""
    }
    val fallbackSubtitle = (route as? Route.MusicBrowse)?.subtitle.orEmpty()
    val fallbackThumb = when (route) {
        is Route.MusicBrowse -> route.thumbnail
        is Route.YtPlaylist -> route.thumbnail
        else -> null
    }

    val collection = async?.getOrNull()
    val title = collection?.title?.ifEmpty { fallbackTitle } ?: fallbackTitle
    val subtitle = if (savedRoute != null) {
        "${savedTracks?.size ?: 0}${if (videoShelf) "개" else "곡"}"
    } else collection?.subtitle?.ifEmpty { fallbackSubtitle } ?: fallbackSubtitle
    val thumbnail = local?.cover ?: savedTracks?.firstOrNull()?.thumbnail
        ?: collection?.thumbnail ?: fallbackThumb
    // A playlist of this app is read from the library's own state, not from the snapshot
    // the page loaded with: deleting a song or adding a recommendation has to show on the
    // spot, without leaving the page and coming back (v2.0.1).
    val allTracks = savedTracks ?: local?.tracks ?: collection?.tracks.orEmpty()
    val palette = rememberArtworkPalette(thumbnail)
    // The four covers of a playlist, and the colours inside them, for the page's own field.
    val heroThumbs = remember(local?.tracks, local?.cover) {
        if (local == null) emptyList() else {
            val picked = local.cover
            if (!picked.isNullOrBlank()) listOf(picked)
            else playlistCoverThumbs(local.tracks, playlistCoverTileCount(local.tracks))
        }
    }
    val coverColors = rememberCoverColors(if (local != null) heroThumbs else emptyList())

    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var editOpen by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    // The top right key opens the playlist's own menu: 편집 and 세부 정보 (v2.12.0).
    var menuOpen by remember { mutableStateOf(false) }
    var infoOpen by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var moveOpen by remember { mutableStateOf(false) }
    var addedNotice by remember { mutableStateOf<String?>(null) }
    // The bulk actions the 탐색 tab's searched playlist shares with the rest of the app
    // (v2.5.0): playlist, queue, like - beside the playlist's own move/save/delete.
    var bulkPicker by remember { mutableStateOf(false) }
    var bulkToast by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val tracks = if (query.isBlank()) allTracks else allTracks.filter {
        it.title.contains(query, true) || it.artist.contains(query, true)
    }
    val playingHere = player.playing && player.current != null && allTracks.any { it.id == player.current?.id }
    // A shelf of videos starts on the video screen; every other page starts the queue of
    // songs, exactly as before (v2.2.0).
    val playHere: (List<Track>, Int) -> Unit = if (videoShelf) (onPlayVideo ?: onPlay) else onPlay
    val totalSec = allTracks.sumOf { it.durationSec }
    val ink = Velo.Text
    // A curated playlist (a YouTube one opened from the home) can be kept: its rows are
    // copied into a playlist of this app, so it survives signing out and can be edited.
    val curated = route is Route.MusicBrowse || route is Route.YtPlaylist
    val curatedId = when (route) {
        is Route.YtPlaylist -> InnerTube.playlistIdOf(route.url)
        is Route.MusicBrowse -> route.id
        else -> ""
    }
    val alreadySaved = local != null || (curated && curatedId.isNotBlank() &&
        library.playlists.any { it.sourceId == curatedId })
    // The day's own mix is a playlist like any other, but it is rewritten every day and
    // dropped after two weeks, so it can be kept as a playlist of the listener's own.
    val mix = local?.takeIf { DailyMix.isMix(it.id) }
    val savedMix = mix?.let { library.playlists.firstOrNull { p -> p.sourceId == it.id } }

    val bleed = statusBarBleed()
    // The playlist page's own colour: the reference fades the blurred cover into pure
    // white in light and near-black in dark. The canvas's off-white would leave a strip
    // where the picture ended, which is the seam the listener kept seeing.
    val pageBg = if (Velo.isDark) Color(0xFF0A0A0D) else Color.White
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val coverSize = (maxWidth.value * 0.50f).coerceIn(178f, 232f).dp
        val topH = maxHeight * 0.36f + bleed
        // The page's colour starts above the status bar too, or that strip would show the
        // app's off-white canvas as a band over a white page.
        Box(
            Modifier
                .fillMaxWidth()
                .height(maxHeight + bleed)
                .offset(y = -bleed)
                .background(pageBg)
        )

        // The blurred cover lives in the top 36% only, and the last third of that band is
        // a gradient to the page's colour: the picture has no edge anywhere on screen.
        if (local != null || thumbnail != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(topH)
                    .offset(y = -bleed)
                    .clipToBounds()
            ) {
                if (backdrop == PlaylistBackdrop.MonoGradient) {
                    // 단색 그라데이션: one colour of the artwork, no picture. The field is
                    // a single-hue wash that ends in the page's own colour, so nothing of
                    // the cover is recognisable below it (v2.2.0).
                    val tint = if (Velo.isDark) 0.58f else 0.34f
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to lerp(pageBg, palette.accent, tint),
                                    0.55f to lerp(pageBg, palette.accent, tint * 0.44f),
                                    1f to pageBg
                                )
                            )
                    )
                } else {
                    if (local != null) {
                        PlaylistCover(
                            playlist = local,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = 1.35f
                                    scaleY = 1.35f
                                    translationY = -size.height * 0.06f
                                    alpha = if (Velo.isDark) 0.62f else 0.78f
                                }
                                .then(
                                    if (Build.VERSION.SDK_INT >= 31) {
                                        Modifier.blur(70.dp, edgeTreatment = androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)
                                    } else Modifier
                                ),
                            corner = 0.dp,
                            iconSize = 40.dp
                        )
                    } else {
                        ArtImage(
                            thumbnail,
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = 1.3f
                                    scaleY = 1.3f
                                    alpha = if (Velo.isDark) 0.62f else 0.78f
                                }
                                .then(
                                    if (Build.VERSION.SDK_INT >= 31) {
                                        Modifier.blur(70.dp, edgeTreatment = androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)
                                    } else Modifier
                                ),
                            corner = 0.dp,
                            iconSize = 40.dp
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to pageBg.copy(alpha = 0.08f),
                                    0.42f to pageBg.copy(alpha = 0.30f),
                                    0.72f to pageBg.copy(alpha = 0.86f),
                                    1f to pageBg
                                )
                            )
                    )
                }
            }
        }

        val listState = androidx.compose.foundation.lazy.rememberLazyListState()

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = NavStackInset)
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // The two keys of the reference: a plain back arrow and a plain pencil,
                    // no circles around them, so the blurred cover stays the frame.
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onBack),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Back, "뒤로", tint = ink, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        if (historyShelf && allTracks.isNotEmpty()) {
                            // The one thing the history page can do that a playlist cannot:
                            // empty itself, behind a second press.
                            Text(
                                if (confirmClear) "한 번 더 누르면 지워집니다" else "전체 비우기",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (confirmClear) Velo.Danger else ink.copy(alpha = 0.62f),
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        if (confirmClear) {
                                            vm.library.clearHistory()
                                            confirmClear = false
                                        } else confirmClear = true
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                        if (local != null && !selecting) {
                            // The one key at the top right is 더보기 now (v2.12.0): the pencil
                            // was the only way in, and a playlist has more than an edit.
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .clickable { menuOpen = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(VeloIcons.More, "더보기", tint = ink, modifier = Modifier.size(22.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    // The cover: one rounded square, the playlist's own four-up collage,
                    // lifted by a shadow shallow enough to stay a shadow.
                    Box(
                        Modifier
                            .size(coverSize)
                            .shadow(
                                elevation = 16.dp,
                                shape = RoundedCornerShape(22.dp),
                                clip = false,
                                ambientColor = Color.Black.copy(alpha = 0.16f),
                                spotColor = Color.Black.copy(alpha = 0.22f)
                            )
                    ) {
                        if (local != null) {
                            PlaylistCover(
                                playlist = local,
                                modifier = Modifier.fillMaxSize(),
                                corner = 22.dp,
                                iconSize = 34.dp
                            )
                        } else {
                            ArtImage(
                                thumbnail,
                                Modifier.fillMaxSize(),
                                corner = 22.dp,
                                iconSize = 40.dp
                            )
                        }
                    }

                    Spacer(Modifier.height(20.dp))
                    if (route is Route.ArtistSongs) {
                        Text(
                            "모든 노래",
                            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.sp),
                            color = ink.copy(alpha = 0.52f),
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontSize = 32.sp,
                            lineHeight = 38.sp,
                            letterSpacing = (-1.1).sp
                        ),
                        color = ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 28.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        listOfNotNull(
                            if (allTracks.isNotEmpty()) "${allTracks.size}곡" else "비어 있음",
                            durationText(totalSec).takeIf { it.isNotBlank() }
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 14.sp,
                        color = ink.copy(alpha = 0.52f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    // A kept chart says when it was saved, small under its name: the
                    // version on the shelf is the one pressed on that day (v2.12.0).
                    val savedNote = local?.let { com.velomusic.app.data.PlaylistStamp.chartNote(it, library.playEvents) }.orEmpty()
                    if (savedNote.isNotBlank()) {
                        Spacer(Modifier.height(5.dp))
                        Text(
                            savedNote,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 11.sp,
                            color = ink.copy(alpha = 0.44f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }

                    Spacer(Modifier.height(20.dp))

                    if (selecting) {
                        // The multi-selection bar slides in where the keys were; the list
                        // itself stays put, so a long-press does not throw the page away.
                        androidx.compose.animation.AnimatedVisibility(
                            visible = true,
                            enter = androidx.compose.animation.fadeIn(tween(220)) +
                                androidx.compose.animation.expandVertically(tween(280, easing = FastOutSlowInEasing)) +
                                androidx.compose.animation.slideInVertically(tween(280)) { -it / 4 },
                            exit = androidx.compose.animation.fadeOut(tween(160)) +
                                androidx.compose.animation.shrinkVertically(tween(220))
                        ) {
                            val allChosen = tracks.isNotEmpty() && tracks.all { it.id in selected }
                            SelectionBar(
                                count = selected.size,
                                allSelected = allChosen,
                                onToggleAll = {
                                    selected = if (allChosen) emptySet() else tracks.map { it.id }.toSet()
                                },
                                onCancel = {
                                    selecting = false
                                    selected = emptySet()
                                },
                                actions = listOf(
                                    SelectionKey(VeloIcons.Library, "플레이리스트", enabled = selected.isNotEmpty()) {
                                        bulkPicker = true
                                    },
                                    SelectionKey(VeloIcons.Queue, "다음 순서", enabled = selected.isNotEmpty()) {
                                        val chosen = allTracks.filter { it.id in selected }
                                        chosen.forEach { PlaybackManager.enqueue(it) }
                                        bulkToast = "${chosen.size}곡을 대기열 다음 순서에 추가했습니다"
                                        selecting = false
                                        selected = emptySet()
                                    },
                                    SelectionKey(VeloIcons.Heart, "좋아요", enabled = selected.isNotEmpty()) {
                                        val chosen = allTracks.filter { it.id in selected }
                                        chosen.forEach { vm.library.toggleFavorite(it) }
                                        bulkToast = "${chosen.size}곡을 좋아요에 담았습니다"
                                        selecting = false
                                        selected = emptySet()
                                    },
                                    SelectionKey(VeloIcons.Next, "이동", enabled = selected.isNotEmpty() && local != null) {
                                        moveOpen = true
                                    },
                                    SelectionKey(VeloIcons.Download, "저장", enabled = selected.isNotEmpty()) {
                                        val chosen = allTracks.filter { it.id in selected }
                                        chosen.forEach { vm.download(it) }
                                        selecting = false
                                        selected = emptySet()
                                        addedNotice = "오프라인 저장을 시작했습니다"
                                    },
                                    SelectionKey(
                                        VeloIcons.Trash,
                                        "삭제",
                                        danger = true,
                                        enabled = selected.isNotEmpty() && local != null
                                    ) {
                                        local?.let { vm.library.removeTracksFromPlaylist(it.id, selected) }
                                        selecting = false
                                        selected = emptySet()
                                    }
                                )
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    } else {
                        // The reference's keys: a wide black pill, then two round keys.
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 22.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .height(54.dp)
                                    .clip(CircleShape)
                                    .background(ink)
                                    .clickable {
                                        if (allTracks.isEmpty()) return@clickable
                                        if (playingHere) PlaybackManager.toggle()
                                        else playHere(allTracks, 0)
                                    }
                                    .padding(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (playingHere) VeloIcons.Pause else VeloIcons.Play,
                                    contentDescription = if (playingHere) "일시정지" else "재생",
                                    tint = Velo.Bg,
                                    modifier = Modifier.size(19.dp)
                                )
                                Spacer(Modifier.width(9.dp))
                                Text(
                                    if (playingHere) "일시정지" else "재생",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 16.sp,
                                    color = Velo.Bg,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(Velo.Surface)
                                    .border(0.8.dp, Velo.Line, CircleShape)
                                    .clickable {
                                        if (allTracks.isNotEmpty()) playHere(allTracks.shuffled(), 0)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(VeloIcons.Shuffle, "셔플", tint = ink, modifier = Modifier.size(21.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(Velo.Surface)
                                    .border(0.8.dp, Velo.Line, CircleShape)
                                    .clickable { searchOpen = !searchOpen },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(VeloIcons.Search, "검색", tint = ink, modifier = Modifier.size(21.dp))
                            }
                        }
                    }

                    if (mix != null) {
                        // Keeping the day's mix: its rows become a normal playlist of the
                        // listener's ("오늘의 믹스 (12월 6일)"), which tomorrow's mix does not
                        // replace and the two-week prune does not touch. The same mix is
                        // only kept once; a second press opens the playlist it was kept as.
                        Spacer(Modifier.height(14.dp))
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(if (savedMix != null) Velo.Teal.copy(alpha = 0.16f) else Velo.Surface.copy(alpha = if (Velo.isDark) 0.18f else 0.86f))
                                .border(0.8.dp, if (savedMix != null) Velo.Teal.copy(alpha = 0.5f) else Velo.Line, CircleShape)
                                .clickable(enabled = savedMix != null || allTracks.isNotEmpty()) {
                                    if (savedMix != null) {
                                        onOpenPlaylist(savedMix.id)
                                        return@clickable
                                    }
                                    val kept = vm.library.saveMixAsPlaylist(mix) ?: return@clickable
                                    addedNotice = "'${kept.name}'으로 보관함에 저장됨 · ${kept.tracks.size}곡"
                                }
                                .padding(horizontal = 18.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (savedMix != null) VeloIcons.Check else VeloIcons.Plus,
                                contentDescription = null,
                                tint = if (savedMix != null) Velo.Teal else ink,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (savedMix != null) "보관함에 저장됨 · ${savedMix.name}" else "보관함에 저장",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (savedMix != null) Velo.Teal else ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (curated) {
                        Spacer(Modifier.height(14.dp))
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(if (alreadySaved) Velo.Teal.copy(alpha = 0.16f) else Velo.Surface.copy(alpha = if (Velo.isDark) 0.18f else 0.86f))
                                .border(0.8.dp, if (alreadySaved) Velo.Teal.copy(alpha = 0.5f) else Velo.Line, CircleShape)
                                .clickable(enabled = !alreadySaved && allTracks.isNotEmpty()) {
                                    val name = title.ifBlank { "재생목록" }
                                    val first = allTracks.firstOrNull() ?: return@clickable
                                    val created = vm.library.createPlaylist(name, first)
                                    vm.library.addTracksToPlaylist(created.id, allTracks.drop(1))
                                    if (curatedId.isNotBlank()) vm.library.markSource(created.id, curatedId)
                                    addedNotice = "'$name'을(를) 보관함에 추가했습니다 · ${allTracks.size}곡"
                                }
                                .padding(horizontal = 18.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (alreadySaved) VeloIcons.Check else VeloIcons.Plus,
                                contentDescription = null,
                                tint = if (alreadySaved) Velo.Teal else ink,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (alreadySaved) "보관함에 있음" else "보관함에 추가",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (alreadySaved) Velo.Teal else ink
                            )
                        }
                    }

                    addedNotice?.let { notice ->
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.padding(horizontal = 20.dp)) {
                            NoticeBar(notice) { addedNotice = null }
                        }
                    }
                    BlurToast(
                        text = bulkToast,
                        onGone = { bulkToast = null },
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )

                    if (searchOpen) {
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.padding(horizontal = 20.dp)) {
                            SearchPill(
                                value = query,
                                placeholder = "이 재생목록에서 검색",
                                onValueChange = { query = it },
                                onSubmit = {}
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                }
            }

            val result = async
            when {
                result == null -> item { LoadingBox() }
                result.isFailure -> item {
                    ErrorBox(result.exceptionOrNull()?.message ?: "불러오지 못했습니다", onRetry = { reload++ })
                }
                tracks.isEmpty() && allTracks.isEmpty() -> item {
                    if (savedRoute != null) {
                        EmptyBox(
                            icon = if (historyShelf) VeloIcons.Clock else VeloIcons.HeartOutline,
                            title = "아직 아무것도 없어요",
                            body = when {
                                historyShelf && videoShelf -> "동영상을 보면 여기에 쌓입니다."
                                historyShelf -> "곡을 들으면 여기에 쌓입니다."
                                videoShelf -> "동영상에서 하트를 누르면 여기에 모입니다."
                                else -> "하트를 누른 곡이 여기에 모입니다."
                            }
                        )
                    } else {
                        EmptyBox(VeloIcons.Music, "곡이 없습니다", "다른 콘텐츠를 선택해 보세요.")
                    }
                }
                tracks.isEmpty() -> item { ErrorBox("검색 결과가 없습니다") }
                else -> {
                    items(tracks.distinctBy { it.id }, key = { it.id }) { track ->
                        val isCurrent = track.id == player.current?.id
                        val isSelected = track.id in selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .animateItem()
                                .animateContentSize(tween(220, easing = FastOutSlowInEasing))
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) Velo.Accent.copy(alpha = if (Velo.isDark) 0.22f else 0.10f)
                                    else Color.Transparent
                                )
                                .padding(start = 2.dp, end = 2.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // The song's own area is the press target; the ⋮ beside it is not
                            // inside it any more, so a tap there can never reach the row
                            // first and play the song instead of opening its menu (v2.12.0).
                            Row(
                                Modifier
                                    .weight(1f)
                                    .combinedClickable(
                                        onClick = {
                                            if (selecting) {
                                                selected = if (isSelected) selected - track.id else selected + track.id
                                            } else if (isCurrent && !player.playing) {
                                                PlaybackManager.toggle()
                                            } else {
                                                playHere(allTracks, allTracks.indexOf(track).coerceAtLeast(0))
                                            }
                                        },
                                        onLongClick = {
                                            if (local != null) {
                                                selecting = true
                                                selected = selected + track.id
                                            }
                                        }
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (selecting) {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = true,
                                        enter = androidx.compose.animation.fadeIn(tween(160)) +
                                            androidx.compose.animation.scaleIn(tween(200), initialScale = 0.6f)
                                    ) {
                                    Box(
                                        Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) Velo.Accent else Color.Transparent)
                                            .border(1.2.dp, if (isSelected) Velo.Accent else ink.copy(alpha = 0.35f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
                                            Icon(VeloIcons.Check, null, tint = Velo.Bg, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                }
                                Box {
                                    ArtImage(track.thumbnail, Modifier.size(54.dp), corner = 12.dp)
                                    if (isCurrent) {
                                        NowPlayingOverlay(
                                            player.playing,
                                            corner = 12.dp,
                                            modifier = Modifier.size(54.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(13.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        track.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontSize = 16.sp,
                                        color = if (isCurrent) Velo.Muted2 else ink,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        track.artist,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontSize = 13.sp,
                                        color = ink.copy(alpha = 0.45f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (!selecting) {
                                Text(
                                    // The song's own length, "2:34", not "2분": a row of
                                    // songs is read with its running times (v2.5.0).
                                    com.velomusic.app.util.formatDuration(track.durationSec),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontSize = 13.sp,
                                    color = ink.copy(alpha = 0.45f)
                                )
                                Spacer(Modifier.width(2.dp))
                                IconAction(
                                    VeloIcons.More,
                                    "더보기",
                                    { onTrackMore(track) },
                                    size = 18.dp,
                                    tint = ink.copy(alpha = 0.55f)
                                )
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp + 54.dp + 13.dp, end = 16.dp)
                                .height(0.8.dp)
                                .background(Velo.Line.copy(alpha = 0.8f))
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(8.dp)) }

            // ---- 어울리는 곡: the bottom of a playlist, and one tap to add ----
            // Only a playlist of this app can grow, and only when it has songs to speak of
            // its mood. The row is built in the background and kept per playlist, so coming
            // back to the page does not fetch it again.
            if (local != null && allTracks.isNotEmpty() && !selecting) {
                val suggestions = suggestionsFor(local.id)
                item(key = "suggestions-" + local.id) {
                    Column(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(18.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "이 플레이리스트에 어울리는 곡",
                                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp),
                                    color = ink
                                )
                                Text(
                                    "${local.name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ink.copy(alpha = 0.55f),
                                    maxLines = 2
                                )
                            }
                            if (suggestLoadingFor(local.id)) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    color = Velo.Accent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                IconAction(
                                    VeloIcons.Refresh,
                                    "다른 곡 보기",
                                    { vm.loadPlaylistSuggestions(local.id, allTracks, force = true) },
                                    size = 17.dp,
                                    tint = ink.copy(alpha = 0.6f)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        if (suggestions.isEmpty()) {
                            Text(
                                if (suggestLoadingFor(local.id)) "어울리는 곡을 찾고 있습니다…"
                                else "어울리는 곡을 찾지 못했습니다. 새로고침을 눌러 다시 찾아보세요.",
                                style = MaterialTheme.typography.labelMedium,
                                color = ink.copy(alpha = 0.5f),
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                            )
                        } else {
                            suggestions.take(5).forEach { row ->
                                SuggestedRow(
                                    track = row,
                                    ink = ink,
                                    onAdd = {
                                        vm.library.addToPlaylist(local.id, row)
                                        vm.forgetSuggestion(local.id, row, allTracks)
                                        addedNotice = "\"${row.title}\"을 ${local.name}에 추가했습니다"
                                    },
                                    onPlay = { onPlay(listOf(row), 0) }
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
        }
    }

    if (editOpen && local != null) {
        PlaylistEditDialog(
            playlist = local,
            onSave = { name, cover ->
                if (name.isNotBlank() && name != local.name) vm.library.renamePlaylist(local.id, name)
                vm.library.setPlaylistCover(local.id, cover)
                editOpen = false
            },
            onPickFromGallery = { uri ->
                scope.launch {
                    val saved = withContext(Dispatchers.IO) { copyCover(context, local.id, uri) }
                    if (saved != null) {
                        vm.library.setPlaylistCover(local.id, saved)
                        editOpen = false
                    }
                }
            },
            onDelete = {
                vm.library.deletePlaylist(local.id)
                editOpen = false
                onBack()
            },
            onDismiss = { editOpen = false }
        )
    }

    if (menuOpen && local != null) {
        PlaylistMenuSheet(
            onEdit = {
                menuOpen = false
                editOpen = true
            },
            onInfo = {
                menuOpen = false
                infoOpen = true
            },
            onDismiss = { menuOpen = false }
        )
    }

    if (infoOpen && local != null) {
        PlaylistInfoSheet(
            playlist = local,
            events = library.playEvents,
            onDismiss = { infoOpen = false }
        )
    }

    if (bulkPicker) {
        val chosen = allTracks.filter { it.id in selected }
        PlaylistPickerSheet(
            playlists = library.playlists.filter {
                it.id != local?.id && it.id != com.velomusic.app.data.DailyMix.playlistId(com.velomusic.app.data.DailyMix.key())
            },
            onPick = { playlist ->
                vm.library.addTracksToPlaylist(playlist.id, chosen)
                bulkToast = "${chosen.size}곡을 ${playlist.name}에 추가했습니다"
                bulkPicker = false
                selecting = false
                selected = emptySet()
            },
            onCreate = { bulkPicker = false },
            onDismiss = { bulkPicker = false }
        )
    }

    if (moveOpen && local != null) {
        val others = library.playlists.filter { it.id != local.id }
        ModalBottomSheet(
            onDismissRequest = { moveOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            contentColor = Velo.Text,
            dragHandle = { SheetHandle() }
        ) {
            Box {
                val cover = allTracks.firstOrNull()?.thumbnail
                if (cover != null) {
                    ArtImage(
                        cover,
                        Modifier.matchParentSize().blur(64.dp, edgeTreatment = androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)
                    )
                }
                Box(
                    Modifier
                        .matchParentSize()
                        .background(if (Velo.isDark) Velo.Bg.copy(alpha = 0.84f) else Color.White.copy(alpha = 0.88f))
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp)
                        .padding(top = 12.dp, bottom = 20.dp)
                        .navigationBarsPadding()
                ) {
                    Text("${selected.size}곡을 어디로 옮길까요", style = MaterialTheme.typography.titleLarge, color = Velo.Text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "고른 곡은 지금 재생목록에서 빠지고, 고른 재생목록 끝에 들어갑니다.",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted
                    )
                    Spacer(Modifier.height(10.dp))
                    if (others.isEmpty()) {
                        Text(
                            "다른 재생목록이 없습니다. 먼저 하나 만들어 주세요.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.Muted,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    } else {
                        LazyColumn(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp)) {
                            items(others.distinctBy { it.id }, key = { it.id }) { target ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            val chosen = allTracks.filter { it.id in selected }
                                            vm.library.addTracksToPlaylist(target.id, chosen)
                                            vm.library.removeTracksFromPlaylist(local.id, selected)
                                            selecting = false
                                            selected = emptySet()
                                            moveOpen = false
                                        }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    PlaylistCover(target, Modifier.size(46.dp), corner = 11.dp, iconSize = 16.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            target.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = Velo.Text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${target.tracks.size}곡",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Velo.Muted2
                                        )
                                    }
                                    Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The playlist's own menu, behind the top right key (v2.12.0).
 *
 * The pencil was the only door and it opened the editor: a saved list also needs to say
 * what it is - when it was saved, how long it is, where it came from - without the risk of
 * renaming it by accident.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistMenuSheet(
    onEdit: () -> Unit,
    onInfo: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 24.dp)
                .navigationBarsPadding()
        ) {
            MenuRow(VeloIcons.Edit, "편집", "이름과 커버를 바꿉니다", onEdit)
            Spacer(Modifier.height(6.dp))
            MenuRow(VeloIcons.Info, "세부 정보", "저장 일시, 곡 수, 길이, 출처", onInfo)
        }
    }
}

@Composable
private fun MenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    note: String,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Velo.Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Velo.Text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Text(note, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(15.dp))
    }
}

/**
 * 세부 정보: when this list was saved, when it last changed, how much is in it and where it
 * came from (v2.12.0).
 *
 * A list saved before the app kept a time has none, so the sheet says the month the
 * statistics remember for its songs - "2025년 3월 무렵" - instead of a made-up date.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistInfoSheet(
    playlist: Playlist,
    events: List<com.velomusic.app.data.PlayEvent>,
    onDismiss: () -> Unit
) {
    val savedAt = com.velomusic.app.data.PlaylistStamp.savedAt(playlist)
    val heard = remember(playlist.id, events) {
        com.velomusic.app.data.PlaylistStamp.historyMonth(playlist, events)
    }
    val savedText = when {
        savedAt > 0L -> com.velomusic.app.data.PlaylistStamp.full(savedAt)
        heard > 0L -> com.velomusic.app.data.PlaylistStamp.month(heard) + " 무렵 (통계 기록 기준)"
        else -> "기록 없음"
    }
    val source = when {
        com.velomusic.app.data.PlaylistStamp.isChart(playlist) -> "공개 차트에서 저장"
        playlist.isSynced -> "유튜브 계정 재생목록"
        playlist.sourceId != null -> "가져온 재생목록"
        else -> "내 재생목록"
    }
    val totalSec = playlist.tracks.sumOf { it.durationSec }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 24.dp)
                .navigationBarsPadding()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlaylistCover(playlist, Modifier.size(58.dp), corner = 13.dp, iconSize = 20.dp)
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        playlist.name,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                        color = Velo.Text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        source,
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            InfoLine("저장 일시", savedText)
            InfoLine("마지막 수정", com.velomusic.app.data.PlaylistStamp.full(playlist.updatedAt).ifBlank { "기록 없음" })
            InfoLine("곡", "${playlist.tracks.size}곡 · " + durationText(totalSec))
            if (com.velomusic.app.data.PlaylistStamp.isChart(playlist)) {
                InfoLine("차트", "저장한 뒤에도 차트는 바뀝니다. 차트 화면에서 다시 저장하면 이 목록이 갱신됩니다")
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            modifier = Modifier.width(84.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = Velo.Text,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * The edit sheet of a playlist: the name, then the cover three ways - the four songs' own
 * covers (the default), one of the songs' covers, or a picture from the gallery.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistEditDialog(
    playlist: Playlist,
    onSave: (String, String?) -> Unit,
    onPickFromGallery: (android.net.Uri) -> Unit,
    /** The one place a playlist is deleted, behind a second press. */
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(playlist.name) }
    var cover by remember { mutableStateOf(playlist.cover) }
    var confirmDelete by remember { mutableStateOf(false) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPickFromGallery(uri)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
                .navigationBarsPadding()
        ) {
            Text("재생목록 편집", style = MaterialTheme.typography.titleLarge, color = Velo.Text)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(76.dp)) {
                    if (cover.isNullOrBlank()) {
                        PlaylistCover(playlist, Modifier.fillMaxSize(), corner = 14.dp, iconSize = 22.dp)
                    } else {
                        ArtImage(cover, Modifier.fillMaxSize(), corner = 14.dp)
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CoverChoice("기본 4분할", selected = cover.isNullOrBlank()) { cover = null }
                        CoverChoice("갤러리") {
                            runCatching {
                                gallery.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }.onFailure { }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            val picks = remember(playlist.id, playlist.tracks) {
                playlist.tracks.mapNotNull { it.thumbnail?.takeIf { url -> url.isNotBlank() } }
                    .distinct()
                    .take(12)
            }
            if (picks.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    picks.forEach { url ->
                        Box(
                            Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .then(
                                    if (cover == url) Modifier.border(2.dp, Velo.Accent, RoundedCornerShape(12.dp))
                                    else Modifier
                                )
                                .clickable { cover = url }
                        ) {
                            ArtImage(url, Modifier.fillMaxSize(), corner = 12.dp, iconSize = 18.dp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("이름", style = MaterialTheme.typography.labelMedium, color = Velo.Muted)
            Spacer(Modifier.height(6.dp))
            BasicTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Velo.Text),
                cursorBrush = SolidColor(Velo.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onSave(name, cover) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Velo.Surface2)
                    .padding(14.dp)
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (name.isBlank()) Velo.Surface3 else Velo.Text)
                        .clickable(enabled = name.isNotBlank()) { onSave(name.trim(), cover) }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "저장",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (name.isBlank()) Velo.Muted2 else Velo.Bg
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Velo.Surface2)
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("취소", style = MaterialTheme.typography.labelLarge, color = Velo.Text)
                }
            }
            Spacer(Modifier.height(14.dp))
            // Everything about the playlist is in this one sheet: its name, its cover, and
            // the way to delete it. Deleting asks once more - a playlist is not undone.
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (confirmDelete) Velo.Danger.copy(alpha = 0.12f) else Velo.Surface2)
                    .clickable {
                        if (confirmDelete) onDelete() else confirmDelete = true
                    }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Trash, null, tint = Velo.Danger, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (confirmDelete) "한 번 더 누르면 삭제됩니다" else "재생목록 삭제",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Danger
                    )
                    if (!confirmDelete) {
                        Text(
                            "이 재생목록만 지워지고, 곡과 좋아요는 남습니다",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2
                        )
                    }
                }
                if (confirmDelete) {
                    Text(
                        "취소",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Text,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { confirmDelete = false }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CoverChoice(label: String, selected: Boolean = false, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) Velo.Bg else Velo.Text,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) Velo.Text else Velo.Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp)
    )
}

/** Copies the chosen picture into this app's own storage, so it survives a reboot. */
private fun copyCover(context: android.content.Context, playlistId: String, uri: android.net.Uri): String? {
    return runCatching {
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val target = File(dir, "playlist-$playlistId.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        target.absolutePath
    }.getOrNull()
}

private fun durationText(seconds: Long): String {
    if (seconds <= 0) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return when {
        h > 0 -> "${h}시간 ${m}분"
        m > 0 -> "${m}분"
        else -> "${seconds}초"
    }
}

/**
 * One suggestion under a playlist: the song, its artist, and the one button that puts it on
 * the playlist. The row itself plays the song when tapped, so a suggestion can be judged
 * before it is kept; the + is the only thing that writes.
 */
@Composable
private fun SuggestedRow(
    track: Track,
    ink: androidx.compose.ui.graphics.Color,
    onAdd: () -> Unit,
    onPlay: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.66f else 0.72f))
            .border(0.8.dp, Velo.Line.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(start = 8.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .pressScale(onClick = onPlay, scale = 0.99f)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtImage(track.thumbnail, Modifier.size(44.dp), corner = 10.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                    color = ink,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    listOfNotNull(track.artist.takeIf { it.isNotBlank() }, track.album).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = ink.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Velo.Text)
                .clickable(onClick = onAdd),
            contentAlignment = Alignment.Center
        ) {
            Icon(VeloIcons.Plus, "이 재생목록에 추가", tint = Velo.Bg, modifier = Modifier.size(17.dp))
        }
    }
}

/**
 * The stops of the playlist page's own fade, per theme (v2.6.0).
 *
 * The blurred cover fades into the page's colour over the top 36% of the screen. Four
 * stops left a faint band where one met the next; these seven follow an ease so the picture
 * dissolves instead of stepping, and the dark theme starts a little more veiled so the
 * title stays legible over a bright cover. Pure, so the tests can hold the shape.
 */
internal fun playlistFadeStops(dark: Boolean): List<Pair<Float, Float>> = if (dark) {
    listOf(
        0f to 0.10f,
        0.16f to 0.15f,
        0.32f to 0.29f,
        0.50f to 0.52f,
        0.68f to 0.76f,
        0.84f to 0.93f,
        1f to 0.97f
    )
} else {
    listOf(
        0f to 0.06f,
        0.16f to 0.10f,
        0.32f to 0.22f,
        0.50f to 0.46f,
        0.68f to 0.72f,
        0.84f to 0.90f,
        1f to 0.97f
    )
}

/** Every stop's offset lies between 0 and 1 and neither the offset nor the fade goes back. */
internal fun fadeStopsAreMonotonic(stops: List<Pair<Float, Float>>): Boolean =
    stops.isNotEmpty() &&
        stops.all { (at, alpha) -> at in 0f..1f && alpha in 0f..1f } &&
        stops.zipWithNext().all { (a, b) -> b.first > a.first && b.second >= a.second }
