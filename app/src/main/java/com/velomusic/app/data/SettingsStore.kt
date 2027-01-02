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
 * How a playlist page fills the field under its cover.
 *
 * Blurred is the page the app has drawn until now: the cover itself, hugely scaled and
 * blurred, with the page's colour fading over its lower half. Mono is the alternative the
 * listener asked for: one colour of the artwork, laid down as a single-hue gradient, so the
 * page reads as a colour wash instead of a picture (v2.2.0).
 */
enum class PlaylistBackdrop(val label: String, val detail: String) {
    Blurred("상단 블러", "커버를 크게 흐린 그림으로 페이지를 채웁니다"),
    MonoGradient("단색 그라데이션", "커버에서 뽑은 한 가지 색만 이어지게 채웁니다");

    companion object {
        fun of(name: String?): PlaylistBackdrop = entries.firstOrNull { it.name == name } ?: Blurred
    }
}

/**
 * Which shelf the library opens on.
 *
 * Last keeps the tab the listener left it on, which is what the app did before; Music and
 * All always open the library on that shelf, for a listener who mostly keeps music there
 * (v2.2.0).
 */
enum class LibraryStart(val label: String, val detail: String) {
    Last("마지막 탭 유지", "보관함을 마지막에 보던 탭으로 엽니다"),
    Music("음악 탭", "보관함을 열면 음악 탭이 먼저 보입니다"),
    All("전체 탭", "보관함을 열면 전체 탭이 먼저 보입니다");

    companion object {
        fun of(name: String?): LibraryStart = entries.firstOrNull { it.name == name } ?: Last
    }
}

/**
 * The phone player's look (v2.15.22).
 *
 * A long press on the player's cover opens the chooser for these three; 설정 > 화면·모션 >
 * 플레이어 스타일 carries the same three cards. [FullBleed] is the 4B cover the app has drawn
 * since v2.15.18 and the default for a fresh install; [Classic] is the v2.15.17 cover (airy
 * margins, the large square artwork, the lyric hint pill); [Vinyl] is the turning record.
 */
enum class PlayerStyle(val label: String, val detail: String) {
    FullBleed("풀블리드", "화면 가득 채운 커버와 단어별 가사 미리보기 (기본)"),
    Classic("클래식", "여백 있는 큰 정사각 커버와 하단 가사 힌트 필"),
    Vinyl("바이닐", "천천히 돌아가는 LP 레코드판과 앨범 라벨");

    companion object {
        fun of(name: String?): PlayerStyle = entries.firstOrNull { it.name == name } ?: FullBleed
    }
}

