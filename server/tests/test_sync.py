import secrets
from datetime import UTC, datetime, timedelta
from typing import cast

from sqlalchemy.dialects import postgresql
from sqlalchemy.orm import Session

from app.models.lease import Lease
from app.models.property import Property
from app.models.tenant import Tenant
from app.services.querying import lock_realm
from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner


def property_payload(**overrides) -> dict:
    payload = {"name": "Depto Sync", "type": "apartment", "price": "1000000"}
    payload.update(overrides)
    return payload


def lease_payload(**overrides) -> dict:
    payload = {"name": "Mensual", "number_of_terms": 12, "time_range": "months"}
    payload.update(overrides)
    return payload


def tenant_payload(lease_id: int, property_id: int, **overrides) -> dict:
    payload = {
        "name": "Inquilino Sync",
        "lease_id": lease_id,
        "begin_date": "2026-01-01",
        "end_date": "2026-06-30",
        "properties": [{"property_id": property_id, "rent": "1000000"}],
    }
    payload.update(overrides)
    return payload


def create_property(client, headers: dict[str, str], **overrides) -> dict:
    response = client.post(
        "/api/v1/properties",
        headers=headers,
        json=property_payload(**overrides),
    )
    assert response.status_code == 201, response.text
    return response.json()


def create_lease(client, headers: dict[str, str], **overrides) -> dict:
    response = client.post("/api/v1/leases", headers=headers, json=lease_payload(**overrides))
    assert response.status_code == 201, response.text
    return response.json()


def create_tenant(
    client,
    headers: dict[str, str],
    lease_id: int,
    property_id: int,
    **overrides,
) -> dict:
    response = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(lease_id, property_id, **overrides),
    )
    assert response.status_code == 201, response.text
    return response.json()


def test_sync_pull_returns_all_and_filters_since(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers, name="Viejo")
    old_property = create_property(client, headers, name="Vieja")
    new_property = create_property(client, headers, name="Reciente")
    tenant = create_tenant(client, headers, lease["id"], new_property["id"])

    now = datetime.now(UTC)
    old_lease = db_session.get(Lease, lease["id"])
    old_prop = db_session.get(Property, old_property["id"])
    assert old_lease is not None
    assert old_prop is not None
    old_lease.updated_at = now - timedelta(days=40)
    old_prop.updated_at = now - timedelta(days=30)
    db_session.commit()

    everything = client.post("/api/v1/sync/pull", headers=headers, json={})
    assert everything.status_code == 200, everything.text
    body = everything.json()
    assert body["server_time"].endswith("Z")
    assert [item["id"] for item in body["properties"]] == [old_property["id"], new_property["id"]]
    assert [item["id"] for item in body["leases"]] == [lease["id"]]
    assert [item["id"] for item in body["tenants"]] == [tenant["id"]]
    assert body["tenants"][0]["properties"][0]["property_id"] == new_property["id"]
    assert body["tenants"][0]["deposit_balance"] == "0.00"
    assert body["tenants"][0]["status"] == "active"

    since = (now - timedelta(days=10)).isoformat().replace("+00:00", "Z")
    delta = client.post("/api/v1/sync/pull", headers=headers, json={"since": since})
    assert delta.status_code == 200, delta.text
    delta_body = delta.json()
    assert [item["id"] for item in delta_body["properties"]] == [new_property["id"]]
    assert delta_body["leases"] == []
    assert [item["id"] for item in delta_body["tenants"]] == [tenant["id"]]

    future = (now + timedelta(days=1)).isoformat().replace("+00:00", "Z")
    empty = client.post("/api/v1/sync/pull", headers=headers, json={"since": future}).json()
    assert empty["properties"] == []
    assert empty["leases"] == []
    assert empty["tenants"] == []


