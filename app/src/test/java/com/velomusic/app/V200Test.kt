package com.velomusic.app

import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.ui.IntroHandover
import com.velomusic.app.ui.MochySeek
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

/**
 * 2.0.0: the opening's single mark, the player's quiet bar, and one song on every shelf.
 *
 * The three rules this release turns on are numbers and keys, so they are checked here
 * without a screen: when the header may draw its logo, how far the seek's breath may go,
 * and which upload a song resolves to no matter which shelf it was opened from.
 */
class V200Test {

    @Before
    fun setUp() {
        OfficialSources.clearForTest()
    }

    @After
    fun tearDown() {
        OfficialSources.clearForTest()
    }

    private fun track(
        id: String,
        title: String,
        artist: String,
        duration: Long = 0L,
        kind: TrackKind = TrackKind.MUSIC
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        durationSec = duration,
        kind = kind
    )

    // ---- the opening --------------------------------------------------------------

    @Test
    fun theHeaderWaitsForTheFlyingMark() {
        // The mark in the air is the only mark until it has landed: the header draws
        // nothing at 90% of the flight, even at the last thousandth before landing.
        assertEquals(0f, IntroHandover.headerAlpha(0f), 0.0001f)
        assertEquals(0f, IntroHandover.headerAlpha(0.90f), 0.0001f)
        assertEquals(0f, IntroHandover.headerAlpha(0.994f), 0.0001f)
        assertEquals(1f, IntroHandover.headerAlpha(1f), 0.0001f)
        // Already played (the app was moved to the background): the header is home at once.
        assertEquals(1f, IntroHandover.headerAlpha(IntroHandover.LANDED), 0.0001f)
    }

    // ---- the seek bar -------------------------------------------------------------

    @Test
    fun theBarIsSixPointsAtRestAndTwelveUnderAFinger() {
        assertEquals(6f, MochySeek.barHeightDp(false), 0.001f)
        assertEquals(12f, MochySeek.barHeightDp(true), 0.001f)
        assertEquals(7f, MochySeek.thumbDp(false), 0.001f)
        assertTrue(MochySeek.thumbDp(true) > 7f)
    }

    @Test
    fun theBreathIsGentleAndNeverABrightRing() {
        assertEquals(0f, MochySeek.pulse(0f), 0.0001f)
        assertEquals(1f, MochySeek.pulse(0.5f), 0.0001f)
        // Every phase stays inside a faint halo: at most 0.18 alpha, never a glow.
        for (i in 0..40) {
            val a = MochySeek.glowAlpha(i / 40f, playing = true)
            assertTrue("alpha $a", a in 0.099f..0.181f)
        }
        // A paused song does not breathe at all.
        assertEquals(0f, MochySeek.glowAlpha(0.5f, playing = false), 0.0001f)
        // And the halo is a modest 16-18dp, not a spotlight.
        for (i in 0..10) {
            val r = MochySeek.glowRadiusDp(i / 10f)
            assertTrue("radius $r", r in 16f..17.8f)
        }
    }

    @Test
    fun theLeadingDotNeverLeavesTheBar() {
        val width = 900f
        val bar = 12f
        assertEquals(bar / 2f, MochySeek.leadingX(width, bar, 0f), 0.01f)
        assertEquals(width - bar / 2f, MochySeek.leadingX(width, bar, 1f), 0.01f)
        // A fraction past either end (a spring, a drag) is held inside.
        assertEquals(width - bar / 2f, MochySeek.leadingX(width, bar, 1.4f), 0.01f)
        assertEquals(bar / 2f, MochySeek.leadingX(width, bar, -0.4f), 0.01f)
    }

    // ---- one song, one key, one upload -------------------------------------------

    @Test
    fun oneSongHasOneKeyWhicheverUploadItCameFrom() {
        val studio = SongIdentity.key("All I Want for Christmas Is You", "Mariah Carey")
        val live = SongIdentity.key("All I Want for Christmas Is You (Live at Wembley)", "Mariah Carey")
        val official = SongIdentity.key("All I Want For Christmas Is You (Official Audio)", "Mariah Carey - Topic")
        assertEquals(studio, live)
        assertEquals(studio, official)
        assertNotEquals(studio, SongIdentity.key("All I Want for Christmas Is You", "Michael Bublé"))
        // A Korean spelling with the English name in brackets is the same artist.
        assertEquals(
            SongIdentity.artistKey("ILLIT"),
            SongIdentity.artistKey("ILLIT (아일릿)")
        )
    }