/** The shelf a library visit starts on, from the saved choice and the last tab used. */
fun libraryStartView(start: LibraryStart, last: String?): String = when (start) {
    LibraryStart.Music -> "Music"
    LibraryStart.All -> "All"
    LibraryStart.Last -> last?.takeIf { it in setOf("All", "Music", "YouTube") } ?: "All"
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

    /**
     * 재생 시 플레이어 자동 열기 (v2.15.35). On (the default) a tapped song opens the full
     * player the way it always has. Off, the song starts and only the mini bar appears; the
     * listener opens the player by tapping the bar.
     */
    private val _autoOpenPlayer = MutableStateFlow(prefs.getBoolean("auto_open_player", true))
    val autoOpenPlayer: StateFlow<Boolean> = _autoOpenPlayer.asStateFlow()

    fun setAutoOpenPlayer(enabled: Boolean) {
        prefs.edit().putBoolean("auto_open_player", enabled).apply()
        _autoOpenPlayer.value = enabled
    }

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

    /**
     * 음질 설정, from the player's own audio sheet (v2.5.0). Auto plays the best stream the
     * song has, 데이터 절약 the lightest one; the resolver reads it without a Context.
     */
    private val _quality = MutableStateFlow(
        com.velomusic.app.player.StreamResolver.AudioQuality.of(prefs.getString("audio_quality", null))
    )
    val audioQuality: StateFlow<com.velomusic.app.player.StreamResolver.AudioQuality> = _quality.asStateFlow()

    fun setAudioQuality(quality: com.velomusic.app.player.StreamResolver.AudioQuality) {
        val changed = _quality.value != quality
        prefs.edit().putString("audio_quality", quality.name).apply()
        _quality.value = quality
        com.velomusic.app.player.StreamResolver.AudioQuality.current = quality
        // v2.15.12: the urls already worked out were picked for the previous quality (a
        // light stream cached under 데이터 절약 would keep playing after the listener taps
        // 최고 음질), so a change drops them and the next resolve picks anew.
        if (changed) com.velomusic.app.player.StreamUrlCache.clear()
    }

    /**
     * 화질 설정 (v2.10.0): Loop's music videos, the watch screen and the shorts player.
     * Automatic is Wi-Fi sharp and mobile data standard, which is what the listener asked for.
     */
    private val _videoQuality = MutableStateFlow(
        com.velomusic.app.player.StreamResolver.VideoQuality.of(prefs.getString("video_quality", null))
    )
    val videoQuality: StateFlow<com.velomusic.app.player.StreamResolver.VideoQuality> =
        _videoQuality.asStateFlow()

    fun setVideoQuality(quality: com.velomusic.app.player.StreamResolver.VideoQuality) {
        prefs.edit().putString("video_quality", quality.name).apply()
        _videoQuality.value = quality
        com.velomusic.app.player.StreamResolver.VideoQuality.current = quality
        // v2.15.35: a change in 설정 replaces any in-player pick so the choice takes effect.
        com.velomusic.app.player.StreamResolver.setInlineCap(null)
    }

    init {
        com.velomusic.app.player.StreamResolver.AudioQuality.current = _quality.value
        com.velomusic.app.player.StreamResolver.VideoQuality.current = _videoQuality.value
    }

    /** The player's own volume, 0..1, kept across a restart like the other settings. */
    var playerVolume: Float
        get() = prefs.getFloat("player_volume", 1f).coerceIn(0f, 1f)
        set(value) = prefs.edit().putFloat("player_volume", value.coerceIn(0f, 1f)).apply()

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
     *
     * 새로 들어보기 (v2.11.0) is added once for a listener whose page was already ordered by
     * hand: the id did not exist before, so it cannot have been hidden on purpose, and the
     * write happens once so hiding it afterwards sticks.
     */
    var homeSections: String
        get() = homeSectionsStored()
        set(value) {
            prefs.edit().putString("home_sections", value).apply()
        }

    private fun homeSectionsStored(): String {
        val raw = prefs.getString("home_sections", "").orEmpty()
        var value = raw
        if (!prefs.getBoolean("home_sections_v2110", false)) {
            prefs.edit().putBoolean("home_sections_v2110", true).apply()
            if (value.isNotBlank()) {
                val ids = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                if (ids.isNotEmpty() && "fresh" !in ids) {
                    value = (ids + "fresh").joinToString(",")
                    prefs.edit().putString("home_sections", value).apply()
                }
            }
        }
        // TOP 100 차트 (v2.12.0): the row went missing from a home whose layout was ordered
        // by hand before the row was drawn, and the listener asked for it back. The id
        // cannot have been hidden on purpose if it was never offered, so it is added once;
        // hiding it afterwards sticks.
        if (!prefs.getBoolean("home_sections_v2120", false)) {
            prefs.edit().putBoolean("home_sections_v2120", true).apply()
            if (value.isNotBlank()) {
                val ids = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                if (ids.isNotEmpty() && "chart" !in ids) {
                    // It sits where the default page puts it: after 자주 듣는 곡.
                    val at = ids.indexOf("most").takeIf { it >= 0 }?.plus(1) ?: ids.size
                    value = (ids.subList(0, at) + "chart" + ids.subList(at, ids.size)).joinToString(",")
                    prefs.edit().putString("home_sections", value).apply()
                }
            }
        }
        return value
    }

    // ---- v2.1.0: the home's banner ---------------------------------------

    private val _homeBanner = MutableStateFlow(
        HomeBanner.parse(bannerStoredWithFresh())
    )

    /**
     * The stored banner choice, with 새로 들어보기 added on the first launch after it existed
     * (v2.11.0). The write happens once, so turning the card off afterwards sticks.
     */
    private fun bannerStoredWithFresh(): String? {
        val moved = prefs.getBoolean("home_banner_v2110", false)
        val raw = prefs.getString("home_banner", null)
        if (moved) return raw
        if (raw == HomeBanner.NONE) {
            prefs.edit().putBoolean("home_banner_v2110", true).apply()
            return raw
        }
        val next = HomeBanner.encode(HomeBanner.withFresh(HomeBanner.parse(raw)))
        prefs.edit().putString("home_banner", next).putBoolean("home_banner_v2110", true).apply()
        return next
    }

    /**
     * The cards the home's banner may show: the day's mix, the listener's own playlists,
     * this month's numbers and the curated playlists. Read as a flow so a switch moved in
     * the settings changes the home it returns to, without a restart.
     */
    val homeBannerIds: StateFlow<List<String>> = _homeBanner.asStateFlow()

    fun setHomeBanner(id: String, on: Boolean) {
        val stored = HomeBanner.toggle(prefs.getString("home_banner", null), id, on)
        prefs.edit().putString("home_banner", stored).apply()
        _homeBanner.value = HomeBanner.parse(stored)
    }

    /** Back to the ones the listener named: the mix, new songs, their playlists, the numbers. */
    fun setHomeBannerDefault() {
        prefs.edit().putString("home_banner", HomeBanner.encode(HomeBanner.default)).apply()
        _homeBanner.value = HomeBanner.default
    }

    // ---- v2.11.0: the banner turns by itself -----------------------------

    private val _bannerAuto = MutableStateFlow(prefs.getBoolean("banner_auto", true))

    /** Whether the banner moves to the next card on its own. On by default. */
    val bannerAuto: StateFlow<Boolean> = _bannerAuto.asStateFlow()

    fun setBannerAuto(on: Boolean) {
        prefs.edit().putBoolean("banner_auto", on).apply()
        _bannerAuto.value = on
    }

    private val _bannerAutoSec = MutableStateFlow(
        HomeBanner.clampAutoSec(prefs.getInt("banner_auto_sec", HomeBanner.AUTO_DEFAULT_SEC))
    )

    /** Seconds each card stays before the banner turns: [HomeBanner.AUTO_DEFAULT_SEC] by default. */
    val bannerAutoSec: StateFlow<Int> = _bannerAutoSec.asStateFlow()

    fun setBannerAutoSec(sec: Int) {
        val value = HomeBanner.clampAutoSec(sec)
        prefs.edit().putInt("banner_auto_sec", value).apply()
        _bannerAutoSec.value = value
    }

    // ---- v2.12.0: the Moment shelf's own look ---------------------------------

    private val _shelfStyle = MutableStateFlow(ShelfStyle.of(prefs.getString("shelf_style", null)))

    /** CD판 (the default) or 커버 이미지: how the Moment shelf draws each record. */
    val shelfStyle: StateFlow<ShelfStyle> = _shelfStyle.asStateFlow()

    fun setShelfStyle(style: ShelfStyle) {
        prefs.edit().putString("shelf_style", style.name).apply()
        _shelfStyle.value = style
    }

    // ---- v2.2.0: playlist pages and the library's opening shelf ------

    private val _playlistBackdrop = MutableStateFlow(
        PlaylistBackdrop.of(prefs.getString("playlist_backdrop", null))
    )

    /** How a playlist page fills the field under its cover: the blurred cover, or one colour. */
    val playlistBackdrop: StateFlow<PlaylistBackdrop> = _playlistBackdrop.asStateFlow()

    fun setPlaylistBackdrop(mode: PlaylistBackdrop) {
        prefs.edit().putString("playlist_backdrop", mode.name).apply()
        _playlistBackdrop.value = mode
    }

    private val _libraryStart = MutableStateFlow(
        LibraryStart.of(prefs.getString("library_start", null))
    )

    /** The shelf the library opens on. */
    val libraryStart: StateFlow<LibraryStart> = _libraryStart.asStateFlow()

    fun setLibraryStart(mode: LibraryStart) {
        prefs.edit().putString("library_start", mode.name).apply()
        _libraryStart.value = mode
    }

    /** The shelf the library was last left on, for "마지막 탭 유지". */
    var lastLibraryView: String
        get() = prefs.getString("library_last_view", "All").orEmpty()
        set(value) {
            prefs.edit().putString("library_last_view", value).apply()
        }

    /** The shelf a visit opens on, read once when the library is composed. */
    fun libraryOpeningView(): String = libraryStartView(_libraryStart.value, lastLibraryView)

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

    // ---- v2.14.4: instrumental rows in the recommendations -------------------

    /**
     * Whether a recommendation may be a backing track (v2.14.4).
     *
     * The listener's words: "추천에서 instrumental은 추천하지 마". On by default - a shelf is a
     * suggestion of songs, and an instrumental, an MR or a karaoke file is not one - and the
     * switch is there for whoever wants them back. A search the listener typed is never
     * filtered by this: they asked.
     */
    private val _excludeInstrumentalRecs = MutableStateFlow(prefs.getBoolean("rec_no_inst", true))

    val excludeInstrumentalRecommendations: StateFlow<Boolean> = _excludeInstrumentalRecs.asStateFlow()

    fun setExcludeInstrumentalRecommendations(on: Boolean) {
        prefs.edit().putBoolean("rec_no_inst", on).apply()
        _excludeInstrumentalRecs.value = on
    }

    /** The value without a flow, for the queues and shelves built off the main thread. */
    var excludeInstrumentalRecs: Boolean
        get() = prefs.getBoolean("rec_no_inst", true)
        set(value) = setExcludeInstrumentalRecommendations(value)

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
        FlowPace.normalize(migrateFlowSpeed())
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

    // ---- v2.8.0: the opening logo's own clock ---------------------------

    private val _introSpeed = MutableStateFlow(
        FlowPace.normalize(prefs.getFloat("intro_speed", FlowPace.INTRO_DEFAULT))
    )

    /**
     * 앱 시작 로고 속도: how long the launch mark holds and flies.
     *
     * Separate from [flowSpeed] on purpose: the opening is watched every launch and the
     * player is used all day, and the two want different clocks. 0.50x is the default here
     * - the measured 660ms flight takes 1.32s - while every other move keeps its own pace.
     */
    val introSpeed: StateFlow<Float> = _introSpeed.asStateFlow()

    fun setIntroSpeed(value: Float) {
        val clean = FlowPace.normalize(value)
        prefs.edit().putFloat("intro_speed", clean).apply()
        _introSpeed.value = clean
    }

    /** The value without a flow, for the opening code that runs outside composition. */
    val introSpeedValue: Float get() = _introSpeed.value

    /**
     * The animation pace across updates.
     *
     * v2.4.0 replaced every existing listener's value with 1.80x exactly once, so the app
     * opened faster than the measured motion. v2.7.0 puts a listener who never moved off
     * that forced value back on the measured 1.00x clock, once; a value that is anything
     * else - including 1.80x chosen from the slider after v2.4.0 - is kept. The flag is
     * written with the value, so a choice made afterwards is never overwritten again.
     */
    private fun migrateFlowSpeed(): Float {
        val key240 = "flow_speed_v240"
        if (!prefs.getBoolean(key240, false)) {
            // A fresh install of an older build: there is nothing to preserve.
            prefs.edit()
                .putFloat("flow_speed", FlowPace.DEFAULT)
                .putBoolean(key240, true)
                .putBoolean("flow_speed_v270", true)
                .apply()
            return FlowPace.DEFAULT
        }
        val stored = prefs.getFloat("flow_speed", FlowPace.DEFAULT)
        if (!prefs.getBoolean("flow_speed_v270", false)) {
            val forced = kotlin.math.abs(stored - FlowPace.FORCED_240) < 0.001f
            val next = if (forced) FlowPace.DEFAULT else FlowPace.normalize(stored)
            prefs.edit()
                .putFloat("flow_speed", next)
                .putBoolean("flow_speed_v270", true)
                .apply()
            return next
        }
        return stored
    }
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

    // ---- v2.0.1 ----------------------------------------------------------

    /**
     * The silence kept between one song and the next: 0, 1, 2 or 3 seconds.
     *
     * 0 is the old behaviour (the next song starts the moment the last one ends). A number
     * above zero pauses right after a song finishes on its own - a manual next is never
     * held back - so a playlist breathes between tracks.
     */
    var autoPlayGapSec: Int
        get() = prefs.getInt("auto_gap", 0).coerceIn(0, 3)
        set(value) {
            prefs.edit().putInt("auto_gap", value.coerceIn(0, 3)).apply()
        }

    /**
     * How the lyric page moves from one line to the next.
     *
     * Existing: the line that is singing grows and the rows under it rise into place.
     * Flow: the whole column glides, the new line arrives from below and the one above
     * leaves upwards - the "위 줄부터 차례대로 흐르는" style.
     */
    enum class LyricFlow(val label: String) {
        Existing("기존"),
        Flow("흐름");

        companion object {
            fun of(name: String?): LyricFlow = entries.firstOrNull { it.name == name } ?: Existing
        }
    }

    private val _lyricFlow = MutableStateFlow(LyricFlow.of(prefs.getString("lyric_flow", null)))
    val lyricFlow: StateFlow<LyricFlow> = _lyricFlow.asStateFlow()

    fun setLyricFlow(value: LyricFlow) {
        prefs.edit().putString("lyric_flow", value.name).apply()
        _lyricFlow.value = value
    }

    /**
     * 기존 style's detail: how far the rows under the singing line rise into place, and how
     * long they wait, one after another.
     *
     * 뚜렷하게 is the default from v2.4.0: the listener asked for the upward wave to be
     * clearly seen, not a few dips of drift.
     */
    enum class LyricRise(val label: String, val travelDp: Float, val staggerMs: Long) {
        Soft("은은하게", 18f, 55L),
        Strong("뚜렷하게", 34f, 70L);

        companion object {
            fun of(name: String?): LyricRise = entries.firstOrNull { it.name == name } ?: Strong
        }
    }

    private val _lyricRise = MutableStateFlow(LyricRise.of(prefs.getString("lyric_rise", null)))
    val lyricRise: StateFlow<LyricRise> = _lyricRise.asStateFlow()

    fun setLyricRise(value: LyricRise) {
        prefs.edit().putString("lyric_rise", value.name).apply()
        _lyricRise.value = value
    }

    /** Lyric line gap as a multiplier of the design's own 54dp (0.8 / 1.0 / 1.3). */
    var lyricLineSpacing: Float
        get() = prefs.getFloat("lyric_gap", 1f).coerceIn(0.75f, 1.45f)
        set(value) {
            prefs.edit().putFloat("lyric_gap", value.coerceIn(0.75f, 1.45f)).apply()
        }

    /** Lyric type size as a multiplier of the design's 27sp (0.85 / 1.0 / 1.2). */
    var lyricTextScale: Float
        get() = prefs.getFloat("lyric_size", 1f).coerceIn(0.8f, 1.3f)
        set(value) {
            prefs.edit().putFloat("lyric_size", value.coerceIn(0.8f, 1.3f)).apply()
        }

    /**
     * Where the chart comes from: Melon's real-time TOP 100, or the Apple Music feed.
     * Melon is the default the listener asked for; Apple answers instantly and is kept as
     * the fallback when Melon refuses the request.
     */
    enum class ChartSource(val label: String, val detail: String) {
        Melon("멜론", "멜론 실시간 TOP 100"),
        AppleMusic("Apple Music", "Apple Music 인기 곡"),
        Billboard("빌보드", "빌보드 HOT 100 1~100위");

        companion object {
            fun of(name: String?): ChartSource = entries.firstOrNull { it.name == name } ?: Melon
        }
    }

    private val _chartSource = MutableStateFlow(ChartSource.of(prefs.getString("chart_source", null)))
    val chartSource: StateFlow<ChartSource> = _chartSource.asStateFlow()

    // ---- v2.9.2: how the home fills itself on a launch --------------------

    private val _startupLoad = MutableStateFlow(
        StartupLoadMode.of(prefs.getString("startup_load", null))
    )

    /**
     * 나눠 불러오기 (the default) or 한 번에 모두 불러오기: the listener's own choice, kept
     * across launches. Read by the home's very first load and by the setting that changes it,
     * so the choice applies on the next entry without a restart.
     */
    val startupLoad: StateFlow<StartupLoadMode> = _startupLoad.asStateFlow()

    fun setStartupLoad(mode: StartupLoadMode) {
        prefs.edit().putString("startup_load", mode.name).apply()
        _startupLoad.value = mode
    }

    fun setChartSource(source: ChartSource) {
        prefs.edit().putString("chart_source", source.name).apply()
        _chartSource.value = source
    }

    /**
     * Where 홈의 지금 인기 comes from, apart from the TOP 100 chart (v2.5.0).
     *
     * The two rows answer different questions - a ranked chart and what people are playing
     * right now - so they read different services: TOP 100 opens with Melon and 지금 인기
     * with Apple Music, and the listener can swap either in the settings.
     */
    private val _hotSource = MutableStateFlow(
        ChartSource.of(prefs.getString("hot_source", null)).let { stored ->
            if (prefs.contains("hot_source")) stored else ChartSource.AppleMusic
        }
    )
    val hotSource: StateFlow<ChartSource> = _hotSource.asStateFlow()

    fun setHotSource(source: ChartSource) {
        prefs.edit().putString("hot_source", source.name).apply()
        _hotSource.value = source
    }

    /**
     * When no public Canvas loop exists for a song, the music video plays behind the player,
     * muted and looping. Off by default from v2.14.5: a second ExoPlayer decoding video
     * inside the cover is a video decoder, its own audio path and a full-screen backdrop on
     * top of the audio - the heaviest single thing the player did. The switch in 설정 → 재생
     * still turns it on for a listener who wants the motion back.
     */
    var canvasVideoFallback: Boolean
        get() = prefs.getBoolean("canvas_video", false)
        set(value) {
            prefs.edit().putBoolean("canvas_video", value).apply()
        }

    // ---- v2.7.0 ----------------------------------------------------------

    /**
     * Whether ordinary YouTube videos count as listening.
     *
     * Off by default, as the listener asked: a variety clip in the 유튜브 tab is not a song,
     * and it must not move the statistics, Moment, the artist charts or the taste profile.
     * Music found through YouTube is a song and always counts; the switch brings the videos
     * back for a listener who wants them.
     */
    private val _ytInStats = MutableStateFlow(prefs.getBoolean("yt_in_stats", false))
    val includeYoutubeInStats: StateFlow<Boolean> = _ytInStats.asStateFlow()

    fun setIncludeYoutubeInStats(on: Boolean) {
        prefs.edit().putBoolean("yt_in_stats", on).apply()
        _ytInStats.value = on
        ListeningScope.includeYoutubeVideos = on
    }

    /**
     * Whether a YouTube Music row's badge also names the artist.
     *
     * On by default; off leaves the small "YouTube Music" tag alone, for a list where every
     * row already says who sings it.
     */
    var youtubeMusicBadgeArtist: Boolean
        get() = prefs.getBoolean("yt_music_badge_artist", true)
        set(value) {
            prefs.edit().putBoolean("yt_music_badge_artist", value).apply()
        }

    /**
     * The order of the phone player's pages, as comma-separated [PhoneView] names.
     *
     * An empty string is the default tour (player, lyrics, queue, artist, detail), so a
     * fresh install has nothing to migrate; a saved order is used as it is, and any page
     * missing from it is appended, so a build that adds a page never hides it.
     */
    var playerPages: String
        get() = prefs.getString("player_pages", "").orEmpty()
        set(value) {
            prefs.edit().putString("player_pages", value).apply()
        }

    // ---- v2.15.22: the player's look ("playerStyle") ----------------------------------

    private val _playerStyle = MutableStateFlow(PlayerStyle.of(prefs.getString("playerStyle", null)))

    /**
     * 풀블리드 (default) · 클래식 · 바이닐: which of the three covers the phone player draws.
     *
     * Saved under the key `playerStyle`, so the choice survives restarts and the settings
     * page and the long-press sheet read and write the same value.
     */
    val playerStyle: StateFlow<PlayerStyle> = _playerStyle.asStateFlow()

    fun setPlayerStyle(style: PlayerStyle) {
        prefs.edit().putString("playerStyle", style.name).apply()
        _playerStyle.value = style
    }

    /** The order as the player reads it, resolved against the pages this build has. */
    fun playerPageOrder(): List<com.velomusic.app.ui.PhoneView> =
        com.velomusic.app.ui.PlayerPages.parse(playerPages)

    fun setPlayerPageOrder(order: List<com.velomusic.app.ui.PhoneView>) {
        playerPages = order.joinToString(",") { it.name }
        com.velomusic.app.ui.PlayerPages.current = com.velomusic.app.ui.PlayerPages.parse(playerPages)
    }

    /**
     * The real backdrop blur of the floating glass (v2.14.0, on again by default in 2.14.1).
     *
     * v2.14.0 shipped it off to buy frames and the listener saw it at once: "블러가 없어졌어".
     * The frames that build was after are the ones 2.14.0 took out of the recomposition path
     * (the banner's settled page, the playhead, the statistics), not the blur itself, so the
     * glass blurs again unless the listener turns it off here - and a phone that cannot pay
     * for it (low RAM, below API 31) still draws the frosted sheet.
     *
     * A listener who turned it off in 2.14.0 keeps their choice: the key holds `false`.
     */
    var realtimeBlur: Boolean
        get() = prefs.getBoolean("realtime_blur", true)
        set(value) {
            prefs.edit().putBoolean("realtime_blur", value).apply()
        }

    /** The first-run tutorial that teaches the whole app, shown once (v2.7.0). */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded_v270", false)
        set(value) {
            prefs.edit().putBoolean("onboarded_v270", value).apply()
        }

    /** New releases of followed artists are checked and announced (v2.7.0). */
    var followNewsEnabled: Boolean
        get() = prefs.getBoolean("follow_news", true)
        set(value) {
            prefs.edit().putBoolean("follow_news", value).apply()
        }

    /** The first-run tour that teaches the swipe between the bottom pills, shown once. */
    var tutorialSeen: Boolean
        get() = prefs.getBoolean("tutorial_pills", false)
        set(value) {
            prefs.edit().putBoolean("tutorial_pills", value).apply()
        }

    init {
        // The statistics read the visit scope before the first song can be counted, and the
        // player reads its page order before the first open (v2.7.0). Declared after the
        // properties so both values exist when this runs.
        ListeningScope.includeYoutubeVideos = _ytInStats.value
        com.velomusic.app.ui.PlayerPages.current =
            com.velomusic.app.ui.PlayerPages.parse(prefs.getString("player_pages", "").orEmpty())
    }

    companion object {
        @Volatile private var instance: SettingsStore? = null

        /** A test reads the file again as a fresh install would (v2.7.0 tests only). */
        fun resetForTest() {
            instance = null
        }

        /**
         * Whether the recommendations may hold an instrumental, read without a context.
         *
         * A radio queue, an endless refill and the day's mix are built on background lanes
         * that have no activity to ask; the settings object is one per process and is created
         * before any of them runs (v2.14.4). A process that has not read its settings yet
         * answers with the default, which is the listener's own choice for a fresh install.
         */
        fun excludesInstrumentalNow(): Boolean = instance?.excludeInstrumentalRecs ?: true

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also {
                    instance = it
                    it.applyToNetwork()
                }
            }
    }
}
