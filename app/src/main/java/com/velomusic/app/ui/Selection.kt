package com.velomusic.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track
import com.velomusic.app.ui.theme.Velo

/**
 * Long-press multi-selection, shared by the pages that list songs.
 *
 * A long press on a row starts it: the row shows a tick, the page's title turns into a
 * count, and the bar at the foot carries the four things that can be done with a handful
 * of songs at once - playlist, queue, like, more. Taps now toggle rows instead of playing
 * them, until the selection is left (v2.5.0).
 */
class SelectionState {
    var active by mutableStateOf(false)
        private set
    var ids by mutableStateOf<Set<String>>(emptySet())
        private set

    fun begin(track: Track) {
        active = true
        ids = setOf(track.id)
    }

    fun toggle(track: Track) {
        if (!active) return
        ids = if (track.id in ids) ids - track.id else ids + track.id
        if (ids.isEmpty()) active = false
    }

    fun clear() {
        active = false
        ids = emptySet()
    }

    fun holds(track: Track): Boolean = active && track.id in ids
}

/** The bar at the foot of a page while rows are selected. */
@Composable
fun SelectionBar(
    count: Int,
    onAddToPlaylist: () -> Unit,
    onPlayNext: () -> Unit,
    onLike: () -> Unit,
    onMore: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    /** "추천 안 함" for the songs held, when the page is a recommendation shelf (v2.15.0). */
    onBlock: (() -> Unit)? = null
) {
    AnimatedVisibility(
        visible = count > 0,
        enter = slideInVertically(tween(240, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it } + fadeIn(tween(200)),
        exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(160)),
        modifier = modifier
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Velo.Surface)
                    .border(0.8.dp, Velo.Line, RoundedCornerShape(22.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${count}곡 선택",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onCancel)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
                Spacer(Modifier.weight(1f))
                SelectionKey(VeloIcons.Plus, "플레이리스트", onAddToPlaylist)
                Spacer(Modifier.width(6.dp))
                SelectionKey(VeloIcons.Queue, "다음 순서", onPlayNext)
                Spacer(Modifier.width(6.dp))
                SelectionKey(VeloIcons.Heart, "좋아요", onLike)
                Spacer(Modifier.width(6.dp))
                if (onBlock != null) {
                    SelectionKey(VeloIcons.Filter, "추천 안 함", onBlock)
                    Spacer(Modifier.width(6.dp))
                }
                SelectionKey(VeloIcons.More, "더보기", onMore)
            }
        }
    }
}

@Composable
private fun SelectionKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Velo.Surface2)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, tint = Velo.Text, modifier = Modifier.size(17.dp))
    }
}

/**
 * The blurred toast the bulk add answers with: "3곡을 ‘밤 드라이브’에 추가했습니다."
 *
 * Blurred glass over the page instead of the platform's small grey strip, so the message is
 * read where the finger already is (v2.5.0).
 */
@Composable
fun BlurToast(
    text: String?,
    onGone: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = !text.isNullOrBlank(),
        enter = fadeIn(tween(220)) + slideInVertically(tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it / 2 },
        exit = fadeOut(tween(240)) + slideOutVertically(tween(240)) { it / 2 },
        modifier = modifier
    ) {
        LaunchedEffect(text) {
            if (!text.isNullOrBlank()) {
                kotlinx.coroutines.delay(2_400)
                onGone()
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Velo.Glass)
                .blur(0.2.dp)
                .border(0.8.dp, Velo.Line, RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(VeloIcons.Check, null, tint = Velo.Text, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                text.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = Velo.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** The sheet a bulk add opens: one row per playlist, and the new one at the top. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PlaylistPickerSheet(
    playlists: List<Playlist>,
    onPick: (Playlist) -> Unit,
    onCreate: () -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
        ) {
            Text(
                "플레이리스트에 추가",
                style = MaterialTheme.typography.titleLarge,
                color = Velo.Text,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Velo.Surface2)
                    .clickable(onClick = onCreate)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Plus, null, tint = Velo.Text, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(10.dp))
                Text("새 재생목록", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            }
            Spacer(Modifier.height(6.dp))
            androidx.compose.foundation.lazy.LazyColumn(Modifier.height(320.dp)) {
                // v2.15.13: 개수와 접근이 같은 스냅샷을 보게 하고 경계는 건너뛴다.
                val rows = playlists
                items(rows.size) { index ->
                    val playlist = rows.getOrNull(index) ?: return@items
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPick(playlist) }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            playlist.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = Velo.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${playlist.tracks.size}곡",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2
                        )
                    }
                }
            }
        }
    }
}
