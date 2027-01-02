package com.velomusic.app.net

import android.content.Context
import android.webkit.CookieManager
import com.velomusic.app.data.ProfileStore
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.SecurePrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

/**
 * The YouTube session the listener signed into inside the app.
 *
 * The sign-in itself happens in a plain WebView (`Route.YoutubeLogin`) on Google's own
 * page, so the password is typed to Google and never touches this app. When that page
 * settles, the cookies that came back are read from [CookieManager], sealed by
 * [SecurePrefs] and kept on this device only. Every personalised request then carries the
 * same `Cookie` header the web player would send plus the `SAPISIDHASH` proof Google
 * expects, which is what turns recommendations, subscriptions and the library from the
 * anonymous feed into the listener's own.
 *
 * v2.15.35 - one YouTube account per Music Profile:
 *  - the cookie header, account name, avatar and channel are stored under the active
 *    profile's own keys ([prefKey]) - the first profile keeps the keys it always had, so an
 *    existing sign-in survives the update;
 *  - [useProfile] is called by [com.velomusic.app.data.ProfileSwitch] when the listener
 *    changes profile: the in-memory session is swapped to that profile's stored session and
 *    the signed request caches are dropped, so recommendations/subscriptions follow the
 *    profile and never the one that just left;
 *  - the login WebView's shared cookie jar is re-synced to the active profile
 *    ([syncWebViewCookies]) because Android's CookieManager is one jar for the whole app.
 */
object YouTubeAuth {

    const val ORIGIN = "https://www.youtube.com"
    const val MUSIC_ORIGIN = "https://music.youtube.com"

    private const val K_COOKIES = "yt_cookies"
    private const val K_NAME = "yt_name"
    private const val K_AVATAR = "yt_avatar"
    private const val K_CHANNEL = "yt_channel"

    private val _signedIn = MutableStateFlow(false)
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    private val _accountName = MutableStateFlow<String?>(null)
    val accountName: StateFlow<String?> = _accountName.asStateFlow()

    private val _accountAvatar = MutableStateFlow<String?>(null)
    val accountAvatar: StateFlow<String?> = _accountAvatar.asStateFlow()

    private val _accountChannel = MutableStateFlow<String?>(null)
    val accountChannel: StateFlow<String?> = _accountChannel.asStateFlow()

    @Volatile private var cookieHeader: String? = null
    @Volatile private var sapisidValue: String? = null

    /** Which profile's session is in hand right now (the first profile uses the base keys). */
    @Volatile private var slot: String = Profiles.DEFAULT_ID

    /**
     * The SecurePrefs key of one profile (v2.15.35, pure).
     *
     * The first profile keeps the names earlier versions wrote (`yt_cookies`), so the
     * listener's existing sign-in is not lost by the update; every other profile gets its
     * own `yt_cookies_<profileId>`.
     */
    fun prefKey(base: String, profileId: String): String =
        if (Profiles.isDefault(profileId)) base else "${base}_${Profiles.normalize(profileId)}"

    @Synchronized
    fun init(context: Context) {
        if (cookieHeader != null) return
        val active = runCatching { ProfileStore.get(context).activeId.value }
            .getOrDefault(Profiles.DEFAULT_ID)
        slot = Profiles.normalize(active)
        loadStored(context, slot)
        syncWebViewCookies(context)
    }

    /** Loads one profile's sealed session into memory. */
    private fun loadStored(context: Context, at: String) {
        val stored = SecurePrefs.get(context, prefKey(K_COOKIES, at))
        if (stored != null) {
            applyCookies(stored)
            _accountName.value = SecurePrefs.get(context, prefKey(K_NAME, at))
            _accountAvatar.value = SecurePrefs.get(context, prefKey(K_AVATAR, at))
            _accountChannel.value = SecurePrefs.get(context, prefKey(K_CHANNEL, at))
        } else {
            cookieHeader = null
            sapisidValue = null
            _signedIn.value = false
            _accountName.value = null
            _accountAvatar.value = null
            _accountChannel.value = null
        }
    }

