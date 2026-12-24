package com.velomusic.app

import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.OfficialAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * VeloMusic Lite v1.1.7 — the search timing, freshness guards and view-state memory.
 *
 * Everything here is pure Kotlin (no Android, no network) so the rules can be checked in unit
 * tests, and so one search and the search after it follow exactly the same path:
 *
 *  - **Debounce split** (search guide §3.1): the local filter answers at once (`0ms`), an
 *    autocomplete suggestion waits `120ms`, and the external catalogue round waits `180ms`
 *    (was one `220ms` for everything).
 *  - **Cancel the previous request** ([SearchScheduler]): every new word cancels the job of
 *    the word before it, and because the HTTP layer is cancellable too the old sockets are
 *    closed instead of piling up behind the new search (the "first search fast, later slow"
 *    report).
 *  - **Stale UI guard** ([SearchGuard]): every payload remembers which query it is for; a
 *    late answer for an older word never overwrites the screen of the newer one.
 *  - **Tab/query view state memory** ([SearchViewStates]): the last answer and scroll
 *    position of a (mode, method, query) come back on the same frame when the listener
 *    returns to that tab or word, beside the 5-minute [SearchCache].
 *  - **Early pagination prefetch** ([PagerPrefetch]): the next page starts when the last
 *    visible row is within 4 items of the end.
 */
object SearchPipeline {

    /** Debounce of a local-only filter (nothing to wait for). */
    const val LOCAL_DEBOUNCE_MS = 0L

    /** Debounce of autocomplete suggestions. */
    const val SUGGEST_DEBOUNCE_MS = 120L

    /** Debounce of the external catalogue search (iTunes / www.youtube.com). */
    const val API_DEBOUNCE_MS = 180L

    /**
     * How long the optional `music.youtube.com` search may take before the search goes on
     * without it. In Korea YouTube Music is restricted (empty answers / timeouts without a
     * VPN); it is an extra, never a dependency.
     */
    const val MUSIC_CATALOGUE_BUDGET_MS = 1_200L

    /** The primary YouTube source: www.youtube.com InnerTube, which answers from Korea. */
    const val WEB_SEARCH_TIMEOUT_MS = 4_000L

    /** How many background matches (= playable ids) one search may start. */
    const val MATCH_TOP = 12

    /** How many matching rows run at once. */
    const val MATCH_CONCURRENCY = 2

    /** One page of search result rows shown before the next is prefetched. */
    const val PAGE_SIZE = 20

    enum class Surface { LOCAL, SUGGEST, API }

    /** The pause before a search for [surface] leaves the device. */
    fun debounceMs(surface: Surface): Long = when (surface) {
        Surface.LOCAL -> LOCAL_DEBOUNCE_MS
        Surface.SUGGEST -> SUGGEST_DEBOUNCE_MS
        Surface.API -> API_DEBOUNCE_MS
    }

    /** Which kind of wait a typed word takes: typed-in-full API search, suggestions, local. */
    fun surfaceFor(mode: SearchMode?, submitted: Boolean): Surface = when {
        mode == SearchMode.LYRICS -> Surface.API
        submitted -> Surface.API
        else -> Surface.SUGGEST
    }
}

/**
 * The freshness guard of the search screen (`forQuery == currentQuery`).
 *
 * A payload is stamped with the query it was found for (`SearchPayload.forQuery`). The screen
 * and the view model both ask this object whether a state may be drawn for the words that are
 * in the field right now: a late answer for "IU" is refused while the field says "IUA"
 * instead of flashing for a frame.
 */
object SearchGuard {

    fun isCurrent(forQuery: String, currentQuery: String): Boolean {
        val q = currentQuery.trim()
        if (q.isEmpty()) return forQuery.isEmpty()
        return forQuery.trim() == q
    }

    /** Passes a fresh state through and holds a stale one behind the loading skeleton. */
    fun gate(state: UiState<SearchPayload>, currentQuery: String): UiState<SearchPayload> {
        if (state !is UiState.Ready) return state
        val q = currentQuery.trim()
        if (q.isEmpty()) return state
        if (state.data.music.isEmpty() && state.data.artists.isEmpty() &&
            state.data.playlists.isEmpty() && state.data.youtube.videos.isEmpty() &&
            state.data.youtube.channels.isEmpty() && state.data.youtube.playlists.isEmpty() &&
            state.data.forQuery.isEmpty()
        ) return state
        return if (isCurrent(state.data.forQuery, q)) state else UiState.Loading
    }
}

/**
 * Tab/query view state memory (`viewStateMap`): the answer, its scroll row and when it was
 * shown, keyed by (mode, method, normalised query). Bounded LRU so a long session cannot grow
 * without end; the 5-minute [SearchCache] still decides whether an answer is fresh enough to
 * skip the network — this only makes coming back to a tab or a just-typed word instant.
 */
