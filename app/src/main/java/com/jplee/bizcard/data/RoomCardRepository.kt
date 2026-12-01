package com.jplee.bizcard.data

import com.jplee.bizcard.data.db.CardDao
import com.jplee.bizcard.data.db.ImportDao
import com.jplee.bizcard.data.db.candidatesColumn
import com.jplee.bizcard.data.db.fieldsColumn
import com.jplee.bizcard.data.db.preparedForInsert
import com.jplee.bizcard.data.db.preparedForUpdate
import com.jplee.bizcard.data.db.suggestionEntity
import com.jplee.bizcard.data.db.toDomain
import com.jplee.bizcard.data.db.toEntity
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.CardSuggestion
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.domain.model.SuggestedField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Room 기반 앱 자체 전화번호부. 기본 주소록(ContactsContract)은 쓰지 않아요.
 * @param cardsDir 명함 이미지 사본 폴더(filesDir/cards). 메인 스레드 디스크 접근을 피하려고 필요할 때 구해요.
 */
class RoomCardRepository(
    private val cardDao: CardDao,
    private val importDao: ImportDao,
    private val cardsDir: () -> File,
    private val clock: () -> Long = System::currentTimeMillis,
) : CardRepository {

    override fun observeCards(query: String, sortOrder: SortOrder, favoritesFirst: Boolean): Flow<List<BusinessCard>> {
        val search = SearchText.classify(query)
        val source = if (search == null) {
            cardDao.observeAll()
        } else {
            cardDao.search(search.textPattern, search.digitsPattern, search.initialsPattern)
        }
        return source
            .map { entities -> CardOrdering.sort(entities.map { it.toDomain() }, sortOrder, favoritesFirst) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
    }

    override fun observeCard(id: Long): Flow<BusinessCard?> =
        cardDao.observeById(id).map { it?.toDomain() }.distinctUntilChanged()

    override suspend fun getCard(id: Long): BusinessCard? = cardDao.getById(id)?.toDomain()

    override suspend fun insertCard(card: BusinessCard): Long =
        cardDao.insert(card.preparedForInsert(clock()).toEntity())

    override suspend fun updateCard(card: BusinessCard) {
        cardDao.update(card.preparedForUpdate(clock()).toEntity())
    }

    override suspend fun deleteCard(id: Long) {
        val deleted = cardDao.deleteAndDetach(id) ?: return
        val imagePath = deleted.imagePath ?: return
        // 다른 명함이 같은 이미지를 쓰고 있으면 파일은 남겨요.
        if (cardDao.countByImagePath(imagePath) > 0) return
        withContext(Dispatchers.IO) {
            CardImageFiles.deleteIfInside(cardsDir(), imagePath)
        }
    }

    override suspend fun cardCount(): Int = cardDao.count()

    override suspend fun findImport(sourceUri: String): ImportRecord? = importDao.find(sourceUri)?.toDomain()

    override suspend fun recordImport(record: ImportRecord) {
        importDao.upsert(record.toEntity())
    }

    override suspend fun allImports(): List<ImportRecord> = importDao.all().map { it.toDomain() }

    /** 명함 INSERT(같은 sourceUri 명함이 있으면 재사용)와 IMPORTED 기록을 한 트랜잭션으로 저장해요. */
    override suspend fun registerScannedCard(card: BusinessCard, record: ImportRecord): Long =
        cardDao.registerScanned(card.preparedForInsert(clock()).toEntity(), record.toEntity())

    /** OCR이 채우는 열(+검색 보조 열)만 UPDATE해요. 메모·즐겨찾기·createdAt·sourceUri는 그대로예요. */
    override suspend fun updateOcrFields(
        id: Long,
        fields: ParsedCardFields,
        rawText: String,
        imagePath: String?,
        updatedAt: Long,
        review: CardReview?,
        readVersion: Int?,
    ) {
        cardDao.updateOcrColumns(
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
            updatedAt = if (updatedAt > 0) updatedAt else clock(),
            searchDigits = SearchText.searchDigits(fields.mobile, fields.phone, fields.fax),
            searchInitials = SearchText.searchInitials(fields.name, fields.company),
            reviewFields = review?.fieldsColumn(),
            nameCandidates = review?.let { candidatesColumn(it.nameCandidates) },
            companyCandidates = review?.let { candidatesColumn(it.companyCandidates) },
            readVersion = readVersion,
        )
    }

    /** 확인이 필요한 칸과 후보 열만 UPDATE해요. */
    override suspend fun setReview(id: Long, review: CardReview) {
        cardDao.updateReview(
            id = id,
            reviewFields = review.fieldsColumn(),
            nameCandidates = candidatesColumn(review.nameCandidates),
            companyCandidates = candidatesColumn(review.companyCandidates),
        )
    }

    override suspend fun cardIdsToRecheck(): List<Long> = cardDao.idsReadBefore(BusinessCard.READING_VERSION)

    override fun observeRecheckCount(): Flow<Int> =
        cardDao.observeCountReadBefore(BusinessCard.READING_VERSION).distinctUntilChanged()

    override fun observeSuggestions(): Flow<List<CardSuggestion>> = cardDao.observeSuggestions()
        .map { rows -> rows.mapNotNull { it.toDomain() } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    override suspend fun saveRecheck(cardId: Long, changes: Map<SuggestedField, String>) =
        cardDao.saveRecheck(cardId, suggestionEntity(cardId, changes), BusinessCard.READING_VERSION)

    override suspend fun applySuggestions(selected: Map<Long, Set<SuggestedField>>): Int =
        cardDao.applySuggestions(selected, clock())

    override suspend fun dismissSuggestions(cardIds: Set<Long>) = cardDao.deleteSuggestions(cardIds)

    /** 즐겨찾기 열만 UPDATE해요. */
    override suspend fun setFavorite(id: Long, favorite: Boolean) {
        cardDao.updateFavorite(id, favorite)
    }

    /** 명함 아님/실패 기록을 최근 처리 순으로 관찰해요(Room Flow라 기록이 바뀌면 다시 내보내요). */
    override fun observeUnrecognizedImports(): Flow<List<ImportRecord>> =
        importDao.observeUnrecognized()
            .map { entities -> entities.map { it.toDomain() } }
            .distinctUntilChanged()

    /**
     * 이번 폴더 목록에 없는 파일의 명함 아님·실패 기록(cardId 없음)을 한 트랜잭션으로 지워요.
     * 지운 명함의 기록(IMPORTED, cardId 없음)은 남겨요.
     */
    override suspend fun pruneUnrecognizedImports(presentKeys: Set<String>): Int =
        importDao.pruneUnrecognized(presentKeys)
}
