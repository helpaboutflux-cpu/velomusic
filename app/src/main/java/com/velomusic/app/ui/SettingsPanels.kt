package com.velomusic.app.ui

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.VeloSync
import com.velomusic.app.data.MusicSearch
import com.velomusic.app.data.SecurePrefs
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.ThemeMode
import com.velomusic.app.net.UpdateChecker
import com.velomusic.app.net.UpdateInfo
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.player.PlaybackCache
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.UpdateInstaller
import com.velomusic.app.util.UpdateNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float, val done: Long, val total: Long) : UpdateState
    data class Ready(val info: UpdateInfo, val file: File) : UpdateState
    data class NeedsPermission(val info: UpdateInfo, val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * The one place that knows about a newer build: checking, downloading and handing the apk
 * to the installer. The UI only renders this state, so the banner on the main screen and
 * the card in settings never disagree.
 */
object UpdateCenter {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _dismissed = MutableStateFlow(false)
    val dismissed: StateFlow<Boolean> = _dismissed.asStateFlow()

    fun dismiss() {
        _dismissed.value = true
    }

    /** Silent check on start, at most once a day. */
    fun autoCheck(context: Context) {
        val settings = SettingsStore.get(context)
        if (!settings.autoCheckEnabled) return
        val now = System.currentTimeMillis()
        if (now - settings.lastUpdateCheck < 24L * 60 * 60 * 1000) return
        check(context, silent = true)
    }

    fun check(context: Context, silent: Boolean = false) {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        val app = context.applicationContext
        settingsStamp(app)
        val settings = SettingsStore.get(app)
        scope.launch {
            _state.value = UpdateState.Checking
            val result = UpdateChecker.latest()
            val info = result.getOrNull()
            _state.value = when {
                result.isFailure -> if (silent) UpdateState.Idle else UpdateState.Failed(
                    result.exceptionOrNull()?.message ?: "업데이트를 확인하지 못했습니다"
                )
                info == null -> if (silent) UpdateState.Idle else UpdateState.Failed("업데이트 서버에 아직 새 빌드가 없습니다")
                UpdateChecker.isNewer(info.versionName, UpdateChecker.currentVersion()) ->
                    UpdateState.Available(info)
                else -> UpdateState.UpToDate
            }
            if (_state.value is UpdateState.Available) {
                _dismissed.value = false
                val info = (_state.value as UpdateState.Available).info
                if (settings.lastNotifiedVersion != info.versionName) {
                    UpdateNotifier.notifyAvailable(app, info)
                    settings.lastNotifiedVersion = info.versionName
                }
            }
        }
    }

    private fun settingsStamp(context: Context) {
        SettingsStore.get(context).lastUpdateCheck = System.currentTimeMillis()
    }

    fun download(context: Context) {
        val info = when (val s = _state.value) {
            is UpdateState.Available -> s.info
            is UpdateState.Failed -> return
            else -> return
        }
        val app = context.applicationContext
        scope.launch {
            _state.value = UpdateState.Downloading(info, 0f, 0L, info.sizeBytes)
            val result = runCatching {
                UpdateInstaller.download(app, info) { progress, done, total ->
                    _state.value = UpdateState.Downloading(info, progress, done, total)
                }
            }
            _state.value = result.fold(
                onSuccess = { file ->
                    if (UpdateInstaller.canInstall(app)) UpdateState.Ready(info, file)
                    else UpdateState.NeedsPermission(info, file)
                },
                onFailure = { UpdateState.Failed(it.message ?: "다운로드에 실패했습니다") }
            )
        }
    }

    /** Downloads if needed, then opens the system installer. */
    fun update(context: Context) {
        val app = context.applicationContext
        when (val s = _state.value) {
            is UpdateState.Ready -> {
                if (!UpdateInstaller.install(app, s.file)) {
                    _state.value = UpdateState.NeedsPermission(s.info, s.file)
                }
            }
            is UpdateState.NeedsPermission -> UpdateInstaller.openInstallPermission(app)
            is UpdateState.Downloading -> Unit
            else -> download(app)
        }
    }

    /** Called when the app comes back to the foreground: permission may have been granted. */
    fun recheckPermission(context: Context) {
        val s = _state.value
        val app = context.applicationContext
        if (s is UpdateState.NeedsPermission && UpdateInstaller.canInstall(app)) {
            UpdateState.Ready(s.info, s.file).let { _state.value = it }
        }
    }
}

private fun progressText(state: UpdateState): String? = when (state) {
    is UpdateState.Downloading -> {
        val pct = (state.progress * 100).toInt()
        val total = if (state.total > 0) UpdateChecker.sizeLabel(state.total) else ""
        if (total.isNotEmpty()) "$pct% · $total" else "$pct%"
    }
    else -> null
}

/**
 * The slim notice that sits above the mini player when a new build is out.
 */
@Composable
fun UpdateBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by UpdateCenter.state.collectAsStateWithLifecycle()
    val dismissed by UpdateCenter.dismissed.collectAsStateWithLifecycle()
    val show = !dismissed && (
        state is UpdateState.Available ||
            state is UpdateState.Downloading ||
            state is UpdateState.Ready ||
            state is UpdateState.NeedsPermission
        )
    if (!show) return
    val info = when (val s = state) {
        is UpdateState.Available -> s.info
        is UpdateState.Downloading -> s.info
        is UpdateState.Ready -> s.info
        is UpdateState.NeedsPermission -> s.info
        else -> null
    } ?: return

    Row(
        modifier = modifier
            .fillMaxWidth()
            .glass(shape = VeloShapes.Bar, fill = Velo.GlassStrong, borderAlpha = 0.16f)
            .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp).clip(SpotCorners.Thumb).background(Velo.Surface2),
            contentAlignment = Alignment.Center
        ) {
            Icon(VeloIcons.Download, null, tint = Velo.Text, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "새 버전 ${info.versionName}",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.5.sp),
                color = Velo.Text,
                maxLines = 1
            )
            Text(
                when (state) {
                    is UpdateState.Downloading -> "내려받는 중 " + (progressText(state) ?: "")
                    is UpdateState.Ready -> "탭해서 설치"
                    is UpdateState.NeedsPermission -> "설치 허용이 필요합니다"
                    else -> "탭해서 업데이트"
                },
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (state is UpdateState.Downloading) {
            Text(
                progressText(state) ?: "",
                style = MaterialTheme.typography.labelLarge,
                color = Velo.Text,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        } else {
            Text(
                when (state) {
                    is UpdateState.Ready -> "설치"
                    is UpdateState.NeedsPermission -> "설정"
                    else -> "업데이트"
                },
                style = MaterialTheme.typography.labelLarge,
                color = Velo.Bg,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Velo.Text)
                    .clickable { UpdateCenter.update(context) }
                    .padding(horizontal = 13.dp, vertical = 7.dp)
            )
        }
        IconAction(VeloIcons.Close, "닫기", { UpdateCenter.dismiss() }, size = 14.dp, tint = Velo.Muted2)
    }
}

