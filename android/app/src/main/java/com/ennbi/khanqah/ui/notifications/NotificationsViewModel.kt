package com.ennbi.khanqah.ui.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ennbi.khanqah.data.SettingsStore
import com.ennbi.khanqah.data.api.ApiService
import com.ennbi.khanqah.data.model.AppNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant

data class NotificationsState(
    val items: List<AppNotification> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

/**
 * The notification history, shared by the bell on Home (unread count) and the inbox screen.
 * What counts as read lives on this device: everything up to the newest item the user has opened
 * the inbox on.
 */
class NotificationsViewModel(
    private val api: ApiService,
    private val settings: SettingsStore,
) : ViewModel() {
    private val _state = MutableStateFlow(NotificationsState())
    val state = _state.asStateFlow()
    private val _unread = MutableStateFlow(0)
    val unread = _unread.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, failed = false)
            try {
                val items = api.notifications(limit = PAGE)?.sortedByDescending { it.time() } ?: emptyList()
                _state.value = NotificationsState(items = items)
                // A fresh install has seen nothing, but must not open on a pile of old unread items.
                val seen = settings.notificationsSeenAt()
                    ?: (items.firstOrNull()?.time() ?: 0L).also { settings.setNotificationsSeenAt(it) }
                _unread.value = items.count { it.time() > seen }
            } catch (_: Exception) {
                _state.value = _state.value.copy(loading = false, failed = _state.value.items.isEmpty())
            }
        }
    }

    /** The inbox is open: everything in it is now read. */
    fun markAllSeen() {
        val newest = _state.value.items.firstOrNull()?.time() ?: return
        _unread.value = 0
        viewModelScope.launch { settings.setNotificationsSeenAt(newest) }
    }

    private companion object { const val PAGE = 50 }
}

/** When the notification was sent, in epoch ms; 0 if the server sent no usable time. */
internal fun AppNotification.time(): Long =
    try { Instant.parse(createdAt).toEpochMilli() } catch (_: Exception) { 0L }
