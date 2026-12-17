package com.deptos.android.core.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhatsAppLinkTest {
    @Test
    fun `normaliza telefono con mas y quita separadores`() {
        assertEquals("595981123456", WhatsAppLink.normalizePhone("+595 981 123 456"))
        assertEquals("5491112345678", WhatsAppLink.normalizePhone("+54 9 11 1234-5678"))
    }

    @Test
    fun `prefija el codigo pais por defecto cuando falta`() {
        assertEquals("595981123456", WhatsAppLink.normalizePhone("981123456"))
        assertEquals("595981123456", WhatsAppLink.normalizePhone("0981 123 456"))
        assertEquals("595981123456", WhatsAppLink.normalizePhone("595981123456"))
        assertEquals("595981123456", WhatsAppLink.normalizePhone("00595 981 123 456"))
    }

    @Test
    fun `respeta un codigo pais distinto`() {
        assertEquals("541112345678", WhatsAppLink.normalizePhone("011 1234-5678", defaultCountryCode = "54"))
        assertEquals("5491112345678", WhatsAppLink.normalizePhone("+54 9 11 1234 5678", defaultCountryCode = "54"))
    }

    @Test
    fun `telefonos vacios o invalidos devuelven null`() {
        assertNull(WhatsAppLink.normalizePhone(null))
        assertNull(WhatsAppLink.normalizePhone(""))
        assertNull(WhatsAppLink.normalizePhone("   "))
        assertNull(WhatsAppLink.normalizePhone("abc"))
        assertNull(WhatsAppLink.normalizePhone("0"))
        assertNull(WhatsAppLink.buildUrl(null, "hola"))
        assertNull(WhatsAppLink.buildUrl("", "hola"))
    }

    @Test
    fun `codigo pais por defecto vacio devuelve null`() {
        assertNull(WhatsAppLink.normalizePhone("981123456", defaultCountryCode = ""))
        assertNull(WhatsAppLink.normalizePhone("+595 981 123 456", defaultCountryCode = " "))
        assertNull(WhatsAppLink.normalizePhone("0981 123 456", defaultCountryCode = "abc"))
        assertNull(WhatsAppLink.buildUrl("981123456", "hola", defaultCountryCode = ""))
    }

    @Test
    fun `arma el link wa me con mensaje urlencoded`() {
        val url = WhatsAppLink.buildUrl("0981 123 456", "Hola Ana, tu saldo es ₲ 1.500.000 & vence hoy")

        assertEquals(
            "https://wa.me/595981123456?text=" +
                "Hola%20Ana%2C%20tu%20saldo%20es%20%E2%82%B2%201.500.000%20%26%20vence%20hoy",
            url,
        )
    }
}
