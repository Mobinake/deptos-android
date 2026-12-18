from collections.abc import Sequence
from datetime import UTC, date, datetime
from typing import Any, Literal
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from sqlalchemy import func, or_, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.core.errors import BadRequestError, ConflictError, NotFoundError
from app.models.property import Property, PropertyKind
from app.models.realm import Realm
from app.models.tenant import Tenant, TenantProperty
from app.schemas.common import Page
from app.schemas.property import (
    CurrentTenantOut,
    PropertyCreateIn,
    PropertyDetailOut,
    PropertyOut,
    PropertyPatchIn,
)
from app.schemas.safety import DeleteCheckOut, DuplicateMatchOut, DuplicateWarningOut
from app.services import idempotency
from app.services.querying import like_pattern, lock_realm, overlap_cutoff
from app.services.tombstones import record_tombstone

_LIKE_ESCAPE = "\\"


def _realm_today(realm: Realm) -> date:
    try:
        tz = ZoneInfo(realm.timezone)
    except (ZoneInfoNotFoundError, ValueError):
        tz = UTC
    return datetime.now(tz).date()


def _active_occupancy_filters(realm: Realm, current_day: date) -> tuple[Any, ...]:
    return (
        Tenant.realm_id == realm.id,
        Tenant.termination_date.is_(None),
        func.coalesce(TenantProperty.entry_date, Tenant.begin_date) <= current_day,
        func.coalesce(TenantProperty.exit_date, Tenant.end_date) >= current_day,
    )


def occupied_property_ids_query(realm: Realm, today: date | None = None):
    current_day = today or _realm_today(realm)
    return (
        select(TenantProperty.property_id)
        .join(Tenant, Tenant.id == TenantProperty.tenant_id)
        .where(*_active_occupancy_filters(realm, current_day))
    )


def occupied_property_ids(
    db: Session,
    realm: Realm,
    property_ids: Sequence[int] | None = None,
) -> set[int]:
    if property_ids is not None and not property_ids:
        return set()
    query = occupied_property_ids_query(realm)
    if property_ids is not None:
        query = query.where(TenantProperty.property_id.in_(property_ids))
    return set(db.scalars(query).all())


def get_current_tenant(
    db: Session,
    realm: Realm,
    property_id: int,
    today: date | None = None,
) -> CurrentTenantOut | None:
    current_day = today or _realm_today(realm)
    row = db.execute(
        select(Tenant, TenantProperty)
        .join(TenantProperty, TenantProperty.tenant_id == Tenant.id)
        .where(
            TenantProperty.property_id == property_id,
            *_active_occupancy_filters(realm, current_day),
        )
        .order_by(Tenant.id)
    ).first()
    if row is None:
        return None
    tenant, assignment = row
    return CurrentTenantOut(
        id=tenant.id,
        name=tenant.name,
        reference=tenant.reference,
        begin_date=tenant.begin_date,
        end_date=tenant.end_date,
        entry_date=assignment.entry_date,
        exit_date=assignment.exit_date,
        rent=assignment.rent,
    )


def to_property_out(
    property_: Property,
    *,
    status: Literal["occupied", "vacant"] = "vacant",
) -> PropertyOut:
    return PropertyOut.model_validate(property_).model_copy(update={"status": status})


def to_property_detail_out(
    property_: Property,
    *,
    status: Literal["occupied", "vacant"] = "vacant",
    current_tenant: CurrentTenantOut | None = None,
) -> PropertyDetailOut:
    return PropertyDetailOut.model_validate(property_).model_copy(
        update={"status": status, "current_tenant": current_tenant}
    )


def get_property(db: Session, realm: Realm, property_id: int) -> Property:
    property_ = db.get(Property, property_id)
    if property_ is None or property_.realm_id != realm.id:
        raise NotFoundError("Propiedad no encontrada.")
    return property_


def _duplicate_warning(
    db: Session,
    realm: Realm,
    name: str,
    *,
    exclude_id: int | None = None,
) -> DuplicateWarningOut | None:
    conditions: list[Any] = [
        Property.realm_id == realm.id,
        func.lower(Property.name) == name.strip().lower(),
    ]
    if exclude_id is not None:
        conditions.append(Property.id != exclude_id)
    matches = db.scalars(
        select(Property).where(*conditions).order_by(Property.id).limit(10)
    ).all()
    if not matches:
        return None
    return DuplicateWarningOut(
        fields=["name"],
        matches=[
            DuplicateMatchOut(id=match.id, name=match.name, tax_id=None) for match in matches
        ],
        message=f"Ya existe una propiedad con el mismo nombre: {matches[0].name}.",
    )


