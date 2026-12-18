from datetime import datetime
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Query, status
from fastapi.responses import JSONResponse

from app.api.deps import AuthContext, DbSession, IdempotencyKeyHeader, require_permission
from app.core.rbac import Permission
from app.schemas.common import Page
from app.schemas.template import TemplateCreateIn, TemplateOut, TemplatePatchIn
from app.services import idempotency
from app.services import templates as template_service

router = APIRouter(prefix="/templates", tags=["templates"])

_TEMPLATES_PATH = "/api/v1/templates"

TemplateViewer = Annotated[AuthContext, Depends(require_permission(Permission.DOCUMENT_VIEW))]
TemplateWriter = Annotated[AuthContext, Depends(require_permission(Permission.DOCUMENT_WRITE))]


@router.get("", response_model=Page[TemplateOut])
def list_templates(
    context: TemplateViewer,
    db: DbSession,
    limit: Annotated[int, Query(ge=1, le=200)] = 50,
    offset: Annotated[int, Query(ge=0)] = 0,
    q: Annotated[str | None, Query(max_length=180)] = None,
    kind: Annotated[Literal["text", "file_descriptor"] | None, Query()] = None,
    updated_since: Annotated[datetime | None, Query()] = None,
) -> Page[TemplateOut]:
    return template_service.list_templates(
        db,
        context.realm,
        limit=limit,
        offset=offset,
        q=q,
        kind=kind,
        updated_since=updated_since,
    )


@router.post("", response_model=TemplateOut, status_code=status.HTTP_201_CREATED)
def create_template(
    payload: TemplateCreateIn,
    context: TemplateWriter,
    db: DbSession,
    idempotency_key: IdempotencyKeyHeader = None,
) -> JSONResponse:
    request = idempotency.request_from_header(
        idempotency_key,
        method="POST",
        path=_TEMPLATES_PATH,
        request_hash=idempotency.hash_payload(payload.model_dump(mode="json")),
    )
    outcome = template_service.create_template(
        db,
        context.realm,
        payload,
        idempotency_request=request,
    )
    return JSONResponse(status_code=outcome.status_code, content=outcome.body)


@router.get("/{template_id}", response_model=TemplateOut)
def get_template(
    template_id: int,
    context: TemplateViewer,
    db: DbSession,
) -> TemplateOut:
    template = template_service.get_template(db, context.realm, template_id)
    return template_service.to_template_out(template)


@router.patch("/{template_id}", response_model=TemplateOut)
def patch_template(
    template_id: int,
    payload: TemplatePatchIn,
    context: TemplateWriter,
    db: DbSession,
) -> TemplateOut:
    return template_service.update_template(db, context.realm, template_id, payload)


@router.delete("/{template_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_template(template_id: int, context: TemplateWriter, db: DbSession) -> None:
    template_service.delete_template(db, context.realm, template_id)
