package com.velomusic.app.player

import android.net.Uri
import com.velomusic.app.net.Format
import com.velomusic.app.net.Http
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.PlayerData
import com.velomusic.app.net.YouTubeSource
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap

data class ResolvedStream(
    val url: String,
    val mime: String,
    val itag: Int,
    val height: Int,
    /** The user agent that asked YouTube for this url. googlevideo links are bound to
     *  it, so a different one comes back as 403. */
    val userAgent: String
)

/**
 * Turns a `velo://audio/{id}` or `velo://video/{id}` uri into a real googlevideo url.
 * Player responses are cached for a couple of hours, which is well inside the lifetime
 * of a stream url.
 */
/**
 * The stream urls that were already worked out, kept for a short while.
 *
 * Asking YouTube for a player answer and picking a format takes a second or two; doing it
 * while the listener is looking at a list means the song starts on the first beat instead
 * of buffering. googlevideo urls live for hours, but they are bound to the agent and to
 * the IP that asked, so the entry expires well before that.
 */
object StreamUrlCache {
    private class Item(val stream: ResolvedStream, val at: Long)

    /** A worked-out url is trusted for this long; googlevideo links last hours, but they are
     *  bound to the address and the agent that asked for them. */
    const val TTL_MS = 22L * 60 * 1000
    private val map = java.util.concurrent.ConcurrentHashMap<String, Item>()

    fun get(kind: String, id: String, now: Long = System.currentTimeMillis()): ResolvedStream? {
        val hit = map["$kind:$id"] ?: return null
        if (now - hit.at >= TTL_MS) return null
        return hit.stream
    }

    fun put(kind: String, id: String, stream: ResolvedStream, at: Long = System.currentTimeMillis()) {
        map["$kind:$id"] = Item(stream, at)
    }

    fun remove(kind: String, id: String) {
        map.remove("$kind:$id")
    }

    /** Drops both the audio and the video url worked out for one song. */
    fun invalidate(id: String) {
        map.remove("audio:$id")
        map.remove("video:$id")
        map.remove("mergedaudio:$id")
    }

    fun clear() = map.clear()

    fun size(): Int = map.size
}

object StreamResolver {

    const val SCHEME = "velo"

    /** `velo://audio/{id}`: the best audio-only stream. */
    const val HOST_AUDIO = "audio"

    /** `velo://video/{id}`: one file with picture and sound (a progressive stream). */
    const val HOST_VIDEO = "video"

    /** `velo://videoonly/{id}`: the picture alone, merged with [HOST_AUDIO] by the player. */
    const val HOST_VIDEO_ONLY = "videoonly"

    /** `velo://merged/{id}`: a pair the media source plays as one item (see VeloMediaSource). */
    const val HOST_MERGED = "merged"

    /**
     * `velo://mergedaudio/{id}`: the sound half of a merged pair (v2.15.17).
     *
     * A picture in an mp4 container is joined with AAC (itag 140/141), the combination the
     * first versions played reliably; a webm picture keeps Opus. Keeping the merged sound
     * on its own host lets the pick prefer AAC only for that half and leaves the audio-only
     * item (Opus 251 first) exactly as it was.
     */
    const val HOST_MERGED_AUDIO = "mergedaudio"

    /** An item that shows a picture, whichever way its streams are combined. */
    fun isVideoHost(host: String?): Boolean = host == HOST_VIDEO || host == HOST_MERGED

    private const val TTL_MS = 100L * 60 * 60 * 1000 // 100 minutes

    private data class Cached(val data: PlayerData, val at: Long)

    private val cache = ConcurrentHashMap<String, Cached>()
    private val locks = ConcurrentHashMap<String, Any>()

    /** Agents whose urls for a video came back 403/410: try another client. */
    private val rejected = ConcurrentHashMap<String, MutableSet<String>>()

