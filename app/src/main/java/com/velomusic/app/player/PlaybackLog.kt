package com.velomusic.app.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The last few things the player did, kept in memory (v2.9.2).
 *
 * "노래가 두 곡 나오면 끊긴다"는 제보는 그 순간의 상태를 봐야 고칠 수 있는 종류입니다:
 * 곡이 끝나서 다음 곡으로 넘어간 것인지, 스트림이 오류를 냈는지, 리필이 빈손으로 돌아온
 * 것인지, 아니면 플레이어가 조용히 IDLE로 남은 것인지가 겉으로는 모두 "멈췄다"로 보입니다.
 *
 * So every transition, error, retry, skip, refill and stall writes one line here, and the
 * settings screen offers the whole list for the clipboard. Thirty lines is enough for the two
 * songs before the stop and cheap enough to keep on a phone; nothing is written to disk and
 * nothing leaves the device by itself.
 */
object PlaybackLog {

    /** How many lines are kept. The listener's own report needs the songs before the stop. */
    const val MAX_LINES = 30

    private val lines = ArrayDeque<String>(MAX_LINES + 1)
    private val lock = Any()
    private val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.KOREA)

    /** Bumped on every line so a screen showing the log redraws itself. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun note(tag: String, message: String) {
        val line = runCatching { fmt.format(java.util.Date()) }.getOrDefault("--:--:--") +
            " " + tag + " · " + message.replace('\n', ' ')
        synchronized(lock) {
            if (lines.size >= MAX_LINES) lines.removeFirst()
            lines.addLast(line.take(180))
        }
        runCatching { _version.value = _version.value + 1 }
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
        appendLine("최근 ${snapshot().size}건")
        snapshot().forEach { appendLine(it) }
    }.trimEnd()

    fun clear() {
        synchronized(lock) { lines.clear() }
        runCatching { _version.value = _version.value + 1 }
    }

    /** A test starts with an empty log. */
    fun resetForTest() = clear()
}
