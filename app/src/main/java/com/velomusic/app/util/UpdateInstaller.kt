package com.velomusic.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.velomusic.app.BuildConfig
import com.velomusic.app.net.Http
import com.velomusic.app.net.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/**
 * Downloads the release apk into the app's own cache and hands it to the system installer.
 *
 * Android will only run an installer for a file it can read through a content uri, so the
 * apk sits under `cache/updates` and [FileProvider] exposes exactly that folder. On Android
 * 8+ the install is also gated on the user allowing this app to install packages; when that
 * is still off the caller is told to open the one setting that turns it on instead of
 * bouncing the user into an install that silently does nothing.
 */
object UpdateInstaller {

    private const val AUTHORITY_SUFFIX = ".updates"

    fun canInstall(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    /** Opens the per-app "install unknown apps" screen. */
    fun openInstallPermission(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
        runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun apkFile(context: Context, info: UpdateInfo): File {
        val dir = File(context.cacheDir, "updates")
        dir.mkdirs()
        val safe = info.versionName.replace(Regex("[^0-9A-Za-z._-]"), "_")
        // A new version always writes a new file, so a half-finished download of an older
        // one can never be installed by mistake.
        return File(dir, "VeloMusic-$safe.apk")
    }

    suspend fun download(
        context: Context,
        info: UpdateInfo,
        onProgress: (Float, Long, Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val target = apkFile(context, info)
        if (target.exists() && target.length() > 1_000_000 && target.length() == info.sizeBytes) {
            onProgress(1f, target.length(), target.length())
            return@withContext target
        }
        val request = Request.Builder()
            .url(info.apkUrl)
            .header("User-Agent", "VeloMusic/" + BuildConfig.VERSION_NAME)
            .header("Accept", "application/octet-stream")
            .build()
        Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("다운로드에 실패했습니다 (${response.code})")
            }
            val body = response.body ?: throw IllegalStateException("다운로드에 실패했습니다")
            val total = if (body.contentLength() > 0) body.contentLength() else info.sizeBytes
            val temp = File(target.parentFile, target.name + ".part")
            temp.outputStream().use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var lastReport = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        done += read
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 120 || (total > 0 && done >= total)) {
                            lastReport = now
                            onProgress(if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f, done, total)
                        }
                    }
                }
            }
            if (temp.length() < 100_000) {
                temp.delete()
                throw IllegalStateException("받은 파일이 너무 작습니다")
            }
            if (target.exists()) target.delete()
            temp.renameTo(target)
            onProgress(1f, target.length(), target.length())
            return@withContext target
        }
    }

    /** Starts the system installer for a downloaded apk. */
    fun install(context: Context, file: File): Boolean {
        if (!file.exists()) return false
        if (!canInstall(context)) {
            openInstallPermission(context)
            return false
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
