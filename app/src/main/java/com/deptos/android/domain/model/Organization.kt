package com.deptos.android.domain.model

data class CompanyInfo(
    val legalName: String = "",
    val taxId: String = "",
    val legalStructure: String = "",
    val capital: String = "",
    val representative: String = "",
    val manager: String = "",
)

data class Address(
    val street1: String = "",
    val street2: String = "",
    val zipCode: String = "",
    val city: String = "",
    val state: String = "",
    val country: String = "",
)

data class OrganizationContact(
    val name: String = "",
    val email: String = "",
    val phone1: String = "",
    val phone2: String = "",
)

data class BankInfo(
    val name: String = "",
    val accountName: String = "",
    val iban: String = "",
    val bic: String = "",
    val accountNumber: String = "",
    val branch: String = "",
)

data class Organization(
    val id: Int,
    val name: String,
    val isCompany: Boolean = false,
    val companyInfo: CompanyInfo = CompanyInfo(),
    val address: Address = Address(),
    val contact: OrganizationContact? = null,
    val bankInfo: BankInfo = BankInfo(),
    val currency: String = DEFAULT_CURRENCY,
    val currencySymbol: String = DEFAULT_CURRENCY_SYMBOL,
    val locale: String = DEFAULT_LOCALE,
    val timezone: String = DEFAULT_TIMEZONE,
    val logoUrl: String? = null,
    val documentFooter: String? = null,
) {
    val hasConfiguredData: Boolean
        get() = companyInfo.hasData() ||
            address.hasData() ||
            contact?.hasData() == true ||
            bankInfo.hasData() ||
            currency != DEFAULT_CURRENCY ||
            currencySymbol != DEFAULT_CURRENCY_SYMBOL ||
            locale != DEFAULT_LOCALE ||
            timezone != DEFAULT_TIMEZONE ||
            !logoUrl.isNullOrBlank() ||
            !documentFooter.isNullOrBlank()

    companion object {
        const val DEFAULT_CURRENCY = "PYG"
        const val DEFAULT_CURRENCY_SYMBOL = "₲"
        const val DEFAULT_LOCALE = "es"
        const val DEFAULT_TIMEZONE = "America/Asuncion"
    }
}

data class OrganizationPatch(
    val name: String? = null,
    val isCompany: Boolean? = null,
    val companyInfo: CompanyInfo? = null,
    val address: Address? = null,
    val contact: OrganizationContact? = null,
    val bankInfo: BankInfo? = null,
    val currency: String? = null,
    val currencySymbol: String? = null,
    val locale: String? = null,
    val timezone: String? = null,
    val logoUrl: String? = null,
    val documentFooter: String? = null,
)

data class OrganizationMember(
    val id: Int,
    val email: String,
    val firstname: String = "",
    val lastname: String = "",
    val role: RealmRole? = null,
    val isActive: Boolean = true,
) {
    val fullName: String
        get() = listOf(firstname.trim(), lastname.trim()).filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { email }
}

data class NewMember(
    val email: String,
    val firstname: String,
    val lastname: String,
    val password: String,
)

data class MemberUpdate(
    val firstname: String? = null,
    val lastname: String? = null,
    val email: String? = null,
)

private fun CompanyInfo.hasData(): Boolean =
    listOf(legalName, taxId, legalStructure, capital, representative, manager).any { it.isNotBlank() }

private fun Address.hasData(): Boolean =
    listOf(street1, street2, zipCode, city, state, country).any { it.isNotBlank() }

private fun OrganizationContact.hasData(): Boolean =
    listOf(name, email, phone1, phone2).any { it.isNotBlank() }

private fun BankInfo.hasData(): Boolean =
    listOf(name, accountName, iban, bic, accountNumber, branch).any { it.isNotBlank() }
