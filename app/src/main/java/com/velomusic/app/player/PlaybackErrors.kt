package com.velomusic.app.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource

/**
 * VeloMusic Lite v1.1.7 — how a failed stream is read and recovered (Mochy Music pipeline).
 *
 * The player used to try a failed song once and then move on, treating every failure the same.
 * Two failures read a song's stream differently and are answered differently:
 *
 *  - **HTTP 416 (Range Not Satisfiable)**: the player asked for a byte range past what the file
 *    (or a stale/truncated cache entry) holds. The answer is to drop the song's cached bytes
 *    and its worked-out url, and resolve it again - retrying the same url only gets 416 again.
 *  - **HTTP 403 / 410 (expired url)**: the signed googlevideo url aged out or is bound to
 *    another client. The url cache and the player answer are dropped so a fresh one is asked
 *    for; the client that issued it is already demoted by [StreamResolver].
 *
 * Either way the same song is tried at most [MAX_RETRY_PER_SONG] times, one second apart
 * ([RETRY_DELAY_MS]). A failure that is not one of these (a network drop, an unsupported
 * format) keeps the single retry the recovery already had.
 */
object PlaybackErrors {

    /** How many times one song is retried after a failed stream open. */
    const val MAX_RETRY_PER_SONG = 3

    /** The pause before a retry. */
    const val RETRY_DELAY_MS = 1000L

    const val HTTP_RANGE_NOT_SATISFIABLE = 416
    const val HTTP_FORBIDDEN = 403
    const val HTTP_GONE = 410

    /**
     * v1.1.10: how many ERROR_CODE_IO_UNSPECIFIED failures on the same videoId before the
     * player stops retrying that id and asks for another upload of the same song.
     *
     * The listener's report was a stream that buffered, failed with IO_UNSPECIFIED, was
     * retried on the same broken id and was finally skipped. One more try with a fresh url
     * is worth it (the url may have expired); a second failure on the same id means the id
     * itself is not serving this phone, so another candidate is the answer.
     */
    const val ALTERNATE_AFTER = 2

    fun isIoUnspecified(errorCodeName: String): Boolean =
        errorCodeName.contains("IO_UNSPECIFIED", ignoreCase = true)

    /** True when one videoId has failed IO_UNSPECIFIED often enough to switch uploads. */
    fun shouldSwitchVideo(errorCodeName: String, failuresOnSameId: Int): Boolean =
        isIoUnspecified(errorCodeName) && failuresOnSameId >= ALTERNATE_AFTER

    enum class Kind { RANGE_NOT_SATISFIABLE, EXPIRED_URL, NETWORK, OTHER }

    fun classify(responseCode: Int): Kind = when (responseCode) {
        HTTP_RANGE_NOT_SATISFIABLE -> Kind.RANGE_NOT_SATISFIABLE
        HTTP_FORBIDDEN, HTTP_GONE -> Kind.EXPIRED_URL
        else -> Kind.OTHER
    }

    /** Reads the HTTP response code out of a PlaybackException's cause chain. */
    @OptIn(UnstableApi::class)
    fun classify(error: Throwable): Kind {
        var t: Throwable? = error
        var depth = 0
        while (t != null && depth < 8) {
            if (t is HttpDataSource.InvalidResponseCodeException) return classify(t.responseCode)
            val message = t.message?.lowercase().orEmpty()
            if (message.contains("416") || message.contains("range not satisfiable")) {
                return Kind.RANGE_NOT_SATISFIABLE
            }
            if (message.contains("403") || message.contains("410") ||
                message.contains("forbidden") || message.contains("gone")
            ) {
                return Kind.EXPIRED_URL
            }
            t = t.cause
            depth++
        }
        return Kind.OTHER
    }

    /** Whether [kind] is a stream failure that deserves its own retry with a cache clear. */
    fun retryable(kind: Kind): Boolean = kind == Kind.RANGE_NOT_SATISFIABLE || kind == Kind.EXPIRED_URL

    /** True while attempts used so far are fewer than [MAX_RETRY_PER_SONG]. */
    fun shouldRetry(attempts: Int): Boolean = attempts < MAX_RETRY_PER_SONG

    fun nextAttempt(attempts: Int): Int = attempts + 1

    /** 416 comes from bytes that do not match the file: the song's cached bytes must go. */
    fun clearsCache(kind: Kind): Boolean = kind == Kind.RANGE_NOT_SATISFIABLE

    /** 416 and 403/410 both need a fresh url / player answer before the retry. */
    fun forcesNewUrl(kind: Kind): Boolean = retryable(kind)
}
