package com.velomusic.app.net

import com.velomusic.app.data.ArtistMusic
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.ChannelCard
import com.velomusic.app.data.ChannelHeaderInfo
import com.velomusic.app.data.Collection
import com.velomusic.app.data.MusicSection
import com.velomusic.app.data.PlaylistCard
import com.velomusic.app.data.RelatedArtist
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.data.WatchMeta
import com.velomusic.app.player.PlaybackLog
import com.velomusic.app.util.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** One stream returned by the InnerTube player response. */
data class Format(
    val itag: Int,
    val mime: String,
    val bitrate: Long,
    val url: String?,
    val contentLength: Long,
    val height: Int,
    val quality: String
) {
    val isAudio: Boolean get() = mime.startsWith("audio/")
    val isMp4: Boolean get() = mime.contains("mp4")
}

data class CaptionTrack(
    val language: String,
    val name: String,
    val kind: String?,
    val baseUrl: String
)

data class PlayerData(
    val videoId: String,
    val title: String,
    val author: String,
    val lengthSec: Long,
    val thumbnail: String?,
    val audio: List<Format>,
    val video: List<Format>,
    val progressive: List<Format>,
    val captions: List<CaptionTrack>,
    val playable: Boolean,
    val reason: String?,
    /** The video's own public view count, as YouTube reports it (0 when it did not). */
    val viewCount: Long = 0L,
    /** The user agent of the client that issued [audio]/progressive urls. googlevideo
     *  binds a url to the agent that asked for it, so playback has to reuse this one. */
    val userAgent: String = ""
) {
    /**
     * YouTube refused to hand out streams at all (its bot check, or a client it no longer
     * serves streams to) rather than this one video being unavailable. Such an answer is
     * worth one delayed retry with a fresh visitor id, and worth telling the listener
     * apart from "this song is gone".
     */
    val refused: Boolean get() = !playable && InnerTube.isRefusal(reason)

    /** A progressive (audio + video in one file) stream is what the video mode needs. */
    val hasProgressiveVideo: Boolean get() = progressive.any { it.url != null }
}

/**
 * Talks to YouTube's InnerTube endpoints directly. Search on the video side is handled
 * by NewPipeExtractor (see [YouTubeSource]); this class covers what that library does not
 * expose: the player response with direct stream URLs, YouTube Music search/home/charts
 * and the Music lyrics page.
 */
object InnerTube {

    private const val KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"

    /**
     * One InnerTube client: the JSON body identity, the *matching* user agent and the
     * client headers. They have to travel together. A desktop Chrome user agent next to
     * an ANDROID client JSON, or a client name header that does not belong to the agent,
     * is what makes YouTube answer the player call with a playability error (or hand out
     * googlevideo urls that 403 on a carrier network).
     */
    class Client(
        val label: String,
        val json: JSONObject,
        val userAgent: String,
        val clientId: Int,
        val clientVersion: String
    ) {
        val headers: Map<String, String> = linkedMapOf(
            "Content-Type" to "application/json",
            "X-Youtube-Client-Name" to clientId.toString(),
            "X-Youtube-Client-Version" to clientVersion
        )

        fun describe(): String = "$label|$clientId|$clientVersion|$userAgent"
    }

    /**
     * ANDROID_VR first: it returns plain `url` fields (no signatureCipher, no proof of
     * origin token) which is the combination that actually plays from a phone network.
     *
     * The version matters both ways. 1.65.10 is what yt-dlp pins, but the urls it hands
     * out answered 403 to every byte request from here (they are token bound), so that
     * version gives a playable-looking answer and a stream that never opens. 1.60.19
     * answers with the same direct urls and they really serve bytes, so this stays.
     */
    val androidVrClient = Client(
        label = "ANDROID_VR",
        json = JSONObject()
            .put("clientName", "ANDROID_VR")
            .put("clientVersion", "1.60.19")
            .put("deviceMake", "Oculus")
            .put("deviceModel", "Quest 3")
            .put("osName", "Android")
            .put("osVersion", "12L")
            .put("androidSdkVersion", 32)
            .put("hl", "ko")
            .put("gl", "KR"),
        userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 " +
            "(Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
        clientId = 28,
        clientVersion = "1.60.19"
    )

    val androidClient = Client(
        label = "ANDROID",
        json = JSONObject()
            .put("clientName", "ANDROID")
            .put("clientVersion", "20.10.38")
            .put("androidSdkVersion", 34)
            .put("osName", "Android")
            .put("osVersion", "14")
            .put("hl", "ko")
            .put("gl", "KR"),
        userAgent = "com.google.android.youtube/20.10.38 " +
            "(Linux; U; Android 14; ko_KR; SM-S928N Build/UP1A.231005.007) gzip",
        clientId = 3,
        clientVersion = "20.10.38"
    )

    val iosClient = Client(
        label = "IOS",
        json = JSONObject()
            .put("clientName", "IOS")
            .put("clientVersion", "20.10.4")
            .put("deviceMake", "Apple")
            .put("deviceModel", "iPhone16,2")
            .put("osName", "iPhone")
            .put("osVersion", "18.3.2.22D82")
            .put("hl", "ko")
            .put("gl", "KR"),
        userAgent = "com.google.ios.youtube/20.10.4 " +
            "(iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
        clientId = 5,
        clientVersion = "20.10.4"
    )

    val tvClient = Client(
        label = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
        json = JSONObject()
            .put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER")
            .put("clientVersion", "2.0")
            .put("hl", "ko")
            .put("gl", "KR"),
        userAgent = "Mozilla/5.0 (PlayStation; PlayStation 4/12.00) AppleWebKit/605.1.15 " +
            "(KHTML, like Gecko) Version/13.0 Safari/605.1.15",
        clientId = 85,
        clientVersion = "2.0"
    )

