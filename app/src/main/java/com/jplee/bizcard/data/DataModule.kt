package com.jplee.bizcard.data

import android.content.Context
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.domain.model.AppSettings
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.SortOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * [임시 구현 - data 담당이 Room/DataStore 구현으로 교체해요]
 * UI 개발이 먼저 진행될 수 있도록 가상의 샘플 명함이 들어 있는 메모리 저장소를 제공해요.
 */
object DataModule {
    fun provideCardRepository(context: Context): CardRepository = InMemoryCardRepository()
    fun provideSettingsRepository(context: Context): SettingsRepository = InMemorySettingsRepository()
}

private class InMemoryCardRepository : CardRepository {
    private val cards = MutableStateFlow(
        listOf(
            BusinessCard(
                id = 1, name = "김가상", company = "(주)샘플테크", department = "개발팀", jobTitle = "팀장",
                mobile = "010-1234-5678", phone = "02-123-4567", fax = "02-123-4568",
                email = "sample@example.com", website = "www.example.com",
                address = "서울특별시 중구 예시로 1",
            ),
            BusinessCard(
                id = 2, name = "이예시", company = "예시상사", jobTitle = "과장",
                mobile = "010-9876-5432", email = "test@example.org",
            ),
        ),
    )
    private val imports = MutableStateFlow<Map<String, ImportRecord>>(emptyMap())

    override fun observeCards(query: String, sortOrder: SortOrder): Flow<List<BusinessCard>> =
        cards.map { list ->
            val q = query.trim()
            val digits = PhoneNumbers.digitsOnly(q)
            list.filter { c ->
                q.isEmpty() ||
                    listOf(c.name, c.company, c.department, c.jobTitle, c.email, c.address, c.memo)
                        .any { it.contains(q, ignoreCase = true) } ||
                    (digits.isNotEmpty() &&
                        listOf(c.mobile, c.phone, c.fax).any { PhoneNumbers.digitsOnly(it).contains(digits) })
            }.let { filtered ->
                when (sortOrder) {
                    SortOrder.NAME -> filtered.sortedBy { it.displayName }
                    SortOrder.RECENT -> filtered.sortedByDescending { it.createdAt }
                }
            }
        }

    override fun observeCard(id: Long): Flow<BusinessCard?> = cards.map { list -> list.find { it.id == id } }

    override suspend fun getCard(id: Long): BusinessCard? = cards.value.find { it.id == id }

    override suspend fun insertCard(card: BusinessCard): Long {
        val newId = (cards.value.maxOfOrNull { it.id } ?: 0) + 1
        cards.update { it + card.copy(id = newId) }
        return newId
    }

    override suspend fun updateCard(card: BusinessCard) {
        cards.update { list -> list.map { if (it.id == card.id) card else it } }
    }

    override suspend fun deleteCard(id: Long) {
        cards.update { list -> list.filterNot { it.id == id } }
    }

    override suspend fun cardCount(): Int = cards.value.size

    override suspend fun findImport(sourceUri: String): ImportRecord? = imports.value[sourceUri]

    override suspend fun recordImport(record: ImportRecord) {
        imports.update { it + (record.sourceUri to record) }
    }

    override suspend fun allImports(): List<ImportRecord> = imports.value.values.toList()
}

private class InMemorySettingsRepository : SettingsRepository {
    private val state = MutableStateFlow(AppSettings())
    override val settings: Flow<AppSettings> = state
    override suspend fun current(): AppSettings = state.value
    override suspend fun setFolderUri(uri: String?) = state.update { it.copy(folderUri = uri) }
    override suspend fun setSortOrder(order: SortOrder) = state.update { it.copy(sortOrder = order) }
    override suspend fun setLastScanAt(timestamp: Long) = state.update { it.copy(lastScanAt = timestamp) }
}
