from collections.abc import Mapping
from contextlib import asynccontextmanager
from typing import Annotated, Any

from fastapi import Depends, FastAPI, Request, status
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.api.v1.router import api_v1_router
from app.core.config import get_settings
from app.core.database import SessionLocal, check_db_health, get_db
from app.core.errors import DomainError, translate_validation_error
from app.core.security import hash_password
from app.models.realm import Realm
from app.models.user import User
from app.schemas.health import HealthOut

_HTTP_ERROR_CODES: dict[int, str] = {
    status.HTTP_400_BAD_REQUEST: "BAD_REQUEST",
    status.HTTP_401_UNAUTHORIZED: "UNAUTHORIZED",
    status.HTTP_403_FORBIDDEN: "FORBIDDEN",
    status.HTTP_404_NOT_FOUND: "NOT_FOUND",
    status.HTTP_405_METHOD_NOT_ALLOWED: "METHOD_NOT_ALLOWED",
    status.HTTP_409_CONFLICT: "CONFLICT",
    status.HTTP_429_TOO_MANY_REQUESTS: "TOO_MANY_REQUESTS",
}


def error_payload(
    code: str,
    message: str,
    details: Mapping[str, Any] | None = None,
) -> dict[str, Any]:
    return {"error": {"code": code, "message": message, "details": dict(details or {})}}


def _normalized_email(value: str | None) -> str | None:
    clean = (value or "").strip().lower()
    return clean or None


def _bootstrap_admin_if_configured() -> None:
    settings = get_settings()
    email = _normalized_email(settings.deptos_admin_email)
    if not email or not settings.deptos_admin_password:
        return

    with SessionLocal() as db:
        if db.scalar(select(User.id).limit(1)) is not None:
            return
        owner = User(
            email=email,
            firstname=settings.deptos_admin_firstname.strip() or "Dueño",
            lastname=settings.deptos_admin_lastname.strip() or "Deptos",
            hashed_password=hash_password(settings.deptos_admin_password),
            is_active=True,
        )
        db.add(owner)
        try:
            db.flush()
            realm = Realm(
                name="Mi Organización",
                owner_id=owner.id,
                currency=settings.currency,
                currency_symbol=settings.currency_symbol,
                locale=settings.locale,
                timezone=settings.timezone,
            )
            db.add(realm)
            db.flush()
            owner.realm_id = realm.id
            db.commit()
        except IntegrityError:
            db.rollback()


@asynccontextmanager
async def lifespan(_: FastAPI):
    _bootstrap_admin_if_configured()
    yield


def create_app() -> FastAPI:
    settings = get_settings()
    app = FastAPI(
        title="Deptos Android API",
        version=settings.app_version,
        description="Backend REST API para el cliente móvil Android offline-first de Deptos.",
        lifespan=lifespan,
    )

    if settings.cors_origin_list:
        allow_wildcard = settings.cors_origin_list == ["*"]
        app.add_middleware(
            CORSMiddleware,
            allow_origins=settings.cors_origin_list,
            allow_credentials=not allow_wildcard,
            allow_methods=["*"],
            allow_headers=["*"],
        )

    @app.exception_handler(DomainError)
    async def _domain_error(_: Request, exc: DomainError) -> JSONResponse:
        return JSONResponse(
            status_code=exc.status_code,
            content=error_payload(exc.code, exc.detail, exc.details),
            headers=exc.headers,
        )

    @app.exception_handler(RequestValidationError)
    async def _validation_error(_: Request, exc: RequestValidationError) -> JSONResponse:
        details = {
            "errors": [
                {
                    "loc": list(error["loc"]),
                    "msg": translate_validation_error(error),
                    "type": error["type"],
                }
                for error in exc.errors()
            ]
        }
        return JSONResponse(
            status_code=422,
            content=error_payload("VALIDATION_ERROR", "Datos de entrada inválidos.", details),
        )

    @app.exception_handler(StarletteHTTPException)
    async def _http_error(_: Request, exc: StarletteHTTPException) -> JSONResponse:
        code = _HTTP_ERROR_CODES.get(exc.status_code, "HTTP_ERROR")
        message = exc.detail if isinstance(exc.detail, str) else "Error HTTP."
        return JSONResponse(
            status_code=exc.status_code,
            content=error_payload(code, message),
            headers=exc.headers,
        )

    @app.get("/health", response_model=HealthOut, tags=["health"])
    def health(db: Annotated[Session, Depends(get_db)]):
        db_ok = check_db_health(db)
        payload = HealthOut(
            status="ok" if db_ok else "degraded",
            database="ok" if db_ok else "error",
        )
        code = status.HTTP_200_OK if db_ok else status.HTTP_503_SERVICE_UNAVAILABLE
        return JSONResponse(status_code=code, content=payload.model_dump())

    app.include_router(api_v1_router)
    return app


app = create_app()
