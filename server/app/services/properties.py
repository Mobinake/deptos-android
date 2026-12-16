from datetime import UTC, datetime
from typing import Any

from sqlalchemy import false, func, or_, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.core.errors import ConflictError, NotFoundError
from app.models.property import Property, PropertyKind
from app.models.realm import Realm
from app.models.tenant import TenantProperty
from app.schemas.common import Page
from app.schemas.property import (
    PropertyCreateIn,
    PropertyDetailOut,
    PropertyOut,
    PropertyPatchIn,
)
from app.services import idempotency
from app.services.querying import like_pattern, lock_realm, overlap_cutoff
from app.services.tombstones import record_tombstone

_LIKE_ESCAPE = "\\"


def to_property_out(property_: Property) -> PropertyOut:
    return PropertyOut.model_validate(property_)


def to_property_detail_out(property_: Property) -> PropertyDetailOut:
    return PropertyDetailOut.model_validate(property_)


def get_property(db: Session, realm: Realm, property_id: int) -> Property:
    property_ = db.get(Property, property_id)
    if property_ is None or property_.realm_id != realm.id:
        raise NotFoundError("Propiedad no encontrada.")
    return property_


def _conditions(
    realm: Realm,
    *,
    q: str | None,
    kind: PropertyKind | None,
    status: str | None,
    updated_since: datetime | None,
) -> list[Any]:
    conditions: list[Any] = [Property.realm_id == realm.id]
    if kind is not None:
        conditions.append(Property.type == kind)
    if status == "occupied":
        conditions.append(false())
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
    updated_since: datetime | None = None,
) -> Page[PropertyOut]:
    conditions = _conditions(
        realm,
        q=q,
        kind=kind,
        status=status,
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
    return Page[PropertyOut](
        items=[to_property_out(row) for row in rows],
        total=total,
        limit=limit,
        offset=offset,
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

    property_ = Property(realm_id=realm.id, **payload.model_dump())
    db.add(property_)
    try:
        db.flush()
        body = to_property_out(property_).model_dump(mode="json")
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
    for field, value in payload.model_dump(exclude_unset=True).items():
        setattr(property_, field, value)
    property_.updated_at = datetime.now(UTC)
    if commit:
        db.commit()
        db.refresh(property_)
    else:
        db.flush()
    return to_property_out(property_)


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
    record_tombstone(db, realm.id, "property", property_.id)
    db.delete(property_)
    if commit:
        db.commit()
    else:
        db.flush()
