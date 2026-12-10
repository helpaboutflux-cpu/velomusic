package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.DiaryStore
import com.velomusic.app.data.HomeBanner
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.MomentShelf
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.PlaylistStamp
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.ShelfFilter
import com.velomusic.app.data.ShelfKind
import com.velomusic.app.data.ShelfRange
import com.velomusic.app.data.ShelfSort
import com.velomusic.app.data.ShelfStyle
import com.velomusic.app.data.TimeMachine
import com.velomusic.app.data.Track
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v2.12.0: the playlist's own menu and its whole-list key, a chart that comes back and can
 * be saved again with the day it was saved, the shelf's discs on glass with their pull, and
 * the diary a record carries.
 *
 * The listener's report of 2026-12-10 (3차):
 *  - "플레이리스트 선택 옵션을 아이콘으로, 전체 선택도"
 *  - "저장한 날짜와 시간을 저장해서 볼 수 있게, 오른쪽 위 편집을 더보기로 바꾸고 편집·세부 정보"
 *  - "top차트가 빠졌어. 이미 추가했더라도 차트는 바뀌니까 계속 추가할 수 있게, 저장한 차트는
 *     제목 밑에 날짜·시간, 차트도 길게 눌러 선택"
 *  - "과거 연도별 차트를 90년대까지"
 *  - "Shelf는 CD판으로, 유리 선반, CD가 뽑히는 애니메이션, 필터, 한 줄 일기"
 *
 * What only a phone can show - the pull of the disc, the glass - is named in the release
 * notes; every rule that decides what the screens say is pinned here.
 */
