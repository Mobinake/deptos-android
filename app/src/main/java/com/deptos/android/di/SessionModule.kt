package com.deptos.android.di

import com.deptos.android.core.datastore.FirstStepsStorage
import com.deptos.android.core.datastore.FirstStepsStore
import com.deptos.android.core.datastore.OnboardingStorage
import com.deptos.android.core.datastore.OnboardingStore
import com.deptos.android.core.datastore.RentFilterStorage
import com.deptos.android.core.datastore.RentFilterStore
import com.deptos.android.core.datastore.ServerUrlStorage
import com.deptos.android.core.datastore.ServerUrlStore
import com.deptos.android.core.datastore.SyncStateStorage
import com.deptos.android.core.datastore.SyncStateStore
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionCleaner
import com.deptos.android.core.session.SessionLocalStore
import com.deptos.android.core.session.SessionRepository
import com.deptos.android.core.session.SessionStorage
import com.deptos.android.core.session.SessionStore
import com.deptos.android.data.local.RoomSessionLocalStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SessionModule {
    @Binds
    @Singleton
    abstract fun bindAuthGateway(impl: SessionRepository): AuthGateway

    @Binds
    @Singleton
    abstract fun bindSessionStorage(impl: SessionStore): SessionStorage

    @Binds
    @Singleton
    abstract fun bindSessionCleaner(impl: SessionStore): SessionCleaner

    @Binds
    @Singleton
    abstract fun bindServerUrlStorage(impl: ServerUrlStore): ServerUrlStorage

    @Binds
    @Singleton
    abstract fun bindOnboardingStorage(impl: OnboardingStore): OnboardingStorage

    @Binds
    @Singleton
    abstract fun bindRentFilterStorage(impl: RentFilterStore): RentFilterStorage

    @Binds
    @Singleton
    abstract fun bindFirstStepsStorage(impl: FirstStepsStore): FirstStepsStorage

    @Binds
    @Singleton
    abstract fun bindSyncStateStorage(impl: SyncStateStore): SyncStateStorage

    @Binds
    @Singleton
    abstract fun bindSessionLocalStore(impl: RoomSessionLocalStore): SessionLocalStore
}
