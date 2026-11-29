package com.jplee.bizcard.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 폴더 이미지 처리 기록 테이블. [com.jplee.bizcard.domain.model.ImportRecord]와 1:1.
 * 명함이 지워져도 행은 남기고 cardId만 null로 바꿔 일반 스캔 때 재등록되지 않게 해요.
 * sourceUri는 tree와 무관한 정규화 document URI예요(DB v2부터, [Migrations.MIGRATION_1_2]).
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
    /** 사용자에게 보여줄 파일 이름 (v2에서 추가, 예전 기록은 문서 id에서 채우거나 "") */
    @ColumnInfo(defaultValue = "''") val displayName: String = "",
)
