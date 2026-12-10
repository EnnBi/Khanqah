package com.ennbi.khanqah.data.db

import androidx.room.*
import com.ennbi.khanqah.data.db.entities.ContentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ContentDao {
    // Newest recording first; rows without a recording date yet sort by the day they were uploaded.
    @Query("SELECT * FROM content ORDER BY COALESCE(NULLIF(recordedOn, ''), substr(createdAt, 1, 10)) DESC, createdAt DESC")
    fun observeAll(): Flow<List<ContentEntity>>

    @Query("SELECT * FROM content WHERE categoryId = :categoryId ORDER BY COALESCE(NULLIF(recordedOn, ''), substr(createdAt, 1, 10)) DESC, createdAt DESC")
    fun observeByCategory(categoryId: String): Flow<List<ContentEntity>>

    @Query("SELECT * FROM content WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ContentEntity?

    @Upsert
    suspend fun upsertAll(items: List<ContentEntity>)

    @Query("DELETE FROM content WHERE categoryId = :categoryId AND id NOT IN (:freshIds)")
    suspend fun deleteStaleByCategory(categoryId: String, freshIds: List<String>)

    @Query("DELETE FROM content WHERE id NOT IN (:freshIds)")
    suspend fun deleteStaleAll(freshIds: List<String>)
}
