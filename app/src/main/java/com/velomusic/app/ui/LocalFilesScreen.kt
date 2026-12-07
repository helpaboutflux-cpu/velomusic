package com.velomusic.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.LocalAudio
import com.velomusic.app.data.LocalAudioState
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatDuration

/**
 * The music files already on this phone (v2.3.0).
 *
 * The page reads the device's own audio collection through `MediaStore` and plays a row
 * straight from its `content://` address - nothing is copied into the app first. The first
 * visit asks for the audio permission; a refusal is explained in place, with the way to the
 * app's settings for a device that will not ask again, and never a silent empty list.
 */
@Composable
fun LocalFilesScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val state by vm.localAudio.collectAsStateWithLifecycle()
    val player by PlaybackManager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var asked by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        asked = true
        if (granted) vm.loadLocalAudio(force = true) else vm.setLocalAudioPermission(true)
    }

    LaunchedEffect(Unit) {
        if (LocalAudio.isGranted(context)) vm.loadLocalAudio() else vm.setLocalAudioPermission(true)
    }

    val rows = (state as? LocalAudioState.Ready)?.tracks.orEmpty()
    val shown = LocalAudio.filter(rows, query)
    val currentId = player.current?.id

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    TrackTopBlur(listState)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MagazineListInset)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 16.dp, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Velo.Surface)
                        .border(0.8.dp, Velo.Line, CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.Back, "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    "로컬 파일",
                    style = MaterialTheme.typography.headlineLarge,
                    color = Velo.Text,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        when (val now = state) {
            LocalAudioState.Permission -> item {
                PermissionCard(
                    asked = asked,
                    onAllow = { permissionLauncher.launch(LocalAudio.permissionFor()) },
                    onOpenSettings = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                )
            }

            LocalAudioState.Loading -> item {
                Text(
                    "기기 음악을 읽는 중…",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.padding(horizontal = ScreenPad, vertical = 16.dp)
                )
            }

            is LocalAudioState.Failed -> item {
                Box(Modifier.padding(horizontal = ScreenPad, vertical = 10.dp)) {
                    LocalMessage(
                        title = now.message,
                        body = "권한이 허용되어 있는지 확인하고 다시 시도해 주세요.",
                        action = "다시 읽기",
                        onAction = { vm.loadLocalAudio(force = true) }
                    )
                }
            }

            LocalAudioState.Idle -> Unit

            else -> {
                if (rows.isNotEmpty()) {
                    item {
                        SearchPill(
                            value = query,
                            placeholder = "기기 음악 검색",
                            onValueChange = { query = it },
                            onSubmit = {},
                            modifier = Modifier.padding(horizontal = ScreenPad, vertical = 8.dp),
                            trailing = {
                                if (query.isNotEmpty()) {
                                    IconAction(VeloIcons.Close, "지우기", { query = "" }, size = 16.dp, tint = Velo.Muted)
                                }
                            }
                        )
                    }
                    item {
                        Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                            LocalHeadCard(
                                count = rows.size,
                                totalSec = rows.sumOf { it.durationSec },
                                cover = rows.firstOrNull()?.thumbnail,
                                onPlay = { onPlay(rows, 0) },
                                onShuffle = { onPlay(rows.shuffled(), 0) }
                            )
                        }
                    }
                    itemsIndexed(shown, key = { _, track -> "local-" + track.id }) { index, track ->
                        Box(Modifier.padding(horizontal = ScreenPad, vertical = 4.dp)) {
                            CardSongRow(
                                track = track,
                                subtitle = listOfNotNull(
                                    track.artist,
                                    track.album,
                                    formatDuration(track.durationSec).takeIf { it.isNotBlank() }
                                ).joinToString(" · "),
                                current = track.id == currentId,
                                playing = player.playing,
                                showDivider = index != shown.lastIndex,
                                onClick = {
                                    val at = shown.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                    onPlay(shown, at)
                                },
                                onPlay = {
                                    val at = shown.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                    onPlay(shown, at)
                                },
                                onMore = { onTrackMore(track) }
                            )
                        }
                    }
                } else if (state is LocalAudioState.Ready) {
                    item {
                        EmptyBox(
                            icon = VeloIcons.Music,
                            title = "기기에 저장된 음악이 없어요",
                            body = "삼성 뮤직·파일 관리자 등으로 저장한 mp3가 있으면 여기에서 바로 재생됩니다.",
                            modifier = Modifier.padding(top = 20.dp)
                        )
                    }
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ScreenPad, vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                "다시 읽기",
                                style = MaterialTheme.typography.labelLarge,
                                color = Velo.Bg,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Velo.Text)
                                    .clickable { vm.loadLocalAudio(force = true) }
                                    .padding(horizontal = 18.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(18.dp)) }
    }
}

/** The first permission answer, and the way out of a permanent refusal. */
@Composable
private fun PermissionCard(
    asked: Boolean,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(Modifier.padding(horizontal = ScreenPad, vertical = 12.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .magazineCard(radius = 22.dp)
                .padding(18.dp)
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Velo.Surface2),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(VeloIcons.Music, null, tint = Velo.Text, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "기기 음악을 불러오려면 권한이 필요해요",
                        style = MaterialTheme.typography.titleMedium,
                        color = Velo.Text,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    if (asked) {
                        "허용하지 않으면 기기의 음악 목록을 읽을 수 없습니다. 다시 묻지 않는 기기에서는 설정에서 직접 허용해 주세요."
                    } else {
                        "이 기기에 저장된 오디오 파일만 읽습니다. 파일을 옮기거나 복사하지 않고, 있는 자리에서 바로 재생합니다."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "권한 허용",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Bg,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Text)
                            .clickable(onClick = onAllow)
                            .padding(horizontal = 18.dp, vertical = 11.dp)
                    )
                    Text(
                        "앱 설정 열기",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Text,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Surface2)
                            .clickable(onClick = onOpenSettings)
                            .padding(horizontal = 18.dp, vertical = 11.dp)
                    )
                }
            }
        }
    }
}

/** The wide card at the top of the list: how much is on the phone, and the two keys. */
@Composable
private fun LocalHeadCard(
    count: Int,
    totalSec: Long,
    cover: String?,
    onPlay: () -> Unit,
    onShuffle: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .magazineCard(radius = 24.dp)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(70.dp)) {
            ArtImage(cover, Modifier.fillMaxSize(), corner = 17.dp, iconSize = 24.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "이 기기의 음악",
                style = MaterialTheme.typography.titleLarge,
                color = Velo.Text,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                "${count}곡 · ${formatDuration(totalSec)}",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted,
                maxLines = 1
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(Velo.Text)
                        .clickable(onClick = onPlay)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(VeloIcons.Play, null, tint = Velo.Bg, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("전체 재생", style = MaterialTheme.typography.labelLarge, color = Velo.Bg)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Velo.Surface2)
                        .clickable(onClick = onShuffle),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.Shuffle, "셔플", tint = Velo.Text, modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

/** A small inline message with one key. */
@Composable
private fun LocalMessage(
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .magazineCard(radius = 18.dp)
            .padding(16.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text, fontSize = 14.sp)
        Text(body, style = MaterialTheme.typography.labelMedium, color = Velo.Muted2)
        Spacer(Modifier.height(10.dp))
        Text(
            action,
            style = MaterialTheme.typography.labelLarge,
            color = Velo.Bg,
            modifier = Modifier
                .clip(CircleShape)
                .background(Velo.Text)
                .clickable(onClick = onAction)
                .padding(horizontal = 16.dp, vertical = 9.dp)
        )
    }
}
