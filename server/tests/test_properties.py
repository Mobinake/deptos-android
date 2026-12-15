from datetime import UTC, datetime, timedelta, timezone

import pytest
from sqlalchemy.orm import Session

from app.models.property import Property
from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner


def property_payload(**overrides) -> dict:
    payload = {
        "name": "Depto Centro",
        "type": "apartment",
        "description": "Dos ambientes con balcón",
        "surface": "58.50",
        "phone": "+595981000111",
        "digicode": "4821",
        "street1": "Av. Mcal. López 1234",
        "street2": "Edificio Aurora",
        "zip_code": "1209",
        "city": "Asunción",
        "state": "Central",
        "country": "PY",
        "price": "1500000.00",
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


def test_create_property_serializes_exact_decimal_price(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    body = create_property(client, headers, price="1500000", surface="58.5")

    assert body["price"] == "1500000.00"
    assert body["surface"] == "58.50"
    assert body["type"] == "apartment"
    assert body["status"] == "vacant"
    assert body["name"] == "Depto Centro"
    assert body["created_at"].endswith("Z")
    assert body["updated_at"].endswith("Z")

    detail = client.get(f"/api/v1/properties/{body['id']}", headers=headers).json()
    assert detail["price"] == "1500000.00"
    assert detail["current_tenant"] is None
    assert detail["status"] == "vacant"


def test_create_property_accepts_numeric_decimal_input(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    body = create_property(client, headers, price=1234.5, surface=77)

    assert body["price"] == "1234.50"
    assert body["surface"] == "77.00"


def test_list_properties_paginates_and_filters(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    create_property(client, headers, name="Depto Centro", type="apartment", city="Asunción")
    create_property(client, headers, name="Oficina Norte", type="office", city="Luque")
    create_property(
        client,
        headers,
        name="Garage Sur",
        type="garage",
        city="San Lorenzo",
        street1="Ruta 2 km 12",
    )

    listing = client.get("/api/v1/properties", headers=headers).json()
    assert listing["total"] == 3
    assert listing["limit"] == 50
    assert listing["offset"] == 0
    assert [item["name"] for item in listing["items"]] == [
        "Depto Centro",
        "Oficina Norte",
        "Garage Sur",
    ]

    first_page = client.get("/api/v1/properties?limit=2&offset=0", headers=headers).json()
    assert first_page["total"] == 3
    assert len(first_page["items"]) == 2
    second_page = client.get("/api/v1/properties?limit=2&offset=2", headers=headers).json()
    assert len(second_page["items"]) == 1
    assert second_page["items"][0]["name"] == "Garage Sur"

    by_name = client.get("/api/v1/properties?q=CENTRO", headers=headers).json()
    assert by_name["total"] == 1
    assert by_name["items"][0]["name"] == "Depto Centro"

    by_city = client.get("/api/v1/properties?q=asunci", headers=headers).json()
    assert by_city["total"] == 1

    by_street = client.get("/api/v1/properties?q=ruta%202", headers=headers).json()
    assert by_street["total"] == 1
    assert by_street["items"][0]["name"] == "Garage Sur"

    by_kind = client.get("/api/v1/properties?kind=office", headers=headers).json()
    assert by_kind["total"] == 1
    assert by_kind["items"][0]["type"] == "office"

    vacant = client.get("/api/v1/properties?status=vacant", headers=headers).json()
    assert vacant["total"] == 3
    occupied = client.get("/api/v1/properties?status=occupied", headers=headers).json()
    assert occupied["total"] == 0
    assert occupied["items"] == []


@pytest.mark.parametrize(
    "query",
    [
        "limit=0",
        "limit=201",
        "limit=abc",
        "offset=-1",
        "kind=castle",
        "status=unknown",
    ],
)
def test_list_properties_rejects_invalid_query(client, query: str) -> None:
    owner = signup_owner(client)
    response = client.get(f"/api/v1/properties?{query}", headers=bearer(owner["access_token"]))
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_property_detail_is_isolated_per_realm(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    created = create_property(client, headers)
    url = f"/api/v1/properties/{created['id']}"

    assert client.get(url, headers=other_headers).status_code == 404
    assert (
        client.patch(url, headers=other_headers, json={"name": "Robada"}).status_code == 404
    )
    assert client.delete(url, headers=other_headers).status_code == 404
    assert client.get("/api/v1/properties", headers=other_headers).json()["total"] == 0

    mine = client.get(url, headers=headers)
    assert mine.status_code == 200
    assert mine.json()["id"] == created["id"]

    unknown = client.get("/api/v1/properties/999999", headers=headers)
    assert unknown.status_code == 404
    assert unknown.json()["error"]["code"] == "NOT_FOUND"


def test_patch_property_is_partial_and_updates_timestamp(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    created = create_property(client, headers)
    url = f"/api/v1/properties/{created['id']}"

    patched = client.patch(url, headers=headers, json={"city": "Luque"})
    assert patched.status_code == 200, patched.text
    body = patched.json()
    assert body["city"] == "Luque"
    assert body["name"] == created["name"]
    assert body["price"] == "1500000.00"
    assert datetime.fromisoformat(body["updated_at"]) >= datetime.fromisoformat(
        created["updated_at"]
    )

    priced = client.patch(url, headers=headers, json={"price": "999.9"}).json()
    assert priced["price"] == "999.90"

    cleared = client.patch(url, headers=headers, json={"digicode": None}).json()
    assert cleared["digicode"] is None

    for invalid in ({"type": None}, {"name": None}, {"type": "castle"}, {"price": "abc"}):
        response = client.patch(url, headers=headers, json=invalid)
        assert response.status_code == 422, invalid
        assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_delete_property(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    created = create_property(client, headers)
    url = f"/api/v1/properties/{created['id']}"

    assert client.delete(url, headers=headers).status_code == 204
    assert client.get(url, headers=headers).status_code == 404
    assert client.delete(url, headers=headers).status_code == 404
    assert client.get("/api/v1/properties", headers=headers).json()["total"] == 0


@pytest.mark.parametrize(
    "payload",
    [
        {"price": "abc"},
        {"price": "1e1000"},
        {"price": -10},
        {"price": True},
        {"surface": "no-es-numero"},
        {"surface": "1e1000"},
        {"type": "castle"},
        {"type": None},
        {"name": ""},
        {"name": None},
    ],
)
def test_create_property_rejects_invalid_payload(client, payload: dict) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    body = property_payload(**payload)
    response = client.post("/api/v1/properties", headers=headers, json=body)
    assert response.status_code == 422, response.text
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_updated_since_filters_properties(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    now = datetime.now(UTC)
    old = create_property(client, headers, name="Vieja")
    recent = create_property(client, headers, name="Reciente")

    stored = db_session.get(Property, old["id"])
    assert stored is not None
    stored.updated_at = now - timedelta(days=30)
    db_session.commit()

    since_old = (now - timedelta(days=60)).isoformat().replace("+00:00", "Z")
    both = client.get(f"/api/v1/properties?updated_since={since_old}", headers=headers).json()
    assert both["total"] == 2

    since_mid = (now - timedelta(days=15)).isoformat().replace("+00:00", "Z")
    only_recent = client.get(
        f"/api/v1/properties?updated_since={since_mid}",
        headers=headers,
    ).json()
    assert only_recent["total"] == 1
    assert only_recent["items"][0]["id"] == recent["id"]

    offset_mid = (
        (now - timedelta(days=15)).astimezone(timezone(timedelta(hours=-3))).isoformat()
    )
    assert (
        client.get(f"/api/v1/properties?updated_since={offset_mid}", headers=headers).json()[
            "total"
        ]
        == 1
    )

    naive_mid = (now - timedelta(days=15)).replace(tzinfo=None).isoformat()
    assert (
        client.get(f"/api/v1/properties?updated_since={naive_mid}", headers=headers).json()[
            "total"
        ]
        == 1
    )

    invalid = client.get("/api/v1/properties?updated_since=ayer", headers=headers)
    assert invalid.status_code == 422
    assert invalid.json()["error"]["code"] == "VALIDATION_ERROR"


def test_collaborator_can_manage_properties(client) -> None:
    owner = signup_owner(client)
    collaborator = add_collaborator(client, bearer(owner["access_token"]))
    headers = bearer(collaborator["access_token"])

    created = create_property(client, headers)
    assert client.get("/api/v1/properties", headers=headers).json()["total"] == 1
    assert client.patch(
        f"/api/v1/properties/{created['id']}",
        headers=headers,
        json={"name": "Renombrada"},
    ).json()["name"] == "Renombrada"
    assert client.delete(f"/api/v1/properties/{created['id']}", headers=headers).status_code == 204


def test_properties_require_authentication(client) -> None:
    assert client.get("/api/v1/properties").status_code == 401
    assert client.post("/api/v1/properties", json=property_payload()).status_code == 401
    assert client.get("/api/v1/properties/1").status_code == 401
    assert client.patch("/api/v1/properties/1", json={"name": "X"}).status_code == 401
    assert client.delete("/api/v1/properties/1").status_code == 401
