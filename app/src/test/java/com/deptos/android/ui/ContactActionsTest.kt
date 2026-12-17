package com.deptos.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactActionsTest {
    @Test
    fun `un telefono ofrece llamar whatsapp y copiar`() {
        val phone = "+54 9 11 5555-1234"

        assertEquals(
            listOf(ContactAction.CALL, ContactAction.WHATSAPP, ContactAction.COPY),
            phoneActions(phone),
        )
        assertEquals("tel:+5491155551234", dialUri(phone))
        assertEquals("https://wa.me/5491155551234", whatsappUri(phone))
    }

    @Test
    fun `un email ofrece enviar correo y copiar`() {
        val email = "contacto@deptos.test"

        assertEquals(listOf(ContactAction.EMAIL, ContactAction.COPY), emailActions(email))
        assertEquals("mailto:contacto@deptos.test", mailUri(email))
    }

    @Test
    fun `codigos y referencias ofrecen solo copiar`() {
        assertEquals(listOf(ContactAction.COPY), copyActions("A-1234"))
    }

    @Test
    fun `valores en blanco no ofrecen acciones`() {
        assertTrue(phoneActions("   ").isEmpty())
        assertTrue(emailActions("").isEmpty())
        assertTrue(copyActions("").isEmpty())
    }
}
