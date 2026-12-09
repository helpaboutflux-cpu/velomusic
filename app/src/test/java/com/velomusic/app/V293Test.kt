package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.LibraryOrder
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.PlaylistSources
import com.velomusic.app.data.Track
import com.velomusic.app.net.ArtistNames
import com.velomusic.app.player.PlaybackLog
import com.velomusic.app.player.Prefetch
import com.velomusic.app.player.StartGate
import com.velomusic.app.util.BatteryGuard
import com.velomusic.app.util.ServiceStart
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v2.9.3: saving in one tap, the lists that were added, a first play that is not silent, and
 * an app that is not closed by the phone's own rules.
 *
 * The five requests from the listener -
 *  - "노래나 플레이리스트 누르면 바로 저장되게 해줘"
 *  - "검색결과에서 내가 저장하면 검색결과로 안떠"
 *  - "보관함에서 플레이리스트를 최신순으로 배치할때 추가한 플리도 위로 보여줘"
 *  - "맨 처음에 앱 킬때 첫 재생 속도를 개선해줘"
 *  - "추천 대기열에 있는 음악을 자동으로 불러와줘"
 * - and the crash report of the same day
 *  - `ForegroundServiceStartNotAllowedException` while playing in the background -
 * each become a rule here. The parts that need a phone's screen or its audio output are
 * pure decisions behind the screens; those are what is pinned.
 */
