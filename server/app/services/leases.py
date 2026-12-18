from datetime import UTC, datetime
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.core.errors import ConflictError, NotFoundError
from app.models.lease import Lease
from app.models.realm import Realm
from app.models.tenant import Tenant
from app.schemas.common import Page
from app.schemas.lease import LeaseCreateIn, LeaseOut, LeasePatchIn
from app.schemas.safety import DeleteCheckOut
from app.services import idempotency
from app.services.querying import lock_realm, name_duplicate_warning, overlap_cutoff
from app.services.tombstones import record_tombstone


def to_lease_out(lease: Lease) -> LeaseOut:
    return LeaseOut.model_validate(lease)


def get_lease(db: Session, realm: Realm, lease_id: int) -> Lease:
    lease = db.get(Lease, lease_id)
    if lease is None or lease.realm_id != realm.id:
        raise NotFoundError("Plantilla de contrato no encontrada.")
    return lease


def delete_check(db: Session, realm: Realm, lease_id: int) -> DeleteCheckOut:
    lease = get_lease(db, realm, lease_id)
    tenants_total = (
        db.scalar(
            select(func.count()).select_from(Tenant).where(Tenant.lease_id == lease.id)
        )
        or 0
    )
    active_tenants = (
        db.scalar(
            select(func.count())
            .select_from(Tenant)
            .where(Tenant.lease_id == lease.id, Tenant.termination_date.is_(None))
        )
        or 0
    )
    blocked = tenants_total > 0
    return DeleteCheckOut(
        resource="lease",
        id=lease.id,
        name=lease.name,
        blocked=blocked,
        reason="La plantilla de contrato está asignada a un inquilino." if blocked else None,
        counts={
            "tenants_total": tenants_total,
            "active_tenants": active_tenants,
            "terminated_tenants": tenants_total - active_tenants,
        },
    )


def _conditions(
    realm: Realm,
    *,
    active: bool | None,
    updated_since: datetime | None,
) -> list[Any]:
    conditions: list[Any] = [Lease.realm_id == realm.id]
    if active is not None:
        conditions.append(Lease.active.is_(active))
    if updated_since is not None:
        # why: el corte exacto puede saltear filas que commitean tarde — #11
        conditions.append(Lease.updated_at > overlap_cutoff(updated_since))
    return conditions


def list_leases(
    db: Session,
    realm: Realm,
    *,
    limit: int,
    offset: int,
    active: bool | None = None,
    updated_since: datetime | None = None,
) -> Page[LeaseOut]:
    conditions = _conditions(realm, active=active, updated_since=updated_since)
    total = db.scalar(select(func.count()).select_from(Lease).where(*conditions)) or 0
    rows = db.scalars(
        select(Lease)
        .where(*conditions)
        .order_by(Lease.id)
        .limit(limit)
        .offset(offset)
    ).all()
    return Page[LeaseOut](
        items=[to_lease_out(row) for row in rows],
        total=total,
        limit=limit,
        offset=offset,
    )


def create_lease(
    db: Session,
    realm: Realm,
    payload: LeaseCreateIn,
    *,
    idempotency_request: idempotency.IdempotencyRequest | None = None,
    commit: bool = True,
) -> idempotency.IdempotentOutcome:
    lock_realm(db, realm.id)
    if idempotency_request is not None:
        replayed = idempotency.replay(db, realm.id, idempotency_request)
        if replayed is not None:
            return replayed

    lease = Lease(realm_id=realm.id, **payload.model_dump())
    db.add(lease)
    try:
        db.flush()
        warning = name_duplicate_warning(
            db,
            Lease,
            realm.id,
            lease.name,
            exclude_id=lease.id,
            label="una plantilla de contrato",
        )
        body = (
            to_lease_out(lease)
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


def update_lease(
    db: Session,
    realm: Realm,
    lease_id: int,
    payload: LeasePatchIn,
    *,
    commit: bool = True,
) -> LeaseOut:
    lock_realm(db, realm.id)
    lease = get_lease(db, realm, lease_id)
    for field, value in payload.model_dump(exclude_unset=True).items():
        setattr(lease, field, value)
    lease.updated_at = datetime.now(UTC)
    if commit:
        db.commit()
        db.refresh(lease)
    else:
        db.flush()
    warning = name_duplicate_warning(
        db,
        Lease,
        realm.id,
        lease.name,
        exclude_id=lease.id,
        label="una plantilla de contrato",
    )
    return to_lease_out(lease).model_copy(update={"duplicate_warning": warning})


def delete_lease(
    db: Session,
    realm: Realm,
    lease_id: int,
    *,
    commit: bool = True,
) -> None:
    lock_realm(db, realm.id)
    lease = get_lease(db, realm, lease_id)
    in_use = (
        db.scalar(
            select(func.count())
            .select_from(Tenant)
            .where(Tenant.lease_id == lease.id)
        )
        or 0
    )
    if in_use:
        raise ConflictError(
            "La plantilla de contrato está asignada a un inquilino.",
            code="CONFLICT_LEASE_IN_USE",
            details={"lease_id": lease.id},
        )
    record_tombstone(db, realm.id, "lease", lease.id)
    db.delete(lease)
    if commit:
        db.commit()
    else:
        db.flush()
