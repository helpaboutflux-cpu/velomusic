package com.velomusic.app.util

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.velomusic.app.MainActivity
import com.velomusic.app.R
import com.velomusic.app.data.Track
import com.velomusic.app.net.Http
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.player.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONObject
import java.io.File

enum class ExportFormat(val label: String, val mime: String, val extension: String) {
    MP3("MP3", "audio/mpeg", "mp3"),
    MP4("MP4", "video/mp4", "mp4")
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(
        val trackId: String,
        val title: String,
        val format: ExportFormat,
        val progress: Float,
        val stage: String
    ) : ExportState

    data class Done(val title: String, val format: ExportFormat, val path: String) : ExportState
    data class Failed(val title: String, val format: ExportFormat, val message: String) : ExportState
}

/** The one place the UI looks for "what is being saved to the phone right now". */
object ExportCenter {

    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    private val _hidden = MutableStateFlow(false)
    val hidden: StateFlow<Boolean> = _hidden.asStateFlow()

    internal fun publish(state: ExportState) {
        if (state is ExportState.Running) _hidden.value = false
        _state.value = state
    }

    fun dismiss() {
        _hidden.value = true
    }

    /** Android 9 and older write into the public Downloads folder, which needs consent. */
    fun needsStoragePermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return false
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) != PackageManager.PERMISSION_GRANTED
    }

    fun export(context: Context, track: Track, format: ExportFormat) {
        publish(ExportState.Running(track.id, track.title, format, 0f, "준비 중"))
        ExportService.start(context, track, format)
    }
}

/**
 * Downloads a song or a video a second time and writes it, as an ordinary file, into
 * `Download/VeloMusic/`. MP4 is the video stream as YouTube serves it, so it is a copy.
 * MP3 is decoded on the phone and encoded again, because YouTube has no MP3 source.
 */
