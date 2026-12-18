package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class CompanyInfoDto(
    @SerialName("legal_name") val legalName: String? = null,
    @SerialName("tax_id") val taxId: String? = null,
    @SerialName("legal_structure") val legalStructure: String? = null,
    val capital: String? = null,
    val representative: String? = null,
    val manager: String? = null,
)

@Serializable
data class AddressDto(
    val street1: String? = null,
    val street2: String? = null,
    @SerialName("zip_code") val zipCode: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
)

@Serializable
data class RealmContactDto(
    val name: String? = null,
    val email: String? = null,
    val phone1: String? = null,
    val phone2: String? = null,
)

@Serializable
data class BankInfoDto(
    val name: String? = null,
    @SerialName("account_name") val accountName: String? = null,
    val iban: String? = null,
    val bic: String? = null,
    @SerialName("account_number") val accountNumber: String? = null,
    val branch: String? = null,
)

@Serializable
data class RealmDto(
    val id: Int,
    val name: String = "",
    @SerialName("is_company") val isCompany: Boolean = false,
    @SerialName("company_info") val companyInfo: CompanyInfoDto? = null,
    val addresses: AddressDto? = null,
    val contacts: RealmContactDto? = null,
    @SerialName("bank_info") val bankInfo: BankInfoDto? = null,
    val currency: String = "PYG",
    @SerialName("currency_symbol") val currencySymbol: String = "₲",
    val locale: String = "es",
    val timezone: String = "America/Asuncion",
    @SerialName("logo_url") val logoUrl: String? = null,
    @SerialName("document_footer") val documentFooter: String? = null,
)

@Serializable
data class RealmUpdateDto(
    val name: String? = null,
    @SerialName("is_company") val isCompany: Boolean? = null,
    @SerialName("company_info") val companyInfo: CompanyInfoDto? = null,
    val addresses: AddressDto? = null,
    val contacts: RealmContactDto? = null,
    @SerialName("bank_info") val bankInfo: BankInfoDto? = null,
    val currency: String? = null,
    @SerialName("currency_symbol") val currencySymbol: String? = null,
    val locale: String? = null,
    val timezone: String? = null,
    @SerialName("logo_url") val logoUrl: String? = null,
    @SerialName("document_footer") val documentFooter: String? = null,
)

@Serializable
data class MemberDto(
    val id: Int,
    val email: String = "",
    val firstname: String = "",
    val lastname: String = "",
    val role: String = "",
    @SerialName("is_active") val isActive: Boolean = true,
)

@Serializable
data class MemberCreateDto(
    val email: String,
    val firstname: String,
    val lastname: String,
    val password: String,
)

@Serializable
data class MemberUpdateDto(
    val email: String? = null,
    val firstname: String? = null,
    val lastname: String? = null,
)

@Serializable
data class MemberResetDto(
    @SerialName("password") val newPass: String,
)
