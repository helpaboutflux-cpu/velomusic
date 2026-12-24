package com.velomusic.app

import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.SearchFill
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.OfficialAudio
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.11: the Korean songs the search left out ("눈", "거리에서") and the listener's rule on
 * what a song result may be:
 *
 *   "라이브 무대나 뮤직 비디오는 안되게 해야될거야 차라리 가사가 있는 유튜브가 나을 수 있어 이런 영상 처럼"
 *   (the screenshot: `릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사`, 알파)
 *
 *   "유튜브 뮤직은 한국에서 아예 안된다니까"
 *
 * The samples in `src/test/resources/v21511_web_samples.json` are the actual `videoRenderer`
 * rows of `www.youtube.com/youtubei/v1/search` (the general WEB client, `hl=ko`, `gl=KR`, no
 * WEB_REMIX) fetched on 2026-12-24 for "눈", "거리에서" and "What Is Love". They pin what the
 * fallback keeps, what it refuses, and which upload wins.
 */
class V21511Test {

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

    private fun sampleNodes(query: String): List<JSONObject> {
        val text = javaClass.classLoader.getResourceAsStream("v21511_web_samples.json")
            ?.bufferedReader()?.use { it.readText() }
            ?: error("v21511_web_samples.json missing")
        val root = JSONObject(text)
        val arr = root.getJSONArray(query)
        val out = ArrayList<JSONObject>()
        for (i in 0 until arr.length()) out.add(arr.getJSONObject(i))
        return out
    }

    /** The real WEB search rows of [query], parsed by the same parser the app uses. */
    private fun webRows(query: String): List<Track> =
        sampleNodes(query).mapNotNull { InnerTube.videoRendererTrack(it) }

    private fun storeRow(id: String, title: String, artist: String, duration: Long) = Track(
        id = id,
        title = title,
        artist = artist,
        durationSec = duration,
        kind = TrackKind.MUSIC,
        match = "$title $artist"
    )

    private fun webRow(id: String, title: String, channel: String, duration: Long) = Track(
        id = id,
        title = title,
        artist = channel,
        durationSec = duration,
        kind = TrackKind.MUSIC,
        sourceChannel = channel
    )

    // ---- 1. baseTitleKey: the song's own name ------------------------------------------

    @Test
    fun baseTitleKeyTakesOutSubtitlesArtistCreditsAndUploadDescriptions() {
        assertEquals("눈", SearchFill.baseTitleKey("눈 (Feat. 이문세) (feat. 이문세)"))
        assertEquals("눈", SearchFill.baseTitleKey("눈 (Prod. by 기리보이)"))
        assertEquals("거리에서", SearchFill.baseTitleKey("거리에서 (feat. ASH ISLAND)"))
        assertEquals("눈", SearchFill.baseTitleKey("릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사"))
        assertEquals("눈", SearchFill.baseTitleKey("Zion.T(자이언티) - 눈 (Feat. 이문세) [가사/Lyrics]"))
        assertEquals("거리에서", SearchFill.baseTitleKey("성시경 - 거리에서 [가사/Lyrics]"))
        assertEquals(
            "거리에서",
            SearchFill.baseTitleKey("김광석 (Kim Kwang Seok) - 거리에서 (On the Street) (Official Audio) (2022 Remastered)")
        )
        assertEquals("what is love", SearchFill.baseTitleKey("TWICE (트와이스) - What is Love? [HAN|ROM|ENG Color Coded Lyrics]"))
        assertEquals("what is love", SearchFill.baseTitleKey("TWICE (트와이스) - What is Love? [가사/Lyrics]"))
        // The blocking tags are refused before this key means anything (test 4 below).
        assertEquals("눈", SearchFill.baseTitleKey("눈 (Inst.)"))
        // "첫 눈" is another song, not "눈".
        assertEquals(0, SearchFill.titleRank("눈", "눈 (Feat. 이문세)"))
        // "눈이" is a different word (related), and "첫 눈" is another song.
        assertEquals(2, SearchFill.titleRank("눈", "눈이 오잖아 (feat. 헤이즈)"))
        assertEquals(2, SearchFill.titleRank("눈", "EXO - 첫 눈"))
        assertTrue(SearchFill.containsHangul("눈"))
        assertFalse(SearchFill.containsHangul("What Is Love"))
    }

