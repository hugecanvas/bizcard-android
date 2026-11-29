package com.jplee.bizcard.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jplee.bizcard.data.db.BizCardDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 기기에서 도는 Room 마이그레이션 테스트 (v1 → v2). JVM에는 SQLite가 없어 여기서 확인해요.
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

    @Test
    fun migrate1To2_normalizesKeysAndKeepsLinkedRecord() = runBlocking {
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
