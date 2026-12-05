package com.velomusic.app.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream

/**
 * Writes a finished file into the phone's own Downloads folder, under
 * `Download/VeloMusic/`. From Android 10 the file is created through MediaStore, so no
 * storage permission is involved and the file survives the app being uninstalled; on
 * older versions it goes straight into the public Downloads directory.
 */
object MediaDownloads {

    const val RELATIVE_DIR = "Download/VeloMusic"
    private const val FOLDER = "VeloMusic"

    data class Target(val uri: Uri?, val file: File?, val displayName: String) {
        val path: String get() = "$RELATIVE_DIR/$displayName"
    }

    fun create(context: Context, displayName: String, mime: String): Target {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, RELATIVE_DIR)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("다운로드 폴더를 열지 못했습니다")
            return Target(uri, null, displayName)
        }
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
        if (!dir.exists()) dir.mkdirs()
        val file = uniqueFile(dir, displayName)
        return Target(null, file, file.name)
    }

    private fun uniqueFile(dir: File, name: String): File {
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var candidate = File(dir, name)
        var index = 2
        while (candidate.exists()) {
            val next = if (ext.isEmpty()) "$base ($index)" else "$base ($index).$ext"
            candidate = File(dir, next)
            index++
        }
        return candidate
    }

    fun open(context: Context, target: Target): OutputStream {
        val file = target.file
        if (file != null) return file.outputStream()
        val uri = target.uri ?: throw IllegalStateException("저장 위치가 없습니다")
        return context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("파일에 쓸 수 없습니다")
    }

    fun finish(context: Context, target: Target) {
        if (target.file != null) {
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(target.file.absolutePath),
                    null,
                    null
                )
            }
            return
        }
        val uri = target.uri ?: return
        val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        runCatching { context.contentResolver.update(uri, values, null, null) }
    }

    fun abort(context: Context, target: Target) {
        if (target.file != null) {
            runCatching { target.file.delete() }
            return
        }
        val uri = target.uri ?: return
        runCatching { context.contentResolver.delete(uri, null, null) }
    }
}
