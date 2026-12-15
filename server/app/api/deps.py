from collections.abc import Callable
from dataclasses import dataclass
from typing import Annotated, Any

from fastapi import Depends, Header
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from jwt import InvalidTokenError as JwtTokenError
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.core.errors import InvalidTokenError, PermissionDeniedError, UnauthorizedError
from app.core.rbac import Permission, role_has_permission
from app.core.security import decode_token
from app.models.realm import Realm
from app.models.user import RealmRole, User
from app.services.auth import find_membership

DbSession = Annotated[Session, Depends(get_db)]
IdempotencyKeyHeader = Annotated[str | None, Header(alias="Idempotency-Key", max_length=255)]
bearer_scheme = HTTPBearer(auto_error=False)


@dataclass(frozen=True)
class AuthContext:
    user: User
    realm: Realm
    role: RealmRole


def get_auth_context(
    credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(bearer_scheme)],
    db: DbSession,
) -> AuthContext:
    if credentials is None or credentials.scheme.lower() != "bearer" or not credentials.credentials:
        raise UnauthorizedError("Token de acceso requerido.")

    try:
        payload = decode_token(credentials.credentials, expected_type="access")
    except JwtTokenError as exc:
        raise InvalidTokenError("Token de acceso inválido o expirado.") from exc

    try:
        user_id = int(str(payload.get("sub")))
    except (TypeError, ValueError) as exc:
        raise InvalidTokenError("Token de acceso inválido.") from exc

    user = db.get(User, user_id)
    if user is None or not user.is_active:
        raise InvalidTokenError("Token de acceso inválido.")
    if int(payload.get("tv", -1)) != user.token_version:
        raise InvalidTokenError("Token de acceso revocado.")

    membership = find_membership(db, user)
    if membership is None:
        raise InvalidTokenError("Token de acceso inválido.")
    realm, role = membership
    return AuthContext(user=user, realm=realm, role=role)


CurrentAuth = Annotated[AuthContext, Depends(get_auth_context)]


def require_permission(permission: Permission) -> Callable[..., Any]:
    def dependency(context: CurrentAuth) -> AuthContext:
        if not role_has_permission(context.role, permission.value):
            raise PermissionDeniedError(
                f"El rol {context.role.value} no tiene el permiso {permission.value}.",
                details={"permission": permission.value, "role": context.role.value},
            )
        return context

    return dependency