def delete_check(db: Session, realm: Realm, property_id: int) -> DeleteCheckOut:
    property_ = get_property(db, realm, property_id)
    tenant_assignments = (
        db.scalar(
            select(func.count())
            .select_from(TenantProperty)
            .where(TenantProperty.property_id == property_.id)
        )
        or 0
    )
    current_day = _realm_today(realm)
    active_tenants = (
        db.scalar(
            select(func.count(func.distinct(Tenant.id)))
            .select_from(TenantProperty)
            .join(Tenant, Tenant.id == TenantProperty.tenant_id)
            .where(
                TenantProperty.property_id == property_.id,
                *_active_occupancy_filters(realm, current_day),
            )
        )
        or 0
    )
    blocked = tenant_assignments > 0
    return DeleteCheckOut(
        resource="property",
        id=property_.id,
        name=property_.name,
        blocked=blocked,
        reason="La propiedad está asignada a un inquilino." if blocked else None,
        counts={
            "tenant_assignments": tenant_assignments,
            "active_tenants": active_tenants,
        },
    )


def _conditions(
    realm: Realm,
    *,
    q: str | None,
    kind: PropertyKind | None,
    status: str | None,
    parent_id: int | None,
    floor: str | None,
    updated_since: datetime | None,
) -> list[Any]:
    conditions: list[Any] = [Property.realm_id == realm.id]
    if kind is not None:
        conditions.append(Property.type == kind)
    if parent_id is not None:
        conditions.append(Property.parent_id == parent_id)
    if floor is not None and floor.strip():
        conditions.append(Property.floor == floor.strip())
    if status == "occupied":
        conditions.append(Property.id.in_(occupied_property_ids_query(realm)))
    elif status == "vacant":
        conditions.append(Property.id.not_in(occupied_property_ids_query(realm)))
    if q:
        pattern = like_pattern(q)
        conditions.append(
            or_(
                Property.name.ilike(pattern, escape=_LIKE_ESCAPE),
                Property.description.ilike(pattern, escape=_LIKE_ESCAPE),
                Property.city.ilike(pattern, escape=_LIKE_ESCAPE),
                Property.street1.ilike(pattern, escape=_LIKE_ESCAPE),
            )
        )
    if updated_since is not None:
        # why: el corte exacto puede saltear filas que commitean tarde — #11
        conditions.append(Property.updated_at > overlap_cutoff(updated_since))
    return conditions


def list_properties(
    db: Session,
    realm: Realm,
    *,
    limit: int,
    offset: int,
    q: str | None = None,
    kind: PropertyKind | None = None,
    status: str | None = None,
    parent_id: int | None = None,
    floor: str | None = None,
    updated_since: datetime | None = None,
) -> Page[PropertyOut]:
    conditions = _conditions(
        realm,
        q=q,
        kind=kind,
        status=status,
        parent_id=parent_id,
        floor=floor,
        updated_since=updated_since,
    )
    total = db.scalar(select(func.count()).select_from(Property).where(*conditions)) or 0
    rows = db.scalars(
        select(Property)
        .where(*conditions)
        .order_by(Property.id)
        .limit(limit)
        .offset(offset)
    ).all()
    occupied = occupied_property_ids(db, realm, [row.id for row in rows])
    return Page[PropertyOut](
        items=[
            to_property_out(row, status="occupied" if row.id in occupied else "vacant")
            for row in rows
        ],
        total=total,
        limit=limit,
        offset=offset,
    )


def _validate_hierarchy(
    db: Session,
    realm: Realm,
    *,
    property_id: int | None,
    kind: PropertyKind,
    parent_id: int | None,
) -> None:
    if parent_id is None:
        return
    if kind == PropertyKind.BUILDING:
        raise BadRequestError(
            "Un edificio no puede tener una propiedad padre.",
            code="INVALID_PROPERTY_PARENT",
        )
    if property_id is not None and parent_id == property_id:
        raise BadRequestError(
            "Una propiedad no puede ser su propio padre.",
            code="INVALID_PROPERTY_PARENT",
        )
    parent = db.get(Property, parent_id)
    if parent is None or parent.realm_id != realm.id:
        raise NotFoundError("Edificio padre no encontrado.")
    if parent.type != PropertyKind.BUILDING:
        raise BadRequestError(
            "La propiedad padre debe ser de tipo 'building'.",
            code="INVALID_PROPERTY_PARENT",
        )


