package com.velomusic.app.ui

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.TvCommands
import com.velomusic.app.data.TvConnect
import com.velomusic.app.data.TvLinkState
import com.velomusic.app.data.TvProtocol
import com.velomusic.app.data.TvRoomCode
import com.velomusic.app.data.TvStatus
import com.velomusic.app.data.TvTrack
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.PlayerState
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatTime
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Velo Connect `TV와 연결` (v2.15.36).
 *
 * The phone pairs with the VeloMusic TV web app over a Supabase Realtime Broadcast room
 * named by the TV's eight-character code. While paired the panel is the TV's own remote:
 * the song the TV is on, its playhead, transport keys, volume, and a key that sends the song
 * this phone is playing over to the TV's screen.
 *
 * No emojis, the app's own icons and palette: the same Surface / Line cards the Velo Connect
 * card uses on the home screen.
 */

/** The `TV와 연결` row inside 나 탭 → Velo Connect. */
@Composable
internal fun TvConnectEntry(link: TvLinkState, onOpen: () -> Unit) {
    val context = LocalContext.current
    val remembered = remember(link.status, link.room) { TvConnect.rememberedRoom(context) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, RoundedCornerShape(20.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Velo.Accent.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(VeloIcons.Tv, "TV와 연결", tint = Velo.Text, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "TV와 연결",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                when (link.status) {
                    TvStatus.CONNECTED -> link.badge
                    TvStatus.CONNECTING -> "연결 중..."
                    TvStatus.DISCONNECTED ->
                        if (remembered != null) "마지막 코드 ${TvRoomCode.format(remembered)} · 다시 연결"
                        else "TV에 표시된 8자리 코드로 연결"
                },
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(18.dp))
    }
}

/** The connect screen and, once paired, the live remote control panel. */
@Composable
fun TvConnectPanel(onBack: () -> Unit) {
    val context = LocalContext.current
    val link by TvConnect.state.collectAsStateWithLifecycle()
    val player by PlaybackManager.state.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    var inputError by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var remembered by remember { mutableStateOf(TvConnect.rememberedRoom(context)) }

    // Opening the panel with a room already known fills the field so 다시 연결 is one tap.
    LaunchedEffect(Unit) {
        if (input.isEmpty()) {
            val start = link.room.ifEmpty { remembered.orEmpty() }
            if (start.isNotEmpty()) input = TvRoomCode.format(start)
        }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3_200)
            notice = null
        }
    }

    fun connect(raw: String) {
        val code = TvRoomCode.normalize(raw)
        if (code == null) {
            inputError = "8자리 코드를 찾지 못했습니다. TV에 표시된 코드를 확인하세요."
            return
        }
        inputError = null
        notice = null
        input = TvRoomCode.format(code)
        TvConnect.connect(context, raw)
        remembered = TvConnect.rememberedRoom(context)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp)
            .navigationBarsPadding()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Velo.Surface2)
                    .border(0.8.dp, Velo.Line, CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.Back, "뒤로", tint = Velo.Text, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                "TV와 연결",
                style = MaterialTheme.typography.headlineSmall,
                color = Velo.Text,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TvStatusBadge(link)
        }

        Spacer(Modifier.height(6.dp))
        Text(
            if (link.status == TvStatus.CONNECTED) {
                "TV에서 재생 중인 곡을 이 폰에서 바로 조종합니다."
            } else {
                "TV에서 VeloMusic TV를 연 뒤 설정에 표시되는 8자리 코드를 입력하세요. TV의 연결 주소를 그대로 붙여넣어도 됩니다."
            },
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2
        )

        if (link.status == TvStatus.CONNECTED) {
            Spacer(Modifier.height(14.dp))
            TvRemotePanel(link = link, player = player, notice = notice, onNotice = { notice = it })
        } else {
            Spacer(Modifier.height(14.dp))
            TvConnectForm(
                link = link,
                input = input,
                onInput = { input = it; inputError = null },
                inputError = inputError,
                remembered = remembered,
                onConnect = { connect(input) },
                onQuickConnect = { code -> input = TvRoomCode.format(code); connect(code) }
            )
        }
    }
}

