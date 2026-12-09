package com.velomusic.app.player

/**
 * Whether a song may be started right now (v2.9.3).
 *
 * Android 12 forbids an app in the background from starting a foreground service, and the
 * playback service becomes one as soon as a song plays. A key that arrives from a widget or
 * from the account's other device used to start that service from the background, which
 * closed the app with `ForegroundServiceStartNotAllowedException` - the crash the listener
 * reported as "백그라운드 재생이 계속 끊겨" / "앱이 꺼져".
 *
 * The rule is small on purpose: a service that is already alive may always be told to play
 * (binding to a running service is not a start), and a start with a screen on the glass is
 * always allowed. Anything else waits for the next launch, where it is carried out at once.
 */
object StartGate {

    const val DEFERRED_NOTICE = "백그라운드에서는 재생을 새로 시작할 수 없어요. 앱을 열면 바로 이어서 재생합니다"

    /** True when the playback may be started now. */
    fun mayStart(foreground: Boolean, serviceAlive: Boolean): Boolean = foreground || serviceAlive

    /** The line the diagnostics log keeps when a start was held back. */
    fun deferredLine(title: String, from: String): String =
        "보류 · $from · ${title.take(26)} · 앱이 열리면 시작"
}
