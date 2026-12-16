from dataclasses import dataclass
from datetime import UTC, datetime

from pydantic import ValidationError
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.core.errors import DomainError
from app.models.lease import Lease
from app.models.property import Property
from app.models.realm import Realm
from app.models.tenant import Tenant
from app.schemas.common import utc_isoformat
from app.schemas.lease import LeaseCreateIn, LeasePatchIn
from app.schemas.property import PropertyCreateIn, PropertyPatchIn
from app.schemas.sync import (
    SyncPullOut,
    SyncPushIn,
    SyncPushOpIn,
    SyncPushOut,
    SyncPushResultOut,
)
from app.schemas.tenant import TenantCreateIn, TenantPatchIn
from app.services import idempotency
from app.services import leases as lease_service
from app.services import properties as property_service
from app.services import tenants as tenant_service
from app.services.querying import as_utc

_SYNC_PUSH_PATH = "/api/v1/sync/push"


@dataclass(frozen=True)
class _OperationResult:
    entity_id: int | None


def pull_sync(db: Session, realm: Realm, since: datetime | None) -> SyncPullOut:
    now = datetime.now(UTC)

    property_query = select(Property).where(Property.realm_id == realm.id)
    lease_query = select(Lease).where(Lease.realm_id == realm.id)
    tenant_query = select(Tenant).where(Tenant.realm_id == realm.id)
    if since is not None:
        cutoff = as_utc(since)
        property_query = property_query.where(Property.updated_at > cutoff)
        lease_query = lease_query.where(Lease.updated_at > cutoff)
        tenant_query = tenant_query.where(Tenant.updated_at > cutoff)

    properties = list(db.scalars(property_query.order_by(Property.id)).all())
    leases = list(db.scalars(lease_query.order_by(Lease.id)).all())
    tenants = list(db.scalars(tenant_query.order_by(Tenant.id)).all())

    return SyncPullOut(
        server_time=utc_isoformat(now),
        properties=[property_service.to_property_out(item) for item in properties],
        leases=[lease_service.to_lease_out(item) for item in leases],
        tenants=tenant_service._serialize_tenants(db, tenants),
    )


def _apply_operation(
    db: Session,
    realm: Realm,
    op: SyncPushOpIn,
) -> _OperationResult:
    payload = op.payload or {}
    entity_id = op.entity_id if op.entity_id is not None else 0
    if op.entity_type == "property":
        if op.operation == "create":
            request = idempotency.request_from_header(
                op.idempotency_key,
                method="POST",
                path=_SYNC_PUSH_PATH,
            )
            outcome = property_service.create_property(
                db,
                realm,
                PropertyCreateIn.model_validate(op.payload),
                idempotency_request=request,
                commit=False,
            )
            return _OperationResult(entity_id=int(outcome.body["id"]))
        if op.operation == "update":
            result = property_service.update_property(
                db,
                realm,
                entity_id,
                PropertyPatchIn.model_validate(payload),
                commit=False,
            )
            return _OperationResult(entity_id=result.id)
        property_service.delete_property(db, realm, entity_id, commit=False)
        return _OperationResult(entity_id=op.entity_id)

    if op.entity_type == "lease":
        if op.operation == "create":
            request = idempotency.request_from_header(
                op.idempotency_key,
                method="POST",
                path=_SYNC_PUSH_PATH,
            )
            outcome = lease_service.create_lease(
                db,
                realm,
                LeaseCreateIn.model_validate(payload),
                idempotency_request=request,
                commit=False,
            )
            return _OperationResult(entity_id=int(outcome.body["id"]))
        if op.operation == "update":
            result = lease_service.update_lease(
                db,
                realm,
                entity_id,
                LeasePatchIn.model_validate(payload),
                commit=False,
            )
            return _OperationResult(entity_id=result.id)
        lease_service.delete_lease(db, realm, entity_id, commit=False)
        return _OperationResult(entity_id=op.entity_id)

    if op.operation == "create":
        request = idempotency.request_from_header(
            op.idempotency_key,
            method="POST",
            path=_SYNC_PUSH_PATH,
        )
        outcome = tenant_service.create_tenant(
            db,
            realm,
            TenantCreateIn.model_validate(payload),
            idempotency_request=request,
            commit=False,
        )
        return _OperationResult(entity_id=int(outcome.body["id"]))
    if op.operation == "update":
        result = tenant_service.update_tenant(
            db,
            realm,
            entity_id,
            TenantPatchIn.model_validate(payload),
            commit=False,
        )
        return _OperationResult(entity_id=result.id)
    tenant_service.delete_tenant(db, realm, entity_id, commit=False)
    return _OperationResult(entity_id=op.entity_id)


def _error_message(exc: ValidationError) -> str:
    errors = exc.errors()
    if errors:
        return str(errors[0].get("msg", "Datos de entrada inválidos."))
    return "Datos de entrada inválidos."


def push_sync(db: Session, realm: Realm, payload: SyncPushIn) -> SyncPushOut:
    results: list[SyncPushResultOut] = []
    for op in payload.operations:
        try:
            with db.begin_nested():
                outcome = _apply_operation(db, realm, op)
        except DomainError as exc:
            results.append(
                SyncPushResultOut(
                    idempotency_key=op.idempotency_key,
                    status="conflict",
                    entity_id=None,
                    error={"code": exc.code, "message": exc.detail},
                )
            )
            continue
        except ValidationError as exc:
            results.append(
                SyncPushResultOut(
                    idempotency_key=op.idempotency_key,
                    status="conflict",
                    entity_id=None,
                    error={"code": "VALIDATION_ERROR", "message": _error_message(exc)},
                )
            )
            continue
        except IntegrityError:
            results.append(
                SyncPushResultOut(
                    idempotency_key=op.idempotency_key,
                    status="conflict",
                    entity_id=None,
                    error={"code": "CONFLICT", "message": "Conflicto de integridad de datos."},
                )
            )
            continue
        results.append(
            SyncPushResultOut(
                idempotency_key=op.idempotency_key,
                status="synced",
                entity_id=outcome.entity_id,
                error=None,
            )
        )
    db.commit()
    return SyncPushOut(results=results)
