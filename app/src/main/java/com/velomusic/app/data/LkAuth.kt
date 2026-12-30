package com.velomusic.app.data

import android.content.Context
import com.velomusic.app.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The listener's LK account, the one every Lemon soft page shares.
 *
 * VeloMusic talks to the same `soft-hub` Supabase project as the web apps: the same e-mail
 * and password (or the same six-digit code the LK sign-in mail carries), the same session,
 * and the same per-user store (`user_sync_data`, one row per key). Nothing here is a new
 * account system; it is the existing LK ID, used from the phone.
 *
 * The session is kept in [SecurePrefs] under a key of the Android keystore, so the refresh
 * token on disk is useless without this app on this device.
 */
object LkAuth {

    /** The public project settings of LK ID (`lemon-cloud-config.js`). */
    const val PROJECT_URL = "https://dgqagaiaykmrmmyxqtol.supabase.co"
    const val ANON_KEY = "sb_publishable_RJ0U_IQwByuK-3Sqa9j0uQ_l_7AmZEY"

    /** The row VeloMusic keeps in `user_sync_data`. */
    const val STATE_KEY = "velomusic:v1"

    /**
     * The rows that keep what the library row held just before a write (v2.15.17).
     *
     * `velomusic:v1` is one row per account with no history behind it: a write replaces
     * the old value for good. Every PUT of that row now first copies the value that is
     * there to `velomusic:v1:snap:<yyyyMMdd-HHmmss>` (UTC), so the copy before any change -
     * a sync, a recovery, an import - can be read back from the recovery diagnostics panel.
     * The newest [MAX_SNAPSHOTS] are kept; older ones are deleted after each new one, and a
     * value over [MAX_SNAPSHOT_BYTES] is not copied (it would only double the row cost).
     */
    const val SNAPSHOT_KEY_PREFIX = STATE_KEY + ":snap:"
    const val MAX_SNAPSHOTS = 6
    const val MAX_SNAPSHOT_BYTES = 120 * 1024

    /** The LK account page: Google, email + password and the six-digit code, all in one. */
    const val WEB_LOGIN_PAGE =
        "https://helpaboutflux-cpu.github.io/cream-ai-hub-android/auth.html"

    private const val PREF_SESSION = "lk_session"
    private const val REFRESH_MARGIN_MS = 90_000L

    /**
     * Which profile's account is open right now (v2.15.0).
     *
     * A profile may be signed in as its own LK ID, so each keeps its session under its own
     * key (`lk_session_<id>`, and the first profile the key it has always used). Switching a
     * profile swaps the session the same way it swaps the library: the token that answers
     * the next request is the new profile's, and the old one stays in the keystore for when
     * that profile comes back.
     */
    @Volatile private var slot: String = Profiles.DEFAULT_ID

    /**
     * The slot a coroutine is working for right now (v2.15.1).
     *
     * Signing another profile in from the editor used to swap the active session in and out
     * for the length of the call, so a background sync that ran at that moment could read (or
     * write) the editor's profile for the active one - or think the active profile was signed
     * out. The override travels with the coroutine instead and never touches the active
     * profile's session.
     */
    private val slotOverride = ThreadLocal<String?>()

    private fun slotNow(): String = slotOverride.get() ?: slot

    private fun prefKey(at: String = slotNow()): String = Profiles.sessionPrefKey(at)

    /** The session of whoever is asking: the active profile, or the slot this coroutine is in. */
    private fun currentSession(): Session? =
        if (slotOverride.get() == null) _session.value
        else appContext?.let { ctx -> readStored(ctx, slotNow()) }

    /** Switches the account in hand to another profile's (v2.15.0). */
    fun useProfile(id: String) {
        val target = Profiles.normalize(id)
        if (target == slot) return
        slot = target
        val ctx = appContext ?: return
        _session.value = readStored(ctx, slot)
    }

    private fun readStored(context: Context, at: String = slotNow()): Session? {
        val raw = SecurePrefs.get(context, prefKey(at)) ?: return null
        return runCatching { Session.fromJson(JSONObject(raw)) }.getOrNull()
    }

    /**
     * Runs [block] as another profile's account without disturbing the one that is listening
     * now (v2.15.0; coroutine-scoped in v2.15.1).
     */
    suspend fun <T> inSlot(profileId: String, block: suspend () -> T): T {
        val target = Profiles.normalize(profileId)
        if (target == slotNow()) return block()
        return withContext(slotOverride.asContextElement(target)) { block() }
    }

