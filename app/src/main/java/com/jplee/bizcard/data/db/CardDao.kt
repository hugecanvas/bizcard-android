package com.jplee.bizcard.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.jplee.bizcard.data.SearchText
import com.jplee.bizcard.domain.CallerCard
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.SuggestedField
import com.jplee.bizcard.domain.model.withSuggested
import kotlinx.coroutines.flow.Flow

@Dao
abstract class CardDao {

    @Query(
        """SELECT id, name, nameEn, company, jobTitle, mobile, phone FROM cards
           WHERE mergedInto IS NULL AND instr(searchDigits, :fragment) > 0""",
    )
    abstract suspend fun callerCandidates(fragment: String): List<CallerCard>

    @Query("SELECT * FROM cards ORDER BY id")
    abstract suspend fun backupCards(): List<CardEntity>

    @Query("SELECT * FROM card_suggestions")
    abstract suspend fun backupSuggestions(): List<SuggestionEntity>

    @Query("SELECT * FROM cards WHERE mergedInto IS NOT NULL ORDER BY id DESC")
    abstract fun observeArchived(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE mergedInto = :owner")
    abstract suspend fun archivedFor(owner: Long): List<CardEntity>

    @Query("UPDATE cards SET mergedInto = :owner WHERE id = :other OR mergedInto = :other")
    abstract suspend fun archiveUnder(other: Long, owner: Long): Int

    @Query("UPDATE cards SET mergedInto = NULL WHERE id = :id AND mergedInto = :owner")
    abstract suspend fun separate(id: Long, owner: Long): Int

    @Query("SELECT * FROM cards WHERE mergedInto IS NULL ORDER BY favorite DESC, createdAt DESC")
    abstract fun observeAll(): Flow<List<CardEntity>>

    /**
     * 통합 검색. 패턴은 모두 `%...%` 형태이고 LIKE 이스케이프 문자는 `\` 예요
     * ([com.jplee.bizcard.data.SearchText.containsPattern]).
     * @param text 일반 텍스트 패턴 (이름/영문 이름/회사/부서/직함/이메일/웹사이트/주소/메모, ASCII 대소문자 무시)
     * @param digits 전화번호 숫자 패턴, 없으면 null
     * @param initials 초성 패턴, 없으면 null
     */
    @Query(
        """
        SELECT * FROM cards
        WHERE mergedInto IS NULL AND (name LIKE :text ESCAPE '\'
           OR nameEn LIKE :text ESCAPE '\'
           OR company LIKE :text ESCAPE '\'
           OR department LIKE :text ESCAPE '\'
           OR jobTitle LIKE :text ESCAPE '\'
           OR email LIKE :text ESCAPE '\'
           OR website LIKE :text ESCAPE '\'
           OR address LIKE :text ESCAPE '\'
           OR memo LIKE :text ESCAPE '\'
           OR (:digits IS NOT NULL AND searchDigits LIKE :digits ESCAPE '\')
           OR (:initials IS NOT NULL AND searchInitials LIKE :initials ESCAPE '\'))
        ORDER BY favorite DESC, createdAt DESC
        """,
    )
    abstract fun search(text: String, digits: String?, initials: String?): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE id = :id AND mergedInto IS NULL")
    abstract fun observeById(id: Long): Flow<CardEntity?>

    @Query("SELECT * FROM cards WHERE id = :id")
    abstract suspend fun getById(id: Long): CardEntity?

    @Insert
    abstract suspend fun insert(card: CardEntity): Long

    @Update
    abstract suspend fun update(card: CardEntity): Int

    /** 카드 전체를 바꾸고, 값이 바뀐 칸의 제안을 지워요(한 트랜잭션). 메모처럼 제안이 없는 칸만 바꾸면 제안은 그대로예요. */
    @Transaction
    open suspend fun updateCard(card: CardEntity) {
        val before = getById(card.id)?.takeIf { it.mergedInto == null }?.toDomain() ?: return
        update(card)
        dropChangedSuggestions(before)
    }

    @Query("DELETE FROM cards WHERE id = :id")
    abstract suspend fun deleteById(id: Long): Int

    @Query("SELECT COUNT(*) FROM cards WHERE mergedInto IS NULL")
    abstract suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM cards WHERE imagePath = :imagePath")
    abstract suspend fun countByImagePath(imagePath: String): Int

    @Query("SELECT DISTINCT imagePath FROM cards WHERE imagePath IS NOT NULL")
    abstract suspend fun referencedImagePaths(): List<String>

    @Query("UPDATE imports SET cardId = NULL WHERE cardId = :cardId")
    abstract suspend fun detachImports(cardId: Long): Int

    /**
     * 명함을 지우고 그 명함을 가리키던 처리 기록의 cardId를 null로 바꿔요 (한 트랜잭션).
     * @return 지운 명함, 없었으면 null
     */
    @Transaction
    open suspend fun deleteAndDetach(id: Long): CardEntity? {
        val card = getById(id) ?: return null
        deleteById(id)
        detachImports(id)
        return card
    }

    /** 사용자 삭제 시에만 병합 보관본까지 함께 처리한다. 원본 폴더에는 접근하지 않는다. */
    @Transaction
    open suspend fun deleteGroup(id: Long): List<CardEntity> {
        val owner = getById(id)?.takeIf { it.mergedInto == null } ?: return emptyList()
        val group = archivedFor(id) + owner
        group.forEach { deleteAndDetach(it.id) }
        return group
    }

    /** 같은 원본(정규화 sourceUri)으로 등록된 명함 중 가장 먼저 만든 것의 id */
    @Query("SELECT id FROM cards WHERE sourceUri = :sourceUri ORDER BY id LIMIT 1")
    abstract suspend fun findIdBySourceUri(sourceUri: String): Long?

    @Upsert
    abstract suspend fun upsertImport(record: ImportEntity)

    /**
     * 스캔 등록: 명함 INSERT(같은 sourceUri 명함이 있으면 그 id 재사용)와 처리 기록 UPSERT(IMPORTED)를 한 트랜잭션으로 해요.
     * 중간에 앱이 종료돼도 "명함만 있고 기록이 없는" 상태가 남지 않아요.
     * @return 저장된(또는 기존) 명함 id
     */
    @Transaction
    open suspend fun registerScanned(card: CardEntity, record: ImportEntity): Long {
        val existing = card.sourceUri?.let { findIdBySourceUri(it) }
        val id = existing ?: insert(card)
        upsertImport(record.copy(cardId = id, status = ImportStatus.IMPORTED.name))
        return id
    }

    /**
     * 다시 인식 결과 저장: OCR이 채우는 열과 검색 보조 열만 바꿔요(메모·즐겨찾기·createdAt·sourceUri는 그대로).
     * 확인이 필요한 칸·후보·읽은 버전은 null이면 그대로 둬요.
     */
    @Query(
        """
        UPDATE cards SET
            name = :name, nameEn = :nameEn, company = :company, department = :department, jobTitle = :jobTitle,
            mobile = :mobile, phone = :phone, fax = :fax, email = :email, website = :website, address = :address,
            rawText = :rawText, imagePath = :imagePath, updatedAt = :updatedAt,
            searchDigits = :searchDigits, searchInitials = :searchInitials,
            reviewFields = COALESCE(:reviewFields, reviewFields),
            nameCandidates = COALESCE(:nameCandidates, nameCandidates),
            companyCandidates = COALESCE(:companyCandidates, companyCandidates),
            readVersion = COALESCE(:readVersion, readVersion)
        WHERE id = :id
        """,
    )
    abstract suspend fun updateOcrColumns(
        id: Long,
        name: String,
        nameEn: String,
        company: String,
        department: String,
        jobTitle: String,
        mobile: String,
        phone: String,
        fax: String,
        email: String,
        website: String,
        address: String,
        rawText: String,
        imagePath: String?,
        updatedAt: Long,
        searchDigits: String,
        searchInitials: String,
        reviewFields: String?,
        nameCandidates: String?,
        companyCandidates: String?,
        readVersion: Int?,
    ): Int

    /**
     * OCR이 채우는 열만 바꾸고([updateOcrColumns]), 맞지 않게 된 제안을 지워요(한 트랜잭션).
     * 사진을 다시 읽었으면([readVersion]이 있으면) 제안은 예전 결과라 모두 지우고, 아니면 값이 바뀐 칸의 제안만 지워요.
     */
    @Transaction
    open suspend fun updateOcr(
        id: Long,
        fields: ParsedCardFields,
        rawText: String,
        imagePath: String?,
        updatedAt: Long,
        review: CardReview?,
        readVersion: Int?,
    ) {
        val before = getById(id)?.takeIf { it.mergedInto == null }?.toDomain() ?: return
        updateOcrColumns(
            id = id,
            name = fields.name,
            nameEn = fields.nameEn,
            company = fields.company,
            department = fields.department,
            jobTitle = fields.jobTitle,
            mobile = fields.mobile,
            phone = fields.phone,
            fax = fields.fax,
            email = fields.email,
            website = fields.website,
            address = fields.address,
            rawText = rawText,
            imagePath = imagePath,
            updatedAt = updatedAt,
            searchDigits = SearchText.searchDigits(fields.mobile, fields.phone, fields.fax),
            searchInitials = SearchText.searchInitials(fields.name, fields.company),
            reviewFields = review?.fieldsColumn(),
            nameCandidates = review?.let { candidatesColumn(it.nameCandidates) },
            companyCandidates = review?.let { candidatesColumn(it.companyCandidates) },
            readVersion = readVersion,
        )
        if (readVersion != null) deleteSuggestion(id) else dropChangedSuggestions(before)
    }

    /** 즐겨찾기 열만 바꿔요. */
    @Query("UPDATE cards SET favorite = :favorite WHERE id = :id")
    abstract suspend fun updateFavorite(id: Long, favorite: Boolean): Int

    /** 확인이 필요한 칸과 후보만 바꿔요. */
    @Query(
        "UPDATE cards SET reviewFields = :reviewFields, nameCandidates = :nameCandidates, " +
            "companyCandidates = :companyCandidates WHERE id = :id",
    )
    abstract suspend fun updateReview(id: Long, reviewFields: String, nameCandidates: String, companyCandidates: String): Int

    // ── 저장된 명함 다시 확인 ──

    @Query("SELECT id FROM cards WHERE mergedInto IS NULL AND readVersion < :version AND (imagePath IS NOT NULL OR sourceUri IS NOT NULL) ORDER BY id")
    abstract suspend fun idsReadBefore(version: Int): List<Long>

    @Query("SELECT COUNT(*) FROM cards WHERE mergedInto IS NULL AND readVersion < :version AND (imagePath IS NOT NULL OR sourceUri IS NOT NULL)")
    abstract fun observeCountReadBefore(version: Int): Flow<Int>

    @Transaction
    @Query("SELECT * FROM card_suggestions WHERE cardId IN (SELECT id FROM cards WHERE mergedInto IS NULL) ORDER BY cardId")
    abstract fun observeSuggestions(): Flow<List<SuggestionWithCard>>

    @Query("SELECT * FROM card_suggestions WHERE cardId = :cardId")
    abstract suspend fun suggestion(cardId: Long): SuggestionEntity?

    @Upsert
    abstract suspend fun upsertSuggestion(suggestion: SuggestionEntity)

    @Query("DELETE FROM card_suggestions WHERE cardId = :cardId")
    abstract suspend fun deleteSuggestion(cardId: Long): Int

    @Query("UPDATE cards SET readVersion = :version WHERE id = :id")
    abstract suspend fun updateReadVersion(id: Long, version: Int): Int

    /** 다시 확인했다는 표시와 제안을 함께 저장해요. 명함 값은 바꾸지 않아요. 그 사이 지워진 명함이면 아무것도 하지 않아요. */
    @Transaction
    open suspend fun saveRecheck(cardId: Long, suggestion: SuggestionEntity?, version: Int) {
        if (updateReadVersion(cardId, version) == 0) return
        if (suggestion == null) deleteSuggestion(cardId) else upsertSuggestion(suggestion)
    }

    /**
     * 고른 제안만 명함에 적용하고 그 제안을 지워요(모두 한 트랜잭션). 고르지 않은 칸과 제안은 그대로예요.
     * @return 바꾼 칸의 수
     */
    @Transaction
    open suspend fun applySuggestions(selected: Map<Long, Set<SuggestedField>>, now: Long): Int {
        var applied = 0
        for ((cardId, fields) in selected) {
            val changes = suggestion(cardId)?.changes() ?: continue
            val card = getById(cardId)?.takeIf { it.mergedInto == null }?.toDomain() ?: continue
            val chosen = changes.filterKeys { it in fields }
            if (chosen.isEmpty()) continue
            update(card.withSuggested(chosen).copy(updatedAt = now).toEntity())
            val rest = suggestionEntity(cardId, changes - chosen.keys)
            if (rest == null) deleteSuggestion(cardId) else upsertSuggestion(rest)
            applied += chosen.size
        }
        return applied
    }

    @Transaction
    open suspend fun deleteSuggestions(cardIds: Set<Long>) {
        cardIds.forEach { deleteSuggestion(it) }
    }

    /** 명함이 [before]에서 바뀐 뒤에 불러요. 값이 바뀐 칸의 제안을 지워요. */
    private suspend fun dropChangedSuggestions(before: BusinessCard) {
        val suggestion = suggestion(before.id) ?: return
        val after = getById(before.id)?.toDomain() ?: return
        val rest = suggestion.withoutChangedFields(before, after)
        if (rest == null) deleteSuggestion(before.id) else upsertSuggestion(rest)
    }
}
