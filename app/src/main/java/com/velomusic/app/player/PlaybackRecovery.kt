package com.velomusic.app.player

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource

/**
 * v2.15.10 (Mochy Music pipeline): cache integrity and error recovery rules.
 *
 * Pure functions so the recovery branches and the cache checks are unit-tested without a
 * phone or a network ([com.velomusic.app.V21510Test]).
 */
object CacheIntegrity {

    /**
     * A cache entry is whole only when its content length is known and the cached bytes cover
     * it. A cached span smaller than the length is truncated (an interrupted write) and is
     * dropped instead of being played as a short, broken stream.
     */
    fun holdsWhole(cachedBytes: Long, contentLength: Long): Boolean =
        contentLength > 0L && cachedBytes >= contentLength

    /** A cache entry that has some bytes but fewer than the song's content length. */
    fun isTruncated(cachedBytes: Long, contentLength: Long): Boolean =
        cachedBytes > 0L && contentLength > 0L && cachedBytes < contentLength

    /**
     * Whether bytes already in the cache under this key were written for another format:
     * a different `itag` (another codec/bitrate) or a different content length. Those bytes
     * must be dropped before the new stream is appended, or two formats end up in one cache
     * entry and the decoder hears garbage.
     */
    fun formatChanged(previousItag: Int?, previousLength: Long, itag: Int, contentLength: Long): Boolean {
        if (previousItag == null) return false
        if (previousItag != itag) return true
        return previousLength > 0L && contentLength > 0L && previousLength != contentLength
    }
}

object PlaybackRecovery {

    /** How many times one song may be retried before the session moves on. */
    const val MAX_RETRY_PER_SONG = 3

    /** The pause before a song is retried with a fresh url. */
    const val RETRY_DELAY_MS = 1000L

    /**
     * v2.15.12: how many ERROR_CODE_IO_UNSPECIFIED failures on the same videoId before the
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

    enum class Kind {
        /** 416 Range Not Satisfiable: the position is past the stream's end. */
        RANGE_NOT_SATISFIABLE,
        /** 403 / 410: the googlevideo url expired or was refused. */
        EXPIRED_URL,
        /** A network or unspecified IO failure that a fresh url may cure. */
        RETRYABLE_NETWORK,
        /** Anything else (decoder, container, local file...). */
        FATAL
    }

    /** The HTTP status an error carries anywhere in its cause chain, if it came from HTTP. */
    fun httpStatusOf(error: Throwable?): Int? {
        var here: Throwable? = error
        var depth = 0
        while (here != null && depth < 8) {
            if (here is HttpDataSource.InvalidResponseCodeException) return here.responseCode
            here = here.cause
            depth++
        }
        return null
    }

    fun classify(errorCode: Int, httpStatus: Int?): Kind = when (httpStatus) {
        416 -> Kind.RANGE_NOT_SATISFIABLE
        403, 410 -> Kind.EXPIRED_URL
        else -> when (errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> Kind.RETRYABLE_NETWORK
            else -> Kind.FATAL
        }
    }

    fun shouldRetry(retriesForSong: Int, max: Int = MAX_RETRY_PER_SONG): Boolean = retriesForSong < max

    /** Whether this failure is answered by clearing caches and resolving a fresh url first. */
    fun wantsFreshUrl(kind: Kind): Boolean =
        kind == Kind.RANGE_NOT_SATISFIABLE || kind == Kind.EXPIRED_URL
}
