import secrets

import jwt
import pytest
from jwt import InvalidTokenError
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.security import decode_token, hash_password
from app.models.realm import Realm
from app.models.user import User
from tests.helpers import bearer, random_email, random_password, signup_owner

OWNER_PERMISSIONS = {
    "realm.view",
    "realm.manage",
    "realm.manage_members",
    "property.view",
    "property.write",
    "lease.view",
    "lease.write",
    "tenant.view",
    "tenant.write",
    "rent.view",
    "rent.write",
    "dashboard.view",
    "accounting.view",
    "document.view",
    "document.write",
}


def test_signup_is_open_only_until_first_owner(client) -> None:
    assert client.get("/api/v1/auth/signup/status").json() == {"open": True}

    email = random_email("owner")
    password = random_password()
    response = client.post(
        "/api/v1/auth/signup",
        json={
            "email": email.upper(),
            "password": password,
            "firstname": "  Dueña  ",
            "lastname": "Deptos",
        },
    )
    assert response.status_code == 201
    body = response.json()
    assert body["access_token"]
    assert body["refresh_token"]
    assert body["expires_in"] == get_settings().access_token_expire_minutes * 60
    assert body["user"]["email"] == email
    assert body["user"]["firstname"] == "Dueña"
    assert body["user"]["role"] == "owner"
    assert body["user"]["realm_id"] > 0
    assert set(body["user"]["permissions"]) == OWNER_PERMISSIONS

    realm = client.get("/api/v1/realm", headers=bearer(body["access_token"]))
    assert realm.status_code == 200
    assert realm.json()["name"] == "Mi Organización"

    assert client.get("/api/v1/auth/signup/status").json() == {"open": False}

    closed = client.post(
        "/api/v1/auth/signup",
        json={
            "email": random_email("otro"),
            "password": random_password(),
            "firstname": "Otro",
            "lastname": "Dueño",
        },
    )
    assert closed.status_code == 403
    assert closed.json()["error"]["code"] == "SIGNUP_CLOSED"


def test_signup_closed_when_bootstrap_owner_exists(client, db_session: Session) -> None:
    owner = User(
        email=random_email("bootstrap"),
        firstname="Bootstrap",
        lastname="Owner",
        hashed_password=hash_password(random_password()),
        is_active=True,
    )
    db_session.add(owner)
    db_session.flush()
    realm = Realm(name="Bootstrap", owner_id=owner.id)
    db_session.add(realm)
    db_session.flush()
    owner.realm_id = realm.id
    db_session.commit()

    assert client.get("/api/v1/auth/signup/status").json() == {"open": False}
    response = client.post(
        "/api/v1/auth/signup",
        json={
            "email": random_email("late"),
            "password": random_password(),
            "firstname": "Late",
            "lastname": "Owner",
        },
    )
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "SIGNUP_CLOSED"


def test_signup_rejects_invalid_payload(client) -> None:
    response = client.post(
        "/api/v1/auth/signup",
        json={
            "email": "sin-arroba",
            "password": secrets.token_hex(2),
            "firstname": "",
            "lastname": "",
        },
    )
    assert response.status_code == 422
    body = response.json()
    assert body["error"]["code"] == "VALIDATION_ERROR"
    assert body["error"]["details"]["errors"]


def test_login_returns_tokens_and_me_profile(client) -> None:
    owner = signup_owner(client)
    response = client.post(
        "/api/v1/auth/login",
        json={"email": f"  {owner['email'].upper()} ", "password": owner["password"]},
    )
    assert response.status_code == 200
    body = response.json()
    assert body["user"]["role"] == "owner"

    me = client.get("/api/v1/auth/me", headers=bearer(body["access_token"]))
    assert me.status_code == 200
    profile = me.json()
    assert profile["email"] == owner["email"]
    assert profile["role"] == "owner"
    assert profile["realm_id"] == body["user"]["realm_id"]
    assert set(profile["permissions"]) == OWNER_PERMISSIONS


def test_login_with_wrong_password_returns_invalid_credentials(client) -> None:
    owner = signup_owner(client)
    response = client.post(
        "/api/v1/auth/login",
        json={"email": owner["email"], "password": random_password()},
    )
    assert response.status_code == 401
    assert response.json()["error"]["code"] == "INVALID_CREDENTIALS"


