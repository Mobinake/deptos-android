package com.deptos.android.core.network

import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException

sealed class ApiFailure(message: String? = null, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidCredentials : ApiFailure("Credenciales inválidas")

    class LockedOut(val retryAfterSeconds: Int?) : ApiFailure("Cuenta bloqueada por intentos fallidos")

    class Unauthorized(detail: String = "Sesión vencida", val code: String? = null) : ApiFailure(detail)

    class Forbidden(val detail: String? = null, val code: String? = null) : ApiFailure(detail ?: "Permiso insuficiente")

    class Conflict(val detail: String? = null, val code: String? = null, val field: String? = null) :
        ApiFailure(detail ?: "Conflicto de datos")

    class NotFound(val detail: String? = null, val code: String? = null) : ApiFailure(detail ?: "Recurso inexistente")

    class Validation(val detail: String? = null, val code: String? = null) : ApiFailure(detail ?: "Datos inválidos")

    class BadRequest(val detail: String? = null, val code: String? = null) : ApiFailure(detail ?: "Solicitud inválida")

    class Server(val statusCode: Int, val detail: String? = null) : ApiFailure(detail ?: "Error $statusCode")

    class Network(cause: Throwable) : ApiFailure("Sin conexión con el servidor", cause)
}

/** Cuerpo de error del contrato: `{"error": {"code", "message", "details"}}`. */
data class ErrorPayload(val code: String?, val message: String?)

fun Throwable.toApiFailure(): ApiFailure {
    if (this is ApiFailure) return this
    return when (this) {
        is HttpException -> fromHttp(this)
        is IOException -> ApiFailure.Network(this)
        else -> ApiFailure.Server(0, message)
    }
}

private fun fromHttp(error: HttpException): ApiFailure {
    // El cuerpo de error sólo se puede leer una vez: de ahí salen el mensaje y el code.
    val body = runCatching { error.response()?.errorBody()?.string() }.getOrNull()
    val payload = body?.let(::parseError)
    val detail = payload?.message
    return when (error.code()) {
        400 -> ApiFailure.BadRequest(detail, payload?.code)
        401 -> ApiFailure.Unauthorized(code = payload?.code)
        403 -> ApiFailure.Forbidden(detail, payload?.code)
        404 -> ApiFailure.NotFound(detail, payload?.code)
        409 -> ApiFailure.Conflict(detail, payload?.code, parseField(body))
        422 -> ApiFailure.Validation(detail, payload?.code)
        429 -> ApiFailure.LockedOut(error.response()?.headers()?.get("Retry-After")?.toIntOrNull())
        else -> ApiFailure.Server(error.code(), detail)
    }
}

fun parseError(body: String): ErrorPayload? {
    val root = runCatching { errorJson.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
    val envelope = root["error"] as? JsonObject
    if (envelope != null) {
        return ErrorPayload(code = envelope.string("code"), message = envelope.string("message"))
    }
    return ErrorPayload(code = root.string("code"), message = parseDetail(root))
}

/** `details` del envelope, útil cuando el servidor señala un campo puntual. */
fun parseField(body: String?): String? {
    val root = body?.let { runCatching { errorJson.parseToJsonElement(it) }.getOrNull() } as? JsonObject
        ?: return null
    val details = (root["error"] as? JsonObject)?.get("details") as? JsonObject ?: return null
    return details["field"]?.jsonPrimitive?.contentOrNull
}

private fun parseDetail(root: JsonObject): String? = when (val detail = root["detail"]) {
    is JsonPrimitive -> detail.contentOrNull
    is JsonArray -> detail.mapNotNull(::itemMessage).joinToString("; ").ifBlank { null }
    is JsonObject -> detail.string("message") ?: detail.string("msg")
    else -> null
}

private fun itemMessage(item: JsonElement): String? {
    val obj = item as? JsonObject ?: return (item as? JsonPrimitive)?.contentOrNull
    val message = obj["msg"]?.jsonPrimitive?.contentOrNull ?: return null
    val field = obj["loc"]?.jsonArray
        ?.mapNotNull { it.jsonPrimitive.contentOrNull }
        ?.filterNot { it == "body" }
        ?.joinToString(".")
    return if (field.isNullOrBlank()) message else "$field: $message"
}

private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

private val errorJson = Json { ignoreUnknownKeys = true; isLenient = true }
