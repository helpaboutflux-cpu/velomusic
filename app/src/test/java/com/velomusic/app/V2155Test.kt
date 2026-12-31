package com.velomusic.app

import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.SettingsStore.ChartSource
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.Charts
import com.velomusic.app.net.Deezer
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.LyricCredits
import com.velomusic.app.net.Lrc
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.player.QueuePolicy
import com.velomusic.app.ui.PlayerPages
import com.velomusic.app.ui.PhoneView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.6: the player's glass controls, the lyrics' own type, the artist page that opens
 * with its songs, the Billboard chart, the Chinese credit labels, the official audio in
 * front of a music video, the tap that starts a song at once, and the scroll that is no
 * longer a tap.
 */
class V2155Test {

    private fun source(name: String): String {
        for (path in listOf(
            "app/src/main/java/com/velomusic/app/$name",
            "src/main/java/com/velomusic/app/$name"
        )) {
            val f = File(path)
            if (f.isFile) return f.readText()
        }
        throw IllegalStateException("missing source $name")
    }

    // ---- 1. the player's controls wear the heart's own glass surface ----------------

    @Test
    fun everyPlayerControlUsesTheGlassSurface() {
        val player = source("ui/PlayerScreen.kt")
        val palette = source("ui/PlayerPalette.kt")
        val theme = source("ui/theme/Theme.kt")
        assertTrue(palette.contains("val PlayerControl: Color"))
        assertTrue(palette.contains("val PlayerPanel: Color"))
        assertTrue(theme.contains("var PlayerControl"))
        assertTrue(theme.contains("var PlayerPanel"))
        // The main play key is the same glass now, not a white disc.
        val transport = player.substringAfter("private fun TransportKey(")
            .substringBefore("private fun PlayerTransport(")
            .let { player.substringAfter("private fun TransportKey(") }
        assertTrue(transport.contains(".background(Velo.PlayerControl)"))
        assertFalse("no solid white play key is left", transport.contains("Color.White"))
        // Every key carries a hairline so it stays a shape on a bright cover too.
        assertTrue(player.contains(".border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.14f), CircleShape)"))
        assertTrue(player.contains("fill = Velo.PlayerControl"))
        // The pill and the lyrics panels are glass, not opaque white.
        assertTrue(player.contains(".background(Velo.PlayerControl)\n            .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.12f), RoundedCornerShape(24.dp))"))
        assertTrue(player.contains("background(Velo.PlayerPanel)"))
    }

    // ---- 2. the lyrics' type: Pretendard, tighter gap, Bold -------------------------

    @Test
    fun theLyricsTypeIsTighterAndBold() {
        val player = source("ui/PlayerScreen.kt")
        val spec = player.substringAfter("object LyricsSpec {").substringBefore("object PlayerPill")
        // v2.15.14 가사 가독성: 33sp → 38sp (1.41×), positive tracking 0.3sp, SemiBold active.
        assertTrue(spec.contains("const val LINE_HEIGHT_SP = 38f"))
        assertTrue(spec.contains("const val LETTER_SPACING_SP = 0.3f"))
        val lyric = player.substringAfter("private fun LyricText(")
            .substringBefore("private fun SyncedLyrics(")
        assertTrue(lyric.contains("letterSpacing = LyricsSpec.LETTER_SPACING_SP.sp"))
        // v2.15.18: all lyric lines are bold - the singing line ExtraBold, the rest Bold.
        assertTrue(lyric.contains("fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Bold"))
        assertTrue(lyric.contains("fontWeight = FontWeight.SemiBold,\n                    maxLines = 4"))
        assertFalse("no negative tracking on lyrics any more", lyric.contains("(-0.85).sp"))
        assertTrue(lyric.contains("letterSpacing = LyricsSpec.TRANSLATION_LETTER_SPACING_SP.sp"))
    }

    // ---- 3. the Chinese credit labels of Kugou / QQ / NetEase ----------------------

