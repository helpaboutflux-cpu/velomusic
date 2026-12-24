package dev.lelonio.square.velo.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * 실험실의 모노 오디오: both ears hear the same signal.
 *
 * The switch is a flag on this one processor, which sits in the player's audio chain for the
 * whole session, so flipping it changes the very next buffer - no player rebuild, no gap in
 * the song. While the flag is off every byte passes through untouched.
 *
 * Mono is a mix, not a mute of one side: a hard-panned guitar and a hard-panned vocal both
 * stay audible, each at half level in either ear. That is what "mono" means on a hearing
 * aid, on one earbud, or on a speaker heard from another room.
 *
 * Only uncompressed PCM is mixed. Anything else (already spatialised, offloaded or float
 * formats this device reports oddly) is handed on unchanged rather than guessed at.
 */
@UnstableApi
class MonoAudioProcessor : BaseAudioProcessor() {

    /** Set from the 실험실 switch; read on the playback thread for every buffer. */
    @Volatile
    var mono: Boolean = false

    // The configured stream, kept here rather than read back from the base class on the
    // playback thread: the mixing must not depend on when the base updated its own field.
    @Volatile private var channels: Int = 0
    @Volatile private var bytesPerFrame: Int = 0
    @Volatile private var encoding: Int = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val channels = inputAudioFormat.channelCount
        val encoding = inputAudioFormat.encoding
        val mixable = encoding == C.ENCODING_PCM_16BIT || encoding == C.ENCODING_PCM_FLOAT
        val usable = channels >= 2 && mixable
        this.channels = inputAudioFormat.channelCount
        this.bytesPerFrame = inputAudioFormat.bytesPerFrame
        this.encoding = inputAudioFormat.encoding
        return if (usable) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return
        val frameBytes = bytesPerFrame
        if (!mono || frameBytes <= 0) {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            inputBuffer.position(inputBuffer.limit())
            out.flip()
            return
        }

        val frames = remaining / frameBytes
        if (frames <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        val size = frames * frameBytes
        val out = replaceOutputBuffer(size)

        when (encoding) {
            C.ENCODING_PCM_16BIT -> {
                val source = inputBuffer.asShortBuffer()
                val target = out.asShortBuffer()
                var frame = 0
                while (frame < frames) {
                    var sum = 0
                    var channel = 0
                    while (channel < channels) {
                        sum += source.get()
                        channel++
                    }
                    val mixed = (sum / channels).toShort()
                    channel = 0
                    while (channel < channels) {
                        target.put(mixed)
                        channel++
                    }
                    frame++
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                val source = inputBuffer.asFloatBuffer()
                val target = out.asFloatBuffer()
                var frame = 0
                while (frame < frames) {
                    var sum = 0f
                    var channel = 0
                    while (channel < channels) {
                        sum += source.get()
                        channel++
                    }
                    val mixed = sum / channels
                    channel = 0
                    while (channel < channels) {
                        target.put(mixed)
                        channel++
                    }
                    frame++
                }
            }
            else -> {
                out.put(inputBuffer)
            }
        }

        inputBuffer.position(inputBuffer.limit())
        // The views above only moved their own positions; the sink reads this buffer from
        // its first byte to its last.
        out.position(0)
        out.limit(size)
    }
}