    /**
     * Agents that just had a url refused, whichever song it was: a client whose urls 403
     * from this phone's network keeps doing so on the next song too, so it is tried last
     * for a while instead of costing the same refused request every time.
     */
    private val demoted = ConcurrentHashMap<String, Long>()

    /** How long a client that refused a stream stays behind the others. */
    const val AGENT_COOLDOWN_MS = 15L * 60 * 1000

    /**
     * How many fresh stream urls one open may try. There are five InnerTube clients, the
     * NewPipe fallback and the signed-in web client, so a limit below that would kill the
     * chain before the last client was reached.
     */
    const val MAX_STREAM_ATTEMPTS = 7

    fun rejectAgent(videoId: String, userAgent: String) {
        if (userAgent.isBlank()) return
        rejected.getOrPut(videoId) { java.util.concurrent.ConcurrentHashMap.newKeySet() }.add(userAgent)
        // The same client is put behind the others for the next songs as well.
        penalizeAgent(userAgent)
    }

    fun penalizeAgent(userAgent: String, now: Long = System.currentTimeMillis()) {
        if (userAgent.isBlank()) return
        demoted[userAgent] = now + AGENT_COOLDOWN_MS
    }

    fun isDemoted(userAgent: String, now: Long = System.currentTimeMillis()): Boolean =
        (demoted[userAgent] ?: 0L) > now

    fun demotedAgents(now: Long = System.currentTimeMillis()): Set<String> =
        demoted.filterValues { it > now }.keys.toSet()

    fun clearDemotions() = demoted.clear()

    fun rejectedAgents(videoId: String): Set<String> = rejected[videoId]?.toSet().orEmpty()

    fun clearRejections() {
        rejected.clear()
    }

    private fun skippedAgents(videoId: String): Set<String> = rejected[videoId]?.toSet().orEmpty()

    fun audioUri(videoId: String): String = "$SCHEME://$HOST_AUDIO/$videoId"
    fun videoUri(videoId: String): String = "$SCHEME://$HOST_VIDEO/$videoId"
    fun videoOnlyUri(videoId: String): String = "$SCHEME://$HOST_VIDEO_ONLY/$videoId"
    fun mergedUri(videoId: String): String = "$SCHEME://$HOST_MERGED/$videoId"
    fun mergedAudioUri(videoId: String): String = "$SCHEME://$HOST_MERGED_AUDIO/$videoId"

    /**
     * The uri a video-mode item should carry. A progressive file (itag 18 and friends) is
     * one request; when YouTube only offers separate video and audio for this id, the item
     * carries [HOST_MERGED] and the media source joins the two streams.
     *
     * v2.15.17 (Y1): the old check was `progressive.any { url != null }`, which disagreed
     * with [chooseVideo] (it needs a height) and sent every video whose answer had no
     * progressive stream to `velo://video` - a host the resolver then refused to resolve
     * as a picture-only half, so the video fell to the slow extractor path and often failed.
     * Now the very pick that will be used decides: a progressive file -> `video`; an
     * adaptive pair -> `merged`; and an answer that is not in hand yet is assumed `merged`,
     * which the resolver turns into the progressive file when the answer has one.
     */
    fun videoPlaybackUri(videoId: String): String {
        val data = cached(videoId) ?: return mergedUri(videoId)
        if (chooseVideo(data)?.url != null) return videoUri(videoId)
        return if (chooseVideoOnly(data) != null && chooseAudio(data) != null) mergedUri(videoId)
        else videoUri(videoId)
    }

    fun isVelo(uri: Uri): Boolean = uri.scheme == SCHEME

