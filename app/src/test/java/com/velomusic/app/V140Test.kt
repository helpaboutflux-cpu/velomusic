package com.velomusic.app

import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.net.RadioFilter
import com.velomusic.app.ui.MagazineColors
import com.velomusic.app.ui.MagazineSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What 1.4.0 adds that can be checked without a phone: the clean magazine design tokens and
 * breakpoints, the tablet grids, the recommendation filter that keeps the queue to single
 * songs, and the lyric lookups that have to find a song under either of its two names.
 */
class V140Test {

    // ---- design tokens and large-screen layout ---------------------------

    @Test
    fun theLightCanvasIsTheOffWhiteOfTheReference() {
        assertEquals(0xFFF8F8FA, MagazineColors.LIGHT_BG)
        assertEquals(0xFFFFFFFF, MagazineColors.LIGHT_CARD)
        assertEquals(0xFF0D0D12, MagazineColors.LIGHT_INK)
        assertEquals(0xFF0A0A0E, MagazineColors.DARK_BG)
        assertEquals(0xFF141418, MagazineColors.DARK_CARD)
    }

    @Test
    fun cardsKeepTheTwentyToTwentyFourRadius() {
        assertTrue(MagazineSpec.CARD_RADIUS_DP in 20f..24f)
        assertTrue(MagazineSpec.TILE_RADIUS_DP in 16f..24f)
        assertEquals(26f, MagazineSpec.COVER_RADIUS_DP)
        assertTrue(MagazineSpec.TITLE_SIZE_SP >= 36f)
    }

    @Test
    fun theSidebarStartsAtSixHundredDp() {
        assertFalse(MagazineSpec.isTablet(599.9f))
        assertTrue(MagazineSpec.isTablet(600f))
        assertTrue(MagazineSpec.isTablet(1280f))
        assertFalse(MagazineSpec.isPlayerSplit(420f))
        assertTrue(MagazineSpec.isPlayerSplit(800f))
    }

    @Test
    fun theRailTakesItsWidthOutOfTheContent() {
        assertEquals(208f, MagazineSpec.railWidth(700f))
        assertEquals(248f, MagazineSpec.railWidth(840f))
        assertEquals(492f, MagazineSpec.contentWidth(700f), 0.01f)
        assertEquals(752f, MagazineSpec.contentWidth(1000f), 0.01f)
        assertEquals(400f, MagazineSpec.contentWidth(400f), 0.01f)
    }

    @Test
    fun thePlaylistGridOpensUpOnTablets() {
        assertEquals(2, MagazineSpec.playlistColumns(400f))
        assertEquals(3, MagazineSpec.playlistColumns(600f))
        assertEquals(3, MagazineSpec.playlistColumns(999f))
        assertEquals(4, MagazineSpec.playlistColumns(1000f))
        // Quick picks stay two across at every size.
        assertEquals(2, MagazineSpec.quickPickColumns(400f))
        assertEquals(2, MagazineSpec.quickPickColumns(1200f))
    }

    @Test
    fun gridCellsShareTheWidthMinusTheGaps() {
        assertEquals(174f, MagazineSpec.gridCellWidth(360f, 2, 12f), 0.01f)
        assertEquals(194.67f, MagazineSpec.gridCellWidth(616f, 3, 16f), 0.01f)
    }

    @Test
    fun theCoverAlwaysFitsTheRoomItHas() {
        assertEquals(352f, MagazineSpec.coverSize(400f, 800f), 0.01f)
        assertEquals(176f, MagazineSpec.coverSize(800f, 400f), 0.01f)
        assertTrue(MagazineSpec.coverSize(200f, 200f) >= 140f)
    }

    @Test
    fun curatedCardsLeaveAPeekOnThePhoneAndShareTheTablet() {
        val phone = MagazineSpec.curatedCardWidth(400f)
        assertTrue(phone in 220f..340f)
        val tablet = MagazineSpec.curatedCardWidth(900f)
        assertTrue(tablet < 900f / 2f)
        assertTrue(MagazineSpec.curatedCardHeight(900f) > MagazineSpec.curatedCardWidth(900f))
    }

    // ---- the recommendation queue ----------------------------------------

    private fun song(
        id: String,
        title: String,
        artist: String = "가수",
        duration: Long = 210,
        kind: TrackKind = TrackKind.MUSIC
    ) = Track(id = id, title = title, artist = artist, durationSec = duration, kind = kind)

