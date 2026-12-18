package com.deptos.android.feature.organization

import com.deptos.android.testing.sampleOrganization
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrganizationFormTest {
    @Test
    fun `mapea logo y pie entre organizacion y formulario`() {
        val organization = sampleOrganization().copy(
            logoUrl = "https://cdn.deptos.test/logo.png",
            documentFooter = "Pie institucional",
        )

        val form = organization.toForm()

        assertEquals("https://cdn.deptos.test/logo.png", form.logoUrl)
        assertEquals("Pie institucional", form.documentFooter)
        val patch = form.toPatch()
        assertEquals("https://cdn.deptos.test/logo.png", patch.logoUrl)
        assertEquals("Pie institucional", patch.documentFooter)
    }

    @Test
    fun `patch recorta y convierte logo y pie vacios en nulos`() {
        val patch = OrganizationForm(logoUrl = "   ", documentFooter = "  ").toPatch()

        assertNull(patch.logoUrl)
        assertNull(patch.documentFooter)
    }
}
