from datetime import UTC, datetime, timedelta

from sqlalchemy.orm import Session

from app.models import Document, Template
from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner


def create_template(client, headers: dict[str, str], **overrides) -> dict:
    payload = {"name": "Plantilla sync", "text": "Texto sync"}
    payload.update(overrides)
    response = client.post("/api/v1/templates", headers=headers, json=payload)
    assert response.status_code == 201, response.text
    return response.json()


def create_text_document(client, headers: dict[str, str], **overrides) -> dict:
    data = {"name": "Documento sync", "kind": "text", "text": "Contenido sync"}
    data.update(overrides)
    response = client.post("/api/v1/documents", headers=headers, data=data)
    assert response.status_code == 201, response.text
    return response.json()


def create_property(client, headers: dict[str, str]) -> dict:
    response = client.post(
        "/api/v1/properties",
        headers=headers,
        json={"name": "Depto Sync", "type": "apartment", "price": "1000000"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def create_lease(client, headers: dict[str, str]) -> dict:
    response = client.post(
        "/api/v1/leases",
        headers=headers,
        json={"name": "Mensual", "number_of_terms": 12, "time_range": "months"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def create_tenant(client, headers: dict[str, str]) -> dict:
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    response = client.post(
        "/api/v1/tenants",
        headers=headers,
        json={
            "name": "Inquilino Sync",
            "lease_id": lease["id"],
            "begin_date": "2026-01-01",
            "end_date": "2026-06-30",
            "properties": [{"property_id": property_["id"], "rent": "1000000"}],
        },
    )
    assert response.status_code == 201, response.text
    return response.json()


def test_sync_pull_lists_templates_and_documents_with_delta(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    old_template = create_template(client, headers, name="Vieja")
    recent_template = create_template(client, headers, name="Reciente")
    old_document = create_text_document(client, headers, name="Doc viejo")
    recent_document = create_text_document(client, headers, name="Doc reciente")

    now = datetime.now(UTC)
    template_row = db_session.get(Template, old_template["id"])
    document_row = db_session.get(Document, old_document["id"])
    assert template_row is not None
    assert document_row is not None
    template_row.updated_at = now - timedelta(days=30)
    document_row.updated_at = now - timedelta(days=30)
    db_session.commit()

    everything = client.post("/api/v1/sync/pull", headers=headers, json={})
    assert everything.status_code == 200, everything.text
    body = everything.json()
    assert [item["id"] for item in body["templates"]] == [
        old_template["id"],
        recent_template["id"],
    ]
    assert [item["id"] for item in body["documents"]] == [
        old_document["id"],
        recent_document["id"],
    ]
    assert "storage_name" not in body["documents"][0]
    assert body["documents"][0]["kind"] == "text"

    since = (now - timedelta(days=5)).isoformat().replace("+00:00", "Z")
    delta = client.post("/api/v1/sync/pull", headers=headers, json={"since": since}).json()
    assert [item["id"] for item in delta["templates"]] == [recent_template["id"]]
    assert [item["id"] for item in delta["documents"]] == [recent_document["id"]]

    future = (now + timedelta(days=1)).isoformat().replace("+00:00", "Z")
    empty = client.post("/api/v1/sync/pull", headers=headers, json={"since": future}).json()
    assert empty["templates"] == []
    assert empty["documents"] == []


def test_sync_pull_reports_soft_deleted_content_as_removed(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    template = create_template(client, headers)
    document = create_text_document(client, headers)

    assert client.delete(f"/api/v1/templates/{template['id']}", headers=headers).status_code == 204
    assert (
        client.delete(f"/api/v1/documents/{document['id']}", headers=headers).status_code == 204
    )

    pull = client.post("/api/v1/sync/pull", headers=headers, json={}).json()
    assert pull["templates"] == []
    assert pull["documents"] == []
    assert pull["removed_template_ids"] == [template["id"]]
    assert pull["removed_document_ids"] == [document["id"]]


def test_sync_pull_removed_content_respects_since(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    template = create_template(client, headers)
    document = create_text_document(client, headers)
    assert client.delete(f"/api/v1/templates/{template['id']}", headers=headers).status_code == 204
    assert (
        client.delete(f"/api/v1/documents/{document['id']}", headers=headers).status_code == 204
    )

    now = datetime.now(UTC)
    future_since = (now + timedelta(days=1)).isoformat().replace("+00:00", "Z")
    future_pull = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": future_since},
    ).json()
    assert future_pull["removed_template_ids"] == []
    assert future_pull["removed_document_ids"] == []

    past_since = (now - timedelta(days=1)).isoformat().replace("+00:00", "Z")
    past_pull = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": past_since},
    ).json()
    assert past_pull["removed_template_ids"] == [template["id"]]
    assert past_pull["removed_document_ids"] == [document["id"]]


def test_sync_push_document_create_is_idempotent(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    operation = {
        "idempotency_key": "doc-idem-1",
        "entity_type": "document",
        "operation": "create",
        "payload": {
            "name": "Documento idempotente",
            "kind": "text",
            "text": "Una sola vez",
        },
    }
    first = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [operation]},
    ).json()["results"][0]
    second = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [operation]},
    ).json()["results"][0]
    assert first["status"] == "synced"
    assert second["status"] == "synced"
    assert second["entity_id"] == first["entity_id"]
    assert second["entity_id"] is not None

    listing = client.get("/api/v1/documents", headers=headers).json()
    assert listing["total"] == 1
    assert [item["id"] for item in listing["items"]] == [first["entity_id"]]


def test_sync_pull_content_is_isolated_per_realm(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    create_template(client, headers)
    create_text_document(client, headers)

    other_pull = client.post("/api/v1/sync/pull", headers=other_headers, json={}).json()
    assert other_pull["templates"] == []
    assert other_pull["documents"] == []
    assert other_pull["removed_template_ids"] == []
    assert other_pull["removed_document_ids"] == []


def test_sync_push_templates_create_update_delete(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    operations = [
        {
            "idempotency_key": "tpl-create",
            "entity_type": "template",
            "operation": "create",
            "payload": {
                "name": "Aviso offline",
                "kind": "text",
                "text": "Creado sin conexión",
            },
        },
        {
            "idempotency_key": "tpl-descriptor",
            "entity_type": "template",
            "operation": "create",
            "payload": {"name": "Descriptor offline", "kind": "file_descriptor"},
        },
        {
            "idempotency_key": "tpl-invalid",
            "entity_type": "template",
            "operation": "create",
            "payload": {"name": "Invalida", "kind": "text"},
        },
    ]
    pushed = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": operations},
    )
    assert pushed.status_code == 200, pushed.text
    results = pushed.json()["results"]
    assert [result["status"] for result in results] == ["synced", "synced", "conflict"]
    assert results[0]["entity_id"] is not None
    assert results[1]["entity_id"] is not None
    assert results[2]["error"]["code"] == "VALIDATION_ERROR"

    template_id = results[0]["entity_id"]
    updated = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": "tpl-update",
                    "entity_type": "template",
                    "operation": "update",
                    "entity_id": template_id,
                    "payload": {"name": "Aviso editado", "text": "Texto nuevo"},
                }
            ]
        },
    ).json()["results"][0]
    assert updated["status"] == "synced"
    assert updated["entity_id"] == template_id
    detail = client.get(f"/api/v1/templates/{template_id}", headers=headers).json()
    assert detail["name"] == "Aviso editado"
    assert detail["text"] == "Texto nuevo"

    removed = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": "tpl-delete",
                    "entity_type": "template",
                    "operation": "delete",
                    "entity_id": template_id,
                }
            ]
        },
    ).json()["results"][0]
    assert removed["status"] == "synced"
    assert client.get(f"/api/v1/templates/{template_id}", headers=headers).status_code == 404

    stale_update = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": "tpl-update-deleted",
                    "entity_type": "template",
                    "operation": "update",
                    "entity_id": template_id,
                    "payload": {"name": "Resucitar"},
                }
            ]
        },
    ).json()["results"][0]
    assert stale_update["status"] == "conflict"
    assert stale_update["error"]["code"] == "NOT_FOUND"


