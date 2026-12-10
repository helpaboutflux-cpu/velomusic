package com.velomusic.app

import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.ListenSource
import com.velomusic.app.data.Monthly
import com.velomusic.app.data.OfficialMusic
import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.SearchFill
import com.velomusic.app.data.SearchArrangement
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.Format
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.net.PlayerData
import com.velomusic.app.player.EndlessQueue
import com.velomusic.app.player.QueuePlan
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.TrackGap
import com.velomusic.app.ui.WaterFlow
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v2.10.0: one song, one answer, one way back.
 *
 * The listener's report of 2026-12-10 named the same few things the app had been getting
 * wrong for weeks:
 *  - "monster 검색하면 eldon Monster가 안 나와, eldon으로 쳐야 나와"
 *  - "그 곡 누르면 다른 노래가 나와"
 *  - "검색에서 곡 틀고 다시 와서 다른 곡 누르면 이전 곡이 계속 나와"
 *  - "영어 제목이랑 한국어 제목이 따로 놀아서 같은 곡이 두 개야"
 *  - "Loop 누르면 유튜브 플레이어로 튀고 영상도 댓글도 안 나와"
 *  - "백그라운드에서 다음 곡 넘어갈 때 1초 나오다 1초 끊겨"
 *  - "접을 때 미니플레이어 뒤 블러가 끊겨"
 *  - "통계 좋아하는 항목에 유튜브 일반 영상도 들어가"
 *
 * Each rule that can be decided without a phone is pinned here; what only a device can
 * show is named in the release notes instead.
 */
@RunWith(RobolectricTestRunner::class)
class V2100Test {

    private fun video(id: String, title: String, channel: String, kind: TrackKind = TrackKind.MUSIC) =
        Track(
            id = id,
            title = title,
            artist = channel,
            sourceChannel = channel,
            durationSec = 203,
            kind = kind
        )

    private fun store(id: String, title: String, artist: String, durationSec: Long = 203) = Track(
        id = "itunes:$id",
        title = title,
        artist = artist,
        durationSec = durationSec,
        match = "$title $artist"
    )

    private val eldonMonster = video("ELDONMONSTE", "Monster", "eldon - Topic")
    private val gagaMonster = video("GAGAMONSTER", "Monster", "Lady Gaga - Topic")
    private val monsterRow = store("1446237322", "Monster", "eldon")

    @After
    fun tearDown() {
        SongIdentity.clearLearnedForTest()
        OfficialSources.clearForTest()
        ITunes.clearArtistPairsForTest()
        StreamResolver.VideoQuality.current = StreamResolver.VideoQuality.Auto
        StreamResolver.VideoQuality.onWifi = true
    }

    // ------------------------------------------------------------------
    // 1. Search: the song named by the one word typed is in the answer
    // ------------------------------------------------------------------

    @Test
    fun `the words typed plus an artist of the library is the request that finds the song`() {
        val library = listOf(store("1", "Monster", "eldon"))
        assertEquals(listOf("Monster eldon"), SearchFill.tastePhrases("monster", library))
        // A row whose title is not what was typed asks for nothing.
        assertTrue(SearchFill.tastePhrases("christmas", library).isEmpty())
    }

    @Test
    fun `the exact title row the store left out is added once`() {
        val storeRows = listOf(store("2", "Monster", "Lady Gaga"), store("3", "Monster", "Shawn Mendes"))
        val extra = listOf(eldonMonster, gagaMonster, video("ELDONOTHER", "Monster (Live)", "eldon - Topic"))
        val filled = SearchFill.exactTitle("monster", storeRows, extra)
        // eldon's Monster is new; Lady Gaga's is already there under the store's spelling, and
        // a live version is not the words typed.
        assertEquals(listOf("ELDONMONSTE"), filled.map { it.id })
    }