object SearchViewStates {

    const val MAX_ENTRIES = 24

    data class ViewState(val payload: SearchPayload, val scrollIndex: Int = 0, val at: Long = 0L)

    private val entries = object : LinkedHashMap<String, ViewState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ViewState>?): Boolean =
            size > MAX_ENTRIES
    }

    private fun key(mode: String, method: String, query: String): String =
        SearchCache.key(mode, method, query)

    @Synchronized
    fun put(mode: String, method: String, query: String, payload: SearchPayload, scrollIndex: Int = 0, now: Long = System.currentTimeMillis()) {
        if (SearchCache.normalize(query).isEmpty()) return
        entries[key(mode, method, query)] = ViewState(payload, scrollIndex.coerceAtLeast(0), now)
    }

    @Synchronized
    fun get(mode: String, method: String, query: String): ViewState? =
        entries[key(mode, method, query)]

    /** Remembers how far the listener had scrolled in the answer of [query]. */
    @Synchronized
    fun rememberScroll(mode: String, method: String, query: String, index: Int) {
        val k = key(mode, method, query)
        val old = entries[k] ?: return
        entries[k] = old.copy(scrollIndex = index.coerceAtLeast(0))
    }

    @Synchronized
    fun scrollFor(mode: String, method: String, query: String): Int =
        entries[key(mode, method, query)]?.scrollIndex ?: 0

    @Synchronized
    fun clear() = entries.clear()

    @Synchronized
    fun size(): Int = entries.size
}

/**
 * Cancels the previous search and runs the new one; only the newest generation may deliver a
 * result. Kept apart from the view model so three searches in a row can be checked in a unit
 * test: each one finishes in its own budget, the one before it is cancelled, and an older
 * answer arriving late is dropped.
 */
class SearchScheduler {

    @Volatile private var current: Job? = null

    @Volatile private var generation: Long = 0L

    /** The query of the newest submission (trimmed). */
    @Volatile var latestQuery: String = ""
        private set

    fun cancel() {
        generation += 1
        current?.cancel()
        current = null
    }

    fun isCurrent(gen: Long): Boolean = gen == generation && gen > 0L

    fun generationOf(): Long = generation

    /**
     * Cancels whatever was running and starts [search] after [debounceMs] (0 = at once).
     * [onResult] runs only when this submission is still the newest one.
     */
    fun <T> submit(
        scope: CoroutineScope,
        query: String,
        debounceMs: Long,
        search: suspend () -> T,
        onResult: (T) -> Unit
    ): Job {
        current?.cancel()
        val gen = ++generation
        latestQuery = query.trim()
        val job = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            if (gen != generation) return@launch
            val result = search()
            if (gen == generation) onResult(result)
        }
        current = job
        return job
    }
}

/**
 * Early pagination prefetch (search guide §3.4): the next page is asked for when the last
 * visible row is within [EARLY_ITEMS] items of the end, not when the listener hits the floor
 * and waits on a spinner.
 */
object PagerPrefetch {

    /** How many rows before the end the next page starts. */
    const val EARLY_ITEMS = 4

    /** True when the visible window reaches the last [threshold] rows of [totalItems]. */
    fun isNearEnd(lastVisibleIndex: Int, totalItems: Int, threshold: Int = EARLY_ITEMS): Boolean {
        if (totalItems <= 0 || lastVisibleIndex < 0) return false
        return lastVisibleIndex >= totalItems - threshold
    }

    /** How many rows are shown after one more page is added. */
    fun nextShown(shown: Int, total: Int, page: Int = SearchPipeline.PAGE_SIZE): Int {
        if (total <= shown) return total
        return minOf(total, shown.coerceAtLeast(0) + page.coerceAtLeast(1))
    }

    /** The first page of [total] rows. */
    fun firstShown(total: Int, page: Int = SearchPipeline.PAGE_SIZE): Int =
        minOf(total, page.coerceAtLeast(1)).coerceAtLeast(0)
}

/**
 * v1.1.7: how a www.youtube.com search answer completes an iTunes answer in memory.
 *
 * The two primary catalogues answer the same query in the same round. The web rows let each
 * store row carry its official upload id before anything is tapped ([matchStoreRows]), and
 * add the songs only YouTube carries ([webExtras]). Pure, so the merge is checked in tests
 * with real answer rows.
 */
object CatalogueMerge {