    fun player(
        videoId: String,
        force: Boolean = false,
        /** A picture item needs a video-capable answer; an audio item stops at the first audio url. */
        needVideo: Boolean = false,
        /** A tap's own lookup goes at once; a background warm-up keeps the player-call gap. */
        interactive: Boolean = true
    ): PlayerData {
        val skip = skippedAgents(videoId)
        val hit = cache[videoId]
        if (!force && hit != null &&
            System.currentTimeMillis() - hit.at < TTL_MS &&
            skip.none { it == hit.data.userAgent } &&
            (!needVideo || InnerTube.videoReady(hit.data))
        ) return hit.data
        val lock = locks.getOrPut(videoId) { Any() }
        synchronized(lock) {
            val skipNow = skippedAgents(videoId)
            val again = cache[videoId]
            if (!force && again != null &&
                System.currentTimeMillis() - again.at < TTL_MS &&
                skipNow.none { it == again.data.userAgent } &&
                (!needVideo || InnerTube.videoReady(again.data))
            ) return again.data
            val data = InnerTube.playerBlocking(
                videoId,
                skipNow,
                demotedAgents(),
                needVideo = needVideo,
                interactive = interactive
            )
            // An audio-only answer for a video item stays out of the cache so the picture
            // lookup asks again with the video chain rather than reusing half an answer.
            if (data.playable && (!needVideo || InnerTube.videoReady(data))) {
                cache[videoId] = Cached(data, System.currentTimeMillis())
            }
            return data
        }
    }

    fun cached(videoId: String): PlayerData? {
        val hit = cache[videoId] ?: return null
        if (System.currentTimeMillis() - hit.at >= TTL_MS) return null
        if (skippedAgents(videoId).any { it == hit.data.userAgent }) return null
        return hit.data
    }

    /**
     * Forgets everything worked out for one song, including the ready-to-play urls. A url
     * that answered 403 has to be gone from [StreamUrlCache] too, or the next open hands
     * the player the very same refused url again without ever asking YouTube for a new one.
     */
    fun invalidate(videoId: String) {
        cache.remove(videoId)
        StreamUrlCache.invalidate(videoId)
    }

    fun captions(videoId: String): List<com.velomusic.app.net.CaptionTrack> =
        runCatching { InnerTube.captionTracks(videoId) }.getOrDefault(emptyList())

    /** "YouTube is holding playback back", told apart by [InnerTube.isRefusal]. */
    const val REFUSED_MESSAGE = "유튜브가 잠시 재생 요청을 막고 있습니다"

    /**
     * After a refusal, the endpoint is left alone for a while: a tap during that window
     * gets the message at once instead of another chain of requests, which is what turns a
     * short bot check into a long one. YouTube's gate lifts on its own within minutes.
     */
    private const val REFUSAL_COOLDOWN_MS = 45_000L

    @Volatile private var blockedUntil = 0L

    fun coolingDown(now: Long = System.currentTimeMillis()): Boolean = now < blockedUntil

    fun noteRefusal(now: Long = System.currentTimeMillis()) {
        blockedUntil = now + REFUSAL_COOLDOWN_MS
    }

    fun clearRefusal() {
        blockedUntil = 0L
    }

    /**
     * v2.15.10: told every stream that was just resolved (kind, video id, itag, content
     * length), so the disk cache can drop bytes of another format before they are mixed.
     * Registered by [PlaybackCache].
     */
    @Volatile var onResolved: ((kind: String, videoId: String, itag: Int, contentLength: Long) -> Unit)? = null

    private fun noteResolved(kind: String, videoId: String, resolved: ResolvedStream) {
        runCatching {
            val length = ChunkedRange.totalFromUrl(resolved.url) ?: 0L
            onResolved?.invoke(kind, videoId, resolved.itag, length)
        }
    }