@RunWith(RobolectricTestRunner::class)
class V2120Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val now = 1_767_000_000_000L
    private val day = 86_400_000L

    private fun yid(prefix: String, n: Int): String =
        prefix + n.toString().padStart(11 - prefix.length, '0')

    private fun track(id: String, title: String, album: String? = null, artist: String = "가수") =
        Track(id = id, title = title, artist = artist, album = album, durationSec = 200)

    private fun listen(
        id: String,
        trackId: String,
        title: String,
        album: String? = null,
        artist: String = "가수",
        at: Long = now - 1_000,
        listened: Long = 200_000
    ) = PlayEvent(
        id = id,
        trackId = trackId,
        title = title,
        artist = artist,
        album = album,
        thumbnail = "https://i.ytimg.com/vi/$trackId/hqdefault.jpg",
        startedAt = at,
        listenedMs = listened,
        durationMs = 200_000
    )

    @After
    fun cleanUp() {
        DiaryStore.reset()
        LibraryStore.resetForTest()
        SettingsStore.resetForTest()
    }

    // ------------------------------------------------------------------
    // 1. The saved time of a list, and of a chart
    // ------------------------------------------------------------------

    @Test
    fun `a kept chart says the day and hour it was saved`() {
        val saved = now
        val chart = Playlist(
            id = "pl_chart",
            name = "TOP 100 차트",
            tracks = listOf(track(yid("a", 1), "곡")),
            createdAt = saved,
            savedAt = saved,
            sourceId = PlaylistStamp.TOP100
        )
        assertTrue(PlaylistStamp.isChart(chart))
        assertTrue(PlaylistStamp.isTop100(chart))
        assertEquals(saved, PlaylistStamp.savedAt(chart))
        assertTrue(
            "the note must print a day and a time",
            Regex("""\d+월 \d+일 \d{2}:\d{2} 저장""").matches(PlaylistStamp.chartNote(chart))
        )
        assertEquals(PlaylistStamp.short(saved) + " 저장", PlaylistStamp.chartNote(chart))
        // A year chart knows its own year.
        val year = chart.copy(sourceId = PlaylistStamp.yearSource(1995))
        assertEquals(1995, PlaylistStamp.chartYear(year))
        assertNull(PlaylistStamp.chartYear(chart))
        // A plain playlist is not a chart and carries no note of its own.
        val plain = chart.copy(sourceId = null)
        assertFalse(PlaylistStamp.isChart(plain))
    }

    @Test
    fun `a list saved before the record falls back to the month of its songs`() {
        val old = now - 300 * day
        val events = listOf(
            listen("e1", yid("b", 1), "오래된 곡", at = old),
            listen("e2", yid("b", 2), "더 오래된 곡", at = old - 30 * day)
        )
        val playlist = Playlist(
            id = "pl_old",
            name = "예전 재생목록",
            tracks = listOf(track(yid("b", 1), "오래된 곡"), track(yid("b", 2), "더 오래된 곡")),
            // The old file has no time of its own at all.
            createdAt = 0L,
            savedAt = 0L,
            sourceId = PlaylistStamp.TOP100
        )
        assertEquals(0L, PlaylistStamp.savedAt(playlist))
        val month = PlaylistStamp.month(PlaylistStamp.historyMonth(playlist, events))
        assertTrue(month.isNotBlank())
        assertEquals("$month 무렵 저장", PlaylistStamp.chartNote(playlist, events))
        // Nothing is invented when the statistics hold nothing either.
        assertEquals("", PlaylistStamp.chartNote(playlist, emptyList()))
    }

    @Test
    fun `the saved time survives the library file`() {
        val row = Playlist(
            id = "pl_x",
            name = "차트",
            createdAt = 1_000L,
            savedAt = 2_000L,
            updatedAt = 2_000L,
            sourceId = PlaylistStamp.TOP100
        )
        val back = Playlist.fromJson(row.toJson())
        assertEquals(2_000L, back.savedAt)
        assertEquals(PlaylistStamp.TOP100, back.sourceId)
        // A file written before the field existed reads as "no record", not as today.
        val bare = Playlist.fromJson(row.toJson().apply { remove("savedAt") })
        assertEquals(0L, bare.savedAt)
    }

    // ------------------------------------------------------------------
    // 2. The library's own stamps
    // ------------------------------------------------------------------

    @Test
    fun `a new list and a bulk save both stamp the list`() {
        val library = LibraryStore.get(context)
        val first = track(yid("c", 1), "첫 곡")
        val created = library.createPlaylist("새 목록", first)
        val born = library.state.value.playlists.first { it.id == created.id }
        assertTrue("a new list is stamped", born.savedAt > 0L)

        val before = born.savedAt
        Thread.sleep(5)
        library.addTracksToPlaylist(
            created.id,
            listOf(track(yid("c", 2), "둘째 곡"), track(yid("c", 3), "셋째 곡"))
        )
        val after = library.state.value.playlists.first { it.id == created.id }
        assertEquals(3, after.tracks.size)
        assertTrue("a bulk save moves the stamp", after.savedAt >= before)
        assertTrue(after.updatedAt > 0L)
    }

    @Test
    fun `a saved chart is refreshed in place, not copied`() {
        val library = LibraryStore.get(context)
        val songs = (1..3).map { track(yid("d", it), "곡 $it") }
        val kept = library.savePlaylist("TOP 100 차트", PlaylistStamp.TOP100)
        library.fillPlaylist(kept.id, songs)
        library.stampSaved(kept.id)
        val first = library.state.value.playlists.first { it.id == kept.id }
        assertEquals(3, first.tracks.size)

        val tomorrow = songs.map { it.copy(id = yid("e", songs.indexOf(it) + 1), title = it.title + "!") }
        library.refreshChart(kept.id, tomorrow)
        val refreshed = library.state.value.playlists.first { it.id == kept.id }
        // One copy of the chart, with today's ranking and a newer stamp.
        assertEquals(1, library.state.value.playlists.count { it.sourceId == PlaylistStamp.TOP100 })
        assertEquals(tomorrow.map { it.id }, refreshed.tracks.map { it.id })
        assertTrue(refreshed.savedAt >= first.savedAt)
        // An empty answer never empties a kept chart.
        library.refreshChart(kept.id, emptyList())
        assertEquals(3, library.state.value.playlists.first { it.id == kept.id }.tracks.size)
    }

    @Test
    fun `a home ordered by hand gets the chart row back once`() {
        val prefs = context.getSharedPreferences("velo_settings", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("home_sections", "hero,artists,most,quick")
            .putBoolean("home_sections_v2110", true)
            .putBoolean("home_sections_v2120", false)
            .apply()
        SettingsStore.resetForTest()
        val sections = SettingsStore.get(context).homeSections.split(",")
        assertTrue("the chart comes back", "chart" in sections)
        // Where the default page puts it: right after 자주 듣는 곡.
        assertEquals(sections.indexOf("most") + 1, sections.indexOf("chart"))
        // A second read does not add it twice.
        val again = SettingsStore.get(context).homeSections.split(",")
        assertEquals(1, again.count { it == "chart" })
    }

    // ------------------------------------------------------------------
    // 3. The shelf's filter and its two designs
    // ------------------------------------------------------------------

    private fun shelfAlbums(): List<com.velomusic.app.data.ShelfAlbum> {
        val events = listOf(
            listen("s1", yid("f", 1), "봄날", album = "봄", artist = "가수A", at = now - 2 * day),
            listen("s2", yid("f", 2), "여름", album = "여름", artist = "가수B", at = now - 3 * day),
            listen("s3", yid("f", 3), "혼자", album = null, artist = "가수A", at = now - 4 * day),
            listen("s4", yid("f", 4), "봄날", album = "봄", artist = "가수A", at = now - 5 * day)
        )
        return MomentShelf.albums(events, ShelfRange.Month1, now)
    }

    @Test
    fun `the shelf keeps albums, singles, one artist and the diaries apart`() {
        val albums = shelfAlbums()
        assertEquals(3, albums.size)
        assertEquals(listOf("가수A", "가수B"), MomentShelf.artists(albums))

        val albumOnly = MomentShelf.filtered(albums, ShelfFilter(kind = ShelfKind.Album))
        assertEquals(2, albumOnly.size)
        assertTrue(albumOnly.none { it.single })

        val singleOnly = MomentShelf.filtered(albums, ShelfFilter(kind = ShelfKind.Single))
        assertEquals(1, singleOnly.size)
        assertTrue(singleOnly.single().single)

        val byA = MomentShelf.filtered(albums, ShelfFilter(artist = "가수A"))
        assertEquals(2, byA.size)

        // Only the records with a diary of their own stay.
        val keep = albums.first().key
        val withDiary = MomentShelf.filtered(
            albums,
            ShelfFilter(diaryOnly = true),
            diaryKeys = setOf(keep)
        )
        assertEquals(1, withDiary.size)
        assertEquals(keep, withDiary.first().key)
        assertEquals(0, MomentShelf.filtered(albums, ShelfFilter(diaryOnly = true), emptySet()).size)

        // The default filter changes nothing, and the badge counts what is on.
        assertTrue(ShelfFilter().isDefault)
        assertEquals(0, ShelfFilter().activeCount)
        assertEquals(3, MomentShelf.filtered(albums, ShelfFilter()).size)
        assertEquals(
            3,
            ShelfFilter(ShelfKind.Single, "가수B", true).activeCount
        )
    }

    @Test
    fun `the shelf can be read by name too`() {
        val sorted = MomentShelf.sorted(shelfAlbums(), ShelfSort.Title)
        val titles = sorted.map { it.title }
        assertEquals(titles.sortedBy { it.lowercase() }, titles)
    }

    @Test
    fun `the disc is the shelf's default, three to a row`() {
        assertEquals(ShelfStyle.Cd, ShelfStyle.of(null))
        assertEquals(ShelfStyle.Cd, ShelfStyle.of("nonsense"))
        assertEquals(3, ShelfStyle.Cd.perRow)
        assertEquals(4, ShelfStyle.Cover.perRow)
        assertEquals(ShelfStyle.Cover, ShelfStyle.of("Cover"))
        // The settings keep the choice.
        val settings = SettingsStore.get(context)
        settings.setShelfStyle(ShelfStyle.Cover)
        assertEquals(ShelfStyle.Cover, settings.shelfStyle.value)
        settings.setShelfStyle(ShelfStyle.Cd)
        assertEquals(ShelfStyle.Cd, settings.shelfStyle.value)
    }

    @Test
    fun `the whole shelf reaches the oldest listen`() {
        val old = listen("o1", yid("g", 1), "아주 오래된 곡", album = "옛 앨범", at = now - 900 * day)
        val recent = listen("o2", yid("g", 2), "요즘 곡", album = "새 앨범", at = now - 2 * day)
        assertEquals(0L, MomentShelf.startOf(ShelfRange.All, now))
        val all = MomentShelf.albums(listOf(old, recent), ShelfRange.All, now)
        assertEquals(2, all.size)
        // A month-long shelf still leaves the old record out.
        assertEquals(1, MomentShelf.albums(listOf(old, recent), ShelfRange.Month1, now).size)
    }

    // ------------------------------------------------------------------
    // 4. The years, back to the nineties
    // ------------------------------------------------------------------

    @Test
    fun `the year picker reaches the nineties`() {
        val years = TimeMachine.years()
        assertEquals(1990, years.last())
        assertTrue(1995 in years)
        assertTrue(2005 in years)
        assertEquals(years.sortedDescending(), years)
        val decades = TimeMachine.decades(years)
        assertEquals(listOf(2020, 2010, 2000, 1990), decades)
        assertEquals(10, TimeMachine.yearsIn(years, 1990).size)
        assertEquals("1990년대", TimeMachine.decadeLabel(1990))
        // The same clock gives the same list.
        assertEquals(TimeMachine.years(now = now), TimeMachine.years(now = now))
    }

    // ------------------------------------------------------------------
    // 5. The diary
    // ------------------------------------------------------------------

    @Test
    fun `a diary is written, edited and deleted`() {
        DiaryStore.reset()
        val store = DiaryStore.get(context)
        val key = "a:봄|가수a"
        assertNull(store.entry(key))

        val written = store.save(key, "  첫눈 오는 날 들었던 노래  ", "봄", "가수A")
        assertNotNull(written)
        assertEquals("첫눈 오는 날 들었던 노래", written!!.text)
        assertEquals("봄", written.title)
        assertTrue(store.has(key))
        assertEquals(setOf(key), store.keys())
        assertEquals(1, store.count)

        Thread.sleep(5)
        val edited = store.save(key, "다시 들어도 좋다", "봄", "가수A")
        assertNotNull(edited)
        assertEquals("다시 들어도 좋다", edited!!.text)
        assertTrue(edited.updatedAt >= written.updatedAt)

        // A note longer than the line allowed is cut, not refused.
        val long = store.save(key, "가".repeat(DiaryStore.MAX_LEN + 40))
        assertEquals(DiaryStore.MAX_LEN, long!!.text.length)

        store.delete(key)
        assertNull(store.entry(key))
        assertEquals(0, store.count)
        // Saving an empty line is the same as deleting it.
        store.save(key, "적었다가")
        assertTrue(store.has(key))
        store.save(key, "   ")
        assertFalse(store.has(key))
    }

    @Test
    fun `a diary is still there when the store is opened again`() {
        DiaryStore.reset()
        val key = "a:여름|가수b"
        DiaryStore.get(context).save(key, "여름밤에 계속 들었다", "여름", "가수B")
        // Let the write lane finish before the file is read again.
        val file = java.io.File(context.filesDir, "moment_diary.json")
        repeat(50) {
            if (file.exists()) return@repeat
            Thread.sleep(10)
        }
        DiaryStore.reset()
        val reopened = DiaryStore.get(context)
        assertEquals("여름밤에 계속 들었다", reopened.entry(key)?.text)
        assertEquals("여름", reopened.entry(key)?.title)
    }

    // ------------------------------------------------------------------
    // 6. The banner's turn on a big screen
    // ------------------------------------------------------------------

    @Test
    fun `the tablet banner turns by a page of two cards`() {
        // A tablet row shows two cards, so a turn is two cards, and the last page wraps.
        assertEquals(2, HomeBanner.nextPage(0, 5, 2))
        assertEquals(4, HomeBanner.nextPage(2, 5, 2))
        assertEquals(1, HomeBanner.nextPage(4, 5, 2))
        // Two cards are one page: there is nothing to turn to.
        assertEquals(0, HomeBanner.nextPage(0, 2, 2))
    }
}
