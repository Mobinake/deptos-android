package com.deptos.android.feature.leases

import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.LeaseDraft
import com.deptos.android.domain.model.LeaseTimeRange
import kotlinx.serialization.Serializable

@Serializable
data class LeaseForm(
    val name: String = "",
    val description: String = "",
    val numberOfTerms: String = "1",
    val timeRange: String = LeaseTimeRange.MONTHS.wire,
    val active: Boolean = true,
    val autoRenew: Boolean = false,
)

fun Lease.toForm(): LeaseForm = LeaseForm(
    name = name,
    description = description.orEmpty(),
    numberOfTerms = numberOfTerms.toString(),
    timeRange = timeRange.wire,
    active = active,
    autoRenew = autoRenew,
)

fun LeaseForm.toDraft(): LeaseDraft = LeaseDraft(
    name = name.trim(),
    description = description.trim(),
    numberOfTerms = numberOfTerms.trim().toIntOrNull() ?: 1,
    timeRange = LeaseTimeRange.fromWire(timeRange) ?: LeaseTimeRange.MONTHS,
    active = active,
    autoRenew = autoRenew,
)

enum class LeaseFormField {
    NAME,
    NUMBER_OF_TERMS,
}

fun LeaseForm.firstErrorField(
    nameError: Boolean,
    termsError: Boolean,
): LeaseFormField? = when {
    nameError -> LeaseFormField.NAME
    termsError -> LeaseFormField.NUMBER_OF_TERMS
    else -> null
}
