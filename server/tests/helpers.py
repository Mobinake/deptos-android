import secrets

from fastapi.testclient import TestClient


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
