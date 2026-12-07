package com.xaepudin.midtrack.data

import com.xaepudin.midtrack.domain.JumpEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Live media session currently attached to [com.xaepudin.midtrack.MidtrackService]. */
data class LiveSession(
    val pkg: String,
    val appLabel: String,
    val title: String,
    val artist: String?,
    val durationMs: Long,
    val isPlaying: Boolean,
)

/**
 * In-memory reactive store for active playback state and the recent activity
 * ring buffer (jumps and skip explanations). Never persisted to disk or backups.
 */
class SessionStateStore {

    private val _liveSession = MutableStateFlow<LiveSession?>(null)
    val liveSession: StateFlow<LiveSession?> = _liveSession.asStateFlow()

    private val _events = MutableStateFlow<List<JumpEvent>>(emptyList())
    val events: StateFlow<List<JumpEvent>> = _events.asStateFlow()

    val currentSession: LiveSession? get() = _liveSession.value

    fun updateSession(session: LiveSession?) {
        _liveSession.value = session
    }

    fun recordEvent(event: JumpEvent) {
        _events.update { prev ->
            (listOf(event) + prev).take(MAX_EVENTS)
        }
    }

    fun clearEvents() {
        _events.value = emptyList()
    }

    companion object {
        private const val MAX_EVENTS = 20
    }
}
