package com.jplee.bizcard.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.preferencesOf
import com.jplee.bizcard.domain.model.AppSettings
import com.jplee.bizcard.domain.model.SortOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/**
 * 실제 파일 DataStore(Android 변형)는 JVM 단위 테스트에서 파일 rename이 Android API 스텁에 막혀요.
 * 그래서 메모리 DataStore로 저장소 로직(키, 변환, 기본값, 오류 처리)을 검증해요.
 */
class DataStoreSettingsRepositoryTest {

    private class FakePreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }

    private class FailingReadDataStore(private val error: Throwable) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { throw error }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(emptyPreferences())
    }

    @Test
    fun toSettings_emptyIsDefaults() {
        assertEquals(AppSettings(), SettingsKeys.toSettings(preferencesOf()))
    }

    @Test
    fun toSettings_readsAllKeys() {
        val prefs = mutablePreferencesOf(
            SettingsKeys.FOLDER_URI to "content://example/tree/cards",
            SettingsKeys.SORT_ORDER to "RECENT",
            SettingsKeys.LAST_SCAN_AT to 1_234L,
        )
        assertEquals(
            AppSettings(folderUri = "content://example/tree/cards", sortOrder = SortOrder.RECENT, lastScanAt = 1_234L),
            SettingsKeys.toSettings(prefs),
        )
    }

    @Test
    fun toSettings_unknownSortOrderFallsBackToName() {
        val prefs = preferencesOf(SettingsKeys.SORT_ORDER to "SOMETHING")
        assertEquals(SortOrder.NAME, SettingsKeys.toSettings(prefs).sortOrder)
    }

    @Test
    fun repository_savesAndReadsBack() = runBlocking {
        val store = FakePreferencesDataStore()
        val repo = DataStoreSettingsRepository(store)
        assertEquals(AppSettings(), repo.current())

        repo.setFolderUri("content://example/tree/cards")
        repo.setSortOrder(SortOrder.RECENT)
        repo.setLastScanAt(5_000L)

        assertEquals(
            AppSettings(folderUri = "content://example/tree/cards", sortOrder = SortOrder.RECENT, lastScanAt = 5_000L),
            repo.current(),
        )
        // 정렬 순서는 enum name 으로 저장돼요.
        assertEquals("RECENT", store.data.first()[SettingsKeys.SORT_ORDER])

        repo.setFolderUri(null)
        assertNull(repo.current().folderUri)
        repo.setFolderUri("content://example/tree/cards")
        repo.setFolderUri("  ")
        assertNull(repo.current().folderUri)
    }

    @Test
    fun repository_readErrorFallsBackToDefaults() = runBlocking {
        val repo = DataStoreSettingsRepository(FailingReadDataStore(IOException("가상 읽기 오류")))
        assertEquals(AppSettings(), repo.current())
    }

    @Test(expected = IllegalStateException::class)
    fun repository_nonIoErrorIsRethrown() {
        runBlocking {
            DataStoreSettingsRepository(FailingReadDataStore(IllegalStateException("가상 오류"))).current()
        }
    }
}
