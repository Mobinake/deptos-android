import csv
import io
from collections.abc import Sequence
from datetime import date
from decimal import Decimal

from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.core.errors import BadRequestError
from app.models.property import Property
from app.models.realm import Realm
from app.models.rent import Rent, RentPayment
from app.models.tenant import (
    PaymentType,
    SecurityDepositEntry,
    SecurityDepositKind,
    Tenant,
    TenantProperty,
)
from app.schemas.dashboard import (
    AccountingMonthOut,
    AccountingOut,
    IncomingTenantOut,
    OutgoingTenantOut,
    SettlementPaymentOut,
    SettlementTenantOut,
)
from app.services.dashboard import tenants_touching_year
from app.services.rent_engine import ZERO, quantize

CSV_REPORTS = frozenset({"tenants-incoming", "tenants-outgoing", "settlements", "accounting"})
_CSV_FORMULA_PREFIXES = ("=", "+", "-", "@", "\t", "\r")


def _money(value: Decimal) -> str:
    return f"{quantize(value):.2f}"


def _term_month(term: int) -> int:
    return (term // 10_000) % 100


def sanitize_cell(value: object) -> str:
    text = "" if value is None else str(value)
    if text.lstrip(" ").startswith(_CSV_FORMULA_PREFIXES):
        return f"'{text}"
    return text


def _load_property_names(db: Session, tenant_ids: list[int]) -> dict[int, list[str]]:
    names: dict[int, list[str]] = {tenant_id: [] for tenant_id in tenant_ids}
    if not tenant_ids:
        return names
    seen: dict[int, set[int]] = {tenant_id: set() for tenant_id in tenant_ids}
    for tenant_id, property_id, property_name in db.execute(
        select(TenantProperty.tenant_id, Property.id, Property.name)
        .join(Property, Property.id == TenantProperty.property_id)
        .where(TenantProperty.tenant_id.in_(tenant_ids))
        .order_by(TenantProperty.property_id, TenantProperty.id)
    ).all():
        if property_id in seen[tenant_id]:
            continue
        seen[tenant_id].add(property_id)
        names[tenant_id].append(property_name)
    return names


def _load_deposits(
    db: Session,
    tenant_ids: list[int],
) -> tuple[dict[int, Decimal], dict[int, Decimal]]:
    entries: dict[int, Decimal] = {tenant_id: ZERO for tenant_id in tenant_ids}
    refunds: dict[int, Decimal] = {tenant_id: ZERO for tenant_id in tenant_ids}
    if not tenant_ids:
        return entries, refunds
    for tenant_id, kind, amount in db.execute(
        select(
            SecurityDepositEntry.tenant_id,
            SecurityDepositEntry.kind,
            SecurityDepositEntry.amount,
        ).where(SecurityDepositEntry.tenant_id.in_(tenant_ids))
    ).all():
        if kind == SecurityDepositKind.ENTRY:
            entries[tenant_id] = quantize(entries[tenant_id] + quantize(amount))
        else:
            refunds[tenant_id] = quantize(refunds[tenant_id] + quantize(amount))
    return entries, refunds


def _accounting_months(
    db: Session,
    realm: Realm,
    year: int,
) -> list[AccountingMonthOut]:
    year_start = date(year, 1, 1)
    year_end = date(year, 12, 31)
    term_min = year * 1_000_000
    term_max = (year + 1) * 1_000_000
    income: dict[int, Decimal] = {month: ZERO for month in range(1, 13)}
    expenses: dict[int, Decimal] = {month: ZERO for month in range(1, 13)}
    deposits: dict[int, Decimal] = {month: ZERO for month in range(1, 13)}

    for payment_date, amount in db.execute(
        select(RentPayment.date, RentPayment.amount)
        .join(Rent, Rent.id == RentPayment.rent_id)
        .where(
            Rent.realm_id == realm.id,
            RentPayment.date >= year_start,
            RentPayment.date <= year_end,
        )
    ).all():
        month = payment_date.month
        income[month] = quantize(income[month] + quantize(amount))

    for term, debts in db.execute(
        select(Rent.term, Rent.debts).where(
            Rent.realm_id == realm.id,
            Rent.term >= term_min,
            Rent.term < term_max,
        )
    ).all():
        month = _term_month(term)
        if 1 <= month <= 12:
            expenses[month] = quantize(expenses[month] + quantize(debts))

    for entry_date, kind, amount in db.execute(
        select(
            SecurityDepositEntry.date,
            SecurityDepositEntry.kind,
            SecurityDepositEntry.amount,
        )
        .join(Tenant, Tenant.id == SecurityDepositEntry.tenant_id)
        .where(
            Tenant.realm_id == realm.id,
            SecurityDepositEntry.date >= year_start,
            SecurityDepositEntry.date <= year_end,
        )
    ).all():
        month = entry_date.month
        signed = quantize(amount) if kind == SecurityDepositKind.ENTRY else -quantize(amount)
        deposits[month] = quantize(deposits[month] + signed)

    return [
        AccountingMonthOut(
            month=month,
            income=_money(income[month]),
            expenses=_money(expenses[month]),
            deposits=_money(deposits[month]),
            balance=_money(income[month] - expenses[month]),
        )
        for month in range(1, 13)
    ]


def _incoming_tenants(
    db: Session,
    realm: Realm,
    year: int,
) -> list[IncomingTenantOut]:
    year_start = date(year, 1, 1)
    year_end = date(year, 12, 31)
    tenants = list(
        db.scalars(
            select(Tenant)
            .where(
                Tenant.realm_id == realm.id,
                Tenant.begin_date >= year_start,
                Tenant.begin_date <= year_end,
                or_(
                    Tenant.termination_date.is_(None),
                    Tenant.termination_date >= year_start,
                ),
            )
            .order_by(Tenant.name, Tenant.id)
        ).all()
    )
    if not tenants:
        return []
    tenant_ids = [tenant.id for tenant in tenants]
    property_names = _load_property_names(db, tenant_ids)
    entries, _ = _load_deposits(db, tenant_ids)
    return [
        IncomingTenantOut(
            tenant_id=tenant.id,
            name=tenant.name,
            reference=tenant.reference,
            property_names=property_names[tenant.id],
            begin_date=tenant.begin_date,
            end_date=tenant.end_date,
            termination_date=tenant.termination_date,
            security_deposit=_money(entries[tenant.id]),
        )
        for tenant in tenants
    ]


def _outgoing_tenants(
    db: Session,
    realm: Realm,
    year: int,
    *,
    property_names: dict[int, list[str]],
    deposit_entries: dict[int, Decimal],
    deposit_refunds: dict[int, Decimal],
) -> list[OutgoingTenantOut]:
    year_start = date(year, 1, 1)
    year_end = date(year, 12, 31)
    effective_end = func.coalesce(Tenant.termination_date, Tenant.end_date)
    tenants = list(
        db.scalars(
            select(Tenant)
            .where(
                Tenant.realm_id == realm.id,
                effective_end >= year_start,
                effective_end <= year_end,
            )
            .order_by(Tenant.name, Tenant.id)
        ).all()
    )
    if not tenants:
        return []
    tenant_ids = [tenant.id for tenant in tenants]
    last_balances: dict[int, Decimal] = {}
    for tenant_id, grand_total, payment in db.execute(
        select(Rent.tenant_id, Rent.grand_total, Rent.payment)
        .where(Rent.realm_id == realm.id, Rent.tenant_id.in_(tenant_ids))
        .order_by(Rent.tenant_id, Rent.term)
    ).all():
        last_balances[tenant_id] = quantize(quantize(grand_total) - quantize(payment))

    results: list[OutgoingTenantOut] = []
    for tenant in tenants:
        balance = last_balances.get(tenant.id, ZERO)
        deposit = deposit_entries[tenant.id]
        refund = deposit_refunds[tenant.id]
        results.append(
            OutgoingTenantOut(
                tenant_id=tenant.id,
                name=tenant.name,
                reference=tenant.reference,
                property_names=property_names[tenant.id],
                begin_date=tenant.begin_date,
                end_date=tenant.end_date,
                termination_date=tenant.termination_date,
                security_deposit=_money(deposit),
                security_deposit_refund=_money(refund),
                balance=_money(balance),
                final_balance=_money(balance - deposit + refund),
            )
        )
    return results


def _settlements(
    db: Session,
    realm: Realm,
    year: int,
    tenants: list[Tenant],
) -> list[SettlementTenantOut]:
    if not tenants:
        return []
    year_start = date(year, 1, 1)
    year_end = date(year, 12, 31)
    tenant_ids = [tenant.id for tenant in tenants]
    buckets: dict[tuple[int, int], list[SettlementPaymentOut]] = {}
    for tenant_id, payment_date, payment_type, amount, reference in db.execute(
        select(
            Rent.tenant_id,
            RentPayment.date,
            RentPayment.payment_type,
            RentPayment.amount,
            RentPayment.reference,
        )
        .join(Rent, Rent.id == RentPayment.rent_id)
        .where(
            Rent.realm_id == realm.id,
            Rent.tenant_id.in_(tenant_ids),
            RentPayment.date >= year_start,
            RentPayment.date <= year_end,
        )
        .order_by(RentPayment.date, RentPayment.id)
    ).all():
        buckets.setdefault((tenant_id, payment_date.month), []).append(
            SettlementPaymentOut(
                date=payment_date,
                type=PaymentType(payment_type).value,
                amount=_money(amount),
                reference=reference,
            )
        )
    return [
        SettlementTenantOut(
            tenant_id=tenant.id,
            tenant_name=tenant.name,
            begin_date=tenant.begin_date,
            end_date=tenant.termination_date or tenant.end_date,
            months=[buckets.get((tenant.id, month), []) for month in range(1, 13)],
        )
        for tenant in tenants
    ]


def accounting_year(db: Session, realm: Realm, year: int) -> AccountingOut:
    months = _accounting_months(db, realm, year)
    incoming = _incoming_tenants(db, realm, year)
    universe = tenants_touching_year(db, realm, year)
    universe_ids = [tenant.id for tenant in universe]
    all_property_names = _load_property_names(db, universe_ids)
    deposit_entries, deposit_refunds = _load_deposits(db, universe_ids)
    outgoing = _outgoing_tenants(
        db,
        realm,
        year,
        property_names=all_property_names,
        deposit_entries=deposit_entries,
        deposit_refunds=deposit_refunds,
    )
    settlements = _settlements(db, realm, year, universe)
    return AccountingOut(
        year=year,
        months=months,
        incoming_tenants=incoming,
        outgoing_tenants=outgoing,
        settlements=settlements,
    )


def _render_csv(headers: Sequence[str], rows: Sequence[Sequence[object]]) -> str:
    buffer = io.StringIO(newline="")
    writer = csv.writer(buffer, lineterminator="\r\n")
    writer.writerow([sanitize_cell(header) for header in headers])
    for row in rows:
        writer.writerow([sanitize_cell(cell) for cell in row])
    return buffer.getvalue()


def render_csv(report: str, data: AccountingOut) -> str:
    if report == "tenants-incoming":
        headers = [
            "tenant_id",
            "name",
            "reference",
            "properties",
            "begin_date",
            "end_date",
            "termination_date",
            "security_deposit",
        ]
        rows = [
            [
                tenant.tenant_id,
                tenant.name,
                tenant.reference,
                "; ".join(tenant.property_names),
                tenant.begin_date.isoformat(),
                tenant.end_date.isoformat(),
                tenant.termination_date.isoformat() if tenant.termination_date else "",
                tenant.security_deposit,
            ]
            for tenant in data.incoming_tenants
        ]
        return _render_csv(headers, rows)
    if report == "tenants-outgoing":
        headers = [
            "tenant_id",
            "name",
            "reference",
            "properties",
            "begin_date",
            "end_date",
            "termination_date",
            "security_deposit",
            "security_deposit_refund",
            "balance",
            "final_balance",
        ]
        rows = [
            [
                tenant.tenant_id,
                tenant.name,
                tenant.reference,
                "; ".join(tenant.property_names),
                tenant.begin_date.isoformat(),
                tenant.end_date.isoformat(),
                tenant.termination_date.isoformat() if tenant.termination_date else "",
                tenant.security_deposit,
                tenant.security_deposit_refund,
                tenant.balance,
                tenant.final_balance,
            ]
            for tenant in data.outgoing_tenants
        ]
        return _render_csv(headers, rows)
    if report == "settlements":
        headers = ["tenant_id", "tenant_name", "month", "date", "type", "amount", "reference"]
        rows = [
            [
                tenant.tenant_id,
                tenant.tenant_name,
                month,
                payment.date.isoformat(),
                payment.type,
                payment.amount,
                payment.reference or "",
            ]
            for tenant in data.settlements
            for month, payments in enumerate(tenant.months, start=1)
            for payment in payments
        ]
        return _render_csv(headers, rows)
    if report == "accounting":
        headers = ["month", "income", "expenses", "deposits", "balance"]
        rows = [
            [
                month.month,
                month.income,
                month.expenses,
                month.deposits,
                month.balance,
            ]
            for month in data.months
        ]
        return _render_csv(headers, rows)
    raise BadRequestError(
        "Reporte CSV inválido.",
        code="INVALID_CSV_REPORT",
        details={"report": report},
    )
