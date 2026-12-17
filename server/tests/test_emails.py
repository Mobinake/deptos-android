import secrets
import smtplib

import pytest
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.crypto import decrypt_secret
from app.models.email_log import EmailLog
from app.models.realm import Realm
from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner


class FakeSmtpState:
    def __init__(self) -> None:
        self.instances: list = []
        self.fail: Exception | None = None


@pytest.fixture
def smtp_mock(monkeypatch) -> FakeSmtpState:
    state = FakeSmtpState()

    class FakeBase:
        kind = "smtp"

        def __init__(self, host: str, port: int, timeout: int | None = None) -> None:
            self.host = host
            self.port = port
            self.timeout = timeout
            self.starttls_called = False
            self.login_calls: list[tuple[str, str]] = []
            self.sent_messages: list = []
            self.quit_called = False
            state.instances.append(self)

        def __enter__(self):
            return self

        def __exit__(self, exc_type, exc, traceback) -> bool:
            self.quit_called = True
            return False

        def ehlo(self):
            return (250, b"ok")

        def starttls(self) -> None:
            self.starttls_called = True

        def login(self, user: str, password: str) -> None:
            self.login_calls.append((user, password))

        def send_message(self, message) -> None:
            if state.fail is not None:
                raise state.fail
            self.sent_messages.append(message)

        def quit(self) -> None:
            self.quit_called = True

    class FakeSMTP(FakeBase):
        kind = "smtp"

    class FakeSMTPSSL(FakeBase):
        kind = "ssl"

    monkeypatch.setattr(smtplib, "SMTP", FakeSMTP)
    monkeypatch.setattr(smtplib, "SMTP_SSL", FakeSMTPSSL)
    return state


def configure_smtp(client, headers: dict[str, str], **overrides) -> tuple[str, dict]:
    password = secrets.token_urlsafe(18)
    config = {
        "server": "smtp.example.com",
        "user": "mailer@example.com",
        "password": password,
        "from_email": "rentas@example.com",
    }
    config.update(overrides)
    response = client.patch(
        "/api/v1/realm",
        headers=headers,
        json={"smtp_config": config},
    )
    assert response.status_code == 200, response.text
    return password, response.json()


def realm_row(db_session: Session, realm_id: int) -> Realm:
    db_session.expire_all()
    realm = db_session.get(Realm, realm_id)
    assert realm is not None
    return realm


def create_tenant(client, headers: dict[str, str]) -> dict:
    property_response = client.post(
        "/api/v1/properties",
        headers=headers,
        json={"name": "Depto Mail", "type": "apartment", "price": "1000000"},
    )
    assert property_response.status_code == 201, property_response.text
    property_ = property_response.json()
    lease_response = client.post(
        "/api/v1/leases",
        headers=headers,
        json={"name": "Mensual", "number_of_terms": 12, "time_range": "months"},
    )
    assert lease_response.status_code == 201, lease_response.text
    lease = lease_response.json()
    tenant_response = client.post(
        "/api/v1/tenants",
        headers=headers,
        json={
            "name": "Inquilino Mail",
            "lease_id": lease["id"],
            "begin_date": "2026-01-01",
            "end_date": "2026-06-30",
            "properties": [{"property_id": property_["id"], "rent": "1000000"}],
        },
    )
    assert tenant_response.status_code == 201, tenant_response.text
    return tenant_response.json()