    @Test
    fun oneHourCollectionsAreRecognisedByTheirTitles() {
        assertTrue(RadioFilter.isLongFormTitle("【 붉은 노을 】 1시간 연속듣기"))
        assertTrue(RadioFilter.isLongFormTitle("playlist 듣자마자 명장면"))
        assertTrue(RadioFilter.isLongFormTitle("혼자 들어도 좋은 K-발라드 5시간 플리"))
        assertTrue(RadioFilter.isLongFormTitle("FULL ALBUM compilation"))
        assertTrue(RadioFilter.isLongFormTitle("Cozy Winter Lofi Mix"))
        // A song that is simply called 시간 is not a collection.
        assertFalse(RadioFilter.isLongFormTitle("시간"))
        assertFalse(RadioFilter.isLongFormTitle("시간을 달려서"))
    }

    @Test
    fun onlySingleSongLengthsPass() {
        assertFalse(RadioFilter.durationFits(30))
        assertFalse(RadioFilter.durationFits(480 + 1))
        assertTrue(RadioFilter.durationFits(46))
        assertTrue(RadioFilter.durationFits(480))
        // Unknown is kept: a missing number is not a long video.
        assertTrue(RadioFilter.durationFits(0))
    }

    @Test
    fun theSameSongUploadedAgainIsDropped() {
        val current = song("AAAAAAAAAAA", "Sunset Glow (붉은 노을)")
        assertTrue(RadioFilter.isSameSong(song("BBBBBBBBBBB", "Sunset Glow (Official Video)"), current))
        assertTrue(RadioFilter.isSameSong(song("CCCCCCCCCCC", "붉은 노을 (Lyrics)"), current))
        assertFalse(RadioFilter.isSameSong(song("DDDDDDDDDDD", "밤편지"), current))
    }

    @Test
    fun theQueueEndsUpAsCleanSingleSongs() {
        val current = song("AAAAAAAAAAA", "Sunset Glow")
        val candidates = listOf(
            song("BBBBBBBBBBB", "붉은 노을 1시간 연속듣기", duration = 3600),
            song("CCCCCCCCCCC", "Sunset Glow (Lyric Video)"),
            song("DDDDDDDDDDD", "밤편지", artist = "아이유"),
            song("EEEEEEEEEEE", "티저", duration = 20),
            song("FFFFFFFFFFF", "팔레트", artist = "아이유"),
            song("GGGGGGGGGGG", "팔레트 (Official)", artist = "아이유")
        )
        val kept = RadioFilter.filter(candidates, current, 10)
        assertEquals(listOf("DDDDDDDDDDD", "FFFFFFFFFFF"), kept.map { it.id })
    }

    @Test
    fun aShortTeaserNeverBecomesTheNextSong() {
        val current = song("AAAAAAAAAAA", "지금 곡")
        val kept = RadioFilter.filter(
            listOf(song("BBBBBBBBBBB", "다른 곡", duration = 15), song("CCCCCCCCCCC", "좋은 곡", duration = 240)),
            current,
            5
        )
        assertEquals(listOf("CCCCCCCCCCC"), kept.map { it.id })
    }

    // ---- lyrics: either name of the song ---------------------------------

    @Test
    fun bothNamesOfASongAreOfferedAsTitles() {
        val track = Track(id = "vid", title = "붉은 노을 (Sunset Glow)", artist = "BIGBANG")
        val titles = LyricsRepository.candidates(track).map { it.first }
        assertTrue(titles.contains("붉은 노을"))
        assertTrue(titles.contains("Sunset Glow"))
    }

    @Test
    fun theFreeSearchPairsTheTitleWithTheArtistFirst() {
        val track = Track(id = "vid", title = "붉은 노을 (Sunset Glow)", artist = "BIGBANG")
        val queries = LyricsRepository.freeSearchQueries(track)
        assertTrue(queries.first().contains("BIGBANG"))
        assertTrue(queries.contains("붉은 노을 BIGBANG"))
        assertTrue(queries.contains("Sunset Glow BIGBANG"))
    }

    @Test
    fun aSwappedBracketNameStillMatches() {
        val score = LyricsRepository.titleMatchScore(
            want = "붉은 노을",
            got = "Sunset Glow (붉은 노을)",
            wantArtist = "BIGBANG",
            gotArtist = "BIGBANG"
        )
        assertTrue(score >= 20.0)
        val unrelated = LyricsRepository.titleMatchScore(
            want = "붉은 노을",
            got = "밤편지",
            wantArtist = "BIGBANG",
            gotArtist = "아이유"
        )
        assertEquals(0.0, unrelated, 0.01)
    }

    @Test
    fun theArtistAddsWeightToAnExactTitle() {
        val withArtist = LyricsRepository.titleMatchScore("Palette", "Palette", "아이유", "아이유")
        val withoutArtist = LyricsRepository.titleMatchScore("Palette", "Palette", "아이유", "다른 가수")
        assertTrue(withArtist > withoutArtist)
    }
}