/** The update state inside the app-info card of settings. */
@Composable
fun UpdateCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by UpdateCenter.state.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(false) }

    val info = when (val s = state) {
        is UpdateState.Available -> s.info
        is UpdateState.Downloading -> s.info
        is UpdateState.Ready -> s.info
        is UpdateState.NeedsPermission -> s.info
        else -> null
    }

    LaunchedEffect(state) {
        if (state is UpdateState.Available || state is UpdateState.Ready) expanded = true
    }

    Column(modifier.fillMaxWidth().animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("앱 업데이트", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                Text(
                    when (val s = state) {
                        is UpdateState.Available -> "새 버전 ${s.info.versionName}을 사용할 수 있습니다"
                        is UpdateState.Downloading -> "내려받는 중 " + (progressText(s) ?: "")
                        is UpdateState.Ready -> "다운로드 완료 · 설치할 수 있습니다"
                        is UpdateState.NeedsPermission -> "설치 허용을 켜면 바로 설치됩니다"
                        is UpdateState.Checking -> "확인하는 중"
                        is UpdateState.UpToDate -> "지금 ${UpdateChecker.currentVersion()} · 최신 버전입니다"
                        is UpdateState.Failed -> s.message
                        UpdateState.Idle -> "지금 ${UpdateChecker.currentVersion()}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = when (state) {
                        is UpdateState.Failed -> Velo.Danger
                        is UpdateState.Available, is UpdateState.Ready -> Velo.Teal
                        else -> Velo.Muted2
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            when (state) {
                is UpdateState.Checking -> Text("확인 중", style = MaterialTheme.typography.labelLarge, color = Velo.Muted)
                is UpdateState.Available -> SmallPill("내려받기", true) { UpdateCenter.download(context) }
                is UpdateState.Failed, UpdateState.Idle -> SmallPill(
                    if (state is UpdateState.Failed) "다시 확인" else "확인",
                    false
                ) { UpdateCenter.check(context) }
                is UpdateState.UpToDate -> SmallPill("확인", false) { UpdateCenter.check(context) }
                is UpdateState.Downloading -> Text(
                    progressText(state) ?: "",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Text
                )
                is UpdateState.Ready, is UpdateState.NeedsPermission -> SmallPill(
                    if (state is UpdateState.Ready) "설치" else "설정 열기",
                    true
                ) { UpdateCenter.update(context) }
            }
        }

        if (state is UpdateState.Downloading) {
            Spacer(Modifier.height(10.dp))
            val p = (state as UpdateState.Downloading).progress
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Velo.Surface3)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(p)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Velo.Text)
                )
            }
        }

        if (info != null) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "변경 사항 " + (if (expanded) "접기" else "보기"),
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Text
                )
                Spacer(Modifier.weight(1f))
                if (info.sizeBytes > 0) {
                    Text(
                        UpdateChecker.sizeLabel(info.sizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                }
            }
            if (expanded && info.notes.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    info.notes.take(1600),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted,
                    maxLines = 24,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SmallPill(label: String, filled: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = if (filled) Velo.Bg else Velo.Text,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (filled) Velo.Text else Velo.Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp)
    )
}

