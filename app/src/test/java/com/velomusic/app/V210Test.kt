package com.velomusic.app

import com.velomusic.app.data.ArtistCatalog
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.HomeBanner
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.ui.HeroStats
import com.velomusic.app.ui.SettingsSpec
import com.velomusic.app.ui.StickyTitle
import com.velomusic.app.ui.heroSlides
import com.velomusic.app.ui.mixRows
import com.velomusic.app.ui.releasedLabel
import com.velomusic.app.ui.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.util.Calendar

/**
 * v2.1.0: the home's own banner, the sticky title, and the artist page re-cut.
 *
 * Every rule that decides what the listener sees is a pure function, so it is checked here
 * without a phone: which cards the banner may hold, what a card's key does, which title the
 * sticky header carries, which songs count as an artist's discography, which of them is the
 * newest, who sits beside the artist, and what the artist mix is made of.
 */
class V210Test {

    private fun track(
        id: String,
        title: String,
        artist: String,
        album: String? = null,
        released: Long = 0L,
        kind: TrackKind = TrackKind.MUSIC,
        channel: String? = null
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        releasedAt = released,
        kind = kind,
        sourceChannel = channel
    )

    private fun playlist(id: String, name: String, tracks: List<Track>, at: Long = 0L) =
        Playlist(id = id, name = name, tracks = tracks, createdAt = at, updatedAt = at)

    // ---- the home banner -------------------------------------------------

    @Test
    fun aFreshInstallShowsTheCardsTheListenerNamed() {
        // v2.11.0 added the door to new songs as a default card, right behind the mix: the
        // listener asked for 새로 들어보기 in the banner as well as on the home.
        assertEquals(listOf("mix", "fresh", "playlists", "stats"), HomeBanner.parse(null))
        assertEquals(listOf("mix", "fresh", "playlists", "stats"), HomeBanner.parse(""))
        // A banner that was already chosen by hand keeps exactly what it had, plus the new
        // card, in the banner's own order.
        assertEquals(listOf("mix", "fresh", "stats"), HomeBanner.withFresh(HomeBanner.parse("mix,stats")))
    }

    @Test
    fun everythingOffIsKeptApartFromAFreshInstall() {
        val stored = HomeBanner.encode(emptyList())
        assertEquals("-", stored)
        assertTrue(HomeBanner.parse(stored).isEmpty())
    }

    @Test
    fun aSwitchAddsAndRemovesOneKind() {
        val on = HomeBanner.toggle("mix", HomeBanner.STATS, true)
        assertTrue(HomeBanner.parse(on).contains(HomeBanner.STATS))
        val off = HomeBanner.toggle(on, HomeBanner.MIX, false)
        assertFalse(HomeBanner.parse(off).contains(HomeBanner.MIX))
        // Turning everything off one by one reaches the sentinel, not an empty string.
        var raw: String? = "mix"
        raw = HomeBanner.toggle(raw, HomeBanner.MIX, false)
        assertEquals("-", raw)
    }

    @Test
    fun onlyKnownKindsAreReadAndTheOrderIsTheBannersOwn() {
        assertEquals(
            listOf(HomeBanner.MIX, HomeBanner.STATS),
            HomeBanner.parse("stats,unknown,mix")
        )
        assertEquals(
            listOf(HomeBanner.MIX, HomeBanner.PLAYLISTS, HomeBanner.STATS, HomeBanner.CURATED),
            HomeBanner.order(listOf("curated", "stats", "playlists", "mix"))
        )
    }

