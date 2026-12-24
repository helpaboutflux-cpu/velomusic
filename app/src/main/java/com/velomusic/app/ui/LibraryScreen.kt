package com.velomusic.app.ui

import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.LibraryOrder
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.libraryStartView
import com.velomusic.app.data.PlaylistCard
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatDuration

/**
 * The three shelves of the library. The old five-way split (playlists / liked / history and
 * a separate YouTube block) is folded into these: everything the listener saved, the music
 * alone, and YouTube alone. `전체` shows each collection once, `음악` only songs, `유튜브`
 * only videos, Shorts and the account's own lists - including 나중에 볼 동영상.
 */
private enum class LibraryView(val label: String) {
    All("전체"),
    Music("음악"),
    YouTube("유튜브")
}

@Composable
fun LibraryScreen(
    vm: MainViewModel,
    /** Bumped each time the library tab is entered, so the opening shelf can be applied. */
    visit: Int = 0,
    onOpenPlaylist: (String) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenYouTubePlaylist: (String) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onPlayVideo: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenStats: () -> Unit = {},
    onOpenRecap: () -> Unit = {},
    /** The same menu, opened from a history row: it carries "기록에서 삭제". */
    onTrackMoreInHistory: (Track) -> Unit = onTrackMore,
    /** Opens the page that holds every playlist and the key that makes a new one. */
    onOpenAllPlaylists: () -> Unit = onCreatePlaylist,
    /**
     * Opens the whole liked list or the whole history, filtered the way its shelf is:
     * kind is "liked" or "history", media is "all", "music" or "video".
     */
    onOpenSaved: (String, String) -> Unit = { _, _ -> },
    /** The music files already on this phone (v2.3.0). */
    onOpenLocalFiles: () -> Unit = {},
    /** An album kept in 보관함, opened from its shelf (v2.15.0). */
    onOpenAlbum: (String, String) -> Unit = { _, _ -> }
) {
    // Only the front page follows the library (v2.14.5): a shelf kept behind another tab
    // kept redrawing for every listen the player counted.
    val library = rememberLibraryWhileActive()
    val localAudio by vm.localAudio.collectAsStateWithLifecycle()
    val player = rememberNowPlaying()
    val account by vm.ytLibrary.collectAsStateWithLifecycle()
    val accountPlaylists = (account as? UiState.Ready)?.data?.playlists.orEmpty()
    val importingId by vm.importingId.collectAsStateWithLifecycle()
    val syncing by vm.ytSync.collectAsStateWithLifecycle()
    val notice by vm.libraryNotice.collectAsStateWithLifecycle()
    val signedIn by YouTubeAuth.signedIn.collectAsStateWithLifecycle()
    // The shelf the listener was on survives a playlist page: the library leaves the
    // composition while a detail page is open, so a plain `remember` dropped the choice and
    // every back returned to 전체 (v2.0.0). Saved state also keeps the scroll position.
    //
    // The opening shelf itself is a setting (v2.2.0): 마지막 탭 유지 keeps the shelf that
    // was saved here last, while 음악·전체 always start there.
    val libraryContext = LocalContext.current
    val settings = remember { SettingsStore.get(libraryContext) }
    val startMode by settings.libraryStart.collectAsStateWithLifecycle()
    var view by rememberSaveable(visit) {
        mutableStateOf(
            LibraryView.entries.firstOrNull {
                it.name == libraryStartView(startMode, settings.lastLibraryView)
            } ?: LibraryView.All
        )
    }
    androidx.compose.runtime.LaunchedEffect(view) { settings.lastLibraryView = view.name }
    var downloadsOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var allPlaylists by rememberSaveable { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    val q = query.trim()

    fun matches(track: Track): Boolean = LibraryOrder.matches(track, q)

    val favorites = LibraryOrder.searchTracks(library.favorites, q)
    val musicFavorites = favorites.filter { it.kind == TrackKind.MUSIC }
    val videoFavorites = favorites.filter { it.kind != TrackKind.MUSIC }
    // The history keeps videos too: the YouTube shelf shows what was watched, the music
    // shelf what was heard.
    val recentAll = LibraryOrder.searchTracks(library.recent, q)
    val recentMusic = recentAll.filter { it.kind == TrackKind.MUSIC }
    val recentVideos = recentAll.filter { it.kind != TrackKind.MUSIC }
    val downloads = library.downloads.filter { matches(it.track) }
    // The day's own mix is a generated playlist: it lives at the top of the home screen and
    // in its own row of the playlist screen, not among the lists the listener made.
    //
    // Newest first, and every list the listener saved is here (v2.9.3): a chart, a curation
    // page or a search result saved into the library is a playlist of their own, not a
    // YouTube mirror, so it sits on top of this shelf the moment it is saved instead of
    // being filed under 유튜브 where the search could not find it either.
    val playlists = LibraryOrder.search(library.playlists, q)
    // 나중에 볼 동영상 is one playlist of the account that the library keeps in step with;
    // it is always listed first on the YouTube shelf.
    val watchLater = LibraryOrder.watchLater(library.playlists)
    val youtubeLists = LibraryOrder.mirrored(library.playlists)
    val musicLists = playlists
    val currentId = player.current?.id

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    // Back from the offline shelf closes the shelf, not the app. Until v2.4.0 the system's
    // back key fell straight through to the activity, so opening 오프라인 저장 and pressing
    // back closed VeloMusic.
    // Only the page in front answers back (v2.14.2): the library keeps its offline shelf
    // and its selection now while another tab is open, and neither may take the gesture.
    val libraryActive = LocalTabActive.current
    androidx.activity.compose.BackHandler(enabled = libraryActive && (downloadsOpen || selecting || allPlaylists)) {
        when {
            downloadsOpen -> downloadsOpen = false
            selecting -> { selecting = false; selectedIds = emptySet() }
            else -> allPlaylists = false
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth.value
        val pad = MagazineSpec.pad(width)
        val columns = MagazineSpec.playlistColumns(width)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = MagazineListInset)
        ) {
            item {
                // The gear that used to sit here is gone: the 나 tab's own 설정 key is the
                // one door to the settings (v2.1.0).
                MagazineTitle(title = "보관함")
            }

            item {
                CapsuleFilter(
                    options = LibraryView.entries.map { it.label },
                    selected = if (downloadsOpen) "" else view.label,
                    onSelect = { label ->
                        downloadsOpen = false
                        selecting = false
                        selectedIds = emptySet()
                        view = LibraryView.entries.firstOrNull { it.label == label } ?: view
                    }
                )
            }

            if (notice != null) {
                item {
                    Box(Modifier.padding(horizontal = pad.dp, vertical = 6.dp)) {
                        NoticeBar(notice.orEmpty()) { vm.dismissLibraryNotice() }
                    }
                }
            }

            if (!downloadsOpen) {
                item {
                    Box(Modifier.padding(horizontal = pad.dp, vertical = 4.dp)) {
                        LocalFilesRow(
                            count = (localAudio as? com.velomusic.app.data.LocalAudioState.Ready)
                                ?.tracks?.size,
                            onClick = onOpenLocalFiles
                        )
                    }
                }
            }

            item {
                SearchPill(
                    value = query,
                    placeholder = "보관함 검색",
                    onValueChange = { query = it },
                    onSubmit = {},
                    modifier = Modifier.padding(horizontal = pad.dp, vertical = 8.dp),
                    trailing = {
                        if (query.isNotEmpty()) {
                            IconAction(VeloIcons.Close, "지우기", { query = "" }, size = 16.dp, tint = Velo.Muted)
                        }
                    }
                )
            }

            if (downloadsOpen) {
                item {
                    SectionBar(
                        "오프라인 저장",
                        subtitle = "${downloads.count { it.status == "done" }}곡 저장됨",
                        action = "닫기",
                        onAction = { downloadsOpen = false }
                    )
                }
                downloadList(
                    downloads = downloads,
                    currentId = currentId,
                    playing = player.playing,
                    onPlay = { queue, index -> onPlay(queue, index) },
                    onRemove = { vm.removeDownload(it) }
                )
            } else when (view) {
                // Every shelf opens the same way: this device's own playlists first, then the
                // songs that were liked, then what was heard last. The two lists are five
                // rows long here; the whole list is one "모두 보기" away.
                LibraryView.All -> {
                    playlistGrid(
                        title = "내 재생목록",
                        playlists = playlists,
                        columns = columns,
                        pad = pad,
                        all = allPlaylists,
                        selecting = selecting,
                        selectedIds = selectedIds,
                        onToggleAll = { allPlaylists = !allPlaylists },
                        onCreatePlaylist = onCreatePlaylist,
                        onOpenAllPlaylists = onOpenAllPlaylists,
                        onOpenPlaylist = onOpenPlaylist,
                        onSelect = { id, on ->
                            if (on) {
                                selecting = true
                                selectedIds = selectedIds + id
                            } else {
                                selectedIds = selectedIds - id
                            }
                        },
                        onSelection = { selecting = it; if (!it) selectedIds = emptySet() },
                        onDeleteSelected = { ids ->
                            ids.forEach { vm.library.deletePlaylist(it) }
                            selecting = false
                            selectedIds = emptySet()
                        },
                        onDownloadSelected = { ids ->
                            playlists.filter { it.id in ids }.forEach { p -> p.tracks.forEach { vm.download(it) } }
                            selecting = false
                            selectedIds = emptySet()
                        },
                        onOpenDownloads = { downloadsOpen = true },
                        downloadCount = library.downloads.count { it.status == "done" }
                    )
                    likedSection(
                        title = "좋아요",
                        subtitle = "${favorites.size}곡",
                        tracks = favorites,
                        pad = pad,
                        currentId = currentId,
                        playing = player.playing,
                        preview = 5,
                        onPlay = onPlay,
                        onMore = onTrackMore,
                        onOpen = { onOpenSaved("liked", "all") }
                    )
                    historySection(
                        title = "최근 기록",
                        subtitle = "${recentAll.size}건",
                        tracks = recentAll,
                        pad = pad,
                        currentId = currentId,
                        playing = player.playing,
                        preview = 5,
                        onPlay = onPlay,
                        onPlayVideo = onPlayVideo,
                        onMore = onTrackMoreInHistory,
                        onRemove = { vm.library.removeHistory(it) },
                        onOpen = { onOpenSaved("history", "all") }
                    )
                    albumShelf(
                        albums = library.albums,
                        pad = pad,
                        onOpen = { onOpenAlbum(it.artist, it.title) },
                        onRemove = { vm.library.removeAlbum(it.id) }
                    )
                }

                LibraryView.Music -> {
                    playlistGrid(
                        title = "내 재생목록",
                        playlists = musicLists,
                        columns = columns,
                        pad = pad,
                        all = allPlaylists,
                        selecting = selecting,
                        selectedIds = selectedIds,
                        onToggleAll = { allPlaylists = !allPlaylists },
                        onCreatePlaylist = onCreatePlaylist,
                        onOpenAllPlaylists = onOpenAllPlaylists,
                        onOpenPlaylist = onOpenPlaylist,
                        onSelect = { id, on ->
                            if (on) {
                                selecting = true
                                selectedIds = selectedIds + id
                            } else {
                                selectedIds = selectedIds - id
                            }
                        },
                        onSelection = { selecting = it; if (!it) selectedIds = emptySet() },
                        onDeleteSelected = { ids ->
                            ids.forEach { vm.library.deletePlaylist(it) }
                            selecting = false
                            selectedIds = emptySet()
                        },
                        onDownloadSelected = { ids ->
                            playlists.filter { it.id in ids }.forEach { p -> p.tracks.forEach { vm.download(it) } }
                            selecting = false
                            selectedIds = emptySet()
                        },
                        onOpenDownloads = { downloadsOpen = true },
                        downloadCount = library.downloads.count { it.status == "done" }
                    )
                    likedSection(
                        title = "좋아요한 음악",
                        subtitle = "${musicFavorites.size}곡",
                        tracks = musicFavorites,
                        pad = pad,
                        currentId = currentId,
                        playing = player.playing,
                        preview = 5,
                        onPlay = onPlay,
                        onMore = onTrackMore,
                        onOpen = { onOpenSaved("liked", "music") }
                    )
                    if (musicFavorites.isEmpty()) {
                        item {
                            EmptyBox(
                                icon = VeloIcons.HeartOutline,
                                title = "좋아요한 음악이 없어요",
                                body = "플레이어에서 하트를 누르면 여기에 모입니다."
                            )
                        }
                    }
                    historySection(
                        title = "최근 들은 음악",
                        subtitle = "${recentMusic.size}곡",
                        tracks = recentMusic,
                        pad = pad,
                        currentId = currentId,
                        playing = player.playing,
                        preview = 5,
                        onPlay = onPlay,
                        onPlayVideo = onPlayVideo,
                        onMore = onTrackMoreInHistory,
                        onRemove = { vm.library.removeHistory(it) },
                        onOpen = { onOpenSaved("history", "music") }
                    )
                    albumShelf(
                        albums = library.albums,
                        pad = pad,
                        onOpen = { onOpenAlbum(it.artist, it.title) },
                        onRemove = { vm.library.removeAlbum(it.id) }
                    )
                }

                LibraryView.YouTube -> {
                    playlistGrid(
                        title = "내 재생목록",
                        playlists = youtubeLists,
                        columns = columns,
                        pad = pad,
                        all = allPlaylists,
                        selecting = selecting,
                        selectedIds = selectedIds,
                        onToggleAll = { allPlaylists = !allPlaylists },
                        onCreatePlaylist = onCreatePlaylist,
                        onOpenAllPlaylists = onOpenAllPlaylists,
                        onOpenPlaylist = onOpenPlaylist,
                        onSelect = { id, on ->
                            if (on) {
                                selecting = true
                                selectedIds = selectedIds + id
                            } else {
                                selectedIds = selectedIds - id
                            }
                        },
                        onSelection = { selecting = it; if (!it) selectedIds = emptySet() },
                        onDeleteSelected = { ids ->
                            ids.forEach { vm.library.deletePlaylist(it) }
                            selecting = false
                            selectedIds = emptySet()
                        },
                        onDownloadSelected = { ids ->
                            playlists.filter { it.id in ids }.forEach { p -> p.tracks.forEach { vm.download(it) } }
                            selecting = false
                            selectedIds = emptySet()
                        },
                        onOpenDownloads = { downloadsOpen = true },
                        downloadCount = library.downloads.count { it.status == "done" }
                    )
                    likedSection(
                        title = "좋아요한 동영상",
                        subtitle = "${videoFavorites.size}개",
                        tracks = videoFavorites,
                        pad = pad,
                        currentId = currentId,
                        playing = player.playing,
                        preview = 5,
                        onPlay = onPlay,
                        onMore = onTrackMore,
                        onOpen = { onOpenSaved("liked", "video") },
                        video = true,
                        onPlayVideo = onPlayVideo
                    )
                    if (videoFavorites.isEmpty()) {
                        item {
                            EmptyBox(
                                icon = VeloIcons.YouTube,
                                title = "좋아요한 동영상이 없어요",
                                body = "동영상에서 하트를 누르면 여기에 모입니다."
                            )
                        }
                    }
                    historySection(
                        title = "최근 본 동영상",
                        subtitle = "${recentVideos.size}개",
                        tracks = recentVideos,
                        pad = pad,
                        currentId = currentId,
                        playing = player.playing,
                        preview = 5,
                        onPlay = onPlay,
                        onPlayVideo = onPlayVideo,
                        onMore = onTrackMoreInHistory,
                        onRemove = { vm.library.removeHistory(it) },
                        video = true,
                        onOpen = { onOpenSaved("history", "video") }
                    )
                }
            }

            item { Spacer(Modifier.height(10.dp)) }
        }
    }
}