    /** Blocking on purpose: called from ExoPlayer's loading thread. */
    fun resolveBlocking(uri: Uri, retry: Boolean = true): ResolvedStream {
        val kind = uri.host ?: HOST_AUDIO
        val id = uri.lastPathSegment ?: throw IllegalArgumentException("no video id")
        val wantVideo = kind == HOST_VIDEO || kind == HOST_VIDEO_ONLY || kind == HOST_MERGED
        val cacheKind = when {
            wantVideo -> "video"
            kind == HOST_MERGED_AUDIO -> "mergedaudio"
            else -> "audio"
        }
        // A url worked out a moment ago (by the list the listener tapped in) plays at once,
        // unless the client that issued it has since been refused: then that url is exactly
        // the one that 403s, so it is dropped instead of being handed out again.
        StreamUrlCache.get(cacheKind, id)?.let { ready ->
            if (!isDemoted(ready.userAgent) && rejectedAgents(id).none { it == ready.userAgent }) {
                return ready
            }
            StreamUrlCache.remove(cacheKind, id)
        }

        if (coolingDown()) throw IllegalStateException(REFUSED_MESSAGE)

        // A tap's loading thread asks at once; a background warm-up keeps the gap between
        // player calls so a warming list never looks like a burst (v2.15.9, from Lite v1.1.3).
        val data = player(
            id,
            needVideo = wantVideo,
            interactive = !InnerTube.isBackgroundWarmThread()
        )
        val picked = pick(data, wantVideo, kind)
        if (picked != null && picked.url != null) {
            clearRefusal()
            val agent = data.userAgent.takeIf { it.isNotBlank() } ?: Http.USER_AGENT
            // A client that answers again is no longer suspected.
            demoted.remove(agent)
            val resolved = ResolvedStream(picked.url, picked.mime, picked.itag, picked.height, agent)
            StreamUrlCache.put(cacheKind, id, resolved)
            noteResolved(kind, id, resolved)
            if (wantVideo || kind == HOST_MERGED_AUDIO) {
                PlaybackLog.note(
                    "영상",
                    "URI $kind · itag ${picked.itag} · ${picked.mime.take(24)} · ${picked.height}p · ${data.userAgent.take(24)}"
                )
            }
            return resolved
        }

        // Fall back to NewPipeExtractor, which also solves signature ciphers.
        val npe = runCatching { runBlocking { YouTubeSource.streams(id) } }.getOrNull()
        if (npe != null) {
            if (wantVideo) {
                npe.video.maxByOrNull { it.height }?.let {
                    val r = ResolvedStream(it.url, it.mime, 0, it.height, YouTubeSource.NPE_USER_AGENT)
                    noteResolved(kind, id, r)
                    PlaybackLog.note("영상", "URI $kind · 추출기(itag 0) · ${it.mime.take(24)} · ${it.height}p")
                    return r
                }
            } else {
                // v2.15.12: the best audio stream (highest bitrate, Opus winning a tie),
                // or the lightest one when the listener chose 데이터 절약.
                val audio = npe.audio
                val chosen = if (AudioQuality.current == AudioQuality.Saver) audio.minByOrNull { it.bitrate }
                else audio.maxByOrNull { it.bitrate }
                chosen?.let {
                    val r = ResolvedStream(it.url, it.mime, 0, 0, YouTubeSource.NPE_USER_AGENT)
                    noteResolved(kind, id, r)
                    return r
                }
            }
        }

        if (retry && !data.refused) {
            invalidate(id)
            return resolveBlocking(uri, false)
        }
        if (data.refused) noteRefusal()
        if (wantVideo || kind == HOST_MERGED_AUDIO) {
            PlaybackLog.note(
                "영상",
                "URI $kind 실패 · ${data.reason?.take(60) ?: "스트림 주소를 찾지 못했습니다"} · audio ${data.audio.count { it.url != null }} · video ${data.video.count { it.url != null }} · muxed ${data.progressive.count { it.url != null }}"
            )
        }
        throw IllegalStateException(data.reason ?: "스트림 주소를 찾지 못했습니다")
    }

