import warnings
from functools import lru_cache
from pathlib import Path

from pydantic import field_validator, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

_DEV_SECRET_FALLBACK = "dev-only-insecure-secret-key-change-me-32b"
_DEFAULT_DOCUMENTS_DIR = Path(__file__).resolve().parents[2] / "var" / "documents"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    app_name: str = "deptos-android-api"
    app_version: str = "0.1.0"
    environment: str = "development"

    database_url: str = "sqlite:///./deptos_dev.db"
    secret_key: str = _DEV_SECRET_FALLBACK
    jwt_algorithm: str = "HS256"
    access_token_expire_minutes: int = 30
    refresh_token_expire_days: int = 14
    login_max_failures: int = 5
    login_lockout_window_minutes: int = 30

    timezone: str = "America/Asuncion"
    currency: str = "PYG"
    currency_symbol: str = "₲"
    locale: str = "es"
    phone_country_code: str = "595"
    cors_origins: str = "*"
    documents_dir: str = str(_DEFAULT_DOCUMENTS_DIR)

    deptos_admin_email: str | None = None
    deptos_admin_password: str | None = None
    deptos_admin_firstname: str = "Dueño"
    deptos_admin_lastname: str = "Deptos"

    @field_validator("currency", "currency_symbol", "locale")
    @classmethod
    def _non_empty_text(cls, value: str) -> str:
        clean = value.strip()
        if not clean:
            raise ValueError("El valor de configuración regional no puede ser vacío.")
        return clean

    @field_validator("phone_country_code")
    @classmethod
    def _phone_country_code(cls, value: str) -> str:
        clean = (value or "").strip().lstrip("+")
        if not clean or not clean.isdigit():
            raise ValueError("phone_country_code debe contener solo dígitos.")
        return clean

    @model_validator(mode="after")
    def validate_production_secret(self) -> "Settings":
        is_prod = self.environment.lower() == "production"
        if is_prod and (self.secret_key == _DEV_SECRET_FALLBACK or len(self.secret_key) < 32):
            raise ValueError(
                "SECRET_KEY debe configurarse con al menos 32 caracteres en production."
            )
        if not is_prod and self.secret_key == _DEV_SECRET_FALLBACK:
            warnings.warn(
                "Usando SECRET_KEY insegura de desarrollo; definir SECRET_KEY en .env.",
                stacklevel=2,
            )
        return self

    @property
    def sqlalchemy_database_url(self) -> str:
        url = self.database_url.strip()
        if url.startswith("postgres://"):
            return "postgresql+psycopg://" + url.removeprefix("postgres://")
        if url.startswith("postgresql://"):
            return "postgresql+psycopg://" + url.removeprefix("postgresql://")
        return url

    @property
    def cors_origin_list(self) -> list[str]:
        raw = self.cors_origins.strip()
        if not raw:
            return []
        if raw == "*":
            return ["*"]
        return [item.strip() for item in raw.split(",") if item.strip()]


@lru_cache
def get_settings() -> Settings:
    return Settings()
