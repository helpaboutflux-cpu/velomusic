package dev.lelonio.square.playback

import java.nio.ByteBuffer

/**
 * Time stretching and pitch shifting.
 *
 * VeloMusic Glass ships no native stretch library (the Bungee/CMake module is
 * stripped from this build), so [create] always answers null and the audio
 * chain passes packets through untouched — exactly what the callers already do
 * when the native stretcher cannot be created.
 */
class Stretcher private constructor() {
    fun process(source: ByteBuffer, sizeInBytes: Int, speed: Float, pitch: Float): ByteBuffer? = null
    fun release() = Unit

    companion object {
        fun create(sampleRate: Int, channels: Int, maxInputFrames: Int): Stretcher? = null
    }
}
