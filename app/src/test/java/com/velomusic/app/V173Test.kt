package com.velomusic.app

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.velomusic.app.audio.MonoAudioProcessor
import com.velomusic.app.data.ArtistCatalog
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.RemoteCommand
import com.velomusic.app.data.RemoteNow
import com.velomusic.app.data.RemoteQueueEntry
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.Track
import com.velomusic.app.net.ArtistNames
import com.velomusic.app.net.PlaylistSuggester
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * What 1.7.3 holds without a screen.
 *
 *  - an artist page whose songs no longer depend on one spelling of the name: 아일릿 is
 *    ILLIT, and a page opened for either finds the songs of both;
 *  - Velo Connect's queue, in the JSON both the phone and a web page read;
 *  - the library's queue riding along with the account document;
 *  - the 실험실's mono mix, sample by sample, in the processor the player actually uses;
 *  - the playlist's own suggestions: the artists on it first, nothing it already has.
 */
@OptIn(UnstableApi::class)
class V173Test {

    // ------------------------------------------------------------------
    // Artist names
    // ------------------------------------------------------------------

    @Test
    fun aKoreanAndAnEnglishNameAreTheSameArtist() {
        // The link is learned from the catalogue's answer, never from a table in the app.
        ArtistNames.learn("아일릿", listOf("ILLIT"))
        assertTrue(ArtistNames.matches("아일릿", "ILLIT"))
        assertTrue(ArtistNames.matches("ILLIT", "아일릿"))
        assertTrue(ArtistNames.matches("아일릿 (ILLIT)", "ILLIT"))
        assertTrue(ArtistNames.matches("ILLIT", "아일릿 (ILLIT)"))
    }

    @Test
    fun aBracketedLabelOffersBothNames() {
        val parts = ArtistNames.parts("아일릿 (ILLIT)")
        assertTrue(parts.contains("아일릿"))
        assertTrue(parts.contains("ILLIT"))
        assertTrue(ArtistNames.querySet("아일릿 (ILLIT)").contains("ILLIT"))
    }

    @Test
    fun aChannelSuffixIsNotADifferentArtist() {
        assertTrue(ArtistNames.matches("아야츠노 유니", "아야츠노 유니 - Topic"))
        assertTrue(ArtistNames.matches("ILLIT", "ILLIT Official"))
    }

    @Test
    fun anotherArtistIsNotAMatch() {
        assertFalse(ArtistNames.matches("아일릿", "아이유"))
        assertFalse(ArtistNames.matches("NewJeans", "LE SSERAFIM"))
        // A two-letter name is compared whole, never as a piece of a word.
        assertFalse(ArtistNames.matches("IU", "AIUI"))
    }

    @Test
    fun theArtistIsAskedAtTheStoreThatHasMusicFirst() {
        // KR is always empty for a music search, so US leads until KR proves otherwise.
        assertEquals(listOf("US", "KR"), com.velomusic.app.net.ITunes.artistStorefronts(null))
        assertEquals(listOf("US", "KR"), com.velomusic.app.net.ITunes.artistStorefronts(false))
        assertEquals(listOf("KR", "US"), com.velomusic.app.net.ITunes.artistStorefronts(true))
    }

    // ------------------------------------------------------------------
    // The artist page's song list
    // ------------------------------------------------------------------

    @Test
    fun theDeviceRowsForAnArtistAreAlwaysOnThePage() {
        val state = LibraryState(
            favorites = listOf(
                Track(id = "itunes:1", title = "NOT CUTE ANYMORE", artist = "ILLIT"),
                Track(id = "itunes:2", title = "다른 곡", artist = "다른 아티스트")
            ),
            recent = listOf(Track(id = "yt:3", title = "Magnetic", artist = "아일릿")),
            playlists = listOf(
                Playlist(id = "pl_1", name = "K-pop", tracks = listOf(Track(id = "yt:4", title = "Tick-Tack", artist = "ILLIT")))
            )
        )
        ArtistNames.learn("아일릿", listOf("ILLIT"))
        val rows = ArtistCatalog.fromLibrary(state, "아일릿", alsoKnownAs = listOf("ILLIT"))
        assertEquals(listOf("NOT CUTE ANYMORE", "Magnetic", "Tick-Tack"), rows.map { it.title })
    }

