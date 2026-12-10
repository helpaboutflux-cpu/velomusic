package com.velomusic.app

import com.velomusic.app.data.CreamDecode
import com.velomusic.app.data.CreamImport
import com.velomusic.app.data.LocalAudio
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.TimeMachine
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.Charts
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.QueuePlan
import com.velomusic.app.player.VeloMediaSourceFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Base64

/**
 * v2.3.0: the device's own music files, the 나 탭's time machine, and a playlist handed over
 * by Cream ai Hub.
 *
 * The parts that must not drift are pure: how a `velomusic://import` payload is read (with the
 * hub's own fixed test vector), which listens become a memory, how a local file becomes a row
 * the player can open, and that a local row's item really carries its `content://` address.
 */
@RunWith(RobolectricTestRunner::class)
class V230Test {

    // ---- Cream ai Hub's fixed test vector ---------------------------------

    private val vector =
        "v1.eyJ2IjoxLCJzcmMiOiJjcmVhbS1haS1odWIiLCJuIjoi7YWM7Iqk7Yq4IiwiZCI6IiIsImMiOm51bGwsInQiOltbIuuwpO2OuOyngCIsIuyVhOydtOycoCIsMjU0XSxbIkh5cGUgQm95IiwiTmV3SmVhbnMiLDE3OV1dfQ"

    @Test
    fun theHubsOwnTestVectorDecodesToItsOwnPlaylist() {
        val decoded = CreamImport.decode(vector)
        assertTrue(decoded is CreamDecode.Ok)
        val payload = (decoded as CreamDecode.Ok).payload
        assertEquals("테스트", payload.name)
        assertEquals("", payload.description)
        assertNull(payload.cover)
        assertEquals(2, payload.tracks.size)
        assertEquals("밤편지", payload.tracks[0].title)
        assertEquals("아이유", payload.tracks[0].artist)
        assertEquals(254L, payload.tracks[0].durationSec)
        assertEquals("Hype Boy", payload.tracks[1].title)
        assertEquals("NewJeans", payload.tracks[1].artist)
        assertEquals(179L, payload.tracks[1].durationSec)
    }

    @Test
    fun aLinkThatIsNotThisHubSavesNothing() {
        assertTrue(CreamImport.decode(null) is CreamDecode.Invalid)
        assertTrue(CreamImport.decode("") is CreamDecode.Invalid)
        assertTrue(CreamImport.decode("https://example.com/import?d=x") is CreamDecode.Invalid)
        assertTrue(CreamImport.decode("v1.not-base64-$$$") is CreamDecode.Invalid)
        // A version that is not the one this app reads.
        assertTrue(CreamImport.decode(encode("""{"v":2,"src":"cream-ai-hub","n":"x","t":[["a","b",1]]}""")) is CreamDecode.Invalid)
        // A payload claiming another sender.
        assertTrue(CreamImport.decode(encode("""{"v":1,"src":"someone","n":"x","t":[["a","b",1]]}""")) is CreamDecode.Invalid)
        // A playlist with no songs.
        assertTrue(CreamImport.decode(encode("""{"v":1,"src":"cream-ai-hub","n":"x","t":[]}""")) is CreamDecode.Invalid)
        // Rows without a title are not songs either.
        assertTrue(CreamImport.decode(encode("""{"v":1,"src":"cream-ai-hub","n":"x","t":[["","아이유",254]]}""")) is CreamDecode.Invalid)
    }

    @Test
    fun aPayloadIsReadTheWayTheSpecificationSays() {
        val raw = encode(
            """{"v":1,"src":"cream-ai-hub","n":"","d":"밤에 듣는 노래","c":"http://insecure/x.jpg",
               "t":[["첫 곡","가수",0],["둘째","",12],["셋째","가수","abc"]]}"""
        )
        val payload = (CreamImport.decode(raw) as CreamDecode.Ok).payload
        // A blank name becomes the hub's default name.
        assertEquals(CreamImport.DEFAULT_NAME, payload.name)
        assertEquals("밤에 듣는 노래", payload.description)
        // A cover is only ever an https address; http and relative paths are dropped.
        assertNull(payload.cover)
        assertEquals(3, payload.tracks.size)
        assertEquals(0L, payload.tracks[0].durationSec)
        assertEquals("", payload.tracks[1].artist)
        assertEquals(0L, payload.tracks[2].durationSec)
        assertEquals("첫 곡 가수", CreamImport.query(payload.tracks[0]))
        assertEquals("둘째", CreamImport.query(payload.tracks[1]))
    }