/**
 * The YouTube account: sign in, see who is signed in, or disconnect. Signing out is
 * confirmed inline with a second tap, never a dialog.
 */
@Composable
fun YouTubeAccountCard(onOpenLogin: () -> Unit, onSignOut: () -> Unit) {
    val context = LocalContext.current
    val signedIn by YouTubeAuth.signedIn.collectAsStateWithLifecycle()
    val name by YouTubeAuth.accountName.collectAsStateWithLifecycle()
    val avatar by YouTubeAuth.accountAvatar.collectAsStateWithLifecycle()
    var confirming by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Velo.Surface2),
                contentAlignment = Alignment.Center
            ) {
                if (signedIn && avatar != null) {
                    ArtImage(avatar, Modifier.size(44.dp), corner = 22.dp)
                } else {
                    Icon(VeloIcons.YouTube, null, tint = Velo.Text, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (signedIn) name ?: "YouTube 계정" else "YouTube에 로그인",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (signedIn) "맞춤 홈, 구독, 내 재생목록, 좋아요가 연결되었습니다"
                    else "맞춤 추천, 구독 채널, 내 재생목록을 불러옵니다",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 2
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                when {
                    !signedIn -> "로그인"
                    confirming -> "한 번 더 누르면 로그아웃"
                    else -> "로그아웃"
                },
                style = MaterialTheme.typography.labelLarge,
                color = when {
                    !signedIn -> Velo.Bg
                    confirming -> Velo.Danger
                    else -> Velo.Text
                },
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (!signedIn) Velo.Text else Velo.Surface2)
                    .clickable {
                        when {
                            !signedIn -> onOpenLogin()
                            confirming -> {
                                YouTubeAuth.signOut(context)
                                confirming = false
                                onSignOut()
                            }
                            else -> confirming = true
                        }
                    }
                    .padding(horizontal = 13.dp, vertical = 8.dp)
            )
        }
        Spacer(Modifier.height(9.dp))
        Text(
            if (SecurePrefs.isEncrypted(context)) {
                "로그인 쿠키는 이 기기의 암호화된 저장소에만 보관되고 서버로 보내지 않습니다"
            } else {
                "이 기기에서는 보안 저장소를 쓸 수 없어 앱 전용 저장소에 보관합니다"
            },
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )
    }
}

