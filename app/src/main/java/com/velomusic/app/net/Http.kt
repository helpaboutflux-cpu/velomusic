package com.velomusic.app.net

import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import kotlinx.coroutines.suspendCancellableCoroutine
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

    /** Korean UI and Korean titles, whatever the device locale is. */
    const val ACCEPT_LANGUAGE = "Accept-Language"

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
     * One connection pool for every client below (v1.1.3): the TLS handshake to a host is
     * done once and the next request reuses the open HTTP/2 connection instead of paying
     * for DNS + TCP + TLS again. A player call and the stream it returns can even share
     * the same pooled connection when they land on the same host.
     */
    private val pool: ConnectionPool by lazy { ConnectionPool(8, 5, TimeUnit.MINUTES) }

    /**
     * v1.1.7: a search asks several endpoints at once (iTunes, www.youtube.com, YouTube
     * Music, artists, playlists) and the background matching rides beside it. OkHttp's
     * default of 5 calls per host queued the extra ones behind the slowest endpoint, so the
     * per-host ceiling is raised here; the calls themselves are short and cancellable.
     */
    private val dispatcher: okhttp3.Dispatcher by lazy {
        okhttp3.Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }
    }

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(pool)
            .dispatcher(dispatcher)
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
     * The client the audio stream itself is read through (v1.1.3).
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

    /**
     * v1.1.7: the same GET as [get], but tied to the calling coroutine.
     *
     * A blocking `execute()` on a Dispatchers.IO thread cannot be interrupted when the
     * coroutine that asked for it is cancelled (a newer search replaced it, the screen went
     * away): the socket stays open until its timeout, and a burst of those is what made the
     * second search queue behind the first one's abandoned requests. Enqueued OkHttp calls
     * are cancelled for real - the call is dropped from the queue and its socket closed -
     * the moment the coroutine is cancelled.
     */
    suspend fun getSuspend(
        url: String,
        headers: Map<String, String> = emptyMap(),
        userAgent: String = USER_AGENT
    ): Response {
        val b = Request.Builder().url(url)
        applyHeaders(b, headers, userAgent)
        return client.newCall(b.build()).await()
    }

    /** [postJson] for a coroutine: cancelled with the coroutine that asked for it. */
    suspend fun postJsonSuspend(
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
        return (if (useAuthClient) authClient else client).newCall(b.build()).await()
    }

    private suspend fun okhttp3.Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation {
            runCatching { cancel() }
        }
        enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                if (cont.isCancelled) return
                cont.resumeWithException(e)
            }

            override fun onResponse(call: okhttp3.Call, response: Response) {
                if (cont.isCancelled) {
                    runCatching { response.close() }
                    return
                }
                cont.resume(response)
            }
        })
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

    /** The user agent goes on first so that a client profile can never be mixed with the
     *  browser string: YouTube binds a googlevideo url to the agent that requested it. */
    private fun applyHeaders(builder: Request.Builder, headers: Map<String, String>, userAgent: String) {
        builder.header("User-Agent", userAgent)
        // Korean first, always. YouTube and every lyrics/catalogue source pick the
        // language of the titles they answer from this header; without it the phone's own
        // locale can come back as English ("Through the Night" instead of "밤편지").
        if (headers.keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            builder.header(ACCEPT_LANGUAGE, "ko-KR,ko;q=0.9,en;q=0.7")
        }
        headers.forEach { (name, value) ->
            if (!name.equals("User-Agent", ignoreCase = true)) builder.header(name, value)
        }
    }
}
