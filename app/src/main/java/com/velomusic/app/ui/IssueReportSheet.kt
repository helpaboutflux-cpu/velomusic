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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.IssueReport
import com.velomusic.app.data.IssueReports
import com.velomusic.app.data.Track
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.ui.theme.Velo

/**
 * The report a listener files from a song's menu or the lyrics panel (v2.7.0).
 *
 * Two kinds - a song that plays wrong, or lyrics out of step - and a line of their own words.
 * Saving writes the row on this device and offers its text for the clipboard; nothing leaves
 * the phone by itself. The lyric source and the version ride along, because those are the
 * two facts that make a sync report reproducible.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IssueReportSheet(
    track: Track,
    initialKind: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var kind by remember { mutableStateOf(if (initialKind == "sync") "sync" else "song") }
    var note by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<IssueReport?>(null) }
    var copied by remember { mutableStateOf(false) }
    val lyricState by LyricsSync.state.collectAsStateWithLifecycle()
    val lyricSource = remember(track.id, lyricState) {
        if (lyricState.trackId == track.id) lyricState.lyrics?.source.orEmpty() else ""
    }

    ModalBottomSheet(
        shape = SpotCorners.Sheet,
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
                "신고하기",
                style = MaterialTheme.typography.headlineSmall,
                color = Velo.Text,
                fontWeight = FontWeight.Bold
            )
            Text(
                "이 기기에 기록해 두고, 필요할 때 복사해 보낼 수 있습니다.",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2
            )
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(SpotCorners.Card)
                    .background(Velo.wash(0.05f))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtImage(track.thumbnail, Modifier.size(46.dp), corner = 10.dp)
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
                        listOfNotNull(track.artist, lyricSource.takeIf { it.isNotBlank() }?.let { "가사 $it" })
                            .joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("무엇이 잘못됐나요?", style = MaterialTheme.typography.labelLarge, color = Velo.Muted)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportKindChip("이상한 곡", kind == "song") { kind = "song" }
                ReportKindChip("가사 싱크 오류", kind == "sync") { kind = "sync" }
            }
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .clip(SpotCorners.Card)
                    .background(Velo.Surface2)
                    .padding(12.dp)
            ) {
                if (note.isEmpty()) {
                    Text(
                        "어떤 점이 이상한지 적어 주세요 (선택) · 예: 2절부터 가사가 3초 늦어요",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Velo.Muted2
                    )
                }
                BasicTextField(
                    value = note,
                    onValueChange = { note = it.take(400) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Velo.Text),
                    cursorBrush = SolidColor(Velo.Accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(14.dp))
            val report = saved
            if (report == null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(SpotCorners.Card)
                        .background(Velo.Text)
                        .clickable {
                            saved = IssueReports.add(
                                context = context,
                                track = track,
                                kind = kind,
                                note = note,
                                lyricSource = lyricSource
                            )
                        },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "이 기기에 기록하기",
                        style = MaterialTheme.typography.titleMedium,
                        color = Velo.Bg,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                Text(
                    "기록했습니다. 아래 내용을 복사해 보내면 원인을 찾는 데 도움이 됩니다.",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Teal
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(SpotCorners.Card)
                        .background(Velo.Surface2)
                        .padding(11.dp)
                ) {
                    Text(
                        report.text(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (copied) "복사했습니다" else "내용 복사",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Bg,
                        modifier = Modifier
                            .clip(SpotCorners.Thumb)
                            .background(Velo.Text)
                            .clickable {
                                IssueReports.copy(context, report)
                                copied = true
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                    Text(
                        "닫기",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Text,
                        modifier = Modifier
                            .clip(SpotCorners.Thumb)
                            .background(Velo.Surface2)
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReportKindChip(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = if (active) Velo.Bg else Velo.Text,
        maxLines = 1,
        modifier = Modifier
            .clip(SpotCorners.Thumb)
            .background(if (active) Velo.Text else Velo.Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 9.dp)
    )
}
