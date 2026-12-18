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


_STATIC_VALIDATION_MESSAGES: dict[str, str] = {
    "missing": "Campo obligatorio.",
    "extra_forbidden": "Campo no permitido.",
    "int_parsing": "Debe ser un número entero válido.",
    "int_type": "Debe ser un número entero válido.",
    "decimal_parsing": "Debe ser un número decimal válido.",
    "decimal_type": "Debe ser un número decimal válido.",
    "bool_parsing": "Debe ser un booleano válido (true o false).",
    "bool_type": "Debe ser un booleano válido (true o false).",
    "string_type": "Debe ser una cadena de texto.",
    "list_type": "Debe ser una lista.",
    "dict_type": "Debe ser un objeto JSON.",
    "date_parsing": "Debe ser una fecha válida (YYYY-MM-DD).",
    "date_from_datetime_parsing": "Debe ser una fecha válida (YYYY-MM-DD).",
    "date_type": "Debe ser una fecha válida (YYYY-MM-DD).",
    "datetime_parsing": "Debe ser una fecha y hora válida (ISO-8601).",
    "datetime_from_date_parsing": "Debe ser una fecha y hora válida (ISO-8601).",
    "datetime_type": "Debe ser una fecha y hora válida (ISO-8601).",
    "json_invalid": "JSON malformado.",
}

_CTX_VALIDATION_TEMPLATES: dict[str, tuple[str, str]] = {
    "greater_than": ("Debe ser mayor que {gt}.", "gt"),
    "greater_than_equal": ("Debe ser mayor o igual que {ge}.", "ge"),
    "less_than": ("Debe ser menor que {lt}.", "lt"),
    "less_than_equal": ("Debe ser menor o igual que {le}.", "le"),
    "string_too_short": ("Debe tener al menos {min_length} carácter(es).", "min_length"),
    "string_too_long": ("Debe tener como máximo {max_length} caracteres.", "max_length"),
    "too_short": ("Debe contener al menos {min_length} elemento(s).", "min_length"),
    "too_long": ("Debe contener como máximo {max_length} elemento(s).", "max_length"),
}


def translate_validation_error(error: Mapping[str, Any]) -> str:
    """Translate standard Pydantic v2 validation errors to Spanish."""
    err_type = str(error.get("type", ""))
    raw_msg = str(error.get("msg", "Valor inválido."))
    if err_type in _STATIC_VALIDATION_MESSAGES:
        return _STATIC_VALIDATION_MESSAGES[err_type]

    ctx = error.get("ctx") or {}
    if err_type in _CTX_VALIDATION_TEMPLATES:
        template, key = _CTX_VALIDATION_TEMPLATES[err_type]
        if key in ctx:
            return template.format(**{key: ctx[key]})

    if err_type in {"enum", "literal_error"} and "expected" in ctx:
        expected = str(ctx["expected"]).replace(" or ", " o ")
        return f"Valor inválido; debe ser {expected}."

    if err_type == "value_error" and raw_msg.startswith("Value error, "):
        return raw_msg.removeprefix("Value error, ")

    return raw_msg
