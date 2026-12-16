import secrets
from datetime import UTC, datetime, timedelta

from sqlalchemy.orm import Session

from app.models.property import Property
from app.models.tenant import Tenant
from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner


def property_payload(**overrides) -> dict:
    payload = {
        "name": "Depto Centro",
        "type": "apartment",
        "price": "1500000.00",
    }
    payload.update(overrides)
    return payload


def lease_payload(**overrides) -> dict:
    payload = {
        "name": "Alquiler mensual",
        "number_of_terms": 12,
        "time_range": "months",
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


def tenant_payload(lease_id: int, property_id: int, **overrides) -> dict:
    payload = {
        "name": "Juan Pérez",
        "reference": "CTR-001",
        "lease_id": lease_id,
        "begin_date": "2026-01-01",
        "end_date": "2026-06-30",
        "is_company": False,
        "is_vat": True,
        "vat_ratio": "21",
        "discount": "15000",
        "expected_security_deposit": "500000",
        "contacts": [
            {
                "name": "Juan Pérez",
                "email": "juan@example.com",
                "phone1": "+595981000000",
            }
        ],
        "properties": [
            {
                "property_id": property_id,
                "rent": "1500000",
                "expenses": [
                    {
                        "title": "Expensas",
                        "amount": "150000",
                        "begin_date": "2026-01-01",
                        "end_date": "2026-06-30",
                    }
                ],
            }
        ],
    }
    payload.update(overrides)
    return payload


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


def _base_resources(client, headers: dict[str, str]) -> tuple[dict, dict]:
    return create_lease(client, headers), create_property(client, headers)


def test_create_tenant_returns_full_contract_shape(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)

    body = create_tenant(client, headers, lease["id"], property_["id"])

    assert body["name"] == "Juan Pérez"
    assert body["reference"] == "CTR-001"
    assert body["lease_id"] == lease["id"]
    assert body["is_company"] is False
    assert body["is_vat"] is True
    assert body["vat_ratio"] == "21.00"
    assert body["discount"] == "15000.00"
    assert body["expected_security_deposit"] == "500000.00"
    assert body["status"] == "active"
    assert body["termination_date"] is None
    assert body["renewal_count"] == 0
    assert body["last_renewed_at"] is None
    assert body["deposit_balance"] == "0.00"
    assert body["deposits"] == []
    assert len(body["contacts"]) == 1
    assert body["contacts"][0]["name"] == "Juan Pérez"
    assert body["contacts"][0]["email"] == "juan@example.com"
    assert len(body["properties"]) == 1
    assert body["properties"][0]["property_id"] == property_["id"]
    assert body["properties"][0]["rent"] == "1500000.00"
    assert body["properties"][0]["expenses"] == [
        {
            "title": "Expensas",
            "amount": "150000.00",
            "begin_date": "2026-01-01",
            "end_date": "2026-06-30",
        }
    ]
    assert body["created_at"].endswith("Z")
    assert body["updated_at"].endswith("Z")

    detail = client.get(f"/api/v1/tenants/{body['id']}", headers=headers)
    assert detail.status_code == 200
    assert detail.json()["id"] == body["id"]


def test_create_tenant_applies_defaults(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)

    payload = tenant_payload(lease["id"], property_["id"])
    for key in ("is_company", "is_vat", "vat_ratio", "discount", "contacts"):
        payload.pop(key)
    payload.pop("expected_security_deposit")
    payload["properties"] = [{"property_id": property_["id"]}]
    response = client.post("/api/v1/tenants", headers=headers, json=payload)
    assert response.status_code == 201, response.text
    body = response.json()
    assert body["is_company"] is False
    assert body["is_vat"] is False
    assert body["vat_ratio"] == "0.00"
    assert body["discount"] == "0.00"
    assert body["expected_security_deposit"] is None
    assert body["contacts"] == []
    assert body["properties"][0]["rent"] == "0.00"
    assert body["properties"][0]["expenses"] == []


def test_create_tenant_rejects_invalid_payload(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)

    invalid_payloads = [
        tenant_payload(lease["id"], property_["id"], name=""),
        tenant_payload(lease["id"], property_["id"], properties=[]),
        {**tenant_payload(lease["id"], property_["id"]), "lease_id": None},
        tenant_payload(
            lease["id"],
            property_["id"],
            begin_date="2026-06-30",
            end_date="2026-01-01",
        ),
        tenant_payload(lease["id"], property_["id"], vat_ratio="abc"),
        tenant_payload(lease["id"], property_["id"], discount=-1),
        tenant_payload(
            lease["id"],
            property_["id"],
            properties=[{"property_id": property_["id"], "rent": "abc"}],
        ),
    ]
    for payload in invalid_payloads:
        response = client.post("/api/v1/tenants", headers=headers, json=payload)
        assert response.status_code == 422, response.text
        assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_create_tenant_validates_realm_lease_and_property(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    other_lease = create_lease(client, other_headers)
    other_property = create_property(client, other_headers)

    foreign_lease = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(other_lease["id"], property_["id"]),
    )
    assert foreign_lease.status_code == 404
    assert foreign_lease.json()["error"]["code"] == "NOT_FOUND"

    foreign_property = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(lease["id"], other_property["id"]),
    )
    assert foreign_property.status_code == 404
    assert foreign_property.json()["error"]["code"] == "NOT_FOUND"


