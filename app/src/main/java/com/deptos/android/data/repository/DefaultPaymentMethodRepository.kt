package com.deptos.android.data.repository

import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.PaymentMethodCreateDto
import com.deptos.android.data.remote.dto.PaymentMethodUpdateDto
import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.repository.PaymentMethodRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Singleton
class DefaultPaymentMethodRepository @Inject constructor(
    private val api: DeptosApi,
    private val tokens: SessionTokens,
) : PaymentMethodRepository {
    private val methods = MutableStateFlow<List<PaymentMethod>>(emptyList())
    @Volatile
    private var cachedSessionId: Long = tokens.sessionId

    override fun observe(): Flow<List<PaymentMethod>> {
        clearIfSessionChanged()
        return methods.asStateFlow()
    }

    override suspend fun refresh(includeInactive: Boolean): Result<Unit> = apiCall {
        clearIfSessionChanged()
        val fetched = api.paymentMethods(includeInactive = includeInactive)
        methods.value = fetched.map { it.toDomain() }.sorted()
    }

    override suspend fun create(name: String, code: String?): Result<PaymentMethod> = apiCall {
        clearIfSessionChanged()
        val dto = api.createPaymentMethod(
            PaymentMethodCreateDto(
                name = name.trim(),
                code = code?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
                active = true,
            ),
        )
        val created = dto.toDomain()
        methods.update { existing ->
            (existing.filterNot { it.id == created.id } + created).sorted()
        }
        created
    }

    override suspend fun update(id: Int, name: String?, active: Boolean?): Result<PaymentMethod> = apiCall {
        clearIfSessionChanged()
        val dto = api.updatePaymentMethod(
            id = id,
            body = PaymentMethodUpdateDto(name = name?.trim(), active = active),
        )
        val updated = dto.toDomain()
        methods.update { existing ->
            (existing.filterNot { it.id == updated.id } + updated).sorted()
        }
        updated
    }

    override suspend fun delete(id: Int): Result<Unit> = apiCall {
        clearIfSessionChanged()
        api.deletePaymentMethod(id)
        methods.update { existing -> existing.filterNot { it.id == id } }
    }

    private fun clearIfSessionChanged() {
        val current = tokens.sessionId
        if (cachedSessionId != current) {
            cachedSessionId = current
            methods.value = emptyList()
        }
    }

    private suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error.toApiFailure())
    }

    private fun List<PaymentMethod>.sorted(): List<PaymentMethod> =
        sortedWith(compareBy<PaymentMethod> { !it.isStandard }.thenBy { it.name.lowercase() })
}