    @Test
    fun aStageNeverWinsOverTheOfficialAudio() {
        val song = track("itunes:1", "체포하겠어", "아일릿", 236)
        val live = track("BBBBBBBBBBB", "체포하겠어 (Live)", "SBS Kpop", 240)
        val topic = track("AAAAAAAAAAA", "체포하겠어", "아일릿 - Topic", 236)
        val video = track("CCCCCCCCCCC", "체포하겠어 (Official Video)", "아일릿", 236)
        val chosen = OfficialSources.pick(song, listOf(live, video, topic))
        assertEquals("AAAAAAAAAAA", chosen?.id)
        // The topic upload is the one; a stage alone is no answer at all.
        assertNull(OfficialSources.pick(song, listOf(live)))
    }

    @Test
    fun aKaraokeOrAnInstrumentalIsNeverTheSong() {
        val song = track("itunes:2", "Past Lives", "sapientdream", 153)
        val inst = track("DDDDDDDDDDD", "Past Lives (Inst.)", "sapientdream", 153)
        val karaoke = track("EEEEEEEEEEE", "Past Lives", "TJ 노래방", 153)
        assertNull(OfficialSources.pick(song, listOf(inst, karaoke)))
        // The real audio still wins among the noise.
        val audio = track("FFFFFFFFFFF", "Past Lives", "sapientdream - Topic", 153)
        assertEquals("FFFFFFFFFFF", OfficialSources.pick(song, listOf(inst, audio, karaoke))?.id)
    }

    @Test
    fun theRememberedUploadIsAppliedEverywhere() {
        val catalog = track("itunes:3", "체포하겠어", "아일릿", 236)
        val official = track("GGGGGGGGGGG", "체포하겠어", "아일릿 - Topic", 242)
        OfficialSources.remember(official)

        val fromSearch = OfficialSources.canonical(catalog)
        val fromLibrary = OfficialSources.canonical(
            track("itunes:3", "체포하겠어", "아일릿", 236)
        )
        assertEquals("GGGGGGGGGGG", fromSearch.id)
        assertEquals("GGGGGGGGGGG", fromLibrary.id)
        // One length for one song, wherever the row is opened.
        assertEquals(fromSearch.durationSec, fromLibrary.durationSec)
        // The catalogue's own title and cover stay on the row the listener sees.
        assertEquals("체포하겠어", fromSearch.title)
    }

    @Test
    fun theSameSongOpenedFromTwoShelvesKeepsOneLength() {
        // 4:02 and 4:01 were the same song on two screens; after the map they are 4:02.
        val first = track("itunes:4", "체포하겠어", "아일릿", 242)
        val second = track("HHHHHHHHHHH", "체포하겠어 (Official Audio)", "아일릿", 241)
        // The one upload the app settled on is 4:02; every row for the song shows that.
        OfficialSources.remember(track("KKKKKKKKKKK", "체포하겠어", "아일릿 - Topic", 242))
        val a = OfficialSources.canonical(first)
        val b = OfficialSources.canonical(second)
        assertEquals(242L, a.durationSec)
        assertEquals(242L, b.durationSec)
        assertEquals(a.id, b.id)
        assertTrue(abs(a.durationSec - b.durationSec) == 0L)
    }

    @Test
    fun aRowThatIsAlreadyTheLabelAudioIsRememberedAsItself() {
        val topic = track("IIIIIIIIIII", "Past Lives", "sapientdream - Topic", 153)
        assertTrue(OfficialSources.isOfficial(topic))
        OfficialSources.remember(topic)
        assertEquals(
            "IIIIIIIIIII",
            OfficialSources.canonical(track("itunes:5", "Past Lives", "sapientdream", 153)).id
        )
        // A fancam of the same song is not the recording.
        assertTrue(
            !OfficialSources.isOfficial(track("JJJJJJJJJJJ", "Past Lives (직캠)", "MBC Kpop", 153))
        )
    }
}
