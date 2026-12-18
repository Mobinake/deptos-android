from typing import Annotated

from fastapi import APIRouter, Depends, Query

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.reminder import WhatsappRemindersOut
from app.services import reminders as reminder_service

router = APIRouter(prefix="/reminders", tags=["reminders"])

ReminderViewer = Annotated[AuthContext, Depends(require_permission(Permission.RENT_VIEW))]


@router.get("/whatsapp", response_model=WhatsappRemindersOut)
def whatsapp_reminders(
    context: ReminderViewer,
    db: DbSession,
    unpaid_days: Annotated[int, Query(ge=0, le=3650)] = 0,
    contract_days: Annotated[int, Query(ge=0, le=3650)] = 30,
    document_days: Annotated[int, Query(ge=0, le=3650)] = 30,
) -> WhatsappRemindersOut:
    return reminder_service.whatsapp_reminders(
        db,
        context.realm,
        unpaid_days=unpaid_days,
        contract_days=contract_days,
        document_days=document_days,
    )
