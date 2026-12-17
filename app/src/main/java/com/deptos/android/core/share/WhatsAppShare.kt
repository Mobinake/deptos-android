package com.deptos.android.core.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object WhatsAppLink {
    const val DEFAULT_COUNTRY_CODE = "595"

    /**
     * Deja el teléfono en dígitos con código país:
     * - `+...` y `00...` ya traen código internacional.
     * - `0...` es numeración nacional: se quita el cero de trunk y se antepone el país.
     * - Sin código país se antepone [defaultCountryCode].
     */
    fun normalizePhone(raw: String?, defaultCountryCode: String = DEFAULT_COUNTRY_CODE): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val country = defaultCountryCode.filter { it.isDigit() }
        if (country.isEmpty()) return null
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return null
        if (trimmed.startsWith("+")) return digits
        if (trimmed.startsWith("00")) return digits.drop(2).ifEmpty { null }
        if (digits.startsWith("0")) {
            val national = digits.trimStart('0')
            return if (national.isEmpty()) null else country + national
        }
        if (digits.startsWith(country) && digits.length >= country.length + MIN_NATIONAL_DIGITS) {
            return digits
        }
        return country + digits
    }

    fun buildUrl(
        phone: String?,
        message: String,
        defaultCountryCode: String = DEFAULT_COUNTRY_CODE,
    ): String? {
        val normalized = normalizePhone(phone, defaultCountryCode) ?: return null
        val encoded = URLEncoder.encode(message, StandardCharsets.UTF_8.name()).replace("+", "%20")
        return "https://wa.me/$normalized?text=$encoded"
    }

    private const val MIN_NATIONAL_DIGITS = 8
}

object WhatsAppShare {
    fun intent(url: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** Devuelve `false` cuando el dispositivo no tiene WhatsApp ni navegador para abrir el link. */
    fun open(context: Context, url: String): Boolean = try {
        context.startActivity(intent(url))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
