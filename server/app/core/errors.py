from collections.abc import Mapping
from typing import Any

from fastapi import status


class DomainError(Exception):
    status_code: int = status.HTTP_409_CONFLICT
    code: str = "DOMAIN_ERROR"

    def __init__(
        self,
        detail: str,
        code: str | None = None,
        *,
        details: Mapping[str, Any] | None = None,
        headers: Mapping[str, str] | None = None,
    ) -> None:
        super().__init__(detail)
        self.detail = detail
        if code is not None:
            self.code = code
        self.details: dict[str, Any] = dict(details) if details else {}
        self.headers: dict[str, str] | None = dict(headers) if headers else None


class BadRequestError(DomainError):
    status_code = status.HTTP_400_BAD_REQUEST
    code = "BAD_REQUEST"


class UnauthorizedError(DomainError):
    status_code = status.HTTP_401_UNAUTHORIZED
    code = "UNAUTHORIZED"


class InvalidTokenError(DomainError):
    status_code = status.HTTP_401_UNAUTHORIZED
    code = "INVALID_TOKEN"


class InvalidCredentialsError(DomainError):
    status_code = status.HTTP_401_UNAUTHORIZED
    code = "INVALID_CREDENTIALS"


class InvalidRefreshTokenError(DomainError):
    status_code = status.HTTP_401_UNAUTHORIZED
    code = "INVALID_REFRESH_TOKEN"


class ForbiddenError(DomainError):
    status_code = status.HTTP_403_FORBIDDEN
    code = "FORBIDDEN"


class SignupClosedError(DomainError):
    status_code = status.HTTP_403_FORBIDDEN
    code = "SIGNUP_CLOSED"


class PermissionDeniedError(DomainError):
    status_code = status.HTTP_403_FORBIDDEN
    code = "PERMISSION_DENIED"


class NotFoundError(DomainError):
    status_code = status.HTTP_404_NOT_FOUND
    code = "NOT_FOUND"


class ConflictError(DomainError):
    status_code = status.HTTP_409_CONFLICT
    code = "CONFLICT"


class UnprocessableEntityError(DomainError):
    status_code = status.HTTP_422_UNPROCESSABLE_CONTENT
    code = "UNPROCESSABLE_ENTITY"


class LoginLockedError(DomainError):
    status_code = status.HTTP_429_TOO_MANY_REQUESTS
    code = "LOGIN_LOCKED"