def test_sync_pull_is_isolated_per_realm(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    create_property(client, headers)
    create_lease(client, headers)

    other_pull = client.post("/api/v1/sync/pull", headers=other_headers, json={}).json()
    assert other_pull["properties"] == []
    assert other_pull["leases"] == []
    assert other_pull["tenants"] == []


def test_sync_push_mixed_operations_with_conflict_does_not_abort_batch(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers, name="Asignada")
    to_delete = create_property(client, headers, name="Borrable")

    operations = [
        {
            "idempotency_key": secrets.token_hex(16),
            "entity_type": "property",
            "operation": "create",
            "payload": property_payload(name="Creada offline"),
        },
        {
            "idempotency_key": secrets.token_hex(16),
            "entity_type": "property",
            "operation": "update",
            "entity_id": 999999,
            "payload": {"name": "Fantasma"},
        },
        {
            "idempotency_key": secrets.token_hex(16),
            "entity_type": "tenant",
            "operation": "create",
            "payload": tenant_payload(lease["id"], property_["id"]),
        },
        {
            "idempotency_key": secrets.token_hex(16),
            "entity_type": "property",
            "operation": "update",
            "entity_id": property_["id"],
            "payload": {"name": "Renombrada"},
        },
        {
            "idempotency_key": secrets.token_hex(16),
            "entity_type": "property",
            "operation": "delete",
            "entity_id": to_delete["id"],
        },
        {
            "idempotency_key": secrets.token_hex(16),
            "entity_type": "lease",
            "operation": "update",
            "entity_id": lease["id"],
            "payload": {"name": "Mensual editado"},
        },
        {
            "idempotency_key": secrets.token_hex(16),
            "entity_type": "property",
            "operation": "delete",
            "entity_id": property_["id"],
        },
        {
            "idempotency_key": secrets.token_hex(16),
            "entity_type": "tenant",
            "operation": "create",
            "payload": tenant_payload(lease["id"], property_["id"]),
        },
    ]

    response = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": operations},
    )
    assert response.status_code == 200, response.text
    results = response.json()["results"]
    assert [result["idempotency_key"] for result in results] == [
        operation["idempotency_key"] for operation in operations
    ]
    assert [result["status"] for result in results] == [
        "synced",
        "conflict",
        "synced",
        "synced",
        "synced",
        "synced",
        "conflict",
        "conflict",
    ]
    assert results[1]["error"]["code"] == "NOT_FOUND"
    assert results[1]["entity_id"] is None
    assert results[6]["error"]["code"] == "CONFLICT_PROPERTY_IN_USE"
    assert results[7]["error"]["code"] == "CONFLICT_PROPERTY_OCCUPIED"
    assert results[0]["entity_id"] is not None
    assert results[2]["entity_id"] is not None
    assert results[3]["entity_id"] == property_["id"]
    assert results[4]["entity_id"] == to_delete["id"]

    properties = client.get("/api/v1/properties", headers=headers).json()
    names = [item["name"] for item in properties["items"]]
    assert "Renombrada" in names
    assert "Creada offline" in names
    assert "Borrable" not in names
    assert client.get(f"/api/v1/properties/{property_['id']}", headers=headers).json()[
        "name"
    ] == "Renombrada"
    leases = client.get("/api/v1/leases", headers=headers).json()
    assert leases["items"][0]["name"] == "Mensual editado"
    tenants = client.get("/api/v1/tenants", headers=headers).json()
    assert tenants["total"] == 1
    assert tenants["items"][0]["id"] == results[2]["entity_id"]


def test_sync_push_tenant_update_and_delete(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(client, headers, lease["id"], property_["id"])

    update = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "tenant",
                    "operation": "update",
                    "entity_id": tenant["id"],
                    "payload": {"name": "Editado offline", "discount": "5000"},
                }
            ]
        },
    )
    assert update.status_code == 200, update.text
    assert update.json()["results"][0]["status"] == "synced"
    detail = client.get(f"/api/v1/tenants/{tenant['id']}", headers=headers).json()
    assert detail["name"] == "Editado offline"
    assert detail["discount"] == "5000.00"

    remove = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "tenant",
                    "operation": "delete",
                    "entity_id": tenant["id"],
                }
            ]
        },
    )
    assert remove.status_code == 200, remove.text
    result = remove.json()["results"][0]
    assert result["status"] == "synced"
    assert result["entity_id"] == tenant["id"]
    assert client.get(f"/api/v1/tenants/{tenant['id']}", headers=headers).status_code == 404


def test_sync_push_repeated_create_key_does_not_duplicate(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    key = secrets.token_hex(16)
    operations = [
        {
            "idempotency_key": key,
            "entity_type": "property",
            "operation": "create",
            "payload": property_payload(name="Idempotente"),
        },
        {
            "idempotency_key": secrets.token_hex(16),
            "entity_type": "tenant",
            "operation": "create",
            "payload": tenant_payload(lease["id"], property_["id"]),
        },
    ]

    first = client.post("/api/v1/sync/push", headers=headers, json={"operations": operations})
    assert first.status_code == 200, first.text
    first_result = first.json()["results"][0]
    assert first_result["status"] == "synced"

    second = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [operations[0]]},
    )
    assert second.status_code == 200, second.text
    second_result = second.json()["results"][0]
    assert second_result["status"] == "synced"
    assert second_result["entity_id"] == first_result["entity_id"]
    listing = client.get("/api/v1/properties", headers=headers).json()
    assert [item["name"] for item in listing["items"]].count("Idempotente") == 1
    assert listing["total"] == 2


