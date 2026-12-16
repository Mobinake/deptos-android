from datetime import UTC, datetime, timedelta

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models.property import Property
from app.models.realm import Realm
from app.models.tenant import Tenant, TenantProperty
from app.schemas.dashboard import ContractNearRenewalOut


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
