package com.khanqah.admin.ui.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khanqah.admin.data.model.AppNotification
import com.khanqah.admin.data.repository.NotificationRepository
import com.khanqah.admin.ui.common.toActionError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class NotificationsViewModel(
    private val repo: NotificationRepository,
    private val notify: (String) -> Unit = {},
) : ViewModel() {
    private val _items = MutableStateFlow<List<AppNotification>>(emptyList())
    val items = _items.asStateFlow()
    private val _sending = MutableStateFlow(false)
    val sending = _sending.asStateFlow()

    fun refresh() = viewModelScope.launch {
        try { _items.value = repo.list() } catch (_: Exception) {}
    }

    /** Takes it off the list in every app. A push people already received stays on their phones. */
    fun delete(id: String) = viewModelScope.launch {
        try {
            repo.delete(id)
            _items.value = _items.value.filter { it.id != id }
            notify("Notification removed")
        } catch (e: Exception) { notify(e.toActionError("remove the notification")) }
    }

    /** Sends to every listener with notifications on. [onSent] runs only when it went out. */
    fun send(titleEn: String, bodyEn: String, titleUr: String, bodyUr: String, onSent: () -> Unit) = viewModelScope.launch {
        if (_sending.value) return@launch // a second tap must not send twice
        _sending.value = true
        try {
            val sent = repo.send(titleEn.trim(), bodyEn.trim(), titleUr.trim(), bodyUr.trim())
            _items.value = listOf(sent) + _items.value
            notify("Notification sent")
            onSent()
        } catch (e: Exception) { notify(e.toActionError("send the notification")) }
        finally { _sending.value = false }
    }
}
