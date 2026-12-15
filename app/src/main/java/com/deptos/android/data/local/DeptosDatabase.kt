package com.deptos.android.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RealmEntity::class,
        UserSessionEntity::class,
        PropertyEntity::class,
        LeaseEntity::class,
        PendingSyncOpEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class DeptosDatabase : RoomDatabase() {
    abstract fun realmDao(): RealmDao

    abstract fun userSessionDao(): UserSessionDao

    abstract fun propertyDao(): PropertyDao

    abstract fun leaseDao(): LeaseDao

    abstract fun pendingSyncOpDao(): PendingSyncOpDao
}

object DatabaseMigrations {
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `properties` (" +
                    "`local_id` TEXT NOT NULL, `server_id` INTEGER, `name` TEXT NOT NULL, " +
                    "`type` TEXT NOT NULL, `description` TEXT, `surface` TEXT, `phone` TEXT, " +
                    "`digicode` TEXT, `street1` TEXT, `street2` TEXT, `zip_code` TEXT, " +
                    "`city` TEXT, `state` TEXT, `country` TEXT, `price` TEXT, `status` TEXT NOT NULL, " +
                    "`sync_status` TEXT NOT NULL, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                    "PRIMARY KEY(`local_id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `leases` (" +
                    "`local_id` TEXT NOT NULL, `server_id` INTEGER, `name` TEXT NOT NULL, " +
                    "`description` TEXT, `number_of_terms` INTEGER NOT NULL, `time_range` TEXT NOT NULL, " +
                    "`active` INTEGER NOT NULL, `auto_renew` INTEGER NOT NULL, " +
                    "`sync_status` TEXT NOT NULL, `created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                    "PRIMARY KEY(`local_id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `pending_sync_ops` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `local_id` TEXT NOT NULL, " +
                    "`entity_type` TEXT NOT NULL, `operation` TEXT NOT NULL, `payload_json` TEXT NOT NULL, " +
                    "`idempotency_key` TEXT NOT NULL, `retry_count` INTEGER NOT NULL, " +
                    "`last_error` TEXT, `created_at` INTEGER NOT NULL)",
            )
        }
    }
}