/**
 * Dark, light, system: three device previews that apply the moment one is tapped, as in the
 * reference settings page.
 */
@Composable
fun ThemeSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val mode by settings.theme.collectAsStateWithLifecycle()
    val order = listOf(ThemeMode.Dark, ThemeMode.Light, ThemeMode.System)

    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            order.forEach { option ->
                val selected = option == mode
                Column(
                    Modifier
                        .weight(1f)
                        .clip(SpotCorners.Card)
                        .border(
                            width = if (selected) 1.6.dp else 0.8.dp,
                            color = if (selected) Velo.Text else Velo.Line,
                            shape = SpotCorners.Card
                        )
                        .clickable { settings.setTheme(option) }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ThemePreview(option)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        option.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) Velo.Text else Velo.Muted,
                        maxLines = 1
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "고르는 즉시 앱 전체에 반영되고 다음 실행에도 유지됩니다",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )
    }
}

/**
 * The floating glass: a live backdrop blur, or the frosted sheet (v2.14.0).
 *
 * The blur is a texture and a RenderEffect under each bar - the most expensive thing on a
 * screen that scrolls - and it is on by default again (v2.14.1): the listener saw the frosted
 * sheet of 2.14.0 and asked for the blur back ("블러가 없어졌어 수정해줘"). Turning it off here
 * re-reads the device at once, without a restart, and gives the lightest page.
 */
@Composable
fun GlassEffectsSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    var realtime by remember { mutableStateOf(settings.realtimeBlur) }
    Column(modifier.fillMaxWidth()) {
        SettingSwitch(
            title = "\uc2e4\uc2dc\uac04 \uc720\ub9ac \ube14\ub7ec",
            detail = if (realtime) {
                "\ubc14 \ub4a4\uc758 \ub0b4\uc6a9\uc744 \uc9c4\uc9dc \ud750\ub9bf\uac8c \uadf8\ub9bd\ub2c8\ub2e4(\uae30\ubcf8). \uc2a4\ud06c\ub864\uc774 \ub054\ub9ac\uba74 \uaebc \ubcf4\uc138\uc694."
            } else {
                "\ud504\ub85c\uc2a4\ud2b8 \uc720\ub9ac\ub85c \uadf8\ub9bd\ub2c8\ub2e4. \uac00\uc7a5 \uac00\ubcbc\uc6b4 \ud654\uba74\uc785\ub2c8\ub2e4."
            },
            on = realtime
        ) {
            realtime = it
            settings.realtimeBlur = it
            VeloEffects.attach(context)
        }
    }
}