def create_property(
    db: Session,
    realm: Realm,
    payload: PropertyCreateIn,
    *,
    idempotency_request: idempotency.IdempotencyRequest | None = None,
    commit: bool = True,
) -> idempotency.IdempotentOutcome:
    lock_realm(db, realm.id)
    if idempotency_request is not None:
        replayed = idempotency.replay(db, realm.id, idempotency_request)
        if replayed is not None:
            return replayed

    _validate_hierarchy(
        db,
        realm,
        property_id=None,
        kind=payload.type,
        parent_id=payload.parent_id,
    )
    property_ = Property(realm_id=realm.id, **payload.model_dump())
    db.add(property_)
    try:
        db.flush()
        warning = _duplicate_warning(db, realm, property_.name, exclude_id=property_.id)
        body = (
            to_property_out(property_)
            .model_copy(update={"duplicate_warning": warning})
            .model_dump(mode="json")
        )
        if idempotency_request is not None:
            idempotency.record(
                db,
                realm.id,
                idempotency_request,
                status_code=201,
                body=body,
            )
        if commit:
            db.commit()
    except IntegrityError:
        if not commit:
            raise
        db.rollback()
        if idempotency_request is not None:
            replayed = idempotency.replay(db, realm.id, idempotency_request)
            if replayed is not None:
                return replayed
        raise
    return idempotency.IdempotentOutcome(status_code=201, body=body, replayed=False)


def update_property(
    db: Session,
    realm: Realm,
    property_id: int,
    payload: PropertyPatchIn,
    *,
    commit: bool = True,
) -> PropertyOut:
    lock_realm(db, realm.id)
    property_ = get_property(db, realm, property_id)
    updates = payload.model_dump(exclude_unset=True)
    effective_type = updates.get("type", property_.type)
    effective_parent_id = updates.get("parent_id", property_.parent_id)
    if property_.type == PropertyKind.BUILDING and effective_type != PropertyKind.BUILDING:
        children_count = (
            db.scalar(
                select(func.count())
                .select_from(Property)
                .where(Property.realm_id == realm.id, Property.parent_id == property_.id)
            )
            or 0
        )
        if children_count > 0:
            raise ConflictError(
                "No se puede cambiar el tipo de un edificio con unidades hijas asociadas.",
                code="CONFLICT_PROPERTY_HAS_CHILDREN",
                details={"property_id": property_.id, "children": children_count},
            )
    _validate_hierarchy(
        db,
        realm,
        property_id=property_.id,
        kind=effective_type,
        parent_id=effective_parent_id,
    )
    for field, value in updates.items():
        setattr(property_, field, value)
    property_.updated_at = datetime.now(UTC)
    if commit:
        db.commit()
        db.refresh(property_)
    else:
        db.flush()
    occupied = occupied_property_ids(db, realm, [property_.id])
    warning = _duplicate_warning(db, realm, property_.name, exclude_id=property_.id)
    return to_property_out(
        property_,
        status="occupied" if property_.id in occupied else "vacant",
    ).model_copy(update={"duplicate_warning": warning})


def delete_property(
    db: Session,
    realm: Realm,
    property_id: int,
    *,
    commit: bool = True,
) -> None:
    lock_realm(db, realm.id)
    property_ = get_property(db, realm, property_id)
    in_use = (
        db.scalar(
            select(func.count())
            .select_from(TenantProperty)
            .where(TenantProperty.property_id == property_.id)
        )
        or 0
    )
    if in_use:
        raise ConflictError(
            "La propiedad está asignada a un inquilino.",
            code="CONFLICT_PROPERTY_IN_USE",
            details={"property_id": property_.id},
        )
    now = datetime.now(UTC)
    # why: al eliminar un edificio, desvincular hijas y actualizar updated_at para Delta Sync — #92
    db.execute(
        update(Property)
        .where(Property.realm_id == realm.id, Property.parent_id == property_.id)
        .values(parent_id=None, updated_at=now)
    )
    record_tombstone(db, realm.id, "property", property_.id)
    db.delete(property_)
    if commit:
        db.commit()
    else:
        db.flush()
