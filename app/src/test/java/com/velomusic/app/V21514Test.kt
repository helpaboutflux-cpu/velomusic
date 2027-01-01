package com.velomusic.app

import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.net.Radio
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.net.YouTubeWatch
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.PlayerState
import com.velomusic.app.player.VideoPictureRule
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.14: 유튜브 탭 전면 개편 — 한국어 제목(hl=ko/gl=KR + Accept-Language), 유튜브 탭
 * 기본 동영상 플레이어, /next 알고리즘 연관 동영상 대기열, 유튜브 채널 페이지(핸들·동영상·
 * 쇼츠 그리드), YouTube 모바일 스타일 동영상 플레이어, 그리고 다음 추천 영상으로 넘어갈 때
 * 화면이 꺼져 썸네일만 보이던 긴급 버그(videoContext 유지 + 영상 아이템 재바인딩)의 회귀 방지.
 */
class V21514Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21514() {
        assertEquals("2.15.31", BuildConfig.VERSION_NAME)
        assertEquals(86, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 86"))
        assertTrue(gradle.contains("versionName = \"2.15.31\""))
        assertTrue(
            File(app, "release-notes-2.15.14.md").isFile ||
                File("release-notes-2.15.14.md").isFile ||
                File("../release-notes-2.15.14.md").isFile ||
                File("../../release-notes-2.15.14.md").isFile
        )
    }

    // ---- 1. Korean titles ---------------------------------------------------------------

    @Test
    fun everyYoutubePathAsksInKorean() {
        val noLanguage = InnerTube.KOREAN_ACCEPT_LANGUAGE
        assertEquals("ko-KR,ko;q=0.9,en-US;q=0.3", noLanguage)

        val tube = source("net/InnerTube.kt")
        assertTrue("WEB/REMIX headers carry the Korean Accept-Language", tube.contains("\"Accept-Language\" to KOREAN_ACCEPT_LANGUAGE"))
        assertTrue("context forces hl=ko", tube.contains("c.put(\"hl\", \"ko\")"))
        assertTrue("context forces gl=KR", tube.contains("c.put(\"gl\", \"KR\")"))
        // Every client profile still declares Korean.
        assertTrue(tube.contains(".put(\"hl\", \"ko\")"))

        val src = source("net/YouTubeSource.kt")
        assertTrue("NewPipe gets ContentCountry KR too", src.contains("NewPipe.init(NpeDownloader(), Localization(\"ko\", \"KR\"), ContentCountry(\"KR\"))"))

        val npe = source("net/NpeDownloader.kt")
        assertTrue("extractor calls send Accept-Language when the extractor omits it", npe.contains("builder.header(\"Accept-Language\", InnerTube.KOREAN_ACCEPT_LANGUAGE)"))

        val http = source("net/Http.kt")
        assertTrue(http.contains("ko-KR,ko;q=0.9,en-US;q=0.3"))
    }

    @Test
    fun koreanWebAnswerReplacesExtractorTitlesById() {
        val rows = listOf(
            Track(id = "abcdefghijk", title = "Through the Night", artist = "1theK (원더케이)", durationSec = 283, kind = TrackKind.VIDEO),
            Track(id = "zzzzzzzzzzz", title = "다른 영상", artist = "어쩌구", kind = TrackKind.VIDEO)
        )
        val web = listOf(
            Track(id = "abcdefghijk", title = "밤편지 (Through the Night) [MV]", artist = "1theK (원더케이)", kind = TrackKind.VIDEO,
                channelUrl = "https://www.youtube.com/@wonderK", views = 120_000_000L)
        )
        val out = YouTubeSource.koreanize(rows, web)
        assertEquals("밤편지 (Through the Night) [MV]", out[0].title)
        assertEquals(283L, out[0].durationSec)
        assertEquals("https://www.youtube.com/@wonderK", out[0].channelUrl)
        assertEquals(120_000_000L, out[0].views)
        assertEquals("다른 영상", out[1].title)
    }

    @Test
    fun videoRendererParsesKoreanCountsDatesAndChannelUrl() {
        val node = JSONObject(
            """
            {"videoId":"abcdefghijk",
             "title":{"runs":[{"text":"아이유(IU) - 밤편지 [가사/Lyrics]"}]},
             "ownerText":{"runs":[{"text":"웅키","navigationEndpoint":{"browseEndpoint":{"browseId":"UC1234567890","canonicalBaseUrl":"/@ungki"}}}]},
             "lengthText":{"simpleText":"4:14"},
             "shortViewCountText":{"simpleText":"조회수 2.3만회"},
             "publishedTimeText":{"simpleText":"3개월 전"},
             "thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg","width":480,"height":360}]}}
            """.trimIndent()
        )
        val t = InnerTube.videoRendererTrack(node)
        assertNotNull(t)
        assertEquals("아이유(IU) - 밤편지 [가사/Lyrics]", t!!.title)
        assertEquals(254L, t.durationSec)
        assertEquals(23_000L, t.views)
        assertEquals("https://www.youtube.com/@ungki", t.channelUrl)
        assertTrue(t.uploadedAt > 0L)

        assertEquals(1_200_000L, InnerTube.parseViewCount("조회수 120만회"))
        assertEquals(1_234_567L, InnerTube.parseViewCount("조회수 1,234,567회"))
        assertEquals(1_200_000L, InnerTube.parseViewCount("1.2M views"))
        val now = 1_800_000_000_000L
        assertEquals(now - 90L * 86_400_000L, InnerTube.parseRelativeTime("3개월 전", now))
        assertEquals(now - 2L * 7L * 86_400_000L, InnerTube.parseRelativeTime("2 weeks ago", now))
        assertEquals(0L, InnerTube.parseRelativeTime("언젠가", now))
    }