@Composable
private fun TvStatusBadge(link: TvLinkState) {
    val dot = when (link.status) {
        TvStatus.CONNECTED -> Velo.Teal
        TvStatus.CONNECTING -> Velo.Muted
        TvStatus.DISCONNECTED -> Velo.Muted2
    }
    Row(
        Modifier
            .clip(CircleShape)
            .background(Velo.Surface2)
            .border(0.8.dp, Velo.Line, CircleShape)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(5.dp))
        Text(
            link.badge,
            style = MaterialTheme.typography.labelSmall,
            color = if (link.status == TvStatus.CONNECTED) Velo.Text else Velo.Muted,
            maxLines = 1
        )
    }
}

@Composable
private fun TvConnectForm(
    link: TvLinkState,
    input: String,
    onInput: (String) -> Unit,
    inputError: String?,
    remembered: String?,
    onConnect: () -> Unit,
    onQuickConnect: (String) -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Velo.Surface)
            .border(0.8.dp, if (inputError != null) Velo.Danger else Velo.Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp)
    ) {
        if (input.isEmpty()) {
            Text("예: ABCD-2345 또는 remote 링크", style = MaterialTheme.typography.bodyMedium, color = Velo.Muted2)
        }
        BasicTextField(
            value = input,
            onValueChange = onInput,
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = Velo.Text, letterSpacing = 1.2.sp),
            cursorBrush = SolidColor(Velo.Accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onConnect() }),
            modifier = Modifier.fillMaxWidth()
        )
    }
    inputError?.let {
        Spacer(Modifier.height(6.dp))
        Text(it, style = MaterialTheme.typography.labelMedium, color = Velo.Danger)
    }

    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MePill(if (link.status == TvStatus.CONNECTING) "다시 연결" else "연결", filled = true) { onConnect() }
        if (link.status == TvStatus.CONNECTING) {
            MePill("취소", filled = false) { TvConnect.disconnect() }
        }
    }

    if (link.status == TvStatus.CONNECTING) {
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Velo.Surface)
                .border(0.8.dp, Velo.Line, RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Text(
                "TV에 연결하는 중",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                color = Velo.Muted2
            )
            Spacer(Modifier.height(4.dp))
            Text(
                TvRoomCode.format(link.room),
                style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = 3.sp),
                color = Velo.Text,
                fontWeight = FontWeight.Bold
            )
            Text(
                if (link.retrying) "TV와의 연결이 잠시 끊겨 다시 연결하고 있습니다."
                else "TV에서 VeloMusic TV가 이 코드로 열려 있는지 확인하세요.",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2
            )
        }
    }

    link.error?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, style = MaterialTheme.typography.labelMedium, color = Velo.Danger)
    }

    val last = remembered
    if (last != null) {
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Velo.Surface)
                .border(0.8.dp, Velo.Line, RoundedCornerShape(18.dp))
                .clickable { onQuickConnect(last) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(VeloIcons.Clock, null, tint = Velo.Muted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("마지막 연결 코드", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
                Text(
                    TvRoomCode.format(last),
                    style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 1.6.sp),
                    color = Velo.Text,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text("다시 연결", style = MaterialTheme.typography.labelLarge, color = Velo.Text)
            Spacer(Modifier.width(4.dp))
            Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(16.dp))
        }
    }

    Spacer(Modifier.height(12.dp))
    Text(
        "TV의 지금 재생 화면에 있는 폰 연결 버튼을 누르면 코드와 QR이 나옵니다. 같은 와이파이가 아니어도 인터넷만 연결돼 있으면 동작합니다.",
        style = MaterialTheme.typography.labelSmall,
        color = Velo.Muted2
    )
}

