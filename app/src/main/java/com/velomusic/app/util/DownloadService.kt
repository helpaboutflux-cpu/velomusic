package com.velomusic.app.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.velomusic.app.MainActivity
import com.velomusic.app.R
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Track
import com.velomusic.app.net.Http
import com.velomusic.app.net.InnerTube
import com.velomusic.app.player.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Saves a track's audio next to the app (a real .m4a file) while showing progress in the
 * notification shade. The file plays back through the same queue.
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = ArrayDeque<Track>()
    private var busy = false

    /** The system refused this service's foreground notice; the songs are reported failed. */
    private var refused = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        // A refused promotion is a phone rule, not a reason for the app to close (v2.9.3).
        refused = !ServiceStart.promote {
            startForeground(NOTIFICATION_ID, buildNotification("준비 중", 0, true))
        }
        if (refused) {
            com.velomusic.app.player.PlaybackLog.note("저장", "포그라운드 승격 거부 · 백그라운드 저장 불가")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val raw = intent?.getStringExtra(EXTRA_TRACK)
        if (raw.isNullOrEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val track = runCatching { Track.fromJson(JSONObject(raw)) }.getOrNull() ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        if (refused) {
            // The row would sit on "저장 중" forever otherwise: it is marked failed so the
            // listener can press again with the app in front.
            runCatching { LibraryStore.get(this).updateDownload(track.id, "failed", null) }
            stopSelf()
            return START_NOT_STICKY
        }
        synchronized(queue) {
            queue.addLast(track)
            if (busy) return START_NOT_STICKY
            busy = true
        }
        scope.launch {
            while (true) {
                val next = synchronized(queue) { queue.removeFirstOrNull() } ?: break
                runDownload(next)
            }
            synchronized(queue) { busy = false }
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private suspend fun runDownload(track: Track) {
        var target: File? = null
        try {
            val data = StreamResolver.player(track.id, force = true)
            val audio = StreamResolver.chooseAudio(data)
            // The download has to send the same agent that asked YouTube for the url
            // (googlevideo binds the two), otherwise the file request comes back 403.
            var agent = data.userAgent.ifBlank { Http.USER_AGENT }
            val url = audio?.url ?: runCatching {
                kotlinx.coroutines.runBlocking { com.velomusic.app.net.YouTubeSource.streams(track.id) }
            }.getOrNull()?.let { npe ->
                agent = com.velomusic.app.net.YouTubeSource.NPE_USER_AGENT
                npe.audio.maxByOrNull { it.bitrate }?.url
            }
            if (url == null) {
                notify("저장할 수 없습니다", 0, false)
                LibraryStore.get(this).updateDownload(track.id, "failed", null)
                return
            }
            val ext = when {
                audio?.mime?.contains("mp4") == true -> "m4a"
                audio?.mime?.contains("webm") == true -> "webm"
                else -> "m4a"
            }
            val base = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
            val dir = File(base, "VeloMusic")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, safeFileName("${track.artist} - ${track.title}") + "." + ext)
            target = file
            val request = Request.Builder().url(url).header("User-Agent", agent).build()
            Http.client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                val body = resp.body ?: throw IllegalStateException("empty body")
                val total = body.contentLength()
                var written = 0L
                var lastTick = 0L
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            written += read
                            val now = System.currentTimeMillis()
                            if (now - lastTick > 400) {
                                lastTick = now
                                val progress = if (total > 0) (written * 100 / total).toInt() else -1
                                notify("저장 중 ${track.title}", progress, true)
                            }
                        }
                    }
                }
                val finalTotal = if (total > 0) total else written
                notify("저장 완료 ${track.title}", 100, false)
                LibraryStore.get(this).updateDownload(track.id, "done", file.absolutePath, file.absolutePath)
                Log.d(TAG, "saved ${file.absolutePath} ($finalTotal bytes)")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "download failed", t)
            runCatching { target?.delete() }
            LibraryStore.get(this).updateDownload(track.id, "failed", null)
            notify("저장 실패", 0, false)
        }
    }

    private fun finish() {
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun notify(title: String, progress: Int, ongoing: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(title, progress, ongoing))
    }

    private fun buildNotification(title: String, progress: Int, ongoing: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_velo)
            .setContentTitle(title)
            .setContentIntent(open)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (progress >= 0) {
            builder.setProgress(100, progress.coerceIn(0, 100), progress < 0)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "오프라인 저장", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VeloDownload"
        private const val CHANNEL = "velo_downloads"
        private const val NOTIFICATION_ID = 1302
        private const val EXTRA_TRACK = "track"

        fun start(context: Context, track: Track) {
            val intent = Intent(context, DownloadService::class.java)
                .putExtra(EXTRA_TRACK, track.toJson().toString())
            ServiceStart.foreground(context, intent) { why ->
                com.velomusic.app.player.PlaybackLog.note("저장", "시작 거부 · $why")
                runCatching { LibraryStore.get(context).updateDownload(track.id, "failed", null) }
            }
        }
    }
}
