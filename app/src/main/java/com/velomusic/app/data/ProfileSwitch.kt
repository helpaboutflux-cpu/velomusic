package com.velomusic.app.data

import android.content.Context
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Everything that changes hands when the listener switches profile (v2.15.0).
 *
 * A profile is a whole listener, so switching is not a name on a card: the library in hand
 * becomes that profile's file, the bans and the cached home its own, the LK account its own,
 * and the player stops, because the song and the queue that were playing belong to the
 * profile that was listening. The order matters - the listen that is open is closed into the
 * old library before the file changes, and the account is swapped before anything syncs -
 * so it lives here instead of in each screen that can switch.
 *
 * The work runs on the IO lane; [onReady] runs once the new library has been read, so the
 * caller can rebuild the page it is showing from that profile's data.
 */
object ProfileSwitch {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** True when [id] is already the profile that is listening. */
    fun isActive(context: Context, id: String): Boolean =
        Profiles.normalize(id) == ProfileStore.get(context).activeId.value

    fun switchTo(context: Context, id: String, onReady: (() -> Unit)? = null) {
        val app = context.applicationContext
        val target = Profiles.normalize(id)
        val store = ProfileStore.get(app)
        if (store.activeId.value == target) {
            onReady?.let { done -> scope.launch { withContext(Dispatchers.Main) { done() } } }
            return
        }
        scope.launch {
            val library = LibraryStore.get(app)
            // The listen that was open ends in the library it belongs to.
            runCatching { library.endListen() }
            // The queue and the song belong to the profile that was listening: the player
            // stops rather than carrying one profile's music into another's history.
            runCatching { PlaybackManager.stopForProfileSwitch(app) }
            store.setActive(target)
            runCatching { library.useProfile(target, wait = true) }
            runCatching { BlockStore.get(app).useProfile(target) }
            runCatching { ImpressionStore.useProfile(target) }
            runCatching { HomeCache.useProfile(target) }
            runCatching { DiaryStore.get(app).useProfile(target) }
            HomeSession.forget()
            // Everything the process was holding in memory for the profile that left - the
            // taste, the sharper recommendation signals, the session's flow, the statistics
            // memo and the last session read - is dropped before the new profile's data is
            // read, so not one value can stand in for a moment (v2.15.1).
            runCatching { TasteCenter.reset() }
            runCatching { StatsMemo.reset() }
            runCatching { LyricsSync.clear() }
            SessionStore.forgetCache()
            runCatching { LkAuth.useProfile(target) }
            // v2.15.35: each profile keeps its own YouTube account (cookie header, name,
            // avatar, channel). The session in hand is swapped to the new profile's before
            // anything asks YouTube for recommendations or subscriptions.
            runCatching { com.velomusic.app.net.YouTubeAuth.useProfile(app, target) }
            runCatching { VeloSync.onProfileSwitched() }
            // This profile opens on its own last song and queue (paused), the way a fresh
            // launch of it would: each profile keeps its own session file (v2.15.1).
            runCatching { PlaybackManager.restoreSession(app) }
            onReady?.let { done -> withContext(Dispatchers.Main) { runCatching { done() } } }
        }
    }
}
