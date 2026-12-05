package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.Listening
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.PlaylistCard
import com.velomusic.app.data.Track
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatDuration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LibraryView(val label: String) {
    Playlists("재생목록"),
    Favorites("좋아요"),
    Recent("최근 기록")
}

/**
 * Library in the magazine style: the huge title with the round settings key, the three
 * capsule filters, the listening recap card and the playlist grid.
 */
@Composable
fun LibraryScreen(
    vm: MainViewModel,
    onOpenPlaylist: (String) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenYouTubePlaylist: (String) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onPlayVideo: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenStats: () -> Unit = {},
    onOpenRecap: () -> Unit = {}
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val player by PlaybackManager.state.collectAsStateWithLifecycle()
    val account by vm.ytLibrary.collectAsStateWithLifecycle()
    val accountPlaylists = (account as? UiState.Ready)?.data?.playlists.orEmpty()
    val importingId by vm.importingId.collectAsStateWithLifecycle()
    val syncing by vm.ytSync.collectAsStateWithLifecycle()
    val notice by vm.libraryNotice.collectAsStateWithLifecycle()
    val stats = remember(library.playEvents) { Listening.aggregate(library.playEvents) }
    val signedIn by YouTubeAuth.signedIn.collectAsStateWithLifecycle()
    val accountName by YouTubeAuth.accountName.collectAsStateWithLifecycle()
    val accountAvatar by YouTubeAuth.accountAvatar.collectAsStateWithLifecycle()
    var view by remember { mutableStateOf(LibraryView.Playlists) }
    var downloadsOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var likeFilter by remember { mutableStateOf(0) }
    var allPlaylists by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var historyConfirm by remember { mutableStateOf(false) }
    val q = query.trim()

    fun matches(track: Track): Boolean =
        q.isEmpty() || track.title.contains(q, true) || track.artist.contains(q, true) ||
            (track.album?.contains(q, true) == true)

    val favorites = library.favorites.filter { matches(it) }
    // The history is a music history: a YouTube video watched is not a song heard.
    val recent = library.recent.filter { matches(it) && it.kind == com.velomusic.app.data.TrackKind.MUSIC }
    val downloads = library.downloads.filter { matches(it.track) }
    val playlists = library.playlists.filter {
        q.isEmpty() || it.name.contains(q, true) || it.tracks.any { t -> matches(t) }
    }
    val currentId = player.current?.id

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    TrackTopBlur(listState)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth.value
        val pad = MagazineSpec.pad(width)
        // `width` is already the area this screen was given (the rail is outside it), so
        // the column count comes from it directly: subtracting the rail again made a wide
        // tablet show three columns where four fit.
        val columns = MagazineSpec.playlistColumns(width)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = MagazineListInset)
        ) {
            item {
                MagazineTitle(title = "보관함") {
                    HeaderCircleButton(VeloIcons.Settings, "설정", onOpenSettings)
                }
            }

            item {
                CapsuleFilter(
                    options = LibraryView.entries.map { it.label },
                    selected = if (downloadsOpen) "" else view.label,
                    onSelect = { label ->
                        downloadsOpen = false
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
                LibraryView.Playlists -> {
                    item {
                        SectionBar(
                            "내 플레이리스트",
                            action = "새로 만들기",
                            onAction = onCreatePlaylist
                        )
                    }

                    val shelf = if (allPlaylists) playlists else playlists.take(6)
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
                                    "일괄 다운로드",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Velo.Text,
                                    modifier = Modifier
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(Velo.Surface2)
                                        .clickable {
                                            playlists.filter { it.id in selectedIds }.forEach { p ->
                                                p.tracks.forEach { vm.download(it) }
                                            }
                                            selecting = false
                                            selectedIds = emptySet()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "삭제",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Velo.Danger,
                                    modifier = Modifier
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(Velo.Surface2)
                                        .clickable {
                                            selectedIds.forEach { vm.library.deletePlaylist(it) }
                                            selecting = false
                                            selectedIds = emptySet()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "취소",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Velo.Muted,
                                    modifier = Modifier
                                        .clickable {
                                            selecting = false
                                            selectedIds = emptySet()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    val tiles = shelf.size + 1
                    items((0 until tiles).chunked(columns)) { row ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = pad.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            row.forEach { index ->
                                if (index == shelf.size) {
                                    OfflineTile(
                                        count = library.downloads.count { it.status == "done" },
                                        modifier = Modifier.weight(1f)
                                    ) { downloadsOpen = true }
                                } else {
                                    val playlist = shelf[index]
                                    PlaylistGridCard(
                                        playlist = playlist,
                                        modifier = Modifier.weight(1f),
                                        selected = playlist.id in selectedIds,
                                        onClick = {
                                            if (selecting) {
                                                selectedIds = if (playlist.id in selectedIds) {
                                                    selectedIds - playlist.id
                                                } else selectedIds + playlist.id
                                            } else {
                                                onOpenPlaylist(playlist.id)
                                            }
                                        },
                                        onLongPress = {
                                            selecting = true
                                            selectedIds = selectedIds + playlist.id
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
                        item {
                            val more = playlists.size - 6
                            SectionBar(
                                "내 플레이리스트",
                                subtitle = if (allPlaylists) "전체 ${playlists.size}개" else "${more}개 더",
                                action = if (allPlaylists) "접기" else "모두 보기",
                                onAction = { allPlaylists = !allPlaylists }
                            )
                        }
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

                    if (library.favorites.isNotEmpty() || library.recent.isNotEmpty()) {
                        item {
                            SectionBar(
                                "좋아요 · 최근 재생",
                                action = "좋아요",
                                onAction = { view = LibraryView.Favorites }
                            )
                        }
                        item {
                            Box(Modifier.padding(horizontal = pad.dp)) {
                                CardGroup {
                                    (library.favorites.take(2) + library.recent.take(2))
                                        .distinctBy { it.id }
                                        .forEachIndexed { index, track ->
                                            CardSongRow(
                                                track = track,
                                                current = track.id == currentId,
                                                playing = player.playing,
                                                onClick = {
                                                    val queue = library.favorites + library.recent
                                                    onPlay(queue, queue.indexOf(track).coerceAtLeast(0))
                                                },
                                                onPlay = {
                                                    val queue = library.favorites + library.recent
                                                    onPlay(queue, queue.indexOf(track).coerceAtLeast(0))
                                                },
                                                onMore = { onTrackMore(track) },
                                                showDivider = index != 3
                                            )
                                        }
                                }
                            }
                        }
                    }

                    item { SectionBar("유튜브") }
                    item {
                        Box(Modifier.padding(horizontal = pad.dp)) {
                            Box(Modifier.fillMaxWidth().magazineCard(radius = 20.dp).padding(14.dp)) {
                                YouTubeAccountCard(onOpenLogin = onOpenLogin, onSignOut = {})
                            }
                        }
                    }
                    if (signedIn) {
                        val data = (account as? UiState.Ready)?.data
                        // The account's playlists are already in "내 플레이리스트" above: every
                        // one of them is copied into the library, so this section only says
                        // how that sync is doing and lets one be opened on YouTube.
                        item {
                            Text(
                                when {
                                    syncing > 0 -> "계정의 재생목록 ${syncing}개를 보관함에 저장하는 중"
                                    data != null && data.playlists.isNotEmpty() ->
                                        "계정 재생목록 ${data.playlists.size}개를 보관함에 저장했습니다"
                                    account is UiState.Loading -> "계정의 재생목록을 불러오는 중"
                                    else -> "계정의 재생목록을 보관함에 저장합니다"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = Velo.Muted2,
                                modifier = Modifier.padding(horizontal = pad.dp, vertical = 6.dp)
                            )
                        }
                        if (data != null && data.playlists.isNotEmpty()) {
                            items(data.playlists.take(6), key = { "ytp-" + it.url }) { playlist ->
                                Box(Modifier.padding(horizontal = pad.dp, vertical = 4.dp)) {
                                    AccountPlaylistCard(
                                        card = playlist,
                                        importing = importingId == playlist.url,
                                        onOpen = { onOpenYouTubePlaylist(playlist.url) },
                                        onImport = { vm.importPlaylist(playlist) }
                                    )
                                }
                            }
                        } else if (account is UiState.Loading) {
                            item { LoadingBox() }
                        }
                    }
                }

                LibraryView.Favorites -> {
                    item {
                        val labels = listOf("전체", "VeloMusic", "유튜브 음악", "동영상", "쇼츠")
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = pad.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            labels.forEachIndexed { index, label ->
                                LibraryChip(label, likeFilter == index) { likeFilter = index }
                            }
                        }
                    }
                    val shownFavorites = favorites.filter { likedBy(it, likeFilter) }
                    if (shownFavorites.isEmpty()) {
                        item {
                            EmptyBox(
                                icon = VeloIcons.HeartOutline,
                                title = "좋아요한 곡이 없어요",
                                body = "플레이어에서 하트를 누르면 여기에 모입니다."
                            )
                        }
                    } else {
                        item {
                            Box(Modifier.padding(horizontal = pad.dp, vertical = 8.dp)) {
                                CollectionHeadCard(
                                    title = "좋아요",
                                    subtitle = listOfNotNull(
                                        "${shownFavorites.size}곡",
                                        formatDuration(favorites.sumOf { it.durationSec })
                                            .takeIf { it.isNotBlank() }
                                    ).joinToString(" · "),
                                    cover = shownFavorites.firstOrNull()?.thumbnail,
                                    onPlay = { onPlay(shownFavorites, 0) },
                                    onShuffle = { onPlay(shownFavorites.shuffled(), 0) }
                                )
                            }
                        }
                        itemsIndexed(shownFavorites, key = { _, t -> t.id }) { index, track ->
                            Box(Modifier.padding(horizontal = pad.dp, vertical = 4.dp)) {
                                CardSongRow(
                                    track = track,
                                    subtitle = track.artist,
                                    current = track.id == currentId,
                                    playing = player.playing,
                                    onClick = {
                                        onPlay(shownFavorites, shownFavorites.indexOf(track).coerceAtLeast(0))
                                    },
                                    onPlay = {
                                        onPlay(shownFavorites, shownFavorites.indexOf(track).coerceAtLeast(0))
                                    },
                                    onMore = { onTrackMore(track) }
                                )
                            }
                        }
                    }
                }

                LibraryView.Recent -> {
                    if (recent.isEmpty()) {
                        item {
                            EmptyBox(
                                icon = VeloIcons.Clock,
                                title = "재생 기록이 없어요",
                                body = "무언가 재생하면 여기에 남습니다."
                            )
                        }
                    } else {
                        item {
                            Box(Modifier.padding(horizontal = pad.dp, vertical = 8.dp)) {
                                CollectionHeadCard(
                                    title = "최근 재생",
                                    subtitle = "${recent.size}곡 · 최근 들은 순서",
                                    cover = recent.firstOrNull()?.thumbnail,
                                    onPlay = { onPlay(recent, 0) },
                                    onShuffle = { onPlay(recent.shuffled(), 0) }
                                )
                            }
                        }
                        item {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = pad.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Spacer(Modifier.weight(1f))
                                Text(
                                    if (historyConfirm) "한 번 더 누르면 모두 지워집니다" else "전체 기록 비우기",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (historyConfirm) Velo.Danger else Velo.Muted,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .pressScale(onClick = {
                                            if (historyConfirm) {
                                                vm.library.clearHistory()
                                                historyConfirm = false
                                            } else {
                                                historyConfirm = true
                                            }
                                        })
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                        itemsIndexed(recent, key = { _, t -> t.id }) { index, track ->
                            Box(Modifier.padding(horizontal = pad.dp, vertical = 4.dp)) {
                                CardSongRow(
                                    track = track,
                                    subtitle = track.artist,
                                    current = track.id == currentId,
                                    playing = player.playing,
                                    onClick = { onPlay(recent, recent.indexOf(track).coerceAtLeast(0)) },
                                    onPlay = { onPlay(recent, recent.indexOf(track).coerceAtLeast(0)) },
                                    onMore = { onTrackMore(track) }
                                )
                            }
                        }
                        item {
                            Text(
                                "곡의 더보기 메뉴에서 하나씩 지울 수도 있습니다",
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted2,
                                modifier = Modifier.padding(start = pad.dp, top = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RenamePlaylistDialog(
    current: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(current) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .clip(RoundedCornerShape(18.dp))
                .background(Velo.Surface)
                .padding(18.dp)
                .fillMaxWidth()
        ) {
            Text("재생목록 이름", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Spacer(Modifier.height(10.dp))
            androidx.compose.foundation.text.BasicTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Velo.Text),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Velo.Surface2)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "저장",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Bg,
                    modifier = Modifier
                        .weight(1f)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Velo.Text)
                        .clickable { onSave(name.trim()) }
                        .padding(vertical = 11.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Text(
                    "취소",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Text,
                    modifier = Modifier
                        .weight(1f)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Velo.Surface2)
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 11.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
    }
}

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
    itemsIndexed(downloads, key = { _, r -> r.track.id }) { index, record ->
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

/** The white header card of the liked and history views, with play and shuffle. */
@Composable
private fun CollectionHeadCard(
    title: String,
    subtitle: String,
    cover: String?,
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
        ArtImage(cover, Modifier.size(76.dp), corner = 18.dp, iconSize = 26.dp)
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

private fun hoursLabel(totalMs: Long): String {
    val hours = totalMs / 3_600_000.0
    return if (hours >= 10) String.format(Locale.US, "%.0f", hours)
    else String.format(Locale.US, "%.1f", hours)
}

private fun periodLabel(firstAt: Long, empty: Boolean): String {
    if (empty || firstAt <= 0L) return "아직 기록이 없습니다"
    val format = SimpleDateFormat("yyyy년 M월", Locale.KOREA)
    return format.format(Date(firstAt)) + "부터 지금까지"
}


/** The five like filters: where each liked song came from. */
private fun likedBy(track: Track, filter: Int): Boolean = when (filter) {
    0 -> true
    1 -> track.kind == com.velomusic.app.data.TrackKind.MUSIC && !track.artist.endsWith("- Topic")
    2 -> track.kind == com.velomusic.app.data.TrackKind.MUSIC && track.artist.endsWith("- Topic")
    3 -> track.kind == com.velomusic.app.data.TrackKind.VIDEO
    else -> track.kind == com.velomusic.app.data.TrackKind.SHORT
}

@Composable
private fun LibraryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(32.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (selected) Velo.Text else Velo.Surface)
            .border(0.8.dp, if (selected) Velo.Text else Velo.Line, androidx.compose.foundation.shape.CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) Velo.Bg else Velo.Muted,
            maxLines = 1
        )
    }
}
