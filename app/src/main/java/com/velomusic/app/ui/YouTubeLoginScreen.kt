package com.velomusic.app.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Signing in to YouTube, on YouTube's own page.
 *
 * A plain WebView opens Google's sign-in form with a mobile Chrome user agent (Google
 * refuses the default WebView agent), the listener types their password there and it
 * never reaches any code of this app. Once the cookie jar holds a session cookie, the
 * cookie header is read out, sealed by [com.velomusic.app.data.SecurePrefs] and handed
 * to [YouTubeAuth]; the account name and picture follow from one authenticated request.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeLoginScreen(onBack: () -> Unit, onSignedIn: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Google 계정으로 로그인하세요") }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    fun capture() {
        if (saving || saved) return
        val manager = CookieManager.getInstance()
        val cookies = YouTubeAuth.cookiesFromManager(manager) ?: return
        saving = true
        status = "계정을 확인하는 중"
        YouTubeAuth.signIn(context, cookies)
        scope.launch {
            val summary = withContext(Dispatchers.IO) { InnerTube.accountSummary() }
            if (summary != null) {
                YouTubeAuth.updateAccount(context, summary.name, summary.avatar, summary.channelUrl)
            }
            saving = false
            saved = true
            status = summary?.name?.let { "$it 계정으로 로그인했습니다" } ?: "로그인했습니다"
            onSignedIn()
        }
    }

    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onBack()
    }

    Column(Modifier.fillMaxSize().background(Velo.Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = ScreenPad, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconAction(VeloIcons.Back, "뒤로", onBack, size = 22.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("YouTube 로그인", style = MaterialTheme.typography.headlineSmall, color = Velo.Text)
                Text(
                    "비밀번호는 Google 페이지에만 입력되고 앱은 저장하지 않습니다",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 2
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ScreenPad, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (progress in 1..99) {
                CircularProgressIndicator(
                    color = Velo.Accent,
                    strokeWidth = 1.8.dp,
                    progress = { progress / 100f },
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                if (failed) "로그인하지 못했습니다. 다시 시도해 주세요." else status,
                style = MaterialTheme.typography.labelLarge,
                color = if (failed) Velo.Danger else if (saved) Velo.Teal else Velo.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.userAgentString = CHROME_MOBILE_UA
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.setSupportZoom(false)
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                progress = 5
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                progress = 100
                                CookieManager.getInstance().flush()
                                capture()
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean = false
                        }
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }
                        }
                        loadUrl(LOGIN_URL)
                    }.also { webView = it }
                },
                update = { webView = it }
            )
            if (saved) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Velo.Bg.copy(alpha = 0.94f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(VeloIcons.Check, null, tint = Velo.Teal, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(status, style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "홈과 유튜브 탭이 이 계정의 추천으로 채워집니다",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.Muted
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Velo.Text)
                                .clickable(onClick = onBack)
                                .padding(horizontal = 20.dp, vertical = 11.dp)
                        ) {
                            Text("완료", style = MaterialTheme.typography.labelLarge, color = Velo.Bg)
                        }
                    }
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ScreenPad, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(VeloIcons.Info, null, tint = Velo.Muted2, modifier = Modifier.size(15.dp))
            Text(
                "로그인 정보는 이 기기의 암호화된 저장소에만 남고 서버로 보내지 않습니다.",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                modifier = Modifier.weight(1f),
                maxLines = 2
            )
            Text(
                "상태 확인",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.AccentSoft,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { capture() }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.let { view ->
                runCatching {
                    view.stopLoading()
                    view.loadUrl("about:blank")
                    view.destroy()
                }
            }
            webView = null
        }
    }

    LaunchedEffect(Unit) {
        // A session that is already open makes the first page land straight on YouTube.
        if (YouTubeAuth.isSignedIn()) status = "이미 로그인되어 있습니다"
    }
}

private const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&hl=ko&continue=https%3A%2F%2Fwww.youtube.com%2F"

/**
 * Google blocks sign-in from the stock WebView agent, so the page is asked for as a
 * mobile Chrome would. The agent only affects the web pages; playback keeps using the
 * player clients in [InnerTube].
 */
private const val CHROME_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0.0.0 Mobile Safari/537.36"
