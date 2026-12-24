package dev.lelonio.square.velo.net

import android.content.Context
import android.webkit.CookieManager
import dev.lelonio.square.velo.data.SecurePrefs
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

    @Synchronized
    fun init(context: Context) {
        if (cookieHeader != null) return
        val stored = SecurePrefs.get(context, K_COOKIES) ?: return
        applyCookies(stored)
        _accountName.value = SecurePrefs.get(context, K_NAME)
        _accountAvatar.value = SecurePrefs.get(context, K_AVATAR)
        _accountChannel.value = SecurePrefs.get(context, K_CHANNEL)
    }

    private fun applyCookies(header: String) {
        cookieHeader = header
        sapisidValue = sapisidFrom(header)
        _signedIn.value = !sapisidValue.isNullOrEmpty()
    }

    fun cookies(): String? = cookieHeader

    fun isSignedIn(): Boolean = !sapisidValue.isNullOrEmpty()

    fun sapisid(): String? = sapisidValue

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

    /** Called right after a successful WebView sign-in. */
    fun signIn(context: Context, cookieHeader: String, name: String? = null, avatar: String? = null, channel: String? = null) {
        val clean = cookieHeader.trim()
        if (clean.isEmpty()) return
        applyCookies(clean)
        SecurePrefs.put(context, K_COOKIES, clean)
        _accountName.value = name
        _accountAvatar.value = avatar
        _accountChannel.value = channel
        SecurePrefs.put(context, K_NAME, name)
        SecurePrefs.put(context, K_AVATAR, avatar)
        SecurePrefs.put(context, K_CHANNEL, channel)
    }

    fun updateAccount(context: Context, name: String?, avatar: String?, channel: String?) {
        if (name != null) {
            _accountName.value = name
            SecurePrefs.put(context, K_NAME, name)
        }
        if (avatar != null) {
            _accountAvatar.value = avatar
            SecurePrefs.put(context, K_AVATAR, avatar)
        }
        if (channel != null) {
            _accountChannel.value = channel
            SecurePrefs.put(context, K_CHANNEL, channel)
        }
    }

    fun signOut(context: Context) {
        cookieHeader = null
        sapisidValue = null
        _signedIn.value = false
        _accountName.value = null
        _accountAvatar.value = null
        _accountChannel.value = null
        SecurePrefs.remove(context, K_COOKIES)
        SecurePrefs.remove(context, K_NAME)
        SecurePrefs.remove(context, K_AVATAR)
        SecurePrefs.remove(context, K_CHANNEL)
        runCatching {
            val manager = CookieManager.getInstance()
            manager.removeAllCookies(null)
            manager.flush()
        }
        Http.clearCookies()
        InnerTube.clearSignedCache()
    }
}
