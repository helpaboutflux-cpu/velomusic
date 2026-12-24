package com.velomusic.app

import android.net.Uri
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.velomusic.app.player.ChunkedStream
import com.velomusic.app.player.ChunkedStreamDataSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.1.7: the 1 MiB range reader really reads one continuous stream across range boundaries -
 * a boundary is never handed to the decoder as the end of the file, and the last range stops at
 * the final byte instead of asking past the end (416).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChunkedStreamDataSourceTest {

    private class RangeFake(private val bytes: ByteArray) : BaseDataSource(false), HttpDataSource {
        private var pos = 0
        private var end = 0
        var lastOpenPosition = -1L
        var lastOpenLength = -1L
        var opens = 0

        override fun getUri(): Uri? = null
        override fun getResponseCode(): Int = 206
        override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
        override fun setRequestProperty(name: String, value: String) {}
        override fun clearRequestProperty(name: String) {}
        override fun clearAllRequestProperties() {}

        override fun open(dataSpec: DataSpec): Long {
            opens++
            pos = dataSpec.position.toInt()
            lastOpenPosition = dataSpec.position
            lastOpenLength = dataSpec.length
            val len = if (dataSpec.length >= 0L) dataSpec.length.toInt() else bytes.size - pos
            end = minOf(bytes.size, pos + len)
            return (end - pos).toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= end) return -1
            val n = minOf(length, end - pos)
            System.arraycopy(bytes, pos, buffer, offset, n)
            pos += n
            return n
        }

        override fun close() {}
    }

    private fun source(bytes: ByteArray, opened: MutableList<RangeFake>): RangeFake =
        RangeFake(bytes).also { opened.add(it) }

    @Test
    fun readsWholeFileAcrossOneMebibyteRangesWithoutBoundaryEos() {
        val total = 2_500_000
        val data = ByteArray(total) { ((it * 31 + 7) and 0xFF).toByte() }
        val opened = java.util.ArrayList<RangeFake>()
        val url = "https://rr1---sn-a5mekn7s.googlevideo.com/videoplayback?itag=139&clen=$total"
        val spec = DataSpec.Builder().setUri(Uri.parse(url)).setPosition(0).build()
        val reader = ChunkedStreamDataSource(spec, ChunkedStream.knownLength(url), ChunkedStream.CHUNK_LENGTH) {
            source(data, opened)
        }
        assertEquals(total.toLong(), reader.open(spec))
        val out = java.io.ByteArrayOutputStream(total)
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = reader.read(buf, 0, buf.size)
            if (n == -1) break
            out.write(buf, 0, n)
        }
        reader.close()
        assertEquals(total, out.size())
        assertArrayEquals(data, out.toByteArray())
        // Exactly three range requests: 0..1048575, 1048576..2097151, 2097152..2499999.
        assertEquals(3, opened.size)
        assertEquals(0L, opened[0].lastOpenPosition)
        assertEquals(1_048_576L, opened[0].lastOpenLength)
        assertEquals(1_048_576L, opened[1].lastOpenPosition)
        assertEquals(1_048_576L, opened[1].lastOpenLength)
        assertEquals(2_097_152L, opened[2].lastOpenPosition)
        assertEquals(402_848L, opened[2].lastOpenLength)
    }

    @Test
    fun aRangeStartsAtTheRequestedSeekPositionAndHonoursTheAskedLength() {
        val total = 2_500_000
        val data = ByteArray(total) { (it % 251).toByte() }
        val opened = java.util.ArrayList<RangeFake>()
        val url = "https://rr1---sn-a5mekn7s.googlevideo.com/videoplayback?itag=139&clen=$total"
        // Seek to 2,100,000 (inside the third chunk) and ask for 500,000 bytes (past the end).
        val start = 2_100_000L
        val asked = 500_000L
        val spec = DataSpec.Builder().setUri(Uri.parse(url)).setPosition(start).setLength(asked).build()
        val reader = ChunkedStreamDataSource(spec, ChunkedStream.knownLength(url), ChunkedStream.CHUNK_LENGTH) {
            source(data, opened)
        }
        val left = reader.open(spec)
        // remainingBytes(2_100_000, 500_000, 2_500_000) = min(500_000, 400_000) = 400_000
        assertEquals(400_000L, left)
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = reader.read(buf, 0, buf.size)
            if (n == -1) break
            out.write(buf, 0, n)
        }
        reader.close()
        assertEquals(400_000, out.size())
        val expected = data.copyOfRange(start.toInt(), total)
        assertArrayEquals(expected, out.toByteArray())
        // One range covers the rest of the file, clamped to the final byte (no 416).
        assertEquals(1, opened.size)
        assertEquals(start, opened[0].lastOpenPosition)
        assertEquals(400_000L, opened[0].lastOpenLength)
    }

    /** Cuts the connection after [cutAfter] bytes are read from its first open. */
    private class CuttingFake(
        private val bytes: ByteArray,
        private val cutAfter: Int,
        private val cutsLeft: IntArray
    ) : BaseDataSource(false), HttpDataSource {
        private var pos = 0
        private var end = 0
        private var readSoFar = 0
        private var cut = false
        var lastOpenPosition = -1L
        var lastOpenLength = -1L

        override fun getUri(): Uri? = null
        override fun getResponseCode(): Int = 206
        override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
        override fun setRequestProperty(name: String, value: String) {}
        override fun clearRequestProperty(name: String) {}
        override fun clearAllRequestProperties() {}

        override fun open(dataSpec: DataSpec): Long {
            pos = dataSpec.position.toInt()
            lastOpenPosition = dataSpec.position
            lastOpenLength = dataSpec.length
            val len = if (dataSpec.length >= 0L) dataSpec.length.toInt() else bytes.size - pos
            end = minOf(bytes.size, pos + len)
            readSoFar = 0
            cut = cutsLeft[0] > 0
            if (cut) cutsLeft[0] -= 1
            return (end - pos).toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= end) return -1
            var n = minOf(length, end - pos)
            if (cut && readSoFar + n > cutAfter) {
                // The edge drops the connection mid-range: some bytes arrive, then EOF.
                n = cutAfter - readSoFar
                if (n <= 0) throw java.io.EOFException("connection dropped at $pos")
                System.arraycopy(bytes, pos, buffer, offset, n)
                pos += n
                readSoFar += n
                return n
            }
            System.arraycopy(bytes, pos, buffer, offset, n)
            pos += n
            readSoFar += n
            return n
        }

        override fun close() {}
    }

    @Test
    fun aCutConnectionIsResumedAtTheCurrentByteInsteadOfEos() {
        val total = 2_500_000
        val data = ByteArray(total) { ((it * 7 + 3) and 0xFF).toByte() }
        val opened = java.util.ArrayList<CuttingFake>()
        val url = "https://rr1---sn-a5mekn7s.googlevideo.com/videoplayback?itag=139&clen=$total"
        val spec = DataSpec.Builder().setUri(Uri.parse(url)).setPosition(0).build()
        // The first open is cut after 10,000 bytes; the resume at 10,000 reads on to the end.
        val cutsLeft = intArrayOf(1)
        val reader = ChunkedStreamDataSource(spec, ChunkedStream.knownLength(url), ChunkedStream.CHUNK_LENGTH) {
            CuttingFake(data, cutAfter = 10_000, cutsLeft = cutsLeft).also { opened.add(it) }
        }
        assertEquals(total.toLong(), reader.open(spec))
        val out = java.io.ByteArrayOutputStream(total)
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = reader.read(buf, 0, buf.size)
            if (n == -1) break
            out.write(buf, 0, n)
        }
        reader.close()
        // Every byte of the file arrived in order: a cut connection never became the end.
        assertEquals(total, out.size())
        assertArrayEquals(data, out.toByteArray())
        // The resume re-asked from the exact byte the stream had reached (never from 0), and
        // the rest of the file kept its 1 MiB boundaries after it.
        assertEquals(4, opened.size)
        assertEquals(0L, opened[0].lastOpenPosition)
        assertEquals(10_000L, opened[1].lastOpenPosition)
        assertEquals(1_058_576L, opened[2].lastOpenPosition)
        assertEquals(2_107_152L, opened[3].lastOpenPosition)
    }
}
