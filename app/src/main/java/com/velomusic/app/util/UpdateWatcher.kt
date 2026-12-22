package com.velomusic.app.util

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.net.UpdateChecker
import com.velomusic.app.net.UpdateInfo
import java.util.concurrent.TimeUnit

/**
 * The app looks for a newer build on its own, and says so in the notice shade.
 *
 * Until v2.4.0 the check only ran while the app was open, once a day: a release that landed
 * while the phone was in a pocket was found the next time the app was opened, which is why
 * the listener went looking for the feature. Now:
 *
 *  - a WorkManager periodic job asks GitHub's latest release every 6 hours (v2.15.8: it was
 *    the platform minimum of 15 minutes, which woke the radio 96 times a day for a release
 *    that usually does not exist yet), only on a connected network and only when the battery
 *    is not low, and posts a notification as soon as it names a build newer than this one;
 *  - the app asks at once on launch and on coming back to the foreground (a little
 *    rate-limited), so a release found while the app was in use is not waiting on the timer;
 *  - the version that was announced is written down, so one release alerts once.
 */
object UpdateWatcher {

    const val WORK_NAME = "velo_update_check"

    /** A foreground check is not repeated more often than this. */
    private const val FOREGROUND_GAP_MS = 10L * 60 * 1000

    /** Registers the 6-hour job. Called once from the application's own start. */
    fun schedule(context: Context) {
        runCatching {
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(
                PowerPolicy.UPDATE_INTERVAL_HOURS,
                TimeUnit.HOURS
            )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        // A low battery never pays for an update check; it waits for the next run.
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                // The first run is a while after the app was started, not immediately:
                // the launch check already happens on screen.
                .setInitialDelay(PowerPolicy.UPDATE_INITIAL_DELAY_MINUTES, TimeUnit.MINUTES)
                .build()
            // UPDATE replaces the 15-minute job left by an older build (KEEP would have kept
            // that old schedule for ever, because the work name did not change).
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }

    /** One look now, for a launch or a return to the foreground. */
    suspend fun checkNow(context: Context): UpdateInfo? {
        val app = context.applicationContext
        val settings = SettingsStore.get(app)
        if (!settings.autoCheckEnabled) return null
        val now = System.currentTimeMillis()
        if (now - settings.lastUpdateCheck < FOREGROUND_GAP_MS) return null
        settings.lastUpdateCheck = now
        return look(app, settings)
    }

    /**
     * The check itself, shared by the worker and the app.
     *
     * A failure is silence: a phone with no signal, or GitHub answering slowly, is not a
     * reason to tell the listener anything at all.
     */
    suspend fun look(context: Context, settings: SettingsStore = SettingsStore.get(context)): UpdateInfo? {
        val info = UpdateChecker.latest().getOrNull() ?: return null
        if (!UpdateChecker.isNewer(info.versionName, UpdateChecker.currentVersion())) {
            // The release that was announced is older than this build now (the app was
            // updated by hand): the notification has nothing left to say.
            UpdateNotifier.clear(context)
            return null
        }
        if (settings.lastNotifiedVersion != info.versionName) {
            UpdateNotifier.notifyAvailable(context, info)
            settings.lastNotifiedVersion = info.versionName
        }
        return info
    }
}

/** The periodic job: one look, then out. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        runCatching { UpdateWatcher.look(applicationContext) }
        // A check is cheap and its failure is not urgent: the next run asks again.
        return Result.success()
    }
}
