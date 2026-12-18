import re
from datetime import UTC, date, datetime, timedelta
from decimal import Decimal
from urllib.parse import quote
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.models.document import Document
from app.models.realm import Realm
from app.models.rent import Rent
from app.models.tenant import Tenant, TenantContact
from app.schemas.decimals import decimal_to_string
from app.schemas.reminder import (
    ContractReminderOut,
    DocumentReminderOut,
    ReminderThresholdsOut,
    TenantReminderOut,
    UnpaidRentReminderOut,
    WhatsappRemindersOut,
)
from app.services.rent_engine import ZERO, quantize

_PHONE_CLEAN = re.compile(r"[^\d+]")


def _realm_today(realm: Realm) -> date:
    try:
        tz = ZoneInfo(realm.timezone)
    except (ZoneInfoNotFoundError, ValueError):
        tz = UTC
    return datetime.now(tz).date()


def _normalize_phone(raw: str | None) -> str | None:
    if not raw:
        return None
    candidate = _PHONE_CLEAN.sub("", raw.strip())
    candidate = candidate.replace("+", "")
    if not candidate:
        return None
    if candidate.startswith("00"):
        candidate = candidate[2:]
    elif candidate.startswith("0"):
        candidate = f"{get_settings().phone_country_code}{candidate.lstrip('0')}"
    if not candidate.isdigit():
        return None
    if not 7 <= len(candidate) <= 15:
        return None
    return candidate


def _pick_phone(contacts: list[TenantContact]) -> str | None:
    for contact in contacts:
        for value in (contact.phone1, contact.phone2):
            if value and value.strip():
                return value.strip()
    return None


def _build_message(
    realm: Realm,
    tenant: Tenant,
    unpaid_rents: list[UnpaidRentReminderOut],
    contract: ContractReminderOut | None,
    documents: list[DocumentReminderOut],
) -> str:
    symbol = realm.currency_symbol
    lines = [f"Hola {tenant.name}, te contactamos de {realm.name} por estos pendientes:"]
    for item in unpaid_rents:
        period = item.period_start.strftime("%Y-%m")
        amount = decimal_to_string(item.amount) or "0.00"
        lines.append(
            f"- Alquiler {period}: vencido hace {item.days_overdue} día(s), "
            f"saldo {symbol} {amount}"
        )
    if contract is not None:
        lines.append(
            f"- Contrato: vence en {contract.days_remaining} día(s) "
            f"({contract.end_date.isoformat()})"
        )
    for document in documents:
        if document.expired:
            overdue = abs(document.days_until_expiry)
            lines.append(
                f"- Documento \"{document.name}\": vencido el "
                f"{document.expiry_date.isoformat()} (hace {overdue} día(s))"
            )
        else:
            lines.append(
                f"- Documento \"{document.name}\": vence en "
                f"{document.days_until_expiry} día(s) ({document.expiry_date.isoformat()})"
            )
    lines.append("Gracias.")
    return "\n".join(lines)


def _rent_own_balance(rent: Rent) -> Decimal:
    # why: grand_total incluye el balance arrastrado del período anterior;
    # restarlo evita contar dos veces la misma deuda en varios meses.
    own_total = quantize(rent.grand_total) - quantize(rent.balance)
    return quantize(own_total - quantize(rent.payment))