    // ---- 2. "눈" — the Korean songs lead, the US store's English rows follow -----------------

    @Test
    fun noseSearchPutsKoreanSongsBeforeTheUsStoresEnglishRows() {
        // iTunes US for "눈" (live probe 2026-12-24): SNOW (Zion.T), Snow (Lil tachi), Winter
        // (SE SO NEON), EYE (DON MALIK), Snow (Instrumental) — English titles only.
        val store = listOf(
            storeRow("itunes:1320693447", "SNOW (feat. Lee Moon Sae)", "Zion.T", 240),
            storeRow("itunes:1638101788", "Snow", "Lil tachi & HOTCHKISS", 206),
            storeRow("itunes:1499306585", "Winter", "SE SO NEON", 232),
            storeRow("itunes:1660170114", "EYE (feat. BIG Naughty & JUSTHIS)", "DON MALIK", 235),
            storeRow("itunes:1681230965", "Snow (Instrumental)", "Kang Hyeonjun & Hotchkiss", 206)
        )
        // The general www.youtube.com WEB answer for "눈", parsed and made into song rows.
        val raw = webRows("눈")
        assertEquals(20, raw.size)
        val rows = InnerTube.songRowsFromWeb("눈", raw, 25)
        assertEquals("11 live/broadcast/MV/news/long/irrelevant rows refused, 9 songs kept", 9, rows.size)

        // The two lyric videos of the songs named 눈: 릴타치·호치키스 (Prod. 기리보이) and
        // 자이언티 눈 (Feat. 이문세).
        assertEquals("u9Hr8g7cKzc", rows[0].id)
        assertEquals("X9UTOEcO-1s", rows[1].id)
        assertTrue(rows[0].title.contains("눈"))
        assertTrue(rows[1].title.contains("눈"))
        // Live stages, broadcast/audition clips, karaoke, the music video and the news clip
        // never enter the catalogue.
        val ids = rows.map { it.id }
        assertFalse("Mnet SMTM11 stage clip", "tC7S9REcDGE" in ids)
        assertFalse("schoolrapper stage clip", "QpP03dxjJTg" in ids)
        assertFalse("Zion.T M/V", "fiGSDywrX1Y" in ids)
        assertFalse("TJ karaoke", "Xrbb07-89mw" in ids)
        assertFalse("Live Clip", "RhV3khg_gYA" in ids)
        assertFalse("KBS news", "dcQKIMXzxfE" in ids)
        assertFalse("EBS documentary (55:52)", "0Gyj5S469ts" in ids)
        // The EXO 첫 눈 lyric video is a different song: kept, but after the store rows.
        assertTrue("EXO 첫 눈 lyric kept as related", "mHe3amVvtVo" in ids)
        assertEquals("mHe3amVvtVo", rows.first { it.id == "mHe3amVvtVo" }.id)

        val merged = SearchFill.mergeCatalogue("눈", store, rows)
        val order = merged.map { it.id }
        // The listener's songs come before EVERY iTunes US row, not behind its fifty rows.
        assertTrue(order.indexOf("u9Hr8g7cKzc") < order.indexOf("itunes:1320693447"))
        assertTrue(order.indexOf("X9UTOEcO-1s") < order.indexOf("itunes:1320693447"))
        assertTrue(order.indexOf("X9UTOEcO-1s") < order.indexOf("itunes:1499306585"))
        assertTrue(order.indexOf("X9UTOEcO-1s") < order.indexOf("itunes:1660170114"))
        // The store's rows are still all there, after them.
        assertTrue(order.indexOf("itunes:1320693447") < order.indexOf("mHe3amVvtVo"))
        assertEquals(store.size + rows.size, merged.size)
    }

    // ---- 3. "거리에서" — official audio, then lyric videos, before the store -----------------

