from datetime import datetime
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Query, status
from fastapi.responses import JSONResponse

from app.api.deps import AuthContext, DbSession, IdempotencyKeyHeader, require_permission
from app.core.rbac import Permission
from app.models.property import PropertyKind
from app.schemas.common import Page
from app.schemas.property import (
    PropertyCreateIn,
    PropertyDetailOut,
    PropertyOut,
    PropertyPatchIn,
)
from app.schemas.safety import DeleteCheckOut
from app.services import idempotency
from app.services import properties as property_service

router = APIRouter(prefix="/properties", tags=["properties"])

_PROPERTIES_PATH = "/api/v1/properties"

PropertyViewer = Annotated[AuthContext, Depends(require_permission(Permission.PROPERTY_VIEW))]
PropertyWriter = Annotated[AuthContext, Depends(require_permission(Permission.PROPERTY_WRITE))]


@router.get("", response_model=Page[PropertyOut])
def list_properties(
    context: PropertyViewer,
    db: DbSession,
    limit: Annotated[int, Query(ge=1, le=200)] = 50,
    offset: Annotated[int, Query(ge=0)] = 0,
    q: Annotated[str | None, Query(max_length=180)] = None,
    kind: Annotated[PropertyKind | None, Query()] = None,
    property_status: Annotated[Literal["occupied", "vacant"] | None, Query(alias="status")] = None,
    parent_id: Annotated[int | None, Query(ge=1)] = None,
    floor: Annotated[str | None, Query(max_length=40)] = None,
    updated_since: Annotated[datetime | None, Query()] = None,
) -> Page[PropertyOut]:
    return property_service.list_properties(
        db,
        context.realm,
        limit=limit,
        offset=offset,
        q=q,
        kind=kind,
        status=property_status,
        parent_id=parent_id,
        floor=floor,
        updated_since=updated_since,
    )


@router.post("", response_model=PropertyOut, status_code=status.HTTP_201_CREATED)
def create_property(
    payload: PropertyCreateIn,
    context: PropertyWriter,
    db: DbSession,
    idempotency_key: IdempotencyKeyHeader = None,
) -> JSONResponse:
    request = idempotency.request_from_header(
        idempotency_key,
        method="POST",
        path=_PROPERTIES_PATH,
        request_hash=idempotency.hash_payload(payload.model_dump(mode="json")),
    )
    outcome = property_service.create_property(
        db,
        context.realm,
        payload,
        idempotency_request=request,
    )
    return JSONResponse(status_code=outcome.status_code, content=outcome.body)


@router.get("/{property_id}", response_model=PropertyDetailOut)
def get_property(
    property_id: int,
    context: PropertyViewer,
    db: DbSession,
) -> PropertyDetailOut:
    property_ = property_service.get_property(db, context.realm, property_id)
    current_tenant = property_service.get_current_tenant(db, context.realm, property_.id)
    return property_service.to_property_detail_out(
        property_,
        status="occupied" if current_tenant is not None else "vacant",
        current_tenant=current_tenant,
    )


@router.get("/{property_id}/delete-check", response_model=DeleteCheckOut)
def property_delete_check(
    property_id: int,
    context: PropertyViewer,
    db: DbSession,
) -> DeleteCheckOut:
    return property_service.delete_check(db, context.realm, property_id)


@router.patch("/{property_id}", response_model=PropertyOut)
def patch_property(
    property_id: int,
    payload: PropertyPatchIn,
    context: PropertyWriter,
    db: DbSession,
) -> PropertyOut:
    return property_service.update_property(db, context.realm, property_id, payload)


@router.delete("/{property_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_property(property_id: int, context: PropertyWriter, db: DbSession) -> None:
    property_service.delete_property(db, context.realm, property_id)
