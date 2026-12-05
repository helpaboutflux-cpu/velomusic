package com.velomusic.app

import com.velomusic.app.data.Listening
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.Translate
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.ui.Thumbs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * What 1.3.0 adds that can be checked without a screen: the catalogue search and its
 * matching, the lyric translation parsing, the artwork upgrade that fixes the
 * notification, and the listening statistics.
 */
class V130Test {

    // ---- iTunes catalogue ------------------------------------------------

    @Test
    fun itunesSearchParsesSongsWithSharpCovers() {
        val json = """
            {"resultCount":2,"results":[
              {"trackId":111,"trackName":"밤편지","artistName":"아이유","collectionName":"Palette",
               "artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/x/100x100bb.jpg",
               "trackTimeMillis":258000,"trackExplicitness":"notExplicit"},
              {"trackId":222,"trackName":"Ditto","artistName":"NewJeans",
               "artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/y/100x100bb.jpg",
               "trackTimeMillis":185000,"trackExplicitness":"explicit"}
            ]}
        """.trimIndent()
        val songs = ITunes.parse(json)
        assertEquals(2, songs.size)
        assertEquals("itunes:111", songs[0].id)
        assertEquals("밤편지", songs[0].title)
        assertEquals("아이유", songs[0].artist)
        assertEquals("Palette", songs[0].album)
        assertEquals(258L, songs[0].durationSec)
        assertTrue(songs[0].thumbnail!!.contains("600x600bb"))
        assertTrue(songs[0].needsMatch)
        assertEquals("밤편지 아이유", songs[0].match)
        assertTrue(songs[1].explicit)
        assertNull(ITunes.parse("not json").firstOrNull())
    }

    @Test
    fun itunesArtworkRaisesTheSquareSize() {
        assertEquals(
            "https://x/600x600bb.jpg",
            ITunes.artwork("https://x/100x100bb.jpg")
        )
        assertEquals("https://x/1200x1200.jpg", ITunes.artwork("https://x/100x100.jpg", 1200))
        assertNull(ITunes.artwork(""))
    }

    @Test
    fun storefrontFallsBackToTheUsCatalogue() {
        // The KR storefront answers nothing, so its call is dropped after the first miss.
        assertEquals(listOf("KR", "US"), ITunes.storefronts(null))
        assertEquals(listOf("US"), ITunes.storefronts(false))
        assertEquals(listOf("KR", "US"), ITunes.storefronts(true))
        assertTrue(ITunes.searchUrl("IU", 5, "US").contains("country=US"))
    }

    @Test
    fun matchingPrefersTheOfficialAudioOverALookalike() {
        val song = Track(
            id = "itunes:1",
            title = "밤편지",
            artist = "아이유",
            durationSec = 258,
            match = "밤편지 아이유"
        )
        val official = Track(
            id = "aaaaaaaaaaa",
            title = "아이유 (IU) - 밤편지 (Official Audio)",
            artist = "아이유 - Topic",
            durationSec = 258,
            kind = TrackKind.VIDEO
        )
        val cover = Track(
            id = "bbbbbbbbbbb",
            title = "밤편지 cover",
            artist = "Some Cover Channel",
            durationSec = 259,
            kind = TrackKind.VIDEO
        )
        val other = Track(
            id = "ccccccccccc",
            title = "완전히 다른 노래",
            artist = "다른 가수",
            durationSec = 200,
            kind = TrackKind.VIDEO
        )
        assertTrue(ITunes.matchScore(song, official) > ITunes.matchScore(song, cover))
        val picked = ITunes.pick(song, listOf(cover, other, official))
        assertNotNull(picked)
        assertEquals("aaaaaaaaaaa", picked!!.id)
        // The catalogue keeps its own title and cover; only the stream id changes.
        assertEquals("밤편지", picked.title)
        assertFalse(picked.needsMatch)
    }

