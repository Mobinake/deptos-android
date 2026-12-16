from typing import Annotated

from fastapi import APIRouter, Depends, Query

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.search import SearchOut
from app.services import search as search_service

router = APIRouter(tags=["search"])

SearchViewer = Annotated[AuthContext, Depends(require_permission(Permission.REALM_VIEW))]


@router.get("/search", response_model=SearchOut)
def search(
    context: SearchViewer,
    db: DbSession,
    q: Annotated[str, Query(max_length=180)] = "",
    limit: Annotated[int, Query(ge=1, le=50)] = 10,
) -> SearchOut:
    return search_service.search(db, context.realm, q=q, limit=limit)