def test_list_tenants_filters_and_paginates(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    prop1 = create_property(client, headers, name="P1")
    prop2 = create_property(client, headers, name="P2")
    prop3 = create_property(client, headers, name="P3")

    first = create_tenant(client, headers, lease["id"], prop1["id"], name="Ana López")
    second = create_tenant(
        client,
        headers,
        lease["id"],
        prop2["id"],
        name="Constructora Azul",
        reference="OBRA-22",
        is_company=True,
        company="Azul S.A.",
        tax_id="80012345-6",
        begin_date="2026-07-01",
        end_date="2026-12-31",
    )
    third = create_tenant(
        client,
        headers,
        lease["id"],
        prop3["id"],
        name="Terminado",
        begin_date="2026-01-01",
        end_date="2026-03-31",
    )
    terminated = client.patch(
        f"/api/v1/tenants/{third['id']}",
        headers=headers,
        json={"termination_date": "2026-02-15"},
    )
    assert terminated.status_code == 200, terminated.text
    assert terminated.json()["status"] == "terminated"

    listing = client.get("/api/v1/tenants", headers=headers).json()
    assert listing["total"] == 3
    assert listing["limit"] == 50
    assert [item["id"] for item in listing["items"]] == [first["id"], second["id"], third["id"]]

    page = client.get("/api/v1/tenants?limit=1&offset=1", headers=headers).json()
    assert page["total"] == 3
    assert len(page["items"]) == 1
    assert page["items"][0]["id"] == second["id"]

    by_name = client.get("/api/v1/tenants?q=azul", headers=headers).json()
    assert by_name["total"] == 1
    assert by_name["items"][0]["id"] == second["id"]

    by_reference = client.get("/api/v1/tenants?q=OBRA-22", headers=headers).json()
    assert by_reference["total"] == 1

    by_tax = client.get("/api/v1/tenants?q=80012345", headers=headers).json()
    assert by_tax["total"] == 1

    active = client.get("/api/v1/tenants?status=active", headers=headers).json()
    assert active["total"] == 2
    terminated_list = client.get("/api/v1/tenants?status=terminated", headers=headers).json()
    assert terminated_list["total"] == 1
    assert terminated_list["items"][0]["id"] == third["id"]

    old = db_session.get(Property, prop1["id"])
    assert old is not None
    stored = db_session.get(Tenant, first["id"])
    assert stored is not None
    stored.updated_at = datetime.now(UTC) - timedelta(days=30)
    db_session.commit()
    since_mid = (datetime.now(UTC) - timedelta(days=15)).isoformat().replace("+00:00", "Z")
    recent = client.get(f"/api/v1/tenants?updated_since={since_mid}", headers=headers).json()
    assert recent["total"] == 2
    assert first["id"] not in [item["id"] for item in recent["items"]]

    assert client.get("/api/v1/tenants?limit=0", headers=headers).status_code == 422
    assert client.get("/api/v1/tenants?status=other", headers=headers).status_code == 422


def test_tenant_overlap_conflict_on_create_and_allowed_cases(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)

    first = create_tenant(client, headers, lease["id"], property_["id"])

    overlap = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(lease["id"], property_["id"], name="Otro"),
    )
    assert overlap.status_code == 409, overlap.text
    error = overlap.json()["error"]
    assert error["code"] == "CONFLICT_PROPERTY_OCCUPIED"
    assert error["details"]["property_id"] == property_["id"]

    boundary = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(
            lease["id"],
            property_["id"],
            name="Borde",
            begin_date="2026-06-30",
            end_date="2026-12-31",
        ),
    )
    assert boundary.status_code == 409

    disjoint = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(
            lease["id"],
            property_["id"],
            name="Disjunto",
            begin_date="2026-07-01",
            end_date="2026-12-31",
        ),
    )
    assert disjoint.status_code == 201, disjoint.text

    terminated = client.patch(
        f"/api/v1/tenants/{first['id']}",
        headers=headers,
        json={"termination_date": "2026-03-01"},
    )
    assert terminated.status_code == 200
    after_termination = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(
            lease["id"],
            property_["id"],
            name="Tras terminación",
            begin_date="2026-01-15",
            end_date="2026-02-15",
        ),
    )
    assert after_termination.status_code == 201, after_termination.text