    private fun applyCookies(header: String) {
        cookieHeader = header
        sapisidValue = sapisidFrom(header)
        _signedIn.value = !sapisidValue.isNullOrEmpty()
    }

    /**
     * Switches the YouTube session in hand to the profile that is now listening
     * (v2.15.35). Called by [com.velomusic.app.data.ProfileSwitch] after the profile store
     * has changed; the old profile's cookies stay sealed under its own keys.
     */
    @Synchronized
    fun useProfile(context: Context, id: String) {
        val target = Profiles.normalize(id)
        if (target == slot) return
        slot = target
        loadStored(context, target)
        // Lists and caches that depend on who is signed in must not answer for the profile
        // that just left.
        runCatching { InnerTube.clearSignedCache() }
        runCatching { Http.clearCookies() }
        runCatching { syncWebViewCookies(context) }
    }

    /** Forgets a deleted profile's YouTube session (Profiles.remove). */
    fun forgetProfile(context: Context, id: String) {
        val target = Profiles.normalize(id)
        if (Profiles.isDefault(target)) return
        SecurePrefs.remove(context, prefKey(K_COOKIES, target))
        SecurePrefs.remove(context, prefKey(K_NAME, target))
        SecurePrefs.remove(context, prefKey(K_AVATAR, target))
        SecurePrefs.remove(context, prefKey(K_CHANNEL, target))
        if (slot == target) loadStored(context, Profiles.DEFAULT_ID).also { slot = Profiles.DEFAULT_ID }
    }

    fun cookies(): String? = cookieHeader

    fun isSignedIn(): Boolean = !sapisidValue.isNullOrEmpty()

    fun sapisid(): String? = sapisidValue

    /** The profile whose YouTube session is in hand (for tests and diagnostics). */
    fun activeSlot(): String = slot

    /** `SAPISIDHASH 1730000000_abcdef…` for the given origin, or null when signed out. */
    fun authHeader(origin: String, timestampSec: Long = System.currentTimeMillis() / 1000): String? {
        val id = sapisidValue ?: return null
        return "SAPISIDHASH ${timestampSec}_" + sapisidHash(timestampSec, id, origin)
    }