def test_sync_push_documents_text_only(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    operations = [
        {
            "idempotency_key": "doc-create",
            "entity_type": "document",
            "operation": "create",
            "payload": {
                "name": "Contrato offline",
                "kind": "text",
                "text": "Cláusula 1",
                "expiry_date": "2027-01-31",
            },
        },
        {
            "idempotency_key": "doc-file-conflict",
            "entity_type": "document",
            "operation": "create",
            "payload": {"name": "Archivo offline", "kind": "file"},
        },
    ]
    results = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": operations},
    ).json()["results"]
    assert [result["status"] for result in results] == ["synced", "conflict"]
    document_id = results[0]["entity_id"]
    assert document_id is not None
    assert results[1]["error"]["code"] == "VALIDATION_ERROR"

    detail = client.get(f"/api/v1/documents/{document_id}", headers=headers).json()
    assert detail["name"] == "Contrato offline"
    assert detail["text"] == "Cláusula 1"
    assert detail["expiry_date"] == "2027-01-31"
    assert detail["kind"] == "text"

    updated = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": "doc-update",
                    "entity_type": "document",
                    "operation": "update",
                    "entity_id": document_id,
                    "payload": {"name": "Contrato editado", "text": "Cláusula 2"},
                }
            ]
        },
    ).json()["results"][0]
    assert updated["status"] == "synced"
    detail = client.get(f"/api/v1/documents/{document_id}", headers=headers).json()
    assert detail["text"] == "Cláusula 2"

    removed = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": "doc-delete",
                    "entity_type": "document",
                    "operation": "delete",
                    "entity_id": document_id,
                }
            ]
        },
    ).json()["results"][0]
    assert removed["status"] == "synced"
    assert client.get(f"/api/v1/documents/{document_id}", headers=headers).status_code == 404

    row = db_session.get(Document, document_id)
    assert row is not None
    assert row.deleted_at is not None


