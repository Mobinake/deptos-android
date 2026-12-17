from datetime import UTC, datetime, timedelta

from sqlalchemy.orm import Session

from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner


def property_payload(**overrides) -> dict:
    payload = {
        "name": "Depto Base",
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


def tenant_payload(lease_id: int, property_ids: list[int], **overrides) -> dict:
    payload = {
        "name": "Inquilino Prueba",
        "lease_id": lease_id,
        "begin_date": "2026-01-01",
        "end_date": "2026-12-31",
        "properties": [
            {"property_id": property_id, "rent": "1000000"} for property_id in property_ids
        ],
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
    property_ids: list[int],
    **overrides,
) -> dict:
    response = client.post(
        "/api/v1/tenants",
        headers=headers,
        json=tenant_payload(lease_id, property_ids, **overrides),
    )
    assert response.status_code == 201, response.text
    return response.json()


def create_contract(
    client,
    headers: dict[str, str],
    lease_id: int,
    property_ids: list[int],
    *,
    name: str,
    end_date,
    begin_date=None,
    **overrides,
) -> dict:
    begin = begin_date or (end_date - timedelta(days=60))
    return create_tenant(
        client,
        headers,
        lease_id,
        property_ids,
        name=name,
        begin_date=begin.isoformat(),
        end_date=end_date.isoformat(),
        **overrides,
    )


def _search(client, headers: dict[str, str], **params) -> dict:
    response = client.get("/api/v1/search", headers=headers, params=params)
    assert response.status_code == 200, response.text
    return response.json()


def test_search_matches_each_group_and_echoes_trimmed_query(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    commercial = create_lease(
        client,
        headers,
        name="Alquiler comercial",
        description="Local céntrico sobre avenida",
    )
    residential = create_lease(client, headers, name="Alquiler residencial")
    mirador = create_property(
        client,
        headers,
        name="Depto Mirador",
        city="Asunción",
        street1="Av. Mariscal 123",
    )
    norte = create_property(
        client,
        headers,
        name="Casa Norte",
        description="Casa con jardín amplio",
        city="Luque",
    )
    alfa = create_tenant(
        client,
        headers,
        commercial["id"],
        [mirador["id"]],
        name="María Gómez",
        reference="REF-ALFA",
    )
    sol = create_tenant(
        client,
        headers,
        residential["id"],
        [norte["id"]],
        name="Constructora Sol",
        reference="OBRA-77",
        is_company=True,
        company="Sol S.A.",
        tax_id="900123-1",
    )

    by_name = _search(client, headers, q="mirador")
    assert by_name["q"] == "mirador"
    assert [item["id"] for item in by_name["properties"]] == [mirador["id"]]
    assert by_name["leases"] == []
    assert by_name["tenants"] == []

    by_street = _search(client, headers, q="mariscal")
    assert [item["id"] for item in by_street["properties"]] == [mirador["id"]]

    by_city = _search(client, headers, q="asunc")
    assert [item["id"] for item in by_city["properties"]] == [mirador["id"]]

    by_description = _search(client, headers, q="jardín")
    assert [item["id"] for item in by_description["properties"]] == [norte["id"]]

    by_lease_name = _search(client, headers, q="comercial")
    assert [item["id"] for item in by_lease_name["leases"]] == [commercial["id"]]
    assert by_lease_name["properties"] == []
    assert [item["id"] for item in _search(client, headers, q="céntrico")["leases"]] == [
        commercial["id"]
    ]

    by_reference = _search(client, headers, q="REF-ALFA")
    assert [item["id"] for item in by_reference["tenants"]] == [alfa["id"]]
    tenant_body = by_reference["tenants"][0]
    assert tenant_body["name"] == "María Gómez"
    assert tenant_body["properties"][0]["property_id"] == mirador["id"]
    assert "deposit_balance" in tenant_body
    assert "contacts" in tenant_body
    assert "deposits" in tenant_body

    assert [item["id"] for item in _search(client, headers, q="900123")["tenants"]] == [sol["id"]]
    assert [item["id"] for item in _search(client, headers, q="sol s.a.")["tenants"]] == [
        sol["id"]
    ]
    assert [item["id"] for item in _search(client, headers, q="maría")["tenants"]] == [alfa["id"]]

    trimmed = _search(client, headers, q="  Mirador  ")
    assert trimmed["q"] == "Mirador"
    assert [item["id"] for item in trimmed["properties"]] == [mirador["id"]]


def test_search_empty_query_returns_empty_lists(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers, name="Alquiler comercial")
    prop = create_property(client, headers, name="Depto Mirador", city="Asunción")
    create_tenant(client, headers, lease["id"], [prop["id"]], name="María Gómez")

    for params in ({"q": ""}, {"q": "   "}, {}):
        body = _search(client, headers, **params)
        assert body == {"q": "", "properties": [], "leases": [], "tenants": []}


def test_search_respects_realm_isolation(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers, name="Alquiler zafiro")
    prop = create_property(client, headers, name="Depto Zafiro", city="Encarnación")
    create_tenant(client, headers, lease["id"], [prop["id"]], name="Zafiro Inquilino")

    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])

    foreign = _search(client, other_headers, q="zafiro")
    assert foreign == {"q": "zafiro", "properties": [], "leases": [], "tenants": []}

    own = _search(client, headers, q="zafiro")
    assert [item["name"] for item in own["properties"]] == ["Depto Zafiro"]
    assert [item["name"] for item in own["leases"]] == ["Alquiler zafiro"]
    assert [item["name"] for item in own["tenants"]] == ["Zafiro Inquilino"]

    other_prop = create_property(client, other_headers, name="Depto Zafiro Ajeno")
    assert [item["id"] for item in _search(client, other_headers, q="zafiro")["properties"]] == [
        other_prop["id"]
    ]
    assert [item["id"] for item in _search(client, headers, q="zafiro")["properties"]] == [
        prop["id"]
    ]