    @Test
    fun geoSearchKeepsSungSiKyungLeellamarzAndKimKwangSeokAtTheTop() {
        val store = listOf(
            storeRow("itunes:1543850904", "거리에서", "Sung Si Kyung", 279),
            storeRow("itunes:1702123117", "On the street (feat. ASH ISLAND)", "Leellamarz", 209),
            storeRow("itunes:1501134457", "거리에서 (2012 Remastered)", "Kim Kwang Seok", 345),
            storeRow("itunes:1638682751", "On the Street", "Zoo", 297)
        )
        val raw = webRows("거리에서")
        val rows = InnerTube.songRowsFromWeb("거리에서", raw, 25)
        // 19 videoRenderer rows: the stages, covers, M/V, karaoke and one long/other row refused.
        assertEquals("10 song rows kept of 19", 10, rows.size)
        val ids = rows.map { it.id }

        // The two official audio uploads lead (released audio first), then the lyric videos.
        assertEquals("oy9BSiKIY4E", rows[0].id) // 김광석 - 거리에서 (Official Audio) (2022 Remastered), 김광석, 5:46
        assertEquals("fuz2F8GGQKI", rows[1].id) // Leellamarz - 거리에서 (feat. ASH ISLAND) [Official Audio], Ambition Musik, 3:30
        val top = rows.take(6).map { it.id }.toSet()
        assertTrue("성시경 lyric (웅키, 4:40) in top", "8WYz-UEcLks" in top)
        assertTrue("릴러말즈 lyric (알파, 3:30) in top", "XEfle_XvYiw" in top)

        // Refused: the 성시경 [M/V], KBS 콘서트7080, 불후의 명곡, 더 시즌즈, covers and karaoke.
        assertFalse("성시경 M/V", "qx4xDFP2WDU" in ids)
        assertFalse("KBS 콘서트7080", "7pz-sl0-OVw" in ids)
        assertFalse("불후의 명곡", "pV9n-8UDmQg" in ids)
        assertFalse("더 시즌즈", "hH2DHxxrfPA" in ids)
        assertFalse("윤가연 COVER", "Deqmx6ndOn4" in ids)
        assertFalse("TJ 노래방", "MKf9CK1Y2-s" in ids)
        assertFalse("SBS 열창", "S_y1kP-Suu4" in ids)

        val merged = SearchFill.mergeCatalogue("거리에서", store, rows)
        val order = merged.map { it.id }
        // 김광석, 성시경, Leellamarz all ahead of the US store's four rows.
        for (wanted in listOf("oy9BSiKIY4E", "fuz2F8GGQKI", "8WYz-UEcLks", "XEfle_XvYiw")) {
            assertTrue("$wanted before store", order.indexOf(wanted) >= 0 && order.indexOf(wanted) < order.indexOf("itunes:1543850904"))
        }
    }

    // ---- 4. (Inst.) / (Live) are never promoted to an exact match ----------------------------

    @Test
    fun instrumentalAndLiveRowsAreNeverPromoted() {
        val store = listOf(storeRow("itunes:1", "눈", "Zion.T", 240))
        val inst = Track(id = "INSTINSTINS", title = "눈 (Inst.)", artist = "Zion.T", kind = TrackKind.MUSIC, durationSec = 240)
        val live = Track(id = "LIVELIVELIV", title = "눈 (Live)", artist = "Zion.T", kind = TrackKind.MUSIC, durationSec = 240)
        val cover = Track(id = "COVERCOVER1", title = "눈 (Cover)", artist = "Zion.T", kind = TrackKind.MUSIC, durationSec = 240)
        val mr = Track(id = "MRMRMRMRMR1", title = "눈 (MR)", artist = "Zion.T", kind = TrackKind.MUSIC, durationSec = 240)
        val merged = SearchFill.mergeCatalogue("눈", store, listOf(inst, live, cover, mr))
        assertEquals(store, merged)
        assertFalse(OfficialAudio.isSearchableSong(inst.title, "", "눈"))
        assertFalse(OfficialAudio.isSearchableSong(live.title, "", "눈"))
        assertFalse(OfficialAudio.isSearchableSong(cover.title, "", "눈"))
        assertFalse(OfficialAudio.isSearchableSong(mr.title, "", "눈"))
        assertFalse(OfficialAudio.isLyricAudioVideo("눈 (Inst.)", "채널", 240, "눈"))
        assertFalse(OfficialAudio.isLyricAudioVideo("눈 (Live) [가사]", "채널", 240, "눈"))
    }

    // ---- 5. the order: released audio > lyric/audio video > M/V & live -----------------------

