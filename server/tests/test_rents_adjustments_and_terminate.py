import secrets
from datetime import date, timedelta
from decimal import Decimal

from sqlalchemy.orm import Session

from app.models.rent import Rent
from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner


def _create_lease(client, headers: dict[str, str], **overrides) -> dict:
    payload = {"name": "Mensual", "number_of_terms": 12, "time_range": "months"}
    payload.update(overrides)
    response = client.post("/api/v1/leases", headers=headers, json=payload)
    assert response.status_code == 201, response.text
    return response.json()


def _create_property(client, headers: dict[str, str], **overrides) -> dict:
    payload = {"name": "Depto 1A", "type": "apartment", "price": "1000000.00"}
    payload.update(overrides)
    response = client.post("/api/v1/properties", headers=headers, json=payload)
    assert response.status_code == 201, response.text
    return response.json()


def _create_tenant(
    client,
    headers: dict[str, str],
    lease_id: int,
    property_id: int,
    **overrides,
) -> dict:
    payload = {
        "name": "Carlos Ruiz",
        "reference": "CTR-B10-1",
        "lease_id": lease_id,
        "begin_date": "2026-01-01",
        "end_date": "2026-04-30",
        "is_vat": True,
        "vat_ratio": "10",
        "discount": "50000",
        "expected_security_deposit": "1000000",
        "properties": [
            {
                "property_id": property_id,
                "rent": "1000000",
                "expenses": [
                    {
                        "title": "Expensas",
                        "amount": "150000",
                        "begin_date": "2026-01-01",
                        "end_date": "2026-04-30",
                    }
                ],
            }
        ],
    }
    payload.update(overrides)
    response = client.post("/api/v1/tenants", headers=headers, json=payload)
    assert response.status_code == 201, response.text
    return response.json()


def test_adjustments_recalculate_vat_rounding_and_cascade_balances(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, name="Depto 2B")
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        begin_date="2026-01-01",
        end_date="2026-03-31",
        is_vat=True,
        vat_ratio="21",
        discount="100.05",
        properties=[
            {
                "property_id": prop["id"],
                "rent": "1000.05",
                "expenses": [],
            }
        ],
    )

    url = f"/api/v1/rents/tenant/{tenant['id']}/2026010100/adjustments"
    adj1 = client.patch(
        url,
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "debts": [{"description": "Mora por atraso", "amount": "50.05"}],
            "discounts": [{"description": "Bonificación pintura", "amount": "20.05"}],
        },
    )
    assert adj1.status_code == 200, adj1.text
    assert adj1.headers["Idempotent-Replayed"] == "false"
    body1 = adj1.json()

    # Base 1000.05 (+210.01) + Debt 50.05 (+10.51) - Contract discount 100.05 (-21.01)
    # - Manual discount 20.05 (-4.21) => VAT = 195.30; grand_total = 1125.30
    assert body1["total"]["pre_tax_amount"] == "1000.05"
    assert body1["total"]["debts"] == "50.05"
    assert body1["total"]["discount"] == "120.10"
    assert body1["total"]["vat"] == "195.30"
    assert body1["total"]["grand_total"] == "1125.30"
    assert len(body1["debts"]) == 1
    assert body1["debts"][0]["source"] == "manual"
    assert len(body1["discounts"]) == 2
    assert {d["source"] for d in body1["discounts"]} == {"contract", "manual"}

    # Arrastre en cascada a febrero y marzo:
    # Mes base sin manuales: 1000.05 - 100.05 + (210.01 - 21.01) = 1089.00
    history1 = client.get(f"/api/v1/rents/tenant/{tenant['id']}", headers=headers).json()["items"]
    assert history1[1]["balance"] == "1125.30"
    assert history1[1]["grand_total"] == "2214.30"
    assert history1[2]["balance"] == "2214.30"
    assert history1[2]["grand_total"] == "3303.30"

    # PATCH solo de debts reemplaza debts y preserva manual discounts existentes
    adj2 = client.patch(
        url,
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "debts": [{"description": "Llave nueva", "amount": "100.00"}],
        },
    )
    assert adj2.status_code == 200, adj2.text
    body2 = adj2.json()
    assert [d["description"] for d in body2["debts"]] == ["Llave nueva"]
    assert body2["total"]["debts"] == "100.00"
    assert body2["total"]["discount"] == "120.10"
    # Base 1000.05 (+210.01) + Debt 100.00 (+21.00) - 120.10 (-25.22) => VAT 205.79, total 1185.74
    assert body2["total"]["vat"] == "205.79"
    assert body2["total"]["grand_total"] == "1185.74"

    # Limpiar ambos arreglos con [] deja solo el descuento contractual
    adj3 = client.patch(
        url,
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"debts": [], "discounts": []},
    )
    assert adj3.status_code == 200, adj3.text
    body3 = adj3.json()
    assert body3["debts"] == []
    assert [d["source"] for d in body3["discounts"]] == ["contract"]
    assert body3["total"]["grand_total"] == "1089.00"

    history_cleared = client.get(
        f"/api/v1/rents/tenant/{tenant['id']}",
        headers=headers,
    ).json()["items"]
    assert history_cleared[1]["balance"] == "1089.00"
    assert history_cleared[2]["balance"] == "2178.00"


