package com.deptos.android.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.deptos.android.R
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.toApiFailure
import kotlin.math.ceil

sealed interface ErrorDisplay {
    data class Resource(@StringRes val res: Int) : ErrorDisplay

    data class Text(val text: String) : ErrorDisplay

    data class Lockout(val retryAfterSeconds: Int?) : ErrorDisplay
}

@StringRes
fun errorCodeRes(code: String?): Int? = when (code?.trim()?.uppercase()) {
    "EMAIL_IN_USE" -> R.string.error_email_in_use
    "COLLABORATOR_ALREADY_EXISTS" -> R.string.error_member_exists
    "MEMBER_LIMIT" -> R.string.error_member_limit
    "CONFLICT_PROPERTY_IN_USE" -> R.string.error_property_in_use
    "CONFLICT_PROPERTY_OCCUPIED" -> R.string.error_property_occupied
    "CONFLICT_LEASE_IN_USE" -> R.string.error_lease_in_use
    "TENANT_TERMINATED" -> R.string.error_tenant_terminated
    "CONFLICT_TENANT_HAS_DEPOSITS" -> R.string.error_tenant_has_deposits
    "CONFLICT_TENANT_HAS_PAYMENTS" -> R.string.error_tenant_has_payments
    "CONFLICT_RENT_HAS_PAYMENTS" -> R.string.error_rent_has_payments
    "INVALID_DATE_RANGE" -> R.string.error_invalid_date_range
    "DEPOSIT_REFUND_EXCEEDS_BALANCE" -> R.string.error_refund_exceeds_balance
    "INVALID_RENEWAL_TERM" -> R.string.error_invalid_renewal_term
    "SMTP_NOT_CONFIGURED" -> R.string.error_smtp_not_configured
    "SMTP_SEND_FAILED" -> R.string.error_smtp_send_failed
    "DOCUMENT_TOO_LARGE" -> R.string.error_document_too_large
    "DOCUMENT_NOT_A_FILE" -> R.string.error_document_not_a_file
    "DOCUMENT_FILE_REQUIRED" -> R.string.error_document_file_required
    "UNSUPPORTED_FILE_TYPE" -> R.string.error_unsupported_file_type
    "CONFLICT_STALE_DELETE" -> R.string.error_conflict_stale_delete
    "IDEMPOTENCY_KEY_CONFLICT" -> R.string.error_idempotency_conflict
    "IDEMPOTENCY_KEY_REQUIRED" -> R.string.error_idempotency_key_required
    "TENANT_PENDING_CHANGES" -> R.string.error_tenant_pending_changes
    "INVALID_CREDENTIALS" -> R.string.error_invalid_credentials
    "OFFLINE_TERMINATE_BLOCKED" -> R.string.error_offline_terminate
    "OFFLINE_PAYMENT_BLOCKED" -> R.string.error_offline_payment
    "OFFLINE_ADJUSTMENT_BLOCKED" -> R.string.error_offline_adjustment
    else -> null
}

private val TECHNICAL_TOKENS = setOf(
    "exception",
    "traceback",
    "stack",
    "sql",
    "sqlite",
    "json",
    "html",
    "http",
    "https",
    "api",
    "null",
    "undefined",
    "none",
    "field",
    "fields",
    "value",
    "values",
    "required",
    "invalid",
    "failed",
    "failure",
    "error",
    "errors",
    "detail",
    "details",
    "msg",
    "loc",
    "debug",
    "timeout",
)

private val ENGLISH_TOKENS = setOf(
    "the",
    "is",
    "are",
    "was",
    "were",
    "be",
    "been",
    "not",
    "found",
    "already",
    "exists",
    "permission",
    "denied",
    "unauthorized",
    "forbidden",
    "conflict",
    "validation",
    "server",
    "must",
    "cannot",
    "could",
    "should",
    "would",
    "with",
    "without",
    "this",
    "that",
    "please",
    "try",
    "again",
    "missing",
    "does",
    "have",
    "has",
    "tenant",
    "property",
    "lease",
    "payment",
    "deposit",
    "email",
    "password",
    "user",
    "account",
    "organization",
    "request",
    "response",
    "only",
    "more",
    "than",
)

private val SPANISH_SIGNAL = Regex(
    "[áéíóúüñ¿¡]|\\b(el|la|los|las|un|una|unos|unas|de|del|al|no|se|que|para|por|con|sin|es|son|" +
        "está|están|tiene|tienen|debe|deben|puede|pueden|fue|hay|más|pero|ya|este|esta|estos|estas|" +
        "su|sus|lo|le|les|como|cada|todo|toda|nombre|fecha|datos|monto|importe|campo|registro|" +
        "propiedad|inquilino|contrato|pago|ajuste|depósito|correo|archivo|organización|usuario|" +
        "servidor|valor|tipo|estado|saldo|período|documento|plantilla)\\b",
)