    @Test
    fun `an artist the listener plays comes first among the rows of the words typed`() {
        val rows = listOf(
            store("2", "Monster", "Lady Gaga"),
            eldonMonster,
            store("3", "Monster", "Shawn Mendes")
        )
        val taste = SearchFill.tasteKeys(emptyList(), listOf(store("1", "Monster", "eldon")))
        val ordered = SearchFill.promote(rows, "monster", taste)
        assertEquals("ELDONMONSTE", ordered.first().id)
        assertEquals(3, ordered.size)
    }

    @Test
    fun `a search is answered once per song, whatever language the titles are in`() {
        SongIdentity.learnTitles("How to be mine", "내꺼 하는 법", "Ayatsuno Yuni", "아야츠노 유니")
        val english = store("10", "How to be mine", "Ayatsuno Yuni")
        val korean = store("11", "내꺼 하는 법", "아야츠노 유니")
        val rows = SongIdentity.distinct(listOf(english, korean))
        assertEquals(1, rows.size)
        assertEquals(english, rows.first())
    }

    // ------------------------------------------------------------------
    // 2. The right song: a title is not an identity
    // ------------------------------------------------------------------

    @Test
    fun `another artist's upload of the same title is not this song`() {
        assertTrue(OfficialAudio.contradictedBy(monsterRow, gagaMonster))
        assertFalse(OfficialAudio.contradictedBy(monsterRow, eldonMonster))
        // A label's channel does not name the singer, so it can be the song.
        assertFalse(OfficialAudio.contradictedBy(monsterRow, video("LABELCHANNE", "eldon - Monster", "1theK")))
        // Two scripts for one person are a translation, not a stranger.
        assertFalse(OfficialAudio.contradicts("아야츠노 유니", "Ayatsuno Yuni"))
        // An artist's channel decoration is not another artist.
        assertFalse(OfficialAudio.contradicts("eldon", "Eldon Official"))
    }

    @Test
    fun `the catalogue match never settles on another artist's recording`() {
        val picked = ITunes.pick(monsterRow, listOf(gagaMonster))
        assertNull(picked)
    }

    @Test
    fun `the catalogue match plays the artist's own upload`() {
        val picked = ITunes.pick(monsterRow, listOf(gagaMonster, eldonMonster))
        assertEquals("ELDONMONSTE", picked?.id)
        assertEquals("Monster", picked?.title)
    }

    @Test
    fun `a remembered recording of another artist is not used`() {
        // A map written by an older build remembered the pop hit under eldon's own key: the
        // key was eldon's, the upload was somebody else's (v2.10.0).
        OfficialSources.remember(
            monsterRow,
            OfficialSources.Entry("GAGAMONSTER", "Monster", "Lady Gaga", null, null, 203)
        )
        val played = OfficialSources.canonical(monsterRow)
        assertEquals(monsterRow.id, played.id)
        assertNull(OfficialSources.entryFor(monsterRow))
    }

    // ------------------------------------------------------------------
    // 3. The same song in two languages is one song
    // ------------------------------------------------------------------

    @Test
    fun `a learned pair of titles folds to one key`() {
        assertNotEquals(SongIdentity.key("How to be mine", "Ayatsuno Yuni"), SongIdentity.key("내꺼 하는 법", "아야츠노 유니"))
        SongIdentity.learnTitles("How to be mine", "내꺼 하는 법", "Ayatsuno Yuni", "아야츠노 유니")
        assertEquals(SongIdentity.key("How to be mine", "Ayatsuno Yuni"), SongIdentity.key("내꺼 하는 법", "아야츠노 유니"))
        // The Korean spelling is the one key, so the app shows and matches it.
        assertEquals("내꺼 하는 법", SongIdentity.titleKey("How to be mine"))
    }

    @Test
    fun `a translation is never learned as the song's name`() {
        SongIdentity.learnTitles("BAD", "BAD (Japanese Ver.)")
        assertEquals(0, SongIdentity.learnedCount())
        // The version is recognised as another release, not folded into the song.
        assertTrue(OfficialAudio.isLocalized("BAD (Japanese Ver.)"))
    }

