package com.velomusic.app

import com.velomusic.app.data.Moods
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.Charts
import com.velomusic.app.net.StreamingViews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.0.1's own pure rules: the Melon chart page, the Korean view count, the mood that
 * leads a search and a queue, and the chart's popular terms. None of these touch the
 * network or a device, so the test holds exactly the text and the numbers the app uses.
 */
class V201Test {

    private fun track(title: String, artist: String, album: String? = null): Track =
        Track(id = "$title-$artist", title = title, artist = artist, album = album, kind = TrackKind.MUSIC)

    // ---- Melon TOP 100 ---------------------------------------------------

    private val melonRow1 = """
        <tr class="lst50" id="lst50" data-song-no="602290711">
        <td><div class="wrap t_right"><input type="checkbox" value="602290711"></div></td>
        <td><div class="wrap t_center"><span class="rank ">1</span></div></td>
        <td><div class="wrap">
            <a href="/album/detail.htm?albumId=13744621" class="image_typeAll">
                <img src="https://cdnimg.melon.co.kr/cm2/album/images/137/44/621/13744621_20260617115134_500.jpg/melon/resize/120/quality/80/optimize" alt="x"/>
            </a>
        </div></td>
        <td><div class="wrap">
            <div class="wrap_song_info">
                <div class="ellipsis rank01"><span><a href="javascript:melon.play.playSong('1',602290711);" title="꿈꾸던 어른이 되었나요? 재생">꿈꾸던 어른이 되었나요?</a></span></div><br>
                <div class="ellipsis rank02"><a href="/artist/detail.htm?artistId=1" title="머무르">머무르</a></div>
            </div>
        </div></td>
        <td><div class="wrap"><div class="wrap_song_info"><div class="ellipsis rank03">
            <a href="/album/detail.htm?albumId=13744621">꿈꾸던 어른이 되었나요?</a>
        </div></div></div></td>
        </tr>
    """.trimIndent()

    private val melonRow2 = """
        <tr class="lst100" id="lst100" data-song-no="4277838">
        <td><div class="wrap t_center"><span class="rank ">2</span></div></td>
        <td><div class="wrap"><div class="wrap_song_info">
            <div class="ellipsis rank01"><span><a href="#">연애의 조건 (Love Options)</a></span></div>
            <div class="ellipsis rank02"><a href="#">베이식</a></div>
        </div></div></td>
        </tr>
    """.trimIndent()

    @Test
    fun melonPageBecomesRows() {
        val rows = Charts.parseMelon(melonRow1 + melonRow2, 100)
        assertEquals(2, rows.size)
        assertEquals("꿈꾸던 어른이 되었나요?", rows[0].title)
        assertEquals("머무르", rows[0].artist)
        assertEquals("꿈꾸던 어른이 되었나요?", rows[0].album)
        assertEquals("melon:602290711", rows[0].id)
        assertEquals("꿈꾸던 어른이 되었나요? 머무르", rows[0].match)
        // The album picture is asked for at its full size, not the 120px list thumbnail.
        assertTrue(rows[0].thumbnail!!.contains("13744621_20260617115134_500.jpg"))
        assertTrue(!rows[0].thumbnail!!.contains("/melon/resize/"))
        assertEquals("연애의 조건 (Love Options)", rows[1].title)
        assertEquals("베이식", rows[1].artist)
    }

    @Test
    fun melonPageWithoutRowsIsEmpty() {
        assertEquals(0, Charts.parseMelon("<html><body>차트 점검 중</body></html>").size)
        assertEquals(0, Charts.parseMelon("").size)
    }

    @Test
    fun popularTermsComeFromTheChartInOrder() {
        val rows = Charts.parseMelon(melonRow1 + melonRow2, 100)
        val terms = Charts.popularTerms(rows, 6)
        assertEquals("머무르", terms[0])
        assertEquals("베이식", terms[1])
        // Song names fill the rest, still in chart order.
        assertTrue(terms.contains("꿈꾸던 어른이 되었나요?"))
    }

    // ---- the Korean view count ------------------------------------------

    @Test
    fun viewCountReadsLikeAKoreanChart() {
        assertEquals("1.2억회", StreamingViews.format(120_000_000))
        assertEquals("12억회", StreamingViews.format(1_200_000_000))
        assertEquals("3,456만회", StreamingViews.format(34_560_000))
        assertEquals("1.2만회", StreamingViews.format(12_300))
        assertEquals("9,999회", StreamingViews.format(9_999))
        assertEquals("", StreamingViews.format(0))
    }

    // ---- moods -----------------------------------------------------------

    @Test
    fun aChristmasQueryIsHeardAsAMood() {
        assertNotNull(Moods.ofQuery("크리스마스"))
        assertNotNull(Moods.ofQuery("christmas carol"))
        assertNull(Moods.ofQuery("아이유"))
    }

    @Test
    fun moodSongsComeFirstAndNothingIsDropped() {
        val carol = track("Jingle Bell Rock", "Bobby Helms")
        val winter = track("White Christmas", "Bing Crosby")
        val ballad = track("크리스마스니까", "성시경")
        val other = track("밤편지", "아이유")
        val ordered = Moods.reorder("크리스마스", listOf(other, carol, ballad, winter))
        assertEquals(4, ordered.size)
        assertEquals("밤편지", ordered.last().title)
        assertTrue(ordered.take(3).all { Moods.of(it) != null })
    }

    @Test
    fun aMoodlessQueryKeepsTheSourceOrder() {
        val rows = listOf(track("밤편지", "아이유"), track("Jingle Bell Rock", "Bobby Helms"))
        assertEquals(rows, Moods.reorder("아이유", rows))
    }

    @Test
    fun moodQueueStaysInTheMood() {
        val mood = Moods.christmas
        val rows = listOf(
            track("Jingle Bell Rock", "Bobby Helms"),
            track("밤편지", "아이유"),
            track("Last Christmas", "Wham!")
        )
        val kept = Moods.keep(mood, rows)
        assertEquals(2, kept.size)
        assertTrue(kept.none { it.title == "밤편지" })
    }

    // ---- lyric preferences ----------------------------------------------

    @Test
    fun lyricSettingsReadTheirStoredNames() {
        assertEquals(SettingsStore.LyricFlow.Flow, SettingsStore.LyricFlow.of("Flow"))
        assertEquals(SettingsStore.LyricFlow.Existing, SettingsStore.LyricFlow.of("nonsense"))
        assertEquals(SettingsStore.ChartSource.Melon, SettingsStore.ChartSource.of(null))
        assertEquals(SettingsStore.ChartSource.AppleMusic, SettingsStore.ChartSource.of("AppleMusic"))
    }
}
