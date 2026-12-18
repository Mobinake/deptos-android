package com.deptos.android.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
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
import com.deptos.android.core.datastore.settingsDataStore
import com.deptos.android.core.i18n.LanguageStorage
import com.deptos.android.core.i18n.LanguageStore
import com.deptos.android.core.i18n.SettingsDataStore
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionCleaner
import com.deptos.android.core.session.SessionLocalStore
import com.deptos.android.core.session.SessionRepository
import com.deptos.android.core.session.SessionStorage
import com.deptos.android.core.session.SessionStore
import com.deptos.android.data.local.RoomSessionLocalStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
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

    @Binds
    @Singleton
    abstract fun bindLanguageStorage(impl: LanguageStore): LanguageStorage

    companion object {
        @Provides
        @Singleton
        @SettingsDataStore
        fun provideSettingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            context.settingsDataStore

        @Provides
        @Singleton
        fun provideSessionDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                produceFile = { context.preferencesDataStoreFile(SESSION_DATASTORE_NAME) },
            )

        private const val SESSION_DATASTORE_NAME = "deptos_session"
    }
}
