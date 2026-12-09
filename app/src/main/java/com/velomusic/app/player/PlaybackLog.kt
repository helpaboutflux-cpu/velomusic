package com.velomusic.app.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * The last few things the player did, kept in memory and on disk (v2.9.2, file since v2.9.3).
 *
 * "노래가 두 곡 나오면 끊긴다"는 제보는 그 순간의 상태를 봐야 고칠 수 있는 종류입니다:
 * 곡이 끝나서 다음 곡으로 넘어간 것인지, 스트림이 오류를 냈는지, 리필이 빈손으로 돌아온
 * 것인지, 아니면 플레이어가 조용히 IDLE로 남은 것인지가 겉으로는 모두 "멈췄다"로 보입니다.
 *
 * A log that only lived in memory was gone exactly when it was needed: the app closed, and
 * with it the lines that said why. Every line is now also appended to `playback_log.txt`,
 * and the first read after a launch puts the previous run's last lines back at the top, so
 * 설정 > 재생 진단 로그 shows what happened before the app went away. The file is this
 * app's own storage, it is trimmed to [MAX_FILE_LINES], and nothing leaves the device by
 * itself.
 */
object PlaybackLog {

    /** How many lines are kept in memory. The listener's own report needs the songs before the stop. */
    const val MAX_LINES = 40

    /** How many lines the file keeps: several launches of history, still a few kilobytes. */
    const val MAX_FILE_LINES = 240

    /** How many lines of the previous run are put back into memory at a launch. */
    const val RESTORED_LINES = 14

    const val FILE_NAME = "playback_log.txt"

    private val lines = ArrayDeque<String>(MAX_LINES + 1)
    private val lock = Any()
    private val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.KOREA)
    private val day = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.KOREA)

    @Volatile private var file: File? = null

    /** Bumped on every line so a screen showing the log redraws itself. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    /**
     * Points the log at its file and reads back the tail of the previous run.
     *
     * Called once from [com.velomusic.app.VeloApp], before anything can write a line. A
     * second call does nothing; a file that cannot be read is simply not restored.
     */
    fun attach(context: Context) {
        if (file != null) return
        val target = File(context.applicationContext.filesDir, FILE_NAME)
        file = target
        runCatching {
            if (!target.exists()) return@runCatching
            val previous = target.readLines()
                .filter { it.isNotBlank() }
                .takeLast(RESTORED_LINES)
            if (previous.isEmpty()) return@runCatching
            synchronized(lock) {
                lines.addLast("— 이전 실행 (" + previous.first().take(11) + " ~) —")
                previous.forEach { line ->
                    if (lines.size >= MAX_LINES) lines.removeFirst()
                    lines.addLast(line)
                }
                lines.addLast("— 앱 다시 시작 —")
            }
            _version.value = _version.value + 1
        }
    }

    fun note(tag: String, message: String) {
        val clean = message.replace('\n', ' ')
        val line = runCatching { fmt.format(java.util.Date()) }.getOrDefault("--:--:--") +
            " " + tag + " · " + clean.take(180)
        synchronized(lock) {
            if (lines.size >= MAX_LINES) lines.removeFirst()
            lines.addLast(line)
        }
        append(line)
        runCatching { _version.value = _version.value + 1 }
    }

    /** Appends one line to the file; the file is trimmed only when it has grown past its cap. */
    private fun append(line: String) {
        val target = file ?: return
        runCatching {
            val stamped = runCatching { day.format(java.util.Date()) }.getOrDefault("--") + " " + line
            target.appendText(stamped + "\n")
            // An append is one small write; the whole file is rewritten only when it has
            // outgrown its own limit, so a log line never becomes a stall.
            if (target.length() > MAX_FILE_LINES * 140L) {
                val kept = target.readLines().filter { it.isNotBlank() }.takeLast(MAX_FILE_LINES)
                val tmp = File(target.parentFile, FILE_NAME + ".tmp")
                tmp.writeText(kept.joinToString("\n") + "\n")
                if (target.exists()) target.delete()
                tmp.renameTo(target)
            }
        }
    }

    /** The lines as they are, oldest first. */
    fun snapshot(): List<String> = synchronized(lock) { lines.toList() }

    /**
     * Everything the log holds, with the header a report needs: the build it came from and
     * how the listener's setting (나눠 불러오기 / 한 번에) was chosen.
     */
    fun text(version: String, startup: String = ""): String = buildString {
        appendLine("[VeloMusic 재생 진단 · v$version]")
        if (startup.isNotBlank()) appendLine("시작 로딩: $startup")
        val lines = snapshot()
        appendLine("최근 ${lines.size}건 · 파일 ${FILE_NAME}")
        lines.forEach { appendLine(it) }
    }.trimEnd()

    fun clear() {
        synchronized(lock) { lines.clear() }
        runCatching { file?.delete() }
        runCatching { _version.value = _version.value + 1 }
    }

    /** A test starts with an empty log. */
    fun resetForTest() = clear()

    /** A test starts over as a new process would, keeping the file it wrote. */
    fun resetMemoryForTest() {
        file = null
        synchronized(lock) { lines.clear() }
        runCatching { _version.value = _version.value + 1 }
    }
}
