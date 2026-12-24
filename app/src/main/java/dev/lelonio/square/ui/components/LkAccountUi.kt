package dev.lelonio.square.ui.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.regular.CloudArrowDown
import com.adamglin.phosphoricons.regular.CloudCheck
import dev.lelonio.square.R
import dev.lelonio.square.ui.glass.LiquidButton
import dev.lelonio.square.ui.glass.LocalAppBackdrop
import dev.lelonio.square.ui.glass.pressable
import dev.lelonio.square.ui.theme.Ink
import dev.lelonio.square.ui.theme.InkDim
import dev.lelonio.square.ui.theme.lightPage
import dev.lelonio.square.ui.theme.pageGround
import dev.lelonio.square.velo.data.LkAuth
import dev.lelonio.square.velo.data.SyncState
import dev.lelonio.square.velo.data.VeloSync
import kotlinx.coroutines.launch

/** How long ago a sync was, in the app's short Korean. Pure, so it is tested. */
object LkFormat {
    fun ago(now: Long, at: Long): String {
        if (at <= 0L) return ""
        val delta = (now - at).coerceAtLeast(0L)
        val min = delta / 60_000L
        return when {
            min < 1 -> "방금 전"
            min < 60 -> "${min}분 전"
            min < 60 * 24 -> "${min / 60}시간 전"
            else -> "${min / (60 * 24)}일 전"
        }
    }
}

/**
 * The one card that asks the listener to sign in with their LK account, drawn
 * like an unlit filter chip: a shade off the ground, a hairline, and one action
 * in ink, so it belongs to the page in either theme. The shape and the spacing
 * are the same card the native sign-in hint used.
 */
@Composable
fun LkSignInBanner(onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (lightPage()) Color.White else Ink.copy(alpha = 0.07f))
            .border(1.dp, Ink.copy(alpha = if (lightPage()) 0.07f else 0.09f), shape)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Ink.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    PhosphorIcons.Regular.CloudArrowDown,
                    contentDescription = null,
                    tint = Ink,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                stringResource(R.string.lk_sign_in_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = Ink.copy(alpha = 0.8f),
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, top = 1.dp),
            )
        }
        Box(
            Modifier
                .padding(top = 14.dp)
                .align(Alignment.End)
                .pressable(onSignIn, pressedScale = 0.96f)
                .height(38.dp)
                .clip(CircleShape)
                .background(Ink)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.lk_sign_in),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = pageGround(),
                maxLines = 1,
            )
        }
    }
}

/**
 * The inline LK account: signed in, who it is and the two buttons; signed out,
 * one row that opens the sign-in sheet.
 */
@Composable
fun LkAccountSection(
    onOpenLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val session by LkAuth.session.collectAsStateWithLifecycle()
    val sync by VeloSync.state.collectAsStateWithLifecycle()
    val current = session
    if (current == null) {
        Row(
            modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenLogin)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                PhosphorIcons.Regular.CloudArrowDown,
                contentDescription = null,
                tint = Ink,
                modifier = Modifier.size(20.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.lk_account), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.lk_sign_in_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkDim,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                stringResource(R.string.lk_sign_in),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Ink,
            )
        }
        return
    }

    Column(modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (sync.syncing) PhosphorIcons.Regular.CloudArrowDown else PhosphorIcons.Regular.CloudCheck,
                contentDescription = null,
                tint = Ink,
                modifier = Modifier.size(20.dp),
            )
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    current.name.ifBlank { current.email.substringBefore('@') }.ifBlank { stringResource(R.string.lk_account) },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf(current.email, syncLine(sync)).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkDim,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (sync.error != null) {
            Text(
                sync.error.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFFF453A),
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Row(
            Modifier.padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LinkPill(
                label = if (sync.syncing) stringResource(R.string.lk_syncing) else stringResource(R.string.lk_sync_now),
                filled = true,
            ) { if (!sync.syncing) VeloSync.syncNow() }
            LinkPill(label = stringResource(R.string.log_out), filled = false) { VeloSync.signOut() }
        }
    }
}