def test_search_respects_limit_per_group(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers, name="Torre modelo base")
    for index in range(1, 4):
        create_lease(client, headers, name=f"Torre modelo {index}")
    properties = [
        create_property(client, headers, name=f"Torre unidad {index:02d}") for index in range(1, 13)
    ]
    for index in range(1, 4):
        create_tenant(
            client,
            headers,
            lease["id"],
            [properties[index - 1]["id"]],
            name=f"Torre inquilino {index}",
            begin_date=f"2026-0{index}-01",
            end_date=f"2026-0{index}-28",
        )

    default = _search(client, headers, q="torre")
    assert len(default["properties"]) == 10
    assert len(default["leases"]) == 4
    assert len(default["tenants"]) == 3
    assert [item["id"] for item in default["properties"]] == sorted(
        item["id"] for item in default["properties"]
    )

    limited = _search(client, headers, q="torre", limit=2)
    assert [item["id"] for item in limited["properties"]] == [
        properties[0]["id"],
        properties[1]["id"],
    ]
    assert len(limited["leases"]) == 2
    assert len(limited["tenants"]) == 2
    assert [item["id"] for item in limited["leases"]] == sorted(
        item["id"] for item in limited["leases"]
    )

    everything = _search(client, headers, q="torre", limit=50)
    assert len(everything["properties"]) == 12
    assert len(everything["leases"]) == 4
    assert len(everything["tenants"]) == 3

    for bad_limit in ("0", "51", "-1"):
        response = client.get(
            "/api/v1/search",
            headers=headers,
            params={"q": "torre", "limit": bad_limit},
        )
        assert response.status_code == 422, bad_limit


