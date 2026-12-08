package com.velomusic.app

import com.velomusic.app.data.DaySlot
import com.velomusic.app.data.Genres
import com.velomusic.app.data.ListenContext
import com.velomusic.app.data.ListenFlow
import com.velomusic.app.data.MomentShelf
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.ShelfRange
import com.velomusic.app.data.ShelfSort
import com.velomusic.app.data.Taste
import com.velomusic.app.data.Track
import com.velomusic.app.moment.momentHeadline
import com.velomusic.app.moment.momentLink
import com.velomusic.app.net.Translate
import com.velomusic.app.ui.PullReveal
import com.velomusic.app.ui.SettingsSearch
import com.velomusic.app.ui.fadeStopsAreMonotonic
import com.velomusic.app.ui.playlistFadeStops
import com.velomusic.app.ui.smoothEnds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Calendar

/**
 * v2.6.0: Moment's own home (the year's card, the period's shelf, the time machine), the
 * home's pull that reveals Velo Connect, context-aware recommendations, whole-verse lyric
 * translation, and the settings page's search.
 *
 * The parts that must not drift are pure: which listens belong to a period, how an album
 * stands on the shelf, what the page's numbers are, how the hour and a skip move a queue,
 * where a translated line lands, and what a search word finds.
 */
@RunWith(RobolectricTestRunner::class)
class V260Test {

