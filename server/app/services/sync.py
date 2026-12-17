from collections.abc import Callable
from dataclasses import dataclass
from datetime import UTC, datetime

from pydantic import ValidationError
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.core.errors import ConflictError, DomainError
from app.models.document import Document
from app.models.lease import Lease
from app.models.property import Property
from app.models.realm import Realm
from app.models.rent import Rent
from app.models.sync_tombstone import SyncTombstone
from app.models.template import Template
from app.models.tenant import Tenant
from app.schemas.common import utc_isoformat
from app.schemas.document import DocumentCreateIn, DocumentPatchIn
from app.schemas.lease import LeaseCreateIn, LeasePatchIn
from app.schemas.property import PropertyCreateIn, PropertyPatchIn
from app.schemas.sync import (
    SyncPullOut,
    SyncPushIn,
    SyncPushOpIn,
    SyncPushOut,
    SyncPushResultOut,
)
from app.schemas.template import TemplateCreateIn, TemplatePatchIn
from app.schemas.tenant import TenantCreateIn, TenantPatchIn
from app.services import documents as document_service
from app.services import idempotency
from app.services import leases as lease_service
from app.services import properties as property_service
from app.services import rents as rent_service
from app.services import templates as template_service
from app.services import tenants as tenant_service
from app.services.querying import lock_realm, overlap_cutoff

_SYNC_PUSH_PATH = "/api/v1/sync/push"


@dataclass(frozen=True)
class _OperationResult:
    entity_id: int | None


def _apply_update(
    db: Session,
    realm: Realm,
    op: SyncPushOpIn,
    mutate: Callable[[], int],
) -> _OperationResult:
    # why: reintentos de update no deben re-aplicar la mutación — #11
    request = idempotency.request_from_header(
        op.idempotency_key,
        method="PATCH",
        path=_SYNC_PUSH_PATH,
    )
    if request is not None:
        replayed = idempotency.replay(db, realm.id, request)
        if replayed is not None:
            stored = replayed.body.get("entity_id", op.entity_id)
            return _OperationResult(entity_id=int(stored) if stored is not None else None)
    entity_id = mutate()
    if request is not None:
        idempotency.record(
            db,
            realm.id,
            request,
            status_code=200,
            body={"entity_id": entity_id, "status": "synced"},
        )
    return _OperationResult(entity_id=entity_id)


def _removed_ids(
    db: Session,
    realm_id: int,
    entity_type: str,
    cutoff: datetime | None,
) -> list[int]:
    # why: SQLite puede reutilizar el id de una fila borrada para una fila
    # nueva viva; devolverlo como removed haría que el cliente borre lo vivo
    live_model = {
        "property": Property,
        "lease": Lease,
        "tenant": Tenant,
        "rent": Rent,
        "template": Template,
        "document": Document,
    }[entity_type]
    live_ids = select(live_model.id).where(live_model.realm_id == realm_id)
    if entity_type == "template":
        live_ids = live_ids.where(Template.deleted_at.is_(None))
    elif entity_type == "document":
        live_ids = live_ids.where(Document.deleted_at.is_(None))
    query = (
        select(SyncTombstone.entity_id)
        .distinct()
        .where(
            SyncTombstone.realm_id == realm_id,
            SyncTombstone.entity_type == entity_type,
            SyncTombstone.entity_id.not_in(live_ids),
        )
    )
    if cutoff is not None:
        query = query.where(SyncTombstone.deleted_at > cutoff)
    return list(db.scalars(query.order_by(SyncTombstone.entity_id)).all())


