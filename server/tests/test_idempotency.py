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
