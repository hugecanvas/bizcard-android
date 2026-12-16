package com.jplee.bizcard.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.domain.model.AppSettings
import com.jplee.bizcard.domain.model.SortOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/** DataStore Preferences("settings") 기반 앱 설정. */
class DataStoreSettingsRepository(
    private val dataStore: DataStore<Preferences>,
) : SettingsRepository {

    override val settings: Flow<AppSettings> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map(SettingsKeys::toSettings)
        .distinctUntilChanged()

    override suspend fun current(): AppSettings = settings.first()

    override suspend fun setFolderUri(uri: String?) {
        dataStore.edit { prefs ->
            if (uri.isNullOrBlank()) prefs.remove(SettingsKeys.FOLDER_URI) else prefs[SettingsKeys.FOLDER_URI] = uri
        }
    }

    override suspend fun setSortOrder(order: SortOrder) {
        dataStore.edit { it[SettingsKeys.SORT_ORDER] = order.name }
    }

    override suspend fun setCallerIdEnabled(enabled: Boolean) {
        dataStore.edit { it[SettingsKeys.CALLER_ID_ENABLED] = enabled }
    }

    override suspend fun setLastScanAt(timestamp: Long) {
        dataStore.edit { it[SettingsKeys.LAST_SCAN_AT] = timestamp }
    }

    /** 기존 명함에 적용한 파서 규칙 버전을 저장해요. 음수는 0(아직 적용 안 함)으로 저장해요. */
    override suspend fun setParserVersion(version: Int) {
        dataStore.edit { it[SettingsKeys.PARSER_VERSION] = version.coerceAtLeast(0) }
    }
}

/** 설정 키와 Preferences → AppSettings 변환 */
internal object SettingsKeys {
    val CALLER_ID_ENABLED = booleanPreferencesKey("caller_id_enabled")
    val FOLDER_URI = stringPreferencesKey("folder_uri")
    /** SortOrder.name 으로 저장 */
    val SORT_ORDER = stringPreferencesKey("sort_order")
    val LAST_SCAN_AT = longPreferencesKey("last_scan_at")
    /** 기존 명함에 적용한 파서 규칙 버전(v1.1에서 추가). 1.0.0에서 올린 앱에는 없어서 0으로 읽어요. */
    val PARSER_VERSION = intPreferencesKey("parser_version")

    fun toSettings(prefs: Preferences): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            folderUri = prefs[FOLDER_URI]?.takeIf { it.isNotBlank() },
            sortOrder = prefs[SORT_ORDER]?.let { saved -> SortOrder.entries.firstOrNull { it.name == saved } }
                ?: defaults.sortOrder,
            callerIdEnabled = prefs[CALLER_ID_ENABLED] ?: false,
            lastScanAt = prefs[LAST_SCAN_AT] ?: defaults.lastScanAt,
            parserVersion = prefs[PARSER_VERSION]?.coerceAtLeast(0) ?: defaults.parserVersion,
        )
    }
}