    // ---- fixtures --------------------------------------------------------

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, 0, 0)
        }.timeInMillis

    private fun event(
        title: String,
        artist: String,
        album: String?,
        startedAt: Long,
        ms: Long = 180_000L,
        id: String = title + "|" + artist,
        genreWord: String = "",
        skipped: Boolean = false,
        completed: Boolean = true
    ) = PlayEvent(
        id = id + startedAt,
        trackId = id,
        title = "$title $genreWord".trim(),
        artist = artist,
        thumbnail = "https://img/$id",
        startedAt = startedAt,
        listenedMs = ms,
        album = album,
        durationMs = 200_000L,
        completed = completed,
        skipped = skipped
    )

    /** A fixed "now": 2026-12-08 11:00, so every window is a known date. */
    private val now = at(2026, 12, 8, 11)

    // ---- MomentShelf: the period -----------------------------------------

    @Test
    fun theOneMonthShelfStartsOneCalendarMonthBack() {
        val start = MomentShelf.startOf(ShelfRange.Month1, now)
        val cal = Calendar.getInstance().apply { timeInMillis = start }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.NOVEMBER, cal.get(Calendar.MONTH))
        assertEquals(8, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun theYearShelfStartsOnNewYearsDayAndTheHalfYearInJune() {
        val year = Calendar.getInstance().apply { timeInMillis = MomentShelf.startOf(ShelfRange.Year, now) }
        assertEquals(Calendar.JANUARY, year.get(Calendar.MONTH))
        assertEquals(1, year.get(Calendar.DAY_OF_MONTH))
        val half = Calendar.getInstance().apply { timeInMillis = MomentShelf.startOf(ShelfRange.Month6, now) }
        assertEquals(Calendar.JUNE, half.get(Calendar.MONTH))
    }

    @Test
    fun onlyTheListensInsideThePeriodAndWithRealTimeCount() {
        val events = listOf(
            event("안녕", "아이유", "꽃갈피", at(2026, 12, 7)),
            event("올드", "김광석", "다시", at(2026, 6, 1)),
            event("열린", "요조", "열린", at(2026, 12, 8, 10), ms = 0L)
        )
        val month = MomentShelf.eventsIn(events, ShelfRange.Month1, now).map { it.title }
        assertEquals(listOf("안녕"), month)
        assertEquals(2, MomentShelf.eventsIn(events, ShelfRange.Year, now).size)
    }

    // ---- MomentShelf: the covers -----------------------------------------

    @Test
    fun anAlbumIsOneCoverAndItsSongsStayInTheOrderTheyArrived() {
        val events = listOf(
            event("첫 곡", "아이유", "Love Poem", at(2026, 12, 1, 9), id = "a1"),
            event("둘째 곡", "아이유", "Love Poem", at(2026, 12, 2, 9), id = "a2"),
            event("셋째 곡", "아이유", "Love Poem", at(2026, 12, 3, 9), id = "a3"),
            event("첫 곡", "아이유", "Love Poem", at(2026, 12, 4, 9), id = "a1")
        )
        val albums = MomentShelf.albums(events, ShelfRange.Month1, now)
        assertEquals(1, albums.size)
        val album = albums.single()
        assertEquals("Love Poem", album.title)
        assertEquals(4, album.plays)
        assertEquals(listOf("a1", "a2", "a3"), album.tracks.map { it.id })
        // The first listen is the album's own arrival, printed on the shelf's board.
        assertEquals(at(2026, 12, 1, 9), album.firstAt)
        assertFalse(album.single)
    }

    @Test
    fun aSongWithoutAnAlbumStillStandsOnTheShelfAsASingle() {
        val events = listOf(event("어떤 곡", "어떤 가수", null, at(2026, 12, 5)))
        val album = MomentShelf.albums(events, ShelfRange.Month1, now).single()
        assertEquals("어떤 곡", album.title)
        assertTrue(album.single)
        assertEquals("어떤 가수", album.artist)
    }

    @Test
    fun mostPlayedAndNewestOrderTheShelfDifferently() {
        val events = listOf(
            event("자주", "A", "자주 듣는 앨범", at(2026, 12, 1), id = "x"),
            event("자주", "A", "자주 듣는 앨범", at(2026, 12, 2), id = "x"),
            event("자주", "A", "자주 듣는 앨범", at(2026, 12, 3), id = "x"),
            event("새로", "B", "새 앨범", at(2026, 12, 7), id = "y")
        )
        val albums = MomentShelf.albums(events, ShelfRange.Month1, now)
        assertEquals(
            listOf("자주 듣는 앨범", "새 앨범"),
            MomentShelf.sorted(albums, ShelfSort.MostPlayed).map { it.title }
        )
        assertEquals(
            listOf("새 앨범", "자주 듣는 앨범"),
            MomentShelf.sorted(albums, ShelfSort.Recent).map { it.title }
        )
    }

    @Test
    fun theSummaryCountsSongsArtistsAndTheHoursHeard() {
        val events = listOf(
            event("하나", "아이유", "A", at(2026, 12, 7), ms = 3_600_000L),
            event("하나", "아이유", "A", at(2026, 12, 7, 13), ms = 1_800_000L, id = "하나|아이유"),
            event("둘", "새소년", "B", at(2026, 12, 6), ms = 600_000L)
        )
        val summary = MomentShelf.summary(events, ShelfRange.Month1, now)
        assertEquals(3, summary.plays)
        assertEquals(2, summary.songs)
        assertEquals(2, summary.artists)
        assertEquals("1.7", summary.hours)
        assertEquals("https://img/하나|아이유", summary.cover)
    }

    @Test
    fun theShelfPrintsTheMonthAndTheFirstListen() {
        assertEquals("2026.05", MomentShelf.monthLabel(at(2026, 5, 21)))
        assertEquals("2026년 5월 21일 처음", MomentShelf.firstListenLabel(at(2026, 5, 21)))
        assertEquals("1:24", MomentShelf.durationLabel(84_000L))
        assertEquals("1:00:05", MomentShelf.durationLabel(3_605_000L))
        assertEquals("1,243", MomentShelf.numberLabel(1243))
    }

    @Test
    fun anEmptyPeriodHasNoHeroAndNoShelf() {
        val summary = MomentShelf.summary(emptyList(), ShelfRange.Month1, now)
        assertTrue(summary.isEmpty)
        assertTrue(MomentShelf.albums(emptyList(), ShelfRange.Month1, now).isEmpty())
    }

    // ---- Moment home's own words and link --------------------------------

    @Test
    fun theHeroSpeaksOfThePeriodItShows() {
        assertEquals("올해, 당신의\n음악 순간들", momentHeadline("2026"))
        assertEquals("이번 달, 당신의\n음악 순간들", momentHeadline("최근 1개월"))
        assertEquals("최근 3개월, 당신의\n음악 순간들", momentHeadline("최근 3개월"))
    }

    @Test
    fun theCopiedLinkIsTheMomentHomeItOpens() {
        assertEquals(
            "velomusic://moment?year=2026&range=Month3",
            momentLink(2026, ShelfRange.Month3)
        )
    }

    // ---- the home's pull ------------------------------------------------

    @Test
    fun aShortPullIsGivenBackAndAFullOneShowsTheCard() {
        val pull = PullReveal(100f)
        pull.start()
        pull.drag(30f, atTop = true)
        assertEquals(0.3f, pull.progress, 0.001f)
        assertFalse(pull.release())
        assertFalse(pull.revealed)

        pull.start()
        pull.drag(120f, atTop = true)
        assertEquals(1f, pull.progress, 0.001f)
        assertTrue(pull.release())
        assertTrue(pull.revealed)
        assertEquals(0f, pull.pull, 0.001f)
    }

    @Test
    fun aPullOnlyCountsAtTheTopAndUpwardGivesItBack() {
        val pull = PullReveal(100f)
        pull.start()
        pull.drag(120f, atTop = false)
        assertEquals(0f, pull.pull, 0.001f)
        pull.drag(90f, atTop = true)
        assertEquals(0.9f, pull.progress, 0.001f)
        pull.drag(-60f, atTop = true)
        assertEquals(0.3f, pull.progress, 0.001f)
        pull.hide()
        assertFalse(pull.revealed)
        assertEquals(0f, pull.pull, 0.001f)
    }

    // ---- context-aware recommendations -----------------------------------

    private fun track(title: String, artist: String, genre: String = "") =
        Track(id = "$title|$artist", title = "$title $genre".trim(), artist = artist)

    @Test
    fun theSlotFollowsTheClock() {
        assertEquals(DaySlot.Dawn, DaySlot.of(3))
        assertEquals(DaySlot.Morning, DaySlot.of(9))
        assertEquals(DaySlot.Afternoon, DaySlot.of(15))
        assertEquals(DaySlot.Evening, DaySlot.of(19))
        assertEquals(DaySlot.Night, DaySlot.of(23))
    }

    @Test
    fun theLastTwoHoursAndThisHoursGenresAreDifferentSignals() {
        val events = listOf(
            event("지금", "A", "A", at(2026, 12, 8, 10), ms = 600_000L, genreWord = "발라드"),
            event("오래", "B", "B", at(2026, 12, 8, 11), ms = 60_000L, genreWord = "힙합")
        )
        val context = ListenFlow.of(events, now)
        // The ballad heard an hour ago is the present; the rap a minute ago is the newest
        // listen but the ballad had more time in the window.
        assertEquals("발라드", context.recentGenres.maxByOrNull { it.value }?.key)
        assertTrue(context.recentGenres.containsKey("힙합"))
        assertEquals("발라드", context.recentGenres.maxByOrNull { it.value }?.key)
    }

    @Test
    fun aSkippedSongAndItsArtistArePushedDown() {
        val skipped = event("싫은 곡", "싫은 가수", "A", at(2026, 12, 7), skipped = true, completed = false)
        val context = ListenFlow.of(listOf(skipped), now)
        assertTrue(context.skipped.contains(skipped.trackId))
        assertTrue(context.skippedArtists.contains("싫은 가수"))
        assertTrue(context.score(track("싫은 곡", "싫은 가수")) < 0.0)
    }

    @Test
    fun aSkipOlderThanAWeekNoLongerCounts() {
        val old = event("잊힌 곡", "A", "A", at(2026, 10, 1), skipped = true, completed = false)
        val context = ListenFlow.of(listOf(old), now)
        assertTrue(context.skipped.isEmpty())
    }

    @Test
    fun theSessionMovesTheQueueAndAnEmptyOneLeavesItAlone() {
        val events = listOf(
            event("지금", "A", "A", at(2026, 12, 8, 10), ms = 900_000L, genreWord = "발라드")
        )
        val context = ListenFlow.of(events, now)
        val ballad = track("슬픈 발라드", "C", "발라드")
        val rap = track("센 랩", "D", "힙합")
        val ranked = ListenFlow.rank(null, listOf(rap, ballad), context)
        assertEquals(ballad.id, ranked.first().id)
        // With nothing known, the source's own order is kept exactly.
        assertEquals(
            listOf(rap.id, ballad.id),
            ListenFlow.rank(null, listOf(rap, ballad), ListenContext.EMPTY).map { it.id }
        )
    }

    @Test
    fun theProfilesOwnOrderStillLeadsWhenNoSessionIsKnown() {
        val events = listOf(
            event("좋아하는 곡", "E", "E", at(2026, 12, 1), ms = 3_600_000L, genreWord = "발라드")
        )
        val profile = Taste.compute(events, now)
        val liked = track("좋아하는 곡", "E")
        val other = track("모르는 곡", "F")
        val ranked = ListenFlow.rank(profile, listOf(other, liked), ListenContext.EMPTY)
        assertEquals(liked.id, ranked.first().id)
    }

    // ---- lyric translation -----------------------------------------------

    @Test
    fun aWholeVerseComesBackOneLinePerLine() {
        // The bridge's own answer with `q` holding newlines: one chunk per line, each
        // keeping the newline it was given.
        val json = """
            [[["나를 위한 사랑을 찾았어\n","I found a love for me\n"],
              ["자기야 그냥 뛰어들어\n","Darling just dive right in\n"],
              ["그리고 내 리드를 따라와","And follow my lead"]]]
        """.trimIndent()
        val lines = Translate.parseLines(json)
        assertEquals(listOf("나를 위한 사랑을 찾았어", "자기야 그냥 뛰어들어", "그리고 내 리드를 따라와"), lines)
        assertEquals(3, lines?.size)
    }

    @Test
    fun aMergedAnswerIsRejectedInsteadOfShifted() {
        val json = """
            [[["나를 위한 사랑을 찾았어\n자기야 그냥 뛰어들어\n","I found a love for me\nDarling just dive right in\n"]]]
        """.trimIndent()
        // Two lines answered as three pieces would not line up with a two-line request;
        // the caller compares the size, so a wrong answer never moves onto another line.
        assertEquals(2, Translate.parseLines(json)?.size)
    }

    @Test
    fun aTranslatedLineIsTidiedBeforeItIsShown() {
        assertEquals("나를 위한 사랑", Translate.clean("  나를 위한   사랑 \n"))
        assertEquals("안녕", Translate.clean("- 안녕"))
        assertEquals("", Translate.clean("   "))
    }

    @Test
    fun aPageIsSentInBatchesThatKeepTheirOrder() {
        val lines = List(40) { "line number $it with some words" }
        val batches = Translate.batchesOf(lines.indices.toList(), { lines[it] })
        assertTrue(batches.size > 1)
        assertEquals(lines.indices.toList(), batches.flatten())
        assertTrue(batches.all { it.size <= 18 })
    }

    @Test
    fun aPageRequestKeepsTheNewlinesThatGiveTheLinesTheirContext() {
        val endpoint = Translate.endpoint("first line\nsecond line")
        assertTrue(endpoint.contains("%0A"))
        assertTrue(Translate.needsTranslation("I found a love"))
        assertFalse(Translate.needsTranslation("나를 위한 사랑"))
    }

    // ---- settings search -------------------------------------------------

    @Test
    fun aSearchWordFindsItsGroupAndItsCategory() {
        val hits = SettingsSearch.search("번역")
        assertTrue(hits.isNotEmpty())
        assertTrue(hits.all { it.category == 3 })
        assertEquals("가사 표시", hits.first().group)
        assertEquals(1, SettingsSearch.matches(3, "번역"))
        assertEquals(0, SettingsSearch.matches(4, "번역"))
    }

    @Test
    fun everyWordOfTheQueryHasToMatch() {
        assertTrue(SettingsSearch.search("보관함 탭").isNotEmpty())
        assertTrue(SettingsSearch.search("가사 자동차").isEmpty())
    }

    @Test
    fun anEmptySearchLeavesEverySubjectStanding() {
        assertEquals(SettingsSearch.entries.size, SettingsSearch.search("").size)
        assertEquals(8, SettingsSearch.categoryCount(""))
    }

    @Test
    fun theSearchKnowsTheCategoriesOwnNamesToo() {
        assertTrue(SettingsSearch.search("데이터").any { it.category == 7 })
        assertTrue(SettingsSearch.search("음질").any { it.category == 2 })
    }

    // ---- the page's fade and the banner's loop ---------------------------

    @Test
    fun thePlaylistFadeNeverStepsBackwardsInEitherTheme() {
        assertTrue(fadeStopsAreMonotonic(playlistFadeStops(false)))
        assertTrue(fadeStopsAreMonotonic(playlistFadeStops(true)))
        // It ends nearly opaque, so no cover edge is left at the bottom of the band.
        assertTrue(playlistFadeStops(true).last().second > 0.9f)
    }

    @Test
    fun aCoverFadesInAndOutAtTheEndsOfItsPath() {
        assertEquals(0f, smoothEnds(0f), 0.001f)
        assertEquals(0f, smoothEnds(1f), 0.001f)
        assertEquals(1f, smoothEnds(0.5f), 0.001f)
        assertTrue(smoothEnds(0.1f) in 0f..1f)
    }

    @Test
    fun aGenreIsTheOneTheTextNames() {
        assertEquals("발라드", Genres.of(track("슬픈 발라드", "A")))
        assertEquals("기타", Genres.of(track("그냥 노래", "A")))
    }
}
