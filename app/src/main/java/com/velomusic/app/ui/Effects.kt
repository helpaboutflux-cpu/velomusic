package com.velomusic.app.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * How much of the app's glass and blur this device can be asked for.
 *
 * The floating bars are real backdrop blurs (Haze / RenderEffect): the content under them is
 * rendered into a texture and blurred again for every frame the list moves, and the home,
 * the 나 tab and the player each carry one or two of them. On the listener's phone that cost
 * every frame - the report of v2.13.0 is an app that stutters while a song plays and stands
 * still for seconds on a tab change - and most of it is invisible while the page is in
 * motion anyway.
 *
 * [lite] is decided once, at start-up: a low-RAM device, a build without RenderEffect
 * (before API 31) or the listener's own "효과 줄이기" setting keeps the same shapes with a
 * plain translucent fill instead of a live blur. Everything else stays as it was.
 */
object VeloEffects {

    @Volatile
    var lite: Boolean = false
        private set

    /** Pure decision, so the rule is pinned in a unit test. */
    fun decide(lowRam: Boolean, sdk: Int = Build.VERSION.SDK_INT, reduced: Boolean = false): Boolean =
        reduced || lowRam || sdk < 31

    /** Reads the device once. A failure leaves the full effects on, never the app off. */
    fun attach(context: Context) {
        lite = runCatching {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            decide(lowRam = am?.isLowRamDevice == true, sdk = Build.VERSION.SDK_INT)
        }.getOrDefault(false)
    }

    /** Tests set the mode directly; the app decides it in [attach]. */
    fun setForTest(value: Boolean) {
        lite = value
    }
}
