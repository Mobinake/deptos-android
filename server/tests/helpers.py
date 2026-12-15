import secrets

from fastapi.testclient import TestClient
from sqlalchemy.orm import Session

from app.core.security import hash_password
from app.models.realm import Realm
from app.models.user import User


def random_email(prefix: str = "user") -> str:
    return f"{prefix}-{secrets.token_hex(4)}@example.com"


def random_password() -> str:
    return secrets.token_urlsafe(18)


def bearer(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


def signup_owner(client: TestClient, *, email: str | None = None) -> dict[str, str]:
    payload = {
        "email": email or random_email("owner"),
        "password": random_password(),
        "firstname": "Dueño",
        "lastname": "Deptos",
        "name": "Edificio Principal",
    }
    response = client.post("/api/v1/auth/signup", json=payload)
    assert response.status_code == 201, response.text
    body = response.json()
    return {
        "email": payload["email"],
        "password": payload["password"],
        "access_token": body["access_token"],
        "refresh_token": body["refresh_token"],
    }


def login(client: TestClient, *, email: str, password: str) -> dict[str, str]:
    response = client.post("/api/v1/auth/login", json={"email": email, "password": password})
    assert response.status_code == 200, response.text
    body = response.json()
    return {
        "email": email,
        "password": password,
        "access_token": body["access_token"],
        "refresh_token": body["refresh_token"],
    }


def create_owner_realm(
    client: TestClient,
    db_session: Session,
    *,
    name: str = "Otra Organización",
) -> dict[str, str]:
    email = random_email("owner-alt")
    password = random_password()
    owner = User(
        email=email,
        firstname="Otro",
        lastname="Dueño",
        hashed_password=hash_password(password),
        is_active=True,
    )
    db_session.add(owner)
    db_session.flush()
    realm = Realm(name=name, owner_id=owner.id)
    db_session.add(realm)
    db_session.flush()
    owner.realm_id = realm.id
    db_session.commit()
    return login(client, email=email, password=password)


def add_collaborator(
    client: TestClient,
    owner_headers: dict[str, str],
) -> dict[str, str]:
    payload = {
        "email": random_email("collab"),
        "firstname": "Colaboradora",
        "lastname": "Deptos",
        "password": random_password(),
    }
    response = client.post("/api/v1/realm/members", headers=owner_headers, json=payload)
    assert response.status_code == 201, response.text
    return login(client, email=payload["email"], password=payload["password"])
