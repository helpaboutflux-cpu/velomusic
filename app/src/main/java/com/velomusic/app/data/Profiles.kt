package com.velomusic.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * One of the people who listen on this phone (v2.15.0).
 *
 * A profile is a whole listener, not a name on a card: its own liked songs, playlists,
 * listening history, statistics, Moment, recommendations, blocked songs and LK account.
 * [id] is the key every store on the device files its data under - `library-<id>.json`,
 * `velo_blocks_<id>`, `home_sections-<id>.json`, `lk_session_<id>` - and the key the LK
 * account's document files its share under (`profileData[<id>]`).
 *
 * The first profile keeps the id `default` and with it the files the app has always used
 * (`library.json`, `velo_blocks`, `home_sections.json`, `lk_session`), so the library that
 * was on the phone before this build is the first profile's library, untouched.
 */
data class Profile(
    val id: String,
    val name: String,
    /** One of [Profiles.PALETTE]: the profile's colour in the app's own accents. */
    val color: String,
    /** A small JPEG as a `data:` URL, so it travels with the roster to the account. */
    val avatarDataUrl: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    /** What the avatar shows when no picture was chosen. */
    val initial: String
        get() = name.trim().takeIf { it.isNotEmpty() }?.substring(0, 1) ?: "?"

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("color", color)
        if (!avatarDataUrl.isNullOrBlank()) put("avatarDataUrl", avatarDataUrl)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(o: JSONObject?): Profile? {
            if (o == null) return null
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
            return Profile(
                id = Profiles.normalize(id),
                name = o.optString("name").takeIf { it.isNotBlank() } ?: Profiles.DEFAULT_NAME,
                color = Profiles.canonicalColor(o.optString("color")),
                avatarDataUrl = o.optString("avatarDataUrl").takeIf { it.isNotBlank() && it != "null" },
                createdAt = o.optLong("createdAt"),
                updatedAt = o.optLong("updatedAt")
            )
        }
    }
}

/**
 * One of the eight sample colours as a soft light gradient (v2.15.1).
 *
 * A profile used to wear a single saturated colour; the listener asked for a soft gradient
 * instead. [start] and [end] are the two light stops the avatar, the palette and the cards
 * paint, and [accent] is the one deeper tone the app's own accent and any text on the
 * gradient read.
 */
data class ProfileGradient(
    val name: String,
    val start: String,
    val end: String,
    val accent: String
) {
    /** What a profile stores as its colour: the two stops joined by a dash. */
    val spec: String get() = "$start-$end"
}

/** The file names and the colour shelf every profile is filed under. */
object Profiles {

    /** The profile the library that predates this build belongs to. */
    const val DEFAULT_ID = "default"

    const val DEFAULT_NAME = "나"

    /**
     * The eight sample colours, in the order a new profile takes them (v2.15.0; soft light
     * gradients from v2.15.1).
     */
    val GRADIENTS = listOf(
        ProfileGradient("민트 틸", "#CCFBF1", "#F0FDFA", "#14B8A6"),
        ProfileGradient("스카이", "#C9E2FF", "#E2F1FF", "#3B82F6"),
        ProfileGradient("민트", "#C6F2E5", "#E6F9EF", "#0EA886"),
        ProfileGradient("피치", "#FFD4CB", "#FFE9DA", "#F2684A"),
        ProfileGradient("앰버", "#FFE6B8", "#FFF4D7", "#D98A06"),
        ProfileGradient("틸", "#C4EEEC", "#E0F8F3", "#0D9488"),
        ProfileGradient("로즈", "#FFD3E5", "#FFE8F0", "#DB3F86"),
        ProfileGradient("슬레이트", "#D8DFE9", "#EDF1F6", "#5B6B82")
    )

    /** The gradient spec strings the palette hands out (`start-end`). */
    val PALETTE = GRADIENTS.map { it.spec }

    /** Short labels for the colour shelf in the editor. */
    val PALETTE_NAMES = GRADIENTS.map { it.name }

    /** The v2.15.0 single colours and the gradient each one became (v2.15.1). */
    private val LEGACY = mapOf(
        "#7c3aed" to 0,
        "#2563eb" to 1,
        "#059669" to 2,
        "#e11d48" to 3,
        "#d97706" to 4,
        "#0d9488" to 5,
        "#db2777" to 6,
        "#475569" to 7
    )

