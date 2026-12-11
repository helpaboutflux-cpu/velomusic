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
 * the 나 tab and the player each carry one or two of them.
 *
 * v2.14.0 turned the blur off to buy frames back and the listener answered at once -
 * "블러가 없어졌어 수정해줘" (2026-12-11). The frames that report was about were the ones the
 * same build took out of the recomposition path: the banner reads `settledPage` instead of a
 * page changing on every offset, the shell and ten list screens subscribe to the song and
 * its play state only, the banner's colour field is a static gradient rather than a 76dp
 * RenderEffect re-blurred under an endless drift, and the statistics are summed off the main
 * thread. What is left on a bar is one blur pass over the part of the screen it covers, so
 * the real blur is **on again by default** (v2.14.1) and the frosted sheet is the fallback:
 * a low-RAM device, a build without RenderEffect (before API 31), or a listener who turns
 * 실시간 유리 블러 off in 설정 > 테마 및 화면.
 */
object VeloEffects {

    @Volatile
    var lite: Boolean = true
        private set

    /**
     * Pure decision, so the rule is pinned in a unit test.
     *
     * [realtime] is the listener's own switch, on unless they turned it off.
     */
    fun decide(
        lowRam: Boolean,
        sdk: Int = Build.VERSION.SDK_INT,
        reduced: Boolean = false,
        realtime: Boolean = true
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