def test_search_and_dashboard_permissions(client) -> None:
    for url in (
        "/api/v1/search",
        "/api/v1/search?q=algo",
        "/api/v1/dashboard/contracts-near-renewal",
    ):
        assert client.get(url).status_code == 401

    owner = signup_owner(client)
    collaborator = add_collaborator(client, bearer(owner["access_token"]))
    headers = bearer(collaborator["access_token"])
    lease = create_lease(client, headers, name="Alquiler colaboradora")
    prop = create_property(client, headers, name="Depto Colaboradora")
    today = datetime.now(UTC).date()
    create_contract(
        client,
        headers,
        lease["id"],
        [prop["id"]],
        name="Inquilino Colaboradora",
        end_date=today + timedelta(days=2),
    )

    found = _search(client, headers, q="colaboradora")
    assert [item["id"] for item in found["properties"]] == [prop["id"]]
    assert [item["id"] for item in found["leases"]] == [lease["id"]]
    assert len(found["tenants"]) == 1

    near = client.get("/api/v1/dashboard/contracts-near-renewal", headers=headers)
    assert near.status_code == 200, near.text
    assert len(near.json()) == 1
    assert near.json()[0]["days_remaining"] == 2


def test_meta_marks_dashboard_ready(client) -> None:
    response = client.get("/api/v1/info")
    assert response.status_code == 200
    assert response.json()["modules"]["dashboard"] == "ready"


def _dashboard(client, headers: dict[str, str], **params):
    response = client.get(
        "/api/v1/dashboard/contracts-near-renewal",
        headers=headers,
        params=params,
    )
    assert response.status_code == 200, response.text
    return response.json()