/** A tiny device drawing of what each theme looks like. */
@Composable
private fun ThemePreview(mode: ThemeMode) {
    // v1.1.0: dark preview shows the Spotify palette (#121212 canvas, #282828 card).
    val darkBg = Color(MagazineColors.SPOTIFY_BG)
    val darkCard = Color(MagazineColors.SPOTIFY_SUB)
    val lightBg = Color(0xFFF2F2F6)
    val lightCard = Color(0xFFFFFFFF)
    Box(
        Modifier
            .fillMaxWidth()
            .height(74.dp)
            .clip(SpotCorners.Card)
            .background(
                when (mode) {
                    ThemeMode.Dark -> darkBg
                    ThemeMode.Light -> lightBg
                    ThemeMode.System -> lightBg
                }
            )
    ) {
        if (mode == ThemeMode.System) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.5f)
                    .align(Alignment.CenterEnd)
                    .background(darkBg)
            )
        }
        val card = if (mode == ThemeMode.Dark) darkCard else lightCard
        val line = if (mode == ThemeMode.Dark) Color(0x33FFFFFF) else Color(0xFFD9D9E0)
        Column(Modifier.fillMaxSize().padding(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(line))
                Spacer(Modifier.width(4.dp))
                Box(Modifier.size(width = 22.dp, height = 4.dp).clip(CircleShape).background(line))
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(width = 14.dp, height = 4.dp).clip(CircleShape).background(line))
            }
            Spacer(Modifier.height(5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(SpotCorners.Card)
                        .background(card)
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(SpotCorners.Card)
                        .background(card)
                )
            }
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth(0.7f).height(4.dp).clip(CircleShape).background(line))
        }
    }
}

