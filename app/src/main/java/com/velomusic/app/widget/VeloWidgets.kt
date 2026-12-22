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
import android.os.PowerManager
import android.widget.RemoteViews
import com.velomusic.app.AppForeground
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
import com.velomusic.app.util.PowerPolicy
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
 *
 * Every key is a broadcast to [WidgetActions], never an activity: a press on the play key,
 * the previous/next key or the heart must act on the music in the background, and only the
 * cover and the words around the title open the app (v2.4.0).
 */
object VeloWidgets {

    const val ACTION_TOGGLE = "com.velomusic.app.widget.TOGGLE"
    const val ACTION_NEXT = "com.velomusic.app.widget.NEXT"
    const val ACTION_PREV = "com.velomusic.app.widget.PREV"
    const val ACTION_LIKE = "com.velomusic.app.widget.LIKE"
    const val ACTION_PLAY_MIX = "com.velomusic.app.widget.PLAY_MIX"
    const val ACTION_PLAY_TRACK = "com.velomusic.app.widget.PLAY_TRACK"
    const val ACTION_OPEN = "com.velomusic.app.widget.OPEN"
    const val ACTION_START = "com.velomusic.app.widget.START"

    /** The song a list row names, handed to [WidgetActions] with the broadcast. */
    const val EXTRA_TRACK_ID = "velo.widget.track_id"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private var scheduled = false
    private val covers = ConcurrentHashMap<String, Bitmap>()

    /** Asks for one update soon; repeated asks in the same moment are one update. */
    fun request(context: Context) {
        val ctx = context.applicationContext
        if (scheduled) return
        // v2.15.8: nothing is scheduled when no widget is on the home screen, or while the app
        // is in the background with the screen off (the launcher is not drawing them). This
        // is the call the player makes on every state change, so this gate is what keeps a
        // paused or closed app from rebuilding five RemoteViews for nobody.
        if (!shouldRedrawNow(ctx)) return
        scheduled = true
        main.postDelayed({
            scheduled = false
            updateAll(ctx)
        }, 700L)
    }

    /** How many of this app's widgets are placed on a home screen right now. */
    fun widgetCount(context: Context): Int {
        val manager = runCatching { AppWidgetManager.getInstance(context.applicationContext) }.getOrNull() ?: return 0
        return WidgetKind.entries.sumOf { kind -> idsOf(context.applicationContext, manager, kind).size }
    }

    private fun isInteractive(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isInteractive
    }.getOrDefault(true)

    private fun shouldRedrawNow(context: Context): Boolean =
        PowerPolicy.widgetRedrawNeeded(widgetCount(context), AppForeground.visible, isInteractive(context))

    fun updateAll(context: Context) {
        val ctx = context.applicationContext
        if (!shouldRedrawNow(ctx)) return
        scope.launch {
            runCatching {
                val library = LibraryStore.get(ctx).state.value
                VeloWidgets.redraw(ctx, library)
            }
        }
    }

