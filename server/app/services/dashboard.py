from datetime import UTC, date, datetime, timedelta
from decimal import Decimal

from sqlalchemy import and_, func, or_, select
from sqlalchemy.orm import Session

from app.models.property import Property, PropertyKind
from app.models.realm import Realm
from app.models.rent import Rent, RentPayment
from app.models.tenant import Tenant, TenantProperty
from app.schemas.dashboard import (
    ActivityMonthOut,
    ActivityTenantOut,
    ContractNearRenewalOut,
    DashboardActivityOut,
    DashboardMonthOut,
    DashboardPeriodOut,
    DashboardPropertiesOut,
    DashboardSummaryOut,
    TopDebtorOut,
)
from app.services.properties import occupied_property_ids_query
from app.services.querying import realm_today
from app.services.rent_engine import HUNDRED, ZERO, quantize

_TOP_DEBTORS_LIMIT = 5


def _money(value: Decimal) -> str:
    return f"{quantize(value):.2f}"


def _term_month(term: int) -> int:
    return (term // 10_000) % 100


def _year_term_bounds(year: int) -> tuple[int, int]:
    return year * 1_000_000, (year + 1) * 1_000_000


def tenants_touching_year(db: Session, realm: Realm, year: int) -> list[Tenant]:
    year_start = date(year, 1, 1)
    year_end = date(year, 12, 31)
    term_min, term_max = _year_term_bounds(year)
    rent_exists = (
        select(Rent.id)
        .where(
            Rent.tenant_id == Tenant.id,
            Rent.realm_id == realm.id,
            Rent.term >= term_min,
            Rent.term < term_max,
        )
        .exists()
    )
    return list(
        db.scalars(
            select(Tenant)
            .where(
                Tenant.realm_id == realm.id,
                or_(
                    rent_exists,
                    and_(
                        Tenant.begin_date <= year_end,
                        func.coalesce(Tenant.termination_date, Tenant.end_date) >= year_start,
                    ),
                ),
            )
            .order_by(Tenant.name, Tenant.id)
        ).all()
    )


def contracts_near_renewal(
    db: Session,
    realm: Realm,
    *,
    days: int,
) -> list[ContractNearRenewalOut]:
    today = datetime.now(UTC).date()
    end_limit = today + timedelta(days=days)
    tenants = db.scalars(
        select(Tenant)
        .where(
            Tenant.realm_id == realm.id,
            Tenant.termination_date.is_(None),
            Tenant.end_date >= today,
            Tenant.end_date <= end_limit,
        )
        .order_by(Tenant.end_date, Tenant.id)
    ).all()
    if not tenants:
        return []

    tenant_ids = [tenant.id for tenant in tenants]
    property_map: dict[int, dict[int, str]] = {tenant_id: {} for tenant_id in tenant_ids}
    for tenant_id, property_id, property_name in db.execute(
        select(TenantProperty.tenant_id, Property.id, Property.name)
        .join(Property, Property.id == TenantProperty.property_id)
        .where(TenantProperty.tenant_id.in_(tenant_ids))
        .order_by(TenantProperty.property_id)
    ).all():
        property_map[tenant_id].setdefault(property_id, property_name)

    results: list[ContractNearRenewalOut] = []
    for tenant in tenants:
        assignments = sorted(property_map[tenant.id].items())
        results.append(
            ContractNearRenewalOut(
                tenant_id=tenant.id,
                tenant_name=tenant.name,
                reference=tenant.reference,
                end_date=tenant.end_date,
                days_remaining=(tenant.end_date - today).days,
                property_ids=[property_id for property_id, _ in assignments],
                property_names=[property_name for _, property_name in assignments],
            )
        )
    return results


def _top_debtors(db: Session, realm: Realm) -> list[TopDebtorOut]:
    today = realm_today(realm)
    rows = db.execute(
        select(Tenant.id, Tenant.name, Rent.grand_total, Rent.payment)
        .join(Rent, Rent.tenant_id == Tenant.id)
        .where(
            Tenant.realm_id == realm.id,
            Tenant.termination_date.is_(None),
            Rent.realm_id == realm.id,
            # why: excluir períodos futuros no vencidos (not_due) del saldo exigible — #89
            Rent.due_date <= today,
        )
        .order_by(Tenant.id, Rent.term)
    ).all()
    names: dict[int, str] = {}
    debt_by_tenant: dict[int, Decimal] = {}
    months_by_tenant: dict[int, int] = {}
    for tenant_id, tenant_name, grand_total, payment in rows:
        balance = quantize(quantize(grand_total) - quantize(payment))
        names[tenant_id] = tenant_name
        debt_by_tenant[tenant_id] = balance
        if balance > ZERO:
            months_by_tenant[tenant_id] = months_by_tenant.get(tenant_id, 0) + 1
    debt_by_tenant = {
        tenant_id: debt for tenant_id, debt in debt_by_tenant.items() if debt > ZERO
    }
    ordered = sorted(debt_by_tenant.items(), key=lambda item: (-item[1], item[0]))
    ordered = ordered[:_TOP_DEBTORS_LIMIT]
    if not ordered:
        return []

    tenant_ids = [tenant_id for tenant_id, _ in ordered]
    property_map: dict[int, dict[int, str]] = {tenant_id: {} for tenant_id in tenant_ids}
    for tenant_id, property_id, property_name in db.execute(
        select(TenantProperty.tenant_id, Property.id, Property.name)
        .join(Property, Property.id == TenantProperty.property_id)
        .where(TenantProperty.tenant_id.in_(tenant_ids))
        .order_by(TenantProperty.property_id, TenantProperty.id)
    ).all():
        property_map[tenant_id].setdefault(property_id, property_name)

    return [
        TopDebtorOut(
            tenant_id=tenant_id,
            tenant_name=names[tenant_id],
            total_debt=_money(total_debt),
            months_owed=months_by_tenant[tenant_id],
            property_names=list(property_map[tenant_id].values()),
        )
        for tenant_id, total_debt in ordered
    ]


def summary(
    db: Session,
    realm: Realm,
    *,
    year: int,
    month: int,
    days: int,
) -> DashboardSummaryOut:
    # why: los edificios son contenedores y no unidades arrendables — #97
    rentable_filter = (
        Property.realm_id == realm.id,
        Property.type != PropertyKind.BUILDING,
    )
    total_properties = (
        db.scalar(select(func.count()).select_from(Property).where(*rentable_filter))
        or 0
    )
    occupied_properties = (
        db.scalar(
            select(func.count())
            .select_from(Property)
            .where(
                *rentable_filter,
                Property.id.in_(occupied_property_ids_query(realm)),
            )
        )
        or 0
    )
    vacant_properties = total_properties - occupied_properties
    if total_properties == 0:
        occupancy_rate = "0.00"
    else:
        rate = quantize(
            Decimal(occupied_properties) * HUNDRED / Decimal(total_properties)
        )
        occupancy_rate = f"{rate:.2f}"

    term = year * 1_000_000 + month * 10_000 + 100
    rents = db.scalars(
        select(Rent).where(Rent.realm_id == realm.id, Rent.term == term)
    ).all()
    expected = quantize(sum((quantize(rent.grand_total) for rent in rents), ZERO))
    rent_ids = [rent.id for rent in rents]
    collected = ZERO
    if rent_ids:
        amounts = db.scalars(
            select(RentPayment.amount).where(RentPayment.rent_id.in_(rent_ids))
        ).all()
        collected = quantize(sum((quantize(amount) for amount in amounts), ZERO))
    pending = expected - collected
    if pending < ZERO:
        pending = ZERO
    pending = quantize(pending)

    return DashboardSummaryOut(
        period=DashboardPeriodOut(year=year, month=month),
        properties=DashboardPropertiesOut(
            total=total_properties,
            occupied=occupied_properties,
            vacant=vacant_properties,
            occupancy_rate=occupancy_rate,
        ),
        month=DashboardMonthOut(
            expected=_money(expected),
            collected=_money(collected),
            pending=_money(pending),
        ),
        near_renewal=contracts_near_renewal(db, realm, days=days),
        top_debtors=_top_debtors(db, realm),
    )


def activity(db: Session, realm: Realm, *, year: int) -> DashboardActivityOut:
    tenants = tenants_touching_year(db, realm, year)
    if not tenants:
        return DashboardActivityOut(year=year, tenants=[])

    term_min, term_max = _year_term_bounds(year)
    tenant_ids = [tenant.id for tenant in tenants]
    totals: dict[tuple[int, int], Decimal] = {}
    paids: dict[tuple[int, int], Decimal] = {}
    for rent in db.scalars(
        select(Rent).where(
            Rent.realm_id == realm.id,
            Rent.tenant_id.in_(tenant_ids),
            Rent.term >= term_min,
            Rent.term < term_max,
        )
    ).all():
        month = _term_month(rent.term)
        if not 1 <= month <= 12:
            continue
        key = (rent.tenant_id, month)
        totals[key] = quantize(totals.get(key, ZERO) + quantize(rent.grand_total))
        paids[key] = quantize(paids.get(key, ZERO) + quantize(rent.payment))

    result: list[ActivityTenantOut] = []
    for tenant in tenants:
        months: list[ActivityMonthOut] = []
        for month in range(1, 13):
            total = totals.get((tenant.id, month), ZERO)
            paid = paids.get((tenant.id, month), ZERO)
            months.append(
                ActivityMonthOut(
                    month=month,
                    total=_money(total),
                    paid=_money(paid),
                    balance=_money(total - paid),
                )
            )
        result.append(
            ActivityTenantOut(
                tenant_id=tenant.id,
                tenant_name=tenant.name,
                reference=tenant.reference,
                months=months,
            )
        )
    return DashboardActivityOut(year=year, tenants=result)
