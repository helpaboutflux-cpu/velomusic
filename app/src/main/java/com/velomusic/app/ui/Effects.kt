package com.velomusic.app.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.velomusic.app.data.SettingsStore

/**
 * How much of the app's glass and blur this device can be asked for.
 *
 * The floating bars are real backdrop blurs (Haze / RenderEffect): the content under them is
 * rendered into a texture and blurred again for every frame the list moves, and the home,
 * the 나 tab and the player each carry one or two of them. On the listener's Galaxy S26 that
 * cost every frame even though it is a flagship - the report of v2.14.0 is an app that still
 * stutters while a song plays, on a tab change, and while the home banner is swiped or turned
 * by itself.
 *
 * So the full-screen live blur is now **off by default**: [lite] keeps the same shapes with a
 * frosted gradient instead of a live RenderEffect, which costs nothing per frame and reads as
 * the same clean white / dark glass. The listener can switch the real blur back on in
 * 설정 > 테마 및 화면 > 실시간 유리 블러, and only then is a device asked for it.
 *
 * A low-RAM device, a build without RenderEffect (before API 31), or a listener who turned it
 * off keeps the lite sheet whatever the setting says.
 */
object VeloEffects {

    @Volatile
    var lite: Boolean = true
        private set

    /**
     * Pure decision, so the rule is pinned in a unit test.
     *
     * [realtime] is the listener's own switch and is off unless they turned it on, so every
     * device draws the cheap sheet by default.
     */
    fun decide(
        lowRam: Boolean,
        sdk: Int = Build.VERSION.SDK_INT,
        reduced: Boolean = false,
        realtime: Boolean = false
    ): Boolean = !realtime || reduced || lowRam || sdk < 31

    /** Reads the device and the setting once. A failure leaves the cheap sheet on. */
    fun attach(context: Context) {
        lite = runCatching {
            val am = context.applicationContext
                .getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val realtime = runCatching {
                SettingsStore.get(context.applicationContext).realtimeBlur
            }.getOrDefault(false)
            decide(
                lowRam = am?.isLowRamDevice == true,
                sdk = Build.VERSION.SDK_INT,
                realtime = realtime
            )
        }.getOrDefault(true)
    }

    /** Tests set the mode directly; the app decides it in [attach]. */
    fun setForTest(value: Boolean) {
        lite = value
    }
}
