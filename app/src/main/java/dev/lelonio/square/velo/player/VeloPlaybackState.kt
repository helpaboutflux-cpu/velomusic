package dev.lelonio.square.velo.player

import dev.lelonio.square.velo.data.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The small slice of VeloMusic's PlaybackManager state that the LK sync reads:
 * what this device is playing next, and the name of the list it came from.
 * VeloBackend keeps it current.
 */
object VeloPlaybackState {
    data class State(
        val queue: List<Track> = emptyList(),
        val queueTitle: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun update(queue: List<Track>, queueTitle: String) {
        _state.value = State(queue, queueTitle)
    }
}
