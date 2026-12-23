package com.velomusic.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.AlbumPage
import com.velomusic.app.data.Albums
import com.velomusic.app.data.SavedAlbum
import com.velomusic.app.data.Track
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatTime
import kotlinx.coroutines.launch

/**
 * One album, from the song on the player or from 보관함 (v2.15.0).
 *
 * The listener asked for the record behind the song that is playing: `앨범 보기` on the
 * player opens this page, which finds the album's rows in the same catalogue the app
 * searches with, shows the whole record and plays it in its own order. The key at the top
 * keeps the album in 보관함 - per profile, and with the profile's own account when one is
 * connected - and turns to `저장됨` once it is there.
 */
@Composable
fun AlbumScreen(
    vm: MainViewModel,
    artist: String,
    album: String,
    seed: Track? = null,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val library by vm.library.state.collectAsStateWithLifecycle()
    val key = Albums.keyOf(artist, album)
    val savedAlbum = library.albums.firstOrNull { it.id == key }
    var page by remember(key) { mutableStateOf<AlbumPage?>(savedAlbum?.let {
        AlbumPage(title = it.title, artist = it.artist, cover = it.cover, tracks = it.tracks, fromCatalogue = true)
    }) }
    var loading by remember(key) { mutableStateOf(page == null) }

    LaunchedEffect(key) {
        if (page != null) return@LaunchedEffect
        loading = true
        page = runCatching { Albums.load(artist, album, seed) }.getOrNull()
        loading = false
    }

    val shown = page
    val tracks = shown?.tracks.orEmpty()
    val title = shown?.title?.ifBlank { album } ?: album.ifBlank { seed?.album.orEmpty() }
    val singer = shown?.artist?.ifBlank { artist } ?: artist.ifBlank { seed?.artist.orEmpty() }
    val cover = shown?.cover ?: savedAlbum?.cover ?: seed?.thumbnail

    // The page's own entrance (v2.15.1): the header, the cover block and the keys rise in
    // one after another on the water-flow settle curve, and the track rows follow when the
    // album's songs arrive. The clock is read inside the layers, so the move costs no
    // recomposition.
    val entrance = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        entrance.snapTo(0f)
        entrance.animateTo(1f, tween(680, easing = FlowSettleEase))
    }
    val listAppear = remember(key) { Animatable(0f) }
    LaunchedEffect(key, tracks.isNotEmpty()) {
        listAppear.snapTo(0f)
        if (tracks.isNotEmpty()) listAppear.animateTo(1f, tween(620, easing = FlowSettleEase))
    }
    fun Modifier.riseStage(stage: Int, distance: Float = 18f): Modifier = graphicsLayer {
        val start = (stage * 0.07f).coerceAtMost(0.45f)
        val local = ((entrance.value - start) / 0.55f).coerceIn(0f, 1f)
        val p = WaterFlow.cubicBezier(0.2f, 0f, 0f, 1f, local)
        alpha = p
        translationY = (1f - p) * distance.dp.toPx()
        val s = 0.97f + 0.03f * p
        scaleX = s
        scaleY = s
    }
    fun Modifier.riseRow(index: Int): Modifier = graphicsLayer {
        val start = (index * 0.045f).coerceAtMost(0.4f)
        val local = ((listAppear.value - start) / 0.6f).coerceIn(0f, 1f)
        val p = WaterFlow.cubicBezier(0.2f, 0f, 0f, 1f, local)
        alpha = p
        translationY = (1f - p) * 14.dp.toPx()
    }

    LazyColumn(
        Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 40.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().riseStage(0)
                    .padding(start = 12.dp, end = ScreenPad, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(Velo.Surface)
                        .pressScale(onClick = onBack, scale = 0.92f),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.Back, contentDescription = "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    "앨범",
                    style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp, letterSpacing = (-1.0).sp),
                    color = Velo.Text
                )
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().riseStage(1)
                    .padding(horizontal = ScreenPad, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtImage(cover, Modifier.size(118.dp), corner = 16.dp, tier = Thumbs.Tier.LARGE)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp),
                        color = Velo.Text,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        singer,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Velo.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        if (tracks.isEmpty()) "곡을 찾는 중…" else "${tracks.size}곡" +
                            if (shown?.year != null) " · ${shown.year}" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2,
                        maxLines = 1
                    )
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().riseStage(2)
                    .padding(horizontal = ScreenPad),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val playable = tracks.isNotEmpty()
                // Velo motion button (v2.15.4): the one mint teal primary action of the page.
                VeloFlowButton(
                    text = "전체 재생",
                    onClick = { if (playable) onPlay(tracks, 0, title) },
                    primary = true,
                    enabled = playable,
                    arrow = true
                )
                AlbumKey("셔플", filled = false, enabled = playable) {
                    if (playable) onPlay(tracks.shuffled(), 0, title)
                }
                AlbumSaveKey(
                    saved = savedAlbum != null,
                    enabled = true
                ) {
                    val albumPage = shown ?: AlbumPage(title = title, artist = singer, cover = cover, tracks = tracks)
                    if (savedAlbum != null) {
                        vm.library.removeAlbum(albumPage.key)
                    } else {
                        scope.launch { vm.library.saveAlbum(albumPage.asSaved()) }
                    }
                }
            }
        }
        if (loading && tracks.isEmpty()) {
            item {
                Text(
                    "앨범의 곡을 불러오는 중…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.padding(horizontal = ScreenPad, vertical = 18.dp)
                )
            }
        }
        if (!loading && tracks.isEmpty()) {
            item {
                Text(
                    "이 앨범의 곡을 찾지 못했습니다. 기기에 저장된 곡만 보여 줍니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.padding(horizontal = ScreenPad, vertical = 18.dp)
                )
            }
        }
        itemsIndexed(tracks, key = { index, track -> track.id + "-" + index }) { index, track ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .riseRow(index)
                    .pressScale(onClick = { onPlay(tracks, index, title) }, scale = 0.985f)
                    .padding(horizontal = ScreenPad, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    (index + 1).toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.width(24.dp)
                )
                ArtImage(track.thumbnail ?: cover, Modifier.size(42.dp), corner = 10.dp, iconSize = 16.dp)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        track.artist,
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (track.durationSec > 0) formatTime(track.durationSec * 1000) else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
        }
        item {
            Text(
                "앨범을 보관함에 저장하면 이 프로필의 보관함에 남고, LK 계정이 연결돼 있으면 계정에도 함께 저장됩니다.",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                modifier = Modifier.padding(horizontal = ScreenPad, vertical = 20.dp)
            )
        }
    }
}

