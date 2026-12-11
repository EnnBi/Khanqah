package com.khanqah.admin.ui.content

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.khanqah.admin.data.model.Category
import com.khanqah.admin.data.model.Content
import com.khanqah.admin.data.repository.ContentAdminRepository
import com.khanqah.admin.ui.common.toActionError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ContentViewModel(
    private val repo: ContentAdminRepository,
    private val notify: (String) -> Unit = {},
) : ViewModel() {
    private val _items = MutableStateFlow<List<Content>>(emptyList())
    val items = _items.asStateFlow()
    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories = _categories.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            try {
                val published = repo.listContent()
                _items.value = repo.listPending() + published // recordings to approve come first
            } catch (_: Exception) {}
        }
        viewModelScope.launch { try { _categories.value = repo.listCategories() } catch (_: Exception) {} }
    }

    fun update(
        id: String, titleEn: String, titleUr: String, creditEn: String, creditUr: String, categoryId: String, recordedOn: String,
    ) = viewModelScope.launch {
        try {
            val updated = repo.updateContent(id, titleEn, titleUr, creditEn.trim(), creditUr.trim(), categoryId, recordedOn)
            _items.value = _items.value.map { if (it.id == id) updated else it }
            notify("Content updated")
        } catch (e: Exception) { notify(e.toActionError("update content")) }
    }

    fun approve(id: String) = viewModelScope.launch {
        try {
            repo.approve(id)
            refresh() // it moves out of the approval group into its place by date
            notify("Approved. It is now available to listeners")
        } catch (e: Exception) { notify(e.toActionError("approve recording")) }
    }

    fun delete(id: String) = viewModelScope.launch {
        try {
            repo.deleteContent(id)
            _items.value = _items.value.filter { it.id != id }
            notify("Content deleted")
        } catch (e: Exception) { notify(e.toActionError("delete content")) }
    }
}
