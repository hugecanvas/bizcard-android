package com.jplee.bizcard.data

import androidx.room.withTransaction
import com.jplee.bizcard.data.db.BizCardDatabase
import com.jplee.bizcard.data.db.toDomain
import com.jplee.bizcard.data.db.toEntity
import com.jplee.bizcard.domain.DuplicateCards
import com.jplee.bizcard.domain.MergeField
import com.jplee.bizcard.domain.model.BusinessCard
import kotlinx.coroutines.flow.map

internal data class ArchivedCard(val card: BusinessCard, val owner: Long)

internal class CardMerges(private val db: BizCardDatabase) {
    private val dao = db.cardDao()

    fun archived() = dao.observeArchived().map { rows ->
        rows.map { ArchivedCard(it.toDomain(), requireNotNull(it.mergedInto)) }
    }

    // 비교 화면이 열린 뒤 다른 작업이 어느 한쪽을 바꿨으면 다시 선택하게 한다.
    suspend fun merge(
        keep: BusinessCard,
        other: BusinessCard,
        useOther: Set<MergeField>,
    ): Boolean = db.withTransaction {
        if (DuplicateCards.find(listOf(keep, other)).isEmpty()) return@withTransaction false
        for (expected in listOf(keep, other)) {
            val current = dao.getById(expected.id) ?: return@withTransaction false
            if (current.mergedInto != null || current.toDomain() != expected) return@withTransaction false
        }
        val merged = DuplicateCards.merged(keep, other, useOther, System.currentTimeMillis())
        dao.updateCard(merged.toEntity())
        // 기존에 합친 사진도 루트에 직접 연결해 병합 관계가 여러 단계로 쌓이지 않게 한다.
        // 원본 행과 imports의 연결을 보존하므로 강제 재스캔도 같은 사진을 추가하지 않는다.
        check(dao.archiveUnder(other.id, keep.id) > 0)
        true
    }

    suspend fun separate(item: ArchivedCard): Boolean = dao.separate(item.card.id, item.owner) == 1
}
