package com.deptos.android.data.remote

import com.deptos.android.data.remote.dto.DeleteCheckDto
import com.deptos.android.data.remote.dto.LeaseDto
import com.deptos.android.data.remote.dto.PropertyDto
import com.deptos.android.data.remote.dto.TenantDto
import com.deptos.android.testing.deleteCheckJson
import com.deptos.android.testing.duplicateWarningJson
import com.deptos.android.testing.leaseJson
import com.deptos.android.testing.propertyJson
import com.deptos.android.testing.testJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyDtosTest {
    @Test
    fun `delete check decodifica conteos anidados y bloqueo`() {
        val dto = testJson.decodeFromString<DeleteCheckDto>(
            deleteCheckJson(
                resource = "tenant",
                id = 21,
                name = "Ana Pérez",
                blocked = true,
                reason = "El inquilino tiene depósitos o pagos registrados.",
                countsJson = "{\"rents\":3,\"rent_payments\":2,\"deposit_entries\":1}",
            ),
        )

        assertEquals("tenant", dto.resource)
        assertEquals(21, dto.id)
        assertEquals("Ana Pérez", dto.name)
        assertTrue(dto.blocked)
        assertEquals("El inquilino tiene depósitos o pagos registrados.", dto.reason)
        assertEquals(3, dto.counts["rents"])
        assertEquals(2, dto.counts["rent_payments"])
        assertEquals(1, dto.counts["deposit_entries"])
    }

    @Test
    fun `delete check sin bloqueo ni reason admite nulos`() {
        val dto = testJson.decodeFromString<DeleteCheckDto>(
            deleteCheckJson(countsJson = "{\"tenant_assignments\":0,\"active_tenants\":0}"),
        )

        assertFalse(dto.blocked)
        assertNull(dto.reason)
        assertEquals(0, dto.counts["tenant_assignments"])
    }

    @Test
    fun `property out incluye duplicate warning opcional`() {
        val withWarning = "{\"id\":12,\"name\":\"Casa 1\",\"type\":\"apartment\",\"status\":\"vacant\"," +
            "\"duplicate_warning\":${duplicateWarningJson()}}"
        val dto = testJson.decodeFromString<PropertyDto>(withWarning)

        val warning = dto.duplicateWarning
        assertEquals(listOf("name"), warning?.fields)
        assertEquals(2, warning?.matches?.single()?.id)
        assertEquals("Casa 1", warning?.matches?.single()?.name)
        assertNull(warning?.matches?.single()?.taxId)
        assertEquals("Ya existe una propiedad con el mismo nombre: Casa 1.", warning?.message)

        val withoutWarning = testJson.decodeFromString<PropertyDto>(propertyJson(id = 13))
        assertNull(withoutWarning.duplicateWarning)
    }

    @Test
    fun `tenant out incluye duplicate warning con tax id`() {
        val warning = duplicateWarningJson(
            fieldsJson = "[\"tax_id\"]",
            matchesJson = "[{\"id\":7,\"name\":\"Otro\",\"tax_id\":\"800123\"}]",
            message = "Ya existe un inquilino activo con el mismo nombre o documento: Otro.",
        )
        val withWarning = "{\"id\":22,\"lease_id\":3,\"name\":\"Otro\",\"begin_date\":\"2026-01-01\"," +
            "\"end_date\":\"2026-12-31\",\"duplicate_warning\":$warning}"
        val dto = testJson.decodeFromString<TenantDto>(withWarning)

        val parsed = dto.duplicateWarning
        assertEquals(listOf("tax_id"), parsed?.fields)
        assertEquals("800123", parsed?.matches?.single()?.taxId)
        assertTrue(parsed?.message.orEmpty().contains("documento"))
    }

    @Test
    fun `lease out incluye duplicate warning opcional`() {
        val warning = duplicateWarningJson(
            fieldsJson = "[\"name\"]",
            matchesJson = "[{\"id\":4,\"name\":\"Mensual 12\"}]",
            message = "Ya existe un plan de contrato con el mismo nombre: Mensual 12.",
        )
        val withWarning = "{\"id\":15,\"name\":\"Mensual 12\",\"number_of_terms\":12," +
            "\"time_range\":\"months\",\"duplicate_warning\":$warning}"
        val dto = testJson.decodeFromString<LeaseDto>(withWarning)

        val parsed = dto.duplicateWarning
        assertEquals(listOf("name"), parsed?.fields)
        assertEquals(4, parsed?.matches?.single()?.id)
        assertEquals("Mensual 12", parsed?.matches?.single()?.name)
        assertEquals("Ya existe un plan de contrato con el mismo nombre: Mensual 12.", parsed?.message)

        val withoutWarning = testJson.decodeFromString<LeaseDto>(leaseJson(id = 16))
        assertNull(withoutWarning.duplicateWarning)
    }
}
