package com.deptos.android.feature.leases

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LeaseFormTest {
    private val form = LeaseForm(name = "Mensual", numberOfTerms = "12")

    @Test
    fun `primer error respeta el orden nombre periodos`() {
        assertEquals(LeaseFormField.NAME, form.firstErrorField(nameError = true, termsError = true))
        assertEquals(LeaseFormField.NUMBER_OF_TERMS, form.firstErrorField(nameError = false, termsError = true))
        assertNull(form.firstErrorField(nameError = false, termsError = false))
    }
}
