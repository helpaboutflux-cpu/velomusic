package com.velomusic.app

import com.velomusic.app.data.Track
import com.velomusic.app.net.Lrc
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricWord
import com.velomusic.app.net.LyricsAlign
import com.velomusic.app.net.LyricsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The lyric timing bugs that were audible on the device: hundredths of a second read as
 * milliseconds, a leading word dropped before the first word tag, a caption track whose
 * segments were not tied to their own offsets, and a lyric file written for a different
 * edit of the song.
 */
class LyricsSyncTest {

    @Test
    fun twoDigitFractionIsHundredths() {
        val lines = Lrc.parse("[00:01.50]hello\n[00:03.25]world\n[00:05.00]end")
        assertEquals(1500L, lines[0].startMs)
        assertEquals(3250L, lines[1].startMs)
        assertEquals(5000L, lines[2].startMs)
    }

    @Test
    fun threeDigitFractionIsMilliseconds() {
        val lines = Lrc.parse("[00:01.500]hello\n[00:02.750]world\n[00:04.000]end")
        assertEquals(1500L, lines[0].startMs)
        assertEquals(2750L, lines[1].startMs)
        assertEquals(4000L, lines[2].startMs)
    }

    @Test
    fun singleDigitFractionIsTenths() {
        val lines = Lrc.parse("[00:01.5]hello\n[00:02.0]world\n[00:03.0]end")
        assertEquals(1500L, lines[0].startMs)
        assertEquals(2000L, lines[1].startMs)
    }

    @Test
    fun multipleTimestampsRepeatOneLine() {
        val lines = Lrc.parse("[00:10.00][00:20.00]same words\n[00:30.00]next")
        assertEquals(3, lines.size)
        assertEquals(10_000L, lines[0].startMs)
        assertEquals(20_000L, lines[1].startMs)
        assertEquals("same words", lines[1].text)
    }

    @Test
    fun globalOffsetTagShiftsEveryLine() {
        val lines = Lrc.parse("[offset:-400]\n[00:05.00]a\n[00:06.00]b\n[00:07.00]c")
        assertEquals(4600L, lines[0].startMs)
        assertEquals(6600L, lines[2].startMs)
    }

    @Test
    fun metadataLinesAreIgnored() {
        val lines = Lrc.parse("[ar:Someone]\n[ti:Title]\n[00:01.00]a\n[00:02.00]b\n[00:03.00]c")
        assertEquals(3, lines.size)
        assertEquals("a", lines[0].text)
    }

    @Test
    fun enhancedLrcKeepsTextBeforeFirstWordTag() {
        val lines = Lrc.parse("[00:10.00]Oh <00:10.50>hello <00:11.20>world\n[00:12.00]next\n[00:14.00]end")
        val words = lines[0].words
        assertEquals(3, words.size)
        assertEquals("Oh ", words[0].text)
        assertEquals(10_500L, words[1].startMs)
        assertEquals(11_200L, words[2].startMs)
        assertEquals(12_000L, words[2].endMs)
    }

    @Test
    fun linesEndWhereTheNextOneStarts() {
        val lines = Lrc.parse("[00:10.00]first\n[00:15.00]second")
        assertEquals(15_000L, lines[0].endMs)
        assertEquals(15_000L + 4000, lines[1].endMs)
    }

    @Test
    fun captionSegmentsUseTheirOwnOffsets() {
        val json = """
            {"events":[
              {"tStartMs":10000,"dDurationMs":3000,"segs":[
                 {"utf8":"찾","tOffsetMs":0},
                 {"utf8":"았","tOffsetMs":400},
                 {"utf8":"다","tOffsetMs":900}
              ]},
              {"tStartMs":14000,"dDurationMs":2000,"segs":[{"utf8":"다음 줄"}]}
            ]}
        """.trimIndent()
        val lines = Lrc.parseJson3(json)
        assertEquals(2, lines.size)
        assertEquals(10_000L, lines[0].startMs)
        assertEquals(10_400L, lines[0].words[1].startMs)
        assertEquals(10_900L, lines[0].words[2].startMs)
        assertEquals(13_000L, lines[0].endMs)
        // A segment without its own offset starts at the event, not 20 seconds later.
        assertEquals(14_000L, lines[1].startMs)
    }

