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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.ChannelCard
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.ui.theme.Velo

/**
 * The YouTube tab of the magazine design: the huge title, the round channel avatars, the
 * 9:16 shorts shelf and the recommended videos as white cards.
 */
@Composable
fun YouTubeScreen(
    vm: MainViewModel,
    onOpenSearch: () -> Unit,
    onQuickSearch: (String) -> Unit,
    onPlayVideo: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenChannel: (String, String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenShorts: (List<Track>, Int) -> Unit
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val account by vm.ytLibrary.collectAsStateWithLifecycle()
    val recommendations by vm.recommendations.collectAsStateWithLifecycle()
    val shorts by vm.shorts.collectAsStateWithLifecycle()
    val signedIn by YouTubeAuth.signedIn.collectAsStateWithLifecycle()
    val accountName by YouTubeAuth.accountName.collectAsStateWithLifecycle()
    val accountAvatar by YouTubeAuth.accountAvatar.collectAsStateWithLifecycle()
    val recentVideos = library.recent.filter { it.kind != TrackKind.MUSIC }.take(10)

    LaunchedEffect(Unit) { vm.loadYouTubeFeed() }
    LaunchedEffect(signedIn) {
        if (signedIn) vm.loadYouTubeLibrary()
        vm.loadYouTubeFeed(force = true)
    }

    val recs = (recommendations as? UiState.Ready)?.data.orEmpty()
    val clips = (shorts as? UiState.Ready)?.data.orEmpty()

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MagazineListInset)
    ) {
        item {
            MagazineTitle(title = "유튜브") {
                HeaderCircleButton(VeloIcons.Search, "검색", onOpenSearch)
            }
        }

        item {
            YouTubeAccountStrip(
                signedIn = signedIn,
                name = accountName,
                avatar = accountAvatar,
                onOpenLogin = onOpenLogin
            )
        }

        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = ScreenPad),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                items(listOf("음악", "게임", "뉴스", "예능", "스포츠", "영화", "브이로그")) { category ->
                    QuickCategoryChip(category) { onQuickSearch(category) }
                }
            }
        }

        // 구독 채널: one row of five round avatars with the name and subscriber line.
        if (signedIn) {
            val data = (account as? UiState.Ready)?.data
            val subs = data?.subscriptions.orEmpty()
            if (subs.isNotEmpty()) {
                item {
                    SectionBar(
                        "구독 채널",
                        action = "모두 보기",
                        onAction = onOpenSubscriptions
                    )
                }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = ScreenPad),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(subs.take(5), key = { it.url }) { channel ->
                            ChannelAvatar(channel) { onOpenChannel(channel.url, channel.name) }
                        }
                    }
                }
            }
        }

        if (clips.isNotEmpty()) {
            item {
                SectionBar(
                    "쇼츠",
                    action = "모두 보기",
                    onAction = { onOpenShorts(clips, 0) }
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = ScreenPad),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(clips.distinctBy { it.id }, key = { "s-" + it.id }) { clip ->
                        val index = clips.indexOfFirst { it.id == clip.id }.coerceAtLeast(0)
                        ShortsCard(clip) { onOpenShorts(clips, index) }
                    }
                }
            }
        }

        when (val state = recommendations) {
            UiState.Loading, UiState.Idle -> item { LoadingBox() }
            is UiState.Failed -> item {
                ErrorBox(state.message, onRetry = { vm.loadYouTubeFeed(force = true) })
            }
            is UiState.Ready -> {
                item {
                    SectionBar(
                        if (signedIn) "추천 동영상" else "지금 인기 있는 뮤직비디오",
                        subtitle = null
                    )
                }
                items(state.data.distinctBy { it.id }, key = { it.id }) { track ->
                    Box(Modifier.padding(horizontal = ScreenPad, vertical = 4.dp)) {
                        VideoCard(
                            track = track,
                            onClick = {
                                val idx = state.data.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                onPlayVideo(state.data, idx)
                            },
                            onMore = { onTrackMore(track) },
                            onChannelClick = {
                                onOpenChannel(track.channelUrl.orEmpty(), track.sourceChannel ?: track.artist)
                            },
                            showArrow = false
                        )
                    }
                }
            }
        }

        if (signedIn) {
            val data = (account as? UiState.Ready)?.data
            if (data != null) {
                if (data.playlists.isNotEmpty()) {
                    item { SectionBar("내 재생목록") }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = ScreenPad),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(data.playlists, key = { it.url }) { playlist ->
                                Column(
                                    Modifier
                                        .width(150.dp)
                                        .pressScale(onClick = { onOpenPlaylist(playlist.url) })
                                ) {
                                    ArtImage(playlist.thumbnail, Modifier.size(150.dp), corner = 18.dp)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        playlist.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontSize = 14.sp,
                                        color = Velo.Text,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        listOfNotNull(
                                            playlist.uploader,
                                            if (playlist.streamCount > 0) "${playlist.streamCount}개" else null
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontSize = 12.sp,
                                        color = Velo.Muted2,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
                if (data.liked.isNotEmpty()) {
                    item { SectionBar("좋아요 표시한 곡") }
                    items(data.liked.take(8).distinctBy { it.id }, key = { "liked-" + it.id }) { track ->
                        Box(Modifier.padding(horizontal = ScreenPad, vertical = 4.dp)) {
                            VideoCard(
                                track = track,
                                onClick = {
                                    val index = data.liked.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                    onPlayVideo(data.liked, index)
                                },
                                onMore = { onTrackMore(track) },
                                onChannelClick = {
                                    onOpenChannel(track.channelUrl.orEmpty(), track.sourceChannel ?: track.artist)
                                },
                                showArrow = false
                            )
                        }
                    }
                }
            } else if (account is UiState.Loading) {
                item { LoadingBox() }
            } else if (account is UiState.Failed) {
                item { Box(Modifier.padding(horizontal = ScreenPad)) { NoticeBar((account as UiState.Failed).message, null) } }
            }
        }

        if (recentVideos.isNotEmpty()) {
            item { SectionBar("최근 본 영상") }
            items(recentVideos.distinctBy { it.id }, key = { "r-" + it.id }) { track ->
                Box(Modifier.padding(horizontal = ScreenPad, vertical = 4.dp)) {
                    VideoCard(
                        track = track,
                        onClick = {
                            val idx = recentVideos.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            onPlayVideo(recentVideos, idx)
                        },
                        onMore = { onTrackMore(track) },
                        onChannelClick = {
                            onOpenChannel(track.channelUrl.orEmpty(), track.sourceChannel ?: track.artist)
                        },
                        showArrow = false
                    )
                }
            }
        }
    }
}

/** A 9:16 card, as the shorts shelf looks on YouTube itself. */
@Composable
private fun ShortsCard(clip: Track, onClick: () -> Unit) {
    Box(
        Modifier
            .width(134.dp)
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(18.dp))
            .background(Velo.Surface2)
            .clickable(onClick = onClick)
    ) {
        ArtImage(clip.thumbnail, Modifier.fillMaxSize(), corner = 18.dp, iconSize = 26.dp)
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.80f))
                    )
                )
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp)
        ) {
            Text(
                clip.title,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.sp
            )
            if (clip.artist.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    clip.artist,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun QuickCategoryChip(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(Velo.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = Velo.Muted, maxLines = 1)
    }
}

/** A round channel avatar with its name and subscriber line under it. */
@Composable
private fun ChannelAvatar(channel: ChannelCard, onClick: () -> Unit) {
    Column(
        Modifier
            .width(78.dp)
            .pressScale(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ArtImage(channel.thumbnail, Modifier.size(62.dp), corner = 31.dp, iconSize = 22.dp)
        Spacer(Modifier.height(7.dp))
        Text(
            channel.name,
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        val subs = channel.subscribersText
            ?: if (channel.subscribers > 0) {
                YouTubeSource.formatCount(channel.subscribers) + "명"
            } else null
        if (subs != null) {
            Text(
                subs,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.5.sp,
                color = Velo.Muted2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** The signed-in account, or the quiet invitation to sign in, as a slim white card. */
@Composable
private fun YouTubeAccountStrip(
    signedIn: Boolean,
    name: String?,
    avatar: String?,
    onOpenLogin: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPad, vertical = 4.dp)
            .magazineCard(radius = 18.dp)
            .clickable(onClick = onOpenLogin)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (signedIn && avatar != null) {
            ArtImage(avatar, Modifier.size(36.dp), corner = 18.dp)
        } else {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(Velo.Surface2),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.YouTube, null, tint = Velo.Text, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (signedIn) name ?: "YouTube 계정" else "YouTube 계정 연결",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            if (signedIn) "계정" else "로그인",
            style = MaterialTheme.typography.labelLarge,
            color = if (signedIn) Velo.Text else Velo.Bg,
            modifier = Modifier
                .clip(CircleShape)
                .background(if (signedIn) Velo.Surface2 else Velo.Text)
                .clickable(onClick = onOpenLogin)
                .padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}
