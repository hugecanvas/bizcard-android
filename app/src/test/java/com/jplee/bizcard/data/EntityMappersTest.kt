package com.jplee.bizcard.data

import com.jplee.bizcard.data.db.ImportEntity
import com.jplee.bizcard.data.db.SuggestionWithCard
import com.jplee.bizcard.data.db.candidatesColumn
import com.jplee.bizcard.data.db.changes
import com.jplee.bizcard.data.db.preparedForInsert
import com.jplee.bizcard.data.db.preparedForUpdate
import com.jplee.bizcard.data.db.suggestionEntity
import com.jplee.bizcard.data.db.toDomain
import com.jplee.bizcard.data.db.toEntity
import com.jplee.bizcard.data.db.withoutChangedFields
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.CardSuggestion
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.SuggestedField
import com.jplee.bizcard.domain.model.valueOf
import com.jplee.bizcard.domain.model.withSuggested
import org.junit.Assert.assertEquals
import org.junit.Test

class EntityMappersTest {

    private val sample = BusinessCard(
        id = 7,
        name = "김가상",
        company = "(주)샘플테크",
        department = "개발팀",
        jobTitle = "팀장",
        mobile = "010-0000-1234",
        phone = "02-000-1234",
        fax = "02-000-1235",
        email = "sample@example.com",
        website = "www.example.com",
        address = "서울특별시 중구 예시로 1",
        memo = "가상 메모",
        imagePath = "/data/user/0/com.jplee.bizcard/files/cards/sample.jpg",
        sourceUri = "content://example/document/1",
        rawText = "김가상\n(주)샘플테크",
        favorite = true,
        createdAt = 1_000L,
        updatedAt = 2_000L,
        nameEn = "Kim Gasang",
        review = CardReview(setOf(ReviewField.NAME, ReviewField.COMPANY), listOf("김가산", "김기상"), listOf("샘플테그")),
        readVersion = BusinessCard.READING_VERSION,
    )

    @Test
    fun cardToEntity_computesSearchColumns() {
        val entity = sample.toEntity()
        assertEquals("01000001234 020001234 020001235", entity.searchDigits)
        assertEquals("ㄱㄱㅅ ㅈㅅㅍㅌㅋ", entity.searchInitials)
    }

    @Test
    fun cardRoundTrip_preservesAllFields() {
        assertEquals(sample, sample.toEntity().toDomain())
    }

    @Test
    fun cardEntity_ignoresUnknownReviewFieldsAndBlankCandidates() {
        val entity = sample.toEntity().copy(reviewFields = "NAME,SOMETHING_NEW,", nameCandidates = "\n김가산\n", companyCandidates = "")
        assertEquals(CardReview(setOf(ReviewField.NAME), listOf("김가산")), entity.toDomain().review)
        assertEquals("", sample.copy(review = CardReview.NONE).toEntity().reviewFields)
        assertEquals("가 나", candidatesColumn(listOf("가\n나")))
    }

    @Test
    fun suggestion_keepsOnlyFilledFields() {
        assertEquals(null, suggestionEntity(7, emptyMap()))
        assertEquals(null, suggestionEntity(7, mapOf(SuggestedField.NAME to " ")))
        val changes = mapOf(SuggestedField.NAME to "김가산", SuggestedField.JOB_TITLE to "과장")
        assertEquals(changes, suggestionEntity(7, changes)!!.changes())
    }

    @Test
    fun suggestion_keepsAndAppliesEveryField() {
        val changes = SuggestedField.entries.associateWith { "새 ${it.name}" }
        assertEquals(changes, suggestionEntity(7, changes)!!.changes())
        val updated = sample.withSuggested(changes)
        assertEquals(changes, SuggestedField.entries.associateWith { updated.valueOf(it) })
    }

