package com.velomusic.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import com.velomusic.app.MainActivity
import com.velomusic.app.R
import com.velomusic.app.data.DailyMix
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.net.Http
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.activeLineText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** The five widgets on the home screen. */
enum class WidgetKind(
    val label: String,
    val layout: Int,
    val info: Int
) {
    PLAY("재생 제어", R.layout.widget_play_control, R.xml.widget_play_control_info),
    COVER("커버와 제어", R.layout.widget_cover, R.xml.widget_cover_info),
    LYRICS("가사", R.layout.widget_lyrics, R.xml.widget_lyrics_info),
    MIX("오늘의 믹스", R.layout.widget_mix, R.xml.widget_mix_info),
    RECENT("최근 재생", R.layout.widget_recent, R.xml.widget_recent_info)
}

/**
 * The widgets' one updater.
 *
 * Every widget reads the same few facts - what is playing, its cover, the lyric line, the
 * day's mix, the last songs heard - so they are built together in one pass on a worker
 * thread and pushed once. A push is asked for when the player changes (a song, a pause),
 * when a widget is added, or on the half-hourly tick Android sends anyway; bursts are
 * collapsed into one update.
 *
 * Only RemoteViews are used, never Compose: a widget is drawn by the launcher's process,
 * which cannot host the app's own composables.
 */
object VeloWidgets {

    const val ACTION_TOGGLE = "com.velomusic.app.widget.TOGGLE"
    const val ACTION_NEXT = "com.velomusic.app.widget.NEXT"
    const val ACTION_PREV = "com.velomusic.app.widget.PREV"
    const val ACTION_OPEN = "com.velomusic.app.widget.OPEN"
    const val ACTION_START = "com.velomusic.app.widget.START"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private var scheduled = false
    private val covers = ConcurrentHashMap<String, Bitmap>()

    /** Asks for one update soon; repeated asks in the same moment are one update. */
    fun request(context: Context) {
        val ctx = context.applicationContext
        if (scheduled) return
        scheduled = true
        main.postDelayed({
            scheduled = false
            updateAll(ctx)
        }, 700L)
    }

    fun updateAll(context: Context) {
        val ctx = context.applicationContext
        scope.launch {
            runCatching {
                val manager = AppWidgetManager.getInstance(ctx)
                val player = PlaybackManager.state.value
                val library = LibraryStore.get(ctx).state.value
                val lyrics = LyricsSync.state.value
                val now = System.currentTimeMillis()
                for (kind in WidgetKind.entries) {
                    val ids = idsOf(ctx, manager, kind)
                    if (ids.isEmpty()) continue
                    val views = build(ctx, kind, player, library.recent, library.favorites, lyrics, now)
                    ids.forEach { id -> runCatching { manager.updateAppWidget(id, views) } }
                }
            }
        }
    }

    private fun idsOf(context: Context, manager: AppWidgetManager, kind: WidgetKind): IntArray {
        val component = providerOf(kind, context)
        return runCatching { manager.getAppWidgetIds(component) }.getOrDefault(IntArray(0))
    }

    private fun providerOf(kind: WidgetKind, context: Context): ComponentName = when (kind) {
        WidgetKind.PLAY -> ComponentName(context, PlayControlWidget::class.java)
        WidgetKind.COVER -> ComponentName(context, CoverWidget::class.java)
        WidgetKind.LYRICS -> ComponentName(context, LyricsWidget::class.java)
        WidgetKind.MIX -> ComponentName(context, MixWidget::class.java)
        WidgetKind.RECENT -> ComponentName(context, RecentWidget::class.java)
    }

