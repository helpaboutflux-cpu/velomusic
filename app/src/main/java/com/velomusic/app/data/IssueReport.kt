package com.velomusic.app.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The reports a listener makes about a song that will not play right, or lyrics that are out
 * of step (v2.7.0).
 *
 * They are kept on this device, one JSON line each, never sent anywhere by themselves: the
 * app has no report server, and quietly mailing a listener's history somewhere would be a
 * decision that is not ours to make. The report is what makes the problem fixable - a copy
 * of it can be pasted into a message, and the list in 설정 > 데이터 관리 shows what was kept.
 */
data class IssueReport(
    val at: Long,
    val kind: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val source: String,
    val note: String,
    val appVersion: String
) {
    val kindLabel: String get() = if (kind == "sync") "가사 싱크" else "이상한 곡"

    fun toJson(): JSONObject = JSONObject().apply {
        put("at", at)
        put("kind", kind)
        put("trackId", trackId)
        put("title", title)
        put("artist", artist)
        if (!album.isNullOrBlank()) put("album", album)
        put("source", source)
        put("note", note)
        put("version", appVersion)
    }

    /** The report as the listener would paste it. */
    fun text(): String = buildString {
        appendLine("[VeloMusic 이상 신고 · $kindLabel]")
        appendLine("곡: $title")
        appendLine("아티스트: $artist")
        if (!album.isNullOrBlank()) appendLine("앨범: $album")
        if (trackId.isNotBlank()) appendLine("영상 ID: $trackId")
        if (source.isNotBlank()) appendLine("가사 출처: $source")
        appendLine("시각: " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(Date(at)))
        appendLine("앱 버전: v$appVersion")
        if (note.isNotBlank()) appendLine("메모: $note")
    }

    companion object {
        fun fromJson(o: JSONObject): IssueReport = IssueReport(
            at = o.optLong("at"),
            kind = o.optString("kind", "song"),
            trackId = o.optString("trackId"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            album = o.optString("album").takeIf { it.isNotBlank() },
            source = o.optString("source"),
            note = o.optString("note"),
            appVersion = o.optString("version")
        )
    }
}

object IssueReports {

    private fun file(context: Context) = File(context.filesDir, "reports.jsonl")

    /** Adds a report and returns the row that was written. */
    fun add(
        context: Context,
        track: Track,
        kind: String,
        note: String = "",
        lyricSource: String = "",
        version: String = com.velomusic.app.net.UpdateChecker.currentVersion()
    ): IssueReport {
        val report = IssueReport(
            at = System.currentTimeMillis(),
            kind = if (kind == "sync") "sync" else "song",
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            source = lyricSource,
            note = note.trim(),
            appVersion = version
        )
        runCatching {
            file(context).appendText(report.toJson().toString() + "\n")
        }
        return report
    }

    /** The newest reports, newest first. */
    fun recent(context: Context, limit: Int = 30): List<IssueReport> {
        val rows = runCatching {
            file(context).readLines()
                .mapNotNull { line -> runCatching { JSONObject(line) }.getOrNull()?.let(IssueReport::fromJson) }
        }.getOrDefault(emptyList())
        return rows.sortedByDescending { it.at }.take(limit)
    }

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }

    /** Puts a report's text on the clipboard, where the listener can paste it. */
    fun copy(context: Context, report: IssueReport) {
        runCatching {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText("VeloMusic 신고", report.text()))
        }
    }
}