def pull_sync(db: Session, realm: Realm, since: datetime | None) -> SyncPullOut:
    lock_realm(db, realm.id)

    # why: el pull devuelve todo lo cambiado del realm sin paginar; paginar con
    # offsets perdería filas entre páginas mientras hay mutaciones concurrentes
    property_query = select(Property).where(Property.realm_id == realm.id)
    lease_query = select(Lease).where(Lease.realm_id == realm.id)
    tenant_query = select(Tenant).where(Tenant.realm_id == realm.id)
    rent_query = select(Rent).where(Rent.realm_id == realm.id)
    template_query = select(Template).where(
        Template.realm_id == realm.id,
        Template.deleted_at.is_(None),
    )
    document_query = select(Document).where(
        Document.realm_id == realm.id,
        Document.deleted_at.is_(None),
    )
    cutoff: datetime | None = None
    if since is not None:
        # why: el corte exacto puede saltear filas que commitean tarde — #11
        cutoff = overlap_cutoff(since)
        property_query = property_query.where(Property.updated_at > cutoff)
        lease_query = lease_query.where(Lease.updated_at > cutoff)
        tenant_query = tenant_query.where(Tenant.updated_at > cutoff)
        rent_query = rent_query.where(Rent.updated_at > cutoff)
        template_query = template_query.where(Template.updated_at > cutoff)
        document_query = document_query.where(Document.updated_at > cutoff)

    properties = list(db.scalars(property_query.order_by(Property.id)).all())
    leases = list(db.scalars(lease_query.order_by(Lease.id)).all())
    tenants = list(db.scalars(tenant_query.order_by(Tenant.id)).all())
    rents = list(db.scalars(rent_query.order_by(Rent.tenant_id, Rent.term, Rent.id)).all())
    templates = list(db.scalars(template_query.order_by(Template.id)).all())
    documents = list(db.scalars(document_query.order_by(Document.id)).all())
    removed_property_ids = _removed_ids(db, realm.id, "property", cutoff)
    removed_lease_ids = _removed_ids(db, realm.id, "lease", cutoff)
    removed_tenant_ids = _removed_ids(db, realm.id, "tenant", cutoff)
    removed_rent_ids = _removed_ids(db, realm.id, "rent", cutoff)
    removed_template_ids = _removed_ids(db, realm.id, "template", cutoff)
    removed_document_ids = _removed_ids(db, realm.id, "document", cutoff)
    # why: server_time se calcula con el lock del realm tomado, así toda
    # mutación que commitee después tendrá updated_at >= server_time — #11
    now = datetime.now(UTC)
    occupied_props = property_service.occupied_property_ids(
        db,
        realm,
        [item.id for item in properties],
    )

    return SyncPullOut(
        server_time=utc_isoformat(now),
        properties=[
            property_service.to_property_out(
                item,
                status="occupied" if item.id in occupied_props else "vacant",
            )
            for item in properties
        ],
        leases=[lease_service.to_lease_out(item) for item in leases],
        tenants=tenant_service._serialize_tenants(db, tenants),
        rents=rent_service.serialize_rents(db, realm, rents),
        templates=[template_service.to_template_out(item) for item in templates],
        documents=[document_service.to_document_out(item) for item in documents],
        removed_property_ids=removed_property_ids,
        removed_lease_ids=removed_lease_ids,
        removed_tenant_ids=removed_tenant_ids,
        removed_rent_ids=removed_rent_ids,
        removed_template_ids=removed_template_ids,
        removed_document_ids=removed_document_ids,
    )


def _parse_created_at(value: object) -> datetime | None:
    if not isinstance(value, str) or not value:
        return None
    try:
        parsed = datetime.fromisoformat(value)
    except ValueError:
        return None
    if parsed.tzinfo is None:
        return parsed.replace(tzinfo=UTC)
    return parsed.astimezone(UTC)


def _normalize_created_at(value: datetime) -> datetime:
    return value.replace(tzinfo=UTC) if value.tzinfo is None else value.astimezone(UTC)