    private suspend fun build(
        context: Context,
        kind: WidgetKind,
        player: com.velomusic.app.player.PlayerState,
        recent: List<Track>,
        favorites: List<Track>,
        lyrics: LyricsSync.UiState,
        now: Long
    ): RemoteViews {
        val views = RemoteViews(context.packageName, kind.layout)
        val track = player.current
        val playing = player.playing || player.buffering
        val cover = track?.thumbnail?.let { coverFor(context, it) }
        val openIntent = openIntent(context, null, 0)
        val toggle = broadcast(context, ACTION_TOGGLE, 1)
        val next = broadcast(context, ACTION_NEXT, 2)
        val prev = broadcast(context, ACTION_PREV, 3)

        when (kind) {
            WidgetKind.PLAY -> {
                views.setOnClickPendingIntent(R.id.widget_root, openIntent)
                views.setOnClickPendingIntent(R.id.btn_play, toggle)
                views.setOnClickPendingIntent(R.id.btn_next, next)
                views.setOnClickPendingIntent(R.id.btn_prev, prev)
                views.setImageViewResource(R.id.btn_play, if (playing) R.drawable.widget_pause else R.drawable.widget_play)
            }

            WidgetKind.COVER -> {
                views.setOnClickPendingIntent(R.id.widget_root, openIntent)
                views.setOnClickPendingIntent(R.id.btn_play, toggle)
                views.setOnClickPendingIntent(R.id.btn_next, next)
                views.setOnClickPendingIntent(R.id.btn_prev, prev)
                views.setTextViewText(R.id.title, track?.title ?: "VeloMusic")
                views.setTextViewText(
                    R.id.artist,
                    when {
                        track == null -> "재생할 곡을 골라 보세요"
                        track.artist.isNotBlank() -> track.artist
                        else -> "지금 재생 중"
                    }
                )
                if (cover != null) views.setImageViewBitmap(R.id.cover, cover)
                else views.setImageViewResource(R.id.cover, R.drawable.ic_stat_velo)
                views.setImageViewResource(R.id.btn_play, if (playing) R.drawable.widget_pause else R.drawable.widget_play)
            }

            WidgetKind.LYRICS -> {
                views.setOnClickPendingIntent(R.id.widget_root, openIntent)
                val text = lyricLine(lyrics, track, player.positionMs)
                views.setTextViewText(R.id.line, text ?: "가사를 보려면 VeloMusic에서 곡을 재생하세요")
                views.setTextViewText(
                    R.id.artist,
                    if (track == null) "VeloMusic · 가사" else "${track.title} · ${track.artist}".trim(' ', '·')
                )
            }

            WidgetKind.MIX -> {
                val settings = SettingsStore.get(context)
                val key = DailyMix.key(now)
                val playlist = LibraryStore.get(context).state.value.playlists
                    .firstOrNull { it.id == DailyMix.playlistId(key) }
                    ?: LibraryStore.get(context).state.value.playlists
                        .filter { DailyMix.isMix(it.id) }
                        .maxByOrNull { it.updatedAt }
                views.setOnClickPendingIntent(R.id.widget_root, openIntent)
                views.setOnClickPendingIntent(R.id.btn_play, openIntent)
                views.setTextViewText(R.id.title, playlist?.name ?: DailyMix.name(key))
                views.setTextViewText(
                    R.id.subtitle,
                    when {
                        playlist == null -> "앱에서 첫 믹스를 만들어요"
                        settings.dailyMixEnabled -> "내 취향 · 최근 들은 곡 · 새로운 곡"
                        else -> "자동 믹스가 꺼져 있어요"
                    }
                )
                val art = playlist?.tracks?.firstOrNull()?.thumbnail?.let { coverFor(context, it) } ?: cover
                if (art != null) views.setImageViewBitmap(R.id.cover, art)
                else views.setImageViewResource(R.id.cover, R.drawable.ic_stat_velo)
            }

            WidgetKind.RECENT -> {
                views.setOnClickPendingIntent(R.id.widget_root, openIntent)
                views.setOnClickPendingIntent(R.id.btn_next, next)
                val rows = recent.filter { it.kind == com.velomusic.app.data.TrackKind.MUSIC }.take(3)
                val liked = rows.isEmpty()
                val list = if (liked) favorites.take(3) else rows
                views.setTextViewText(R.id.header, if (liked) "좋아요한 곡" else "최근 재생")
                val ids = listOf(
                    Triple(R.id.n1, R.id.t1, R.id.a1),
                    Triple(R.id.n2, R.id.t2, R.id.a2),
                    Triple(R.id.n3, R.id.t3, R.id.a3)
                )
                ids.forEachIndexed { index, (nId, tId, aId) ->
                    val row = list.getOrNull(index)
                    views.setTextViewText(nId, (index + 1).toString())
                    views.setTextViewText(tId, row?.title ?: "—")
                    views.setTextViewText(aId, row?.artist.orEmpty())
                }
            }
        }
        return views
    }

    /** The lyric line that is playing, when the loaded lines belong to this song. */
    private fun lyricLine(state: LyricsSync.UiState, track: Track?, positionMs: Long): String? {
        if (track == null || state.trackId != track.id) return null
        val lyrics = state.lyrics ?: return null
        return runCatching { activeLineText(lyrics, positionMs) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** A small cover for RemoteViews: cached, decoded once, never larger than 320px. */
    private suspend fun coverFor(context: Context, url: String): Bitmap? {
        covers[url]?.let { return it }
        val key = com.velomusic.app.ui.Thumbs.highRes(url) ?: url
        covers[key]?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = com.velomusic.app.player.ArtworkCache.peek(url) ?: runCatching {
                    Http.get(key, mapOf("Accept" to "image/*,*/*")).use { resp ->
                        if (!resp.isSuccessful) null else resp.body?.bytes()?.takeIf { it.size < 3_000_000 }
                    }
                }.getOrNull() ?: return@runCatching null
                val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
                val side = minOf(raw.width, raw.height).coerceAtLeast(1)
                val size = if (side > 320) {
                    Bitmap.createScaledBitmap(raw, 320, 320, true)
                } else {
                    raw
                }
                if (size !== raw) raw.recycle()
                size
            }.getOrNull()
        }
        if (bitmap != null) {
            if (covers.size > 24) covers.clear()
            covers[key] = bitmap
            covers[url] = bitmap
        }
        return bitmap
    }

    fun openIntent(context: Context, start: String?, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (start != null) putExtra(MainActivity.EXTRA_START, start)
        }
        return PendingIntent.getActivity(
            context,
            100 + requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun broadcast(context: Context, action: String, code: Int): PendingIntent {
        val intent = Intent(context, WidgetActions::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** The package's own settings page, for the "위젯 추가" row in settings. */
    fun widgetPickerIntent(context: Context): Intent =
        Intent("android.appwidget.action.APPWIDGET_PICK").apply {
            putExtra("appWidgetId", 0)
        }.takeIf { false } ?: Intent(context, MainActivity::class.java)
}
