package com.jplee.bizcard.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * 앱 자체 전화번호부 DB. 기본 주소록(ContactsContract)과는 무관해요. 앱 전체 싱글턴은 DataModule이 관리해요.
 * - v1: 첫 구현
 * - v2: 중복 방지 키(sourceUri) 정규화, imports.displayName, cards.sourceUri 인덱스 ([Migrations.MIGRATION_1_2])
 */
@Database(
    entities = [CardEntity::class, ImportEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class BizCardDatabase : RoomDatabase() {
    abstract fun cardDao(): CardDao
    abstract fun importDao(): ImportDao

    companion object {
        const val FILE_NAME = "bizcard.db"

        fun create(context: Context, name: String = FILE_NAME): BizCardDatabase =
            Room.databaseBuilder(context.applicationContext, BizCardDatabase::class.java, name)
                .addMigrations(*Migrations.ALL)
                .build()
    }
}