def test_sync_push_validates_payload_shape(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    for body in (
        {"operations": []},
        {
            "operations": [
                {
                    "idempotency_key": "k1",
                    "entity_type": "property",
                    "operation": "update",
                    "payload": {"name": "X"},
                }
            ]
        },
        {
            "operations": [
                {
                    "idempotency_key": "k1",
                    "entity_type": "property",
                    "operation": "delete",
                }
            ]
        },
        {
            "operations": [
                {
                    "idempotency_key": "k1",
                    "entity_type": "property",
                    "operation": "create",
                }
            ]
        },
        {
            "operations": [
                {
                    "idempotency_key": "k1",
                    "entity_type": "building",
                    "operation": "create",
                    "payload": {},
                }
            ]
        },
        {
            "operations": [
                {
                    "idempotency_key": "",
                    "entity_type": "property",
                    "operation": "create",
                    "payload": {},
                }
            ]
        },
    ):
        response = client.post("/api/v1/sync/push", headers=headers, json=body)
        assert response.status_code == 422, response.text
        assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_sync_requires_authentication(client) -> None:
    assert client.post("/api/v1/sync/pull", json={}).status_code == 401
    assert (
        client.post(
            "/api/v1/sync/push",
            json={
                "operations": [
                    {
                        "idempotency_key": "k1",
                        "entity_type": "property",
                        "operation": "create",
                        "payload": property_payload(),
                    }
                ]
            },
        ).status_code
        == 401
    )


def test_collaborator_can_use_sync(client) -> None:
    owner = signup_owner(client)
    collaborator = add_collaborator(client, bearer(owner["access_token"]))
    headers = bearer(collaborator["access_token"])

    push = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "property",
                    "operation": "create",
                    "payload": property_payload(name="Desde colaborador"),
                }
            ]
        },
    )
    assert push.status_code == 200, push.text
    assert push.json()["results"][0]["status"] == "synced"
    pull = client.post("/api/v1/sync/pull", headers=headers, json={}).json()
    assert [item["name"] for item in pull["properties"]] == ["Desde colaborador"]