    @Test
    fun thePageMergesWithoutRepeatingASong() {
        val library = listOf(Track(id = "a", title = "Magnetic", artist = "ILLIT"))
        val catalogue = listOf(
            Track(id = "b", title = "Magnetic", artist = "ILLIT"),      // the same recording
            Track(id = "c", title = "Lucky Girl Syndrome", artist = "ILLIT"),
            Track(id = "d", title = "Someone Else", artist = "다른 가수") // not this artist
        )
        ArtistNames.learn("아일릿", listOf("ILLIT"))
        val merged = ArtistCatalog.merge(
            library, catalogue, artist = "아일릿", alsoKnownAs = listOf("ILLIT")
        )
        assertEquals(listOf("Magnetic", "Lucky Girl Syndrome"), merged.map { it.title })
        assertEquals("a", merged.first().id)
    }

    @Test
    fun anArtTrackFillsAnEmptyPageAndAGeneralVideoDoesNot() {
        // 1.8.0: the artist page is a discography. The label's own art track ("… - Topic")
        // is the recording and fills a page the store left empty; a general upload by the
        // artist's name - a stage, a cover, a lyric clip - is a video and stays in the 영상
        // shelf, not among the songs.
        val youtube = listOf(
            Track(id = "v1", title = "Cherish (My Love)", artist = "ILLIT - Topic"),
            Track(id = "v3", title = "Cherish (My Love) (Live)", artist = "ILLIT"),
            Track(id = "v2", title = "아일릿 커버 모음", artist = "커버 채널")
        )
        val merged = ArtistCatalog.merge(emptyList(), emptyList(), youtube, artist = "ILLIT")
        assertEquals(listOf("Cherish (My Love)"), merged.map { it.title })
        assertEquals("v1", merged.single().id)
    }

    // ------------------------------------------------------------------
    // Velo Connect
    // ------------------------------------------------------------------

    @Test
    fun theQueueTravelsWithTheOtherDevice() {
        val now = RemoteNow(
            deviceId = "tab1",
            deviceName = "Galaxy Tab",
            trackId = "itunes:10",
            title = "SUPADOPA",
            artist = "아야츠노 유니",
            playing = true,
            queueTracks = listOf(
                RemoteQueueEntry("itunes:10", "SUPADOPA", "아야츠노 유니", "https://x/1.jpg", 151),
                RemoteQueueEntry("itunes:11", "다음 곡", "아일릿", null, 200)
            ),
            queueIndex = 0,
            queueTitle = "최근 재생",
            updatedAt = 1_700_000_000_000L
        )
        val parsed = RemoteNow.fromJson(now.toJson())
        assertNotNull(parsed)
        assertEquals(2, parsed!!.queueTracks.size)
        assertEquals("다음 곡", parsed.queueTracks[1].title)
        assertEquals(0, parsed.queueIndex)
        assertEquals("최근 재생", parsed.queueTitle)
        assertTrue(parsed.hasQueueList)
    }

    @Test
    fun anOlderDeviceStillCarriesTheCount() {
        val json = JSONObject()
            .put("deviceId", "phone")
            .put("title", "어떤 곡")
            .put("queue", 7)
            .put("at", 1_700_000_000_000L)
        val parsed = RemoteNow.fromJson(json)
        assertEquals(7, parsed!!.queueSize)
        assertFalse(parsed.hasQueueList)
    }

    @Test
    fun aQueueTapIsACommandWithItsRow() {
        val cmd = RemoteCommand("abc123", "jump", "phone", 1_700_000_000_000L, index = 4)
        val parsed = RemoteCommand.fromJson(cmd.toJson())
        assertEquals("jump", parsed!!.action)
        assertEquals(4, parsed.index)
        // A command without a row stays a command of its own kind.
        val plain = RemoteCommand.fromJson(RemoteCommand("x", "next", "phone", 1L).toJson())
        assertEquals(-1, plain!!.index)
    }

