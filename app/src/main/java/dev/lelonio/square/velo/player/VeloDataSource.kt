package dev.lelonio.square.velo.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import dev.lelonio.square.velo.net.Http
import java.io.IOException

/**
 * A DataSource that accepts `velo://` uris and opens the real googlevideo url behind
 * them. Keeping the queue in velo uris means ExoPlayer can hold the whole queue (and the
 * notification can show next/previous) without resolving every stream up front.
 *
 * Two things matter here:
 *  - googlevideo binds a url to the user agent that requested it, so every open sets the
 *    agent of the client that issued *this* url (see [ResolvedStream.userAgent]) rather
 *    than one fixed app string.
 *  - ExoPlayer's loader only handles [IOException]. A resolver failure handed up as
 *    IllegalStateException kills the loading thread and the UI waits in silence, so any
 *    other throwable is wrapped, and a 403/410 is answered by moving to the next client
 *    rather than by asking the same one again.
 */
@OptIn(UnstableApi::class)
class VeloDataSource : BaseDataSource(true) {

    private var upstream: HttpDataSource? = null
    private var chunked: ChunkedStreamDataSource? = null
    private var bytesRemaining: Long = 0
    private var opened = false
    private var currentUri: Uri? = null

    private class Target(val spec: DataSpec, val userAgent: String)

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        currentUri = dataSpec.uri
        val videoId = if (dataSpec.uri.scheme == StreamResolver.SCHEME) {
            dataSpec.uri.lastPathSegment
        } else {
            null
        }

        var attempt = 0
        // Every url this open was already refused for, so a resolver that keeps handing
        // back the same client cannot turn the retry into a loop.
        val refused = HashSet<String>()
        while (true) {
            val target = try {
                resolveTarget(dataSpec)
            } catch (e: IOException) {
                throw e
            } catch (t: Throwable) {
                throw IOException("스트림을 준비하지 못했습니다: ${t.message ?: t.javaClass.simpleName}", t)
            }

            try {
                val length = openUpstream(target.spec, target.userAgent)
                bytesRemaining = length
                opened = true
                transferStarted(dataSpec)
                return length
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                closeUpstream()
                val expired = e.responseCode == 403 || e.responseCode == 410
                if (!expired || videoId == null) {
                    throw IOException(
                        "스트림 요청이 거부되었습니다 (HTTP ${e.responseCode})",
                        e
                    )
                }
                // A 403 means this url did not work for the client that issued it: the
                // client itself is the problem (a token bound to another address, a bot
                // check on that profile), so it is dropped at once and the resolver picks
                // the next one. Re-asking the same client only burns a request and hands
                // back an url that 403s again, which is what used to kill playback here.
                val refusedKey = StreamFallback.key(target.userAgent, target.spec.uri.toString())
                val alreadyRefused = !refused.add(refusedKey)
                StreamResolver.rejectAgent(videoId, target.userAgent)
                StreamResolver.invalidate(videoId)
                attempt++
                if (alreadyRefused || !StreamFallback.shouldRetry(attempt)) {
                    throw IOException(
                        "스트림 요청이 거부되었습니다 (HTTP ${e.responseCode})",
                        e
                    )
                }
                continue
            } catch (e: IOException) {
                closeUpstream()
                throw e
            }
        }
    }

    private fun resolveTarget(dataSpec: DataSpec): Target {
        if (dataSpec.uri.scheme != StreamResolver.SCHEME) {
            return Target(dataSpec, DEFAULT_AGENT)
        }
        val resolved = StreamResolver.resolveBlocking(dataSpec.uri)
        return Target(
            dataSpec.buildUpon().setUri(Uri.parse(resolved.url)).build(),
            resolved.userAgent.ifBlank { DEFAULT_AGENT }
        )
    }

    @Throws(IOException::class)
    private fun openUpstream(spec: DataSpec, userAgent: String): Long {
        closeUpstream()
        // v2.15.10 (Mochy Music pipeline): a googlevideo url whose total length is known
        // (`clen`) is read in sequential 1 MiB Range requests. A chunk boundary is not the
        // end of the stream, and a dropped long response cannot "end" the song early.
        val total = ChunkedRange.totalFromUrl(spec.uri.toString())
        if (ChunkedRange.useChunking(total, spec.position)) {
            val cs = ChunkedStreamDataSource(Http.mediaClient, userAgent, spec, total)
            chunked = cs
            return try {
                cs.open(spec)
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                chunked = null
                throw e
            } catch (e: IOException) {
                chunked = null
                throw e
            }
        }
        // v2.15.9 (from Lite v1.1.3): the audio is read through the app's shared OkHttp
        // client instead of a fresh HttpURLConnection per open. The client keeps its
        // connection pool alive (keep-alive, HTTP/2 reuse, DNS cache), so a retry or the
        // next range of the same song reuses the socket instead of paying for a new
        // DNS + TCP + TLS handshake. The data source itself is still made per open,
        // because a googlevideo url is bound to the User-Agent of the client profile that
        // issued it.
        val http = OkHttpDataSource.Factory(Http.mediaClient)
            .setUserAgent(userAgent)
            .createDataSource()
        upstream = http
        return http.open(spec)
    }

    private fun closeUpstream() {
        try {
            chunked?.close()
        } catch (_: IOException) {
            // The next open replaces it anyway.
        } finally {
            chunked = null
        }
        try {
            upstream?.close()
        } catch (_: IOException) {
            // The next open replaces it anyway.
        } finally {
            upstream = null
        }
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        chunked?.let { cs ->
            if (bytesRemaining == 0L) return -1
            val want = if (bytesRemaining == -1L) length else minOf(bytesRemaining, length.toLong()).toInt()
            val read = cs.read(buffer, offset, want)
            if (read == -1) return -1
            if (bytesRemaining != -1L) bytesRemaining -= read
            bytesTransferred(read)
            return read
        }
        if (bytesRemaining == 0L) return -1
        val upstream = this.upstream ?: return -1
        val toRead = if (bytesRemaining == -1L) length else minOf(bytesRemaining, length.toLong()).toInt()
        val read = upstream.read(buffer, offset, toRead)
        if (read == -1) return -1
        if (bytesRemaining != -1L) bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = currentUri

    override fun getResponseHeaders(): Map<String, List<String>> =
        chunked?.responseHeaders ?: upstream?.responseHeaders ?: emptyMap()

    @Throws(IOException::class)
    override fun close() {
        try {
            closeUpstream()
        } finally {
            currentUri = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    companion object {
        /** Only used for the rare non-velo spec; every velo url carries its own agent. */
        const val DEFAULT_AGENT = "VeloMusic/1.0.1 (Android)"
    }
}

class VeloDataSourceFactory : DataSource.Factory {
    override fun createDataSource(): DataSource = VeloDataSource()
}

/**
 * The retry rule of [VeloDataSource.open], kept apart so it can be checked without the
 * network: a refused url is never tried twice with the same client, and the chain may run
 * through every client the resolver can offer.
 */
object StreamFallback {

    fun key(userAgent: String, url: String): String = userAgent + "\n" + url

    fun shouldRetry(attempt: Int, max: Int = StreamResolver.MAX_STREAM_ATTEMPTS): Boolean =
        attempt < max
}
