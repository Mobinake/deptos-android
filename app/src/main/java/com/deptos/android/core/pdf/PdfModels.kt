package com.deptos.android.core.pdf

import com.deptos.android.domain.model.MoneyFormat
import com.deptos.android.domain.model.Organization
import com.deptos.android.domain.model.PaymentType
import com.deptos.android.domain.model.RentDetail
import com.deptos.android.domain.model.RentPayment
import com.deptos.android.domain.model.Tenant
import com.deptos.android.domain.model.TenantStatus

enum class PdfKind(val slug: String, val title: String) {
    RENT_NOTICE("aviso-renta", "AVISO DE RENTA"),
    PAYMENT_RECEIPT("recibo-pago", "RECIBO DE PAGO"),
    CONTRACT_SUMMARY("resumen-contrato", "RESUMEN DE CONTRATO"),
}

enum class PdfStyle {
    TITLE,
    SUBTITLE,
    BODY,
    MUTED,
    IMAGE,
}

data class PdfBlock(
    val text: String = "",
    val style: PdfStyle = PdfStyle.BODY,
    val image: ByteArray? = null,
)

object PdfContent {
    fun rentNotice(
        organization: Organization,
        tenant: Tenant,
        rent: RentDetail,
        logo: ByteArray? = null,
    ): List<PdfBlock> = buildList {
        logo?.takeIf { it.isNotEmpty() }?.let { add(PdfBlock(style = PdfStyle.IMAGE, image = it)) }
        add(PdfBlock(PdfKind.RENT_NOTICE.title, PdfStyle.TITLE))
        addAll(organizationBlocks(organization))
        add(PdfBlock("Inquilino: ${tenant.name}"))
        tenant.reference?.takeIf { it.isNotBlank() }?.let { add(PdfBlock("Referencia: $it")) }
        add(PdfBlock("Período: ${rent.periodStart} al ${rent.periodEnd}"))
        add(PdfBlock("Vencimiento: ${rent.dueDate}"))
        add(PdfBlock("Detalle del período", PdfStyle.SUBTITLE))
        val symbol = organization.currencySymbol
        add(PdfBlock("Renta base: ${MoneyFormat.format(rent.total.preTaxAmount, symbol)}"))
        add(PdfBlock("Expensas: ${MoneyFormat.format(rent.total.charges, symbol)}"))
        add(PdfBlock("Deudas: ${MoneyFormat.format(rent.total.debts, symbol)}"))
        add(PdfBlock("Descuentos: ${MoneyFormat.format(rent.total.discount, symbol)}"))
        add(PdfBlock("IVA: ${MoneyFormat.format(rent.total.vat, symbol)}"))
        add(PdfBlock("TOTAL DEL PERÍODO: ${MoneyFormat.format(rent.total.grandTotal, symbol)}"))
        add(PdfBlock("Pagado: ${MoneyFormat.format(rent.total.payment, symbol)}"))
        add(PdfBlock("Saldo pendiente: ${MoneyFormat.format(rent.total.remaining, symbol)}"))
        addAll(bankBlocks(organization))
        addAll(footerBlocks(organization))
    }

    fun paymentReceipt(
        organization: Organization,
        tenant: Tenant,
        rent: RentDetail,
        payment: RentPayment? = null,
        logo: ByteArray? = null,
    ): List<PdfBlock> = buildList {
        logo?.takeIf { it.isNotEmpty() }?.let { add(PdfBlock(style = PdfStyle.IMAGE, image = it)) }
        add(PdfBlock(PdfKind.PAYMENT_RECEIPT.title, PdfStyle.TITLE))
        addAll(organizationBlocks(organization))
        add(PdfBlock("Inquilino: ${tenant.name}"))
        add(PdfBlock("Período: ${rent.periodStart} al ${rent.periodEnd}"))
        val symbol = organization.currencySymbol
        val payments = if (payment != null) listOf(payment) else rent.payments
        add(PdfBlock("Pagos registrados", PdfStyle.SUBTITLE))
        if (payments.isEmpty()) {
            add(PdfBlock("Sin pagos registrados.", PdfStyle.MUTED))
        } else {
            payments.forEach { item ->
                val reference = item.reference?.takeIf { it.isNotBlank() }?.let { " · Ref: $it" }.orEmpty()
                add(
                    PdfBlock(
                        "${item.date} · ${MoneyFormat.format(item.amount, symbol)} · " +
                            "${paymentLabel(item.paymentType)}$reference",
                    ),
                )
            }
        }
        add(PdfBlock("Total pagado: ${MoneyFormat.format(rent.total.payment, symbol)}"))
        add(PdfBlock("Saldo pendiente: ${MoneyFormat.format(rent.total.remaining, symbol)}"))
        add(PdfBlock("TOTAL DEL PERÍODO: ${MoneyFormat.format(rent.total.grandTotal, symbol)}"))
        addAll(footerBlocks(organization))
    }

