package com.velomusic.app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.velomusic.app.R
import com.velomusic.app.net.ITunes
import com.velomusic.app.util.PowerPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * New music from the artists the listener follows (v2.7.0).
 *
 * The artist page records the newest row it has already shown; this check asks the
 * catalogue for each followed artist's newest release and, when the signature changes,
 * posts one notification and moves the signature on. It runs on a slow loop while the app's
 * process lives and once when the app comes back, never on a schedule the phone has to keep
 * awake, and it says nothing when a check fails: a network that is not there is not news.
 *
 * The signature is a song id (or its title and release date), so the same release is
 * announced once even across restarts and devices.
 */
object FollowNews {

    private const val CHANNEL = "follow_news"
    private const val CHECK_EVERY_MS = PowerPolicy.FOLLOW_NEWS_INTERVAL_MS
    private const val LAST_CHECK = "follow_news_last"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var running = false

    /**
     * v2.15.8: no more endless loop.
     *
     * The loop used to sit in the process for ever and keep the app's CPU wakeable even
     * after the app was closed; the foreground entry already asks [checkNow] (rate-limited
     * to once every six hours by the stored time), so the loop had nothing to add.
     */
    fun start(context: Context) {
        runCatching { ensureChannel(context.applicationContext) }
    }

    /** A check on demand (the app came to the foreground, or a release screen was opened). */
    fun checkNow(context: Context) {
        scope.launch { runCatching { check(context.applicationContext) } }
    }

    /** Posts a notification per artist whose newest release is new; returns how many. */
    suspend fun check(context: Context, now: Long = System.currentTimeMillis()): Int {
        if (running) return 0
        val settings = SettingsStore.get(context)
        if (!settings.followNewsEnabled) return 0
        val store = LibraryStore.get(context)
        val prefs = context.getSharedPreferences("velo_settings", Context.MODE_PRIVATE)
        val last = prefs.getLong(LAST_CHECK, 0L)
        if (now - last < CHECK_EVERY_MS) return 0
        val artists = store.state.value.followedArtists.take(8)
        if (artists.isEmpty()) {
            prefs.edit().putLong(LAST_CHECK, now).apply()
            return 0
        }
        running = true
        var announced = 0
        try {
            for (artist in artists) {
                val newest = runCatching {
                    withTimeout(9_000) { ITunes.artistNewest(artist, 2) }
                }.getOrDefault(emptyList())
                val first = newest.firstOrNull() ?: continue
                val signature = first.id.ifBlank { first.title + "|" + first.releasedAt }
                val known = store.state.value.releaseWatch[artist]
                if (known == null) {
                    // First look: this is where the artist stands now, not news.
                    store.noteRelease(artist, signature)
                } else if (known != signature) {
                    store.noteRelease(artist, signature)
                    notify(context, artist, first)
                    announced++
                }
            }
            prefs.edit().putLong(LAST_CHECK, now).apply()
        } finally {
            running = false
        }
        return announced
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL,
                        "팔로우 아티스트 새 소식",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "팔로우한 아티스트의 새 싱글·앨범을 알립니다"
                    }
                )
            }
        }
    }

    private fun notify(context: Context, artist: String, track: Track) {
        runCatching {
            ensureChannel(context)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(
                ("follow_" + artist).hashCode(),
                NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat_velo)
                    .setContentTitle("$artist 새 음악")
                    .setContentText(track.title)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()
            )
        }
    }
}