def test_tenant_overlap_with_custom_entry_exit_dates(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)

    payload = tenant_payload(
        lease["id"],
        property_["id"],
        begin_date="2026-01-01",
        end_date="2026-12-31",
        properties=[
            {
                "property_id": property_["id"],
                "rent": "1000",
                "entry_date": "2026-03-01",
                "exit_date": "2026-05-31",
            }
        ],
    )
    first = client.post("/api/v1/tenants", headers=headers, json=payload)
    assert first.status_code == 201, first.text

    outside = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(
            lease["id"],
            property_["id"],
            begin_date="2026-01-01",
            end_date="2026-12-31",
            properties=[
                {
                    "property_id": property_["id"],
                    "rent": "1000",
                    "entry_date": "2026-06-01",
                }
            ],
        ),
    )
    assert outside.status_code == 201, outside.text

    inside = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(
            lease["id"],
            property_["id"],
            begin_date="2026-01-01",
            end_date="2026-12-31",
            properties=[
                {
                    "property_id": property_["id"],
                    "rent": "1000",
                    "entry_date": "2026-04-01",
                    "exit_date": "2026-04-30",
                }
            ],
        ),
    )
    assert inside.status_code == 409
    assert inside.json()["error"]["code"] == "CONFLICT_PROPERTY_OCCUPIED"


