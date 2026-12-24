package dev.lelonio.square.velo.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * The phone's own battery setting for this app, and the door to it (v2.9.3).
 *
 * A Samsung phone in One UI puts an app that is not used for a while to sleep, and a
 * player that is asleep stops in the middle of a song. The listener's report - one song
 * and then nothing, or the app gone while it was playing - is often this setting rather
 * than the app itself, so the settings screen says which state the app is in and opens the
 * one screen where it can be changed.
 *
 * The state is read through [PowerManager.isIgnoringBatteryOptimizations]; the label and
 * the explanation are pure, so they are checked without the setting
 * ([dev.lelonio.square.velo.V293Test]).
 */
object BatteryGuard {

    /** "제한 없음" - the app may keep running in the background. */
    fun isUnrestricted(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    fun label(unrestricted: Boolean): String =
        if (unrestricted) "제한 없음 · 백그라운드 재생 보호됨" else "최적화됨 · 앱이 잠들 수 있음"

    fun detail(unrestricted: Boolean): String =
        if (unrestricted) {
            "화면이 꺼져 있어도 재생이 계속됩니다."
        } else {
            "삼성 One UI가 오래 쓰지 않은 앱을 잠재우면 재생이 끊기거나 앱이 꺼질 수 있어요. 눌러서 '제한 없음'으로 바꿔 주세요."
        }

    /**
     * Opens the screen where this app's battery use is set. The direct request is the one
     * that shows the system's own confirmation; a phone that refuses it (some Samsung
     * builds do) falls back to the app's settings page, where 배터리 > 제한 없음 is one tap.
     * Returns false when neither screen could be opened.
     */
    fun open(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:" + context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(direct) }.isSuccess) return true
        }
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:" + context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(details) }.isSuccess
    }
}
