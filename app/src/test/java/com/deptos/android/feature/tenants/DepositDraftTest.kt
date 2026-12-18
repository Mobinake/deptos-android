package com.deptos.android.feature.tenants

import com.deptos.android.domain.model.PaymentMethod
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.SecurityDepositKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DepositDraftTest {
    private val methods = listOf(
        PaymentMethod(id = 1, code = "transfer", name = "Transferencia", isStandard = true, active = true),
        PaymentMethod(id = 2, code = "alias_sipap", name = "Alias SIPAP", isStandard = false, active = true),
        PaymentMethod(id = 3, code = "efectivo_especial", name = "Efectivo especial", isStandard = false, active = true),
    )

    @Test
    fun `metodo custom envia su codigo y no se interpreta como payment type`() {
        val draft = depositDraftForSelection(
            kind = SecurityDepositKind.ENTRY.wire,
            amount = " 1500000.00 ",
            date = " 2026-12-03 ",
            selectedCode = "alias_sipap",
            reference = " DEP-1 ",
            paymentMethods = methods,
        )

        assertEquals(SecurityDepositKind.ENTRY, draft.kind)
        assertEquals("1500000.00", draft.amount)
        assertEquals("2026-12-03", draft.date)
        assertEquals("DEP-1", draft.reference)
        assertEquals(PaymentType.OTHER, draft.paymentType)
        assertEquals("alias_sipap", draft.paymentMethod)
    }

    @Test
    fun `metodo custom envia su codigo y tipo OTHER`() {
        val draft = depositDraftForSelection(
            kind = SecurityDepositKind.REFUND.wire,
            amount = "100.00",
            date = "2026-12-03",
            selectedCode = "efectivo_especial",
            reference = "",
            paymentMethods = methods,
        )

        assertEquals(SecurityDepositKind.REFUND, draft.kind)
        assertEquals(PaymentType.OTHER, draft.paymentType)
        assertEquals("efectivo_especial", draft.paymentMethod)
    }

    @Test
    fun `metodo estandar usa su tipo y no envia payment method`() {
        val draft = depositDraftForSelection(
            kind = SecurityDepositKind.ENTRY.wire,
            amount = "100.00",
            date = "2026-12-03",
            selectedCode = "transfer",
            reference = "",
            paymentMethods = methods,
        )

        assertEquals(PaymentType.TRANSFER, draft.paymentType)
        assertNull(draft.paymentMethod)
    }

    @Test
    fun `sin catalogo cae al tipo estandar seleccionado`() {
        val draft = depositDraftForSelection(
            kind = SecurityDepositKind.ENTRY.wire,
            amount = "100.00",
            date = "2026-12-03",
            selectedCode = "transfer",
            reference = "",
            paymentMethods = emptyList(),
        )

        assertEquals(PaymentType.TRANSFER, draft.paymentType)
        assertNull(draft.paymentMethod)
    }
}
