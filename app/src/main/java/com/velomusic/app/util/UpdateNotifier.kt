package com.velomusic.app.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.velomusic.app.MainActivity
import com.velomusic.app.R
import com.velomusic.app.net.UpdateChecker
import com.velomusic.app.net.UpdateInfo

/**
 * The system notification that says a newer build is waiting. It is posted once per
 * version, and tapping it lands on the app's update card inside settings rather than on
 * whatever screen was last open.
 */
object UpdateNotifier {

    const val CHANNEL = "velo_updates"
    private const val NOTIFICATION_ID = 1303

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "앱 업데이트", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "새 버전이 나오면 알려드립니다"
                }
            )
        }
    }

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun notifyAvailable(context: Context, info: UpdateInfo) {
        ensureChannel(context)
        if (!canNotify(context)) return
        val open = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val size = UpdateChecker.sizeLabel(info.sizeBytes)
        val body = listOfNotNull(
            "새 버전 ${info.versionName}",
            size.takeIf { it.isNotEmpty() }
        ).joinToString(" · ")
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_velo)
            .setContentTitle("VeloMusic 업데이트가 있어요")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText("${body}\n탭해서 업데이트하세요"))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build()) }
    }

    fun clear(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    private const val REQUEST_CODE = 2001
}