/** The live remote: what the TV is on, its playhead, the keys, volume and 폰 -> TV. */
@Composable
private fun TvRemotePanel(
    link: TvLinkState,
    player: PlayerState,
    notice: String?,
    onNotice: (String?) -> Unit
) {
    val context = LocalContext.current
    val tv = link.state
    val track = tv?.track
    val duration = tv?.durationMs?.takeIf { it > 0L } ?: track?.durationMs ?: 0L
    val playing = tv?.playing == true

    // The TV broadcasts its state every few seconds while playing; between broadcasts the
    // playhead moves locally from the last position so the time and the bar stay honest.
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(link.status, playing, tv?.positionMs, link.lastStateAt) {
        while (playing && link.status == TvStatus.CONNECTED) {
            tick = System.currentTimeMillis()
            delay(250)
        }
    }
    val shownPos = when {
        tv == null -> 0L
        !playing -> tv.positionMs
        else -> {
            val advanced = tv.positionMs + (tick - link.lastStateAt).coerceAtLeast(0L)
            if (duration > 0L) advanced.coerceAtMost(duration) else advanced
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Velo.Surface)
                .border(0.8.dp, Velo.Line, RoundedCornerShape(22.dp))
                .padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    ArtImage(track?.cover, Modifier.size(64.dp), corner = 14.dp, iconSize = 22.dp)
                    if (playing) {
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(Velo.Bg.copy(alpha = 0.82f))
                                .padding(3.dp)
                        ) {
                            PlayingBars(color = Velo.Accent, animate = LocalTabActive.current && rememberScreenActive())
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track?.title?.takeIf { it.isNotBlank() } ?: "TV에서 재생 중인 곡이 없습니다",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                        color = if (track != null) Velo.Text else Velo.Muted2,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOfNotNull(
                            track?.artist?.takeIf { it.isNotBlank() },
                            if (tv != null) (if (playing) "TV에서 재생 중" else "일시정지") else null
                        ).joinToString(" · ").ifBlank { "TV의 상태를 기다리는 중" },
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if ((tv?.queueCount ?: 0) > 0) {
                        Text(
                            "대기열 ${tv?.queueCount}곡",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            VeloSeekBar(
                position = { shownPos },
                duration = duration,
                onSeek = { ms -> TvConnect.send(TvCommands.seek(ms)) },
                activeColor = Velo.Text,
                inactiveColor = Velo.Surface3,
                restHeight = 4.dp,
                activeHeight = 7.dp,
                touchHeight = 30.dp,
                showThumb = true,
                thumbSize = 11.dp,
                enabled = tv != null && duration > 0L
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(shownPos), style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
                Text(formatTime(duration), style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
            }

            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TvKey(
                    VeloIcons.Shuffle,
                    if (tv?.shuffle == true) "셔플 켜짐" else "셔플",
                    active = tv?.shuffle == true,
                    enabled = tv != null
                ) { TvConnect.send(TvCommands.shuffle()) }
                TvKey(VeloIcons.Previous, "이전 곡", enabled = tv != null) { TvConnect.send(TvCommands.prev()) }
                TvKey(
                    if (playing) VeloIcons.Pause else VeloIcons.Play,
                    if (playing) "일시정지" else "재생",
                    filled = true,
                    big = true,
                    enabled = tv != null
                ) { TvConnect.send(TvCommands.toggle()) }
                TvKey(VeloIcons.Next, "다음 곡", enabled = tv != null) { TvConnect.send(TvCommands.next()) }
                val repeat = tv?.repeat ?: TvProtocol.REPEAT_OFF
                TvKey(
                    if (repeat == TvProtocol.REPEAT_ONE) VeloIcons.RepeatOne else VeloIcons.Repeat,
                    "반복 · ${tv?.repeatLabel ?: "반복 꺼짐"}",
                    active = repeat != TvProtocol.REPEAT_OFF,
                    enabled = tv != null
                ) { TvConnect.send(TvCommands.repeat(TvProtocol.nextRepeat(repeat))) }
            }

            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(VeloIcons.Volume, "볼륨", tint = Velo.Muted, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    VeloSeekBar(
                        position = { ((tv?.volume ?: 0.8f).coerceIn(0f, 1f) * 1000f).roundToInt().toLong() },
                        duration = 1000L,
                        onSeek = { v -> TvConnect.sendVolume(v / 1000f) },
                        activeColor = Velo.Text,
                        inactiveColor = Velo.Surface3,
                        restHeight = 3.dp,
                        activeHeight = 6.dp,
                        touchHeight = 28.dp,
                        showThumb = true,
                        thumbSize = 10.dp,
                        enabled = tv != null
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    "${((tv?.volume ?: 0.8f).coerceIn(0f, 1f) * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2,
                    modifier = Modifier.width(34.dp),
                    textAlign = TextAlign.End
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        val phoneTrack = player.current
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Velo.Surface)
                .border(0.8.dp, Velo.Line, RoundedCornerShape(22.dp))
                .padding(14.dp)
        ) {
            Text(
                "폰의 곡을 TV로",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                color = Velo.Muted2
            )
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtImage(phoneTrack?.thumbnail, Modifier.size(46.dp), corner = 10.dp, iconSize = 16.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        phoneTrack?.title ?: "폰에서 재생 중인 곡이 없습니다",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                        color = if (phoneTrack != null) Velo.Text else Velo.Muted2,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        phoneTrack?.artist.orEmpty().ifBlank {
                            if (phoneTrack != null) " " else "폰에서 곡을 재생하면 여기서 TV로 보낼 수 있습니다"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (phoneTrack != null) {
                Spacer(Modifier.height(11.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1.35f)
                            .clip(CircleShape)
                            .background(Velo.Text)
                            .clickable {
                                val tvTrack = TvTrack.fromTrack(phoneTrack, player.durationMs)
                                val ok = TvConnect.send(TvCommands.playTrack(tvTrack))
                                if (ok) {
                                    // The TV now plays this song: pause the phone so the sound
                                    // does not come out of both devices at once.
                                    val wasPlaying = PlaybackManager.state.value.playing
                                    if (wasPlaying) runCatching { PlaybackManager.playPause(context) }
                                    onNotice(
                                        if (wasPlaying) "TV로 보냈습니다 · 폰 재생은 일시정지했습니다"
                                        else "TV로 보냈습니다"
                                    )
                                } else {
                                    onNotice("TV로 보내지 못했습니다. 다시 연결해 주세요.")
                                }
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "현재 곡 TV로 보내기",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Bg,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(Velo.Surface2)
                            .border(0.8.dp, Velo.Line, CircleShape)
                            .clickable {
                                val tvTrack = TvTrack.fromTrack(phoneTrack, player.durationMs)
                                val ok = TvConnect.send(TvCommands.enqueue(tvTrack))
                                onNotice(if (ok) "TV 대기열에 추가했습니다" else "TV 대기열에 추가하지 못했습니다")
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "대기열에 추가",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.Text,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    "보내면 폰 재생은 일시정지되어 소리가 겹치지 않습니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
        }

        notice?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.labelMedium, color = Velo.Teal)
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MePill("연결 끊기", filled = false) { TvConnect.disconnect() }
            Spacer(Modifier.weight(1f))
            Text(
                "코드 ${TvRoomCode.format(link.room)}",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
        }
    }
}

@Composable
private fun TvKey(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    filled: Boolean = false,
    big: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val size = if (big) 54.dp else 44.dp
    val bg = when {
        !enabled -> Velo.Surface3
        filled -> Velo.Text
        else -> Velo.Surface2
    }
    val line = when {
        !enabled -> Velo.Line
        filled -> Velo.Text
        active -> Velo.Accent
        else -> Velo.Line
    }
    val tint = when {
        !enabled -> Velo.Muted2
        filled -> Velo.Bg
        active -> Velo.Accent
        else -> Velo.Text
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .border(0.8.dp, line, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            label,
            tint = tint,
            modifier = Modifier.size(if (big) 24.dp else 19.dp)
        )
    }
}
