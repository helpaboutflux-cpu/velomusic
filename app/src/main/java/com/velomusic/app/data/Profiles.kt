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
                color = o.optString("color").takeIf { it.isNotBlank() } ?: Profiles.PALETTE.first(),
                avatarDataUrl = o.optString("avatarDataUrl").takeIf { it.isNotBlank() && it != "null" },
                createdAt = o.optLong("createdAt"),
                updatedAt = o.optLong("updatedAt")
            )
        }
    }
}

/** The file names and the colour shelf every profile is filed under. */
object Profiles {

    /** The profile the library that predates this build belongs to. */
    const val DEFAULT_ID = "default"

    const val DEFAULT_NAME = "나"

    /**
     * The eight sample colours, in the order a new profile takes them (v2.15.0).
     * Velo purple, cobalt, emerald, coral, amber, teal, rose, slate.
     */
    val PALETTE = listOf(
        "#7C3AED",
        "#2563EB",
        "#059669",
        "#E11D48",
        "#D97706",
        "#0D9488",
        "#DB2777",
        "#475569"
    )

    /** Short labels for the colour shelf in the editor. */
    val PALETTE_NAMES = listOf(
        "벨로 퍼플", "코발트", "에메랄드", "코랄", "앰버", "틸", "로즈", "슬레이트"
    )

    fun normalize(id: String?): String =
        id?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_ID

    fun isDefault(id: String?): Boolean = normalize(id) == DEFAULT_ID

    fun newId(): String = "p_" + UUID.randomUUID().toString().replace("-", "").take(8)

    /**
     * The sample colour for a new profile: the first of the shelf that no profile wears,
     * and once all eight are taken the shelf starts again.
     */
    fun colorFor(taken: List<String>): String {
        val used = taken.map { it.lowercase() }.toSet()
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
        runCatching { prefs.edit().putString("roster", root.toString()).apply() }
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
            color = profile.color.takeIf { it.isNotBlank() } ?: Profiles.PALETTE.first(),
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

        fun get(context: Context): ProfileStore =
            instance ?: synchronized(this) {
                instance ?: ProfileStore(context.applicationContext).also { instance = it }
            }

        /** Drops the cached store; the tests each read their own file. */
        @Synchronized
        internal fun resetForTest() {
            instance = null
        }
    }
}
