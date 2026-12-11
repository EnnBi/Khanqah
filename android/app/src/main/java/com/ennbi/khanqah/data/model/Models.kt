package com.ennbi.khanqah.data.model

import com.google.gson.annotations.SerializedName

data class AuthResponse(
    @SerializedName("access_token")  val accessToken: String,
    @SerializedName("refresh_token") val refreshToken: String,
    val role: String,
    @SerializedName("display_name")  val displayName: String = "",
    @SerializedName("user_id")       val userId: String = "",
)

data class Content(
    val id: String,
    @SerializedName("title_en") val titleEn: String,
    @SerializedName("title_ur") val titleUr: String,
    @SerializedName("description_en") val descriptionEn: String?,
    @SerializedName("media_url") val mediaUrl: String,
    @SerializedName("thumbnail_url") val thumbnailUrl: String?,
    val duration: Int?,
    @SerializedName("is_video") val isVideo: Boolean,
    val type: String,
    @SerializedName("category_id") val categoryId: String,
    val topics: List<Topic>?,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("credit_en") val creditEn: String? = null,
    @SerializedName("credit_ur") val creditUr: String? = null,
    @SerializedName("recorded_on") val recordedOn: String? = null,
)

data class SpeakerFacet(
    val key: String,
    @SerializedName("name_en") val nameEn: String = "",
    @SerializedName("name_ur") val nameUr: String = "",
    val count: Long = 0,
)

/** Filter options from GET /content/facets: speakers and the categories that have content. */
data class ContentFacets(
    val speakers: List<SpeakerFacet> = emptyList(),
    @SerializedName("category_ids") val categoryIds: List<String> = emptyList(),
)

data class Topic(
    val id: String,
    @SerializedName("title_en") val titleEn: String,
    @SerializedName("title_ur") val titleUr: String,
    @SerializedName("timestamp_seconds") val timestampSeconds: Int,
)

data class Category(
    val id: String,
    @SerializedName("name_en") val nameEn: String,
    @SerializedName("name_ur") val nameUr: String,
    val type: String,
    @SerializedName("parent_id") val parentId: String?,
    @SerializedName("sort_order") val sortOrder: Int,
)

data class ScheduledSession(
    val id: String,
    @SerializedName("title_en") val titleEn: String,
    @SerializedName("title_ur") val titleUr: String,
    @SerializedName("scheduled_at") val scheduledAt: String,
    @SerializedName("is_recurring") val isRecurring: Boolean,
    @SerializedName("recurrence_rule") val recurrenceRule: String?,
    @SerializedName("speaker_en") val speakerEn: String? = null,
    @SerializedName("speaker_ur") val speakerUr: String? = null,
)

data class LiveSession(
    val id: String,
    @SerializedName("title_en") val titleEn: String,
    @SerializedName("title_ur") val titleUr: String = "",
    @SerializedName("stream_url") val streamUrl: String,
    val status: String,
    @SerializedName("started_at") val startedAt: String = "",
    @SerializedName("speaker_en") val speakerEn: String? = null,
    @SerializedName("speaker_ur") val speakerUr: String? = null,
)

data class Progress(
    @SerializedName("content_id") val contentId: String,
    @SerializedName("position_seconds") val positionSeconds: Int,
    val completed: Boolean,
)

data class UpsertProgressRequest(
    @SerializedName("position_seconds") val positionSeconds: Int,
    val completed: Boolean,
)

/** One entry of the notification history (GET /notifications). [kind] is live, content or announcement. */
data class AppNotification(
    val id: String,
    val kind: String,
    @SerializedName("title_en") val titleEn: String,
    @SerializedName("body_en") val bodyEn: String,
    @SerializedName("title_ur") val titleUr: String = "",
    @SerializedName("body_ur") val bodyUr: String = "",
    /** The content or live session this is about, when there is one. */
    @SerializedName("ref_id") val refId: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
)