    @Test
    fun lyricAndAudioVideosPassWhileLiveCoversAndReworksDoNot() {
        val rows = webRows("눈")
        val byId = rows.associateBy { it.id }
        // 2순위 — allowed lyric/audio videos.
        assertTrue(OfficialAudio.isLyricAudioVideo(byId["u9Hr8g7cKzc"]!!.title, "알파", 206, "눈"))
        assertTrue(OfficialAudio.isLyricAudioVideo(byId["X9UTOEcO-1s"]!!.title, "웅키", 241, "눈"))
        // Refused.
        val geo = webRows("거리에서").associateBy { it.id }
        assertFalse(OfficialAudio.isLyricAudioVideo(geo["pV9n-8UDmQg"]!!.title, "KBS 레전드 케이팝", 316, "거리에서")) // 불후의 명곡
        assertFalse(OfficialAudio.isLyricAudioVideo(geo["7pz-sl0-OVw"]!!.title, "KBS KPOP Classic", 277, "거리에서")) // 콘서트7080
        assertFalse(OfficialAudio.isLyricAudioVideo(geo["Deqmx6ndOn4"]!!.title, "GAYEON YOON", 291, "거리에서")) // COVER
        assertFalse(OfficialAudio.isLyricAudioVideo(geo["qx4xDFP2WDU"]!!.title, "소리바다 Soribada", 412, "거리에서")) // M/V
        assertFalse(OfficialAudio.isLyricAudioVideo(geo["MKf9CK1Y2-s"]!!.title, "TJ노래방 공식 유튜브채널", 280, "거리에서")) // 노래방
        // A lyric-tagged broadcast clip is allowed (the listener's screenshot), but the
        // broadcast clip itself (no lyrics tag) is not.
        val school = byId["QpP03dxjJTg"]!!
        assertFalse(OfficialAudio.isLyricAudioVideo(school.title, "Mnet TV", 226, "눈"))
        assertFalse(OfficialAudio.isSearchableSong(school.title, "Mnet TV", "눈"))
        // Length window: a 1-hour loop, a 28-minute compilation and a 0:54 clip are not songs.
        assertFalse(OfficialAudio.isLyricAudioVideo("눈 [가사/Lyrics]", "채널", 3600, "눈"))
        assertFalse(OfficialAudio.isLyricAudioVideo("눈 (가사, 연속재생)", "채널", 1691, "눈"))
        assertFalse(OfficialAudio.isLyricAudioVideo("눈 [가사/Lyrics]", "채널", 54, "눈"))
        // Slowed, sped up, nightcore, remix, instrumental and cover lyric edits are refused.
        for (bad in listOf(
            "눈 (Slowed + Reverb) [Lyrics]", "눈 (Sped Up) 가사", "눈 (Nightcore) Lyrics",
            "눈 (Remix) [가사]", "눈 (Instrumental) Lyrics", "눈 (Cover) [가사]",
            "눈 (반주) 가사", "눈 (8D Audio) Lyrics", "눈 (Bass Boosted) 가사",
            "눈 (Music Video) [Lyrics]", "눈 (뮤직비디오) 가사"
        )) {
            assertFalse(bad, OfficialAudio.isLyricAudioVideo(bad, "채널", 210, "눈"))
        }
    }

    // ---- 6. what the fallback picks for "What Is Love" (WEB only, no WEB_REMIX) ------------