    @Test
    fun `two titles in one language are not folded`() {
        SongIdentity.learnTitles("Monster", "Monster (feat. Someone)")
        assertEquals(0, SongIdentity.learnedCount())
    }

    @Test
    fun `a queue keeps one row per song`() {
        SongIdentity.learnTitles("How to be mine", "내꺼 하는 법", "Ayatsuno Yuni", "아야츠노 유니")
        val english = video("ENGLISHVIDE", "How to be mine", "Ayatsuno Yuni - Topic")
        val korean = video("KOREANVIDEO", "내꺼 하는 법", "아야츠노 유니 - Topic")
        assertEquals(QueuePlan.songKey(english), QueuePlan.songKey(korean))
        val queue = QueuePlan.of(listOf(english, korean), 0).queue
        assertEquals(1, queue.size)
        // A refill does not add the song a second time either.
        val picked = EndlessQueue.pick(
            listOf(EndlessQueue.Pool(listOf(korean), strict = true)),
            queuedIds = emptySet(),
            recentIds = emptySet(),
            seedId = null
        )
        assertEquals(1, picked.size)
    }

    // ------------------------------------------------------------------
    // 4. The gap between two songs never lands inside the second one
    // ------------------------------------------------------------------

    @Test
    fun `the gap may only be put in front of a song that has not started`() {
        assertTrue(TrackGap.mayHold(0L))
        assertTrue(TrackGap.mayHold(250L))
        // A background transition noticed a second late: the song is already sounding and
        // is not cut for the gap (the "1초 끊김" report).
        assertFalse(TrackGap.mayHold(1_100L))
    }

    // ------------------------------------------------------------------
    // 5. Loop, the blur and the picture
    // ------------------------------------------------------------------

    @Test
    fun `the mini player fades in with the collapse instead of appearing`() {
        // Closed: fully there. Open: gone. In between: a value in between, never a step.
        assertEquals(1f, WaterFlow.barPresence(0f), 0.001f)
        assertEquals(0f, WaterFlow.barPresence(1f), 0.001f)
        val mid = WaterFlow.barPresence(0.30f)
        assertTrue(mid > 0f && mid < 1f)
        assertTrue(WaterFlow.barPresence(0.20f) > WaterFlow.barPresence(0.40f))
    }

    @Test
    fun `the picture quality follows the connection by default`() {
        val auto = StreamResolver.VideoQuality.Auto
        assertEquals(1080, StreamResolver.VideoQuality.capFor(auto, wifi = true))
        assertEquals(480, StreamResolver.VideoQuality.capFor(auto, wifi = false))
        assertEquals(240, StreamResolver.VideoQuality.capFor(StreamResolver.VideoQuality.Saver, wifi = true))
    }

    @Test
    fun `the standard quality never picks a sharper stream than it allows`() {
        val data = PlayerData(
            videoId = "ELDONMONSTE",
            title = "Monster",
            author = "eldon - Topic",
            lengthSec = 203,
            thumbnail = null,
            audio = emptyList(),
            video = listOf(
                Format(137, "video/mp4", 0, "https://example/1080", 0, 1080, "1080p"),
                Format(136, "video/mp4", 0, "https://example/720", 0, 720, "720p"),
                Format(135, "video/mp4", 0, "https://example/480", 0, 480, "480p")
            ),
            progressive = emptyList(),
            captions = emptyList(),
            playable = true,
            reason = null
        )
        StreamResolver.VideoQuality.current = StreamResolver.VideoQuality.Standard
        assertEquals(480, StreamResolver.chooseVideoOnly(data)?.height)
        StreamResolver.VideoQuality.current = StreamResolver.VideoQuality.Auto
        StreamResolver.VideoQuality.onWifi = true
        assertEquals(1080, StreamResolver.chooseVideoOnly(data)?.height)
        StreamResolver.VideoQuality.onWifi = false
        assertEquals(480, StreamResolver.chooseVideoOnly(data)?.height)
    }

    // ------------------------------------------------------------------
    // 6. Comments
    // ------------------------------------------------------------------

