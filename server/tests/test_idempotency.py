import secrets

from sqlalchemy.orm import Session

from tests.helpers import bearer, create_owner_realm, signup_owner


def property_payload(**overrides) -> dict:
    payload = {"name": "Depto Centro", "type": "apartment", "price": "1500000"}
    payload.update(overrides)
    return payload


def lease_payload(**overrides) -> dict:
    payload = {"name": "Mensual", "number_of_terms": 12, "time_range": "months"}
    payload.update(overrides)
    return payload


def test_property_idempotency_key_replays_same_response(client) -> None:
    owner = signup_owner(client)
    headers = {**bearer(owner["access_token"]), "Idempotency-Key": secrets.token_hex(16)}

    first = client.post("/api/v1/properties", headers=headers, json=property_payload())
    assert first.status_code == 201, first.text
    second = client.post("/api/v1/properties", headers=headers, json=property_payload())
    assert second.status_code == 201, second.text

    assert second.json() == first.json()
    listing = client.get("/api/v1/properties", headers=headers).json()
    assert listing["total"] == 1


def test_property_different_keys_create_different_records(client) -> None:
    owner = signup_owner(client)
    auth = bearer(owner["access_token"])

    first = client.post(
        "/api/v1/properties",
        headers={**auth, "Idempotency-Key": secrets.token_hex(16)},
        json=property_payload(),
    )
    second = client.post(
        "/api/v1/properties",
        headers={**auth, "Idempotency-Key": secrets.token_hex(16)},
        json=property_payload(),
    )

    assert first.status_code == 201
    assert second.status_code == 201
    assert first.json()["id"] != second.json()["id"]
    assert client.get("/api/v1/properties", headers=auth).json()["total"] == 2


def test_idempotency_key_is_isolated_per_realm(client, db_session: Session) -> None:
    owner = signup_owner(client)
    first_headers = bearer(owner["access_token"])
    other = create_owner_realm(client, db_session)
    second_headers = bearer(other["access_token"])
    shared_key = secrets.token_hex(16)

    first = client.post(
        "/api/v1/properties",
        headers={**first_headers, "Idempotency-Key": shared_key},
        json=property_payload(name="Propia"),
    )
    second = client.post(
        "/api/v1/properties",
        headers={**second_headers, "Idempotency-Key": shared_key},
        json=property_payload(name="Ajena"),
    )

    assert first.status_code == 201
    assert second.status_code == 201
    assert second.json()["id"] != first.json()["id"]
    assert second.json()["name"] == "Ajena"
    assert client.get("/api/v1/properties", headers=first_headers).json()["total"] == 1
    assert client.get("/api/v1/properties", headers=second_headers).json()["total"] == 1


def test_idempotency_key_is_scoped_by_endpoint(client) -> None:
    owner = signup_owner(client)
    auth = bearer(owner["access_token"])
    shared_key = secrets.token_hex(16)

    property_response = client.post(
        "/api/v1/properties",
        headers={**auth, "Idempotency-Key": shared_key},
        json=property_payload(),
    )
    lease_response = client.post(
        "/api/v1/leases",
        headers={**auth, "Idempotency-Key": shared_key},
        json=lease_payload(),
    )

    assert property_response.status_code == 201
    assert lease_response.status_code == 201
    assert client.get("/api/v1/properties", headers=auth).json()["total"] == 1
    assert client.get("/api/v1/leases", headers=auth).json()["total"] == 1


def test_lease_idempotency_key_replays_same_response(client) -> None:
    owner = signup_owner(client)
    headers = {**bearer(owner["access_token"]), "Idempotency-Key": secrets.token_hex(16)}

    first = client.post("/api/v1/leases", headers=headers, json=lease_payload())
    second = client.post("/api/v1/leases", headers=headers, json=lease_payload())

    assert first.status_code == 201
    assert second.status_code == 201
    assert second.json() == first.json()
    assert client.get("/api/v1/leases", headers=headers).json()["total"] == 1


def test_blank_idempotency_key_is_ignored(client) -> None:
    owner = signup_owner(client)
    auth = bearer(owner["access_token"])
    headers = {**auth, "Idempotency-Key": "   "}

    first = client.post("/api/v1/properties", headers=headers, json=property_payload())
    second = client.post("/api/v1/properties", headers=headers, json=property_payload())
    assert first.status_code == 201
    assert second.status_code == 201
    assert client.get("/api/v1/properties", headers=auth).json()["total"] == 2


