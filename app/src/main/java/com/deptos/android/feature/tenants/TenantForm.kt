package com.deptos.android.feature.tenants

import com.deptos.android.domain.model.Expense
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantContactDraft
import com.deptos.android.domain.model.TenantDraft
import com.deptos.android.domain.model.TenantPropertyDraft
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.serialization.Serializable

@Serializable
data class TenantForm(
    val reference: String = "",
    val leaseId: String = "",
    val name: String = "",
    val isCompany: Boolean = false,
    val company: String = "",
    val manager: String = "",
    val legalForm: String = "",
    val taxId: String = "",
    val capital: String = "",
    val street1: String = "",
    val street2: String = "",
    val zipCode: String = "",
    val city: String = "",
    val state: String = "",
    val country: String = "",
    val beginDate: String = "",
    val endDate: String = "",
    val isVat: Boolean = false,
    val vatRatio: String = "0",
    val discount: String = "0",
    val expectedSecurityDeposit: String = "",
    val contacts: List<TenantContactForm> = emptyList(),
    val properties: List<TenantPropertyForm> = emptyList(),
)

@Serializable
data class TenantContactForm(
    val name: String = "",
    val email: String = "",
    val phone1: String = "",
    val phone2: String = "",
)

@Serializable
data class TenantPropertyForm(
    val propertyId: String = "",
    val rent: String = "0",
    val expenses: List<ExpenseForm> = emptyList(),
    val entryDate: String = "",
    val exitDate: String = "",
)

@Serializable
data class ExpenseForm(
    val title: String = "",
    val amount: String = "0",
    val beginDate: String = "",
    val endDate: String = "",
)

fun Tenant.toForm(): TenantForm = TenantForm(
    reference = reference.orEmpty(),
    leaseId = leaseId.toString(),
    name = name,
    isCompany = isCompany,
    company = company.orEmpty(),
    manager = manager.orEmpty(),
    legalForm = legalForm.orEmpty(),
    taxId = taxId.orEmpty(),
    capital = capital.orEmpty(),
    street1 = street1.orEmpty(),
    street2 = street2.orEmpty(),
    zipCode = zipCode.orEmpty(),
    city = city.orEmpty(),
    state = state.orEmpty(),
    country = country.orEmpty(),
    beginDate = beginDate,
    endDate = endDate,
    isVat = isVat,
    vatRatio = vatRatio,
    discount = discount,
    expectedSecurityDeposit = expectedSecurityDeposit.orEmpty(),
    contacts = contacts.map {
        TenantContactForm(
            name = it.name,
            email = it.email.orEmpty(),
            phone1 = it.phone1.orEmpty(),
            phone2 = it.phone2.orEmpty(),
        )
    },
    properties = properties.map { property ->
        TenantPropertyForm(
            propertyId = property.propertyId.toString(),
            rent = property.rent,
            expenses = property.expenses.map {
                ExpenseForm(
                    title = it.title,
                    amount = it.amount,
                    beginDate = it.beginDate.orEmpty(),
                    endDate = it.endDate.orEmpty(),
                )
            },
            entryDate = property.entryDate.orEmpty(),
            exitDate = property.exitDate.orEmpty(),
        )
    },
)

fun TenantForm.toDraft(): TenantDraft = TenantDraft(
    reference = reference.trim(),
    leaseId = leaseId.trim().toIntOrNull() ?: 0,
    name = name.trim(),
    isCompany = isCompany,
    company = company.trim(),
    manager = manager.trim(),
    legalForm = legalForm.trim(),
    taxId = taxId.trim(),
    capital = capital.trim(),
    street1 = street1.trim(),
    street2 = street2.trim(),
    zipCode = zipCode.trim(),
    city = city.trim(),
    state = state.trim(),
    country = country.trim(),
    beginDate = beginDate.trim(),
    endDate = endDate.trim(),
    isVat = isVat,
    vatRatio = vatRatio.trim().ifEmpty { "0" },
    discount = discount.trim().ifEmpty { "0" },
    expectedSecurityDeposit = expectedSecurityDeposit.trim(),
    contacts = contacts.filter { it.name.isNotBlank() }.map {
        TenantContactDraft(
            name = it.name.trim(),
            email = it.email.trim(),
            phone1 = it.phone1.trim(),
            phone2 = it.phone2.trim(),
        )
    },
    properties = properties.map { property ->
        TenantPropertyDraft(
            propertyId = property.propertyId.trim().toIntOrNull() ?: 0,
            rent = property.rent.trim().ifEmpty { "0" },
            expenses = property.expenses.map { expense ->
                Expense(
                    title = expense.title.trim(),
                    amount = expense.amount.trim().ifEmpty { "0" },
                    beginDate = expense.beginDate.trim().ifBlank { null },
                    endDate = expense.endDate.trim().ifBlank { null },
                )
            },
            entryDate = property.entryDate.trim().ifBlank { null },
            exitDate = property.exitDate.trim().ifBlank { null },
        )
    },
)

