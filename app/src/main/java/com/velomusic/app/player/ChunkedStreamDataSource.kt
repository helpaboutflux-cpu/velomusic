package com.velomusic.app.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import java.io.IOException
import java.net.URI

/**
 * VeloMusic Lite v1.1.7 — the 1 MiB sequential Range reader (Mochy Music pipeline, clean-room
 * numbers only; see THIRD-PARTY-NOTICES.md).
 *
 * A googlevideo audio url is a signed file on Google's edge servers. Asking for the whole song
 * in one long request means the edge can drop the connection half way (and the player treats
 * that as the end of the stream), and a single huge range is also the request that most often
 * comes back 403 when the URL is close to expiry. Mochy Music's answer is to read the file in
 * 1 MiB ranges and never mistake a range boundary for the end of the file:
 *
 *  - the total length is known from the `clen` query parameter of the googlevideo url (or a
 *    confirmed length handed in by the resolver);
 *  - each chunk asks for `Range: bytes=<start>-<end>` (media3's OkHttpDataSource adds the
 *    header from the child DataSpec's position and length);
 *  - when one chunk is exhausted [read] opens the next 1 MiB range instead of returning -1,
 *    so the decoder sees one continuous stream;
 *  - when the length is unknown or the requested position is past the end, [ChunkedStream]
 *    says the url does not qualify and [VeloDataSource] keeps its pass-through path.
 */
@OptIn(UnstableApi::class)
class ChunkedStreamDataSource(
    private val rootSpec: DataSpec,
    private val totalLength: Long,
    private val chunkSize: Long = ChunkedStream.CHUNK_LENGTH,
    private val sourceFactory: () -> HttpDataSource
) : BaseDataSource(true) {

    private var upstream: HttpDataSource? = null
    private var position: Long = 0L
    private var chunkEnd: Long = 0L
    private var remaining: Long = 0L
    private var opened = false
    private var resumes = 0

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        if (totalLength <= 0L || dataSpec.position > totalLength) {
            throw IOException("chunked request outside the file")
        }
        position = dataSpec.position
        val left = totalLength - position
        val asked = dataSpec.length
        remaining = if (asked != C.LENGTH_UNSET.toLong() && asked >= 0L) minOf(asked, left) else left
        if (remaining <= 0L) {
            opened = true
            return 0L
        }
        openChunk()
        opened = true
        return remaining
    }

    @Throws(IOException::class)
    private fun openChunk() {
        if (remaining <= 0L) return
        val start = position
        val len = ChunkedStream.nextChunkLength(start, totalLength, remaining, chunkSize)
        val child = rootSpec.buildUpon().setPosition(start).setLength(len).build()
        val source = sourceFactory()
        source.open(child)
        upstream = source
        chunkEnd = start + len
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0L) return -1
        while (true) {
            val source = upstream
            if (source == null || position >= chunkEnd) {
                // A range boundary is not the end of the stream: ask for the next 1 MiB at
                // the byte we are at (also continues from a seek inside the file).
                closeUpstream()
                if (remaining <= 0L) return -1
                openChunk()
                continue
            }
            val toRead = minOf(remaining, chunkEnd - position, length.toLong()).toInt()
            val read = try {
                source.read(buffer, offset, toRead)
            } catch (e: IOException) {
                // v1.1.7: a connection dropped in the middle of a range (EOFException, a reset,
                // a read timeout) is not the end of the song. Re-open the next range at the
                // current byte and continue, up to MAX_RESUMES times; after that throw so the
                // player's own retry asks for a fresh url at the same position instead of
                // taking a short stream as the end of the track.
                closeUpstream()
                if (ChunkedStream.canResume(position, totalLength, resumes)) {
                    resumes++
                    openChunk()
                    continue
                }
                throw e
            }
            if (read == -1) {
                // The edge closed this range before it was filled: resume at the current byte
                // (the next range request starts exactly there), up to MAX_RESUMES times. Only
                // past the last byte of the file is this a real end of stream.
                closeUpstream()
                if (position >= totalLength) {
                    remaining = 0L
                    return -1
                }
                if (ChunkedStream.canResume(position, totalLength, resumes)) {
                    resumes++
                    openChunk()
                    continue
                }
                throw IOException("스트림이 중간에 끊겼습니다 (${position}/${totalLength})")
            }
            position += read
            remaining -= read
            return read
        }
    }

    override fun getUri(): Uri? = upstream?.uri ?: rootSpec.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream?.responseHeaders ?: emptyMap()

    @Throws(IOException::class)
    override fun close() {
        closeUpstream()
        opened = false
    }

    private fun closeUpstream() {
        try {
            upstream?.close()
        } catch (_: IOException) {
        } finally {
            upstream = null
        }
    }
}

/** Pure rules of the chunked reader, so the ranges are checked without the network. */
object ChunkedStream {

    /** One range request reads 1 MiB. */
    const val CHUNK_LENGTH = 1024L * 1024L

    /** A googlevideo host: `googlevideo.com` or any `*.googlevideo.com` (rr1---sn-…). */
    fun isGoogleVideo(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()?.lowercase() ?: return false
        return host == "googlevideo.com" || host.endsWith(".googlevideo.com")
    }