    fun contractSummary(
        organization: Organization,
        tenant: Tenant,
        logo: ByteArray? = null,
    ): List<PdfBlock> = buildList {
        logo?.takeIf { it.isNotEmpty() }?.let { add(PdfBlock(style = PdfStyle.IMAGE, image = it)) }
        add(PdfBlock(PdfKind.CONTRACT_SUMMARY.title, PdfStyle.TITLE))
        addAll(organizationBlocks(organization))
        add(PdfBlock("Inquilino: ${tenant.name}"))
        tenant.reference?.takeIf { it.isNotBlank() }?.let { add(PdfBlock("Referencia: $it")) }
        add(PdfBlock("Estado: ${statusLabel(tenant.status)}"))
        add(PdfBlock("Vigencia: ${tenant.beginDate} al ${tenant.endDate}"))
        tenant.terminationDate?.takeIf { it.isNotBlank() }?.let { add(PdfBlock("Finalización: $it")) }
        add(PdfBlock("Renovaciones: ${tenant.renewalCount}"))
        add(PdfBlock("Saldo del depósito: ${MoneyFormat.format(MoneyFormat.parse(tenant.depositBalance), organization.currencySymbol)}"))
        if (tenant.isVat) add(PdfBlock("IVA: ${tenant.vatRatio}% · Descuento: ${tenant.discount}"))
        if (tenant.contacts.isNotEmpty()) {
            add(PdfBlock("Contactos", PdfStyle.SUBTITLE))
            tenant.contacts.forEach { contact ->
                val parts = listOfNotNull(contact.email, contact.phone1, contact.phone2)
                    .filter { it.isNotBlank() }
                add(PdfBlock(listOf(contact.name, parts.joinToString(" · ")).filter { it.isNotBlank() }.joinToString(" — ")))
            }
        }
        if (tenant.properties.isNotEmpty()) {
            add(PdfBlock("Propiedades", PdfStyle.SUBTITLE))
            tenant.properties.forEach { property ->
                val dates = listOfNotNull(property.entryDate, property.exitDate).joinToString(" → ")
                val datesSuffix = if (dates.isNotBlank()) " ($dates)" else ""
                add(
                    PdfBlock(
                        "Propiedad #${property.propertyId} · Renta " +
                            "${MoneyFormat.format(MoneyFormat.parse(property.rent), organization.currencySymbol)}$datesSuffix",
                    ),
                )
                property.expenses.forEach { expense ->
                    add(
                        PdfBlock(
                            "  · ${expense.title}: " +
                                MoneyFormat.format(MoneyFormat.parse(expense.amount), organization.currencySymbol),
                            PdfStyle.MUTED,
                        ),
                    )
                }
            }
        }
        if (tenant.deposits.isNotEmpty()) {
            add(PdfBlock("Depósitos", PdfStyle.SUBTITLE))
            tenant.deposits.forEach { deposit ->
                add(
                    PdfBlock(
                        "${deposit.date} · ${deposit.kind.wire} · " +
                            MoneyFormat.format(MoneyFormat.parse(deposit.amount), organization.currencySymbol),
                    ),
                )
            }
        }
        addAll(footerBlocks(organization))
    }

    private fun footerBlocks(organization: Organization): List<PdfBlock> = buildList {
        organization.documentFooter?.takeIf { it.isNotBlank() }?.let { add(PdfBlock(it, PdfStyle.MUTED)) }
    }

    private fun organizationBlocks(organization: Organization): List<PdfBlock> = buildList {
        if (organization.name.isNotBlank()) add(PdfBlock(organization.name, PdfStyle.SUBTITLE))
        val address = listOf(
            organization.address.street1,
            organization.address.street2,
            organization.address.zipCode,
            organization.address.city,
            organization.address.country,
        ).filter { it.isNotBlank() }.joinToString(", ")
        if (address.isNotBlank()) add(PdfBlock(address, PdfStyle.MUTED))
        organization.contact?.let { contact ->
            val line = listOf(contact.email, contact.phone1, contact.phone2)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (line.isNotBlank()) add(PdfBlock(line, PdfStyle.MUTED))
        }
        if (organization.companyInfo.taxId.isNotBlank()) {
            add(PdfBlock("RUC: ${organization.companyInfo.taxId}", PdfStyle.MUTED))
        }
    }

    private fun bankBlocks(organization: Organization): List<PdfBlock> = buildList {
        val bank = organization.bankInfo
        val parts = listOf(bank.name, bank.accountName, bank.accountNumber, bank.iban)
            .filter { it.isNotBlank() }
        if (parts.isNotEmpty()) {
            add(PdfBlock("Datos para transferencia", PdfStyle.SUBTITLE))
            add(PdfBlock(parts.joinToString(" · "), PdfStyle.MUTED))
        }
    }

    private fun paymentLabel(type: PaymentType): String = when (type) {
        PaymentType.TRANSFER -> "Transferencia"
        PaymentType.CARD -> "Tarjeta"
        PaymentType.CASH -> "Efectivo"
        PaymentType.CHEQUE -> "Cheque"
        PaymentType.DIRECT_DEBIT -> "Débito automático"
        PaymentType.OTHER -> "Otro"
    }

    private fun statusLabel(status: TenantStatus): String = when (status) {
        TenantStatus.ACTIVE -> "Activo"
        TenantStatus.TERMINATED -> "Finalizado"
    }
}
