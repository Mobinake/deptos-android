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
        TenantEntity::class,
        TenantContactEntity::class,
        TenantPropertyEntity::class,
        SecurityDepositEntity::class,
        LocalMetaEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class DeptosDatabase : RoomDatabase() {
    abstract fun realmDao(): RealmDao

    abstract fun userSessionDao(): UserSessionDao

    abstract fun propertyDao(): PropertyDao

    abstract fun leaseDao(): LeaseDao

    abstract fun pendingSyncOpDao(): PendingSyncOpDao

    abstract fun tenantDao(): TenantDao

    abstract fun localMetaDao(): LocalMetaDao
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

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `tenants` (" +
                    "`local_id` TEXT NOT NULL, `server_id` INTEGER, `reference` TEXT, " +
                    "`lease_id` INTEGER NOT NULL, `name` TEXT NOT NULL, `is_company` INTEGER NOT NULL, " +
                    "`company` TEXT, `manager` TEXT, `legal_form` TEXT, `tax_id` TEXT, `capital` TEXT, " +
                    "`street1` TEXT, `street2` TEXT, `zip_code` TEXT, `city` TEXT, `state` TEXT, " +
                    "`country` TEXT, `begin_date` TEXT NOT NULL, `end_date` TEXT NOT NULL, " +
                    "`termination_date` TEXT, `is_vat` INTEGER NOT NULL, `vat_ratio` TEXT NOT NULL, " +
                    "`discount` TEXT NOT NULL, `expected_security_deposit` TEXT, " +
                    "`renewal_count` INTEGER NOT NULL, `last_renewed_at` TEXT, `status` TEXT NOT NULL, " +
                    "`deposit_balance` TEXT NOT NULL, `sync_status` TEXT NOT NULL, " +
                    "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`local_id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `tenant_contacts` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tenant_local_id` TEXT NOT NULL, " +
                    "`server_id` INTEGER, `name` TEXT NOT NULL, `email` TEXT, `phone1` TEXT, `phone2` TEXT, " +
                    "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_tenant_contacts_tenant_local_id` " +
                    "ON `tenant_contacts` (`tenant_local_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `tenant_properties` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tenant_local_id` TEXT NOT NULL, " +
                    "`server_id` INTEGER, `property_id` INTEGER NOT NULL, `rent` TEXT NOT NULL, " +
                    "`expenses_json` TEXT NOT NULL, `entry_date` TEXT, `exit_date` TEXT, " +
                    "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_tenant_properties_tenant_local_id` " +
                    "ON `tenant_properties` (`tenant_local_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `security_deposits` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tenant_local_id` TEXT NOT NULL, " +
                    "`server_id` INTEGER, `kind` TEXT NOT NULL, `amount` TEXT NOT NULL, " +
                    "`date` TEXT NOT NULL, `payment_type` TEXT NOT NULL, `reference` TEXT, " +
                    "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                    "FOREIGN KEY(`tenant_local_id`) REFERENCES `tenants`(`local_id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_security_deposits_tenant_local_id` " +
                    "ON `security_deposits` (`tenant_local_id`)",
            )
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `pending_sync_ops` ADD COLUMN `dispatched_at` INTEGER")
            db.execSQL("ALTER TABLE `pending_sync_ops` ADD COLUMN `server_id` INTEGER")
            db.execSQL(
                "UPDATE `pending_sync_ops` SET `dispatched_at` = COALESCE(`created_at`, 1) " +
                    "WHERE `dispatched_at` IS NULL",
            )
        }
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `local_meta` (" +
                    "`meta_key` TEXT NOT NULL, `meta_value` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`meta_key`))",
            )
        }
    }
}
