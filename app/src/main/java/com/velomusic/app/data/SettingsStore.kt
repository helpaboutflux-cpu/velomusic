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
