package dev.lelonio.square.velo.audio

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import dev.lelonio.square.velo.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * The device equaliser, wired to the session of the player that owns the audio.
 *
 * Everything is applied on the effect objects themselves (the platform mixes them into the
 * output), so the settings survive a queue change: the service hands over a new audio
 * session whenever the player creates one, and [attach] moves the same values onto it.
 * A device that refuses an effect simply keeps the flat settings - the panel says so, and
 * nothing in the player throws.
 */
object AudioEffects {

    /** The five bands the panel shows, whatever the device's own band layout is. */
    val targetFrequencies = intArrayOf(60, 230, 910, 3600, 14000)

    val bandLabels = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")

    data class Preset(val name: String, val levels: List<Int>) {
        /** Levels are in decibels, -12..12. */
        fun millibels(): IntArray = levels.map { (it * 100).coerceIn(-1500, 1500) }.toIntArray()
    }

    val presets = listOf(
        Preset("기본", listOf(0, 0, 0, 0, 0)),
        Preset("팝", listOf(-1, 2, 4, 2, -1)),
        Preset("록", listOf(4, 2, -2, 2, 4)),
        Preset("재즈", listOf(3, 1, 0, 1, 3)),
        Preset("클래식", listOf(3, 2, 0, 2, 3)),
        Preset("저음 강조", listOf(6, 4, 0, 0, 0)),
        Preset("보컬", listOf(-2, 0, 3, 4, 2))
    )

    data class UiState(
        val attached: Boolean = false,
        val enabled: Boolean = false,
        val preset: String = "기본",
        val levels: List<Int> = List(targetFrequencies.size) { 0 },
        val bass: Int = 0,
        val available: Boolean = true
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    @Volatile private var equalizer: Equalizer? = null
    @Volatile private var bass: BassBoost? = null
    @Volatile private var bands: IntArray = IntArray(0)
    private var store: SettingsStore? = null

    /** Reads the saved values once, before any player exists. */
    fun restore(settings: SettingsStore) {
        store = settings
        _state.value = _state.value.copy(
            enabled = settings.eqEnabled,
            preset = settings.eqPreset,
            levels = settings.eqLevels(),
            bass = settings.eqBass
        )
    }

    /** Called by the playback service with the player's audio session. */
    @Synchronized
    fun attach(context: Context, sessionId: Int) {
        if (sessionId == 0) return
        release()
        bands = IntArray(0)
        val eq = runCatching { Equalizer(0, sessionId) }.getOrNull()
        val bb = runCatching { BassBoost(0, sessionId) }.getOrNull()
        if (eq == null) {
            _state.value = _state.value.copy(attached = false, available = false)
            runCatching { bb?.release() }
            return
        }
        equalizer = eq
        bass = bb
        bands = mapsBands(eq.numberOfBands.toInt()) { index -> runCatching { eq.getCenterFreq(index.toShort()) }.getOrDefault(0) / 1000 }
        runCatching { eq.enabled = _state.value.enabled }
        runCatching { bb?.enabled = _state.value.enabled }
        applyTo(eq, bb)
        _state.value = _state.value.copy(attached = true, available = true)
    }

    private fun mapsBands(size: Int, frequencyOf: (Int) -> Int): IntArray =
        targetFrequencies.map { target ->
            (0 until size).minByOrNull { abs(frequencyOf(it) - target) } ?: 0
        }.toIntArray()

    /** The device band closest to each of the five targets, in order. */
    fun mapBands(bandFrequencyHz: IntArray): IntArray = mapsBands(bandFrequencyHz.size) { bandFrequencyHz[it] }
    fun setEnabled(on: Boolean) {
        _state.value = _state.value.copy(enabled = on)
        store?.eqEnabled = on
        runCatching { equalizer?.enabled = on }
        runCatching { bass?.enabled = on }
        if (on) applyTo(equalizer, bass)
    }

    fun setPreset(name: String) {
        val preset = presets.firstOrNull { it.name == name } ?: presets.first()
        _state.value = _state.value.copy(preset = preset.name, levels = preset.levels)
        store?.eqPreset = preset.name
        store?.eqLevels = preset.levels
        applyTo(equalizer, bass)
    }

    /** One band's level in decibels, -12..12. */
    fun setBand(index: Int, decibels: Int) {
        val levels = _state.value.levels.toMutableList()
        if (index !in levels.indices) return
        levels[index] = decibels.coerceIn(-12, 12)
        _state.value = _state.value.copy(preset = "직접 설정", levels = levels)
        store?.eqPreset = "직접 설정"
        store?.eqLevels = levels
        applyTo(equalizer, bass)
    }

    fun setBass(strength: Int) {
        val value = strength.coerceIn(0, 1000)
        _state.value = _state.value.copy(bass = value)
        store?.eqBass = value
        runCatching { bass?.setStrength(value.toShort()) }
    }

    fun reset() {
        _state.value = _state.value.copy(preset = "기본", levels = List(targetFrequencies.size) { 0 }, bass = 0)
        store?.eqPreset = "기본"
        store?.eqLevels = List(targetFrequencies.size) { 0 }
        store?.eqBass = 0
        applyTo(equalizer, bass)
    }

    private fun applyTo(eq: Equalizer?, bb: BassBoost?) {
        val st = _state.value
        if (eq != null && st.enabled) {
            runCatching {
                val range = eq.bandLevelRange
                val lowest = range[0].toInt()
                val highest = range[1].toInt()
                val map = if (bands.size == st.levels.size) bands else mapsBands(eq.numberOfBands.toInt()) { i ->
                    runCatching { eq.getCenterFreq(i.toShort()) }.getOrDefault(0) / 1000
                }
                st.levels.forEachIndexed { i, db ->
                    val band = map.getOrNull(i) ?: return@forEachIndexed
                    eq.setBandLevel(band.toShort(), (db * 100).coerceIn(lowest, highest).toShort())
                }
            }
        }
        if (bb != null) {
            runCatching { bb.setStrength(st.bass.coerceIn(0, 1000).toShort()) }
        }
    }

    @Synchronized
    private fun release() {
        runCatching { equalizer?.enabled = false }
        runCatching { equalizer?.release() }
        runCatching { bass?.enabled = false }
        runCatching { bass?.release() }
        equalizer = null
        bass = null
    }
}