def test_sync_pull_and_lists_apply_overlap_window(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    now = datetime.now(UTC)
    lease = create_lease(client, headers)
    recent_property = create_property(client, headers, name="Cercana")
    old_property = create_property(client, headers, name="Lejana")
    tenant = create_tenant(client, headers, lease["id"], recent_property["id"])

    old_lease = db_session.get(Lease, lease["id"])
    recent_prop = db_session.get(Property, recent_property["id"])
    old_prop = db_session.get(Property, old_property["id"])
    stored_tenant = db_session.get(Tenant, tenant["id"])
    assert old_lease is not None
    assert recent_prop is not None
    assert old_prop is not None
    assert stored_tenant is not None
    update_time = now - timedelta(seconds=30)
    old_lease.updated_at = update_time
    recent_prop.updated_at = update_time
    old_prop.updated_at = now - timedelta(seconds=120)
    stored_tenant.updated_at = update_time
    db_session.commit()

    since = now.isoformat().replace("+00:00", "Z")
    pull = client.post("/api/v1/sync/pull", headers=headers, json={"since": since})
    assert pull.status_code == 200, pull.text
    body = pull.json()
    assert [item["id"] for item in body["properties"]] == [recent_property["id"]]
    assert [item["id"] for item in body["leases"]] == [lease["id"]]
    assert [item["id"] for item in body["tenants"]] == [tenant["id"]]

    properties = client.get(
        f"/api/v1/properties?updated_since={since}",
        headers=headers,
    ).json()
    assert [item["id"] for item in properties["items"]] == [recent_property["id"]]
    leases = client.get(f"/api/v1/leases?updated_since={since}", headers=headers).json()
    assert [item["id"] for item in leases["items"]] == [lease["id"]]
    tenants = client.get(f"/api/v1/tenants?updated_since={since}", headers=headers).json()
    assert [item["id"] for item in tenants["items"]] == [tenant["id"]]


def test_sync_push_update_is_idempotent_and_preserves_later_edits(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(client, headers, lease["id"], property_["id"])

    property_key = secrets.token_hex(16)
    property_op = {
        "idempotency_key": property_key,
        "entity_type": "property",
        "operation": "update",
        "entity_id": property_["id"],
        "payload": {"name": "Offline P"},
    }
    first = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [property_op]},
    )
    assert first.status_code == 200, first.text
    assert first.json()["results"][0]["entity_id"] == property_["id"]
    later_property = client.patch(
        f"/api/v1/properties/{property_['id']}",
        headers=headers,
        json={"name": "Edición posterior"},
    )
    assert later_property.status_code == 200, later_property.text
    retry = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [property_op]},
    )
    assert retry.status_code == 200, retry.text
    assert retry.json()["results"][0]["status"] == "synced"
    assert retry.json()["results"][0]["entity_id"] == property_["id"]
    assert client.get(f"/api/v1/properties/{property_['id']}", headers=headers).json()[
        "name"
    ] == "Edición posterior"

    lease_key = secrets.token_hex(16)
    lease_op = {
        "idempotency_key": lease_key,
        "entity_type": "lease",
        "operation": "update",
        "entity_id": lease["id"],
        "payload": {"name": "Offline L"},
    }
    first_lease = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [lease_op]},
    )
    assert first_lease.status_code == 200, first_lease.text
    assert first_lease.json()["results"][0]["entity_id"] == lease["id"]
    later_lease = client.patch(
        f"/api/v1/leases/{lease['id']}",
        headers=headers,
        json={"name": "Edición posterior L"},
    )
    assert later_lease.status_code == 200, later_lease.text
    retry_lease = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [lease_op]},
    )
    assert retry_lease.status_code == 200, retry_lease.text
    assert retry_lease.json()["results"][0]["status"] == "synced"
    assert retry_lease.json()["results"][0]["entity_id"] == lease["id"]
    assert client.get(f"/api/v1/leases/{lease['id']}", headers=headers).json()[
        "name"
    ] == "Edición posterior L"

    tenant_key = secrets.token_hex(16)
    tenant_op = {
        "idempotency_key": tenant_key,
        "entity_type": "tenant",
        "operation": "update",
        "entity_id": tenant["id"],
        "payload": {"name": "Offline T", "discount": "5000"},
    }
    first_tenant = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [tenant_op]},
    )
    assert first_tenant.status_code == 200, first_tenant.text
    assert first_tenant.json()["results"][0]["entity_id"] == tenant["id"]
    later_tenant = client.patch(
        f"/api/v1/tenants/{tenant['id']}",
        headers=headers,
        json={"name": "Edición posterior T", "discount": "9000"},
    )
    assert later_tenant.status_code == 200, later_tenant.text
    retry_tenant = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [tenant_op]},
    )
    assert retry_tenant.status_code == 200, retry_tenant.text
    assert retry_tenant.json()["results"][0]["status"] == "synced"
    assert retry_tenant.json()["results"][0]["entity_id"] == tenant["id"]
    detail = client.get(f"/api/v1/tenants/{tenant['id']}", headers=headers).json()
    assert detail["name"] == "Edición posterior T"
    assert detail["discount"] == "9000.00"


def test_sync_pull_reports_removed_tenants_after_api_delete(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(client, headers, lease["id"], property_["id"])

    initial = client.post("/api/v1/sync/pull", headers=headers, json={}).json()
    assert [item["id"] for item in initial["tenants"]] == [tenant["id"]]
    assert initial["removed_tenant_ids"] == []

    before_delete = (datetime.now(UTC) - timedelta(minutes=5)).isoformat().replace(
        "+00:00",
        "Z",
    )
    deleted = client.delete(f"/api/v1/tenants/{tenant['id']}", headers=headers)
    assert deleted.status_code == 204, deleted.text

    delta = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": before_delete},
    ).json()
    assert delta["tenants"] == []
    assert delta["removed_tenant_ids"] == [tenant["id"]]

    full = client.post("/api/v1/sync/pull", headers=headers, json={}).json()
    assert full["tenants"] == []
    assert full["removed_tenant_ids"] == [tenant["id"]]

    future = (datetime.now(UTC) + timedelta(days=1)).isoformat().replace("+00:00", "Z")
    empty = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": future},
    ).json()
    assert empty["removed_tenant_ids"] == []