/** A short status line under the account name. */
@Composable
private fun syncLine(sync: SyncState): String {
    val now = remember(sync.lastAt) { System.currentTimeMillis() }
    return when {
        sync.syncing -> stringResource(R.string.lk_syncing)
        sync.lastAt <= 0L -> stringResource(R.string.lk_never_synced)
        else -> stringResource(R.string.lk_sync_status, LkFormat.ago(now, sync.lastAt))
    }
}

@Composable
private fun LinkPill(label: String, filled: Boolean, onClick: () -> Unit) {
    val shape = CircleShape
    Box(
        Modifier
            .pressable(onClick, pressedScale = 0.95f)
            .height(34.dp)
            .clip(shape)
            .background(if (filled) Ink else Color.Transparent)
            .border(1.dp, Ink.copy(alpha = 0.22f), shape)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (filled) pageGround() else Ink,
            maxLines = 1,
        )
    }
}

/**
 * The LK sign-in sheet: email, a six-digit code to the mail, and the session
 * the app keeps from there. One pane of the app's own glass, short copy, and
 * the same buttons every other sheet here has.
 */
@Composable
fun LkLoginSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onSignedIn: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeError by remember { mutableStateOf(false) }
    var needsSignup by remember { mutableStateOf(false) }

    val backdrop = LocalGlassSheetHost.current?.backdrop ?: LocalAppBackdrop.current
    val ink = if (dev.lelonio.square.ui.theme.LocalLightTheme.current) Color.Black else Color.White

    GlassSheet(
        visible = visible,
        onDismiss = onDismiss,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
        scrollable = true,
    ) {
        SheetTitle(stringResource(R.string.lk_log_in_title))
        GlassSearchBar(
            query = email,
            onQuery = { email = it.trim() },
            placeholder = stringResource(R.string.lk_email),
            icon = null,
            imeAction = androidx.compose.ui.text.input.ImeAction.Next,
            modifier = Modifier.padding(top = 16.dp),
            backdrop = backdrop,
        )
        if (sent) {
            GlassSearchBar(
                query = code,
                onQuery = { code = it.filter(Char::isDigit).take(6) },
                placeholder = stringResource(R.string.lk_code),
                icon = null,
                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                modifier = Modifier.padding(top = 10.dp),
                backdrop = backdrop,
            )
        }
        if (notice != null) {
            Text(
                notice.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = if (noticeError) Color(0xFFFF453A) else ink.copy(alpha = 0.65f),
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LiquidButton(
                onClick = onDismiss,
                backdrop = backdrop,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.close), color = ink, fontSize = 17.sp)
            }
            LiquidButton(
                onClick = {
                    if (busy) return@LiquidButton
                    busy = true
                    notice = null
                    noticeError = false
                    needsSignup = false
                    scope.launch {
                        if (!sent) {
                            LkAuth.sendCode(email)
                                .onSuccess {
                                    sent = true
                                    notice = "메일로 인증 코드를 보냈습니다"
                                    noticeError = false
                                }
                                .onFailure {
                                    notice = it.message
                                    noticeError = true
                                    needsSignup = it is LkAuth.NotRegistered
                                }
                        } else {
                            LkAuth.verifyCode(email, code)
                                .onSuccess {
                                    VeloSync.onSignedIn()
                                    code = ""
                                    notice = null
                                    onSignedIn()
                                    onDismiss()
                                }
                                .onFailure {
                                    notice = it.message
                                    noticeError = true
                                }
                        }
                        busy = false
                    }
                },
                backdrop = backdrop,
                enabled = !busy && email.isNotBlank() && (!sent || code.length >= 6),
                tint = dev.lelonio.square.ui.theme.Accent,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    when {
                        busy -> stringResource(R.string.lk_syncing)
                        sent -> stringResource(R.string.lk_verify)
                        else -> stringResource(R.string.lk_send_code)
                    },
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (needsSignup) {
            Text(
                stringResource(R.string.lk_create_id),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = ink,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !busy) {
                        if (busy) return@clickable
                        busy = true
                        notice = null
                        scope.launch {
                            LkAuth.sendCode(email, createUser = true)
                                .onSuccess {
                                    sent = true
                                    needsSignup = false
                                    notice = "메일로 인증 코드를 보냈습니다"
                                    noticeError = false
                                }
                                .onFailure {
                                    notice = it.message
                                    noticeError = true
                                }
                            busy = false
                        }
                    }
                    .padding(top = 14.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}
