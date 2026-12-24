package dev.lelonio.square.velo.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import dev.lelonio.square.velo.net.Http
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * v2.15.10 (Mochy Music pipeline): reads a googlevideo stream in sequential 1 MiB Range
 * requests instead of one long open-ended response.
 *
 * Why: a single long response can be cut by the CDN after a while (the next read returns
 * -1, which ExoPlayer reads as the end of the stream - the song "ends" early), and a moved
 * position (a seek, a retry) forces a brand new connection. With the total length known from
 * the `clen` parameter of a googlevideo url, the stream is read in [CHUNK_LENGTH] ranges:
 *
 *  - a chunk boundary is NOT an end of stream: when a chunk is finished and the total length
 *    still has bytes, the next range is opened and reading continues seamlessly;
 *  - the end of stream is only reported once the spec's own length (or `clen`) is reached;
 *  - when the length cannot be known, or the requested position is past the total, the data
 *    source falls back to the old pass-through read of one response.
 *
 * Pure maths lives in [ChunkedRange] so the boundaries can be unit-tested without a network.
 */
object ChunkedRange {

    /** The size of one sequential Range request: 1 MiB. */
    const val CHUNK_LENGTH = 1024L * 1024L

    const val UNKNOWN = C.LENGTH_UNSET.toLong()

    fun isGooglevideoHost(host: String?): Boolean {
        val h = host?.lowercase()?.trim() ?: return false
        return h == "googlevideo.com" || h.endsWith(".googlevideo.com")
    }

    private val hostPattern = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://([^/?#]+)")

    /**
     * The total byte length a googlevideo url declares in its `clen` query parameter.
     * Null for any other host, a missing `clen`, or an unreadable value. Parsed by hand so
     * the rule is usable without a phone ([dev.lelonio.square.velo.V21510Test]).
     */
    fun totalFromUrl(url: String?): Long? {
        val raw = url ?: return null
        val host = hostPattern.find(raw)?.groupValues?.get(1)?.substringBefore(':') ?: return null
        if (!isGooglevideoHost(host)) return null
        val query = raw.substringAfter('?', "").substringBefore('#')
        val clen = query.split('&')
            .firstOrNull { it.startsWith("clen=") }
            ?.substringAfter("clen=")
            ?.toLongOrNull()
            ?: return null
        return clen.takeIf { it > 0L }
    }

    /** Whether [position] of a stream with [total] length can be read in chunks. */
    fun useChunking(total: Long?, position: Long): Boolean =
        total != null && total > 0L && position >= 0L && position <= total

    /**
     * The length of the Range request that starts at [position] and never crosses the spec's
     * [specEnd] (or the stream's [total]). 0 when there is nothing left to read.
     */
    fun chunkLength(position: Long, specEnd: Long, chunk: Long = CHUNK_LENGTH): Long {
        if (position < 0L || specEnd <= position) return 0L
        return minOf(chunk, specEnd - position)
    }

    /**
     * The absolute end of the request: the spec's own length when it has one, else the
     * stream's total length; both capped by the total when it is known.
     */
    fun specEnd(position: Long, specLength: Long, total: Long): Long {
        val byTotal = if (total > 0L) total else Long.MAX_VALUE
        val bySpec = if (specLength != UNKNOWN && specLength >= 0L) position + specLength else Long.MAX_VALUE
        return minOf(byTotal, bySpec)
    }

    /** After a chunk ends at [position], whether more bytes of the spec remain. */
    fun hasMoreAfterChunk(position: Long, specEnd: Long): Boolean = position < specEnd

    /** What to do when a chunk stops before its end (v2.15.10). */
    enum class ChunkCut { RETRY_AT_POSITION, ADVANCE_TO_NEXT_CHUNK, FAIL }

    /**
     * A short read / dropped connection before [chunkEnd] is retried at the current [position]
     * up to [maxRetries] times; only then does it fail (never EOS). When [position] reached
     * [chunkEnd] the next chunk is opened.
     */
    fun onChunkCut(
        position: Long,
        chunkEnd: Long,
        retries: Int,
        maxRetries: Int = ChunkedStreamDataSource.MAX_CHUNK_RETRIES
    ): ChunkCut = when {
        position >= chunkEnd -> ChunkCut.ADVANCE_TO_NEXT_CHUNK
        retries < maxRetries -> ChunkCut.RETRY_AT_POSITION
        else -> ChunkCut.FAIL
    }

    /** How many bytes [open] reports for a spec starting at [position]. */
    fun openLength(position: Long, specLength: Long, total: Long): Long {
        val remaining = (if (total > 0L) total - position else UNKNOWN).coerceAtLeast(0L)
        return when {
            specLength != UNKNOWN && specLength >= 0L ->
                if (total > 0L) minOf(specLength, remaining) else specLength
            total > 0L -> remaining
            else -> UNKNOWN
        }
    }
}

/**
 * The DataSource that performs [ChunkedRange]'s sequential Range reads. One OkHttpDataSource
 * is created per chunk (URLs are bound to their User-Agent, and the shared OkHttp client
 * keeps the connection alive between chunks, so a chunk switch is one cheap request).
 */
