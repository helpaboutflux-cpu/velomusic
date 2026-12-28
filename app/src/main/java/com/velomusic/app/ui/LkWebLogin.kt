package com.velomusic.app.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.velomusic.app.data.LkAuth
import com.velomusic.app.data.VeloSync
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Signing in to LK ID on the web, inside the app.
 *
 * The code mail cannot be the only way in: a project rate-limits the mail, a spam filter
 * eats it, and an address that is not an LK ID yet never gets one at all. The LK account
 * page already knows every path (Google, email + password, the six-digit code), so the
 * dialog simply opens that page. When the page has a session, the Supabase client has
 * written it to the page's localStorage; this screen reads that session out and keeps it
 * with the same keystore-backed store the rest of the account uses.
 */
@Composable
fun LkWebLoginDialog(
    onClose: () -> Unit,
    onSignedIn: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var status by remember { mutableStateOf("LK 계정 페이지를 불러오는 중…") }
    var failed by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { webView?.stopLoading() }
            runCatching { webView?.destroy() }
        }
    }

    suspend fun harvest(view: WebView): Boolean {
        // The LK sign-in page keeps its session with LemonCloud (`lemon_cloud_session`,
        // v2.15.15). The name below it is what a supabase-js page writes, kept as a fallback
        // for any other sign-in page the dialog is pointed at. The version before this one
        // only asked for the supabase-js key, which the live page never writes, so the
        // harvest could never find a session and the dialog sat on the page for ever.
        fun jsString(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"
        val sbKey = "sb-${LkAuth.PROJECT_URL.substringAfter("https://").substringBefore('.')}-auth-token"
        val js = """
            (function(){
              try {
                var keys = ['lemon_cloud_session', ${jsString(sbKey)}];
                for (var i = 0; i < keys.length; i++) {
                  var raw = window.localStorage.getItem(keys[i]);
                  if (raw) {
                    try { var o = JSON.parse(raw); if (o && o.access_token) return keys[i] + '|' + raw; } catch (e) {}
                  }
                }
                return '';
              } catch (e) { return ''; }
            })()
        """.trimIndent()
        var result: String? = null
        val done = java.util.concurrent.CountDownLatch(1)
        view.evaluateJavascript(js) { value ->
            result = value
            done.countDown()
        }
        runCatching { done.await(2, java.util.concurrent.TimeUnit.SECONDS) }
        val raw = result ?: return false
        // evaluateJavascript answers a JSON string literal: "<item>|<raw json>" (or '').
        val out = runCatching { JSONObject("{\"v\":$raw}").optString("v") }.getOrNull() ?: return false
        val text = out.substringAfter('|', "")
        if (text.isBlank() || text == "null") return false
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return false
        val access = json.optString("access_token")
        if (access.isBlank()) return false
        val refresh = json.optString("refresh_token")
        // supabase-js stores `expires_at` in seconds, LemonCloud stores it in milliseconds.
        val expiresAt = json.optLong("expires_at", 0L)
        val left = when {
            expiresAt <= 0L -> 3600L
            expiresAt > 10_000_000_000L -> ((expiresAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(60L)
            else -> (expiresAt - System.currentTimeMillis() / 1000L).coerceAtLeast(60L)
        }
        status = "로그인한 계정을 확인하는 중…"
        val outcome = LkAuth.adoptWebSession(access, refresh, left)
        return outcome.fold(
            onSuccess = { session ->
                VeloSync.onSignedIn()
                status = (session.email.ifBlank { "LK 계정" }) + " · 로그인했습니다"
                onSignedIn()
                true
            },
            onFailure = { error ->
                failed = true
                status = error.message ?: "로그인 정보를 읽지 못했습니다"
                false
            }
        )
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(Velo.Bg)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "LK ID 웹 로그인",
                            style = MaterialTheme.typography.titleLarge,
                            color = Velo.Text,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Google·이메일·코드 중 편한 방법으로 로그인하세요",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2
                        )
                    }
                    Text(
                        "닫기",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Text,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.wash(0.07f))
                            .clickable(onClick = onClose)
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!failed) {
                        CircularProgressIndicator(
                            color = Velo.Accent,
                            strokeWidth = 1.6.dp,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        status,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (failed) Velo.Danger else Velo.Muted,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(6.dp))
                AndroidView(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    factory = { context ->
                        WebView(context).apply {
                            @SuppressLint("SetJavaScriptEnabled")
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            CookieManager.getInstance().setAcceptCookie(true)
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    if (url != null && url.contains("access_token=")) {
                                        // A provider that answers straight in the fragment:
                                        // take the tokens from the url itself.
                                        val fragment = url.substringAfter('#', "")
                                        if (fragment.contains("access_token=")) {
                                            scope.launch {
                                                val params = fragment.split('&').mapNotNull {
                                                    val i = it.indexOf('=') 
                                                    if (i > 0) it.substring(0, i) to it.substring(i + 1) else null
                                                }.toMap()
                                                val access = params["access_token"].orEmpty()
                                                if (access.isNotBlank()) {
                                                    status = "로그인한 계정을 확인하는 중…"
                                                    LkAuth.adoptWebSession(
                                                        access,
                                                        params["refresh_token"].orEmpty(),
                                                        params["expires_in"]?.toLongOrNull() ?: 3600L
                                                    ).onSuccess {
                                                        VeloSync.onSignedIn()
                                                        onSignedIn()
                                                    }.onFailure {
                                                        failed = true
                                                        status = it.message ?: "로그인하지 못했습니다"
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            loadUrl(LkAuth.WEB_LOGIN_PAGE)
                            webView = this
                        }
                    }
                )
            }
        }
    }

    // The page writes the session into localStorage on its own; this watches for it and
    // stops as soon as the account is in.
    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        repeat(600) {
            delay(1_000)
            if (harvest(view)) return@LaunchedEffect
        }
    }
}