    @Test
    fun whatIsLovePicksTheLyricVideoOverTheJypMusicVideo() {
        val raw = webRows("What Is Love")
        val byId = raw.associateBy { it.id }
        val mv = byId["i0p1bmr0EmE"]!!
        assertEquals("TWICE \"What is Love?\" M/V", mv.title)
        assertEquals(224, mv.durationSec)
        assertTrue(OfficialAudio.isMusicVideoRow(mv, "What is Love?"))

        val song = Track(
            id = "itunes:1555390083",
            title = "What is Love?",
            artist = "TWICE",
            album = "What Is Love? - EP",
            durationSec = 208,
            kind = TrackKind.MUSIC,
            match = "What is Love? TWICE"
        )
        val picked = ITunes.pick(song, raw)
        assertNotNull(picked)
        // The color-coded lyric video (krystalized, 3:29), not the 3:44 JYP M/V.
        assertEquals("ipOih_lghwo", picked!!.id)
        assertTrue(picked.uploadTitle!!.contains("Lyrics"))

        val bySources = OfficialSources.pick(song, raw)
        assertNotNull(bySources)
        assertEquals("ipOih_lghwo", bySources!!.id)

        // The WEB-only song rows: the M/V, the dance clips and live/remix are not there.
        val rows = InnerTube.songRowsFromWeb("What Is Love", raw, 25)
        assertEquals("ipOih_lghwo", rows[0].id)
        val ids = rows.map { it.id }
        assertFalse("JYP M/V", "i0p1bmr0EmE" in ids)
        assertFalse("Dance Video", "WhHEQ-W3x5Y" in ids)
        assertFalse("Dance Practice", "_pcI1dvoL-k" in ids)
        assertFalse("LIVE", "IKaVCpWKLMk" in ids)
        assertFalse("Remix", "z3mzvJiUZao" in ids)
        assertFalse("Dance Compilation", "rFmGxGUaqZc" in ids)
        assertTrue("웅키 lyric kept", "ZBkSqlUz4OM" in ids)
        assertTrue("Haddaway lyric kept (another song of the name)", "G8RY_XOqJf4" in ids)

        // With the released Art Track present (the bonus WEB_REMIX answer), it still wins.
        val artTrack = Track(
            id = "w4nihuYVTW0",
            title = "What is Love?",
            artist = "TWICE",
            durationSec = 209,
            kind = TrackKind.MUSIC,
            videoType = "MUSIC_VIDEO_TYPE_ATV"
        )
        val best = ITunes.pick(song, listOf(mv, byId["ipOih_lghwo"]!!, artTrack))
        assertEquals("w4nihuYVTW0", best!!.id)
        val bestSources = OfficialSources.pick(song, listOf(mv, byId["ipOih_lghwo"]!!, artTrack))
        assertEquals("w4nihuYVTW0", bestSources!!.id)
    }

    // ---- 7. exactness: artist tokens, duration tolerance, wrong artist -----------------------

    @Test
    fun aLyricVideoMustNameTheArtistAndFitTheSongsLength() {
        val twicSong = Track(
            id = "itunes:1555390083", title = "What is Love?", artist = "TWICE",
            durationSec = 208, kind = TrackKind.MUSIC, match = "What is Love? TWICE"
        )
        val raw = webRows("What Is Love").associateBy { it.id }
        val haddawayLyric = raw["G8RY_XOqJf4"]!! // Haddaway - What Is Love (lyrics), Wind Music, 4:38
        val twiceLyric = raw["ipOih_lghwo"]!!
        // Same title, another artist: never TWICE's recording.
        assertNull("Haddaway's lyric video is not TWICE's song", ITunes.pick(twicSong, listOf(haddawayLyric)))
        assertTrue(OfficialAudio.titleNamesArtist("TWICE", twiceLyric.title))
        assertFalse(OfficialAudio.titleNamesArtist("TWICE", haddawayLyric.title))

        // Haddaway's own row (iTunes US 7" Mix, 270s) takes the Haddaway lyric video.
        val haddaway = Track(
            id = "itunes:1731384547", title = "What Is Love (7\" Mix)", artist = "Haddaway",
            durationSec = 270, kind = TrackKind.MUSIC, match = "What Is Love Haddaway"
        )
        val picked = ITunes.pick(haddaway, listOf(twiceLyric, haddawayLyric))
        assertNotNull(picked)
        assertEquals("G8RY_XOqJf4", picked!!.id)

        // The length has to be within 20s of the song's own: a 300s upload of a 208s song is
        // not the studio recording (a long intro, an extended edit).
        val far = twiceLyric.copy(durationSec = 300)
        assertNull(ITunes.pick(twicSong, listOf(far)))
        assertFalse(OfficialAudio.lyricVideoForSong(twicSong, far))
        assertTrue(OfficialAudio.lyricVideoForSong(twicSong, twiceLyric))
        // (Inst.) / (Live) stay out even at the right length.
        val inst = twiceLyric.copy(title = "TWICE (트와이스) - What is Love? (Inst.) [가사/Lyrics]", durationSec = 209)
        val live = twiceLyric.copy(title = "TWICE (트와이스) - What is Love? (Live) [가사/Lyrics]", durationSec = 209)
        assertNull(ITunes.pick(twicSong, listOf(inst)))
        assertNull(ITunes.pick(twicSong, listOf(live)))

        // With no audio and no lyric/audio video at all, the JYP M/V is not settled on as the
        // recording either ("라이브 무대나 뮤직 비디오는 안되게 해야될거야").
        val mvOnly = ITunes.pick(twicSong, listOf(raw["i0p1bmr0EmE"]!!))
        assertNull("the label's M/V is not the recording", mvOnly)
        // The M/V's own score sits below the matching bar (26).
        assertTrue(ITunes.matchScore(twicSong, raw["i0p1bmr0EmE"]!!) < 26)
    }