    /**
     * The old lavender default gradient (the nearest of the eight it was before VeloMusic
     * Lite v1.1.4 turned the first colour mint teal).
     *
     * v1.0.0–v1.1.3 saved the first profile as this `start-end` pair, and v1.1.4 only
     * changed the shelf, so an existing profile kept painting lavender: a saved pair that
     * matched none of the new gradients was returned as a custom colour. The pair now maps
     * to the mint teal gradient, so the avatar, ring and accent turn mint without the
     * listener choosing the colour again (v1.1.5).
     */
    private val LEGACY_PAIRS = mapOf(
        "#d9cdff-#f8d8f2" to 0,
        "#ede9fe-#f5f3ff" to 0,
        "#ddd6fe-#f3e8ff" to 0
    )

    /** On the colour shelf the stored colour stands for, or null when it is not a legacy one. */
    private fun legacyIndex(raw: String): Int? {
        val key = raw.trim().lowercase().replace(" ", "")
        LEGACY[key]?.let { return it }
        val parts = key.split('-').map { it.trim() }.filter { it.startsWith("#") }
        if (parts.size >= 2) LEGACY_PAIRS[parts[0] + "-" + parts[1]]?.let { return it }
        return null
    }

    /**
     * The two stops of a stored colour.
     *
     * A palette entry is `start-end`; a single hex (a colour from v2.15.0 or one typed in by
     * hand) is both stops, so nothing that was stored ever fails to draw.
     */
    fun stopsOf(color: String?): Pair<String, String> {
        val raw = color?.trim().orEmpty()
        legacyIndex(raw)?.let { i ->
            val g = GRADIENTS[i]
            return g.start to g.end
        }
        val parts = raw.split('-').map { it.trim() }.filter { it.startsWith("#") }
        if (parts.size >= 2) return parts[0] to parts[1]
        val single = raw.takeIf { it.startsWith("#") } ?: PALETTE.first().split('-').first()
        return single to single
    }

    /** The gradient of a stored colour. */
    fun gradientOf(color: String?): ProfileGradient {
        val raw = color?.trim().orEmpty()
        legacyIndex(raw)?.let { return GRADIENTS[it] }
        val (start, end) = stopsOf(raw)
        return GRADIENTS.firstOrNull { it.start.equals(start, true) && it.end.equals(end, true) }
            ?: ProfileGradient("직접 고른 색", start, end, accentForStops(start, end))
    }

    /** The one deeper tone a profile's accent, text and rings read. */
    fun accentOf(color: String?): String = gradientOf(color).accent

    /**
     * A stored colour in the current shelf's spelling: an old single colour or old default
     * becomes the gradient it mapped to, a palette entry stays as it is.
     */
    fun canonicalColor(color: String?): String {
        val raw = color?.trim().orEmpty()
        if (raw.isEmpty()) return PALETTE.first()
        legacyIndex(raw)?.let { return GRADIENTS[it].spec }
        val parts = raw.split('-').map { it.trim() }.filter { it.startsWith("#") }
        if (parts.size >= 2) {
            val match = GRADIENTS.firstOrNull {
                it.start.equals(parts[0], true) && it.end.equals(parts[1], true)
            }
            return match?.spec ?: raw
        }
        if (raw.startsWith("#")) return raw
        return PALETTE.first()
    }

    private fun accentForStops(start: String, end: String): String {
        // An unknown single colour or pair: the darker of the two stops, so text on the
        // gradient stays readable.
        return when {
            start.startsWith("#") && start.length >= 7 -> start
            end.startsWith("#") && end.length >= 7 -> end
            else -> GRADIENTS.first().accent
        }
    }

    fun normalize(id: String?): String =
        id?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_ID

    fun isDefault(id: String?): Boolean = normalize(id) == DEFAULT_ID

    fun newId(): String = "p_" + UUID.randomUUID().toString().replace("-", "").take(8)

