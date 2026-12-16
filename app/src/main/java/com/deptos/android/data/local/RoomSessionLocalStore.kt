package com.deptos.android.data.local

import androidx.room.withTransaction
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.session.SessionLocalStore
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.domain.model.SyncEntityType
import com.deptos.android.domain.model.UserAccount
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomSessionLocalStore @Inject constructor(
    private val database: DeptosDatabase,
    private val sessionTokens: SessionTokens = SessionTokens(),
    private val syncState: SyncStateStorage,
) : SessionLocalStore {
    override suspend fun cacheUser(user: UserAccount) {
        database.userSessionDao().upsert(
            UserSessionEntity(
                id = user.id,
                email = user.email,
                firstname = user.firstname,
                lastname = user.lastname,
                realmId = user.realmId,
                role = user.role.wire,
                cachedAt = System.currentTimeMillis(),
            ),
        )
    }

    override suspend fun clearLocalData() {
        sessionTokens.advanceSession()
        database.withTransaction {
            database.userSessionDao().clear()
            database.realmDao().clear()
            database.propertyDao().clear()
            database.leaseDao().clear()
            database.pendingSyncOpDao().clear()
            database.tenantDao().clear()
        }
        syncState.clear(SyncEntityType.PROPERTY)
        syncState.clear(SyncEntityType.LEASE)
        syncState.clear(SyncEntityType.TENANT)
    }
}
