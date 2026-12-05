package com.velomusic.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.velomusic.app.player.PlaybackManager

/**
 * The keys a widget sends.
 *
 * A widget may not start a foreground playback service by itself on Android 12+, so the
 * keys go through the player that already exists: an active session takes the command
 * directly, and when no session is alive the platform's own media key is sent to whatever
 * holds the session. "재생" on the mix widget opens the app instead, which is a launch the
 * listener made, so the music starts from the foreground.
 */
class WidgetActions : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            VeloWidgets.ACTION_TOGGLE -> {
                if (PlaybackManager.controller() != null) {
                    PlaybackManager.playPause(app)
                } else {
                    mediaKey(app, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                }
            }
            VeloWidgets.ACTION_NEXT -> {
                if (PlaybackManager.controller() != null) {
                    PlaybackManager.next()
                } else {
                    mediaKey(app, android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
                }
            }
            VeloWidgets.ACTION_PREV -> {
                if (PlaybackManager.controller() != null) {
                    PlaybackManager.previous()
                } else {
                    mediaKey(app, android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                }
            }
        }
        VeloWidgets.request(app)
    }

    private fun mediaKey(context: Context, code: Int) {
        runCatching {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            manager?.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
            manager?.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        }
    }
}
