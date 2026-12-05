package com.velomusic.app.util

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.PsyModel
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.MPGLib
import java.io.File
import java.io.OutputStream
import kotlin.math.roundToInt

/**
 * Turns the audio of a downloaded video file into a real MP3.
 *
 * The phone's decoder (MediaCodec) reads the AAC/Opus track into PCM and the PCM goes
 * straight into a MP3 encoder that ships inside the app (a Java port of LAME), so no
 * external binary and no extra download is involved. The encoder writes CBR MP3 at the
 * source sample rate, which every player reads.
 */
object Mp3Encoder {

    private val SUPPORTED_RATES = intArrayOf(48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000)

    /**
     * @param source the file the audio track is read from (m4a or webm)
     * @param out where the MP3 bytes are written
     * @param onProgress 0..1 of the audio that has been encoded
     */
    fun encode(source: File, out: OutputStream, onProgress: (Float) -> Unit = {}) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var writer: LameWriter? = null
        try {
            extractor.setDataSource(source.absolutePath)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                val mime = candidate.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = candidate
                    break
                }
            }
            require(trackIndex >= 0 && format != null) { "오디오 트랙을 찾지 못했습니다" }
            extractor.selectTrack(trackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(format, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var reported = -1

            while (!outputDone) {
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)
                        val size = if (buffer != null) extractor.readSampleData(buffer, 0) else -1
                        if (size < 0 || buffer == null) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outIndex = decoder.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val output = decoder.outputFormat
                        val rate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        val channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        writer = LameWriter(out, rate, channels)
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                    else -> {
                        if (outIndex >= 0) {
                            val buffer = decoder.getOutputBuffer(outIndex)
                            if (buffer != null && info.size > 0) {
                                val samples = ShortArray(info.size / 2)
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                buffer.asShortBuffer().get(samples)
                                writer?.write(samples, samples.size)
                                if (durationUs > 0) {
                                    val progress = (info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f)
                                    val bucket = (progress * 100).toInt()
                                    if (bucket != reported) {
                                        reported = bucket
                                        onProgress(progress)
                                    }
                                }
                            }
                            decoder.releaseOutputBuffer(outIndex, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
            }
            writer?.finish() ?: throw IllegalStateException("오디오를 읽지 못했습니다")
            onProgress(1f)
        } finally {
            runCatching { writer?.close() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Feeds PCM frames into LAME. Frames are passed on in whole LAME frame sizes so the
     * encoder never has to buffer a partial frame itself.
     */
    private class LameWriter(
        private val out: OutputStream,
        sourceRate: Int,
        private val channels: Int
    ) {
        private val lame = Lame()
        private val gfp: LameGlobalFlags
        private val frameSize: Int
        private val left: IntArray
        private val right: IntArray
        private val mp3Buffer = ByteArray(7200 * 2 + 7200)
        private var pending = 0

        private val targetRate: Int
        private val resampler: LinearResampler?

        init {
            val bs = BitStream()
            val ga = GainAnalysis()
            val presets = Presets()
            val quantizePvt = QuantizePVT()
            val quantize = Quantize()
            val vbrTag = VBRTag()
            val version = Version()
            val id3 = ID3Tag()
            val reservoir = Reservoir()
            val takehiro = Takehiro()
            val psy = PsyModel()
            val mpg = MPGLib()

            lame.setModules(ga, bs, presets, quantizePvt, quantize, vbrTag, version, id3, mpg)
            bs.setModules(ga, mpg, version, vbrTag)
            id3.setModules(bs, version)
            presets.setModules(lame)
            quantize.setModules(bs, reservoir, quantizePvt, takehiro)
            quantizePvt.setModules(takehiro, reservoir, psy)
            reservoir.setModules(bs)
            takehiro.setModules(quantizePvt)
            vbrTag.setModules(lame, bs, version)

            gfp = lame.lame_init()
            targetRate = if (SUPPORTED_RATES.contains(sourceRate)) sourceRate else 44100
            resampler = if (targetRate == sourceRate) null else LinearResampler(sourceRate, targetRate, channels)
            gfp.num_channels = if (channels >= 2) 2 else 1
            gfp.in_samplerate = targetRate
            gfp.brate = when {
                targetRate >= 32000 -> 192
                targetRate >= 16000 -> 128
                else -> 64
            }
            gfp.mode = if (channels >= 2) MPEGMode.JOINT_STEREO else MPEGMode.MONO
            gfp.quality = 2
            gfp.VBR = VbrMode.vbr_off
            gfp.bWriteVbrTag = false
            gfp.write_id3tag_automatic = false
            id3.id3tag_init(gfp)
            lame.lame_init_params(gfp)
            frameSize = gfp.framesize
            left = IntArray(frameSize)
            right = IntArray(frameSize)
        }

        fun write(samples: ShortArray, count: Int) {
            val data = resampler?.process(samples, count) ?: samples
            val frames = data.size / channels
            for (i in 0 until frames) {
                val base = i * channels
                val l = data[base].toInt()
                val r = if (channels >= 2) data[base + 1].toInt() else l
                left[pending] = l
                right[pending] = r
                pending++
                if (pending == frameSize) {
                    encodeFrame()
                    pending = 0
                }
            }
        }

        private fun encodeFrame() {
            val written = lame.lame_encode_buffer_int(gfp, left, right, frameSize, mp3Buffer, 0, mp3Buffer.size)
            if (written > 0) out.write(mp3Buffer, 0, written)
        }

        fun finish() {
            if (pending > 0) {
                for (i in pending until frameSize) {
                    left[i] = 0
                    right[i] = 0
                }
                val written = lame.lame_encode_buffer_int(gfp, left, right, frameSize, mp3Buffer, 0, mp3Buffer.size)
                if (written > 0) out.write(mp3Buffer, 0, written)
                pending = 0
            }
            val flushed = lame.lame_encode_flush(gfp, mp3Buffer, 0, mp3Buffer.size)
            if (flushed > 0) out.write(mp3Buffer, 0, flushed)
            out.flush()
        }

        fun close() {
            runCatching { lame.lame_close(gfp) }
        }
    }

    /** Linear interpolation between the source and target rate, per channel. */
    private class LinearResampler(srcRate: Int, dstRate: Int, private val channels: Int) {
        private val step = srcRate.toDouble() / dstRate
        private var position = 0.0
        private var carry = ShortArray(0)

        fun process(samples: ShortArray, count: Int): ShortArray {
            val input = if (carry.isEmpty()) samples.copyOf(count * channels) else carry + samples.copyOf(count * channels)
            val frames = input.size / channels
            if (frames < 2) {
                carry = input
                return ShortArray(0)
            }
            val outFrames = ((frames - 1 - position) / step).toInt().coerceAtLeast(0)
            val result = ShortArray(outFrames * channels)
            var outIndex = 0
            while (position < frames - 1) {
                val i = position.toInt()
                val frac = position - i
                for (c in 0 until channels) {
                    val a = input[i * channels + c].toInt()
                    val b = input[(i + 1) * channels + c].toInt()
                    val value = (a + (b - a) * frac).roundToInt().coerceIn(-32768, 32767)
                    if (outIndex < result.size) result[outIndex++] = value.toShort()
                }
                position += step
            }
            val consumedFrames = position.toInt()
            carry = if (consumedFrames >= frames) ShortArray(0) else input.copyOfRange(
                consumedFrames * channels,
                frames * channels
            )
            position -= consumedFrames
            return result
        }
    }
}