    @Test
    fun theChineseCreditLabelsReadInKorean() {
        assertEquals("작사: 정중식", LyricCredits.ko("词 : 정중식"))
        assertEquals("작곡: 정중식", LyricCredits.ko("曲 : 정중식"))
        assertEquals("편곡: 우주비", LyricCredits.ko("编曲 : 우주비"))
        assertEquals("작사: 홍길동", LyricCredits.ko("作詞：홍길동"))
        assertEquals("믹싱: 김", LyricCredits.ko("混音 : 김"))
        assertEquals("마스터링: 박", LyricCredits.ko("母带 : 박"))
        assertEquals("작사 / 작곡: 정중식", LyricCredits.ko("词 / 曲 : 정중식"))
        // Lyrics themselves - Chinese, Japanese or Korean - are untouched.
        assertEquals("我爱你 永远", LyricCredits.ko("我爱你 永远"))
        assertEquals("君の名は", LyricCredits.ko("君の名は"))
        assertEquals("사랑해", LyricCredits.ko("사랑해"))
        // A colon inside a sung line is not a credit label.
        assertEquals("그대: 내 마음", LyricCredits.ko("그대: 내 마음"))
        // The LRC parser applies it to the line body.
        val lines = Lrc.parse("[00:01.00]词 : 정중식\n[00:03.00]사랑해")
        assertEquals("작사: 정중식", lines.first().text)
        assertEquals("사랑해", lines[1].text)
    }

    // ---- 4. the artist page's songs come first, from YouTube Music ------------------

