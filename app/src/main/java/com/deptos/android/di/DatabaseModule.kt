package com.deptos.android.di

import android.content.Context
import androidx.room.Room
import com.deptos.android.data.local.DeptosDatabase
import com.deptos.android.data.local.RealmDao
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
        Room.databaseBuilder(context, DeptosDatabase::class.java, "deptos.db").build()

    @Provides
    fun provideRealmDao(db: DeptosDatabase): RealmDao = db.realmDao()

    @Provides
    fun provideUserSessionDao(db: DeptosDatabase): UserSessionDao = db.userSessionDao()
}