def test_idempotency_key_conflict_returns_409_across_endpoints(client) -> None:
    owner = signup_owner(client)
    auth = bearer(owner["access_token"])

    # 1. Properties
    prop_key = secrets.token_hex(16)
    prop_res = client.post(
        "/api/v1/properties",
        headers={**auth, "Idempotency-Key": prop_key},
        json=property_payload(name="Depto Uno", price="1500000"),
    )
    assert prop_res.status_code == 201, prop_res.text
    prop_conflict = client.post(
        "/api/v1/properties",
        headers={**auth, "Idempotency-Key": prop_key},
        json=property_payload(name="Depto Distinto", price="1900000"),
    )
    assert prop_conflict.status_code == 409
    assert prop_conflict.json()["error"]["code"] == "IDEMPOTENCY_KEY_CONFLICT"

    # 2. Leases
    lease_key = secrets.token_hex(16)
    lease_res = client.post(
        "/api/v1/leases",
        headers={**auth, "Idempotency-Key": lease_key},
        json=lease_payload(name="Contrato A"),
    )
    assert lease_res.status_code == 201, lease_res.text
    lease_conflict = client.post(
        "/api/v1/leases",
        headers={**auth, "Idempotency-Key": lease_key},
        json=lease_payload(name="Contrato B"),
    )
    assert lease_conflict.status_code == 409
    assert lease_conflict.json()["error"]["code"] == "IDEMPOTENCY_KEY_CONFLICT"

    # 3. Tenants
    tenant_key = secrets.token_hex(16)
    prop_id = prop_res.json()["id"]
    lease_id = lease_res.json()["id"]
    tenant_body = {
        "name": "Inquilino Uno",
        "lease_id": lease_id,
        "begin_date": "2026-01-01",
        "end_date": "2026-12-31",
        "properties": [{"property_id": prop_id, "rent": "1000000"}],
    }
    tenant_res = client.post(
        "/api/v1/tenants",
        headers={**auth, "Idempotency-Key": tenant_key},
        json=tenant_body,
    )
    assert tenant_res.status_code == 201, tenant_res.text
    tenant_conflict = client.post(
        "/api/v1/tenants",
        headers={**auth, "Idempotency-Key": tenant_key},
        json={**tenant_body, "name": "Inquilino Distinto"},
    )
    assert tenant_conflict.status_code == 409
    assert tenant_conflict.json()["error"]["code"] == "IDEMPOTENCY_KEY_CONFLICT"

    # 4. Deposits
    deposit_key = secrets.token_hex(16)
    tenant_id = tenant_res.json()["id"]
    deposit_body = {
        "kind": "entry",
        "amount": "500000",
        "date": "2026-01-05",
        "payment_type": "transfer",
    }
    deposit_res = client.post(
        f"/api/v1/tenants/{tenant_id}/deposits",
        headers={**auth, "Idempotency-Key": deposit_key},
        json=deposit_body,
    )
    assert deposit_res.status_code == 201, deposit_res.text
    deposit_conflict = client.post(
        f"/api/v1/tenants/{tenant_id}/deposits",
        headers={**auth, "Idempotency-Key": deposit_key},
        json={**deposit_body, "amount": "600000"},
    )
    assert deposit_conflict.status_code == 409
    assert deposit_conflict.json()["error"]["code"] == "IDEMPOTENCY_KEY_CONFLICT"

    # 5. Templates
    tpl_key = secrets.token_hex(16)
    tpl_res = client.post(
        "/api/v1/templates",
        headers={**auth, "Idempotency-Key": tpl_key},
        json={"name": "Plantilla A", "kind": "text", "text": "Hola"},
    )
    assert tpl_res.status_code == 201, tpl_res.text
    tpl_conflict = client.post(
        "/api/v1/templates",
        headers={**auth, "Idempotency-Key": tpl_key},
        json={"name": "Plantilla B", "kind": "text", "text": "Chau"},
    )
    assert tpl_conflict.status_code == 409
    assert tpl_conflict.json()["error"]["code"] == "IDEMPOTENCY_KEY_CONFLICT"

    # 6. Sync push (create & update)
    sync_create_key = secrets.token_hex(16)
    sync_create = client.post(
        "/api/v1/sync/push",
        headers=auth,
        json={
            "operations": [
                {
                    "idempotency_key": sync_create_key,
                    "entity_type": "property",
                    "operation": "create",
                    "payload": property_payload(name="Sync Uno"),
                }
            ]
        },
    )
    assert sync_create.status_code == 200, sync_create.text
    sync_prop_id = sync_create.json()["results"][0]["entity_id"]
    sync_create_conflict = client.post(
        "/api/v1/sync/push",
        headers=auth,
        json={
            "operations": [
                {
                    "idempotency_key": sync_create_key,
                    "entity_type": "property",
                    "operation": "create",
                    "payload": property_payload(name="Sync Distinto"),
                }
            ]
        },
    )
    assert sync_create_conflict.status_code == 200
    assert sync_create_conflict.json()["results"][0]["status"] == "conflict"
    assert sync_create_conflict.json()["results"][0]["error"]["code"] == "IDEMPOTENCY_KEY_CONFLICT"

    sync_update_key = secrets.token_hex(16)
    sync_update = client.post(
        "/api/v1/sync/push",
        headers=auth,
        json={
            "operations": [
                {
                    "idempotency_key": sync_update_key,
                    "entity_type": "property",
                    "operation": "update",
                    "entity_id": sync_prop_id,
                    "payload": {"name": "Sync Editado"},
                }
            ]
        },
    )
    assert sync_update.status_code == 200, sync_update.text
    sync_update_conflict = client.post(
        "/api/v1/sync/push",
        headers=auth,
        json={
            "operations": [
                {
                    "idempotency_key": sync_update_key,
                    "entity_type": "property",
                    "operation": "update",
                    "entity_id": sync_prop_id,
                    "payload": {"name": "Sync Editado Distinto"},
                }
            ]
        },
    )
    assert sync_update_conflict.status_code == 200
    assert sync_update_conflict.json()["results"][0]["status"] == "conflict"
    assert sync_update_conflict.json()["results"][0]["error"]["code"] == "IDEMPOTENCY_KEY_CONFLICT"
