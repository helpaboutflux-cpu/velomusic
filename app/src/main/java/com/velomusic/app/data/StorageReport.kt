package com.velomusic.app.data

import android.content.Context
import coil.imageLoader
import java.io.File

/**
 * What the app keeps on this device, and how to clear each kind (v2.7.0).
 *
 * Four stores, each with its own size and its own key: the audio kept for instant replay,
 * the images Coil has decoded and written to disk, the covers this app drew for playlists,
 * and the songs saved offline. The numbers are read from the files themselves, so the page
 * never claims space the app does not use.
 */
data class StorageItem(
    val id: String,
    val title: String,
    val detail: String,
    val bytes: Long,
    /** False for the download shelf, which is emptied by the library's own key. */
    val clearable: Boolean = true
)

object StorageReport {

    fun items(context: Context, library: LibraryState): List<StorageItem> {
        val playback = runCatching { com.velomusic.app.player.PlaybackCache.sizeBytes(context) }.getOrDefault(0L)
        val images = runCatching { context.imageLoader.diskCache?.size ?: 0L }.getOrDefault(0L)
        val covers = runCatching {
            File(context.filesDir, "covers").walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
        val downloads = library.downloads.sumOf { record ->
            runCatching { File(record.path).takeIf { it.exists() }?.length() ?: 0L }.getOrDefault(0L)
        }
        return listOf(
            StorageItem(
                id = "playback",
                title = "재생 캐시",
                detail = "들었던 곡의 소리를 저장해 다음 재생을 바로 시작합니다",
                bytes = playback
            ),
            StorageItem(
                id = "images",
                title = "이미지 캐시",
                detail = "앨범 커버·아티스트 사진을 저장해 다시 불러오지 않습니다",
                bytes = images
            ),
            StorageItem(
                id = "covers",
                title = "플레이리스트 커버",
                detail = "직접 만든 재생목록의 커버 그림",
                bytes = covers
            ),
            StorageItem(
                id = "downloads",
                title = "오프라인 저장",
                detail = "내려받은 MP3·MP4 파일 (${library.downloads.size}곡)",
                bytes = downloads,
                // The files belong to the library's download shelf; its own 삭제 key owns them.
                clearable = false
            )
        )
    }

    fun total(items: List<StorageItem>): Long = items.sumOf { it.bytes }

    /** Clears one store. The downloads are the library's, so this says so and changes nothing. */
    fun clear(context: Context, id: String): String = when (id) {
        "playback" -> {
            runCatching { com.velomusic.app.player.PlaybackCache.clear(context) }
            "재생 캐시를 비웠습니다"
        }
        "images" -> {
            runCatching {
                val loader = context.imageLoader
                loader.diskCache?.clear()
                loader.memoryCache?.clear()
            }
            "이미지 캐시를 비웠습니다"
        }
        "covers" -> {
            runCatching {
                File(context.filesDir, "covers").listFiles()?.forEach { it.delete() }
            }
            "플레이리스트 커버를 비웠습니다"
        }
        else -> "오프라인 저장은 보관함에서 곡별로 지울 수 있습니다"
    }

    /** "128.4 MB", "12 KB", "0 B". */
    fun sizeLabel(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(java.util.Locale.KOREA, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(java.util.Locale.KOREA, "%.1f MB", mb)
        return String.format(java.util.Locale.KOREA, "%.2f GB", mb / 1024.0)
    }
}
