package com.deptos.android.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.deptos.android.R
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.toApiFailure
import kotlin.math.ceil

@StringRes
fun Throwable.messageRes(): Int = when (toApiFailure()) {
    is ApiFailure.InvalidCredentials -> R.string.error_credentials
    is ApiFailure.LockedOut -> R.string.error_lockout
    is ApiFailure.Unauthorized -> R.string.error_credentials
    is ApiFailure.Forbidden -> R.string.error_forbidden
    is ApiFailure.BadRequest -> R.string.error_bad_request
    is ApiFailure.NotFound -> R.string.error_not_found
    is ApiFailure.Conflict -> R.string.error_conflict
    is ApiFailure.Validation -> R.string.error_validation
    is ApiFailure.Network -> R.string.error_network
    else -> R.string.error_generic
}

fun failureDetail(failure: ApiFailure): String? = when (failure) {
    is ApiFailure.Forbidden -> failure.detail
    is ApiFailure.BadRequest -> failure.detail
    is ApiFailure.NotFound -> failure.detail
    is ApiFailure.Conflict -> failure.detail
    is ApiFailure.Validation -> failure.detail
    is ApiFailure.Server -> failure.detail
    else -> null
}

/** Minutos de espera que indica `Retry-After` en el lockout de login. */
fun retryAfterMinutes(seconds: Int?): Int? = seconds?.let { ceil(it / 60.0).toInt().coerceAtLeast(1) }

@Composable
fun Throwable.messageText(): String {
    val failure = toApiFailure()
    failureDetail(failure)?.let { return it }
    if (failure is ApiFailure.LockedOut) {
        val minutes = retryAfterMinutes(failure.retryAfterSeconds)
        return if (minutes != null) {
            stringResource(R.string.error_lockout_retry, minutes)
        } else {
            stringResource(R.string.error_lockout)
        }
    }
    return stringResource(messageRes())
}
