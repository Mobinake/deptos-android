from typing import Annotated

from fastapi import APIRouter, Depends, Path

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.dashboard import AccountingOut
from app.services import accounting as accounting_service

router = APIRouter(prefix="/accounting", tags=["accounting"])

AccountingViewer = Annotated[AuthContext, Depends(require_permission(Permission.ACCOUNTING_VIEW))]


@router.get("/{year}", response_model=AccountingOut)
def accounting_year(
    context: AccountingViewer,
    db: DbSession,
    year: Annotated[int, Path(ge=2000, le=2100)],
) -> AccountingOut:
    return accounting_service.accounting_year(db, context.realm, year)
