package com.velomusic.app.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
    onOpenPlaylist: (String) -> Unit = {}
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val player by PlaybackManager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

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
                        // The account's own playlist opens with the session attached, which is
                        // what makes a private or unlisted one play at all. The extractor is
                        // the fallback for every other playlist and for a signed-out app.
                        val id = InnerTube.playlistIdOf(route.url)
                        val signed = if (id.isNotBlank() && YouTubeAuth.isSignedIn()) {
                            val rows = InnerTube.playlistTracks(id)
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
                        signed ?: YouTubeSource.playlist(route.url)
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
        is Route.YtChannel -> route.name
        is Route.YtPlaylist -> route.title.ifBlank { "재생목록" }
        is Route.LocalPlaylist -> local?.name ?: "재생목록"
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
    val subtitle = collection?.subtitle?.ifEmpty { fallbackSubtitle } ?: fallbackSubtitle
    val thumbnail = local?.cover ?: collection?.thumbnail ?: fallbackThumb
    val allTracks = collection?.tracks.orEmpty()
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
    var selected by remember { mutableStateOf(setOf<String>()) }
    var moveOpen by remember { mutableStateOf(false) }
    var addedNotice by remember { mutableStateOf<String?>(null) }
    val tracks = if (query.isBlank()) allTracks else allTracks.filter {
        it.title.contains(query, true) || it.artist.contains(query, true)
    }
    val playingHere = player.playing && player.current != null && allTracks.any { it.id == player.current?.id }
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
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The page's own background starts above the first pixel of the screen: the app's
        // content area is inset under the status bar, and a colour field that began there
        // left the bar showing the plain canvas as a separate strip.
        val pageHeight = maxHeight + bleed
        Box(
            Modifier
                .fillMaxWidth()
                .height(pageHeight)
                .offset(y = -bleed)
        ) {
        // --- one continuous colour field, top to bottom -------------------------
        val deep = if (Velo.isDark) 0.50f else 0.28f
        val fieldTop = lerp(Velo.Bg, palette.top, deep)
        val fieldMid = lerp(Velo.Bg, palette.mid, deep * 0.8f)
        val fieldLow = lerp(Velo.Bg, palette.accent, if (Velo.isDark) 0.12f else 0.20f)
        if (local != null && heroThumbs.isNotEmpty()) {
            // Each of the playlist's covers, enlarged and blurred, sits over a quarter of the
            // screen: four pictures melt into one field of several colours instead of one
            // flat tone. Older devices get the plain scaled pictures without the blur.
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val w = maxWidth
                val h = maxHeight
                heroThumbs.take(4).forEachIndexed { index, url ->
                    AsyncImage(
                        model = url,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(w * 0.92f, h * 0.52f)
                            .graphicsLayer {
                                translationX = if (index % 2 == 0) -w.toPx() * 0.16f else w.toPx() * 0.34f
                                translationY = if (index < 2) -h.toPx() * 0.04f else h.toPx() * 0.34f
                                scaleX = 1.5f
                                scaleY = 1.5f
                                alpha = if (Velo.isDark) 0.30f else 0.42f
                            }
                            .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(110.dp) else Modifier)
                    )
                }
            }
        } else if (thumbnail != null) {
            AsyncImage(
                model = thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.45f
                        scaleY = 1.45f
                        alpha = if (Velo.isDark) 0.42f else 0.55f
                    }
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(96.dp) else Modifier)
            )
        }

        // Several colours, one under the next, from the top of the page to its last row:
        // a gradient built from the covers themselves, not one hue stretched thin.
        val stops = if (coverColors.isNotEmpty()) {
            val n = coverColors.size
            buildList {
                coverColors.forEachIndexed { index, color ->
                    add((index.toFloat() / (n + 1).toFloat() * 0.8f) to lerp(Velo.Bg, color, if (Velo.isDark) 0.36f else 0.24f))
                }
                add(0.92f to lerp(Velo.Bg, palette.accent, if (Velo.isDark) 0.14f else 0.18f))
                add(1f to Velo.Bg.copy(alpha = if (Velo.isDark) 0.86f else 0.40f))
            }.toTypedArray()
        } else {
            arrayOf(
                0f to fieldTop,
                0.35f to fieldMid,
                0.72f to fieldLow,
                1f to lerp(Velo.Bg, palette.accent, 0.08f)
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(*stops)))
        // A light scrim in light mode only, to keep the pastel readable without painting the
        // colour out at the bottom.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        if (Velo.isDark) {
                            listOf(
                                Color.Black.copy(alpha = 0.10f),
                                Color.Black.copy(alpha = 0.16f),
                                Color.Black.copy(alpha = 0.30f)
                            )
                        } else {
                            listOf(
                                Color.White.copy(alpha = 0.10f),
                                Color.White.copy(alpha = 0.24f),
                                Color.White.copy(alpha = 0.30f)
                            )
                        }
                    )
                )
        )

        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = NavStackInset)
        ) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 16.dp, top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.16f else 0.82f))
                                .border(0.8.dp, Velo.Line, CircleShape)
                                .clickable(onClick = onBack),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Back, "뒤로", tint = ink, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        if (local != null && !selecting) {
                            Box(
                                Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.16f else 0.82f))
                                    .border(0.8.dp, Velo.Line, CircleShape)
                                    .clickable { editOpen = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(VeloIcons.Edit, "편집", tint = ink, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(if (local != null) 14.dp else 52.dp))

                    if (local != null) {
                        // The playlist is the page: the colour its own covers make, blurred,
                        // runs behind the header - and the cover sits in the middle of it as one
                        // rounded square with a shallow shadow. Drawn edge to edge it read as a
                        // wallpaper rather than a cover ("커버 이미지를 양쪽에 붙이지 말고
                        // 정사각형으로, 그림자를 얕게").
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            // A square that never touches the sides: 180-208dp wide, and the
                            // room under it for a three-line title and its two lines of text.
                            val cover = (maxWidth.value * 0.54f).coerceIn(180f, 208f).dp
                            val heroH = cover + 190.dp
                            Box(Modifier.fillMaxWidth().height(heroH)) {
                                // The blurred copy: the colour field the square floats on.
                                PlaylistCover(
                                    playlist = local,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = 1.22f
                                            scaleY = 1.22f
                                        }
                                        .then(
                                            if (Build.VERSION.SDK_INT >= 31) {
                                                Modifier.blur(52.dp, edgeTreatment = androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)
                                            } else Modifier
                                        ),
                                    corner = 0.dp,
                                    iconSize = 40.dp
                                )
                                // The cover itself: square, centred, and lifted off the blur by
                                // a shadow shallow enough to stay a shadow.
                                Box(
                                    Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 8.dp)
                                        .size(cover)
                                        .shadow(
                                            elevation = 14.dp,
                                            shape = RoundedCornerShape(20.dp),
                                            clip = false,
                                            ambientColor = Color.Black.copy(alpha = 0.14f),
                                            spotColor = Color.Black.copy(alpha = 0.20f)
                                        )
                                ) {
                                    PlaylistCover(
                                        playlist = local,
                                        modifier = Modifier.fillMaxSize(),
                                        corner = 20.dp,
                                        iconSize = 34.dp
                                    )
                                }
                                // Sharp -> blurred -> the page's colour field, with no seam:
                                // the colour rises through the lower half of the cover.
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                0f to Color.Transparent,
                                                0.30f to Color.Transparent,
                                                0.50f to lerp(Velo.Bg, palette.mid, if (Velo.isDark) 0.34f else 0.24f).copy(alpha = 0.35f),
                                                0.66f to lerp(Velo.Bg, palette.mid, if (Velo.isDark) 0.40f else 0.28f).copy(alpha = 0.86f),
                                                0.80f to lerp(Velo.Bg, palette.accent, if (Velo.isDark) 0.30f else 0.22f).copy(alpha = 0.94f),
                                                1f to Color.Transparent
                                            )
                                        )
                                )
                                // A quiet scrim at the very top keeps the back key readable
                                // over a bright cover.
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(heroH * 0.22f)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color.Black.copy(alpha = 0.34f), Color.Transparent)
                                            )
                                        )
                                )
                                Column(
                                    Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .padding(start = 22.dp, end = 22.dp, bottom = 10.dp)
                                ) {
                                    Text(
                                        if (mix != null) "TODAY'S MIX" else "PLAYLIST",
                                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.4.sp),
                                        fontSize = 10.sp,
                                        color = ink.copy(alpha = 0.62f)
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        title,
                                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 34.sp, letterSpacing = (-1.1).sp),
                                        color = ink,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        listOfNotNull(
                                            if (allTracks.isNotEmpty()) "${allTracks.size}곡" else "비어 있음",
                                            durationText(totalSec).takeIf { it.isNotBlank() }
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ink.copy(alpha = 0.66f)
                                    )
                                }
                            }
                        }
                    } else {
                        Column(Modifier.padding(horizontal = 22.dp)) {
                            Text(
                                title,
                                style = MaterialTheme.typography.displaySmall.copy(fontSize = 34.sp),
                                color = ink,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Bold
                            )
                            if (subtitle.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ink.copy(alpha = 0.70f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                listOfNotNull(
                                    if (allTracks.isNotEmpty()) "${allTracks.size}곡" else null,
                                    durationText(totalSec).takeIf { it.isNotBlank() }
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = ink.copy(alpha = 0.54f)
                            )
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    if (selecting) {
                        // The multi-selection bar: everything that can be done to many songs
                        // at once, in one row above the list.
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.82f else 0.94f))
                                .border(0.8.dp, Velo.Line, RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${selected.size}곡 선택",
                                style = MaterialTheme.typography.titleMedium,
                                color = ink,
                                modifier = Modifier.weight(1f),
                                maxLines = 1
                            )
                            SelectionAction("이동", enabled = selected.isNotEmpty()) { moveOpen = true }
                            SelectionAction("저장", enabled = selected.isNotEmpty()) {
                                val chosen = allTracks.filter { it.id in selected }
                                chosen.forEach { vm.download(it) }
                                selecting = false
                                selected = emptySet()
                                addedNotice = "오프라인 저장을 시작했습니다"
                            }
                            SelectionAction("삭제", danger = true, enabled = selected.isNotEmpty()) {
                                local?.let { vm.library.removeTracksFromPlaylist(it.id, selected) }
                                selecting = false
                                selected = emptySet()
                            }
                            SelectionAction("취소") {
                                selecting = false
                                selected = emptySet()
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    } else {
                        Row(
                            Modifier.padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                Modifier
                                    .height(48.dp)
                                    .clip(CircleShape)
                                    .background(ink)
                                    .clickable {
                                        if (allTracks.isEmpty()) return@clickable
                                        if (playingHere) PlaybackManager.toggle()
                                        else onPlay(allTracks, 0)
                                    }
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (playingHere) VeloIcons.Pause else VeloIcons.Play,
                                    contentDescription = if (playingHere) "일시정지" else "재생",
                                    tint = Velo.Bg,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (playingHere) "일시정지" else "재생",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Velo.Bg
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.16f else 0.82f))
                                    .border(0.8.dp, Velo.Line, CircleShape)
                                    .clickable {
                                        if (allTracks.isNotEmpty()) onPlay(allTracks.shuffled(), 0)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(VeloIcons.Shuffle, "셔플", tint = ink, modifier = Modifier.size(19.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.16f else 0.82f))
                                    .border(0.8.dp, Velo.Line, CircleShape)
                                    .clickable { searchOpen = !searchOpen },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(VeloIcons.Search, "검색", tint = ink, modifier = Modifier.size(19.dp))
                            }
                        }
                    }

                    if (mix != null) {
                        // Keeping the day's mix: its rows become a normal playlist of the
                        // listener's ("오늘의 믹스 (12월 6일)"), which tomorrow's mix does not
                        // replace and the two-week prune does not touch. The same mix is
                        // only kept once; a second press opens the playlist it was kept as.
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier
                                .padding(horizontal = 20.dp)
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
                                .padding(horizontal = 16.dp, vertical = 11.dp),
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
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier
                                .padding(horizontal = 20.dp)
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
                                .padding(horizontal = 16.dp, vertical = 11.dp),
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
                    EmptyBox(VeloIcons.Music, "곡이 없습니다", "다른 콘텐츠를 선택해 보세요.")
                }
                tracks.isEmpty() -> item { ErrorBox("검색 결과가 없습니다") }
                else -> {
                    items(tracks.distinctBy { it.id }, key = { it.id }) { track ->
                        val isCurrent = track.id == player.current?.id
                        val isSelected = track.id in selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isSelected) Velo.Accent.copy(alpha = if (Velo.isDark) 0.22f else 0.14f)
                                    else Velo.Surface.copy(alpha = if (Velo.isDark) 0.72f else 0.78f)
                                )
                                .border(0.8.dp, Velo.Line.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (selecting) {
                                            selected = if (isSelected) selected - track.id else selected + track.id
                                        } else if (isCurrent && !player.playing) {
                                            PlaybackManager.toggle()
                                        } else {
                                            onPlay(allTracks, allTracks.indexOf(track).coerceAtLeast(0))
                                        }
                                    },
                                    onLongClick = {
                                        if (local != null) {
                                            selecting = true
                                            selected = selected + track.id
                                        }
                                    }
                                )
                                .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selecting) {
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
                                Spacer(Modifier.width(10.dp))
                            }
                            Box {
                                ArtImage(track.thumbnail, Modifier.size(48.dp), corner = 11.dp)
                                if (isCurrent) {
                                    NowPlayingOverlay(
                                        player.playing,
                                        corner = 11.dp,
                                        modifier = Modifier.size(48.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 14.5.sp,
                                    color = ink,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    track.artist,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontSize = 12.sp,
                                    color = ink.copy(alpha = 0.55f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!selecting) {
                                IconAction(
                                    VeloIcons.More,
                                    "더보기",
                                    { onTrackMore(track) },
                                    size = 17.dp,
                                    tint = ink.copy(alpha = 0.5f)
                                )
                            }
                        }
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
                                    "${local.name}의 아티스트와 분위기를 따라 골랐습니다 · +로 바로 추가",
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
                            suggestions.forEach { row ->
                                SuggestedRow(
                                    track = row,
                                    ink = ink,
                                    onAdd = {
                                        vm.library.addToPlaylist(local.id, row)
                                        vm.forgetSuggestion(local.id, row)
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
                            items(others, key = { it.id }) { target ->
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

/** One word of the multi-selection bar. */
@Composable
private fun SelectionAction(
    label: String,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = when {
            !enabled -> Velo.Muted2
            danger -> Velo.Danger
            else -> Velo.Text
        },
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 7.dp)
    )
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
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "아래에서 곡의 커버를 골라 대표 이미지로 쓸 수도 있습니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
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
