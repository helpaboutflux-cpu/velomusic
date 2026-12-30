package com.velomusic.app.net

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Shared HTTP client. YouTube hands out its consent/visitor cookies on the first
 *  request, and the InnerTube player endpoint refuses requests without them, so one
 *  cookie jar is kept for the whole app. */
object Http {

    /** Browsing (web pages, lyrics sites). YouTube API calls pass the user agent of the
     *  client whose JSON they send instead; see [InnerTube]. */
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** Korean UI and Korean titles, whatever the device locale is (v2.15.14: en-US is only a weak fallback). */
    const val ACCEPT_LANGUAGE = "Accept-Language"
    const val ACCEPT_LANGUAGE_KOREAN = "ko-KR,ko;q=0.9,en-US;q=0.3"

    private val JSON = "application/json; charset=utf-8".toMediaType()

    private class Jar : CookieJar {
        val store = HashMap<String, MutableList<Cookie>>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(store) {
                val list = store.getOrPut(url.host) { ArrayList() }
                cookies.forEach { incoming ->
                    list.removeAll { it.name == incoming.name }
                    list.add(incoming)
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            synchronized(store) {
                val now = System.currentTimeMillis()
                return store[url.host].orEmpty().filter { it.expiresAt > now }
            }
        }
    }

    private val jar = Jar()

    /**
     * One connection pool for every client below (v2.15.9, from Lite v1.1.3): the TLS
     * handshake to a host is done once and the next request reuses the open HTTP/2
     * connection instead of paying for DNS + TCP + TLS again. A player call and the stream
     * it returns can even share the same pooled connection when they land on the same host.
     */
    private val pool: ConnectionPool by lazy { ConnectionPool(8, 5, TimeUnit.MINUTES) }

    /**
     * The shared dispatcher (v2.15.10). OkHttp's default allows only 5 running calls per host,
     * which one search overshoots the moment the background matching pass (up to four songs in
     * parallel, a few phrases each) is still running on music/YouTube: the next search then
     * waited for a background slot and timed out empty - "첫 검색만 빠르고 그 뒤로는 느려"
     * (2026-12-24). 16 per host still keeps the request burst gentle, and the search calls are
     * now cancelled on the socket itself when their coroutine ends ([postJsonCancellable]),
     * so nothing is left holding a slot after a timeout.
     */
    private val dispatcher: Dispatcher by lazy {
        Dispatcher().apply {
            maxRequests = 96
            maxRequestsPerHost = 16
        }
    }

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(pool)
            .cookieJar(jar)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            // One call can never hold a screen open longer than this, however the network
            // behaves: a lyric or playlist lookup that is stuck is abandoned and retried
            // rather than silently waiting for minutes.
            .callTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /**
     * The client for requests made as the signed-in listener. It carries no cookie jar at
     * all, so the `Cookie` header assembled from the in-app sign-in is the only one on the
     * wire: the anonymous jar cannot overwrite it, and playback requests (which must stay
     * anonymous) never pick up an account cookie by accident.
     */
    val authClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(pool)
            .cookieJar(okhttp3.CookieJar.NO_COOKIES)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /**
     * The client the audio stream itself is read through (v2.15.9, from Lite v1.1.3).
     *
     * It is built on [client], so both share the same connection pool: keep-alive and
     * HTTP/2 reuse work for the media downloads as well, and a googlevideo connection
     * opened for one song can carry the next range request of that song instead of a
     * fresh handshake. No cookie travels with it - googlevideo needs none, and the YouTube
     * cookies must stay on the InnerTube requests only. The call timeout is removed: a
     * 20 second ceiling would cut a song off mid-stream.
     */
    val mediaClient: OkHttpClient by lazy {
        client.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()
    }

    fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        userAgent: String = USER_AGENT
    ): Response {
        val b = Request.Builder().url(url)
        applyHeaders(b, headers, userAgent)
        return client.newCall(b.build()).execute()
    }

    /** Drops every cookie the app was holding: used when the YouTube account is removed. */
    fun clearCookies() {
        synchronized(jar.store) { jar.store.clear() }
    }

    fun postJson(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        userAgent: String = USER_AGENT,
        useAuthClient: Boolean = false
    ): Response {
        val b = Request.Builder()
            .url(url)
            .post(body.toRequestBody(JSON))
        applyHeaders(b, headers, userAgent)
        return (if (useAuthClient) authClient else client).newCall(b.build()).execute()
    }

    /** Deletes one resource (v2.15.17: dropping an old account snapshot row). */
    fun delete(
        url: String,
        headers: Map<String, String> = emptyMap(),
        userAgent: String = USER_AGENT
    ): Response {
        val b = Request.Builder().url(url).delete()
        applyHeaders(b, headers, userAgent)
        return client.newCall(b.build()).execute()
    }

    /**
     * Runs a request whose socket is really cancelled when the coroutine is cancelled or a
     * `withTimeout` runs out (v2.15.10). The blocking `execute()` cannot be interrupted, so a
     * timed-out search used to leave its HTTP call alive for the full 20s call timeout - a few
     * searches filled a host's slots and every later search queued behind them. OkHttp's own
     * async `enqueue` answers here, and cancelling the coroutine calls `cancel()` on the call.
     */
    private suspend fun awaitCall(call: Call): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else runCatching { response.close() }
            }
        })
    }

    suspend fun getCancellable(
        url: String,
        headers: Map<String, String> = emptyMap(),
        userAgent: String = USER_AGENT
    ): Response {
        val b = Request.Builder().url(url)
        applyHeaders(b, headers, userAgent)
        return awaitCall(client.newCall(b.build()))
    }

    suspend fun postJsonCancellable(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        userAgent: String = USER_AGENT,
        useAuthClient: Boolean = false
    ): Response {
        val b = Request.Builder()
            .url(url)
            .post(body.toRequestBody(JSON))
        applyHeaders(b, headers, userAgent)
        return awaitCall((if (useAuthClient) authClient else client).newCall(b.build()))
    }

    /** The user agent goes on first so that a client profile can never be mixed with the
     *  browser string: YouTube binds a googlevideo url to the agent that requested it. */
    private fun applyHeaders(builder: Request.Builder, headers: Map<String, String>, userAgent: String) {
        builder.header("User-Agent", userAgent)
        // Korean first, always. YouTube and every lyrics/catalogue source pick the
        // language of the titles they answer from this header; without it the phone's own
        // locale can come back as English ("Through the Night" instead of "밤편지").
        if (headers.keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            builder.header(ACCEPT_LANGUAGE, ACCEPT_LANGUAGE_KOREAN)
        }
        headers.forEach { (name, value) ->
            if (!name.equals("User-Agent", ignoreCase = true)) builder.header(name, value)
        }
    }
}