def test_sync_push_tenant_delete_emits_tombstone(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(client, headers, lease["id"], property_["id"])

    before_delete = (datetime.now(UTC) - timedelta(minutes=5)).isoformat().replace(
        "+00:00",
        "Z",
    )
    remove = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "tenant",
                    "operation": "delete",
                    "entity_id": tenant["id"],
                }
            ]
        },
    )
    assert remove.status_code == 200, remove.text
    assert remove.json()["results"][0]["status"] == "synced"

    pull = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": before_delete},
    ).json()
    assert pull["tenants"] == []
    assert pull["removed_tenant_ids"] == [tenant["id"]]


def test_sync_pull_reflects_push_after_previous_server_time(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers, name="Inicial")

    initial = client.post("/api/v1/sync/pull", headers=headers, json={}).json()
    since = initial["server_time"]

    push = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "property",
                    "operation": "update",
                    "entity_id": property_["id"],
                    "payload": {"name": "Editada en medio"},
                },
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "property",
                    "operation": "create",
                    "payload": property_payload(name="Creada en medio"),
                },
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "lease",
                    "operation": "update",
                    "entity_id": lease["id"],
                    "payload": {"name": "Plantilla en medio"},
                },
            ]
        },
    )
    assert push.status_code == 200, push.text
    assert [result["status"] for result in push.json()["results"]] == [
        "synced",
        "synced",
        "synced",
    ]

    delta = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": since},
    ).json()
    property_names = [item["name"] for item in delta["properties"]]
    assert "Editada en medio" in property_names
    assert "Creada en medio" in property_names
    assert [item["name"] for item in delta["leases"]] == ["Plantilla en medio"]


def test_sync_pull_reports_removed_properties_and_leases_after_api_delete(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)

    initial = client.post("/api/v1/sync/pull", headers=headers, json={}).json()
    assert [item["id"] for item in initial["properties"]] == [property_["id"]]
    assert [item["id"] for item in initial["leases"]] == [lease["id"]]
    assert initial["removed_property_ids"] == []
    assert initial["removed_lease_ids"] == []

    before_delete = (datetime.now(UTC) - timedelta(minutes=5)).isoformat().replace(
        "+00:00",
        "Z",
    )
    deleted_property = client.delete(
        f"/api/v1/properties/{property_['id']}",
        headers=headers,
    )
    assert deleted_property.status_code == 204, deleted_property.text
    deleted_lease = client.delete(f"/api/v1/leases/{lease['id']}", headers=headers)
    assert deleted_lease.status_code == 204, deleted_lease.text

    delta = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": before_delete},
    ).json()
    assert delta["properties"] == []
    assert delta["leases"] == []
    assert delta["removed_property_ids"] == [property_["id"]]
    assert delta["removed_lease_ids"] == [lease["id"]]

    full = client.post("/api/v1/sync/pull", headers=headers, json={}).json()
    assert full["properties"] == []
    assert full["leases"] == []
    assert full["removed_property_ids"] == [property_["id"]]
    assert full["removed_lease_ids"] == [lease["id"]]

    future = (datetime.now(UTC) + timedelta(days=1)).isoformat().replace("+00:00", "Z")
    empty = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": future},
    ).json()
    assert empty["removed_property_ids"] == []
    assert empty["removed_lease_ids"] == []


def test_sync_push_property_and_lease_delete_emits_tombstones(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)

    before_delete = (datetime.now(UTC) - timedelta(minutes=5)).isoformat().replace(
        "+00:00",
        "Z",
    )
    remove = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "property",
                    "operation": "delete",
                    "entity_id": property_["id"],
                },
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "lease",
                    "operation": "delete",
                    "entity_id": lease["id"],
                },
            ]
        },
    )
    assert remove.status_code == 200, remove.text
    assert [result["status"] for result in remove.json()["results"]] == [
        "synced",
        "synced",
    ]

    pull = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": before_delete},
    ).json()
    assert pull["properties"] == []
    assert pull["leases"] == []
    assert pull["removed_property_ids"] == [property_["id"]]
    assert pull["removed_lease_ids"] == [lease["id"]]


