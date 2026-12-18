from typing import Annotated

from fastapi import APIRouter, Depends, Query, status

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.email import SmtpTestIn, SmtpTestOut
from app.schemas.realm import (
    MemberCreateIn,
    MemberOut,
    MemberPasswordIn,
    MemberPatchIn,
    RealmOut,
    RealmPatchIn,
)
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
def list_members(
    context: RealmViewer,
    db: DbSession,
    include_inactive: Annotated[bool, Query()] = False,
) -> list[MemberOut]:
    return realm_service.list_members(
        db,
        context.realm,
        include_inactive=include_inactive,
    )


@router.post("/members", response_model=MemberOut, status_code=status.HTTP_201_CREATED)
def create_member(payload: MemberCreateIn, context: MembersManager, db: DbSession) -> MemberOut:
    return realm_service.add_collaborator(db, context.realm, payload)


@router.patch("/members/{user_id}", response_model=MemberOut)
def patch_member(
    user_id: int,
    payload: MemberPatchIn,
    context: MembersManager,
    db: DbSession,
) -> MemberOut:
    return realm_service.update_member(db, context.realm, user_id, payload)


@router.post("/members/{user_id}/activate", response_model=MemberOut)
def activate_member(user_id: int, context: MembersManager, db: DbSession) -> MemberOut:
    return realm_service.activate_member(db, context.realm, user_id)


@router.post("/members/{user_id}/deactivate", response_model=MemberOut)
def deactivate_member(user_id: int, context: MembersManager, db: DbSession) -> MemberOut:
    return realm_service.deactivate_member(db, context.realm, user_id)


@router.post("/members/{user_id}/password", status_code=status.HTTP_204_NO_CONTENT)
def reset_member_password(
    user_id: int,
    payload: MemberPasswordIn,
    context: MembersManager,
    db: DbSession,
) -> None:
    realm_service.reset_member_password(db, context.realm, user_id, payload)


@router.delete("/members/{user_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_member(user_id: int, context: MembersManager, db: DbSession) -> None:
    realm_service.remove_collaborator(db, context.realm, user_id)