private const val WATCH_LATER_ID = LibraryOrder.WATCH_LATER_SOURCE

/**
 * The door to the device's own music files, on the library itself.
 *
 * The count only appears once the page has read them: a number made up before a permission
 * was even answered would be a lie the listener could check in one tap.
 */
@Composable
private fun LocalFilesRow(count: Int?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .magazineCard(radius = 18.dp)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(Velo.Surface2),
            contentAlignment = Alignment.Center
        ) {
            Icon(VeloIcons.Music, null, tint = Velo.Text, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "로컬 파일",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1
            )
            Text(
                if (count == null) "이 기기에 저장된 음악" else "이 기기의 음악 ${count}곡",
                style = MaterialTheme.typography.labelMedium,
                fontSize = 12.sp,
                color = Velo.Muted2,
                maxLines = 1
            )
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(16.dp))
    }
}

// ---------------------------------------------------------------------------
// Sections
// ---------------------------------------------------------------------------

/**
 * One collection inside a shelf: a header card (cover, play, shuffle) and its rows. The
 * history passes [onRemove] so each line can be dropped on its own.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.likedSection(
    title: String,
    subtitle: String,
    tracks: List<Track>,
    pad: Float,
    currentId: String?,
    playing: Boolean,
    preview: Int,
    onPlay: (List<Track>, Int) -> Unit,
    onMore: (Track) -> Unit,
    onOpen: (() -> Unit)?,
    video: Boolean = false,
    onPlayVideo: (List<Track>, Int) -> Unit = { _, _ -> }
) {
    if (tracks.isEmpty()) return
    item {
        SectionBar(
            title,
            subtitle = subtitle,
            action = if (onOpen != null) "모두 보기" else null,
            onAction = onOpen
        )
    }
    item {
        Box(Modifier.padding(horizontal = pad.dp, vertical = 8.dp)) {
            CollectionHeadCard(
                title = title,
                subtitle = listOfNotNull(
                    "$subtitle",
                    formatDuration(tracks.sumOf { it.durationSec }).takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                cover = tracks.firstOrNull()?.thumbnail,
                coverTrack = tracks.firstOrNull(),
                onPlay = { if (video) onPlayVideo(tracks, 0) else onPlay(tracks, 0) },
                onShuffle = {
                    val shuffled = tracks.shuffled()
                    if (video) onPlayVideo(shuffled, 0) else onPlay(shuffled, 0)
                }
            )
        }
    }
    itemsIndexed(tracks.distinctBy { it.id }.take(preview), key = { _, t -> "liked-" + t.id }) { index, track ->
        Box(Modifier.padding(horizontal = pad.dp, vertical = 4.dp)) {
            CardSongRow(
                track = track,
                subtitle = track.artist,
                current = track.id == currentId,
                playing = playing,
                showDivider = index != tracks.take(preview).lastIndex,
                onClick = {
                    val at = tracks.indexOf(track).coerceAtLeast(0)
                    if (video) onPlayVideo(tracks, at) else onPlay(tracks, at)
                },
                onPlay = {
                    val at = tracks.indexOf(track).coerceAtLeast(0)
                    if (video) onPlayVideo(tracks, at) else onPlay(tracks, at)
                },
                onMore = { onMore(track) }
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.historySection(
    title: String,
    subtitle: String,
    tracks: List<Track>,
    pad: Float,
    currentId: String?,
    playing: Boolean,
    preview: Int,
    onPlay: (List<Track>, Int) -> Unit,
    onPlayVideo: (List<Track>, Int) -> Unit,
    onMore: (Track) -> Unit,
    onRemove: (String) -> Unit,
    video: Boolean = false,
    /** The whole history, behind the "모두 보기" on the section's own line. */
    onOpen: (() -> Unit)? = null
) {
    if (tracks.isEmpty()) return
    item {
        SectionBar(
            title,
            subtitle = subtitle,
            action = if (onOpen != null) "모두 보기" else null,
            onAction = onOpen
        )
    }
    item {
        var confirm by remember { mutableStateOf(false) }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = pad.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.weight(1f))
            Text(
                if (confirm) "한 번 더 누르면 모두 지워집니다" else "전체 기록 비우기",
                style = MaterialTheme.typography.labelLarge,
                color = if (confirm) Velo.Danger else Velo.Muted,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable {
                        if (confirm) {
                            tracks.forEach { onRemove(it.id) }
                            confirm = false
                        } else {
                            confirm = true
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
    itemsIndexed(tracks.distinctBy { it.id }.take(preview), key = { _, t -> "hist-" + t.id }) { index, track ->
        Box(Modifier.padding(horizontal = pad.dp, vertical = 4.dp)) {
            CardSongRow(
                track = track,
                subtitle = track.artist,
                current = track.id == currentId,
                playing = playing,
                showDivider = index != tracks.take(preview).lastIndex,
                onClick = {
                    val at = tracks.indexOf(track).coerceAtLeast(0)
                    if (video) onPlayVideo(tracks, at) else onPlay(tracks, at)
                },
                onPlay = {
                    val at = tracks.indexOf(track).coerceAtLeast(0)
                    if (video) onPlayVideo(tracks, at) else onPlay(tracks, at)
                },
                onMore = { onMore(track) },
                onRemove = { onRemove(track.id) }
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.playlistGrid(
    title: String,
    playlists: List<Playlist>,
    columns: Int,
    pad: Float,
    all: Boolean,
    selecting: Boolean,
    selectedIds: Set<String>,
    onToggleAll: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenAllPlaylists: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onSelect: (String, Boolean) -> Unit,
    onSelection: (Boolean) -> Unit,
    onDeleteSelected: (Set<String>) -> Unit,
    onDownloadSelected: (Set<String>) -> Unit,
    onOpenDownloads: () -> Unit,
    downloadCount: Int
) {
    item {
        SectionBar(
            title,
            subtitle = "${playlists.size}개",
            action = "모두 보기",
            onAction = onOpenAllPlaylists
        )
    }
    if (selecting) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = pad.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${selectedIds.size}개 선택",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "다운로드",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Text,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Velo.Surface2)
                        .clickable { onDownloadSelected(selectedIds) }
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "삭제",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Danger,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Velo.Surface2)
                        .clickable { onDeleteSelected(selectedIds) }
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "취소",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Muted,
                    modifier = Modifier
                        .clickable { onSelection(false) }
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                )
            }
        }
    }
    val shelf = if (all) playlists else playlists.take(6)
    val tiles = shelf.size + 1
    // A key and a type per row: the shelf is edited in place (a playlist made, renamed or
    // removed), and a row that keeps its identity keeps its pictures and its state
    // (v2.14.5).
    items((0 until tiles).chunked(columns), key = { row -> "shelf-" + row.first() }, contentType = { "shelfRow" }) { row ->
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = pad.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            row.forEach { index ->
                if (index == shelf.size) {
                    OfflineTile(count = downloadCount, modifier = Modifier.weight(1f), onClick = onOpenDownloads)
                } else {
                    // v2.15.13: 바로 앞 재생목록 삭제로 줄어든 목록의 옛 칸은 건너뛴다.
                    val playlist = shelf.getOrNull(index) ?: return@forEach
                    PlaylistGridCard(
                        playlist = playlist,
                        modifier = Modifier.weight(1f),
                        selected = playlist.id in selectedIds,
                        onClick = {
                            if (selecting) onSelect(playlist.id, playlist.id !in selectedIds)
                            else onOpenPlaylist(playlist.id)
                        },
                        onLongPress = {
                            onSelection(true)
                            onSelect(playlist.id, true)
                        }
                    )
                }
            }
            repeat((columns - row.size).coerceAtLeast(0)) {
                Spacer(Modifier.weight(1f))
            }
        }
    }
    if (playlists.size > 6) {
        // The grid is a shelf, not the list itself: "모두 보기" on the header (and in the
        // row of the shelf) opens the page that holds every playlist. A second
        // "내 재생목록 (10개 더) / 모두 보기" bar under the grid repeated the same thing,
        // which is what the screenshot showed, so the grid ends with its tiles now.
    }
    if (playlists.isEmpty()) {
        item {
            EmptyBox(
                icon = VeloIcons.Queue,
                title = "아직 재생목록이 없어요",
                body = "곡을 모아 나만의 재생목록을 만들어 보세요."
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.youtubeAccountSection(
    signedIn: Boolean,
    account: UiState<com.velomusic.app.data.YouTubeLibrary>,
    accountPlaylists: List<PlaylistCard>,
    watchLater: Playlist?,
    syncing: Int,
    importingId: String?,
    pad: Float,
    onOpenLogin: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenYouTubePlaylist: (String) -> Unit,
    onImport: (PlaylistCard) -> Unit
) {
    item { SectionBar("유튜브 계정") }
    item {
        Box(Modifier.padding(horizontal = pad.dp)) {
            Box(Modifier.fillMaxWidth().magazineCard(radius = 20.dp).padding(14.dp)) {
                YouTubeAccountCard(onOpenLogin = onOpenLogin, onSignOut = {})
            }
        }
    }
    if (watchLater != null) {
        item {
            Box(Modifier.padding(horizontal = pad.dp, vertical = 4.dp)) {
                SavedYouTubePlaylistRow(watchLater, { onOpenPlaylist(watchLater.id) }, pinned = true)
            }
        }
    }
    if (signedIn && (syncing > 0 || account is UiState.Loading)) {
        item {
            Text(
                if (syncing > 0) "계정의 재생목록 ${syncing}개를 보관함에 저장하는 중"
                else "계정의 재생목록을 불러오는 중",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                modifier = Modifier.padding(horizontal = pad.dp, vertical = 6.dp)
            )
        }
        if (accountPlaylists.isNotEmpty()) {
            items(accountPlaylists.take(6), key = { "ytp-" + it.url }) { card ->
                Box(Modifier.padding(horizontal = pad.dp, vertical = 4.dp)) {
                    AccountPlaylistCard(
                        card = card,
                        importing = importingId == card.url,
                        onOpen = { onOpenYouTubePlaylist(card.url) },
                        onImport = { onImport(card) }
                    )
                }
            }
        }
    }
}

/** A playlist mirrored from YouTube, listed with its own four-up cover. */
@Composable
private fun SavedYouTubePlaylistRow(
    playlist: Playlist,
    onOpen: () -> Unit,
    pinned: Boolean = false
) {
    Row(
        Modifier
            .fillMaxWidth()
            .magazineCard(radius = 18.dp)
            .clickable(onClick = onOpen)
            .padding(start = 9.dp, end = 9.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlaylistCover(playlist, Modifier.size(52.dp), corner = 12.dp, iconSize = 18.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                playlist.name,
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOfNotNull(
                    if (pinned) "나중에 볼 동영상" else "유튜브",
                    "${playlist.tracks.size}개"
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 12.sp,
                color = Velo.Muted2,
                maxLines = 1
            )
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(16.dp))
    }
}

// ---------------------------------------------------------------------------
// Pieces
// ---------------------------------------------------------------------------

private fun androidx.compose.foundation.lazy.LazyListScope.downloadList(
    downloads: List<com.velomusic.app.data.DownloadRecord>,
    currentId: String?,
    playing: Boolean,
    onPlay: (List<Track>, Int) -> Unit,
    onRemove: (String) -> Unit
) {
    if (downloads.isEmpty()) {
        item {
            EmptyBox(
                icon = VeloIcons.Download,
                title = "저장한 곡이 없어요",
                body = "곡의 더보기 메뉴에서 오프라인 저장을 선택하면 여기에 쌓입니다."
            )
        }
        return
    }
    val ready = downloads.filter { it.status == "done" }.map { it.track }
    itemsIndexed(downloads.distinctBy { it.track.id }, key = { _, r -> r.track.id }) { index, record ->
        val itemReady = record.status == "done"
        val current = record.track.id == currentId
        Box(Modifier.padding(horizontal = ScreenPad, vertical = 4.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressScale(
                        enabled = itemReady,
                        onClick = {
                            val at = ready.indexOfFirst { it.id == record.track.id }.coerceAtLeast(0)
                            onPlay(ready, at)
                        },
                        scale = 0.99f
                    )
                    .magazineCard(radius = 16.dp)
                    .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    ArtImage(record.track.thumbnail, Modifier.size(46.dp), corner = 11.dp)
                    if (current) {
                        NowPlayingOverlay(playing, corner = 11.dp, modifier = Modifier.size(46.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        record.track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 14.5.sp,
                        color = Velo.Text,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        when (record.status) {
                            "done" -> "오프라인 재생 가능"
                            "failed" -> "저장 실패"
                            else -> "저장 중"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp,
                        color = if (itemReady) Velo.Teal else Velo.Muted2
                    )
                }
                IconAction(
                    VeloIcons.Trash,
                    "삭제",
                    { onRemove(record.track.id) },
                    size = 17.dp,
                    tint = Velo.Muted2
                )
            }
        }
    }
}

/** The "offline" tile that sits at the end of the playlist grid. */
@Composable
private fun OfflineTile(count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .height(64.dp)
            .magazineCard(radius = MagazineSpec.TILE_RADIUS_DP.dp)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Velo.Surface2),
            contentAlignment = Alignment.Center
        ) {
            Icon(VeloIcons.Download, null, tint = Velo.Text, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "오프라인 저장",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1
            )
            Text(
                "${count}곡",
                style = MaterialTheme.typography.labelMedium,
                fontSize = 11.sp,
                color = Velo.Muted2
            )
        }
    }
}

/** The white header card of a collection, with play and shuffle. */
@Composable
private fun CollectionHeadCard(
    title: String,
    subtitle: String,
    cover: String?,
    coverTrack: Track?,
    onPlay: () -> Unit,
    onShuffle: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .magazineCard(radius = 24.dp)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(76.dp)) {
            ArtImage(cover, Modifier.fillMaxSize(), corner = 18.dp, iconSize = 26.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = Velo.Text,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted,
                maxLines = 2
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(Velo.Text)
                        .clickable(onClick = onPlay)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(VeloIcons.Play, null, tint = Velo.Bg, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("재생", style = MaterialTheme.typography.labelLarge, color = Velo.Bg)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Velo.Surface2)
                        .clickable(onClick = onShuffle),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.Shuffle, "셔플", tint = Velo.Text, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun AccountPlaylistCard(
    card: PlaylistCard,
    importing: Boolean,
    onOpen: () -> Unit,
    onImport: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .magazineCard(radius = 18.dp)
            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtImage(card.thumbnail, Modifier.size(52.dp), corner = 12.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
            Text(
                card.title,
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOfNotNull(
                    "유튜브",
                    card.uploader?.takeIf { it.isNotBlank() },
                    if (card.streamCount > 0) "${card.streamCount}곡" else null
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 12.sp,
                color = Velo.Muted2,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            if (importing) "가져오는 중" else "내 보관함에 저장",
            style = MaterialTheme.typography.labelSmall,
            color = if (importing) Velo.Muted2 else Velo.Bg,
            maxLines = 1,
            modifier = Modifier
                .clip(CircleShape)
                .background(if (importing) Velo.Surface2 else Velo.Text)
                .clickable(enabled = !importing, onClick = onImport)
                .padding(horizontal = 11.dp, vertical = 7.dp)
        )
    }
}

/**
 * The albums kept in 보관함 (v2.15.0): one card per record, newest save first.
 *
 * A tap opens the album page; a long press takes it out of the library. The shelf is the
 * profile's own, like every other shelf of this page.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.albumShelf(
    albums: List<com.velomusic.app.data.SavedAlbum>,
    pad: Float,
    onOpen: (com.velomusic.app.data.SavedAlbum) -> Unit,
    onRemove: (com.velomusic.app.data.SavedAlbum) -> Unit
) {
    if (albums.isEmpty()) return
    item {
        SectionBar("앨범", subtitle = "${albums.size}개")
    }
    item {
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = PaddingValues(horizontal = pad.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(albums, key = { "alb-" + it.id }) { album ->
                SavedAlbumCard(
                    album = album,
                    // A saved album joins the shelf with a fade and pushes its neighbours
                    // along on a soft spring; a removed one fades out the same way (v2.15.1).
                    modifier = Modifier.animateItem(
                        fadeInSpec = tween(240),
                        placementSpec = spring(
                            dampingRatio = 0.86f,
                            stiffness = 320f,
                            visibilityThreshold = IntOffset.VisibilityThreshold
                        ),
                        fadeOutSpec = tween(200)
                    ),
                    onClick = { onOpen(album) },
                    onRemove = { onRemove(album) }
                )
            }
        }
    }
}
