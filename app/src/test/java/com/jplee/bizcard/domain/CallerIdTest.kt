package com.jplee.bizcard.domain

import com.jplee.bizcard.caller.CallerAccess
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallerIdTest {
    private val sample = CallerCard(
        id = 1, name = "김가람", nameEn = "Garam", company = "가상상사", jobTitle = "부장",
        mobile = "010-0000-1234", phone = "02-0000-5678",
    )

    @Test fun domesticAndInternationalVariants() {
        listOf("010 0000 1234", "+82 (0)10-0000-1234", "82 10 0000 1234", "+82-10-0000-1234")
            .forEach { assertEquals("01000001234", CallerId.key(it)) }
        assertEquals("0200005678", CallerId.key("+82 2 0000 5678"))
        assertEquals("0200005678", CallerId.key("+82 (0)2 0000 5678"))
    }

    @Test fun invalidNumbersNeverStartAQuery() = runTest {
        listOf(null, "", "PRIVATE", "1234", "#31#01000001234", "010-0000-1234,23",
            "01000001234;ext=123", "02-0000-5678 / 02-0000-5679", "+", "+0012345678",
            "0".repeat(512)).forEach {
            assertNull(CallerId.lookup(it) { error("invalid number reached DB") })
        }
    }

    @Test fun domesticAndForeignNumbersAreNotMixed() = runTest {
        val card = sample.copy(mobile = "+1 202-555-0100")
        assertNull(CallerId.lookup("12025550100") { listOf(card) })
        assertEquals(1L, CallerId.lookup("+12025550100") { listOf(card) }?.id)
    }

    @Test fun lookupUsesFullNumberAfterCoarseSelection() = runTest {
        val result = CallerId.lookup("+82 (0)10-0000-1234") { fragment ->
            assertEquals("00001234", fragment)
            listOf(sample, sample.copy(id = 2, mobile = "011-0000-1234"))
        }
        assertEquals(CallerLabel(1, "김가람", "가상상사 · 부장"), result)
        assertNull(CallerId.lookup("00001234") { listOf(sample) })
        assertNull(CallerId.lookup("01000009999") { emptyList() })
    }

    @Test fun sameNumberInBothColumnsIsOneMatch() = runTest {
        assertEquals(1L, CallerId.lookup(sample.mobile) { listOf(sample.copy(phone = sample.mobile)) }?.id)
    }

    @Test fun sharedNumberDoesNotIdentifyAPerson() = runTest {
        val coworker = sample.copy(id = 2, name = "이예시", mobile = "010-0000-5050")
        assertNull(CallerId.lookup("+82 2-0000-5678") { listOf(sample, coworker) })
        assertNull(CallerId.lookup(sample.mobile) { listOf(sample, coworker.copy(phone = sample.mobile)) })
    }

    @Test fun missingNameUsesEnglishOrCompanyWithoutRepetition() = runTest {
        val card = sample.copy(name = " ")
        assertEquals("Garam", CallerId.lookup(card.phone) { listOf(card) }?.title)
        assertEquals(CallerLabel(1, "가상상사", "부장"),
            CallerId.lookup(card.phone) { listOf(card.copy(nameEn = "")) })
        assertNull(CallerId.lookup(card.phone) { listOf(card.copy(nameEn = "", company = "")) })
    }

    @Test fun notificationTextIsBoundedAndSingleLine() = runTest {
        val card = sample.copy(name = "  가람\n  예시 ", jobTitle = "가".repeat(500))
        val label = requireNotNull(CallerId.lookup(card.phone) { listOf(card) })
        assertEquals("가람 예시", label.title)
        assertTrue(label.subtitle.length < 100)
    }

    @Test fun accessRequiresRoleAndNotificationPermission() {
        val ready = CallerAccess(available = true, roleHeld = true, notificationsEnabled = true)
        assertTrue(ready.ready)
        assertFalse(ready.copy(available = false).ready)
        assertFalse(ready.copy(roleHeld = false).ready)
        assertFalse(ready.copy(permissionNeeded = true).ready)
        assertFalse(ready.copy(notificationsEnabled = false).ready)
        assertFalse(ready.copy(channelBlocked = true).ready)
    }
}
