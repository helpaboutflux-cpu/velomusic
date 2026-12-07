package com.velomusic.app.ui

import android.os.Build
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.MoodPages
import com.velomusic.app.data.PlaylistCard
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.MoodArt
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** What one mood's page holds: its songs and the playlists that fit it. */
data class MoodFeed(
    val tracks: List<Track> = emptyList(),
    val playlists: List<PlaylistCard> = emptyList()
) {
    val isEmpty: Boolean get() = tracks.isEmpty() && playlists.isEmpty()
}

/**
 * One mood, on a page of its own (v2.2.0).
 *
 * The search home's mood cards used to pour their words into the search field, which threw
 * the listener into a literal result list. This page is built for the mood instead: its
 * cover is a real album cover the catalogue answered for it, its songs are the catalogue's
 * answer, and the playlists other listeners made for the same feeling sit under them.
 */
@Composable
fun MoodScreen(
    vm: MainViewModel,
    key: String,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenPlaylist: (PlaylistCard) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val page = MoodPages.of(key)
    if (page == null) {
        EmptyBox(VeloIcons.Music, "분위기를 찾지 못했습니다", "검색 홈으로 돌아가 다시 골라 보세요.")
        return
    }
    val player by PlaybackManager.state.collectAsStateWithLifecycle()
    val feed by produceState<MoodFeed?>(initialValue = null, key) {
        value = withContext(Dispatchers.IO) {
            val music = runCatching {
                withTimeout(14_000) { ITunes.search(page.query, 30) }
            }.getOrDefault(emptyList())
            val lists = runCatching {
                withTimeout(12_000) {
                    YouTubeSource.search(page.query, YouTubeSource.Filter.PLAYLISTS).playlists
                }
            }.getOrDefault(emptyList())
            MoodFeed(tracks = music, playlists = lists)
        }
    }
    val art by produceState<String?>(initialValue = MoodArt.cached(page.query), key) {
        value = MoodArt.resolve(page.query)
    }
    val cover = art ?: feed?.tracks?.firstOrNull()?.thumbnail
    val palette = rememberArtworkPalette(cover)
    val pageBg = if (Velo.isDark) Color(0xFF0A0A0D) else Color.White
    val ink = Velo.Text
    val bleed = statusBarBleed()
    val songs = feed?.tracks.orEmpty()
    val lists = feed?.playlists.orEmpty()
    val playingHere = player.playing && player.current != null && songs.any { it.id == player.current?.id }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    TrackTopBlur(listState)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val topH = maxHeight * 0.40f + bleed
        val mono = if (Velo.isDark) 0.55f else 0.32f
        Box(
            Modifier
                .fillMaxWidth()
                .height(maxHeight + bleed)
                .offset(y = -bleed)
                .background(pageBg)
        )
        // One colour of the mood's own cover, from the status bar to the page.
        Box(
            Modifier
                .fillMaxWidth()
                .height(topH)
                .offset(y = -bleed)
                .clipToBounds()
        ) {
            if (cover != null) {
                ArtImage(
                    cover,
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.25f
                            scaleY = 1.25f
                            alpha = if (Velo.isDark) 0.55f else 0.7f
                        }
                        .then(
                            if (Build.VERSION.SDK_INT >= 31) {
                                Modifier.blur(60.dp, edgeTreatment = androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)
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
                            0f to lerp(pageBg, palette.accent, mono * 0.5f),
                            0.55f to pageBg.copy(alpha = 0.55f),
                            1f to pageBg
                        )
                    )
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = NavStackInset)
        ) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Row (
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
                    }
                    Spacer(Modifier.height(10.dp))
                    Column(Modifier.padding(horizontal = 22.dp)) {
                        Text(
                            "분위기",
                            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.sp),
                            color = ink.copy(alpha = 0.5f),
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            page.label,
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontSize = 38.sp,
                                lineHeight = 44.sp,
                                letterSpacing = (-1.4).sp
                            ),
                            color = ink,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            page.blurb,
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 14.sp,
                            color = ink.copy(alpha = 0.55f)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            listOfNotNull(
                                if (songs.isNotEmpty()) "${songs.size}곡" else null,
                                if (lists.isNotEmpty()) "플레이리스트 ${lists.size}개" else null
                            ).joinToString(" · ").ifBlank { "모으는 중" },
                            style = MaterialTheme.typography.labelMedium,
                            color = ink.copy(alpha = 0.45f)
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier
                                .weight(1f)
                                .height(52.dp)
                                .clip(CircleShape)
                                .background(ink)
                                .clickable(enabled = songs.isNotEmpty()) {
                                    if (playingHere) PlaybackManager.toggle() else onPlay(songs, 0)
                                }
                                .padding(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (playingHere) VeloIcons.Pause else VeloIcons.Play,
                                contentDescription = "재생",
                                tint = Velo.Bg,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (playingHere) "일시정지" else "전체 재생",
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 15.sp,
                                color = Velo.Bg,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Velo.Surface)
                                .clickable(enabled = songs.isNotEmpty()) { onPlay(songs.shuffled(), 0) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Shuffle, "셔플", tint = ink, modifier = Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }

            if (feed == null) {
                item { LoadingBox() }
            } else if (feed!!.isEmpty) {
                item {
                    EmptyBox(
                        VeloIcons.Music,
                        "이 분위기의 곡을 찾지 못했어요",
                        "잠시 뒤 다시 열거나 다른 분위기를 골라 보세요."
                    )
                }
            } else {
                if (songs.isNotEmpty()) {
                    item { SectionBar("음악", subtitle = "${songs.size}곡") }
                    items(songs.distinctBy { it.id }, key = { "mood-" + it.id }) { track ->
                        val current = track.id == player.current?.id
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .pressScale(
                                    onClick = {
                                        val index = songs.indexOf(track).coerceAtLeast(0)
                                        if (current && !player.playing) PlaybackManager.toggle()
                                        else onPlay(songs, index)
                                    },
                                    scale = 0.99f
                                )
                                .padding(horizontal = ScreenPad, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                ArtImage(track.thumbnail, Modifier.size(52.dp), corner = 12.dp)
                                if (current) {
                                    NowPlayingOverlay(player.playing, corner = 12.dp, modifier = Modifier.size(52.dp))
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    track.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 15.sp,
                                    color = if (current) Velo.Muted2 else ink,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    track.artist,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontSize = 12.sp,
                                    color = ink.copy(alpha = 0.45f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (track.durationSec > 0) {
                                Text(
                                    formatDuration(track.durationSec),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ink.copy(alpha = 0.4f)
                                )
                            }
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
                if (lists.isNotEmpty()) {
                    item {
                        SectionBar(
                            "이 분위기의 플레이리스트",
                            subtitle = "${lists.size}개"
                        )
                    }
                    items(lists.distinctBy { it.url }, key = { "moodpl-" + it.url }) { card ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.66f else 0.72f))
                                .clickable { onOpenPlaylist(card) }
                                .padding(start = 8.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtImage(card.thumbnail, Modifier.size(54.dp), corner = 12.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    card.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 14.5.sp,
                                    color = ink,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOfNotNull(
                                        card.uploader?.takeIf { it.isNotBlank() },
                                        if (card.streamCount > 0) "${card.streamCount}곡" else null
                                    ).joinToString(" · ").ifBlank { "플레이리스트" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ink.copy(alpha = 0.5f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(VeloIcons.ChevronRight, null, tint = ink.copy(alpha = 0.35f), modifier = Modifier.size(16.dp))
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}
