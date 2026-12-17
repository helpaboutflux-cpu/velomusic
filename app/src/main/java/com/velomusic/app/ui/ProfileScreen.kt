package com.velomusic.app.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.LkAuth
import com.velomusic.app.data.Profile
import com.velomusic.app.data.ProfileStore
import com.velomusic.app.data.ProfileSwitch
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.VeloSync
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.launch

/**
 * Profiles on the phone (v2.15.0).
 *
 * Three pieces of one subject: the card at the top of 설정 that names who is listening now,
 * the full-screen picker that opens when a launch asks who it is, and the 관리 page where a
 * profile is made, named, pictured, coloured, signed in to an LK ID and deleted. The design
 * is the clean magazine the rest of the app is drawn in - no popups, no dialogs: the picker
 * is a screen of its own, and the editor opens inside the page.
 */

/** A profile's colour from its stored hex, or the theme's accent when it cannot be read. */
fun profileColor(hex: String?): Color = runCatching {
    val raw = hex?.trim()?.takeIf { it.startsWith("#") } ?: return@runCatching Velo.Accent
    Color(android.graphics.Color.parseColor(raw))
}.getOrDefault(Velo.Accent)

/**
 * The circle that stands for a profile: the picture the listener chose, or the name's first
 * letter on the profile's own colour.
 */
@Composable
fun ProfileAvatar(profile: Profile, size: Dp = 48.dp, ring: Boolean = false) {
    val bitmap = remember(profile.avatarDataUrl) { Profiles.avatarBitmap(profile.avatarDataUrl) }
    val own = profileColor(profile.color)
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(own.copy(alpha = if (Velo.isDark) 0.32f else 0.14f))
            .then(if (ring) Modifier.border(2.dp, own, CircleShape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = profile.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(CircleShape)
            )
        } else {
            Text(
                profile.initial,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = (size.value * 0.38f).sp,
                    fontWeight = FontWeight.Bold
                ),
                color = own
            )
        }
    }
}

/** A pill button of the profile screens, in the app's own quiet style. */
@Composable
private fun ProfilePill(
    label: String,
    filled: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = when {
            danger -> Velo.Danger
            filled -> Velo.Bg
            else -> Velo.Text
        },
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (filled) Velo.Text else Velo.Surface2)
            .border(0.8.dp, if (filled) Velo.Text else Velo.Line, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 9.dp)
    )
}

/** A one-line field of the profile editor. */
@Composable
private fun ProfileField(
    value: String,
    hint: String,
    type: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    onChange: (String) -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Velo.Surface2)
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) {
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = Velo.Muted2)
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Velo.Text),
            cursorBrush = SolidColor(Velo.Accent),
            visualTransformation = if (password) PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** The switch the settings use for "앱 시작 시 프로필 선택". */
@Composable
private fun ProfileToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    Box(
        Modifier
            .width(52.dp)
            .height(30.dp)
            .clip(CircleShape)
            .background(if (on) Velo.Accent else Velo.Surface3)
            .clickable { onChange(!on) }
    ) {
        Box(
            Modifier
                .padding(3.dp)
                .offset(x = if (on) 22.dp else 0.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(if (on) Color.White else Velo.Muted2)
        )
    }
}

/**
 * The profile card at the top of 설정.
 *
 * It names who is listening - the picture, the name, the colour and the LK account (or
 * "로컬") - and carries the three keys that matter: switch, edit, add. The launch switch
 * sits under them as a normal setting row.
 */
@Composable
fun ProfileCard(
    onSwitch: () -> Unit,
    onEdit: () -> Unit,
    onAdd: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { ProfileStore.get(context) }
    val roster by store.profiles.collectAsStateWithLifecycle()
    val activeId by store.activeId.collectAsStateWithLifecycle()
    val askAtStart by store.askAtStart.collectAsStateWithLifecycle()
    val session by LkAuth.session.collectAsStateWithLifecycle()
    val active = roster.firstOrNull { it.id == activeId } ?: roster.firstOrNull()
    val account = session?.email?.takeIf { it.isNotBlank() }

    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (active != null) {
                ProfileAvatar(active, size = 54.dp, ring = true)
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    Profiles.displayName(active),
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                    color = Velo.Text,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (account != null) "LK $account"
                    else "로컬 프로필 · LK 계정 없이 이 기기에만",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "프로필 ${roster.size}개 · 좋아요·기록·추천이 프로필마다 따로",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfilePill("프로필 전환", filled = true, onClick = onSwitch)
            ProfilePill("편집", onClick = onEdit)
            ProfilePill("새 프로필", onClick = onAdd)
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.Line))
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("앱 시작 시 프로필 선택", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                Text(
                    if (askAtStart) "앱을 열 때마다 누구로 들을지 먼저 고릅니다."
                    else "앱을 열면 마지막에 쓰던 프로필로 바로 들어갑니다.",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 2
                )
            }
            Spacer(Modifier.width(12.dp))
            ProfileToggle(askAtStart) { store.setAskAtStart(it) }
        }
    }
}

