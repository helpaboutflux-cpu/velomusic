package com.velomusic.app

import android.content.Context
import java.io.File

/**
 * Where a launch had got to when the process stopped (v2.14.7).
 *
 * The listener's report is "가끔 처음 열 때 튕겨, 두 번 하면 되긴 해" - a start-up crash that
 * leaves no trace once the screen is gone: the stack trace in `last_crash.txt` says what
 * threw, but nothing says which step of the launch was running, and a crash inside the first
 * composition leaves no screen to read either. This keeps the last step reached on disk, a
 * few small writes per launch, and the crash handler copies it into the crash file, so the
 * next report names the step instead of "it closed sometimes".
 *
 * It is also how a launch that died before its first frame is recognised on the next one: the
 * page cache and the saved session are what that launch was reading when it stopped, so they
 * are laid aside once instead of being restored into the same failure. A launch that reached
 * its first screen is never treated this way - a later stop is not a start-up failure.
 */
object LaunchTrace {

    /** The file the current launch keeps its last step in. */
    const val FILE = "launch_trace.txt"

    /** The file the crash handler writes, as it has since v2.7.0. */
    const val CRASH_FILE = "last_crash.txt"

    /** A trace and a crash older than this are not the same launch any more. */
    private const val RECENT_MS = 10L * 60 * 1000

    /** The last step this launch reached. */
    @Volatile var stage: String = "없음"
        private set

    /** When this launch began (wall clock, for the file). */
    @Volatile var beganAt: Long = 0L
        private set

    /** Whether a frame has been composed and shown. */
    @Volatile var firstFrame: Boolean = false
        private set

    @Volatile private var file: File? = null

    /**
     * Starts the trace of this launch and answers what the previous launch left behind.
     *
     * The previous text is read before anything is written, so it is the last launch's own
     * record rather than this one's first line.
     */
    fun begin(context: Context): String? {
        val f = File(context.applicationContext.filesDir, FILE)
        file = f
        val previous = runCatching { if (f.exists()) f.readText() else null }.getOrNull()
        beganAt = System.currentTimeMillis()
        firstFrame = false
        mark("앱 생성")
        return previous
    }

    /** Records [name] as the step that is running now. */
    fun mark(name: String) {
        stage = name
        val f = file ?: return
        val text = buildString {
            appendLine("단계: $name")
            appendLine("시작: $beganAt")
            appendLine("시각: " + System.currentTimeMillis())
        }
        runCatching {
            // Written beside and renamed over: the start-up thread and a test can reach this
            // at the same moment, and a reader must never catch half a record (or none).
            val tmp = File(f.parentFile, f.name + "." + System.nanoTime() + ".tmp")
            runCatching {
                tmp.writeText(text)
                if (!tmp.renameTo(f)) {
                    f.writeText(text)
                }
            }
            runCatching { tmp.delete() }
        }
    }

    /** The first screen is on the glass; a later stop is not a start-up failure. */
    fun firstFrameReached() {
        if (firstFrame) return
        firstFrame = true
        mark("첫 화면")
    }

    /**
     * True when the previous launch stopped before its first frame and left a crash behind.
     *
     * [previous] is what [begin] answered. A launch with no trace (an older build), one that
     * reached its first screen, one whose crash file is older than the launch itself, or one
     * that ended long ago is left alone: only the start-up failure this build can recover
     * from is caught here.
     */
    fun stoppedBeforeFirstFrame(context: Context, previous: String?, now: Long = System.currentTimeMillis()): Boolean {
        if (previous.isNullOrBlank()) return false
        val started = previous.lineSequence()
            .firstOrNull { it.startsWith("시작: ") }
            ?.removePrefix("시작: ")?.trim()?.toLongOrNull()
            ?: return false
        if (now - started > RECENT_MS) return false
        if (previous.lineSequence().any { it.startsWith("단계: 첫 화면") }) return false
        val crash = File(context.applicationContext.filesDir, CRASH_FILE)
        if (!crash.exists()) return false
        // The crash is this launch's own: written after it began.
        return crash.lastModified() >= started - 5_000L
    }

    /** What the crash file should say about the launch, beside the stack trace. */
    fun describe(): String = "마지막 단계: $stage" +
        (if (firstFrame) " (첫 화면 뒤)" else " (첫 화면 전)")

    fun resetForTest() {
        stage = "없음"
        beganAt = 0L
        firstFrame = false
        file = null
    }
}
