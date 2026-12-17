from datetime import UTC, datetime
from typing import Annotated

from fastapi import APIRouter, Depends, Path, Query

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.dashboard import (
    ContractNearRenewalOut,
    DashboardActivityOut,
    DashboardSummaryOut,
)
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


@router.get("/summary", response_model=DashboardSummaryOut)
def summary(
    context: DashboardViewer,
    db: DbSession,
    year: Annotated[int | None, Query(ge=2000, le=2100)] = None,
    month: Annotated[int | None, Query(ge=1, le=12)] = None,
    days: Annotated[int, Query(ge=0, le=365)] = 7,
) -> DashboardSummaryOut:
    now = datetime.now(UTC)
    return dashboard_service.summary(
        db,
        context.realm,
        year=year if year is not None else now.year,
        month=month if month is not None else now.month,
        days=days,
    )


@router.get("/activity/{year}", response_model=DashboardActivityOut)
def activity(
    context: DashboardViewer,
    db: DbSession,
    year: Annotated[int, Path(ge=2000, le=2100)],
) -> DashboardActivityOut:
    return dashboard_service.activity(db, context.realm, year=year)
