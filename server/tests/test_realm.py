import secrets

import pytest
from sqlalchemy.orm import Session

from app.core.security import hash_password
from app.models.realm import Realm
from app.models.user import User
from app.schemas.realm import SmtpConfigIn
from tests.helpers import bearer, random_email, random_password, signup_owner


def _create_collaborator(client, headers: dict[str, str], *, email: str | None = None) -> dict:
    payload = {
        "email": email or random_email("collab"),
        "firstname": "Colaboradora",
        "lastname": "Deptos",
        "password": random_password(),
    }
    response = client.post("/api/v1/realm/members", headers=headers, json=payload)
    assert response.status_code == 201, response.text
    return {**payload, "body": response.json()}


def test_realm_defaults_are_deptos_values(client) -> None:
    owner = signup_owner(client)
    response = client.get("/api/v1/realm", headers=bearer(owner["access_token"]))
    assert response.status_code == 200
    body = response.json()
    assert body["name"] == "Edificio Principal"
    assert body["currency"] == "PYG"
    assert body["currency_symbol"] == "₲"
    assert body["locale"] == "es"
    assert body["timezone"] == "America/Asuncion"
    assert body["company_info"] is None
    assert body["smtp_config"] is None
    assert body["collaborator_id"] is None


def test_realm_patch_persists_profile_data(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    smtp_password = secrets.token_urlsafe(14)

    response = client.patch(
        "/api/v1/realm",
        headers=headers,
        json={
            "name": "  Administración Central ",
            "is_company": True,
            "currency": "usd",
            "currency_symbol": "US$",
            "locale": "es-PY",
            "timezone": "Europe/Madrid",
            "company_info": {"legal_name": "Deptos SA", "tax_id": "80012345-6"},
            "addresses": {"street1": "Av. Mcal. López 1234", "city": "Asunción", "country": "PY"},
            "contacts": {
                "name": "Ana Pérez",
                "email": "ANA@Example.COM",
                "phone1": "+595981000000",
            },
            "bank_info": {"name": "Banco Itaú", "iban": "PY00ITAUBANK0001"},
            "smtp_config": {
                "server": "smtp.example.com",
                "port": 587,
                "encryption": "starttls",
                "user": "mailer",
                "password": smtp_password,
                "from_email": "rentas@example.com",
            },
        },
    )
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["name"] == "Administración Central"
    assert body["is_company"] is True
    assert body["currency"] == "USD"
    assert body["currency_symbol"] == "US$"
    assert body["locale"] == "es-PY"
    assert body["timezone"] == "Europe/Madrid"
    assert body["company_info"]["tax_id"] == "80012345-6"
    assert body["addresses"]["city"] == "Asunción"
    assert body["contacts"]["email"] == "ana@example.com"
    assert body["bank_info"]["iban"] == "PY00ITAUBANK0001"
    assert body["smtp_config"]["server"] == "smtp.example.com"
    assert body["smtp_config"]["port"] == 587
    assert body["smtp_config"]["password_configured"] is True
    assert "password" not in body["smtp_config"]
    assert smtp_password not in response.text

    fetched = client.get("/api/v1/realm", headers=headers).json()
    assert fetched["company_info"]["legal_name"] == "Deptos SA"
    assert fetched["smtp_config"]["password_configured"] is True

    keep_password = client.patch(
        "/api/v1/realm",
        headers=headers,
        json={"smtp_config": {"server": "smtp2.example.com", "port": 465, "encryption": "tls"}},
    ).json()
    assert keep_password["smtp_config"]["server"] == "smtp2.example.com"
    assert keep_password["smtp_config"]["password_configured"] is True


@pytest.mark.parametrize(
    "payload",
    [
        {"currency": "PY"},
        {"currency": "12A"},
        {"currency_symbol": "   "},
        {"locale": "español!"},
        {"timezone": "Marte/Olimpo"},
        {"smtp_config": {"server": "smtp.example.com", "port": 70000}},
    ],
)
def test_realm_patch_rejects_invalid_values(client, payload: dict) -> None:
    owner = signup_owner(client)
    response = client.patch("/api/v1/realm", headers=bearer(owner["access_token"]), json=payload)
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_owner_manages_collaborator_and_rbac_blocks_collaborator(client) -> None:
    owner = signup_owner(client)
    owner_headers = bearer(owner["access_token"])
    collaborator = _create_collaborator(client, owner_headers)
    assert collaborator["body"]["role"] == "collaborator"

    members = client.get("/api/v1/realm/members", headers=owner_headers).json()
    assert [member["role"] for member in members] == ["owner", "collaborator"]
    assert members[1]["email"] == collaborator["email"]

    collaborator_login = client.post(
        "/api/v1/auth/login",
        json={"email": collaborator["email"], "password": collaborator["password"]},
    )
    assert collaborator_login.status_code == 200
    collaborator_body = collaborator_login.json()
    assert collaborator_body["user"]["role"] == "collaborator"
    assert "realm.manage" not in collaborator_body["user"]["permissions"]
    assert "realm.manage_members" not in collaborator_body["user"]["permissions"]
    assert "property.write" in collaborator_body["user"]["permissions"]
    collaborator_headers = bearer(collaborator_body["access_token"])

    assert client.get("/api/v1/realm", headers=collaborator_headers).status_code == 200
    assert client.get("/api/v1/realm/members", headers=collaborator_headers).status_code == 200

    patch = client.patch(
        "/api/v1/realm",
        headers=collaborator_headers,
        json={"name": "Secuestrada"},
    )
    assert patch.status_code == 403
    assert patch.json()["error"]["code"] == "PERMISSION_DENIED"

    create = client.post(
        "/api/v1/realm/members",
        headers=collaborator_headers,
        json={
            "email": random_email("intruso"),
            "firstname": "Intruso",
            "lastname": "Deptos",
            "password": random_password(),
        },
    )
    assert create.status_code == 403
    assert create.json()["error"]["code"] == "PERMISSION_DENIED"

    delete = client.delete(
        f"/api/v1/realm/members/{collaborator_body['user']['id']}",
        headers=collaborator_headers,
    )
    assert delete.status_code == 403
    assert delete.json()["error"]["code"] == "PERMISSION_DENIED"

    revoked = client.delete(
        f"/api/v1/realm/members/{collaborator_body['user']['id']}",
        headers=owner_headers,
    )
    assert revoked.status_code == 204

    assert client.get("/api/v1/auth/me", headers=collaborator_headers).status_code == 401
    stale_refresh = client.post(
        "/api/v1/auth/refresh",
        json={"refresh_token": collaborator_body["refresh_token"]},
    )
    assert stale_refresh.status_code == 401

    remaining = client.get("/api/v1/realm/members", headers=owner_headers).json()
    assert [member["role"] for member in remaining] == ["owner"]


def test_collaborator_already_exists_conflict(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    collaborator = _create_collaborator(client, headers)

    response = client.post(
        "/api/v1/realm/members",
        headers=headers,
        json={
            "email": collaborator["email"],
            "firstname": "Otra",
            "lastname": "Persona",
            "password": random_password(),
        },
    )
    assert response.status_code == 409
    assert response.json()["error"]["code"] == "COLLABORATOR_ALREADY_EXISTS"


def test_member_email_from_other_realm_conflicts(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    other_owner = User(
        email=random_email("otro-owner"),
        firstname="Otro",
        lastname="Dueño",
        hashed_password=hash_password(random_password()),
        is_active=True,
    )
    db_session.add(other_owner)
    db_session.flush()
    other_realm = Realm(name="Otra organización", owner_id=other_owner.id)
    db_session.add(other_realm)
    db_session.flush()
    other_owner.realm_id = other_realm.id
    db_session.commit()

    foreign = client.post(
        "/api/v1/realm/members",
        headers=headers,
        json={
            "email": other_owner.email,
            "firstname": "Otro",
            "lastname": "Dueño",
            "password": random_password(),
        },
    )
    assert foreign.status_code == 409
    assert foreign.json()["error"]["code"] == "EMAIL_IN_USE"

    self_invite = client.post(
        "/api/v1/realm/members",
        headers=headers,
        json={
            "email": owner["email"],
            "firstname": "Dueño",
            "lastname": "Deptos",
            "password": random_password(),
        },
    )
    assert self_invite.status_code == 409
    assert self_invite.json()["error"]["code"] == "EMAIL_IN_USE"


def test_revoked_collaborator_is_relinked(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    collaborator = _create_collaborator(client, headers)
    collaborator_id = collaborator["body"]["id"]

    assert (
        client.delete(f"/api/v1/realm/members/{collaborator_id}", headers=headers).status_code
        == 204
    )

    new_password = random_password()
    relinked = client.post(
        "/api/v1/realm/members",
        headers=headers,
        json={
            "email": collaborator["email"],
            "firstname": "Colaboradora",
            "lastname": "Reincorporada",
            "password": new_password,
        },
    )
    assert relinked.status_code == 201
    assert relinked.json()["id"] == collaborator_id
    assert relinked.json()["lastname"] == "Reincorporada"

    members = client.get("/api/v1/realm/members", headers=headers).json()
    assert [member["role"] for member in members] == ["owner", "collaborator"]

    stale = client.post(
        "/api/v1/auth/login",
        json={"email": collaborator["email"], "password": collaborator["password"]},
    )
    assert stale.status_code == 401

    fresh = client.post(
        "/api/v1/auth/login",
        json={"email": collaborator["email"], "password": new_password},
    )
    assert fresh.status_code == 200
    assert fresh.json()["user"]["role"] == "collaborator"


def test_removing_unknown_member_returns_not_found(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    me = client.get("/api/v1/auth/me", headers=headers).json()

    own = client.delete(f"/api/v1/realm/members/{me['id']}", headers=headers)
    assert own.status_code == 404
    assert own.json()["error"]["code"] == "NOT_FOUND"

    unknown = client.delete("/api/v1/realm/members/999999", headers=headers)
    assert unknown.status_code == 404


def test_realm_requires_authentication(client) -> None:
    assert client.get("/api/v1/realm").status_code == 401
    assert client.get("/api/v1/realm/members").status_code == 401


def test_smtp_config_preserves_password_whitespace() -> None:
    secret = f" {secrets.token_urlsafe(12)} "
    parsed = SmtpConfigIn(
        server="  smtp.example.com  ",
        port=587,
        encryption="starttls",
        user="  user@example.com ",
        password=secret,
        from_email=" from@example.com ",
        reply_to_email=" reply@example.com ",
    )
    assert parsed.server == "smtp.example.com"
    assert parsed.user == "user@example.com"
    assert parsed.from_email == "from@example.com"
    assert parsed.reply_to_email == "reply@example.com"
    assert parsed.password == secret