def test_login_lockout_after_five_failures(client, client_factory) -> None:
    owner = signup_owner(client)
    for _ in range(get_settings().login_max_failures):
        response = client.post(
            "/api/v1/auth/login",
            json={"email": owner["email"], "password": random_password()},
        )
        assert response.status_code == 401

    locked = client.post(
        "/api/v1/auth/login",
        json={"email": owner["email"], "password": owner["password"]},
    )
    assert locked.status_code == 429
    assert locked.json()["error"]["code"] == "LOGIN_LOCKED"
    retry_after = int(locked.headers["Retry-After"])
    assert 0 < retry_after <= get_settings().login_lockout_window_minutes * 60

    other_email = client_factory("198.51.100.7").post(
        "/api/v1/auth/login",
        json={"email": random_email("ajeno"), "password": random_password()},
    )
    assert other_email.status_code == 401

    other_ip = client_factory("203.0.113.5").post(
        "/api/v1/auth/login",
        json={"email": owner["email"], "password": owner["password"]},
    )
    assert other_ip.status_code == 200


def test_refresh_rotates_and_rejects_reuse(client) -> None:
    owner = signup_owner(client)
    first_refresh = owner["refresh_token"]

    rotated = client.post("/api/v1/auth/refresh", json={"refresh_token": first_refresh})
    assert rotated.status_code == 200
    rotated_body = rotated.json()
    assert rotated_body["refresh_token"] != first_refresh
    assert rotated_body["access_token"] != owner["access_token"]

    reuse = client.post("/api/v1/auth/refresh", json={"refresh_token": first_refresh})
    assert reuse.status_code == 401
    assert reuse.json()["error"]["code"] == "INVALID_REFRESH_TOKEN"

    second_rotation = client.post(
        "/api/v1/auth/refresh",
        json={"refresh_token": rotated_body["refresh_token"]},
    )
    assert second_rotation.status_code == 200

    me = client.get("/api/v1/auth/me", headers=bearer(rotated_body["access_token"]))
    assert me.status_code == 200


def test_refresh_token_cannot_be_used_as_access_token(client) -> None:
    owner = signup_owner(client)
    response = client.get("/api/v1/auth/me", headers=bearer(owner["refresh_token"]))
    assert response.status_code == 401
    assert response.json()["error"]["code"] == "INVALID_TOKEN"


def test_logout_revokes_access_and_refresh_tokens(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    response = client.post(
        "/api/v1/auth/logout",
        headers=headers,
        json={"refresh_token": owner["refresh_token"]},
    )
    assert response.status_code == 204
    assert response.content == b""

    after_logout = client.get("/api/v1/auth/me", headers=headers)
    assert after_logout.status_code == 401
    assert after_logout.json()["error"]["code"] == "INVALID_TOKEN"

    refresh = client.post(
        "/api/v1/auth/refresh",
        json={"refresh_token": owner["refresh_token"]},
    )
    assert refresh.status_code == 401
    assert refresh.json()["error"]["code"] == "INVALID_REFRESH_TOKEN"


def test_change_password_requires_current_password(client) -> None:
    owner = signup_owner(client)
    response = client.post(
        "/api/v1/auth/change-password",
        headers=bearer(owner["access_token"]),
        json={"current_password": random_password(), "new_password": random_password()},
    )
    assert response.status_code == 400
    assert response.json()["error"]["code"] == "INVALID_CREDENTIALS"


def test_change_password_invalidates_previous_sessions(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    new_password = random_password()

    response = client.post(
        "/api/v1/auth/change-password",
        headers=headers,
        json={"current_password": owner["password"], "new_password": new_password},
    )
    assert response.status_code == 204

    assert client.get("/api/v1/auth/me", headers=headers).status_code == 401

    old_login = client.post(
        "/api/v1/auth/login",
        json={"email": owner["email"], "password": owner["password"]},
    )
    assert old_login.status_code == 401

    new_login = client.post(
        "/api/v1/auth/login",
        json={"email": owner["email"], "password": new_password},
    )
    assert new_login.status_code == 200

    stale_refresh = client.post(
        "/api/v1/auth/refresh",
        json={"refresh_token": owner["refresh_token"]},
    )
    assert stale_refresh.status_code == 401
    assert stale_refresh.json()["error"]["code"] == "INVALID_REFRESH_TOKEN"


def test_me_requires_bearer_token(client) -> None:
    missing = client.get("/api/v1/auth/me")
    assert missing.status_code == 401
    assert missing.json()["error"]["code"] == "UNAUTHORIZED"

    forged = client.get("/api/v1/auth/me", headers=bearer(secrets.token_urlsafe(32)))
    assert forged.status_code == 401
    assert forged.json()["error"]["code"] == "INVALID_TOKEN"


def test_decode_token_rejects_missing_exp() -> None:
    settings = get_settings()
    token = jwt.encode(
        {"sub": "1", "role": "owner", "type": "access"},
        settings.secret_key,
        algorithm=settings.jwt_algorithm,
    )
    with pytest.raises(InvalidTokenError):
        decode_token(token, expected_type="access")
