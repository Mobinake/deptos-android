from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from math import ceil
from typing import Any

from jwt import InvalidTokenError as JwtTokenError
from sqlalchemy import delete, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.errors import (
    BadRequestError,
    ConflictError,
    InvalidCredentialsError,
    InvalidRefreshTokenError,
    LoginLockedError,
    SignupClosedError,
)
from app.core.rbac import permissions_for_role
from app.core.security import (
    create_access_token,
    create_refresh_token,
    decode_token,
    hash_password,
    verify_password,
)
from app.models.login_attempt import LoginAttempt
from app.models.realm import Realm
from app.models.refresh_token import RefreshToken
from app.models.user import RealmRole, User
from app.schemas.auth import SignupIn, UserProfileOut

DEFAULT_REALM_NAME = "Mi Organización"


@dataclass(frozen=True)
class TokenPair:
    access_token: str
    refresh_token: str
    expires_in: int


@dataclass(frozen=True)
class AuthSession:
    user: User
    realm: Realm
    role: RealmRole
    tokens: TokenPair


def _as_utc(value: datetime) -> datetime:
    return value if value.tzinfo is not None else value.replace(tzinfo=UTC)


def normalize_email(value: str) -> str:
    return (value or "").strip().lower()


def signup_open(db: Session) -> bool:
    return db.scalar(select(User.id).limit(1)) is None


def find_membership(db: Session, user: User) -> tuple[Realm, RealmRole] | None:
    owner_realm = db.scalar(select(Realm).where(Realm.owner_id == user.id))
    if owner_realm is not None:
        return owner_realm, RealmRole.OWNER
    collaborator_realm = db.scalar(select(Realm).where(Realm.collaborator_id == user.id))
    if collaborator_realm is not None:
        return collaborator_realm, RealmRole.COLLABORATOR
    return None


def build_profile(user: User, realm: Realm, role: RealmRole) -> UserProfileOut:
    return UserProfileOut(
        id=user.id,
        email=user.email,
        firstname=user.firstname,
        lastname=user.lastname,
        realm_id=realm.id,
        role=role.value,
        permissions=permissions_for_role(role),
    )


def revoke_user_sessions(db: Session, user: User) -> None:
    user.token_version += 1
    db.execute(
        update(RefreshToken)
        .where(RefreshToken.user_id == user.id, RefreshToken.revoked_at.is_(None))
        .values(revoked_at=datetime.now(UTC))
    )


def issue_session(db: Session, user: User, realm: Realm, role: RealmRole) -> AuthSession:
    settings = get_settings()
    access_token = create_access_token(user.id, role.value, user.token_version)
    refresh_token = create_refresh_token(user.id, role.value, user.token_version)
    db.add(
        RefreshToken(user_id=user.id, jti=refresh_token.jti, expires_at=refresh_token.expires_at)
    )
    db.commit()
    tokens = TokenPair(
        access_token=access_token,
        refresh_token=refresh_token.token,
        expires_in=settings.access_token_expire_minutes * 60,
    )
    return AuthSession(user=user, realm=realm, role=role, tokens=tokens)


def signup(db: Session, payload: SignupIn) -> AuthSession:
    settings = get_settings()
    if not signup_open(db):
        raise SignupClosedError("El registro público está cerrado: ya existe un dueño.")

    user = User(
        email=normalize_email(payload.email),
        firstname=payload.firstname,
        lastname=payload.lastname,
        hashed_password=hash_password(payload.password),
        is_active=True,
    )
    db.add(user)
    try:
        db.flush()
        realm = Realm(
            name=payload.name or DEFAULT_REALM_NAME,
            owner_id=user.id,
            currency=settings.currency,
            currency_symbol=settings.currency_symbol,
            locale=settings.locale,
            timezone=settings.timezone,
        )
        db.add(realm)
        db.flush()
        user.realm_id = realm.id
        db.commit()
    except IntegrityError as exc:
        db.rollback()
        raise ConflictError("Ya existe una cuenta con ese email.", code="EMAIL_IN_USE") from exc
    return issue_session(db, user, realm, RealmRole.OWNER)


