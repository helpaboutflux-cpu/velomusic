package com.velomusic.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.core.animateFloat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.velomusic.app.data.TvCommands
import com.velomusic.app.data.TvConnect
import com.velomusic.app.data.TvLinkState
import com.velomusic.app.data.TvNowBar
import com.velomusic.app.data.TvNowBarModel
import com.velomusic.app.data.TvOutputMode
import com.velomusic.app.data.TvProtocol
import com.velomusic.app.data.TvQrScan
import com.velomusic.app.data.TvRoomCode
import com.velomusic.app.data.TvRoute
import com.velomusic.app.data.TvStatus
import com.velomusic.app.data.TvTrack
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.PlayerState
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

/**
 * v2.15.37: the one TV control sheet (bottom sheet), opened from
 *  - the expanded player's `TV와 연결됨` header,
 *  - the collapsed TV mini bar's idle line,
 *  - the player's `더보기 → 다른 기기로 전송`,
 *  - and any other screen that calls [show].
 *
 * It is a ModalBottomSheet (its own window) so it always sits above the player's Mochy sheet
 * and can never be hidden behind its z-order. Its body is the same [TvConnectPanel] the 나 탭
 * Velo Connect page shows: while connected the live TV remote with the output switch, the
 * phone-to-TV keys and `연결 끊기`, while not connected the `QR 스캔` + code form.
 */
object TvSheet {
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open.asStateFlow()

    fun show() { _open.value = true }
    fun hide() { _open.value = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvControlSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Box(Modifier.fillMaxWidth()) {
            TvConnectPanel(onBack = onDismiss)
        }
    }
}

/** A tiny pill the app shows for a moment (`TV에서 재생합니다`); drawn above every screen. */
@Composable
fun TvToastHost(modifier: Modifier = Modifier) {
    val text by TvConnect.toast.collectAsStateWithLifecycle()
    Box(modifier.fillMaxSize().navigationBarsPadding(), contentAlignment = Alignment.BottomCenter) {
        if (text != null) {
            Box(
                Modifier
                    .padding(bottom = 118.dp)
                    .clip(CircleShape)
                    .background(Velo.Text)
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Text(
                    text ?: "",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Bg,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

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
    // v2.15.37: the QR scanner (its own full-screen dialog above this panel).
    var scanOpen by remember { mutableStateOf(false) }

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
            TvRemotePanel(link = link, player = player, notice = notice, onNotice = { notice = it }, onScan = { scanOpen = true })
        } else {
            Spacer(Modifier.height(14.dp))
            TvConnectForm(
                link = link,
                input = input,
                onInput = { input = it; inputError = null },
                inputError = inputError,
                remembered = remembered,
                onConnect = { connect(input) },
                onQuickConnect = { code -> input = TvRoomCode.format(code); connect(code) },
                onScan = { scanOpen = true }
            )
        }
    }

    if (scanOpen) {
        TvQrScannerDialog(
            onScanned = { raw ->
                val code = TvQrScan.codeFromScan(raw)
                if (code != null) {
                    scanOpen = false
                    connect(code)
                    true
                } else false
            },
            onDismiss = { scanOpen = false }
        )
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
    onQuickConnect: (String) -> Unit,
    onScan: () -> Unit
) {
    // v2.15.37: the QR scanner, the fastest way in - it reads the link the TV's QR carries.
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, RoundedCornerShape(18.dp))
            .clickable(onClick = onScan)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Velo.Text),
            contentAlignment = Alignment.Center
        ) {
            Icon(VeloIcons.QrScan, "QR 스캔", tint = Velo.Bg, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "QR 스캔",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                "TV 화면의 QR 코드를 비추면 바로 연결됩니다",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(18.dp))
    }
    Spacer(Modifier.height(10.dp))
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
    onNotice: (String?) -> Unit,
    onScan: () -> Unit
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
        // v2.15.37 Spotify Connect: which output the phone is on right now, switchable in one tap.
        TvOutputSwitch(link = link)
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Velo.Surface)
                .border(0.8.dp, Velo.Line, RoundedCornerShape(22.dp))
                .padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(VeloIcons.Tv, null, tint = Velo.Muted, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "${tv?.deviceName?.ifBlank { "VeloMusic TV" } ?: "VeloMusic TV"} · 코드 ${TvRoomCode.format(link.room)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    ArtImage(track?.cover, Modifier.size(64.dp), corner = 14.dp, iconSize = 22.dp)
                    if (playing) {
                        // v2.15.37: a crisp compact 20dp badge (small 2x7dp purple bars, 4dp
                        // inset) - the old 26dp PlayingBars disc covered a quarter of the cover.
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(Velo.Bg.copy(alpha = 0.90f)),
                            contentAlignment = Alignment.Center
                        ) {
                            TvPlayingBadge(color = Velo.Accent, animate = LocalTabActive.current && rememberScreenActive())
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
        Column(Modifier.fillMaxWidth()) {
            MePill("다른 TV QR 연결", filled = false) { onScan() }
            Spacer(Modifier.height(8.dp))
            // v2.15.37: the only key that closes the link - named for what it returns to.
            MePill("연결 끊기 (이 폰에서 듣기)", filled = false) { TvConnect.disconnect() }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "연결을 끊으면 이 폰은 다시 단독으로 재생합니다.",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )
    }
}