    /** The format a uri of this host asks for, out of one player answer. */
    private fun pick(data: PlayerData, wantVideo: Boolean, kind: String): Format? = if (wantVideo) {
        // v2.15.17 (Y1): the host no longer decides which picture answer is acceptable. A
        // progressive file is preferred (it is converted with the sound inside); otherwise
        // the adaptive picture half is taken and the media source merges it with the sound.
        // velo://video reached this point before only to be told "no" and fall through
        // to the extractor; now it resolves to whatever picture the answer really has.
        chooseVideo(data) ?: chooseVideoOnly(data)
    } else {
        // v2.15.17: the sound half of a merged pair. An mp4 picture is joined with AAC
        // (140/141) - the combination that played on every phone; a webm picture keeps
        // the Opus pick. A plain audio item never takes this branch.
        if (kind == HOST_MERGED_AUDIO) {
            val picture = chooseVideo(data) ?: chooseVideoOnly(data)
            chooseAudio(data, preferMp4 = picture?.isMp4 == true)
        } else {
            chooseAudio(data)
        }
    }

    /** The highest-quality audio YouTube offers for music: Opus ~160kbps (v2.15.12). */
    const val ITAG_OPUS_160 = 251

    /** The AAC fallbacks under it: 256kbps where a music release carries it, then 128kbps. */
    const val ITAG_AAC_256 = 141
    const val ITAG_AAC_128 = 140

    /**
     * The best audio stream of the song (v2.15.12): 최고 음질 always takes the best quality
     * the song has.
     *
     *  - **itag 251 (Opus ~128–160kbps)** first — the highest quality YouTube offers for music
     *    (it used to be skipped entirely because the pick only looked at the mp4/AAC pool);
     *  - then the highest bitrate — 256kbps AAC (141) where the release has it, otherwise
     *    **itag 140 (AAC ~128kbps)**, then 139/250/249.
     *
     * The pool is every audio stream of the player answer, webm/Opus and mp4/AAC alike.
     */
    fun bestAudio(pool: List<Format>): Format? {
        if (pool.isEmpty()) return null
        pool.filter { it.itag == ITAG_OPUS_160 }.maxByOrNull { it.bitrate }?.let { return it }
        return pool.maxByOrNull { it.bitrate }
    }

    fun chooseAudio(data: PlayerData): Format? {
        val withUrl = data.audio.filter { it.url != null }
        if (withUrl.isEmpty()) return null
        // 음질 설정 (v2.5.0) + v2.15.12 고음질: 최고 음질 is every audio stream, Opus 251 first
        // then the best AAC (140/141); 데이터 절약 is the lightest stream the song has. Every
        // path - a tap, a prefetch, a restored session - reads the same setting.
        return when (AudioQuality.current) {
            AudioQuality.Saver -> withUrl.minByOrNull { it.bitrate }
            else -> bestAudio(withUrl)
        }
    }

    /**
     * The sound of a merged pair (v2.15.17): with [preferMp4] the best AAC (256kbps 141 where
     * the song has it, then 140/139) wins over Opus, because an mp4 picture joined with AAC
     * is the combination the first versions played reliably; with no AAC on offer the normal
     * pick stands. 데이터 절약 still takes the lightest stream.
     */
    fun chooseAudio(data: PlayerData, preferMp4: Boolean): Format? {
        if (!preferMp4) return chooseAudio(data)
        val withUrl = data.audio.filter { it.url != null }
        if (withUrl.isEmpty()) return null
        if (AudioQuality.current == AudioQuality.Saver) return withUrl.minByOrNull { it.bitrate }
        val aac = withUrl.filter { it.isMp4 }
        if (aac.isNotEmpty()) return aac.maxByOrNull { it.bitrate }
        return bestAudio(withUrl)
    }

    /** The listener's 음질 choice, kept where the resolver can read it without a Context. */
    enum class AudioQuality(val label: String, val detail: String) {
        Auto("자동 (최고 음질)", "그 곡이 가진 가장 좋은 음원 (Opus 251 → AAC 140)"),
        Saver("데이터 절약", "가장 가벼운 음원으로 재생");

        companion object {
            fun of(name: String?): AudioQuality = entries.firstOrNull { it.name == name } ?: Auto

            @Volatile
            var current: AudioQuality = Auto
        }
    }

