package com.deptos.android.di

import com.deptos.android.data.repository.DefaultRealmRepository
import com.deptos.android.domain.repository.RealmRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindRealmRepository(impl: DefaultRealmRepository): RealmRepository
}