    // ---- 2. default video player ---------------------------------------------------------

    @Test
    fun youtubeTabOpensTheVideoPlayerByDefault() {
        val appKt = source("ui/App.kt")
        val playVideos = appKt.substringAfter("fun playVideos(").substringBefore("/**\n     * Plays the day's own mix")
        assertTrue("the video screen opens at the tap", playVideos.contains("videoOpen = true"))
        assertTrue("the pending row is a video row", playVideos.contains("PlaybackManager.showPending(queue, 0, \"YouTube\", video = true"))
        assertTrue("the controller starts on the video item", playVideos.contains("if (hasVideo) 0 else null"))
        val playTracks = appKt.substringAfter("fun playTracks(").substringBefore("fun playVideos(")
        assertFalse("the music tab never forces the video item", playTracks.contains("videoItemIndex = 0"))
        assertTrue("music tab keeps the audio player", playTracks.contains("playerOpen = true"))

        // The YouTube tab, its search results and the channel page all go to playVideos.
        assertTrue(appKt.contains("onPlayVideo = { list, index -> playVideos(list, index) }"))
        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains(".put(\"context\", context(webClient.json))"))
    }

    // ---- 3. /next algorithm related videos ------------------------------------------------

    private fun compact(
        id: String,
        title: String,
        channel: String = "이지금 [IU Official]",
        handle: String = "/@dlwlrma",
        views: String = "조회수 120만회",
        published: String = "3개월 전",
        length: String = "4:12",
        playlistId: String? = null,
        upcoming: Boolean = false,
        badge: String? = null
    ): JSONObject {
        val o = JSONObject()
            .put("videoId", id)
            .put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", title))))
            .put(
                "longBylineText",
                JSONObject().put(
                    "runs",
                    JSONArray().put(
                        JSONObject().put("text", channel).put(
                            "navigationEndpoint",
                            JSONObject().put(
                                "browseEndpoint",
                                JSONObject().put("browseId", "UC3SyT4_WLHzN7JmHQwKQZww").put("canonicalBaseUrl", handle)
                            )
                        )
                    )
                )
            )
            .put("lengthText", JSONObject().put("simpleText", length))
            .put("shortViewCountText", JSONObject().put("simpleText", views))
            .put("publishedTimeText", JSONObject().put("simpleText", published))
            .put(
                "thumbnail",
                JSONObject().put(
                    "thumbnails",
                    JSONArray().put(JSONObject().put("url", "https://i.ytimg.com/vi/$id/hqdefault.jpg").put("width", 480).put("height", 360))
                )
            )
        val watch = JSONObject().put("videoId", id)
        if (playlistId != null) watch.put("playlistId", playlistId)
        o.put("navigationEndpoint", JSONObject().put("watchEndpoint", watch))
        if (upcoming) o.put("upcomingEventData", JSONObject().put("startTime", "1800000000"))
        if (badge != null) {
            o.put(
                "badges",
                JSONArray().put(JSONObject().put("metadataBadgeRenderer", JSONObject().put("label", badge)))
            )
        }
        return o
    }

    private fun nextFixture(): JSONObject {
        val results = JSONArray()
        results.put(JSONObject().put("compactVideoRenderer", compact("curcurcurcu", "지금 재생 중인 영상")))
        results.put(JSONObject().put("compactVideoRenderer", compact("aaaaaaaaaaa", "아이유 - 밤편지 (Live)")))
        results.put(JSONObject().put("compactVideoRenderer", compact("mixmixmixmi", "Mix - 아이유", playlistId = "RDabcdef", length = "1:02:00")))
        results.put(JSONObject().put("compactVideoRenderer", compact("upupupupupu", "공개 예정 프리미어", upcoming = true)))
        results.put(JSONObject().put("compactVideoRenderer", compact("adadadadada", "광고 영상", badge = "광고")))
        results.put(JSONObject().put("compactVideoRenderer", compact("paidpaidpai", "유료 멤버 전용", badge = "멤버 전용")))
        results.put(JSONObject().put("compactVideoRenderer", compact("bbbbbbbbbbb", "두 번째 추천", views = "조회수 3.4만회", published = "2일 전", length = "3:05")))
        results.put(JSONObject().put("compactVideoRenderer", compact("aaaaaaaaaaa", "중복 추천")))
        val secondary = JSONObject().put(
            "secondaryResults",
            JSONObject().put("results", results)
        )
        val primary = JSONObject()
            .put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "아이유(IU) - 밤편지 [가사/Lyrics]"))))
            .put(
                "viewCount",
                JSONObject().put(
                    "videoViewCountRenderer",
                    JSONObject().put("viewCount", JSONObject().put("simpleText", "조회수 1,234만회"))
                )
            )
            .put("dateText", JSONObject().put("simpleText", "2026. 12. 20."))
        val owner = JSONObject()
            .put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "웅키").put(
                "navigationEndpoint",
                JSONObject().put("browseEndpoint", JSONObject().put("canonicalBaseUrl", "/@ungki"))
            ))))
            .put("thumbnail", JSONObject().put("thumbnails", JSONArray().put(JSONObject().put("url", "https://yt3.googleusercontent.com/avatar"))))
            .put("subscriberCountText", JSONObject().put("simpleText", "구독자 10.2만명"))
        val secondaryInfo = JSONObject()
            .put("owner", JSONObject().put("videoOwnerRenderer", owner))
            .put("attributedDescription", JSONObject().put("content", "아이유 밤편지 가사 영상입니다."))
        return JSONObject().put(
            "contents",
            JSONObject().put(
                "twoColumnWatchNextResults",
                JSONObject()
                    .put(
                        "results",
                        JSONObject().put(
                            "results",
                            JSONObject().put(
                                "contents",
                                JSONArray()
                                    .put(JSONObject().put("videoPrimaryInfoRenderer", primary))
                                    .put(JSONObject().put("videoSecondaryInfoRenderer", secondaryInfo))
                            )
                        )
                    )
                    .put("secondaryResults", secondary)
            )
        )
    }

    @Test
    fun nextAnswerYieldsKoreanMetaAndFilteredAlgorithmVideos() {
        val json = nextFixture()
        val meta = InnerTube.parseWatchMeta("curcurcurcu", json)
        assertEquals("아이유(IU) - 밤편지 [가사/Lyrics]", meta.title)
        assertEquals("조회수 1,234만회", meta.viewsText)
        assertEquals("2026. 12. 20.", meta.dateText)
        assertEquals("아이유 밤편지 가사 영상입니다.", meta.description)
        assertEquals("웅키", meta.channelName)
        assertEquals("https://www.youtube.com/@ungki", meta.channelUrl)
        assertEquals("구독자 10.2만명", meta.subscriberText)
        assertNotNull(meta.channelAvatar)

        val ids = meta.related.map { it.id }
        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), ids)
        val first = meta.related[0]
        assertEquals("아이유 - 밤편지 (Live)", first.title)
        assertEquals("이지금 [IU Official]", first.artist)
        assertEquals(TrackKind.VIDEO, first.kind)
        assertEquals(252L, first.durationSec)
        assertEquals(1_200_000L, first.views)
        assertEquals("https://www.youtube.com/@dlwlrma", first.channelUrl)
        assertTrue(first.uploadedAt > 0L)
        assertEquals("두 번째 추천", meta.related[1].title)
        assertEquals(34_000L, meta.related[1].views)
    }

    @Test
    fun relatedVideosPreferNextAndFallBackToTheExtractorShelf() = runBlocking {
        val next = listOf(
            Track(id = "aaaaaaaaaaa", title = "알고리즘 추천", artist = "채널", kind = TrackKind.VIDEO),
            Track(id = "seedseedsee", title = "지금 영상", artist = "채널", kind = TrackKind.VIDEO),
            Track(id = "aaaaaaaaaaa", title = "중복", artist = "채널", kind = TrackKind.VIDEO),
            Track(id = "shortshort1", title = "쇼츠", artist = "채널", kind = TrackKind.SHORT),
            Track(id = "private1111", title = "[Private video]", artist = "채널", kind = TrackKind.VIDEO)
        )
        val fallback = listOf(Track(id = "fffffffffff", title = "폴백 추천", artist = "채널", kind = TrackKind.VIDEO))

        var fallbackCalled = false
        val primary = Radio.relatedVideosFrom(
            videoId = "seedseedsee",
            limit = 10,
            next = { _, _ -> next },
            fallback = { _, _ -> fallbackCalled = true; fallback }
        )
        assertEquals(listOf("aaaaaaaaaaa"), primary.map { it.id })
        assertFalse("the extractor shelf is not asked when /next answered", fallbackCalled)

        val fallbackCalled2 = Radio.relatedVideosFrom(
            videoId = "seedseedsee",
            limit = 10,
            next = { _, _ -> emptyList() },
            fallback = { _, _ -> fallback }
        )
        assertEquals(listOf("fffffffffff"), fallbackCalled2.map { it.id })

        // YouTubeWatch.mergeRelated: the algorithm's rows win, fallback only when empty.
        assertEquals(listOf("aaaaaaaaaaa"), YouTubeWatch.mergeRelated("seedseedsee", next, fallback, 10).map { it.id })
        assertEquals(listOf("fffffffffff"), YouTubeWatch.mergeRelated("seedseedsee", emptyList(), fallback, 10).map { it.id })

        val radio = source("net/Radio.kt")
        assertTrue(radio.contains("InnerTube.nextRelatedVideos(id, n)"))
        assertTrue(radio.contains("YouTubeSource.related(id, n)"))
    }

    @Test
    fun videoQueueRefillUsesOnlyYoutubeRelatedVideos() {
        val pm = source("player/PlaybackManager.kt")
        val refill = pm.substringAfter("private suspend fun refillNow(").substringBefore("private val MIN_REFILL")
        assertTrue("video context decides the refill", refill.contains("val video = st.videoContext"))
        assertTrue("the music favourite pool is empty for a video queue", refill.contains("val familiar = if (video) emptyList() else runCatching {"))
        // The device library and the iTunes chart pools are wrapped in !video.
        assertTrue(refill.contains("if (!video && rows.size < need) {\n            val library"))
        assertTrue(refill.contains("if (!video && rows.size < need) {\n            val chart"))
        assertTrue("a video queue never falls back to music repeats", refill.contains("if (video) {\n            // A video queue ends where YouTube's answer ends"))
        assertTrue("a video queue never starts the music radio", pm.contains("if (st.videoMode || st.videoContext) return"))
    }

    // ---- 4. YouTube channel page -----------------------------------------------------------

    @Test
    fun channelBrowseParsesHandleSubscribersBannerAndDescription() {
        val json = JSONObject(
            """
            {"metadata":{"channelMetadataRenderer":{
                "title":"이지금 [IU Official]",
                "description":"아이유(IU) Official YouTube Channel",
                "vanityChannelUrl":"http://www.youtube.com/@dlwlrma",
                "avatar":{"thumbnails":[{"url":"https://yt3.googleusercontent.com/av=s900","width":900,"height":900}]}}},
             "header":{"pageHeaderRenderer":{"content":{"pageHeaderViewModel":{
                "image":{"decoratedAvatarViewModel":{"avatar":{"avatarViewModel":{"image":{"sources":[{"url":"https://yt3.googleusercontent.com/av=s160","width":160,"height":160}]}}}}},
                "metadata":{"contentMetadataViewModel":{"metadataRows":[
                    {"metadataParts":[{"text":{"content":"@dlwlrma"}}]},
                    {"metadataParts":[{"text":{"content":"구독자 1040만명"}},{"text":{"content":"동영상 616개"}}]}]}},
                "banner":{"imageBannerViewModel":{"image":{"sources":[{"url":"https://yt3.googleusercontent.com/banner=w1060","width":1060,"height":175}]}}}
             }}}}}
            """.trimIndent()
        )
        val header = InnerTube.parseChannelHeader("UC3SyT4_WLHzN7JmHQwKQZww", json)
        assertEquals("이지금 [IU Official]", header.name)
        assertEquals("@dlwlrma", header.handle)
        assertEquals("구독자 1040만명", header.subscriberText)
        assertEquals("아이유(IU) Official YouTube Channel", header.description)
        assertEquals("https://yt3.googleusercontent.com/banner=w1060", header.banner)
        assertEquals("https://yt3.googleusercontent.com/av=s900", header.avatar)
        assertEquals("https://www.youtube.com/@dlwlrma", header.url)
        assertEquals("UC3SyT4_WLHzN7JmHQwKQZww", InnerTube.channelIdOf("https://www.youtube.com/channel/UC3SyT4_WLHzN7JmHQwKQZww"))
        assertNull(InnerTube.channelIdOf("https://www.youtube.com/@dlwlrma"))
    }

    @Test
    fun channelTabLockupAndShortsCarryKoreanMeta() {
        val lockup = JSONObject(
            """
            {"contentId":"bbbbbbbbbbb",
             "metadata":{"lockupMetadataViewModel":{
                "title":{"content":"아이유 - 밤편지 (Live Clip)"},
                "metadata":{"contentMetadataViewModel":{"metadataRows":[
                    {"metadataParts":[{"text":{"content":"조회수 3.4만회"}},{"text":{"content":"2일 전"}}]},
                    {"metadataParts":[{"text":{"content":"이지금 [IU Official]"},"commandRuns":[{"onTap":{"innertubeCommand":{"browseEndpoint":{"browseId":"UC3SyT4_WLHzN7JmHQwKQZww","canonicalBaseUrl":"/@dlwlrma"}}}}]}]}]}}}},
             "contentImage":{"thumbnailViewModel":{
                "image":{"sources":[{"url":"https://i.ytimg.com/vi/bbbbbbbbbbb/hqdefault.jpg","width":480,"height":360}]},
                "overlays":[{"thumbnailBottomOverlayViewModel":{"badges":[{"thumbnailBadgeViewModel":{"text":"5:12"}}]}}]}}}
            """.trimIndent()
        )
        val video = InnerTube.lockupTrack(lockup, "")
        assertNotNull(video)
        assertEquals("아이유 - 밤편지 (Live Clip)", video!!.title)
        assertEquals(312L, video.durationSec)
        assertEquals(34_000L, video.views)
        assertTrue(video.uploadedAt > 0L)
        assertEquals("https://www.youtube.com/@dlwlrma", video.channelUrl)
        assertEquals("이지금 [IU Official]", video.sourceChannel)

        val short = JSONObject(
            """
            {"entityId":"shorts-shelf-item-ccccccccccc",
             "overlayMetadata":{"primaryText":{"content":"쇼츠 제목"}},
             "onTap":{"innertubeCommand":{"reelWatchEndpoint":{"videoId":"ccccccccccc","thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/vi/ccccccccccc/frame0.jpg","width":405,"height":720}]}}}}}
            """.trimIndent()
        )
        val clip = InnerTube.shortsTrack(short, "이지금 [IU Official]")
        assertNotNull(clip)
        assertEquals("ccccccccccc", clip!!.id)
        assertEquals(TrackKind.SHORT, clip.kind)
        assertEquals("쇼츠 제목", clip.title)
    }

    @Test
    fun channelPageShowsHandleVideoRowsAndShortsGrid() {
        val channel = source("ui/ChannelScreen.kt")
        assertTrue(channel.contains("details?.handle"))
        assertTrue(channel.contains("onOpenShorts(shorts, index)"))
        assertTrue("shorts as a 2-column grid", channel.contains("shorts.chunked(2)"))
        assertTrue("16:9 channel video row", channel.contains("fun ChannelVideoRow("))
        assertTrue(channel.contains("aspectRatio(16f / 9f)"))
        assertTrue(channel.contains("조회수 \" + YouTubeSource.formatCount(track.views)"))
        assertTrue(channel.contains("dateOf(track.uploadedAt)"))
        assertTrue(channel.contains("YouTubeSource.channelDetails(url.ifBlank { name })"))

        val src = source("net/YouTubeSource.kt")
        assertTrue(src.contains("handle = header?.handle"))
        assertTrue(src.contains("channelId = channelId.takeIf { it.isNotBlank() }"))

        // Video cards in the YouTube tab and its search go to the channel page.
        assertTrue(source("ui/YouTubeScreen.kt").contains("onChannelClick = {\n                                onOpenChannel(track.channelUrl.orEmpty()"))
        assertTrue(source("ui/SearchScreen.kt").contains("url = track.channelUrl.orEmpty()"))
        val comp = source("ui/Components.kt")
        assertTrue(comp.contains("onChannelClick: (() -> Unit)? = null"))
        val appKt = source("ui/App.kt")
        assertTrue(appKt.contains("onOpenChannel = { url, channelName ->"))
        assertTrue(appKt.contains("detail = Route.YtChannel(url, channelName)"))
    }

    // ---- 5. YouTube-style watch screen -----------------------------------------------------

    @Test
    fun watchScreenLooksLikeYoutube() {
        val v = source("ui/VideoScreen.kt")
        assertTrue(v.contains("val YouTubeRed = Color(0xFFFF0000)"))
        assertTrue(v.contains("aspectRatio(16f / 9f)"))
        assertTrue(v.contains("activeColor = YouTubeRed"))
        assertTrue(v.contains("VeloIcons.Replay10"))
        assertTrue(v.contains("VeloIcons.Forward10"))
        assertTrue(v.contains("VeloIcons.Fullscreen"))
        assertTrue(v.contains("ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE"))
        assertTrue(v.contains("onOpenChannel(channelUrl, channelName)"))
        assertTrue(v.contains("WatchChip(\n                            icon = VeloIcons.Heart"))
        assertTrue(v.contains("WatchChip(VeloIcons.Share, \"공유\""))
        assertTrue(v.contains("WatchChip(VeloIcons.Lyrics, \"오디오로 듣기\""))
        assertTrue(v.contains("WatchChip(VeloIcons.More, \"더보기\""))
        assertTrue(v.contains("\"다음 동영상\""))
        assertTrue(v.contains("fun NextVideoCard("))
        assertTrue(v.contains("YouTubeWatch.load(t.id, 20)"))
        assertTrue(v.contains("PlaybackManager.appendQueue(loaded.related)"))
        assertTrue(v.contains("PlaybackManager.seekTo(queueIndex)"))
        // Bounds: the recommendation list is drawn from the queue snapshot with getOrNull.
        assertTrue(v.contains("val queueSnapshot = state.queue"))
        assertTrue(v.contains("recIndices.getOrNull(position)"))
        assertTrue(source("ui/VeloIcons.kt").contains("val Fullscreen by lazy"))
    }

    // ---- 6. the urgent bug: next recommendation shows only a thumbnail ---------------------

    @Test
    fun videoContextKeepsThePictureAcrossTransitions() {
        // The pure rule: a video queue keeps its picture; a music queue does not.
        assertTrue(VideoPictureRule.showsPicture(videoContext = true, videoMode = true, audioOnly = false, loopFeed = false))
        assertTrue(VideoPictureRule.showsPicture(videoContext = true, videoMode = false, audioOnly = false, loopFeed = false))
        assertFalse(VideoPictureRule.showsPicture(videoContext = false, videoMode = true, audioOnly = false, loopFeed = false))
        assertFalse(VideoPictureRule.showsPicture(videoContext = false, videoMode = false, audioOnly = false, loopFeed = false))
        assertFalse("audio-only in a video queue keeps the picture off", VideoPictureRule.showsPicture(videoContext = true, videoMode = false, audioOnly = true, loopFeed = false))
        assertTrue("Loop always shows its pictures", VideoPictureRule.showsPicture(videoContext = false, videoMode = true, audioOnly = true, loopFeed = true))
        // The manager delegates to the same rule.
        assertTrue(source("player/PlaybackManager.kt").contains("VideoPictureRule.showsPicture(st.videoContext, videoMode = st.videoMode, audioOnly = videoAudioOnly, loopFeed = loopFeed)"))

        val pm = source("player/PlaybackManager.kt")
        // The old unconditional reset on every transition is gone.
        assertFalse(pm.contains("// Video mode applies to the item the user asked for only"))
        assertTrue(pm.contains("if (showsPictureFor(now)) {"))
        assertTrue("the transition re-binds a video item if needed", pm.contains("ensureVideoItem(player, track)"))
        assertTrue(pm.contains("private fun ensureVideoItem(p: Player, track: Track): Boolean"))
        assertTrue(pm.contains("p.replaceMediaItem(index, buildItem(track, video = true))"))
        assertTrue(pm.contains("private fun convertPendingToVideo(c: Player)"))
        assertTrue(pm.contains("if (st.videoContext) !videoAudioOnly else uriVideo"))
        assertTrue(pm.contains("videoContext = st.videoContext || uriVideo"))

        // play()/showPending() classify the queue from the tap.
        assertTrue(pm.contains("videoMode = video,\n            videoContext = video || loopFeed,"))
        assertTrue(pm.contains("videoMode = video,\n            videoContext = video,"))

        // Recommended rows in a video queue are built as video+audio items.
        val append = pm.substringAfter("fun appendQueue(list: List<Track>)").substringBefore("fun playSingle(")
        assertTrue(append.contains("val wantVideo = st.videoMode && !videoAudioOnly && (st.videoContext || st.videoMode)"))
        assertTrue(append.contains("buildItem(it, video = wantVideo && !it.isLocal)"))

        // Tapping a recommendation in the watch screen converts an audio item before seeking.
        val seek = pm.substringAfter("fun seekTo(queueIndex: Int)").substringBefore("fun seekToPosition")
        assertTrue(seek.contains("c.replaceMediaItem(position, buildItem(track, video = true))"))

        // Turning the picture back on converts the waiting rows too.
        val apply = pm.substringAfter("private fun applyVideoMode(").substringBefore("fun replaceTrack(")
        assertTrue(apply.contains("if (on) convertPendingToVideo(c)"))
        assertTrue(pm.contains("if (on) convertPendingToVideo(c)"))

        // "오디오로 듣기" is a preference, not leaving the video context.
        assertTrue(pm.contains("if (st.videoContext) videoAudioOnly = true"))
        assertTrue(pm.contains("if (track.kind != TrackKind.MUSIC) _state.value = st.copy(videoContext = true)"))
    }

    // ---- 7. lyrics typography for readability ---------------------------------------------

    @Test
    fun lyricTypographyIsAiryAndReadable() {
        val player = source("ui/PlayerScreen.kt")
        val spec = player.substringAfter("object LyricsSpec {").substringBefore("object PlayerPill")
        assertTrue(spec.contains("const val LINE_HEIGHT_SP = 38f"))
        assertTrue(spec.contains("const val LETTER_SPACING_SP = 0.3f"))
        assertTrue(spec.contains("const val TRANSLATION_LINE_HEIGHT_SP = 22f"))
        assertTrue(spec.contains("const val TRANSLATION_LETTER_SPACING_SP = 0.2f"))
        val ratio = 38f / 27f
        assertTrue("line height is 1.38~1.45× (was 1.22×)", ratio in 1.38f..1.45f)

        val lyric = player.substringAfter("private fun LyricText(")
            .substringBefore("private fun SyncedLyrics(")
        assertTrue(lyric.contains("fontFamily = com.velomusic.app.ui.theme.VeloFont"))
        // v2.15.18: all lyric lines are bold - the singing line ExtraBold, the rest Bold.
        assertTrue(
            "the active line is ExtraBold, the rest Bold",
            lyric.contains("fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Bold")
        )
        assertFalse("negative tracking on the lyric line is gone", lyric.contains("(-0.85).sp"))
        assertFalse("negative tracking on the translation is gone", lyric.contains("(-0.35).sp"))
        assertTrue(lyric.contains("letterSpacing = LyricsSpec.LETTER_SPACING_SP.sp"))
        assertTrue(lyric.contains("letterSpacing = LyricsSpec.TRANSLATION_LETTER_SPACING_SP.sp"))
        assertTrue(
            "the translation line follows the bold words (SemiBold)",
            lyric.contains("fontWeight = FontWeight.SemiBold,\n                    maxLines = 4")
        )
        // The word-by-word sweep and its timing are untouched (same span builder, same clock).
        assertTrue(player.contains("buildSweep(line, playhead.sweep, Velo.PlayerInk)"))
        assertTrue(player.contains("internal fun buildSweep("))
    }

    // ---- 8. search-result playlists play (Lite v1.1.5 chain) --------------------------------

    @Test
    fun searchPlaylistLoadingUsesWebThenMusicThenExtractor() = runBlocking {
        val id = "PLsearchplaylist123"
        assertEquals("VL$id", InnerTube.playlistBrowseId(id))
        assertEquals("VL$id", InnerTube.playlistBrowseId("VL$id"))
        assertEquals(id, InnerTube.plainPlaylistId(" VL$id "))

        val webTrack = Track(id = "aaaaaaaaaaa", title = "웹 행", artist = "채널", kind = TrackKind.MUSIC)
        val musicTrack = Track(id = "bbbbbbbbbbb", title = "뮤직 행", artist = "채널", kind = TrackKind.MUSIC)
        val extractorTrack = Track(id = "ccccccccccc", title = "추출기 행", artist = "채널", kind = TrackKind.MUSIC)

        // 1) the web page answers -> web rows, nothing else asked.
        var musicCalled = false
        var extractorCalled = false
        val web = InnerTube.playlistTracksFrom(id, 10,
            web = { listOf(webTrack) },
            music = { musicCalled = true; listOf(musicTrack) },
            extractor = { extractorCalled = true; listOf(extractorTrack) })
        assertEquals(listOf("aaaaaaaaaaa"), web.map { it.id })
        assertFalse(musicCalled)
        assertFalse(extractorCalled)

        // 2) a public YouTube Music playlist answers the web page with no rows -> Music rows
        //    ("ILLIT ON AIR"): this is what the search playlist tap was missing.
        val music = InnerTube.playlistTracksFrom("VL$id", 10,
            web = { emptyList() },
            music = { listOf(musicTrack) },
            extractor = { extractorCalled = true; listOf(extractorTrack) })
        assertEquals(listOf("bbbbbbbbbbb"), music.map { it.id })
        assertFalse(extractorCalled)

        // 3) both empty -> the extractor is the last try.
        val last = InnerTube.playlistTracksFrom(id, 10,
            web = { emptyList() },
            music = { emptyList() },
            extractor = { listOf(extractorTrack) })
        assertEquals(listOf("ccccccccccc"), last.map { it.id })

        // The screen always tries InnerTube first (signed out too) and falls back to the extractor.
        val collection = source("ui/CollectionScreen.kt")
        val branch = collection.substringAfter("is Route.YtPlaylist -> {").substringBefore("is Route.YtChannel")
        assertTrue(branch.contains("val browsed = if (id.isNotBlank()) {"))
        assertTrue(branch.contains("runCatching { InnerTube.playlistTracks(id) }.getOrDefault(emptyList())"))
        assertTrue(branch.contains("browsed ?: YouTubeSource.playlist(route.url)"))
        assertFalse("the signed-in-only gate is gone", branch.contains("id.isNotBlank() && YouTubeAuth.isSignedIn()"))
        assertTrue(source("net/InnerTube.kt").contains("parseMusicPlaylistPage(json).forEach"))
    }

    @Test
    fun musicPlaylistPageParsesItsShelfRows() {
        fun runs(text: String) = JSONObject().put("runs", JSONArray().put(JSONObject().put("text", text)))
        fun flex(text: String) = JSONObject().put("musicResponsiveListItemFlexColumnRenderer", JSONObject().put("text", runs(text)))
        val item = JSONObject()
            .put(
                "overlay",
                JSONObject().put(
                    "musicItemThumbnailOverlayRenderer",
                    JSONObject().put(
                        "content",
                        JSONObject().put(
                            "musicPlayButtonRenderer",
                            JSONObject().put(
                                "playNavigationEndpoint",
                                JSONObject().put("watchEndpoint", JSONObject().put("videoId", "ddddddddddd"))
                            )
                        )
                    )
                )
            )
            .put("flexColumns", JSONArray().put(flex("KISS N TELL")).put(flex("aespa")))
            .put(
                "fixedColumns",
                JSONArray().put(
                    JSONObject().put("musicResponsiveListItemFixedColumnRenderer", JSONObject().put("text", runs("2:46")))
                )
            )
        val json = JSONObject().put(
            "contents",
            JSONObject().put(
                "twoColumnBrowseResultsRenderer",
                JSONObject().put(
                    "tabs",
                    JSONArray().put(
                        JSONObject().put(
                            "tabRenderer",
                            JSONObject().put(
                                "content",
                                JSONObject().put(
                                    "sectionListRenderer",
                                    JSONObject().put(
                                        "contents",
                                        JSONArray().put(
                                            JSONObject().put(
                                                "musicPlaylistShelfRenderer",
                                                JSONObject().put(
                                                    "contents",
                                                    JSONArray().put(JSONObject().put("musicResponsiveListItemRenderer", item))
                                                )
                                            )
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            )
        )
        val rows = InnerTube.parseMusicPlaylistPage(json)
        assertEquals(1, rows.size)
        assertEquals("ddddddddddd", rows[0].id)
        assertEquals("KISS N TELL", rows[0].title)
        assertEquals("aespa", rows[0].artist)
        assertEquals(166L, rows[0].durationSec)
    }

    // ---- 9. Japanese-styled uploads do not win a Korean/English song -------------------------

    @Test
    fun kissNTellPrefersTheKoreanOfficialAudioOverTheJapaneseUpload() {
        val song = Track(id = "itunes:6790246893", title = "KISS N TELL", artist = "aespa", durationSec = 166, kind = TrackKind.MUSIC)
        val japaneseMv = Track(
            id = "jpjpjpjpjpj",
            title = "aespa エスパ 'KISS N TELL' MV",
            artist = "SMTOWN",
            sourceChannel = "SMTOWN",
            durationSec = 190,
            kind = TrackKind.VIDEO
        )
        val koreanAudio = Track(
            id = "krkrkrkrkrk",
            title = "aespa 에스파 'KISS N TELL' (Official Audio)",
            artist = "aespa",
            sourceChannel = "aespa - Topic",
            durationSec = 166,
            kind = TrackKind.MUSIC,
            videoType = "MUSIC_VIDEO_TYPE_ATV"
        )
        assertTrue(OfficialAudio.hasKana("aespa エスパ 'KISS N TELL' MV"))
        assertEquals(-70, OfficialAudio.japaneseStylingPenalty(japaneseMv.title, "SMTOWN", song.title, song.artist))
        assertEquals(0, OfficialAudio.japaneseStylingPenalty(koreanAudio.title, "aespa - Topic", song.title, song.artist))
        // A listener who asked for a Japanese song keeps its Japanese upload.
        assertEquals(0, OfficialAudio.japaneseStylingPenalty(japaneseMv.title, "SMTOWN", "エスパの歌", "aespa"))

        val jpScore = ITunes.matchScore(song, japaneseMv)
        val krScore = ITunes.matchScore(song, koreanAudio)
        assertTrue("the Korean official audio outscores the Japanese upload ($krScore vs $jpScore)", krScore > jpScore)
        val picked = ITunes.pick(song, listOf(japaneseMv, koreanAudio))
        assertEquals("krkrkrkrkrk", picked?.id)

        // The search list also puts the Japanese-styled row behind the Korean one.
        val ranked = com.velomusic.app.data.SearchFill.rankCatalogue("Kiss N Tell", listOf(japaneseMv, koreanAudio))
        assertEquals("krkrkrkrkrk", ranked.first().id)
        assertTrue("the official-audio score itself carries the penalty",
            OfficialAudio.score(japaneseMv.title, "SMTOWN", song.title, song.artist) <
                OfficialAudio.score(koreanAudio.title, "aespa - Topic", song.title, song.artist))
    }

    // ---- 10. launcher icon: the v2.15.13 icon is back (v2.15.15) -----------------------------

    @Test
    fun launcherIconIsThePreviousOffWhiteWithPurpleBar() {
        val res = File(app, "src/main/res")
        val bg = File(res, "drawable/ic_launcher_background.xml").readText()
        assertTrue("off-white background", bg.contains("#FDFCF9"))
        val fg = File(res, "drawable/ic_launcher_foreground.xml").readText()
        assertEquals(2, Regex("#22252C").findAll(fg).count())
        assertEquals(1, Regex("#8465EC").findAll(fg).count())
        assertFalse(fg.contains("#0000F6"))
        assertFalse(fg.contains("#FECB02"))
        for (name in listOf("ic_launcher.xml", "ic_launcher_round.xml")) {
            val xml = File(res, "mipmap-anydpi-v26/$name").readText()
            assertTrue("$name uses the vector foreground again", xml.contains("@drawable/ic_launcher_foreground"))
        }
        assertFalse(
            "the glow foreground of v2.15.14 is gone",
            File(res, "drawable-nodpi/ic_launcher_fg_glow.png").isFile
        )
        for (d in listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")) {
            assertTrue(File(res, "mipmap-$d/ic_launcher.png").isFile)
            assertTrue(File(res, "mipmap-$d/ic_launcher_round.png").isFile)
        }
        assertTrue(File(res, "values/colors.xml").readText().contains("#FDFCF9"))
    }

    // ---- small data checks -----------------------------------------------------------------

    @Test
    fun trackKeepsItsChannelUrlThroughStorage() {
        val t = Track(id = "abcdefghijk", title = "제목", artist = "채널", kind = TrackKind.VIDEO,
            channelUrl = "https://www.youtube.com/@dlwlrma")
        val back = Track.fromJson(t.toJson())
        assertEquals("https://www.youtube.com/@dlwlrma", back.channelUrl)
    }
}