def whatsapp_reminders(
    db: Session,
    realm: Realm,
    *,
    unpaid_days: int,
    contract_days: int,
    document_days: int,
) -> WhatsappRemindersOut:
    today = _realm_today(realm)
    tenants = list(
        db.scalars(
            select(Tenant)
            .where(Tenant.realm_id == realm.id, Tenant.termination_date.is_(None))
            .order_by(Tenant.name, Tenant.id)
        ).all()
    )
    if not tenants:
        return WhatsappRemindersOut(
            thresholds=ReminderThresholdsOut(
                unpaid_days=unpaid_days,
                contract_days=contract_days,
                document_days=document_days,
            ),
            generated_at=datetime.now(UTC),
            items=[],
        )

    tenant_ids = [tenant.id for tenant in tenants]
    rents_by_tenant: dict[int, list[Rent]] = {tenant_id: [] for tenant_id in tenant_ids}
    for rent in db.scalars(
        select(Rent)
        .where(Rent.realm_id == realm.id, Rent.tenant_id.in_(tenant_ids))
        .order_by(Rent.tenant_id, Rent.term)
    ).all():
        rents_by_tenant[rent.tenant_id].append(rent)

    contacts_by_tenant: dict[int, list[TenantContact]] = {
        tenant_id: [] for tenant_id in tenant_ids
    }
    for contact in db.scalars(
        select(TenantContact)
        .where(TenantContact.tenant_id.in_(tenant_ids))
        .order_by(TenantContact.tenant_id, TenantContact.id)
    ).all():
        contacts_by_tenant[contact.tenant_id].append(contact)

    documents_by_tenant: dict[int, list[Document]] = {tenant_id: [] for tenant_id in tenant_ids}
    expiry_limit = today + timedelta(days=document_days)
    for document in db.scalars(
        select(Document)
        .where(
            Document.realm_id == realm.id,
            Document.tenant_id.in_(tenant_ids),
            Document.deleted_at.is_(None),
            Document.expiry_date.is_not(None),
            Document.expiry_date <= expiry_limit,
        )
        .order_by(Document.expiry_date, Document.id)
    ).all():
        if document.tenant_id is not None:
            documents_by_tenant[document.tenant_id].append(document)

    items: list[TenantReminderOut] = []
    for tenant in tenants:
        tenant_rents = rents_by_tenant[tenant.id]
        past_rents = [rent for rent in tenant_rents if rent.due_date <= today]
        outstanding = ZERO
        if past_rents:
            last_rent = past_rents[-1]
            outstanding = quantize(
                quantize(last_rent.grand_total) - quantize(last_rent.payment)
            )
            if outstanding < ZERO:
                outstanding = ZERO
        unpaid_items: list[UnpaidRentReminderOut] = []
        if outstanding > ZERO:
            for rent in past_rents:
                days_overdue = (today - rent.due_date).days
                if days_overdue < unpaid_days:
                    continue
                own_balance = _rent_own_balance(rent)
                if own_balance <= ZERO:
                    continue
                paid = quantize(rent.payment)
                unpaid_items.append(
                    UnpaidRentReminderOut(
                        term=rent.term,
                        period_start=rent.period_start,
                        due_date=rent.due_date,
                        days_overdue=days_overdue,
                        amount=own_balance,
                        status="unpaid" if paid == ZERO else "partially_paid",
                    )
                )
        outstanding = quantize(sum((item.amount for item in unpaid_items), ZERO))

        contract: ContractReminderOut | None = None
        if tenant.end_date >= today and tenant.end_date <= today + timedelta(
            days=contract_days
        ):
            contract = ContractReminderOut(
                end_date=tenant.end_date,
                days_remaining=(tenant.end_date - today).days,
            )

        document_items = [
            DocumentReminderOut(
                document_id=document.id,
                name=document.name,
                expiry_date=document.expiry_date,
                days_until_expiry=(document.expiry_date - today).days,
                expired=document.expiry_date < today,
            )
            for document in documents_by_tenant[tenant.id]
            if document.expiry_date is not None
        ]

        if not unpaid_items and contract is None and not document_items:
            continue

        phone = _pick_phone(contacts_by_tenant[tenant.id])
        normalized_phone = _normalize_phone(phone)
        message = _build_message(realm, tenant, unpaid_items, contract, document_items)
        wa_url = (
            f"https://wa.me/{normalized_phone}?text={quote(message, safe='')}"
            if normalized_phone is not None
            else None
        )
        items.append(
            TenantReminderOut(
                tenant_id=tenant.id,
                tenant_name=tenant.name,
                tenant_url=f"/api/v1/tenants/{tenant.id}",
                phone=phone,
                phone_valid=normalized_phone is not None,
                wa_url=wa_url,
                total_debt=outstanding,
                unpaid_rents=unpaid_items,
                contract=contract,
                documents=document_items,
                message=message,
            )
        )

    return WhatsappRemindersOut(
        thresholds=ReminderThresholdsOut(
            unpaid_days=unpaid_days,
            contract_days=contract_days,
            document_days=document_days,
        ),
        generated_at=datetime.now(UTC),
        items=items,
    )