def test_smtp_password_is_encrypted_and_never_exposed(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    smtp_password = secrets.token_urlsafe(18)
    response = client.patch(
        "/api/v1/realm",
        headers=headers,
        json={
            "smtp_config": {
                "server": "smtp.example.com",
                "port": 587,
                "encryption": "starttls",
                "user": "mailer@example.com",
                "password": smtp_password,
                "from_email": "rentas@example.com",
            }
        },
    )
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["smtp_config"]["password_configured"] is True
    assert "password" not in body["smtp_config"]
    assert "password_encrypted" not in body["smtp_config"]
    assert smtp_password not in response.text

    realm = realm_row(db_session, body["id"])
    stored = realm.smtp_config
    assert stored is not None
    assert "password" not in stored
    encrypted = stored["password_encrypted"]
    assert encrypted != smtp_password
    assert smtp_password not in encrypted
    assert decrypt_secret(encrypted) == smtp_password

    fetched = client.get("/api/v1/realm", headers=headers)
    assert fetched.json()["smtp_config"]["password_configured"] is True
    assert smtp_password not in fetched.text
    assert "password_encrypted" not in fetched.text

    keep = client.patch(
        "/api/v1/realm",
        headers=headers,
        json={"smtp_config": {"server": "smtp2.example.com", "port": 465, "encryption": "ssl"}},
    )
    assert keep.status_code == 200
    assert keep.json()["smtp_config"]["password_configured"] is True
    assert smtp_password not in keep.text
    realm = realm_row(db_session, body["id"])
    stored = realm.smtp_config
    assert stored is not None
    assert "password" not in stored
    assert decrypt_secret(stored["password_encrypted"]) == smtp_password


def test_legacy_plaintext_smtp_password_works_and_migrates_on_patch(
    client,
    db_session: Session,
    smtp_mock: FakeSmtpState,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    realm_body = client.get("/api/v1/realm", headers=headers).json()
    realm = realm_row(db_session, realm_body["id"])
    legacy_password = secrets.token_urlsafe(18)
    realm.smtp_config = {
        "server": "smtp.example.com",
        "port": 587,
        "encryption": "starttls",
        "user": "mailer@example.com",
        "from_email": "rentas@example.com",
        "password": legacy_password,
    }
    db_session.commit()

    fetched = client.get("/api/v1/realm", headers=headers)
    assert fetched.json()["smtp_config"]["password_configured"] is True
    assert legacy_password not in fetched.text

    sent = client.post("/api/v1/realm/test-smtp", headers=headers)
    assert sent.status_code == 200, sent.text
    assert sent.json() == {"status": "sent"}
    assert smtp_mock.instances[0].login_calls == [("mailer@example.com", legacy_password)]

    patched = client.patch("/api/v1/realm", headers=headers, json={"name": "Realm migrado"})
    assert patched.status_code == 200
    assert legacy_password not in patched.text
    realm = realm_row(db_session, realm_body["id"])
    stored = realm.smtp_config
    assert stored is not None
    assert "password" not in stored
    assert decrypt_secret(stored["password_encrypted"]) == legacy_password

    again = client.post("/api/v1/realm/test-smtp", headers=headers)
    assert again.status_code == 200, again.text
    assert smtp_mock.instances[1].login_calls == [("mailer@example.com", legacy_password)]


def test_test_smtp_sends_and_records_log(
    client,
    db_session: Session,
    smtp_mock: FakeSmtpState,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    smtp_password, realm_body = configure_smtp(client, headers, port=587, encryption="starttls")

    response = client.post("/api/v1/realm/test-smtp", headers=headers)
    assert response.status_code == 200, response.text
    assert response.json() == {"status": "sent"}
    assert len(smtp_mock.instances) == 1
    connection = smtp_mock.instances[0]
    assert connection.kind == "smtp"
    assert connection.host == "smtp.example.com"
    assert connection.port == 587
    assert connection.starttls_called is True
    assert connection.login_calls == [("mailer@example.com", smtp_password)]
    assert len(connection.sent_messages) == 1
    message = connection.sent_messages[0]
    assert message["From"] == "rentas@example.com"
    assert message["To"] == "rentas@example.com"
    assert connection.quit_called is True

    logs = db_session.scalars(
        select(EmailLog).where(EmailLog.realm_id == realm_body["id"])
    ).all()
    assert len(logs) == 1
    log = logs[0]
    assert log.kind == "test"
    assert log.status == "sent"
    assert log.to_email == "rentas@example.com"
    assert log.error is None
    assert log.sent_at is not None

    custom = client.post(
        "/api/v1/realm/test-smtp",
        headers=headers,
        json={"to_email": "Destino@Example.com"},
    )
    assert custom.status_code == 200, custom.text
    assert smtp_mock.instances[1].sent_messages[0]["To"] == "destino@example.com"


def test_test_smtp_requires_config_and_handles_failures(
    client,
    db_session: Session,
    smtp_mock: FakeSmtpState,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    no_config = client.post("/api/v1/realm/test-smtp", headers=headers)
    assert no_config.status_code == 400
    assert no_config.json()["error"]["code"] == "SMTP_NOT_CONFIGURED"
    assert smtp_mock.instances == []

    smtp_password, realm_body = configure_smtp(client, headers, port=587, encryption="starttls")
    smtp_mock.fail = RuntimeError(f"credenciales rechazadas {smtp_password}")
    failed = client.post("/api/v1/realm/test-smtp", headers=headers)
    assert failed.status_code == 400, failed.text
    error = failed.json()["error"]
    assert error["code"] == "SMTP_SEND_FAILED"
    assert smtp_password not in failed.text
    assert "***" in error["details"]["error"]

    logs = db_session.scalars(
        select(EmailLog).where(
            EmailLog.realm_id == realm_body["id"],
            EmailLog.kind == "test",
        )
    ).all()
    assert len(logs) == 1
    assert logs[0].status == "failed"
    assert logs[0].error is not None
    assert smtp_password not in logs[0].error
    assert logs[0].sent_at is None


def test_smtp_encryption_modes_select_connection(
    client,
    smtp_mock: FakeSmtpState,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    configure_smtp(client, headers, encryption="ssl")
    assert client.post("/api/v1/realm/test-smtp", headers=headers).status_code == 200
    ssl_conn = smtp_mock.instances[-1]
    assert ssl_conn.kind == "ssl"
    assert ssl_conn.port == 465
    assert ssl_conn.starttls_called is False

    configure_smtp(client, headers, encryption="tls")
    assert client.post("/api/v1/realm/test-smtp", headers=headers).status_code == 200
    tls_conn = smtp_mock.instances[-1]
    assert tls_conn.kind == "smtp"
    assert tls_conn.port == 587
    assert tls_conn.starttls_called is True

    configure_smtp(client, headers, encryption="none")
    assert client.post("/api/v1/realm/test-smtp", headers=headers).status_code == 200
    plain_conn = smtp_mock.instances[-1]
    assert plain_conn.kind == "smtp"
    assert plain_conn.port == 25
    assert plain_conn.starttls_called is False


def test_send_email_success_records_log_and_lists(
    client,
    db_session: Session,
    smtp_mock: FakeSmtpState,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    smtp_password, realm_body = configure_smtp(client, headers, port=587, encryption="starttls")
    tenant = create_tenant(client, headers)
    template = client.post(
        "/api/v1/templates",
        headers=headers,
        json={"name": "Aviso", "text": "Estimado inquilino"},
    ).json()
    document = client.post(
        "/api/v1/documents",
        headers=headers,
        data={"name": "Recibo", "kind": "text", "text": "Recibo de pago"},
    ).json()

    response = client.post(
        "/api/v1/emails/send",
        headers=headers,
        json={
            "tenant_id": tenant["id"],
            "to_email": "Inquilino@Example.COM",
            "subject": "Aviso de vencimiento",
            "body": "Su alquiler vence el 10.",
            "template_id": template["id"],
            "document_id": document["id"],
            "kind": "rent_notice",
        },
    )
    assert response.status_code == 200, response.text
    body = response.json()
    assert set(body) == {
        "id",
        "realm_id",
        "tenant_id",
        "template_id",
        "document_id",
        "to_email",
        "subject",
        "body",
        "kind",
        "status",
        "error",
        "sent_at",
        "created_at",
    }
    assert body["realm_id"] == realm_body["id"]
    assert body["tenant_id"] == tenant["id"]
    assert body["template_id"] == template["id"]
    assert body["document_id"] == document["id"]
    assert body["to_email"] == "inquilino@example.com"
    assert body["subject"] == "Aviso de vencimiento"
    assert body["body"] == "Su alquiler vence el 10."
    assert body["kind"] == "rent_notice"
    assert body["status"] == "sent"
    assert body["error"] is None
    assert body["sent_at"].endswith("Z")
    assert body["created_at"].endswith("Z")
    assert smtp_password not in response.text

    connection = smtp_mock.instances[0]
    assert connection.login_calls == [("mailer@example.com", smtp_password)]
    message = connection.sent_messages[0]
    assert message["From"] == "rentas@example.com"
    assert message["To"] == "inquilino@example.com"
    assert message["Subject"] == "Aviso de vencimiento"

    log = db_session.get(EmailLog, body["id"])
    assert log is not None
    assert log.status == "sent"
    assert log.sent_at is not None

    receipt = client.post(
        "/api/v1/emails/send",
        headers=headers,
        json={
            "tenant_id": tenant["id"],
            "to_email": "inquilino@example.com",
            "subject": "Recibo",
            "body": "Pago recibido",
            "kind": "receipt",
        },
    )
    assert receipt.status_code == 200
    assert receipt.json()["kind"] == "receipt"

    listing = client.get("/api/v1/emails", headers=headers).json()
    assert listing["total"] == 2
    assert [item["id"] for item in listing["items"]] == [body["id"], receipt.json()["id"]]
    assert listing["items"][0]["to_email"] == "inquilino@example.com"

    by_tenant = client.get(
        f"/api/v1/emails?tenant_id={tenant['id']}",
        headers=headers,
    ).json()
    assert by_tenant["total"] == 2

    paged = client.get("/api/v1/emails?limit=1&offset=1", headers=headers).json()
    assert paged["total"] == 2
    assert [item["id"] for item in paged["items"]] == [receipt.json()["id"]]


def test_send_email_failure_returns_200_with_failed_log(
    client,
    db_session: Session,
    smtp_mock: FakeSmtpState,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    smtp_password, realm_body = configure_smtp(client, headers, port=587, encryption="starttls")
    smtp_mock.fail = OSError(f"conexión rechazada usando {smtp_password}")

    response = client.post(
        "/api/v1/emails/send",
        headers=headers,
        json={
            "to_email": "destino@example.com",
            "subject": "Aviso",
            "body": "Contenido",
        },
    )
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["status"] == "failed"
    assert body["sent_at"] is None
    assert body["error"] is not None
    assert "OSError" in body["error"]
    assert smtp_password not in response.text
    assert "***" in body["error"]

    log = db_session.get(EmailLog, body["id"])
    assert log is not None
    assert log.realm_id == realm_body["id"]
    assert log.status == "failed"
    assert log.error == body["error"]


def test_send_email_requires_smtp_config(
    client,
    db_session: Session,
    smtp_mock: FakeSmtpState,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    response = client.post(
        "/api/v1/emails/send",
        headers=headers,
        json={
            "to_email": "destino@example.com",
            "subject": "Aviso",
            "body": "Contenido",
        },
    )
    assert response.status_code == 400
    assert response.json()["error"]["code"] == "SMTP_NOT_CONFIGURED"
    assert smtp_mock.instances == []
    assert db_session.scalars(select(EmailLog)).all() == []


def test_send_email_validates_references_and_realm(
    client,
    db_session: Session,
    smtp_mock: FakeSmtpState,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    configure_smtp(client, headers, port=587, encryption="starttls")
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    foreign_tenant = create_tenant(client, other_headers)
    foreign_template = client.post(
        "/api/v1/templates",
        headers=other_headers,
        json={"name": "Ajena", "text": "Texto ajeno"},
    ).json()
    foreign_document = client.post(
        "/api/v1/documents",
        headers=other_headers,
        data={"name": "Ajeno", "kind": "text", "text": "Texto ajeno"},
    ).json()

    for payload in (
        {
            "tenant_id": foreign_tenant["id"],
            "to_email": "destino@example.com",
            "subject": "Aviso",
            "body": "x",
        },
        {
            "template_id": foreign_template["id"],
            "to_email": "destino@example.com",
            "subject": "Aviso",
            "body": "x",
        },
        {
            "document_id": foreign_document["id"],
            "to_email": "destino@example.com",
            "subject": "Aviso",
            "body": "x",
        },
        {
            "tenant_id": 999999,
            "to_email": "destino@example.com",
            "subject": "Aviso",
            "body": "x",
        },
    ):
        response = client.post("/api/v1/emails/send", headers=headers, json=payload)
        assert response.status_code == 404, response.text
        assert response.json()["error"]["code"] == "NOT_FOUND"
    assert smtp_mock.instances == []
    assert db_session.scalars(select(EmailLog)).all() == []

    invalid_email = client.post(
        "/api/v1/emails/send",
        headers=headers,
        json={"to_email": "no-es-email", "subject": "Aviso", "body": "x"},
    )
    assert invalid_email.status_code == 422
    assert invalid_email.json()["error"]["code"] == "VALIDATION_ERROR"


def test_emails_rbac_and_realm_isolation(
    client,
    db_session: Session,
    smtp_mock: FakeSmtpState,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    configure_smtp(client, headers, port=587, encryption="starttls")
    collaborator = add_collaborator(client, headers)
    collaborator_headers = bearer(collaborator["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])

    sent = client.post(
        "/api/v1/emails/send",
        headers=collaborator_headers,
        json={"to_email": "destino@example.com", "subject": "Aviso", "body": "Contenido"},
    )
    assert sent.status_code == 200, sent.text

    collab_list = client.get("/api/v1/emails", headers=collaborator_headers)
    assert collab_list.status_code == 200
    assert collab_list.json()["total"] == 1

    assert client.get("/api/v1/emails").status_code == 401
    assert (
        client.post(
            "/api/v1/emails/send",
            json={"to_email": "destino@example.com", "subject": "Aviso", "body": "x"},
        ).status_code
        == 401
    )
    assert client.post("/api/v1/realm/test-smtp", headers=headers).status_code == 200
    assert (
        client.post("/api/v1/realm/test-smtp", headers=collaborator_headers).status_code == 403
    )
    assert (
        client.post("/api/v1/realm/test-smtp", headers=collaborator_headers).json()["error"]["code"]
        == "PERMISSION_DENIED"
    )
    assert client.post("/api/v1/realm/test-smtp").status_code == 401

    other_list = client.get("/api/v1/emails", headers=other_headers)
    assert other_list.status_code == 200
    assert other_list.json()["total"] == 0
    assert other_list.json()["items"] == []

    other_send = client.post(
        "/api/v1/emails/send",
        headers=other_headers,
        json={"to_email": "destino@example.com", "subject": "Aviso", "body": "x"},
    )
    assert other_send.status_code == 400
    assert other_send.json()["error"]["code"] == "SMTP_NOT_CONFIGURED"
