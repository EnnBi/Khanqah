package com.khanqah.admin.data.repository

import com.khanqah.admin.data.api.AdminApiService
import com.khanqah.admin.data.model.Content

class ContentAdminRepository(private val api: AdminApiService) {
    suspend fun listContent() = api.listContent()
    /** Recordings awaiting approval. Admin only: anyone else gets a 403, which callers treat as "none". */
    suspend fun listPending(): List<Content> = try { api.listPendingContent() } catch (_: Exception) { emptyList() }
    suspend fun approve(id: String) = api.approveContent(id)
    suspend fun listCategories() = api.listCategories()
    suspend fun updateContent(
        id: String, titleEn: String, titleUr: String, creditEn: String, creditUr: String, categoryId: String, recordedOn: String,
    ) = api.updateContent(id, mapOf(
        "title_en" to titleEn, "title_ur" to titleUr, "credit_en" to creditEn, "credit_ur" to creditUr,
        "category_id" to categoryId, "recorded_on" to recordedOn,
    ))
    suspend fun deleteContent(id: String) = api.deleteContent(id)
}
