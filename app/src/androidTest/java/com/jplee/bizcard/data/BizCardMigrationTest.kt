package com.jplee.bizcard.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jplee.bizcard.data.db.BizCardDatabase
import com.jplee.bizcard.data.db.suggestionEntity
import com.jplee.bizcard.data.db.toDomain
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.SuggestedField
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 기기에서 도는 Room 마이그레이션 테스트 (v1 → v3, v2 → v3). JVM에는 SQLite가 없어 여기서 확인해요.
 * 실행: gradle-locked.ps1 connectedDebugAndroidTest (에뮬레이터/기기 필요, Checker 담당)
 * v1 스키마 SQL은 DB v1 빌드에서 Room이 생성한 BizCardDatabase_Impl의 createAllTables와 같아요.
 * 가상 데이터만 써요.
 */
@RunWith(AndroidJUnit4::class)
class BizCardMigrationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dbName = "migration-test.db"

    private val authority = "com.android.externalstorage.documents"
    private val cards = "primary%3APictures%2F%EB%AA%85%ED%95%A8"
    private val underCards = "content://$authority/tree/$cards/document/$cards%2Fa.jpg"
    private val underPictures = "content://$authority/tree/primary%3APictures/document/$cards%2Fa.jpg"
    private val key = "content://$authority/document/$cards%2Fa.jpg"

    @Before
    fun setUp() {
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    private fun createVersion1() {
        val file = context.getDatabasePath(dbName).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `cards` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                    "`company` TEXT NOT NULL, `department` TEXT NOT NULL, `jobTitle` TEXT NOT NULL, `mobile` TEXT NOT NULL, " +
                    "`phone` TEXT NOT NULL, `fax` TEXT NOT NULL, `email` TEXT NOT NULL, `website` TEXT NOT NULL, " +
                    "`address` TEXT NOT NULL, `memo` TEXT NOT NULL, `imagePath` TEXT, `sourceUri` TEXT, `rawText` TEXT NOT NULL, " +
                    "`favorite` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                    "`searchDigits` TEXT NOT NULL, `searchInitials` TEXT NOT NULL)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_cards_name` ON `cards` (`name`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_cards_createdAt` ON `cards` (`createdAt`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `imports` (`sourceUri` TEXT NOT NULL, `lastModified` INTEGER NOT NULL, " +
                    "`size` INTEGER NOT NULL, `cardId` INTEGER, `status` TEXT NOT NULL, `importedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`sourceUri`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_imports_cardId` ON `imports` (`cardId`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '19ef9cae886a26f39f57f7d28fe05a80')",
            )
            db.execSQL(
                "INSERT INTO cards (id, name, company, department, jobTitle, mobile, phone, fax, email, website, address, memo, " +
                    "imagePath, sourceUri, rawText, favorite, createdAt, updatedAt, searchDigits, searchInitials) VALUES " +
                    "(1, '김가상', '(주)샘플테크', '', '', '010-0000-1234', '', '', 'sample@example.com', '', '', '메모', " +
                    "NULL, ?, '', 1, 10, 20, '01000001234', 'ㄱㄱㅅ ㅅㅍㅌㅋ')",
                arrayOf(underCards),
            )
            db.execSQL(
                "INSERT INTO imports VALUES (?, 1, 2, 1, 'IMPORTED', 100)",
                arrayOf(underCards),
            )
            db.execSQL(
                "INSERT INTO imports VALUES (?, 1, 2, NULL, 'FAILED', 900)",
                arrayOf(underPictures),
            )
            db.version = 1
        }
    }

    /** v1.1.0이 만든 DB(v2)와 같은 구조 */
    private fun createVersion2() {
        createVersion1()
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(dbName), null).use { db ->
            db.execSQL("ALTER TABLE `imports` ADD COLUMN `displayName` TEXT NOT NULL DEFAULT ''")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_cards_sourceUri` ON `cards` (`sourceUri`)")
            db.version = 2
        }
    }

    private val oldCard = BusinessCard(
        id = 1, name = "김가상", company = "(주)샘플테크", mobile = "010-0000-1234", email = "sample@example.com", memo = "메모",
        sourceUri = underCards, favorite = true, createdAt = 10, updatedAt = 20,
    )

    @Test
    fun migrate2To3_keepsEveryCardValueAndAddsEmptyColumns() = runBlocking {
        createVersion2()

        val database = BizCardDatabase.create(context, dbName)
        try {
            val dao = database.cardDao()
            assertEquals(oldCard, dao.getById(1)!!.toDomain())
            assertEquals("01000001234", dao.getById(1)!!.searchDigits)
            assertEquals(2, database.importDao().all().size)
            // 예전 방식으로 읽은 명함이라 다시 확인할 수 있지만, 스스로 바뀌지는 않아요.
            assertEquals(listOf(1L), dao.idsReadBefore(BusinessCard.READING_VERSION))
            assertEquals(0, dao.observeSuggestions().first().size)
        } finally {
            database.close()
        }
    }

    @Test
    fun suggestions_changeOnlyWhatUserChoseAndDisappearWithCard() = runBlocking {
        createVersion2()

        val database = BizCardDatabase.create(context, dbName)
        try {
            val dao = database.cardDao()
            val changes = mapOf(
                SuggestedField.NAME to "김가산", SuggestedField.NAME_EN to "Kim Gasan", SuggestedField.COMPANY to "(주)새회사",
            )
            dao.updateReview(1, "NAME", "김가산", "")
            val reviewed = oldCard.copy(review = CardReview(setOf(ReviewField.NAME), listOf("김가산")))

            dao.saveRecheck(1, suggestionEntity(1, changes), BusinessCard.READING_VERSION)
            val checked = reviewed.copy(readVersion = BusinessCard.READING_VERSION)
            assertEquals("제안을 저장해도 명함 값은 그대로예요", checked, dao.getById(1)!!.toDomain())
            assertEquals(0, dao.observeCountReadBefore(BusinessCard.READING_VERSION).first())
            assertEquals(changes, dao.observeSuggestions().first().single().toDomain()!!.changes)

            val chosen = setOf(SuggestedField.NAME, SuggestedField.NAME_EN)
            assertEquals(2, dao.applySuggestions(mapOf(1L to chosen, 99L to chosen), now = 30))
            assertEquals(
                checked.copy(name = "김가산", nameEn = "Kim Gasan", review = CardReview.NONE, updatedAt = 30),
                dao.getById(1)!!.toDomain(),
            )
            assertEquals("초성 검색도 새 이름으로", "ㄱㄱㅅ ㅈㅅㅍㅌㅋ", dao.getById(1)!!.searchInitials)
            assertEquals(listOf(1L), dao.search("%gasan%", null, null).first().map { it.id })
            assertEquals(
                mapOf(SuggestedField.COMPANY to "(주)새회사"),
                dao.observeSuggestions().first().single().toDomain()!!.changes,
            )

            dao.saveRecheck(99, suggestionEntity(99, changes), BusinessCard.READING_VERSION) // 지워진 명함
            assertEquals(1, dao.observeSuggestions().first().size)
            dao.deleteAndDetach(1)
            assertEquals("명함을 지우면 제안도 지워져요", 0, dao.observeSuggestions().first().size)
        } finally {
            database.close()
        }
    }

    @Test
    fun suggestions_disappearWhenUserEditsOrCardIsReadAgain() = runBlocking {
        val database = BizCardDatabase.create(context, dbName)
        try {
            val dao = database.cardDao()
            val repository = RoomCardRepository(dao, database.importDao(), { context.filesDir })
            val changes = mapOf(
                SuggestedField.NAME to "김가산", SuggestedField.COMPANY to "(주)새회사", SuggestedField.JOB_TITLE to "과장",
            )
            suspend fun left() = repository.observeSuggestions().first().singleOrNull()?.changes

            val id = repository.insertCard(oldCard.copy(id = 0))
            repository.saveRecheck(id, changes)
            assertEquals(changes, left())

            // 메모만 고치거나 즐겨찾기를 바꾸면 제안은 그대로예요.
            repository.updateCard(repository.getCard(id)!!.copy(memo = "새 메모", updatedAt = 30))
            repository.setFavorite(id, false)
            assertEquals(changes, left())

            // 이름을 다른 값으로 고치면 예전 이름 제안이 다시 나타나지 않아요.
            repository.updateCard(repository.getCard(id)!!.copy(name = "김나산", updatedAt = 40))
            assertEquals(changes - SuggestedField.NAME, left())
            assertEquals("김나산", repository.getCard(id)!!.name)

            // 사진을 다시 읽지 않고 값만 정리하면 바뀐 칸의 제안만 지워요.
            val fields = com.jplee.bizcard.domain.model.ParsedCardFields(name = "김나산", company = "(주)정리한회사")
            repository.updateOcrFields(id, fields, "원문", null, 50)
            assertEquals(mapOf(SuggestedField.JOB_TITLE to "과장"), left())

            // 다시 인식하면 예전 제안을 모두 지워요(값이 그대로여도).
            repository.updateOcrFields(id, fields, "원문", null, 60, CardReview.NONE, BusinessCard.READING_VERSION)
            assertEquals(null, left())
            assertEquals(null, dao.suggestion(id))
            assertEquals("새 메모", repository.getCard(id)!!.memo)

            repository.updateCard(oldCard.copy(id = 999)) // 없는 명함은 아무 일도 하지 않아요.
            assertEquals(1, repository.cardCount())
        } finally {
            database.close()
        }
    }

    @Test
    fun updateOcrColumns_keepsReviewWhenNotGiven() = runBlocking {
        val database = BizCardDatabase.create(context, dbName)
        try {
            val repository = RoomCardRepository(database.cardDao(), database.importDao(), { context.filesDir })
            val review = CardReview(setOf(ReviewField.COMPANY), listOf("가"), listOf("나", "다"))
            val id = repository.insertCard(oldCard.copy(id = 0, review = review, readVersion = 1))
            val fields = com.jplee.bizcard.domain.model.ParsedCardFields(name = "김가산", nameEn = "Kim Gasan")

            repository.updateOcrFields(id, fields, "원문", null, 50)
            val kept = repository.getCard(id)!!
            assertEquals(listOf("김가산", "Kim Gasan", "원문", "메모"), listOf(kept.name, kept.nameEn, kept.rawText, kept.memo))
            assertEquals(review, kept.review)
            assertEquals(1, kept.readVersion)

            repository.updateOcrFields(id, fields, "원문", null, 60, CardReview.NONE, BusinessCard.READING_VERSION)
            assertEquals(CardReview.NONE, repository.getCard(id)!!.review)
            assertEquals(BusinessCard.READING_VERSION, repository.getCard(id)!!.readVersion)

            repository.setReview(id, review)
            assertEquals(review, repository.getCard(id)!!.review)
        } finally {
            database.close()
        }
    }

    @Test
    fun migrate1To3_normalizesKeysAndKeepsLinkedRecord() = runBlocking {
        createVersion1()

        val database = BizCardDatabase.create(context, dbName)
        try {
            val card = database.cardDao().getById(1)!!
            assertEquals(key, card.sourceUri)
            assertEquals("메모", card.memo)
            assertEquals(1L, database.cardDao().findIdBySourceUri(key))

            val imports = database.importDao().all()
            assertEquals(1, imports.size)
            val record = imports.single()
            assertEquals(key, record.sourceUri)
            assertEquals(1L, record.cardId)
            assertEquals("IMPORTED", record.status)
            assertEquals("a.jpg", record.displayName)
        } finally {
            database.close()
        }
    }
}