    fun chooseVideo(data: PlayerData): Format? {
        val progressive = data.progressive.filter { it.url != null && it.height > 0 }
        if (progressive.isNotEmpty()) {
            val sorted = progressive.sortedBy { it.height }
            val cap = effectiveCap()
            val within = sorted.filter { cap <= 0 || it.height <= cap }
            return within.lastOrNull() ?: sorted.first()
        }
        // A video-only stream cannot be played with sound on its own; the player merges it
        // with the audio stream instead (see [canPlayVideo]).
        return null
    }

    /** The picture-only half of a video this app has to merge, under the chosen quality. */
    fun chooseVideoOnly(data: PlayerData): Format? {
        val videos = data.video.filter { it.url != null && it.height > 0 }
        if (videos.isEmpty()) return null
        val cap = effectiveCap()
        val within = videos.filter { cap <= 0 || it.height <= cap }
        val pool = if (within.isNotEmpty()) within else videos
        // v2.15.17: H.264 (avc1, or a plain mp4) first - every phone decodes it in hardware;
        // VP9 next; AV1 last, since a device without an AV1 decoder fails on the file. Among
        // streams of the same family the tallest wins, exactly as before.
        return pool.sortedWith(
            compareBy<Format> { codecRank(it.mime) }.thenByDescending { it.height }
        ).firstOrNull()
    }

    /** Order of preference for a picture half by the codec its mime names (v2.15.17). */
    fun codecRank(mime: String): Int {
        val m = mime.lowercase()
        return when {
            m.contains("av01") -> 3
            m.contains("avc1") -> 0
            m.contains("vp9") || m.contains("vp09") -> 2
            m.contains("video/mp4") -> 0
            m.contains("video/webm") -> 2
            else -> 1
        }
    }

    /**
     * 화질 설정 (v2.10.0): Loop's pictures, the watch screen and the shorts player all read
     * one choice.
     *
     * The default is automatic: a Wi-Fi connection may use the sharpest picture the video
     * has (up to 1080p), a metered one the standard 480p, because a feed of music videos
     * eats a data plan quickly. The listener can pin either extreme, or take the lightest
     * stream. [onWifi] is refreshed when a picture is asked for, so the choice follows the
     * phone from the house to the street without a restart.
     */
    enum class VideoQuality(val label: String, val detail: String) {
        Auto("자동", "Wi-Fi는 고화질(1080p까지), 모바일 데이터는 표준(480p)"),
        High("고화질", "1080p까지. Wi-Fi에서 가장 선명합니다"),
        Standard("표준", "480p. 화면과 데이터의 균형"),
        Saver("데이터 절약", "240p. 데이터를 가장 적게 씁니다");

        companion object {
            const val HIGH_CAP = 1080
            const val STANDARD_CAP = 480
            const val SAVER_CAP = 240

            fun of(name: String?): VideoQuality = entries.firstOrNull { it.name == name } ?: Auto

            /** The listener's choice, read by the resolver without a Context. */
            @Volatile
            var current: VideoQuality = Auto

            /** The last connection the app saw: Wi-Fi or wired is not metered. */
            @Volatile
            var onWifi: Boolean = true

            /** The tallest picture this choice may use on this connection; 0 means any. */
            fun capFor(choice: VideoQuality, wifi: Boolean): Int = when (choice) {
                Auto -> if (wifi) HIGH_CAP else STANDARD_CAP
                High -> HIGH_CAP
                Standard -> STANDARD_CAP
                Saver -> SAVER_CAP
            }

            /**
             * v2.15.35: the in-player quality pick (자동 · 1080p · 720p · 480p · 360p).
             * Null follows the 설정 화질 value; a number caps the picture at that height for
             * the next resolve of the watch screen. The watch screen lays the cap on the
             * player's own track choice because YouTube direct streams here are
             * Media3/ExoPlayer (not the WebView IFrame API): the pick re-resolves the
             * current video at the new cap.
             */
            @Volatile
            var inlineCap: Int? = null

            const val INLINE_AUTO = 0

            fun inlineLabel(height: Int?): String = when (height) {
                null, INLINE_AUTO -> "자동"
                else -> "${height}p"
            }
        }
    }

