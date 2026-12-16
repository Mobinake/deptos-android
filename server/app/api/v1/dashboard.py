from typing import Annotated

from fastapi import APIRouter, Depends, Query

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.dashboard import ContractNearRenewalOut
from app.services import dashboard as dashboard_service

router = APIRouter(prefix="/dashboard", tags=["dashboard"])

DashboardViewer = Annotated[AuthContext, Depends(require_permission(Permission.DASHBOARD_VIEW))]


@router.get("/contracts-near-renewal", response_model=list[ContractNearRenewalOut])
def contracts_near_renewal(
    context: DashboardViewer,
    db: DbSession,
    days: Annotated[int, Query(ge=0, le=365)] = 7,
) -> list[ContractNearRenewalOut]:
    return dashboard_service.contracts_near_renewal(db, context.realm, days=days)
