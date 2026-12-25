package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.velomusic.app.data.ChannelDetails
import com.velomusic.app.data.ChannelTab
import com.velomusic.app.data.ChannelTabKind
import com.velomusic.app.data.Track
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo

/**
 * A channel as its own page: the banner runs behind the header, the avatar and name sit
 * on it, the description opens in place, and uploads, shorts and playlists are the tabs
 * that YouTube itself offers for that channel.
 */
@Composable
fun ChannelScreen(
    url: String,
    name: String,
    onBack: () -> Unit,
    onPlayVideo: (List<Track>, Int) -> Unit,
    onOpenShorts: (List<Track>, Int) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    var reload by remember { mutableStateOf(0) }
    val async by produceState<Result<ChannelDetails>?>(initialValue = null, url, reload) {
        value = null
        // v2.15.14: a card that only knew the channel's name hands the name in; the
        // extractor finds its channel page with a channel search.
        value = runCatching { YouTubeSource.channelDetails(url.ifBlank { name }) }
    }
    val player = rememberNowPlaying()
    // Rows of this channel can be handled a few at a time, like a search's (v2.7.0).
    val context = androidx.compose.ui.platform.LocalContext.current
    val library by com.velomusic.app.data.LibraryStore.get(context).state.collectAsStateWithLifecycle()
    val selection = remember { SelectionState() }
    var pickerOpen by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    val details = async?.getOrNull()
    var tabIndex by remember(details) { mutableStateOf(0) }
    val tabs = details?.tabs.orEmpty()
    val active = tabs.getOrNull(tabIndex)
    val picked = active?.tracks.orEmpty().filter { it.id in selection.ids }

    Box(Modifier.fillMaxSize().background(Velo.Bg).blockTaps()) {
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = NavStackInset)
        ) {
            item {
                ChannelHeader(
                    details = details,
                    fallbackName = name,
                    onBack = onBack,
                    onPlayAll = {
                        val list = tabs.firstOrNull { it.kind == ChannelTabKind.VIDEOS }?.tracks.orEmpty()
                        if (list.isNotEmpty()) onPlayVideo(list, 0)
                    },
                    canPlay = tabs.any { it.kind == ChannelTabKind.VIDEOS && it.tracks.isNotEmpty() }
                )
            }

            if (async == null) {
                item { LoadingBox() }
            } else if (async?.isFailure == true) {
                item {
                    ErrorBox(
                        async?.exceptionOrNull()?.message ?: "채널을 불러오지 못했습니다",
                        onRetry = { reload++ }
                    )
                }
            } else if (details != null) {
                if (tabs.isNotEmpty()) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ScreenPad, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            tabs.forEachIndexed { index, tab ->
                                Pill(
                                    text = tabLabel(tab),
                                    selected = index == tabIndex,
                                    onClick = { tabIndex = index }
                                )
                            }
                        }
                    }
                }
                if (active != null) {
                    when (active.kind) {
                        ChannelTabKind.PLAYLISTS -> {
                            items(active.playlists, key = { it.url }) { playlist ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .pressScale(onClick = { onOpenPlaylist(playlist.url) }, scale = 0.985f)
                                        .padding(horizontal = ScreenPad, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ArtImage(playlist.thumbnail, Modifier.size(74.dp, 74.dp), corner = 12.dp)
                                    Spacer(Modifier.width(13.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            playlist.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = Velo.Text,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val sub = listOfNotNull(
                                            if (playlist.streamCount > 0) "${playlist.streamCount}개" else null,
                                            playlist.uploader
                                        ).joinToString(" · ")
                                        if (sub.isNotEmpty()) {
                                            Text(sub, style = MaterialTheme.typography.bodyMedium, color = Velo.Muted, maxLines = 1)
                                        }
                                    }
                                    Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        ChannelTabKind.SHORTS -> {
                            // Shorts as a vertical grid (2 columns), as the channel page does.
                            val shorts = active.tracks.distinctBy { it.id }
                            items(shorts.chunked(2), key = { row -> "sg-" + row.joinToString("-") { it.id } }) { row ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = ScreenPad, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    row.forEach { track ->
                                        val index = active.tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                        Column(
                                            Modifier
                                                .weight(1f)
                                                .pressScale(
                                                    onClick = {
                                                        if (selection.active) selection.toggle(track)
                                                        else onOpenShorts(shorts, index)
                                                    },
                                                    scale = 0.985f,
                                                    onLongClick = { selection.toggle(track) }
                                                )
                                        ) {
                                            Box {
                                                ArtImage(
                                                    track.thumbnail,
                                                    Modifier.fillMaxWidth().aspectRatio(9f / 16f),
                                                    corner = 12.dp
                                                )
                                                TextStyleChip("쇼츠", Modifier.align(Alignment.TopStart).padding(6.dp))
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                track.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = Velo.Text,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        else -> {
                            items(active.tracks.distinctBy { it.id }, key = { it.id }) { track ->
                                val current = player.current?.id == track.id
                                ChannelVideoRow(
                                    track = track,
                                    current = current,
                                    onClick = {
                                        if (selection.active) {
                                            selection.toggle(track)
                                        } else {
                                            val index = active.tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                            onPlayVideo(active.tracks, index)
                                        }
                                    },
                                    onMore = { onTrackMore(track) },
                                    onLongClick = { selection.toggle(track) }
                                )
                            }
                        }
                    }
                    if (active.tracks.isEmpty() && active.playlists.isEmpty()) {
                        item { EmptyBox(VeloIcons.Video, "표시할 항목이 없습니다", "다른 탭을 확인해 보세요.") }
                    }
                } else {
                    item { EmptyBox(VeloIcons.Video, "표시할 항목이 없습니다", "이 채널에서 볼 수 있는 목록이 없습니다.") }
                }
            }
        }

        // The bulk bar over the list, and its own message.
        SelectionBar(
            count = selection.ids.size,
            onAddToPlaylist = { pickerOpen = true },
            onPlayNext = {
                picked.forEach { PlaybackManager.enqueue(it) }
                toast = "${picked.size}개를 대기열 다음 순서에 추가했습니다"
                selection.clear()
            },
            onLike = {
                picked.forEach { com.velomusic.app.data.LibraryStore.get(context).toggleFavorite(it) }
                toast = "${picked.size}개를 좋아요에 담았습니다"
                selection.clear()
            },
            onMore = {
                picked.firstOrNull()?.let(onTrackMore)
                selection.clear()
            },
            onCancel = { selection.clear() },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
        )
        BlurToast(
            text = toast,
            onGone = { toast = null },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 18.dp)
                .padding(bottom = if (selection.active) 88.dp else 18.dp)
        )
    }

    if (pickerOpen) {
        PlaylistPickerSheet(
            playlists = library.playlists.filter {
                it.id != com.velomusic.app.data.DailyMix.playlistId(com.velomusic.app.data.DailyMix.key())
            },
            onPick = { playlist ->
                com.velomusic.app.data.LibraryStore.get(context)
                    .addTracksToPlaylist(playlist.id, picked)
                toast = "${picked.size}개를 ${playlist.name}에 추가했습니다"
                pickerOpen = false
                selection.clear()
            },
            onCreate = { pickerOpen = false },
            onDismiss = { pickerOpen = false }
        )
    }
}

private fun tabLabel(tab: ChannelTab): String = when (tab.kind) {
    ChannelTabKind.SHORTS -> "쇼츠"
    ChannelTabKind.PLAYLISTS -> "재생목록"
    ChannelTabKind.VIDEOS -> "동영상"
    ChannelTabKind.OTHER -> tab.title
}

@Composable
private fun ChannelHeader(
    details: ChannelDetails?,
    fallbackName: String,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    canPlay: Boolean
) {
    var expanded by remember(details?.url) { mutableStateOf(false) }
    val name = details?.name?.ifEmpty { fallbackName } ?: fallbackName
    val banner = details?.banner
    val tint = rememberArtworkPalette(details?.avatar ?: banner)

    Box(Modifier.fillMaxWidth().height(268.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(268.dp)
                .background(Brush.verticalGradient(listOf(tint.top, tint.mid)))
        )
        if (banner != null) {
            AsyncImage(
                model = banner,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .blur(24.dp)
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(268.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.18f),
                            0.55f to Velo.Bg.copy(alpha = 0.55f),
                            1f to Velo.Bg
                        )
                    )
            )
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.34f))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.Back, "뒤로", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 22.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(78.dp)
                        .clip(CircleShape)
                        .background(Velo.Surface2)
                ) {
                    ArtImage(details?.avatar, Modifier.size(78.dp), corner = 39.dp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        name,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subLine = listOfNotNull(
                        details?.handle?.takeIf { it.isNotBlank() },
                        details?.subscriberText?.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    if (subLine.isNotEmpty()) {
                        Text(
                            subLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.76f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val count = details?.tabs?.sumOf { it.tracks.size } ?: 0
                    if (count > 0) {
                        Text(
                            "$count 개 영상",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                }
            }

            val description = details?.description.orEmpty()
            if (description.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = if (expanded) 40 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { expanded = !expanded }
                )
                Text(
                    if (expanded) "설명 접기" else "설명 더 보기",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.AccentSoft,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expanded = !expanded }
                        .padding(vertical = 2.dp)
                )
            }

            if (canPlay) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier
                            .height(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.92f))
                            .clickable(onClick = onPlayAll)
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(VeloIcons.Play, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("전체 재생", style = MaterialTheme.typography.labelLarge, color = Color.Black)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelVideoRow(
    track: Track,
    current: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(onClick = onClick, scale = 0.985f, onLongClick = onLongClick)
            .padding(horizontal = ScreenPad, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .width(146.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(11.dp))
                .background(Velo.Surface2)
        ) {
            ArtImage(track.thumbnail, Modifier.fillMaxSize(), corner = 11.dp, iconSize = 24.dp)
            if (track.durationSec > 0) {
                Text(
                    com.velomusic.app.util.formatTime(track.durationSec * 1000L),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.74f))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, lineHeight = 19.sp),
                color = if (current) Velo.AccentSoft else Velo.Text,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            val metaLine = listOfNotNull(
                track.artist.takeIf { it.isNotBlank() },
                if (track.views > 0L) "조회수 " + YouTubeSource.formatCount(track.views) + "회" else null,
                if (track.uploadedAt > 0L) dateOf(track.uploadedAt) else null
            ).joinToString(" · ")
            if (metaLine.isNotBlank()) {
                Text(
                    metaLine,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                    color = Velo.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconAction(VeloIcons.More, "더보기", onMore, size = 18.dp, tint = Velo.Muted2)
    }
}

/** Epoch millis as the short Korean date the channel page prints ("2026. 12. 1."). */
fun dateOf(millis: Long): String {
    if (millis <= 0L) return ""
    return runCatching {
        java.text.SimpleDateFormat("yyyy. M. d.", java.util.Locale.KOREA).format(java.util.Date(millis))
    }.getOrDefault("")
}

@Composable
private fun TextStyleChip(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 4.dp, vertical = 2.dp)
    )
}