    /** Draws every widget that is on the home screen from the state it is given. */
    suspend fun redraw(ctx: Context, library: com.velomusic.app.data.LibraryState) {
        val manager = AppWidgetManager.getInstance(ctx)
        // Collect the placed ids first: with none, the state is not even read.
        val placed = WidgetKind.entries.mapNotNull { kind ->
            val ids = idsOf(ctx, manager, kind).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            kind to ids
        }
        if (placed.isEmpty()) return
        if (!PowerPolicy.widgetRedrawNeeded(
                placed.sumOf { it.second.size }, AppForeground.visible, isInteractive(ctx)
            )
        ) return
        val player = PlaybackManager.state.value
        val lyrics = LyricsSync.state.value
        val now = System.currentTimeMillis()
        for ((kind, ids) in placed) {
            val views = build(ctx, kind, player, library, lyrics, now)
            ids.forEach { id -> runCatching { manager.updateAppWidget(id, views) } }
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
        library: com.velomusic.app.data.LibraryState,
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
        val like = broadcast(context, ACTION_LIKE, 4)
        val liked = track != null && library.isFavorite(track.id)

        when (kind) {
            // 3x1: the transport alone. Its whole surface is keys; nothing here opens the
            // app, so a press can never turn into a screen.
            WidgetKind.PLAY -> {
                views.setOnClickPendingIntent(R.id.btn_play, toggle)
                views.setOnClickPendingIntent(R.id.btn_next, next)
                views.setOnClickPendingIntent(R.id.btn_prev, prev)
                views.setImageViewResource(R.id.btn_play, if (playing) R.drawable.widget_pause else R.drawable.widget_play)
            }

            // 4x2: the cover and the words open the app; the keys act on the music.
            WidgetKind.COVER -> {
                views.setOnClickPendingIntent(R.id.cover, openIntent)
                views.setOnClickPendingIntent(R.id.title, openIntent)
                views.setOnClickPendingIntent(R.id.artist, openIntent)
                views.setOnClickPendingIntent(R.id.btn_play, toggle)
                views.setOnClickPendingIntent(R.id.btn_next, next)
                views.setOnClickPendingIntent(R.id.btn_prev, prev)
                views.setOnClickPendingIntent(R.id.btn_like, like)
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
                views.setImageViewResource(
                    R.id.btn_like,
                    if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline
                )
            }

            // 4x1: the line being sung; the words open the app.
            WidgetKind.LYRICS -> {
                views.setOnClickPendingIntent(R.id.line, openIntent)
                views.setOnClickPendingIntent(R.id.artist, openIntent)
                val text = lyricLine(lyrics, track, player.positionMs)
                views.setTextViewText(R.id.line, text ?: "가사를 보려면 VeloMusic에서 곡을 재생하세요")
                views.setTextViewText(
                    R.id.artist,
                    if (track == null) "VeloMusic · 가사" else "${track.title} · ${track.artist}".trim(' ', '·')
                )
            }

            // 4x1: the day's mix. The cover and the words open it; the key plays it here.
            WidgetKind.MIX -> {
                val settings = SettingsStore.get(context)
                val key = DailyMix.key(now)
                val playlists = LibraryStore.get(context).state.value.playlists
                val playlist = playlists.firstOrNull { it.id == DailyMix.playlistId(key) }
                    ?: playlists.filter { DailyMix.isMix(it.id) }.maxByOrNull { it.updatedAt }
                views.setOnClickPendingIntent(R.id.cover, openIntent)
                views.setOnClickPendingIntent(R.id.title, openIntent)
                views.setOnClickPendingIntent(R.id.subtitle, openIntent)
                views.setOnClickPendingIntent(
                    R.id.btn_play,
                    broadcast(context, ACTION_PLAY_MIX, 5, "velo://widget/mix")
                )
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

            // 4x2: what was played last, or the likes. A row starts that song where it is;
            // the header opens the list in the app.
            WidgetKind.RECENT -> {
                views.setOnClickPendingIntent(R.id.header, openIntent)
                views.setOnClickPendingIntent(R.id.btn_next, next)
                val rows = library.recent.filter { it.kind == com.velomusic.app.data.TrackKind.MUSIC }.take(3)
                val likedMode = rows.isEmpty()
                val list = if (likedMode) library.favorites.take(3) else rows
                views.setTextViewText(R.id.header, if (likedMode) "좋아요한 곡" else "최근 재생")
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
                    if (row != null) {
                        val pi = broadcast(
                            context,
                            ACTION_PLAY_TRACK,
                            6 + index,
                            "velo://widget/track/" + row.id,
                            row.id
                        )
                        views.setOnClickPendingIntent(tId, pi)
                        views.setOnClickPendingIntent(aId, pi)
                        views.setOnClickPendingIntent(nId, pi)
                    }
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

    /**
     * A key the widget sends to its own receiver.
     *
     * [data] makes two keys that carry different songs two different PendingIntents (the
     * platform ignores extras when it compares them), so a row of a list always plays the
     * row it names.
     */
    private fun broadcast(
        context: Context,
        action: String,
        code: Int,
        data: String? = null,
        trackId: String? = null
    ): PendingIntent {
        val intent = Intent(context, WidgetActions::class.java).setAction(action)
        if (data != null) intent.data = Uri.parse(data)
        if (trackId != null) intent.putExtra(EXTRA_TRACK_ID, trackId)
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
