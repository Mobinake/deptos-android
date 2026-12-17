from typing import Annotated

from fastapi import APIRouter, Depends, Query

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.common import Page
from app.schemas.email import EmailLogOut, EmailSendIn
from app.services import emails as email_service

router = APIRouter(prefix="/emails", tags=["emails"])

EmailViewer = Annotated[AuthContext, Depends(require_permission(Permission.DOCUMENT_VIEW))]
EmailSender = Annotated[AuthContext, Depends(require_permission(Permission.DOCUMENT_WRITE))]


@router.get("", response_model=Page[EmailLogOut])
def list_emails(
    context: EmailViewer,
    db: DbSession,
    limit: Annotated[int, Query(ge=1, le=200)] = 50,
    offset: Annotated[int, Query(ge=0)] = 0,
    tenant_id: Annotated[int | None, Query(ge=1)] = None,
) -> Page[EmailLogOut]:
    return email_service.list_emails(
        db,
        context.realm,
        limit=limit,
        offset=offset,
        tenant_id=tenant_id,
    )


@router.post("/send", response_model=EmailLogOut)
def send_email(
    payload: EmailSendIn,
    context: EmailSender,
    db: DbSession,
) -> EmailLogOut:
    return email_service.send_email(db, context.realm, payload)
