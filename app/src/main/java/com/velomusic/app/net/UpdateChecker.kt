package com.velomusic.app.net

import android.content.Context
import com.velomusic.app.BuildConfig
import org.json.JSONObject
import java.util.Locale

data class UpdateInfo(
    val versionName: String,
    val tag: String,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val publishedAt: String
)

/**
 * Looks for a newer build in the app's own GitHub releases. The repository is public, so
 * this needs no token and no sign-in: one GET of the latest release JSON, then the `.apk`
 * asset is handed to [com.velomusic.app.util.UpdateInstaller].
 */
object UpdateChecker {

    const val REPO = "helpaboutflux-cpu/velomusic"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    private const val UA = "VeloMusic/" + BuildConfig.VERSION_NAME

    fun currentVersion(): String = BuildConfig.VERSION_NAME

    /**
     * Compares dotted versions as numbers, so 1.1.10 is newer than 1.1.9 (a string compare
     * would say the opposite). Missing parts count as zero and any suffix is ignored.
     */
    fun isNewer(remote: String, current: String): Boolean {
        val a = numbers(remote)
        val b = numbers(current)
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun numbers(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V")
            .split('.', '-', '+')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    fun parseRelease(json: String): UpdateInfo? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (root.optBoolean("draft") || root.optBoolean("prerelease")) return null
        val tag = root.optString("tag_name").takeIf { it.isNotBlank() } ?: return null
        val name = root.optString("name").ifBlank { tag }
        val version = tag.removePrefix("v").removePrefix("V")
        val assets = root.optJSONArray("assets")
        var url: String? = null
        var size = 0L
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val assetName = asset.optString("name")
                if (!assetName.endsWith(".apk", ignoreCase = true)) continue
                url = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                size = asset.optLong("size")
                if (assetName.contains("VeloMusic", ignoreCase = true)) break
            }
        }
        val apk = url ?: return null
        return UpdateInfo(
            versionName = version,
            tag = tag,
            notes = root.optString("body").orEmpty().trim(),
            apkUrl = apk,
            sizeBytes = size,
            publishedAt = root.optString("published_at")
        )
    }

    suspend fun latest(): Result<UpdateInfo?> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            Http.get(
                LATEST,
                mapOf(
                    "Accept" to "application/vnd.github+json",
                    "User-Agent" to UA
                )
            ).use { resp ->
                if (resp.code == 404) return@runCatching null
                if (!resp.isSuccessful) {
                    throw IllegalStateException("업데이트 서버 응답 ${resp.code}")
                }
                parseRelease(resp.body?.string().orEmpty())
            }
        }
    }

    /** Human-readable size for the download card. */
    fun sizeLabel(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1fMB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%dKB", bytes / 1024)
    }
}

/** Convenience for the settings row: "지금 1.1.1". */
fun versionLine(context: Context): String = "지금 ${UpdateChecker.currentVersion()}"
