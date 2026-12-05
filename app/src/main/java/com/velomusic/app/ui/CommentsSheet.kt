package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.data.Track
import com.velomusic.app.net.InnerTube
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.launch

/**
 * The comments of the video that is playing, in the flat sheet of 1.5.0.
 *
 * The first page is asked for when the sheet opens and each "더 보기" asks for the next
 * with the continuation token the answer carried, exactly as the web page does. Nothing
 * is shown that YouTube did not return.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(
    track: Track,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var comments by remember(track.id) { mutableStateOf<List<InnerTube.VideoComment>>(emptyList()) }
    var continuation by remember(track.id) { mutableStateOf<String?>(null) }
    var loading by remember(track.id) { mutableStateOf(true) }
    var message by remember(track.id) { mutableStateOf<String?>(null) }

    suspend fun load(token: String?) {
        loading = true
        val page = InnerTube.comments(track.id, token)
        if (page.comments.isEmpty() && token == null) {
            message = "댓글을 불러오지 못했습니다"
        } else {
            comments = comments + page.comments
            continuation = page.continuation
            message = null
        }
        loading = false
    }

    LaunchedEffect(track.id) { load(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Velo.Surface,
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Velo.Surface3))
            }
        }
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).blockTaps()) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(
                    "댓글",
                    style = MaterialTheme.typography.titleLarge,
                    color = Velo.Text,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "$track · ${comments.size}개",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
            }
            if (loading && comments.isEmpty()) {
                LoadingBox()
            } else if (comments.isEmpty()) {
                Text(
                    message ?: "아직 댓글이 없습니다",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp)
                )
            } else {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 520.dp)) {
                    itemsIndexed(comments) { index, comment ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            ArtImage(comment.avatar, Modifier.size(34.dp), corner = 17.dp, iconSize = 14.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        comment.author,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Velo.Text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (comment.ago.isNotBlank()) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            comment.ago,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Velo.Muted2
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    comment.text,
                                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 19.sp),
                                    color = Velo.Text.copy(alpha = 0.9f)
                                )
                                if (comment.likes.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        "좋아요 ${comment.likes}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Velo.Muted2
                                    )
                                }
                            }
                        }
                        if (index != comments.lastIndex) {
                            Box(Modifier.fillMaxWidth().padding(start = 64.dp, end = 20.dp).height(0.8.dp).background(Velo.Line))
                        }
                    }
                    item {
                        if (continuation != null) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 12.dp)
                                    .clip(CircleShape)
                                    .background(Velo.Surface2)
                                    .clickable(enabled = !loading) {
                                        scope.launch { load(continuation) }
                                    }
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (loading) "불러오는 중…" else "댓글 더 보기",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Velo.Text
                                )
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