/** How much audio is kept on the device for instant replay. */
@Composable
fun CacheRow(modifier: Modifier = Modifier, onOpenStorage: () -> Unit = {}) {
    val context = LocalContext.current
    var size by remember { mutableStateOf(PlaybackCache.sizeBytes(context)) }
    var confirming by remember { mutableStateOf(false) }

    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("재생 캐시", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Text(
                "들었던 곡은 30일, 대기열 자동 캐시는 7일 보관돼 다음 재생이 바로 시작됩니다 · " + sizeLabel(size),
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                maxLines = 3
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "저장 공간 관리 열기 ›",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.AccentSoft,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onOpenStorage)
                    .padding(vertical = 2.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            if (confirming) "한 번 더 누르면 비웁니다" else "비우기",
            style = MaterialTheme.typography.labelLarge,
            color = if (confirming) Velo.Danger else Velo.Text,
            modifier = Modifier
                .clip(CircleShape)
                .background(Velo.Surface2)
                .clickable {
                    if (confirming) {
                        PlaybackCache.clear(context)
                        size = PlaybackCache.sizeBytes(context)
                        confirming = false
                    } else {
                        confirming = true
                    }
                }
                .padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

/**
 * v1.1.4: "모바일 데이터에서도 대기열 미리 받기".
 *
 * Off (default): Wi-Fi caches the queue behind the playing song (up to 20 songs) in the
 * background, and mobile data only prepares the next 1–2 lightly. On: mobile data follows
 * the same Wi-Fi queue prefetch.
 */
@Composable
fun MobilePrefetchSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val allow by settings.mobileQueuePrefetch.collectAsStateWithLifecycle()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "모바일 데이터에서도 대기열 미리 받기",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text
            )
            Text(
                if (allow) {
                    "모바일 데이터에서도 대기열 뒤의 곡을 최대 20곡까지 미리 받아 둡니다."
                } else {
                    "기본: Wi-Fi에서는 대기열 뒤 20곡까지 미리 받고, 모바일 데이터에서는 다음 1~2곡만 가볍게 준비합니다."
                },
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                maxLines = 3
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .width(52.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(if (allow) Velo.Text else Velo.Surface3)
                .clickable { settings.setMobileQueuePrefetch(!allow) }
        ) {
            Box(
                Modifier
                    .padding(3.dp)
                    .offset(x = if (allow) 22.dp else 0.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (allow) Velo.Bg else Velo.Muted2)
            )
        }
    }
}

/**
 * Clearing what the listener has saved.
 *
 * Two levels, both behind a two-tap confirmation so a stray finger can never empty the
 * library: the history and the likes (what feeds the statistics and the recommendations),
 * or everything - playlists included and the downloaded files on the card. Clearing also
 * rewrites the copy on the LK account straight away, so the next sync cannot quietly bring
 * the erased rows back.
 */
@Composable
fun DataSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { LibraryStore.get(context) }
    val library by store.state.collectAsStateWithLifecycle()
    var confirmHistory by remember { mutableStateOf(false) }
    var confirmAll by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("재생 기록·좋아요 지우기", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                Text(
                    "최근 기록 ${library.recent.size}건 · 좋아요 ${library.favorites.size}곡 · 통계 기록 ${library.playEvents.size}건",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 2
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                if (confirmHistory) "한 번 더 누르면 지웁니다" else "지우기",
                style = MaterialTheme.typography.labelLarge,
                color = if (confirmHistory) Velo.Danger else Velo.Text,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Velo.Surface2)
                    .clickable {
                        if (confirmHistory) {
                            store.clearHistoryAndLikes()
                            VeloSync.afterWipe(store)
                            done = "재생 기록과 좋아요를 지웠습니다"
                            confirmHistory = false
                        } else {
                            confirmHistory = true
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("보관함 전체 초기화", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                Text(
                    "재생목록 ${library.playlists.size}개와 오프라인 저장 ${library.downloads.size}곡까지 모두 지웁니다",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 2
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                if (confirmAll) "정말 모두 지울까요?" else "초기화",
                style = MaterialTheme.typography.labelLarge,
                color = Velo.Danger,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (confirmAll) Velo.Danger.copy(alpha = 0.16f) else Velo.Surface2)
                    .clickable {
                        if (confirmAll) {
                            // The downloaded files live on the card, not in the library
                            // file: they are removed first, then the records themselves.
                            library.downloads.forEach { record ->
                                runCatching { java.io.File(record.path).delete() }
                            }
                            runCatching {
                                java.io.File(context.filesDir, "covers").listFiles()?.forEach { it.delete() }
                            }
                            store.clearAllData()
                            VeloSync.afterWipe(store)
                            done = "보관함을 초기화했습니다"
                            confirmAll = false
                        } else {
                            confirmAll = true
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
        done?.let { message ->
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.labelMedium, color = Velo.Teal)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "지운 내용은 되돌릴 수 없습니다. 유튜브 계정에 연결돼 있으면 계정의 사본도 함께 비웁니다.",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )
    }
}

/**
 * What may play after the song on screen.
 *
 * On (the default), the songs the seed produces are ordered with a gentle nod to what this
 * listener already plays. Off, the queue follows only the song that is playing: no
 * favourites list, no "most played", no chart - the answer for someone who kept hearing the
 * same two songs behind every seed.
 */
@Composable
fun AutoPlaySection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val taste by settings.autoPlayTaste.collectAsStateWithLifecycle()

    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("자동 재생에 내 취향 반영", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Text(
                if (taste) {
                    "지금 곡의 관련 곡 안에서만 좋아하는 스타일에 약간 가산합니다. 끄면 지금 곡의 관련 곡만 순서대로 재생합니다."
                } else {
                    "지금 곡의 관련 곡만 다음 대기열에 넣습니다. 자주 듣는 곡·좋아요·차트는 섞이지 않습니다."
                },
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                maxLines = 3
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .width(52.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(if (taste) Velo.Text else Velo.Surface3)
                .clickable { settings.setAutoPlayTaste(!taste) }
        ) {
            Box(
                Modifier
                    .padding(3.dp)
                    .offset(x = if (taste) 22.dp else 0.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (taste) Velo.Bg else Velo.Muted2)
            )
        }
    }
}

/**
 * Whether a recommendation may be a backing track (v2.14.4).
 *
 * The listener's words: "추천에서 instrumental은 추천하지 마". On (the default), the home's
 * shelves, 오늘의 믹스, 새로 들어보기, 빠르게 선택 and every radio queue leave out a row whose
 * title or uploader says it is an instrumental, an MR or a karaoke file. Off, nothing is
 * filtered. A search the listener typed is never touched either way.
 */
@Composable
fun InstrumentalRecSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val exclude by settings.excludeInstrumentalRecommendations.collectAsStateWithLifecycle()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("추천에서 반주(Inst.) 빼기", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Text(
                if (exclude) {
                    "홈 추천과 라디오에서 instrumental·(MR)·노래방 반주는 나오지 않습니다."
                } else {
                    "반주·inst. 음원도 추천에 그대로 나옵니다."
                },
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                maxLines = 3
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .width(52.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(if (exclude) Velo.Text else Velo.Surface3)
                .clickable { settings.setExcludeInstrumentalRecommendations(!exclude) }
        ) {
            Box(
                Modifier
                    .padding(3.dp)
                    .offset(x = if (exclude) 22.dp else 0.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (exclude) Velo.Bg else Velo.Muted2)
            )
        }
    }
}

fun sizeLabel(bytes: Long): String = when {
    bytes <= 0 -> "비어 있음"
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2fGB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1fMB", bytes / (1024.0 * 1024))
    else -> String.format(Locale.US, "%dKB", bytes / 1024)
}

/**
 * The three ways the 음악 tab can find songs, shown as three cards, plus the two network
 * choices that go with them.
 */
@Composable
fun MusicSearchSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val method by settings.musicSearch.collectAsStateWithLifecycle()
    val keepKr by settings.keepKrRecommendation.collectAsStateWithLifecycle()
    val proxy by settings.musicProxy.collectAsStateWithLifecycle()
    var draftProxy by remember(proxy) { mutableStateOf(proxy) }

    Column(modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
            MusicSearch.entries.forEach { option ->
                val selected = option == method
                Column(
                    Modifier
                        .weight(1f)
                        .height(92.dp)
                        .clip(SpotCorners.Card)
                        .border(
                            width = if (selected) 1.6.dp else 0.8.dp,
                            color = if (selected) Velo.Text else Velo.Line,
                            shape = SpotCorners.Card
                        )
                        .clickable { settings.setMusicSearch(option) }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        when (option) {
                            MusicSearch.ITUNES_MATCH -> VeloIcons.Wave
                            MusicSearch.YOUTUBE_AUDIO -> VeloIcons.YouTube
                            MusicSearch.YOUTUBE_MUSIC -> VeloIcons.Music
                        },
                        contentDescription = null,
                        tint = if (selected) Velo.Text else Velo.Muted,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(Modifier.height(7.dp))
                    Text(
                        option.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) Velo.Text else Velo.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        option.detail,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.5.sp,
                        color = Velo.Muted2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }

        if (method == MusicSearch.YOUTUBE_MUSIC) {
            Spacer(Modifier.height(12.dp))
            Text("중계 주소 (선택)", style = MaterialTheme.typography.labelLarge, color = Velo.Text)
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(SpotCorners.Card)
                    .background(Velo.Surface2)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = draftProxy,
                    onValueChange = { draftProxy = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Velo.Text),
                    cursorBrush = SolidColor(Velo.Text),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { settings.setMusicProxy(draftProxy) }),
                    decorationBox = { inner ->
                        Box(Modifier.padding(vertical = 10.dp)) {
                            if (draftProxy.isEmpty()) {
                                Text(
                                    "https://내-중계-주소 (비우면 직접 연결)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Velo.Muted2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "저장",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Bg,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Velo.Text)
                        .clickable { settings.setMusicProxy(draftProxy) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            Text(
                "유튜브 뮤직 요청을 이 주소로 보냅니다. 막히면 유튜브 본체 검색으로 자동 대체됩니다",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("VPN 사용 시 한국 추천 유지", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                Text(
                    "홈·차트 요청을 gl=KR, hl=ko로 고정합니다",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(if (keepKr) Velo.Text else Velo.Surface2)
                    .clickable { settings.setKeepKrRecommendation(!keepKr) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    if (keepKr) "ON" else "OFF",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (keepKr) Velo.Bg else Velo.Muted
                )
            }
        }
    }
}
