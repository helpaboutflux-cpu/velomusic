package com.velomusic.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.LibraryStore

/**
 * The library, collected only while this page is the one in front.
 *
 * Since v2.14.2 a tab that has been opened is never thrown away, which is what keeps its
 * scroll, its shelf and its pictures - and also means every open tab is still listening to
 * the library. The library changes while a song plays (the listen count, the recent list),
 * so five pages were redrawing themselves for a number none of them was showing. v2.14.5
 * made that write three times rarer (thirty seconds instead of ten); this closes the rest of
 * it: a page behind another one holds its last value and is not subscribed at all.
 *
 * Coming back to the front re-subscribes, and a StateFlow hands its current value over at
 * that moment, so the first frame of the returning page is the latest state, not a stale
 * one. Anything the listener does in a hidden tab is impossible by construction - it cannot
 * be touched - so nothing it changes has to be tracked while it is away.
 */
@Composable
fun rememberLibraryWhileActive(active: Boolean = LocalTabActive.current): LibraryState {
    val context = LocalContext.current
    val store = remember(context) { LibraryStore.get(context) }
    var library by remember(store) { mutableStateOf(store.state.value) }
    LaunchedEffect(store, active) {
        if (!active) return@LaunchedEffect
        // The flow replays its current value on collect, so the page resumes up to date.
        store.state.collect { library = it }
    }
    return library
}