    /**
     * The sample colour for a new profile: the first of the shelf that no profile wears,
     * and once all eight are taken the shelf starts again.
     */
    fun colorFor(taken: List<String>): String {
        val used = taken.map { canonicalColor(it).lowercase() }.toSet()
        return PALETTE.firstOrNull { it.lowercase() !in used }
            ?: PALETTE[taken.size % PALETTE.size]
    }

    /** The library file of a profile; the first profile keeps the file that was there. */
    fun libraryFileName(id: String): String =
        if (isDefault(id)) "library.json" else "library-${normalize(id)}.json"

    fun libraryFile(context: Context, id: String): File =
        File(context.applicationContext.filesDir, libraryFileName(id))

    /** The home page a profile last built, alongside the one the app has always kept. */
    fun homeCacheFileName(id: String): String =
        if (isDefault(id)) "home_sections.json" else "home_sections-${normalize(id)}.json"

    /** "추천 안 함" lives in its own preferences file so a wipe never brings a song back. */
    fun blocksPrefsName(id: String): String =
        if (isDefault(id)) "velo_blocks" else "velo_blocks_${normalize(id)}"

    /** The LK session of a profile, in the encrypted preferences store. */
    fun sessionPrefKey(id: String): String =
        if (isDefault(id)) "lk_session" else "lk_session_${normalize(id)}"

    /** The Moment diary of a profile (v2.15.1). The first keeps the file it always had. */
    fun diaryFileName(id: String): String =
        if (isDefault(id)) "moment_diary.json" else "moment_diary-${normalize(id)}.json"

    /** The last session (song, queue, playhead) of a profile (v2.15.1). */
    fun sessionFileName(id: String): String =
        if (isDefault(id)) "last_session.json" else "last_session-${normalize(id)}.json"

    /** The recent search words of a profile (v2.15.1). */
    fun searchPrefsName(id: String): String =
        if (isDefault(id)) "velo_search" else "velo_search_${normalize(id)}"

    /** A profile's name as a line for the card: never empty, never longer than a card. */
    fun displayName(profile: Profile?): String =
        profile?.name?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_NAME

    // ---- the avatar ------------------------------------------------------

    /** Scales a picked picture down and keeps it as a small JPEG data URL. */
    fun avatarDataUrl(bitmap: Bitmap, maxPx: Int = 192, quality: Int = 82): String? = runCatching {
        val scaled = scaleDown(bitmap, maxPx)
        val out = ByteArrayOutputStream()
        if (!scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)) return null
        val bytes = out.toByteArray()
        if (bytes.isEmpty()) return null
        "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }.getOrNull()

    /** The picture inside an avatar data URL, or null when there is none or it is broken. */
    fun avatarBitmap(dataUrl: String?): Bitmap? {
        val raw = dataUrl?.trim().orEmpty()
        if (raw.isEmpty() || raw == "null") return null
        val payload = raw.substringAfter("base64,", raw)
        val bytes = runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    private fun scaleDown(src: Bitmap, maxPx: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxPx || longest <= 0) return src
        val ratio = maxPx.toFloat() / longest
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }
}

/**
 * The roster of profiles and which one is listening now (v2.15.0).
 *
 * One preferences file holds the roster, the active id and two switches: "앱 시작 시 프로필
 * 선택" (asked every launch while it is on) and a one-shot `pendingPick` that makes the
 * picker appear the first time this build runs, so the feature is found where it lives.
 *
 * The store is the one place that decides a new profile's id and colour, so the stores
 * below it only have to ask "which id is active" and file their data under it.
 */
class ProfileStore private constructor(context: Context) {

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("velo_profiles", Context.MODE_PRIVATE)

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _activeId = MutableStateFlow(Profiles.DEFAULT_ID)
    val activeId: StateFlow<String> = _activeId.asStateFlow()

    private val _askAtStart = MutableStateFlow(false)
    /** Whether the launch's own profile picker is asked for on every start. */
    val askAtStart: StateFlow<Boolean> = _askAtStart.asStateFlow()

    /** Set once, when this build first runs: the picker opens so the feature is seen. */
    private var pendingPick = false

    /** Guards a roster read that arrives from two threads at once. */
    private val lock = Any()

    init {
        load()
    }

