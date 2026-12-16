package com.jplee.bizcard.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Room DB 마이그레이션 모음. 판단 로직은 [LegacyKeyMigration](JVM 테스트)에 두고 여기서는 SQL만 실행해요. */
internal object Migrations {

    /**
     * v1 → v2
     * 1) imports.displayName 열 추가 (TEXT NOT NULL DEFAULT '')
     * 2) cards.sourceUri 인덱스 추가 (스캔 등록 때 같은 원본 명함 찾기)
     * 3) cards.sourceUri를 tree와 무관한 정규화 키로 바꿈
     * 4) imports.sourceUri(기본키)를 정규화 키로 바꾸고, 겹치면 cardId가 있는 행을 남김
     * Room이 마이그레이션 전체를 한 트랜잭션으로 실행해요.
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `imports` ADD COLUMN `displayName` TEXT NOT NULL DEFAULT ''")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_cards_sourceUri` ON `cards` (`sourceUri`)")

            val cardKeys = mutableListOf<Pair<Long, String>>()
            db.query("SELECT `id`, `sourceUri` FROM `cards` WHERE `sourceUri` IS NOT NULL").use { c ->
                while (c.moveToNext()) {
                    val old = c.getString(1)
                    val key = LegacyKeyMigration.normalizedKey(old)
                    if (key != old) cardKeys += c.getLong(0) to key
                }
            }
            cardKeys.forEach { (id, key) ->
                db.execSQL("UPDATE `cards` SET `sourceUri` = ? WHERE `id` = ?", arrayOf<Any?>(key, id))
            }

            val rows = mutableListOf<LegacyImportRow>()
            db.query(
                "SELECT `sourceUri`, `lastModified`, `size`, `cardId`, `status`, `importedAt`, `displayName` FROM `imports`",
            ).use { c ->
                while (c.moveToNext()) {
                    rows += LegacyImportRow(
                        sourceUri = c.getString(0),
                        lastModified = c.getLong(1),
                        size = c.getLong(2),
                        cardId = if (c.isNull(3)) null else c.getLong(3),
                        status = c.getString(4),
                        importedAt = c.getLong(5),
                        displayName = if (c.isNull(6)) "" else c.getString(6),
                    )
                }
            }
            // 그룹끼리 키가 겹치지 않으므로(정규화는 멱등) 그룹마다 예전 행을 지우고 남길 행을 넣으면 돼요.
            LegacyKeyMigration.planImports(rows).forEach { rewrite ->
                rewrite.removeKeys.forEach { key ->
                    db.execSQL("DELETE FROM `imports` WHERE `sourceUri` = ?", arrayOf<Any?>(key))
                }
                val r = rewrite.keep
                db.execSQL(
                    "INSERT INTO `imports` (`sourceUri`, `lastModified`, `size`, `cardId`, `status`, `importedAt`, `displayName`) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any?>(r.sourceUri, r.lastModified, r.size, r.cardId, r.status, r.importedAt, r.displayName),
                )
            }
        }
    }

    /**
     * v2 → v3: 열과 표를 더하기만 하고 저장된 값은 바꾸지 않아요.
     * 기존 명함은 readVersion이 0이라 "저장된 명함 다시 확인" 대상이 돼요(사용자가 시작할 때만 다시 읽어요).
     */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `cards` ADD COLUMN `nameEn` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `cards` ADD COLUMN `reviewFields` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `cards` ADD COLUMN `nameCandidates` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `cards` ADD COLUMN `companyCandidates` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `cards` ADD COLUMN `readVersion` INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `card_suggestions` (`cardId` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                    "`nameEn` TEXT NOT NULL, `company` TEXT NOT NULL, `department` TEXT NOT NULL, `jobTitle` TEXT NOT NULL, " +
                    "`mobile` TEXT NOT NULL, `phone` TEXT NOT NULL, `fax` TEXT NOT NULL, " +
                    "`address` TEXT NOT NULL, PRIMARY KEY(`cardId`), FOREIGN KEY(`cardId`) REFERENCES `cards`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
        }
    }

    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE cards ADD COLUMN mergedInto INTEGER")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
}
