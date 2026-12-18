from datetime import datetime
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Path, Query, status
from fastapi.responses import JSONResponse

from app.api.deps import AuthContext, DbSession, IdempotencyKeyHeader, require_permission
from app.core.errors import BadRequestError
from app.core.rbac import Permission
from app.schemas.common import Page
from app.schemas.safety import DeleteCheckOut
from app.schemas.tenant import (
    SecurityDepositCreateIn,
    SecurityDepositOut,
    TenantCreateIn,
    TenantOut,
    TenantPatchIn,
    TenantTerminateIn,
    TenantTerminationOut,
)
from app.services import idempotency
from app.services import tenants as tenant_service

router = APIRouter(prefix="/tenants", tags=["tenants"])

_TENANTS_PATH = "/api/v1/tenants"

TenantViewer = Annotated[AuthContext, Depends(require_permission(Permission.TENANT_VIEW))]
TenantWriter = Annotated[AuthContext, Depends(require_permission(Permission.TENANT_WRITE))]


@router.get("", response_model=Page[TenantOut])
def list_tenants(
    context: TenantViewer,
    db: DbSession,
    limit: Annotated[int, Query(ge=1, le=200)] = 50,
    offset: Annotated[int, Query(ge=0)] = 0,
    q: Annotated[str | None, Query(max_length=180)] = None,
    tenant_status: Annotated[Literal["active", "terminated"] | None, Query(alias="status")] = None,
    updated_since: Annotated[datetime | None, Query()] = None,
) -> Page[TenantOut]:
    return tenant_service.list_tenants(
        db,
        context.realm,
        limit=limit,
        offset=offset,
        q=q,
        status=tenant_status,
        updated_since=updated_since,
    )


@router.post("", response_model=TenantOut, status_code=status.HTTP_201_CREATED)
def create_tenant(
    payload: TenantCreateIn,
    context: TenantWriter,
    db: DbSession,
    idempotency_key: IdempotencyKeyHeader = None,
) -> JSONResponse:
    request = idempotency.request_from_header(
        idempotency_key,
        method="POST",
        path=_TENANTS_PATH,
        request_hash=idempotency.hash_payload(payload.model_dump(mode="json")),
    )
    outcome = tenant_service.create_tenant(
        db,
        context.realm,
        payload,
        idempotency_request=request,
    )
    return JSONResponse(status_code=outcome.status_code, content=outcome.body)


@router.get("/{tenant_id}", response_model=TenantOut)
def get_tenant(tenant_id: int, context: TenantViewer, db: DbSession) -> TenantOut:
    return tenant_service.to_tenant_out(
        db,
        tenant_service.get_tenant(db, context.realm, tenant_id),
    )


@router.get("/{tenant_id}/delete-check", response_model=DeleteCheckOut)
def tenant_delete_check(tenant_id: int, context: TenantViewer, db: DbSession) -> DeleteCheckOut:
    return tenant_service.delete_check(db, context.realm, tenant_id)


@router.patch("/{tenant_id}", response_model=TenantOut)
def patch_tenant(
    tenant_id: int,
    payload: TenantPatchIn,
    context: TenantWriter,
    db: DbSession,
) -> TenantOut:
    return tenant_service.update_tenant(db, context.realm, tenant_id, payload)


@router.delete("/{tenant_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_tenant(tenant_id: int, context: TenantWriter, db: DbSession) -> None:
    tenant_service.delete_tenant(db, context.realm, tenant_id)


@router.post(
    "/{tenant_id}/deposits",
    response_model=SecurityDepositOut,
    status_code=status.HTTP_201_CREATED,
)
def create_deposit(
    tenant_id: int,
    payload: SecurityDepositCreateIn,
    context: TenantWriter,
    db: DbSession,
    idempotency_key: IdempotencyKeyHeader = None,
) -> SecurityDepositOut:
    request = idempotency.request_from_header(
        idempotency_key,
        method="POST",
        path=f"{_TENANTS_PATH}/{tenant_id}/deposits",
        request_hash=idempotency.hash_payload(payload.model_dump(mode="json")),
    )
    return tenant_service.create_deposit(
        db,
        context.realm,
        tenant_id,
        payload,
        idempotency_request=request,
    )


@router.post("/{tenant_id}/renew", response_model=TenantOut)
def renew_tenant(
    tenant_id: int,
    context: TenantWriter,
    db: DbSession,
    idempotency_key: IdempotencyKeyHeader = None,
) -> JSONResponse:
    request = idempotency.request_from_header(
        idempotency_key,
        method="POST",
        path=f"{_TENANTS_PATH}/{tenant_id}/renew",
        request_hash=idempotency.hash_payload({}),
    )
    outcome = tenant_service.renew_tenant(
        db,
        context.realm,
        tenant_id,
        idempotency_request=request,
    )
    return JSONResponse(
        status_code=outcome.status_code,
        content=outcome.body,
        headers={"Idempotent-Replayed": "true" if outcome.replayed else "false"},
    )


@router.post(
    "/{tenant_id}/terminate",
    response_model=TenantTerminationOut,
    status_code=status.HTTP_200_OK,
)
def terminate_tenant(
    tenant_id: Annotated[int, Path(ge=1)],
    payload: TenantTerminateIn,
    context: TenantWriter,
    db: DbSession,
    idempotency_key: IdempotencyKeyHeader = None,
) -> JSONResponse:
    request = idempotency.request_from_header(
        idempotency_key,
        method="POST",
        path=f"{_TENANTS_PATH}/{tenant_id}/terminate",
        request_hash=idempotency.hash_payload(payload.model_dump(mode="json")),
    )
    if request is None:
        raise BadRequestError(
            "La cabecera Idempotency-Key es obligatoria para terminar un contrato.",
            code="IDEMPOTENCY_KEY_REQUIRED",
        )
    outcome = tenant_service.terminate_tenant(
        db,
        context.realm,
        tenant_id,
        payload,
        idempotency_request=request,
    )
    return JSONResponse(
        status_code=outcome.status_code,
        content=outcome.body,
        headers={"Idempotent-Replayed": "true" if outcome.replayed else "false"},
    )
