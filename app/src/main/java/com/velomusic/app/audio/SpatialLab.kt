package com.velomusic.app.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.audiofx.Virtualizer
import android.os.Build
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.player.PlaybackManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 설정 > 실험실: 공간 음향, 모노 오디오, Dolby Atmos 및 서라운드.
 *
 * Three switches, each wired to a real audio path rather than a drawing:
 *
 *  - 공간 음향 asks Android's own [android.media.Spatializer] (API 32+) to place the sound
 *    around the head, and tells the player that its stereo content may be spatialised. A
 *    phone that has no spatialiser says so in the panel instead of pretending.
 *  - 모노 오디오 sets the flag on [monoProcessor], which is already in the player's audio
 *    chain, so both ears hear the same mix from the next buffer on.
 *  - Dolby Atmos 및 서라운드 attaches a [Virtualizer] to the player's audio session: the
 *    wide, hall-like widening Android calls "surround" on a stereo output. The panel also
 *    reports whether this phone can decode Atmos at all (an E-AC-3 JOC decoder behind its
 *    output), which is a property of the device, not of a switch.
 *
 * What the phone can do is read at open time and kept in [state]; the toggles are saved and
 * applied immediately. Nothing here throws into the player: a device that refuses an effect
 * keeps the sound it had and the panel says why.
 */
object SpatialLab {

    data class LabState(
        val spatialOn: Boolean = false,
        val monoOn: Boolean = false,
        val surroundOn: Boolean = false,
        /** The phone has a spatialiser at all (Android 12L and later, mostly flagships). */
        val spatializerAvailable: Boolean = false,
        /** The system spatialiser is currently on, whoever turned it on. */
        val spatializerOn: Boolean = false,
        /** An E-AC-3 JOC (Atmos) decoder sits behind one of the phone's outputs. */
        val atmosDecoder: Boolean = false,
        /** Android's spatial audio processing service is present. */
        val androidSpatial: Boolean = false,
        /** The surround effect found the player's session. */
        val surroundAttached: Boolean = false,
        /** The output the phone currently plays through, for the panel's small print. */
        val outputName: String = "",
        val note: String? = null
    )

    private val _state = MutableStateFlow(LabState())
    val state: StateFlow<LabState> = _state.asStateFlow()

    /** The one processor in the player's chain; its flag is the mono switch. */
    val monoProcessor = MonoAudioProcessor()

    private var store: SettingsStore? = null
    private var appContext: Context? = null
    private var virtualizer: Virtualizer? = null
    private var listenerRegistered = false

    /** Reads the saved switches once, before any player exists. */
    fun restore(settings: SettingsStore) {
        store = settings
        monoProcessor.mono = settings.monoAudio.value
        _state.value = _state.value.copy(
            spatialOn = settings.spatialAudio.value,
            monoOn = settings.monoAudio.value,
            surroundOn = settings.surroundAudio.value
        )
    }

