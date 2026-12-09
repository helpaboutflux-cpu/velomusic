package com.velomusic.app.util

import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Starting a worker service without letting the phone's own rules close the app (v2.9.3).
 *
 * Android 12 refuses a foreground service start from the background, and the refusal comes
 * back as an exception on the caller's thread - which used to reach the top and close the
 * app. A saving service asked for by a press is normally allowed (the screen is in front),
 * but a key from a widget or a press that raced the app leaving is not; either way the
 * answer is a refused start that says so, never a crash.
 */
object ServiceStart {

    /** Starts [intent] as a foreground service; false when the system refused it. */
    fun foreground(context: Context, intent: Intent, onRefused: (String) -> Unit = {}): Boolean =
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            true
        } catch (error: IllegalStateException) {
            onRefused("포그라운드 서비스 시작 불가: ${error.javaClass.simpleName}")
            false
        } catch (error: SecurityException) {
            onRefused("포그라운드 서비스 시작 거부: ${error.message ?: error.javaClass.simpleName}")
            false
        }

    /** The same refusal, from inside a service that is promoting itself. */
    fun promote(run: () -> Unit): Boolean =
        try {
            run()
            true
        } catch (error: IllegalStateException) {
            false
        } catch (error: SecurityException) {
            false
        }
}