    @Test
    fun theBannerIsBuiltInOrderAndStopsAtSix() {
        val mix = playlist("m1", "오늘의 믹스", listOf(track("a1", "한 곡", "가수", released = 1L)))
        val mine = listOf(
            playlist("p1", "첫 목록", listOf(track("b1", "둘", "가수")), 300),
            playlist("p2", "둘째 목록", listOf(track("b2", "셋", "가수")), 200),
            playlist("p3", "셋째 목록", listOf(track("b3", "넷", "가수")), 100)
        )
        val curated = listOf(
            BrowseCard("ytpl:1", "큐레이션 1", "12곡", null, "PLAYLIST"),
            BrowseCard("ytpl:2", "큐레이션 2", "10곡", null, "PLAYLIST"),
            BrowseCard("ytpl:3", "큐레이션 3", "9곡", null, "PLAYLIST")
        )
        val deck = heroSlides(
            ids = listOf("mix", "playlists", "stats", "curated"),
            mix = mix,
            playlists = mine,
            curated = curated,
            stats = HeroStats(monthLabel = "12월", plays = 42, hours = "3.5", artists = 7)
        )
        assertEquals(6, deck.size)
        assertEquals("오늘의 나만의 믹스", deck[0].badge)
        assertTrue(deck[0].playable)
        // 내 플레이리스트 is two cards, the most recently touched first.
        assertEquals("첫 목록", deck[1].title)
        assertEquals("둘째 목록", deck[2].title)
        assertEquals("pl:p2", deck[2].id)
        // The month's numbers are a page, not a queue.
        assertEquals("청취 통계", deck[3].badge)
        assertTrue(deck[3].opensStats)
        assertFalse(deck[3].playable)
        // Curated cards fill what is left of the six.
        assertEquals("큐레이션", deck[4].badge)
        assertEquals(6, deck.size)
    }

    @Test
    fun aMonthWithNoListensHasNoStatisticsCard() {
        val deck = heroSlides(
            ids = listOf("stats"),
            mix = null,
            stats = HeroStats(monthLabel = "12월", plays = 0, hours = "0.0", artists = 0)
        )
        assertTrue(deck.isEmpty())
    }

    @Test
    fun theDayMixIsNeverListedAsOneOfTheListenersPlaylists() {
        val mix = playlist("mix_2026-12-07", "오늘의 믹스 (12월 7일)", listOf(track("a1", "한 곡", "가수")))
        val deck = heroSlides(
            ids = listOf("playlists"),
            mix = null,
            playlists = listOf(
                mix,
                playlist("p1", "내 목록", listOf(track("b1", "한 곡", "가수"))),
                // A list with nothing in it cannot play, so it is not a banner card.
                playlist("p2", "빈 목록", emptyList())
            )
        )
        assertEquals(1, deck.size)
        assertEquals("p1", deck[0].id.removePrefix("pl:"))
    }

    // ---- the sticky title ------------------------------------------------

    @Test
    fun eachPageCarriesItsOwnNameInTheStickyHeader() {
        assertEquals("Home", StickyTitle.of("Home", null))
        assertEquals("검색", StickyTitle.of("검색", null))
        assertEquals("아이유", StickyTitle.of("Home", Route.Artist("아이유")))
        assertEquals("설정", StickyTitle.of("Home", Route.Settings))
        assertEquals("통계", StickyTitle.of("Home", Route.Stats))
        assertEquals("TOP 100 차트", StickyTitle.of("Home", Route.Top100))
        assertEquals("좋아요", StickyTitle.of("Home", Route.SavedList("liked", "all")))
        assertEquals("최근 기록", StickyTitle.of("Home", Route.SavedList("history", "all")))
        assertEquals("빠르게 선택", StickyTitle.of("Home", Route.BrowseList("quick")))
    }

    @Test
    fun aPlaylistKeepsItsNameWhenItsTileWasRenamed() {
        assertEquals(
            "출근길",
            StickyTitle.of("Home", Route.LocalPlaylist("p1")) { id -> if (id == "p1") "출근길" else null }
        )
        // A playlist that is not in the library any more still names itself, quietly.
        assertEquals("재생목록", StickyTitle.of("Home", Route.LocalPlaylist("gone")) { null })
    }

    // ---- the artist page ------------------------------------------------

    @Test
    fun theNewestSongsComeFirstAndUndatedRowsNeverDo() {
        val old = track("i1", "옛 곡", "가수", released = 1_600_000_000_000L)
        val new = track("i2", "새 곡", "가수", released = 1_760_000_000_000L)
        val unknown = track("i3", "날짜 없음", "가수")
        val latest = ArtistCatalog.latest(listOf(old, unknown, new), limit = 3)
        assertEquals(listOf("i2", "i1"), latest.map { it.id })
    }