def test_adjustments_validation_and_idempotency(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers)
    tenant = _create_tenant(client, headers, lease["id"], prop["id"])
    url = f"/api/v1/rents/tenant/{tenant['id']}/2026010100/adjustments"
    payload = {"debts": [{"description": "Multa", "amount": "50000"}], "discounts": []}

    # Sin Idempotency-Key -> 400
    missing = client.patch(url, headers=headers, json=payload)
    assert missing.status_code == 400
    assert missing.json()["error"]["code"] == "IDEMPOTENCY_KEY_REQUIRED"

    blank = client.patch(url, headers={**headers, "Idempotency-Key": "  "}, json=payload)
    assert blank.status_code == 400
    assert blank.json()["error"]["code"] == "IDEMPOTENCY_KEY_REQUIRED"

    key = secrets.token_hex(16)
    first = client.patch(url, headers={**headers, "Idempotency-Key": key}, json=payload)
    assert first.status_code == 200, first.text
    assert first.headers["Idempotent-Replayed"] == "false"

    # Replay equivalente -> 200 con Idempotent-Replayed: true
    replay = client.patch(
        url,
        headers={**headers, "Idempotency-Key": key},
        json={"debts": [{"description": "Multa", "amount": "50000.00"}], "discounts": []},
    )
    assert replay.status_code == 200, replay.text
    assert replay.headers["Idempotent-Replayed"] == "true"
    assert replay.json() == first.json()

    # Conflicto con payload distinto -> 409
    conflict = client.patch(
        url,
        headers={**headers, "Idempotency-Key": key},
        json={"debts": [{"description": "Multa", "amount": "75000"}], "discounts": []},
    )
    assert conflict.status_code == 409, conflict.text
    assert conflict.json()["error"]["code"] == "IDEMPOTENCY_KEY_CONFLICT"

    # Validaciones de esquema -> 422
    for bad_payload in (
        {"debts": [{"description": "Cero", "amount": "0"}]},
        {"debts": [{"description": "Negativo", "amount": "-10"}]},
        {"discounts": [{"description": "   ", "amount": "100"}]},
        {"debts": None},
    ):
        bad = client.patch(
            url,
            headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
            json=bad_payload,
        )
        assert bad.status_code == 422, bad_payload