class ExportService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = ArrayDeque<Pair<Track, ExportFormat>>()
    private var busy = false

    /** The system refused this service's foreground notice; the saves are reported failed. */
    private var refused = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        refused = !ServiceStart.promote {
            startForeground(NOTIFICATION_ID, buildNotification("기기에 저장 준비 중", null, true))
        }
        if (refused) {
            com.velomusic.app.player.PlaybackLog.note("저장", "기기 저장 포그라운드 승격 거부")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val raw = intent?.getStringExtra(EXTRA_TRACK)
        val format = intent?.getStringExtra(EXTRA_FORMAT)?.let {
            runCatching { ExportFormat.valueOf(it) }.getOrNull()
        }
        if (raw.isNullOrEmpty() || format == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val track = runCatching { Track.fromJson(JSONObject(raw)) }.getOrNull()
        if (track == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (refused) {
            ExportCenter.publish(
                ExportState.Failed(track.title, format, "백그라운드에서는 기기 저장을 시작할 수 없어요. 앱을 열고 다시 눌러 주세요")
            )
            stopSelf()
            return START_NOT_STICKY
        }
        synchronized(queue) {
            queue.addLast(track to format)
            if (busy) return START_NOT_STICKY
            busy = true
        }
        scope.launch {
            while (true) {
                val next = synchronized(queue) { queue.removeFirstOrNull() } ?: break
                runExport(next.first, next.second)
            }
            synchronized(queue) { busy = false }
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private suspend fun runExport(track: Track, format: ExportFormat) {
        val name = safeFileName("${track.artist} - ${track.title}").ifBlank { track.id } + "." + format.extension
        var target: MediaDownloads.Target? = null
        var temp: File? = null
        try {
            if (format == ExportFormat.MP4) {
                target = exportVideo(track, name)
            } else {
                val audio = downloadAudio(track) { fraction ->
                    report(track, format, fraction * 0.45f, "내려받는 중")
                }
                temp = audio
                target = MediaDownloads.create(this, name, format.mime)
                val sink = target
                MediaDownloads.open(this, sink).use { out ->
                    Mp3Encoder.encode(audio, out) { fraction ->
                        report(track, format, 0.45f + fraction * 0.52f, "MP3로 변환하는 중")
                    }
                }
                MediaDownloads.finish(this, sink)
            }
            val saved = target
            if (saved != null) {
                report(track, format, 1f, "완료")
                ExportCenter.publish(ExportState.Done(track.title, format, saved.path))
                notify(
                    "${format.label} 저장 완료 · ${track.title}",
                    saved.path,
                    false
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "export failed", t)
            target?.let { MediaDownloads.abort(this, it) }
            ExportCenter.publish(ExportState.Failed(track.title, format, t.message ?: "저장하지 못했습니다"))
            notify("${format.label} 저장 실패 · ${track.title}", null, true)
        } finally {
            temp?.let { runCatching { it.delete() } }
        }
    }

    private suspend fun exportVideo(track: Track, name: String): MediaDownloads.Target {
        // A saved video needs the picture-capable answer (v2.15.9, needVideo).
        val data = StreamResolver.player(track.id, force = true, needVideo = true)
        var agent = data.userAgent.ifBlank { Http.USER_AGENT }
        var url = StreamResolver.chooseVideo(data)?.url
        if (url == null) {
            val npe = YouTubeSource.streams(track.id)
            val best = npe?.video?.maxByOrNull { it.height }
            if (best != null) {
                url = best.url
                agent = YouTubeSource.NPE_USER_AGENT
            }
        }
        if (url == null) throw IllegalStateException("이 영상은 저장할 수 있는 형식이 없습니다")
        val target = MediaDownloads.create(this, name, ExportFormat.MP4.mime)
        try {
            val request = Request.Builder().url(url).header("User-Agent", agent).build()
            Http.client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("영상을 받지 못했습니다 (${resp.code})")
                val body = resp.body ?: throw IllegalStateException("빈 응답")
                val total = body.contentLength()
                MediaDownloads.open(this, target).use { out ->
                    copyWithProgress(body.byteStream(), out, total) { fraction ->
                        report(track, ExportFormat.MP4, fraction * 0.98f, "내려받는 중")
                    }
                }
            }
            MediaDownloads.finish(this, target)
            return target
        } catch (t: Throwable) {
            MediaDownloads.abort(this, target)
            throw t
        }
    }

    /** The audio stream into a cache file, the same client that asked for the url. */
    private suspend fun downloadAudio(track: Track, onProgress: (Float) -> Unit): File {
        val data = StreamResolver.player(track.id, force = true)
        var agent = data.userAgent.ifBlank { Http.USER_AGENT }
        var url = StreamResolver.chooseAudio(data)?.url
        if (url == null) {
            val npe = YouTubeSource.streams(track.id)
            val best = npe?.audio?.filter { it.mime.contains("mp4") }?.maxByOrNull { it.bitrate }
                ?: npe?.audio?.maxByOrNull { it.bitrate }
            if (best != null) {
                url = best.url
                agent = YouTubeSource.NPE_USER_AGENT
            }
        }
        if (url == null) throw IllegalStateException("이 곡은 저장할 수 있는 형식이 없습니다")
        val file = File(cacheDir, "export-${track.id}-${System.currentTimeMillis()}.m4a")
        val request = Request.Builder().url(url).header("User-Agent", agent).build()
        Http.client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("음원을 받지 못했습니다 (${resp.code})")
            val body = resp.body ?: throw IllegalStateException("빈 응답")
            val total = body.contentLength()
            file.outputStream().use { out ->
                copyWithProgress(body.byteStream(), out, total, onProgress)
            }
        }
        return file
    }

    private inline fun copyWithProgress(
        input: java.io.InputStream,
        out: java.io.OutputStream,
        total: Long,
        onProgress: (Float) -> Unit
    ) {
        val buffer = ByteArray(64 * 1024)
        var written = 0L
        var last = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            out.write(buffer, 0, read)
            written += read
            val now = System.currentTimeMillis()
            if (now - last > 350) {
                last = now
                if (total > 0) onProgress((written.toFloat() / total).coerceIn(0f, 1f))
            }
        }
        out.flush()
    }

    private fun report(track: Track, format: ExportFormat, progress: Float, stage: String) {
        ExportCenter.publish(
            ExportState.Running(track.id, track.title, format, progress.coerceIn(0f, 1f), stage)
        )
        notify("${format.label} 저장 중 · ${track.title}", stage, true, progress)
    }

    private fun notify(title: String, text: String?, ongoing: Boolean, progress: Float = -1f) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = androidx.core.app.NotificationManagerCompat.from(this)
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(title, text, ongoing, progress)) }
    }

    private fun buildNotification(
        title: String,
        text: String?,
        ongoing: Boolean,
        progress: Float = -1f
    ): Notification {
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
        if (text != null) builder.setContentText(text)
        if (progress >= 0f) {
            builder.setProgress(100, (progress * 100).toInt().coerceIn(0, 100), false)
        } else if (ongoing) {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "기기 저장", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VeloExport"
        private const val CHANNEL = "velo_exports"
        private const val NOTIFICATION_ID = 1304
        private const val EXTRA_TRACK = "track"
        private const val EXTRA_FORMAT = "format"

        fun start(context: Context, track: Track, format: ExportFormat) {
            val intent = Intent(context, ExportService::class.java)
                .putExtra(EXTRA_TRACK, track.toJson().toString())
                .putExtra(EXTRA_FORMAT, format.name)
            ServiceStart.foreground(context, intent) { why ->
                com.velomusic.app.player.PlaybackLog.note("저장", "기기 저장 시작 거부 · $why")
                ExportCenter.publish(
                    ExportState.Failed(track.title, format, "저장을 시작하지 못했어요. 앱을 열고 다시 눌러 주세요")
                )
            }
        }
    }
}