@OptIn(UnstableApi::class)
class ChunkedStreamDataSource(
    private val client: OkHttpClient = Http.mediaClient,
    private val userAgent: String,
    private val spec: DataSpec,
    /** An explicit total length when the caller already knows it; `clen` is used otherwise. */
    explicitTotal: Long? = null
) : BaseDataSource(true) {

    private var upstream: HttpDataSource? = null
    private var specEnd: Long = 0L
    private var position: Long = 0L
    private var chunkEnd: Long = 0L
    private var chunkRetries: Int = 0
    private var passthrough = false
    private var passthroughRemaining: Long = ChunkedRange.UNKNOWN
    private var opened = false
    private var ended = false
    private val total: Long = explicitTotal ?: (ChunkedRange.totalFromUrl(spec.uri.toString()) ?: ChunkedRange.UNKNOWN)

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val start = dataSpec.position.coerceAtLeast(0L)
        position = start
        if (!ChunkedRange.useChunking(total, start)) {
            // No known length (or a position past the end): the original pass-through read.
            passthrough = true
            val http = newHttp()
            upstream = http
            val length = http.open(dataSpec)
            passthroughRemaining = length
            opened = true
            transferStarted(dataSpec)
            return length
        }
        passthrough = false
        specEnd = ChunkedRange.specEnd(start, dataSpec.length, total)
        if (start >= specEnd) {
            opened = true
            ended = true
            transferStarted(dataSpec)
            return 0L
        }
        openChunk(start)
        chunkRetries = 0
        opened = true
        transferStarted(dataSpec)
        return ChunkedRange.openLength(start, dataSpec.length, total)
    }

    private fun newHttp(): HttpDataSource =
        OkHttpDataSource.Factory(client)
            .setUserAgent(userAgent)
            .createDataSource()

    private fun openChunk(at: Long) {
        closeUpstream()
        val len = ChunkedRange.chunkLength(at, specEnd)
        if (len <= 0L) {
            ended = true
            return
        }
        val range = DataSpec.Builder()
            .setUri(spec.uri)
            .setPosition(at)
            .setLength(len)
            .build()
        val http = newHttp()
        upstream = http
        http.open(range)
        chunkEnd = at + len
        position = at
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (passthrough) {
            if (passthroughRemaining == 0L) return C.RESULT_END_OF_INPUT
            val http = upstream ?: return C.RESULT_END_OF_INPUT
            val want = if (passthroughRemaining == ChunkedRange.UNKNOWN) length
            else minOf(passthroughRemaining, length.toLong()).toInt()
            val read = http.read(buffer, offset, want)
            if (read == C.RESULT_END_OF_INPUT) return C.RESULT_END_OF_INPUT
            if (passthroughRemaining != ChunkedRange.UNKNOWN) passthroughRemaining -= read
            bytesTransferred(read)
            return read
        }
        if (ended) return C.RESULT_END_OF_INPUT
        while (true) {
            // A finished chunk is not the end of the stream: open the next range and carry on.
            if (position >= chunkEnd) {
                if (!ChunkedRange.hasMoreAfterChunk(position, specEnd)) {
                    ended = true
                    return C.RESULT_END_OF_INPUT
                }
                openChunk(position)
                chunkRetries = 0
                if (ended) return C.RESULT_END_OF_INPUT
            }
            val http = upstream ?: return C.RESULT_END_OF_INPUT
            val want = minOf(chunkEnd - position, length.toLong()).toInt()
            if (want <= 0) continue
            val read = try {
                http.read(buffer, offset, want)
            } catch (e: IOException) {
                // A connection that dropped mid-chunk is retried from the exact byte it reached
                // (v2.15.10), up to MAX_CHUNK_RETRIES times; after that the error is handed up
                // so PlaybackManager retries with a fresh url at the same position instead of
                // treating the song as ended.
                if (ChunkedRange.onChunkCut(position, chunkEnd, chunkRetries) == ChunkedRange.ChunkCut.RETRY_AT_POSITION) {
                    chunkRetries++
                    closeUpstream()
                    openChunk(position)
                    continue
                }
                throw e
            }
            if (read == C.RESULT_END_OF_INPUT) {
                when (ChunkedRange.onChunkCut(position, chunkEnd, chunkRetries)) {
                    ChunkedRange.ChunkCut.ADVANCE_TO_NEXT_CHUNK -> continue
                    ChunkedRange.ChunkCut.RETRY_AT_POSITION -> {
                        // The range stopped short of its end (a closed response, a CDN cut). This
                        // is NOT the end of the stream: resume from `position`.
                        chunkRetries++
                        closeUpstream()
                        openChunk(position)
                        continue
                    }
                    ChunkedRange.ChunkCut.FAIL -> throw IOException(
                        "청크 응답이 예상보다 일찍 끝났습니다 ($position/$chunkEnd) · ${MAX_CHUNK_RETRIES}회 재시도 실패"
                    )
                }
            }
            position += read
            bytesTransferred(read)
            return read
        }
    }

    override fun getUri(): Uri? = spec.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream?.responseHeaders ?: emptyMap()

    @Throws(IOException::class)
    override fun close() {
        try {
            closeUpstream()
        } finally {
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    private fun closeUpstream() {
        try {
            upstream?.close()
        } catch (_: IOException) {
            // The next chunk replaces it anyway.
        } finally {
            upstream = null
        }
    }

    companion object {
        /** How many times one chunk's short read or broken connection is retried at the same position. */
        const val MAX_CHUNK_RETRIES = 3
    }
}
