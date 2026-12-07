package com.velomusic.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    System("시스템 설정"),
    Light("라이트 모드"),
    Dark("다크 모드");

    companion object {
        // Light is the reference design and the default a fresh install opens with.
        fun of(name: String?): ThemeMode = entries.firstOrNull { it.name == name } ?: Light
    }
}

/**
 * How the 음악 탭 finds songs. Every mode works from a Korean IP without a VPN; the
 * differences are where the catalogue comes from and how the stream is located.
 */
enum class MusicSearch(val label: String, val detail: String) {
    /** Apple/iTunes catalogue for metadata and covers, matched to a YouTube stream. */
    ITUNES_MATCH(
        "음원 DB 검색",
        "iTunes 음원 정보로 찾고, 재생은 유튜브에서 맞춰 재생합니다"
    ),

    /** NewPipe's own YouTube search, narrowed to official audio and music videos. */
    YOUTUBE_AUDIO(
        "유튜브 본체",
        "유튜브 검색 결과에서 음원·뮤직비디오만 정리해 보여 줍니다"
    ),

    /** YouTube Music's catalogue; falls back to the YouTube search when blocked. */
    YOUTUBE_MUSIC(
        "유튜브 뮤직",
        "유튜브 뮤직 카탈로그를 씁니다. 막히면 유튜브 검색으로 자동 대체합니다"
    );

    companion object {
        fun of(name: String?): MusicSearch =
            entries.firstOrNull { it.name == name } ?: ITUNES_MATCH
    }
}

/**
 * Small preference store for the app's own switch settings: the theme, how music is
 * searched, and when the app last looked for a newer build. Kept in SharedPreferences so it
 * survives restarts.
 */
class SettingsStore private constructor(context: Context) {

