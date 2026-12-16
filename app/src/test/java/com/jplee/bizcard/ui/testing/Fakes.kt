package com.jplee.bizcard.ui.testing

import android.net.Uri
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.CardScanner
import com.jplee.bizcard.domain.FolderManager
import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.domain.model.AppSettings
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardSuggestion
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.RecheckState
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.domain.model.SuggestedField
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/* 화면 모델 단위 테스트용 가짜 구현. 데이터는 모두 가상의 값이에요. */

fun sampleCard(id: Long = 1, favorite: Boolean = false, imagePath: String? = null) = BusinessCard(
    id = id,
    name = "김가상",
    company = "(주)샘플테크",
    mobile = "010-0000-1234",
    email = "sample@example.com",
    imagePath = imagePath,
    sourceUri = "content://com.android.externalstorage.documents/document/primary%3APictures%2Fsample$id.jpg",
    favorite = favorite,
    createdAt = 100L,
)

fun importRecord(uri: String, status: ImportStatus, cardId: Long? = null, displayName: String = "") =
    ImportRecord(sourceUri = uri, lastModified = 0L, size = 0L, cardId = cardId, status = status, importedAt = 1L, displayName = displayName)

class FakeCardRepository(initial: List<BusinessCard> = emptyList()) : CardRepository {
    val cards = MutableStateFlow(initial)
    val imports = MutableStateFlow<List<ImportRecord>>(emptyList())
    val updateCalls = mutableListOf<BusinessCard>()
    val favoriteCalls = mutableListOf<Pair<Long, Boolean>>()
    val deleted = mutableListOf<Long>()
    var deleteError: Throwable? = null

    override fun observeCards(query: String, sortOrder: SortOrder, favoritesFirst: Boolean): Flow<List<BusinessCard>> =
        cards.map { list ->
            list.filter { query.isBlank() || it.name.contains(query) }.sortedByDescending { favoritesFirst && it.favorite }
        }

    /** 바뀔 값이 있는 명함(다시 확인) */
    val suggestions = MutableStateFlow<List<CardSuggestion>>(emptyList())
    val recheckCount = MutableStateFlow(0)
    val appliedSuggestions = mutableListOf<Map<Long, Set<SuggestedField>>>()
    val dismissedSuggestions = mutableListOf<Set<Long>>()
    var suggestionError: Throwable? = null

    override fun observeSuggestions(): Flow<List<CardSuggestion>> = suggestions

    override fun observeRecheckCount(): Flow<Int> = recheckCount

    override suspend fun applySuggestions(selected: Map<Long, Set<SuggestedField>>): Int {
        suggestionError?.let { throw it }
        appliedSuggestions += selected
        suggestions.update { list ->
            list.mapNotNull { item ->
                val rest = item.changes - selected[item.card.id].orEmpty()
                if (rest.isEmpty()) null else item.copy(changes = rest)
            }
        }
        return selected.values.sumOf { it.size }
    }

    override suspend fun dismissSuggestions(cardIds: Set<Long>) {
        suggestionError?.let { throw it }
        dismissedSuggestions += cardIds
        suggestions.update { list -> list.filterNot { it.card.id in cardIds } }
    }

    override fun observeCard(id: Long): Flow<BusinessCard?> = cards.map { list -> list.find { it.id == id } }

    override suspend fun getCard(id: Long): BusinessCard? = cards.value.find { it.id == id }
    override suspend fun referencedImagePaths(): Set<String> = cards.value.mapNotNull { it.imagePath }.toSet()

    override suspend fun insertCard(card: BusinessCard): Long {
        val id = (cards.value.maxOfOrNull { it.id } ?: 0L) + 1
        cards.update { it + card.copy(id = id) }
        return id
    }

    override suspend fun updateCard(card: BusinessCard) {
        updateCalls += card
        cards.update { list -> list.map { if (it.id == card.id) card else it } }
    }

    override suspend fun deleteCard(id: Long) {
        deleteError?.let { throw it }
        deleted += id
        cards.update { list -> list.filterNot { it.id == id } }
    }

    override suspend fun cardCount(): Int = cards.value.size

    override suspend fun findImport(sourceUri: String): ImportRecord? = imports.value.find { it.sourceUri == sourceUri }

    override suspend fun recordImport(record: ImportRecord) {
        imports.update { list -> list.filterNot { it.sourceUri == record.sourceUri } + record }
    }

    override suspend fun allImports(): List<ImportRecord> = imports.value

    override suspend fun setFavorite(id: Long, favorite: Boolean) {
        favoriteCalls += id to favorite
        cards.update { list -> list.map { if (it.id == id) it.copy(favorite = favorite) else it } }
    }
    // observeUnrecognizedImports는 계약의 기본 구현(한 번만 내보냄)을 그대로 써요.
}

class FakeSettingsRepository(initial: AppSettings = AppSettings(folderUri = "content://tree/primary%3APictures%2F명함")) :
    SettingsRepository {
    val state = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> = state
    override suspend fun current(): AppSettings = state.value
    override suspend fun setFolderUri(uri: String?) = state.update { it.copy(folderUri = uri) }
    override suspend fun setSortOrder(order: SortOrder) = state.update { it.copy(sortOrder = order) }
    override suspend fun setCallerIdEnabled(enabled: Boolean) = state.update { it.copy(callerIdEnabled = enabled) }
    override suspend fun setLastScanAt(timestamp: Long) = state.update { it.copy(lastScanAt = timestamp) }
}

class FakeFolderManager(var accessible: Boolean = true) : FolderManager {
    override suspend fun setFolder(treeUri: Uri) = Unit
    override fun hasAccess(treeUri: String?): Boolean = accessible && treeUri != null
    override fun displayName(treeUri: String?): String? = treeUri?.let { "명함" }
}

class FakeCardScanner : CardScanner {
    val mutableState = MutableStateFlow<ScanState>(ScanState.Idle)
    override val state: StateFlow<ScanState> = mutableState

    /** requestScan(force) 호출 기록 */
    val requests = mutableListOf<Boolean>()
    val reprocessCalls = mutableListOf<Long>()
    var reprocessBehavior: suspend (Long) -> Boolean = { true }

    override suspend fun scanNow(force: Boolean): ScanSummary = ScanSummary()
    override fun requestScan(force: Boolean) {
        requests += force
    }

    override suspend fun reprocess(cardId: Long): Boolean {
        reprocessCalls += cardId
        return reprocessBehavior(cardId)
    }

    override fun schedulePeriodicScan() = Unit

    override val recheckState = MutableStateFlow<RecheckState>(RecheckState.Idle)
    var recheckStarts = 0
    var recheckStops = 0

    override fun startRecheck() {
        recheckStarts++
    }

    override fun stopRecheck() {
        recheckStops++
    }
}
