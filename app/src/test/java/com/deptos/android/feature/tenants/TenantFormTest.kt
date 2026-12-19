package com.deptos.android.feature.tenants

import com.deptos.android.testing.sampleLease
import com.deptos.android.testing.sampleProperty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TenantFormTest {
    @Test
    fun `apagar empresa limpia campos societarios y conserva el resto`() {
        val form = TenantForm(
            name = "Empresa SA",
            isCompany = true,
            company = "Empresa SA",
            manager = "Ana",
            legalForm = "SRL",
            taxId = "123",
            capital = "5000",
            city = "Rosario",
        )

        val updated = form.withCompany(false)

        assertFalse(updated.isCompany)
        assertEquals("", updated.company)
        assertEquals("", updated.manager)
        assertEquals("", updated.legalForm)
        assertEquals("", updated.taxId)
        assertEquals("", updated.capital)
        assertEquals("Empresa SA", updated.name)
        assertEquals("Rosario", updated.city)
    }

    @Test
    fun `prender empresa conserva los campos societarios existentes`() {
        val form = TenantForm(company = "Empresa SA", manager = "Ana", capital = "100")

        val updated = form.withCompany(true)

        assertTrue(updated.isCompany)
        assertEquals("Empresa SA", updated.company)
        assertEquals("Ana", updated.manager)
        assertEquals("100", updated.capital)
    }

    @Test
    fun `apagar IVA vuelve la alicuota a cero y conserva el resto`() {
        val form = TenantForm(isVat = true, vatRatio = "21", discount = "5")

        val updated = form.withVat(false)

        assertFalse(updated.isVat)
        assertEquals("0", updated.vatRatio)
        assertEquals("5", updated.discount)
    }

    @Test
    fun `prender IVA conserva la alicuota existente`() {
        val form = TenantForm(isVat = false, vatRatio = "10")

        val updated = form.withVat(true)

        assertTrue(updated.isVat)
        assertEquals("10", updated.vatRatio)
    }

    @Test
    fun `indices de contactos marcan solo filas con datos y nombre vacio`() {
        val form = TenantForm(
            contacts = listOf(
                TenantContactForm(name = "Ana"),
                TenantContactForm(name = "   ", phone1 = "0981"),
                TenantContactForm(name = "Luis"),
                TenantContactForm(name = "", email = "sin-nombre@example.com"),
                TenantContactForm(name = "   "),
            ),
        )

        assertEquals(setOf(1, 3), form.contactNameErrorIndices())
    }

    @Test
    fun `indices de propiedades marcan solo los identificadores invalidos`() {
        val form = TenantForm(
            properties = listOf(
                TenantPropertyForm(propertyId = "5"),
                TenantPropertyForm(propertyId = ""),
                TenantPropertyForm(propertyId = "0"),
                TenantPropertyForm(propertyId = "abc"),
            ),
        )

        assertEquals(setOf(1, 2, 3), form.propertyIdErrorIndices())
    }

    @Test
    fun `indices de rentas marcan las propiedades con error en cualquier campo`() {
        val form = TenantForm(
            properties = listOf(
                TenantPropertyForm(propertyId = "1", rent = "100", entryDate = "2026-01-01"),
                TenantPropertyForm(propertyId = "2", rent = "-1"),
                TenantPropertyForm(
                    propertyId = "3",
                    rent = "100",
                    expenses = listOf(ExpenseForm(amount = "0", endDate = "2026-02-31")),
                ),
                TenantPropertyForm(propertyId = "4", rent = "100", exitDate = "2026-13-01"),
            ),
        )

        assertEquals(setOf(1, 2, 3), form.propertyRentErrorIndices())
        assertFalse(form.properties[0].hasRentError())
        assertTrue(form.properties[1].hasRentValueError())
        assertTrue(form.properties[2].expenses[0].hasEndDateError())
        assertFalse(form.properties[2].expenses[0].hasBeginDateError())
        assertTrue(form.properties[3].hasExitDateError())
    }

    @Test
    fun `validacion de importes y fechas opcionales acepta vacios y valores validos`() {
        val property = TenantPropertyForm(
            rent = "1500000.50",
            entryDate = "",
            exitDate = "2026-12-31",
            expenses = listOf(
                ExpenseForm(amount = "100", beginDate = "2026-02-29", endDate = ""),
                ExpenseForm(amount = "", beginDate = "2026-01-01", endDate = "2026-01-31"),
            ),
        )

        assertFalse(property.hasRentValueError())
        assertFalse(property.hasEntryDateError())
        assertFalse(property.hasExitDateError())
        assertTrue(property.expenses[0].hasBeginDateError())
        assertFalse(property.expenses[1].hasAmountError())
        assertFalse(property.expenses[1].hasEndDateError())
        assertTrue(property.hasRentError())
    }

    @Test
    fun `seleccionar plantilla guarda su id de servidor y resuelve el nombre legible`() {
        val lease = sampleLease(serverId = 7, name = "Anual")

        val updated = TenantForm().withLeaseSelection(lease)

        assertEquals("7", updated.leaseId)
        assertEquals("Anual", leaseNameForId(updated.leaseId, listOf(lease)))
        assertNull(leaseNameForId("99", listOf(lease)))
        assertNull(leaseNameForId("invalido", listOf(lease)))
    }

    @Test
    fun `seleccionar propiedad prellena la renta con su precio base y conserva el resto`() {
        val form = TenantForm(
            properties = listOf(
                TenantPropertyForm(propertyId = "1", rent = "100", entryDate = "2026-01-01"),
            ),
        )
        val property = sampleProperty(serverId = 5, name = "Depto Centro", price = "1500000.00")

        val updated = form.withPropertySelection(0, property)

        assertEquals("5", updated.properties[0].propertyId)
        assertEquals("1500000.00", updated.properties[0].rent)
        assertEquals("2026-01-01", updated.properties[0].entryDate)
    }

    @Test
    fun `seleccionar propiedad sin precio conserva la renta existente`() {
        val form = TenantForm(
            properties = listOf(TenantPropertyForm(propertyId = "1", rent = "250")),
        )
        val property = sampleProperty(serverId = 6, price = null)

        val updated = form.withPropertySelection(0, property)

        assertEquals("6", updated.properties[0].propertyId)
        assertEquals("250", updated.properties[0].rent)
    }

    @Test
    fun `agregar propiedad preselecciona la disponible y usa su precio base`() {
        val property = sampleProperty(serverId = 9, price = "800000.00")

        val updated = TenantForm().addProperty(property)

        assertEquals(1, updated.properties.size)
        assertEquals("9", updated.properties.single().propertyId)
        assertEquals("800000.00", updated.properties.single().rent)
    }

    @Test
    fun `agregar propiedad sin disponibles deja la fila vacia`() {
        val updated = TenantForm().addProperty(null)

        assertEquals(1, updated.properties.size)
        assertEquals("", updated.properties.single().propertyId)
        assertEquals("0", updated.properties.single().rent)
    }
}