    /**
     * Each store row that is still waiting for its stream gets the official upload chosen from
     * [web] by [com.velomusic.app.net.ITunes.pick] (the label's own M/V / `- Topic` audio, never
     * a stage, a cover or a random re-upload). Rows that do not match stay as they are.
     */
    fun matchStoreRows(store: List<Track>, web: List<Track>): List<Track> {
        if (store.isEmpty() || web.isEmpty()) return store
        return store.map { row ->
            if (!row.needsMatch) row
            else runCatching { ITunes.pick(row, web) }.getOrNull() ?: row
        }
    }

    /**
     * v1.1.8: the `www.youtube.com` search rows that may stand as a song answer on their own:
     * the official pure audio (tier 0), a lyric video (tier 1) or an audio-only upload
     * (tier 2). A music video, a stage, a fancam, a cover or an unvouched re-upload is not
     * one. When the YouTube Music catalogue answers nothing from a Korean address, these rows
     * are the search's primary source.
     */
    fun webCatalogue(q: String, web: List<Track>): List<Track> {
        if (web.isEmpty()) return emptyList()
        return web.filter { row ->
            val channel = row.sourceChannel ?: row.artist
            OfficialAudio.playbackTier(row, channel, "", q, 0L) <= 2
        }
    }

    /**
     * Songs only www.youtube.com carries for the typed words (not in the store's answer).
     *
     * A row is added when it is about the words typed, is not a song a store row already holds
     * (its title, or a title with the artist name in front of it), and is an official audio or
     * a lyric/audio upload ([webCatalogue]). At most [WEB_EXTRAS], in YouTube's own order.
     */
    fun webExtras(q: String, store: List<Track>, web: List<Track>): List<Track> {
        if (web.isEmpty()) return emptyList()
        val typed = SongIdentity.rawTitleKey(q)
        if (typed.isEmpty()) return emptyList()
        // A one-syllable Korean word is a whole song name ("눈"): keep Hangul words of any
        // length, and only a one-letter Latin fragment is pointless as a match word.
        val words = typed.split(' ').filter { it.isNotEmpty() && (it.length > 1 || it.any { c -> c.code > 127 }) }
        if (words.isEmpty()) return emptyList()
        // A store row is the song's title and artist. A web row is the same song when its
        // title key is that title (alone, or with the artist's name in front of it, as the
        // uploads of a music video do). A same-named song by another artist is a new row.
        // The artist is compared in every spelling known for it: the Korean key, the Latin
        // spelling the store gave, and the compact form.
        val storeSongs = store.map { s ->
            val name = s.artist.trim()
            val keys = listOf(
                SongIdentity.artistKey(name),
                SongIdentity.rawTitleKey(name),
                runCatching { ITunes.koreanArtist(name) }.getOrNull().orEmpty()
            ).filter { it.isNotEmpty() }.distinct()
            val key = SongIdentity.rawTitleKey(s.title)
            val extras = keys + keys.map { it.replace(" ", "") }
            Triple(key, keys, extras)
        }
        val candidates = webCatalogue(q, web)
        val seen = HashSet<String>()
        val out = ArrayList<Track>()
        for (row in candidates) {
            if (out.size >= WEB_EXTRAS) break
            val key = SongIdentity.rawTitleKey(row.title)
            if (key.isEmpty()) continue
            if (words.none { word -> key.split(' ').contains(word) || key.contains(word) }) continue
            val uploader = row.sourceChannel ?: row.artist
            val uploaderKey = SongIdentity.artistKey(uploader)
            val uploaderRaw = SongIdentity.rawTitleKey(uploader)
            val keyCompact = key.replace(" ", "")
            val sameSong = storeSongs.any { (titleKey, artistKeys, artistForms) ->
                if (titleKey.isEmpty()) return@any false
                val artistMatch = artistKeys.isNotEmpty() && artistKeys.any { a ->
                    a.isNotEmpty() && (uploaderKey == a || uploaderKey.contains(a) || uploaderRaw.contains(a))
                }
                val artistInTitle = artistForms.any { a ->
                    a.isNotEmpty() && (key.contains(a) || keyCompact.contains(a.replace(" ", "")))
                }
                when {
                    // Same title: the same song only when it is the same artist's upload. Another
                    // artist's song of that name (same title, different uploader) is a new row.
                    key == titleKey -> artistMatch || artistInTitle
                    // The title inside a longer one ("TWICE What is Love M/V"): the same song
                    // when the artist's name is in the title or the uploader is that artist.
                    key.contains(titleKey) -> artistMatch || artistInTitle
                    else -> false
                }
            }
            if (sameSong) continue
            if (!seen.add(key)) continue
            out.add(row.copy(kind = TrackKind.VIDEO, match = null))
        }
        return out
    }

    /** How many YouTube-only rows one search may add beside the store answer. */
    const val WEB_EXTRAS = 12
}
