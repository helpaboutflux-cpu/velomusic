package com.velomusic.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.ArtistCatalog
import com.velomusic.app.data.ArtistPhotos
import com.velomusic.app.data.BlockStore
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo

/**
 * An artist, built from the catalogue's songs and albums and YouTube's videos for the
 * name. Its official channel picture fills the whole page as a blurred colour field -
 * from the status bar down to the last row - and the page can be followed, so the artist
 * keeps a home in the listener's library instead of being a search away every time.
 *
 * v2.1.0 re-cut the page around what a listener opens it for: the newest music first, then
 * the five most played, then the playlists that already hold the artist and the artists
 * beside them. `모든 노래` leaves for the playlist design page instead of growing the list
 * in place, and the ⋮ key holds the three decisions about the artist itself.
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
    onOpenYouTubePlaylist: (String, String, String?) -> Unit = { _, _, _ -> }
) {
    val state by vm.artist.collectAsStateWithLifecycle()
    val library by vm.library.state.collectAsStateWithLifecycle()
    val player = rememberNowPlaying()
    val photos by vm.artistPhotos.collectAsStateWithLifecycle()
    val ytLibrary by vm.ytLibrary.collectAsStateWithLifecycle()
    val publicPlaylists by vm.artistPlaylists.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val page = (state as? UiState.Ready)?.data
    val news by vm.artistNews.collectAsStateWithLifecycle()
    LaunchedEffect(name) {
        vm.clearArtistNews(name)
        vm.loadArtist(name)
    }
    LaunchedEffect(page?.name, page?.channelUrl) {
        page?.let { vm.loadArtistNews(it.name, it.channelUrl, it.songs) }
    }

    val artistName = page?.name ?: name
    val art = page?.banner ?: page?.avatar
    val palette = rememberArtworkPalette(art)
    val following = library.follows(artistName)
    // One row per song: a catalogue answer can repeat the same recording (a deluxe edition,
    // two stores), and a LazyColumn with two equal keys closes the app on the next frame.
    val songs = remember(page) {
        ArtistCatalog.officialOnly(page?.songs.orEmpty()).distinctBy { it.id }
    }
    val latest = remember(page, songs) {
        page?.latest.orEmpty().takeIf { it.isNotEmpty() }
            ?: ArtistCatalog.latest(songs, 6)
    }
    val popular = remember(songs) { songs.take(5) }
    val playlistsWith = remember(library.playlists, artistName) {
        library.playlists.filter { playlist ->
            playlist.tracks.any { com.velomusic.app.net.ArtistNames.matches(artistName, it.artist) }
        }.take(8)
    }
    // The channels this account subscribes to are not "similar artists": they were only
    // there because a watched video's uploader is a channel (v2.9.0).
    val subscribed = remember(ytLibrary) {
        ((ytLibrary as? UiState.Ready)?.data?.subscriptions).orEmpty()
            .map { it.name }
            .filter { it.isNotBlank() }
            .toSet()
    }
    val similar = remember(page, library, artistName, subscribed) {
        ArtistCatalog.similarArtists(
            artist = artistName,
            library = library,
            others = page?.videos.orEmpty(),
            subscribed = subscribed,
            // YouTube Music's own related artists lead the shelf (v2.15.5).
            related = page?.related.orEmpty(),
            limit = 8
        )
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
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    Box(Modifier.fillMaxSize().background(Velo.Bg).blockTaps()) {
        // ---- one colour field over the entire page, behind the status bar too --
        val bleed = statusBarBleed()
        BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(maxHeight + bleed)
                .offset(y = -bleed)
        ) {
        val deep = if (Velo.isDark) 0.52f else 0.34f
        val top by animateColorAsState(lerp(Velo.Bg, palette.top, deep), tween(700), label = "artistTop")
        val mid by animateColorAsState(lerp(Velo.Bg, palette.mid, deep * 0.82f), tween(700), label = "artistMid")
        val low by animateColorAsState(lerp(Velo.Bg, palette.accent, deep * 0.55f), tween(700), label = "artistLow")
        // VeloMusic Lite: no blurred artwork backdrop - the static gradient above stands alone.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to top,
                        0.32f to mid,
                        0.66f to low,
                        1f to lerp(Velo.Bg, palette.accent, if (Velo.isDark) 0.10f else 0.18f)
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (Velo.isDark) 0f else 0.08f),
                            Color.Transparent,
                            Color.White.copy(alpha = if (Velo.isDark) 0f else 0.14f)
                        )
                    )
                )
        )

        }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = NavStackInset)
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp, end = ScreenPad, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconAction(VeloIcons.Back, "뒤로", onBack, size = 22.dp)
                    Spacer(Modifier.weight(1f))
                    // The page's own ⋮: what this artist means to the listener, and the
                    // mix that starts from them (v2.1.0).
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.18f else 0.72f))
                            .border(0.8.dp, Velo.Line, CircleShape)
                            .clickable { menuOpen = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(VeloIcons.More, "아티스트 더보기", tint = Velo.Text, modifier = Modifier.size(18.dp))
                    }
                }
            }

            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ArtImage(page?.avatar, Modifier.size(132.dp), corner = 66.dp, iconSize = 42.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        artistName,
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 34.sp, letterSpacing = (-1f).sp),
                        color = Velo.Text,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (page != null) {
                        Text(
                            listOfNotNull(
                                subscribersText(page.subscribers),
                                page.songs.size.takeIf { it > 0 }?.let { "곡 $it" },
                                page.albums.size.takeIf { it > 0 }?.let { "앨범 $it" },
                                page.videos.size.takeIf { it > 0 }?.let { "영상 $it" }
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.Muted
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtistButton(if (following) "팔로잉" else "팔로우", filled = !following, enabled = true) {
                            vm.library.toggleFollow(artistName)
                            if (!following) celebrations++
                        }
                        ArtistButton("재생", filled = true, enabled = songs.isNotEmpty()) {
                            if (songs.isNotEmpty()) onPlay(songs, 0)
                        }
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.18f else 0.82f))
                                .border(0.8.dp, Velo.Line, CircleShape)
                                .clickable(enabled = songs.size > 1) {
                                    if (songs.isNotEmpty()) onPlay(songs.shuffled(), 0)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Shuffle, "셔플", tint = Velo.Text, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (following) {
                        Spacer(Modifier.height(12.dp))
                        FanDaysBar(days = library.followDays(artistName))
                    }
                }
            }

            when (state) {
                is UiState.Loading -> item { LoadingBox() }
                is UiState.Failed -> item {
                    ErrorBox("아티스트 정보를 불러오지 못했습니다", onRetry = { vm.loadArtist(name, force = true) })
                }
                else -> Unit
            }

            // ---- ① 최신 음악: the newest releases, first (v2.1.0) ----------
            if (latest.isNotEmpty()) {
                // A follow's own reward: when the newest row came out in the last month and
                // a half, the shelf says so instead of leaving the listener to spot it.
                val newestAt = latest.maxOfOrNull { it.releasedAt } ?: 0L
                val fresh = newestAt > 0L &&
                    (System.currentTimeMillis() - newestAt) in 0..(45L * 86_400_000L)
                item {
                    SectionBar(
                        "최신 음악",
                        subtitle = if (fresh) {
                            "새 음악 · " + ((System.currentTimeMillis() - newestAt) / 86_400_000L)
                                .coerceAtLeast(0L) + "일 전"
                        } else null
                    )
                }
                item {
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
                                    color = Velo.Text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOfNotNull(
                                        track.album?.takeIf { it.isNotBlank() } ?: track.artist,
                                        releasedLabel(track.releasedAt)
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Velo.Muted2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // ---- ② 인기 곡: five at most; the rest is one page away ---------
            if (songs.isNotEmpty()) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScreenPad, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "인기 곡",
                                style = MaterialTheme.typography.titleLarge,
                                color = Velo.Text,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "가장 많이 들은 다섯 곡",
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted2
                            )
                        }
                        // The five songs play as their own queue, in order or shuffled, so
                        // the two keys do exactly what they say (v2.7.0). The shuffle used
                        // to reorder the whole discography and start at its first row, which
                        // played a song the listener had not picked.
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.18f else 0.8f))
                                .clickable(enabled = popular.isNotEmpty()) {
                                    if (popular.isNotEmpty()) onPlay(popular, 0)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Play, "인기 곡 재생", tint = Velo.Text, modifier = Modifier.size(14.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.18f else 0.8f))
                                .clickable(enabled = popular.size > 1) {
                                    if (popular.size > 1) onPlay(popular.shuffled(), 0)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Shuffle, "인기 곡 셔플", tint = Velo.Text, modifier = Modifier.size(14.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "모든 노래 (${songs.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Text.copy(alpha = 0.78f),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.18f else 0.8f))
                                .clickable { onOpenAllSongs(artistName) }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        )
                    }
                }
                items(popular.withIndex().toList(), key = { "song-" + it.value.id + "-" + it.index }) { entry ->
                    val index = entry.index
                    val track = entry.value
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.14f else 0.52f))
                            // A scroll past the row is not a tap on it (v2.15.5).
                            .tapOrLongPress(
                                onClick = {
                                    if (selection.active) {
                                        selection.toggle(track)
                                    } else {
                                        // The tapped row's own place in the discography,
                                        // never a lookup that could answer -1 when the
                                        // page changed under the finger.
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
                                }
                            )
                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            ArtImage(track.thumbnail, Modifier.size(46.dp), corner = 10.dp)
                            if (selection.active) {
                                Box(
                                    Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.Black.copy(alpha = if (selection.holds(track)) 0.35f else 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        Modifier
                                            .size(19.dp)
                                            .clip(CircleShape)
                                            .background(if (selection.holds(track)) Velo.Text else Color.White.copy(alpha = 0.32f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selection.holds(track)) {
                                            Icon(VeloIcons.Check, "선택됨", tint = Velo.Bg, modifier = Modifier.size(11.dp))
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = Velo.Text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                listOfNotNull(
                                    track.album ?: track.artist,
                                    releasedLabel(track.releasedAt)
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Velo.Muted2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            Modifier.size(38.dp).clip(CircleShape).clickable { onTrackMore(track) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.More, "더보기", tint = Velo.Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // ---- ③ 이 노래가 들어간 플레이리스트 -----------------------------
            // The listener's own playlists and the public ones other people made: one
            // section, because both answer the same question - where else does this song
            // live (v2.9.0).
            if (artistPublic.isNotEmpty() || playlistsWith.isNotEmpty()) {
                item {
                    SectionBar("이 노래가 들어간 플레이리스트")
                }
                if (artistPublic.isNotEmpty()) {
                    item { ShelfCaption("다른 사람이 만든 재생목록", "유튜브 공개 재생목록") }
                    item {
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
                    item { ShelfCaption("내 보관함") }
                    item {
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

            if (page != null && page.albums.isNotEmpty()) {
                item { SectionBar("앨범") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(page.albums, key = { "al-" + it.id }) { album ->
                            Column(
                                Modifier
                                    .width(142.dp)
                                    .pressScale(onClick = { onOpenAlbum(artistName, album.title) })
                            ) {
                                ArtImage(album.thumbnail, Modifier.size(142.dp), corner = 14.dp)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    album.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 13.sp,
                                    color = Velo.Text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    album.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Velo.Muted2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // ---- ④ 비슷한 아티스트 ------------------------------------------
            if (similar.isNotEmpty()) {
                item { SectionBar("비슷한 아티스트") }
                item {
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
                                    color = Velo.Text,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    ref.reason,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = Velo.Muted2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            if (page != null && page.videos.isNotEmpty()) {
                item { SectionBar("영상") }
                item {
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
                                    color = Velo.Text,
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
                item {
                    SectionBar("소식 · 공연")
                }
                item {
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
                item {
                    EmptyBox(
                        VeloIcons.Person,
                        "아티스트 정보가 없습니다",
                        "다른 검색어로 찾아보세요."
                    )
                }
            }
        }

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

@Composable
private fun ArtistButton(label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = when {
            !enabled -> Velo.Muted2
            filled -> Velo.Bg
            else -> Velo.Text
        },
        modifier = Modifier
            .clip(CircleShape)
            .background(if (filled && enabled) Velo.Text else Color.Transparent)
            .then(
                if (!filled) Modifier.background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.2f else 0.8f)) else Modifier
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp)
    )
}

/** One of the listener's playlists that already holds this artist. */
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
            color = Velo.Muted,
            fontWeight = FontWeight.SemiBold
        )
        if (note != null) {
            Spacer(Modifier.width(7.dp))
            Text(
                note,
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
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
            color = Velo.Text,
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
            color = Velo.Muted2,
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
            color = Velo.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            "${playlist.tracks.size}곡",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            maxLines = 1
        )
    }
}

/** The artist's ⋮ decisions, and the facts about them behind the second row. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtistMenuSheet(
    name: String,
    page: com.velomusic.app.data.ArtistPage?,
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
    page: com.velomusic.app.data.ArtistPage?,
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
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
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
            color = Velo.Text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            item.source,
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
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


/** A static follow-days bar (VeloMusic Lite: the confetti burst was removed). */
@Composable
fun FanDaysBar(days: Int, modifier: Modifier = Modifier) {
    val inHundred = if (days <= 0) 0 else if (days % 100 == 0) 100 else days % 100
    val progress = (inHundred / 100f).coerceIn(0.04f, 1f)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPad)
            .clip(RoundedCornerShape(18.dp))
            .background(Velo.Surface.copy(alpha = 0.72f))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            followDaysLabel(days),
            style = MaterialTheme.typography.labelLarge,
            color = Velo.Text,
            maxLines = 1
        )
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .weight(1f)
                .height(4.dp)
                .clip(CircleShape)
                .background(Velo.wash(0.10f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Velo.Accent)
            )
        }
    }
}
