package dev.lelonio.square.velo.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

/**
 * `runCatching` for work inside a coroutine (v2.15.2).
 *
 * A `withTimeout` that runs out is a failure of that one attempt, and callers already treat
 * it as one (the next source is asked instead). A cancellation of the coroutine itself is
 * not a failure: when the search words changed or a newer search began, the old search job
 * was cancelled, the plain `runCatching` caught that `CancellationException` too and the
 * error state was drawn with the obfuscated job name ("w0 was cancelled") and a 다시 시도
 * button. Cancellation is rethrown unchanged so a cancelled job simply ends.
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: TimeoutCancellationException) {
        Result.failure(e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

/** A `catch` (or `onFailure`) that lets coroutine cancellation through: rethrow it. */
fun Throwable.rethrowIfCancellation() {
    if (this is CancellationException && this !is TimeoutCancellationException) throw this
}
