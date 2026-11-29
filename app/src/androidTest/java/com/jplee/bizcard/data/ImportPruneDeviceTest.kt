package com.jplee.bizcard.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jplee.bizcard.data.db.BizCardDatabase
import com.jplee.bizcard.data.db.ImportEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 기기에서 도는 처리 기록 정리 테스트 (Checker#2b P3-5). JVM에는 SQLite가 없어 여기서 SQL 조건을 확인해요.
 * 실행: gradle-locked.ps1 connectedDebugAndroidTest (에뮬레이터/기기 필요, Checker 담당). 가상 데이터만 써요.
 */
@RunWith(AndroidJUnit4::class)
class ImportPruneDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dbName = "prune-test.db"
    private val base = "content://com.android.externalstorage.documents/document/primary%3APictures%2F%EB%AA%85%ED%95%A8"

    @Before
    fun setUp() {
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    private fun entity(name: String, status: String, cardId: Long? = null) =
        ImportEntity("$base%2F$name", lastModified = 1, size = 2, cardId = cardId, status = status, importedAt = 3, displayName = name)

    @Test
    fun pruneDeletesOnlyMissingUnlinkedUnrecognizedRecords() = runBlocking {
        val database = BizCardDatabase.create(context, dbName)
        try {
            val dao = database.importDao()
            val present = entity("blank.png", "NOT_A_CARD")
            val goneNotCard = entity("gone.png", "NOT_A_CARD")
            val goneFailed = entity("broken2.jpg", "FAILED")
            val goneDeletedCard = entity("deleted.jpg", "IMPORTED", cardId = null)
            val goneLinkedCard = entity("moved.jpg", "IMPORTED", cardId = 7)
            listOf(present, goneNotCard, goneFailed, goneDeletedCard, goneLinkedCard).forEach { dao.upsert(it) }

            val deleted = dao.pruneUnrecognized(setOf(present.sourceUri))

            assertEquals(2, deleted)
            assertEquals(
                setOf(present.sourceUri, goneDeletedCard.sourceUri, goneLinkedCard.sourceUri),
                dao.all().map { it.sourceUri }.toSet(),
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun pruneHandlesMoreKeysThanSqliteVariableLimit() = runBlocking {
        val database = BizCardDatabase.create(context, dbName)
        try {
            val dao = database.importDao()
            val gone = (1..1_200).map { entity("gone$it.jpg", "NOT_A_CARD") }
            gone.forEach { dao.upsert(it) }
            val presentKeys = (1..1_500).map { "$base%2Fpresent$it.jpg" }.toSet()

            assertEquals(1_200, dao.pruneUnrecognized(presentKeys))
            assertEquals(0, dao.all().size)
        } finally {
            database.close()
        }
    }
}
