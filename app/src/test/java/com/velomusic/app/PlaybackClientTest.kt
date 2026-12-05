package com.velomusic.app

import com.velomusic.app.net.Format
import com.velomusic.app.net.Http
import com.velomusic.app.net.InnerTube
import com.velomusic.app.player.StreamResolver
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checks around the 1.0.1 playback fix: every client sends its own agent and client
 * headers, a response without direct urls is not treated as playable, and the urls each
 * client hands out really serve bytes to that same agent.
 */
class PlaybackClientTest {

    private val testVideo = "dQw4w9WgXcQ"

    private fun format(url: String?) = Format(
        itag = 140,
        mime = "audio/mp4; codecs=\"mp4a.40.2\"",
        bitrate = 128_000,
        url = url,
        contentLength = 0,
        height = 0,
        quality = ""
    )

    @Test
    fun clientProfilesUseMatchingAgentAndClientId() {
        val profiles = InnerTube.clientProfiles()

        val vr = profiles.first { it.startsWith("ANDROID_VR|") }
        assertTrue(vr, vr.contains("|28|1.60.19|"))
        assertTrue(vr, vr.endsWith("com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"))

        val android = profiles.first { it.startsWith("ANDROID|") }
        assertTrue(android, android.contains("|3|20.10.38|"))
        assertTrue(android, android.contains("com.google.android.youtube/"))

        val ios = profiles.first { it.startsWith("IOS|") }
        assertTrue(ios, ios.contains("|5|20.10.4|"))
        assertTrue(ios, ios.contains("com.google.ios.youtube/"))

        // The desktop browser string must never ride along with a mobile client.
        assertTrue(profiles.toString(), profiles.none { it.contains("Windows NT") && it.contains("Chrome") })
        // The VR client comes first so a phone gets direct urls immediately.
        assertEquals("ANDROID_VR", InnerTube.playerClients.first().label)
        // visionOS is the last client that still hands out urls without a proof-of-origin
        // token, so it is in the chain; the retired TV embed client is not.
        assertTrue(profiles.any { it.startsWith("VISIONOS|101|0.1|") })
        assertTrue(profiles.none { it.startsWith("TVHTML5_SIMPLY_EMBEDDED_PLAYER|") })
    }

    @Test
    fun playableRequiresADirectUrl() {
        assertTrue(InnerTube.computePlayable("OK", listOf(format("https://x")), emptyList()))
        assertTrue(InnerTube.computePlayable("OK", emptyList(), listOf(format("https://x"))))
        // signatureCipher only: the stream looks present but has no url to play.
        assertFalse(InnerTube.computePlayable("OK", listOf(format(null)), emptyList()))
        assertFalse(InnerTube.computePlayable("OK", emptyList(), listOf(format(null))))
        assertFalse(InnerTube.computePlayable("LOGIN_REQUIRED", listOf(format("https://x")), emptyList()))
        assertFalse(InnerTube.computePlayable("ERROR", listOf(format(null)), listOf(format(null))))
    }

    @Test
    fun eachClientServesItsOwnStreamUrlBytes() {
        InnerTube.resetState()
        InnerTube.warmUp()
        for (client in InnerTube.playerClients) {
            val data = InnerTube.playerWith(testVideo, client)
            assertTrue("${client.label} playable (${data.reason})", data.playable)
            assertEquals(client.label, client.userAgent, data.userAgent)
            val audio = StreamResolver.chooseAudio(data)
            assertNotNull("${client.label} audio format", audio)
            assertTrue("${client.label} audio url", audio!!.url!!.startsWith("http"))

            val request = Request.Builder()
                .url(audio.url!!)
                .header("User-Agent", data.userAgent)
                .header("Range", "bytes=0-65535")
                .build()
            Http.client.newCall(request).execute().use { response ->
                val code = response.code
                assertTrue("${client.label} http $code", code == 200 || code == 206)
                val bytes = response.body?.bytes()
                assertNotNull("${client.label} body", bytes)
                assertTrue("${client.label} bytes ${bytes?.size}", (bytes?.size ?: 0) > 1000)
                println("${client.label} itag=${audio.itag} ${audio.mime} ${audio.bitrate} -> $code ${bytes!!.size}B")
            }
        }
    }

    @Test
    fun rejectedAgentDropsTheCachedResponse() {
        val video = testVideo
        try {
            val data = StreamResolver.player(video, force = true)
            assertTrue("playable (${data.reason})", data.playable)
            assertNotNull(StreamResolver.cached(video))

            StreamResolver.rejectAgent(video, data.userAgent)
            assertTrue(StreamResolver.rejectedAgents(video).contains(data.userAgent))
            // A cached response from a refused client must no longer be served.
            assertNull(StreamResolver.cached(video))
        } finally {
            StreamResolver.clearRejections()
        }
    }

    @Test
    fun skippedAgentIsNotUsed() {
        val video = testVideo
        try {
            StreamResolver.rejectAgent(video, InnerTube.androidVrClient.userAgent)
            val data = StreamResolver.player(video, force = true)
            println("skipping ANDROID_VR -> playable=${data.playable} agent=${data.userAgent.take(40)} reason=${data.reason}")
            if (data.playable) {
                assertTrue(
                    "asked another client",
                    data.userAgent != InnerTube.androidVrClient.userAgent
                )
            }
        } finally {
            StreamResolver.clearRejections()
        }
    }

    @Test
    fun playerPrefersAClientWithProgressiveVideo() {
        InnerTube.warmUp()
        val data = InnerTube.playerBlocking(testVideo)
        assertTrue(data.playable)
        assertTrue(data.userAgent.isNotBlank())
        if (data.hasProgressiveVideo) {
            val video = StreamResolver.chooseVideo(data)
            assertNotNull(video)
            assertTrue(video!!.url!!.startsWith("http"))
            println("progressive itag=${video.itag} ${video.quality} via ${data.userAgent.take(40)}")
        }
    }
}
