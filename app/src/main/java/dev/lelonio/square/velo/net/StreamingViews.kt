package dev.lelonio.square.velo.net

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * How many times the official video of a song has been played on YouTube.
 *
 * The number belongs to the video, not to this app: it is the same count a listener sees on
 * the song's page in YouTube Music, kept beside the app's own play count in the song's
 * information. It is asked once per song per session and then remembered, so opening the
 * information twice costs one request.
 */
object StreamingViews {

    private val cache = ConcurrentHashMap<String, Long>()

    suspend fun of(videoId: String): Long {
        val id = videoId.trim()
        if (id.isEmpty() || id.startsWith("local:")) return 0L
        cache[id]?.let { return it }
        val count = runCatching { InnerTube.viewCount(id) }.getOrDefault(0L)
        if (count > 0) cache[id] = count
        return count
    }

    /** Remembers a count a player answer already carried. */
    fun remember(videoId: String, count: Long) {
        if (videoId.isNotBlank() && count > 0) cache[videoId] = count
    }

    /**
     * The Korean way of reading a big number: 억 above a hundred million, 만 above ten
     * thousand, plain digits under that. Pure, so the test can hold the edges still.
     */
    fun format(count: Long): String = when {
        count <= 0 -> ""
        count >= 100_000_000 -> {
            val eok = count / 100_000_000.0
            if (eok >= 10) String.format(Locale.KOREA, "%.0f억회", eok)
            else String.format(Locale.KOREA, "%.1f억회", eok)
        }
        count >= 10_000 -> {
            val man = count / 10_000.0
            if (man >= 100) String.format(Locale.KOREA, "%,.0f만회", man)
            else String.format(Locale.KOREA, "%.1f만회", man)
        }
        else -> String.format(Locale.KOREA, "%,d회", count)
    }
}
