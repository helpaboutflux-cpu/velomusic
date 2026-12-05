package com.velomusic.app

import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricWord
import com.velomusic.app.net.Lyrics
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.net.Ttml
import com.velomusic.app.player.StreamFallback
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.StreamUrlCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What 1.6.2 fixes:
 *  - a 403 no longer re-asks the client that produced it: the first refusal drops that
 *    client, and the chain may run through every client there is,
 *  - a stream url that was refused is gone from every cache, so it cannot be handed out
 *    again,
 *  - a client that refused on this network is tried last for the next songs too,
 *  - catalogue rows come back with the Korean title/artist even when only the US store
 *    answers the search,
 *  - a word-timed lyric is preferred over a line-timed one,
 *  - Apple's TTML is read with its syllable timing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V162Test {

    @Test
    fun aRefusedUrlIsNeverRetriedWithTheSameClient() {
        val key = StreamFallback.key("agent-a", "https://x/1")
        assertEquals(key, StreamFallback.key("agent-a", "https://x/1"))
        assertTrue(StreamFallback.shouldRetry(1))
        assertTrue("five clients must all be reachable", StreamFallback.shouldRetry(5))
        assertFalse(StreamFallback.shouldRetry(StreamResolver.MAX_STREAM_ATTEMPTS))
        assertEquals(7, StreamResolver.MAX_STREAM_ATTEMPTS)
        assertTrue("more attempts than clients", StreamResolver.MAX_STREAM_ATTEMPTS > InnerTube.playerClients.size)
    }

    @Test
    fun thePlayerChainHasEveryFallbackClient() {
        val labels = InnerTube.playerClients.map { it.label }
        assertEquals(listOf("ANDROID_VR", "ANDROID", "IOS", "VISIONOS"), labels)
        assertTrue("the newPipe fallback is separate", InnerTube.playerClients.none { it.label.contains("NPE") })
    }

    @Test
    fun aRefusedClientIsDemotedForLaterSongsToo() {
        StreamResolver.clearDemotions()
        val agent = InnerTube.androidVrClient.userAgent
        StreamResolver.penalizeAgent(agent, now = 1_000L)
        assertTrue(StreamResolver.isDemoted(agent, now = 1_001L))
        assertFalse(StreamResolver.isDemoted(agent, now = 1_000L + StreamResolver.AGENT_COOLDOWN_MS + 1))
        assertTrue(StreamResolver.demotedAgents(now = 2_000L).contains(agent))
        StreamResolver.clearDemotions()
        assertFalse(StreamResolver.isDemoted(agent))
    }

    @Test
    fun rejectionAlsoDemotesAndIsKeptPerVideo() {
        StreamResolver.clearRejections()
        StreamResolver.clearDemotions()
        StreamResolver.rejectAgent("vid1", InnerTube.iosClient.userAgent)
        assertTrue(StreamResolver.rejectedAgents("vid1").contains(InnerTube.iosClient.userAgent))
        assertTrue("a client that refused is tried last next time", StreamResolver.isDemoted(InnerTube.iosClient.userAgent))
        assertTrue(StreamResolver.rejectedAgents("vid2").isEmpty())
        StreamResolver.clearRejections()
        StreamResolver.clearDemotions()
    }

    @Test
    fun invalidateAlsoDropsTheReadyToPlayUrl() {
        StreamUrlCache.clear()
        val agent = InnerTube.androidVrClient.userAgent
        StreamUrlCache.put(
            "audio", "abc",
            com.velomusic.app.player.ResolvedStream("https://x/1", "audio/mp4", 140, 0, agent)
        )
        StreamUrlCache.put(
            "video", "abc",
            com.velomusic.app.player.ResolvedStream("https://x/2", "video/mp4", 18, 360, agent)
        )
        assertNotNull(StreamUrlCache.get("audio", "abc"))
        StreamResolver.invalidate("abc")
        assertEquals(null, StreamUrlCache.get("audio", "abc"))
        assertEquals(null, StreamUrlCache.get("video", "abc"))
        assertEquals(0, StreamUrlCache.size())
    }

    // ---- Korean titles -----------------------------------------------------

    @Test
    fun koreanLookupAsksTheKoreanStoreByTrackId() {
        val url = ITunes.lookupUrl(listOf("1696920293", "1851164152"))
        assertTrue(url.contains("country=KR"))
        assertTrue(url.contains("id=1696920293,1851164152"))
        assertTrue(url.contains("lang=ko_kr"))
    }

    @Test
    fun onlyACatalogueIdIsLookedUpInKorea() {
        val itunes = ITunes.numericId(
            com.velomusic.app.data.Track(id = "itunes:1696920293", title = "How to be mine", artist = "Ayatsuno Yuni")
        )
        assertEquals("1696920293", itunes)
        assertEquals(null, ITunes.numericId(com.velomusic.app.data.Track(id = "dQw4w9WgXcQ", title = "a", artist = "b")))
    }

    // ---- lyrics: word timing wins ------------------------------------------

    private fun line(text: String, start: Long, words: Int = 0): LyricLine {
        val w = if (words >= 2) (0 until words).map {
            LyricWord("w$it", start + it * 100, start + it * 100 + 90)
        } else emptyList()
        return LyricLine(start, start + 3000, text, w)
    }

    @Test
    fun autoPrefersWordTimingOverLineTiming() {
        val lined = Lyrics(listOf(line("a", 0), line("b", 3000), line("c", 6000)), "LRCLIB", synced = true)
        val worded = Lyrics(
            listOf(line("a", 0, 3), line("b", 3000, 3), line("c", 6000, 3)),
            "Apple Music",
            synced = true
        )
        val plain = Lyrics(listOf(line("a", 0), line("b", 3000)), "lyrics.ovh", synced = false)
        assertEquals("Apple Music", LyricsRepository.best(listOf(plain, lined, worded))?.source)
        assertEquals("LRCLIB", LyricsRepository.best(listOf(plain, lined))?.source)
    }

    @Test
    fun appleTtmlIsReadWithSyllableTiming() {
        val xml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="00:00:12.500" end="00:00:16.000">
                  <span begin="00:00:12.500" end="00:00:13.000">Past </span>
                  <span begin="00:00:13.000" end="00:00:13.800">lives </span>
                  <span begin="00:00:13.800" end="00:00:16.000">couldn't ever come</span>
                </p>
                <p begin="00:00:16.200" end="00:00:19.000">Lost love is sweeter</p>
              </div></body>
            </tt>
        """.trimIndent()
        val lines = Ttml.parse(xml)
        assertEquals(2, lines.size)
        assertEquals(12_500L, lines[0].startMs)
        assertEquals("Past lives couldn't ever come", lines[0].text)
        assertTrue("word timing", lines[0].words.size >= 2)
        assertEquals(0, lines[1].words.size)
        assertEquals(16_200L, lines[1].startMs)
    }

    @Test
    fun ttmlHandlesEscapesAndMillisecondStamps() {
        val xml = """<p begin="0" end="4000"><span begin="0" end="900">Don't &amp; </span><span begin="900" end="2000">stop</span></p>"""
        val lines = Ttml.parse(xml)
        assertEquals(1, lines.size)
        assertEquals("Don't & stop", lines[0].text)
    }
}
