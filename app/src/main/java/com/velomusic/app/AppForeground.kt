package com.velomusic.app

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Whether one of this app's screens is on the glass (v2.9.3).
 *
 * Android 12 stopped an app from starting a foreground service while it is in the
 * background. The playback service is started through a media controller binding, which
 * media3 turns into a foreground service the moment a song begins - so a playback started
 * from a widget key or from another device's Velo Connect key, while no service was alive,
 * threw `ForegroundServiceStartNotAllowedException` on the main thread and closed the app.
 *
 * This is the one fact that separates "the listener pressed play on a screen" from "a key
 * arrived while the app was away", and both the player and the two saving services read it
 * before starting anything.
 */
object AppForeground {

    @Volatile private var started: Int = 0

    /** When a screen was last on the glass, for a cold start's own timing. */
    @Volatile var lastVisibleAt: Long = 0L
        private set

    /** When the process began, measured on the monotonic clock. */
    @Volatile var processStartedAt: Long = 0L
        private set

    val visible: Boolean get() = started > 0

    /** Called once from [VeloApp]. A second call does nothing. */
    fun install(app: Application) {
        if (processStartedAt == 0L) processStartedAt = System.currentTimeMillis()
        runCatching {
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    started += 1
                    lastVisibleAt = System.currentTimeMillis()
                }

                override fun onActivityStopped(activity: Activity) {
                    if (started > 0) started -= 1
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })
        }
    }

    /** A test opens and closes a screen without an Activity. */
    fun setForTest(visible: Boolean) {
        started = if (visible) 1 else 0
    }
}