def test_sync_push_chained_create_and_update_are_idempotent(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    create_key = secrets.token_hex(16)
    create_op = {
        "idempotency_key": create_key,
        "entity_type": "property",
        "operation": "create",
        "payload": property_payload(name="Cadena"),
    }
    created = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [create_op]},
    )
    assert created.status_code == 200, created.text
    entity_id = created.json()["results"][0]["entity_id"]
    assert entity_id is not None

    update_key = secrets.token_hex(16)
    update_op = {
        "idempotency_key": update_key,
        "entity_type": "property",
        "operation": "update",
        "entity_id": entity_id,
        "payload": {"name": "Cadena editada"},
    }
    updated = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [update_op]},
    )
    assert updated.status_code == 200, updated.text
    assert updated.json()["results"][0]["status"] == "synced"
    assert updated.json()["results"][0]["entity_id"] == entity_id

    replay = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={"operations": [create_op, update_op]},
    )
    assert replay.status_code == 200, replay.text
    assert [result["status"] for result in replay.json()["results"]] == [
        "synced",
        "synced",
    ]
    assert [result["entity_id"] for result in replay.json()["results"]] == [
        entity_id,
        entity_id,
    ]
    detail = client.get(f"/api/v1/properties/{entity_id}", headers=headers).json()
    assert detail["name"] == "Cadena editada"
    listing = client.get("/api/v1/properties", headers=headers).json()
    assert listing["total"] == 1


def test_sync_pull_excludes_reused_live_ids_from_removed_ids(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(client, headers, lease["id"], property_["id"])

    before_delete = (datetime.now(UTC) - timedelta(minutes=5)).isoformat().replace(
        "+00:00",
        "Z",
    )
    assert (
        client.delete(f"/api/v1/tenants/{tenant['id']}", headers=headers).status_code
        == 204
    )
    assert (
        client.delete(f"/api/v1/properties/{property_['id']}", headers=headers).status_code
        == 204
    )
    assert (
        client.delete(f"/api/v1/leases/{lease['id']}", headers=headers).status_code
        == 204
    )

    new_lease = create_lease(client, headers, name="Reutilizado L")
    new_property = create_property(client, headers, name="Reutilizada P")
    new_tenant = create_tenant(client, headers, new_lease["id"], new_property["id"])

    assert new_lease["id"] == lease["id"]
    assert new_property["id"] == property_["id"]
    assert new_tenant["id"] == tenant["id"]

    pull = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": before_delete},
    )
    assert pull.status_code == 200, pull.text
    body = pull.json()
    assert [item["id"] for item in body["properties"]] == [new_property["id"]]
    assert [item["id"] for item in body["leases"]] == [new_lease["id"]]
    assert [item["id"] for item in body["tenants"]] == [new_tenant["id"]]
    assert body["removed_property_ids"] == []
    assert body["removed_lease_ids"] == []
    assert body["removed_tenant_ids"] == []


def test_sync_push_stale_tenant_delete_does_not_delete_reused_id(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    old_tenant = create_tenant(client, headers, lease["id"], property_["id"], name="Viejo")
    assert (
        client.delete(f"/api/v1/tenants/{old_tenant['id']}", headers=headers).status_code
        == 204
    )
    new_tenant = create_tenant(client, headers, lease["id"], property_["id"], name="Nuevo")
    assert new_tenant["id"] == old_tenant["id"]

    stale_delete = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "tenant",
                    "operation": "delete",
                    "entity_id": old_tenant["id"],
                    "payload": {
                        "created_at": old_tenant["created_at"],
                        "updated_at": old_tenant["updated_at"],
                    },
                }
            ]
        },
    )
    assert stale_delete.status_code == 200, stale_delete.text
    stale_result = stale_delete.json()["results"][0]
    assert stale_result["status"] == "conflict"
    assert stale_result["error"]["code"] == "CONFLICT_STALE_DELETE"
    live = client.get(f"/api/v1/tenants/{new_tenant['id']}", headers=headers)
    assert live.status_code == 200
    assert live.json()["name"] == "Nuevo"

    correct_delete = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "tenant",
                    "operation": "delete",
                    "entity_id": new_tenant["id"],
                    "payload": {
                        "created_at": new_tenant["created_at"],
                        "updated_at": new_tenant["updated_at"],
                    },
                }
            ]
        },
    )
    assert correct_delete.status_code == 200, correct_delete.text
    correct_result = correct_delete.json()["results"][0]
    assert correct_result["status"] == "synced"
    assert correct_result["entity_id"] == new_tenant["id"]
    assert (
        client.get(f"/api/v1/tenants/{new_tenant['id']}", headers=headers).status_code == 404
    )

    retry_delete = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "tenant",
                    "operation": "delete",
                    "entity_id": new_tenant["id"],
                    "payload": {
                        "created_at": new_tenant["created_at"],
                        "updated_at": new_tenant["updated_at"],
                    },
                }
            ]
        },
    )
    assert retry_delete.status_code == 200, retry_delete.text
    assert retry_delete.json()["results"][0]["status"] == "synced"


