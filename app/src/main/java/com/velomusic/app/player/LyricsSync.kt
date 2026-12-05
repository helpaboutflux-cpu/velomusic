package com.velomusic.app.player

import android.content.Context
import com.velomusic.app.data.Track
import com.velomusic.app.net.Lyrics
import com.velomusic.app.net.LyricsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Finds the lyrics of whatever is playing, automatically.
 *
 * Every track change — a tap on next, the listener skipping, or a song ending on its own —
 * starts a fresh lookup for the new song, and the previous song's words, sync offset and
 * translation are dropped at that instant so nothing from the old track can flash on the
 * screen. The lookup runs here, not in the player screen, so it also happens while the
 * player is closed (the mini player, a background queue): by the time the listener opens
 * the lyrics tab the synced lines are already there.
 *
 * The next song in the queue is fetched quietly in advance, so a skip shows its lyrics
 * with no wait at all.
 */
object LyricsSync {

    data class UiState(
        val trackId: String? = null,
        val lyrics: Lyrics? = null,
        val loading: Boolean = false,
        /** Bumped by a manual retry, so the screen can show it is looking again. */
        val attempt: Int = 0,
        /** True when the loaded lyrics belong to the song that is playing. */
        val ready: Boolean = false,
        /** The listener picked a specific provider and does not want it replaced. */
        val lockedSource: String? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var started = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loadJob: Job? = null
    private var prefetchJob: Job? = null
    private var currentId: String? = null
    private var attempt = 0

    fun start(context: Context) {
        if (started) return
        started = true
        scope.launch {
            PlaybackManager.state.collect { player ->
                onTrackChanged(player.current, player.durationMs, player.queue, player.index)
            }
        }
    }

    /** The screen asks again after the listener pressed "가사 다시 찾기". */
    fun reload() {
        val track = PlaybackManager.state.value.current ?: return
        LyricsRepository.invalidate(track.id)
        attempt++
        currentId = null
        onTrackChanged(track, PlaybackManager.state.value.durationMs, PlaybackManager.state.value.queue, PlaybackManager.state.value.index)
    }

    /**
     * The listener tapped another provider's answer in the info panel. The choice sticks
     * for this song: later answers may not silently replace it.
     */
    fun choose(source: String) {
        val trackId = _state.value.trackId ?: return
        val pick = LyricsRepository.offerings(trackId).firstOrNull { it.source == source } ?: return
        _state.value = _state.value.copy(
            lyrics = pick,
            ready = true,
            loading = false,
            lockedSource = source
        )
    }

    /** "자동": back to whatever the app picks by itself (word timing first). */
    fun chooseAuto() {
        val trackId = _state.value.trackId ?: return
        val auto = LyricsRepository.auto(trackId) ?: _state.value.lyrics
        _state.value = _state.value.copy(
            lyrics = auto,
            ready = auto != null,
            lockedSource = null
        )
    }

    /** Every provider's answer for the song on screen, for the info panel's list. */
    fun offerings(): List<Lyrics> = _state.value.trackId?.let { LyricsRepository.offerings(it) }.orEmpty()

    private fun onTrackChanged(track: Track?, durationMs: Long, queue: List<Track>, index: Int) {
        if (track == null) {
            loadJob?.cancel()
            currentId = null
            _state.value = UiState()
            return
        }
        if (track.id == currentId) return
        currentId = track.id
        val cached = LyricsRepository.cached(track.id)
        // Reset first: the new song's words (or a clean loading state) replace the old ones
        // immediately, so a stale line or a stale offset never shows for the new track.
        _state.value = UiState(
            trackId = track.id,
            lyrics = cached,
            loading = cached == null,
            attempt = attempt,
            ready = cached != null
        )
        loadJob?.cancel()
        loadJob = scope.launch {
            delay(120)
            val want = PlaybackManager.state.value.durationMs.takeIf { it > 0 }
                ?: (track.durationSec * 1000)
            // The databases first, on their own: the caption lookup is a full player
            // request and the words must not wait behind it.
            val result = withContext(Dispatchers.IO) {
                runCatching { LyricsRepository.load(track, emptyList(), want) }.getOrNull()
            }
            if (currentId != track.id) return@launch
            if (result != null) {
                val shown = _state.value.lyrics
                val locked = _state.value.lockedSource
                // The words on screen stay put when: the listener picked a provider, or the
                // sweep is running and this answer has no word timing to add.
                val stays = (locked != null && result.source != locked) ||
                    (carriesWords(shown) && !carriesWords(result))
                if (!stays) {
                    _state.value = _state.value.copy(
                        lyrics = result,
                        loading = false,
                        ready = true,
                        attempt = attempt
                    )
                } else {
                    _state.value = _state.value.copy(loading = false, ready = true, attempt = attempt)
                }
            } else {
                _state.value = _state.value.copy(loading = false)
            }

            // Then the video's own captions, only to add word timing to what is shown.
            val refined = withContext(Dispatchers.IO) {
                runCatching {
                    val captions = StreamResolver.captions(track.id)
                    if (captions.isEmpty()) null else LyricsRepository.load(track, captions, want)
                }.getOrNull()
            }
            if (currentId != track.id) return@launch
            val shown = _state.value.lyrics
            if (refined != null && _state.value.lockedSource == null && better(shown, refined)) {
                _state.value = _state.value.copy(lyrics = refined, ready = true)
            }

            // A provider that answered a moment later (a word-timed file is the slow one)
            // may be the better answer: the app's own choice is re-made once the late
            // answers have landed, instead of staying on the first line file that replied.
            delay(1_200)
            if (currentId != track.id || _state.value.lockedSource != null) return@launch
            val auto = runCatching { LyricsRepository.auto(track.id) }.getOrNull()
            if (auto != null && better(_state.value.lyrics, auto)) {
                _state.value = _state.value.copy(lyrics = auto, ready = true)
            }
            // One quiet second chance for a slow database.
            if (_state.value.lyrics == null && attempt < 2) {
                delay(3_000)
                if (currentId == track.id && _state.value.lyrics == null) {
                    attempt++
                    val retry = withContext(Dispatchers.IO) {
                        runCatching { LyricsRepository.load(track, emptyList(), want) }.getOrNull()
                    }
                    if (currentId == track.id && retry != null) {
                        _state.value = _state.value.copy(lyrics = retry, ready = true, attempt = attempt)
                    }
                }
            }
        }
        prefetch(nextLyricTarget(queue, index))
    }

    /** Warms the next song's lyrics without touching what the lyrics tab shows. */
    private fun prefetch(next: Track?) {
        if (next == null) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            delay(2_500)
            withContext(Dispatchers.IO) {
                if (LyricsRepository.cached(next.id) != null) return@withContext
                runCatching {
                    LyricsRepository.load(next, emptyList(), next.durationSec * 1000)
                }
            }
        }
    }