private val TOKEN_REGEX = Regex("[a-z][a-z0-9_]*")
private val STATUS_CODE_REGEX = Regex("\\b[45]\\d{2}\\b")
private val SNAKE_CASE_REGEX = Regex("[a-z]+_[a-z_]+")

fun sanitizeServerDetail(detail: String?): String? {
    val cleaned = detail?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
    if (cleaned.length !in 3..240) return null
    if (cleaned.any { it == '{' || it == '}' || it == '[' || it == ']' || it == '<' || it == '>' }) return null
    if (cleaned.contains("://")) return null
    if (STATUS_CODE_REGEX.containsMatchIn(cleaned)) return null
    val lower = cleaned.lowercase()
    if (SNAKE_CASE_REGEX.containsMatchIn(lower)) return null
    val tokens = TOKEN_REGEX.findAll(lower).map { it.value }.toList()
    if (tokens.any { it in TECHNICAL_TOKENS || it in ENGLISH_TOKENS || it.contains('_') }) return null
    if (!SPANISH_SIGNAL.containsMatchIn(lower)) return null
    return cleaned
}

@StringRes
private fun baseMessageRes(failure: ApiFailure): Int = when (failure) {
    is ApiFailure.InvalidCredentials -> R.string.error_credentials
    is ApiFailure.LockedOut -> R.string.error_lockout
    is ApiFailure.Unauthorized -> R.string.error_credentials
    is ApiFailure.Forbidden -> R.string.error_forbidden
    is ApiFailure.BadRequest -> R.string.error_bad_request
    is ApiFailure.NotFound -> R.string.error_not_found
    is ApiFailure.Conflict -> R.string.error_conflict
    is ApiFailure.Validation -> R.string.error_validation
    is ApiFailure.Network -> R.string.error_network
    is ApiFailure.Server -> if (failure.statusCode == 0 || failure.statusCode >= 500) {
        R.string.error_server
    } else {
        R.string.error_generic
    }
}

private fun ApiFailure.errorCode(): String? = when (this) {
    is ApiFailure.Unauthorized -> code
    is ApiFailure.Forbidden -> code
    is ApiFailure.Conflict -> code
    is ApiFailure.NotFound -> code
    is ApiFailure.Validation -> code
    is ApiFailure.BadRequest -> code
    else -> null
}

private fun ApiFailure.serverDetail(): String? = when (this) {
    is ApiFailure.Forbidden -> detail
    is ApiFailure.BadRequest -> detail
    is ApiFailure.NotFound -> detail
    is ApiFailure.Conflict -> detail
    is ApiFailure.Validation -> detail
    is ApiFailure.Server -> detail
    else -> null
}

fun errorDisplay(failure: ApiFailure): ErrorDisplay {
    if (failure is ApiFailure.LockedOut) {
        return ErrorDisplay.Lockout(failure.retryAfterSeconds)
    }
    if (failure is ApiFailure.Unauthorized) {
        return ErrorDisplay.Resource(errorCodeRes(failure.code) ?: R.string.error_credentials)
    }
    errorCodeRes(failure.errorCode())?.let { return ErrorDisplay.Resource(it) }
    sanitizeServerDetail(failure.serverDetail())?.let { return ErrorDisplay.Text(it) }
    return ErrorDisplay.Resource(baseMessageRes(failure))
}

@StringRes
fun Throwable.messageRes(): Int = when (val display = errorDisplay(toApiFailure())) {
    is ErrorDisplay.Resource -> display.res
    is ErrorDisplay.Lockout -> R.string.error_lockout
    is ErrorDisplay.Text -> baseMessageRes(toApiFailure())
}

/** Minutos de espera que indica `Retry-After` en el lockout de login. */
fun retryAfterMinutes(seconds: Int?): Int? = seconds?.let { ceil(it / 60.0).toInt().coerceAtLeast(1) }

@Composable
fun Throwable.messageText(): String = errorDisplay(toApiFailure()).text()

@Composable
private fun ErrorDisplay.text(): String = when (this) {
    is ErrorDisplay.Resource -> stringResource(res)
    is ErrorDisplay.Text -> text
    is ErrorDisplay.Lockout -> {
        val minutes = retryAfterMinutes(retryAfterSeconds)
        if (minutes != null) {
            stringResource(R.string.error_lockout_retry, minutes)
        } else {
            stringResource(R.string.error_lockout)
        }
    }
}