    // ---- 8. the WEB fallback is wired into the search and stays quick ------------------------

    @Test
    fun theSearchFallsBackToTheGeneralWebClientWithAShortCatalogueWait() {
        val vm = source("MainViewModel.kt")
        val search = vm.substringAfter("private fun scheduleSearch(").substringBefore("private suspend fun youtubeMusicSearch")
        assertTrue(vm.contains("private const val MUSIC_CATALOGUE_FAST_MS = 2_000L"))
        assertTrue(vm.contains("private const val WEB_CATALOGUE_TIMEOUT_MS = 4_000L"))
        assertTrue(vm.contains("private const val WEB_CATALOGUE_LIMIT = 25"))
        // v2.15.12: the YouTube Music catalogue keeps its short 2s wait; the general WEB rows
        // are asked in the same round and serve as the fallback when both stores are empty.
        assertTrue(search.contains("withTimeoutOrNull(MUSIC_CATALOGUE_FAST_MS) { InnerTube.musicSearch(q) }"))
        assertTrue(search.contains("InnerTube.webSearch(q, limit = 30)"))
        assertTrue(search.contains("CatalogueMerge.matchStoreRows(base, pool)"))
        // The general WEB fallback is asked BEFORE the YouTube fallback so a blocked
        // Music host costs at most the short wait.
        assertTrue(search.indexOf("CatalogueMerge.webCatalogue(q, webRows)") <
            search.indexOf("youtubeMusicSearch(q)"))
        assertTrue(search.contains("publishEarly(base)"))
        // The old v2.15.10 paths are kept.
        assertTrue(vm.contains("withTimeout(MUSIC_CATALOGUE_TIMEOUT_MS) { InnerTube.musicSearch(q) }"))
        assertTrue(vm.contains("private const val MUSIC_CATALOGUE_TIMEOUT_MS = 5_000L"))
        assertTrue(vm.contains("private const val MUSIC_CATALOGUE_RETRY_MS = 4_000L"))

        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("suspend fun webSongSearch(query: String, limit: Int = 25): List<Track>"))
        assertTrue(tube.contains("postCancellable(\"www.youtube.com\", \"search\", body, webHeaders, Http.USER_AGENT)"))
        assertTrue(tube.contains("OfficialAudio.orderCandidates(q, web).take(limit)"))
        assertTrue(tube.contains("withTimeoutOrNull(MUSIC_SEARCH_SHORT_MS)"))
        assertTrue(tube.contains("private const val MUSIC_SEARCH_SHORT_MS = 2_500L"))

        val fill = source("data/SearchFill.kt")
        assertTrue(fill.contains("const val MAX_EXACT_HEAD = 20"))
        assertTrue(fill.contains("const val MAX_CATALOGUE_ROWS = 30"))
        assertTrue(fill.contains("fun baseTitleKey(title: String): String"))
        assertTrue(fill.contains("fun rankCatalogue(query: String, rows: List<Track>): List<Track>"))

        val official = source("net/OfficialAudio.kt")
        assertTrue(official.contains("const val LYRIC_DURATION_TOLERANCE_SEC = 20L"))
        assertTrue(official.contains("fun lyricVideoForSong(song: Track, row: Track): Boolean"))
        assertTrue(official.contains("fun titleNamesArtist(artist: String, title: String): Boolean"))
        assertTrue(official.contains("fun orderCandidates(query: String, rows: List<Track>): List<Track>"))
    }
}
