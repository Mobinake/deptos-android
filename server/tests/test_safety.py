import secrets
from datetime import date, timedelta

from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner


def _today() -> date:
    return date.today()


def _create_lease(client, headers: dict[str, str], name: str = "Mensual") -> dict:
    response = client.post(
        "/api/v1/leases",
        headers=headers,
        json={"name": name, "number_of_terms": 12, "time_range": "months"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def _create_property(client, headers: dict[str, str], name: str) -> dict:
    response = client.post(
        "/api/v1/properties",
        headers=headers,
        json={"name": name, "type": "apartment", "price": "1000000"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def _create_tenant(
    client,
    headers: dict[str, str],
    lease_id: int,
    property_id: int,
    *,
    name: str = "Juan Pérez",
    tax_id: str | None = None,
) -> dict:
    today = _today()
    response = client.post(
        "/api/v1/tenants",
        headers=headers,
        json={
            "name": name,
            "tax_id": tax_id,
            "lease_id": lease_id,
            "begin_date": (today - timedelta(days=15)).isoformat(),
            "end_date": (today + timedelta(days=45)).isoformat(),
            "properties": [{"property_id": property_id, "rent": "1000000", "expenses": []}],
        },
    )
    assert response.status_code == 201, response.text
    return response.json()


def test_delete_check_property_and_lease(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, "Depto Check")

    free_property = client.get(
        f"/api/v1/properties/{prop['id']}/delete-check", headers=headers
    )
    assert free_property.status_code == 200, free_property.text
    assert free_property.json() == {
        "resource": "property",
        "id": prop["id"],
        "name": "Depto Check",
        "blocked": False,
        "reason": None,
        "counts": {"tenant_assignments": 0, "active_tenants": 0},
    }

    free_lease = client.get(f"/api/v1/leases/{lease['id']}/delete-check", headers=headers)
    assert free_lease.status_code == 200, free_lease.text
    assert free_lease.json()["blocked"] is False
    assert free_lease.json()["counts"]["tenants_total"] == 0

    tenant = _create_tenant(client, headers, lease["id"], prop["id"])

    blocked_property = client.get(
        f"/api/v1/properties/{prop['id']}/delete-check", headers=headers
    ).json()
    assert blocked_property["blocked"] is True
    assert blocked_property["reason"] == "La propiedad está asignada a un inquilino."
    assert blocked_property["counts"] == {"tenant_assignments": 1, "active_tenants": 1}
    assert client.delete(f"/api/v1/properties/{prop['id']}", headers=headers).status_code == 409

    blocked_lease = client.get(
        f"/api/v1/leases/{lease['id']}/delete-check", headers=headers
    ).json()
    assert blocked_lease["blocked"] is True
    assert blocked_lease["reason"] == "La plantilla de contrato está asignada a un inquilino."
    assert blocked_lease["counts"] == {
        "tenants_total": 1,
        "active_tenants": 1,
        "terminated_tenants": 0,
    }
    assert client.delete(f"/api/v1/leases/{lease['id']}", headers=headers).status_code == 409

    terminated = client.patch(
        f"/api/v1/tenants/{tenant['id']}",
        headers=headers,
        json={"termination_date": _today().isoformat()},
    )
    assert terminated.status_code == 200, terminated.text
    blocked_lease_after = client.get(
        f"/api/v1/leases/{lease['id']}/delete-check", headers=headers
    ).json()
    assert blocked_lease_after["blocked"] is True
    assert blocked_lease_after["counts"] == {
        "tenants_total": 1,
        "active_tenants": 0,
        "terminated_tenants": 1,
    }


def test_delete_check_tenant_counts_deposits_payments_and_documents(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, "Depto Tenant Check")
    tenant = _create_tenant(client, headers, lease["id"], prop["id"])

    doc = client.post(
        "/api/v1/documents",
        headers=headers,
        data={
            "name": "DNI",
            "kind": "text",
            "text": "copia",
            "tenant_id": str(tenant["id"]),
        },
    )
    assert doc.status_code == 201, doc.text

    initial = client.get(f"/api/v1/tenants/{tenant['id']}/delete-check", headers=headers)
    assert initial.status_code == 200, initial.text
    body = initial.json()
    assert body["resource"] == "tenant"
    assert body["blocked"] is False
    assert body["reason"] is None
    assert body["counts"]["rents"] >= 1
    assert body["counts"]["documents"] == 1
    assert body["counts"]["property_assignments"] == 1
    assert body["counts"]["rent_payments"] == 0
    assert body["counts"]["deposit_entries"] == 0

    deposit = client.post(
        f"/api/v1/tenants/{tenant['id']}/deposits",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "kind": "entry",
            "amount": "500000",
            "date": _today().isoformat(),
            "payment_type": "cash",
        },
    )
    assert deposit.status_code == 201, deposit.text

    blocked_deposit = client.get(
        f"/api/v1/tenants/{tenant['id']}/delete-check", headers=headers
    ).json()
    assert blocked_deposit["blocked"] is True
    assert blocked_deposit["counts"]["deposit_entries"] == 1
    assert blocked_deposit["reason"] == "El inquilino tiene movimientos de depósito registrados."
    assert client.delete(f"/api/v1/tenants/{tenant['id']}", headers=headers).status_code == 409


def test_delete_check_blocked_by_rent_payment(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, "Depto Pago Check")
    tenant = _create_tenant(client, headers, lease["id"], prop["id"])
    rents = client.get(f"/api/v1/rents/tenant/{tenant['id']}", headers=headers).json()["items"]
    payment = client.post(
        f"/api/v1/rents/tenant/{tenant['id']}/{rents[0]['term']}/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "date": _today().isoformat(),
            "amount": "100000",
            "payment_type": "transfer",
        },
    )
    assert payment.status_code == 201, payment.text

    check = client.get(f"/api/v1/tenants/{tenant['id']}/delete-check", headers=headers).json()
    assert check["blocked"] is True
    assert check["counts"]["rent_payments"] == 1
    assert check["reason"] == "El inquilino tiene pagos de alquiler registrados."
    blocked = client.delete(f"/api/v1/tenants/{tenant['id']}", headers=headers)
    assert blocked.status_code == 409
    assert blocked.json()["error"]["code"] == "CONFLICT_TENANT_HAS_PAYMENTS"


def test_property_duplicate_warning_is_non_blocking_and_case_insensitive(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    first = _create_property(client, headers, "Depto Centro")
    assert first["duplicate_warning"] is None

    duplicate = _create_property(client, headers, "  depto centro  ")
    assert duplicate["name"] == "depto centro"
    warning = duplicate["duplicate_warning"]
    assert warning is not None
    assert warning["fields"] == ["name"]
    assert [match["id"] for match in warning["matches"]] == [first["id"]]
    assert "mismo nombre" in warning["message"]

    other = _create_property(client, headers, "Oficina Norte")
    assert other["duplicate_warning"] is None

    patched_dup = client.patch(
        f"/api/v1/properties/{other['id']}",
        headers=headers,
        json={"name": "DEPTO CENTRO"},
    )
    assert patched_dup.status_code == 200, patched_dup.text
    assert patched_dup.json()["duplicate_warning"]["fields"] == ["name"]
    assert {match["id"] for match in patched_dup.json()["duplicate_warning"]["matches"]} == {
        first["id"],
        duplicate["id"],
    }

    patched_self = client.patch(
        f"/api/v1/properties/{first['id']}",
        headers=headers,
        json={"name": "Depto Centro", "city": "Asunción"},
    )
    assert patched_self.status_code == 200
    self_matches = patched_self.json()["duplicate_warning"]["matches"]
    assert {match["id"] for match in self_matches} == {duplicate["id"], other["id"]}
    assert first["id"] not in {match["id"] for match in self_matches}


def test_duplicate_warning_is_isolated_per_realm(client, db_session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    _create_property(client, headers, "Depto Compartido")
    foreign = _create_property(client, other_headers, "Depto Compartido")
    assert foreign["duplicate_warning"] is None


def test_tenant_duplicate_warning_by_name_and_tax_id(client, db_session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop1 = _create_property(client, headers, "Depto D1")
    prop2 = _create_property(client, headers, "Depto D2")
    prop3 = _create_property(client, headers, "Depto D3")
    first = _create_tenant(
        client,
        headers,
        lease["id"],
        prop1["id"],
        name="Juan Pérez",
        tax_id="80012345-6",
    )
    assert first["duplicate_warning"] is None

    same_name = _create_tenant(
        client,
        headers,
        lease["id"],
        prop2["id"],
        name="  juan pérez ",
        tax_id="99999999-1",
    )
    assert same_name["name"] == "juan pérez"
    assert same_name["duplicate_warning"]["fields"] == ["name"]
    assert [m["id"] for m in same_name["duplicate_warning"]["matches"]] == [first["id"]]

    same_tax = _create_tenant(
        client,
        headers,
        lease["id"],
        prop3["id"],
        name="Otra Persona",
        tax_id="80012345-6",
    )
    assert same_tax["duplicate_warning"]["fields"] == ["tax_id"]
    assert [m["id"] for m in same_tax["duplicate_warning"]["matches"]] == [first["id"]]

    patched_self = client.patch(
        f"/api/v1/tenants/{first['id']}",
        headers=headers,
        json={"city": "Asunción"},
    )
    assert patched_self.status_code == 200
    self_warning = patched_self.json()["duplicate_warning"]
    assert self_warning["fields"] == ["name", "tax_id"]
    assert {match["id"] for match in self_warning["matches"]} == {
        same_name["id"],
        same_tax["id"],
    }
    assert first["id"] not in {match["id"] for match in self_warning["matches"]}

    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    other_prop = _create_property(client, other_headers, "Depto Otro Realm")
    foreign = _create_tenant(
        client,
        other_headers,
        _create_lease(client, other_headers)["id"],
        other_prop["id"],
        name="Juan Pérez",
        tax_id="80012345-6",
    )
    assert foreign["duplicate_warning"] is None


def test_delete_check_rbac_isolation_and_not_found(client, db_session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    collaborator = add_collaborator(client, headers)
    collab_headers = bearer(collaborator["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, "Depto RBAC Check")
    tenant = _create_tenant(client, headers, lease["id"], prop["id"])

    urls = [
        f"/api/v1/properties/{prop['id']}/delete-check",
        f"/api/v1/leases/{lease['id']}/delete-check",
        f"/api/v1/tenants/{tenant['id']}/delete-check",
    ]
    for url in urls:
        assert client.get(url).status_code == 401
        assert client.get(url, headers=collab_headers).status_code == 200
        foreign = client.get(url, headers=other_headers)
        assert foreign.status_code == 404
        assert foreign.json()["error"]["code"] == "NOT_FOUND"

    for url in (
        "/api/v1/properties/999999/delete-check",
        "/api/v1/leases/999999/delete-check",
        "/api/v1/tenants/999999/delete-check",
    ):
        assert client.get(url, headers=headers).status_code == 404


def test_lease_duplicate_warning_is_non_blocking_and_case_insensitive(
    client, db_session
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    first = _create_lease(client, headers, name="Contrato Mensual 12m")
    assert first["duplicate_warning"] is None

    duplicate = _create_lease(client, headers, name="  contrato mensual 12m  ")
    assert duplicate["name"] == "contrato mensual 12m"
    warning = duplicate["duplicate_warning"]
    assert warning is not None
    assert warning["fields"] == ["name"]
    assert [match["id"] for match in warning["matches"]] == [first["id"]]
    assert "mismo nombre" in warning["message"]
    assert "un plan de contrato" in warning["message"]
    assert "una plantilla de contrato" not in warning["message"]

    other_lease = _create_lease(client, headers, name="Contrato Anual")
    assert other_lease["duplicate_warning"] is None
    patched = client.patch(
        f"/api/v1/leases/{other_lease['id']}",
        headers=headers,
        json={"name": "CONTRATO MENSUAL 12M"},
    )
    assert patched.status_code == 200, patched.text
    patched_warning = patched.json()["duplicate_warning"]
    assert "un plan de contrato" in patched_warning["message"]
    assert "una plantilla de contrato" not in patched_warning["message"]
    assert {match["id"] for match in patched_warning["matches"]} == {
        first["id"],
        duplicate["id"],
    }

    other_realm = create_owner_realm(client, db_session)
    foreign = _create_lease(
        client,
        bearer(other_realm["access_token"]),
        name="Contrato Mensual 12m",
    )
    assert foreign["duplicate_warning"] is None
