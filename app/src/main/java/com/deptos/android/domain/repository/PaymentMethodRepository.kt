package com.deptos.android.domain.repository

import com.deptos.android.domain.model.PaymentMethod
import kotlinx.coroutines.flow.Flow

interface PaymentMethodRepository {
    fun observe(): Flow<List<PaymentMethod>>

    suspend fun refresh(includeInactive: Boolean = false): Result<Unit>

    suspend fun create(name: String, code: String? = null): Result<PaymentMethod>

    suspend fun update(id: Int, name: String? = null, active: Boolean? = null): Result<PaymentMethod>

    suspend fun delete(id: Int): Result<Unit>
}
