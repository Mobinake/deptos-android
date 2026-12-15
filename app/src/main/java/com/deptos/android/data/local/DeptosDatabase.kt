package com.deptos.android.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [RealmEntity::class, UserSessionEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class DeptosDatabase : RoomDatabase() {
    abstract fun realmDao(): RealmDao

    abstract fun userSessionDao(): UserSessionDao
}
