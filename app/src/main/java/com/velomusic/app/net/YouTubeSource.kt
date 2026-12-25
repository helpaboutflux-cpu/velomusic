package com.velomusic.app.net

import com.velomusic.app.data.ChannelCard
import com.velomusic.app.data.ChannelDetails
import com.velomusic.app.data.ChannelTab
import com.velomusic.app.data.ChannelTabKind
import com.velomusic.app.data.Collection
import com.velomusic.app.data.PlaylistCard
import com.velomusic.app.data.SearchResults
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.VideoStream

data class NpeStream(
    val audio: List<ResolvedFormat>,
    val video: List<ResolvedFormat>,
    val videoOnly: List<ResolvedFormat>,
    val subtitles: List<CaptionTrack>
)

data class ResolvedFormat(
    val url: String,
    val mime: String,
    val bitrate: Long,
    val height: Int,
    val ext: String
)

/**
 * Search and listing side of YouTube, through NewPipeExtractor. It keeps up with
 * YouTube's renderer changes, so it complements the hand-written InnerTube calls.
 */
object YouTubeSource {

    /**
     * The agent NewPipeExtractor requests YouTube with. A googlevideo url only plays back
     * for the agent that asked for it, so streams resolved by that path are played with
     * this one instead of the app's browser string.
     */
    const val NPE_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:109.0) Gecko/20100101 Firefox/118.0"

    @Volatile private var ready = false

    @Synchronized
    fun init() {
        if (ready) return
        runCatching {
            // v2.15.14: both the UI language (hl) and the content country (gl) are Korean.
            // Without the second one NewPipe's WEB requests went out as gl=US, and a
            // translated title came back under its English spelling.
            NewPipe.init(NpeDownloader(), Localization("ko", "KR"), ContentCountry("KR"))
        }
        ready = true
    }

    private val service get() = ServiceList.YouTube

    /** What the search is narrowed to. YouTube itself only filters videos, channels and
     *  playlists, so the shorts chip asks for videos and keeps the vertical short ones. */
    enum class Filter(val label: String, val contentFilters: List<String>) {
        ALL("전체", emptyList()),
        VIDEOS("영상", listOf("videos")),
        SHORTS("쇼츠", listOf("videos")),
        CHANNELS("채널", listOf("channels")),
        PLAYLISTS("재생목록", listOf("playlists"))
    }

    suspend fun search(query: String, filter: Filter = Filter.ALL): SearchResults = withContext(Dispatchers.IO) {
        init()
        val q = query.trim()
        if (q.isEmpty()) return@withContext SearchResults()
        if (filter == Filter.SHORTS) {
            // Search has no shorts filter of its own: the web search answer holds the
            // shorts in a shelf of their own, and the hashtag widens it when that shelf
            // comes back almost empty.
            val marked = InnerTube.searchShorts(q)
            val extra = if (marked.size < 4) InnerTube.searchShorts("$q #shorts") else emptyList()
            return@withContext SearchResults(videos = (marked + extra).distinctBy { it.id })
        }
        if (filter == Filter.ALL) {
            // "전체" shows the shorts too, so the one search fills every section at once.
            // v2.15.14: the same query is also asked through the Korean WEB client; its
            // titles overwrite the extractor's rows for the same video ids, so a video with
            // translated titles shows the Korean one.
            val (base, shorts, korean) = coroutineScope {
                val videos = async { searchInternal(q, emptyList()) }
                val clips = async { InnerTube.searchShorts(q) }
                val web = async { runCatching { InnerTube.webSearch(q, limit = 30) }.getOrDefault(emptyList()) }
                Triple(videos.await(), clips.await(), web.await())
            }
            val seen = base.videos.map { it.id }.toSet()
            return@withContext SearchResults(
                videos = koreanize(base.videos, korean) + shorts.filterNot { it.id in seen },
                channels = base.channels,
                playlists = base.playlists
            )
        }
        if (filter == Filter.VIDEOS) {
            val base = searchInternal(q, listOf("videos"))
            val korean = runCatching { InnerTube.webSearch(q, limit = 30) }.getOrDefault(emptyList())
            return@withContext SearchResults(
                videos = koreanize(base.videos, korean).filter { it.kind != TrackKind.SHORT }
            )
        }
        val base = searchInternal(q, filter.contentFilters)
        SearchResults(
            videos = emptyList(),
            channels = if (filter == Filter.CHANNELS) base.channels else emptyList(),
            playlists = if (filter == Filter.PLAYLISTS) base.playlists else emptyList()
        )
    }

    /**
     * The Korean WEB answer's title for every row it knows (v2.15.14).
     *
     * NewPipe's extractor returns what the uploader wrote, and a video with translated
     * titles came back in English. The same query asked with `hl=ko`/`gl=KR` carries the
     * Korean title for the same video id; the extractor's row keeps its uploader and
     * length, and only its title (and a missing channel/view line) is filled from the
     * Korean answer.
     */
    fun koreanize(rows: List<Track>, korean: List<Track>): List<Track> {
        if (rows.isEmpty() || korean.isEmpty()) return rows
        val byId = korean.associateBy { it.id }
        return rows.map { row ->
            val ko = byId[row.id] ?: return@map row
            row.copy(
                title = ko.title.takeIf { it.isNotBlank() } ?: row.title,
                artist = row.artist.ifBlank { ko.artist },
                thumbnail = row.thumbnail ?: ko.thumbnail,
                durationSec = if (row.durationSec > 0) row.durationSec else ko.durationSec,
                sourceChannel = row.sourceChannel ?: ko.sourceChannel,
                channelUrl = row.channelUrl ?: ko.channelUrl,
                views = if (row.views > 0L) row.views else ko.views,
                uploadedAt = if (row.uploadedAt > 0L) row.uploadedAt else ko.uploadedAt
            )
        }
    }

    private fun searchInternal(query: String, filters: List<String>): SearchResults {
        val handler = service.searchQHFactory.fromQuery(query, filters, "")
        val info = org.schabi.newpipe.extractor.search.SearchInfo.getInfo(service, handler)
        val videos = ArrayList<Track>()
        val channels = ArrayList<ChannelCard>()
        val playlists = ArrayList<PlaylistCard>()
        for (item in info.relatedItems) {
            when (item) {
                is StreamInfoItem -> videos.add(streamItemToTrack(item))
                is ChannelInfoItem -> channels.add(
                    ChannelCard(
                        name = item.name.orEmpty(),
                        url = item.url.orEmpty(),
                        thumbnail = largest(item.thumbnails),
                        subscribers = item.subscriberCount
                    )
                )
                is PlaylistInfoItem -> playlists.add(
                    PlaylistCard(
                        title = item.name.orEmpty(),
                        url = item.url.orEmpty(),
                        thumbnail = largest(item.thumbnails),
                        streamCount = item.streamCount,
                        uploader = item.uploaderName
                    )
                )
            }
        }
        return SearchResults(videos, channels, playlists)
    }

    /**
     * The 유튜브 본체 search mode: the official recording of a song, and nothing else.
     *
     * It used to be a general YouTube search ranked by [musicScore], which only made a
     * stage or a fancam score lower - so when the catalogue had no official audio for the
     * title (or it sat third), the live stage was still in the list and still playable.
     * Now every row has to pass [OfficialAudio.isOfficialMusic] (the artist's `- Topic`
     * channel, the label's own upload, the artist's channel), and when the web search has
     * no such row the YouTube Music catalogue is asked instead (v2.0.2).
     */
    suspend fun musicSearch(query: String, limit: Int = 25): List<Track> = withContext(Dispatchers.IO) {
        init()
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val official = searchInternal("$q official audio", listOf("videos")).videos
            .filter { it.id.length == 11 }
            .filter { it.kind != TrackKind.SHORT }
            .filter { it.durationSec == 0L || it.durationSec in 30..3600 }
            // A search is where a song is found: only what a song is not (a stage, a cover,
            // a backing track, a clip about one) is refused here, and musicScore still puts
            // the official upload first (v2.14.0). The strict positive test is for choosing
            // the upload a tap plays, not for deciding whether the row may be seen.
            .filter { OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, q) }
            .distinctBy { it.id }
            .sortedByDescending { musicScore(it) }
        if (official.isNotEmpty()) return@withContext official.take(limit)
        InnerTube.officialSongSearch(q, limit) { videoCandidates(q, limit) }
            .filter { it.kind != TrackKind.SHORT }
            .distinctBy { it.id }
            .take(limit)
    }

    /** Raw video candidates for matching a catalogue song to a stream. */
    suspend fun videoCandidates(query: String, limit: Int = 12): List<Track> = withContext(Dispatchers.IO) {
        init()
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        searchInternal(q, listOf("videos")).videos
            .filter { it.id.length == 11 }
            .distinctBy { it.id }
            .take(limit)
    }

    /** Higher means "more like the song the listener typed", not more popular. */
    fun musicScore(track: Track): Int {
        var score = 0
        // v1.1.4: the uploader is the channel, never "the song's own artist". A general
        // YouTube row carries its uploader in both sourceChannel and artist, and passing
        // that artist to isOfficialMusic made channelIsArtist compare the channel with
        // itself (true for every upload) — so unofficial re-uploads were never penalised.
        // Here the gate sees the channel only; the song's artist is unknown.
        val channel = track.sourceChannel?.takeIf { it.isNotBlank() }
            ?: track.artist.takeIf { OfficialAudio.isTopicChannel(it) }.orEmpty()
        val uploader = (track.sourceChannel?.takeIf { it.isNotBlank() } ?: track.artist).lowercase()
        val title = track.title.lowercase()
        // v2.15.11: released audio > studio-length lyric/audio video > other official upload;
        // an M/V never scores above a lyric/audio video (the listener's rule).
        val lyric = OfficialAudio.isLyricAudioVideo(track.title, channel, track.durationSec, "")
        if (!OfficialAudio.isOfficialMusic(track.title, channel, "", "") && !lyric) {
            score -= 80
        }
        // v1.1.4: what the catalogue itself says the row is beats any title wording: an Art
        // Track (MUSIC_VIDEO_TYPE_ATV / MUSIC_AUDIO) is the official audio; an OMV is the MV.
        if (OfficialAudio.isArtTrackRow(track)) score += 60
        else if (OfficialAudio.isTopicChannel(uploader)) score += 50
        if (OfficialAudio.ownedAudio(track.title, channel, "")) score += 14
        if (OfficialAudio.isMusicVideoType(track.videoType)) score -= 40
        if (OfficialAudio.isMusicVideo(track.title)) score -= 30
        if (uploader.endsWith(" - topic")) score += 40
        if (uploader.contains("topic")) score += 24
        if (title.contains("official audio")) score += 24
        if (title.contains("official music video") || title.contains("official mv")) score -= 30
        if (title.contains(" audio")) score += 10
        if (title.contains("cover") || title.contains("커버")) score -= 8
        if (title.contains("reaction") || title.contains("리액션")) score -= 40
        // v2.15.11: a studio-length lyric/audio video is the second choice, not a penalty;
        // a lyric marker on a stage/long clip keeps its penalty.
        if (title.contains("가사") || title.contains("lyrics") || title.contains("자막")) {
            score += if (lyric) 16 else -26
        }
        if (lyric) score += 18
        if (title.contains("직캠") || title.contains("fancam") || title.contains("fan cam")) score -= 30
        if (title.contains("official")) score += 8
        if (title.contains("1시간") || title.contains("hour loop")) score -= 30
        if (title.contains("live") || title.contains("라이브")) score -= 4
        if (track.durationSec in 90..600) score += 12
        if (track.durationSec > 1500) score -= 12
        return score
    }

    suspend fun trending(): List<Track> = withContext(Dispatchers.IO) {
        init()
        runCatching {
            val kiosk = service.kioskList.defaultKioskExtractor
            kiosk.initialPage.items.filterIsInstance<StreamInfoItem>().map { streamItemToTrack(it) }
        }.getOrDefault(emptyList())
    }

    suspend fun channel(url: String): Collection = withContext(Dispatchers.IO) {
        init()
        val info = ChannelInfo.getInfo(service, url)
        val tracks = ArrayList<Track>()
        for (tab in info.tabs) {
            val items = runCatching {
                service.getChannelTabExtractor(tab).initialPage.items
            }.getOrNull() ?: continue
            items.filterIsInstance<StreamInfoItem>().forEach { tracks.add(streamItemToTrack(it)) }
            if (tracks.isNotEmpty()) break
        }
        Collection(
            id = url,
            title = info.name.orEmpty().ifEmpty { "채널" },
            subtitle = if (info.subscriberCount >= 0) formatCount(info.subscriberCount) + " 구독자" else "",
            thumbnail = largest(info.avatars),
            tracks = tracks
        )
    }

    /**
     * The whole channel page: banner, avatar, subscriber line, description, then the
     * uploads, shorts and playlists tabs. The header comes from the extractor; the three
     * lists are read from the channel's own tab endpoints, which the extractor cannot
     * open for every channel.
     */
    suspend fun channelDetails(url: String): ChannelDetails = withContext(Dispatchers.IO) {
        init()
        // A row that only knew the channel's name (a card without a link) finds its page
        // by a channel search; a blank url is never handed to the extractor.
        var target = url.trim()
        if (target.isEmpty() || (!target.contains("/channel/") && !target.contains("/@") &&
                !target.contains("/c/") && !target.contains("/user/"))
        ) {
            if (target.isNotBlank() && !target.startsWith("http")) {
                val hit = runCatching { searchInternal(target, listOf("channels")).channels.firstOrNull() }.getOrNull()
                if (hit != null) target = hit.url
            }
            if (target.isBlank() || (!target.contains("/channel/") && !target.contains("/@") &&
                    !target.contains("/c/") && !target.contains("/user/"))
            ) {
                throw IllegalStateException("채널 페이지 주소를 찾지 못했습니다")
            }
        }
        val info = ChannelInfo.getInfo(service, target)
        val name = info.name.orEmpty().ifEmpty { "채널" }
        val channelId = InnerTube.channelIdOf(target) ?: info.id.orEmpty()
        val header = if (channelId.isNotBlank()) runCatching { InnerTube.channelHeader(channelId) }.getOrNull() else null
        val tabs = coroutineScope {
            val videos = async {
                if (channelId.isBlank()) emptyList() else InnerTube.channelTabVideos(channelId, false, name)
            }
            val shorts = async {
                if (channelId.isBlank()) emptyList() else InnerTube.channelTabVideos(channelId, true, name)
            }
            val playlists = async {
                if (channelId.isBlank()) emptyList() else InnerTube.channelTabPlaylists(channelId)
            }
            listOf(
                ChannelTab("동영상", ChannelTabKind.VIDEOS, tracks = videos.await()),
                ChannelTab("쇼츠", ChannelTabKind.SHORTS, tracks = shorts.await()),
                ChannelTab("재생목록", ChannelTabKind.PLAYLISTS, playlists = playlists.await())
            )
        }
        ChannelDetails(
            url = target,
            name = name,
            avatar = largest(info.avatars) ?: header?.avatar,
            banner = largest(info.banners) ?: header?.banner,
            subscriberText = if (info.subscriberCount >= 0) "구독자 " + formatCount(info.subscriberCount) + "명"
            else header?.subscriberText.orEmpty(),
            description = info.description.orEmpty().ifBlank { header?.description.orEmpty() },
            tabs = tabs.filter { it.tracks.isNotEmpty() || it.playlists.isNotEmpty() },
            handle = header?.handle,
            channelId = channelId.takeIf { it.isNotBlank() }
        )
    }


    suspend fun playlist(url: String): Collection = withContext(Dispatchers.IO) {
        init()
        val listId = playlistIdOf(url)
        if (listId.isNullOrEmpty()) throw IllegalStateException("재생목록 주소를 읽지 못했습니다")
        val direct = runCatching {
            val info = PlaylistInfo.getInfo(service, "https://www.youtube.com/playlist?list=$listId")
            Collection(
                id = url,
                title = info.name.orEmpty().ifEmpty { "재생목록" },
                subtitle = listOfNotNull(info.uploaderName, "${info.streamCount}곡").joinToString(" · "),
                thumbnail = largest(info.thumbnails),
                tracks = info.relatedItems.filterIsInstance<StreamInfoItem>().map { streamItemToTrack(it) }
            )
        }.getOrNull()
        if (direct != null && (direct.tracks.isNotEmpty() || direct.title != "재생목록")) return@withContext direct

        // YouTube Music lists (album radio, account playlists, private lists) do not always
        // open through the extractor. The Music browse endpoint knows the same id with a
        // `VL` prefix, and answers signed in when the list belongs to the account.
        val fromMusic = runCatching {
            InnerTube.musicBrowse("VL$listId", signedIn = YouTubeAuth.isSignedIn())
        }.getOrNull()
        if (fromMusic != null && fromMusic.tracks.isNotEmpty()) {
            return@withContext fromMusic.copy(id = url)
        }
        direct ?: throw IllegalStateException(
            "재생목록을 불러오지 못했습니다. 비공개이거나 삭제된 목록인지 확인해 주세요"
        )
    }

    /** The `list=` id of a playlist url, without the `VL` the Music browse uses. */
    fun playlistIdOf(url: String): String? {
        val raw = url.substringAfter("list=", "").substringBefore('&').substringBefore('?')
        if (raw.isNotBlank()) return raw.removePrefix("VL").takeIf { it.isNotBlank() }
        // A bare id may be handed in (older cached routes).
        val trimmed = url.trim().removePrefix("VL")
        return trimmed.takeIf { it.length > 10 && !it.contains('/') }
    }

    /**
     * Fallback stream extraction: when the InnerTube player response has no direct URLs,
     * NewPipeExtractor resolves them (it also handles signature deciphering).
     */
    suspend fun streams(videoId: String): NpeStream? = withContext(Dispatchers.IO) {
        init()
        runCatching {
            val info = StreamInfo.getInfo(service, "https://www.youtube.com/watch?v=$videoId")
            val audio = info.audioStreams
                .map { a ->
                    ResolvedFormat(
                        url = a.url.orEmpty(),
                        mime = mimeOf(a),
                        bitrate = a.averageBitrate.toLong(),
                        height = 0,
                        ext = a.format?.getSuffix() ?: "m4a"
                    )
                }
            val video = info.videoStreams.map { v ->
                ResolvedFormat(v.url.orEmpty(), mimeOf(v), v.bitrate.toLong(), v.resolution?.let { heightOf(it) } ?: 0, v.format?.getSuffix() ?: "mp4")
            }
            val videoOnly = info.videoOnlyStreams.map { v ->
                ResolvedFormat(v.url.orEmpty(), mimeOf(v), v.bitrate.toLong(), heightOf(v.resolution), v.format?.getSuffix() ?: "mp4")
            }
            val subs = info.subtitles.map { s ->
                CaptionTrack(
                    language = s.languageTag ?: s.locale?.language ?: "",
                    name = s.displayLanguageName ?: s.name ?: "",
                    kind = if (s.isAutoGenerated) "asr" else null,
                    baseUrl = s.url.orEmpty()
                )
            }
            NpeStream(audio, video, videoOnly, subs)
        }.getOrNull()
    }

    /**
     * The videos YouTube recommends for [videoId]. The watch page already carries that list,
     * so the same extractor call the stream fallback uses also supplies "what to watch
     * next" without a second scraper.
     */
    suspend fun related(videoId: String, limit: Int = 24): List<Track> = withContext(Dispatchers.IO) {
        init()
        runCatching {
            val info = StreamInfo.getInfo(service, "https://www.youtube.com/watch?v=$videoId")
            info.relatedItems.filterIsInstance<StreamInfoItem>()
                .map { streamItemToTrack(it) }
                .filter { it.id.isNotBlank() && it.id != videoId }
                .distinctBy { it.id }
                .take(limit)
        }.getOrDefault(emptyList())
    }

    private fun mimeOf(stream: AudioStream): String {
        val suffix = stream.format?.getSuffix() ?: "m4a"
        return when (suffix.lowercase()) {
            "webm" -> "audio/webm"
            "opus" -> "audio/opus"
            else -> "audio/mp4"
        }
    }

    private fun mimeOf(stream: VideoStream): String {
        val suffix = stream.format?.getSuffix() ?: "mp4"
        return if (suffix.lowercase() == "webm") "video/webm" else "video/mp4"
    }

    private fun heightOf(resolution: String?): Int {
        if (resolution.isNullOrBlank()) return 0
        val digits = resolution.filter { it.isDigit() }
        return digits.toIntOrNull() ?: 0
    }

    private fun streamItemToTrack(item: StreamInfoItem): Track = Track(
        id = videoIdOf(item.url.orEmpty()).ifEmpty { item.url.orEmpty() },
        title = item.name.orEmpty(),
        artist = item.uploaderName.orEmpty(),
        thumbnail = largest(item.thumbnails)?.let { InnerTube.normalizeImage(it) },
        durationSec = item.duration,
        kind = if (isShort(item)) TrackKind.SHORT else TrackKind.VIDEO,
        sourceChannel = item.uploaderName.orEmpty().takeIf { it.isNotBlank() },
        channelUrl = absoluteChannelUrl(runCatching { item.uploaderUrl }.getOrNull()).takeIf { it.isNotBlank() },
        // The search's 인기/최신 orders read these two; a source that does not say leaves
        // them at zero rather than guessing (v2.7.0).
        views = runCatching { item.viewCount }.getOrDefault(-1L).coerceAtLeast(0L),
        uploadedAt = runCatching {
            item.uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() ?: 0L
        }.getOrDefault(0L)
    )

    /** The extractor's uploader url as a full YouTube channel link (`/channel/UC…` or `/@handle`). */
    fun absoluteChannelUrl(url: String?): String {
        val u = url?.trim().orEmpty()
        if (u.isEmpty()) return ""
        return when {
            u.startsWith("https://") || u.startsWith("http://") -> u
            u.startsWith("/") -> "https://www.youtube.com$u"
            else -> "https://www.youtube.com/$u"
        }
    }

    /**
     * A short is whatever YouTube files under /shorts/, which NewPipe reports, plus the
     * vertical clips a minute or less long whose thumbnail is a short-form still.
     */
    fun isShort(item: StreamInfoItem): Boolean {
        if (item.isShortFormContent) return true
        if (item.duration <= 0 || item.duration > 60) return false
        if (item.url.orEmpty().contains("/shorts/")) return true
        return item.thumbnails?.any { image ->
            val url = image.url.orEmpty()
            url.contains("oar2") || url.contains("oardefault") || url.contains("hq720_2")
        } == true
    }

    fun videoIdOf(url: String): String {
        val patterns = listOf("v=", "youtu.be/", "/shorts/", "/embed/", "/live/")
        for (p in patterns) {
            val i = url.indexOf(p)
            if (i >= 0) {
                val rest = url.substring(i + p.length)
                return rest.takeWhile { it.isLetterOrDigit() || it == '-' || it == '_' }
            }
        }
        return ""
    }

    private fun largest(images: List<Image>?): String? {
        if (images.isNullOrEmpty()) return null
        return InnerTube.normalizeImage(images.maxByOrNull { (it.width * it.height).toLong() }?.url)
    }

    fun formatCount(value: Long): String = when {
        value < 0 -> ""
        value >= 100_000_000 -> String.format("%.1f억", value / 100_000_000.0)
        value >= 10_000 -> {
            val man = value / 10_000.0
            if (man >= 100) String.format("%,.0f만", man) else String.format("%.1f만", man)
        }
        value >= 1_000 -> String.format("%,d", value)
        else -> value.toString()
    }
}
