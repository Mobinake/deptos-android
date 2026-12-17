package com.deptos.android.ui

import com.deptos.android.R
import com.deptos.android.core.network.ApiFailure
import com.deptos.android.core.network.toApiFailure
import com.deptos.android.testing.errorJson
import com.deptos.android.testing.httpError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorMessagesTest {
    @Test
    fun `mapea codigos conocidos del servidor a mensajes en espanol`() {
        assertEquals(R.string.error_tenant_pending_changes, errorCodeRes("TENANT_PENDING_CHANGES"))
        assertEquals(R.string.error_property_in_use, errorCodeRes(" conflict_property_in_use "))
        assertEquals(R.string.error_tenant_terminated, errorCodeRes("TENANT_TERMINATED"))
        assertEquals(R.string.error_refund_exceeds_balance, errorCodeRes("DEPOSIT_REFUND_EXCEEDS_BALANCE"))
        assertEquals(R.string.error_offline_payment, errorCodeRes("OFFLINE_PAYMENT_BLOCKED"))
        assertEquals(R.string.error_offline_terminate, errorCodeRes("OFFLINE_TERMINATE_BLOCKED"))
        assertNull(errorCodeRes(null))
        assertNull(errorCodeRes("CODIGO_DESCONOCIDO"))
    }

    @Test
    fun `errorDisplay prioriza el codigo sobre el detalle crudo en ingles`() {
        val display = errorDisplay(
            ApiFailure.Conflict("Property has active tenants and cannot be deleted", "CONFLICT_PROPERTY_IN_USE"),
        )

        assertEquals(ErrorDisplay.Resource(R.string.error_property_in_use), display)
    }

    @Test
    fun `errores tecnicos o en ingles no exponen el detail crudo`() {
        assertEquals(
            ErrorDisplay.Resource(R.string.error_validation),
            errorDisplay(ApiFailure.Validation("Field 'email' is invalid", "VALIDATION_ERROR")),
        )
        assertEquals(
            ErrorDisplay.Resource(R.string.error_not_found),
            errorDisplay(ApiFailure.NotFound("Resource not found")),
        )
        assertEquals(
            ErrorDisplay.Resource(R.string.error_bad_request),
            errorDisplay(ApiFailure.BadRequest("Traceback (most recent call last): KeyError: 'name'")),
        )
        assertEquals(
            ErrorDisplay.Resource(R.string.error_server),
            errorDisplay(ApiFailure.Server(500, "Internal Server Error")),
        )
        assertEquals(
            ErrorDisplay.Resource(R.string.error_server),
            errorDisplay(ApiFailure.Server(503, null)),
        )
    }

    @Test
    fun `conserva mensajes claros en espanol generados por la app`() {
        val message = "El inquilino debe sincronizarse antes de registrar depósitos"
        assertEquals(ErrorDisplay.Text(message), errorDisplay(ApiFailure.Validation(message)))
        assertEquals(
            ErrorDisplay.Text("El inquilino está terminado"),
            errorDisplay(ApiFailure.Conflict("El inquilino está terminado", "UNKNOWN")),
        )
        assertEquals(
            ErrorDisplay.Text("Sin conexión a internet. Conectate para registrar pagos."),
            errorDisplay(ApiFailure.Validation("Sin conexión a internet. Conectate para registrar pagos.")),
        )
    }

    @Test
    fun `sanitizeServerDetail rechaza jerga tecnica y acepta frases en espanol`() {
        assertNull(sanitizeServerDetail(null))
        assertNull(sanitizeServerDetail(""))
        assertNull(sanitizeServerDetail("   "))
        assertNull(sanitizeServerDetail("{\"error\": {\"code\": \"X\"}}"))
        assertNull(sanitizeServerDetail("HTTP 500 internal error"))
        assertNull(sanitizeServerDetail("validation_error"))
        assertNull(sanitizeServerDetail("The tenant does not exist"))
        assertNull(sanitizeServerDetail("a".repeat(300)))
        assertNull(sanitizeServerDetail("Temporal"))

        assertEquals(
            "La fecha de fin no puede ser anterior a la fecha de inicio.",
            sanitizeServerDetail("La fecha de fin no puede ser anterior a la fecha de inicio."),
        )
        assertEquals(
            "El nombre es obligatorio",
            sanitizeServerDetail("  El nombre   es obligatorio  "),
        )
    }

    @Test
    fun `lockout y sesion vencida se mapean sin detalle crudo`() {
        val lockout = errorDisplay(ApiFailure.LockedOut(125))
        assertEquals(ErrorDisplay.Lockout(125), lockout)
        assertEquals(3, retryAfterMinutes(125))
        assertEquals(1, retryAfterMinutes(1))
        assertNull(retryAfterMinutes(null))

        assertEquals(
            ErrorDisplay.Resource(R.string.error_credentials),
            errorDisplay(ApiFailure.Unauthorized("Invalid token signature")),
        )
        assertEquals(
            ErrorDisplay.Resource(R.string.error_email_in_use),
            errorDisplay(ApiFailure.Conflict("Email already exists", "EMAIL_IN_USE")),
        )
    }

    @Test
    fun `toApiFailure conserva el codigo del cuerpo para errores 400`() {
        val failure = httpError(
            400,
            errorJson("INVALID_CREDENTIALS", "Incorrect current password"),
        ).toApiFailure()

        assertTrue(failure is ApiFailure.BadRequest)
        assertEquals("INVALID_CREDENTIALS", (failure as ApiFailure.BadRequest).code)
        assertEquals(
            ErrorDisplay.Resource(R.string.error_invalid_credentials),
            errorDisplay(failure),
        )
    }

    @Test
    fun `error de red usa mensaje claro sin detalle tecnico`() {
        assertEquals(
            ErrorDisplay.Resource(R.string.error_network),
            errorDisplay(ApiFailure.Network(java.io.IOException("failed to connect to /10.0.2.2"))),
        )
    }
}
