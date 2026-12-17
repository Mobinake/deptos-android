package com.deptos.android.ui

enum class ContactAction {
    CALL,
    WHATSAPP,
    EMAIL,
    COPY,
}

fun phoneActions(raw: String): List<ContactAction> =
    if (raw.isBlank()) {
        emptyList()
    } else {
        listOf(ContactAction.CALL, ContactAction.WHATSAPP, ContactAction.COPY)
    }

fun emailActions(raw: String): List<ContactAction> =
    if (raw.isBlank()) emptyList() else listOf(ContactAction.EMAIL, ContactAction.COPY)

fun copyActions(raw: String): List<ContactAction> =
    if (raw.isBlank()) emptyList() else listOf(ContactAction.COPY)

fun dialUri(phone: String): String = "tel:" + phone.filter { it.isDigit() || it == '+' }

fun whatsappUri(phone: String): String = "https://wa.me/" + phone.filter { it.isDigit() }

fun mailUri(email: String): String = "mailto:" + email.trim()
