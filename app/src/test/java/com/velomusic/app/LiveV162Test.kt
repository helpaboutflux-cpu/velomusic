package com.velomusic.app

import android.net.Uri
import com.velomusic.app.data.Track
import com.velomusic.app.net.Http
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.InnerTube
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.StreamUrlCache
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The 1.6.2 fix, on the wire: after a client's urls are refused (the phone's 403), the
 * resolver hands out a url from another client and that url really serves bytes; and a
 * song whose English title only the US store knows comes back in Korean.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveV162Test {

    private val testVideo = "dQw4w9WgXcQ"

    private fun fetchBytes(url: String, userAgent: String) {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-65535")
            .header("User-Agent", userAgent)
            .build()
        Http.client.newCall(request).execute().use { response ->
            assertTrue("http ${response.code}", response.code == 200 || response.code == 206)
            val bytes = response.body?.bytes()
            assertNotNull(bytes)
            assertTrue("bytes ${bytes?.size}", (bytes?.size ?: 0) > 1000)
        }
    }

    @Test
    fun aRefusedClientIsSkippedAndTheNextOneServesBytes() {
        InnerTube.resetState()
        InnerTube.warmUp()
        StreamResolver.clearRejections()
        StreamResolver.clearDemotions()
        StreamUrlCache.clear()

        val refused = InnerTube.playerClients.first().userAgent
        // This is what a 403 from the phone's network does to a client.
        StreamResolver.rejectAgent(testVideo, refused)

        val stream = StreamResolver.resolveBlocking(Uri.parse(StreamResolver.audioUri(testVideo)))
        assertTrue(stream.url.startsWith("http"))
        assertNotEquals("a refused client must not be used again", refused, stream.userAgent)
        println("after refusal: agent=${stream.userAgent.take(48)} itag=${stream.itag}")
        fetchBytes(stream.url, stream.userAgent)

        StreamResolver.clearRejections()
        StreamResolver.clearDemotions()
    }

    @Test
    fun theKoreanStoreGivesTheKoreanTitleOfAUsOnlySong() {
        // Exactly the row the phone showed: US store spelling, 2:12.
        val us = Track(
            id = "itunes:1696920293",
            title = "How to be mine",
            artist = "Ayatsuno Yuni",
            durationSec = 132
        )
        val korean = kotlinx.coroutines.runBlocking { ITunes.localize(listOf(us)) }.first()
        println("localized: ${korean.title} / ${korean.artist}")
        assertEquals("내꺼 하는 법", korean.title)
        assertEquals("아야츠노 유니", korean.artist)
        assertTrue(korean.match.orEmpty().contains("내꺼 하는 법"))
    }

    @Test
    fun pastLivesIsPickedAsWordTimedLyrics() {
        val track = Track(id = "velo-test-pastlives", title = "Past Lives", artist = "BØRNS", durationSec = 216)
        val first = kotlinx.coroutines.runBlocking {
            com.velomusic.app.net.LyricsRepository.load(track)
        }
        assertNotNull("any lyrics", first)
        val offers = com.velomusic.app.net.LyricsRepository.sources(track.id)
        offers.forEach { println("source ${it.name} -> ${it.state}") }
        val auto = com.velomusic.app.net.LyricsRepository.auto(track.id)
        println("auto -> ${auto?.source} words=${auto?.hasWordTiming} lines=${auto?.lines?.size}")
        assertEquals(true, auto?.hasWordTiming)
    }
}
