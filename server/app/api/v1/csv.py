from typing import Annotated

from fastapi import APIRouter, Depends, Path, Response

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.services import accounting as accounting_service

router = APIRouter(prefix="/csv", tags=["csv"])

AccountingViewer = Annotated[AuthContext, Depends(require_permission(Permission.ACCOUNTING_VIEW))]


@router.get("/{report}/{year}")
def export_csv(
    context: AccountingViewer,
    db: DbSession,
    report: str,
    year: Annotated[int, Path(ge=2000, le=2100)],
) -> Response:
    data = accounting_service.accounting_year(db, context.realm, year)
    content = accounting_service.render_csv(report, data)
    return Response(
        content=content,
        media_type="text/csv; charset=utf-8",
        headers={
            "Content-Disposition": f'attachment; filename="{report}-{year}.csv"',
        },
    )
