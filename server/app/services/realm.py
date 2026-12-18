from datetime import UTC, datetime
from typing import Any

from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.core.crypto import encrypt_secret
from app.core.errors import ConflictError, NotFoundError
from app.core.security import hash_password
from app.models.realm import Realm
from app.models.refresh_token import RefreshToken
from app.models.user import RealmRole, User
from app.schemas.realm import (
    MemberCreateIn,
    MemberOut,
    MemberPasswordIn,
    MemberPatchIn,
    RealmOut,
    RealmPatchIn,
    SmtpConfigOut,
)
from app.services.auth import normalize_email
from app.services.querying import lock_realm

_NESTED_FIELDS = ("company_info", "addresses", "contacts", "bank_info")


def _smtp_out(raw: dict[str, Any] | None) -> SmtpConfigOut | None:
    if not raw:
        return None
    payload = {
        key: value
        for key, value in raw.items()
        if key not in {"password", "password_encrypted"}
    }
    configured = bool(raw.get("password_encrypted") or raw.get("password"))
    return SmtpConfigOut(**payload, password_configured=configured)


def to_realm_out(realm: Realm) -> RealmOut:
    return RealmOut(
        id=realm.id,
        name=realm.name,
        is_company=realm.is_company,
        owner_id=realm.owner_id,
        collaborator_id=realm.collaborator_id,
        currency=realm.currency,
        currency_symbol=realm.currency_symbol,
        locale=realm.locale,
        timezone=realm.timezone,
        company_info=realm.company_info,
        addresses=realm.addresses,
        contacts=realm.contacts,
        bank_info=realm.bank_info,
        smtp_config=_smtp_out(realm.smtp_config),
        logo_url=realm.logo_url,
        document_footer=realm.document_footer,
        created_at=realm.created_at,
        updated_at=realm.updated_at,
    )


def _migrate_legacy_password(raw: dict[str, Any] | None) -> dict[str, Any] | None:
    if not raw or "password" not in raw:
        return raw
    migrated = dict(raw)
    legacy = migrated.pop("password")
    if legacy and not migrated.get("password_encrypted"):
        migrated["password_encrypted"] = encrypt_secret(str(legacy))
    return migrated


def _smtp_merge(current: dict[str, Any] | None, incoming: dict[str, Any]) -> dict[str, Any] | None:
    merged: dict[str, Any] = dict(_migrate_legacy_password(current) or {})
    payload = dict(incoming)
    password = payload.pop("password", None)
    merged.update(payload)
    if password:
        merged["password_encrypted"] = encrypt_secret(password)
    return merged or None


def update_realm(db: Session, realm: Realm, payload: RealmPatchIn) -> RealmOut:
    data: dict[str, Any] = payload.model_dump(exclude_unset=True)
    for field in _NESTED_FIELDS:
        nested = getattr(payload, field)
        if nested is not None:
            data[field] = nested.model_dump(exclude_none=True)
    if payload.smtp_config is not None:
        data["smtp_config"] = _smtp_merge(
            realm.smtp_config,
            payload.smtp_config.model_dump(exclude_none=True),
        )
    else:
        migrated = _migrate_legacy_password(realm.smtp_config)
        if migrated is not realm.smtp_config:
            data["smtp_config"] = migrated
    for key, value in data.items():
        setattr(realm, key, value)
    db.commit()
    db.refresh(realm)
    return to_realm_out(realm)


def _member_out(user: User, role: RealmRole) -> MemberOut:
    return MemberOut(
        id=user.id,
        email=user.email,
        firstname=user.firstname,
        lastname=user.lastname,
        role=role.value,
        is_active=user.is_active,
    )


def list_members(db: Session, realm: Realm, *, include_inactive: bool = False) -> list[MemberOut]:
    owner = db.get(User, realm.owner_id)
    members: list[MemberOut] = []
    if owner is not None:
        members.append(_member_out(owner, RealmRole.OWNER))
    if realm.collaborator_id is not None:
        collaborator = db.get(User, realm.collaborator_id)
        if collaborator is not None and (include_inactive or collaborator.is_active):
            members.append(_member_out(collaborator, RealmRole.COLLABORATOR))
    return members


def _lock_realm_fresh(db: Session, realm: Realm) -> None:
    lock_realm(db, realm.id)
    db.refresh(realm)


