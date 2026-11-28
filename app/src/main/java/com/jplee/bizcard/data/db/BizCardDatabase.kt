package com.jplee.bizcard.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/** 앱 자체 전화번호부 DB. 기본 주소록(ContactsContract)과는 무관해요. 앱 전체 싱글턴은 DataModule이 관리해요. */
@Database(
    entities = [CardEntity::class, ImportEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class BizCardDatabase : RoomDatabase() {
    abstract fun cardDao(): CardDao
    abstract fun importDao(): ImportDao

    companion object {
        const val FILE_NAME = "bizcard.db"

        fun create(context: Context): BizCardDatabase =
            Room.databaseBuilder(context.applicationContext, BizCardDatabase::class.java, FILE_NAME).build()
    }
}
