from datetime import UTC, datetime, timedelta

from sqlalchemy.orm import Session

from app.models.template import Template
from tests.helpers import (
    add_collaborator,
    bearer,
    create_owner_realm,
    signup_owner,
)


def create_template(client, headers: dict[str, str], **overrides) -> dict:
    payload = {"name": "Plantilla de aviso", "text": "Estimado inquilino..."}
    payload.update(overrides)
    response = client.post("/api/v1/templates", headers=headers, json=payload)
    assert response.status_code == 201, response.text
    return response.json()


def test_templates_crud_and_filters(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    created = create_template(
        client,
        headers,
        description="Aviso de vencimiento",
        kind="text",
    )
    assert created["name"] == "Plantilla de aviso"
    assert created["description"] == "Aviso de vencimiento"
    assert created["kind"] == "text"
    assert created["text"] == "Estimado inquilino..."
    assert created["realm_id"] > 0
    assert created["created_at"].endswith("Z")
    assert created["updated_at"].endswith("Z")

    descriptor = create_template(
        client,
        headers,
        name="Ficha de descriptor",
        kind="file_descriptor",
        text=None,
    )
    assert descriptor["kind"] == "file_descriptor"
    assert descriptor["text"] is None

    fetched = client.get(f"/api/v1/templates/{created['id']}", headers=headers)
    assert fetched.status_code == 200
    assert fetched.json()["id"] == created["id"]

    patched = client.patch(
        f"/api/v1/templates/{created['id']}",
        headers=headers,
        json={"name": "Aviso editado", "text": "Nuevo texto", "description": None},
    )
    assert patched.status_code == 200, patched.text
    body = patched.json()
    assert body["name"] == "Aviso editado"
    assert body["text"] == "Nuevo texto"
    assert body["description"] is None

    listing = client.get("/api/v1/templates", headers=headers).json()
    assert listing["total"] == 2
    assert [item["id"] for item in listing["items"]] == [created["id"], descriptor["id"]]
    assert listing["limit"] == 50
    assert listing["offset"] == 0

    by_kind = client.get("/api/v1/templates?kind=file_descriptor", headers=headers).json()
    assert [item["id"] for item in by_kind["items"]] == [descriptor["id"]]

    by_query = client.get("/api/v1/templates?q=editado", headers=headers).json()
    assert [item["id"] for item in by_query["items"]] == [created["id"]]

    paged = client.get("/api/v1/templates?limit=1&offset=1", headers=headers).json()
    assert paged["total"] == 2
    assert [item["id"] for item in paged["items"]] == [descriptor["id"]]

    template_row = db_session.get(Template, created["id"])
    assert template_row is not None
    template_row.updated_at = datetime.now(UTC) - timedelta(days=10)
    db_session.commit()
    since = (datetime.now(UTC) - timedelta(days=3)).isoformat().replace("+00:00", "Z")
    delta = client.get(f"/api/v1/templates?updated_since={since}", headers=headers).json()
    assert [item["id"] for item in delta["items"]] == [descriptor["id"]]


def test_template_validation_rules(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    for payload in (
        {"name": "Sin texto", "kind": "text"},
        {"name": "Texto vacío", "kind": "text", "text": "   "},
        {"name": "Tipo inválido", "kind": "otro", "text": "x"},
        {"name": ""},
    ):
        response = client.post("/api/v1/templates", headers=headers, json=payload)
        assert response.status_code == 422, response.text
        assert response.json()["error"]["code"] == "VALIDATION_ERROR"

    descriptor = create_template(
        client,
        headers,
        name="Descriptor",
        kind="file_descriptor",
        text=None,
    )
    switch = client.patch(
        f"/api/v1/templates/{descriptor['id']}",
        headers=headers,
        json={"kind": "text"},
    )
    assert switch.status_code == 422
    assert switch.json()["error"]["code"] == "VALIDATION_ERROR"

    clear_text = client.patch(
        f"/api/v1/templates/{descriptor['id']}",
        headers=headers,
        json={"kind": "text", "text": None},
    )
    assert clear_text.status_code == 422

    null_name = client.patch(
        f"/api/v1/templates/{descriptor['id']}",
        headers=headers,
        json={"name": None},
    )
    assert null_name.status_code == 422

    missing = client.get("/api/v1/templates/999999", headers=headers)
    assert missing.status_code == 404
    assert missing.json()["error"]["code"] == "NOT_FOUND"


def test_template_soft_delete_hides_from_all_endpoints(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    template = create_template(client, headers)

    deleted = client.delete(f"/api/v1/templates/{template['id']}", headers=headers)
    assert deleted.status_code == 204

    assert client.get(f"/api/v1/templates/{template['id']}", headers=headers).status_code == 404
    patch = client.patch(
        f"/api/v1/templates/{template['id']}",
        headers=headers,
        json={"name": "Fantasma"},
    )
    assert patch.status_code == 404
    assert client.delete(f"/api/v1/templates/{template['id']}", headers=headers).status_code == 404
    listing = client.get("/api/v1/templates", headers=headers).json()
    assert listing["total"] == 0
    assert listing["items"] == []


def test_templates_rbac_and_realm_isolation(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    collaborator = add_collaborator(client, headers)
    collaborator_headers = bearer(collaborator["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])

    template = create_template(client, collaborator_headers)
    assert client.get("/api/v1/templates", headers=collaborator_headers).status_code == 200
    assert (
        client.patch(
            f"/api/v1/templates/{template['id']}",
            headers=collaborator_headers,
            json={"name": "Colaboradora"},
        ).status_code
        == 200
    )

    assert client.get("/api/v1/templates").status_code == 401
    assert client.post("/api/v1/templates", json={"name": "x", "text": "y"}).status_code == 401
    assert client.get(f"/api/v1/templates/{template['id']}").status_code == 401
    assert (
        client.patch(f"/api/v1/templates/{template['id']}", json={"name": "x"}).status_code
        == 401
    )
    assert client.delete(f"/api/v1/templates/{template['id']}").status_code == 401

    assert client.get("/api/v1/templates", headers=other_headers).json()["items"] == []
    assert (
        client.get(f"/api/v1/templates/{template['id']}", headers=other_headers).status_code == 404
    )
    assert (
        client.patch(
            f"/api/v1/templates/{template['id']}",
            headers=other_headers,
            json={"name": "Ajena"},
        ).status_code
        == 404
    )
    assert (
        client.delete(f"/api/v1/templates/{template['id']}", headers=other_headers).status_code
        == 404
    )
    other_created = client.post(
        "/api/v1/templates",
        headers=other_headers,
        json={"name": "Propia", "text": "De otro realm"},
    )
    assert other_created.status_code == 201
    own_list = client.get("/api/v1/templates", headers=headers).json()
    assert [item["id"] for item in own_list["items"]] == [template["id"]]