    @Test
    fun aDiscographyIsRecordingsOnly() {
        val catalogue = track("itunes:1", "노래", "가수")
        val topic = track("abcdefghijk", "노래", "가수 - Topic")
        val stage = track("lmnopqrstuv", "노래 (Live)", "가수", channel = "SBS Kpop")
        val video = track("wxyzabcd123", "노래 영상", "채널", kind = TrackKind.VIDEO)
        val local = track("local:1", "내 파일", "가수").copy(localPath = "/sdcard/a.mp3")
        val kept = ArtistCatalog.officialOnly(listOf(catalogue, topic, stage, video, local))
        assertEquals(listOf("itunes:1", "abcdefghijk", "local:1"), kept.map { it.id })
    }

    @Test
    fun theArtistsBesideThisOneComeFromRealListening() {
        val mine = track("a1", "노래", "가수")
        val together = track("b1", "다른 곡", "옆가수")
        val liked = track("c1", "또 곡", "좋아한가수")
        val stage = track("d1", "무대", "SBS Kpop")
        val library = LibraryState(
            favorites = listOf(mine, liked),
            playlists = listOf(playlist("p1", "목록", listOf(mine, together, stage)))
        )
        val similar = ArtistCatalog.similarArtists(
            artist = "가수",
            library = library,
            others = listOf(stage, track("e1", "피처링", "함께한가수"))
        )
        val names = similar.map { it.name }
        assertFalse(names.contains("가수"))
        assertFalse(names.contains("SBS Kpop"))
        assertTrue(names.contains("옆가수"))
        assertTrue(names.contains("좋아한가수"))
        assertTrue(names.contains("함께한가수"))
        // The playlist neighbour outranks the liked song and the search answer.
        assertEquals("옆가수", names.first())
    }

    @Test
    fun aMixStartsWithTheArtistAndNeverRepeatsASong() {
        val songs = listOf(
            track("a1", "한 곡", "가수"),
            track("a2", "두 곡", "가수")
        )
        val byNeighbour = track("b1", "옆 곡", "옆가수")
        val rows = mixRows(
            songs = songs,
            similarArtists = listOf("옆가수"),
            playlists = listOf(playlist("p1", "목록", listOf(byNeighbour, songs[0]))),
            limit = 10
        )
        assertEquals("한 곡", rows.first().title)
        assertEquals(3, rows.size)
        assertEquals(rows.map { it.id }.distinct().size, rows.size)
    }

    @Test
    fun aReleaseDateReadsAsTheMonthOrTheYear() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, 2)
            set(Calendar.DAY_OF_MONTH, 12)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
        }
        assertEquals("3월", releasedLabel(cal.timeInMillis))
        val old = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2019)
            set(Calendar.MONTH, 4)
            set(Calendar.DAY_OF_MONTH, 2)
        }
        assertEquals("2019년", releasedLabel(old.timeInMillis))
        assertNull(releasedLabel(0L))
    }

    @Test
    fun theStoreReleaseDateIsReadFromEitherShape() {
        assertEquals(
            ITunes.releaseMillis("2025-11-20T08:00:00Z"),
            ITunes.releaseMillis("2025-11-20")
        )
        assertTrue(ITunes.releaseMillis("2025-11-20T08:00:00Z") > 0L)
        assertEquals(0L, ITunes.releaseMillis(""))
        assertEquals(0L, ITunes.releaseMillis(null))
    }

    @Test
    fun aSavedSongKeepsItsReleaseDate() {
        val row = track("itunes:7", "노래", "가수", released = 1_760_000_000_000L)
        val back = Track.fromJson(JSONObject(row.toJson().toString()))
        assertEquals(1_760_000_000_000L, back.releasedAt)
        // An old row without the field reads as "unknown", not as 1970.
        val plain = JSONObject().put("id", "x").put("title", "t").put("artist", "a")
        assertEquals(0L, Track.fromJson(plain).releasedAt)
    }

    // ---- the settings' categories ---------------------------------------

    @Test
    fun theSettingsPageHasEightNamedCategories() {
        assertEquals(8, SettingsSpec.categories.size)
        assertEquals(SettingsSpec.categories.size, SettingsSpec.categories.distinct().size)
        assertNotNull(SettingsSpec.categories.firstOrNull { it.contains("홈") })
    }
}
