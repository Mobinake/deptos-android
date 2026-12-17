from tests.helpers import add_collaborator, bearer, signup_owner

EXPECTED_KEYS = ["setup_contract", "setup_property", "setup_tenant", "setup_email"]


def todos_by_key(client, headers: dict[str, str]) -> dict[str, dict]:
    response = client.get("/api/v1/todos", headers=headers)
    assert response.status_code == 200, response.text
    items = response.json()["items"]
    assert [item["key"] for item in items] == EXPECTED_KEYS
    return {item["key"]: item for item in items}


def create_property(client, headers: dict[str, str]) -> dict:
    response = client.post(
        "/api/v1/properties",
        headers=headers,
        json={"name": "Depto 1", "type": "apartment", "price": "1000000"},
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


def create_tenant(client, headers: dict[str, str], lease_id: int, property_id: int) -> dict:
    response = client.post(
        "/api/v1/tenants",
        headers=headers,
        json={
            "name": "Inquilino Todo",
            "lease_id": lease_id,
            "begin_date": "2026-01-01",
            "end_date": "2026-06-30",
            "properties": [{"property_id": property_id, "rent": "1000000"}],
        },
    )
    assert response.status_code == 201, response.text
    return response.json()


def test_todos_empty_realm(client) -> None:
    owner = signup_owner(client)
    todos = todos_by_key(client, bearer(owner["access_token"]))

    assert todos["setup_contract"]["completed"] is False
    assert todos["setup_property"]["completed"] is False
    assert todos["setup_tenant"]["completed"] is False
    assert todos["setup_tenant"]["blocked"] is True
    assert todos["setup_email"]["completed"] is False
    assert todos["setup_email"]["optional"] is True
    assert todos["setup_email"]["blocked"] is False
    assert todos["setup_contract"]["optional"] is False
    assert all(todo["label"] for todo in todos.values())


def test_todos_with_only_lease(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    create_lease(client, headers)

    todos = todos_by_key(client, headers)
    assert todos["setup_contract"]["completed"] is True
    assert todos["setup_property"]["completed"] is False
    assert todos["setup_tenant"]["blocked"] is True
    assert todos["setup_tenant"]["completed"] is False


def test_todos_with_only_property(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    create_property(client, headers)

    todos = todos_by_key(client, headers)
    assert todos["setup_property"]["completed"] is True
    assert todos["setup_contract"]["completed"] is False
    assert todos["setup_tenant"]["blocked"] is True


def test_todos_with_property_and_lease_unblock_tenant(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    prop = create_property(client, headers)
    lease = create_lease(client, headers)

    todos = todos_by_key(client, headers)
    assert todos["setup_property"]["completed"] is True
    assert todos["setup_contract"]["completed"] is True
    assert todos["setup_tenant"]["blocked"] is False
    assert todos["setup_tenant"]["completed"] is False

    tenant = create_tenant(client, headers, lease["id"], prop["id"])
    todos_after = todos_by_key(client, headers)
    assert todos_after["setup_tenant"]["blocked"] is False
    assert todos_after["setup_tenant"]["completed"] is True

    deleted = client.delete(f"/api/v1/tenants/{tenant['id']}", headers=headers)
    assert deleted.status_code == 204
    todos_reverted = todos_by_key(client, headers)
    assert todos_reverted["setup_tenant"]["completed"] is False


def test_todos_email_completed_when_smtp_configured(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    patched = client.patch(
        "/api/v1/realm",
        headers=headers,
        json={"smtp_config": {"server": "smtp.example.com", "port": 587}},
    )
    assert patched.status_code == 200, patched.text

    todos = todos_by_key(client, headers)
    assert todos["setup_email"]["completed"] is True
    assert todos["setup_email"]["optional"] is True


def test_collaborator_can_read_todos(client) -> None:
    owner = signup_owner(client)
    collaborator = add_collaborator(client, bearer(owner["access_token"]))
    todos = todos_by_key(client, bearer(collaborator["access_token"]))
    assert todos["setup_property"]["completed"] is False


def test_todos_require_authentication(client) -> None:
    assert client.get("/api/v1/todos").status_code == 401