    /**
     * Apple's visionOS client. The last client YouTube still hands direct stream urls to
     * without a proof-of-origin token, so it is the fallback when the phone clients are
     * bot-checked. It only answers `OK` for a visitor id issued to it, which is why its
     * id is remembered per client (see [visitorByClient]).
     */
    val visionOsClient = Client(
        label = "VISIONOS",
        json = JSONObject()
            .put("clientName", "VISIONOS")
            .put("clientVersion", "0.1")
            .put("osName", "visionOS")
            .put("osVersion", "1.3.21O771")
            .put("deviceMake", "Apple")
            .put("deviceModel", "RealityDevice14,1")
            .put("hl", "ko")
            .put("gl", "KR"),
        userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) " +
            "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15",
        clientId = 101,
        clientVersion = "0.1"
    )

    /**
     * Tried in this order; the first one that yields direct, playable urls wins.
     *
     * The TV embed client is left out: YouTube has retired that version and answers every
     * request with "no longer supported", which only cost a round trip at the end of a
     * chain that had already failed. visionOS takes its place.
     */
    val playerClients: List<Client> =
        listOf(androidVrClient, androidClient, iosClient, visionOsClient)

    /**
     * Forgets what earlier calls learned. Only the tests need this: without it one test's
     * refused client would decide which client the next test sees first.
     */
    fun resetState() {
        preferredClientId = null
        visitorByClient.clear()
        visitorData = null
        warmed = false
        lastPlayerAt = 0L
    }

    private val remixClient = JSONObject()
        .put("clientName", "WEB_REMIX")
        .put("clientVersion", "1.20250401.01.00")
        .put("hl", "ko")
        .put("gl", "KR")

    /** Korean first, English only as the weak fallback (v2.15.14). */
    const val KOREAN_ACCEPT_LANGUAGE = "ko-KR,ko;q=0.9,en-US;q=0.3"

    private val remixHeaders = mapOf(
        "Content-Type" to "application/json",
        "X-Youtube-Client-Name" to "67",
        "X-Youtube-Client-Version" to "1.20250401.01.00",
        "Origin" to "https://music.youtube.com",
        "Referer" to "https://music.youtube.com/",
        "Accept-Language" to KOREAN_ACCEPT_LANGUAGE
    )

    /**
     * The desktop web client. Its browse pages (subscriptions, home, playlists) are the
     * ones that answer with the signed-in account's own content once a cookie and a
     * SAPISIDHASH are attached.
     */
    val webClient = Client(
        label = "WEB",
        json = JSONObject()
            .put("clientName", "WEB")
            .put("clientVersion", "2.20250620.00.00")
            .put("hl", "ko")
            .put("gl", "KR"),
        userAgent = Http.USER_AGENT,
        clientId = 1,
        clientVersion = "2.20250620.00.00"
    )

    private val webHeaders = mapOf(
        "Content-Type" to "application/json",
        "X-Youtube-Client-Name" to "1",
        "X-Youtube-Client-Version" to "2.20250620.00.00",
        "Origin" to "https://www.youtube.com",
        "Referer" to "https://www.youtube.com/",
        "Accept-Language" to KOREAN_ACCEPT_LANGUAGE
    )

    /** Settings: keep Korean home/chart answers (gl=KR, hl=ko) even over a VPN. */
    @Volatile var keepKorean: Boolean = true

    /** Settings: optional relay base for the YouTube Music endpoints (empty = direct). */
    @Volatile var musicProxyBase: String? = null

    @Volatile private var visitorData: String? = null

    /**
     * The visitor id each client was last handed. YouTube issues one per client and the
     * visionOS client only answers a request that carries its own, so they are kept apart
     * and sent back to the client they came from.
     */
    private val visitorByClient = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * The shortest gap between two background player calls. A burst of player requests is
     * what gets an address bot-checked in the first place, so the list warm-ups wait their
     * turn: a list that warms itself must never turn a phone's IP into a suspect.
     *
     * A call made for the song the listener just tapped is not a warm-up: it is one request
     * and it goes at once (v2.15.9, from Lite v1.1.3). Waiting behind a queued warm-up used
     * to add up to the whole gap to the wait before the first sound.
     */
    const val PLAYER_MIN_GAP_MS = 400L

    @Volatile private var lastPlayerAt = 0L

    private val gateLock = Any()

    fun shouldWait(lastAt: Long, now: Long): Boolean = now - lastAt < PLAYER_MIN_GAP_MS

    /** Background warm-up threads (Prefetch, PlaybackCache) are named with this prefix. */
    const val WARM_THREAD_PREFIX = "velo-prefetch"

    /** Whether the calling thread is a background warm-up rather than a tap's loading thread. */
    fun isBackgroundWarmThread(name: String = Thread.currentThread().name): Boolean =
        name.startsWith(WARM_THREAD_PREFIX)

    /**
     * Reserves the next player-call slot. Interactive calls take the current moment; a
     * background warm-up waits [PLAYER_MIN_GAP_MS] after whatever was reserved before it.
     * The reservation is made under the lock and the waiting happens outside of it, so a
     * sleeping warm-up never holds a tap back (v2.15.9).
     */
    fun reservePlayerSlot(interactive: Boolean, now: Long): Long = synchronized(gateLock) {
        if (interactive) {
            // A tap goes now. A slot a warm-up already reserved keeps its place in the
            // future, so the gap after it still holds; only the past is moved up to now.
            if (lastPlayerAt < now) lastPlayerAt = now
            now
        } else {
            val slot = maxOf(now, lastPlayerAt + PLAYER_MIN_GAP_MS)
            lastPlayerAt = slot
            slot
        }
    }

    /** Spaces player calls out; safe to call from any loading thread. */
    fun playerGate(interactive: Boolean = true) {
        val slot = reservePlayerSlot(interactive, System.currentTimeMillis())
        val wait = slot - System.currentTimeMillis()
        if (wait > 0) runCatching { Thread.sleep(wait) }
        if (!interactive) lastPlayerAt = maxOf(lastPlayerAt, System.currentTimeMillis())
    }

    /**
     * Answers that mean "YouTube will not give this app any streams at all", as opposed to
     * "this particular video cannot be played". They arrive in the request's language.
     */
    fun isRefusal(reason: String?): Boolean {
        if (reason.isNullOrBlank()) return false
        val lower = reason.lowercase()
        return lower.contains("client stream") ||      // Could not fetch any client streams
            lower.contains("not a bot") ||             // Sign in to confirm you're not a bot
            lower.contains("앱을 업데이트") ||
            lower.contains("재생 요청을 막고") ||
            reason.contains("클라이언트 스트림") ||
            reason.contains("봇이 아님")
    }

    @Volatile private var warmed: Boolean = false

    private val captionCache = java.util.concurrent.ConcurrentHashMap<String, List<CaptionTrack>>()

    /** Fetches the YouTube home page once so the cookie jar is filled. */
    @Synchronized
    fun warmUp() {
        if (warmed) return
        warmed = true
        runCatching {
            // Only the response headers are needed: YouTube hands out its visitor cookies
            // in Set-Cookie on this first answer, and Http's jar saves them before the call
            // returns. Reading the page body (a megabyte of scripts) held this lock and the
            // first player call of a launch behind a full download; closing the response
            // as soon as the headers have arrived keeps the cookies and lets the first
            // song start at once (v2.15.9, from Lite v1.1.3).
            Http.get("https://www.youtube.com/").use { }
        }
    }

    private fun post(
        host: String,
        path: String,
        body: JSONObject,
        headers: Map<String, String>,
        userAgent: String = Http.USER_AGENT,
        withAuth: Boolean = false,
        proxy: String? = null
    ): JSONObject {
        warmUp()
        val url = endpoint(host, path, proxy)
        val origin = if (host.startsWith("music.")) YouTubeAuth.MUSIC_ORIGIN else YouTubeAuth.ORIGIN
        val finalHeaders = if (withAuth) authHeaders(origin, headers) else headers
        Http.postJson(url, body.toString(), finalHeaders, userAgent, useAuthClient = withAuth).use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("InnerTube $path ${resp.code}")
            val json = JSONObject(text)
            json.optJSONObject("responseContext")?.optString("visitorData")
                ?.takeIf { it.isNotEmpty() }?.let { visitorData = it }
            return json
        }
    }

    /**
     * The same request for the search paths (v2.15.10): the socket itself is cancelled when
     * the coroutine is cancelled or its `withTimeout` expires, so a slow or blocked endpoint
     * leaves nothing behind to hold a connection slot for the next search.
     */
    private suspend fun postCancellable(
        host: String,
        path: String,
        body: JSONObject,
        headers: Map<String, String>,
        userAgent: String = Http.USER_AGENT,
        withAuth: Boolean = false,
        proxy: String? = null
    ): JSONObject {
        warmUp()
        val url = endpoint(host, path, proxy)
        val origin = if (host.startsWith("music.")) YouTubeAuth.MUSIC_ORIGIN else YouTubeAuth.ORIGIN
        val finalHeaders = if (withAuth) authHeaders(origin, headers) else headers
        Http.postJsonCancellable(url, body.toString(), finalHeaders, userAgent, useAuthClient = withAuth).use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("InnerTube $path ${resp.code}")
            val json = JSONObject(text)
            json.optJSONObject("responseContext")?.optString("visitorData")
                ?.takeIf { it.isNotEmpty() }?.let { visitorData = it }
            return json
        }
    }

    private fun endpoint(host: String, path: String, proxy: String? = null): String =
        if (!proxy.isNullOrBlank()) {
            proxy.trimEnd('/') + "/youtubei/v1/$path?key=$KEY&prettyPrint=false"
        } else {
            "https://$host/youtubei/v1/$path?key=$KEY&prettyPrint=false"
        }

    /**
     * Headers for a request made as the signed-in listener. The cookie alone is not
     * enough: Google also wants the SAPISIDHASH proof, and the hash is bound to the
     * `Origin` of the page the request pretends to come from.
     */
    private fun authHeaders(origin: String, base: Map<String, String>): Map<String, String> {
        val cookies = YouTubeAuth.cookies() ?: return base
        val auth = YouTubeAuth.authHeader(origin) ?: return base
        return LinkedHashMap<String, String>(base).apply {
            put("Cookie", cookies)
            put("Authorization", auth)
            put("X-Goog-AuthUser", "0")
            put("X-Origin", origin)
        }
    }

    private fun context(
        client: JSONObject,
        includeVisitor: Boolean = true,
        visitor: String? = null
    ): JSONObject {
        val c = JSONObject(client.toString())
        val id = visitor ?: visitorData
        if (includeVisitor && !id.isNullOrEmpty()) c.put("visitorData", id)
        // The interface and the titles are always Korean. This is what keeps a search
        // answer showing "밤편지" instead of its English translation; only the region may
        // be left to YouTube when the listener turned the Korean-recommendation switch off.
        c.put("hl", "ko")
        // The region travels with the language on every client: without gl=KR YouTube
        // answers with the global (often English) shelf even when hl=ko is set.
        if (keepKorean) {
            c.put("gl", "KR")
        } else {
            c.remove("gl")
        }
        return JSONObject().put("client", c)
    }

    // ------------------------------------------------------------------
    // Player
    // ------------------------------------------------------------------

    /** The client profile that last produced a playable response. */
    @Volatile private var preferredClientId: String? = null

    /** A player response is enough for audio-only playback: one direct audio url is all
     *  the audio stream needs. */
    fun audioReady(data: PlayerData): Boolean = data.audio.any { it.url != null }

    /** A response that can serve video playback: a muxed file, or a picture half to merge. */
    fun videoReady(data: PlayerData): Boolean =
        data.hasProgressiveVideo || data.video.any { it.url != null }

    /** A single muxed file (picture and sound in one) - the shape a phone network plays most reliably. */
    fun muxedReady(data: PlayerData): Boolean = data.progressive.any { it.url != null && it.height > 0 }

    /**
     * 4 = sound and a single muxed file (progressive), 3 = sound and a picture half to merge
     * (adaptive), 2 = sound urls only, 1 = no sound url.
     *
     * v2.15.16 counted an adaptive pair as 3 so a video item stopped at the first client.
     * v2.15.17 separates the two: 4 is the muxed file that played reliably on a phone
     * network and ends the chain at once; 3 still answers "picture ready", but a video item
     * asks one more client for a muxed file before it accepts the pair (see [runPlayers]).
     */
    fun scoreOf(data: PlayerData): Int = when {
        audioReady(data) && muxedReady(data) -> 4
        audioReady(data) && videoReady(data) -> 3
        audioReady(data) -> 2
        else -> 1
    }

    /**
     * Whether a client answer is enough to stop asking the next client (v2.15.9).
     *
     * A song item is one audio-only `velo://audio/…` stream (the video mode item is a
     * separate `velo://video/…` / `velo://merged/…` request). The old chain kept asking the
     * remaining clients for a progressive video (score 3) that an audio item never uses, so
     * every song waited for three more round trips - each one 400ms apart - before the
     * stream it already had was played. A video item (`needVideo = true`) still waits for
     * the picture-capable answer, exactly as before.
     */
    fun enoughForPlayback(score: Int, needVideo: Boolean): Boolean =
        if (needVideo) score >= 3 else score >= 2

    fun playerBlocking(
        videoId: String,
        skipAgents: Set<String> = emptySet(),
        demotedAgents: Set<String> = emptySet(),
        /** The item is a video (picture + sound); audio-only items stop at the first audio url. */
        needVideo: Boolean = false,
        /** A tap's own call: it does not wait behind background warm-ups. */
        interactive: Boolean = true
    ): PlayerData {
        warmUp()
        val allowed = playerClients.filter { client -> skipAgents.none { it == client.userAgent } }
        // v2.15.17 (Y4): every client already refused a stream for this video. Asking the
        // same four agents again does not find a new answer - it only deepens the bot gate
        // that refused them. Hand the refusal up at once.
        if (allowed.isEmpty()) {
            return PlayerData(
                videoId, "", "", 0, null,
                emptyList(), emptyList(), emptyList(), emptyList(),
                false, "유튜브가 잠시 재생 요청을 막고 있습니다 (모든 클라이언트 거절)"
            )
        }
        val preferred = preferredClientId
        // Start with the client that worked last time, and keep a client whose urls were
        // just refused behind the others: trying four profiles in order on every song is
        // most of the delay between tapping play and hearing sound, but a profile that
        // 403s on this network must not keep costing that delay either.
        val ordered = allowed.sortedWith(
            compareBy<Client> { client -> if (demotedAgents.any { it == client.userAgent }) 1 else 0 }
                .thenBy { client -> if (client.label == preferred) 0 else 1 }
        )
        val candidates = ordered

        val first = runPlayers(videoId, candidates, needVideo, interactive)
        if (first.playable || !isRefusal(first.reason)) return first

        // v2.15.17: a refused video item stops here. The 900ms second pass and the signed-in
        // retry are for sound, where a second client can still answer; for a picture the same
        // four calls would only be refused again and count against the address.
        if (needVideo) return first

        // A refusal is YouTube's bot gate, not this video: the same request carrying a
        // visitor id issued to that client usually passes. One short wait and one more
        // pass, then hand the failure up so the caller can use its other route instead of
        // hammering the endpoint.
        runCatching { Thread.sleep(900) }
        val second = runPlayers(videoId, candidates, needVideo, interactive)
        if (second.playable) return second
        // Last resort on a signed-in phone: the account's own session sometimes passes
        // where every anonymous client is refused.
        if (YouTubeAuth.isSignedIn()) {
            val signedIn = runCatching { fetchPlayer(videoId, webClient, withAuth = true) }.getOrNull()
            if (signedIn != null && signedIn.playable) return signedIn
        }
        return first.copy(reason = first.reason ?: second.reason)
    }

    /** How many extra clients a video item may ask for a muxed file after an adaptive answer (v2.15.17). */
    const val VIDEO_MUXED_EXTRA_CLIENTS = 1

    /** One pass over [candidates]; the first answer that is enough for this item, or the best. */
    private fun runPlayers(
        videoId: String,
        candidates: List<Client>,
        needVideo: Boolean = true,
        interactive: Boolean = true
    ): PlayerData {
        var best: PlayerData? = null
        var bestScore = -1
        var firstReason: String? = null
        var extraAsked = 0
        for (client in candidates) {
            // v2.15.17 (Y2): a video item that got an adaptive pair (score 3) asks at most ONE
            // more client for a single muxed file (score 4), then accepts the pair it has.
            // v2.15.16 stopped at the first adaptive answer; v2.15.9 asked all four clients
            // and the refusal retry pass on top. One extra call sits between the two.
            val askingExtra = needVideo && bestScore >= 3 && bestScore < 4
            if (askingExtra && extraAsked >= VIDEO_MUXED_EXTRA_CLIENTS) break
            if (askingExtra) extraAsked++
            val attempt = runCatching { fetchPlayer(videoId, client, interactive = interactive) }
            val data = attempt.getOrNull()
            if (data == null) {
                // v2.15.17 (Y3): the HTTP code or the failure itself goes to the diagnosis log.
                PlaybackLog.note(
                    "영상",
                    "player ${client.label} · 요청 실패 " + (attempt.exceptionOrNull()?.message?.take(48) ?: "")
                )
                continue
            }
            if (!data.playable) {
                // Keep the first answer: a later client's "no longer supported" says
                // nothing about why the first one refused.
                if (firstReason == null) firstReason = data.reason?.takeIf { it.isNotBlank() }
                PlaybackLog.note(
                    "영상",
                    "player ${client.label} · " + (data.reason?.take(44) ?: "재생 불가") +
                        " · audio ${data.audio.count { it.url != null }} · video ${data.video.count { it.url != null }} · muxed ${data.progressive.count { it.url != null }}"
                )
                continue
            }
            // Prefer a client that returned both sound and a muxed file; an adaptive pair is
            // picture-ready too (score 3).
            val score = scoreOf(data)
            PlaybackLog.note(
                "영상",
                "player ${client.label} · OK score $score" +
                    " · audio ${data.audio.count { it.url != null }} · video ${data.video.count { it.url != null }} · muxed ${data.progressive.count { it.url != null }}"
            )
            if (score > bestScore) {
                best = data
                bestScore = score
                preferredClientId = client.label
            }
            if (enoughForPlayback(score, needVideo)) {
                if (!needVideo) break
                // A muxed file (4) ends the chain now; an adaptive pair (3) still buys the one
                // extra client the next turn of the loop checks for.
                if (bestScore >= 4) break
            }
        }
        return best ?: PlayerData(
            videoId, "", "", 0, null,
            emptyList(), emptyList(), emptyList(), emptyList(),
            false, firstReason ?: "재생 정보를 가져오지 못했습니다"
        )
    }

    /**
     * A response only counts as playable when it carries a url we can hand to ExoPlayer.
     * A `streamingData` full of signatureCipher entries (no `url`) looks fine at a glance
     * but plays nothing, so that case has to fall through to the next client.
     */
    fun computePlayable(status: String, audio: List<Format>, progressive: List<Format>): Boolean =
        status == "OK" && (audio.any { it.url != null } || progressive.any { it.url != null })

    /** For diagnostics and tests: "label|clientId|clientVersion|userAgent" per client. */
    fun clientProfiles(): List<String> = playerClients.map { it.describe() }

    /** Player response of one specific client, without the fallback chain. */
    fun playerWith(videoId: String, client: Client): PlayerData = fetchPlayer(videoId, client)

    private fun fetchPlayer(
        videoId: String,
        client: Client,
        withAuth: Boolean = false,
        interactive: Boolean = true
    ): PlayerData {
        // The id this client was handed last time; a client that has none yet asks
        // anonymously and the answer carries one, which the retry pass then uses.
        val visitor = visitorByClient[client.label] ?: visitorData
        val body = JSONObject()
            .put("videoId", videoId)
            .put("context", context(client.json, includeVisitor = true, visitor = visitor))
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
        val headers = if (visitor.isNullOrEmpty()) {
            client.headers
        } else {
            LinkedHashMap(client.headers).apply { put("X-Goog-Visitor-Id", visitor) }
        }
        playerGate(interactive)
        val json = post(
            "www.youtube.com",
            "player",
            body,
            headers,
            client.userAgent,
            withAuth = withAuth
        )
        json.optJSONObject("responseContext")?.optString("visitorData")
            ?.takeIf { it.isNotEmpty() }
            ?.let { issued ->
                visitorByClient[client.label] = issued
                visitorData = issued
            }
        val status = json.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        val reason = json.optJSONObject("playabilityStatus")?.optString("reason")
        val details = json.optJSONObject("videoDetails")
        val streaming = json.optJSONObject("streamingData")

        val audio = ArrayList<Format>()
        val video = ArrayList<Format>()
        val progressive = ArrayList<Format>()

        fun readFormats(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val mime = f.optString("mimeType")
                val url = f.optString("url").takeIf { it.isNotEmpty() }
                val format = Format(
                    itag = f.optInt("itag"),
                    mime = mime,
                    bitrate = f.optLong("bitrate"),
                    url = url,
                    contentLength = f.optLong("contentLength"),
                    height = f.optInt("height"),
                    quality = f.optString("qualityLabel")
                )
                when {
                    mime.startsWith("audio/") -> audio.add(format)
                    else -> video.add(format)
                }
            }
        }
        readFormats(streaming?.optJSONArray("adaptiveFormats"))
        val formats = streaming?.optJSONArray("formats")
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val mime = f.optString("mimeType")
                val format = Format(
                    itag = f.optInt("itag"),
                    mime = mime,
                    bitrate = f.optLong("bitrate"),
                    url = f.optString("url").takeIf { it.isNotEmpty() },
                    contentLength = f.optLong("contentLength"),
                    height = f.optInt("height"),
                    quality = f.optString("qualityLabel")
                )
                if (mime.startsWith("audio/")) audio.add(format) else progressive.add(format)
            }
        }

        val captions = ArrayList<CaptionTrack>()
        json.optJSONObject("captions")
            ?.optJSONObject("playerCaptionsTracklistRenderer")
            ?.optJSONArray("captionTracks")
            ?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    val url = c.optString("baseUrl")
                    if (url.isEmpty()) continue
                    captions.add(
                        CaptionTrack(
                            language = c.optString("languageCode"),
                            name = c.optJSONObject("name")?.let { textOf(it.optJSONArray("runs")) }
                                ?: c.optString("vssId"),
                            kind = c.optString("kind").takeIf { it.isNotEmpty() && it != "null" },
                            baseUrl = url
                        )
                    )
                }
            }

        val thumbs = details?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val picture = thumbs?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }

        val views = details?.optLong("viewCount") ?: 0L
        if (views > 0) viewCounts[videoId] = views

        return PlayerData(
            videoId = videoId,
            title = details?.optString("title").orEmpty(),
            author = details?.optString("author").orEmpty(),
            lengthSec = details?.optLong("lengthSeconds") ?: 0L,
            thumbnail = picture,
            audio = audio.sortedByDescending { it.bitrate },
            video = video,
            progressive = progressive,
            captions = captions,
            playable = computePlayable(status, audio, progressive),
            reason = reason,
            viewCount = details?.optLong("viewCount") ?: 0L,
            userAgent = client.userAgent
        )
    }

    suspend fun player(videoId: String): PlayerData = withContext(Dispatchers.IO) { playerBlocking(videoId) }

    /** The view counts already learned from a player answer, per video id. */
    private val viewCounts = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * The video's public view count ("조회수"), or 0 when YouTube did not say.
     *
     * A player answer carries it beside the title, so a song that has played this session
     * already knows it; a song that has not costs one player request, the same one its
     * stream needs anyway.
     */
    suspend fun viewCount(videoId: String): Long {
        val id = videoId.trim()
        if (id.isEmpty()) return 0L
        viewCounts[id]?.let { return it }
        return runCatching { player(id).viewCount }.getOrDefault(0L)
            .also { if (it > 0) viewCounts[id] = it }
    }

    // ------------------------------------------------------------------
    // YouTube Music
    // ------------------------------------------------------------------

    /**
     * The hosts the YouTube Music (WEB_REMIX) endpoints are asked on, in order (v2.15.10).
     *
     * In Korea YouTube Music's own site is restricted for free/guest listening, so
     * `music.youtube.com` search can answer empty or hang. The same InnerTube endpoint is
     * served by `www.youtube.com` with the WEB_REMIX client (verified live 2026-12-24: the
     * same Art Track rows, 0.45s), and `www.youtube.com` works from a Korean connection with
     * no VPN or proxy. So `www.youtube.com` is asked FIRST and `music.youtube.com` is kept
     * only as a fallback; the search never depends on the restricted host.
     */
    fun musicHosts(): List<String> = listOf("www.youtube.com", "music.youtube.com")

    private fun musicPost(path: String, body: JSONObject, auth: Boolean = false): JSONObject {
        // A relay (if one is set in the settings) speaks for every Music call.
        musicProxyBase?.takeIf { it.isNotBlank() }?.let { proxy ->
            return post(
                "music.youtube.com",
                path,
                body,
                remixHeaders,
                Http.USER_AGENT,
                withAuth = auth,
                proxy = proxy
            )
        }
        var last: Throwable? = null
        for (host in musicHosts()) {
            try {
                return post(host, path, body, remixHeaders, Http.USER_AGENT, withAuth = auth)
            } catch (t: Throwable) {
                last = t
            }
        }
        throw last ?: IllegalStateException("YouTube Music 요청에 실패했습니다")
    }

    private suspend fun musicPostCancellable(path: String, body: JSONObject, auth: Boolean = false): JSONObject {
        musicProxyBase?.takeIf { it.isNotBlank() }?.let { proxy ->
            return postCancellable(
                "music.youtube.com",
                path,
                body,
                remixHeaders,
                Http.USER_AGENT,
                withAuth = auth,
                proxy = proxy
            )
        }
        var last: Throwable? = null
        for (host in musicHosts()) {
            try {
                return postCancellable(host, path, body, remixHeaders, Http.USER_AGENT, withAuth = auth)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                last = t
            }
        }
        throw last ?: IllegalStateException("YouTube Music 요청에 실패했습니다")
    }

    /**
     * A song search of the YouTube Music catalogue.
     *
     * The rows are released songs, and one whose title carries a stage marker the query
     * does not ("체포하겠어 (Live)" for a search of "체포하겠어") is dropped here: the music
     * catalogue holds live albums too, and a search is not the place to be surprised by
     * one (v2.0.2).
     */
    data class MusicSearchPage(val tracks: List<Track>, val continuation: String?)

    /** The continuation of the last Music search answer per query (v2.15.10). */
    private val lastContinuations = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun continuationFor(query: String): String? = lastContinuations[query.trim()]

    suspend fun musicSearch(query: String, filter: String = SONGS): List<Track> {
        val page = musicSearchPage(query, filter)
        val token = page.continuation
        if (token.isNullOrBlank()) lastContinuations.remove(query.trim())
        else lastContinuations[query.trim()] = token
        return page.tracks
    }

    suspend fun musicSearchPage(
        query: String,
        filter: String = SONGS,
        continuation: String? = null
    ): MusicSearchPage = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("context", context(remixClient))
        if (continuation.isNullOrBlank()) {
            body.put("query", query).put("params", filter)
        } else {
            body.put("continuation", continuation)
        }
        val json = musicPostCancellable("search", body)
        val items = ArrayList<JSONObject>()
        collect(json.optJSONObject("contents"), "musicResponsiveListItemRenderer", items)
        val rows = items.mapNotNull { musicItemToTrack(it) }
            // The uploader column is the artist for a catalogue row, never a broadcast channel:
            // handing the artist name to the stage-channel test dropped ordinary songs whose
            // singer happens to share a broadcaster's name (v2.15.10).
            .filter { !OfficialAudio.isStage(it.title, it.sourceChannel.orEmpty(), query) }
            // v2.15.11: a backing track, a cover, a rework and a compilation are not the song
            // either (a catalogue's SONGS answer holds instrumental editions too).
            .filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel.orEmpty(), query) }
        // The audio tracks first (v2.15.5): a SONGS answer can hold a music video (`OMV`)
        // beside the official audio (`ATV`), and the video is only a fallback when the
        // service holds no audio track for the song at all.
        // The audio tracks first (v2.15.5), and inside them the official Art Track first
        // (v2.15.9, from Lite v1.1.4): a SONGS answer can hold a music video (`OMV`)
        // beside the official audio (`ATV`). Art Tracks lead, other rows follow in the
        // catalogue's order, and the music video is only a fallback when the service holds
        // no audio track at all.
        val ranked = rows.sortedBy { musicVideoRank(it.videoType) }
        val audio = ranked.filter { musicVideoRank(it.videoType) < 2 }
        val out = if (audio.isNotEmpty()) audio else ranked
        MusicSearchPage(out, continuationToken(json))
    }

    private const val MUSIC_VIDEO_OMV = "MUSIC_VIDEO_TYPE_OMV"

    /**
     * How a YouTube Music row should be ranked by its own `musicVideoType` (v2.15.9).
     *
     * 0 = the released Art Track / official audio (`MUSIC_VIDEO_TYPE_ATV`, `MUSIC_AUDIO` or
     * any audio kind); 1 = anything else in catalogue order; 2 = the official music video
     * (`MUSIC_VIDEO_TYPE_OMV`), which never ranks ahead of the audio.
     */
    fun musicVideoRank(videoType: String?): Int = when {
        OfficialAudio.isArtTrackType(videoType) -> 0
        OfficialAudio.isMusicVideoType(videoType) -> 2
        else -> 1
    }

    /**
     * The official recording of a song for [query], as a list of candidates.
     *
     * YouTube Music's `SONGS` search first: every id it answers with is a released song.
     * Only when that answers nothing usable does the general YouTube search run, and every
     * row of it has to pass [OfficialAudio.isOfficialMusic] - an artist's `- Topic` channel,
     * the label's own upload, the artist's channel - so a stage, a fancam, a cover and a
     * re-upload never enter. [fallback] is the extractor, used when neither answers.
     */
    suspend fun officialSongSearch(
        query: String,
        limit: Int = 12,
        fallback: suspend () -> List<Track> = { emptyList() }
    ): List<Track> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        // v2.15.11: WEB_REMIX is restricted in Korea and may hang or answer empty. The first
        // catalogue is tried on a short budget only, then the general www.youtube.com WEB
        // search answers (below); a slow Music host never holds the lookup.
        val songs = withTimeoutOrNull(MUSIC_SEARCH_SHORT_MS) {
            runCatchingCancellable { musicSearch(q, SONGS) }.getOrDefault(emptyList())
        }.orEmpty()
            .filter { it.id.length == 11 }
            .distinctBy { it.id }
        if (songs.isNotEmpty()) return@withContext songs.take(limit)
        val web = runCatchingCancellable { webSearch(q, limit = limit * 2) }.getOrDefault(emptyList())
            .filter { it.id.length == 11 }
            // The softer search gate: a row is refused when it is a stage, a cover, a backing
            // track or a clip about the song - not because no channel could vouch for it.
            // The positive test refused ordinary uploads of real songs here (v2.14.0).
            .filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, q) }
            .distinctBy { it.id }
        if (web.isNotEmpty()) {
            // A label's own audio upload ("… Official Audio") from the general search comes
            // before the music videos, and one more query asks for it when the first answer
            // only holds the M/V (v2.15.10: some songs played their MV instead of the official
            // audio when the Music catalogue could not be reached).
            val official = web.filter { OfficialAudio.isOfficialAudioUpload(it) }
            if (official.isNotEmpty()) {
                return@withContext OfficialAudio.orderCandidates(q, (official + web).distinctBy { it.id }).take(limit)
            }
            val audioWeb = runCatchingCancellable { webSearch("$q official audio", limit = limit) }
                .getOrDefault(emptyList())
                .filter { it.id.length == 11 }
                .filter { OfficialAudio.isOfficialAudioUpload(it) }
                .filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, q) }
                .distinctBy { it.id }
            if (audioWeb.isNotEmpty()) {
                return@withContext OfficialAudio.orderCandidates(q, (audioWeb + web).distinctBy { it.id }).take(limit)
            }
            // v2.15.11: no official audio in the general answer - a studio-length lyric/audio
            // video comes before the official M/V (never the M/V first: the listener's rule).
            return@withContext OfficialAudio.orderCandidates(q, web).take(limit)
        }
        runCatchingCancellable { fallback() }.getOrDefault(emptyList())
            .filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, q) }
            .take(limit)
    }

    /** How long the first YouTube Music catalogue attempt waits before the WEB fallback. */
    private const val MUSIC_SEARCH_SHORT_MS = 2_500L

    suspend fun musicHome(signedIn: Boolean = false): List<MusicSection> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("browseId", "FEmusic_home")
            .put("context", context(remixClient))
        val json = musicPost("browse", body, auth = signedIn)
        buildSections(json)
    }

    suspend fun musicCharts(): List<MusicSection> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("browseId", "FEmusic_charts")
            .put("context", context(remixClient))
        val json = musicPost("browse", body)
        buildSections(json)
    }

    /**
     * What YouTube Music plays after [videoId]: the "다음 곡" shelf of the watch page. The
     * response mixes song rows and album/artist rows, so only things with a video id come
     * back as tracks.
     */
    suspend fun musicRelated(videoId: String): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("videoId", videoId)
                .put("context", context(remixClient))
            val json = musicPost("next", body)
            val rows = ArrayList<JSONObject>()
            collect(json, "musicResponsiveListItemRenderer", rows)
            val twoRow = ArrayList<JSONObject>()
            collect(json, "musicTwoRowItemRenderer", twoRow)
            (rows.mapNotNull { musicItemToTrack(it) } + twoRow.mapNotNull { twoRowTrack(it) })
                .filter { it.id.isNotBlank() && it.id != videoId }
                .distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    private var chartTracksCache: List<Track>? = null

    /**
     * Songs of a chart playlist. The anonymous Music charts page is a set of playlists,
     * so the top playlist is opened and its songs become the "지금 인기" row.
     */
    suspend fun chartPlaylistTracks(): List<Track> = withContext(Dispatchers.IO) {
        chartTracksCache?.let { return@withContext it }
        val cards = runCatching { musicCharts() }.getOrDefault(emptyList()).flatMap { it.cards }
        val playlists = cards.filter { it.pageType.contains("PLAYLIST") }
        val card = playlists.firstOrNull { it.title.contains("Top 100", true) }
            ?: playlists.firstOrNull()
        val tracks = card?.let { runCatching { musicBrowse(it.id).tracks }.getOrNull() }.orEmpty()
        if (tracks.isNotEmpty()) chartTracksCache = tracks
        tracks
    }

    /** The chart songs as YouTube videos (16:9 thumbnails). */
    suspend fun trendingVideos(): List<Track> = chartPlaylistTracks().map {
        it.copy(
            kind = TrackKind.VIDEO,
            thumbnail = "https://i.ytimg.com/vi/${it.id}/hqdefault.jpg"
        )
    }

    /**
     * A feed of videos for the YouTube tab when both the account's feed and the chart
     * playlist came back empty (v2.15.16).
     *
     * The anonymous `FEwhat_to_watch` feed answers with no videos in Korea, and the charts
     * page's Top 100 playlist can be refused as well - the YouTube tab then showed
     * "추천 영상을 불러오지 못했습니다" and nothing played. The general `www.youtube.com` WEB
     * search is the one door that still answers (Korean titles, 19+ videos): its rows are
     * turned into video tracks here, the same parsing the feed uses.
     */
    suspend fun webFeedVideos(limit: Int = 24): List<Track> = withContext(Dispatchers.IO) {
        val out = ArrayList<Track>()
        val seen = HashSet<String>()
        for (query in listOf("인기 뮤직비디오", "최신 뮤직비디오", "KPOP 뮤직비디오")) {
            if (out.size >= limit) break
            val rows = runCatchingCancellable { webSearch(query, limit = 24) }.getOrDefault(emptyList())
            rows.forEach { row ->
                if (row.id.length != 11) return@forEach
                if (row.durationSec > 0L && row.durationSec !in 20..1800) return@forEach
                if (!seen.add(row.id)) return@forEach
                out.add(
                    row.copy(
                        kind = TrackKind.VIDEO,
                        thumbnail = "https://i.ytimg.com/vi/${row.id}/hqdefault.jpg"
                    )
                )
            }
        }
        out.take(limit)
    }

    suspend fun musicBrowse(browseId: String, signedIn: Boolean = false): Collection = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("browseId", browseId)
            .put("context", context(remixClient))
        val json = musicPost("browse", body, auth = signedIn)
        val header = findFirst(json, "musicDetailHeaderRenderer")
            ?: findFirst(json, "musicResponsiveHeaderRenderer")
            ?: findFirst(json, "musicImmersiveHeaderRenderer")
            ?: findFirst(json, "musicVisualHeaderRenderer")
        val title = header?.let {
            textOf(it.optJSONObject("title")?.optJSONArray("runs"))
                ?: it.optJSONObject("title")?.optString("simpleText")
        }.orEmpty()

        var subtitle = ""
        header?.optJSONObject("subtitle")?.optJSONArray("runs")?.let { runs ->
            subtitle = textOf(runs).orEmpty()
        }
        if (subtitle.isEmpty()) {
            header?.optJSONObject("straplineTextOne")?.optJSONArray("runs")?.let { runs ->
                subtitle = textOf(runs).orEmpty()
            }
        }

        val thumb = header?.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            ?: header?.optJSONObject("thumbnail")?.optJSONObject("croppedSquareThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val image = largestThumb(thumb)

        val items = ArrayList<JSONObject>()
        collect(json.optJSONObject("contents"), "musicResponsiveListItemRenderer", items)
        val tracks = items.mapNotNull { musicItemToTrack(it) }
        Collection(browseId, title.ifEmpty { "재생목록" }, subtitle, image, tracks)
    }

    // ------------------------------------------------------------------
    // YouTube Music: an artist's own page (v2.15.5)
    // ------------------------------------------------------------------

    /**
     * The channel id (UC…) of the artist [name] from a YouTube Music artist search.
     *
     * This is the one quick answer that makes the artist page's songs, albums, related
     * artists and playlists reachable: everything else on the page is that channel's
     * browse answer. Null when the search answers no artist.
     */
    suspend fun artistChannelId(name: String): String? = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val body = JSONObject()
                .put("query", name.trim())
                .put("context", context(remixClient))
                .put("params", ARTISTS)
            val json = musicPost("search", body)
            val items = ArrayList<JSONObject>()
            collect(json.optJSONObject("contents"), "musicResponsiveListItemRenderer", items)
            for (item in items) {
                val eps = ArrayList<JSONObject>()
                collect(item, "browseEndpoint", eps)
                val hit = eps.firstOrNull { e ->
                    e.optJSONObject("browseEndpointContextSupportedConfigs")
                        ?.optJSONObject("browseEndpointContextMusicConfig")
                        ?.optString("pageType") == "MUSIC_PAGE_TYPE_ARTIST"
                }?.optString("browseId").orEmpty()
                if (hit.startsWith("UC")) return@runCatchingCancellable hit
            }
            null
        }.getOrNull()
    }

    /**
     * YouTube Music's artist page: the popular songs, albums, videos, related artists and
     * public playlists of the channel. One browse call answers all of them.
     */
    suspend fun musicArtist(channelId: String): ArtistMusic? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("browseId", channelId)
                .put("context", context(remixClient))
            parseArtist(musicPost("browse", body))
        }.getOrNull()
    }

    /** Pure: the artist browse answer in, the page's parts out. */
    fun parseArtist(json: JSONObject): ArtistMusic {
        val header = findFirst(json, "musicImmersiveHeaderRenderer")
            ?: findFirst(json, "musicResponsiveHeaderRenderer")
            ?: findFirst(json, "musicDetailHeaderRenderer")
        val name = header?.optJSONObject("title")?.let { t ->
            textOf(t.optJSONArray("runs")) ?: t.optString("simpleText")
        }.orEmpty()
        val avatar = header?.optJSONObject("thumbnail")?.let { t ->
            largestThumb(t.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails"))
                ?: largestThumb(t.optJSONObject("croppedSquareThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails"))
        }
        val subs = header?.optJSONObject("subscriptionButton")?.optJSONObject("subscribeButtonRenderer")
            ?.optJSONObject("subscriberCountText")?.let { tx -> textOf(tx.optJSONArray("runs")) ?: tx.optString("simpleText") }

        val songs = ArrayList<Track>()
        var allSongsId: String? = null
        findFirst(json, "musicShelfRenderer")?.let { shelf ->
            val contents = shelf.optJSONArray("contents")
            if (contents != null) {
                for (i in 0 until contents.length()) {
                    contents.optJSONObject(i)?.optJSONObject("musicResponsiveListItemRenderer")
                        ?.let { musicItemToTrack(it) }?.let { songs.add(it) }
                }
            }
            shelf.optJSONObject("bottomEndpoint")?.optJSONObject("browseEndpoint")
                ?.optString("browseId")?.takeIf { it.startsWith("VL") }?.let { allSongsId = it }
        }

        val albums = ArrayList<BrowseCard>()
        val videos = ArrayList<Track>()
        val related = ArrayList<RelatedArtist>()
        val playlists = ArrayList<PlaylistCard>()
        val carousels = ArrayList<JSONObject>()
        collect(json.optJSONObject("contents"), "musicCarouselShelfRenderer", carousels)
        for (carousel in carousels) {
            val title = textOf(
                carousel.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                    ?.optJSONObject("title")?.optJSONArray("runs")
            ).orEmpty()
            val contents = carousel.optJSONArray("contents")
                ?: carousel.optJSONObject("contents")?.optJSONArray("contents")
                ?: continue
            when {
                title.contains("아티스트") -> {
                    for (i in 0 until contents.length()) {
                        val item = contents.optJSONObject(i)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                        val ep = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                        val id = ep.optString("browseId")
                        if (!id.startsWith("UC")) continue
                        val n = textOf(item.optJSONObject("title")?.optJSONArray("runs")) ?: continue
                        val img = largestThumb(
                            item.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer")
                                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                        )
                        related.add(RelatedArtist(n, id, img))
                    }
                }
                title.contains("재생목록") -> {
                    for (i in 0 until contents.length()) {
                        val item = contents.optJSONObject(i)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                        val ep = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                        val type = ep.optJSONObject("browseEndpointContextSupportedConfigs")
                            ?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType").orEmpty()
                        val id = ep.optString("browseId")
                        if (!id.startsWith("VL") || (type.isNotEmpty() && !type.contains("PLAYLIST") && !type.contains("ALBUM"))) continue
                        if (type.contains("ALBUM")) continue
                        val t = textOf(item.optJSONObject("title")?.optJSONArray("runs")) ?: continue
                        val sub = textOf(item.optJSONObject("subtitle")?.optJSONArray("runs")).orEmpty()
                        val parts = sub.split("•").map { it.trim() }.filter { it.isNotEmpty() }
                        val uploader = parts.getOrNull(1)?.takeIf { it != "재생목록" }
                        val img = largestThumb(
                            item.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer")
                                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                        )
                        val listId = id.removePrefix("VL")
                        playlists.add(
                            PlaylistCard(
                                title = t,
                                url = "https://music.youtube.com/playlist?list=$listId",
                                thumbnail = img,
                                uploader = uploader
                            )
                        )
                    }
                }
                title.contains("동영상") || title.contains("라이브") || title.contains("공연") -> {
                    for (i in 0 until contents.length()) {
                        val item = contents.optJSONObject(i)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                        twoRowTrack(item)?.let { videos.add(it) }
                    }
                }
                title.contains("앨범") || title.contains("싱글") || title.contains("EP") -> {
                    for (i in 0 until contents.length()) {
                        val item = contents.optJSONObject(i)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                        twoRowCard(item)?.let { albums.add(it) }
                    }
                }
            }
        }
        return ArtistMusic(
            name = name,
            avatar = avatar,
            subscribersText = subs,
            songs = songs,
            allSongsId = allSongsId,
            albums = albums,
            videos = videos,
            related = related,
            playlists = playlists.distinctBy { it.url }
        )
    }

    /** The lyrics page of YouTube Music (plain text, no timestamps). */
    suspend fun musicLyrics(videoId: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val next = musicPost(
                "next",
                JSONObject().put("videoId", videoId).put("context", context(remixClient))
            )
            var browseId: String? = null
            val endpoints = ArrayList<JSONObject>()
            collect(next, "browseEndpoint", endpoints)
            for (e in endpoints) {
                val type = e.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType")
                if (type == "MUSIC_PAGE_TYPE_TRACK_LYRICS") {
                    browseId = e.optString("browseId")
                    break
                }
            }
            if (browseId.isNullOrEmpty()) {
                // Fallback: the "가사" tab title next to a lyrics browse id.
                val tabs = ArrayList<JSONObject>()
                collect(next, "tabRenderer", tabs)
                for (tab in tabs) {
                    val t = textOf(tab.optJSONObject("title")?.optJSONArray("runs")) ?: tab.optJSONObject("title")?.optString("content")
                    if (t == "가사") {
                        val eps = ArrayList<JSONObject>()
                        collect(tab, "browseEndpoint", eps)
                        browseId = eps.firstOrNull()?.optString("browseId")
                        break
                    }
                }
            }
            val id = browseId ?: return@runCatching null
            val page = musicPost("browse", JSONObject().put("browseId", id).put("context", context(remixClient)))
            val shelf = findFirst(page, "musicDescriptionShelfRenderer") ?: return@runCatching null
            val text = textOf(shelf.optJSONObject("description")?.optJSONArray("runs"))
                ?.replace("\r\n", "\n")
            text?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    // ------------------------------------------------------------------
    // Music parsing
    // ------------------------------------------------------------------

    private fun buildSections(json: JSONObject): List<MusicSection> {
        val carousels = ArrayList<JSONObject>()
        collect(json.optJSONObject("contents"), "musicCarouselShelfRenderer", carousels)
        val out = ArrayList<MusicSection>()
        for (carousel in carousels) {
            val title = textOf(
                carousel.optJSONObject("header")
                    ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                    ?.optJSONObject("title")?.optJSONArray("runs")
            ).orEmpty()
            val contents = carousel.optJSONArray("contents")
                ?: carousel.optJSONObject("contents")?.optJSONArray("contents")
                ?: continue
            val tracks = ArrayList<Track>()
            val cards = ArrayList<BrowseCard>()
            for (i in 0 until contents.length()) {
                val entry = contents.optJSONObject(i) ?: continue
                entry.optJSONObject("musicResponsiveListItemRenderer")?.let { item ->
                    val track = musicItemToTrack(item)
                    if (track != null) tracks.add(track)
                    else browseCardOfMusicItem(item)?.let { card ->
                        if (!card.pageType.contains("PODCAST")) cards.add(card)
                    }
                }
                entry.optJSONObject("musicTwoRowItemRenderer")?.let { item ->
                    val card = twoRowCard(item)
                    if (card != null) cards.add(card) else twoRowTrack(item)?.let { tracks.add(it) }
                }
            }
            if (tracks.isNotEmpty() || cards.isNotEmpty()) {
                out.add(MusicSection(title.ifEmpty { "추천" }, tracks, cards))
            }
        }
        // Some pages only have a flat shelf.
        if (out.isEmpty()) {
            val items = ArrayList<JSONObject>()
            collect(json.optJSONObject("contents"), "musicResponsiveListItemRenderer", items)
            val tracks = items.mapNotNull { musicItemToTrack(it) }
            if (tracks.isNotEmpty()) out.add(MusicSection("추천", tracks))
        }
        return out
    }

    private fun browseCardOfMusicItem(item: JSONObject): BrowseCard? {
        val ep = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: return null
        val id = ep.optString("browseId")
        if (id.isEmpty()) return null
        val columns = item.optJSONArray("flexColumns") ?: return null
        val title = textOf(
            columns.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")?.optJSONArray("runs")
        ) ?: return null
        val subtitle = textOf(
            columns.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")?.optJSONArray("runs")
        ).orEmpty()
        val pageType = ep.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType").orEmpty()
        val thumb = largestThumb(
            item.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        )
        return BrowseCard(id, title, subtitle, thumb, pageType)
    }

    private fun twoRowTrack(item: JSONObject): Track? {
        val ep = item.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
        val videoId = ep?.optString("videoId").orEmpty()
        if (videoId.isEmpty()) return null
        val title = textOf(item.optJSONObject("title")?.optJSONArray("runs")) ?: return null
        val subtitle = run {
            val runs = item.optJSONObject("subtitle")?.optJSONArray("runs")
            textOf(runs).orEmpty().ifEmpty { item.optJSONObject("subtitle")?.optString("simpleText").orEmpty() }
        }
        val thumb = largestThumb(
            item.optJSONObject("thumbnailRenderer")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        )
        return Track(
            id = videoId,
            title = title,
            artist = subtitle.substringBefore(" • "),
            thumbnail = thumb,
            kind = TrackKind.MUSIC
        )
    }

    private fun twoRowCard(item: JSONObject): BrowseCard? {
        val ep = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: return null
        val id = ep.optString("browseId")
        if (id.isEmpty() || !id.startsWith("MPRE") && !id.startsWith("VL") && !id.startsWith("UC") && !id.startsWith("MPLY")) return null
        val pageType = ep.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType").orEmpty()
        val title = textOf(item.optJSONObject("title")?.optJSONArray("runs")) ?: return null
        val subtitle = textOf(item.optJSONObject("subtitle")?.optJSONArray("runs")).orEmpty()
        val thumb = largestThumb(
            item.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        )
        return BrowseCard(id, title, subtitle, thumb, pageType)
    }

    private fun musicItemToTrack(item: JSONObject): Track? {
        val videoId = item.optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")?.optString("videoId")
            ?.takeIf { it.isNotEmpty() }
            ?: item.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId")
                ?.takeIf { it.isNotEmpty() }
            ?: run {
                val eps = ArrayList<JSONObject>()
                collect(item, "watchEndpoint", eps)
                eps.firstOrNull()?.optString("videoId")?.takeIf { it.isNotEmpty() }
            }
        if (videoId == null) return null

        val columns = item.optJSONArray("flexColumns")
        val runs0 = columns?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.optJSONArray("runs")
        val title = textOf(runs0) ?: return null

        var artist = ""
        var album: String? = null
        if (columns != null && columns.length() > 1) {
            val col = columns.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")?.optJSONArray("runs")
            if (col != null) {
                val artistRuns = ArrayList<String>()
                for (i in 0 until col.length()) {
                    val r = col.optJSONObject(i) ?: continue
                    val type = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                        ?.optJSONObject("browseEndpointContextSupportedConfigs")
                        ?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType")
                    if (type == "MUSIC_PAGE_TYPE_ARTIST" || type == "MUSIC_PAGE_TYPE_USER_CHANNEL") {
                        r.optString("text").takeIf { it.isNotBlank() }?.let { artistRuns.add(it) }
                    }
                }
                if (artistRuns.isEmpty()) {
                    artist = col.optJSONObject(0)?.optString("text").orEmpty()
                } else {
                    artist = artistRuns.joinToString(", ")
                }
                if (columns.length() > 2) {
                    // An artist page's song shelf puts the play count in the third column and
                    // the album in the fourth ("11억회 재생" is not an album, v2.15.5).
                    for (c in 2 until columns.length()) {
                        val tx = textOf(
                            columns.optJSONObject(c)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                ?.optJSONObject("text")?.optJSONArray("runs")
                        ) ?: continue
                        if (tx.contains("재생") || tx.contains("조회") || tx.contains("views", true)) continue
                        if (parseDuration(tx) > 0) continue
                        album = tx.takeIf { it.isNotBlank() }
                        break
                    }
                }
            }
        }

        var duration = 0L
        val fixed = item.optJSONArray("fixedColumns")
        if (fixed != null && fixed.length() > 0) {
            val t = fixed.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                ?.optJSONObject("text")?.let { tx ->
                    textOf(tx.optJSONArray("runs")) ?: tx.optString("simpleText")
                }
            duration = parseDuration(t)
        }
        if (duration == 0L && columns != null) {
            for (i in (columns.length() - 1) downTo 0) {
                val runs = columns.optJSONObject(i)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")?.optJSONArray("runs") ?: continue
                for (j in (runs.length() - 1) downTo 0) {
                    val t = runs.optJSONObject(j)?.optString("text").orEmpty()
                    val d = parseDuration(t)
                    if (d > 0) { duration = d; break }
                }
                if (duration > 0) break
            }
        }

        val thumb = largestThumb(
            item.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        )
        // The row's own music-video type: ATV is the official audio track, OMV the video.
        val watchEndpoints = ArrayList<JSONObject>()
        collect(item, "watchEndpoint", watchEndpoints)
        val videoType = watchEndpoints.firstNotNullOfOrNull { ep ->
            ep.optJSONObject("watchEndpointMusicSupportedConfigs")
                ?.optJSONObject("watchEndpointMusicConfig")
                ?.optString("musicVideoType")?.takeIf { it.isNotBlank() }
        }

        return Track(
            id = videoId,
            title = title,
            artist = artist.ifEmpty { "YouTube Music" },
            album = album,
            thumbnail = thumb,
            durationSec = duration,
            kind = TrackKind.MUSIC,
            videoType = videoType
        )
    }

    // ------------------------------------------------------------------
    // Signed-in account
    // ------------------------------------------------------------------

    /**
     * The listener's own YouTube Music library page. With the session attached the same
     * browse id that returns curated shelves anonymously answers with the songs, albums
     * and playlists they saved.
     */
    suspend fun musicLikedSongs(): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("browseId", "FEmusic_liked_videos")
                .put("context", context(remixClient))
            val json = musicPost("browse", body, auth = true)
            val items = ArrayList<JSONObject>()
            collect(json.optJSONObject("contents"), "musicResponsiveListItemRenderer", items)
            items.mapNotNull { musicItemToTrack(it) }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    /**
     * The account's own playlists, from the web library first.
     *
     * `music.youtube.com` (what YouTube Music's library page uses) answers a request from a
     * Korean address only when the connection looks like it comes from a supported country,
     * which is why these playlists used to appear only with a VPN switched on. The normal
     * YouTube library pages (`www.youtube.com`, `FEplaylist_aggregations` and `FElibrary`)
     * answer anywhere, hold the same account's playlists - including the ordinary ones that
     * were never opened in YouTube Music - and are read first here. The Music page is still
     * asked, and whatever only it knows is merged in.
     */
    suspend fun accountPlaylists(): List<PlaylistCard> = withContext(Dispatchers.IO) {
        val web = ArrayList<PlaylistCard>()
        for (browseId in listOf("FEplaylist_aggregations", "FElibrary")) {
            val found = runCatching { webLibraryPlaylists(browseId) }.getOrDefault(emptyList())
            web.addAll(found)
            if (web.isNotEmpty()) break
        }
        val fromMusic = runCatching { musicLibraryPlaylists() }.getOrDefault(emptyList()).map { card ->
            PlaylistCard(
                title = card.title,
                url = "https://www.youtube.com/playlist?list=" + card.id.removePrefix("VL"),
                thumbnail = card.thumbnail,
                streamCount = -1,
                uploader = card.subtitle.ifBlank { null }
            )
        }
        (web + fromMusic).distinctBy { playlistIdOf(it.url) }.filter { playlistIdOf(it.url).isNotBlank() }
    }

    /** One page of the signed-in web library, holding the account's playlists. */
    suspend fun webLibraryPlaylists(browseId: String = "FEplaylist_aggregations"): List<PlaylistCard> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject()
                    .put("browseId", browseId)
                    .put("context", context(webClient.json))
                val json = post("www.youtube.com", "browse", body, webHeaders, Http.USER_AGENT, withAuth = true)
                val lockups = ArrayList<JSONObject>()
                collect(json, "lockupViewModel", lockups)
                val grids = ArrayList<JSONObject>()
                collect(json, "gridPlaylistRenderer", grids)
                (lockups.mapNotNull { lockupPlaylist(it) } + grids.mapNotNull { gridPlaylist(it) })
                    .distinctBy { playlistIdOf(it.url) }
            }.getOrDefault(emptyList())
        }

    /** The `list=` id of a playlist url, which is the key every sync is kept under. */
    fun playlistIdOf(url: String): String =
        Regex("[?&]list=([A-Za-z0-9_-]+)").find(url)?.groupValues?.get(1).orEmpty()

    /** The plain id of a playlist: trimmed, with any `VL` prefix removed (v2.15.14, from Lite v1.1.5). */
    fun plainPlaylistId(playlistId: String): String =
        playlistId.trim().removePrefix("VL").trim()

    fun playlistBrowseId(playlistId: String): String {
        val id = plainPlaylistId(playlistId)
        return if (id.isBlank()) "" else "VL$id"
    }

    /**
     * The rows of a www.youtube.com playlist page: `playlistVideoRenderer` rows and the
     * newer `lockupViewModel` rows, in page order, de-duplicated.
     */
    fun parseWebPlaylistPage(json: JSONObject, limit: Int = Int.MAX_VALUE): List<Track> {
        val rows = ArrayList<JSONObject>()
        collect(json, "playlistVideoRenderer", rows)
        val lockups = ArrayList<JSONObject>()
        collect(json, "lockupViewModel", lockups)
        return (rows.mapNotNull { playlistVideoTrack(it) } + lockups.mapNotNull { lockupTrack(it, "") })
            .filter { it.id.isNotBlank() }
            .distinctBy { it.id }
            .take(limit)
    }

    /**
     * The rows of a music.youtube.com playlist page: a public YouTube Music playlist
     * answers its songs as `musicResponsiveListItemRenderer` rows inside a
     * `musicPlaylistShelfRenderer`, which the web parser never read.
     */
    fun parseMusicPlaylistPage(json: JSONObject, limit: Int = Int.MAX_VALUE): List<Track> {
        val shelves = ArrayList<JSONObject>()
        collect(json, "musicPlaylistShelfRenderer", shelves)
        val items = ArrayList<JSONObject>()
        if (shelves.isEmpty()) {
            collect(json, "musicResponsiveListItemRenderer", items)
        } else {
            shelves.forEach { shelf -> collect(shelf, "musicResponsiveListItemRenderer", items) }
        }
        return items.mapNotNull { musicItemToTrack(it) }
            .filter { it.id.length == 11 }
            .distinctBy { it.id }
            .take(limit)
    }

    /**
     * v2.15.14 (ported from Lite v1.1.5): the three playlist sources in the order they are
     * tried, stopping at the first one that answers with rows: the www.youtube.com page
     * (signed in when the app is), then YouTube Music's browse page, then the NewPipe
     * extractor. 搜索 결과의 YouTube Music 플레이리스트(「ILLIT ON AIR」 등)는 웹 페이지가
     * 빈 목록을 주던 것이 "플레이리스트를 눌러도 음악이 안 뜸"의 원인이었습니다.
     */
    internal suspend fun playlistTracksFrom(
        playlistId: String,
        limit: Int = 500,
        web: suspend (String) -> List<Track>,
        music: suspend (String) -> List<Track>,
        extractor: suspend (String) -> List<Track>
    ): List<Track> {
        val id = plainPlaylistId(playlistId)
        if (id.isBlank()) return emptyList()
        val first = runCatching { web(id) }.getOrDefault(emptyList())
        if (first.isNotEmpty()) return first.take(limit)
        val second = runCatching { music(id) }.getOrDefault(emptyList())
        if (second.isNotEmpty()) return second.take(limit)
        return runCatching { extractor(id) }.getOrDefault(emptyList()).take(limit)
    }

    /**
     * Every track of one playlist.
     *
     * The signed-in www.youtube.com page is read first so private and unlisted playlists
     * of the account are included. A public YouTube Music playlist answers the web page
     * with no playlist rows at all, so the Music browse endpoint (WEB_REMIX) is asked next
     * and its `musicResponsiveListItemRenderer` rows are read. If that is empty too, the
     * extractor (YouTubeSource.playlist) is the last try. Each source follows the page
     * continuations to [limit] songs.
     */
    suspend fun playlistTracks(playlistId: String, limit: Int = 500): List<Track> =
        withContext(Dispatchers.IO) {
            playlistTracksFrom(
                playlistId = playlistId,
                limit = limit,
                web = { id -> playlistTracksWeb(id, limit) },
                music = { id -> playlistTracksMusic(id, limit) },
                extractor = { id ->
                    YouTubeSource.playlist("https://www.youtube.com/playlist?list=$id").tracks
                }
            )
        }

    /** The signed-in www.youtube.com playlist pages, to [limit] rows. */
    private suspend fun playlistTracksWeb(playlistId: String, limit: Int): List<Track> {
        val out = ArrayList<Track>()
        var json = post(
            "www.youtube.com",
            "browse",
            JSONObject()
                .put("browseId", playlistBrowseId(playlistId))
                .put("context", context(webClient.json)),
            webHeaders,
            Http.USER_AGENT,
            withAuth = true
        )
        var pages = 0
        while (pages < 6) {
            parseWebPlaylistPage(json).forEach { track ->
                if (out.size < limit && out.none { it.id == track.id }) out.add(track)
            }
            if (out.size >= limit) break
            val token = continuationToken(json) ?: break
            json = post(
                "www.youtube.com",
                "browse",
                JSONObject()
                    .put("continuation", token)
                    .put("context", context(webClient.json)),
                webHeaders,
                Http.USER_AGENT,
                withAuth = true
            )
            pages++
        }
        return out
    }

    /** The YouTube Music (WEB_REMIX) playlist pages, to [limit] rows (v2.15.14). */
    private suspend fun playlistTracksMusic(playlistId: String, limit: Int): List<Track> {
        val out = ArrayList<Track>()
        var json = musicPost(
            "browse",
            JSONObject()
                .put("browseId", playlistBrowseId(playlistId))
                .put("context", context(remixClient)),
            auth = true
        )
        var pages = 0
        while (pages < 6) {
            parseMusicPlaylistPage(json).forEach { track ->
                if (out.size < limit && out.none { it.id == track.id }) out.add(track)
            }
            if (out.size >= limit) break
            val token = continuationToken(json) ?: break
            json = musicPost(
                "browse",
                JSONObject()
                    .put("continuation", token)
                    .put("context", context(remixClient)),
                auth = true
            )
            pages++
        }
        return out
    }

    private fun playlistVideoTrack(node: JSONObject): Track? {
        val id = node.optString("videoId").takeIf { it.length == 11 } ?: return null
        val title = textOf(node.optJSONObject("title")?.optJSONArray("runs"))
            ?: node.optJSONObject("title")?.optString("simpleText")?.takeIf { it.isNotBlank() }
            ?: return null
        val channel = textOf(node.optJSONObject("shortBylineText")?.optJSONArray("runs")).orEmpty()
        val duration = parseDuration(
            node.optJSONObject("lengthText")?.optString("simpleText")
                ?: textOf(node.optJSONObject("lengthText")?.optJSONArray("runs"))
        )
        return Track(
            id = id,
            title = title,
            artist = channel,
            thumbnail = largestThumb(node.optJSONObject("thumbnail")?.optJSONArray("thumbnails"))
                ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            durationSec = duration,
            kind = TrackKind.VIDEO
        )
    }

    /** The token of the next page of a list, when the answer has one. */
    fun continuationToken(node: Any?): String? {
        val commands = ArrayList<JSONObject>()
        collect(node, "continuationCommand", commands)
        return commands.asSequence()
            .map { it.optString("token") }
            .firstOrNull { it.isNotBlank() }
    }

    /**
     * The songs the listener liked, from both places they are kept: YouTube Music's liked
     * songs shelf and the Like playlist of the web account (`LL`), which is where a like
     * from the ordinary YouTube app lands. The two are merged and de-duplicated, so the
     * library shows one list of liked songs whichever app the like was made in.
     */
    suspend fun accountLikedSongs(): List<Track> = withContext(Dispatchers.IO) {
        val fromWeb = runCatching { playlistTracks("LL", 500) }.getOrDefault(emptyList())
        val fromMusic = runCatching { musicLikedSongs() }.getOrDefault(emptyList())
        (fromMusic + fromWeb).filter { it.id.isNotBlank() }.distinctBy { it.id }
    }

    /** The playlists saved in the listener's YouTube Music library. */
    suspend fun musicLibraryPlaylists(): List<BrowseCard> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("browseId", "FEmusic_liked_playlists")
                .put("context", context(remixClient))
            val json = musicPost("browse", body, auth = true)
            val rows = ArrayList<JSONObject>()
            collect(json.optJSONObject("contents"), "musicTwoRowItemRenderer", rows)
            rows.mapNotNull { twoRowCard(it) }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    /**
     * The channels the listener subscribed to, from the web subscriptions page. It is the
     * one signed-in page whose answer is a plain channel grid, so it stays outside the
     * music endpoints.
     */
    suspend fun subscriptions(): List<ChannelCard> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("browseId", "FEchannels")
                .put("context", context(webClient.json))
            val json = post("www.youtube.com", "browse", body, webHeaders, Http.USER_AGENT, withAuth = true)
            // The subscriptions page has shipped both a list of `channelRenderer` and a
            // grid of `gridChannelRenderer`; whichever the account receives is read.
            val rows = ArrayList<JSONObject>()
            collect(json, "channelRenderer", rows)
            collect(json, "gridChannelRenderer", rows)
            rows.mapNotNull { channelOf(it) }.distinctBy { it.url }
        }.getOrDefault(emptyList())
    }

    private fun avatarOf(node: JSONObject): String? {
        val direct = largestThumb(node.optJSONObject("thumbnail")?.optJSONArray("thumbnails"))
            ?: largestThumb(
                node.optJSONObject("avatar")?.optJSONObject("decoratedAvatarViewModel")
                    ?.optJSONObject("avatar")?.optJSONObject("avatarViewModel")
                    ?.optJSONObject("image")?.optJSONArray("sources")
            )
        return normalizeImage(direct)
    }

    private fun channelOf(node: JSONObject): ChannelCard? {
        val title = node.optJSONObject("title")?.let {
            textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
        }?.takeIf { it.isNotBlank() } ?: return null
        val nav = node.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
        val base = nav?.optString("canonicalBaseUrl").orEmpty()
        val id = nav?.optString("browseId").orEmpty()
        val url = when {
            base.isNotBlank() -> "https://www.youtube.com$base"
            id.isNotBlank() -> "https://www.youtube.com/channel/$id"
            else -> return null
        }
        val subsText = sequenceOf("videoCountText", "subscriberCountText")
            .mapNotNull { key ->
                node.optJSONObject(key)?.let {
                    textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
                }?.takeIf { it.isNotBlank() }
            }
            .firstOrNull()
        return ChannelCard(
            name = title,
            url = url,
            thumbnail = avatarOf(node),
            subscribers = -1,
            subscribersText = subsText
        )
    }

    // ------------------------------------------------------------------
    // Home feed (the signed-in algorithm)
    // ------------------------------------------------------------------

    /**
     * What the account's own YouTube home shows: the `FEwhat_to_watch` feed. Signed in,
     * this is the real recommendation algorithm rather than a music chart.
     */
    suspend fun homeRecommendations(limit: Int = 24): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("browseId", "FEwhat_to_watch")
                .put("context", context(webClient.json))
            val json = post("www.youtube.com", "browse", body, webHeaders, Http.USER_AGENT, withAuth = true)
            val videos = ArrayList<JSONObject>()
            collect(json, "videoRenderer", videos)
            val direct = videos.mapNotNull { videoRendererTrack(it) }
            val lockups = ArrayList<JSONObject>()
            collect(json, "lockupViewModel", lockups)
            val fromLockups = lockups.mapNotNull { lockupTrack(it, "") }
            (direct + fromLockups)
                .filter { it.id.length == 11 }
                .distinctBy { it.id }
                .take(limit)
        }.getOrDefault(emptyList())
    }

    /**
     * A plain YouTube search through the web client. It is the fastest way to turn a
     * catalogue song into a video id: one request, no NewPipe initialisation, and the
     * same parsing the feed uses. Used first when matching an iTunes row to a stream.
     */
    suspend fun webSearch(query: String, limit: Int = 12): List<Track> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val body = JSONObject()
                .put("query", query)
                .put("context", context(webClient.json))
            val json = postCancellable("www.youtube.com", "search", body, webHeaders, Http.USER_AGENT)
            val videos = ArrayList<JSONObject>()
            collect(json, "videoRenderer", videos)
            val lockups = ArrayList<JSONObject>()
            collect(json, "lockupViewModel", lockups)
            (videos.mapNotNull { videoRendererTrack(it) } + lockups.mapNotNull { lockupTrack(it, "") })
                .filter { it.id.length == 11 }
                .distinctBy { it.id }
                .take(limit)
        }.getOrDefault(emptyList())
    }

    /**
     * The general `www.youtube.com` WEB search as song candidates (v2.15.11).
     *
     * In Korea YouTube Music (WEB_REMIX) is restricted, so the search of the app cannot
     * depend on it. This is the same general WEB search the YouTube tab uses, turned into
     * songs: the rows of the query's title/artist, with live stages, broadcast/audition clips,
     * dance clips, covers, backing tracks, reworks and music videos refused (the listener's
     * rule: a lyrics video is welcome, an M/V or a stage is not), ordered released audio
     * first and studio-length lyric/audio videos second.
     */
    suspend fun webSongSearch(query: String, limit: Int = 25): List<Track> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val raw = runCatchingCancellable { webSearch(q, limit = limit.coerceAtLeast(30)) }
            .getOrDefault(emptyList())
        songRowsFromWeb(q, raw, limit)
    }

    /** The pure part of [webSongSearch], so the live WEB sample can be tested without network. */
    fun songRowsFromWeb(query: String, raw: List<Track>, limit: Int = 25): List<Track> {
        val rows = raw
            .filter { it.id.length == 11 }
            .filter { it.durationSec == 0L || it.durationSec in 45..600 }
            .filter { com.velomusic.app.data.SearchFill.isRelevant(query, it.title, it.artist) }
            .filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel.orEmpty(), query) }
            .filterNot { OfficialAudio.isMusicVideoRow(it, query) }
            .map { it.copy(kind = TrackKind.MUSIC) }
            .distinctBy { it.id }
        return com.velomusic.app.data.SearchFill.rankCatalogue(query, rows).take(limit)
    }

    /**
     * Every playlist of the signed-in account, from the web library page rather than the
     * Music one: `FEplaylist_aggregations` also holds playlists that were never opened in
     * YouTube Music, which is what "all of my playlists" means to the listener.
     */
    suspend fun webPlaylists(): List<PlaylistCard> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("browseId", "FEplaylist_aggregations")
                .put("context", context(webClient.json))
            val json = post("www.youtube.com", "browse", body, webHeaders, Http.USER_AGENT, withAuth = true)
            val lockups = ArrayList<JSONObject>()
            collect(json, "lockupViewModel", lockups)
            val grids = ArrayList<JSONObject>()
            collect(json, "gridPlaylistRenderer", grids)
            (lockups.mapNotNull { lockupPlaylist(it) } + grids.mapNotNull { gridPlaylist(it) })
                .distinctBy { it.url }
        }.getOrDefault(emptyList())
    }

    /** A `gridPlaylistRenderer` (the older library grid) as a playlist card. */
    private fun gridPlaylist(node: JSONObject): PlaylistCard? {
        val id = node.optString("playlistId").takeIf { it.isNotBlank() } ?: return null
        val title = textOf(node.optJSONObject("title")?.optJSONArray("runs"))
            ?: node.optJSONObject("title")?.optString("simpleText")?.takeIf { it.isNotBlank() }
            ?: return null
        val count = textOf(node.optJSONObject("videoCountText")?.optJSONArray("runs"))
            ?: node.optJSONObject("videoCountText")?.optString("simpleText")
        return PlaylistCard(
            title = title,
            url = "https://www.youtube.com/playlist?list=$id",
            thumbnail = largestThumb(node.optJSONObject("thumbnail")?.optJSONArray("thumbnails")),
            streamCount = count?.filter { it.isDigit() }?.toLongOrNull() ?: -1L
        )
    }

    /** Shorts the home feed recommends, and a search fallback when the feed has none. */    suspend fun homeShorts(limit: Int = 10): List<Track> = withContext(Dispatchers.IO) {
        val fromFeed = runCatching {
            val body = JSONObject()
                .put("browseId", "FEwhat_to_watch")
                .put("context", context(webClient.json))
            val json = post("www.youtube.com", "browse", body, webHeaders, Http.USER_AGENT, withAuth = true)
            val nodes = ArrayList<JSONObject>()
            collect(json, "shortsLockupViewModel", nodes)
            nodes.mapNotNull { shortsTrack(it, "") }
        }.getOrDefault(emptyList())
        val items = if (fromFeed.isNotEmpty()) fromFeed else {
            runCatching { searchShorts("인기 쇼츠") }.getOrDefault(emptyList())
        }
        items.distinctBy { it.id }.take(limit)
    }

    /** One `videoRenderer` (the classic web feed shape) as a track. */
    fun videoRendererTrack(node: JSONObject): Track? {
        val id = node.optString("videoId")
        if (id.length != 11) return null
        val title = textOf(node.optJSONObject("title")?.optJSONArray("runs"))
            ?: node.optJSONObject("title")?.optString("simpleText")
            ?: return null
        val ownerRuns = node.optJSONObject("ownerText")?.optJSONArray("runs")
            ?: node.optJSONObject("longBylineText")?.optJSONArray("runs")
        val owner = textOf(ownerRuns) ?: ""
        val thumb = largestThumb(node.optJSONObject("thumbnail")?.optJSONArray("thumbnails"))
            ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        val length = node.optJSONObject("lengthText")?.let {
            textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
        }
        val viewsText = node.optJSONObject("shortViewCountText")?.let {
            textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
        } ?: node.optJSONObject("viewCountText")?.let {
            textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
        }
        val published = node.optJSONObject("publishedTimeText")?.let {
            textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
        }
        return Track(
            id = id,
            title = title,
            artist = owner,
            thumbnail = thumb,
            durationSec = parseDuration(length),
            kind = TrackKind.VIDEO,
            // The uploader, kept beside the artist name: a search row can be a
            // broadcaster's stage cut, and the official-audio gate has to see that.
            sourceChannel = owner.takeIf { it.isNotBlank() },
            channelUrl = channelUrlFromRuns(ownerRuns),
            views = parseViewCount(viewsText),
            uploadedAt = parseRelativeTime(published)
        )
    }

    // ------------------------------------------------------------------
    // YouTube watch page: metadata + algorithm related videos (v2.15.14)
    // ------------------------------------------------------------------

    /**
     * The channel page url a byline run points to: `/channel/UC…` or the `/@handle` form.
     *
     * Both open the same channel page; the handle form is what YouTube itself prints.
     */
    fun channelUrlFromRuns(runs: JSONArray?): String? {
        if (runs == null) return null
        for (i in 0 until runs.length()) {
            val run = runs.optJSONObject(i) ?: continue
            val endpoint = run.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                ?: continue
            val canonical = endpoint.optString("canonicalBaseUrl").takeIf { it.isNotBlank() }
            if (canonical != null) {
                return if (canonical.startsWith("http")) canonical
                else "https://www.youtube.com" + (if (canonical.startsWith("/")) canonical else "/$canonical")
            }
            val id = endpoint.optString("browseId")
            if (id.startsWith("UC") && id.length > 2) return "https://www.youtube.com/channel/$id"
        }
        return null
    }

    /** "1.2만회" / "1,234,567회" / "1.2M views" -> the number; 0 when unreadable. */
    fun parseViewCount(text: String?): Long {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return 0L
        val number = Regex("([0-9][0-9,\\.]*)\\s*(억|만|천|K|M|B)?").find(raw) ?: return 0L
        val base = number.groupValues[1].replace(",", "").toDoubleOrNull() ?: return 0L
        val unit = number.groupValues[2]
        val scale = when (unit) {
            "억" -> 100_000_000.0
            "만" -> 10_000.0
            "천" -> 1_000.0
            "K", "k" -> 1_000.0
            "M", "m" -> 1_000_000.0
            "B", "b" -> 1_000_000_000.0
            else -> 1.0
        }
        return (base * scale).toLong().coerceAtLeast(0L)
    }

    /** "3개월 전" / "2 weeks ago" -> epoch millis, relative to [now]. 0 when unreadable. */
    fun parseRelativeTime(text: String?, now: Long = System.currentTimeMillis()): Long {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return 0L
        if (raw.contains("방금") || raw.contains("just now", true)) return now
        if (raw.contains("오늘") || raw.contains("today", true)) return now
        val m = Regex("(\\d+)\\s*(초|분|시간|일|주|개월|달|년|second|minute|hour|day|week|month|year)", RegexOption.IGNORE_CASE)
            .find(raw) ?: return 0L
        val n = m.groupValues[1].toLongOrNull() ?: return 0L
        val unit = m.groupValues[2].lowercase()
        val ms = when (unit) {
            "초", "second", "seconds" -> 1_000L
            "분", "minute", "minutes" -> 60_000L
            "시간", "hour", "hours" -> 3_600_000L
            "일", "day", "days" -> 86_400_000L
            "주", "week", "weeks" -> 7L * 86_400_000L
            "개월", "달", "month", "months" -> 30L * 86_400_000L
            "년", "year", "years" -> 365L * 86_400_000L
            else -> return 0L
        }
        return (now - n * ms).coerceAtLeast(0L)
    }

    /** A badge YouTube prints on a row that is not a plain video to recommend. */
    fun isExcludedBadgeLabel(label: String?): Boolean {
        val l = label?.trim()?.lowercase().orEmpty()
        if (l.isEmpty()) return false
        val words = listOf(
            "ad", "sponsored", "sponsor", "paid", "promotion", "promoted", "member", "premiere", "premieres",
            "광고", "스폰서", "유료", "구매", "멤버", "프리미어", "예약", "공개 예정", "라이브", "live now"
        )
        return words.any { l == it || l.contains(it) }
    }

    /** One `compactVideoRenderer` (the watch page's related list) as a track, or null to skip. */
    fun compactVideoTrack(node: JSONObject): Track? {
        if (node.optJSONObject("upcomingEventData") != null) return null
        val id = node.optString("videoId")
        if (id.length != 11) return null
        val nav = node.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
            ?: return null
        // A mix/radio (RD…) or a playlist run is not a single recommended video.
        val playlistId = nav.optString("playlistId")
        if (playlistId.startsWith("RD") || playlistId.startsWith("OLAK") || playlistId.startsWith("OL")) return null
        val badges = node.optJSONArray("badges")
        if (badges != null) {
            for (i in 0 until badges.length()) {
                val label = badges.optJSONObject(i)?.optJSONObject("metadataBadgeRenderer")?.optString("label")
                if (isExcludedBadgeLabel(label)) return null
            }
        }
        val title = textOf(node.optJSONObject("title")?.optJSONArray("runs"))
            ?: node.optJSONObject("title")?.optString("simpleText")?.takeIf { it.isNotBlank() }
            ?: return null
        val bylineRuns = node.optJSONObject("longBylineText")?.optJSONArray("runs")
            ?: node.optJSONObject("shortBylineText")?.optJSONArray("runs")
        val owner = textOf(bylineRuns).orEmpty()
        val length = node.optJSONObject("lengthText")?.let {
            textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
        }
        val viewsText = node.optJSONObject("shortViewCountText")?.let {
            textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
        }
        val published = node.optJSONObject("publishedTimeText")?.let {
            textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
        }
        val thumb = largestThumb(node.optJSONObject("thumbnail")?.optJSONArray("thumbnails"))
            ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        return Track(
            id = id,
            title = title,
            artist = owner,
            thumbnail = thumb,
            durationSec = parseDuration(length),
            kind = TrackKind.VIDEO,
            sourceChannel = owner.takeIf { it.isNotBlank() },
            channelUrl = channelUrlFromRuns(bylineRuns),
            views = parseViewCount(viewsText),
            uploadedAt = parseRelativeTime(published)
        )
    }

    /**
     * The watch page's `next` answer as metadata + the algorithm's own related videos.
     *
     * Everything here is read from the real `watchNext` / `secondaryResults` renderers, with
     * the Korean web context (`hl=ko`, `gl=KR`), so translated titles come back Korean.
     */
    fun parseWatchMeta(videoId: String, json: JSONObject): WatchMeta {
        val primary = findFirst(json, "videoPrimaryInfoRenderer")
        val secondary = findFirst(json, "videoSecondaryInfoRenderer")
        val title = textOf(primary?.optJSONObject("title")?.optJSONArray("runs"))
            ?: primary?.optJSONObject("title")?.optString("simpleText").orEmpty()
        val views = primary?.optJSONObject("viewCount")?.optJSONObject("videoViewCountRenderer")
            ?.let { v -> textOf(v.optJSONObject("viewCount")?.optJSONArray("runs")) ?: v.optJSONObject("viewCount")?.optString("simpleText") }
            ?: primary?.optJSONObject("viewCount")?.let { textOf(it.optJSONArray("runs")) ?: it.optString("simpleText") }
            ?: ""
        val date = primary?.optJSONObject("dateText")?.let {
            textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
        }.orEmpty()
        val description = secondary?.optJSONObject("attributedDescription")?.optString("content")?.takeIf { it.isNotBlank() }
            ?: textOf(secondary?.optJSONObject("description")?.optJSONArray("runs")).orEmpty()
        val owner = secondary?.optJSONObject("owner")?.optJSONObject("videoOwnerRenderer")
        val ownerRuns = owner?.optJSONObject("title")?.optJSONArray("runs")
        val channelName = textOf(ownerRuns).orEmpty()
        val channelUrl = channelUrlFromRuns(ownerRuns)
            ?: owner?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.let { ep ->
                val id = ep.optString("browseId")
                if (id.startsWith("UC")) "https://www.youtube.com/channel/$id"
                else ep.optString("canonicalBaseUrl").takeIf { it.isNotBlank() }?.let { "https://www.youtube.com" + it }
            }
        val avatar = largestThumb(owner?.optJSONObject("thumbnail")?.optJSONArray("thumbnails"))
        val subscribers = owner?.optJSONObject("subscriberCountText")?.let {
            textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
        }.orEmpty()
        return WatchMeta(
            videoId = videoId,
            title = title,
            viewsText = views,
            dateText = date,
            description = description,
            channelName = channelName,
            channelUrl = channelUrl,
            channelAvatar = avatar,
            subscriberText = subscribers,
            related = relatedFromNext(videoId, json)
        )
    }

    /** The algorithm's related videos out of a `next` answer. Current video, mixes and dupes out. */
    fun relatedFromNext(videoId: String, json: JSONObject): List<Track> {
        // The secondary replenishment shelf first; an answer that renamed it falls back to
        // every matching renderer in the document.
        val secondary = findFirst(json, "secondaryResults")
        val roots = listOfNotNull(secondary, json)
        val out = LinkedHashMap<String, Track>()
        for (root in roots) {
            val compact = ArrayList<JSONObject>()
            collect(root, "compactVideoRenderer", compact)
            for (node in compact) {
                val t = compactVideoTrack(node) ?: continue
                if (t.id != videoId) out.putIfAbsent(t.id, t)
            }
            if (out.isNotEmpty()) break
        }
        if (out.isEmpty()) {
            for (root in roots) {
                val lockups = ArrayList<JSONObject>()
                collect(root, "lockupViewModel", lockups)
                for (node in lockups) {
                    val t = lockupTrack(node, "") ?: continue
                    if (t.id == videoId) continue
                    if (isLockupMix(node)) continue
                    out.putIfAbsent(t.id, t)
                }
                if (out.isNotEmpty()) break
            }
        }
        return out.values.filter { it.id.length == 11 && it.kind != TrackKind.SHORT && it.id != videoId }
    }

    /** A lockup row whose command opens a mix/playlist instead of one video. */
    private fun isLockupMix(node: JSONObject): Boolean {
        val command = node.optJSONObject("rendererContext")?.optJSONObject("commandContext")
            ?.optJSONObject("onTap")?.optJSONObject("innertubeCommand") ?: return false
        val playlistId = command.optJSONObject("watchEndpoint")?.optString("playlistId")
            ?: command.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId")
            ?: command.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
        return playlistId.startsWith("RD") || playlistId.startsWith("VL") || playlistId.startsWith("PL")
    }

    /** The watch page's algorithm related videos for [videoId], Korean context. */
    suspend fun nextRelatedVideos(videoId: String, limit: Int = 24): List<Track> = withContext(Dispatchers.IO) {
        if (videoId.length != 11) return@withContext emptyList()
        runCatchingCancellable {
            val body = JSONObject()
                .put("context", context(webClient.json))
                .put("videoId", videoId)
            val json = postCancellable("www.youtube.com", "next", body, webHeaders, Http.USER_AGENT)
            relatedFromNext(videoId, json).take(limit)
        }.getOrDefault(emptyList())
    }

    /** Title, views, date, description, channel row and related videos in one /next call. */
    suspend fun watchMeta(videoId: String): WatchMeta? = withContext(Dispatchers.IO) {
        if (videoId.length != 11) return@withContext null
        runCatchingCancellable {
            val body = JSONObject()
                .put("context", context(webClient.json))
                .put("videoId", videoId)
            val json = postCancellable("www.youtube.com", "next", body, webHeaders, Http.USER_AGENT)
            parseWatchMeta(videoId, json)
        }.getOrNull()
    }

    // ------------------------------------------------------------------
    // Channel header (v2.15.14): handle, subscribers, banner, description
    // ------------------------------------------------------------------

    fun channelIdOf(url: String?): String? {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (raw.startsWith("UC") && raw.length > 2) return raw
        Regex("/channel/(UC[A-Za-z0-9_-]+)").find(raw)?.let { return it.groupValues[1] }
        return null
    }

    /** Reads the `browseId` header of a channel page (`pageHeaderViewModel` + metadata). */
    fun parseChannelHeader(channelId: String, json: JSONObject): ChannelHeaderInfo {
        val meta = json.optJSONObject("metadata")?.optJSONObject("channelMetadataRenderer")
        val header = findFirst(json, "pageHeaderViewModel")
        val content = header?.optJSONObject("metadata")?.optJSONObject("contentMetadataViewModel")
        val rows = content?.optJSONArray("metadataRows")
        val parts = ArrayList<String>()
        if (rows != null) {
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i)?.optJSONArray("metadataParts") ?: continue
                for (j in 0 until row.length()) {
                    val text = row.optJSONObject(j)?.optJSONObject("text")?.optString("content")
                    if (!text.isNullOrBlank()) parts.add(text.trim())
                }
            }
        }
        val name = meta?.optString("title")?.takeIf { it.isNotBlank() }
            ?: header?.optJSONObject("title")?.optJSONObject("dynamicTextViewModel")?.optJSONObject("text")?.optString("content")
                .orEmpty()
        val vanity = meta?.optString("vanityChannelUrl").orEmpty()
        val handle = parts.firstOrNull { it.startsWith("@") }
            ?: if (vanity.contains("/@")) vanity.substringAfter('/') else null
        val subs = parts.firstOrNull { it.contains("구독자") || it.contains("subscriber", true) } ?: ""
        val description = meta?.optString("description").orEmpty()
            .ifBlank { parts.firstOrNull { it.length > subs.length && !it.contains("동영상") && !it.startsWith("@") && !it.contains("구독자") }.orEmpty() }
        val avatar = largestThumb(meta?.optJSONObject("avatar")?.optJSONArray("thumbnails"))
            ?: header?.optJSONObject("image")?.optJSONObject("decoratedAvatarViewModel")
                ?.optJSONObject("avatar")?.optJSONObject("avatarViewModel")
                ?.optJSONObject("image")?.optJSONArray("sources")?.let { largestThumb(it) }
        val banner = header?.optJSONObject("banner")?.optJSONObject("imageBannerViewModel")
            ?.optJSONObject("image")?.optJSONArray("sources")?.let { largestThumb(it) }
        return ChannelHeaderInfo(
            channelId = channelId,
            name = name,
            handle = handle,
            avatar = avatar,
            banner = banner,
            subscriberText = subs,
            description = description,
            url = handle?.let { "https://www.youtube.com/$it" }
        )
    }

    suspend fun channelHeader(channelId: String): ChannelHeaderInfo? = withContext(Dispatchers.IO) {
        if (channelId.isBlank()) return@withContext null
        runCatchingCancellable {
            val body = JSONObject()
                .put("browseId", channelId)
                .put("context", context(webClient.json))
            val json = postCancellable("www.youtube.com", "browse", body, webHeaders, Http.USER_AGENT)
            parseChannelHeader(channelId, json)
        }.getOrNull()
    }

    data class AccountSummary(val name: String, val avatar: String?, val channelUrl: String?)

    /** Name and picture of the account behind the cookies, for the account row. */
    suspend fun accountSummary(): AccountSummary? = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("context", context(webClient.json))
            val json = post("www.youtube.com", "account/account_menu", body, webHeaders, Http.USER_AGENT, withAuth = true)
            val header = findFirst(json, "activeAccountHeaderRenderer")
                ?: findFirst(json, "accountItem")
            val name = header?.optJSONObject("accountName")?.let {
                textOf(it.optJSONArray("runs")) ?: it.optString("simpleText")
            }?.takeIf { it.isNotBlank() }
            val avatar = largestThumb(header?.optJSONObject("accountPhoto")?.optJSONArray("thumbnails"))
            val channel = findFirst(json, "browseEndpoint")?.optString("canonicalBaseUrl")
                ?.takeIf { it.startsWith("/@") || it.startsWith("/channel/") || it.startsWith("/c/") }
            if (name == null) null else AccountSummary(name, avatar, channel?.let { "https://www.youtube.com$it" })
        }.getOrNull()
    }

    /** Forgets the lists that were built for a different account. */
    fun clearSignedCache() {
        chartTracksCache = null
        captionCache.clear()
    }

    // ------------------------------------------------------------------
    // Channel tabs
    // ------------------------------------------------------------------

    private const val PARAM_VIDEOS = "EgZ2aWRlb3PyBgQKAjoA"
    private const val PARAM_SHORTS = "EgZzaG9ydHPyBgUKA5oBAA=="
    private const val PARAM_PLAYLISTS = "EglwbGF5bGlzdHPyBgQKAkIA"

    /**
     * The uploads or the shorts of a channel, read from the channel page's own tab. The
     * extractor cannot open these tabs on its own for every channel, and YouTube now
     * answers them with lockup view models, so both are read here.
     */
    suspend fun channelTabVideos(
        channelId: String,
        shorts: Boolean,
        channelName: String
    ): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("browseId", channelId)
                .put("params", if (shorts) PARAM_SHORTS else PARAM_VIDEOS)
                .put("context", context(webClient.json))
            val json = post("www.youtube.com", "browse", body, webHeaders, Http.USER_AGENT)
            val nodes = ArrayList<JSONObject>()
            collect(json, if (shorts) "shortsLockupViewModel" else "lockupViewModel", nodes)
            nodes.mapNotNull { node ->
                if (shorts) shortsTrack(node, channelName) else lockupTrack(node, channelName)
            }.filter { it.id.isNotBlank() }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    /** The playlists tab of a channel, in the same lockup shape. */    suspend fun channelTabPlaylists(channelId: String): List<PlaylistCard> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("browseId", channelId)
                .put("params", PARAM_PLAYLISTS)
                .put("context", context(webClient.json))
            val json = post("www.youtube.com", "browse", body, webHeaders, Http.USER_AGENT)
            val nodes = ArrayList<JSONObject>()
            collect(json, "lockupViewModel", nodes)
            nodes.mapNotNull { lockupPlaylist(it) }.distinctBy { it.url }
        }.getOrDefault(emptyList())
    }

    /**
     * The shorts of a search. The web search answer lists them in their own shelf (a
     * `shortsLockupViewModel` per clip, the same shape the channel's shorts tab uses),
     * which is the only place the search endpoint marks a short as a short.
     */
    suspend fun searchShorts(query: String): List<Track> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val body = JSONObject()
                .put("query", query)
                .put("context", context(webClient.json))
            val json = post("www.youtube.com", "search", body, webHeaders, Http.USER_AGENT)
            val nodes = ArrayList<JSONObject>()
            collect(json, "shortsLockupViewModel", nodes)
            nodes.mapNotNull { shortsTrack(it, "") }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    fun lockupTrack(node: JSONObject, channelName: String): Track? {
        val id = node.optString("contentId").takeIf { it.isNotEmpty() }
            ?: node.optJSONObject("rendererContext")?.optJSONObject("commandContext")
                ?.optJSONObject("onTap")?.optJSONObject("innertubeCommand")
                ?.optJSONObject("watchEndpoint")?.optString("videoId")
                ?: return null
        if (id.length != 11) return null
        val meta = node.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
        val title = com.velomusic.app.data.HtmlText.decode(
            meta?.optJSONObject("title")?.optString("content")
        ).takeIf { it.isNotBlank() } ?: return null
        val thumbnail = lockupThumbnail(node)
        val duration = badgeText(node, "thumbnailBottomOverlayViewModel")?.let { parseDuration(it) } ?: 0L
        val rows = meta?.optJSONObject("metadata")
            ?.optJSONObject("contentMetadataViewModel")
            ?.optJSONArray("metadataRows")
        val firstRowParts = rows?.optJSONObject(0)?.optJSONArray("metadataParts")
        val views = firstRowParts?.optJSONObject(0)
            ?.optJSONObject("text")?.optString("content")
            ?.takeIf { it.isNotBlank() }
        val published = firstRowParts?.optJSONObject(1)
            ?.optJSONObject("text")?.optString("content")
            ?.takeIf { it.isNotBlank() }
        val secondRow = rows?.optJSONObject(1)?.optJSONArray("metadataParts")
        val channelNameFromRow = secondRow?.optJSONObject(0)
            ?.optJSONObject("text")?.optString("content")
            ?.takeIf { it.isNotBlank() }
        val channelUrl = secondRow?.let { parts ->
            val endpoints = ArrayList<JSONObject>()
            collect(parts, "browseEndpoint", endpoints)
            endpoints.firstNotNullOfOrNull { ep ->
                val canonical = ep.optString("canonicalBaseUrl").takeIf { it.isNotBlank() }
                if (canonical != null) "https://www.youtube.com" + (if (canonical.startsWith("/")) canonical else "/$canonical")
                else ep.optString("browseId").takeIf { it.startsWith("UC") }?.let { "https://www.youtube.com/channel/$it" }
            }
        }
        val channel = channelName.ifBlank { channelNameFromRow.orEmpty() }
        return Track(
            id = id,
            title = title,
            artist = channel.ifBlank { views.orEmpty() },
            thumbnail = thumbnail ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            durationSec = duration,
            kind = TrackKind.VIDEO,
            sourceChannel = channel.takeIf { it.isNotBlank() },
            channelUrl = channelUrl,
            views = parseViewCount(views),
            uploadedAt = parseRelativeTime(published)
        )
    }

    fun shortsTrack(node: JSONObject, channelName: String): Track? {
        val endpoint = node.optJSONObject("onTap")
            ?.optJSONObject("innertubeCommand")
            ?.optJSONObject("reelWatchEndpoint")
        val id = endpoint?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: node.optString("entityId").removePrefix("shorts-shelf-item-").takeIf { it.isNotBlank() }
            ?: return null
        val title = com.velomusic.app.data.HtmlText.decode(
            node.optJSONObject("overlayMetadata")
                ?.optJSONObject("primaryText")?.optString("content")
        ).takeIf { it.isNotBlank() }
            ?: node.optString("accessibilityText").substringBefore(",").takeIf { it.isNotBlank() }
            ?: id
        val thumb = largestThumb(
            endpoint?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        ) ?: "https://i.ytimg.com/vi/$id/frame0.jpg"
        return Track(
            id = id,
            title = title,
            artist = channelName,
            thumbnail = thumb,
            durationSec = 0,
            kind = TrackKind.SHORT
        )
    }

    private fun lockupPlaylist(node: JSONObject): PlaylistCard? {
        val ctx = node.optJSONObject("rendererContext")
        val command = ctx?.optJSONObject("commandContext")?.optJSONObject("onTap")
            ?.optJSONObject("innertubeCommand")
        var playlistId = command?.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId").orEmpty()
        if (playlistId.isBlank()) {
            val browseId = command?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
            playlistId = browseId.removePrefix("VL")
        }
        if (playlistId.isBlank()) {
            // Newer lockups keep the id on the node itself or only inside a nested command.
            val own = node.optString("contentId")
            if (own.startsWith("PL") || own.startsWith("UU") || own.startsWith("OL")) playlistId = own
        }
        if (playlistId.isBlank()) {
            val endpoints = ArrayList<JSONObject>()
            collect(node, "browseEndpoint", endpoints)
            playlistId = endpoints.asSequence()
                .map { it.optString("browseId") }
                .firstOrNull { it.startsWith("VL") }
                ?.removePrefix("VL")
                .orEmpty()
        }
        if (playlistId.isBlank()) return null
        val meta = node.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
        val title = com.velomusic.app.data.HtmlText.decode(
            meta?.optJSONObject("title")?.optString("content")
        ).takeIf { it.isNotBlank() } ?: return null
        val thumb = largestThumb(
            node.optJSONObject("contentImage")
                ?.optJSONObject("collectionThumbnailViewModel")
                ?.optJSONObject("primaryThumbnail")
                ?.optJSONObject("thumbnailViewModel")
                ?.optJSONObject("image")?.optJSONArray("sources")
        )
        val countText = badgeText(node, "thumbnailOverlayBadgeViewModel")
        val count = countText?.filter { it.isDigit() }?.toLongOrNull() ?: -1L
        return PlaylistCard(
            title = title,
            url = "https://www.youtube.com/playlist?list=$playlistId",
            thumbnail = thumb,
            streamCount = count
        )
    }

    private fun lockupThumbnail(node: JSONObject): String? = largestThumb(
        node.optJSONObject("contentImage")
            ?.optJSONObject("thumbnailViewModel")
            ?.optJSONObject("image")?.optJSONArray("sources")
    )

    /** The text of the first badge inside an overlay of the given renderer kind. */
    private fun badgeText(node: JSONObject, overlayKey: String): String? {
        val overlays = node.optJSONObject("contentImage")
            ?.optJSONObject("thumbnailViewModel")?.optJSONArray("overlays") ?: return null
        for (i in 0 until overlays.length()) {
            val overlay = overlays.optJSONObject(i)?.optJSONObject(overlayKey) ?: continue
            val badges = overlay.optJSONArray("badges")
                ?: overlay.optJSONArray("thumbnailBadges") ?: continue
            for (j in 0 until badges.length()) {
                val text = badges.optJSONObject(j)?.optJSONObject("thumbnailBadgeViewModel")
                    ?.optString("text")
                if (!text.isNullOrBlank()) return text
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // Captions
    // ------------------------------------------------------------------

    fun captionsJson3(track: CaptionTrack): String? = runCatching {
        val url = track.baseUrl + (if (track.baseUrl.contains("fmt=")) "" else "&fmt=json3")
        Http.get(url).use { resp ->
            val body = if (resp.isSuccessful) resp.body?.string() else null
            body?.takeIf { it.trimStart().startsWith("{") }
        }
    }.getOrNull()

    /**
     * Caption tracks for a video. The Android player response carries caption urls that
     * are not usable for the json3 format without a signature, so the iOS response is
     * preferred for subtitles.
     */
    // ------------------------------------------------------------------
    // The signed-in account: likes, playlist edits and comments
    // ------------------------------------------------------------------

    /**
     * Sets or clears the real YouTube like of a video, as the signed-in account.
     *
     * The request is the same `youtubei/v1/like/like` / `like/removelike` call the web
     * player makes, signed with the account's SAPISIDHASH. A failure here never changes
     * the app's own like: the app keeps its list and simply does not claim the account
     * changed.
     */
    fun setLike(videoId: String, liked: Boolean): Boolean {
        if (videoId.length != 11 || !YouTubeAuth.isSignedIn()) return false
        return runCatching {
            post("www.youtube.com", likePath(liked), likePayload(videoId), webHeaders, Http.USER_AGENT, withAuth = true)
            true
        }.getOrDefault(false)
    }

    /** `like/like` when liking, `like/removelike` when taking it back. */
    fun likePath(liked: Boolean): String = if (liked) "like/like" else "like/removelike"

    /** The payload the web player sends: the target video under the web context. */
    fun likePayload(videoId: String): JSONObject = JSONObject()
        .put("context", context(webClient.json))
        .put("target", JSONObject().put("videoId", videoId))

    /** Adds a video to one of the account's own playlists (a synced playlist included). */
    fun addToPlaylist(playlistId: String, videoId: String): Boolean {
        if (playlistId.isBlank() || videoId.length != 11 || !YouTubeAuth.isSignedIn()) return false
        return runCatching {
            val action = JSONObject()
                .put("action", "ACTION_ADD_VIDEO")
                .put("addedVideoId", videoId)
                .put("dedupeOption", "DEDUPE_OPTION_SKIP")
            val body = JSONObject()
                .put("context", context(webClient.json))
                .put("playlistId", playlistId)
                .put("actions", JSONArray().put(action))
            post("www.youtube.com", "browse/edit_playlist", body, webHeaders, Http.USER_AGENT, withAuth = true)
            true
        }.getOrDefault(false)
    }

    /** A new playlist on the account, with the given videos in order. */
    fun createPlaylist(title: String, videoIds: List<String>): String? {
        if (title.isBlank() || !YouTubeAuth.isSignedIn()) return null
        return runCatching {
            val body = JSONObject()
                .put("context", context(webClient.json))
                .put("title", title)
                .put("privacyStatus", "PRIVATE")
                .put("videoIds", JSONArray().apply { videoIds.forEach { put(it) } })
            val json = post("www.youtube.com", "playlist/create", body, webHeaders, Http.USER_AGENT, withAuth = true)
            json.optString("playlistId").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    data class VideoComment(
        val author: String,
        val avatar: String?,
        val text: String,
        val likes: String,
        val ago: String
    )

    data class CommentPage(val comments: List<VideoComment>, val continuation: String?)

    /**
     * The comment page of a video. The public `next` endpoint answers without a VPN and
     * without signing in; the continuation token is returned so the sheet can ask for
     * more the same way a web page does.
     */
    suspend fun comments(videoId: String, continuation: String? = null): CommentPage =
        withContext(Dispatchers.IO) {
            runCatching {
                if (continuation != null) {
                    val page = requestComments(continuation)
                    return@runCatching page
                }
                // The watch page's `next` answer holds the comment section behind its own
                // continuation. Reading it as the comment list was why the sheet stayed
                // empty: the answer is the engagement panel, not the comments (v2.10.0).
                val root = nextBody(videoId)
                val page = parseComments(root)
                if (page.comments.isNotEmpty()) return@runCatching page
                val token = commentToken(root)
                if (token != null) {
                    val second = requestComments(token)
                    if (second.comments.isNotEmpty()) return@runCatching second
                    return@runCatching CommentPage(emptyList(), second.continuation)
                }
                page
            }.getOrDefault(CommentPage(emptyList(), null))
        }

    /** One `next` request with a continuation token (a comment page, or the section's own). */
    private fun requestComments(continuation: String): CommentPage {
        val body = JSONObject()
            .put("context", context(webClient.json))
            .put("continuation", continuation)
        val json = post("www.youtube.com", "next", body, webHeaders, Http.USER_AGENT)
        return parseComments(json)
    }

    /** The watch page's `next` answer for one video, without a comment list in it. */
    private fun nextBody(videoId: String): JSONObject {
        val body = JSONObject()
            .put("context", context(webClient.json))
            .put("videoId", videoId)
        return post("www.youtube.com", "next", body, webHeaders, Http.USER_AGENT)
    }

    /**
     * The continuation that opens the comment section, wherever this answer put it.
     *
     * YouTube names the comment panel (`engagementPanelSectionListRenderer` with a
     * `targetId` of `comment-section`/`comments-section`) and hands its first page back by
     * continuation; an older shape marks the same thing with `sectionIdentifier`
     * `comment-item-section`. The last token in the document belongs to a shelf of related
     * videos, which is what the sheet used to load instead of comments.
     */
    fun commentToken(root: JSONObject): String? {
        val panels = ArrayList<JSONObject>()
        collect(root, "engagementPanelSectionListRenderer", panels)
        panels.firstOrNull { panel ->
            val id = panel.optString("targetId").lowercase()
            id.contains("comment")
        }?.let { panel ->
            val commands = ArrayList<JSONObject>()
            collect(panel, "continuationCommand", commands)
            commands.firstOrNull()?.optString("token")?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val sections = ArrayList<JSONObject>()
        collect(root, "itemSectionRenderer", sections)
        sections.firstOrNull {
            it.optString("sectionIdentifier").contains("comment", ignoreCase = true)
        }?.let { section ->
            val commands = ArrayList<JSONObject>()
            collect(section, "continuationCommand", commands)
            commands.firstOrNull()?.optString("token")?.takeIf { it.isNotBlank() }?.let { return it }
        }
        // The panel that only names the section (a comments entry point) carries the token
        // of its first page too.
        val entry = ArrayList<JSONObject>()
        collect(root, "commentsEntryPointHeaderRenderer", entry)
        if (entry.isNotEmpty()) {
            val commands = ArrayList<JSONObject>()
            collect(root, "continuationCommand", commands)
            return commands.firstOrNull()?.optString("token")?.takeIf { it.isNotBlank() }
        }
        return null
    }

    /** Reads `commentEntityPayload` (and the older `commentRenderer`). Pure for the tests. */
    fun parseComments(root: JSONObject): CommentPage {
        val payloads = ArrayList<JSONObject>()
        collect(root, "commentEntityPayload", payloads)
        val comments = ArrayList<VideoComment>()
        payloads.mapNotNull { node ->
            val properties = node.optJSONObject("properties") ?: node
            val text: String = properties.optJSONObject("content")?.optString("content")
                ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val author = properties.optJSONObject("author")?.optString("displayName").orEmpty()
            val avatar = properties.optJSONObject("avatar")
                ?.optJSONArray("image")
                ?.optJSONObject(0)
                ?.optString("url")
            val toolbar = properties.optJSONObject("toolbar")
            val likes = toolbar?.optJSONObject("likeCountLiked")?.optString("content")
                ?: toolbar?.optJSONObject("likeCountNotliked")?.optString("content")
                ?: ""
            VideoComment(
                author = author.ifBlank { "익명" },
                avatar = avatar?.takeIf { it.startsWith("http") },
                text = text,
                likes = likes,
                ago = properties.optString("publishedTime")
            )
        }.forEach { comments += it }
        if (comments.isEmpty()) {
            val renderers = ArrayList<JSONObject>()
            collect(root, "commentRenderer", renderers)
            renderers.forEach { node ->
                val text = textOf(node.optJSONObject("contentText")?.optJSONArray("runs")).orEmpty()
                if (text.isBlank()) return@forEach
                comments += VideoComment(
                    author = textOf(node.optJSONObject("authorText")?.optJSONArray("runs")).orEmpty().ifBlank { "익명" },
                    avatar = node.optJSONObject("authorThumbnail")
                        ?.optJSONArray("thumbnails")?.optJSONObject(0)?.optString("url"),
                    text = text,
                    likes = node.optString("voteCount").takeIf { it.isNotBlank() } ?: "",
                    ago = textOf(node.optJSONObject("publishedTimeText")?.optJSONArray("runs")).orEmpty()
                )
            }
        }
        val token = findContinuationToken(root)
        return CommentPage(comments, token)
    }

    /** The next page's token, wherever this answer put it. */
    fun findContinuationToken(root: JSONObject): String? {
        if (root.has("continuationContents")) {
            root.optJSONObject("continuationContents")
                ?.optJSONObject("commentSectionContinuation")
                ?.let { section ->
                    val tokens = ArrayList<JSONObject>()
                    collect(section, "continuationCommand", tokens)
                    tokens.lastOrNull()?.optString("token")?.takeIf { it.isNotBlank() }?.let { return it }
                }
        }
        val commands = ArrayList<JSONObject>()
        collect(root, "continuationCommand", commands)
        return commands.lastOrNull()?.optString("token")?.takeIf { it.isNotBlank() }
    }

    fun captionTracks(videoId: String): List<CaptionTrack> {
        captionCache[videoId]?.let { return it }
        val ios = runCatching {
            fetchPlayer(videoId, iosClient).captions
        }.getOrDefault(emptyList())
        val usable = if (ios.isNotEmpty()) ios else runCatching {
            // needVideo = true keeps the old full scan here: captions are not the playback
            // path, and a client that answers with a picture may carry the caption list too.
            playerBlocking(videoId, needVideo = true).captions
        }.getOrDefault(emptyList())
        if (usable.isNotEmpty()) captionCache[videoId] = usable
        return usable
    }

    // ------------------------------------------------------------------
    // JSON helpers
    // ------------------------------------------------------------------

    fun collect(node: Any?, key: String, out: MutableList<JSONObject>) {
        when (node) {
            is JSONObject -> {
                for (k in node.keys()) {
                    val v = node.opt(k)
                    if (k == key && v is JSONObject) out.add(v)
                    collect(v, key, out)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) collect(node.opt(i), key, out)
            }
        }
    }

    fun findFirst(node: Any?, key: String): JSONObject? {
        when (node) {
            is JSONObject -> {
                for (k in node.keys()) {
                    val v = node.opt(k)
                    if (k == key && v is JSONObject) return v
                    findFirst(v, key)?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) findFirst(node.opt(i), key)?.let { return it }
            }
        }
        return null
    }

    fun textOf(runs: JSONArray?): String? {
        if (runs == null) return null
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        // A name written with an entity (`&amp;`, `&#x27;`) is the character, not the code
        // (v2.9.0).
        return com.velomusic.app.data.HtmlText.decode(sb.toString()).ifBlank { null }
    }

    fun largestThumb(arr: JSONArray?): String? {
        if (arr == null || arr.length() == 0) return null
        var best: JSONObject? = null
        var bestArea = -1
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val area = o.optInt("width") * o.optInt("height")
            if (area >= bestArea) { bestArea = area; best = o }
        }
        return normalizeImage(best?.optString("url"))
    }

    /**
     * Channel avatars and some CDN stills arrive protocol-relative (`//yt3...`), which no
     * image loader can load: every one of them used to draw as an empty grey circle.
     */
    fun normalizeImage(url: String?): String? {
        val u = url?.trim().orEmpty()
        if (u.isEmpty()) return null
        return when {
            u.startsWith("//") -> "https:$u"
            u.startsWith("http://") -> "https://" + u.removePrefix("http://")
            u.startsWith("https://") -> u
            u.startsWith("data:") -> u
            else -> u
        }
    }

    fun parseDuration(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val parts = text.trim().split(":")
        if (parts.size < 2) return 0L
        return runCatching {
            var total = 0L
            for (p in parts) {
                val v = p.toLongOrNull() ?: return 0L
                total = total * 60 + v
            }
            total
        }.getOrDefault(0L)
    }

    const val SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA=="
    const val ALBUMS = "EgWKAQIYAWoKEAkQBRAKEAMQBA=="
    const val ARTISTS = "EgWKAQIgAWoKEAkQBRAKEAMQBA=="
    const val MUSIC_PLAYLISTS = "EgWKAQIoAWoKEAkQBRAKEAMQBA=="
    const val MUSIC_VIDEOS = "EgWKAQIQAAoKEAkQBRAKEAMQBA=="

    fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
