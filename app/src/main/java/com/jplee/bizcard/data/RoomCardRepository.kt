package com.jplee.bizcard.data

import com.jplee.bizcard.data.db.CardDao
import com.jplee.bizcard.data.db.ImportDao
import com.jplee.bizcard.data.db.preparedForInsert
import com.jplee.bizcard.data.db.preparedForUpdate
import com.jplee.bizcard.data.db.toDomain
import com.jplee.bizcard.data.db.toEntity
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.SortOrder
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

    override fun observeCards(query: String, sortOrder: SortOrder): Flow<List<BusinessCard>> {
        val search = SearchText.classify(query)
        val source = if (search == null) {
            cardDao.observeAll()
        } else {
            cardDao.search(search.textPattern, search.digitsPattern, search.initialsPattern)
        }
        return source
            .map { entities -> CardOrdering.sort(entities.map { it.toDomain() }, sortOrder) }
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
}
