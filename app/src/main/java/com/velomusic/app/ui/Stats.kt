package com.velomusic.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.ListeningStats
import com.velomusic.app.data.MonthDigest
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.StatsMemo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The statistics of a listening history, ready to draw.
 *
 * An answer already computed for this exact history comes back straight away - it is the
 * common case, because four screens read the same numbers. A history that really changed is
 * summed on [Dispatchers.Default], and the screen keeps the previous answer for the moment
 * that takes, so a tick of the play counter never walks 925 listens on the main thread while
 * the listener is looking at the page (the report of v2.13.0: the 나 tab standing still).
 */
@Composable
fun rememberStats(events: List<PlayEvent>): ListeningStats {
    StatsMemo.peek(events)?.let { return it }
    var value by remember(events) { mutableStateOf(StatsMemo.last()) }
    LaunchedEffect(events) {
        value = withContext(Dispatchers.Default) { StatsMemo.of(events) }
    }
    return value
}

/** The month's digest, computed off the main thread and reused while it is current. */
@Composable
fun rememberMonth(library: LibraryState): MonthDigest {
    StatsMemo.peekMonth(library)?.let { return it }
    var value by remember(library) { mutableStateOf(StatsMemo.lastMonth(library)) }
    LaunchedEffect(library) {
        value = withContext(Dispatchers.Default) { StatsMemo.monthOf(library) }
    }
    return value
}