/**
 * v2.15.37 Spotify Connect output switch: `TV로 출력` (the default while connected) or
 * `이 폰에서 듣기` (keeps the TV link alive, plays on the phone). Disconnecting is its own
 * button (`연결 끊기`), because that is the only one that closes the socket.
 */
@Composable
private fun TvOutputSwitch(link: TvLinkState) {
    val tvOn = link.output == TvOutputMode.TV
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, RoundedCornerShape(22.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (tvOn) "TV로 출력 중" else "이 폰 재생 중",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                    color = Velo.Text,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    if (tvOn) "폰에서 곡을 누르면 TV에서 재생합니다"
                    else "이 폰에서 재생 중 · 아래 버튼으로 TV를 조종합니다",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(Velo.Surface2)
                    .border(0.8.dp, Velo.Line, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    if (tvOn) "Spotify Connect" else TvRoute.TAG_PHONE_PLAYING,
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvOutputKey("TV로 다시 출력", selected = tvOn, modifier = Modifier.weight(1f)) {
                if (!tvOn) {
                    PlaybackManager.pauseForTv()
                    TvConnect.useTvOutput()
                }
            }
            TvOutputKey("이 폰에서 듣기", selected = !tvOn, modifier = Modifier.weight(1f)) {
                if (tvOn) TvConnect.useLocalOutput()
            }
        }
    }
}

@Composable
private fun TvOutputKey(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(CircleShape)
            .background(if (selected) Velo.Text else Velo.Surface2)
            .border(0.8.dp, if (selected) Velo.Text else Velo.Line, CircleShape)
            .clickable(enabled = !selected, onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Velo.Bg else Velo.Text,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

/**
 * v2.15.37: the in-app QR scanner for TV pairing.
 *
 * CameraX preview + ZXing's QR reader on the Y luminance plane - the lean pairing (no Play
 * Services barcode model in the APK). A decoded payload is handed to [onScanned]; true means
 * it was a VeloMusic TV code and the dialog is done, false keeps the camera up with the
 * `VeloMusic TV의 연결 QR이 아닙니다` line. A denied camera never dead-ends: the fallback text
 * sends the listener back to the 8-character code field.
 */
@Composable
internal fun TvQrScannerDialog(onScanned: (String) -> Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        asked = true
        granted = ok
    }
    LaunchedEffect(Unit) {
        if (!granted && !asked) launcher.launch(Manifest.permission.CAMERA)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (granted) {
                TvCameraPreview(
                    onScan = { raw ->
                        val ok = onScanned(raw)
                        if (!ok) message = TvQrScan.rejectionMessage(raw)
                        ok
                    },
                    onError = { cameraError = it }
                )
                // The frame and the hint in the middle of the preview.
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        Modifier
                            .size(250.dp)
                            .border(2.dp, Velo.Text, RoundedCornerShape(24.dp))
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(
                        TvQrScan.HINT,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "TV의 지금 재생 화면 > 폰 연결에서 QR을 엽니다",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    (message ?: cameraError)?.let { line ->
                        Spacer(Modifier.height(14.dp))
                        Text(
                            line,
                            color = Color(0xFFFFD8D8),
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                val ui = TvQrScan.permissionUi(granted = false, asked = asked)
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        Modifier.size(62.dp).clip(CircleShape).background(Velo.Text.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(VeloIcons.QrScan, null, tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        ui?.title.orEmpty(),
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        ui?.body.orEmpty(),
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        ui?.fallback.orEmpty(),
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(20.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable { launcher.launch(Manifest.permission.CAMERA) }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            ui?.primaryAction.orEmpty(),
                            color = Color.Black,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(Modifier.height(9.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable { openAppSettings(context) }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            ui?.settingsAction.orEmpty(),
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            // Close + the manual-entry escape hatch (always reachable).
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.Close, "닫기", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.weight(1f))
                if (!granted) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Color(0x66000000))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(
                            TvQrScan.MANUAL_ENTRY,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvCameraPreview(onScan: (String) -> Boolean, onError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnScan by rememberUpdatedState(onScan)
    val latestOnError by rememberUpdatedState(onError)
    val delivered = remember { booleanArrayOf(false) }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(lifecycleOwner) {
        onDispose { runCatching { provider?.unbindAll() } }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            }
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                try {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(
                        ContextCompat.getMainExecutor(ctx),
                        ZxingQrAnalyzer { raw ->
                            // Deliver until the panel accepts a code: an unrelated QR keeps the
                            // camera up and scanning for the TV's own code.
                            if (!delivered[0] && latestOnScan(raw)) delivered[0] = true
                        }
                    )
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis
                    )
                } catch (t: Throwable) {
                    latestOnError("카메라를 열지 못했습니다. 8자리 코드를 직접 입력해 주세요.")
                }
            }, ContextCompat.getMainExecutor(ctx))
            previewView
        }
    )
}

/** ZXing QR decode on the camera's Y plane; every decoded payload is offered until accepted. */
private class ZxingQrAnalyzer(private val onFound: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val reader = QRCodeReader()

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        try {
            val media = imageProxy.image ?: return
            val plane = media.planes.firstOrNull() ?: return
            val w = media.width
            val h = media.height
            if (w <= 0 || h <= 0) return
            val buffer = plane.buffer
            buffer.rewind()
            val data = ByteArray(w * h)
            val rowStride = plane.rowStride
            if (rowStride == w) {
                buffer.get(data, 0, minOf(data.size, buffer.remaining()))
            } else {
                val row = ByteArray(rowStride)
                for (y in 0 until h) {
                    val len = minOf(rowStride, buffer.remaining())
                    if (len <= 0) break
                    buffer.get(row, 0, len)
                    System.arraycopy(row, 0, data, y * w, minOf(w, len))
                }
            }
            val source = PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false)
            val result = runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source))) }.getOrNull()
            val raw = result?.text
            if (!raw.isNullOrBlank()) {
                onFound(raw)
            }
        } finally {
            imageProxy.close()
        }
    }
}