    @Test
    fun `the comment section's own continuation is the one used`() {
        val root = JSONObject(
            """
            {"contents":{"twoColumnWatchNextResults":{"results":{"results":{"contents":[
              {"itemSectionRenderer":{"sectionIdentifier":"comment-item-section","contents":[
                 {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"COMMENT_TOKEN"}}}}
              ]}},
              {"itemSectionRenderer":{"sectionIdentifier":"related-items","contents":[
                 {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"RELATED_TOKEN"}}}}
              ]}}
            ]}}}}}
            """.trimIndent()
        )
        assertEquals("COMMENT_TOKEN", InnerTube.commentToken(root))
    }

    @Test
    fun `the engagement panel's comment token is found`() {
        val root = JSONObject(
            """
            {"engagementPanels":[{"engagementPanelSectionListRenderer":{"targetId":"comment-section","content":{
               "continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"PANEL_TOKEN"}}}}}},
               {"engagementPanelSectionListRenderer":{"targetId":"engagement-panel-related","content":{}}}]}
            """.trimIndent()
        )
        assertEquals("PANEL_TOKEN", InnerTube.commentToken(root))
    }

    // ------------------------------------------------------------------
    // 7. Statistics: songs only
    // ------------------------------------------------------------------

    @Test
    fun `a youtube video is not a song of the month`() {
        assertFalse(OfficialMusic.isSong(video("VIDEOVIDEO1", "브이로그", "어떤 채널", TrackKind.VIDEO)))
        assertTrue(OfficialMusic.isSong(eldonMonster))
        assertTrue(OfficialMusic.isSong(store("1", "Monster", "eldon")))
        assertTrue(OfficialMusic.isSong(Track(id = "file:/tmp/a.mp3", title = "a", artist = "", localPath = "/tmp/a.mp3")))
    }

    @Test
    fun `a video listen is counted in the hours but never ranked`() {
        val now = System.currentTimeMillis()
        val song = PlayEvent(
            id = "e1", trackId = "ELDONMONSTE", title = "Monster", artist = "eldon - Topic",
            thumbnail = null, startedAt = now - 60_000, listenedMs = 120_000
        )
        val clip = PlayEvent(
            id = "e2", trackId = "VIDEOVIDEO1", title = "브이로그", artist = "어떤 채널",
            thumbnail = null, startedAt = now - 30_000, listenedMs = 300_000,
            kind = TrackKind.VIDEO.name
        )
        val stats = com.velomusic.app.data.Listening.aggregate(listOf(song, clip), now)
        assertEquals(listOf("eldon - Topic"), stats.topArtists.map { it.name })
        assertEquals(listOf("Monster"), stats.topTracks.map { it.name })
        // The hours still hold both listens: nothing was taken away from the total.
        assertEquals(420_000L, stats.totalMs)
    }

    @Test
    fun `a video that was liked is not in the month's liked songs`() {
        val now = System.currentTimeMillis()
        val state = LibraryState(
            favorites = listOf(eldonMonster, video("VIDEOVIDEO1", "브이로그", "어떤 채널", TrackKind.VIDEO)),
            likedTimes = mapOf("ELDONMONSTE" to now, "VIDEOVIDEO1" to now)
        )
        val month = Monthly.of(state, now)
        assertEquals(listOf("ELDONMONSTE"), month.liked.map { it.id })
    }

    // ------------------------------------------------------------------
    // 8. The exact result card still finds a song typed in its own words
    // ------------------------------------------------------------------

    @Test
    fun `the exact result is the row whose title is the words typed`() {
        val rows = listOf(store("2", "Monster Mash", "Bobby"), eldonMonster)
        assertEquals("ELDONMONSTE", SearchArrangement.exact(rows, "monster")?.id)
    }

    @Test
    fun `a listen's source is kept when the snapshot is taken`() {
        // Loop hands the listen it interrupted back with its own source, so the statistics
        // do not credit the feed for the song the listener returned to.
        assertEquals(ListenSource.Home, ListenSource.of(ListenSource.Home.key))
    }
}