fun TenantForm.withCompany(value: Boolean): TenantForm = if (value) {
    copy(isCompany = true)
} else {
    copy(
        isCompany = false,
        company = "",
        manager = "",
        legalForm = "",
        taxId = "",
        capital = "",
    )
}

fun TenantForm.withVat(value: Boolean): TenantForm = if (value) {
    copy(isVat = true)
} else {
    copy(isVat = false, vatRatio = "0")
}

fun TenantForm.withLeaseSelection(lease: Lease): TenantForm =
    copy(leaseId = lease.serverId?.toString().orEmpty())

fun TenantForm.withPropertySelection(index: Int, property: Property): TenantForm =
    copy(
        properties = properties.mapIndexed { i, item ->
            if (i == index) {
                item.copy(
                    propertyId = property.serverId?.toString().orEmpty(),
                    rent = property.price?.trim()?.takeIf { it.isNotEmpty() } ?: item.rent,
                )
            } else {
                item
            }
        },
    )

fun TenantForm.addProperty(property: Property?): TenantForm =
    copy(
        properties = properties + if (property?.serverId != null) {
            TenantPropertyForm(
                propertyId = property.serverId.toString(),
                rent = property.price?.trim()?.takeIf { it.isNotEmpty() } ?: "0",
            )
        } else {
            TenantPropertyForm()
        },
    )

fun leaseNameForId(leaseId: String, leases: List<Lease>): String? {
    val id = leaseId.trim().toIntOrNull() ?: return null
    return leases.firstOrNull { it.serverId == id }?.name
}

fun TenantForm.contactNameErrorIndices(): Set<Int> = contacts.mapIndexedNotNull { index, contact ->
    if (contact.hasNameError()) index else null
}.toSet()

fun TenantForm.propertyIdErrorIndices(): Set<Int> = properties.mapIndexedNotNull { index, property ->
    if (property.hasIdError()) index else null
}.toSet()

fun TenantForm.propertyRentErrorIndices(): Set<Int> = properties.mapIndexedNotNull { index, property ->
    if (property.hasRentError()) index else null
}.toSet()

fun TenantContactForm.isCompletelyBlank(): Boolean =
    name.isBlank() && email.isBlank() && phone1.isBlank() && phone2.isBlank()

fun TenantContactForm.hasNameError(): Boolean = !isCompletelyBlank() && name.isBlank()

fun TenantPropertyForm.hasIdError(): Boolean = propertyId.trim().toIntOrNull()?.let { it > 0 } != true

fun TenantPropertyForm.hasRentValueError(): Boolean = !rent.isValidTenantAmount()

fun TenantPropertyForm.hasEntryDateError(): Boolean = !entryDate.isValidTenantDate()

fun TenantPropertyForm.hasExitDateError(): Boolean = !exitDate.isValidTenantDate()

fun TenantPropertyForm.hasRentError(): Boolean =
    hasRentValueError() ||
        hasEntryDateError() ||
        hasExitDateError() ||
        expenses.any { it.hasAmountError() || it.hasBeginDateError() || it.hasEndDateError() }

fun ExpenseForm.hasAmountError(): Boolean = !amount.isValidTenantAmount()

fun ExpenseForm.hasBeginDateError(): Boolean = !beginDate.isValidTenantDate()

fun ExpenseForm.hasEndDateError(): Boolean = !endDate.isValidTenantDate()

private val TENANT_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

private fun String.isValidTenantDate(): Boolean {
    val value = trim()
    if (value.isEmpty()) return true
    return TENANT_DATE_REGEX.matches(value) && runCatching { LocalDate.parse(value) }.isSuccess
}

private fun String.isValidTenantAmount(): Boolean =
    trim().ifEmpty { "0" }.toBigDecimalOrNull()?.let { it >= BigDecimal.ZERO } == true
