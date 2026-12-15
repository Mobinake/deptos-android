from typing import Annotated

from fastapi import APIRouter, Depends

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.todo import TodoListOut
from app.services import todos as todo_service

router = APIRouter(prefix="/todos", tags=["todos"])

TodoViewer = Annotated[AuthContext, Depends(require_permission(Permission.REALM_VIEW))]


@router.get("", response_model=TodoListOut)
def get_todos(context: TodoViewer, db: DbSession) -> TodoListOut:
    return todo_service.build_todos(db, context.realm)
