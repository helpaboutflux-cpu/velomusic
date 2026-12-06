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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.BlockStore
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.theme.Velo

/**
 * The songs and artists the listener asked never to hear from a recommendation.
 * Everything here was blocked on purpose, so nothing is removed quietly: each row names
 * what it blocks and its arrow puts it back.
 */
@Composable
fun BlocklistSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { BlockStore.get(context) }
    val blocked by store.state.collectAsStateWithLifecycle()

    Column(modifier.fillMaxWidth()) {
        Text(
            "추천에서 제외한 곡과 아티스트",
            style = MaterialTheme.typography.titleMedium,
            color = Velo.Text
        )
        Text(
            if (blocked.isEmpty) {
                "아직 없습니다. 곡의 더보기에서 \"이 노래 추천 안 함\"을 고르면 여기에 모입니다."
            } else {
                "이 곡과 아티스트는 자동 재생·홈 추천·오늘의 믹스에 다시 나오지 않습니다."
            },
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            modifier = Modifier.padding(top = 3.dp)
        )
        if (blocked.artists.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            blocked.artists.sorted().forEach { name ->
                BlockRow(
                    title = name,
                    subtitle = "아티스트",
                    icon = VeloIcons.Person
                ) { store.unblockArtist(name) }
            }
        }
        if (blocked.tracks.isNotEmpty()) {
            Spacer(Modifier.height(if (blocked.artists.isEmpty()) 10.dp else 6.dp))
            blocked.rows().forEach { (id, label) ->
                BlockRow(
                    title = label.substringBefore('|').ifBlank { id },
                    subtitle = label.substringAfter('|', "").ifBlank { "곡" },
                    icon = VeloIcons.Music
                ) { store.unblockTrack(id) }
            }
        }
    }
}

@Composable
private fun BlockRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onRemove: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Velo.Surface2)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Velo.Muted, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 13.5.sp,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2, maxLines = 1)
        }
        Text(
            "해제",
            style = MaterialTheme.typography.labelLarge,
            color = Velo.Text,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onRemove)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

/** The switch for the moving artwork behind the player. */
@Composable
fun CanvasMotionSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val on by settings.canvasMotion.collectAsStateWithLifecycle()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("움직이는 커버 (Canvas)", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Text(
                if (on) {
                    "재생 화면의 앨범 아트가 천천히 흐르고 빛이 지나갑니다. 배터리를 아끼려면 끌 수 있습니다."
                } else {
                    "커버는 정지 이미지로 흐려지기만 합니다."
                },
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                maxLines = 3
            )
        }
        Spacer(Modifier.width(12.dp))
        ToggleDot(on = on) { settings.setCanvasMotion(!on) }
    }
}

/**
 * Velo Connect, in the settings screen's own place.
 *
 * The switches and the card live in [VeloConnectSection]; this keeps the settings page's
 * section list unchanged while the panel itself grew (rename, home toggle, queue).
 */
@Composable
fun RemotePlaybackSection(modifier: Modifier = Modifier) {
    VeloConnectSection(modifier)
}

/** A switch that slides, drawn here so the settings rows share one look. */
@Composable
private fun ToggleDot(on: Boolean, onToggle: () -> Unit) {
    Box(
        Modifier
            .width(52.dp)
            .height(30.dp)
            .clip(CircleShape)
            .background(if (on) Velo.Text else Velo.Surface3)
            .clickable(onClick = onToggle)
    ) {
        Box(
            Modifier
                .padding(3.dp)
                .offset(x = if (on) 22.dp else 0.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(if (on) Velo.Bg else Velo.Muted2)
        )
    }
}
