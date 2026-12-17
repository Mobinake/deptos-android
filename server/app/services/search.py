from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from app.models.lease import Lease
from app.models.property import Property
from app.models.realm import Realm
from app.models.tenant import Tenant
from app.schemas.search import SearchOut
from app.services import leases as lease_service
from app.services import properties as property_service
from app.services import tenants as tenant_service
from app.services.querying import like_pattern

_LIKE_ESCAPE = "\\"


def search(db: Session, realm: Realm, *, q: str, limit: int) -> SearchOut:
    term = q.strip()
    if not term:
        return SearchOut(q="", properties=[], leases=[], tenants=[])

    pattern = like_pattern(term)
    properties = db.scalars(
        select(Property)
        .where(
            Property.realm_id == realm.id,
            or_(
                Property.name.ilike(pattern, escape=_LIKE_ESCAPE),
                Property.description.ilike(pattern, escape=_LIKE_ESCAPE),
                Property.city.ilike(pattern, escape=_LIKE_ESCAPE),
                Property.street1.ilike(pattern, escape=_LIKE_ESCAPE),
            ),
        )
        .order_by(Property.id)
        .limit(limit)
    ).all()
    leases = db.scalars(
        select(Lease)
        .where(
            Lease.realm_id == realm.id,
            or_(
                Lease.name.ilike(pattern, escape=_LIKE_ESCAPE),
                Lease.description.ilike(pattern, escape=_LIKE_ESCAPE),
            ),
        )
        .order_by(Lease.id)
        .limit(limit)
    ).all()
    tenants = db.scalars(
        select(Tenant)
        .where(
            Tenant.realm_id == realm.id,
            or_(
                Tenant.name.ilike(pattern, escape=_LIKE_ESCAPE),
                Tenant.reference.ilike(pattern, escape=_LIKE_ESCAPE),
                Tenant.company.ilike(pattern, escape=_LIKE_ESCAPE),
                Tenant.tax_id.ilike(pattern, escape=_LIKE_ESCAPE),
            ),
        )
        .order_by(Tenant.id)
        .limit(limit)
    ).all()
    occupied_properties = property_service.occupied_property_ids(
        db,
        realm,
        [row.id for row in properties],
    )
    return SearchOut(
        q=term,
        properties=[
            property_service.to_property_out(
                row,
                status="occupied" if row.id in occupied_properties else "vacant",
            )
            for row in properties
        ],
        leases=[lease_service.to_lease_out(row) for row in leases],
        tenants=[tenant_service.to_tenant_out(db, row) for row in tenants],
    )