def _lockout_retry_after(db: Session, email: str, ip_address: str) -> int:
    settings = get_settings()
    window = timedelta(minutes=settings.login_lockout_window_minutes)
    cutoff = datetime.now(UTC) - window
    failures = db.scalars(
        select(LoginAttempt)
        .where(
            LoginAttempt.email == email,
            LoginAttempt.ip_address == ip_address,
            LoginAttempt.created_at >= cutoff,
        )
        .order_by(LoginAttempt.created_at.desc(), LoginAttempt.id.desc())
        .limit(settings.login_max_failures)
    ).all()
    if len(failures) < settings.login_max_failures:
        return 0
    oldest = _as_utc(failures[-1].created_at)
    remaining = (oldest + window - datetime.now(UTC)).total_seconds()
    return max(1, ceil(remaining))


def _register_failure(db: Session, email: str, ip_address: str) -> None:
    db.add(LoginAttempt(email=email, ip_address=ip_address))
    db.commit()


def _clear_failures(db: Session, email: str, ip_address: str) -> None:
    db.execute(
        delete(LoginAttempt).where(
            LoginAttempt.email == email,
            LoginAttempt.ip_address == ip_address,
        )
    )
    db.commit()


def login(db: Session, *, email: str, password: str, ip_address: str) -> AuthSession:
    normalized = normalize_email(email)
    retry_after = _lockout_retry_after(db, normalized, ip_address)
    if retry_after > 0:
        raise LoginLockedError(
            "Demasiados intentos fallidos. Esperá antes de reintentar.",
            details={"retry_after": retry_after},
            headers={"Retry-After": str(retry_after)},
        )

    user = db.scalar(select(User).where(User.email == normalized))
    membership = find_membership(db, user) if user is not None else None
    if (
        user is None
        or not user.is_active
        or membership is None
        or not verify_password(password, user.hashed_password)
    ):
        _register_failure(db, normalized, ip_address)
        raise InvalidCredentialsError("Email o contraseña incorrectos.")

    realm, role = membership
    _clear_failures(db, normalized, ip_address)
    return issue_session(db, user, realm, role)


def _decode_refresh_token(token: str) -> dict[str, Any]:
    try:
        return decode_token(token, expected_type="refresh")
    except JwtTokenError as exc:
        raise InvalidRefreshTokenError("Refresh token inválido o expirado.") from exc


def _refresh_owner(db: Session, payload: dict[str, Any]) -> User:
    try:
        user_id = int(str(payload.get("sub")))
    except (TypeError, ValueError) as exc:
        raise InvalidRefreshTokenError("Refresh token inválido.") from exc
    user = db.get(User, user_id)
    if user is None or not user.is_active or not payload.get("jti"):
        raise InvalidRefreshTokenError("Refresh token inválido o revocado.")
    if int(payload.get("tv", -1)) != user.token_version:
        raise InvalidRefreshTokenError("Refresh token inválido o revocado.")
    return user


def refresh(db: Session, refresh_token: str) -> AuthSession:
    payload = _decode_refresh_token(refresh_token)
    user = _refresh_owner(db, payload)
    stored = db.scalar(select(RefreshToken).where(RefreshToken.jti == str(payload["jti"])))
    now = datetime.now(UTC)
    if (
        stored is None
        or stored.user_id != user.id
        or stored.revoked_at is not None
        or _as_utc(stored.expires_at) <= now
    ):
        raise InvalidRefreshTokenError("Refresh token inválido o revocado.")

    membership = find_membership(db, user)
    if membership is None:
        raise InvalidRefreshTokenError("Refresh token inválido o revocado.")

    stored.revoked_at = now
    realm, role = membership
    return issue_session(db, user, realm, role)


def logout(db: Session, user: User, refresh_token: str) -> None:
    now = datetime.now(UTC)
    try:
        payload = decode_token(refresh_token, expected_type="refresh")
    except JwtTokenError:
        payload = None
    if payload is not None and str(payload.get("sub")) == str(user.id) and payload.get("jti"):
        db.execute(
            update(RefreshToken)
            .where(
                RefreshToken.user_id == user.id,
                RefreshToken.jti == str(payload["jti"]),
                RefreshToken.revoked_at.is_(None),
            )
            .values(revoked_at=now)
        )
    user.token_version += 1
    db.commit()


def change_password(db: Session, user: User, *, current_password: str, new_password: str) -> None:
    if not verify_password(current_password, user.hashed_password):
        raise BadRequestError("La contraseña actual es incorrecta.", code="INVALID_CREDENTIALS")
    user.hashed_password = hash_password(new_password)
    user.must_change_password = False
    revoke_user_sessions(db, user)
    db.commit()
