from datetime import UTC, datetime, timedelta

import pytest
from sqlalchemy.orm import Session

from app.models.lease import Lease
from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner


def lease_payload(**overrides) -> dict:
    payload = {
        "name": "Alquiler mensual",
        "description": "Contrato de doce meses con renovación opcional",
        "number_of_terms": 12,
        "time_range": "months",
    }
    payload.update(overrides)
    return payload


def create_lease(client, headers: dict[str, str], **overrides) -> dict:
    response = client.post("/api/v1/leases", headers=headers, json=lease_payload(**overrides))
    assert response.status_code == 201, response.text
    return response.json()


def test_create_lease_applies_defaults(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    body = create_lease(client, headers)

    assert body["time_range"] == "months"
    assert body["number_of_terms"] == 12
    assert body["active"] is True
    assert body["auto_renew"] is False
    assert body["created_at"].endswith("Z")

    detail = client.get(f"/api/v1/leases/{body['id']}", headers=headers)
    assert detail.status_code == 200
    assert detail.json()["name"] == "Alquiler mensual"


@pytest.mark.parametrize(
    "payload",
    [
        {"time_range": "decades"},
        {"time_range": None},
        {"number_of_terms": 0},
        {"number_of_terms": 1201},
        {"number_of_terms": "doce"},
        {"name": ""},
        {"name": None},
    ],
)
def test_create_lease_rejects_invalid_payload(client, payload: dict) -> None:
    owner = signup_owner(client)
    response = client.post(
        "/api/v1/leases",
        headers=bearer(owner["access_token"]),
        json=lease_payload(**payload),
    )
    assert response.status_code == 422, response.text
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_list_leases_paginates_and_filters_active(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    create_lease(client, headers, name="Mensual activo", time_range="months", active=True)
    create_lease(client, headers, name="Anual inactivo", time_range="years", active=False)
    create_lease(client, headers, name="Semanal activo", time_range="weeks", active=True)

    listing = client.get("/api/v1/leases", headers=headers).json()
    assert listing["total"] == 3
    assert listing["limit"] == 50
    assert [item["name"] for item in listing["items"]] == [
        "Mensual activo",
        "Anual inactivo",
        "Semanal activo",
    ]

    page = client.get("/api/v1/leases?limit=2&offset=1", headers=headers).json()
    assert page["total"] == 3
    assert len(page["items"]) == 2
    assert page["items"][0]["name"] == "Anual inactivo"

    active = client.get("/api/v1/leases?active=true", headers=headers).json()
    assert active["total"] == 2
    inactive = client.get("/api/v1/leases?active=false", headers=headers).json()
    assert inactive["total"] == 1
    assert inactive["items"][0]["time_range"] == "years"

    assert client.get("/api/v1/leases?limit=0", headers=headers).status_code == 422
    assert client.get("/api/v1/leases?offset=-2", headers=headers).status_code == 422


def test_lease_detail_is_isolated_per_realm(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    created = create_lease(client, headers)
    url = f"/api/v1/leases/{created['id']}"

    assert client.get(url, headers=other_headers).status_code == 404
    assert client.patch(url, headers=other_headers, json={"name": "Robada"}).status_code == 404
    assert client.delete(url, headers=other_headers).status_code == 404
    assert client.get("/api/v1/leases", headers=other_headers).json()["total"] == 0

    assert client.get(url, headers=headers).status_code == 200
    assert client.get("/api/v1/leases/999999", headers=headers).status_code == 404


def test_patch_lease_is_partial_and_updates_timestamp(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    created = create_lease(client, headers)
    url = f"/api/v1/leases/{created['id']}"

    patched = client.patch(url, headers=headers, json={"active": False})
    assert patched.status_code == 200, patched.text
    body = patched.json()
    assert body["active"] is False
    assert body["time_range"] == "months"
    assert body["number_of_terms"] == 12
    assert datetime.fromisoformat(body["updated_at"]) >= datetime.fromisoformat(
        created["updated_at"]
    )

    renewed = client.patch(
        url,
        headers=headers,
        json={"time_range": "years", "number_of_terms": 2, "auto_renew": True},
    ).json()
    assert renewed["time_range"] == "years"
    assert renewed["number_of_terms"] == 2
    assert renewed["auto_renew"] is True

    for invalid in (
        {"time_range": None},
        {"time_range": "decades"},
        {"number_of_terms": None},
        {"active": None},
        {"name": None},
    ):
        response = client.patch(url, headers=headers, json=invalid)
        assert response.status_code == 422, invalid
        assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_delete_lease(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    created = create_lease(client, headers)
    url = f"/api/v1/leases/{created['id']}"

    assert client.delete(url, headers=headers).status_code == 204
    assert client.get(url, headers=headers).status_code == 404
    assert client.delete(url, headers=headers).status_code == 404
    assert client.get("/api/v1/leases", headers=headers).json()["total"] == 0


def test_updated_since_filters_leases(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    now = datetime.now(UTC)
    old = create_lease(client, headers, name="Vieja")
    recent = create_lease(client, headers, name="Reciente")

    stored = db_session.get(Lease, old["id"])
    assert stored is not None
    stored.updated_at = now - timedelta(days=30)
    db_session.commit()

    since_old = (now - timedelta(days=60)).isoformat().replace("+00:00", "Z")
    assert client.get(f"/api/v1/leases?updated_since={since_old}", headers=headers).json()[
        "total"
    ] == 2

    since_mid = (now - timedelta(days=15)).isoformat().replace("+00:00", "Z")
    filtered = client.get(f"/api/v1/leases?updated_since={since_mid}", headers=headers).json()
    assert filtered["total"] == 1
    assert filtered["items"][0]["id"] == recent["id"]

    invalid = client.get("/api/v1/leases?updated_since=ayer", headers=headers)
    assert invalid.status_code == 422
    assert invalid.json()["error"]["code"] == "VALIDATION_ERROR"


def test_collaborator_can_manage_leases(client) -> None:
    owner = signup_owner(client)
    collaborator = add_collaborator(client, bearer(owner["access_token"]))
    headers = bearer(collaborator["access_token"])

    created = create_lease(client, headers)
    assert client.get("/api/v1/leases", headers=headers).json()["total"] == 1
    assert client.patch(
        f"/api/v1/leases/{created['id']}",
        headers=headers,
        json={"auto_renew": True},
    ).json()["auto_renew"] is True
    assert client.delete(f"/api/v1/leases/{created['id']}", headers=headers).status_code == 204


def test_leases_require_authentication(client) -> None:
    assert client.get("/api/v1/leases").status_code == 401
    assert client.post("/api/v1/leases", json=lease_payload()).status_code == 401
    assert client.get("/api/v1/leases/1").status_code == 401
    assert client.patch("/api/v1/leases/1", json={"name": "X"}).status_code == 401
    assert client.delete("/api/v1/leases/1").status_code == 401
