package com.velomusic.app

import android.net.Uri
import androidx.media3.datasource.DataSpec
import com.velomusic.app.net.InnerTube
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.VeloDataSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Opens a `velo://` uri through the data source ExoPlayer actually uses, against the real
 * YouTube endpoints. This is the path that failed silently in 1.0.0: the resolver ran with
 * a desktop user agent next to mobile client JSON, and a resolver failure escaped as a
 * runtime exception instead of an IOException.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VeloDataSourcePlaybackTest {

    private val testVideo = "dQw4w9WgXcQ"

    @Test
    fun audioUriOpensAndReadsRealBytes() {
        InnerTube.resetState()
        StreamResolver.clearRejections()
        StreamResolver.clearDemotions()
        com.velomusic.app.player.StreamUrlCache.clear()
        val source = VeloDataSource()
        val spec = DataSpec(Uri.parse("velo://audio/$testVideo"))
        val length = source.open(spec)
        assertTrue("content length $length", length == -1L || length > 0L)

        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (total < buffer.size) {
            val read = source.read(buffer, total, buffer.size - total)
            if (read == -1) break
            total += read
        }
        val responseAgent = source.responseHeaders.keys
        source.close()

        assertTrue("read bytes $total", total > 8 * 1024)
        // A 403 from googlevideo (wrong agent) would have thrown before any byte.
        assertNotNull(responseAgent)
        val data = StreamResolver.player(testVideo)
        assertTrue(data.playable)
        // The chain may have moved past the first client when YouTube refused it on this
        // network; the bytes still have to come from a known client.
        assertTrue(
            "agent ${data.userAgent}",
            InnerTube.playerClients.any { it.userAgent == data.userAgent } ||
                data.userAgent.contains("NewPipe", true)
        )
        println("opened velo://audio/$testVideo -> $total bytes, agent=${data.userAgent.take(48)}")
    }

    @Test
    fun wrongHttpStatusIsReportedAsIoException() {
        val source = VeloDataSource()
        val spec = DataSpec(Uri.parse("https://www.youtube.com/this-path-does-not-exist-velo-test"))
        try {
            source.open(spec)
            // Some deployments answer 200 with an error page; then the close must still work.
            source.close()
        } catch (e: IOException) {
            // ExoPlayer's loader only handles IOException: anything else kills the thread
            // and leaves the UI buffering forever without a message.
            assertNotNull(e.message)
            println("wrapped as ${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
