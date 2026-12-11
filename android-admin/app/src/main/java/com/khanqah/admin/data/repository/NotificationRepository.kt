package com.khanqah.admin.data.repository

import com.khanqah.admin.data.api.AdminApiService
import com.khanqah.admin.data.model.AppNotification

class NotificationRepository(private val api: AdminApiService) {
    suspend fun list(): List<AppNotification> = api.listNotifications()
    suspend fun delete(id: String) = api.deleteNotification(id)
    suspend fun send(titleEn: String, bodyEn: String, titleUr: String, bodyUr: String): AppNotification =
        api.sendNotification(mapOf(
            "title_en" to titleEn, "body_en" to bodyEn, "title_ur" to titleUr, "body_ur" to bodyUr,
        ))
}
