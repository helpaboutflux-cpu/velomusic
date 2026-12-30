package com.velomusic.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.velomusic.app.BuildConfig
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.BlockStore
import com.velomusic.app.data.LibraryBackup
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.LkAuth
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.RecoveryDiagnosis
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.TasteCenter
import com.velomusic.app.data.VeloSync
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 백업 및 복구 (v2.15.19): everything that used to crowd the LK account card on the 나 tab,
 * gathered on a page of its own - a sub page with a back key, never a popup.
 *
 *  - 클라우드 동기화 · 보관함 복구: 지금 동기화, 보관함 복구 (reads the account's rows and
 *    adds them to this profile; nothing here is deleted);
 *  - 오프라인 백업 파일: 내보내기 / 가져오기 of the whole library as JSON (works with no
 *    account and no network; the automatic before-import snapshot and the two-step
 *    overwrite confirmation are unchanged);
 *  - 서버 스냅샷 · 복구 진단: the read-only account diagnosis, its server snapshots and the
 *    key that merges any of them back into this profile.
 */
@Composable
fun BackupRestoreScreen(vm: MainViewModel, onBack: () -> Unit) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val sync by VeloSync.state.collectAsStateWithLifecycle()
    val lk by LkAuth.session.collectAsStateWithLifecycle()
    val signedIn = lk != null
    val listState = rememberLazyListState()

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
                Text("백업 및 복구", style = MaterialTheme.typography.headlineLarge, color = Velo.Text)
            }
        }

        // ---- ① 클라우드 동기화 · 보관함 복구 -------------------------------------------
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "클라우드 동기화 · 보관함 복구") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            Velo.Accent.copy(alpha = 0.22f),
                                            Velo.Teal.copy(alpha = 0.22f)
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (sync.syncing) VeloIcons.Cloud else VeloIcons.CloudDone,
                                null,
                                tint = Velo.Text,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (signedIn) lk?.name.orEmpty().ifBlank { "LK 계정" } else "로그인하지 않음",
                                style = MaterialTheme.typography.titleMedium,
                                color = Velo.Text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (signedIn) {
                                    listOf(
                                        lk?.email.orEmpty(),
                                        syncingLine(sync.syncing, sync.lastAt),
                                        if (sync.remoteEvents > 0) "기록 ${sync.remoteEvents}건" else ""
                                    ).filter { it.isNotBlank() }.joinToString(" · ")
                                } else {
                                    "계정에 로그인하면 이 기기와 계정의 보관함을 이어 줍니다"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = Velo.Muted2,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (sync.error != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(sync.error.orEmpty(), style = MaterialTheme.typography.labelMedium, color = Velo.Danger)
                    }
                    if (sync.message != null && sync.error == null) {
                        Spacer(Modifier.height(8.dp))
                        Text(sync.message.orEmpty(), style = MaterialTheme.typography.labelMedium, color = Velo.Teal)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        MePill(if (sync.syncing) "동기화 중…" else "지금 동기화", filled = true) {
                            if (!sync.syncing) VeloSync.syncNow()
                        }
                        MePill("보관함 복구", filled = false) {
                            if (!sync.syncing) VeloSync.recoverNow()
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "보관함 복구는 계정에 남아 있는 보관함을 다시 읽어 이 프로필에 합칩니다 · 기존 행은 지우지 않습니다",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                }
            }
        }

        // ---- ② 오프라인 백업 파일 (로그인·인터넷 없이도) ---------------------------------
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "오프라인 백업 파일") {
                    LibraryBackupCard(library, lk?.email.orEmpty())
                }
            }
        }

        // ---- ③ 서버 스냅샷 · 복구 진단 ---------------------------------------------------
        item {
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 6.dp)) {
                SettingGroup(title = "서버 스냅샷 · 복구 진단") {
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        MePill(if (sync.recoveryLoading) "진단 중…" else "복구 진단", filled = true) {
                            if (!sync.recoveryLoading) VeloSync.inspectNow()
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "계정 문서·프로필 몫·서버 스냅샷을 읽기 전용으로 보여 줍니다 · 스냅샷의 이 시점 합치기를 누르면 이 프로필에 더해집니다",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2
                    )
                    val recovery = sync.recovery
                    if (recovery != null) {
                        Spacer(Modifier.height(10.dp))
                        RecoveryPanel(recovery, vm.library.profileId)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

/**
 * The read-only account diagnosis (v2.15.17): the e-mail, when `velomusic:v1` was last
 * written, how many rows the document's top level and every share of `profileData` hold,
 * and the server snapshots - each with a key that merges it back into this profile. Only
 * rows are counted here; the panel changes nothing until one of its keys is pressed.
 */
@Composable
private fun RecoveryPanel(d: RecoveryDiagnosis, activeProfileId: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Velo.wash(0.05f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "복구 진단",
            style = MaterialTheme.typography.labelLarge,
            color = Velo.Text,
            fontWeight = FontWeight.SemiBold
        )
        if (d.error != null) {
            Text(d.error, style = MaterialTheme.typography.labelMedium, color = Velo.Danger)
        }
        if (d.email.isNotBlank()) DiagLine("계정", d.email)
        DiagLine(
            "velomusic:v1",
            buildString {
                append(if (d.updatedAt.isBlank()) "행 없음" else "최근 저장 " + d.updatedAt)
                if (d.docVersion > 0) append(" · 문서 v").append(d.docVersion)
                if (d.device.isNotBlank()) append(" · ").append(d.device)
            }
        )
        d.flat?.let { DiagLine(it.id, it.line()) }
        val active = Profiles.normalize(activeProfileId)
        d.shares.forEach { s ->
            val title = if (s.name.isNotBlank()) s.id + " · " + s.name else s.id
            DiagLine(title, s.line())
            if (Profiles.normalize(s.id) != active && s.rows > 0) {
                MePill("이 몫 합치기", filled = false) { VeloSync.restoreRemoteShare(s.id) }
            }
        }
        if (d.snapshots.isEmpty()) {
            Text(
                "서버 스냅샷 없음 · 앞으로 보관함을 저장할 때마다 그 전 값이 서버에 스냅샷으로 남습니다",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
        } else {
            Text(
                "서버 스냅샷 ${d.snapshots.size}개",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted,
                fontWeight = FontWeight.SemiBold
            )
            d.snapshots.forEach { snap ->
                DiagLine(
                    snap.stamp + if (snap.updatedAt.isNotBlank()) " · " + snap.updatedAt else "",
                    snap.share.line()
                )
                if (snap.share.rows > 0) {
                    MePill("이 시점 합치기", filled = false) { VeloSync.restoreSnapshot(snap.key) }
                }
            }
        }
        Text(
            "합치기는 지금 보관함에 더하기만 합니다 · 서버에 저장하기 전에 현재 값이 스냅샷으로 남습니다",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DiagLine(label: String, value: String) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Text,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            value.ifBlank { "—" },
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * The offline backup card (v2.15.17) that sits inside the LK account group.
 *
 * 내보내기 writes the whole library into a JSON file the listener picks with Android's own
 * file dialog; 가져오기 reads one back, keeps an automatic snapshot of the library on the
 * phone first, and offers the two ways to take it: 기존에 합치기 (union, nothing removed) or
 * 전체 덮어쓰기 (two presses to confirm). Neither touches the network, and neither needs
 * an account, so it works in airplane mode with nothing signed in.
 */
@Composable
private fun LibraryBackupCard(lib: LibraryStore, accountEmail: String) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeError by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<LibraryBackup.Parsed?>(null) }
    var previewName by remember { mutableStateOf("") }
    var snapshotName by remember { mutableStateOf("") }
    var overwriteStep by remember { mutableStateOf(0) }

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(LibraryBackup.MIME)) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        notice = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (!lib.awaitLoaded(3_000L)) {
                        throw LibraryBackup.BackupException("보관함을 읽는 중입니다. 잠시 후 다시 시도해 주세요")
                    }
                    val state = lib.state.value
                    val doc = LibraryBackup.build(
                        state = state,
                        taste = TasteCenter.profile.value,
                        queue = PlaybackManager.state.value.queue,
                        queueTitle = PlaybackManager.state.value.queueTitle,
                        blocks = BlockStore.current(context),
                        accountEmail = accountEmail,
                        profileId = lib.profileId,
                        device = android.os.Build.MODEL.ifBlank { "Android" },
                        appVersion = BuildConfig.VERSION_NAME
                    )
                    LibraryBackup.write(context, uri, doc.toString())
                    LibraryBackup.countsOf(state)
                }
            }
            busy = false
            result.onSuccess { c ->
                notice = "백업 파일을 저장했습니다 · " + c.line()
                noticeError = false
            }.onFailure { err ->
                notice = "저장하지 못했습니다: " + (err.message ?: err.javaClass.simpleName)
                noticeError = true
            }
        }
    }

    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        notice = null
        preview = null
        overwriteStep = 0
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = LibraryBackup.read(context, uri)
                    val parsed = LibraryBackup.parse(text)
                    val c = parsed.counts
                    if (c.total == 0 && parsed.state.recent.isEmpty()) {
                        throw LibraryBackup.BackupException("가져올 보관함 내용이 없습니다")
                    }
                    if (!lib.awaitLoaded(3_000L)) {
                        throw LibraryBackup.BackupException("보관함을 읽는 중입니다. 잠시 후 다시 시도해 주세요")
                    }
                    // Keep what this phone holds now before anything is merged or replaced.
                    val snap = lib.snapshotNow("before-import")
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "백업 파일"
                    Pair(parsed, Pair(name, snap?.name.orEmpty()))
                }
            }
            busy = false
            result.onSuccess { triple ->
                preview = triple.first
                previewName = triple.second.first
                snapshotName = triple.second.second
            }.onFailure { err ->
                notice = "가져오지 못했습니다: " + (err.message ?: err.javaClass.simpleName)
                noticeError = true
            }
        }
    }

    fun applyImport(parsed: LibraryBackup.Parsed, overwrite: Boolean) {
        if (busy) return
        busy = true
        notice = null
        overwriteStep = 0
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (!lib.awaitLoaded(3_000L)) {
                        throw LibraryBackup.BackupException("보관함을 읽는 중입니다. 잠시 후 다시 시도해 주세요")
                    }
                    val current = lib.state.value
                    if (overwrite) {
                        BlockStore.get(context).replaceAll(parsed.blocks)
                        lib.replaceAll(parsed.state)
                        TasteCenter.refresh(parsed.state)
                    } else {
                        val (nextState, nextBlocks) = LibraryBackup.union(current, BlockStore.current(context), parsed)
                        val lost = SyncMerge.lostRows(current, nextState)
                        if (lost.isNotEmpty()) {
                            throw LibraryBackup.BackupException(
                                "이 기기의 보관함을 지키려고 가져오기를 멈췄습니다 (" + lost.size + "건)"
                            )
                        }
                        BlockStore.get(context).mergeFrom(nextBlocks)
                        lib.replaceAll(nextState)
                        TasteCenter.refresh(nextState)
                    }
                    LibraryBackup.countsOf(lib.state.value)
                }
            }
            busy = false
            result.onSuccess { c ->
                preview = null
                notice = (if (overwrite) "전체 덮어쓰기로 가져왔습니다" else "기존 보관함에 합쳤습니다") +
                    " · " + c.line() +
                    if (LkAuth.isSignedIn) " · 로그인 중이라 다음 동기화 때 계정에도 반영됩니다" else ""
                noticeError = false
            }.onFailure { err ->
                notice = "가져오지 못했습니다: " + (err.message ?: err.javaClass.simpleName)
                noticeError = true
            }
        }
    }

    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Text(
            "인터넷·로그인 없이 이 기기의 보관함 전체를 JSON 파일로 저장하고 다시 가져옵니다",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            MePill(if (busy) "처리 중…" else "내보내기", filled = true) {
                if (!busy) {
                    notice = null
                    preview = null
                    createDoc.launch(LibraryBackup.fileName())
                }
            }
            MePill(if (busy) "처리 중…" else "가져오기", filled = false) {
                if (!busy) {
                    notice = null
                    openDoc.launch(arrayOf("*/*"))
                }
            }
        }
        preview?.let { parsed ->
            val c = parsed.counts
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Velo.wash(0.05f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "가져올 백업",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Text,
                    fontWeight = FontWeight.SemiBold
                )
                Text(c.line(), style = MaterialTheme.typography.labelMedium, color = Velo.Text)
                val meta = listOf(
                    previewName,
                    if (parsed.exportedAtText.isNotBlank()) parsed.exportedAtText + " 저장" else "",
                    if (parsed.appVersion.isNotBlank()) "v" + parsed.appVersion else "",
                    parsed.accountEmail
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    if (snapshotName.isNotBlank()) "먼저 지금 보관함을 기기 안에 자동 스냅샷으로 저장했습니다 · " + snapshotName
                    else "자동 스냅샷을 만들지 못했습니다 · 합치기는 기존 행을 지우지 않습니다",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    MePill(if (busy) "가져오는 중…" else "기존에 합치기", filled = true) {
                        applyImport(parsed, overwrite = false)
                    }
                    MePill(
                        when (overwriteStep) {
                            0 -> "전체 덮어쓰기"
                            1 -> "전체 덮어쓰기 (1/2 확인)"
                            else -> "정말 덮어쓰기 (2/2)"
                        },
                        filled = false
                    ) {
                        if (!busy) {
                            if (overwriteStep < 2) overwriteStep += 1
                            else applyImport(parsed, overwrite = true)
                        }
                    }
                }
                if (overwriteStep == 1) {
                    Text(
                        "전체 덮어쓰기는 지금 보관함을 이 백업 파일로 통째로 바꿉니다. 한 번 더 눌러 확인해 주세요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Danger
                    )
                } else if (overwriteStep == 2) {
                    Text(
                        "정말 덮어씁니다 · 이 버튼을 다시 누르면 지금 보관함이 백업 파일의 내용으로 교체됩니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Danger
                    )
                }
                MePill("취소", filled = false) {
                    preview = null
                    overwriteStep = 0
                }
            }
        }
        if (notice != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                notice.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = if (noticeError) Velo.Danger else Velo.Teal
            )
        }
    }
}