@RunWith(RobolectricTestRunner::class)
class V293Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun track(id: String, title: String, artist: String = "가수", alias: String? = null) = Track(
        id = id,
        title = title,
        artist = artist,
        alias = alias,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    )

    private fun playlist(
        id: String,
        name: String,
        created: Long,
        updated: Long = created,
        source: String? = null,
        tracks: List<Track> = emptyList()
    ) = Playlist(
        id = id,
        name = name,
        tracks = tracks,
        createdAt = created,
        updatedAt = updated,
        sourceId = source
    )

    @After
    fun tearDown() {
        PlaybackLog.resetForTest()
        AppForeground.setForTest(false)
    }

    // ---- 3. 보관함 최신순, 추가한 플리도 위로 -----------------------------------------

    /**
     * A chart or a curation page saved into the library is the listener's own list, not a
     * YouTube mirror: it belongs on 내 재생목록 and, being the newest, on top of it.
     */
    @Test
    fun aSavedPlaylistIsOwnAndNewestFirst() {
        val old = playlist("pl_old", "예전 플리", created = 1_000L)
        val made = playlist("pl_made", "직접 만든 플리", created = 5_000L)
        val savedChart = playlist("pl_top", "TOP 100 차트", created = 9_000L, source = "top100")
        val savedCuration = playlist("pl_cur", "큐레이션", created = 8_000L, source = "VLPLabc")
        val mirror = playlist("pl_yt_abc", "내 유튜브 목록", created = 9_500L, source = "abc")

        val own = LibraryOrder.own(listOf(old, made, savedChart, savedCuration, mirror))
        assertEquals(listOf("TOP 100 차트", "큐레이션", "직접 만든 플리", "예전 플리"), own.map { it.name })
        assertTrue(LibraryOrder.isOwn(savedChart))
        assertFalse(LibraryOrder.isOwn(mirror))
        assertEquals(listOf("내 유튜브 목록"), LibraryOrder.mirrored(listOf(old, mirror)).map { it.name })
    }

    /** A saved list whose songs arrive later keeps its id and only then moves its time. */
    @Test
    fun savingAPlaylistWritesItAtOnceAndFillsItAfter() {
        val store = LibraryStore.get(context)
        val saved = store.savePlaylist("검색에서 저장한 목록", "VLPLsearch1")
        assertEquals(0, saved.tracks.size)
        assertTrue(store.state.value.playlists.any { it.id == saved.id })

        val rows = listOf(track("vid000001", "첫 곡"), track("vid000002", "둘째 곡"), track("vid000001", "첫 곡"))
        store.fillPlaylist(saved.id, rows)
        val filled = store.state.value.playlists.first { it.id == saved.id }
        assertEquals(2, filled.tracks.size)
        assertEquals(listOf("첫 곡", "둘째 곡"), filled.tracks.map { it.title })

        // The same source is never a second copy.
        val again = store.savePlaylist("검색에서 저장한 목록", "VLPLsearch1")
        assertEquals(saved.id, again.id)
    }

    // ---- 2. 저장한 곡·플리가 검색 결과에서 사라지지 않는다 ---------------------------

    @Test
    fun librarySearchFindsTheRowThatWasJustSaved() {
        val saved = track("vid000010", "내꺼 하는 법", "아야츠노 유니", alias = "How to be mine 아야츠노 유니")
        assertTrue(LibraryOrder.matches(saved, "내꺼"))
        assertTrue(LibraryOrder.matches(saved, "how to be"))
        assertTrue(LibraryOrder.matches(saved, "유니"))
        assertFalse(LibraryOrder.matches(saved, "다른 노래"))

        val list = playlist("pl_saved", "겨울 플리", created = 3_000L, tracks = listOf(saved))
        assertEquals(listOf("pl_saved"), LibraryOrder.search(listOf(list), "겨울").map { it.id })
        assertEquals(listOf("pl_saved"), LibraryOrder.search(listOf(list), "내꺼").map { it.id })
        assertTrue(LibraryOrder.searchTracks(listOf(saved), "내꺼").isNotEmpty())
    }

    // ---- 1. 한 탭 저장: 플레이리스트의 출처 키 ---------------------------------------

    @Test
    fun aPlaylistSourceIsItsOwnListId() {
        assertEquals(
            "VLPL12345",
            PlaylistSources.keyOf("https://www.youtube.com/playlist?list=VLPL12345&index=2")
        )
        assertEquals("VLPL12345", PlaylistSources.keyOf("https://music.youtube.com/playlist?list=VLPL12345"))
        assertEquals(
            "https://example.com/mine",
            PlaylistSources.keyOf("https://example.com/mine/?utm=1")
        )
        assertEquals("", PlaylistSources.keyOf(null))
        assertEquals("재생목록", PlaylistSources.nameOf(""))
        assertEquals("차트", PlaylistSources.nameOf(" 차트 "))
    }

    // ---- 4·5. 첫 재생과 다음 곡들 미리 불러오기 --------------------------------------

    @Test
    fun theNextRowsAreTheOnesWorthWarming() {
        val local = Track(id = "local1", title = "기기 곡", artist = "나", localPath = "/tmp/a.mp3")
        val list = listOf(
            track("vid000100", "지금 곡"),
            track("vid000101", "다음 곡"),
            local,
            track("vid000102", "그다음 곡", "가수"),
            track("vid000101", "다음 곡"),
            track("vid000103", "네 번째"),
            track("vid000104", "다섯 번째"),
            track("vid000105", "여섯 번째")
        )
        val warm = Prefetch.upcoming(list, 0)
        assertEquals(
            listOf("vid000101", "vid000102", "vid000103", "vid000104"),
            warm.map { it.id }
        )
        assertEquals(2, Prefetch.upcoming(list, 0, count = 2).size)
        assertTrue(Prefetch.upcoming(list, list.lastIndex).isEmpty())
    }

    @Test
    fun aCatalogueRowIsWarmedToo() {
        val waiting = Track(id = "itunes:42", title = "카탈로그 곡", artist = "가수", match = "카탈로그 곡 가수")
        assertTrue(waiting.needsMatch)
        val warm = Prefetch.upcoming(listOf(track("vid000200", "지금"), waiting), 0)
        assertEquals(listOf("itunes:42"), warm.map { it.id })

        val first = Prefetch.firstRows(listOf(track("vid000201", "홈1"), track("vid000201", "홈1"), track("vid000202", "홈2")))
        assertEquals(listOf("vid000201", "vid000202"), first.map { it.id })
    }

    // ---- 크래시: 백그라운드에서 포그라운드 서비스를 시작할 수 없다 -------------------

    @Test
    fun aBackgroundStartWithoutAServiceWaitsForTheScreen() {
        assertTrue(StartGate.mayStart(foreground = true, serviceAlive = false))
        assertTrue(StartGate.mayStart(foreground = false, serviceAlive = true))
        assertFalse(StartGate.mayStart(foreground = false, serviceAlive = false))
        assertTrue(StartGate.DEFERRED_NOTICE.contains("앱을 열면"))
        assertTrue(StartGate.deferredLine("노래", "위젯").contains("노래"))
    }

    @Test
    fun aRefusedForegroundPromotionIsNotACrash() {
        assertFalse(ServiceStart.promote { throw IllegalStateException("ForegroundServiceStartNotAllowedException") })
        assertFalse(ServiceStart.promote { throw SecurityException("denied") })
        assertTrue(ServiceStart.promote { })
    }

    @Test
    fun theAppKnowsWhenAScreenIsInFront() {
        AppForeground.setForTest(false)
        assertFalse(AppForeground.visible)
        AppForeground.setForTest(true)
        assertTrue(AppForeground.visible)
    }

    // ---- 진단 로그는 파일에도 남는다 --------------------------------------------------

    @Test
    fun thePlaybackLogSurvivesTheProcess() {
        PlaybackLog.resetForTest()
        PlaybackLog.resetMemoryForTest()
        PlaybackLog.attach(context)
        PlaybackLog.note("서비스", "포그라운드 승격 거부 · 테스트")
        val file = File(context.filesDir, PlaybackLog.FILE_NAME)
        assertTrue(file.exists())
        assertTrue(file.readText().contains("포그라운드 승격 거부"))

        // A new process reads the previous run back into the log.
        PlaybackLog.resetMemoryForTest()
        PlaybackLog.attach(context)
        assertTrue(PlaybackLog.snapshot().any { it.contains("포그라운드 승격 거부") })
    }

    // ---- "- Topic" 꼬리표 ------------------------------------------------------------

    @Test
    fun aTopicChannelLosesItsSuffix() {
        assertEquals("Mad Clown", ArtistNames.display("Mad Clown - Topic"))
        assertEquals("Mad Clown", ArtistNames.display("Mad Clown - topic"))
        assertEquals("Mad Clown", ArtistNames.display("  Mad Clown – Topic "))
        assertEquals("Mad Clown", ArtistNames.display("Mad Clown"))
        assertEquals("", ArtistNames.display(""))
        val row = Track.fromJson(JSONObject().apply {
            put("id", "vid000300")
            put("title", "노래")
            put("artist", "Mad Clown - Topic")
        })
        assertEquals("Mad Clown", row.artist)
    }

    // ---- 배터리 설정 ----------------------------------------------------------------

    @Test
    fun theBatteryRowSaysWhatTheSystemReports() {
        assertTrue(BatteryGuard.label(true).contains("제한 없음"))
        assertTrue(BatteryGuard.label(false).contains("최적화"))
        assertTrue(BatteryGuard.detail(false).contains("제한 없음"))
        assertNotNull(BatteryGuard.isUnrestricted(context))
    }
}