    fun sapisidHash(timestampSec: Long, sapisid: String, origin: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
        val bytes = digest.digest("$timestampSec $sapisid $origin".toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    private val HEX = "0123456789abcdef".toCharArray()

    /** The SAPISID family cookie out of a `a=b; c=d` header, preferring the secure one. */
    fun sapisidFrom(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val map = cookiePairs(header)
        return map["__Secure-3PAPISID"] ?: map["SAPISID"] ?: map["__Secure-1PAPISID"]
    }

    fun cookiePairs(header: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        header.split(';').forEach { part ->
            val trimmed = part.trim()
            if (trimmed.isEmpty()) return@forEach
            val eq = trimmed.indexOf('=')
            if (eq <= 0) return@forEach
            val name = trimmed.substring(0, eq).trim()
            val value = trimmed.substring(eq + 1).trim()
            if (name.isNotEmpty() && value.isNotEmpty()) out[name] = value
        }
        return out
    }

    /**
     * Merges what the WebView holds for the YouTube hosts into one cookie header. The
     * same cookie name can be set on several hosts, so the first non-empty value wins and
     * the list is de-duplicated by name: Google rejects a header that repeats one.
     */
    fun cookiesFromManager(manager: CookieManager): String? {
        val seen = LinkedHashMap<String, String>()
        for (host in listOf(ORIGIN, MUSIC_ORIGIN, "https://accounts.google.com", "https://www.google.com")) {
            val header = runCatching { manager.getCookie(host) }.getOrNull() ?: continue
            cookiePairs(header).forEach { (name, value) -> if (!seen.containsKey(name)) seen[name] = value }
        }
        if (!seen.containsKey("SAPISID") && !seen.containsKey("__Secure-3PAPISID")) return null
        return seen.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private val WEB_HOSTS = listOf(ORIGIN, MUSIC_ORIGIN, "https://accounts.google.com", "https://www.google.com")

    /**
     * Makes the shared WebView cookie jar hold the active profile's YouTube/Google cookies
     * and nobody else's (v2.15.35). Only the YouTube and Google hosts are touched - the LK
     * account's Supabase cookies in the same jar are left alone.
     */
    fun syncWebViewCookies(context: Context) {
        val app = context.applicationContext
        val action = {
            val stored = SecurePrefs.get(app, prefKey(K_COOKIES, slot))
            runCatching { applyCookiesToJar(CookieManager.getInstance(), stored) }
            Unit
        }
        // CookieManager is happiest on a thread with a Looper: profile switches run on the
        // IO lane, so hop to the main looper when we are not already on it.
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            action()
        } else {
            android.os.Handler(android.os.Looper.getMainLooper()).post(action)
        }
    }

    /** The jar side of [syncWebViewCookies], split out so a test can drive a fake manager. */
    fun applyCookiesToJar(manager: CookieManager, storedHeader: String?) {
        val current = cookiePairs(storedHeader.orEmpty())
        for (host in WEB_HOSTS) {
            // Expire every YouTube/Google cookie the jar currently holds (the previous
            // profile's, or the same account's older values), then write this profile's.
            val existing = runCatching { manager.getCookie(host) }.getOrNull().orEmpty()
            cookiePairs(existing).keys.forEach { name ->
                runCatching { manager.setCookie(host, "$name=; Path=/; Max-Age=0; Secure") }
            }
        }
        if (current.isEmpty()) {
            runCatching { manager.flush() }
            return
        }
        for (host in listOf(ORIGIN, MUSIC_ORIGIN)) {
            current.forEach { (name, value) ->
                runCatching { manager.setCookie(host, "$name=$value; Path=/; Secure") }
            }
        }
        runCatching { manager.flush() }
    }

    /** Called right after a successful WebView sign-in. */
    @Synchronized
    fun signIn(context: Context, cookieHeader: String, name: String? = null, avatar: String? = null, channel: String? = null) {
        val clean = cookieHeader.trim()
        if (clean.isEmpty()) return
        val at = slot
        applyCookies(clean)
        SecurePrefs.put(context, prefKey(K_COOKIES, at), clean)
        _accountName.value = name
        _accountAvatar.value = avatar
        _accountChannel.value = channel
        SecurePrefs.put(context, prefKey(K_NAME, at), name)
        SecurePrefs.put(context, prefKey(K_AVATAR, at), avatar)
        SecurePrefs.put(context, prefKey(K_CHANNEL, at), channel)
    }

    @Synchronized
    fun updateAccount(context: Context, name: String?, avatar: String?, channel: String?) {
        val at = slot
        if (name != null) {
            _accountName.value = name
            SecurePrefs.put(context, prefKey(K_NAME, at), name)
        }
        if (avatar != null) {
            _accountAvatar.value = avatar
            SecurePrefs.put(context, prefKey(K_AVATAR, at), avatar)
        }
        if (channel != null) {
            _accountChannel.value = channel
            SecurePrefs.put(context, prefKey(K_CHANNEL, at), channel)
        }
    }

    @Synchronized
    fun signOut(context: Context) {
        val at = slot
        cookieHeader = null
        sapisidValue = null
        _signedIn.value = false
        _accountName.value = null
        _accountAvatar.value = null
        _accountChannel.value = null
        SecurePrefs.remove(context, prefKey(K_COOKIES, at))
        SecurePrefs.remove(context, prefKey(K_NAME, at))
        SecurePrefs.remove(context, prefKey(K_AVATAR, at))
        SecurePrefs.remove(context, prefKey(K_CHANNEL, at))
        runCatching { applyCookiesToJar(CookieManager.getInstance(), null) }
        Http.clearCookies()
        InnerTube.clearSignedCache()
    }
}
