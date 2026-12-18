from datetime import datetime
from typing import Annotated

from fastapi import APIRouter, Depends, Query, status
from fastapi.responses import JSONResponse

from app.api.deps import AuthContext, DbSession, IdempotencyKeyHeader, require_permission
from app.core.rbac import Permission
from app.schemas.common import Page
from app.schemas.lease import LeaseCreateIn, LeaseOut, LeasePatchIn
from app.schemas.safety import DeleteCheckOut
from app.services import idempotency
from app.services import leases as lease_service

router = APIRouter(prefix="/leases", tags=["leases"])

_LEASES_PATH = "/api/v1/leases"

LeaseViewer = Annotated[AuthContext, Depends(require_permission(Permission.LEASE_VIEW))]
LeaseWriter = Annotated[AuthContext, Depends(require_permission(Permission.LEASE_WRITE))]


@router.get("", response_model=Page[LeaseOut])
def list_leases(
    context: LeaseViewer,
    db: DbSession,
    limit: Annotated[int, Query(ge=1, le=200)] = 50,
    offset: Annotated[int, Query(ge=0)] = 0,
    active: Annotated[bool | None, Query()] = None,
    updated_since: Annotated[datetime | None, Query()] = None,
) -> Page[LeaseOut]:
    return lease_service.list_leases(
        db,
        context.realm,
        limit=limit,
        offset=offset,
        active=active,
        updated_since=updated_since,
    )


@router.post("", response_model=LeaseOut, status_code=status.HTTP_201_CREATED)
def create_lease(
    payload: LeaseCreateIn,
    context: LeaseWriter,
    db: DbSession,
    idempotency_key: IdempotencyKeyHeader = None,
) -> JSONResponse:
    request = idempotency.request_from_header(
        idempotency_key,
        method="POST",
        path=_LEASES_PATH,
        request_hash=idempotency.hash_payload(payload.model_dump(mode="json")),
    )
    outcome = lease_service.create_lease(
        db,
        context.realm,
        payload,
        idempotency_request=request,
    )
    return JSONResponse(status_code=outcome.status_code, content=outcome.body)


@router.get("/{lease_id}", response_model=LeaseOut)
def get_lease(lease_id: int, context: LeaseViewer, db: DbSession) -> LeaseOut:
    return lease_service.to_lease_out(lease_service.get_lease(db, context.realm, lease_id))


@router.get("/{lease_id}/delete-check", response_model=DeleteCheckOut)
def lease_delete_check(lease_id: int, context: LeaseViewer, db: DbSession) -> DeleteCheckOut:
    return lease_service.delete_check(db, context.realm, lease_id)


@router.patch("/{lease_id}", response_model=LeaseOut)
def patch_lease(
    lease_id: int,
    payload: LeasePatchIn,
    context: LeaseWriter,
    db: DbSession,
) -> LeaseOut:
    return lease_service.update_lease(db, context.realm, lease_id, payload)


@router.delete("/{lease_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_lease(lease_id: int, context: LeaseWriter, db: DbSession) -> None:
    lease_service.delete_lease(db, context.realm, lease_id)
