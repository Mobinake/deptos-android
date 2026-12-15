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
