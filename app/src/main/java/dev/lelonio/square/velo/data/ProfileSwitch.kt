package dev.lelonio.square.velo.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Everything that changes hands when the listener switches profile (v1.0.1).
 *
 * This is VeloMusic's own [Profiles] roster and per-profile stores, brought to
 * the glass build: switching makes the library in hand that profile's file,
 * the bans and the taste its own, the LK account its own, and lets the sync
 * run again for whoever is listening now. The roster logic stays pure where it
 * can ([nextProfile]), so the double-tap cycle is checked without a phone.
 */
object ProfileSwitch {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** True when [id] is already the profile that is listening. */
    fun isActive(context: Context, id: String): Boolean =
        Profiles.normalize(id) == ProfileStore.get(context).activeId.value

    /**
     * The profile a double tap on the avatar moves to: the next one in the
     * roster, wrapping round. Null when there is only one profile to listen as.
     */
    fun nextProfile(roster: List<Profile>, currentId: String): Profile? {
        if (roster.size < 2) return null
        val current = Profiles.normalize(currentId)
        val index = roster.indexOfFirst { it.id == current }.let { if (it < 0) 0 else it }
        return roster[(index + 1) % roster.size].takeIf { it.id != current }
    }

    /**
     * Switches to [id]. [onReady] runs on the main thread once the new
     * profile's library has been read, so the caller can rebuild its screens
     * from that profile's data.
     */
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
            runCatching { library.endListen() }
            store.setActive(target)
            runCatching { library.useProfile(target, wait = true) }
            runCatching { BlockStore.get(app).useProfile(target) }
            runCatching { TasteCenter.reset() }
            runCatching { LkAuth.useProfile(target) }
            runCatching { VeloSync.onProfileSwitched() }
            onReady?.let { done -> withContext(Dispatchers.Main) { runCatching { done() } } }
        }
    }

    /**
     * The double-tap action: move to the next profile and switch to it.
     * Returns the profile switched to, or null when there is nothing to switch to.
     */
    fun cycle(context: Context, onReady: ((Profile) -> Unit)? = null): Profile? {
        val app = context.applicationContext
        val store = ProfileStore.get(app)
        val next = nextProfile(store.profiles.value, store.activeId.value) ?: return null
        switchTo(app, next.id) { onReady?.invoke(next) }
        return next
    }
}
