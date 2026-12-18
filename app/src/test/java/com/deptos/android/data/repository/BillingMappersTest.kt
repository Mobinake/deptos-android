package com.deptos.android.data.repository

import com.deptos.android.data.remote.dto.PaymentMethodDto
import com.deptos.android.data.remote.dto.ReceiptSeriesDto
import com.deptos.android.data.remote.dto.RentDetailDto
import com.deptos.android.data.remote.dto.RentPaymentDto
import com.deptos.android.data.remote.dto.RentPaymentInDto
import com.deptos.android.data.remote.dto.SecurityDepositDto
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.RentPaymentDraft
import com.deptos.android.domain.model.SecurityDepositDraft
import com.deptos.android.domain.model.SecurityDepositKind
import com.deptos.android.testing.paymentMethodJson
import com.deptos.android.testing.receiptSeriesJson
import com.deptos.android.testing.rentDetailJson
import com.deptos.android.testing.rentPaymentJson
import com.deptos.android.testing.testJson
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingMappersTest {
    @Test
    fun `payment method dto parsea campos exactos y mapea al dominio`() {
        val dto = testJson.decodeFromString<PaymentMethodDto>(
            paymentMethodJson(
                id = 7,
                code = "alias_sipap",
                name = "Alias SIPAP",
                isStandard = false,
                active = true,
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-02T10:00:00Z",
            ),
        )
        assertEquals(7, dto.id)
        assertEquals("alias_sipap", dto.code)
        assertEquals("Alias SIPAP", dto.name)
        assertFalse(dto.isStandard)
        assertTrue(dto.active)
        assertEquals("2026-12-01T10:00:00Z", dto.createdAt)
        val domain = dto.toDomain()
        assertEquals("alias_sipap", domain.code)
        assertEquals("Alias SIPAP", domain.name)
        assertFalse(domain.isStandard)
    }

    @Test
    fun `receipt series dto parsea campos exactos y mapea al dominio`() {
        val dto = testJson.decodeFromString<ReceiptSeriesDto>(
            receiptSeriesJson(
                id = 3,
                name = "Recibos 2026",
                prefix = "R",
                initialNumber = 100,
                currentNumber = 104,
                nextNumber = 105,
                timbrado = "80012345",
                validFrom = "2026-01-01",
                validUntil = "2026-12-31",
                active = true,
            ),
        )
        assertEquals(3, dto.id)
        assertEquals("Recibos 2026", dto.name)
        assertEquals("R", dto.prefix)
        assertEquals(100, dto.initialNumber)
        assertEquals(104, dto.currentNumber)
        assertEquals(105, dto.nextNumber)
        assertEquals("80012345", dto.timbrado)
        assertEquals("2026-01-01", dto.validFrom)
        assertEquals("2026-12-31", dto.validUntil)
        assertTrue(dto.active)

        val domain = dto.toDomain()
        assertEquals("R", domain.prefix)
        assertEquals(105, domain.nextNumber)
        assertEquals(104, domain.currentNumber)
    }

    @Test
    fun `pago con metodo custom envia payment_method y omite payment_type`() {
        val dto = RentPaymentDraft(
            amount = "600000",
            date = "2026-12-03",
            paymentType = PaymentType.CASH,
            reference = "TRX-9",
            paymentMethod = " alias_sipap ",
        ).toPaymentInDto()

        assertNull(dto.paymentType)
        assertEquals("alias_sipap", dto.paymentMethod)
        assertEquals("600000.00", dto.amount)
        val encoded = testJson.encodeToString<RentPaymentInDto>(dto)
        assertTrue(encoded.contains("\"payment_method\":\"alias_sipap\""))
        assertFalse(encoded.contains("payment_type"))
    }

    @Test
    fun `pago estandar envia payment_type sin payment_method`() {
        val dto = RentPaymentDraft(
            amount = "600000",
            date = "2026-12-03",
            paymentType = PaymentType.TRANSFER,
        ).toPaymentInDto()

        assertEquals("transfer", dto.paymentType)
        assertNull(dto.paymentMethod)
        val encoded = testJson.encodeToString<RentPaymentInDto>(dto)
        assertTrue(encoded.contains("\"payment_type\":\"transfer\""))
        assertFalse(encoded.contains("payment_method"))
    }

    @Test
    fun `pago de alquiler recibe payment_method_label y datos de recibo`() {
        val dto = testJson.decodeFromString<RentPaymentDto>(
            rentPaymentJson(
                id = 50,
                paymentType = "other",
                paymentMethod = "alias_sipap",
                paymentMethodLabel = "Alias SIPAP",
                receiptSeriesId = 3,
                receiptNumber = 104,
                receiptPrefix = "R",
                receiptLabel = "R-000104",
                reference = "TRX-1",
            ),
        )
        val domain = dto.toDomain()
        assertEquals("alias_sipap", domain.paymentMethodCode)
        assertEquals("Alias SIPAP", domain.paymentMethodLabel)
        assertEquals(3, domain.receiptSeriesId)
        assertEquals(104, domain.receiptNumber)
        assertEquals("R", domain.receiptPrefix)
        assertEquals("R-000104", domain.receiptLabel)
    }

    @Test
    fun `detalle de alquiler persiste y reconstruye metodo custom y recibo`() {
        val detail = testJson.decodeFromString<RentDetailDto>(
            rentDetailJson(
                paymentsJson = rentPaymentJson(
                    id = 51,
                    paymentType = "other",
                    paymentMethod = "alias_sipap",
                    paymentMethodLabel = "Alias SIPAP",
                    receiptSeriesId = 3,
                    receiptNumber = 7,
                    receiptPrefix = "R",
                    receiptLabel = "R-000007",
                ),
            ),
        )
        val entity = detail.toPaymentEntities().single()
        assertEquals("alias_sipap", entity.paymentMethod)
        assertEquals("Alias SIPAP", entity.paymentMethodLabel)
        assertEquals("R-000007", entity.receiptLabel)
        val roundTrip = entity.toDomain()
        assertEquals("alias_sipap", roundTrip.paymentMethodCode)
        assertEquals("Alias SIPAP", roundTrip.paymentMethodLabel)
        assertEquals(3, roundTrip.receiptSeriesId)
        assertEquals(7, roundTrip.receiptNumber)
        assertEquals("R", roundTrip.receiptPrefix)
        assertEquals("R-000007", roundTrip.receiptLabel)
    }

    @Test
    fun `deposito con metodo custom envia payment_method y omite payment_type`() {
        val custom = SecurityDepositDraft(
            kind = SecurityDepositKind.ENTRY,
            amount = "1500000.00",
            date = "2026-12-03",
            paymentType = PaymentType.OTHER,
            paymentMethod = "alias_sipap",
        ).toCreateDto()
        assertNull(custom.paymentType)
        assertEquals("alias_sipap", custom.paymentMethod)
        val encoded = testJson.encodeToString(custom)
        assertTrue(encoded.contains("\"payment_method\":\"alias_sipap\""))
        assertFalse(encoded.contains("payment_type"))

        val standard = SecurityDepositDraft(
            kind = SecurityDepositKind.ENTRY,
            amount = "1500000.00",
            date = "2026-12-03",
            paymentType = PaymentType.CASH,
        ).toCreateDto()
        assertEquals("cash", standard.paymentType)
        assertNull(standard.paymentMethod)
    }

    @Test
    fun `deposito recibe payment_method y label`() {
        val dto = testJson.decodeFromString<SecurityDepositDto>(
            """{"id":3,"kind":"entry","amount":"1500000.00","date":"2026-01-05","payment_type":"other","payment_method":"alias_sipap","payment_method_label":"Alias SIPAP","reference":null,"created_at":"2026-01-05T10:00:00Z","updated_at":"2026-01-05T10:00:00Z"}""",
        )
        val domain = dto.toDomain()
        assertEquals("alias_sipap", domain.paymentMethodCode)
        assertEquals("Alias SIPAP", domain.paymentMethodLabel)
    }
}
