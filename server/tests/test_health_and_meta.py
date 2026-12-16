import secrets
from pathlib import Path

import pytest
from alembic.config import Config
from jwt import InvalidTokenError
from pydantic import ValidationError
from sqlalchemy import create_engine, inspect

from alembic import command
from app.core.config import Settings, get_settings
from app.core.security import (
    create_access_token,
    create_refresh_token,
    decode_token,
    hash_password,
    verify_password,
)


def test_health_returns_ok(client) -> None:
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json() == {"status": "ok", "database": "ok"}


def test_api_info_returns_deptos_metadata(client) -> None:
    response = client.get("/api/v1/info")
    assert response.status_code == 200
    body = response.json()
    assert body["service"] == "deptos-android-api"
    assert body["timezone"] == "America/Asuncion"
    assert body["currency"] == "PYG"
    assert body["currency_symbol"] == "₲"
    assert body["locale"] == "es"
    assert body["modules"]["health"] == "ready"
    assert body["modules"]["auth"] == "ready"
    assert body["modules"]["realms"] == "ready"
    assert body["modules"]["properties"] == "ready"
    assert body["modules"]["leases"] == "ready"
    assert body["modules"]["tenants"] == "ready"


def test_openapi_docs_accessible(client) -> None:
    response = client.get("/docs")
    assert response.status_code == 200

    schema = client.get("/openapi.json")
    assert schema.status_code == 200
    paths = schema.json()["paths"]
    assert "/api/v1/properties" in paths
    assert "/api/v1/properties/{property_id}" in paths
    assert "/api/v1/leases" in paths
    assert "/api/v1/leases/{lease_id}" in paths
    assert "/api/v1/todos" in paths


def test_password_hash_and_verify() -> None:
    raw_secret = secrets.token_urlsafe(16)
    hashed = hash_password(raw_secret)
    assert hashed != raw_secret
    assert verify_password(raw_secret, hashed) is True
    assert verify_password(secrets.token_urlsafe(16), hashed) is False


def test_jwt_access_and_refresh_roundtrip() -> None:
    access = create_access_token(user_id=7, role="owner", token_version=2)
    access_payload = decode_token(access, expected_type="access")
    assert access_payload["sub"] == "7"
    assert access_payload["role"] == "owner"
    assert access_payload["tv"] == 2

    refresh = create_refresh_token(user_id=7, role="owner")
    refresh_payload = decode_token(refresh.token, expected_type="refresh")
    assert refresh_payload["sub"] == "7"
    assert refresh_payload["jti"] == refresh.jti

    with pytest.raises(InvalidTokenError):
        decode_token(access, expected_type="refresh")


def test_production_requires_non_default_secret_key() -> None:
    with pytest.raises(ValidationError):
        Settings(environment="production", secret_key="short-secret")

    prod = Settings(environment="production", secret_key=secrets.token_urlsafe(40))
    assert prod.environment == "production"


def test_alembic_upgrade_downgrade_roundtrip(tmp_path: Path, monkeypatch) -> None:
    db_file = tmp_path / "alembic_check.db"
    monkeypatch.setenv("DATABASE_URL", f"sqlite:///{db_file}")
    get_settings.cache_clear()

    server_dir = Path(__file__).resolve().parents[1]
    alembic_cfg = Config(str(server_dir / "alembic.ini"))
    alembic_cfg.set_main_option("script_location", str(server_dir / "alembic"))

    try:
        command.upgrade(alembic_cfg, "head")
        engine = create_engine(f"sqlite:///{db_file}")
        try:
            inspector = inspect(engine)
            tables = set(inspector.get_table_names())
            assert {
                "users",
                "realms",
                "refresh_tokens",
                "login_attempts",
                "properties",
                "leases",
                "idempotency_keys",
                "tenants",
                "tenant_contacts",
                "tenant_properties",
                "security_deposit_entries",
                "sync_tombstones",
                "alembic_version",
            }.issubset(tables)
            realm_columns = {column["name"] for column in inspector.get_columns("realms")}
            assert {
                "company_info",
                "addresses",
                "contacts",
                "bank_info",
                "smtp_config",
            }.issubset(realm_columns)
            user_columns = {column["name"] for column in inspector.get_columns("users")}
            assert "realm_id" in user_columns
            refresh_columns = {column["name"] for column in inspector.get_columns("refresh_tokens")}
            assert {"user_id", "jti", "expires_at", "revoked_at"}.issubset(refresh_columns)
            property_columns = {column["name"] for column in inspector.get_columns("properties")}
            assert {
                "realm_id",
                "name",
                "type",
                "description",
                "surface",
                "phone",
                "digicode",
                "street1",
                "street2",
                "zip_code",
                "city",
                "state",
                "country",
                "price",
                "created_at",
                "updated_at",
            }.issubset(property_columns)
            lease_columns = {column["name"] for column in inspector.get_columns("leases")}
            assert {
                "realm_id",
                "name",
                "description",
                "number_of_terms",
                "time_range",
                "active",
                "auto_renew",
                "created_at",
                "updated_at",
            }.issubset(lease_columns)
            idempotency_columns = {
                column["name"] for column in inspector.get_columns("idempotency_keys")
            }
            assert {
                "realm_id",
                "key",
                "method",
                "path",
                "status_code",
                "response_body",
                "created_at",
            }.issubset(idempotency_columns)
            idempotency_unique_columns = [
                set(constraint["column_names"])
                for constraint in inspector.get_unique_constraints("idempotency_keys")
            ]
            assert {"realm_id", "key", "method", "path"} in idempotency_unique_columns

            command.downgrade(alembic_cfg, "base")
            tables_after_downgrade = set(inspect(engine).get_table_names())
            assert "users" not in tables_after_downgrade
            assert "realms" not in tables_after_downgrade
            assert "refresh_tokens" not in tables_after_downgrade
            assert "login_attempts" not in tables_after_downgrade
            assert "tenants" not in tables_after_downgrade
            assert "tenant_contacts" not in tables_after_downgrade
            assert "tenant_properties" not in tables_after_downgrade
            assert "security_deposit_entries" not in tables_after_downgrade
            assert "sync_tombstones" not in tables_after_downgrade
            assert "properties" not in tables_after_downgrade
            assert "leases" not in tables_after_downgrade
            assert "idempotency_keys" not in tables_after_downgrade

            command.upgrade(alembic_cfg, "head")
            tables_after_reupgrade = set(inspect(engine).get_table_names())
            assert {
                "users",
                "realms",
                "refresh_tokens",
                "login_attempts",
                "properties",
                "leases",
                "idempotency_keys",
                "tenants",
                "tenant_contacts",
                "tenant_properties",
                "security_deposit_entries",
                "sync_tombstones",
            }.issubset(tables_after_reupgrade)
        finally:
            engine.dispose()
    finally:
        get_settings.cache_clear()
