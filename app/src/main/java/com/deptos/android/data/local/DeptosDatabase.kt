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
        RentEntity::class,
        RentLineItemEntity::class,
        RentPaymentEntity::class,
        DashboardSummaryEntity::class,
        DashboardTodosEntity::class,
        DashboardActivityEntity::class,
        TemplateEntity::class,
        DocumentEntity::class,
        EmailLogEntity::class,
        NotificationLogEntity::class,
    ],
    version = 10,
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

    abstract fun rentDao(): RentDao

    abstract fun dashboardDao(): DashboardDao

    abstract fun templateDao(): TemplateDao

    abstract fun documentDao(): DocumentDao

    abstract fun emailLogDao(): EmailLogDao

    abstract fun notificationLogDao(): NotificationLogDao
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

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `rents` (" +
                    "`id` INTEGER NOT NULL, `tenant_id` INTEGER NOT NULL, " +
                    "`tenant_name` TEXT NOT NULL, `term` INTEGER NOT NULL, " +
                    "`year` INTEGER NOT NULL, `month` INTEGER NOT NULL, " +
                    "`period_start` TEXT NOT NULL, `period_end` TEXT NOT NULL, " +
                    "`due_date` TEXT NOT NULL, `pre_tax_amount` TEXT NOT NULL, " +
                    "`charges` TEXT NOT NULL, `debts` TEXT NOT NULL, " +
                    "`discount` TEXT NOT NULL, `vat` TEXT NOT NULL, " +
                    "`balance` TEXT NOT NULL, `grand_total` TEXT NOT NULL, " +
                    "`payment` TEXT NOT NULL, `remaining` TEXT NOT NULL, " +
                    "`status` TEXT NOT NULL, `detail_loaded` INTEGER NOT NULL, " +
                    "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                    "PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_rents_tenant_id` ON `rents` (`tenant_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_rents_term` ON `rents` (`term`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_rents_year_month` ON `rents` (`year`, `month`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `rent_line_items` (" +
                    "`id` INTEGER NOT NULL, `rent_id` INTEGER NOT NULL, " +
                    "`kind` TEXT NOT NULL, `source` TEXT NOT NULL, " +
                    "`description` TEXT NOT NULL, `amount` TEXT NOT NULL, " +
                    "`property_id` INTEGER, `created_at` TEXT NOT NULL, " +
                    "PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`rent_id`) REFERENCES `rents`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_rent_line_items_rent_id` " +
                    "ON `rent_line_items` (`rent_id`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `rent_payments` (" +
                    "`id` INTEGER NOT NULL, `rent_id` INTEGER NOT NULL, " +
                    "`date` TEXT NOT NULL, `amount` TEXT NOT NULL, " +
                    "`payment_type` TEXT NOT NULL, `reference` TEXT, " +
                    "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, " +
                    "PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`rent_id`) REFERENCES `rents`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_rent_payments_rent_id` " +
                    "ON `rent_payments` (`rent_id`)",
            )
        }
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `dashboard_summary_cache` (" +
                    "`cache_key` TEXT NOT NULL, `year` INTEGER NOT NULL, `month` INTEGER NOT NULL, " +
                    "`payload_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`cache_key`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `dashboard_todos_cache` (" +
                    "`cache_key` TEXT NOT NULL, `payload_json` TEXT NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`cache_key`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `dashboard_activity_cache` (" +
                    "`year` INTEGER NOT NULL, `payload_json` TEXT NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`year`))",
            )
        }
    }

    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `templates` (" +
                    "`id` INTEGER NOT NULL, `realm_id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                    "`description` TEXT, `kind` TEXT NOT NULL, `text` TEXT, " +
                    "`created_at` TEXT NOT NULL, `updated_at` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `documents` (" +
                    "`id` INTEGER NOT NULL, `realm_id` INTEGER NOT NULL, `tenant_id` INTEGER, " +
                    "`name` TEXT NOT NULL, `kind` TEXT NOT NULL, `text` TEXT, `mime_type` TEXT, " +
                    "`file_size` INTEGER, `expiry_date` TEXT, `created_at` TEXT NOT NULL, " +
                    "`updated_at` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `email_logs` (" +
                    "`id` INTEGER NOT NULL, `realm_id` INTEGER NOT NULL, `tenant_id` INTEGER, " +
                    "`template_id` INTEGER, `document_id` INTEGER, `to_email` TEXT NOT NULL, " +
                    "`subject` TEXT NOT NULL, `body` TEXT, `kind` TEXT NOT NULL, " +
                    "`status` TEXT NOT NULL, `error` TEXT, `sent_at` TEXT, " +
                    "`created_at` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `notification_log` (" +
                    "`alert_key` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                    "`body` TEXT NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`alert_key`))",
            )
        }
    }

    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `payment_method` TEXT")
            db.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `payment_method_label` TEXT")
            db.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `receipt_series_id` INTEGER")
            db.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `receipt_number` INTEGER")
            db.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `receipt_prefix` TEXT")
            db.execSQL("ALTER TABLE `rent_payments` ADD COLUMN `receipt_label` TEXT")
            db.execSQL("ALTER TABLE `security_deposits` ADD COLUMN `payment_method` TEXT")
            db.execSQL("ALTER TABLE `security_deposits` ADD COLUMN `payment_method_label` TEXT")
        }
    }

    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `properties` ADD COLUMN `parent_id` INTEGER")
            db.execSQL("ALTER TABLE `properties` ADD COLUMN `floor` TEXT")
        }
    }
}