    private fun load() = synchronized(lock) {
        val raw = prefs.getString("roster", null)
        if (raw.isNullOrBlank()) {
            // A phone that has been listening before this build: everything it saved is the
            // first profile's, because `default` uses the very files it already has.
            val now = System.currentTimeMillis()
            val first = Profile(
                id = Profiles.DEFAULT_ID,
                name = Profiles.DEFAULT_NAME,
                color = Profiles.PALETTE.first(),
                createdAt = now,
                updatedAt = now
            )
            _profiles.value = listOf(first)
            _activeId.value = Profiles.DEFAULT_ID
            // One profile is not a choice: the picker is not forced on the first launch of
            // this build, and the 설정 card is where the feature is found. It asks once the
            // day a second profile exists (v2.15.0).
            pendingPick = false
            _askAtStart.value = false
            save()
            return@synchronized
        }
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
        val list = ArrayList<Profile>()
        root.optJSONArray("profiles")?.let { arr ->
            for (i in 0 until arr.length()) Profile.fromJson(arr.optJSONObject(i))?.let { list.add(it) }
        }
        if (list.none { it.id == Profiles.DEFAULT_ID }) {
            val now = System.currentTimeMillis()
            list.add(
                0,
                Profile(
                    id = Profiles.DEFAULT_ID,
                    name = Profiles.DEFAULT_NAME,
                    color = Profiles.PALETTE.first(),
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        _profiles.value = list.distinctBy { it.id }
        val stored = Profiles.normalize(root.optString("active"))
        _activeId.value = _profiles.value.firstOrNull { it.id == stored }?.id ?: Profiles.DEFAULT_ID
        pendingPick = root.optBoolean("pendingPick", false)
        _askAtStart.value = root.optBoolean("askAtStart", false)
    }

    private fun save() {
        val root = JSONObject()
            .put("version", 3)
            .put("active", _activeId.value)
            .put("askAtStart", _askAtStart.value)
            .put("pendingPick", pendingPick)
            .put("profiles", JSONArray().apply { _profiles.value.forEach { put(it.toJson()) } })
        // commit, not apply: a profile change is rare and small, and the next launch (or a
        // store reset right after) must read exactly what was just chosen (v2.15.1).
        runCatching { prefs.edit().putString("roster", root.toString()).commit() }
    }

    /** The profile that is listening now. */
    fun active(): Profile =
        _profiles.value.firstOrNull { it.id == _activeId.value }
            ?: _profiles.value.firstOrNull()
            ?: Profile(
                id = Profiles.DEFAULT_ID,
                name = Profiles.DEFAULT_NAME,
                color = Profiles.PALETTE.first()
            )

    fun byId(id: String): Profile? = _profiles.value.firstOrNull { it.id == Profiles.normalize(id) }

    /**
     * A new profile beside the ones that are here, wearing the next free colour.
     * The caller switches to it when it should be listening now.
     */
    fun add(name: String, color: String? = null, avatar: String? = null): Profile = synchronized(lock) {
        val now = System.currentTimeMillis()
        val clean = name.trim().ifEmpty { "프로필 ${_profiles.value.size + 1}" }.take(24)
        val profile = Profile(
            id = Profiles.newId(),
            name = clean,
            color = color?.takeIf { it.isNotBlank() }
                ?: Profiles.colorFor(_profiles.value.map { it.color }),
            avatarDataUrl = avatar,
            createdAt = now,
            updatedAt = now
        )
        _profiles.value = _profiles.value + profile
        // The first time a second profile exists there is a real choice to make, so the next
        // launch asks who is listening even with the switch off (v2.15.0).
        if (_profiles.value.size == 2) pendingPick = true
        save()
        profile
    }

    /** A renamed profile, a new picture or a new colour. */
    fun update(profile: Profile) = synchronized(lock) {
        val clean = profile.copy(
            name = profile.name.trim().ifEmpty { Profiles.DEFAULT_NAME }.take(24),
            color = Profiles.canonicalColor(profile.color),
            updatedAt = System.currentTimeMillis()
        )
        _profiles.value = _profiles.value.map { if (it.id == clean.id) clean else it }
        save()
    }

    /**
     * Deletes a profile and everything it kept on this device.
     *
     * The first profile is never deleted - it is the library this phone has always had -
     * and the last one left is never deleted either. Its library file, its bans and its
     * cached home go with it; an offline download of the *other* profiles is not touched
     * because each profile's downloads are its own rows in its own file.
     */
    fun remove(id: String): Boolean = synchronized(lock) {
        val target = Profiles.normalize(id)
        if (target == Profiles.DEFAULT_ID) return@synchronized false
        if (_profiles.value.size <= 1) return@synchronized false
        if (_profiles.value.none { it.id == target }) return@synchronized false
        _profiles.value = _profiles.value.filterNot { it.id == target }
        if (_activeId.value == target) _activeId.value = Profiles.DEFAULT_ID
        runCatching { Profiles.libraryFile(app, target).delete() }
        runCatching {
            val name = Profiles.homeCacheFileName(target)
            File(app.filesDir, name).delete()
        }
        // Everything else a profile kept on this device goes with it (v2.15.1): its diary,
        // its last queue and its recent searches.
        runCatching { File(app.filesDir, Profiles.diaryFileName(target)).delete() }
        runCatching { File(app.filesDir, Profiles.sessionFileName(target)).delete() }
        runCatching {
            app.getSharedPreferences(Profiles.searchPrefsName(target), Context.MODE_PRIVATE)
                .edit().clear().apply()
        }
        runCatching { app.getSharedPreferences(Profiles.blocksPrefsName(target), Context.MODE_PRIVATE).edit().clear().apply() }
        runCatching { SecurePrefs.remove(app, Profiles.sessionPrefKey(target)) }
        save()
        true
    }

    /** Makes a profile the one listening now. The stores are switched by [ProfileSwitch]. */
    fun setActive(id: String): Boolean = synchronized(lock) {
        val target = Profiles.normalize(id)
        if (_profiles.value.none { it.id == target }) return@synchronized false
        if (_activeId.value == target) return@synchronized false
        _activeId.value = target
        save()
        true
    }

    fun setAskAtStart(on: Boolean) {
        _askAtStart.value = on
        save()
    }

    /** Whether this launch should open the profile picker before the app. */
    fun needsPick(): Boolean = _askAtStart.value || pendingPick

    /** The picker was answered (or dismissed): the one-shot ask is spent. */
    fun picked() {
        if (!pendingPick) return
        pendingPick = false
        save()
    }

    /**
     * Folds the roster an account carries into this phone's roster.
     *
     * A profile made on the other device is added here; a row this phone changed more
     * recently keeps its name and picture. Returns whether anything changed.
     */
    fun mergeRemote(incoming: List<Profile>): Boolean = synchronized(lock) {
        if (incoming.isEmpty()) return@synchronized false
        val byId = LinkedHashMap<String, Profile>()
        _profiles.value.forEach { byId[it.id] = it }
        var changed = false
        incoming.forEach { other ->
            if (other.id.isBlank()) return@forEach
            val mine = byId[other.id]
            if (mine == null) {
                byId[other.id] = other.copy(id = Profiles.normalize(other.id))
                changed = true
            } else if (other.updatedAt > mine.updatedAt &&
                (other.name != mine.name || other.color != mine.color || other.avatarDataUrl != mine.avatarDataUrl)
            ) {
                byId[other.id] = mine.copy(
                    name = other.name,
                    color = other.color,
                    avatarDataUrl = other.avatarDataUrl ?: mine.avatarDataUrl,
                    updatedAt = other.updatedAt
                )
                changed = true
            }
        }
        if (!changed) return@synchronized false
        _profiles.value = byId.values.toList()
        if (_profiles.value.none { it.id == _activeId.value }) _activeId.value = Profiles.DEFAULT_ID
        save()
        true
    }

    companion object {
        @Volatile private var instance: ProfileStore? = null

        fun get(context: Context): ProfileStore {
            val app = context.applicationContext
            instance?.let { if (it.app === app) return it }
            return synchronized(this) {
                val existing = instance
                if (existing != null && existing.app === app) existing
                else ProfileStore(app).also { instance = it }
            }
        }

        /** Drops the cached store; the tests each read their own file. */
        @Synchronized
        internal fun resetForTest() {
            instance = null
        }
    }
}