    data class Session(
        val accessToken: String,
        val refreshToken: String,
        val expiresAt: Long,
        val userId: String,
        val email: String,
        val name: String = ""
    ) {
        fun isFresh(now: Long = System.currentTimeMillis()): Boolean =
            accessToken.isNotBlank() && (expiresAt <= 0L || now < expiresAt - REFRESH_MARGIN_MS)

        fun toJson(): JSONObject = JSONObject().apply {
            put("access_token", accessToken)
            put("refresh_token", refreshToken)
            put("expires_at", expiresAt)
            put("user_id", userId)
            put("email", email)
            put("name", name)
        }

        companion object {
            fun fromJson(o: JSONObject?): Session? {
                if (o == null) return null
                val token = o.optString("access_token")
                if (token.isBlank()) return null
                return Session(
                    accessToken = token,
                    refreshToken = o.optString("refresh_token"),
                    expiresAt = o.optLong("expires_at"),
                    userId = o.optString("user_id"),
                    email = o.optString("email"),
                    name = o.optString("name")
                )
            }
        }
    }

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    private var appContext: Context? = null
    private val refreshing = AtomicBoolean(false)

    fun init(context: Context) {
        appContext = context.applicationContext
        if (_session.value != null) return
        // The profile that is listening now opens with its own account (v2.15.0).
        val active = runCatching { ProfileStore.get(context).activeId.value }
            .getOrDefault(Profiles.DEFAULT_ID)
        slot = Profiles.normalize(active)
        _session.value = readStored(context, slot)
    }

    val isSignedIn: Boolean get() = currentSession() != null
    val email: String get() = currentSession()?.email.orEmpty()
    val name: String get() = currentSession()?.name.orEmpty().ifBlank { email.substringBefore('@') }
    val userId: String get() = currentSession()?.userId.orEmpty()

    private fun store(session: Session?) {
        val at = slotNow()
        val ctx = appContext
        if (ctx != null) {
            if (session == null) SecurePrefs.remove(ctx, prefKey(at))
            else SecurePrefs.put(ctx, prefKey(at), session.toJson().toString())
        }
        // Only the active profile's session is published on the flow; a sign-in inside
        // another profile's slot writes its own key and leaves the active one alone.
        if (slotOverride.get() == null) _session.value = session
    }

    // ------------------------------------------------------------------
    // Sign-in
    // ------------------------------------------------------------------

    /** Asks Supabase for the six-digit code mail. Existing accounts only, unless asked. */
    suspend fun sendCode(email: String, createUser: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        val mail = email.trim()
        if (mail.isEmpty() || !mail.contains('@')) {
            return@withContext Result.failure(IllegalArgumentException("이메일을 확인해 주세요"))
        }
        runCatching {
            val body = JSONObject()
                .put("email", mail)
                .put("create_user", createUser)
            val resp = Http.postJson(
                "$PROJECT_URL/auth/v1/otp",
                body.toString(),
                mapOf("apikey" to ANON_KEY)
            )
            resp.use {
                val text = it.body?.string().orEmpty()
                if (!it.isSuccessful) {
                    // A project that does not let the code sign-up create accounts answers
                    // 422 `otp_disabled`. That is not a network failure: it says this
                    // address is not an LK ID yet, and the screen offers to create one.
                    if (it.code == 422 && text.contains("otp_disabled", true)) {
                        throw NotRegistered(
                            "이 이메일은 아직 LK ID에 가입되어 있지 않습니다.\n" +
                                "계정을 만들거나 비밀번호·LK 웹 로그인을 이용해 주세요."
                        )
                    }
                    throw IllegalStateException(messageOf(text, it.code))
                }
            }
        }
    }

    /** The address has no LK ID: the screen may offer to create one. */
    class NotRegistered(message: String) : IllegalStateException(message)