def test_tenant_overlap_on_patch_and_same_tenant_excluded(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    prop1 = create_property(client, headers, name="P1")
    prop2 = create_property(client, headers, name="P2")
    prop3 = create_property(client, headers, name="P3")

    first = create_tenant(client, headers, lease["id"], prop1["id"], name="Primero")
    second = create_tenant(
        client,
        headers,
        lease["id"],
        prop2["id"],
        name="Segundo",
        begin_date="2026-01-01",
        end_date="2026-06-30",
    )

    self_patch = client.patch(
        f"/api/v1/tenants/{first['id']}",
        headers=headers,
        json={
            "name": "Primero editado",
            "properties": [{"property_id": prop1["id"], "rent": "2000"}],
        },
    )
    assert self_patch.status_code == 200, self_patch.text
    assert self_patch.json()["name"] == "Primero editado"

    conflicting = client.patch(
        f"/api/v1/tenants/{second['id']}",
        headers=headers,
        json={"properties": [{"property_id": prop1["id"], "rent": "1000"}]},
    )
    assert conflicting.status_code == 409, conflicting.text
    assert conflicting.json()["error"]["code"] == "CONFLICT_PROPERTY_OCCUPIED"
    still_second = client.get(f"/api/v1/tenants/{second['id']}", headers=headers).json()
    assert still_second["properties"][0]["property_id"] == prop2["id"]

    moved = client.patch(
        f"/api/v1/tenants/{second['id']}",
        headers=headers,
        json={"properties": [{"property_id": prop3["id"], "rent": "1000"}]},
    )
    assert moved.status_code == 200, moved.text
    assert moved.json()["properties"][0]["property_id"] == prop3["id"]


def test_delete_property_and_lease_in_use(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(client, headers, lease["id"], property_["id"])

    prop_delete = client.delete(f"/api/v1/properties/{property_['id']}", headers=headers)
    assert prop_delete.status_code == 409, prop_delete.text
    assert prop_delete.json()["error"]["code"] == "CONFLICT_PROPERTY_IN_USE"

    lease_delete = client.delete(f"/api/v1/leases/{lease['id']}", headers=headers)
    assert lease_delete.status_code == 409, lease_delete.text
    assert lease_delete.json()["error"]["code"] == "CONFLICT_LEASE_IN_USE"

    assert client.delete("/api/v1/properties/999999", headers=headers).status_code == 404
    assert client.delete("/api/v1/leases/999999", headers=headers).status_code == 404

    exited = client.patch(
        f"/api/v1/tenants/{tenant['id']}",
        headers=headers,
        json={
            "properties": [
                {
                    "property_id": property_["id"],
                    "rent": "1500000",
                    "exit_date": "2026-03-31",
                }
            ]
        },
    )
    assert exited.status_code == 200
    historical = client.delete(f"/api/v1/properties/{property_['id']}", headers=headers)
    assert historical.status_code == 409

    assert client.delete(f"/api/v1/tenants/{tenant['id']}", headers=headers).status_code == 204
    assert (
        client.delete(f"/api/v1/properties/{property_['id']}", headers=headers).status_code
        == 204
    )
    assert client.delete(f"/api/v1/leases/{lease['id']}", headers=headers).status_code == 204


def test_tenant_deposits_and_balance(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(client, headers, lease["id"], property_["id"])
    url = f"/api/v1/tenants/{tenant['id']}/deposits"

    entry = client.post(
        url,
        headers=headers,
        json={
            "kind": "entry",
            "amount": "500000",
            "date": "2026-01-05",
            "payment_type": "transfer",
            "reference": "TRX-1",
        },
    )
    assert entry.status_code == 201, entry.text
    entry_body = entry.json()
    assert entry_body["kind"] == "entry"
    assert entry_body["amount"] == "500000.00"
    assert entry_body["date"] == "2026-01-05"
    assert entry_body["payment_type"] == "transfer"
    assert entry_body["reference"] == "TRX-1"
    assert entry_body["created_at"].endswith("Z")

    refund = client.post(
        url,
        headers=headers,
        json={
            "kind": "refund",
            "amount": 200000,
            "date": "2026-06-30",
            "payment_type": "cash",
        },
    )
    assert refund.status_code == 201, refund.text
    assert refund.json()["amount"] == "200000.00"

    detail = client.get(f"/api/v1/tenants/{tenant['id']}", headers=headers).json()
    assert [item["id"] for item in detail["deposits"]] == [
        entry_body["id"],
        refund.json()["id"],
    ]
    assert detail["deposit_balance"] == "300000.00"

    excess = client.post(
        url,
        headers=headers,
        json={
            "kind": "refund",
            "amount": "300000.01",
            "date": "2026-07-01",
            "payment_type": "cash",
        },
    )
    assert excess.status_code == 409, excess.text
    assert excess.json()["error"]["code"] == "DEPOSIT_REFUND_EXCEEDS_BALANCE"

    exact = client.post(
        url,
        headers=headers,
        json={
            "kind": "refund",
            "amount": "300000",
            "date": "2026-07-02",
            "payment_type": "other",
        },
    )
    assert exact.status_code == 201
    detail_after = client.get(f"/api/v1/tenants/{tenant['id']}", headers=headers).json()
    assert detail_after["deposit_balance"] == "0.00"

    for invalid in (
        {"kind": "entry", "amount": "0", "date": "2026-01-01", "payment_type": "cash"},
        {"kind": "entry", "amount": "-5", "date": "2026-01-01", "payment_type": "cash"},
        {"kind": "invalid", "amount": "5", "date": "2026-01-01", "payment_type": "cash"},
        {"kind": "entry", "amount": "5", "date": "2026-01-01", "payment_type": "crypto"},
        {"kind": "entry", "amount": "abc", "date": "2026-01-01", "payment_type": "cash"},
    ):
        response = client.post(url, headers=headers, json=invalid)
        assert response.status_code == 422, invalid

    assert client.delete(f"/api/v1/tenants/{tenant['id']}", headers=headers).json()["error"][
        "code"
    ] == "CONFLICT_TENANT_HAS_DEPOSITS"


def test_delete_tenant_blocks_with_deposits_and_cascades_children(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(client, headers, lease["id"], property_["id"])
    client.post(
        f"/api/v1/tenants/{tenant['id']}/deposits",
        headers=headers,
        json={
            "kind": "entry",
            "amount": "100",
            "date": "2026-01-01",
            "payment_type": "cash",
        },
    )
    blocked = client.delete(f"/api/v1/tenants/{tenant['id']}", headers=headers)
    assert blocked.status_code == 409
    assert blocked.json()["error"]["code"] == "CONFLICT_TENANT_HAS_DEPOSITS"
    assert client.get(f"/api/v1/tenants/{tenant['id']}", headers=headers).status_code == 200

    other_property = create_property(client, headers, name="Libre")
    clean = create_tenant(client, headers, lease["id"], other_property["id"], name="Limpio")
    deleted = client.delete(f"/api/v1/tenants/{clean['id']}", headers=headers)
    assert deleted.status_code == 204
    assert client.get(f"/api/v1/tenants/{clean['id']}", headers=headers).status_code == 404
    assert client.get("/api/v1/tenants", headers=headers).json()["total"] == 1
    assert (
        client.delete(f"/api/v1/properties/{other_property['id']}", headers=headers).status_code
        == 204
    )


def test_patch_tenant_replaces_contacts_and_properties(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    prop1 = create_property(client, headers, name="P1")
    prop2 = create_property(client, headers, name="P2")
    tenant = create_tenant(client, headers, lease["id"], prop1["id"])
    url = f"/api/v1/tenants/{tenant['id']}"

    patched = client.patch(
        url,
        headers=headers,
        json={
            "company": "Pérez S.R.L.",
            "is_company": True,
            "contacts": [
                {"name": "Contacto A", "email": "a@example.com"},
                {"name": "Contacto B", "phone1": "+595981111111"},
            ],
            "properties": [
                {
                    "property_id": prop2["id"],
                    "rent": "2500000",
                    "expenses": [{"title": "Agua", "amount": "50000"}],
                }
            ],
        },
    )
    assert patched.status_code == 200, patched.text
    body = patched.json()
    assert body["company"] == "Pérez S.R.L."
    assert body["is_company"] is True
    assert [contact["name"] for contact in body["contacts"]] == ["Contacto A", "Contacto B"]
    assert all(contact["id"] > 0 for contact in body["contacts"])
    assert len(body["properties"]) == 1
    assert body["properties"][0]["property_id"] == prop2["id"]
    assert body["properties"][0]["rent"] == "2500000.00"
    assert body["properties"][0]["expenses"][0]["amount"] == "50000.00"

    cleared_contacts = client.patch(url, headers=headers, json={"contacts": []})
    assert cleared_contacts.status_code == 200
    assert cleared_contacts.json()["contacts"] == []

    for invalid in (
        {"name": None},
        {"lease_id": None},
        {"begin_date": None},
        {"end_date": None},
        {"is_vat": None},
        {"vat_ratio": None},
        {"discount": None},
        {"is_company": None},
        {"properties": None},
        {"properties": []},
    ):
        response = client.patch(url, headers=headers, json=invalid)
        assert response.status_code == 422, invalid
        assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_renew_tenant_preserves_tax_and_discount_and_extends_end_date(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers, number_of_terms=12, time_range="months")
    property_ = create_property(client, headers)
    tenant = create_tenant(
        client,
        headers,
        lease["id"],
        property_["id"],
        begin_date="2026-01-01",
        end_date="2026-12-31",
        is_vat=True,
        vat_ratio="21",
        discount="15000",
    )
    url = f"/api/v1/tenants/{tenant['id']}/renew"

    renewed = client.post(url, headers=headers)
    assert renewed.status_code == 200, renewed.text
    body = renewed.json()
    assert body["end_date"] == "2027-12-31"
    assert body["begin_date"] == "2026-01-01"
    assert body["vat_ratio"] == "21.00"
    assert body["discount"] == "15000.00"
    assert body["is_vat"] is True
    assert body["renewal_count"] == 1
    assert body["last_renewed_at"] is not None
    assert body["last_renewed_at"].endswith("Z")
    assert datetime.fromisoformat(body["updated_at"]) >= datetime.fromisoformat(
        tenant["updated_at"]
    )

    second = client.post(url, headers=headers).json()
    assert second["end_date"] == "2028-12-31"
    assert second["renewal_count"] == 2

    client.patch(
        f"/api/v1/tenants/{tenant['id']}",
        headers=headers,
        json={"termination_date": "2026-05-01"},
    )
    terminated = client.post(url, headers=headers)
    assert terminated.status_code == 409, terminated.text
    assert terminated.json()["error"]["code"] == "TENANT_TERMINATED"


def test_renew_single_month_clamps_day(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers, number_of_terms=1, time_range="months")
    property_ = create_property(client, headers)
    tenant = create_tenant(
        client,
        headers,
        lease["id"],
        property_["id"],
        begin_date="2026-01-01",
        end_date="2026-01-31",
    )

    body = client.post(f"/api/v1/tenants/{tenant['id']}/renew", headers=headers).json()
    assert body["end_date"] == "2026-02-28"


def test_tenant_idempotency_key_replays_same_response(client) -> None:
    owner = signup_owner(client)
    auth = bearer(owner["access_token"])
    lease = create_lease(client, auth)
    property_ = create_property(client, auth)
    headers = {**auth, "Idempotency-Key": secrets.token_hex(16)}
    payload = tenant_payload(lease["id"], property_["id"])

    first = client.post("/api/v1/tenants", headers=headers, json=payload)
    assert first.status_code == 201, first.text
    second = client.post("/api/v1/tenants", headers=headers, json=payload)
    assert second.status_code == 201, second.text
    assert second.json() == first.json()
    assert client.get("/api/v1/tenants", headers=auth).json()["total"] == 1


def test_tenant_isolation_per_realm(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(client, headers, lease["id"], property_["id"])
    url = f"/api/v1/tenants/{tenant['id']}"

    assert client.get(url, headers=other_headers).status_code == 404
    assert client.patch(url, headers=other_headers, json={"name": "Robado"}).status_code == 404
    assert client.delete(url, headers=other_headers).status_code == 404
    assert (
        client.post(f"{url}/renew", headers=other_headers).status_code == 404
    )
    assert (
        client.post(
            f"{url}/deposits",
            headers=other_headers,
            json={
                "kind": "entry",
                "amount": "10",
                "date": "2026-01-01",
                "payment_type": "cash",
            },
        ).status_code
        == 404
    )
    assert client.get("/api/v1/tenants", headers=other_headers).json()["total"] == 0

    assert client.get(url, headers=headers).status_code == 200
    assert client.get("/api/v1/tenants/999999", headers=headers).status_code == 404


def test_collaborator_can_manage_tenants(client) -> None:
    owner = signup_owner(client)
    collaborator = add_collaborator(client, bearer(owner["access_token"]))
    headers = bearer(collaborator["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)

    created = create_tenant(client, headers, lease["id"], property_["id"])
    assert client.get("/api/v1/tenants", headers=headers).json()["total"] == 1
    assert (
        client.patch(
            f"/api/v1/tenants/{created['id']}",
            headers=headers,
            json={"name": "Editado por colaboradora"},
        ).json()["name"]
        == "Editado por colaboradora"
    )
    assert (
        client.post(
            f"/api/v1/tenants/{created['id']}/deposits",
            headers=headers,
            json={
                "kind": "entry",
                "amount": "100",
                "date": "2026-01-01",
                "payment_type": "cash",
            },
        ).status_code
        == 201
    )
    assert client.delete(f"/api/v1/tenants/{created['id']}", headers=headers).status_code == 409


def test_tenants_require_authentication(client) -> None:
    assert client.get("/api/v1/tenants").status_code == 401
    assert client.post("/api/v1/tenants", json={}).status_code == 401
    assert client.get("/api/v1/tenants/1").status_code == 401
    assert client.patch("/api/v1/tenants/1", json={"name": "X"}).status_code == 401
    assert client.delete("/api/v1/tenants/1").status_code == 401
    assert client.post("/api/v1/tenants/1/renew").status_code == 401
    assert client.post("/api/v1/tenants/1/deposits", json={}).status_code == 401


def test_renew_tenant_rejects_occupancy_conflict_and_keeps_tenant_intact(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers, number_of_terms=1, time_range="months")
    property_ = create_property(client, headers)

    first = create_tenant(
        client,
        headers,
        lease["id"],
        property_["id"],
        name="Primero",
        begin_date="2026-01-01",
        end_date="2026-06-30",
    )
    second = create_tenant(
        client,
        headers,
        lease["id"],
        property_["id"],
        name="Segundo",
        begin_date="2026-07-01",
        end_date="2026-12-31",
    )

    conflict = client.post(f"/api/v1/tenants/{first['id']}/renew", headers=headers)
    assert conflict.status_code == 409, conflict.text
    error = conflict.json()["error"]
    assert error["code"] == "CONFLICT_PROPERTY_OCCUPIED"
    assert error["details"]["property_id"] == property_["id"]

    intact = client.get(f"/api/v1/tenants/{first['id']}", headers=headers).json()
    assert intact["end_date"] == "2026-06-30"
    assert intact["renewal_count"] == 0
    assert intact["last_renewed_at"] is None

    renewed = client.post(f"/api/v1/tenants/{second['id']}/renew", headers=headers)
    assert renewed.status_code == 200, renewed.text
    assert renewed.json()["end_date"] == "2027-01-31"
    assert renewed.json()["renewal_count"] == 1


def test_renew_respects_explicit_property_exit_date(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers, number_of_terms=12, time_range="months")
    property_ = create_property(client, headers)

    first = create_tenant(
        client,
        headers,
        lease["id"],
        property_["id"],
        name="Con salida",
        begin_date="2026-01-01",
        end_date="2026-06-30",
        properties=[
            {
                "property_id": property_["id"],
                "rent": "1000",
                "exit_date": "2026-06-30",
            }
        ],
    )
    create_tenant(
        client,
        headers,
        lease["id"],
        property_["id"],
        name="Entrante",
        begin_date="2026-07-01",
        end_date="2026-12-31",
    )

    renewed = client.post(f"/api/v1/tenants/{first['id']}/renew", headers=headers)
    assert renewed.status_code == 200, renewed.text
    assert renewed.json()["end_date"] == "2027-06-30"


def test_patch_tenant_validates_merged_date_range(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(
        client,
        headers,
        lease["id"],
        property_["id"],
        begin_date="2026-01-01",
        end_date="2026-06-30",
    )
    url = f"/api/v1/tenants/{tenant['id']}"

    invalid_end = client.patch(url, headers=headers, json={"end_date": "2025-12-31"})
    assert invalid_end.status_code == 400, invalid_end.text
    assert invalid_end.json()["error"]["code"] == "INVALID_DATE_RANGE"

    invalid_begin = client.patch(url, headers=headers, json={"begin_date": "2026-07-01"})
    assert invalid_begin.status_code == 400, invalid_begin.text
    assert invalid_begin.json()["error"]["code"] == "INVALID_DATE_RANGE"

    unchanged = client.get(url, headers=headers).json()
    assert unchanged["begin_date"] == "2026-01-01"
    assert unchanged["end_date"] == "2026-06-30"

    equal_dates = client.patch(url, headers=headers, json={"begin_date": "2026-06-30"})
    assert equal_dates.status_code == 200, equal_dates.text
    assert equal_dates.json()["begin_date"] == "2026-06-30"
    assert equal_dates.json()["end_date"] == "2026-06-30"

    invalid_after_equal = client.patch(url, headers=headers, json={"end_date": "2026-06-29"})
    assert invalid_after_equal.status_code == 400, invalid_after_equal.text
    assert invalid_after_equal.json()["error"]["code"] == "INVALID_DATE_RANGE"


def test_renew_hours_term_must_advance_at_least_one_day(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    short_lease = create_lease(client, headers, number_of_terms=12, time_range="hours")
    full_day_lease = create_lease(client, headers, number_of_terms=24, time_range="hours")
    prop1 = create_property(client, headers, name="P1")
    prop2 = create_property(client, headers, name="P2")

    short_tenant = create_tenant(
        client,
        headers,
        short_lease["id"],
        prop1["id"],
        begin_date="2026-01-01",
        end_date="2026-06-30",
    )
    rejected = client.post(
        f"/api/v1/tenants/{short_tenant['id']}/renew",
        headers=headers,
    )
    assert rejected.status_code == 400, rejected.text
    assert rejected.json()["error"]["code"] == "INVALID_RENEWAL_TERM"
    intact = client.get(f"/api/v1/tenants/{short_tenant['id']}", headers=headers).json()
    assert intact["end_date"] == "2026-06-30"
    assert intact["renewal_count"] == 0
    assert intact["last_renewed_at"] is None

    full_day_tenant = create_tenant(
        client,
        headers,
        full_day_lease["id"],
        prop2["id"],
        begin_date="2026-01-01",
        end_date="2026-06-30",
    )
    accepted = client.post(
        f"/api/v1/tenants/{full_day_tenant['id']}/renew",
        headers=headers,
    )
    assert accepted.status_code == 200, accepted.text
    assert accepted.json()["end_date"] == "2026-07-01"
    assert accepted.json()["renewal_count"] == 1


def test_deposit_create_is_idempotent_with_header(client) -> None:
    owner = signup_owner(client)
    auth = bearer(owner["access_token"])
    lease = create_lease(client, auth)
    property_ = create_property(client, auth)
    tenant = create_tenant(client, auth, lease["id"], property_["id"])
    url = f"/api/v1/tenants/{tenant['id']}/deposits"
    headers = {**auth, "Idempotency-Key": secrets.token_hex(16)}
    payload = {
        "kind": "entry",
        "amount": "500000",
        "date": "2026-01-05",
        "payment_type": "transfer",
        "reference": "TRX-IDEM",
    }

    first = client.post(url, headers=headers, json=payload)
    assert first.status_code == 201, first.text
    second = client.post(url, headers=headers, json=payload)
    assert second.status_code == 201, second.text
    assert second.json()["id"] == first.json()["id"]
    assert second.json() == first.json()

    detail = client.get(f"/api/v1/tenants/{tenant['id']}", headers=auth).json()
    assert len(detail["deposits"]) == 1
    assert detail["deposit_balance"] == "500000.00"


def test_renew_tenant_is_idempotent_with_header(client) -> None:
    owner = signup_owner(client)
    auth = bearer(owner["access_token"])
    lease = create_lease(client, auth, number_of_terms=12, time_range="months")
    property_ = create_property(client, auth)
    tenant = create_tenant(
        client,
        auth,
        lease["id"],
        property_["id"],
        begin_date="2026-01-01",
        end_date="2026-12-31",
    )
    url = f"/api/v1/tenants/{tenant['id']}/renew"
    headers = {**auth, "Idempotency-Key": secrets.token_hex(16)}

    first = client.post(url, headers=headers)
    assert first.status_code == 200, first.text
    second = client.post(url, headers=headers)
    assert second.status_code == 200, second.text
    assert second.json() == first.json()
    assert first.json()["end_date"] == "2027-12-31"
    assert first.json()["renewal_count"] == 1

    detail = client.get(f"/api/v1/tenants/{tenant['id']}", headers=auth).json()
    assert detail["end_date"] == "2027-12-31"
    assert detail["renewal_count"] == 1

    no_key = client.post(url, headers=auth)
    assert no_key.status_code == 200, no_key.text
    assert no_key.json()["end_date"] == "2028-12-31"
    assert no_key.json()["renewal_count"] == 2


def test_renew_tenant_reports_idempotent_replayed_header(client) -> None:
    owner = signup_owner(client)
    auth = bearer(owner["access_token"])
    lease = create_lease(client, auth, number_of_terms=12, time_range="months")
    property_ = create_property(client, auth)
    tenant = create_tenant(
        client,
        auth,
        lease["id"],
        property_["id"],
        begin_date="2026-01-01",
        end_date="2026-12-31",
    )
    url = f"/api/v1/tenants/{tenant['id']}/renew"
    headers = {**auth, "Idempotency-Key": secrets.token_hex(16)}

    first = client.post(url, headers=headers)
    assert first.status_code == 200, first.text
    assert first.headers["Idempotent-Replayed"] == "false"
    assert first.json()["end_date"] == "2027-12-31"
    assert first.json()["renewal_count"] == 1

    replayed = client.post(url, headers=headers)
    assert replayed.status_code == 200, replayed.text
    assert replayed.headers["Idempotent-Replayed"] == "true"
    assert replayed.json() == first.json()

    detail = client.get(f"/api/v1/tenants/{tenant['id']}", headers=auth).json()
    assert detail["end_date"] == "2027-12-31"
    assert detail["renewal_count"] == 1

    no_key = client.post(url, headers=auth)
    assert no_key.status_code == 200, no_key.text
    assert no_key.headers["Idempotent-Replayed"] == "false"
    assert no_key.json()["end_date"] == "2028-12-31"
    assert no_key.json()["renewal_count"] == 2


def test_tenant_row_lock_is_requested_on_mutations(
    client,
    db_session: Session,
    monkeypatch,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    tenant = create_tenant(client, headers, lease["id"], property_["id"])
    url = f"/api/v1/tenants/{tenant['id']}"

    locked_statements: list[str] = []
    original_scalar = db_session.scalar

    def spy_scalar(statement, *args, **kwargs):
        if getattr(statement, "_for_update_arg", None) is not None:
            locked_statements.append(str(statement))
        return original_scalar(statement, *args, **kwargs)

    monkeypatch.setattr(db_session, "scalar", spy_scalar)

    patched = client.patch(url, headers=headers, json={"name": "Con lock"})
    assert patched.status_code == 200, patched.text
    renewed = client.post(f"{url}/renew", headers=headers)
    assert renewed.status_code == 200, renewed.text
    deposited = client.post(
        f"{url}/deposits",
        headers=headers,
        json={
            "kind": "entry",
            "amount": "100",
            "date": "2026-01-01",
            "payment_type": "cash",
        },
    )
    assert deposited.status_code == 201, deposited.text
    blocked_delete = client.delete(url, headers=headers)
    assert blocked_delete.status_code == 409, blocked_delete.text

    assert len(locked_statements) == 4
    assert all("FROM tenants" in statement for statement in locked_statements)


def test_tenant_property_rejects_exit_date_before_entry_date(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)

    invalid_property = {
        "property_id": property_["id"],
        "rent": "1000",
        "entry_date": "2026-07-01",
        "exit_date": "2026-05-31",
    }
    create_response = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(lease["id"], property_["id"], properties=[invalid_property]),
    )
    assert create_response.status_code == 422, create_response.text
    assert create_response.json()["error"]["code"] == "VALIDATION_ERROR"

    tenant = create_tenant(
        client,
        headers,
        lease["id"],
        property_["id"],
        begin_date="2026-01-01",
        end_date="2026-12-31",
    )
    patch_response = client.patch(
        f"/api/v1/tenants/{tenant['id']}",
        headers=headers,
        json={"properties": [invalid_property]},
    )
    assert patch_response.status_code == 422, patch_response.text
    assert patch_response.json()["error"]["code"] == "VALIDATION_ERROR"

    detail = client.get(f"/api/v1/tenants/{tenant['id']}", headers=headers).json()
    assert detail["properties"][0]["entry_date"] is None
    assert detail["properties"][0]["exit_date"] is None


def test_tenant_property_allows_equal_or_single_dates(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    prop_equal = create_property(client, headers, name="P-igual")
    prop_entry = create_property(client, headers, name="P-entrada")
    prop_exit = create_property(client, headers, name="P-salida")

    for property_, entry_date, exit_date in (
        (prop_equal, "2026-07-01", "2026-07-01"),
        (prop_entry, "2026-07-01", None),
        (prop_exit, None, "2026-05-31"),
    ):
        tenant_property = {"property_id": property_["id"], "rent": "1000"}
        if entry_date is not None:
            tenant_property["entry_date"] = entry_date
        if exit_date is not None:
            tenant_property["exit_date"] = exit_date
        response = client.post(
            "/api/v1/tenants",
            headers=headers,
            json=tenant_payload(
                lease["id"],
                property_["id"],
                begin_date="2026-01-01",
                end_date="2026-12-31",
                properties=[tenant_property],
            ),
        )
        assert response.status_code == 201, response.text
        assert response.json()["properties"][0]["entry_date"] == entry_date
        assert response.json()["properties"][0]["exit_date"] == exit_date

    tenant = client.get("/api/v1/tenants", headers=headers).json()["items"][0]
    patched = client.patch(
        f"/api/v1/tenants/{tenant['id']}",
        headers=headers,
        json={
            "properties": [
                {
                    "property_id": prop_equal["id"],
                    "rent": "1000",
                    "entry_date": "2026-07-01",
                    "exit_date": "2026-07-01",
                }
            ]
        },
    )
    assert patched.status_code == 200, patched.text
    assert patched.json()["properties"][0]["entry_date"] == "2026-07-01"
    assert patched.json()["properties"][0]["exit_date"] == "2026-07-01"
