package com.deptos.android.di

import com.deptos.android.core.network.AndroidNetworkMonitor
import com.deptos.android.core.network.NetworkMonitor
import com.deptos.android.core.network.RetrofitTokenRefresher
import com.deptos.android.core.network.TokenRefresher
import com.deptos.android.core.pdf.AndroidPdfDocumentWriter
import com.deptos.android.core.pdf.PdfDocumentWriter
import com.deptos.android.core.security.CryptoManager
import com.deptos.android.core.security.KeystoreCryptoManager
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds
    @Singleton
    abstract fun bindCryptoManager(impl: KeystoreCryptoManager): CryptoManager

    @Binds
    @Singleton
    abstract fun bindTokenRefresher(impl: RetrofitTokenRefresher): TokenRefresher

    @Binds
    @Singleton
    abstract fun bindNetworkMonitor(impl: AndroidNetworkMonitor): NetworkMonitor

    @Binds
    @Singleton
    abstract fun bindPdfDocumentWriter(impl: AndroidPdfDocumentWriter): PdfDocumentWriter
}
