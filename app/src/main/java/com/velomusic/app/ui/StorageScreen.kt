package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.StorageReport
import com.velomusic.app.ui.theme.Velo

/**
 * 저장 공간: what the app keeps on this device, one row per store, with a way to clear each
 * (v2.7.0, the listener's request).
 *
 * The total is read from the files every time the page opens, and each clear is two taps -
 * the same confirmation the settings use - so a stray finger cannot empty the audio cache
 * while a song is starting.
 */
@Composable
fun StorageScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val library by vm.library.state.collectAsStateWithLifecycle()
    var rows by remember { mutableStateOf(StorageReport.items(context, vm.library.state.value)) }
    var confirming by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    TrackTopBlur(listState)

    fun refresh() {
        rows = StorageReport.items(context, vm.library.state.value)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavStackInset)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = ScreenPad, top = 14.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconAction(VeloIcons.Back, "뒤로", onBack, size = 22.dp)
                Spacer(Modifier.width(10.dp))
                Text("저장 공간", style = MaterialTheme.typography.headlineLarge, color = Velo.Text)
            }
        }

        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScreenPad, vertical = 8.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Brush.linearGradient(listOf(Velo.wash(0.10f), Velo.wash(0.035f))))
                    .padding(18.dp)
            ) {
                Text("이 기기에서 쓰는 공간", style = MaterialTheme.typography.labelLarge, color = Velo.Muted)
                Spacer(Modifier.height(4.dp))
                Text(
                    StorageReport.sizeLabel(StorageReport.total(rows)),
                    style = MaterialTheme.typography.displaySmall,
                    fontSize = 34.sp,
                    color = Velo.Text,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "재생 캐시·이미지·커버·오프라인 저장의 합계입니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
        }

        rows.forEach { row ->
            item(key = "st-" + row.id) {
                val isConfirming = confirming == row.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScreenPad, vertical = 3.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Velo.Surface)
                        .border(0.8.dp, Velo.Line, RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Velo.wash(0.07f)),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.material3.Icon(
                            when (row.id) {
                                "images" -> VeloIcons.Image
                                "covers" -> VeloIcons.Library
                                "downloads" -> VeloIcons.Download
                                else -> VeloIcons.Music
                            },
                            null,
                            tint = Velo.Text,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            row.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Velo.Text,
                            maxLines = 1
                        )
                        Text(
                            row.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            StorageReport.sizeLabel(row.bytes),
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Text,
                            maxLines = 1
                        )
                        if (row.clearable) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (isConfirming) "한 번 더" else "비우기",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isConfirming) Velo.Danger else Velo.Muted,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Velo.Surface2)
                                    .clickable {
                                        if (isConfirming) {
                                            notice = StorageReport.clear(context, row.id)
                                            confirming = null
                                            refresh()
                                        } else {
                                            confirming = row.id
                                        }
                                    }
                                    .padding(horizontal = 11.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = ScreenPad, vertical = 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "모두 비우기",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Bg,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Text)
                            .clickable {
                                var cleared = 0
                                listOf("playback", "images", "covers").forEach { id ->
                                    StorageReport.clear(context, id)
                                    cleared++
                                }
                                notice = "캐시 ${cleared}종을 비웠습니다"
                                confirming = null
                                refresh()
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                    Text(
                        "새로고침",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Text,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Surface2)
                            .clickable { refresh() }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                notice?.let { message ->
                    Spacer(Modifier.height(10.dp))
                    Text(message, style = MaterialTheme.typography.labelMedium, color = Velo.Teal)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "오프라인 저장은 보관함의 곡별 삭제로 지웁니다. 지운 캐시는 다음 재생 때 다시 채워집니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
        }
    }
}
