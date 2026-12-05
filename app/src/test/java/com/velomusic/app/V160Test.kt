package com.velomusic.app

import com.velomusic.app.data.Genres
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.Track
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricWord
import com.velomusic.app.net.Lyrics
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.player.PlaybackService
import com.velomusic.app.player.ResolvedStream
import com.velomusic.app.player.StreamUrlCache
import com.velomusic.app.ui.LyricsSpec
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What 1.6.0 adds that can be checked without a phone: the lyric page's own numbers, the
 * rule that a word-timed lyric is never replaced by a line-timed one, the genre reading
 * behind the recommendations and the statistics, the stream url cache, followed artists in
 * the sync merge, and the media notification's heart command.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V160Test {

    private fun lyrics(source: String, words: Boolean, lines: Int = 8, synced: Boolean = true): Lyrics {
        val rows = (0 until lines).map { i ->
            LyricLine(
                startMs = i * 1_000L,
                endMs = i * 1_000L + 900L,
                text = "line $i",
                words = if (words) listOf(
                    LyricWord("line", i * 1_000L, i * 1_000L + 400L),
                    LyricWord("$i", i * 1_000L + 400L, i * 1_000L + 900L)
                ) else emptyList()
            )
        }
        return Lyrics(lines = rows, source = source, synced = synced, plain = "plain")
    }

    // ---- lyric page numbers -------------------------------------------------

    @Test
    fun lyricPageUsesTheChosenNumbers() {
        assertEquals(54f, LyricsSpec.LINE_GAP_DP, 0.01f)
        assertEquals(27f, LyricsSpec.FONT_SP, 0.01f)
        assertEquals(6f, LyricsSpec.TRANSLATION_GAP_DP, 0.01f)
        // 1.7.0: the emphasis has to be seen, and the line is laid out narrower so the
        // grown line still ends inside the screen (0.86 x 1.15 = 0.989).
        assertEquals(1.15f, LyricsSpec.ACTIVE_SCALE, 0.01f)
        assertTrue(LyricsSpec.EMPHASIS_WIDTH_FRACTION * LyricsSpec.ACTIVE_SCALE <= 1f)
        assertTrue(LyricsSpec.SCROLL_HOLD_MS >= 3_000L)
        assertTrue(LyricsSpec.WORD_LEAD_MS > 0L)
    }

    // ---- a word-timed lyric keeps its place ---------------------------------

    @Test
    fun wordTimedLyricsAreNeverTradedForLineTimed() {
        val wordTimed = lyrics("YouTube 자막", words = true)
        val lineTimed = lyrics("LRCLIB", words = false)
        val plain = lyrics("lyrics.ovh", words = false, synced = false)

        assertTrue(LyricsSync.carriesWords(wordTimed))
        assertFalse(LyricsSync.carriesWords(lineTimed))
        assertFalse(LyricsSync.better(wordTimed, lineTimed))
        assertFalse(LyricsSync.better(wordTimed, plain))
        assertTrue(LyricsSync.better(lineTimed, wordTimed))
        assertTrue(LyricsSync.better(null, lineTimed))
    }

    // ---- genres -------------------------------------------------------------

    @Test
    fun genresAreReadFromTheSongText() {
        assertEquals("발라드", Genres.of("이별 발라드", "가수", "Ballad Album"))
        assertEquals("힙합", Genres.of("Rap God", "Eminem", null))
        assertEquals("클래식", Genres.of("Nocturne Op.9", "Chopin", null))
        assertEquals("기타", Genres.of("A Tiny Miracle", "Someone", null))
    }

    @Test
    fun aBalladQueueDoesNotTakeADanceTrack() {
        val ballad = Track(id = "aaaaaaaaaaa", title = "슬픈 발라드", artist = "가수")
        val dance = Track(id = "bbbbbbbbbbb", title = "Dance Party", artist = "아이돌")
        val unknown = Track(id = "ccccccccccc", title = "A Tiny Miracle", artist = "Ayatsuno Yuni")

        assertFalse(Genres.compatible(ballad, dance))
        assertTrue(Genres.compatible(ballad, unknown))
        assertTrue(Genres.compatible(ballad, ballad.copy(id = "ddddddddddd")))
    }

    @Test
    fun genresAreSummedByListenedTime() {
        fun event(genreTitle: String, ms: Long, id: String) = PlayEvent(
            id = id,
            trackId = id,
            title = genreTitle,
            artist = "가수",
            thumbnail = null,
            startedAt = 1_000L,
            listenedMs = ms
        )
        val top = Genres.top(
            listOf(
                event("발라드 모음", 5_000L, "a"),
                event("발라드 2", 3_000L, "b"),
                event("dance hit", 1_000L, "c")
            )
        )
        assertEquals("발라드", top.first().first)
        assertEquals(8_000L, top.first().second)
    }

    // ---- stream url cache ---------------------------------------------------

    @Test
    fun aResolvedStreamIsReusedUntilItIsCleared() {
        StreamUrlCache.clear()
        val stream = ResolvedStream(
            url = "https://example.invalid/audio",
            mime = "audio/mp4",
            itag = 140,
            height = 0,
            userAgent = "test"
        )
        assertNull(StreamUrlCache.get("audio", "abcdefghijk"))
        StreamUrlCache.put("audio", "abcdefghijk", stream)
        assertSame(stream, StreamUrlCache.get("audio", "abcdefghijk"))
        // The video side has its own entry: a progressive url is not an audio url.
        assertNull(StreamUrlCache.get("video", "abcdefghijk"))
        StreamUrlCache.clear()
        assertNull(StreamUrlCache.get("audio", "abcdefghijk"))
    }

    // ---- followed artists ---------------------------------------------------

    @Test
    fun followedArtistsAreMergedAcrossDevices() {
        val local = LibraryState(followedArtists = listOf("아이유"))
        val remote = JSONArray().put("아이유").put("Ayatsuno Yuni")
        val merged = SyncMerge.mergeFollows(local.followedArtists, remote)
        assertEquals(listOf("아이유", "Ayatsuno Yuni"), merged)
        assertTrue(merged.size == 2)
    }

    @Test
    fun libraryStateKnowsItsFollowedArtists() {
        val state = LibraryState(followedArtists = listOf("아이유", "RM"))
        assertTrue(state.follows("아이유"))
        assertTrue(state.follows("rm"))
        assertFalse(state.follows("NewJeans"))
    }

    // ---- the media notification's heart ------------------------------------

    @Test
    fun theHeartButtonCarriesItsOwnCommand() {
        val command = PlaybackService.favoriteCommand()
        assertEquals(PlaybackService.ACTION_TOGGLE_FAVORITE, command.customAction)
        assertEquals("com.velomusic.app.TOGGLE_FAVORITE", command.customAction)
        assertNotEquals("play", command.customAction)
    }
}
