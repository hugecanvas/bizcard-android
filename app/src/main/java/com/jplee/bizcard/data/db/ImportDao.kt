package com.jplee.bizcard.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class ImportDao {

    @Query("SELECT * FROM imports WHERE sourceUri = :sourceUri LIMIT 1")
    abstract suspend fun find(sourceUri: String): ImportEntity?

    @Upsert
    abstract suspend fun upsert(record: ImportEntity)

    @Query("SELECT * FROM imports ORDER BY importedAt DESC")
    abstract suspend fun all(): List<ImportEntity>

    /** 명함으로 등록되지 않은 기록(명함 아님, 실패)을 최근 처리 순으로 관찰해요. */
    @Query("SELECT * FROM imports WHERE status IN ('NOT_A_CARD', 'FAILED') ORDER BY importedAt DESC")
    abstract fun observeUnrecognized(): Flow<List<ImportEntity>>

    /** 정리 후보: 명함과 연결되지 않은 "명함 아님·처리 실패" 기록의 키 (IMPORTED는 절대 포함하지 않아요) */
    @Query("SELECT sourceUri FROM imports WHERE status IN ('NOT_A_CARD', 'FAILED') AND cardId IS NULL")
    abstract suspend fun unlinkedUnrecognizedKeys(): List<String>

    /** [keys] 중 명함과 연결되지 않은 "명함 아님·처리 실패" 기록만 지워요. IMPORTED 기록은 조건으로 한 번 더 막아요. */
    @Query(
        "DELETE FROM imports WHERE sourceUri IN (:keys) AND status IN ('NOT_A_CARD', 'FAILED') AND cardId IS NULL",
    )
    abstract suspend fun deleteUnlinkedUnrecognized(keys: List<String>): Int

    /**
     * 폴더에 없는 파일의 "명함 아님·처리 실패" 기록을 한 트랜잭션으로 지워요.
     * 사용자가 지운 명함의 기록(IMPORTED, cardId 없음)은 지우지 않아요(일반 스캔에서 되살아나지 않게).
     * 폴더 파일 수가 SQLite 변수 한도(API 26의 999개)를 넘을 수 있어, 폴더 목록 대신 정리 후보(보통 몇 건)를
     * 읽어 [ImportPruning.staleKeys]로 고른 뒤 나눠 지워요.
     * @return 지운 기록 수
     */
    @Transaction
    open suspend fun pruneUnrecognized(presentKeys: Set<String>): Int {
        val stale = ImportPruning.staleKeys(unlinkedUnrecognizedKeys(), presentKeys)
        return ImportPruning.batches(stale).sumOf { deleteUnlinkedUnrecognized(it) }
    }
}

/** 처리 기록 정리 규칙 (순수 로직, JVM 단위 테스트 대상) */
internal object ImportPruning {

    /** 한 번의 DELETE에 넣을 키 수. SQLite 기본 변수 한도(999)보다 작게 잡아요. */
    const val MAX_KEYS_PER_DELETE = 500

    /** 정리 후보 중 이번 폴더 목록에 없는 키 (순서 유지, 중복 제거) */
    fun staleKeys(candidates: List<String>, presentKeys: Set<String>): List<String> =
        candidates.filter { it !in presentKeys }.distinct()

    fun batches(keys: List<String>, size: Int = MAX_KEYS_PER_DELETE): List<List<String>> =
        if (keys.isEmpty()) emptyList() else keys.chunked(size)
}