def test_terminate_settlement_deposit_refund_future_rents_and_property_release(
    client,
    db_session: Session,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, name="Depto Libertad")

    today = date.today()
    begin_date = date(today.year, today.month, 1)
    # 4 meses cubriendo today para validar estado occupied -> vacant
    end_month = begin_date.month + 3
    end_year = begin_date.year + (end_month - 1) // 12
    end_month = ((end_month - 1) % 12) + 1
    end_date = date(end_year, end_month, 28)

    # Segundo mes inicia el 1 del mes siguiente
    m2_month = begin_date.month + 1
    m2_year = begin_date.year + (m2_month - 1) // 12
    m2_month = ((m2_month - 1) % 12) + 1
    m2_start = date(m2_year, m2_month, 1)
    term_1 = begin_date.year * 1_000_000 + begin_date.month * 10_000 + 100
    term_2 = m2_start.year * 1_000_000 + m2_start.month * 10_000 + 100
    termination_date = max(today, m2_start + timedelta(days=5))

    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        begin_date=begin_date.isoformat(),
        end_date=end_date.isoformat(),
        is_vat=False,
        vat_ratio="0",
        discount="0",
        properties=[{"property_id": prop["id"], "rent": "1000000", "expenses": []}],
    )

    # Antes de terminar: propiedad debe figurar occupied
    prop_before = client.get(f"/api/v1/properties/{prop['id']}", headers=headers).json()
    assert prop_before["status"] == "occupied"
    assert (
        client.get("/api/v1/properties?status=occupied", headers=headers).json()["total"] == 1
    )

    # Depósito en garantía recibido: 1_000_000
    dep = client.post(
        f"/api/v1/tenants/{tenant['id']}/deposits",
        headers=headers,
        json={
            "kind": "entry",
            "amount": "1000000",
            "date": begin_date.isoformat(),
            "payment_type": "transfer",
            "reference": "DEP-001",
        },
    )
    assert dep.status_code == 201, dep.text

    # Pago de mes 1 completo (1_000_000) y parcial de mes 2 (400_000) -> saldo alquileres 600_000
    assert (
        client.post(
            f"/api/v1/rents/tenant/{tenant['id']}/{term_1}/payments",
            headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
            json={"date": begin_date.isoformat(), "amount": "1000000", "payment_type": "transfer"},
        ).status_code
        == 201
    )
    assert (
        client.post(
            f"/api/v1/rents/tenant/{tenant['id']}/{term_2}/payments",
            headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
            json={"date": m2_start.isoformat(), "amount": "400000", "payment_type": "cash"},
        ).status_code
        == 201
    )

    rents_before = client.get(f"/api/v1/rents/tenant/{tenant['id']}", headers=headers).json()[
        "items"
    ]
    assert len(rents_before) == 4
    future_rent_ids = [r["id"] for r in rents_before[2:]]

    # Intentar devolver más depósito que el saldo -> 409 sin mutar contrato
    over_refund = client.post(
        f"/api/v1/tenants/{tenant['id']}/terminate",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "termination_date": termination_date.isoformat(),
            "refund_deposit_amount": "1200000",
            "refund_payment_type": "transfer",
        },
    )
    assert over_refund.status_code == 409
    assert over_refund.json()["error"]["code"] == "DEPOSIT_REFUND_EXCEEDS_BALANCE"
    still_active = client.get(f"/api/v1/tenants/{tenant['id']}", headers=headers).json()
    assert still_active["status"] == "active"
    assert still_active["termination_date"] is None

    # Terminación válida: devuelve 300_000 del depósito (retiene 700_000 contra 600_000 de alquiler)
    # => net_settlement = 600_000 - 700_000 = -100_000.00 (saldo a favor del inquilino)
    term_key = secrets.token_hex(16)
    terminated = client.post(
        f"/api/v1/tenants/{tenant['id']}/terminate",
        headers={**headers, "Idempotency-Key": term_key},
        json={
            "termination_date": termination_date.isoformat(),
            "refund_deposit_amount": "300000",
            "refund_payment_type": "transfer",
            "refund_reference": "DEV-001",
            "notes": "Entrega de llaves conforme",
        },
    )
    assert terminated.status_code == 200, terminated.text
    assert terminated.headers["Idempotent-Replayed"] == "false"
    body = terminated.json()

    assert body["tenant"]["status"] == "terminated"
    assert body["tenant"]["termination_date"] == termination_date.isoformat()
    assert body["tenant"]["deposit_balance"] == "700000.00"
    assert body["tenant"]["properties"][0]["exit_date"] == termination_date.isoformat()
    assert len(body["tenant"]["deposits"]) == 2
    assert body["tenant"]["deposits"][1]["kind"] == "refund"
    assert body["tenant"]["deposits"][1]["amount"] == "300000.00"

    settlement = body["settlement"]
    assert settlement["termination_date"] == termination_date.isoformat()
    assert settlement["final_rent_balance"] == "600000.00"
    assert settlement["deposit_received"] == "1000000.00"
    assert settlement["deposit_refunded"] == "300000.00"
    assert settlement["deposit_net"] == "700000.00"
    assert settlement["net_settlement"] == "-100000.00"
    assert settlement["closed_future_rents_count"] == 2
    assert settlement["recalculated_rents_count"] == 2
    assert settlement["notes"] == "Entrega de llaves conforme"

    assert len(body["released_properties"]) == 1
    assert body["released_properties"][0]["property_id"] == prop["id"]
    assert body["released_properties"][0]["exit_date"] == termination_date.isoformat()
    assert body["released_properties"][0]["status"] == "vacant"

    # Períodos futuros eliminados y corte ajustado en el último período mantenido
    rents_after = client.get(f"/api/v1/rents/tenant/{tenant['id']}", headers=headers).json()[
        "items"
    ]
    assert [r["term"] for r in rents_after] == [term_1, term_2]
    assert rents_after[-1]["period_end"] == termination_date.isoformat()
    assert rents_after[-1]["remaining"] == "600000.00"

    # Tombstones registrados en sync/pull para los rents futuros eliminados
    pull = client.post("/api/v1/sync/pull", headers=headers, json={}).json()
    assert set(future_rent_ids) <= set(pull["removed_rent_ids"])
    assert db_session.query(Rent).filter(Rent.id.in_(future_rent_ids)).count() == 0

    # Propiedad vuelve a estado vacant y permite crear nuevo inquilino sin 409
    prop_after = client.get(f"/api/v1/properties/{prop['id']}", headers=headers).json()
    assert prop_after["status"] == "vacant"
    assert (
        client.get("/api/v1/properties?status=vacant", headers=headers).json()["total"] == 1
    )

    new_tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        name="Nuevo Inquilino",
        reference="CTR-B10-2",
        begin_date=begin_date.isoformat(),
        end_date=end_date.isoformat(),
        properties=[{"property_id": prop["id"], "rent": "1100000", "expenses": []}],
    )
    assert new_tenant["status"] == "active"

    # Idempotencia: replay retorna exactamente la misma respuesta sin re-ejecutar
    replay = client.post(
        f"/api/v1/tenants/{tenant['id']}/terminate",
        headers={**headers, "Idempotency-Key": term_key},
        json={
            "termination_date": termination_date.isoformat(),
            "refund_deposit_amount": "300000.00",
            "refund_payment_type": "transfer",
            "refund_reference": "DEV-001",
            "notes": "Entrega de llaves conforme",
        },
    )
    assert replay.status_code == 200, replay.text
    assert replay.headers["Idempotent-Replayed"] == "true"
    assert replay.json() == body

    # Misma Idempotency-Key con otro payload -> 409 IDEMPOTENCY_KEY_CONFLICT
    conflict_idem = client.post(
        f"/api/v1/tenants/{tenant['id']}/terminate",
        headers={**headers, "Idempotency-Key": term_key},
        json={"termination_date": termination_date.isoformat()},
    )
    assert conflict_idem.status_code == 409
    assert conflict_idem.json()["error"]["code"] == "IDEMPOTENCY_KEY_CONFLICT"

    # Nuevo intento con otra clave sobre contrato ya terminado -> 409 TENANT_TERMINATED
    already = client.post(
        f"/api/v1/tenants/{tenant['id']}/terminate",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"termination_date": termination_date.isoformat()},
    )
    assert already.status_code == 409
    assert already.json()["error"]["code"] == "TENANT_TERMINATED"


