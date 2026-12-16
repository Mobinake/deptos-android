package com.deptos.android.data.local

import com.deptos.android.core.session.SessionLocalStore
import com.deptos.android.domain.model.UserAccount
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomSessionLocalStore @Inject constructor(
    private val database: DeptosDatabase,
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
        database.userSessionDao().clear()
        database.realmDao().clear()
        database.tenantDao().clear()
    }
}