    /** The next song in the queue, skipping rows that are not playable yet. */
    fun nextLyricTarget(queue: List<Track>, index: Int): Track? {
        for (offset in 1..3) {
            val next = queue.getOrNull(index + offset) ?: return null
            if (next.id.isBlank() || next.needsMatch || next.isLocal) continue
            return next
        }
        return null
    }

    /** True when [candidate] carries at least what [current] had, and more when it is timed. */
    fun better(current: Lyrics?, candidate: Lyrics?): Boolean {
        if (candidate == null) return false
        if (current == null) return true
        // Real Korean always replaces a romanised spelling of the same words, even when the
        // romanised file is the one with word timing: the listener reads Hangul.
        val candidateKorean = LyricsRepository.hasHangul(candidate.lines)
        val currentKorean = LyricsRepository.hasHangul(current.lines)
        if (candidateKorean && !currentKorean) return true
        if (!candidateKorean && currentKorean) return false
        if (candidate.synced && !current.synced) return true
        if (!candidate.synced && current.synced) return false
        // A word-timed file is never traded for a line-timed one with fewer words.
        if (carriesWords(current) && !carriesWords(candidate)) return false
        return candidate.lines.count { it.words.isNotEmpty() } >
            current.lines.count { it.words.isNotEmpty() }
    }

    /** Word-level timing: the sweep can only run on a file that has it. */
    fun carriesWords(lyrics: Lyrics?): Boolean =
        lyrics != null && lyrics.lines.count { it.words.size >= 2 } >= 3

    /** A new track always needs its own lookup; the same track does not. */
    fun shouldLoad(previousId: String?, newId: String?): Boolean =
        newId != null && newId != previousId

    /** For a sign-out or a stop: nothing from the old song may stay on screen. */
    fun clear() {
        loadJob?.cancel()
        prefetchJob?.cancel()
        currentId = null
        _state.value = UiState()
    }
}