def test_sync_push_stale_property_delete_does_not_delete_reused_id(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    old_property = create_property(client, headers, name="Vieja")
    assert (
        client.delete(f"/api/v1/properties/{old_property['id']}", headers=headers).status_code
        == 204
    )
    new_property = create_property(client, headers, name="Nueva")
    assert new_property["id"] == old_property["id"]

    stale_delete = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "property",
                    "operation": "delete",
                    "entity_id": old_property["id"],
                    "payload": {
                        "created_at": old_property["created_at"],
                        "updated_at": old_property["updated_at"],
                    },
                }
            ]
        },
    )
    assert stale_delete.status_code == 200, stale_delete.text
    stale_result = stale_delete.json()["results"][0]
    assert stale_result["status"] == "conflict"
    assert stale_result["error"]["code"] == "CONFLICT_STALE_DELETE"
    live = client.get(f"/api/v1/properties/{new_property['id']}", headers=headers)
    assert live.status_code == 200
    assert live.json()["name"] == "Nueva"

    missing_created_at = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "property",
                    "operation": "delete",
                    "entity_id": new_property["id"],
                    "payload": {"name": "Nueva"},
                }
            ]
        },
    )
    assert missing_created_at.status_code == 200, missing_created_at.text
    missing_result = missing_created_at.json()["results"][0]
    assert missing_result["status"] == "conflict"
    assert missing_result["error"]["code"] == "CONFLICT_STALE_DELETE"
    assert (
        client.get(f"/api/v1/properties/{new_property['id']}", headers=headers).status_code
        == 200
    )

    correct_delete = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "property",
                    "operation": "delete",
                    "entity_id": new_property["id"],
                    "payload": {
                        "created_at": new_property["created_at"],
                        "updated_at": new_property["updated_at"],
                    },
                }
            ]
        },
    )
    assert correct_delete.status_code == 200, correct_delete.text
    correct_result = correct_delete.json()["results"][0]
    assert correct_result["status"] == "synced"
    assert correct_result["entity_id"] == new_property["id"]
    assert (
        client.get(f"/api/v1/properties/{new_property['id']}", headers=headers).status_code
        == 404
    )


def test_sync_push_stale_lease_delete_does_not_delete_reused_id(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    old_lease = create_lease(client, headers, name="Viejo")
    assert client.delete(f"/api/v1/leases/{old_lease['id']}", headers=headers).status_code == 204
    new_lease = create_lease(client, headers, name="Nuevo")
    assert new_lease["id"] == old_lease["id"]

    stale_delete = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "lease",
                    "operation": "delete",
                    "entity_id": old_lease["id"],
                    "payload": {
                        "created_at": old_lease["created_at"],
                        "updated_at": old_lease["updated_at"],
                    },
                }
            ]
        },
    )
    assert stale_delete.status_code == 200, stale_delete.text
    stale_result = stale_delete.json()["results"][0]
    assert stale_result["status"] == "conflict"
    assert stale_result["error"]["code"] == "CONFLICT_STALE_DELETE"
    live = client.get(f"/api/v1/leases/{new_lease['id']}", headers=headers)
    assert live.status_code == 200
    assert live.json()["name"] == "Nuevo"

    correct_delete = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "lease",
                    "operation": "delete",
                    "entity_id": new_lease["id"],
                    "payload": {
                        "created_at": new_lease["created_at"],
                        "updated_at": new_lease["updated_at"],
                    },
                }
            ]
        },
    )
    assert correct_delete.status_code == 200, correct_delete.text
    correct_result = correct_delete.json()["results"][0]
    assert correct_result["status"] == "synced"
    assert correct_result["entity_id"] == new_lease["id"]
    assert client.get(f"/api/v1/leases/{new_lease['id']}", headers=headers).status_code == 404


def test_lock_realm_uses_for_update_on_postgresql() -> None:
    class _Recorder:
        statement = None

        def execute(self, statement):
            self.statement = statement

    recorder = _Recorder()
    lock_realm(cast(Session, recorder), 7)
    assert recorder.statement is not None
    sql = str(recorder.statement.compile(dialect=postgresql.dialect()))
    assert "FOR UPDATE" in sql