def test_sync_push_document_rejects_foreign_tenant(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    foreign_tenant = create_tenant(client, other_headers)

    result = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": "doc-foreign-tenant",
                    "entity_type": "document",
                    "operation": "create",
                    "payload": {
                        "name": "Ajeno",
                        "kind": "text",
                        "tenant_id": foreign_tenant["id"],
                    },
                }
            ]
        },
    ).json()["results"][0]
    assert result["status"] == "conflict"
    assert result["error"]["code"] == "NOT_FOUND"


def test_sync_push_content_idempotent_and_rbac(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    collaborator = add_collaborator(client, headers)
    collaborator_headers = bearer(collaborator["access_token"])
    key = "tpl-idem-1"
    operation = {
        "idempotency_key": key,
        "entity_type": "template",
        "operation": "create",
        "payload": {"name": "Idempotente", "kind": "text", "text": "Una sola vez"},
    }
    first = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [operation]},
    ).json()["results"][0]
    second = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [operation]},
    ).json()["results"][0]
    assert first["status"] == "synced"
    assert second["status"] == "synced"
    assert second["entity_id"] == first["entity_id"]
    listing = client.get("/api/v1/templates", headers=headers).json()
    assert listing["total"] == 1

    collab_pull = client.post("/api/v1/sync/pull", headers=collaborator_headers, json={})
    assert collab_pull.status_code == 200
    assert len(collab_pull.json()["templates"]) == 1

    assert client.post("/api/v1/sync/pull", json={}).status_code == 401
    assert client.post("/api/v1/sync/push", json={"operations": [operation]}).status_code == 401
