from typing import Annotated

from fastapi import APIRouter, Depends, status

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.email import SmtpTestIn, SmtpTestOut
from app.schemas.realm import MemberCreateIn, MemberOut, RealmOut, RealmPatchIn
from app.services import emails as email_service
from app.services import realm as realm_service

router = APIRouter(prefix="/realm", tags=["realm"])

RealmViewer = Annotated[AuthContext, Depends(require_permission(Permission.REALM_VIEW))]
RealmManager = Annotated[AuthContext, Depends(require_permission(Permission.REALM_MANAGE))]
MembersManager = Annotated[
    AuthContext, Depends(require_permission(Permission.REALM_MANAGE_MEMBERS))
]


@router.get("", response_model=RealmOut)
def get_realm(context: RealmViewer) -> RealmOut:
    return realm_service.to_realm_out(context.realm)


@router.patch("", response_model=RealmOut)
def patch_realm(payload: RealmPatchIn, context: RealmManager, db: DbSession) -> RealmOut:
    return realm_service.update_realm(db, context.realm, payload)


@router.post("/test-smtp", response_model=SmtpTestOut)
def test_smtp(
    context: RealmManager,
    db: DbSession,
    payload: SmtpTestIn | None = None,
) -> SmtpTestOut:
    return email_service.send_test_email(db, context.realm, payload)


@router.get("/members", response_model=list[MemberOut])
def list_members(context: RealmViewer, db: DbSession) -> list[MemberOut]:
    return realm_service.list_members(db, context.realm)


@router.post("/members", response_model=MemberOut, status_code=status.HTTP_201_CREATED)
def create_member(payload: MemberCreateIn, context: MembersManager, db: DbSession) -> MemberOut:
    return realm_service.add_collaborator(db, context.realm, payload)


@router.delete("/members/{user_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_member(user_id: int, context: MembersManager, db: DbSession) -> None:
    realm_service.remove_collaborator(db, context.realm, user_id)