def _load_user_fresh(db: Session, user_id: int) -> User | None:
    return db.scalar(
        select(User)
        .where(User.id == user_id)
        .execution_options(populate_existing=True)
    )


def _get_collaborator(db: Session, realm: Realm, user_id: int) -> User:
    if realm.collaborator_id is None or realm.collaborator_id != user_id:
        raise NotFoundError("Colaborador no encontrado en la organización.")
    user = _load_user_fresh(db, user_id)
    if user is None:
        raise NotFoundError("Colaborador no encontrado en la organización.")
    return user


def update_member(
    db: Session,
    realm: Realm,
    user_id: int,
    payload: MemberPatchIn,
) -> MemberOut:
    _lock_realm_fresh(db, realm)
    user = _get_collaborator(db, realm, user_id)
    data = payload.model_dump(exclude_unset=True)
    if "email" in data:
        email = normalize_email(data["email"])
        existing = db.scalar(select(User).where(User.email == email))
        if existing is not None and existing.id != user.id:
            raise ConflictError(
                "El email pertenece a otro usuario.",
                code="EMAIL_IN_USE",
            )
        data["email"] = email
    for field, value in data.items():
        setattr(user, field, value)
    db.commit()
    db.refresh(user)
    return _member_out(user, RealmRole.COLLABORATOR)


def deactivate_member(db: Session, realm: Realm, user_id: int) -> MemberOut:
    _lock_realm_fresh(db, realm)
    user = _get_collaborator(db, realm, user_id)
    if user.is_active:
        user.is_active = False
        _revoke_user_tokens(db, user)
        db.commit()
        db.refresh(user)
    return _member_out(user, RealmRole.COLLABORATOR)


def activate_member(db: Session, realm: Realm, user_id: int) -> MemberOut:
    _lock_realm_fresh(db, realm)
    user = _get_collaborator(db, realm, user_id)
    if not user.is_active:
        user.is_active = True
        db.commit()
        db.refresh(user)
    return _member_out(user, RealmRole.COLLABORATOR)


def reset_member_password(
    db: Session,
    realm: Realm,
    user_id: int,
    payload: MemberPasswordIn,
) -> None:
    _lock_realm_fresh(db, realm)
    user = _get_collaborator(db, realm, user_id)
    user.hashed_password = hash_password(payload.password)
    user.must_change_password = False
    _revoke_user_tokens(db, user)
    db.commit()


def _revoke_user_tokens(db: Session, user: User) -> None:
    user.token_version += 1
    db.execute(
        update(RefreshToken)
        .where(RefreshToken.user_id == user.id, RefreshToken.revoked_at.is_(None))
        .values(revoked_at=datetime.now(UTC))
    )


def add_collaborator(db: Session, realm: Realm, payload: MemberCreateIn) -> MemberOut:
    _lock_realm_fresh(db, realm)
    current = (
        _load_user_fresh(db, realm.collaborator_id)
        if realm.collaborator_id is not None
        else None
    )
    if current is not None and current.is_active:
        raise ConflictError(
            "La organización ya tiene un colaborador activo.",
            code="COLLABORATOR_ALREADY_EXISTS",
        )

    email = normalize_email(payload.email)
    user = db.scalar(select(User).where(User.email == email))
    if user is not None:
        if user.id == realm.owner_id or user.realm_id != realm.id:
            raise ConflictError(
                "El email pertenece a un usuario de otra organización.",
                code="EMAIL_IN_USE",
            )
        user.firstname = payload.firstname
        user.lastname = payload.lastname
        user.hashed_password = hash_password(payload.password)
        user.must_change_password = False
        user.is_active = True
        _revoke_user_tokens(db, user)
    else:
        user = User(
            email=email,
            firstname=payload.firstname,
            lastname=payload.lastname,
            hashed_password=hash_password(payload.password),
            is_active=True,
            realm_id=realm.id,
        )
        db.add(user)
        db.flush()

    realm.collaborator_id = user.id
    db.commit()
    db.refresh(realm)
    return _member_out(user, RealmRole.COLLABORATOR)


def remove_collaborator(db: Session, realm: Realm, user_id: int) -> None:
    _lock_realm_fresh(db, realm)
    user = _get_collaborator(db, realm, user_id)
    realm.collaborator_id = None
    user.is_active = False
    _revoke_user_tokens(db, user)
    db.commit()
