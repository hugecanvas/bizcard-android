package com.jplee.bizcard.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.jplee.bizcard.data.db.BizCardDatabase
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.SettingsRepository
import java.io.File

/**
 * data 모듈 구현체 연결. Room DB와 DataStore는 프로세스(앱 전체) 싱글턴이에요.
 * 기본 주소록(ContactsContract)은 쓰지 않고 앱 자체 DB에만 저장해요.
 */
object DataModule {

    @Volatile
    private var database: BizCardDatabase? = null

    fun provideCardRepository(context: Context): CardRepository {
        val appContext = context.applicationContext
        val db = database(appContext)
        return RoomCardRepository(
            cardDao = db.cardDao(),
            importDao = db.importDao(),
            cardsDir = { File(appContext.filesDir, CardImageFiles.DIR_NAME) },
        )
    }

    fun provideSettingsRepository(context: Context): SettingsRepository =
        DataStoreSettingsRepository(context.applicationContext.settingsDataStore)

    /** 앱 전체에서 하나만 여는 Room DB */
    fun database(context: Context): BizCardDatabase =
        database ?: synchronized(this) {
            database ?: BizCardDatabase.create(context.applicationContext).also { database = it }
        }
}

/** 앱 전체에서 하나만 만드는 설정 DataStore (preferencesDataStore 위임이 프로세스 싱글턴을 보장해요). */
private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)