/**
 * The profile picker, over the app.
 *
 * Shown at a launch that asks who is listening, and from 설정 > 프로필 전환. Tapping a row
 * makes it the listener; the active row is marked so a launch that only wanted to look can
 * simply go on.
 */
@Composable
fun ProfilePickerOverlay(
    canDismiss: Boolean,
    onPick: (Profile) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { ProfileStore.get(context) }
    val roster by store.profiles.collectAsStateWithLifecycle()
    val activeId by store.activeId.collectAsStateWithLifecycle()

    androidx.activity.compose.BackHandler(enabled = canDismiss) { onDismiss() }

    Box(Modifier.fillMaxSize().background(Velo.Bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = ScreenPad)
        ) {
            Spacer(Modifier.height(54.dp))
            Text(
                "누구로 들을까요?",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 38.sp, letterSpacing = (-1.3).sp),
                color = Velo.Text
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "프로필마다 좋아요, 재생 기록, 재생목록, 추천과 LK 계정이 따로 쌓입니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = Velo.Muted
            )
            Spacer(Modifier.height(24.dp))
            roster.forEach { profile ->
                val active = profile.id == activeId
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .magazineCard(
                            radius = 22.dp,
                            fill = if (active) Velo.Surface2 else Velo.Surface,
                            line = if (active) profileColor(profile.color) else Velo.Line
                        )
                        .clickable { onPick(profile) }
                        .padding(horizontal = 15.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProfileAvatar(profile, size = 50.dp, ring = active)
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            profile.name,
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                            color = Velo.Text,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val account = remember(profile.id) { LkAuth.storedEmail(context, profile.id) }
                        Text(
                            if (account != null) "LK $account" else "로컬",
                            style = MaterialTheme.typography.labelMedium,
                            color = Velo.Muted2,
                            maxLines = 1
                        )
                    }
                    if (active) {
                        Text(
                            "지금",
                            style = MaterialTheme.typography.labelMedium,
                            color = profileColor(profile.color),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(profileColor(profile.color).copy(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    } else {
                        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(17.dp))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfilePill("프로필 관리", onClick = onManage)
                if (canDismiss) ProfilePill("그냥 계속", filled = true, onClick = onDismiss)
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

/**
 * 프로필 관리: the roster, and the editor of the one that was tapped.
 *
 * Everything a profile is lives here - its name, its picture from the gallery, its colour
 * from the shelf, the LK account it signs in to, and the delete that takes its library with
 * it - and a profile is switched from the same list.
 */
@Composable
fun ProfilePage(
    onBack: () -> Unit,
    /** Called when a switch has landed, so the shell can rebuild its page. */
    onSwitched: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { ProfileStore.get(context) }
    val roster by store.profiles.collectAsStateWithLifecycle()
    val activeId by store.activeId.collectAsStateWithLifecycle()
    // null = the list; otherwise the profile being edited ("new" for a fresh one).
    var editing by remember { mutableStateOf<Profile?>(null) }
    var creating by remember { mutableStateOf(false) }

    androidx.activity.compose.BackHandler(enabled = editing != null || creating) {
        editing = null
        creating = false
    }

    if (editing != null || creating) {
        ProfileEditor(
            profile = editing,
            isActive = editing?.id == activeId,
            onBack = {
                editing = null
                creating = false
            },
            onSaved = { saved ->
                // The colour of the profile listening now is the app's accent.
                if (saved.id == activeId) Velo.setAccent(saved.color)
                editing = null
                creating = false
            },
            onDelete = {
                editing = null
                creating = false
            }
        )
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = ScreenPad, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Velo.Surface).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.Back, contentDescription = "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(14.dp))
            Text(
                "프로필",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 38.sp, letterSpacing = (-1.3).sp),
                color = Velo.Text
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "한 기기에서 여러 사람이, 또는 한 사람이 취향별로 나눠 쓸 수 있습니다. " +
                "프로필을 바꾸면 좋아요·기록·재생목록·추천·통계가 그 프로필의 것으로 바뀝니다.",
            style = MaterialTheme.typography.bodyMedium,
            color = Velo.Muted,
            modifier = Modifier.padding(horizontal = ScreenPad)
        )
        Spacer(Modifier.height(18.dp))
        roster.forEach { profile ->
            val active = profile.id == activeId
            Row(
                Modifier
                    .padding(horizontal = ScreenPad, vertical = 3.dp)
                    .fillMaxWidth()
                    .magazineCard(
                        radius = 22.dp,
                        fill = if (active) Velo.Surface2 else Velo.Surface,
                        line = if (active) profileColor(profile.color) else Velo.Line
                    )
                    .clickable { editing = profile }
                    .padding(horizontal = 15.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProfileAvatar(profile, size = 46.dp, ring = active)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            profile.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = Velo.Text,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (active) {
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "사용 중",
                                style = MaterialTheme.typography.labelSmall,
                                color = profileColor(profile.color),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(profileColor(profile.color).copy(alpha = 0.12f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    val account = remember(profile.id, active) {
                        if (active) LkAuth.session.value?.email else LkAuth.storedEmail(context, profile.id)
                    }
                    Text(
                        if (!account.isNullOrBlank()) "LK $account" else "로컬 프로필",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2,
                        maxLines = 1
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (!active) {
                    ProfilePill("전환") {
                        ProfileSwitch.switchTo(context, profile.id) { onSwitched() }
                    }
                } else {
                    Icon(VeloIcons.Edit, null, tint = Velo.Muted2, modifier = Modifier.size(17.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .padding(horizontal = ScreenPad)
                .fillMaxWidth()
                .magazineCard(radius = 22.dp)
                .clickable {
                    creating = true
                    editing = null
                }
                .padding(horizontal = 15.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(Velo.Surface2),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.Plus, null, tint = Velo.Text, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("새 프로필", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                Text(
                    "빈 보관함으로 시작합니다. 샘플 컬러는 다음 색이 자동으로 붙습니다.",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 2
                )
            }
        }
        Spacer(Modifier.height(28.dp))
        Text(
            "프로필의 좋아요·재생 기록·재생목록·통계·추천·추천 제외는 이 기기에서 따로 보관되고, " +
                "LK 계정을 연결하면 그 계정의 프로필 자리에만 동기화됩니다.",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            modifier = Modifier.padding(horizontal = ScreenPad)
        )
        Spacer(Modifier.height(40.dp))
    }
}

/**
 * One profile's editor: the name, the picture, the colour and the account.
 *
 * The picture comes from the gallery and is kept small (192px, JPEG) as a data URL, so it
 * travels with the roster to the LK account and sits on a card without loading anything.
 * The account is signed in for that profile alone - the profile listening now keeps its own
 * session while the editor talks to the other one.
 */
@Composable
private fun ProfileEditor(
    profile: Profile?,
    isActive: Boolean,
    onBack: () -> Unit,
    onSaved: (Profile) -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { ProfileStore.get(context) }
    val scope = rememberCoroutineScope()

    var name by rememberSaveable(profile?.id) { mutableStateOf(profile?.name.orEmpty()) }
    var color by rememberSaveable(profile?.id) {
        mutableStateOf(profile?.color ?: Profiles.colorFor(store.profiles.value.map { it.color }))
    }
    var avatar by rememberSaveable(profile?.id) { mutableStateOf(profile?.avatarDataUrl.orEmpty()) }
    var mail by rememberSaveable(profile?.id) { mutableStateOf("") }
    var secret by rememberSaveable(profile?.id) { mutableStateOf("") }
    var codeMode by rememberSaveable(profile?.id) { mutableStateOf(false) }
    var codeSent by rememberSaveable(profile?.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeError by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // The account the target profile holds, read from its own session slot.
    var linkedEmail by remember(profile?.id) {
        mutableStateOf(if (profile == null) null else LkAuth.storedEmail(context, profile.id))
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bitmap = runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
        val data = bitmap?.let { Profiles.avatarDataUrl(it) }
        if (data != null) {
            avatar = data
            notice = "프로필 사진을 골랐습니다. 저장을 누르면 적용됩니다."
            noticeError = false
        } else {
            notice = "이 사진은 읽지 못했습니다. 다른 사진을 골라 주세요."
            noticeError = true
        }
    }
    val openPicker: () -> Unit = { runCatching { picker.launch("image/*") } }

    val draft = Profile(
        id = profile?.id ?: "",
        name = name,
        color = color,
        avatarDataUrl = avatar.takeIf { it.isNotBlank() }
    )

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = ScreenPad, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Velo.Surface).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.Back, contentDescription = "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(14.dp))
            Text(
                if (profile == null) "새 프로필" else "프로필 편집",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp, letterSpacing = (-1.1).sp),
                color = Velo.Text
            )
        }
        Spacer(Modifier.height(18.dp))

        // ---- the picture and the name -------------------------------------
        Row(
            Modifier.padding(horizontal = ScreenPad).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.clickable { openPicker() }) {
                ProfileAvatar(draft, size = 76.dp, ring = true)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProfilePill("사진 바꾸기", onClick = openPicker)
                    if (avatar.isNotBlank()) {
                        ProfilePill("사진 지우기") { avatar = "" }
                    }
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    "갤러리에서 고른 사진은 작게 줄여 이 기기와 LK 계정에 함께 보관됩니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "이름",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted,
            modifier = Modifier.padding(horizontal = ScreenPad)
        )
        Spacer(Modifier.height(7.dp))
        Box(Modifier.padding(horizontal = ScreenPad)) {
            ProfileField(name, "예: 민중, 운동할 때, 공부용") { typed -> name = typed.take(24) }
        }
        Spacer(Modifier.height(22.dp))

        // ---- the colour ---------------------------------------------------
        Text(
            "샘플 컬러",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted,
            modifier = Modifier.padding(horizontal = ScreenPad)
        )
        Spacer(Modifier.height(9.dp))
        Row(
            Modifier.padding(horizontal = ScreenPad),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Profiles.PALETTE.forEachIndexed { index, hex ->
                val picked = hex.equals(color, true)
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(profileColor(hex))
                        .then(
                            if (picked) Modifier.border(2.dp, Velo.Text, CircleShape)
                            else Modifier
                        )
                        .clickable { color = hex },
                    contentAlignment = Alignment.Center
                ) {
                    if (picked) {
                        Icon(VeloIcons.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            Profiles.PALETTE_NAMES.getOrElse(Profiles.PALETTE.indexOfFirst { it.equals(color, true) }) { "직접 고른 색" } +
                " · 이 프로필을 쓰는 동안 앱의 포인트 컬러가 됩니다.",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            modifier = Modifier.padding(horizontal = ScreenPad)
        )
        Spacer(Modifier.height(22.dp))

        // ---- the account --------------------------------------------------
        Box(Modifier.padding(horizontal = ScreenPad)) {
            SettingGroup(title = "LK 계정") {
                if (linkedEmail != null) {
                    Text(
                        "LK $linkedEmail",
                        style = MaterialTheme.typography.titleMedium,
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "이 프로필의 좋아요·재생목록·기록이 이 계정의 프로필 자리로만 동기화됩니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                    Spacer(Modifier.height(10.dp))
                    ProfilePill("로그아웃") {
                        if (profile == null) return@ProfilePill
                        scope.launch {
                            runCatching { LkAuth.signOutOf(profile.id) }
                            linkedEmail = null
                            if (isActive) VeloSync.signOut()
                            notice = "이 프로필의 LK 계정을 로그아웃했습니다."
                            noticeError = false
                        }
                    }
                } else {
                    Text(
                        "이 프로필은 아직 LK 계정이 없습니다. 이 기기에만 저장되며, " +
                            "다 따로 계정을 붙이면 다른 기기와 이어서 들을 수 있습니다.",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2
                    )
                    Spacer(Modifier.height(10.dp))
                    ProfileField(mail, "이메일", KeyboardType.Email) { mail = it }
                    Spacer(Modifier.height(8.dp))
                    if (!codeMode || codeSent) {
                        ProfileField(
                            secret,
                            if (codeMode) "메일로 받은 6자리 코드" else "비밀번호",
                            if (codeMode) KeyboardType.Number else KeyboardType.Password,
                            password = !codeMode
                        ) { typed ->
                            secret = if (codeMode) typed.filter { it.isDigit() }.take(8) else typed
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!codeMode) {
                            ProfilePill(if (busy) "로그인 중…" else "로그인", filled = true) {
                                if (busy || profile == null) return@ProfilePill
                                busy = true
                                notice = null
                                scope.launch {
                                    val result = LkAuth.inSlot(profile.id) { LkAuth.signIn(mail, secret) }
                                    result.onSuccess {
                                        linkedEmail = it.email
                                        secret = ""
                                        if (isActive) VeloSync.onSignedIn()
                                        notice = "이 프로필에 LK 계정을 연결했습니다."
                                        noticeError = false
                                    }.onFailure {
                                        notice = it.message
                                        noticeError = true
                                    }
                                    busy = false
                                }
                            }
                            ProfilePill("코드로 로그인") {
                                codeMode = true
                                secret = ""
                                notice = null
                            }
                        } else if (!codeSent) {
                            ProfilePill(if (busy) "보내는 중…" else "코드 받기", filled = true) {
                                if (busy || profile == null) return@ProfilePill
                                busy = true
                                notice = null
                                scope.launch {
                                    LkAuth.sendCode(mail)
                                        .onSuccess {
                                            codeSent = true
                                            notice = "메일로 6자리 코드를 보냈습니다 · 스팸함도 확인해 주세요"
                                            noticeError = false
                                        }
                                        .onFailure {
                                            notice = it.message
                                            noticeError = true
                                        }
                                    busy = false
                                }
                            }
                            ProfilePill("비밀번호") {
                                codeMode = false
                                secret = ""
                                notice = null
                            }
                        } else {
                            ProfilePill(if (busy) "확인 중…" else "코드로 로그인", filled = true) {
                                if (busy || profile == null) return@ProfilePill
                                busy = true
                                notice = null
                                scope.launch {
                                    val result = LkAuth.inSlot(profile.id) { LkAuth.verifyCode(mail, secret) }
                                    result.onSuccess {
                                        linkedEmail = it.email
                                        secret = ""
                                        codeSent = false
                                        if (isActive) VeloSync.onSignedIn()
                                        notice = "이 프로필에 LK 계정을 연결했습니다."
                                        noticeError = false
                                    }.onFailure {
                                        notice = it.message
                                        noticeError = true
                                    }
                                    busy = false
                                }
                            }
                            ProfilePill("비밀번호") {
                                codeMode = false
                                codeSent = false
                                secret = ""
                                notice = null
                            }
                        }
                    }
                    if (profile == null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "계정은 프로필을 먼저 만든 뒤 편집에서 연결할 수 있습니다.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2
                        )
                    }
                }
                if (notice != null) {
                    Spacer(Modifier.height(9.dp))
                    Text(
                        notice.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (noticeError) Velo.Danger else Velo.Teal
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))

        // ---- save and delete ---------------------------------------------
        Row(
            Modifier.padding(horizontal = ScreenPad),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProfilePill(if (profile == null) "프로필 만들기" else "저장", filled = true) {
                val saved = if (profile == null) {
                    store.add(
                        name = name,
                        color = color,
                        avatar = avatar.takeIf { it.isNotBlank() }
                    ).let { created ->
                        // A new profile is switched to when it was made from the picker's
                        // 관리 page: the listener asked for a new one to use.
                        ProfileSwitch.switchTo(context, created.id)
                        created
                    }
                } else {
                    val next = profile.copy(
                        name = name,
                        color = color,
                        avatarDataUrl = avatar.takeIf { it.isNotBlank() }
                    )
                    store.update(next)
                    next
                }
                onSaved(saved)
            }
            if (profile != null && profile.id != Profiles.DEFAULT_ID && store.profiles.value.size > 1) {
                ProfilePill(
                    if (confirmDelete) "정말 삭제" else "프로필 삭제",
                    danger = true
                ) {
                    if (!confirmDelete) {
                        confirmDelete = true
                        notice = "이 프로필의 좋아요·기록·재생목록·통계가 이 기기에서 지워집니다. 한 번 더 누르면 삭제합니다."
                        noticeError = true
                    } else {
                        store.remove(profile.id)
                        onDelete()
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            if (profile != null && profile.id == Profiles.DEFAULT_ID) {
                "첫 프로필은 이 기기의 원래 보관함이라 삭제할 수 없습니다."
            } else {
                "프로필을 지우면 그 프로필이 이 기기에 모아 둔 기록도 함께 지워집니다. " +
                    "계정에 동기화된 기록은 계정에 그대로 남습니다."
            },
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            modifier = Modifier.padding(horizontal = ScreenPad)
        )
        Spacer(Modifier.height(40.dp))
    }
}

/** The letter avatar used where a profile has no picture yet. */
@Composable
fun ProfileInitial(name: String, color: String, size: Dp = 34.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(profileColor(color).copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            name.trim().takeIf { it.isNotEmpty() }?.substring(0, 1) ?: "?",
            style = MaterialTheme.typography.labelLarge.copy(fontSize = (size.value * 0.42f).sp),
            color = profileColor(color),
            textAlign = TextAlign.Center
        )
    }
}
