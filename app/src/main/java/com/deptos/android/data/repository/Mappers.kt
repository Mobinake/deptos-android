package com.deptos.android.data.repository

import com.deptos.android.data.remote.dto.AddressDto
import com.deptos.android.data.remote.dto.BankInfoDto
import com.deptos.android.data.remote.dto.CompanyInfoDto
import com.deptos.android.data.remote.dto.MeDto
import com.deptos.android.data.remote.dto.MemberDto
import com.deptos.android.data.remote.dto.RealmContactDto
import com.deptos.android.data.remote.dto.RealmDto
import com.deptos.android.data.remote.dto.RealmUpdateDto
import com.deptos.android.domain.model.Address
import com.deptos.android.domain.model.BankInfo
import com.deptos.android.domain.model.CompanyInfo
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.OrganizationContact
import com.deptos.android.domain.model.OrganizationMember
import com.deptos.android.domain.model.OrganizationPatch
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.domain.model.UserAccount

fun MeDto.toAccount(): UserAccount = UserAccount(
    id = id,
    email = email,
    firstname = firstname,
    lastname = lastname,
    realmId = realmId,
    role = RealmRole.fromWire(role) ?: RealmRole.COLLABORATOR,
    permissions = permissions.toSet(),
)

fun RealmDto.toDomain(): Organization = Organization(
    id = id,
    name = name,
    isCompany = isCompany,
    companyInfo = companyInfo?.toDomain() ?: CompanyInfo(),
    address = addresses?.toDomain() ?: Address(),
    contact = contacts?.toDomain(),
    bankInfo = bankInfo?.toDomain() ?: BankInfo(),
    currency = currency,
    currencySymbol = currencySymbol,
    locale = locale,
    timezone = timezone,
    logoUrl = logoUrl,
    documentFooter = documentFooter,
)

fun CompanyInfoDto.toDomain(): CompanyInfo = CompanyInfo(
    legalName = legalName.orEmpty(),
    taxId = taxId.orEmpty(),
    legalStructure = legalStructure.orEmpty(),
    capital = capital.orEmpty(),
    representative = representative.orEmpty(),
    manager = manager.orEmpty(),
)

fun AddressDto.toDomain(): Address = Address(
    street1 = street1.orEmpty(),
    street2 = street2.orEmpty(),
    zipCode = zipCode.orEmpty(),
    city = city.orEmpty(),
    state = state.orEmpty(),
    country = country.orEmpty(),
)

fun RealmContactDto.toDomain(): OrganizationContact = OrganizationContact(
    name = name.orEmpty(),
    email = email.orEmpty(),
    phone1 = phone1.orEmpty(),
    phone2 = phone2.orEmpty(),
)

fun BankInfoDto.toDomain(): BankInfo = BankInfo(
    name = name.orEmpty(),
    accountName = accountName.orEmpty(),
    iban = iban.orEmpty(),
    bic = bic.orEmpty(),
    accountNumber = accountNumber.orEmpty(),
    branch = branch.orEmpty(),
)

fun MemberDto.toDomain(): OrganizationMember = OrganizationMember(
    id = id,
    email = email,
    firstname = firstname,
    lastname = lastname,
    role = RealmRole.fromWire(role),
    isActive = isActive,
)

fun OrganizationPatch.toDto(): RealmUpdateDto = RealmUpdateDto(
    name = name,
    isCompany = isCompany,
    companyInfo = companyInfo?.let {
        CompanyInfoDto(
            legalName = it.legalName,
            taxId = it.taxId,
            legalStructure = it.legalStructure,
            capital = it.capital,
            representative = it.representative,
            manager = it.manager,
        )
    },
    addresses = address?.let {
        AddressDto(it.street1, it.street2, it.zipCode, it.city, it.state, it.country)
    },
    contacts = contact?.let { RealmContactDto(it.name, it.email, it.phone1, it.phone2) },
    bankInfo = bankInfo?.let {
        BankInfoDto(
            name = it.name,
            accountName = it.accountName,
            iban = it.iban,
            bic = it.bic,
            accountNumber = it.accountNumber,
            branch = it.branch,
        )
    },
    currency = currency,
    currencySymbol = currencySymbol,
    locale = locale,
    timezone = timezone,
    logoUrl = logoUrl,
    documentFooter = documentFooter,
)

/** Patch completo con los datos editables del formulario de organización. */
fun Organization.toPatch(): OrganizationPatch = OrganizationPatch(
    name = name,
    isCompany = isCompany,
    companyInfo = companyInfo,
    address = address,
    contact = contact,
    bankInfo = bankInfo,
    currency = currency,
    currencySymbol = currencySymbol,
    locale = locale,
    timezone = timezone,
    logoUrl = logoUrl,
    documentFooter = documentFooter,
)