    @Test
    fun matchingRejectsAShortOrAnotherSong() {
        val song = Track(id = "itunes:9", title = "Ditto", artist = "NewJeans", durationSec = 185)
        val short = Track(
            id = "ddddddddddd",
            title = "Ditto challenge",
            artist = "NewJeans",
            durationSec = 20,
            kind = TrackKind.SHORT
        )
        val wrong = Track(id = "eeeeeeeeeee", title = "Hype Boy", artist = "NewJeans")
        assertNull(ITunes.pick(song, listOf(short, wrong)))
    }

    @Test
    fun musicSearchStylePrefersTopicAndAudioTitles() {
        val topic = Track("a", "밤편지", "아이유 - Topic", durationSec = 258, kind = TrackKind.VIDEO)
        val reaction = Track("b", "밤편지 reaction", "리액션 채널", durationSec = 700, kind = TrackKind.VIDEO)
        val hourLoop = Track("c", "밤편지 1시간", "loop", durationSec = 3600, kind = TrackKind.VIDEO)
        val lyrics = Track("d", "밤편지 [가사/Lyrics]", "웅키", durationSec = 254, kind = TrackKind.VIDEO)
        assertTrue(YouTubeSource.musicScore(topic) > YouTubeSource.musicScore(reaction))
        assertTrue(YouTubeSource.musicScore(topic) > YouTubeSource.musicScore(hourLoop))
        assertTrue(YouTubeSource.musicScore(topic) > YouTubeSource.musicScore(lyrics))
    }

    // ---- translation -----------------------------------------------------

    @Test
    fun translateParsesSentenceChunks() {
        val json = """[[["너와 나는 ","You and I, ",null,null,10],["끝없는 밤을 쫓아","we chase the endless night",null,null,10]],null,"en"]"""
        assertEquals("너와 나는 끝없는 밤을 쫓아", Translate.parseResponse(json))
        assertNull(Translate.parseResponse("nope"))
    }

    @Test
    fun translatedBatchesKeepTheirOrder() {
        val json = """[["너와 나","en"],["우리는 끝없는 밤을 쫓아","en"],["매 심장 박동마다","en"]]"""
        assertEquals(
            listOf("너와 나", "우리는 끝없는 밤을 쫓아", "매 심장 박동마다"),
            Translate.parseBatch(json)
        )
        assertNull(Translate.parseBatch("nope"))
        val url = Translate.batchEndpoint(listOf("a b", "c d"))
        assertTrue(url.contains("&q=a+b&q=c+d"))
        assertEquals(
            "끝없는 밤",
            Translate.parseMyMemory("""{"responseData":{"translatedText":"끝없는 밤"},"responseStatus":200}""")
        )
        assertNull(Translate.parseMyMemory("""{"responseStatus":429}"""))
        assertEquals("ja", Translate.guessSource("夜を駆ける"))
        assertEquals("en", Translate.guessSource("chase the night"))
    }

    @Test
    fun translationSkipsKoreanAndBlankLines() {
        assertTrue(Translate.isMostlyKorean("너와 나, 우리는 끝없는 밤을 쫓아"))
        assertFalse(Translate.isMostlyKorean("Luv it luv it"))
        assertFalse(Translate.needsTranslation("♪"))
        assertFalse(Translate.needsTranslation("   "))
        assertTrue(Translate.needsTranslation("You and I, we chase the endless night"))
        assertTrue(Translate.endpoint("a b").contains("q=a+b"))
        assertEquals("You and I, we chase the endless night", Translate.key("  You  and I, we chase the endless night "))
    }

    // ---- artwork ---------------------------------------------------------

