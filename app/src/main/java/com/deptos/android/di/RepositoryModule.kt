package com.deptos.android.di

import com.deptos.android.core.pdf.PdfGenerator
import com.deptos.android.core.sync.SyncScheduler
import com.deptos.android.core.sync.SyncTrigger
import com.deptos.android.data.repository.DefaultDashboardRepository
import com.deptos.android.data.repository.DefaultDocumentRepository
import com.deptos.android.data.repository.DefaultEmailRepository
import com.deptos.android.data.repository.DefaultPaymentMethodRepository
import com.deptos.android.data.repository.DefaultReceiptSeriesRepository
import com.deptos.android.data.repository.DefaultExportRepository
import com.deptos.android.data.repository.DefaultLeaseRepository
import com.deptos.android.data.repository.DefaultPropertyRepository
import com.deptos.android.data.repository.DefaultRealmRepository
import com.deptos.android.data.repository.DefaultReminderRepository
import com.deptos.android.data.repository.DefaultRentRepository
import com.deptos.android.data.repository.DefaultSearchRepository
import com.deptos.android.data.repository.DefaultTemplateRepository
import com.deptos.android.data.repository.DefaultTenantRepository
import com.deptos.android.domain.repository.DashboardRepository
import com.deptos.android.domain.repository.DocumentRepository
import com.deptos.android.domain.repository.EmailRepository
import com.deptos.android.domain.repository.ExportRepository
import com.deptos.android.domain.repository.LeaseRepository
import com.deptos.android.domain.repository.PdfRepository
import com.deptos.android.domain.repository.PaymentMethodRepository
import com.deptos.android.domain.repository.ReceiptSeriesRepository
import com.deptos.android.domain.repository.TemplateRepository
import com.deptos.android.domain.repository.PropertyRepository
import com.deptos.android.domain.repository.RealmRepository
import com.deptos.android.domain.repository.ReminderRepository
import com.deptos.android.domain.repository.RentRepository
import com.deptos.android.domain.repository.SearchRepository
import com.deptos.android.domain.repository.TenantRepository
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

    @Binds
    @Singleton
    abstract fun bindPropertyRepository(impl: DefaultPropertyRepository): PropertyRepository

    @Binds
    @Singleton
    abstract fun bindLeaseRepository(impl: DefaultLeaseRepository): LeaseRepository

    @Binds
    @Singleton
    abstract fun bindTenantRepository(impl: DefaultTenantRepository): TenantRepository

    @Binds
    @Singleton
    abstract fun bindRentRepository(impl: DefaultRentRepository): RentRepository

    @Binds
    @Singleton
    abstract fun bindSearchRepository(impl: DefaultSearchRepository): SearchRepository

    @Binds
    @Singleton
    abstract fun bindDashboardRepository(impl: DefaultDashboardRepository): DashboardRepository

    @Binds
    @Singleton
    abstract fun bindExportRepository(impl: DefaultExportRepository): ExportRepository

    @Binds
    @Singleton
    abstract fun bindTemplateRepository(impl: DefaultTemplateRepository): TemplateRepository

    @Binds
    @Singleton
    abstract fun bindDocumentRepository(impl: DefaultDocumentRepository): DocumentRepository

    @Binds
    @Singleton
    abstract fun bindEmailRepository(impl: DefaultEmailRepository): EmailRepository

    @Binds
    @Singleton
    abstract fun bindPdfRepository(impl: PdfGenerator): PdfRepository

    @Binds
    @Singleton
    abstract fun bindSyncTrigger(impl: SyncScheduler): SyncTrigger

    @Binds
    @Singleton
    abstract fun bindReminderRepository(impl: DefaultReminderRepository): ReminderRepository

    @Binds
    @Singleton
    abstract fun bindPaymentMethodRepository(impl: DefaultPaymentMethodRepository): PaymentMethodRepository

    @Binds
    @Singleton
    abstract fun bindReceiptSeriesRepository(impl: DefaultReceiptSeriesRepository): ReceiptSeriesRepository
}