@Composable
private fun AlbumKey(label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(
        targetValue = if (filled && enabled) Velo.Text else Velo.Surface2,
        animationSpec = tween(260),
        label = "albumKeyBg"
    )
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> Velo.Muted2
            filled -> Velo.Bg
            else -> Velo.Text
        },
        animationSpec = tween(220),
        label = "albumKeyFg"
    )
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = fg,
        maxLines = 1,
        modifier = Modifier
            .clip(SpotCorners.Card)
            .background(bg)
            .pressScale(onClick = onClick, enabled = enabled, scale = 0.94f)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    )
}

/**
 * The 보관함 save key with its own feedback (v2.15.1): saving gives the key a small spring
 * pop, its colours cross over and the label trades "보관함에 저장" for "저장됨" with a tick
 * sliding in. Removing it plays the same move back.
 */
@Composable
private fun AlbumSaveKey(saved: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val pop = remember { Animatable(1f) }
    LaunchedEffect(saved) {
        pop.snapTo(0.92f)
        pop.animateTo(1.07f, spring(dampingRatio = 0.5f, stiffness = 520f))
        pop.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 420f))
    }
    val bg by animateColorAsState(
        targetValue = if (saved) Velo.Surface2 else Velo.Text,
        animationSpec = tween(300),
        label = "albumSaveBg"
    )
    val fg by animateColorAsState(
        targetValue = if (saved) Velo.Text else Velo.Bg,
        animationSpec = tween(260),
        label = "albumSaveFg"
    )
    Box(
        Modifier
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .clip(SpotCorners.Card)
            .background(bg)
            .pressScale(onClick = onClick, enabled = enabled, scale = 0.94f)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = saved,
            transitionSpec = {
                (fadeIn(tween(240)) + scaleIn(initialScale = 0.82f))
                    .togetherWith(fadeOut(tween(140)) + scaleOut(targetScale = 0.9f))
            },
            label = "albumSaveLabel"
        ) { isSaved ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isSaved) {
                    Icon(VeloIcons.Check, null, tint = fg, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    if (isSaved) "저장됨" else "보관함에 저장",
                    style = MaterialTheme.typography.labelLarge,
                    color = fg,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * One kept album on 보관함's shelf: the record's cover, its name and the artist.
 * A long press takes it out of the library (the page's own 저장됨 key does the same).
 * [modifier] carries the shelf's own placement/removal animation (v2.15.1).
 */
@Composable
fun SavedAlbumCard(
    album: SavedAlbum,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    width: androidx.compose.ui.unit.Dp = 132.dp,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .width(width)
            .animateContentSize()
            .pressScale(onClick = onClick, onLongClick = onRemove)
    ) {
        ArtImage(album.cover ?: album.tracks.firstOrNull()?.thumbnail, Modifier.size(width), corner = 16.dp, tier = Thumbs.Tier.LARGE)
        Spacer(Modifier.height(8.dp))
        Text(
            album.title,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.5.sp),
            color = Velo.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            "${album.artist} · ${album.trackCount}곡",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