private fun openAppSettings(context: Context) {
    try {
        val i = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:" + context.packageName)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
    } catch (_: Throwable) {
        // 설정 화면을 열지 못하면 아무것도 하지 않는다.
    }
}

/**
 * v2.15.37: the collapsed mini bar while the TV is the output - the TV's own song, its
 * play/pause and its previous/next keys, and a thin progress line. The idle model (TV
 * connected, nothing loaded) is the `TV와 연결됨 · 재생 대기` row that opens the control sheet.
 */
@Composable
fun TvMiniPlayerBar(
    link: TvLinkState,
    model: TvNowBarModel,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenControls: () -> Unit
) {
    // The playhead ticks between the TV's state broadcasts while it plays.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(model.playing, link.lastStateAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(if (model.playing) 250 else 1000)
        }
    }
    Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
        if (model.idle) {
            Row(
                Modifier.fillMaxWidth().fillMaxHeight().clickable(onClick = onOpenControls),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Velo.Surface2),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(VeloIcons.Tv, null, tint = Velo.Text, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        model.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 14.5.sp,
                        color = Velo.Text,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        model.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 11.5.sp,
                        color = Velo.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(18.dp))
            }
        } else {
            Row(Modifier.fillMaxWidth().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                ArtImage(model.cover, Modifier.size(44.dp), corner = 10.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        model.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 14.5.sp,
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(Velo.Accent))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            model.artist.ifBlank { "TV에서 재생 중" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 11.5.sp,
                            color = Velo.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconAction(VeloIcons.Previous, "이전 곡 (TV)", onPrevious, size = 22.dp, tint = Velo.Text)
                IconAction(
                    if (model.playing) VeloIcons.Pause else VeloIcons.Play,
                    if (model.playing) "일시정지 (TV)" else "재생 (TV)",
                    onPlayPause,
                    size = 24.dp,
                    tint = Velo.Text
                )
                IconAction(VeloIcons.Next, "다음 곡 (TV)", onNext, size = 22.dp, tint = Velo.Text)
            }
        }
        // The thin progress line of the TV's playhead (idle: nothing to draw).
        if (!model.idle) {
            val frac = TvNowBarModel(
                title = model.title,
                artist = model.artist,
                cover = model.cover,
                playing = model.playing,
                idle = model.idle,
                positionMs = TvNowBar.positionMs(link.state, link.lastStateAt, now),
                durationMs = model.durationMs
            ).fraction
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(Velo.Text.copy(alpha = 0.14f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(frac)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(Velo.Accent)
                )
            }
        }
    }
}

/** v2.15.37: the compact now-playing badge on the TV cover (four thin 2x7dp bars in a 20dp disc). */
@Composable
private fun TvPlayingBadge(color: Color, animate: Boolean = true) {
    val heights = if (animate) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "tvbars")
        val b1 by transition.animateFloat(
            initialValue = 0.35f, targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(520),
                androidx.compose.animation.core.RepeatMode.Reverse
            ), label = "tvb1"
        )
        val b2 by transition.animateFloat(
            initialValue = 1f, targetValue = 0.3f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(430),
                androidx.compose.animation.core.RepeatMode.Reverse
            ), label = "tvb2"
        )
        val b3 by transition.animateFloat(
            initialValue = 0.5f, targetValue = 0.9f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(610),
                androidx.compose.animation.core.RepeatMode.Reverse
            ), label = "tvb3"
        )
        val b4 by transition.animateFloat(
            initialValue = 0.8f, targetValue = 0.4f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(380),
                androidx.compose.animation.core.RepeatMode.Reverse
            ), label = "tvb4"
        )
        listOf(b1, b2, b3, b4)
    } else {
        listOf(0.6f, 1f, 0.7f, 0.45f)
    }
    Row(
        modifier = Modifier.height(8.dp).width(11.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        heights.forEach { h ->
            Box(
                Modifier
                    .width(2.dp)
                    .height((8 * h).dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(color)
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