    private val clen = Regex("[?&]clen=(\\d+)")

    /** The `clen` parameter of a googlevideo url (its file length in bytes), or 0 when absent. */
    fun clenOf(url: String): Long = clen.find(url)?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it > 0L } ?: 0L

    /**
     * The confirmed length of [url], or 0 when the reader has to stay on the pass-through
     * path: only googlevideo urls carry `clen`, and only a positive length can be chunked.
     */
    fun knownLength(url: String, confirmed: Long = 0L): Long {
        if (confirmed > 0L) return confirmed
        if (!isGoogleVideo(url)) return 0L
        return clenOf(url)
    }

    /** Whether [url] at [position] should be read in 1 MiB ranges rather than passed through. */
    fun qualifies(url: String, position: Long, confirmed: Long = 0L): Boolean {
        val total = knownLength(url, confirmed)
        return total > 0L && position >= 0L && position <= total
    }

    /** Bytes still to read from [position] for a request of [requested] (-1 = to the end). */
    fun remainingBytes(position: Long, requested: Long, total: Long): Long {
        if (position >= total) return 0L
        val left = total - position
        return if (requested < 0L) left else minOf(requested, left)
    }

    /**
     * The inclusive byte range of the next range request: `start..end` (HTTP `bytes=start-end`),
     * clamped to the last byte of the file so a range never asks past the end (which is the
     * 416 Range Not Satisfiable answer) and never returns an empty range before the end.
     */
    fun rangeFor(position: Long, total: Long, chunk: Long = CHUNK_LENGTH): LongRange {
        if (total <= 0L || position >= total || position < 0L) return LongRange.EMPTY
        val endExclusive = minOf(position + chunk.coerceAtLeast(1L), total)
        return position..(endExclusive - 1L)
    }

    /** How many bytes the next chunk (from [position]) may carry. */
    fun nextChunkLength(position: Long, total: Long, remaining: Long, chunk: Long = CHUNK_LENGTH): Long {
        if (remaining <= 0L || position >= total) return 0L
        return minOf(chunk.coerceAtLeast(1L), total - position, remaining)
    }

    /** How many 1 MiB ranges a file of [total] bytes takes. */
    fun chunkCount(total: Long, chunk: Long = CHUNK_LENGTH): Int {
        if (total <= 0L) return 0
        val size = chunk.coerceAtLeast(1L)
        return ((total + size - 1L) / size).toInt()
    }

    /** How many times one open may re-connect at the current byte after a cut connection. */
    const val MAX_RESUMES = 3

    /** Whether a cut stream at [position] may be resumed: bytes remain and attempts are left. */
    fun canResume(position: Long, total: Long, resumesUsed: Int): Boolean =
        total > 0L && position >= 0L && position < total && resumesUsed < MAX_RESUMES

    /** The range that resumes a cut stream at [position] (inclusive `bytes=start-end`). */
    fun resumeRange(position: Long, total: Long, chunk: Long = CHUNK_LENGTH): LongRange =
        rangeFor(position, total, chunk)
}

/**
 * Cache integrity of one song's bytes (v1.1.7): "is the cache entry really the recording we are
 * about to read?"
 *
 * The disk cache is keyed by `velo://audio/{id}` only. A song can be resolved under one `itag`
 * on mobile data (light 48kbps AAC) and another on Wi-Fi (the best stream): the bytes of the
 * two are different files, and a half-written entry of one next to the rest of the other is a
 * corrupt stream (and the 416/decoder errors that follow). Every resolved stream records its
 * `itag` and `contentLength` beside the song in [SmartCache]; before a stream is opened the
 * verdict decides whether the cached bytes must be dropped first. A song marked as completed
 * whose cached bytes are fewer than its length is a truncated entry and is dropped too.
 */
object CacheIntegrity {

    enum class Verdict { OK, STALE_ITAG, STALE_LENGTH, TRUNCATED }

    fun judge(
        recordedItag: Int,
        currentItag: Int,
        recordedLength: Long,
        currentLength: Long,
        cachedBytes: Long,
        completed: Boolean
    ): Verdict {
        if (recordedItag > 0 && currentItag > 0 && recordedItag != currentItag) return Verdict.STALE_ITAG
        if (recordedLength > 0L && currentLength > 0L && recordedLength != currentLength) return Verdict.STALE_LENGTH
        if (completed && recordedLength > 0L && cachedBytes > 0L && cachedBytes < recordedLength) return Verdict.TRUNCATED
        return Verdict.OK
    }

    /** True when the cache holds the whole file (all [contentLength] bytes are on disk). */
    fun holdsWhole(contentLength: Long, cachedBytes: Long): Boolean =
        contentLength > 0L && cachedBytes >= contentLength

    /** True when a completed entry lost bytes (a cut write, a partial eviction). */
    fun isTruncated(contentLength: Long, cachedBytes: Long, completed: Boolean): Boolean =
        completed && contentLength > 0L && cachedBytes > 0L && cachedBytes < contentLength

    fun shouldDrop(verdict: Verdict): Boolean = verdict != Verdict.OK
}