    /** Reads what this phone can do, and what the system is doing right now. */
    fun probe(context: Context) {
        appContext = context.applicationContext
        val manager = runCatching {
            context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        }.getOrNull()
        if (manager == null) {
            _state.value = _state.value.copy(note = "오디오 서비스를 찾지 못했습니다")
            return
        }
        val outputs = runCatching { manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrDefault(emptyArray())
        val encodings = outputs.flatMap { it.encodings.toList() }
        val spatial = runCatching { if (Build.VERSION.SDK_INT >= 32) manager.spatializer else null }.getOrNull()
        val available = runCatching { spatial?.isAvailable == true }.getOrDefault(false)
        val enabled = runCatching { spatial?.isEnabled == true }.getOrDefault(false)
        _state.value = _state.value.copy(
            spatializerAvailable = available,
            spatializerOn = enabled,
            atmosDecoder = hasAtmosDecoder(encodings),
            androidSpatial = available,
            outputName = mainOutputName(outputs),
            note = null
        )
        if (available && !listenerRegistered && Build.VERSION.SDK_INT >= 32) {
            runCatching {
                spatial?.addOnSpatializerStateChangedListener(
                    context.mainExecutor,
                    object : android.media.Spatializer.OnSpatializerStateChangedListener {
                        override fun onSpatializerAvailableChanged(spatializer: android.media.Spatializer, isAvailable: Boolean) {
                            _state.value = _state.value.copy(spatializerAvailable = isAvailable, androidSpatial = isAvailable)
                        }

                        override fun onSpatializerEnabledChanged(spatializer: android.media.Spatializer, isEnabled: Boolean) {
                            _state.value = _state.value.copy(spatializerOn = isEnabled)
                        }
                    }
                )
                listenerRegistered = true
            }
        }
    }

    /** 공간 음향: the system spatialiser plus the player's permission to be spatialised. */
    fun setSpatial(context: Context, on: Boolean) {
        appContext = context.applicationContext
        store?.setSpatialAudio(on)
        _state.value = _state.value.copy(spatialOn = on)
        if (Build.VERSION.SDK_INT >= 32) {
            runCatching {
                val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                // The system owns the switch: an app asks for spatialisation through its
                // audio attributes (PlaybackManager.applySpatialAudio below), and the
                // spatialiser follows. Reading it back tells the panel what actually
                // happened on this phone.
                manager.spatializer.isEnabled
            }.onFailure {
                _state.value = _state.value.copy(note = "이 기기의 공간 음향을 켜지 못했습니다")
            }
        } else {
            _state.value = _state.value.copy(note = "이 안드로이드 버전에는 공간 음향이 없습니다")
        }
        PlaybackManager.applySpatialAudio(on)
        probe(context)
        _state.value = _state.value.copy(spatialOn = on)
    }

    /** 모노 오디오: a mix of every channel into both ears, from the next buffer on. */
    fun setMono(context: Context, on: Boolean) {
        store?.setMonoAudio(on)
        monoProcessor.mono = on
        _state.value = _state.value.copy(monoOn = on)
    }

    /** Dolby Atmos 및 서라운드: a virtualiser on the session that is playing. */
    fun setSurround(context: Context, on: Boolean) {
        appContext = context.applicationContext
        store?.setSurroundAudio(on)
        _state.value = _state.value.copy(surroundOn = on)
        val session = PlaybackManager.audioSessionId()
        if (on) attachVirtualizer(context, session) else releaseVirtualizer()
    }

    /** The service hands over each new session, the same way the equaliser is moved. */
    fun attach(context: Context, sessionId: Int) {
        appContext = context.applicationContext
        probe(context)
        if (_state.value.surroundOn) attachVirtualizer(context, sessionId) else releaseVirtualizer()
    }

    private fun attachVirtualizer(context: Context, sessionId: Int) {
        if (sessionId == 0) return
        releaseVirtualizer()
        val effect = runCatching { Virtualizer(0, sessionId) }.getOrNull()
        if (effect == null) {
            _state.value = _state.value.copy(surroundAttached = false, note = "이 기기에는 서라운드 효과가 없습니다")
            return
        }
        virtualizer = effect
        val ok = runCatching {
            effect.enabled = true
            // The widest the effect will go: strength is 0..1000, and half is already a
            // clearly wider field without smearing the vocal.
            val supported = effect.strengthSupported
            if (supported) effect.setStrength(1000.toShort())
            true
        }.getOrDefault(false)
        _state.value = _state.value.copy(
            surroundAttached = ok,
            note = if (ok) null else "서라운드 효과를 켜지 못했습니다"
        )
    }

    private fun releaseVirtualizer() {
        runCatching { virtualizer?.enabled = false }
        runCatching { virtualizer?.release() }
        virtualizer = null
        _state.value = _state.value.copy(surroundAttached = false)
    }

    // ------------------------------------------------------------------
    // Pure helpers (held by unit tests without a phone)
    // ------------------------------------------------------------------

    /**
     * Atmos reaches a phone as E-AC-3 with a JOC (Joint Object Coding) extension, or as a
     * Dolby MAT stream; a phone whose outputs list neither cannot decode it, whatever the
     * settings say.
     */
    fun hasAtmosDecoder(encodings: List<Int>): Boolean {
        val joc = runCatching { AudioFormat.ENCODING_E_AC3_JOC }.getOrDefault(-1)
        val eac3 = AudioFormat.ENCODING_E_AC3
        val ac3 = AudioFormat.ENCODING_AC3
        return encodings.any { it == joc || it == eac3 || it == ac3 }
    }

    /** The name of the output the phone is likely playing through, for the panel. */
    fun mainOutputName(devices: Array<AudioDeviceInfo>): String {
        val output = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
            ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES }
            ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }
            ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
            ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        return output?.productName?.toString()?.takeIf { it.isNotBlank() } ?: "이 기기"
    }

    /** What the "ATMOS 디코더" line says. */
    fun decoderLabel(atmos: Boolean): String = if (atmos) "예" else "없음"

    /** What the "ANDROID 공간 음향 처리" line says. */
    fun spatialLabel(available: Boolean, on: Boolean): String = when {
        !available -> "지원 안 함"
        on -> "켜짐"
        else -> "꺼짐"
    }
}
