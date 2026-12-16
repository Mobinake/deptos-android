from typing import Annotated

from fastapi import APIRouter, Depends, Path, Query, status
from fastapi.responses import JSONResponse

from app.api.deps import AuthContext, DbSession, IdempotencyKeyHeader, require_permission
from app.core.errors import BadRequestError
from app.core.rbac import Permission
from app.models.rent import RentStatus
from app.schemas.rent import (
    MonthlyRentsOut,
    RentAdjustmentsIn,
    RentDetailOut,
    RentPaymentsCreateIn,
    TenantRentsOut,
)
from app.services import idempotency
from app.services import rents as rent_service

router = APIRouter(prefix="/rents", tags=["rents"])

_RENTS_PATH = "/api/v1/rents"

RentViewer = Annotated[AuthContext, Depends(require_permission(Permission.RENT_VIEW))]
RentWriter = Annotated[AuthContext, Depends(require_permission(Permission.RENT_WRITE))]


@router.get("/tenant/{tenant_id}", response_model=TenantRentsOut)
def list_tenant_rents(
    tenant_id: Annotated[int, Path(ge=1)],
    context: RentViewer,
    db: DbSession,
) -> TenantRentsOut:
    return rent_service.list_tenant_rents(db, context.realm, tenant_id)


@router.get("/tenant/{tenant_id}/{term}", response_model=RentDetailOut)
def get_rent_detail(
    tenant_id: Annotated[int, Path(ge=1)],
    term: Annotated[int, Path(ge=1970010100, le=2100123123)],
    context: RentViewer,
    db: DbSession,
) -> RentDetailOut:
    return rent_service.get_rent_detail(db, context.realm, tenant_id, term)


@router.post(
    "/tenant/{tenant_id}/{term}/payments",
    response_model=RentDetailOut,
    status_code=status.HTTP_201_CREATED,
)
def create_rent_payments(
    tenant_id: Annotated[int, Path(ge=1)],
    term: Annotated[int, Path(ge=1970010100, le=2100123123)],
    payload: RentPaymentsCreateIn,
    context: RentWriter,
    db: DbSession,
    idempotency_key: IdempotencyKeyHeader = None,
) -> JSONResponse:
    request = idempotency.request_from_header(
        idempotency_key,
        method="POST",
        path=f"{_RENTS_PATH}/tenant/{tenant_id}/{term}/payments",
        request_hash=idempotency.hash_payload(payload.model_dump(mode="json")),
    )
    if request is None:
        raise BadRequestError(
            "La cabecera Idempotency-Key es obligatoria para registrar pagos.",
            code="IDEMPOTENCY_KEY_REQUIRED",
        )
    outcome = rent_service.record_payments(
        db,
        context.realm,
        tenant_id,
        term,
        payload,
        idempotency_request=request,
    )
    return JSONResponse(
        status_code=outcome.status_code,
        content=outcome.body,
        headers={"Idempotent-Replayed": "true" if outcome.replayed else "false"},
    )


@router.patch(
    "/tenant/{tenant_id}/{term}/adjustments",
    response_model=RentDetailOut,
    status_code=status.HTTP_200_OK,
)
def adjust_rent(
    tenant_id: Annotated[int, Path(ge=1)],
    term: Annotated[int, Path(ge=1970010100, le=2100123123)],
    payload: RentAdjustmentsIn,
    context: RentWriter,
    db: DbSession,
    idempotency_key: IdempotencyKeyHeader = None,
) -> JSONResponse:
    request = idempotency.request_from_header(
        idempotency_key,
        method="PATCH",
        path=f"{_RENTS_PATH}/tenant/{tenant_id}/{term}/adjustments",
        request_hash=idempotency.hash_payload(payload.model_dump(mode="json")),
    )
    if request is None:
        raise BadRequestError(
            "La cabecera Idempotency-Key es obligatoria para ajustar períodos.",
            code="IDEMPOTENCY_KEY_REQUIRED",
        )
    outcome = rent_service.adjust_rent_period(
        db,
        context.realm,
        tenant_id,
        term,
        payload,
        idempotency_request=request,
    )
    return JSONResponse(
        status_code=outcome.status_code,
        content=outcome.body,
        headers={"Idempotent-Replayed": "true" if outcome.replayed else "false"},
    )


@router.get("/{year}/{month}", response_model=MonthlyRentsOut)
def list_monthly_rents(
    year: Annotated[int, Path(ge=1970, le=2100)],
    month: Annotated[int, Path(ge=1, le=12)],
    context: RentViewer,
    db: DbSession,
    rent_status: Annotated[RentStatus | None, Query(alias="status")] = None,
) -> MonthlyRentsOut:
    return rent_service.list_monthly_rents(
        db,
        context.realm,
        year=year,
        month=month,
        status=rent_status,
    )
