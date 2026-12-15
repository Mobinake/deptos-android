from contextlib import asynccontextmanager
from typing import Annotated

from fastapi import Depends, FastAPI, Request, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.api.v1.router import api_v1_router
from app.core.config import get_settings
from app.core.database import SessionLocal, check_db_health, get_db
from app.core.errors import DomainError
from app.core.security import hash_password
from app.models.realm import Realm
from app.models.user import User
from app.schemas.health import HealthOut


def _normalized_email(value: str | None) -> str | None:
    clean = (value or "").strip().lower()
    return clean or None


def _bootstrap_admin_if_configured() -> None:
    settings = get_settings()
    email = _normalized_email(settings.deptos_admin_email)
    if not email or not settings.deptos_admin_password:
        return

    with SessionLocal() as db:
        existing = db.scalar(select(User).where(User.email == email))
        if existing is not None:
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
            db.commit()
        except IntegrityError:
            # Otro worker/instancia creó el dueño inicial en paralelo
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
            content={"error": {"code": exc.code, "message": exc.detail, "details": {}}},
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