    @Test
    fun notificationArtworkIsRaisedToAFullSizeStill() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj",
            Thumbs.highRes("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj")
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj",
            Thumbs.highRes("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj")
        )
        assertEquals(
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg",
            Thumbs.highRes("https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg")
        )
        assertNull(Thumbs.highRes(null))
        // The ladder steps down so a video without an HD still still shows one.
        assertEquals(
            listOf(
                "https://i.ytimg.com/vi/abc/maxresdefault.jpg",
                "https://i.ytimg.com/vi/abc/sddefault.jpg",
                "https://i.ytimg.com/vi/abc/hqdefault.jpg"
            ),
            Thumbs.ladder("https://i.ytimg.com/vi/abc/mqdefault.jpg")
        )
    }

    @Test
    fun avatarUrlsGetACircleSizedSquare() {
        assertEquals(
            "https://yt3.ggpht.com/x=s512-c-k-c0x00ffffff-no-rj",
            Thumbs.highRes("https://yt3.ggpht.com/x=s88-c-k-c0x00ffffff-no-rj")
        )
    }

    @Test
    fun protocolRelativeAvatarsBecomeHttps() {
        assertEquals("https://yt3.ggpht.com/x", InnerTube.normalizeImage("//yt3.ggpht.com/x"))
        assertEquals("https://yt3.ggpht.com/x", InnerTube.normalizeImage("http://yt3.ggpht.com/x"))
        assertEquals("https://yt3.ggpht.com/x", InnerTube.normalizeImage("https://yt3.ggpht.com/x"))
        assertNull(InnerTube.normalizeImage("  "))
    }

    // ---- listening statistics -------------------------------------------

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
        }.timeInMillis

    @Test
    fun statisticsAggregateRealListens() {
        val events = listOf(
            PlayEvent("1", "v1", "밤편지", "아이유", null, at(2026, 12, 5, 20), 180_000),
            PlayEvent("2", "v2", "Ditto", "NewJeans", null, at(2026, 12, 5, 21), 120_000),
            PlayEvent("3", "v1", "밤편지", "아이유", null, at(2026, 12, 6, 21), 240_000),
            PlayEvent("4", "v3", "Hype Boy", "NewJeans", null, at(2026, 12, 6, 8), 60_000),
            // Zero is not a listen: it must not skew the weekday counts.
            PlayEvent("5", "v4", "건너뛴 곡", "누군가", null, at(2026, 12, 6, 12), 0)
        )
        val stats = Listening.aggregate(events)
        assertEquals(600_000L, stats.totalMs)
        assertEquals(4, stats.plays)
        assertEquals(3, stats.trackCount)
        assertEquals(2, stats.artistCount)
        assertEquals(2, stats.distinctDays)
        assertEquals("아이유", stats.topArtists.first().name)
        assertEquals(420_000L, stats.topArtists.first().ms)
        assertEquals("밤편지", stats.topTracks.first().name)
        // 2026-12-05 is a Saturday (index 5, Monday = 0).
        assertEquals(5, stats.topWeekday)
        assertEquals(300_000L, stats.byWeekday[5])
        assertEquals(300_000L, stats.byWeekday[6])
        assertEquals(21, stats.topHourStart)
        assertEquals(360_000L, stats.byHour[21])
        assertEquals("10분", Listening.durationLabel(stats.totalMs))
        assertEquals("저녁", stats.timeOfDayLabel())
        assertFalse(stats.isEmpty)
    }

    @Test
    fun emptyStatisticsStayEmpty() {
        val stats = Listening.aggregate(emptyList())
        assertTrue(stats.isEmpty)
        assertEquals(0L, stats.totalMs)
        assertEquals("", stats.weekdayLabel())
    }

    @Test
    fun listenEventsRoundTripThroughJson() {
        val event = PlayEvent.begin(
            Track("vid", "곡", "가수", thumbnail = "https://x/y.jpg"),
            at = at(2026, 12, 5, 20)
        )
        val parsed = PlayEvent.fromJson(event.toJson())
        assertEquals(event.trackId, parsed.trackId)
        assertEquals(event.title, parsed.title)
        assertEquals(event.artist, parsed.artist)
        assertEquals(event.startedAt, parsed.startedAt)
        assertEquals(event.id, parsed.id)
        assertNotEquals("", parsed.id)
    }

    @Test
    fun weekdayIndexStartsOnMonday() {
        val monday = Calendar.getInstance().apply {
            clear()
            set(2026, 11, 7, 9, 0, 0) // 2026-12-07, a Monday
        }
        assertEquals(0, Listening.weekdayIndex(monday))
        val sunday = Calendar.getInstance().apply {
            clear()
            set(2026, 11, 6, 9, 0, 0) // 2026-12-06, a Sunday
        }
        assertEquals(6, Listening.weekdayIndex(sunday))
    }
}