    /**
     * Adopts a session that was won in the web sign-in (Google OAuth inside the WebView).
     * The tokens come from the redirect fragment; the account itself is read from
     * `/auth/v1/user` with that access token, so the row written here is the same row the
     * LK web pages write.
     */
    suspend fun adoptWebSession(
        accessToken: String,
        refreshToken: String,
        expiresInSeconds: Long
    ): Result<Session> = withContext(Dispatchers.IO) {
        if (accessToken.isBlank()) {
            return@withContext Result.failure(IllegalStateException("로그인 응답에 토큰이 없습니다"))
        }
        runCatching {
            val user = runCatching {
                Http.get(
                    "$PROJECT_URL/auth/v1/user",
                    mapOf(
                        "apikey" to ANON_KEY,
                        "Authorization" to "Bearer $accessToken",
                        "Accept" to "application/json"
                    )
                ).use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) null else JSONObject(text)
                }
            }.getOrNull()
            val meta = user?.optJSONObject("user_metadata")
            val mail = user?.optString("email").orEmpty()
            Session(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAt = System.currentTimeMillis() +
                    (if (expiresInSeconds > 0) expiresInSeconds else 3600L) * 1000L,
                userId = user?.optString("id").orEmpty(),
                email = mail,
                name = meta?.optString("full_name").orEmpty()
                    .ifBlank { meta?.optString("name").orEmpty() }
                    .ifBlank { mail.substringBefore('@') }
            )
        }.map { session ->
            store(session)
            session
        }
    }

    /** Verifies the mailed code and keeps the session it returns. */
    suspend fun verifyCode(email: String, code: String): Result<Session> = withContext(Dispatchers.IO) {
        val mail = email.trim()
        val token = code.filter { it.isDigit() }.take(8)
        if (token.length < 6) {
            return@withContext Result.failure(IllegalArgumentException("인증 코드 6자리를 입력해 주세요"))
        }
        runCatching {
            val body = JSONObject()
                .put("type", "email")
                .put("email", mail)
                .put("token", token)
            val json = post("$PROJECT_URL/auth/v1/verify", body)
            readSession(json) ?: throw IllegalStateException("로그인 응답에 세션이 없습니다")
        }.map { session ->
            store(session)
            session
        }
    }

    /** E-mail + password, the same grant the LK sign-in form uses. */
    suspend fun signIn(email: String, password: String): Result<Session> = withContext(Dispatchers.IO) {
        val mail = email.trim()
        if (mail.isEmpty() || password.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("이메일과 비밀번호를 입력해 주세요"))
        }
        runCatching {
            val body = JSONObject().put("email", mail).put("password", password)
            val json = post("$PROJECT_URL/auth/v1/token?grant_type=password", body)
            readSession(json) ?: throw IllegalStateException("로그인하지 못했습니다")
        }.map { session ->
            store(session)
            session
        }
    }

    fun signOut() {
        val ctx = appContext
        val session = currentSession()
        if (session != null && ctx != null) {
            Thread {
                // Best effort: the device stops using the session either way.
                runCatching {
                    Http.postJson(
                        "$PROJECT_URL/auth/v1/logout",
                        "{}",
                        mapOf(
                            "apikey" to ANON_KEY,
                            "Authorization" to "Bearer ${session.accessToken}"
                        )
                    ).close()
                }
            }.apply { isDaemon = true }.start()
        }
        store(null)
    }

    /**
     * The account saved for one profile, read without switching to it (v2.15.0).
     *
     * The profile card and the editor name the LK ID a profile is signed in to - or say it
     * is local - before anything is switched, so both read the stored session directly.
     */
    fun storedSession(context: Context, profileId: String): Session? = runCatching {
        val raw = SecurePrefs.get(context, Profiles.sessionPrefKey(Profiles.normalize(profileId)))
        if (raw.isNullOrBlank()) null else Session.fromJson(JSONObject(raw))
    }.getOrNull()

    fun storedEmail(context: Context, profileId: String): String? =
        storedSession(context, profileId)?.email?.takeIf { it.isNotBlank() }

    /** Signs one profile out of its own account, the one listening now or another (v2.15.0). */
    suspend fun signOutOf(profileId: String) {
        inSlot(profileId) { signOut() }
    }

    // ------------------------------------------------------------------
    // REST
    // ------------------------------------------------------------------

    /** How a refresh attempt ended. */
    private sealed class Refresh {
        data class Renewed(val session: Session) : Refresh()
        /** The server refused the refresh token itself: the account really is signed out. */
        object Rejected : Refresh()
        /** A network error, timeout, 5xx or rate limit: nothing is known about the account. */
        object Unavailable : Refresh()
    }

    /**
     * A fresh access token, refreshing it when the stored one is about to expire.
     *
     * The refresh is judged carefully (v2.15.5): only a refresh token the server refused
     * ends the session. A failed request - an update's first launch before the network is
     * ready, a timeout, a 5xx, a rate limit - keeps the stored session exactly as it was, so
     * the next attempt renews it. Deleting the session on any failure is what signed the
     * listener out every time the app was updated (the old access token had expired, the
     * first refresh attempt failed for a moment, and the account was gone for good).
     */
    suspend fun token(): String? = token(force = false)

    /**
     * Renews the access token right now, whatever its stored expiry says (v2.15.15).
     *
     * A REST call can answer 401 while the stored expiry is still in the future: the
     * project rotated its signing keys, the session was ended on another device, or the
     * token was issued against a key that no longer verifies. The sync asks for one new
     * token here and retries the request once, instead of counting the account as empty.
     */
    suspend fun renew(): String? = token(force = true)

    private suspend fun token(force: Boolean): String? = withContext(Dispatchers.IO) {
        val current = currentSession() ?: return@withContext null
        if (!force && current.isFresh()) return@withContext current.accessToken
        if (!refreshing.compareAndSet(false, true)) {
            // Another coroutine is already refreshing: wait for it instead of racing. The
            // wait is longer than one request may take; a stale token is never handed out.
            repeat(100) {
                kotlinx.coroutines.delay(150)
                val now = currentSession()
                if (now == null) return@withContext null
                if (now.isFresh()) return@withContext now.accessToken
            }
            return@withContext null
        }
        try {
            // Read again: the session may have been renewed or signed out while waiting.
            val active = currentSession() ?: return@withContext null
            if (!force && active.isFresh()) return@withContext active.accessToken
            if (active.refreshToken.isBlank()) {
                if (!force) store(null)
                return@withContext null
            }
            val body = JSONObject().put("refresh_token", active.refreshToken)
            when (val result = runCatching { refreshSession(body) }.getOrDefault(Refresh.Unavailable)) {
                is Refresh.Renewed -> {
                    store(result.session)
                    result.session.accessToken
                }
                Refresh.Rejected -> {
                    store(null)
                    null
                }
                Refresh.Unavailable -> null
            }
        } finally {
            refreshing.set(false)
        }
    }

    /**
     * One refresh grant. Success renews the session (keeping the old refresh token when the
     * server did not rotate it); an explicit refusal is a rejection; everything else - an IO
     * error, a timeout, 429, 5xx - is only "not now".
     */
    private fun refreshSession(body: JSONObject): Refresh {
        val resp = try {
            Http.postJson(
                "$PROJECT_URL/auth/v1/token?grant_type=refresh_token",
                body.toString(),
                mapOf("apikey" to ANON_KEY, "Content-Type" to "application/json")
            )
        } catch (t: Throwable) {
            return Refresh.Unavailable
        }
        resp.use {
            val text = it.body?.string().orEmpty()
            if (it.isSuccessful) {
                val json = runCatching { JSONObject(text) }.getOrNull()
                val renewed = readSession(json) ?: return Refresh.Unavailable
                val fixed = if (renewed.refreshToken.isBlank()) {
                    renewed.copy(refreshToken = body.optString("refresh_token"))
                } else renewed
                return Refresh.Renewed(fixed)
            }
            if (it.code == 429 || it.code >= 500) return Refresh.Unavailable
            if (it.code == 400 || it.code == 401 || it.code == 403) return Refresh.Rejected
            return Refresh.Unavailable
        }
    }

    /**
     * How one `user_sync_data` request ended (v2.15.15).
     *
     * A failed read used to look exactly like an account with no document yet: the request
     * error was swallowed into an empty list, the sync then merged nothing and wrote this
     * phone's library over the cloud copy, and it reported success whether the write landed
     * or not. The caller can now tell "there is no row yet" ([Ok] with no rows) from "the
     * account did not answer" ([Failed]).
     */
    sealed class RowResult {
        data class Ok(val rows: List<JSONObject>) : RowResult()
        data class Failed(val status: Int, val message: String) : RowResult()
    }

    /** The account's document with its outcome: [RowResult.Ok] with no row means there is none yet. */
    suspend fun fetchStateResult(): RowResult = queryRowsResult("eq", STATE_KEY)

    /** The stored payload of this account, or null when there is none yet. */
    suspend fun fetchState(): JSONObject? = (fetchStateResult() as? RowResult.Ok)?.rows?.firstOrNull()

    /**
     * The account's snapshot rows, newest key last (v2.15.17). Each row carries its key in
     * `__key` and its server time in `_remoteUpdatedAt`, like every row [queryRowsResult]
     * answers. A failed read is an empty list here: the snapshot list is a convenience of
     * the diagnostics panel, never the reason a recovery fails.
     */
    suspend fun fetchSnapshots(): List<JSONObject> =
        (queryRowsResult("like", SNAPSHOT_KEY_PREFIX + "*") as? RowResult.Ok)?.rows.orEmpty()

    /** Writes the merged payload as this account's one row, with the outcome the sync reports. */
    suspend fun putStateResult(payload: JSONObject): RowResult = putRowResult(STATE_KEY, payload)

    /** Writes the merged payload as this account's one row. */
    suspend fun putState(payload: JSONObject): Boolean = putStateResult(payload) is RowResult.Ok

    /**
     * One row of `user_sync_data` by its key. Every device reads and writes rows of its own
     * key here, so two devices never overwrite each other's document.
     */
    suspend fun fetchRow(key: String): JSONObject? = withContext(Dispatchers.IO) {
        if (key.isBlank()) return@withContext null
        queryRows("eq", key).firstOrNull()
    }

    /**
     * Every row whose key starts with [prefix] (the remote-control rows of all devices).
     * A failed request or an empty answer is an empty list, never an exception.
     */
    suspend fun fetchRows(prefix: String): List<JSONObject> = withContext(Dispatchers.IO) {
        if (prefix.isBlank()) return@withContext emptyList()
        queryRows("like", "$prefix*")
    }

    private suspend fun queryRows(op: String, raw: String): List<JSONObject> =
        (queryRowsResult(op, raw) as? RowResult.Ok)?.rows ?: emptyList()

    private suspend fun queryRowsResult(op: String, raw: String): RowResult {
        if (raw.isBlank()) return RowResult.Ok(emptyList())
        val token = token()
            ?: return RowResult.Failed(401, "로그인이 만료되었습니다. 다시 로그인해 주세요")
        val first = getRows(op, raw, token)
        if (first is RowResult.Failed && first.status == 401) {
            val renewed = renew() ?: return first
            return getRows(op, raw, renewed)
        }
        return first
    }

    private fun getRows(op: String, raw: String, token: String): RowResult = runCatching {
        val encoded = java.net.URLEncoder.encode(raw, "UTF-8")
        val url = "$PROJECT_URL/rest/v1/user_sync_data" +
            "?select=key,value,updated_at&key=${op}." + encoded
        Http.get(
            url,
            mapOf(
                "apikey" to ANON_KEY,
                "Authorization" to "Bearer $token",
                "Accept" to "application/json"
            )
        ).use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return RowResult.Failed(resp.code, messageOf(text, resp.code))
            val arr = JSONArray(text)
            val out = ArrayList<JSONObject>(arr.length())
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val value = row.optJSONObject("value") ?: continue
                value.put("__key", row.optString("key"))
                value.put("_remoteUpdatedAt", row.optString("updated_at"))
                out.add(value)
            }
            RowResult.Ok(out)
        }
    }.getOrElse { RowResult.Failed(0, it.message?.takeIf { m -> m.isNotBlank() } ?: "네트워크 오류") }

    /** Writes one row by key. Nothing else of this account is touched. */
    suspend fun putRow(key: String, payload: JSONObject): Boolean = putRowResult(key, payload) is RowResult.Ok

    /** Writes one row by key, with the outcome: the sync reports a failed write instead of hiding it. */
    suspend fun putRowResult(key: String, payload: JSONObject): RowResult = withContext(Dispatchers.IO) {
        if (key.isBlank()) return@withContext RowResult.Failed(400, "빈 동기화 키")
        val session = currentSession() ?: return@withContext RowResult.Failed(401, "로그인이 필요합니다")
        val token = token()
            ?: return@withContext RowResult.Failed(401, "로그인이 만료되었습니다. 다시 로그인해 주세요")
        // v2.15.17: the library row is about to be replaced - keep what it holds now as a
        // snapshot row first. A snapshot that cannot be saved never stops the write itself.
        if (key == STATE_KEY) runCatching { snapshotExisting(payload, token) }
        val first = sendRow(key, payload, session.userId, token)
        if (first is RowResult.Failed && first.status == 401) {
            val renewed = renew() ?: return@withContext first
            return@withContext sendRow(key, payload, session.userId, renewed)
        }
        first
    }

    private fun sendRow(key: String, payload: JSONObject, userId: String, token: String): RowResult = runCatching {
        // RLS on `user_sync_data` checks auth.uid() = user_id: a session whose account id
        // never arrived cannot write, and saying so is better than a silent success.
        if (userId.isBlank()) return RowResult.Failed(401, "계정 정보를 확인하지 못했습니다. 다시 로그인해 주세요")
        val value = JSONObject(payload.toString())
        value.remove("_remoteUpdatedAt")
        value.remove("__key")
        val row = JSONObject()
            .put("user_id", userId)
            .put("key", key)
            .put("value", value)
        val body = JSONArray().put(row)
        Http.postJson(
            "$PROJECT_URL/rest/v1/user_sync_data?on_conflict=user_id,key",
            body.toString(),
            mapOf(
                "apikey" to ANON_KEY,
                "Authorization" to "Bearer $token",
                "Prefer" to "resolution=merge-duplicates,return=minimal"
            )
        ).use { resp ->
            if (!resp.isSuccessful) {
                return RowResult.Failed(resp.code, messageOf(resp.body?.string().orEmpty(), resp.code))
            }
            RowResult.Ok(emptyList())
        }
    }.getOrElse { RowResult.Failed(0, it.message?.takeIf { m -> m.isNotBlank() } ?: "네트워크 오류") }

    // ------------------------------------------------------------------
    // Server snapshots of the library row (v2.15.17)
    // ------------------------------------------------------------------

    /**
     * Copies the value `velomusic:v1` holds now to a snapshot row before it is overwritten.
     *
     * Skipped when the row is empty, unchanged (compared as JSON, so key order from jsonb
     * does not matter), or larger than [MAX_SNAPSHOT_BYTES]. The clock is UTC so the key's
     * stamp sorts the same everywhere. Returns whether a snapshot was written.
     */
    private suspend fun snapshotExisting(payload: JSONObject, token: String): Boolean {
        val existing = getRows("eq", STATE_KEY, token) as? RowResult.Ok ?: return false
        val row = existing.rows.firstOrNull() ?: return false
        val old = JSONObject(row.toString())
        old.remove("__key")
        old.remove("_remoteUpdatedAt")
        val next = JSONObject(payload.toString())
        next.remove("__key")
        next.remove("_remoteUpdatedAt")
        // Compared as canonical JSON (keys sorted): jsonb hands the row back in its own key
        // order, so a plain toString() would look different for an unchanged document.
        if (canonicalJson(old) == canonicalJson(next)) return false
        val text = old.toString()
        val bytes = text.toByteArray(Charsets.UTF_8).size
        if (bytes <= 0 || bytes > MAX_SNAPSHOT_BYTES) return false
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            .format(java.util.Date())
        val key = SNAPSHOT_KEY_PREFIX + stamp
        val saved = putRow(key, old)
        if (saved) pruneSnapshots(token)
        return saved
    }

    /** Keeps the newest [MAX_SNAPSHOTS] snapshot rows and deletes the rest. */
    private suspend fun pruneSnapshots(token: String) {
        val keys = getRowKeys("like", SNAPSHOT_KEY_PREFIX + "*", token)
            .filter { it.startsWith(SNAPSHOT_KEY_PREFIX) }
            .sorted()
        if (keys.size <= MAX_SNAPSHOTS) return
        keys.dropLast(MAX_SNAPSHOTS).forEach { old -> deleteRow(old, token) }
    }

    /** Deletes one of this account's rows by its key (RLS limits it to the account's own). */
    private fun deleteRow(key: String, token: String): Boolean = runCatching {
        val encoded = java.net.URLEncoder.encode(key, "UTF-8")
        Http.delete(
            "$PROJECT_URL/rest/v1/user_sync_data?key=eq.$encoded",
            mapOf(
                "apikey" to ANON_KEY,
                "Authorization" to "Bearer $token",
                "Accept" to "application/json"
            )
        ).use { resp -> resp.isSuccessful }
    }.getOrDefault(false)

    /** One JSON value written with its object keys sorted, for an order-free comparison. */
    private fun canonicalJson(json: JSONObject): String {
        val keys = ArrayList<String>()
        val it = json.keys()
        while (it.hasNext()) keys.add(it.next())
        keys.sort()
        val sb = StringBuilder("{")
        keys.forEachIndexed { i, key ->
            if (i > 0) sb.append(',')
            sb.append(JSONObject.quote(key)).append(':')
            sb.append(canonicalValue(json.opt(key)))
        }
        sb.append('}')
        return sb.toString()
    }

    private fun canonicalValue(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> canonicalJson(value)
        is JSONArray -> {
            val sb = StringBuilder("[")
            for (i in 0 until value.length()) {
                if (i > 0) sb.append(',')
                sb.append(canonicalValue(value.opt(i)))
            }
            sb.append(']')
            sb.toString()
        }
        is Number, is Boolean -> value.toString()
        else -> JSONObject.quote(value.toString())
    }

    /** The keys of the rows a prefix matches, without their values. */
    private fun getRowKeys(op: String, raw: String, token: String): List<String> = runCatching {
        val encoded = java.net.URLEncoder.encode(raw, "UTF-8")
        val url = "$PROJECT_URL/rest/v1/user_sync_data?select=key&key=${op}.$encoded"
        Http.get(
            url,
            mapOf(
                "apikey" to ANON_KEY,
                "Authorization" to "Bearer $token",
                "Accept" to "application/json"
            )
        ).use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONArray(resp.body?.string().orEmpty())
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optString("key")?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            out
        }
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private fun post(url: String, body: JSONObject): JSONObject {
        Http.postJson(
            url,
            body.toString(),
            mapOf("apikey" to ANON_KEY, "Content-Type" to "application/json")
        ).use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException(messageOf(text, resp.code))
            return runCatching { JSONObject(text) }.getOrDefault(JSONObject())
        }
    }

    private fun readSession(json: JSONObject?): Session? {
        json ?: return null
        val access = json.optString("access_token")
        if (access.isBlank()) return null
        val user = json.optJSONObject("user")
        val meta = user?.optJSONObject("user_metadata")
        val expiresIn = json.optLong("expires_in", 3600L)
        val email = user?.optString("email").orEmpty()
        return Session(
            accessToken = access,
            refreshToken = json.optString("refresh_token"),
            expiresAt = System.currentTimeMillis() + expiresIn * 1000L,
            userId = user?.optString("id").orEmpty(),
            email = email,
            name = meta?.optString("full_name").orEmpty()
                .ifBlank { meta?.optString("name").orEmpty() }
                .ifBlank { email.substringBefore('@') }
        )
    }

    /** The message Supabase sent, or a short Korean line when it sent none. */
    private fun messageOf(text: String, code: Int): String {
        val parsed = runCatching { JSONObject(text) }.getOrNull()
        val raw = parsed?.optString("msg").orEmpty()
            .ifBlank { parsed?.optString("error_description").orEmpty() }
            .ifBlank { parsed?.optString("message").orEmpty() }
            .ifBlank { parsed?.optString("error").orEmpty() }
        return when {
            raw.isNotBlank() -> when {
                raw.contains("Invalid login", true) -> "이메일 또는 비밀번호가 맞지 않습니다"
                raw.contains("Email not confirmed", true) -> "이메일 인증이 필요합니다"
                raw.contains("Signups not allowed", true) || raw.contains("otp_disabled", true) ->
                    "이 이메일은 아직 LK ID에 가입되어 있지 않습니다"
                raw.contains("For security purposes", true) || raw.contains("rate limit", true) ||
                    raw.contains("over_email_send_rate_limit", true) ->
                    "메일 전송이 잠시 제한되었습니다. 몇 분 뒤 다시 시도해 주세요"
                raw.contains("Email address", true) && raw.contains("invalid", true) ->
                    "이메일 주소 형식이 올바르지 않습니다"
                raw.contains("Token has expired", true) || raw.contains("expired", true) ->
                    "코드가 만료되었습니다. 다시 받아 주세요"
                raw.contains("Invalid OTP", true) || raw.contains("invalid", true) ->
                    "인증 코드가 맞지 않습니다"
                else -> raw
            }
            code == 400 -> "요청을 처리하지 못했습니다 (400)"
            code == 401 -> "로그인이 필요합니다"
            code == 403 -> "권한이 없습니다"
            code == 422 -> "메일을 보내지 못했습니다. 비밀번호나 LK 웹 로그인을 이용해 주세요"
            code == 429 -> "메일 전송이 잠시 제한되었습니다. 몇 분 뒤 다시 시도해 주세요"
            else -> "네트워크 오류 ($code)"
        }
    }
}
