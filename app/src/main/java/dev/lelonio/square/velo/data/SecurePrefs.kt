package dev.lelonio.square.velo.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A small encrypted key/value store for the YouTube session.
 *
 * The values live in a private SharedPreferences file, each sealed with AES/GCM under a
 * key that never leaves the Android keystore, so the cookie text on disk is useless
 * without this app on this device. On the rare device whose keystore refuses to hand out
 * a key the value is kept in the private prefs file as it is, and [isEncrypted] reports
 * that, so the settings screen can say which one it is instead of implying protection
 * that is not there.
 */
object SecurePrefs {

    private const val FILE = "velo_secure"
    private const val KEY_ALIAS = "velo_secure_key"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val PREFIX_SECURE = "aes:"
    private const val PREFIX_PLAIN = "raw:"

    @Volatile private var key: SecretKey? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized
    private fun secretKey(): SecretKey? {
        key?.let { return it }
        return runCatching {
            val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            val secret = existing?.secretKey ?: run {
                val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                generator.init(
                    KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
                generator.generateKey()
            }
            secret.also { key = it }
        }.getOrNull()
    }

    fun isEncrypted(context: Context): Boolean = secretKey() != null

    fun put(context: Context, name: String, value: String?) {
        val editor = prefs(context).edit()
        if (value == null) {
            editor.remove(name).apply()
            return
        }
        val secret = secretKey()
        val stored = if (secret != null) {
            runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secret)
                val sealed = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
                PREFIX_SECURE + Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
                    Base64.encodeToString(sealed, Base64.NO_WRAP)
            }.getOrNull()
        } else null
        editor.putString(name, stored ?: (PREFIX_PLAIN + Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)))
        editor.apply()
    }

    fun get(context: Context, name: String): String? {
        val raw = prefs(context).getString(name, null) ?: return null
        if (raw.startsWith(PREFIX_PLAIN)) {
            return runCatching {
                String(Base64.decode(raw.removePrefix(PREFIX_PLAIN), Base64.NO_WRAP), Charsets.UTF_8)
            }.getOrNull()
        }
        if (!raw.startsWith(PREFIX_SECURE)) return raw
        val secret = secretKey() ?: return null
        return runCatching {
            val body = raw.removePrefix(PREFIX_SECURE)
            val split = body.split(":", limit = 2)
            val iv = Base64.decode(split[0], Base64.NO_WRAP)
            val data = Base64.decode(split[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrNull()
    }

    fun remove(context: Context, name: String) {
        prefs(context).edit().remove(name).apply()
    }
}
