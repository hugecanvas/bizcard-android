package com.jplee.bizcard.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 폴더 이미지 처리 기록 테이블. [com.jplee.bizcard.domain.model.ImportRecord]와 1:1.
 * 명함이 지워져도 행은 남기고 cardId만 null로 바꿔 일반 스캔 때 재등록되지 않게 해요.
 */
@Entity(
    tableName = "imports",
    indices = [Index("cardId")],
)
data class ImportEntity(
    @PrimaryKey val sourceUri: String,
    val lastModified: Long,
    val size: Long,
    val cardId: Long?,
    /** [com.jplee.bizcard.domain.model.ImportStatus]의 name */
    val status: String,
    val importedAt: Long,
)
