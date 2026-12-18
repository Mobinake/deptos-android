package com.deptos.android.feature.organization

import com.deptos.android.domain.model.Address
import com.deptos.android.domain.model.BankInfo
import com.deptos.android.domain.model.CompanyInfo
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.OrganizationContact
import com.deptos.android.domain.model.OrganizationPatch
import kotlinx.serialization.Serializable

@Serializable
data class OrganizationForm(
    val name: String = "",
    val isCompany: Boolean = false,
    val legalName: String = "",
    val taxId: String = "",
    val legalStructure: String = "",
    val capital: String = "",
    val representative: String = "",
    val manager: String = "",
    val street1: String = "",
    val street2: String = "",
    val zipCode: String = "",
    val city: String = "",
    val state: String = "",
    val country: String = "",
    val contactName: String = "",
    val contactEmail: String = "",
    val contactPhone: String = "",
    val contactPhone2: String = "",
    val bankName: String = "",
    val bankAccountName: String = "",
    val bankIban: String = "",
    val bankBic: String = "",
    val bankAccountNumber: String = "",
    val bankBranch: String = "",
    val currency: String = Organization.DEFAULT_CURRENCY,
    val currencySymbol: String = Organization.DEFAULT_CURRENCY_SYMBOL,
    val locale: String = Organization.DEFAULT_LOCALE,
    val timezone: String = Organization.DEFAULT_TIMEZONE,
    val logoUrl: String = "",
    val documentFooter: String = "",
)

fun Organization.toForm(): OrganizationForm = OrganizationForm(
    name = name,
    isCompany = isCompany,
    legalName = companyInfo.legalName,
    taxId = companyInfo.taxId,
    legalStructure = companyInfo.legalStructure,
    capital = companyInfo.capital,
    representative = companyInfo.representative,
    manager = companyInfo.manager,
    street1 = address.street1,
    street2 = address.street2,
    zipCode = address.zipCode,
    city = address.city,
    state = address.state,
    country = address.country,
    contactName = contact?.name.orEmpty(),
    contactEmail = contact?.email.orEmpty(),
    contactPhone = contact?.phone1.orEmpty(),
    contactPhone2 = contact?.phone2.orEmpty(),
    bankName = bankInfo.name,
    bankAccountName = bankInfo.accountName,
    bankIban = bankInfo.iban,
    bankBic = bankInfo.bic,
    bankAccountNumber = bankInfo.accountNumber,
    bankBranch = bankInfo.branch,
    currency = currency,
    currencySymbol = currencySymbol,
    locale = locale,
    timezone = timezone,
    logoUrl = logoUrl.orEmpty(),
    documentFooter = documentFooter.orEmpty(),
)

fun OrganizationForm.toPatch(): OrganizationPatch {
    val hasContact = listOf(contactName, contactEmail, contactPhone, contactPhone2).any { it.isNotBlank() }
    return OrganizationPatch(
        name = name.trim(),
        isCompany = isCompany,
        companyInfo = CompanyInfo(
            legalName = legalName.trim(),
            taxId = taxId.trim(),
            legalStructure = legalStructure.trim(),
            capital = capital.trim(),
            representative = representative.trim(),
            manager = manager.trim(),
        ),
        address = Address(
            street1 = street1.trim(),
            street2 = street2.trim(),
            zipCode = zipCode.trim(),
            city = city.trim(),
            state = state.trim(),
            country = country.trim(),
        ),
        contact = if (hasContact) {
            OrganizationContact(
                name = contactName.trim(),
                email = contactEmail.trim(),
                phone1 = contactPhone.trim(),
                phone2 = contactPhone2.trim(),
            )
        } else {
            null
        },
        bankInfo = BankInfo(
            name = bankName.trim(),
            accountName = bankAccountName.trim(),
            iban = bankIban.trim(),
            bic = bankBic.trim(),
            accountNumber = bankAccountNumber.trim(),
            branch = bankBranch.trim(),
        ),
        currency = currency.trim(),
        currencySymbol = currencySymbol.trim(),
        locale = locale.trim(),
        timezone = timezone.trim(),
        logoUrl = logoUrl.trim().ifEmpty { null },
        documentFooter = documentFooter.trim().ifEmpty { null },
    )
}