def test_sync_pull_includes_properties_whose_occupancy_changed_via_tenant_mutations(
    client,
    db_session: Session,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    prop1 = create_property(client, headers, name="Depto 101")
    prop2 = create_property(client, headers, name="Depto 102")

    now = datetime.now(UTC)
    today = now.date()
    begin_date = (today - timedelta(days=5)).isoformat()
    end_date = (today + timedelta(days=60)).isoformat()

    def _backdate_properties() -> str:
        db_session.expire_all()
        for prop_id in (prop1["id"], prop2["id"]):
            stored = db_session.get(Property, prop_id)
            assert stored is not None
            stored.updated_at = now - timedelta(days=2)
        db_session.commit()
        return (now - timedelta(hours=1)).isoformat().replace("+00:00", "Z")

    since = _backdate_properties()
    empty_delta = client.post("/api/v1/sync/pull", headers=headers, json={"since": since}).json()
    assert empty_delta["properties"] == []

    # 1) create_tenant asignando prop1 -> prop1 aparece en delta con status="occupied"
    tenant = create_tenant(
        client,
        headers,
        lease["id"],
        prop1["id"],
        begin_date=begin_date,
        end_date=end_date,
    )
    after_create = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": since},
    ).json()
    assert {item["id"]: item["status"] for item in after_create["properties"]} == {
        prop1["id"]: "occupied",
    }

    # 2) update_tenant moviendo de prop1 a prop2 -> ambas aparecen con su nuevo status
    since = _backdate_properties()
    moved = client.patch(
        f"/api/v1/tenants/{tenant['id']}",
        headers=headers,
        json={"properties": [{"property_id": prop2["id"], "rent": "1200000"}]},
    )
    assert moved.status_code == 200, moved.text
    after_move = client.post("/api/v1/sync/pull", headers=headers, json={"since": since}).json()
    assert {item["id"]: item["status"] for item in after_move["properties"]} == {
        prop1["id"]: "vacant",
        prop2["id"]: "occupied",
    }

    # 3) terminate_tenant sobre prop2 -> prop2 aparece en delta con status="vacant"
    since = _backdate_properties()
    terminated = client.post(
        f"/api/v1/tenants/{tenant['id']}/terminate",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"termination_date": today.isoformat()},
    )
    assert terminated.status_code == 200, terminated.text
    after_terminate = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": since},
    ).json()
    assert {item["id"]: item["status"] for item in after_terminate["properties"]} == {
        prop2["id"]: "vacant",
    }

    # 4) delete_tenant sobre prop1 -> prop1 vuelve a aparecer con status="vacant"
    tenant2 = create_tenant(
        client,
        headers,
        lease["id"],
        prop1["id"],
        name="Inquilino Temporal",
        begin_date=begin_date,
        end_date=end_date,
    )
    since = _backdate_properties()
    deleted = client.delete(f"/api/v1/tenants/{tenant2['id']}", headers=headers)
    assert deleted.status_code == 204, deleted.text
    after_delete = client.post(
        "/api/v1/sync/pull",
        headers=headers,
        json={"since": since},
    ).json()
    assert {item["id"]: item["status"] for item in after_delete["properties"]} == {
        prop1["id"]: "vacant",
    }
    assert tenant2["id"] in after_delete["removed_tenant_ids"]


def test_sync_pull_and_push_preserve_property_hierarchy(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    building = create_property(client, headers, name="Edificio Sync", type="building")
    child = create_property(
        client,
        headers,
        name="Depto 101",
        type="apartment",
        parent_id=building["id"],
        floor="1",
    )

    push = client.post(
        "/api/v1/sync/push",
        headers=headers,
        json={
            "operations": [
                {
                    "idempotency_key": secrets.token_hex(16),
                    "entity_type": "property",
                    "operation": "create",
                    "payload": {
                        "name": "Depto 202",
                        "type": "apartment",
                        "parent_id": building["id"],
                        "floor": "2",
                    },
                }
            ]
        },
    )
    assert push.status_code == 200, push.text
    assert push.json()["results"][0]["status"] == "synced"
    pushed_id = push.json()["results"][0]["entity_id"]

    pull = client.post("/api/v1/sync/pull", headers=headers, json={"since": None}).json()
    by_id = {item["id"]: item for item in pull["properties"]}
    assert by_id[building["id"]]["parent_id"] is None
    assert by_id[child["id"]]["parent_id"] == building["id"]
    assert by_id[child["id"]]["floor"] == "1"
    assert by_id[pushed_id]["parent_id"] == building["id"]
    assert by_id[pushed_id]["floor"] == "2"
    # El edificio padre aparece antes que sus unidades hijas en el listado del pull
    ids_in_order = [item["id"] for item in pull["properties"]]
    assert ids_in_order.index(building["id"]) < ids_in_order.index(child["id"])
    assert ids_in_order.index(building["id"]) < ids_in_order.index(pushed_id)
