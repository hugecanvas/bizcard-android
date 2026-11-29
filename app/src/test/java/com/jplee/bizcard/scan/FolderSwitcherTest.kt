package com.jplee.bizcard.scan

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** 폴더 교체 순서: 권한 획득 → 읽기 확인 → 저장 → 이전 권한 해제. 실패하면 기존 설정·권한 유지 */
class FolderSwitcherTest {

    private val old = "content://test/tree/old"
    private val new = "content://test/tree/new"
    private val stray = "content://test/tree/stray"

    private class FakePermissions(initial: Set<String>) : FolderPermissions {
        val persisted = initial.toMutableSet()
        val log = mutableListOf<String>()
        var takeError: SecurityException? = null
        var readable = true

        override fun take(treeUri: String) {
            log += "take $treeUri"
            takeError?.let { throw it }
            persisted += treeUri
        }

        override fun release(treeUri: String) {
            log += "release $treeUri"
            persisted -= treeUri
        }

        override fun persistedTreeUris(): List<String> = persisted.toList()

        override fun isReadable(treeUri: String): Boolean {
            log += "check $treeUri"
            return readable && treeUri in persisted
        }
    }

    private val settings = FakeSettingsRepository(folderUri = old)
    private val permissions = FakePermissions(setOf(old, stray))
    private val switcher = FolderSwitcher(permissions, settings)

    @Test
    fun `성공하면 저장한 다음에 이전 폴더와 남은 권한을 해제해요`() = runTest {
        switcher.switchTo(new)

        assertEquals(new, settings.value.folderUri)
        assertEquals(setOf(new), permissions.persisted)
        assertEquals(listOf("take $new", "check $new"), permissions.log.take(2))
        assertEquals(setOf("release $old", "release $stray"), permissions.log.drop(2).toSet())
    }

    @Test
    fun `새 권한을 얻지 못하면 기존 설정과 권한을 그대로 두고 SecurityException을 던져요`() = runTest {
        permissions.takeError = SecurityException("권한 개수 한도")

        expect<SecurityException> { switcher.switchTo(new) }

        assertEquals(old, settings.value.folderUri)
        assertTrue(settings.savedFolders.isEmpty())
        assertEquals(setOf(old, stray), permissions.persisted)
    }

    @Test
    fun `새 폴더를 읽을 수 없으면 새 권한만 되돌리고 SecurityException을 던져요`() = runTest {
        permissions.readable = false

        expect<SecurityException> { switcher.switchTo(new) }

        assertEquals(old, settings.value.folderUri)
        assertEquals(setOf(old, stray), permissions.persisted)
        assertTrue("release $old" !in permissions.log)
    }

    @Test
    fun `설정 저장이 실패하면 새 권한만 되돌리고 IOException을 던져요`() = runTest {
        settings.saveError = { IOException("DataStore 쓰기 실패") }

        expect<IOException> { switcher.switchTo(new) }

        assertEquals(old, settings.value.folderUri)
        assertEquals(setOf(old, stray), permissions.persisted)
    }

    @Test
    fun `설정 저장의 다른 예외도 IOException으로 알려요`() = runTest {
        settings.saveError = { IllegalStateException("알 수 없는 오류") }

        expect<IOException> { switcher.switchTo(new) }

        assertEquals(setOf(old, stray), permissions.persisted)
    }

    @Test
    fun `같은 폴더를 다시 고르면 그 권한은 해제하지 않아요`() = runTest {
        switcher.switchTo(old)

        assertEquals(old, settings.value.folderUri)
        assertTrue(old in permissions.persisted)
        assertTrue("release $old" !in permissions.log)
        assertTrue("release $stray" in permissions.log) // 남은 다른 폴더 권한만 정리
    }

    @Test
    fun `같은 폴더를 다시 골랐는데 읽을 수 없어도 원래 권한은 남겨요`() = runTest {
        permissions.readable = false

        expect<SecurityException> { switcher.switchTo(old) }

        assertTrue(old in permissions.persisted)
        assertTrue(permissions.log.none { it.startsWith("release") })
    }

    @Test
    fun `현재 설정을 읽지 못하면 아무것도 바꾸지 않아요`() = runTest {
        settings.currentError = { IOException("읽기 실패") }

        expect<IOException> { switcher.switchTo(new) }

        assertTrue(permissions.log.isEmpty())
    }

    private suspend inline fun <reified T : Throwable> expect(block: suspend () -> Unit) {
        try {
            block()
            fail("${T::class.simpleName}이(가) 나야 해요")
        } catch (e: Throwable) {
            if (e !is T) throw AssertionError("${T::class.simpleName} 대신 ${e::class.simpleName}", e)
        }
    }
}
