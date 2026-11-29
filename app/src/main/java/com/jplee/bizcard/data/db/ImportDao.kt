package com.jplee.bizcard.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ImportDao {

    @Query("SELECT * FROM imports WHERE sourceUri = :sourceUri LIMIT 1")
    suspend fun find(sourceUri: String): ImportEntity?

    @Upsert
    suspend fun upsert(record: ImportEntity)

    @Query("SELECT * FROM imports ORDER BY importedAt DESC")
    suspend fun all(): List<ImportEntity>

    /** 명함으로 등록되지 않은 기록(명함 아님, 실패)을 최근 처리 순으로 관찰해요. */
    @Query("SELECT * FROM imports WHERE status IN ('NOT_A_CARD', 'FAILED') ORDER BY importedAt DESC")
    fun observeUnrecognized(): Flow<List<ImportEntity>>
}