    private val prefs = context.getSharedPreferences("velo_settings", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(ThemeMode.of(prefs.getString("theme", null)))
    val theme: StateFlow<ThemeMode> = _theme.asStateFlow()

    private val _updateSeen = MutableStateFlow(prefs.getLong("update_seen", 0L))
    val updateDismissedUntil: StateFlow<Long> = _updateSeen.asStateFlow()

    private val _search = MutableStateFlow(MusicSearch.of(prefs.getString("music_search", null)))
    val musicSearch: StateFlow<MusicSearch> = _search.asStateFlow()

    private val _keepKr = MutableStateFlow(prefs.getBoolean("keep_kr", true))
    /** Keep Korean home/chart recommendations (gl=KR, hl=ko) even while a VPN is on. */
    val keepKrRecommendation: StateFlow<Boolean> = _keepKr.asStateFlow()

    private val _proxy = MutableStateFlow(prefs.getString("music_proxy", "").orEmpty())
    /** Optional relay base for the YouTube Music endpoints (empty means direct). */
    val musicProxy: StateFlow<String> = _proxy.asStateFlow()

    private val _autoPlayTaste = MutableStateFlow(prefs.getBoolean("autoplay_taste", true))
    /**
     * Whether the songs picked after this one may lean toward what the listener already
     * plays. Off means the queue follows only the song that is playing - no favourites, no
     * "most played", no chart - which is what someone who keeps hearing the same two songs
     * behind every seed wants.
     */
    val autoPlayTaste: StateFlow<Boolean> = _autoPlayTaste.asStateFlow()

    fun setAutoPlayTaste(enabled: Boolean) {
        prefs.edit().putBoolean("autoplay_taste", enabled).apply()
        _autoPlayTaste.value = enabled
    }

    fun setTheme(mode: ThemeMode) {
        prefs.edit().putString("theme", mode.name).apply()
        _theme.value = mode
    }

    fun setMusicSearch(method: MusicSearch) {
        prefs.edit().putString("music_search", method.name).apply()
        _search.value = method
    }

    fun setKeepKrRecommendation(keep: Boolean) {
        prefs.edit().putBoolean("keep_kr", keep).apply()
        _keepKr.value = keep
        applyToNetwork()
    }

    fun setMusicProxy(base: String) {
        val clean = base.trim().trimEnd('/')
        prefs.edit().putString("music_proxy", clean).apply()
        _proxy.value = clean
        applyToNetwork()
    }

    /** Pushes the network-affecting choices into the request layer. */
    fun applyToNetwork() {
        com.velomusic.app.net.InnerTube.keepKorean = _keepKr.value
        com.velomusic.app.net.InnerTube.musicProxyBase = _proxy.value.takeIf { it.isNotBlank() }
    }

    var lastUpdateCheck: Long
        get() = prefs.getLong("last_update_check", 0L)
        set(value) {
            prefs.edit().putLong("last_update_check", value).apply()
        }

    fun dismissUpdate(versionTag: String) {
        val until = System.currentTimeMillis() + 12L * 60 * 60 * 1000
        prefs.edit().putLong("update_seen", until).putString("update_seen_tag", versionTag).apply()
        _updateSeen.value = until
    }

    fun dismissedTag(): String? = prefs.getString("update_seen_tag", null)

    var autoCheckEnabled: Boolean
        get() = prefs.getBoolean("auto_update_check", true)
        set(value) {
            prefs.edit().putBoolean("auto_update_check", value).apply()
        }

    /** The last version the notification was raised for, so one release alerts once. */
    var lastNotifiedVersion: String?
        get() = prefs.getString("update_notified_version", null)
        set(value) {
            prefs.edit().putString("update_notified_version", value).apply()
        }

    /** Lyrics translation is remembered as a preference, not asked every time. */
    var autoTranslateLyrics: Boolean
        get() = prefs.getBoolean("lyrics_translate", true)
        set(value) {
            prefs.edit().putBoolean("lyrics_translate", value).apply()
        }

    // ---- v2.0.0 ----------------------------------------------------------

    private val _wordLyrics = MutableStateFlow(prefs.getBoolean("lyrics_words", true))

    /**
     * 단어별 가사: the line being sung is coloured a word at a time.
     *
     * On by default whenever the source carries word timings; the switch in the lyrics
     * screen keeps a listener who prefers whole lines from being pulled along word by word.
     */
    val wordLyrics: StateFlow<Boolean> = _wordLyrics.asStateFlow()

    fun setWordLyrics(on: Boolean) {
        prefs.edit().putBoolean("lyrics_words", on).apply()
        _wordLyrics.value = on
    }

    // ---- home layout -----------------------------------------------------

    /**
     * The order and visibility of the home sections, as "id,id,id" of the visible ones.
     * An empty string means "the default order, everything visible", so a fresh install
     * never has to migrate anything.
     */
    var homeSections: String
        get() = prefs.getString("home_sections", "").orEmpty()
        set(value) {
            prefs.edit().putString("home_sections", value).apply()
        }

    // ---- equaliser -------------------------------------------------------

    var eqEnabled: Boolean
        get() = prefs.getBoolean("eq_enabled", false)
        set(value) {
            prefs.edit().putBoolean("eq_enabled", value).apply()
        }

    var eqPreset: String
        get() = prefs.getString("eq_preset", "기본").orEmpty().ifEmpty { "기본" }
        set(value) {
            prefs.edit().putString("eq_preset", value).apply()
        }

    /** The five band levels in decibels: 60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz. */
    var eqLevels: List<Int>
        get() = prefs.getString("eq_levels", null)
            ?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.takeIf { it.size == 5 }
            ?: List(5) { 0 }
        set(value) {
            prefs.edit().putString("eq_levels", value.joinToString(",")).apply()
        }

    fun eqLevels(): List<Int> = eqLevels

    var eqBass: Int
        get() = prefs.getInt("eq_bass", 0)
        set(value) {
            prefs.edit().putInt("eq_bass", value).apply()
        }

    // ---- v1.7.0 ----------------------------------------------------------

    private val _canvasMotion = MutableStateFlow(prefs.getBoolean("canvas_motion", true))

    /**
     * The moving artwork behind the player (the Spotify Canvas feel). On by default, as
     * the listener chose; switching it off leaves the still, blurred cover.
     */
    val canvasMotion: StateFlow<Boolean> = _canvasMotion.asStateFlow()

    fun setCanvasMotion(on: Boolean) {
        prefs.edit().putBoolean("canvas_motion", on).apply()
        _canvasMotion.value = on
    }

    /** Reads the value without a flow, for the player's drawing path. */
    var canvasMotionEnabled: Boolean
        get() = prefs.getBoolean("canvas_motion", true)
        set(value) = setCanvasMotion(value)

    /** Playback control between the account's devices, on by default. */
    var remoteControlEnabled: Boolean
        get() = prefs.getBoolean("remote_control", true)
        set(value) {
            prefs.edit().putBoolean("remote_control", value).apply()
        }

    /** Today's mix is built and kept automatically once a day. */
    var dailyMixEnabled: Boolean
        get() = prefs.getBoolean("daily_mix", true)
        set(value) {
            prefs.edit().putBoolean("daily_mix", value).apply()
        }

    // ---- v1.7.3 ----------------------------------------------------------

    private val _playerDark = MutableStateFlow(prefs.getBoolean("player_dark", false))

    /**
     * The player alone in dark, even while the rest of the app is light.
     *
     * Off by default: the light player is the design's home. On means the playing screen -
     * the cover, the lyrics and the queue, and the drag between them and the mini player -
     * uses the dark palette, so a listener can live in the light magazine pages and still
     * read the words against a dark stage at night.
     */
    val playerDark: StateFlow<Boolean> = _playerDark.asStateFlow()

    fun setPlayerDark(on: Boolean) {
        prefs.edit().putBoolean("player_dark", on).apply()
        _playerDark.value = on
    }

    /** The Velo Connect card at the top of the home screen. */
    var connectHomeCard: Boolean
        get() = prefs.getBoolean("connect_home", true)
        set(value) {
            prefs.edit().putBoolean("connect_home", value).apply()
        }

    // ---- v1.8.0 ----------------------------------------------------------

    private val _flowSpeed = MutableStateFlow(
        FlowPace.normalize(prefs.getFloat("flow_speed", 1f))
    )

    /**
     * How fast the water flow moves run: 0.6x (여유롭게), 1.0x (기본 감성) or 1.5x (빠르게).
     *
     * Only the durations change with it; the easing curves fitted to the reference stay.
     * The value is a preference like the theme, so it survives a restart, and the player,
     * the mini bar's drag and the launch opening all read it through [com.velomusic.app.ui.LocalFlowSpeed].
     */
    val flowSpeed: StateFlow<Float> = _flowSpeed.asStateFlow()

    fun setFlowSpeed(value: Float) {
        val clean = FlowPace.normalize(value)
        prefs.edit().putFloat("flow_speed", clean).apply()
        _flowSpeed.value = clean
    }

    /** The value without a flow, for code that runs outside composition. */
    val flowSpeedValue: Float get() = _flowSpeed.value

    private val _spatial = MutableStateFlow(prefs.getBoolean("lab_spatial", false))
    private val _mono = MutableStateFlow(prefs.getBoolean("lab_mono", false))
    private val _surround = MutableStateFlow(prefs.getBoolean("lab_surround", false))

    /** 실험실: the Android spatialiser, asked to place the sound around the head. */
    val spatialAudio: StateFlow<Boolean> = _spatial.asStateFlow()

    /** 실험실: one channel of sound in both ears. */
    val monoAudio: StateFlow<Boolean> = _mono.asStateFlow()

    /** 실험실: stereo widened into a hall (the Dolby Atmos / surround switch). */
    val surroundAudio: StateFlow<Boolean> = _surround.asStateFlow()

    fun setSpatialAudio(on: Boolean) {
        prefs.edit().putBoolean("lab_spatial", on).apply()
        _spatial.value = on
    }

    fun setMonoAudio(on: Boolean) {
        prefs.edit().putBoolean("lab_mono", on).apply()
        _mono.value = on
    }

    fun setSurroundAudio(on: Boolean) {
        prefs.edit().putBoolean("lab_surround", on).apply()
        _surround.value = on
    }

    companion object {
        @Volatile private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also {
                    instance = it
                    it.applyToNetwork()
                }
            }
    }
}
