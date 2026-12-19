package com.deptos.android.di

import android.content.Context
import androidx.room.Room
import com.deptos.android.data.local.DashboardDao
import com.deptos.android.data.local.DatabaseMigrations
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.DocumentDao
import com.deptos.android.data.local.EmailLogDao
import com.deptos.android.data.local.LeaseDao
import com.deptos.android.data.local.NotificationLogDao
import com.deptos.android.data.local.PendingSyncOpDao
import com.deptos.android.data.local.PropertyDao
import com.deptos.android.data.local.RealmDao
import com.deptos.android.data.local.RentDao
import com.deptos.android.data.local.TemplateDao
import com.deptos.android.data.local.TenantDao
import com.deptos.android.data.local.UserSessionDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): DeptosDatabase =
        Room.databaseBuilder(context, DeptosDatabase::class.java, "deptos.db")
            .addMigrations(
                DatabaseMigrations.MIGRATION_1_2,
                DatabaseMigrations.MIGRATION_2_3,
                DatabaseMigrations.MIGRATION_3_4,
                DatabaseMigrations.MIGRATION_4_5,
                DatabaseMigrations.MIGRATION_5_6,
                DatabaseMigrations.MIGRATION_6_7,
                DatabaseMigrations.MIGRATION_7_8,
                DatabaseMigrations.MIGRATION_8_9,
                DatabaseMigrations.MIGRATION_9_10,
            )
            .build()

    @Provides
    fun provideRealmDao(db: DeptosDatabase): RealmDao = db.realmDao()

    @Provides
    fun provideUserSessionDao(db: DeptosDatabase): UserSessionDao = db.userSessionDao()

    @Provides
    fun providePropertyDao(db: DeptosDatabase): PropertyDao = db.propertyDao()

    @Provides
    fun provideLeaseDao(db: DeptosDatabase): LeaseDao = db.leaseDao()

    @Provides
    fun providePendingSyncOpDao(db: DeptosDatabase): PendingSyncOpDao = db.pendingSyncOpDao()

    @Provides
    fun provideTenantDao(db: DeptosDatabase): TenantDao = db.tenantDao()

    @Provides
    fun provideRentDao(db: DeptosDatabase): RentDao = db.rentDao()

    @Provides
    fun provideDashboardDao(db: DeptosDatabase): DashboardDao = db.dashboardDao()

    @Provides
    fun provideTemplateDao(db: DeptosDatabase): TemplateDao = db.templateDao()

    @Provides
    fun provideDocumentDao(db: DeptosDatabase): DocumentDao = db.documentDao()

    @Provides
    fun provideEmailLogDao(db: DeptosDatabase): EmailLogDao = db.emailLogDao()

    @Provides
    fun provideNotificationLogDao(db: DeptosDatabase): NotificationLogDao = db.notificationLogDao()
}
