package dev.lelonio.square.velo

import dev.lelonio.square.BuildConfig
import dev.lelonio.square.velo.data.Track
import dev.lelonio.square.velo.net.ITunes
import dev.lelonio.square.velo.player.EarlyStop
import dev.lelonio.square.velo.player.TrackGap
import dev.lelonio.square.velo.player.VeloPlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The branch separation and the VeloMusic v2.15.13 pipeline rules the glass build
 * carries: its own package, the velo:// address book, the TrackGap rest, the early-end
 * guard and the Korean → English US alias pairs used by lyrics.
 */
class VeloPipelineTest {

    @Test
    fun glassIsItsOwnApp() {
        assertEquals("com.velomusic.glass", BuildConfig.APPLICATION_ID)
        assertEquals("1.0.1", BuildConfig.VERSION_NAME)
        assertEquals(2, BuildConfig.VERSION_CODE)
    }

    @Test
    fun audioUrisAreVeloAudioHost() {
        val uri = VeloUris.audio("dQw4w9WgXcQ")
        assertEquals("velo://audio/dQw4w9WgXcQ", uri)
        assertTrue(VeloUris.isAudio(uri))
        assertEquals("dQw4w9WgXcQ", VeloUris.videoIdOfAudio(uri))
        assertTrue(uri.startsWith(VeloUris.PREFIX))
        assertTrue(VeloUris.LIKED.startsWith(VeloUris.PREFIX))
    }

    @Test
    fun catalogueUrisRoundTrip() {
        assertEquals("아야츠노 유니", VeloUris.artistName(VeloUris.artist("아야츠노 유니")))
        val album = VeloUris.album("릴러말즈", "거리에서")
        assertEquals("릴러말즈" to "거리에서", VeloUris.albumParts(album))
        assertEquals(14, VeloUris.genreId(VeloUris.genre(14)))
        assertEquals("pl_1", VeloUris.playlistId(VeloUris.playlist("pl_1")))
    }

    @Test
    fun unresolvedStoreRowSurvivesTheUri() {
        val row = Track(
            id = "1440833098",
            title = "눈",
            artist = "릴타치",
            album = "눈",
            durationSec = 193,
            thumbnail = "https://is1-ssl.mzstatic.com/a.jpg",
            match = "눈 릴타치",
        )
        val uri = VeloUris.resolve(row)
        assertTrue(VeloUris.isResolve(uri))
        val back = VeloUris.decodeTrack(uri)
        assertNotNull(back)
        assertEquals(row.id, back!!.id)
        assertEquals(row.title, back.title)
        assertEquals(row.artist, back.artist)
        assertEquals(row.durationSec, back.durationSec)
        assertEquals(row.match, back.match)
    }

    @Test
    fun trackGapOnlyHoldsBeforeTheNextSongsFirstSound() {
        // v2.15.12 / v2.10.0: hold inside the 400ms window, skip once it has sounded.
        assertTrue(TrackGap.shouldHold(3, 0))
        assertTrue(TrackGap.shouldHold(3, 250))
        assertFalse(TrackGap.shouldHold(3, 401))
        assertFalse(TrackGap.shouldHold(0, 0))
        assertEquals(0L, TrackGap.RESTART_MS)
        assertTrue(TrackGap.nearEnd(96_500, 100_000))
        assertFalse(TrackGap.nearEnd(50_000, 100_000))
    }

    @Test
    fun earlyStopGuardKeepsACutStreamFromEndingTheSong() {
        // A stream that stops a minute early is not a finished song (v2.8.0).
        assertTrue(EarlyStop.cutShort(60_000, 180_000))
        assertFalse(EarlyStop.cutShort(179_500, 180_000))
        assertFalse(EarlyStop.cutShort(120_000, -1))
    }

    @Test
    fun lyricAliasPairsSplitAnEnglishCredit() {
        val pairs = ITunes.lyricAliasPairs("Snow", "Lil tachi & HOTCHKISS")
        assertTrue(pairs.contains("Snow" to "Lil tachi & HOTCHKISS"))
        assertTrue(pairs.contains("Snow" to "Lil tachi"))
        assertTrue(pairs.contains("Snow" to "HOTCHKISS"))
    }

    @Test
    fun playbackStateStartsEmptyAndUpdates() {
        assertTrue(VeloPlaybackState.state.value.queue.isEmpty())
        val t = Track(id = "abcdefghijk", title = "t", artist = "a")
        VeloPlaybackState.update(listOf(t), "좋아요")
        assertEquals(1, VeloPlaybackState.state.value.queue.size)
        assertEquals("좋아요", VeloPlaybackState.state.value.queueTitle)
        VeloPlaybackState.update(emptyList(), "")
    }
}
