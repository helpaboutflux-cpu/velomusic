package com.velomusic.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest as CoilImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.ArtistCatalog
import com.velomusic.app.data.ArtistPage
import com.velomusic.app.data.ArtistPhotos
import com.velomusic.app.data.BlockStore
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatTime
import kotlinx.coroutines.launch

/**
 * The artist page, re-cut around the `A+C` hybrid the listener chose (v2.15.16).
 *
 * Light is an editorial white page: the artist's own picture runs full bleed from the top
 * of the screen and fades into the paper, the name sits on that fade, and the one row of
 * keys under it is the whole vocabulary - 재생, 셔플 and a heart that IS the follow (the two
 * used to be separate keys doing the same thing). Dark is the same page on a deep charcoal
 * (`#0D0E12`) stage, so the picture melts into the dark instead of a white sheet.
 *
 * Below: 지금 인기 있는 곡 - a numbered chart whose playing row shows a violet wave instead
 * of its number, each row `제목 / 싱글 · 연도`, its length and ⋮ - then 디스코그래피 as a
 * shelf of releases. The page's older shelves (최신 음악, 플레이리스트, 비슷한 아티스트,
 * 영상, 소식) and every `모든 노래` path stay below them, untouched in what they offer.
 */
@Composable
fun ArtistScreen(
    vm: MainViewModel,
    name: String,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit,
    /** Opens the whole discography on the playlist design page. */
    onOpenAllSongs: (String) -> Unit = {},
    onOpenPlaylist: (String) -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    /** One of the artist's albums, opened as its own track list (v2.7.0). */
    onOpenAlbum: (String, String) -> Unit = { _, _ -> },
    /** A queue that keeps its own order, for the mix. */
    onPlayQueue: (List<Track>, Int, String) -> Unit = { list, index, _ -> onPlay(list, index) },
    /** A public YouTube playlist by someone else, opened as itself (v2.9.0). */
    onOpenYouTubePlaylist: (String, String, String?) -> Unit = { _, _, _ -> },
    /** The magnifier in the page's own bar: a search starting from this artist's name. */
    onSearch: (String) -> Unit = {}
) {
    val state by vm.artist.collectAsStateWithLifecycle()
    // v2.15.33: the page opens at 0ms with whatever is already known; the shelves behind it
    // fill in asynchronously and only a small skeleton hints at what is on its way.
    val artistLoading by vm.artistLoading.collectAsStateWithLifecycle()
    val library by vm.library.state.collectAsStateWithLifecycle()
    val player = rememberNowPlaying()
    val photos by vm.artistPhotos.collectAsStateWithLifecycle()
    val ytLibrary by vm.ytLibrary.collectAsStateWithLifecycle()
    val publicPlaylists by vm.artistPlaylists.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // v2.15.32: a page left over from the previously visited artist is never drawn for this
    // one - it is ignored until loadArtist publishes this artist's own seeded page.
    val rawPage = (state as? UiState.Ready)?.data
    val page = rawPage?.takeIf { it.name.trim().equals(name.trim(), ignoreCase = true) }
    val news by vm.artistNews.collectAsStateWithLifecycle()
    LaunchedEffect(name) {
        vm.clearArtistNews(name)
        vm.loadArtist(name)
    }
    LaunchedEffect(page?.name, page?.channelUrl) {
        page?.let { vm.loadArtistNews(it.name, it.channelUrl, it.songs) }
    }

    val artistName = page?.name ?: name
    // v2.15.32: the hero starts with the face this device already knows for the artist -
    // [ArtistPhotos] holds the channel portrait the home shelf drew on the card just tapped
    // (persisted across launches) - and keeps that channel face ahead of the YouTube Music
    // avatar, so the picture is there on the first frame and no longer swaps from one face
    // to another a second and a half in.
    val knownFace = photos[ArtistPhotos.key(artistName)] ?: photos[ArtistPhotos.key(name)]
    val art = page?.banner ?: knownFace ?: page?.avatar
    val following = library.follows(artistName)
    // v2.15.34 ("아티스트도 여전히 느리게 열려"): every list below used to be filtered and
    // sorted inside the first composition (the whole song list, every playlist's tracks and
    // the similar-artist matcher), so the slide-in waited on the main thread. They start
    // empty on the first frame - hero, name, actions are all there - and are derived on
    // Dispatchers.Default right after. The state is kept across page updates (who the
    // catalogue answers) so the rows never blink out and back.
    var songs by remember(name) { mutableStateOf(emptyList<Track>()) }
    LaunchedEffect(page) {
        songs = withContext(Dispatchers.Default) {
            // One row per song: a catalogue answer can repeat the same recording (a deluxe
            // edition, two stores), and a LazyColumn with two equal keys closes the app on
            // the next frame.
            ArtistCatalog.officialOnly(page?.songs.orEmpty()).distinctBy { it.id }
        }
    }
    val latest = remember(page, songs) {
        page?.latest.orEmpty().takeIf { it.isNotEmpty() }
            ?: ArtistCatalog.latest(songs, 6)
    }
    val popular = remember(songs) { songs.take(5) }
    var playlistsWith by remember(name) { mutableStateOf(emptyList<Playlist>()) }
    LaunchedEffect(library.playlists, artistName) {
        playlistsWith = withContext(Dispatchers.Default) {
            library.playlists.filter { playlist ->
                playlist.tracks.any { com.velomusic.app.net.ArtistNames.matches(artistName, it.artist) }
            }.take(8)
        }
    }
    // The channels this account subscribes to are not "similar artists": they were only
    // there because a watched video's uploader is a channel (v2.9.0).
    val subscribed = remember(ytLibrary) {
        ((ytLibrary as? UiState.Ready)?.data?.subscriptions).orEmpty()
            .map { it.name }
            .filter { it.isNotBlank() }
            .toSet()
    }
    var similar by remember(name) { mutableStateOf(emptyList<ArtistCatalog.ArtistRef>()) }
    LaunchedEffect(page, library, artistName, subscribed, songs) {
        similar = withContext(Dispatchers.Default) {
            ArtistCatalog.similarArtists(
                artist = artistName,
                library = library,
                // v2.15.12: the artist's own songs carry the featured / collaborating names
                // (`릴타치 & 호치키스` -> 호치키스); the listener's own history is never read.
                others = songs + page?.videos.orEmpty(),
                subscribed = subscribed,
                // YouTube Music's own related artists and Deezer's related list (v2.15.12).
                related = page?.related.orEmpty(),
                limit = 8
            )
        }
    }
    val publicWith = publicPlaylists[artistName].orEmpty()
    // The artist's public YouTube Music playlists come first (page.playlists, v2.15.5);
    // other people's public playlists found by search fill in behind them.
    val artistPublic = remember(page, publicWith) {
        (page?.playlists.orEmpty() + publicWith).distinctBy { it.url }
    }
    LaunchedEffect(artistName, songs.firstOrNull()?.id) {
        vm.loadArtistPlaylists(artistName, songs.firstOrNull())
    }
    LaunchedEffect(similar.map { it.name }) {
        vm.warmArtistPhotos(similar.map { it.name })
    }

    var menuOpen by remember { mutableStateOf(false) }
    var infoOpen by remember { mutableStateOf(false) }
    // The follow's own celebration: the number grows with each follow, so the burst starts
    // again even when the previous one is still falling (v2.7.0).
    var celebrations by remember { mutableIntStateOf(0) }
    // Long-press selection on the songs of this page (v2.5.0).
    val selection = remember { SelectionState() }
    var pickerOpen by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    // The page's own paper (v2.15.22): it follows the picture the hero really loaded.
    // v2.15.31: the vivid seed, the bottom-edge colour and the top-band colour are read in
    // ONE guarded pass from the loaded software bitmap ([ArtistSeed.sampleFromDrawable]) and
    // remembered per url in [ArtistSurfaceCache], so a revisited page (or a picture Coil
    // serves from its memory cache) shows its real paper and bar ink on the first frame.
    var sample by remember { mutableStateOf<ArtistSample?>(null) }
    var sampledUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(artistName) {
        sample = null
        sampledUrl = null
    }
    val cachedSample = remember(art) { ArtistSurfaceCache.get(art) }
    val activeSample = if (sampledUrl != null && sampledUrl == art) sample else cachedSample
    val seed = activeSample?.seed
    val edge = activeSample?.edge
    val top = activeSample?.top
    val artistColors = rememberArtistField(seed, Velo.isDark)
    val surface = rememberArtistSurface(edge, Velo.isDark)
    val paper = surface.background
    // The point colour follows the picture's vivid hue (blue on the ILLIT logo); its tone is
    // deep on a light paper and light on a dark one, so the button, the check mark and the
    // accent doses always contrast with the surface under them.
    val darkSurface = ArtistField.isDarkSurface(surface.background)
    val accent = ArtistField.accent(seed, darkSurface)
    val onAccent = ArtistField.onAccent(seed, darkSurface)
    // v2.15.32: while this page is on screen the floating dock's bottom scrim fades into the
    // artist's own paper (not the app's light canvas) - the dark page used to cut to white
    // under the mini bar. The strip behind the status bar shows the same paper (edge-to-edge).
    val scrimOwner = remember { Any() }
    SideEffect { PageBottomScrim.show(scrimOwner, paper) }
    DisposableEffect(scrimOwner) {
        onDispose { PageBottomScrim.hide(scrimOwner) }
    }
    val statusBleed = statusBarBleed()
    // The compact bar takes the artist's name once the big name has scrolled away.
    val compactBar by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 300
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalArtistSurface provides surface,
        LocalSectionSurface provides surface
    ) {
    Box(Modifier.fillMaxSize().background(paper).blockTaps()) {
        // v2.15.32: the status-bar strip above the page wears the page's own paper too (the
        // page's content starts under the consumed status-bar inset; without this the strip
        // stayed the root canvas, a white band on a dark artist page).
        if (statusBleed > 0.dp) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(statusBleed)
                    .offset(y = -statusBleed)
                    .background(paper)
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // v2.15.17: the list also leaves room for the system navigation bar. Below it
            // the "모든 노래" chip and the last song title sat behind the gesture bar.
            contentPadding = PaddingValues(
                bottom = NavStackInset + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            )
        ) {
            // ---- the full-bleed picture, the name and what the page really knows ----------
            item(key = "hero") {
                ArtistHero(
                    name = artistName,
                    art = art,
                    verified = artistVerified(page),
                    meta = artistMetaLine(page),
                    listState = listState,
                    paper = paper,
                    accent = accent,
                    onAccent = onAccent,
                    onSample = { url, colors ->
                        if (url != null && colors != null) {
                            ArtistSurfaceCache.put(url, colors)
                            sampledUrl = url
                            sample = colors
                        }
                    }
                )
            }

            // ---- one row of keys: 재생 · 셔플 · 하트(= 팔로우) ---------------------------
            item(key = "actions") {
                Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPad).padding(top = 16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ArtistFilledButton("재생", VeloIcons.Play, enabled = songs.isNotEmpty(), accent = accent, onAccent = onAccent) {
                            if (songs.isNotEmpty()) onPlay(songs, 0)
                        }
                        ArtistLineButton("셔플", VeloIcons.Shuffle, enabled = songs.size > 1) {
                            if (songs.isNotEmpty()) onPlay(songs.shuffled(), 0)
                        }
                        Spacer(Modifier.weight(1f))
                        // The heart IS the follow (v2.15.16): pressing it fills a heart in the
                        // page's own accent (the picture's hue, v2.15.22) and writes the same
                        // library follow the old 팔로우 key did, so the artist stays in
                        // 보관함·아티스트 and syncs over LK exactly as before.
                        ArtistFollowHeart(following = following, accent = accent) {
                            vm.library.toggleFollow(artistName)
                            if (!following) celebrations++
                        }
                    }
                    if (following) {
                        Spacer(Modifier.height(12.dp))
                        // v2.15.23: the bar wears the page's own accent (the picture's hue, or
                        // the neutral ink) - never the app-wide profile accent (violet).
                        FanDaysBar(days = library.followDays(artistName), accent = accent)
                    }
                }
            }

            // v2.15.33: no full-screen spinner ever holds the page - the name, the known
            // picture and the device's own songs are already on screen; while the network
            // shelves are still arriving, only a small skeleton below them hints at it.
            if (songs.isEmpty() && (artistLoading || state is UiState.Loading)) {
                item(key = "loading-hint") { ArtistLoadingHint() }
            }
            if (state is UiState.Failed && songs.isEmpty()) {
                item(key = "failed") {
                    ErrorBox("아티스트 정보를 불러오지 못했습니다", onRetry = { vm.loadArtist(name, force = true) })
                }
            }

            // ---- 지금 인기 있는 곡: the chart, the playing row a violet wave ---------------
            if (songs.isNotEmpty()) {
                item(key = "popular-head") {
                    SectionBar(
                        "지금 인기 있는 곡",
                        action = "전체보기",
                        onAction = { onOpenAllSongs(artistName) }
                    )
                }
                itemsIndexed(
                    popular,
                    key = { index, track -> "song-" + track.id + "-" + index }
                ) { index, track ->
                    val current = track.id == player.current?.id
                    ArtistPopularRow(
                        rank = index + 1,
                        track = track,
                        current = current,
                        playing = current && player.playing,
                        accent = accent,
                        selected = if (selection.active) selection.holds(track) else null,
                        onClick = {
                            if (selection.active) {
                                selection.toggle(track)
                            } else {
                                // The tapped row's own place in the popular list, never a
                                // lookup that could answer -1 when the page changed.
                                val start = popular.indexOfFirst { it.id == track.id }
                                    .coerceIn(0, (popular.size - 1).coerceAtLeast(0))
                                runCatching {
                                    if (track.id == player.current?.id && !player.playing) PlaybackManager.toggle()
                                    else onPlay(popular, start)
                                }.onFailure { PlaybackManager.setNotice("재생을 시작하지 못했습니다") }
                            }
                        },
                        onLongClick = {
                            if (!selection.active) selection.begin(track)
                            else selection.toggle(track)
                        },
                        onMore = { onTrackMore(track) }
                    )
                }
                // The old "모든 노래 (N)" chip stays, under the five rows it extends: the
                // whole discography is still one tap away here as well as in 전체보기.
                item(key = "popular-all") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScreenPad)
                            .padding(top = 4.dp, bottom = 2.dp)
                    ) {
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .border(1.dp, pageLine(), CircleShape)
                                .clickable { onOpenAllSongs(artistName) }
                                .padding(start = 15.dp, end = 9.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "모든 노래 (" + songs.size + ")",
                                style = MaterialTheme.typography.labelLarge,
                                color = pageInk(),
                                maxLines = 1
                            )
                            Spacer(Modifier.width(2.dp))
                            Icon(VeloIcons.ChevronRight, null, tint = pageMuted(), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // ---- 디스코그래피: the artist's releases as a shelf ----------------------------
            if (page != null && page.albums.isNotEmpty()) {
                item(key = "disco-head") {
                    SectionBar(
                        "디스코그래피",
                        action = "전체보기",
                        onAction = { onOpenAllSongs(artistName) }
                    )
                }
                item(key = "disco-shelf") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        itemsIndexed(
                            page.albums,
                            key = { index, album -> "disco-" + index + "-" + album.id + "-" + album.title }
                        ) { _, album ->
                            Column(
                                Modifier
                                    .width(136.dp)
                                    .pressScale(onClick = { onOpenAlbum(artistName, album.title) })
                            ) {
                                ArtImage(album.thumbnail, Modifier.size(136.dp), corner = 16.dp)
                                Spacer(Modifier.height(9.dp))
                                Text(
                                    album.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 14.sp,
                                    color = pageInk(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (album.subtitle.isNotBlank()) {
                                    Text(
                                        album.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 11.5.sp,
                                        color = pageMuted2(),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ---- 최신 음악: the newest releases, first (v2.1.0) -----------------------------
            if (latest.isNotEmpty()) {
                // A follow's own reward: when the newest row came out in the last month and
                // a half, the shelf says so instead of leaving the listener to spot it.
                val newestAt = latest.maxOfOrNull { it.releasedAt } ?: 0L
                val fresh = newestAt > 0L &&
                    (System.currentTimeMillis() - newestAt) in 0..(45L * 86_400_000L)
                item(key = "latest-head") {
                    SectionBar(
                        "최신 음악",
                        subtitle = if (fresh) {
                            "새 음악 · " + ((System.currentTimeMillis() - newestAt) / 86_400_000L)
                                .coerceAtLeast(0L) + "일 전"
                        } else null
                    )
                }
                item(key = "latest-shelf") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(latest.distinctBy { it.id }, key = { "new-" + it.id }) { track ->
                            Column(
                                Modifier
                                    .width(150.dp)
                                    .pressScale(onClick = {
                                        onPlay(latest, latest.indexOf(track).coerceAtLeast(0))
                                    })
                            ) {
                                Box {
                                    ArtImage(track.thumbnail, Modifier.size(150.dp), corner = 16.dp)
                                    if (track.id == player.current?.id) {
                                        NowPlayingOverlay(
                                            player.playing,
                                            corner = 16.dp,
                                            modifier = Modifier.size(150.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 13.5.sp,
                                    color = pageInk(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOfNotNull(
                                        track.album?.takeIf { it.isNotBlank() } ?: track.artist,
                                        releasedLabel(track.releasedAt)
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = pageMuted2(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // ---- 이 노래가 들어간 플레이리스트 -----------------------------------------
            // The listener's own playlists and the public ones other people made: one
            // section, because both answer the same question - where else does this song
            // live (v2.9.0).
            if (artistPublic.isNotEmpty() || playlistsWith.isNotEmpty()) {
                item(key = "with-head") {
                    SectionBar("이 노래가 들어간 플레이리스트")
                }
                if (artistPublic.isNotEmpty()) {
                    item(key = "with-public-caption") { ShelfCaption("다른 사람이 만든 재생목록", "유튜브 공개 재생목록") }
                    item(key = "with-public-shelf") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = ScreenPad),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(artistPublic, key = { "pub-" + it.url }) { card ->
                                PublicPlaylistCard(card) {
                                    onOpenYouTubePlaylist(card.url, card.title, card.thumbnail)
                                }
                            }
                        }
                    }
                } else if (playlistsWith.isNotEmpty()) {
                    // No public playlist for this artist: the listener's own lists that
                    // hold their songs still answer the section (v2.15.5 fallback).
                    item(key = "with-mine-caption") { ShelfCaption("내 보관함") }
                    item(key = "with-mine-shelf") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = ScreenPad),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(playlistsWith, key = { "pw-" + it.id }) { playlist ->
                                PlaylistWithCard(playlist) { onOpenPlaylist(playlist.id) }
                            }
                        }
                    }
                }
            }

            // ---- 비슷한 아티스트 -----------------------------------------------------
            if (similar.isNotEmpty()) {
                item(key = "similar-head") { SectionBar("비슷한 아티스트") }
                item(key = "similar-shelf") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(similar.distinctBy { it.name }.let { list -> list.mapIndexed { index, ref -> ref to index } }, key = { "sim-" + it.first.name + "-" + it.second }) { entry ->
                            val ref = entry.first
                            val face = photos[ArtistPhotos.key(ref.name)] ?: ref.image
                            Column(
                                Modifier.width(92.dp).clickable { onOpenArtist(ref.name) },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                ArtImage(face, Modifier.size(80.dp), corner = 40.dp, iconSize = 24.dp)
                                Spacer(Modifier.height(7.dp))
                                Text(
                                    ref.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 12.5.sp,
                                    color = pageInk(),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    ref.reason,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = pageMuted2(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            if (page != null && page.videos.isNotEmpty()) {
                item(key = "videos-head") { SectionBar("영상") }
                item(key = "videos-shelf") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(page.videos.distinctBy { it.id }, key = { "v-" + it.id }) { video ->
                            Column(
                                Modifier
                                    .width(210.dp)
                                    .pressScale(onClick = { onTrackMore(video) })
                            ) {
                                Box {
                                    ArtImage(
                                        video.thumbnail,
                                        Modifier.fillMaxWidth().height(118.dp),
                                        corner = 14.dp
                                    )
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(7.dp)
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(Velo.Text.copy(alpha = 0.9f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(VeloIcons.Play, null, tint = Velo.Bg, modifier = Modifier.size(15.dp))
                                    }
                                }
                                Spacer(Modifier.height(7.dp))
                                Text(
                                    video.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 13.sp,
                                    color = pageInk(),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // What the artist is doing now. A section that only exists when there is real
            // news: a concert announcement or an official SNS post the app can vouch for.
            // Nothing else is dressed up as one (v2.1.0).
            if (news.isNotEmpty()) {
                item(key = "news-head") {
                    SectionBar("소식 · 공연")
                }
                item(key = "news-shelf") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(news.withIndex().toList(), key = { "news-" + (it.value.track?.id ?: it.value.title) + "-" + it.index }) { entry ->
                            val item = entry.value
                            ArtistNewsCard(
                                item = item,
                                onOpen = { item.track?.let { track -> onPlay(listOf(track), 0) } },
                                onMore = { item.track?.let(onTrackMore) }
                            )
                        }
                    }
                }
            }

            if (page != null && page.isEmpty) {
                item(key = "empty") {
                    EmptyBox(
                        VeloIcons.Person,
                        "아티스트 정보가 없습니다",
                        "다른 검색어로 찾아보세요."
                    )
                }
            }
        }

        // The page's own bar: back, 아티스트 (the name once scrolled), search, ⋮.
        ArtistTopBar(
            title = artistName,
            compact = compactBar,
            paper = paper,
            top = top,
            onBack = onBack,
            onSearch = { onSearch(artistName) },
            onMore = { menuOpen = true }
        )

        // The bulk bar and its message, over the page.
        SeriesSelectionOverlay(
            selection = selection,
            songs = songs,
            vm = vm,
            onMore = onTrackMore,
            pickerOpen = pickerOpen,
            onPicker = { pickerOpen = it },
            toast = toast,
            onToast = { toast = it }
        )

        // The follow's papers, over the page and under nothing else.
        ConfettiBurst(trigger = celebrations)
    }

    if (menuOpen) {
        ArtistMenuSheet(
            name = artistName,
            page = page,
            blocked = BlockStore.get(context).isArtistBlocked(artistName),
            canMix = songs.isNotEmpty(),
            onBlock = {
                val blocks = BlockStore.get(context)
                if (blocks.isArtistBlocked(artistName)) blocks.unblockArtist(artistName)
                else blocks.blockArtist(artistName)
                vm.applyBlocklist()
                PlaybackManager.setNotice(
                    if (blocks.isArtistBlocked(artistName)) "$artistName 곡은 이제 추천에 나오지 않습니다"
                    else "$artistName 곡을 다시 추천합니다"
                )
                menuOpen = false
            },
            onInfo = {
                menuOpen = false
                infoOpen = true
            },
            onMix = {
                menuOpen = false
                val rows = mixRows(songs, similar.map { it.name }, library.playlists)
                if (rows.isEmpty()) {
                    PlaybackManager.setNotice("믹스를 만들 곡이 아직 없습니다")
                } else {
                    val created = vm.library.createPlaylist("$artistName 믹스", rows.first())
                    vm.library.addTracksToPlaylist(created.id, rows.drop(1))
                    onPlayQueue(rows, 0, "$artistName 믹스")
                    PlaybackManager.setNotice("'$artistName 믹스' ${rows.size}곡을 만들었습니다")
                }
            },
            onDismiss = { menuOpen = false }
        )
    }

    if (infoOpen) {
        ArtistInfoSheet(
            name = artistName,
            page = page,
            onOpenChannel = { url ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            },
            onDismiss = { infoOpen = false }
        )
    }
    }
}

// ---------------------------------------------------------------------------
// v2.15.30 · the page surface (the picture's bottom edge) and its ink
// ---------------------------------------------------------------------------

/** The artist page's surface provided to every composable of the page (v2.15.30). */
val LocalArtistSurface = androidx.compose.runtime.compositionLocalOf<ArtistSurfaceColors?> { null }

@Composable
private fun pageInk(): Color = LocalArtistSurface.current?.ink ?: Velo.Text

@Composable
private fun pageMuted(): Color = LocalArtistSurface.current?.muted ?: Velo.Muted

@Composable
private fun pageMuted2(): Color = LocalArtistSurface.current?.muted2 ?: Velo.Muted2

@Composable
private fun pageLine(): Color = LocalArtistSurface.current?.line ?: Velo.Line

// ---------------------------------------------------------------------------
// v2.15.16 · the A+C hybrid
// ---------------------------------------------------------------------------

/** The artist page's own paper: editorial white in the light theme, deep charcoal on dark. */
private val ArtistPaperLight = Color(0xFFFFFFFF)
private val ArtistPaperDark = Color(0xFF0D0E12)

@Composable
private fun artistPaper(): Color = if (Velo.isDark) ArtistPaperDark else ArtistPaperLight

/**
 * Whether the page may print the official mark beside the name: only when the page carries
 * YouTube's own channel (its address) and a real subscriber count. No channel data, no mark.
 */
internal fun artistVerified(page: ArtistPage?): Boolean =
    page != null && !page.channelUrl.isNullOrBlank() && page.subscribers > 0

/**
 * v2.15.33 — the small skeleton the artist page shows BELOW the already-open page while its
 * network shelves (subscribers, popular songs, albums, related artists) are still arriving.
 * It never blocks the page: the hero, the name and the device's own rows are drawn at 0ms.
 */
@Composable
private fun ArtistLoadingHint() {
    val wash = pageInk().copy(alpha = 0.10f)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPad)
            .padding(top = 22.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("불러오는 중", style = MaterialTheme.typography.titleSmall, color = pageMuted())
        }
        Spacer(Modifier.height(14.dp))
        // Three quiet skeleton rows: a tile and two short lines, no spinner over the page.
        repeat(3) { i ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(wash)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Box(
                        Modifier
                            .fillMaxWidth(if (i == 1) 0.52f else 0.68f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(wash)
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth(0.34f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(wash)
                    )
                }
            }
        }
    }
}

/**
 * The quiet line under the artist's name: `구독자 24.5만명 · 앨범 6장 · 노래 42곡`.
 * Only numbers the page really holds - a missing count simply leaves its slot out.
 */
internal fun artistMetaLine(page: ArtistPage?): String? {
    if (page == null) return null
    return listOfNotNull(
        subscribersText(page.subscribers),
        page.albums.size.takeIf { it > 0 }?.let { "앨범 ${it}장" },
        page.songs.size.takeIf { it > 0 }?.let { "노래 ${it}곡" }
    ).joinToString(" · ").takeIf { it.isNotBlank() }
}

/** The release year of a row, or null when the row was not dated. */
internal fun artistYear(at: Long): String? {
    if (at <= 0L) return null
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = at }
    return cal.get(java.util.Calendar.YEAR).toString()
}

/**
 * The second line of a popular song: `싱글 · 2024` for a single (its album is the song
 * itself, or there is none), or the album's own name with the year - e.g. `Re:Wind · 2023`.
 * Nothing is invented: an undated row prints only its release kind.
 */
internal fun artistTrackSubtitle(track: Track): String {
    val title = track.title.trim()
    val album = track.album?.trim().orEmpty()
    val release = if (album.isBlank() || album.equals(title, ignoreCase = true)) "싱글" else album
    return listOfNotNull(release.takeIf { it.isNotBlank() }, artistYear(track.releasedAt))
        .joinToString(" · ")
}

/**
 * The hero: the artist's picture full bleed from the very top of the screen (v2.15.30: the
 * image runs edge to edge behind the status bar and the app bar keys - y = 0, no paper band
 * over it), melting through an eased multi-stop gradient into the picture's own bottom-edge
 * colour, with the bold name (never underlined), the official mark when there is one and the
 * real counts sitting on the fade.
 */
@Composable
private fun ArtistHero(
    name: String,
    art: String?,
    verified: Boolean,
    meta: String?,
    listState: LazyListState,
    paper: Color,
    accent: Color,
    onAccent: Color,
    /** The loaded picture's url and its three colours (seed, bottom edge, top band) (v2.15.31). */
    onSample: (String?, ArtistSample?) -> Unit = { _, _ -> }
) {
    val bleed = statusBarBleed()
    val photoHeight = 400.dp
    val context = LocalContext.current
    val imageLoader = context.imageLoader
    val scope = rememberCoroutineScope()
    val heroUrl = remember(art) { Thumbs.highRes(art) ?: art }
    // v2.15.17: clipped to the hero's own height. The picture used to be 120dp taller
    // than this box and was translated down by the parallax, so while the page scrolled a
    // slice of it showed between the counts line and the 재생/셔플/♡ row.
    Box(Modifier.fillMaxWidth().height(photoHeight + bleed).clipToBounds()) {
        if (art != null) {
            val request = rememberImageRequest(
                heroUrl,
                crossfadeMs = 140,
                lightweight = false,
                allowHardware = false
            )
            AsyncImage(
                // v2.15.23: the hero is read for its colour, so it is decoded into a software
                // bitmap (allowHardware = false) - a hardware bitmap cannot be read on the CPU.
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                // v2.15.31: the seed, the bottom band and the top band are read together from
                // the loaded software bitmap (sampleFromDrawable unwraps Coil's crossfade
                // wrapper to its real picture layer - the wrapper drew transparent at onSuccess
                // and made the ILLIT page fall back to white: "색을 못불러올때거 있어").
                // If that drawable is still unreadable, the same picture is fetched once more
                // through the loader without the crossfade wrapper (imageLoader.execute) and
                // sampled as a software bitmap.
                onSuccess = { state ->
                    // v2.15.32: the pixel sampling never runs on the frame. The loaded picture
                    // is already on screen (the known channel portrait seeds the hero on the
                    // first frame); its colours are read on Dispatchers.Default and the page
                    // glides onto them in 280ms (rememberArtistSurface). When the drawable is
                    // still unreadable (a crossfade wrapper), the loader is asked once more
                    // off the main thread and that result is sampled the same way.
                    val loaded = state.result.drawable
                    scope.launch {
                        val direct = withContext(Dispatchers.Default) {
                            ArtistSeed.sampleFromDrawable(loaded)
                        }
                        if (direct != null && direct.hasAny) {
                            onSample(art, direct)
                        } else {
                            val again = withContext(Dispatchers.IO) {
                                runCatching {
                                    val req = CoilImageRequest.Builder(context)
                                        .data(heroUrl)
                                        .allowHardware(false)
                                        .build()
                                    (imageLoader.execute(req) as? SuccessResult)?.drawable
                                }.getOrNull()
                            }
                            val fallback = withContext(Dispatchers.Default) {
                                ArtistSeed.sampleFromDrawable(again)
                            }
                            if (fallback != null && fallback.hasAny) onSample(art, fallback)
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(photoHeight + bleed)
                    .offset(y = -bleed)
                    // Parallax on the draw layer only: the picture zooms a little from its
                    // top edge and eases back as the page scrolls away. No overflow height
                    // is needed (the box clips), and this is read in the layer block so
                    // scrolling never recomposes the page (v2.15.16).
                    .graphicsLayer {
                        val off = if (listState.firstVisibleItemIndex == 0) {
                            listState.firstVisibleItemScrollOffset.toFloat()
                        } else 0f
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        val s = 1f + (off / 2600f).coerceAtMost(0.10f)
                        scaleX = s
                        scaleY = s
                        alpha = (1f - off / 1100f).coerceIn(0.30f, 1f)
                    }
            )
        }
        // v2.15.30: the old paper-coloured top scrim was removed - it painted a flat light
        // band over the top of the picture (the listener's 6357 capture: the image started
        // under the app bar). The picture now reaches y = 0 behind the transparent app bar;
        // the bar itself carries only a very light soft veil for legibility.
        // Bottom scrim (v2.15.30): the picture melts into the page colour under the name on
        // an eased multi-stop curve - no edge, no band. The page colour IS the picture's own
        // bottom-band average, so the last rows already are that colour.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color.Transparent,
                        0.36f to Color.Transparent,
                        0.50f to paper.copy(alpha = 0.06f),
                        0.62f to paper.copy(alpha = 0.20f),
                        0.73f to paper.copy(alpha = 0.42f),
                        0.83f to paper.copy(alpha = 0.68f),
                        0.91f to paper.copy(alpha = 0.88f),
                        0.97f to paper.copy(alpha = 0.97f),
                        1.00f to paper
                    )
                )
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = ScreenPad)
                .padding(bottom = 2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name,
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontSize = 34.sp,
                        lineHeight = 40.sp,
                        letterSpacing = (-1.2).sp
                    ),
                    color = pageInk(),
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (verified) {
                    Spacer(Modifier.width(7.dp))
                    ArtistVerifiedBadge(accent = accent, onAccent = onAccent)
                }
            }
            if (meta != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    meta,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                    color = pageMuted(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** The official mark beside the name: the page's own accent disc with its ink check. */
@Composable
private fun ArtistVerifiedBadge(accent: Color, onAccent: Color) {
    Box(
        Modifier.size(19.dp).clip(CircleShape).background(accent),
        contentAlignment = Alignment.Center
    ) {
        Icon(VeloIcons.Check, contentDescription = "공식 아티스트", tint = onAccent, modifier = Modifier.size(11.dp))
    }
}

/**
 * The minimal bar over the hero: back, the small 아티스트 label (the name once the hero has
 * scrolled away), search and ⋮. Line icons only, and each moves once on its own tap.
 */
@Composable
private fun ArtistTopBar(
    title: String,
    compact: Boolean,
    paper: Color,
    /** v2.15.31: the hero's top-band colour; its ink matches it (white on dark, dark on light). */
    top: Color? = null,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onMore: () -> Unit
) {
    val backTap = rememberTapTrigger()
    val searchTap = rememberTapTrigger()
    val moreTap = rememberTapTrigger()
    // The small label fades into the artist's name once the hero has scrolled away.
    val labelAlpha by animateFloatAsState(if (compact) 0f else 1f, tween(160), label = "barLabel")
    val nameAlpha by animateFloatAsState(if (compact) 1f else 0f, tween(200), label = "barName")
    // v2.15.30: the bar floats transparent over the hero picture (the listener: "이미지가 맨
    // 위부터 ... 이미지로 채우고", ← / 🔍 / ⋮ 투명하게 띄우고). No paper band over the image:
    // only a very light, smooth veil for the keys' legibility while the hero is on screen.
    // v2.15.31: the icons and text switch with the TOP band of the picture - white (#F5F5F7)
    // over a dark top (the ILLIT logo, which had black icons on black), dark (#111116) over a
    // bright one (the Taeyeon photo); scrolled (compact) they follow the paper surface ink.
    val solid by animateFloatAsState(if (compact) 1f else 0f, tween(220), label = "barSolid")
    val topInk = ArtistField.barInk(top, pageInk())
    val barInk by animateColorAsState(if (compact) pageInk() else topInk, tween(220), label = "barInk")
    // White ink (a dark top) gets a faint black veil; dark ink a faint white one.
    val veil = if (ArtistField.luminance(barInk) > 0.5f) Color.Black else Color.White
    Box(Modifier.fillMaxWidth()) {
        // The scrolled bar's own paper: fades in only once the hero is gone (solid = 0..1).
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = solid }
                .background(
                    Brush.verticalGradient(
                        0f to paper,
                        0.72f to paper.copy(alpha = 0.94f),
                        1f to paper.copy(alpha = 0.90f)
                    )
                )
        )
        // The faint veil over the picture for the keys: a soft top-down gradient only.
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = (1f - solid).coerceIn(0f, 1f) }
                .background(
                    Brush.verticalGradient(
                        0.00f to veil.copy(alpha = 0.26f),
                        0.45f to veil.copy(alpha = 0.11f),
                        0.80f to veil.copy(alpha = 0.03f),
                        1.00f to Color.Transparent
                    )
                )
        )
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable {
                    backTap.tap()
                    onBack()
                },
                contentAlignment = Alignment.Center
            ) {
                VeloIconGlyph(VeloIcons.Back, barInk, backTap.count, size = 22.dp, contentDescription = "뒤로")
            }
            Box(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(
                    "아티스트",
                    style = MaterialTheme.typography.titleMedium,
                    color = barInk,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer { alpha = labelAlpha }
                )
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = barInk,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { alpha = nameAlpha }
                )
            }
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable {
                    searchTap.tap()
                    onSearch()
                },
                contentAlignment = Alignment.Center
            ) {
                VeloIconGlyph(VeloIcons.Search, barInk, searchTap.count, size = 22.dp, contentDescription = "검색")
            }
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable {
                    moreTap.tap()
                    onMore()
                },
                contentAlignment = Alignment.Center
            ) {
                VeloIconGlyph(VeloIcons.More, barInk, moreTap.count, size = 22.dp, contentDescription = "아티스트 더보기")
            }
        }
    }
}

/** ① 재생: the one solid pill of the row, in the page's own accent (v2.15.22: the picture's hue). */
@Composable
private fun ArtistFilledButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit
) {
    val tap = rememberTapTrigger()
    Row(
        Modifier
            .height(46.dp)
            .clip(CircleShape)
            .background(if (enabled) accent else accent.copy(alpha = 0.38f))
            .clickable(enabled = enabled) {
                tap.tap()
                onClick()
            }
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = onAccent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = onAccent,
            maxLines = 1
        )
    }
}

/** ② 셔플: an outline pill on the page's own paper. */
@Composable
private fun ArtistLineButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .height(46.dp)
            .clip(CircleShape)
            .border(1.dp, if (enabled) pageLine() else pageLine().copy(alpha = 0.5f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 19.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (enabled) pageInk() else pageMuted2(), modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) pageInk() else pageMuted2(),
            maxLines = 1
        )
    }
}

/**
 * ③ The heart - the follow itself (v2.15.16).
 *
 * Off: the outline heart in a hairline circle. On: a filled heart in the page's own accent
 * (the colour picked from the artist's picture, v2.15.22 - no violet), an accent hairline
 * and a whisper of accent behind it. The glyph is the player's own heart - the same
 * [VeloIcons.Heart] / [VeloIcons.HeartOutline] vector the cover's like draws, square 1:1 at
 * 21dp - where the motion icon used to squash it. It toggles `library.toggleFollow`, the
 * same state the old 팔로우 pill wrote and LK syncs.
 */
@Composable
private fun ArtistFollowHeart(following: Boolean, accent: Color, onToggle: () -> Unit) {
    val tint by animateFloatAsState(if (following) 1f else 0f, tween(220), label = "followFill")
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable {
                onToggle()
                scope.launch {
                    scale.snapTo(0.78f)
                    scale.animateTo(1f, spring(dampingRatio = 0.34f, stiffness = 520f))
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.12f * tint))
                .border(1.dp, lerpColor(pageLine(), accent, tint), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (following) VeloIcons.Heart else VeloIcons.HeartOutline,
                contentDescription = if (following) "팔로잉" else "팔로우",
                tint = if (following) accent else pageInk(),
                modifier = Modifier
                    .size(21.dp)
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }
            )
        }
    }
}

private fun lerpColor(from: Color, to: Color, t: Float): Color {
    val p = t.coerceIn(0f, 1f)
    return Color(
        red = from.red + (to.red - from.red) * p,
        green = from.green + (to.green - from.green) * p,
        blue = from.blue + (to.blue - from.blue) * p,
        alpha = from.alpha + (to.alpha - from.alpha) * p
    )
}

/**
 * One row of `지금 인기 있는 곡`.
 *
 * The rank sits at the left; the row that is playing now shows the violet wave instead of
 * its number (it moves only while the player is really playing). Then the cover, the title,
 * the `싱글 · 연도` / album line, the length, and ⋮.
 */
@Composable
private fun ArtistPopularRow(
    rank: Int,
    track: Track,
    current: Boolean,
    playing: Boolean,
    accent: Color,
    selected: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .tapOrLongPress(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 4.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(28.dp), contentAlignment = Alignment.CenterStart) {
            if (current) {
                PlayingBars(color = accent, animate = playing)
            } else {
                Text(
                    rank.toString(),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = pageMuted2()
                )
            }
        }
        Box {
            ArtImage(track.thumbnail, Modifier.size(48.dp), corner = 11.dp)
            if (selected != null) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color.Black.copy(alpha = if (selected) 0.35f else 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(19.dp)
                            .clip(CircleShape)
                            .background(if (selected) Velo.Text else Color.White.copy(alpha = 0.32f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(VeloIcons.Check, "선택됨", tint = Velo.Bg, modifier = Modifier.size(11.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 15.sp,
                color = if (current) accent else pageInk(),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = artistTrackSubtitle(track)
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                    color = pageMuted(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (track.durationSec > 0) {
            Spacer(Modifier.width(8.dp))
            Text(
                formatTime(track.durationSec * 1000L),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.5.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = pageMuted2()
            )
        }
        IconAction(VeloIcons.More, "더보기", onMore, size = 18.dp, tint = pageMuted2())
    }
}

// ---------------------------------------------------------------------------
// The page's smaller parts (v2.1.0 - v2.15.5, kept as they were)
// ---------------------------------------------------------------------------

/**
 * The mix a ⋮ press builds: the artist's own songs, then songs of the artists beside them
 * that this device already holds. No song appears twice, and a new queue starts with the
 * artist themselves. Pure, so the deck can be read without a screen.
 */
internal fun mixRows(
    songs: List<Track>,
    similarArtists: List<String>,
    playlists: List<Playlist>,
    limit: Int = 30
): List<Track> {
    if (songs.isEmpty()) return emptyList()
    val out = ArrayList<Track>(limit)
    val seen = HashSet<String>()
    fun add(row: Track) {
        if (out.size >= limit) return
        val key = com.velomusic.app.net.ArtistNames.songKey(row.title, row.artist)
        if (seen.add(key)) out.add(row)
    }
    songs.forEach { add(it) }
    if (out.size < limit) {
        val names = similarArtists.map { it.lowercase().replace(" ", "") }
        val others = playlists.flatMap { it.tracks }
            .filter { row -> names.any { row.artist.lowercase().replace(" ", "").contains(it) } }
        others.forEach { add(it) }
    }
    return out
}

/** "2026년 3월" or "3월 12일" for the release date of a row. */
internal fun releasedLabel(at: Long): String? {
    if (at <= 0L) return null
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = at }
    val now = java.util.Calendar.getInstance()
    return if (cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)) {
        "${cal.get(java.util.Calendar.MONTH) + 1}월"
    } else {
        "${cal.get(java.util.Calendar.YEAR)}년"
    }
}

/** "구독자 12.4만명" for the line under the artist name. */
private fun subscribersText(count: Long): String? = when {
    count < 0 -> null
    count >= 100_000_000 -> "구독자 ${"%.1f".format(count / 100_000_000.0)}억명"
    count >= 10_000 -> "구독자 ${"%.1f".format(count / 10_000.0)}만명"
    count > 0 -> "구독자 ${count}명"
    else -> null
}

/** A small caption above one shelf inside a section, so two kinds of row stay apart. */
@Composable
private fun ShelfCaption(title: String, note: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = ScreenPad, end = ScreenPad, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = pageMuted(),
            fontWeight = FontWeight.SemiBold
        )
        if (note != null) {
            Spacer(Modifier.width(7.dp))
            Text(
                note,
                style = MaterialTheme.typography.labelSmall,
                color = pageMuted2(),
                maxLines = 1
            )
        }
    }
}

/** A public YouTube playlist made by someone else, with its own cover and count. */
@Composable
private fun PublicPlaylistCard(
    card: com.velomusic.app.data.PlaylistCard,
    onClick: () -> Unit
) {
    Column(Modifier.width(140.dp).clickable(onClick = onClick)) {
        ArtImage(card.thumbnail, Modifier.size(140.dp), corner = 14.dp, iconSize = 26.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            card.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 13.sp,
            color = pageInk(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            when {
                card.streamCount > 0 -> "재생목록 · ${card.streamCount}곡"
                !card.uploader.isNullOrBlank() -> "재생목록 · ${card.uploader}"
                else -> "유튜브 재생목록"
            },
            style = MaterialTheme.typography.labelSmall,
            color = pageMuted2(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PlaylistWithCard(playlist: Playlist, onClick: () -> Unit) {
    Column(Modifier.width(140.dp).clickable(onClick = onClick)) {
        PlaylistCover(
            playlist = playlist,
            modifier = Modifier.size(140.dp),
            corner = 14.dp,
            iconSize = 26.dp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            playlist.name,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 13.sp,
            color = pageInk(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            "${playlist.tracks.size}곡",
            style = MaterialTheme.typography.labelSmall,
            color = pageMuted2(),
            maxLines = 1
        )
    }
}

/** The artist's ⋮ decisions, and the facts about them behind the second row. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtistMenuSheet(
    name: String,
    page: ArtistPage?,
    blocked: Boolean,
    canMix: Boolean,
    onBlock: () -> Unit,
    onInfo: () -> Unit,
    onMix: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
            Text(
                name,
                style = MaterialTheme.typography.titleLarge,
                color = Velo.Text,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "이 아티스트에 대해 할 수 있는 것",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
            Spacer(Modifier.height(10.dp))
            ArtistMenuRow(
                icon = if (blocked) VeloIcons.Check else VeloIcons.Close,
                label = if (blocked) "이 아티스트 추천 다시 받기" else "이 아티스트 추천 안 함",
                detail = if (blocked) "다시 추천과 자동 재생에 나옵니다"
                else "추천·자동 재생·오늘의 믹스에서 빠집니다",
                tint = if (blocked) Velo.Teal else Velo.Text,
                onClick = onBlock
            )
            ArtistMenuRow(
                icon = VeloIcons.Info,
                label = "아티스트 상세 정보",
                detail = null,
                onClick = onInfo
            )
            ArtistMenuRow(
                icon = VeloIcons.Music,
                label = "이 아티스트로 믹스",
                detail = if (canMix) null else "아직 곡을 불러오지 못했습니다",
                enabled = canMix,
                onClick = onMix
            )
        }
    }
}

@Composable
private fun ArtistMenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    detail: String? = null,
    tint: Color = Velo.Text,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (enabled) tint else Velo.Muted2, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) tint else Velo.Muted2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // A line that only described what the row does is gone; what stays is a fact the
            // listener cannot get otherwise (a count, or why the row cannot be used).
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** The facts about an artist the page knows, and the door to their official channel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtistInfoSheet(
    name: String,
    page: ArtistPage?,
    onOpenChannel: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtImage(page?.avatar, Modifier.size(56.dp), corner = 28.dp, iconSize = 18.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleLarge,
                        color = Velo.Text,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        subscribersText(page?.subscribers ?: -1L) ?: "구독자 정보 없음",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            InfoFact("곡", "${page?.songs?.size ?: 0}곡")
            InfoFact("앨범", "${page?.albums?.size ?: 0}개")
            InfoFact("영상", "${page?.videos?.size ?: 0}개")
            InfoFact("최신 음악", page?.latest?.firstOrNull()?.title ?: "정보 없음")
            val channel = page?.channelUrl
            if (!channel.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "유튜브 공식 채널 열기",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Bg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(Velo.Text)
                        .clickable { onOpenChannel(channel) }
                        .padding(vertical = 13.dp),
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "구독자 수와 곡 정보는 유튜브·Apple 음원 카탈로그에서 읽은 값입니다.",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
        }
    }
}

@Composable
private fun InfoFact(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            modifier = Modifier.width(80.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = Velo.Text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/** One line of the artist's news: a label, the picture, the words and where it came from. */
@Composable
private fun ArtistNewsCard(
    item: com.velomusic.app.net.ArtistNewsItem,
    onOpen: () -> Unit,
    onMore: () -> Unit
) {
    Column(
        Modifier
            .width(190.dp)
            .clickable(onClick = onOpen)
    ) {
        Box {
            ArtImage(item.thumbnail, Modifier.fillMaxWidth().height(108.dp), corner = 14.dp)
            Text(
                item.kind,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(7.dp)
                    .clip(CircleShape)
                    .background(Velo.Text.copy(alpha = 0.9f))
                    .clickable(onClick = onMore)
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Icon(VeloIcons.More, "더보기", tint = Velo.Bg, modifier = Modifier.size(12.dp))
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 13.sp,
            color = pageInk(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            item.source,
            style = MaterialTheme.typography.labelSmall,
            color = pageMuted2(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * The selection the artist page's song rows start, and the message a bulk add leaves.
 *
 * Its own composable so the page's scroll body stays untouched: the bar floats at the foot
 * of the page and the picker is a sheet over it (v2.5.0).
 */
@Composable
private fun SeriesSelectionOverlay(
    selection: SelectionState,
    songs: List<Track>,
    vm: MainViewModel,
    onMore: (Track) -> Unit,
    pickerOpen: Boolean,
    onPicker: (Boolean) -> Unit,
    toast: String?,
    onToast: (String?) -> Unit
) {
    val picked = songs.filter { it.id in selection.ids }
    Box(Modifier.fillMaxSize()) {
        SelectionBar(
            count = selection.ids.size,
            onAddToPlaylist = { onPicker(true) },
            onPlayNext = {
                picked.forEach { PlaybackManager.enqueue(it) }
                onToast("${picked.size}곡을 대기열 다음 순서에 추가했습니다")
                selection.clear()
            },
            onLike = {
                picked.forEach { vm.library.toggleFavorite(it) }
                onToast("${picked.size}곡을 좋아요에 담았습니다")
                selection.clear()
            },
            onMore = {
                picked.firstOrNull()?.let(onMore)
                selection.clear()
            },
            onCancel = { selection.clear() },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
        )
        BlurToast(
            text = toast,
            onGone = { onToast(null) },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 18.dp)
                .padding(bottom = if (selection.active) 88.dp else 18.dp)
        )
    }
    if (pickerOpen) {
        val library by vm.library.state.collectAsStateWithLifecycle()
        PlaylistPickerSheet(
            playlists = library.playlists.filter {
                it.id != com.velomusic.app.data.DailyMix.playlistId(com.velomusic.app.data.DailyMix.key())
            },
            onPick = { playlist ->
                vm.library.addTracksToPlaylist(playlist.id, picked)
                onToast("${picked.size}곡을 ${playlist.name}에 추가했습니다")
                onPicker(false)
                selection.clear()
            },
            onCreate = { onPicker(false) },
            onDismiss = { onPicker(false) }
        )
    }
}
