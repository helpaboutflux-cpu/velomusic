package com.velomusic.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.velomusic.app.data.DailyMix
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.WidgetCommand

/**
 * The keys a widget sends.
 *
 * Every key of a widget lands here as a broadcast, and every one of them is answered by the
 * player in the background: play/pause, the previous and next song, and the heart all act on
 * the music without a screen. Until v2.4.0 the keys went through an activity (or, with no
 * service alive, through a media key the platform dropped), so a press on a home-screen
 * widget looked like it had opened the app instead of changing the song.
 *
 * A cold process is handled by [PlaybackManager.widgetCommand]: it reads the session that was
 * left behind and starts the song that was playing, so the keys work after a reboot too.
 */
class WidgetActions : BroadcastReceiver() {

    companion object {
        /**
         * The transport key an action names, if it is one.
         *
         * Pure, so the mapping from a widget's broadcast to a player command is checked in
         * a unit test rather than only on a home screen (v2.4.0).
         */
        fun commandOf(action: String?): WidgetCommand? = when (action) {
            VeloWidgets.ACTION_TOGGLE -> WidgetCommand.TOGGLE
            VeloWidgets.ACTION_NEXT -> WidgetCommand.NEXT
            VeloWidgets.ACTION_PREV -> WidgetCommand.PREVIOUS
            VeloWidgets.ACTION_LIKE -> WidgetCommand.LIKE
            else -> null
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        // A widget key is pressed on a home screen, with or without the app alive: nothing
        // it does may end in the app closing. The command and the redraw are both guarded
        // here, and the player guards its own commands (v2.8.0).
        runCatching { commandOf(intent.action)?.let { PlaybackManager.widgetCommand(app, it) } }
        when (intent.action) {
            VeloWidgets.ACTION_PLAY_MIX -> {
                runCatching {
                    val state = LibraryStore.get(app).state.value
                    val today = state.playlists.firstOrNull { it.id == DailyMix.playlistId(DailyMix.key(System.currentTimeMillis())) }
                        ?: state.playlists.filter { DailyMix.isMix(it.id) }.maxByOrNull { it.updatedAt }
                    val tracks = today?.tracks.orEmpty()
                    if (tracks.isNotEmpty()) {
                        PlaybackManager.widgetPlay(app, tracks, today?.name.orEmpty())
                    } else {
                        // Nothing built yet: the widget said so, and the app is where a mix
                        // is made. This is the one press that opens it, because it is the
                        // only way to get what was asked for.
                        app.startActivity(
                            Intent(app, com.velomusic.app.MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                putExtra(com.velomusic.app.MainActivity.EXTRA_START, "mix")
                            }
                        )
                    }
                }
            }
            VeloWidgets.ACTION_PLAY_TRACK -> {
                val id = intent.getStringExtra(VeloWidgets.EXTRA_TRACK_ID).orEmpty()
                if (id.isNotBlank()) {
                    runCatching {
                        val state = LibraryStore.get(app).state.value
                        val row = findTrack(state, id)
                        if (row != null) {
                            // The song and the list it came from: a row on the widget plays
                            // in the order the widget showed, so the next key makes sense.
                            val list = state.recent.filter { it.kind == TrackKind.MUSIC }
                                .ifEmpty { state.favorites }
                            val rows = if (list.isEmpty()) listOf(row) else list
                            val start = rows.indexOfFirst { it.id == row.id }.coerceAtLeast(0)
                            PlaybackManager.widgetPlayAt(app, rows, start, "최근 재생")
                        }
                    }
                }
            }
        }
        runCatching { VeloWidgets.request(app) }
    }

    /** A row by id, from anywhere the library keeps it. */
    private fun findTrack(state: com.velomusic.app.data.LibraryState, id: String): Track? =
        state.recent.firstOrNull { it.id == id }
            ?: state.favorites.firstOrNull { it.id == id }
            ?: state.playlists.asSequence().flatMap { it.tracks.asSequence() }.firstOrNull { it.id == id }
            ?: state.downloads.asSequence().map { it.track }.firstOrNull { it.id == id }
}