def test_terminate_validation_idempotency_required_and_paid_future_rent_guard(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers)
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        begin_date="2026-02-01",
        end_date="2026-04-30",
        is_vat=False,
        vat_ratio="0",
        discount="0",
        properties=[{"property_id": prop["id"], "rent": "800000", "expenses": []}],
    )
    url = f"/api/v1/tenants/{tenant['id']}/terminate"

    # Sin Idempotency-Key -> 400
    missing = client.post(url, headers=headers, json={"termination_date": "2026-03-15"})
    assert missing.status_code == 400
    assert missing.json()["error"]["code"] == "IDEMPOTENCY_KEY_REQUIRED"

    # termination_date < begin_date -> 422
    before_begin = client.post(
        url,
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"termination_date": "2026-01-31"},
    )
    assert before_begin.status_code == 422
    assert before_begin.json()["error"]["code"] == "INVALID_DATE_RANGE"

    # Si un período futuro (abril) ya tiene pago, bloquear terminación en marzo con 409
    assert (
        client.post(
            f"/api/v1/rents/tenant/{tenant['id']}/2026040100/payments",
            headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
            json={"date": "2026-02-10", "amount": "100000", "payment_type": "cash"},
        ).status_code
        == 201
    )
    blocked_paid = client.post(
        url,
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"termination_date": "2026-03-15"},
    )
    assert blocked_paid.status_code == 409
    assert blocked_paid.json()["error"]["code"] == "CONFLICT_RENT_HAS_PAYMENTS"