    /** The height the next picture resolve may use: the in-player pick, else 설정 화질. */
    fun effectiveCap(
        choice: VideoQuality = VideoQuality.current,
        wifi: Boolean = VideoQuality.onWifi
    ): Int = VideoQuality.inlineCap ?: VideoQuality.capFor(choice, wifi)

    /** Sets (or clears with null/0) the in-player quality cap. */
    fun setInlineCap(height: Int?) {
        VideoQuality.inlineCap = height?.takeIf { it > 0 }
    }

    /** Drops every cached answer for one video so the next resolve uses the new cap. */
    fun forget(videoId: String) {
        cache.remove(videoId)
        StreamUrlCache.invalidate(videoId)
    }

    /** The picture heights the last player answer offered for this video, tallest first. */
    fun availableHeights(videoId: String): List<Int> {
        val data = cached(videoId) ?: return emptyList()
        return (data.video.map { it.height } + data.progressive.map { it.height })
            .filter { it > 0 }
            .distinct()
            .sortedDescending()
    }

    /** Reads the phone's connection, so the automatic quality is the right one now. */
    fun refreshNetwork(context: android.content.Context) {
        VideoQuality.onWifi = runCatching {
            val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
                as? android.net.ConnectivityManager
            cm == null || !cm.isActiveNetworkMetered
        }.getOrDefault(true)
    }

    /**
     * Whether this video can be shown at all: either as one progressive file, or as a
     * picture-only stream merged with the audio stream. A video with neither used to fall
     * back to sound only, which is what "some videos do not play as video" was.
     */
    fun canPlayVideo(data: PlayerData): Boolean =
        chooseVideo(data) != null || (chooseVideoOnly(data) != null && chooseAudio(data) != null)

    /**
     * Works out the playable stream of one song ahead of time (v2.15.9, from Lite v1.1.3).
     *
     * This is what the next-song warm-up asks for: the player answer is fetched once and
     * the picked stream is kept in [StreamUrlCache], so the ExoPlayer loading thread finds
     * the ready url on its first look instead of paying for the InnerTube round trip at
     * the moment the song is due. Audio-only by default, so the chain stops at the first
     * client that returns a direct audio url. Failures are swallowed: a warm-up must never
     * surface anywhere.
     */
    fun prefetch(videoId: String, wantVideo: Boolean = false): ResolvedStream? = runCatching {
        val cacheKind = if (wantVideo) "video" else "audio"
        StreamUrlCache.get(cacheKind, videoId)?.let { return@runCatching it }
        val data = player(
            videoId,
            needVideo = wantVideo,
            interactive = !InnerTube.isBackgroundWarmThread()
        )
        if (!data.playable) return@runCatching null
        val kind = if (wantVideo) HOST_VIDEO else HOST_AUDIO
        val picked = pick(data, wantVideo, kind) ?: return@runCatching null
        val url = picked.url ?: return@runCatching null
        val agent = data.userAgent.takeIf { it.isNotBlank() } ?: Http.USER_AGENT
        // A client whose urls were just refused is left out: its url would only 403 again.
        if (isDemoted(agent)) return@runCatching null
        val resolved = ResolvedStream(url, picked.mime, picked.itag, picked.height, agent)
        StreamUrlCache.put(cacheKind, videoId, resolved)
        resolved
    }.getOrNull()

    /** "OPUS" / "AAC" / "M4A" for the badge next to the title, when it is known. */
    fun codecLabel(videoId: String): String? {
        val data = cached(videoId) ?: return null
        val format = chooseAudio(data) ?: return null
        val mime = format.mime.lowercase()
        return when {
            mime.contains("opus") -> "OPUS"
            mime.contains("webm") -> "WEBM"
            mime.contains("mp4a") || mime.contains("aac") -> "AAC"
            mime.contains("mp4") -> "M4A"
            else -> null
        }
    }
}
