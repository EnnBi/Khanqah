package com.khanqah.admin.ui.live

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khanqah.admin.data.model.Category
import com.khanqah.admin.data.model.LiveSession
import com.khanqah.admin.data.repository.LiveRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val CONNECT_TIMEOUT_MS = 15_000L
private const val MAX_RECONNECT_ATTEMPTS = 12

class LiveViewModel(private val repo: LiveRepository) : ViewModel() {
    private val _currentSession = MutableStateFlow<LiveSession?>(null)
    val currentSession = _currentSession.asStateFlow()

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories = _categories.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming = _isStreaming.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _authExpired = MutableStateFlow(false)
    val authExpired = _authExpired.asStateFlow()

    private val _listenerCount = MutableStateFlow(0)
    val listenerCount = _listenerCount.asStateFlow()

    private val streamer = AudioStreamer()
    private var streamJob: Job? = null

    init {
        refresh()
        pollListeners()
    }

    private fun pollListeners() = viewModelScope.launch {
        while (true) {
            delay(10_000)
            if (_currentSession.value != null) {
                _listenerCount.value = repo.getListeners()
            }
        }
    }

    fun clearAuthExpired() { _authExpired.value = false }
    fun clearError() { _error.value = null }

    fun refresh() = viewModelScope.launch {
        // A failed lookup keeps what we show: only a real "nothing is live" answer clears the session.
        try { _currentSession.value = repo.getCurrent() } catch (e: Exception) { Log.e("LiveVM", "getCurrent", e) }
        try { _categories.value = repo.listCategories() } catch (e: Exception) { Log.e("LiveVM", "listCategories", e) }
    }

    fun start(
        categoryId: String, titleEn: String, titleUr: String,
        speakerEn: String = "", speakerUr: String = "", record: Boolean = false, notify: Boolean = true,
    ) = viewModelScope.launch {
        _error.value = null
        try {
            val session = repo.start(categoryId, titleEn, titleUr, speakerEn, speakerUr, notify)
            _currentSession.value = session
            keepStreaming(session.id, categoryId, record)
        } catch (e: Exception) {
            Log.e("LiveVM", "start failed", e)
            if (e.message?.contains("401") == true) {
                _authExpired.value = true
            } else {
                _error.value = when {
                    e.message?.contains("connect") == true ||
                    e.message?.contains("timeout") == true ||
                    e.message?.contains("failed") == true -> "Could not reach server. Check your connection."
                    else -> "Failed to start session. Please try again."
                }
            }
        }
    }

    /**
     * Keeps audio flowing to the relay for as long as the broadcast lasts. If the connection
     * fails or drops (weak signal, switching networks) it says so and reconnects, instead of
     * leaving the screen claiming a broadcast that nobody can hear.
     */
    private fun keepStreaming(sessionId: String, categoryId: String, record: Boolean) {
        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            var failures = 0
            while (true) {
                val opened = CompletableDeferred<Boolean>()
                val dropped = CompletableDeferred<String>()
                streamer.start(
                    sessionId = sessionId, categoryId = categoryId, record = record,
                    onReady = { opened.complete(true) },
                    onError = { msg -> opened.complete(false); dropped.complete(msg) },
                )
                val up = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { opened.await() } == true
                if (up) {
                    failures = 0
                    _isStreaming.value = true
                    _error.value = null
                    Log.w("LiveVM", "stream dropped: ${dropped.await()}")
                } else {
                    streamer.stop() // abandon the attempt that never connected
                    failures++
                }
                _isStreaming.value = false
                if (failures >= MAX_RECONNECT_ATTEMPTS) {
                    _error.value = "Can't reach the server. The broadcast can't be heard. End it and start again once you're online."
                    return@launch
                }
                _error.value = "Connection lost. Reconnecting…"
                delay((2_000L * (failures + 1)).coerceAtMost(8_000L))
            }
        }
    }

    fun end(id: String) = viewModelScope.launch {
        streamJob?.cancel() // no reconnecting once the admin has chosen to stop
        streamer.stop()
        _isStreaming.value = false
        try {
            repo.end(id)
            _currentSession.value = null
            _error.value = null
        } catch (e: Exception) {
            // Still live on the server: keep the session on screen so End can be tried again.
            Log.e("LiveVM", "end failed", e)
            _error.value = "Couldn't end the broadcast. Check your connection and tap End again."
        }
    }

    override fun onCleared() {
        super.onCleared()
        streamer.stop()
    }
}