def test_adjustments_and_terminate_rbac_and_realm_isolation(
    client,
    db_session: Session,
) -> None:
    owner = signup_owner(client)
    owner_headers = bearer(owner["access_token"])
    collab = add_collaborator(client, owner_headers)
    collab_headers = bearer(collab["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])

    lease = _create_lease(client, owner_headers)
    prop = _create_property(client, owner_headers)
    tenant = _create_tenant(
        client,
        owner_headers,
        lease["id"],
        prop["id"],
        begin_date="2026-01-01",
        end_date="2026-02-28",
    )

    adj_url = f"/api/v1/rents/tenant/{tenant['id']}/2026010100/adjustments"
    term_url = f"/api/v1/tenants/{tenant['id']}/terminate"

    # Sin auth -> 401
    assert client.patch(adj_url, json={"debts": []}).status_code == 401
    assert client.post(term_url, json={"termination_date": "2026-01-20"}).status_code == 401

    # Cross-realm -> 404
    assert (
        client.patch(
            adj_url,
            headers={**other_headers, "Idempotency-Key": secrets.token_hex(16)},
            json={"debts": [{"description": "Extra", "amount": "1000"}]},
        ).status_code
        == 404
    )
    assert (
        client.post(
            term_url,
            headers={**other_headers, "Idempotency-Key": secrets.token_hex(16)},
            json={"termination_date": "2026-01-20"},
        ).status_code
        == 404
    )

    # Collaborator permitido en ambos endpoints -> 200
    collab_adj = client.patch(
        adj_url,
        headers={**collab_headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"debts": [{"description": "Limpieza", "amount": "50000"}]},
    )
    assert collab_adj.status_code == 200, collab_adj.text

    collab_term = client.post(
        term_url,
        headers={**collab_headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"termination_date": "2026-01-20"},
    )
    assert collab_term.status_code == 200, collab_term.text
    assert collab_term.json()["settlement"]["closed_future_rents_count"] == 1
    assert Decimal(collab_term.json()["settlement"]["final_rent_balance"]) > Decimal("0")
