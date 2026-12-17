package com.deptos.android.domain.repository

import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentPayment
import com.deptos.android.domain.model.Tenant
import java.io.File

interface PdfRepository {
    suspend fun rentNotice(
        organization: Organization,
        tenant: Tenant,
        rent: RentDetail,
    ): Result<File>

    suspend fun paymentReceipt(
        organization: Organization,
        tenant: Tenant,
        rent: RentDetail,
        payment: RentPayment? = null,
    ): Result<File>

    suspend fun contractSummary(
        organization: Organization,
        tenant: Tenant,
    ): Result<File>
}
