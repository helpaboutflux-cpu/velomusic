package dev.lelonio.square.velo.util

import java.util.Locale

fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return ""
    return formatTime(seconds * 1000)
}

fun formatCount(value: Long): String = when {
    value < 0 -> ""
    value >= 100_000_000 -> String.format(Locale.US, "%.1f억", value / 100_000_000.0)
    value >= 10_000 -> {
        val man = value / 10_000.0
        if (man >= 100) String.format(Locale.US, "%,.0f만", man) else String.format(Locale.US, "%.1f만", man)
    }
    value >= 1_000 -> String.format(Locale.US, "%,d", value)
    else -> value.toString()
}

fun safeFileName(input: String): String {
    val cleaned = input.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
    return cleaned.take(80).ifEmpty { "velomusic" }
}

fun greeting(hour: Int): String = when (hour) {
    in 5..10 -> "좋은 아침이에요"
    in 11..13 -> "점심 시간이에요"
    in 14..17 -> "좋은 오후예요"
    in 18..21 -> "좋은 저녁이에요"
    else -> "늦은 밤이에요"
}