    @Test
    fun anHttpsCoverIsKeptAndTheTrackListIsCappedAtThirty() {
        val rows = (1..40).joinToString(",") { """["곡 $it","가수",180]""" }
        val payload = (CreamImport.decode(
            encode("""{"v":1,"src":"cream-ai-hub","n":"긴 목록","d":"","c":"https://cdn.example.com/a.jpg","t":[$rows]}""")
        ) as CreamDecode.Ok).payload
        assertEquals("https://cdn.example.com/a.jpg", payload.cover)
        assertEquals(CreamImport.MAX_TRACKS, payload.tracks.size)
        assertEquals("곡 30", payload.tracks.last().title)
    }

    @Test
    fun theSamePlaylistIsNotSavedTwiceUnderTheSameName() {
        val tracks = listOf(
            Track(id = "aaaaaaaaaaa", title = "밤편지", artist = "아이유"),
            Track(id = "bbbbbbbbbbb", title = "Hype Boy", artist = "NewJeans")
        )
        val playlist = Playlist(id = "pl_1", name = "테스트", tracks = tracks)
        val other = Playlist(id = "pl_2", name = "테스트", tracks = tracks.reversed())
        assertNotNull(CreamImport.alreadySaved(listOf(playlist), "테스트", tracks.map { it.id }))
        assertNull(CreamImport.alreadySaved(listOf(playlist), "다른 이름", tracks.map { it.id }))
        assertNull(CreamImport.alreadySaved(listOf(other), "테스트", tracks.map { it.id }))
        assertNull(CreamImport.alreadySaved(listOf(playlist), "테스트", emptyList()))
    }

