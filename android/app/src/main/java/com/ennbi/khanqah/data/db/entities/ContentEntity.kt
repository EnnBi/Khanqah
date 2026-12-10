package com.ennbi.khanqah.data.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "content")
data class ContentEntity(
    @PrimaryKey val id: String,
    val titleEn: String,
    val titleUr: String,
    val mediaUrl: String,
    val thumbnailUrl: String?,
    val type: String,
    val categoryId: String,
    val isVideo: Boolean,
    val duration: Int?,
    val createdAt: String = "",
    val cachedAt: Long = System.currentTimeMillis(),
    val creditEn: String? = null,
    val creditUr: String? = null,
    val recordedOn: String? = null, // "yyyy-MM-dd": the day it was recorded
)