    @Test
    fun captionNewlineSplitsIntoTwoLines() {
        val json = """
            {"events":[
              {"tStartMs":1000,"dDurationMs":4000,"segs":[
                 {"utf8":"hello","tOffsetMs":0},
                 {"utf8":"\n","tOffsetMs":1500},
                 {"utf8":"world","tOffsetMs":1500}
              ]}
            ]}
        """.trimIndent()
        val lines = Lrc.parseJson3(json)
        assertEquals(2, lines.size)
        assertEquals(1000L, lines[0].startMs)
        assertEquals(2500L, lines[1].startMs)
        assertEquals("world", lines[1].text)
    }

    @Test
    fun activeLineUsesTheLastStartedTimestamp() {
        val lines = listOf(line(0), line(1000), line(2000))
        assertEquals(-1, Lrc.activeIndex(lines, -1))
        assertEquals(0, Lrc.activeIndex(lines, 0))
        assertEquals(0, Lrc.activeIndex(lines, 999))
        assertEquals(1, Lrc.activeIndex(lines, 1000))
        assertEquals(2, Lrc.activeIndex(lines, 99_000))
    }

    @Test
    fun offsetIsMeasuredAgainstTheCaptionTrack() {
        val file = (0 until 8).map { i ->
            LyricLine(i * 5000L, i * 5000L + 4000, "line number $i here")
        }
        // The video has a two second intro, so the same words sit two seconds later.
        val captions = (0 until 8).map { i ->
            LyricLine(i * 5000L + 2000, i * 5000L + 6000, "line number $i here")
        }
        val offset = LyricsAlign.estimateOffset(file, captions)
        assertNotNull(offset)
        assertEquals(2000L, offset)
    }

    @Test
    fun unrelatedCaptionsProduceNoOffset() {
        val file = (0 until 8).map { i -> LyricLine(i * 5000L, i * 5000L + 4000, "사랑은 언제나 그 자리에") }
        val captions = (0 until 8).map { i -> LyricLine(i * 5000L, i * 5000L + 4000, "[Music]") }
        assertEquals(null, LyricsAlign.estimateOffset(file, captions))
    }

    @Test
    fun captionWordsAreAttachedInFileTime() {
        val file = listOf(
            LyricLine(1000, 4000, "hello world"),
            LyricLine(4000, 7000, "second line")
        )
        val captions = listOf(
            LyricLine(
                3000, 6000, "hello world",
                listOf(LyricWord("hello ", 3000, 3500), LyricWord("world", 3500, 4200))
            )
        )
        val out = LyricsAlign.attachWords(file, captions, 2000)
        assertEquals(2, out[0].words.size)
        // Shifted back into the lyric file's time base.
        assertEquals(1000L, out[0].words[0].startMs)
        assertTrue(out[1].words.isEmpty())
    }

    @Test
    fun bareTitleDropsEveryBracket() {
        assertEquals("내꺼 하는 법", LyricsRepository.bareTitle("내꺼 하는 법 (국어 Ver.)"))
        assertEquals("hello world", LyricsRepository.bareTitle("hello world [Official Video]"))
        assertEquals("Song", LyricsRepository.bareTitle("Song 【가사】"))
    }

    @Test
    fun koreanVersionTitleStillOffersTheSongName() {
        // The upload that lost its lyrics: the artist, the stage name in brackets and the
        // version tag all sit between the search endpoint and the song's own name.
        val track = Track(id = "vid", title = "유니(Yuni) - 내꺼 하는 법 (국어 Ver.)", artist = "유니")
        val titles = LyricsRepository.candidates(track).map { it.first }
        assertTrue(titles.contains("내꺼 하는 법"))
        assertTrue(titles.contains("유니 - 내꺼 하는 법"))
    }

    @Test
    fun duplicateTimestampsCollapse() {
        val lines = Lrc.parse("[00:01.00]same\n[00:01.00]same\n[00:02.00]next")
        assertEquals(2, lines.size)
    }

    private fun line(start: Long) = LyricLine(start, start + 1000, "line $start")
}
