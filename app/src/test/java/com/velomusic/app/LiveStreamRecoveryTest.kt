package com.velomusic.app

import android.net.Uri
import com.velomusic.app.net.Http
import com.velomusic.app.net.InnerTube
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.StreamUrlCache
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The 1.6.1 recovery, against the real service: a song's audio url and a video's picture
 * url must both come out of the player chain and actually serve bytes with the agent that
 * asked for them. This is what "nothing plays" was about, so it is checked on the wire and
 * not only on fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LiveStreamRecoveryTest {

    private val testVideo = "dQw4w9WgXcQ"

    private fun fetchBytes(url: String, userAgent: String) {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-65535")
            .header("User-Agent", userAgent)
            .build()
        Http.client.newCall(request).execute().use { response ->
            assertTrue("http ${response.code} for $url", response.code == 200 || response.code == 206)
            val bytes = response.body?.bytes()
            assertNotNull(bytes)
            assertTrue("bytes ${bytes?.size}", (bytes?.size ?: 0) > 1000)
            println("${response.code} ${bytes!!.size} bytes ${response.header("Content-Type")}")
        }
    }

    @Test
    fun playerChainStillAnswersForASong() {
        InnerTube.warmUp()
        val data = InnerTube.playerBlocking(testVideo)
        assertTrue("playable: ${data.reason}", data.playable)
        assertFalse("a playable answer is not a refusal", data.refused)
        assertTrue("audio urls", data.audio.any { it.url != null })
        println("client agent=${data.userAgent.take(52)} reason=${data.reason}")
    }

    @Test
    fun audioStreamResolvesAndServesBytes() {
        val uri = Uri.parse(StreamResolver.audioUri(testVideo))
        val stream = StreamResolver.resolveBlocking(uri)
        assertTrue(stream.url.startsWith("http"))
        assertTrue("agent for the url", stream.userAgent.isNotBlank())
        println("audio itag=${stream.itag} mime=${stream.mime} agent=${stream.userAgent.take(52)}")
        fetchBytes(stream.url, stream.userAgent)

        // The url is kept for the next tap, which is what makes the first beat immediate.
        val again = StreamUrlCache.get("audio", testVideo)
        assertNotNull("stream url cache", again)
        assertEquals(stream.url, again!!.url)
    }

    @Test
    fun videoStreamResolvesAndServesBytes() {
        val stream = StreamResolver.resolveBlocking(Uri.parse(StreamResolver.videoUri(testVideo)))
        assertTrue(stream.url.startsWith("http"))
        assertTrue("agent for the url", stream.userAgent.isNotBlank())
        println("video itag=${stream.itag} ${stream.height}p agent=${stream.userAgent.take(52)}")
        fetchBytes(stream.url, stream.userAgent)
    }
}
