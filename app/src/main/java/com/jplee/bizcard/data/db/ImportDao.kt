package com.jplee.bizcard.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface ImportDao {

    @Query("SELECT * FROM imports WHERE sourceUri = :sourceUri LIMIT 1")
    suspend fun find(sourceUri: String): ImportEntity?

    @Upsert
    suspend fun upsert(record: ImportEntity)

    @Query("SELECT * FROM imports ORDER BY importedAt DESC")
    suspend fun all(): List<ImportEntity>
}
