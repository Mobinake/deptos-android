package com.deptos.android.testing

import com.deptos.android.core.network.AuthInterceptor
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.core.network.TokenAuthenticator
import com.deptos.android.data.remote.DeptosApi
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

val testJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

fun deptosApi(baseUrl: HttpUrl, client: OkHttpClient = OkHttpClient()): DeptosApi =
    Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(testJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(DeptosApi::class.java)

fun authedClient(tokens: SessionTokens, authenticator: TokenAuthenticator): OkHttpClient =
    OkHttpClient.Builder()
        .addInterceptor(AuthInterceptor(tokens))
        .authenticator(authenticator)
        .build()

fun meJson(
    id: Int = 1,
    role: String = "owner",
    realmId: Int = 10,
    permissions: List<String> = listOf("realm.view", "realm.manage", "realm.manage_members"),
): String = """
    {
      "id": $id,
      "email": "${TestData.email}",
      "firstname": "Dueño",
      "lastname": "Org",
      "realm_id": $realmId,
      "role": "$role",
      "permissions": [${permissions.joinToString(",") { "\"$it\"" }}]
    }
""".trimIndent()

fun tokenJson(
    accessToken: String = TestData.accessToken,
    refreshToken: String = TestData.refreshToken,
    role: String = "owner",
): String = """
    {
      "access_token": "$accessToken",
      "refresh_token": "$refreshToken",
      "token_type": "bearer",
      "expires_in": 900,
      "user": ${meJson(role = role)}
    }
""".trimIndent()

fun realmJson(
    id: Int = 10,
    name: String = TestData.realmName,
    currency: String = "PYG",
): String = """
    {
      "id": $id,
      "name": "$name",
      "is_company": true,
      "owner_id": 1,
      "collaborator_id": null,
      "currency": "$currency",
      "currency_symbol": "₲",
      "locale": "es",
      "timezone": "America/Asuncion",
      "company_info": {
        "legal_name": "$name S.A.",
        "tax_id": "80012345-6",
        "legal_structure": "Sociedad Anónima",
        "capital": "100000000",
        "representative": "Dueño",
        "manager": "Encargado"
      },
      "addresses": {"street1": "Av. Siempreviva 742", "street2": "", "zip_code": "1001", "city": "Asunción", "state": "Capital", "country": "Paraguay"},
      "contacts": {"name": "Dueño", "email": "${TestData.email}", "phone1": "0981", "phone2": ""},
      "bank_info": {"name": "Banco", "account_name": "$name", "iban": "PY00TEST", "bic": "BANCPYPA", "account_number": "000-111", "branch": "Central"},
      "smtp_config": {"server": null, "port": null, "encryption": null, "user": null, "from_email": null, "reply_to_email": null, "password_configured": false},
      "created_at": "2026-12-01T10:00:00Z",
      "updated_at": "2026-12-01T10:00:00Z"
    }
""".trimIndent()

fun errorJson(code: String, message: String): String =
    """{"error": {"code": "$code", "message": "$message", "details": {"field": "email"}}}"""

/** Cuerpo del request registrado por MockWebServer como texto. */
fun mockwebserver3.RecordedRequest.bodyText(): String = body?.utf8().orEmpty()

fun tenantJson(
    id: Int = 21,
    name: String = "Inquilino " + TestData.email.take(4),
    leaseId: Int = 3,
    status: String = "active",
    updatedAt: String = "2026-12-02T10:00:00Z",
    terminationDate: String? = null,
    endDate: String = "2026-12-31",
    renewalCount: Int = 0,
    lastRenewedAt: String? = null,
    depositBalance: String = "1500000.00",
    contactsJson: String =
        """[{"id":1,"name":"Contacto Uno","email":null,"phone1":"0981","phone2":null}]""",
    propertiesJson: String =
        """[{"id":2,"property_id":5,"rent":"1500000.00","expenses":[{"title":"Expensas","amount":"100000.00","begin_date":null,"end_date":null}],"entry_date":"2026-01-01","exit_date":null}]""",
    depositsJson: String =
        """[{"id":3,"kind":"entry","amount":"1500000.00","date":"2026-01-05","payment_type":"transfer","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}]""",
): String {
    val termination = if (terminationDate == null) "null" else "\"$terminationDate\""
    val lastRenewed = if (lastRenewedAt == null) "null" else "\"$lastRenewedAt\""
    return """
    {
      "id": $id,
      "reference": "REF-$id",
      "lease_id": $leaseId,
      "name": "$name",
      "is_company": false,
      "company": null,
      "manager": null,
      "legal_form": null,
      "tax_id": null,
      "capital": null,
      "street1": "Av. Siempreviva 742",
      "street2": null,
      "zip_code": "1001",
      "city": "Asunción",
      "state": "Capital",
      "country": "Paraguay",
      "begin_date": "2026-01-01",
      "end_date": "$endDate",
      "termination_date": $termination,
      "is_vat": false,
      "vat_ratio": "0.00",
      "discount": "0.00",
      "expected_security_deposit": "1500000.00",
      "renewal_count": $renewalCount,
      "last_renewed_at": $lastRenewed,
      "status": "$status",
      "contacts": $contactsJson,
      "properties": $propertiesJson,
      "deposits": $depositsJson,
      "deposit_balance": "$depositBalance",
      "created_at": "2026-12-01T10:00:00Z",
      "updated_at": "$updatedAt"
    }
    """.trimIndent()
}

fun tenantPageJson(items: String, total: Int = if (items.isBlank()) 0 else 1): String =
    """{"items":[$items],"total":$total,"limit":200,"offset":0}"""

fun syncPullJson(
    serverTime: String = "2026-12-02T10:00:00Z",
    propertiesJson: String = "",
    leasesJson: String = "",
    tenantsJson: String = "",
    rentsJson: String = "",
    templatesJson: String = "",
    documentsJson: String = "",
    removedPropertyIds: List<Int> = emptyList(),
    removedLeaseIds: List<Int> = emptyList(),
    removedTenantIds: List<Int> = emptyList(),
    removedRentIds: List<Int> = emptyList(),
    removedTemplateIds: List<Int> = emptyList(),
    removedDocumentIds: List<Int> = emptyList(),
): String {
    val removedProperties = removedPropertyIds.joinToString(",")
    val removedLeases = removedLeaseIds.joinToString(",")
    val removedTenants = removedTenantIds.joinToString(",")
    val removedRents = removedRentIds.joinToString(",")
    val removedTemplates = removedTemplateIds.joinToString(",")
    val removedDocuments = removedDocumentIds.joinToString(",")
    return """
    {
      "server_time": "$serverTime",
      "properties": [$propertiesJson],
      "leases": [$leasesJson],
      "tenants": [$tenantsJson],
      "rents": [$rentsJson],
      "templates": [$templatesJson],
      "documents": [$documentsJson],
      "removed_property_ids": [$removedProperties],
      "removed_lease_ids": [$removedLeases],
      "removed_tenant_ids": [$removedTenants],
      "removed_rent_ids": [$removedRents],
      "removed_template_ids": [$removedTemplates],
      "removed_document_ids": [$removedDocuments]
    }
    """.trimIndent()
}

fun templateJson(
    id: Int = 3,
    realmId: Int = 10,
    name: String = "Contrato base",
    description: String? = "Plantilla de contrato",
    kind: String = "text",
    text: String? = "Cuerpo del contrato",
    createdAt: String = "2026-12-01T10:00:00Z",
    updatedAt: String = "2026-12-01T10:00:00Z",
): String {
    val descriptionJson = if (description == null) "null" else "\"$description\""
    val textJson = if (text == null) "null" else "\"$text\""
    return """{"id":$id,"realm_id":$realmId,"name":"$name","description":$descriptionJson,"kind":"$kind","text":$textJson,"created_at":"$createdAt","updated_at":"$updatedAt"}"""
}

fun documentJson(
    id: Int = 4,
    realmId: Int = 10,
    tenantId: Int? = 1,
    name: String = "Recibo enero",
    kind: String = "file",
    text: String? = null,
    mimeType: String? = "application/pdf",
    fileSize: Int? = 2048,
    expiryDate: String? = "2027-01-01",
    createdAt: String = "2026-12-01T10:00:00Z",
    updatedAt: String = "2026-12-01T10:00:00Z",
): String {
    val tenantJson = tenantId?.toString() ?: "null"
    val textJson = if (text == null) "null" else "\"$text\""
    val mimeJson = if (mimeType == null) "null" else "\"$mimeType\""
    val sizeJson = fileSize?.toString() ?: "null"
    val expiryJson = if (expiryDate == null) "null" else "\"$expiryDate\""
    return """{"id":$id,"realm_id":$realmId,"tenant_id":$tenantJson,"name":"$name","kind":"$kind","text":$textJson,"mime_type":$mimeJson,"file_size":$sizeJson,"expiry_date":$expiryJson,"created_at":"$createdAt","updated_at":"$updatedAt"}"""
}

fun propertyJson(
    id: Int = 5,
    name: String = "Depto Centro",
    city: String? = "Asunción",
): String {
    val cityJson = if (city == null) "null" else "\"$city\""
    return """{"id":$id,"name":"$name","type":"apartment","description":null,"city":$cityJson,"status":"vacant"}"""
}

fun leaseJson(
    id: Int = 3,
    name: String = "Mensual",
    description: String? = null,
): String {
    val descriptionJson = if (description == null) "null" else "\"$description\""
    return """{"id":$id,"name":"$name","description":$descriptionJson,"number_of_terms":12,"time_range":"months","active":true,"auto_renew":false}"""
}

fun searchJson(
    q: String,
    propertiesJson: String = "",
    leasesJson: String = "",
    tenantsJson: String = "",
): String =
    """{"q":"$q","properties":[$propertiesJson],"leases":[$leasesJson],"tenants":[$tenantsJson]}"""

fun contractNearRenewalJson(
    tenantId: Int,
    tenantName: String,
    endDate: String,
    daysRemaining: Int,
    reference: String? = "REF-$tenantId",
    propertyIds: List<Int> = emptyList(),
    propertyNames: List<String> = emptyList(),
): String {
    val referenceJson = if (reference == null) "null" else "\"$reference\""
    val ids = propertyIds.joinToString(",")
    val names = propertyNames.joinToString(",") { "\"$it\"" }
    return """{"tenant_id":$tenantId,"tenant_name":"$tenantName","reference":$referenceJson,"end_date":"$endDate","days_remaining":$daysRemaining,"property_ids":[$ids],"property_names":[$names]}"""
}

fun rentSummaryJson(
    id: Int = 101,
    tenantId: Int = 21,
    tenantName: String = "Inquilino Centro",
    term: Long = 2026120100L,
    periodStart: String = "2026-12-01",
    periodEnd: String = "2026-12-31",
    dueDate: String = "2026-12-05",
    preTaxAmount: String = "1500000.00",
    charges: String = "100000.00",
    debts: String = "0.00",
    discount: String = "0.00",
    vat: String = "0.00",
    balance: String = "0.00",
    grandTotal: String = "1600000.00",
    payment: String = "0.00",
    remaining: String = "1600000.00",
    status: String = "unpaid",
    updatedAt: String = "2026-12-02T10:00:00Z",
): String = """
    {
      "id": $id,
      "tenant_id": $tenantId,
      "tenant_name": "$tenantName",
      "term": $term,
      "period_start": "$periodStart",
      "period_end": "$periodEnd",
      "due_date": "$dueDate",
      "pre_tax_amount": "$preTaxAmount",
      "charges": "$charges",
      "debts": "$debts",
      "discount": "$discount",
      "vat": "$vat",
      "balance": "$balance",
      "grand_total": "$grandTotal",
      "payment": "$payment",
      "remaining": "$remaining",
      "status": "$status",
      "created_at": "2026-12-01T10:00:00Z",
      "updated_at": "$updatedAt"
    }
""".trimIndent()

fun monthlyRentsJson(
    year: Int = 2026,
    month: Int = 12,
    itemsJson: String = "",
    count: Int = if (itemsJson.isBlank()) 0 else 1,
    paidCount: Int = 0,
    partiallyPaidCount: Int = 0,
    unpaidCount: Int = count,
    notDueCount: Int = 0,
    grandTotal: String = "1600000.00",
    payment: String = "0.00",
    remaining: String = "1600000.00",
): String = """
    {
      "year": $year,
      "month": $month,
      "items": [$itemsJson],
      "totals": {
        "count": $count,
        "paid_count": $paidCount,
        "partially_paid_count": $partiallyPaidCount,
        "unpaid_count": $unpaidCount,
        "not_due_count": $notDueCount,
        "pre_tax_amount": "1500000.00",
        "charges": "100000.00",
        "debts": "0.00",
        "discount": "0.00",
        "vat": "0.00",
        "balance": "0.00",
        "grand_total": "$grandTotal",
        "payment": "$payment",
        "remaining": "$remaining"
      }
    }
""".trimIndent()

fun tenantRentsJson(
    tenantId: Int = 21,
    tenantName: String = "Inquilino Centro",
    itemsJson: String = "",
): String = """
    {
      "tenant_id": $tenantId,
      "tenant_name": "$tenantName",
      "items": [$itemsJson]
    }
""".trimIndent()

fun rentDetailJson(
    id: Int = 101,
    tenantId: Int = 21,
    tenantName: String = "Inquilino Centro",
    term: Long = 2026120100L,
    status: String = "unpaid",
    preTaxAmount: String = "1500000.00",
    charges: String = "100000.00",
    debts: String = "0.00",
    discount: String = "0.00",
    vat: String = "0.00",
    balance: String = "0.00",
    grandTotal: String = "1600000.00",
    payment: String = "0.00",
    remaining: String = "1600000.00",
    debtsJson: String = "",
    discountsJson: String = "",
    vatsJson: String = "",
    paymentsJson: String = "",
    updatedAt: String = "2026-12-02T10:00:00Z",
): String = """
    {
      "id": $id,
      "tenant_id": $tenantId,
      "tenant_name": "$tenantName",
      "term": $term,
      "period_start": "2026-12-01",
      "period_end": "2026-12-31",
      "due_date": "2026-12-05",
      "status": "$status",
      "pre_tax_amounts": [
        {
          "id": 1,
          "kind": "pre_tax",
          "source": "contract",
          "description": "Depto Centro",
          "amount": "$preTaxAmount",
          "property_id": 5,
          "created_at": "2026-12-01T10:00:00Z"
        }
      ],
      "charges": [
        {
          "id": 2,
          "kind": "charge",
          "source": "contract",
          "description": "Expensas",
          "amount": "$charges",
          "property_id": 5,
          "created_at": "2026-12-01T10:00:00Z"
        }
      ],
      "debts": [$debtsJson],
      "discounts": [$discountsJson],
      "vats": [$vatsJson],
      "payments": [$paymentsJson],
      "total": {
        "pre_tax_amount": "$preTaxAmount",
        "charges": "$charges",
        "debts": "$debts",
        "discount": "$discount",
        "vat": "$vat",
        "balance": "$balance",
        "grand_total": "$grandTotal",
        "payment": "$payment",
        "remaining": "$remaining"
      },
      "created_at": "2026-12-01T10:00:00Z",
      "updated_at": "$updatedAt"
    }
""".trimIndent()

fun tenantTerminationJson(
    tenantBody: String = tenantJson(
        id = 21,
        status = "terminated",
        terminationDate = "2026-06-15",
        depositBalance = "500000.00",
        propertiesJson = """[{"id":2,"property_id":5,"rent":"1500000.00","expenses":[],"entry_date":"2026-01-01","exit_date":"2026-06-15"}]""",
    ),
    terminationDate: String = "2026-06-15",
    finalRentBalance: String = "750000.00",
    depositReceived: String = "1500000.00",
    depositRefunded: String = "1000000.00",
    depositNet: String = "500000.00",
    netSettlement: String = "250000.00",
    closedFutureRentsCount: Int = 6,
    recalculatedRentsCount: Int = 1,
    notes: String? = "Cierre acordado",
    releasedPropertiesJson: String =
        """[{"property_id":5,"property_name":"Depto Centro","entry_date":"2026-01-01","exit_date":"$terminationDate","status":"vacant"}]""",
): String {
    val notesJson = if (notes == null) "null" else "\"$notes\""
    return """
    {
      "tenant": $tenantBody,
      "settlement": {
        "termination_date": "$terminationDate",
        "final_rent_balance": "$finalRentBalance",
        "deposit_received": "$depositReceived",
        "deposit_refunded": "$depositRefunded",
        "deposit_net": "$depositNet",
        "net_settlement": "$netSettlement",
        "closed_future_rents_count": $closedFutureRentsCount,
        "recalculated_rents_count": $recalculatedRentsCount,
        "notes": $notesJson
      },
      "released_properties": $releasedPropertiesJson
    }
    """.trimIndent()
}

fun topDebtorJson(
    tenantId: Int = 1,
    tenantName: String = "Ana",
    totalDebt: String = "500000.00",
    monthsOwed: Int = 2,
    propertyNames: List<String> = listOf("Depto A"),
): String {
    val names = propertyNames.joinToString(",") { "\"$it\"" }
    return """{"tenant_id":$tenantId,"tenant_name":"$tenantName","total_debt":"$totalDebt","months_owed":$monthsOwed,"property_names":[$names]}"""
}

fun dashboardSummaryJson(
    year: Int = 2026,
    month: Int = 12,
    total: Int = 3,
    occupied: Int = 2,
    vacant: Int = 1,
    occupancyRate: String = "66.67",
    expected: String = "1500000.00",
    collected: String = "1000000.00",
    pending: String = "500000.00",
    nearRenewalJson: String = "",
    topDebtorsJson: String = topDebtorJson(),
): String = """
    {
      "period": {"year": $year, "month": $month},
      "properties": {"total": $total, "occupied": $occupied, "vacant": $vacant, "occupancy_rate": "$occupancyRate"},
      "month": {"expected": "$expected", "collected": "$collected", "pending": "$pending"},
      "near_renewal": [$nearRenewalJson],
      "top_debtors": [$topDebtorsJson]
    }
""".trimIndent()

fun todoJson(
    key: String,
    label: String,
    completed: Boolean,
    blocked: Boolean = false,
    optional: Boolean = false,
): String = """{"key":"$key","label":"$label","completed":$completed,"blocked":$blocked,"optional":$optional}"""

fun todosJson(itemsJson: String): String = """{"items":[$itemsJson]}"""

fun activityMonthJson(
    month: Int,
    total: String = "0.00",
    paid: String = "0.00",
    balance: String = "0.00",
): String = """{"month":$month,"total":"$total","paid":"$paid","balance":"$balance"}"""

fun activityTenantJson(
    tenantId: Int = 1,
    tenantName: String = "Ana",
    reference: String? = "C-1",
    monthsJson: String = "",
): String {
    val referenceJson = if (reference == null) "null" else "\"$reference\""
    return """{"tenant_id":$tenantId,"tenant_name":"$tenantName","reference":$referenceJson,"months":[$monthsJson]}"""
}

fun dashboardActivityJson(year: Int = 2026, tenantsJson: String = ""): String =
    """{"year":$year,"tenants":[$tenantsJson]}"""

fun memberJson(
    id: Int = 5,
    email: String = "colab@deptos.test",
    firstname: String = "Ana",
    lastname: String = "Pérez",
    role: String = "collaborator",
    isActive: Boolean = true,
): String = """
    {
      "id": $id,
      "email": "$email",
      "firstname": "$firstname",
      "lastname": "$lastname",
      "role": "$role",
      "is_active": $isActive
    }
""".trimIndent()

fun deleteCheckJson(
    resource: String = "property",
    id: Int = 1,
    name: String = "Casa 1",
    blocked: Boolean = false,
    reason: String? = null,
    countsJson: String = "{}",
): String {
    val reasonJson = if (reason == null) "null" else "\"$reason\""
    return """{"resource":"$resource","id":$id,"name":"$name","blocked":$blocked,"reason":$reasonJson,"counts":$countsJson}"""
}

fun duplicateWarningJson(
    fieldsJson: String = "[\"name\"]",
    matchesJson: String = "[{\"id\":2,\"name\":\"Casa 1\",\"tax_id\":null}]",
    message: String = "Ya existe una propiedad con el mismo nombre: Casa 1.",
): String = """{"fields":$fieldsJson,"matches":$matchesJson,"message":"$message"}"""

fun whatsappReminderItemJson(
    tenantId: Int = 1,
    tenantName: String = "Ana Pérez",
    tenantUrl: String = "/api/v1/tenants/$tenantId",
    phone: String? = "+595981123456",
    phoneValid: Boolean = true,
    waUrl: String? = "https://wa.me/595981123456?text=Hola%20Ana",
    totalDebt: String = "1500000.00",
    unpaidRentsJson: String = "",
    contractJson: String? =
        """{"end_date":"2027-01-15","days_remaining":28}""",
    documentsJson: String = "",
    message: String = "Hola Ana, tenés pendientes de pago.",
): String {
    val phoneJson = if (phone == null) "null" else "\"$phone\""
    val waJson = if (waUrl == null) "null" else "\"$waUrl\""
    val contractValue = contractJson ?: "null"
    return """
    {
      "tenant_id": $tenantId,
      "tenant_name": "$tenantName",
      "tenant_url": "$tenantUrl",
      "phone": $phoneJson,
      "phone_valid": $phoneValid,
      "wa_url": $waJson,
      "total_debt": "$totalDebt",
      "unpaid_rents": [$unpaidRentsJson],
      "contract": $contractValue,
      "documents": [$documentsJson],
      "message": "$message"
    }
    """.trimIndent()
}

fun whatsappRemindersJson(
    unpaidDays: Int = 0,
    contractDays: Int = 30,
    documentDays: Int = 30,
    generatedAt: String = "2026-12-18T14:00:00Z",
    itemsJson: String = "",
): String = """{"thresholds":{"unpaid_days":$unpaidDays,"contract_days":$contractDays,"document_days":$documentDays},""" +
    """"generated_at":"$generatedAt","items":[$itemsJson]}"""

fun paymentMethodJson(
    id: Int = 1,
    code: String = "transfer",
    name: String = "Transferencia",
    isStandard: Boolean = true,
    active: Boolean = true,
    createdAt: String = "2026-12-01T10:00:00Z",
    updatedAt: String = "2026-12-01T10:00:00Z",
): String = """{"id":$id,"code":"$code","name":"$name","is_standard":$isStandard,"active":$active,"created_at":"$createdAt","updated_at":"$updatedAt"}"""

fun receiptSeriesJson(
    id: Int = 1,
    name: String? = "Recibos 2026",
    prefix: String = "R",
    initialNumber: Int = 1,
    currentNumber: Int? = null,
    nextNumber: Int = 1,
    timbrado: String? = "12345678",
    validFrom: String? = "2026-01-01",
    validUntil: String? = "2026-12-31",
    active: Boolean = true,
    createdAt: String = "2026-12-01T10:00:00Z",
    updatedAt: String = "2026-12-01T10:00:00Z",
): String {
    val nameJson = if (name == null) "null" else "\"$name\""
    val currentJson = currentNumber?.toString() ?: "null"
    val timbradoJson = if (timbrado == null) "null" else "\"$timbrado\""
    val fromJson = if (validFrom == null) "null" else "\"$validFrom\""
    val untilJson = if (validUntil == null) "null" else "\"$validUntil\""
    return """{"id":$id,"name":$nameJson,"prefix":"$prefix","initial_number":$initialNumber,"current_number":$currentJson,"next_number":$nextNumber,"timbrado":$timbradoJson,"valid_from":$fromJson,"valid_until":$untilJson,"active":$active,"created_at":"$createdAt","updated_at":"$updatedAt"}"""
}

fun rentPaymentJson(
    id: Int = 50,
    date: String = "2026-12-03",
    amount: String = "600000.00",
    paymentType: String? = "other",
    paymentMethod: String? = null,
    paymentMethodLabel: String? = null,
    receiptSeriesId: Int? = null,
    receiptNumber: Int? = null,
    receiptPrefix: String? = null,
    receiptLabel: String? = null,
    reference: String? = null,
    createdAt: String = "2026-12-03T10:00:00Z",
    updatedAt: String = "2026-12-03T10:00:00Z",
): String {
    val paymentTypeJson = if (paymentType == null) "null" else "\"$paymentType\""
    val methodJson = if (paymentMethod == null) "null" else "\"$paymentMethod\""
    val methodLabelJson = if (paymentMethodLabel == null) "null" else "\"$paymentMethodLabel\""
    val seriesJson = receiptSeriesId?.toString() ?: "null"
    val numberJson = receiptNumber?.toString() ?: "null"
    val prefixJson = if (receiptPrefix == null) "null" else "\"$receiptPrefix\""
    val receiptLabelJson = if (receiptLabel == null) "null" else "\"$receiptLabel\""
    val referenceJson = if (reference == null) "null" else "\"$reference\""
    return """{"id":$id,"date":"$date","amount":"$amount","payment_type":$paymentTypeJson,"payment_method":$methodJson,"payment_method_label":$methodLabelJson,"receipt_series_id":$seriesJson,"receipt_number":$numberJson,"receipt_prefix":$prefixJson,"receipt_label":$receiptLabelJson,"reference":$referenceJson,"created_at":"$createdAt","updated_at":"$updatedAt"}"""
}
