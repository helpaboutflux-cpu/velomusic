package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.LibraryStart
import com.velomusic.app.data.PlaylistBackdrop
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.theme.Velo

/**
 * 플레이리스트 배경 (v2.2.0): the filed under a playlist's cover, two ways.
 *
 * 상단 블러 is the page the app has drawn until now - the cover itself, blurred. 단색
 * 그라데이션 is the listener's alternative: one colour pulled from the artwork, laid down as
 * a single-hue gradient so the page does not show a picture below the cover.
 */
@Composable
fun PlaylistBackdropSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val current by settings.playlistBackdrop.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth()) {
        Text("커버 아래 배경", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Text(
            "재생목록·좋아요·최근 기록 페이지에서 커버 아래를 채우는 방식입니다.",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            maxLines = 3
        )
        Spacer(Modifier.height(8.dp))
        PlaylistBackdrop.entries.forEach { option ->
            val selected = option == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Velo.wash(0.06f) else Velo.Surface2.copy(alpha = 0f))
                    .clickable { settings.setPlaylistBackdrop(option) }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 14.sp,
                        color = Velo.Text
                    )
                    Text(
                        option.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    Modifier
                        .width(20.dp)
                        .height(20.dp)
                        .clip(CircleShape)
                        .background(if (selected) Velo.Text else Velo.Surface3)
                        .border(
                            1.dp,
                            if (selected) Velo.Text else Velo.Line,
                            CircleShape
                        )
                )
            }
        }
    }
}

/**
 * 보관함 기본 탭 (v2.2.0): which shelf the library opens on.
 *
 * The listener can keep the last shelf they were on, or always land on 음악 or 전체. The
 * choice is read when the library is composed, so it applies the next time it opens.
 */
@Composable
fun LibraryStartSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val current by settings.libraryStart.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth()) {
        Text("보관함 기본 탭", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Text(
            "보관함을 열 때 어느 탭에서 시작할지 고릅니다.",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            maxLines = 2
        )
        Spacer(Modifier.height(8.dp))
        LibraryStart.entries.forEach { option ->
            val selected = option == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Velo.wash(0.06f) else Velo.Surface2.copy(alpha = 0f))
                    .clickable { settings.setLibraryStart(option) }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 14.sp,
                        color = Velo.Text
                    )
                    Text(
                        option.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    Modifier
                        .width(20.dp)
                        .height(20.dp)
                        .clip(CircleShape)
                        .background(if (selected) Velo.Text else Velo.Surface3)
                        .border(
                            1.dp,
                            if (selected) Velo.Text else Velo.Line,
                            CircleShape
                        )
                )
            }
        }
    }
}