    @Test
    fun suggestion_dropsFieldsChangedByUser() {
        val changes = mapOf(
            SuggestedField.NAME to "김가산", SuggestedField.COMPANY to "(주)새회사", SuggestedField.JOB_TITLE to "과장",
        )
        val suggestion = suggestionEntity(7, changes)!!

        // 이름을 직접 고치면 이름 제안만 사라져요(고친 값이 제안과 달라도).
        val renamed = sample.copy(name = "김나산", updatedAt = 3_000L)
        assertEquals(changes - SuggestedField.NAME, suggestion.withoutChangedFields(sample, renamed)!!.changes())
        // 메모·연락처·즐겨찾기만 바꾸면 그대로예요.
        val memo = sample.copy(memo = "새 메모", mobile = "010-0000-9999", favorite = false, updatedAt = 3_000L)
        assertEquals(suggestion, suggestion.withoutChangedFields(sample, memo))
        // 제안한 칸을 모두 고치면 남는 제안이 없어요.
        val all = renamed.copy(company = "다른 회사", jobTitle = "")
        assertEquals(null, suggestion.withoutChangedFields(sample, all))
    }

    @Test
    fun suggestionWithCard_dropsValuesAlreadyApplied() {
        val changes = mapOf(SuggestedField.NAME to "김가상", SuggestedField.COMPANY to "(주)새회사")
        val row = SuggestionWithCard(suggestionEntity(7, changes)!!, sample.toEntity())
        assertEquals(CardSuggestion(sample, mapOf(SuggestedField.COMPANY to "(주)새회사")), row.toDomain())
        val same = SuggestionWithCard(suggestionEntity(7, mapOf(SuggestedField.NAME to "김가상"))!!, sample.toEntity())
        assertEquals(null, same.toDomain())
    }

    @Test
    fun withSuggested_changesOnlyChosenFieldsAndConfirmsThem() {
        val changed = sample.withSuggested(mapOf(SuggestedField.NAME to "김가산"))
        assertEquals(
            sample.copy(name = "김가산", review = CardReview(setOf(ReviewField.COMPANY), companyCandidates = listOf("샘플테그"))),
            changed,
        )
        assertEquals(sample, sample.withSuggested(emptyMap()))
    }

    @Test
    fun cardToEntity_recomputesSearchColumnsAfterEdit() {
        val edited = sample.copy(name = "이예시", mobile = "010-0000-9999", phone = "", fax = "")
        val entity = edited.toEntity()
        assertEquals("01000009999", entity.searchDigits)
        assertEquals("ㅇㅇㅅ ㅈㅅㅍㅌㅋ", entity.searchInitials)
    }

    @Test
    fun importRoundTrip_preservesAllFields() {
        ImportStatus.entries.forEach { status ->
            val record = ImportRecord(
                sourceUri = "content://example/document/$status",
                lastModified = 123L,
                size = 456L,
                cardId = if (status == ImportStatus.IMPORTED) 7L else null,
                status = status,
                importedAt = 789L,
                displayName = "IMG_$status.jpg",
            )
            assertEquals(record, record.toEntity().toDomain())
            assertEquals("IMG_$status.jpg", record.toEntity().displayName)
        }
    }

    @Test
    fun importEntity_unknownStatusFallsBackToFailed() {
        val entity = ImportEntity("content://example/document/9", 1L, 2L, null, "SOMETHING_ELSE", 3L)
        assertEquals(ImportStatus.FAILED, entity.toDomain().status)
    }

    @Test
    fun preparedForInsert_resetsIdAndKeepsTimes() {
        val prepared = sample.preparedForInsert(now = 9_999L)
        assertEquals(0L, prepared.id)
        assertEquals(1_000L, prepared.createdAt)
        assertEquals(2_000L, prepared.updatedAt)
    }

    @Test
    fun preparedForInsert_fillsZeroTimes() {
        val prepared = sample.copy(createdAt = 0L, updatedAt = 0L).preparedForInsert(now = 9_999L)
        assertEquals(9_999L, prepared.createdAt)
        assertEquals(9_999L, prepared.updatedAt)

        val onlyUpdatedZero = sample.copy(updatedAt = 0L).preparedForInsert(now = 9_999L)
        assertEquals(1_000L, onlyUpdatedZero.createdAt)
        assertEquals(1_000L, onlyUpdatedZero.updatedAt)
    }

    @Test
    fun preparedForUpdate_fillsOnlyZeroUpdatedAt() {
        assertEquals(sample, sample.preparedForUpdate(now = 9_999L))
        val prepared = sample.copy(updatedAt = 0L).preparedForUpdate(now = 9_999L)
        assertEquals(9_999L, prepared.updatedAt)
        assertEquals(sample.id, prepared.id)
        assertEquals(sample.createdAt, prepared.createdAt)
    }
}