def test_contracts_near_renewal_includes_active_in_range_with_properties(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    today = datetime.now(UTC).date()
    prop_a = create_property(client, headers, name="Depto Uno")
    prop_b = create_property(client, headers, name="Depto Dos")
    prop_far = create_property(client, headers, name="Depto Lejano")
    prop_terminated = create_property(client, headers, name="Depto Terminado")
    prop_out = create_property(client, headers, name="Depto Fuera")

    in_range = create_contract(
        client,
        headers,
        lease["id"],
        [prop_b["id"], prop_a["id"]],
        name="Ana En Rango",
        reference="CTR-1",
        end_date=today + timedelta(days=5),
    )
    far = create_contract(
        client,
        headers,
        lease["id"],
        [prop_far["id"]],
        name="Fuera De Rango",
        end_date=today + timedelta(days=10),
    )
    terminated = create_contract(
        client,
        headers,
        lease["id"],
        [prop_terminated["id"]],
        name="Contrato Terminado",
        end_date=today + timedelta(days=2),
    )
    out_of_range = create_contract(
        client,
        headers,
        lease["id"],
        [prop_out["id"]],
        name="Muy Lejano",
        end_date=today + timedelta(days=11),
    )
    patched = client.patch(
        f"/api/v1/tenants/{terminated['id']}",
        headers=headers,
        json={"termination_date": today.isoformat()},
    )
    assert patched.status_code == 200, patched.text

    body = _dashboard(client, headers)
    assert [item["tenant_id"] for item in body] == [in_range["id"]]
    entry = body[0]
    assert entry["tenant_name"] == "Ana En Rango"
    assert entry["reference"] == "CTR-1"
    assert entry["end_date"] == (today + timedelta(days=5)).isoformat()
    assert entry["days_remaining"] == 5
    assert entry["property_ids"] == sorted([prop_a["id"], prop_b["id"]])
    assert entry["property_names"] == ["Depto Uno", "Depto Dos"]

    ids = {item["tenant_id"] for item in body}
    assert far["id"] not in ids
    assert terminated["id"] not in ids
    assert out_of_range["id"] not in ids

    wider = _dashboard(client, headers, days=10)
    wider_by_id = {item["tenant_id"]: item for item in wider}
    assert far["id"] in wider_by_id
    assert wider_by_id[far["id"]]["days_remaining"] == 10
    assert wider_by_id[far["id"]]["property_ids"] == [prop_far["id"]]
    assert wider_by_id[far["id"]]["property_names"] == ["Depto Lejano"]
    assert terminated["id"] not in wider_by_id
    assert out_of_range["id"] not in wider_by_id


def test_contracts_near_renewal_boundaries_and_validation(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    today = datetime.now(UTC).date()
    props = [create_property(client, headers, name=f"Depto Borde {index}") for index in range(4)]

    ends_today = create_contract(
        client,
        headers,
        lease["id"],
        [props[0]["id"]],
        name="Vence Hoy",
        begin_date=today,
        end_date=today,
    )
    ends_edge = create_contract(
        client,
        headers,
        lease["id"],
        [props[1]["id"]],
        name="Vence En Borde",
        end_date=today + timedelta(days=7),
    )
    ends_after = create_contract(
        client,
        headers,
        lease["id"],
        [props[2]["id"]],
        name="Vence Después",
        end_date=today + timedelta(days=8),
    )

    default_body = _dashboard(client, headers)
    by_id = {item["tenant_id"]: item for item in default_body}
    assert set(by_id) == {ends_today["id"], ends_edge["id"]}
    assert by_id[ends_today["id"]]["days_remaining"] == 0
    assert by_id[ends_edge["id"]]["days_remaining"] == 7
    assert ends_after["id"] not in by_id

    zero = _dashboard(client, headers, days=0)
    assert [item["tenant_id"] for item in zero] == [ends_today["id"]]
    assert zero[0]["days_remaining"] == 0
    assert zero[0]["end_date"] == today.isoformat()

    assert client.get(
        "/api/v1/dashboard/contracts-near-renewal",
        headers=headers,
        params={"days": -1},
    ).status_code == 422
    assert client.get(
        "/api/v1/dashboard/contracts-near-renewal",
        headers=headers,
        params={"days": 366},
    ).status_code == 422
    assert client.get(
        "/api/v1/dashboard/contracts-near-renewal",
        headers=headers,
        params={"days": "semana"},
    ).status_code == 422


def test_contracts_near_renewal_orders_by_end_date_then_id(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    today = datetime.now(UTC).date()
    props = [create_property(client, headers, name=f"Depto Orden {index}") for index in range(3)]

    later = create_contract(
        client,
        headers,
        lease["id"],
        [props[0]["id"]],
        name="Orden Tarde",
        end_date=today + timedelta(days=5),
    )
    first_tie = create_contract(
        client,
        headers,
        lease["id"],
        [props[1]["id"]],
        name="Orden Empate A",
        end_date=today + timedelta(days=2),
    )
    second_tie = create_contract(
        client,
        headers,
        lease["id"],
        [props[2]["id"]],
        name="Orden Empate B",
        end_date=today + timedelta(days=2),
    )

    body = _dashboard(client, headers)
    assert [item["tenant_id"] for item in body] == [
        first_tie["id"],
        second_tie["id"],
        later["id"],
    ]

    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    other_lease = create_lease(client, other_headers, name="Alquiler ajeno")
    other_prop = create_property(client, other_headers, name="Depto Ajeno")
    create_contract(
        client,
        other_headers,
        other_lease["id"],
        [other_prop["id"]],
        name="Contrato Ajeno",
        end_date=today + timedelta(days=1),
    )

    assert [item["tenant_id"] for item in _dashboard(client, headers)] == [
        first_tie["id"],
        second_tie["id"],
        later["id"],
    ]
    other_body = _dashboard(client, other_headers)
    assert [item["tenant_name"] for item in other_body] == ["Contrato Ajeno"]
    assert other_body[0]["property_names"] == ["Depto Ajeno"]


def test_search_returns_dynamic_property_occupancy_status(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = create_lease(client, headers)
    occupied = create_property(client, headers, name="Aurora Ocupado")
    vacant = create_property(client, headers, name="Aurora Libre")
    today = datetime.now(UTC).date()
    create_contract(
        client,
        headers,
        lease["id"],
        [occupied["id"]],
        name="Inquilino Aurora",
        begin_date=today - timedelta(days=5),
        end_date=today + timedelta(days=25),
    )

    result = _search(client, headers, q="aurora")
    statuses = {item["id"]: item["status"] for item in result["properties"]}
    assert statuses == {
        occupied["id"]: "occupied",
        vacant["id"]: "vacant",
    }
