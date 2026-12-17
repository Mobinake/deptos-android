package com.deptos.android.feature.properties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PropertyFormTest {
    private val form = PropertyForm(name = "Depto", surface = "50", price = "100")

    @Test
    fun `primer error respeta el orden nombre superficie precio`() {
        assertEquals(PropertyFormField.NAME, form.firstErrorField(nameError = true, surfaceError = true, priceError = true))
        assertEquals(PropertyFormField.SURFACE, form.firstErrorField(nameError = false, surfaceError = true, priceError = true))
        assertEquals(PropertyFormField.PRICE, form.firstErrorField(nameError = false, surfaceError = false, priceError = true))
        assertNull(form.firstErrorField(nameError = false, surfaceError = false, priceError = false))
    }
}