    /** The spec's encoding: `v1.` + URL-safe base64 of UTF-8 JSON, without padding. */
    private fun encode(json: String): String =
        CreamImport.PREFIX + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toByteArray(Charsets.UTF_8))

    // ---- the time machine -------------------------------------------------

    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    private fun listen(id: String, title: String, atDaysAgo: Int, ms: Long = 200_000L): PlayEvent =
        PlayEvent(
            id = "e-$id-$atDaysAgo",
            trackId = id,
            title = title,
            artist = "가수",
            thumbnail = null,
            startedAt = now - atDaysAgo * day,
            listenedMs = ms,
            durationMs = 210_000L
        )

    @Test
    fun aSongLovedOnceAndLeftAloneBecomesAMemory() {
        val events = buildList {
            repeat(5) { add(listen("aaaaaaaaaaa", "그때 그 곡", 20 + it)) }
            repeat(3) { add(listen("bbbbbbbbbbb", "요즘 곡", it)) }
            add(listen("ccccccccccc", "한 번만", 40))
            repeat(2) { add(listen("ddddddddddd", "잊힌 곡", 30 + it)) }
        }
        val memories = TimeMachine.memories(events, now = now)
        assertEquals(2, memories.size)
        assertEquals("aaaaaaaaaaa", memories[0].track.id)
        assertEquals(5, memories[0].plays)
        assertEquals("ddddddddddd", memories[1].track.id)
        assertEquals(2, memories[1].plays)
    }

    @Test
    fun aSongFromThisFortnightIsNotAMemoryYet() {
        val events = listOf(
            listen("aaaaaaaaaaa", "어제 들은 곡", 1),
            listen("bbbbbbbbbbb", "하루 더", 1),
            // Exactly on the quiet line: 14 days is the first day it may come back.
            listen("ccccccccccc", "14일 전", 14),
            listen("ccccccccccc", "14일 전", 15)
        )
        val memories = TimeMachine.memories(events, now = now)
        assertEquals(listOf("ccccccccccc"), memories.map { it.track.id })
    }

    @Test
    fun aMemoryPlaysTheCopyTheLibraryHoldsNow() {
        val events = buildList {
            repeat(2) { add(listen("local:7", "예전 제목", 30)) }
        }
        val saved = Track(
            id = "local:7",
            title = "지금 제목",
            artist = "가수",
            localPath = "content://media/external/audio/media/7",
            kind = TrackKind.MUSIC
        )
        val memories = TimeMachine.memories(events, known = mapOf("local:7" to saved), now = now)
        assertEquals(1, memories.size)
        assertEquals("지금 제목", memories[0].track.title)
        assertEquals("content://media/external/audio/media/7", memories[0].track.localPath)
    }

    @Test
    fun aVideoIsNeverAMusicMemory() {
        val events = buildList { repeat(3) { add(listen("ddddddddddd", "영상", 20 + it)) } }
        val video = Track(id = "ddddddddddd", title = "영상", artist = "채널", kind = TrackKind.VIDEO)
        assertTrue(TimeMachine.memories(events, known = mapOf("ddddddddddd" to video), now = now).isEmpty())
    }

    @Test
    fun anEmptyHistoryIsHonestlyEmpty() {
        assertTrue(TimeMachine.memories(emptyList(), now = now).isEmpty())
        assertEquals(0, TimeMachine.memories(listOf(listen("aaaaaaaaaaa", "곡", 30)), now = now).size)
    }

    @Test
    fun theYearPickerOffersFinishedYearsOnly() {
        val years = TimeMachine.years(now = now)
        // The archive reaches the 1990s since v2.12.0, so the default is every finished
        // year from 1990 to last year.
        val thisYear = java.util.Calendar.getInstance()
            .apply { timeInMillis = now }.get(java.util.Calendar.YEAR)
        assertEquals(thisYear - 1 - 1990 + 1, years.size)
        assertEquals(years.distinct(), years)
        assertEquals(1990, years.last())
        assertTrue(years.first() < 2028)
        val small = TimeMachine.years(now = now, count = 4)
        assertEquals(4, small.size)
        assertEquals(small.sortedDescending(), small)
        assertEquals("2015년 차트", TimeMachine.chartName(2015))
    }

    /**
     * The era chart is the live TOP 100's own table markup, loaded by a second request, so
     * the parser that reads one reads the other. One row of it is held here.
     */
    @Test
    fun aFinishedYearsChartIsReadWithTheSameTableParser() {
        val html = """
            <table><tbody>
            <tr class="lst50" id="lst50">
            <td><div class="wrap"><span class="rank top">1</span></div></td>
            <td><div class="wrap"><a href="#" class="image_type15"><img src="https://cdnimg.melon.co.kr/cm/album/images/023/21/510/2321510_500.jpg/melon/resize/48/quality/80/optimize" alt="x"/></a></div></td>
            <td><div class="wrap_song_info">
            <div class="ellipsis rank01"><span><strong><a href="#" >뱅뱅뱅 (BANG BANG BANG) </a></strong></span></div>
            <div class="ellipsis rank02"><a href="#" title="x">BIGBANG&nbsp;(빅뱅)</a><span class="checkEllipsis" style="display:none"><a href="#">BIGBANG (빅뱅)</a></span></div>
            <em class="bar">|</em>
            <div class="ellipsis rank03"><a href="#">A</a></div>
            </div></td>
            <td class="t_left"><div class="wrap right_none">
            <button type="button" class="btn_icon like" title="좋아요" data-song-no="5719286" data-song-menuId="19070206"></button>
            </div></td>
            </tr>
            </tbody></table>
        """.trimIndent()
        val rows = Charts.parseMelon(html, 5)
        assertEquals(1, rows.size)
        assertEquals("melon:5719286", rows[0].id)
        assertEquals("뱅뱅뱅 (BANG BANG BANG)", rows[0].title)
        assertEquals("BIGBANG (빅뱅)", rows[0].artist)
        assertEquals("A", rows[0].album)
        assertEquals(
            "https://cdnimg.melon.co.kr/cm/album/images/023/21/510/2321510_500.jpg",
            rows[0].thumbnail
        )
        assertEquals("뱅뱅뱅 (BANG BANG BANG) BIGBANG (빅뱅)", rows[0].match)
    }

    // ---- the device's own files -------------------------------------------

    @Test
    fun thePermissionFollowsTheAndroidVersion() {
        assertEquals("android.permission.READ_MEDIA_AUDIO", LocalAudio.permissionFor(33))
        assertEquals("android.permission.READ_MEDIA_AUDIO", LocalAudio.permissionFor(34))
        assertEquals("android.permission.READ_EXTERNAL_STORAGE", LocalAudio.permissionFor(32))
        assertEquals("android.permission.READ_EXTERNAL_STORAGE", LocalAudio.permissionFor(26))
    }

    @Test
    fun aLocalFileBecomesARowWithItsOwnAddress() {
        val track = LocalAudio.track(
            mediaId = 42,
            title = "  밤편지 ",
            artist = "",
            album = "Palette",
            durationSec = 254,
            artwork = "content://media/external/audio/albumart/9"
        )
        assertEquals("local:42", track.id)
        assertEquals("밤편지", track.title)
        assertEquals(LocalAudio.UNKNOWN_ARTIST, track.artist)
        assertEquals("Palette", track.album)
        assertEquals("content://media/external/audio/media/42", track.localPath)
        assertEquals("content://media/external/audio/media/42", LocalAudio.contentUri(42))
        assertTrue(track.isLocal)
        assertEquals("content://media/external/audio/albumart/9", track.thumbnail)
        assertTrue(QueuePlan.isPlayable(track))
        // No album means no album art address to ask for.
        assertNull(LocalAudio.artworkUri(0))
        assertEquals("content://media/external/audio/albumart/12", LocalAudio.artworkUri(12))
    }

    @Test
    fun theLocalListIsTitleOrderedAndSearchable() {
        val rows = listOf(
            LocalAudio.track(1, "Zoo", "가수 A", "첫 앨범", 100),
            LocalAudio.track(2, "apple", "가수 B", null, 100),
            LocalAudio.track(3, "밤편지", "아이유", "Palette", 200)
        )
        val sorted = LocalAudio.sorted(rows)
        assertEquals(listOf("apple", "Zoo", "밤편지"), sorted.map { it.title })
        assertEquals(1, LocalAudio.filter(sorted, "zoo").size)
        assertEquals(1, LocalAudio.filter(sorted, "아이유").size)
        assertEquals(1, LocalAudio.filter(sorted, "palette").size)
        assertEquals(3, LocalAudio.filter(sorted, " ").size)
        assertEquals(0, LocalAudio.filter(sorted, "없는 곡").size)
    }

    @Test
    fun aRingToneIsNotASong() {
        assertTrue(LocalAudio.isSong(200_000, true))
        assertTrue(!LocalAudio.isSong(19_000, true))
        assertTrue(!LocalAudio.isSong(200_000, false))
    }

    @Test
    fun aLocalItemCarriesItsContentAddressNotAVideoId() {
        val track = LocalAudio.track(7, "밤편지", "아이유", null, 254)
        val item = PlaybackManager.buildItem(track, video = false)
        assertEquals("local:7", item.mediaId)
        assertEquals("content", item.localConfiguration?.uri?.scheme)
        assertEquals(
            "content://media/external/audio/media/7",
            item.localConfiguration?.uri?.toString()
        )
    }

    @Test
    fun onlyTheFileSchemesBypassTheStreamResolver() {
        assertTrue(VeloMediaSourceFactory.isLocal(android.net.Uri.parse("content://media/external/audio/media/7")))
        assertTrue(VeloMediaSourceFactory.isLocal(android.net.Uri.parse("file:///storage/emulated/0/Download/a.mp3")))
        assertTrue(!VeloMediaSourceFactory.isLocal(android.net.Uri.parse("velo://audio/abcdefghijk")))
        assertTrue(!VeloMediaSourceFactory.isLocal(android.net.Uri.parse("https://googlevideo.example/a")))
        assertTrue(!VeloMediaSourceFactory.isLocal(null))
    }
}