def _apply_delete(
    db: Session,
    realm: Realm,
    op: SyncPushOpIn,
    delete: Callable[[], None],
) -> _OperationResult:
    # why: SQLite puede reutilizar el id de un registro borrado y un delete
    # offline viejo borraría el registro nuevo si no validamos identidad
    live_model = {
        "property": Property,
        "lease": Lease,
        "tenant": Tenant,
        "template": Template,
        "document": Document,
    }[op.entity_type]
    entity_id = op.entity_id if op.entity_id is not None else 0
    live_query = select(live_model).where(
        live_model.id == entity_id,
        live_model.realm_id == realm.id,
    )
    if op.entity_type == "template":
        live_query = live_query.where(Template.deleted_at.is_(None))
    elif op.entity_type == "document":
        live_query = live_query.where(Document.deleted_at.is_(None))
    live = db.scalar(live_query)
    if live is None:
        return _OperationResult(entity_id=op.entity_id)
    if op.payload is not None:
        payload_created = _parse_created_at(op.payload.get("created_at"))
        if payload_created is None or payload_created != _normalize_created_at(live.created_at):
            raise ConflictError(
                "El registro no coincide con el snapshot enviado para eliminar.",
                code="CONFLICT_STALE_DELETE",
            )
    delete()
    return _OperationResult(entity_id=op.entity_id)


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
            return _apply_update(
                db,
                realm,
                op,
                lambda: property_service.update_property(
                    db,
                    realm,
                    entity_id,
                    PropertyPatchIn.model_validate(payload),
                    commit=False,
                ).id,
            )
        return _apply_delete(
            db,
            realm,
            op,
            lambda: property_service.delete_property(db, realm, entity_id, commit=False),
        )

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
            return _apply_update(
                db,
                realm,
                op,
                lambda: lease_service.update_lease(
                    db,
                    realm,
                    entity_id,
                    LeasePatchIn.model_validate(payload),
                    commit=False,
                ).id,
            )
        return _apply_delete(
            db,
            realm,
            op,
            lambda: lease_service.delete_lease(db, realm, entity_id, commit=False),
        )

    if op.entity_type == "template":
        if op.operation == "create":
            request = idempotency.request_from_header(
                op.idempotency_key,
                method="POST",
                path=_SYNC_PUSH_PATH,
            )
            outcome = template_service.create_template(
                db,
                realm,
                TemplateCreateIn.model_validate(payload),
                idempotency_request=request,
                commit=False,
            )
            return _OperationResult(entity_id=int(outcome.body["id"]))
        if op.operation == "update":
            return _apply_update(
                db,
                realm,
                op,
                lambda: template_service.update_template(
                    db,
                    realm,
                    entity_id,
                    TemplatePatchIn.model_validate(payload),
                    commit=False,
                ).id,
            )
        return _apply_delete(
            db,
            realm,
            op,
            lambda: template_service.delete_template(db, realm, entity_id, commit=False),
        )

    if op.entity_type == "document":
        if op.operation == "create":
            request = idempotency.request_from_header(
                op.idempotency_key,
                method="POST",
                path=_SYNC_PUSH_PATH,
            )
            outcome = document_service.create_document_text(
                db,
                realm,
                DocumentCreateIn.model_validate(payload),
                idempotency_request=request,
                commit=False,
            )
            return _OperationResult(entity_id=int(outcome.body["id"]))
        if op.operation == "update":
            return _apply_update(
                db,
                realm,
                op,
                lambda: document_service.update_document(
                    db,
                    realm,
                    entity_id,
                    DocumentPatchIn.model_validate(payload),
                    commit=False,
                ).id,
            )
        return _apply_delete(
            db,
            realm,
            op,
            lambda: document_service.delete_document(db, realm, entity_id, commit=False),
        )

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
        return _apply_update(
            db,
            realm,
            op,
            lambda: tenant_service.update_tenant(
                db,
                realm,
                entity_id,
                TenantPatchIn.model_validate(payload),
                commit=False,
            ).id,
        )
    return _apply_delete(
        db,
        realm,
        op,
        lambda: tenant_service.delete_tenant(db, realm, entity_id, commit=False),
    )


def _error_message(exc: ValidationError) -> str:
    errors = exc.errors()
    if errors:
        return str(errors[0].get("msg", "Datos de entrada inválidos."))
    return "Datos de entrada inválidos."


def push_sync(db: Session, realm: Realm, payload: SyncPushIn) -> SyncPushOut:
    lock_realm(db, realm.id)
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
