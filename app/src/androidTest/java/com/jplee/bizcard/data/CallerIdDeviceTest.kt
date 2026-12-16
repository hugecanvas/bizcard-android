package com.jplee.bizcard.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jplee.bizcard.data.db.BizCardDatabase
import com.jplee.bizcard.data.db.toEntity
import com.jplee.bizcard.domain.CallerId
import com.jplee.bizcard.domain.model.BusinessCard
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** 테스트에만 쓰는 메모리 DB. 사용 중인 명함이나 통화 기록에는 접근하지 않는다. */
@RunWith(AndroidJUnit4::class)
class CallerIdDeviceTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, BizCardDatabase::class.java,
    ).build()
    private val dao = db.cardDao()
    private val card = BusinessCard(
        name = "가람", company = "가상상사", jobTitle = "부장", mobile = "+82 (0)10 0000 1234",
        phone = "02-0000-5612", fax = "02-0000-5699", memo = "010-0000-9876",
    )

    @After fun close() = db.close()

    @Test fun mobileAndOfficeNumbersOnly() = runBlocking {
        val id = dao.insert(card.toEntity())
        assertEquals(id, CallerId.lookup("01000001234", dao::callerCandidates)?.id)
        assertEquals(id, CallerId.lookup("+82200005612", dao::callerCandidates)?.id)
        assertNull(CallerId.lookup(card.fax, dao::callerCandidates))
        assertNull(CallerId.lookup(card.memo, dao::callerCandidates))
        assertNull(CallerId.lookup("00001234", dao::callerCandidates))
    }

    @Test fun archivedAndRestoredRowsAffectAmbiguity() = runBlocking {
        val a = dao.insert(card.toEntity())
        val b = dao.insert(card.copy(name = "누리", mobile = "010-0000-3456").toEntity())
        assertNull(CallerId.lookup(card.phone, dao::callerCandidates))
        dao.archiveUnder(b, a)
        assertEquals(a, CallerId.lookup(card.phone, dao::callerCandidates)?.id)
        assertNull(CallerId.lookup("01000003456", dao::callerCandidates))
        dao.separate(b, a)
        assertNull(CallerId.lookup(card.phone, dao::callerCandidates))
        assertEquals(b, CallerId.lookup("01000003456", dao::callerCandidates)?.id)
    }

    @Test fun removingTheCardRemovesTheMatch() = runBlocking {
        val id = dao.insert(card.toEntity())
        assertEquals(id, CallerId.lookup(card.mobile, dao::callerCandidates)?.id)
        dao.deleteById(id)
        assertNull(CallerId.lookup(card.mobile, dao::callerCandidates))
    }
}