    @Test
    fun theAccountDocumentCarriesTheQueue() {
        val state = LibraryState(
            favorites = listOf(Track(id = "itunes:1", title = "곡", artist = "가수"))
        )
        val queue = listOf(
            Track(id = "itunes:1", title = "곡", artist = "가수", durationSec = 100),
            Track(id = "itunes:2", title = "다음", artist = "가수", durationSec = 120)
        )
        val payload = SyncMerge.toPayload(state, null, "phone", queue, "오늘의 믹스")
        val back = SyncMerge.queueOf(payload)
        assertEquals(listOf("곡", "다음"), back.map { it.title })
        assertEquals(120L, back[1].durationSec)
        assertEquals("오늘의 믹스", payload.optString("queueTitle"))
        // The library itself is still what it was.
        assertEquals(1, payload.getJSONArray("favorites").length())
    }

    // ------------------------------------------------------------------
    // 실험실: mono
    // ------------------------------------------------------------------

    /** A stereo 16-bit buffer with the given samples, in frames of (left, right). */
    private fun stereo16(vararg frames: Pair<Short, Short>): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(frames.size * 4).order(ByteOrder.nativeOrder())
        frames.forEach { (left, right) ->
            buffer.putShort(left)
            buffer.putShort(right)
        }
        buffer.position(0)
        return buffer
    }

    private fun readFrames(buffer: ByteBuffer, frames: Int): List<Pair<Short, Short>> {
        val shorts = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
        return (0 until frames).map { shorts.get() to shorts.get() }
    }

    @Test
    fun monoPutsTheSameMixInBothEars() {
        val processor = MonoAudioProcessor()
        processor.mono = true
        processor.configure(AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        assertTrue(processor.isActive)
        processor.queueInput(stereo16(1000.toShort() to 3000.toShort(), (-2000).toShort() to 2000.toShort()))
        val out = processor.output
        assertEquals(8, out.remaining())
        assertEquals(listOf(2000.toShort() to 2000.toShort(), 0.toShort() to 0.toShort()), readFrames(out, 2))
    }

    @Test
    fun withMonoOffTheBufferIsUntouched() {
        val processor = MonoAudioProcessor()
        processor.mono = false
        processor.configure(AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        processor.queueInput(stereo16(1000.toShort() to 3000.toShort()))
        assertEquals(listOf(1000.toShort() to 3000.toShort()), readFrames(processor.output, 1))
    }

    @Test
    fun aMonoSourceNeedsNoProcessing() {
        val processor = MonoAudioProcessor()
        processor.mono = true
        val format = processor.configure(AudioProcessor.AudioFormat(44_100, 1, C.ENCODING_PCM_16BIT))
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, format)
        assertFalse(processor.isActive)
    }

    // ------------------------------------------------------------------
    // Playlist suggestions
    // ------------------------------------------------------------------

    @Test
    fun thePlaylistsOwnArtistComesFirstAndItsRowsAreNotSuggestedBack() {
        val seeds = listOf(
            Track(id = "s1", title = "SUPADOPA", artist = "아야츠노 유니", album = "2nd Single"),
            Track(id = "s2", title = "BATTER UP", artist = "아야츠노 유니", album = "2nd Single")
        )
        val pool = listOf(
            Track(id = "s1", title = "SUPADOPA", artist = "아야츠노 유니"),            // already on it
            Track(id = "n1", title = "다른 가수 곡", artist = "아이유"),
            Track(id = "n2", title = "새 곡", artist = "아야츠노 유니", album = "2nd Single"),
            Track(id = "n3", title = "비슷한 곡", artist = "아야츠노 유니")
        )
        val ranked = PlaylistSuggester.rank(seeds, pool, limit = 5)
        assertEquals(listOf("새 곡", "비슷한 곡", "다른 가수 곡"), ranked.map { it.title })
    }

    @Test
    fun aTitleWordScoresAboveNothing() {
        val seeds = listOf(Track(id = "s1", title = "여름 밤", artist = "가수 A"))
        val pool = listOf(
            Track(id = "n1", title = "겨울 낮", artist = "가수 B"),
            Track(id = "n2", title = "여름 바다", artist = "가수 C")
        )
        val ranked = PlaylistSuggester.rank(seeds, pool, limit = 2)
        assertEquals("여름 바다", ranked.first().title)
    }

    @Test
    fun anEmptyPlaylistSuggestsNothing() {
        assertTrue(PlaylistSuggester.rank(emptyList(), listOf(Track(id = "x", title = "t", artist = "a"))).isEmpty())
    }
}