    @Test
    fun theArtistBrowseAnswerGivesSongsAlbumsRelatedAndPlaylists() {
        val runs: (String) -> JSONObject = { text ->
            JSONObject().put("runs", JSONArray().put(JSONObject().put("text", text)))
        }
        val song = JSONObject().put(
            "overlay", JSONObject().put(
                "musicItemThumbnailOverlayRenderer", JSONObject().put(
                    "content", JSONObject().put(
                        "musicPlayButtonRenderer", JSONObject().put(
                            "playNavigationEndpoint", JSONObject().put(
                                "watchEndpoint", JSONObject().put("videoId", "UNOtbkQxECI")
                                    .put(
                                        "watchEndpointMusicSupportedConfigs",
                                        JSONObject().put(
                                            "watchEndpointMusicConfig",
                                            JSONObject().put("musicVideoType", "MUSIC_VIDEO_TYPE_ATV")
                                        )
                                    )
                            )
                        )
                    )
                )
            )
        ).put("flexColumns", JSONArray().apply {
            put(JSONObject().put("musicResponsiveListItemFlexColumnRenderer", JSONObject().put("text", runs("Mood"))))
            put(JSONObject().put("musicResponsiveListItemFlexColumnRenderer", JSONObject().put("text", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "24kGoldn"))))))
            put(JSONObject().put("musicResponsiveListItemFlexColumnRenderer", JSONObject().put("text", runs("11억회 재생"))))
            put(JSONObject().put("musicResponsiveListItemFlexColumnRenderer", JSONObject().put("text", runs("El Dorado"))))
        })
        val twoRow: (String, String, String, String) -> JSONObject = { title, sub, browseId, pageType ->
            JSONObject()
                .put("title", runs(title))
                .put("subtitle", runs(sub))
                .put("navigationEndpoint", JSONObject().put("browseEndpoint", JSONObject().put("browseId", browseId)
                    .put(
                        "browseEndpointContextSupportedConfigs",
                        JSONObject().put(
                            "browseEndpointContextMusicConfig",
                            JSONObject().put("pageType", pageType)
                        )
                    )))
        }
        val carousel: (String, List<JSONObject>) -> JSONObject = { title, items ->
            JSONObject()
                .put("header", JSONObject().put("musicCarouselShelfBasicHeaderRenderer", JSONObject().put("title", runs(title))))
                .put("contents", JSONArray(items.map { JSONObject().put("musicTwoRowItemRenderer", it) }))
        }
        val root = JSONObject()
            .put("header", JSONObject().put("musicImmersiveHeaderRenderer", JSONObject().put("title", runs("24k골든"))))
            .put(
                "shelf", JSONObject().put(
                    "musicShelfRenderer", JSONObject()
                        .put("contents", JSONArray().put(JSONObject().put("musicResponsiveListItemRenderer", song)))
                        .put("bottomEndpoint", JSONObject().put("browseEndpoint", JSONObject().put("browseId", "VLOLAK5uy_all")))
                )
            )
            .put(
                "car", JSONObject().put(
                    "musicCarouselShelfRenderer", JSONArray().apply {
                        put(carousel("앨범", listOf(twoRow("El Dorado", "2020", "MPREb_1", "MUSIC_PAGE_TYPE_ALBUM"))))
                        put(
                            carousel(
                                "24k골든의 재생목록",
                                listOf(twoRow("Best of 24kGoldn", "재생목록 • 24kGoldn • 조회수 6.6만회", "VLPLCF6a", "MUSIC_PAGE_TYPE_PLAYLIST"))
                            )
                        )
                        put(
                            carousel(
                                "팬이 좋아할 만한 다른 아티스트",
                                listOf(twoRow("StaySolidRocky", "월간 시청자 405만명", "UCmjxKTi56pedvfUb5Zp4yNQ", "MUSIC_PAGE_TYPE_ARTIST"))
                            )
                        )
                    }
                )
            )
        // Re-shape to the real nesting: parseArtist walks the contents for carousels and the
        // first shelf anywhere. Put each piece where the real answer keeps it.
        val real = JSONObject()
            .put("header", root.getJSONObject("header"))
            .put("contents", JSONObject().put("shelf", root.getJSONObject("shelf")))
        val carList = root.getJSONObject("car").getJSONArray("musicCarouselShelfRenderer")
        val twoLevel = JSONObject().put("twoLevel", JSONObject().put("items", JSONArray().apply {
            for (i in 0 until carList.length()) put(JSONObject().put("musicCarouselShelfRenderer", carList.getJSONObject(i)))
        }))
        real.put("contents", JSONObject().put("shelf", root.getJSONObject("shelf")).put("section", twoLevel))
        val music = InnerTube.parseArtist(real)
        assertEquals("24k골든", music.name)
        assertEquals("VLOLAK5uy_all", music.allSongsId)
        assertEquals(1, music.songs.size)
        assertEquals("UNOtbkQxECI", music.songs[0].id)
        assertEquals("El Dorado", music.songs[0].album)
        assertEquals("MUSIC_VIDEO_TYPE_ATV", music.songs[0].videoType)
        assertEquals("MPREb_1", music.albums.first().id)
        assertEquals(1, music.related.size)
        assertEquals("StaySolidRocky", music.related[0].name)
        assertEquals("UCmjxKTi56pedvfUb5Zp4yNQ", music.related[0].channelId)
        assertEquals(1, music.playlists.size)
        assertEquals("https://music.youtube.com/playlist?list=PLCF6a", music.playlists[0].url)
        assertEquals("24kGoldn", music.playlists[0].uploader)
    }

    @Test
    fun theArtistPageLoadsFromYouTubeMusicFirstAndCancelsTheOldLookup() {
        val vm = source("MainViewModel.kt")
        val load = vm.substringAfter("fun loadArtist(name: String, force: Boolean = false)")
            .substringBefore("fun openArtist(name: String)")
        assertTrue(load.contains("InnerTube.artistChannelId(key)"))
        assertTrue(load.contains("InnerTube.musicArtist(channelId)"))
        assertTrue(load.contains("InnerTube.musicBrowse(allId).tracks"))
        assertTrue("a new artist cancels the old lookup", vm.contains("artistJob?.cancel()\n        artistLoadingKey = key"))
        assertTrue("the first page is shown before the store answers", load.indexOf("if (ytm != null)") < load.indexOf("ITunes.artistSongs"))
        assertTrue(load.contains("related = related"))
        assertTrue(load.contains("playlists = playlists"))
        val screen = source("ui/ArtistScreen.kt")
        assertTrue(screen.contains("related = page?.related.orEmpty()"))
        assertTrue(screen.contains("(page?.playlists.orEmpty() + publicWith).distinctBy { it.url }"))
        assertTrue(screen.contains("다른 사람이 만든 재생목록"))
        assertTrue(screen.contains("vm.loadArtistPlaylists"))
    }

    // ---- 5. the Billboard HOT 100 ----------------------------------------------------

    @Test
    fun theBillboardFeedIsReadRankForRank() {
        val feed = """
            {"date":"2026-12-19","data":[
              {"song":"All I Want For Christmas Is You","artist":"Mariah Carey","this_week":1,"last_week":1,"peak_position":1,"weeks_on_chart":85},
              {"song":"Last Christmas","artist":"Wham!","this_week":2,"last_week":3,"peak_position":2,"weeks_on_chart":59}
            ]}
        """.trimIndent()
        val rows = Charts.parseBillboardFeed(feed)
        assertEquals(2, rows.size)
        assertEquals("All I Want For Christmas Is You", rows[0].title)
        assertEquals("Mariah Carey", rows[0].artist)
        assertEquals("billboard:1", rows[0].id)
        assertEquals("All I Want For Christmas Is You Mariah Carey", rows[0].match)
        assertEquals(TrackKind.MUSIC, rows[0].kind)
        assertTrue(ChartSource.entries.contains(ChartSource.Billboard))
        assertTrue(source("net/Charts.kt").contains("raw.githubusercontent.com/mhollingshead/billboard-hot-100/main/recent.json"))
    }

    @Test
    fun theBillboardPageIsTheFallbackAndDropsItsHeaderRow() {
        val html = """
            <li class="a-chart-result-item-container"><h3 id="title-of-a-story">Gains in Weekly Performance</h3><span class="c-label">1</span></li>
            <li class="a-chart-result-item-container"><h3 id="title-of-a-story">All I Want For Christmas Is You</h3><span class="c-label x">Mariah Carey</span></li>
            <li class="a-chart-result-item-container"><h3 id="title-of-a-story">Last Christmas</h3><span class="c-label">Wham!</span></li>
        """.trimIndent()
        val rows = Charts.parseBillboardHtml(html)
        assertEquals(2, rows.size)
        assertEquals("All I Want For Christmas Is You", rows[0].title)
        assertEquals("Mariah Carey", rows[0].artist)
        assertEquals("Last Christmas", rows[1].title)
    }

    // ---- 6. a music video never beats the official audio -----------------------------

    @Test
    fun theMusicVideoIsNeverChosenOverTheOfficialAudio() {
        assertTrue(OfficialAudio.isMusicVideo("Mood (Official Video)"))
        assertTrue(OfficialAudio.isMusicVideo("Mood M/V"))
        assertTrue(OfficialAudio.isMusicVideo("Mood MV"))
        assertTrue(OfficialAudio.isMusicVideo("Mood 뮤직비디오"))
        assertFalse(OfficialAudio.isMusicVideo("Mood (Official Audio)"))
        // A song whose own name carries the letters is protected.
        assertFalse(OfficialAudio.isMusicVideo("MV", "MV"))
        val song = Track(id = "itunes:1", title = "Mood", artist = "24kGoldn", durationSec = 141, kind = TrackKind.MUSIC)
        val audio = Track(id = "UNOtbkQxECI", title = "Mood", artist = "24kGoldn", durationSec = 141, kind = TrackKind.MUSIC, videoType = "MUSIC_VIDEO_TYPE_ATV")
        val video = Track(id = "AAAAAAAAAAA", title = "Mood (Official Video)", artist = "24kGoldn", sourceChannel = "24kGoldnVEVO", durationSec = 141, kind = TrackKind.MUSIC)
        assertEquals(0, OfficialAudio.sourceTier("Mood", ""))
        assertEquals(0, OfficialAudio.sourceTier("Mood (Official Audio)", "24kGoldn - Topic", "24kGoldn"))
        assertEquals(1, OfficialAudio.sourceTier("Mood (Official Video)", "24kGoldnVEVO", "24kGoldn"))
        assertEquals(1, OfficialAudio.sourceTier("Mood", "24kGoldnVEVO", "24kGoldn"))
        val picked = OfficialSources.pick(song, listOf(video, audio))
        assertNotNull(picked)
        assertEquals("UNOtbkQxECI", picked!!.id)
        val byStore = com.velomusic.app.net.ITunes.pick(song, listOf(video, audio))
        assertNotNull(byStore)
        assertEquals("UNOtbkQxECI", byStore!!.id)
        // With no audio upload at all, the official video is still the song.
        val onlyVideo = OfficialSources.pick(song, listOf(video))
        assertNotNull(onlyVideo)
        assertEquals("AAAAAAAAAAA", onlyVideo!!.id)
    }

    @Test
    fun theSongSearchPutsAudioTracksBeforeMusicVideos() {
        val inner = source("net/InnerTube.kt")
        val search = inner.substringAfter("suspend fun musicSearch(").substringBefore("suspend fun officialSongSearch(")
        // v2.15.9 (from Lite v1.1.4): the catalogue's own video type ranks the rows - the
        // official Art Track first, the music video last, never ahead of the audio.
        assertTrue(search.contains("rows.sortedBy { musicVideoRank(it.videoType) }"))
        assertTrue(search.contains("musicVideoRank(it.videoType) < 2"))
        assertTrue(inner.contains("MUSIC_VIDEO_TYPE_OMV"))
        assertTrue(inner.contains("fun musicVideoRank(videoType: String?): Int"))
        assertEquals(0, InnerTube.musicVideoRank("MUSIC_VIDEO_TYPE_ATV"))
        assertEquals(0, InnerTube.musicVideoRank("MUSIC_AUDIO"))
        assertEquals(2, InnerTube.musicVideoRank("MUSIC_VIDEO_TYPE_OMV"))
        assertEquals(1, InnerTube.musicVideoRank(null))
        assertTrue(inner.contains("watchEndpointMusicConfig"))
    }

    // ---- 7. a tap plays at once, and a scroll is not a tap ---------------------------

    @Test
    fun aTappedSongStartsAtOnce() {
        val app = source("ui/App.kt")
        val play = app.substringAfter("fun playTracks(").substringBefore("fun playVideos(")
        assertTrue(play.contains("alreadyPlayable"))
        assertTrue(play.contains("ytmCatalogue"))
        assertTrue(play.contains("!(alreadyPlayable && ytmCatalogue)"))
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("ITunes.koreanForQuick(track)"))
        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("fun koreanForQuick("))
        assertTrue(itunes.contains("fun searchQuick("))
        val manager = source("player/PlaybackManager.kt")
        assertTrue(manager.contains("pendingAutoPlay"))
    }

    @Test
    fun aScrollIsNeverReadAsATap() {
        val motion = source("ui/Motion.kt")
        assertTrue(motion.contains("fun Modifier.tapOrLongPress("))
        assertTrue(motion.contains("this.combinedClickable(onClick = onClick, onLongClick = onLongClick)"))
        for (file in listOf(
            "ui/ArtistScreen.kt", "ui/Magazine.kt", "ui/MusicHomeScreen.kt",
            "ui/MeArtistSections.kt", "ui/PlayerScreen.kt"
        )) {
            val text = source(file)
            assertFalse("$file has no bare detectTapGestures call left", text.contains("detectTapGestures(\n"))
        }
        val player = source("ui/PlayerScreen.kt")
        assertTrue(player.contains(".tapOrLongPress(\n                            onClick = { PlaybackManager.seekTo(rowIndex) },"))
    }

    // ---- 8. the player's pages: the cover lifts for every page -----------------------

    @Test
    fun theCoverLiftsForWhicheverPageOpensOffThePlayer() {
        val player = source("ui/PlayerScreen.kt")
        val block = player.substringAfter("var previousView by remember { mutableStateOf(view) }")
            .substringBefore("// Quiet words")
        assertTrue(block.contains("val from = previousView"))
        assertTrue(block.contains("if (from == PhoneView.Player && header.value > 0.001f)"))
        assertTrue(block.contains("header.snapTo(0f)"))
        assertTrue(block.contains("header.animateTo(1f, PageMotion.openSpec(flowSpeed))"))
        // The order the listener made is still the order the step walks.
        val order = listOf(PhoneView.Player, PhoneView.Queue, PhoneView.Lyrics, PhoneView.Artist, PhoneView.Info)
        PlayerPages.current = order
        try {
            assertEquals(PhoneView.Queue, PlayerPages.next(PhoneView.Player))
            assertEquals(PhoneView.Info, PlayerPages.previous(PhoneView.Player))
        } finally {
            PlayerPages.current = PlayerPages.defaultOrder
        }
    }

    // ---- 9. the queue's drag moves the row by whole slots -----------------------------

    @Test
    fun theQueueDragRewritesTheOrderByWholeSlots() {
        assertEquals(0, QueuePolicy.targetSlot(0, 10f, 72f, 5))
        assertEquals(1, QueuePolicy.targetSlot(0, 72f, 72f, 5))
        assertEquals(2, QueuePolicy.targetSlot(0, 150f, 72f, 5))
        assertEquals(4, QueuePolicy.targetSlot(0, 999f, 72f, 5))
        assertEquals(listOf("a", "d", "b", "c"), QueuePolicy.reordered(listOf("a", "b", "c", "d"), 3, 1))
        assertEquals(listOf("b", "a", "c"), QueuePolicy.reordered(listOf("a", "b", "c"), 0, 1))
    }

    // ---- 10. the remembered answer keeps the upload's own credit ----------------------

    @Test
    fun aRememberedAnswerFromBeforeTheCreditRuleIsDropped() {
        val old = JSONObject().put("id", "AAAAAAAAAAA").put("title", "Home Sweet Home")
            .put("artist", "빌런의 앨범").put("duration", 179)
        assertNull(OfficialSources.Entry.fromJson(old))
        val fresh = JSONObject().put("id", "AAAAAAAAAAA").put("title", "Home Sweet Home")
            .put("artist", "빌런의 앨범").put("duration", 179).put("credited", true)
        assertNotNull(OfficialSources.Entry.fromJson(fresh))
        val t = Track(
            id = "QOyq8u5FxH0", title = "Home Sweet Home", artist = "빌런의 앨범",
            kind = TrackKind.MUSIC, uploadArtist = "G-DRAGON", videoType = "MUSIC_VIDEO_TYPE_ATV"
        )
        val back = Track.fromJson(JSONObject(t.toJson().toString()))
        assertEquals("G-DRAGON", back.uploadArtist)
        assertEquals("MUSIC_VIDEO_TYPE_ATV", back.videoType)
    }

    // ---- 11. the search keeps to official catalogues before general YouTube ----------

    @Test
    fun theSearchRetriesBeforeFallingBackToVideoUploads() {
        val vm = source("MainViewModel.kt")
        val schedule = vm.substringAfter("private fun scheduleSearch(")
            .substringBefore("private suspend fun youtubeMusicSearch")
        // v2.15.12: the official store leads; the WEB rows only complete its ids in memory,
        // and Deezer is the second store before the YouTube fallback.
        assertTrue(schedule.contains("com.velomusic.app.data.CatalogueMerge.matchStoreRows(fromStore, webRows)"))
        assertTrue(schedule.contains("com.velomusic.app.net.Deezer.search(q, 25)"))
        assertTrue(
            "the general WEB rows are the fallback when both stores are empty",
            schedule.contains("com.velomusic.app.data.CatalogueMerge.webCatalogue(q, webRows)")
        )
        assertTrue(vm.contains("private const val MUSIC_CATALOGUE_RETRY_MS = 4_000L"))
        val rows = Deezer.parse(
            """{"data":[{"id":42,"title":"LEMONADE","duration":187,"artist":{"name":"aespa"},"album":{"title":"LEMONADE","cover":"https://x/c.jpg"}}]}"""
        )
        assertEquals(1, rows.size)
        assertEquals("LEMONADE", rows[0].title)
        assertEquals("aespa", rows[0].artist)
        assertEquals("deezer:42", rows[0].id)
        assertEquals(187L, rows[0].durationSec)
    }

    // ---- 12. the 나 tab's own gear is back, and the LK session survives an update -----

    @Test
    fun theNaTabsGearIsTheOriginalOne() {
        val me = source("ui/MeScreen.kt")
        assertTrue(me.contains("HeaderCircleButton(VeloIcons.Settings, \"설정\", onOpenSettings, classicGlyph = true)"))
        val mag = source("ui/Magazine.kt")
        assertTrue(mag.contains("classicGlyph: Boolean = false"))
        assertTrue(mag.contains("if (classicGlyph) {"))
    }

    @Test
    fun theLkSessionIsNotDeletedOnAFailedRefresh() {
        val auth = source("data/LkAuth.kt")
        assertTrue(auth.contains("private sealed class Refresh"))
        assertTrue(auth.contains("object Unavailable : Refresh()"))
        val token = auth.substringAfter("suspend fun token(): String?")
            .substringBefore("private fun refreshSession(")
        assertTrue(token.contains("Refresh.Rejected -> {\n                    store(null)"))
        assertTrue(token.contains("Refresh.Unavailable -> null"))
        val refresh = auth.substringAfter("private fun refreshSession(")
        assertTrue(refresh.contains("if (it.code == 429 || it.code >= 500) return Refresh.Unavailable"))
        assertTrue(auth.contains("if (it.code == 400 || it.code == 401 || it.code == 403) return Refresh.Rejected"))
    }

    // ---- 13. the release is v2.15.6 (60) ---------------------------------------------

    @Test
    fun theReleaseCarriesV2_15_5WithVersionCode60() {
        val text = File("app/build.gradle.kts").takeIf { it.isFile }?.readText()
            ?: File("build.gradle.kts").readText()
        assertTrue(text.contains("versionCode = 80"))
        assertTrue(text.contains("versionName = \"2.15.25\""))
    }
}
