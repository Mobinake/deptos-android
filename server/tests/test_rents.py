import os
import secrets
import subprocess
import sys
from datetime import UTC, date, datetime, timedelta
from decimal import Decimal
from pathlib import Path

import pytest
from sqlalchemy import create_engine, inspect
from sqlalchemy.orm import Session

from app.models.lease import LeaseTimeRange
from app.models.rent import Rent, RentLineItem, RentLineKind, RentLineSource, RentStatus
from app.services.rent_engine import (
    ContractBillingInput,
    ExpenseInput,
    LineItemInput,
    PaymentInput,
    PropertyAssignmentInput,
    TermSpec,
    compute_period_rent,
    compute_rent_status,
    generate_term_specs,
    to_decimal,
)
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
        "name": "María Gómez",
        "reference": "CTR-RENT-1",
        "lease_id": lease_id,
        "begin_date": "2026-01-01",
        "end_date": "2026-03-31",
        "is_vat": True,
        "vat_ratio": "10",
        "discount": "50000",
        "properties": [
            {
                "property_id": property_id,
                "rent": "1000000",
                "expenses": [
                    {
                        "title": "Expensas comunes",
                        "amount": "150000",
                        "begin_date": "2026-01-01",
                        "end_date": "2026-03-31",
                    }
                ],
            }
        ],
    }
    payload.update(overrides)
    response = client.post("/api/v1/tenants", headers=headers, json=payload)
    assert response.status_code == 201, response.text
    return response.json()


def test_engine_seven_steps_decimal_vat_and_rounding() -> None:
    spec = TermSpec(
        term=2026010100,
        period_start=date(2026, 1, 1),
        period_end=date(2026, 1, 31),
        due_date=date(2026, 1, 1),
    )
    contract = ContractBillingInput(
        begin_date=date(2026, 1, 1),
        end_date=date(2026, 3, 31),
        is_vat=True,
        vat_ratio=Decimal("21.00"),
        discount=Decimal("100.05"),
        assignments=(
            PropertyAssignmentInput(
                property_id=1,
                property_name="Depto A",
                rent=Decimal("1000.05"),
                entry_date=None,
                exit_date=None,
                expenses=(
                    ExpenseInput(
                        title="Agua",
                        amount=Decimal("200.05"),
                        begin_date=date(2026, 1, 1),
                        end_date=date(2026, 2, 28),
                    ),
                    ExpenseInput(
                        title="Futura",
                        amount=Decimal("999.00"),
                        begin_date=date(2026, 2, 1),
                        end_date=date(2026, 3, 31),
                    ),
                ),
            ),
        ),
    )
    manual_items = [
        LineItemInput(
            kind=RentLineKind.DEBT,
            source=RentLineSource.MANUAL,
            description="Mora",
            amount=Decimal("50.05"),
        ),
        LineItemInput(
            kind=RentLineKind.DISCOUNT,
            source=RentLineSource.MANUAL,
            description="Bonificación",
            amount=Decimal("20.05"),
        ),
    ]
    payments = [PaymentInput(amount=Decimal("500.00"))]

    computed = compute_period_rent(
        spec,
        contract,
        manual_items,
        payments,
        prev_balance=Decimal("300.00"),
        today=date(2026, 1, 10),
    )

    # 1) base: 1000.05 + expensa activa Agua 200.05 (Futura excluida)
    assert computed.pre_tax_amount == Decimal("1000.05")
    assert computed.charges_total == Decimal("200.05")
    # 2) debts: 50.05
    assert computed.debts_total == Decimal("50.05")
    # 3) discounts: 100.05 + 20.05 = 120.10
    assert computed.discount_total == Decimal("120.10")
    # 4) vats (ROUND_HALF_UP):
    #    1000.05 * 0.21 = 210.0105 -> 210.01
    #    200.05  * 0.21 = 42.0105  -> 42.01
    #    50.05   * 0.21 = 10.5105  -> 10.51
    #    -100.05 * 0.21 = -21.0105 -> -21.01
    #    -20.05  * 0.21 = -4.2105  -> -4.21
    assert [item.amount for item in computed.vats] == [
        Decimal("210.01"),
        Decimal("42.01"),
        Decimal("10.51"),
        Decimal("-21.01"),
        Decimal("-4.21"),
    ]
    assert computed.vat_total == Decimal("237.31")
    # 5) balance
    assert computed.balance == Decimal("300.00")
    # 6) payments
    assert computed.payment_total == Decimal("500.00")
    # 7) total: 1000.05 + 200.05 + 50.05 - 120.10 + 237.31 + 300.00 = 1667.36
    assert computed.grand_total == Decimal("1667.36")
    assert computed.status == RentStatus.PARTIALLY_PAID


def test_engine_rejects_float_and_computes_status_variants() -> None:
    with pytest.raises(TypeError):
        to_decimal(12.34)  # type: ignore[arg-type]

    due = date(2026, 2, 1)
    assert compute_rent_status(Decimal("0.00"), Decimal("0.00"), due, date(2026, 2, 10)) == (
        RentStatus.PAID
    )
    assert compute_rent_status(Decimal("-50.00"), Decimal("0.00"), due, date(2026, 2, 10)) == (
        RentStatus.PAID
    )
    assert compute_rent_status(Decimal("100.00"), Decimal("100.00"), due, date(2026, 1, 1)) == (
        RentStatus.PAID
    )
    assert compute_rent_status(Decimal("100.00"), Decimal("40.00"), due, date(2026, 1, 1)) == (
        RentStatus.PARTIALLY_PAID
    )
    assert compute_rent_status(Decimal("100.00"), Decimal("0.00"), due, date(2026, 1, 31)) == (
        RentStatus.NOT_DUE
    )
    assert compute_rent_status(Decimal("100.00"), Decimal("0.00"), due, date(2026, 2, 1)) == (
        RentStatus.UNPAID
    )


def test_engine_generates_term_grids_for_all_time_ranges() -> None:
    monthly = generate_term_specs(date(2026, 1, 15), date(2026, 3, 10), LeaseTimeRange.MONTHS)
    assert [s.term for s in monthly] == [2026010100, 2026020100, 2026030100]
    assert monthly[0].period_start == date(2026, 1, 15)
    assert monthly[0].period_end == date(2026, 1, 31)
    assert monthly[2].period_end == date(2026, 3, 10)

    yearly = generate_term_specs(date(2026, 1, 1), date(2027, 6, 30), LeaseTimeRange.YEARS)
    assert [s.term for s in yearly] == [2026010100, 2027010100]

    weekly = generate_term_specs(date(2026, 1, 1), date(2026, 1, 16), LeaseTimeRange.WEEKS)
    assert [s.term for s in weekly] == [2026010100, 2026010800, 2026011500]
    assert weekly[-1].period_end == date(2026, 1, 16)

    daily = generate_term_specs(date(2026, 1, 1), date(2026, 1, 3), LeaseTimeRange.DAYS)
    assert [s.term for s in daily] == [2026010100, 2026010200, 2026010300]

    hourly = generate_term_specs(date(2026, 1, 1), date(2026, 1, 1), LeaseTimeRange.HOURS)
    assert len(hourly) == 24
    assert hourly[0].term == 2026010100
    assert hourly[-1].term == 2026010123


def test_tenant_creation_generates_rents_and_balance_carryover(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, name="Piso 2")
    tenant = _create_tenant(client, headers, lease["id"], prop["id"])

    history = client.get(f"/api/v1/rents/tenant/{tenant['id']}", headers=headers)
    assert history.status_code == 200, history.text
    items = history.json()["items"]
    assert [item["term"] for item in items] == [2026010100, 2026020100, 2026030100]

    # Mes 1: base 1_000_000 + charge 150_000 - discount 50_000 = 1_100_000 + IVA 10% (110_000)
    assert items[0]["pre_tax_amount"] == "1000000.00"
    assert items[0]["charges"] == "150000.00"
    assert items[0]["discount"] == "50000.00"
    assert items[0]["vat"] == "110000.00"
    assert items[0]["balance"] == "0.00"
    assert items[0]["grand_total"] == "1210000.00"
    assert items[0]["payment"] == "0.00"
    assert items[0]["remaining"] == "1210000.00"

    # Mes 2 arrastra 1_210_000 -> total 2_420_000; Mes 3 arrastra 2_420_000 -> total 3_630_000
    assert items[1]["balance"] == "1210000.00"
    assert items[1]["grand_total"] == "2420000.00"
    assert items[2]["balance"] == "2420000.00"
    assert items[2]["grand_total"] == "3630000.00"

    # Desglose de 7 pasos del primer mes
    detail = client.get(
        f"/api/v1/rents/tenant/{tenant['id']}/2026010100",
        headers=headers,
    )
    assert detail.status_code == 200, detail.text
    body = detail.json()
    assert len(body["pre_tax_amounts"]) == 1
    assert body["pre_tax_amounts"][0]["description"] == "Piso 2"
    assert body["pre_tax_amounts"][0]["amount"] == "1000000.00"
    assert len(body["charges"]) == 1
    assert body["charges"][0]["description"] == "Expensas comunes"
    assert body["charges"][0]["amount"] == "150000.00"
    assert body["debts"] == []
    assert len(body["discounts"]) == 1
    assert body["discounts"][0]["amount"] == "50000.00"
    assert [v["amount"] for v in body["vats"]] == ["100000.00", "15000.00", "-5000.00"]
    assert body["payments"] == []
    assert body["total"]["grand_total"] == "1210000.00"


def test_property_and_expense_date_windows_filter_periods(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, name="Local A")
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        begin_date="2026-01-01",
        end_date="2026-03-31",
        is_vat=False,
        vat_ratio="0",
        discount="0",
        properties=[
            {
                "property_id": prop["id"],
                "rent": "500000",
                "entry_date": "2026-02-01",
                "exit_date": "2026-03-31",
                "expenses": [
                    {
                        "title": "Seguro",
                        "amount": "50000",
                        "begin_date": "2026-02-01",
                        "end_date": "2026-02-28",
                    }
                ],
            }
        ],
    )

    items = client.get(f"/api/v1/rents/tenant/{tenant['id']}", headers=headers).json()["items"]
    assert items[0]["pre_tax_amount"] == "0.00"
    assert items[0]["charges"] == "0.00"
    assert items[0]["status"] == "paid"
    assert items[1]["pre_tax_amount"] == "500000.00"
    assert items[1]["charges"] == "50000.00"
    assert items[2]["pre_tax_amount"] == "500000.00"
    assert items[2]["charges"] == "0.00"


def test_payments_partial_full_overpayment_and_cascade(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers)
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        is_vat=False,
        vat_ratio="0",
        discount="0",
        properties=[{"property_id": prop["id"], "rent": "1000000", "expenses": []}],
    )

    # Pago parcial en enero (400_000 de 1_000_000)
    pay1 = client.post(
        f"/api/v1/rents/tenant/{tenant['id']}/2026010100/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "date": "2026-01-05",
            "amount": "400000",
            "payment_type": "transfer",
            "reference": "TRX-1",
        },
    )
    assert pay1.status_code == 201, pay1.text
    assert pay1.headers["Idempotent-Replayed"] == "false"
    body1 = pay1.json()
    assert body1["status"] == "partially_paid"
    assert body1["total"]["payment"] == "400000.00"
    assert body1["total"]["remaining"] == "600000.00"

    # Cascada tras pago parcial: feb balance = 600_000, mar balance = 1_600_000
    items = client.get(f"/api/v1/rents/tenant/{tenant['id']}", headers=headers).json()["items"]
    assert items[1]["balance"] == "600000.00"
    assert items[1]["grand_total"] == "1600000.00"
    assert items[2]["balance"] == "1600000.00"
    assert items[2]["grand_total"] == "2600000.00"

    # Segundo pago en enero (lote de dos pagos: 300_000 + 300_000) completa enero
    pay2 = client.post(
        f"/api/v1/rents/tenant/{tenant['id']}/2026010100/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "payments": [
                {"date": "2026-01-10", "amount": "300000", "payment_type": "cash"},
                {"date": "2026-01-15", "amount": "300000", "payment_type": "card"},
            ]
        },
    )
    assert pay2.status_code == 201, pay2.text
    assert pay2.json()["status"] == "paid"
    assert len(pay2.json()["payments"]) == 3

    # Cascada tras saldar enero: feb balance = 0, mar balance = 1_000_000
    items_after = client.get(
        f"/api/v1/rents/tenant/{tenant['id']}",
        headers=headers,
    ).json()["items"]
    assert items_after[0]["status"] == "paid"
    assert items_after[1]["balance"] == "0.00"
    assert items_after[1]["grand_total"] == "1000000.00"
    assert items_after[2]["balance"] == "1000000.00"
    assert items_after[2]["grand_total"] == "2000000.00"

    # Sobrepago en febrero (2_500_000 sobre 1_000_000) deja saldo -1_500_000 y cubre marzo
    overpay = client.post(
        f"/api/v1/rents/tenant/{tenant['id']}/2026020100/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"date": "2026-02-05", "amount": "2500000", "payment_type": "transfer"},
    )
    assert overpay.status_code == 201
    items_over = client.get(
        f"/api/v1/rents/tenant/{tenant['id']}",
        headers=headers,
    ).json()["items"]
    assert items_over[1]["status"] == "paid"
    assert items_over[2]["balance"] == "-1500000.00"
    assert items_over[2]["grand_total"] == "-500000.00"
    assert items_over[2]["status"] == "paid"

    # Inquilino con pagos registrados no se puede borrar
    blocked = client.delete(f"/api/v1/tenants/{tenant['id']}", headers=headers)
    assert blocked.status_code == 409
    assert blocked.json()["error"]["code"] == "CONFLICT_TENANT_HAS_PAYMENTS"


def test_manual_debts_and_discounts_reflect_in_detail_and_vat(
    client,
    db_session: Session,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers)
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        begin_date="2026-01-01",
        end_date="2026-02-28",
        is_vat=True,
        vat_ratio="10",
        discount="0",
        properties=[{"property_id": prop["id"], "rent": "1000000", "expenses": []}],
    )
    jan_rent = db_session.query(Rent).filter_by(tenant_id=tenant["id"], term=2026010100).one()
    db_session.add(
        RentLineItem(
            rent_id=jan_rent.id,
            kind=RentLineKind.DEBT,
            source=RentLineSource.MANUAL,
            description="Reparación llave",
            amount=Decimal("200000.00"),
        )
    )
    db_session.add(
        RentLineItem(
            rent_id=jan_rent.id,
            kind=RentLineKind.DISCOUNT,
            source=RentLineSource.MANUAL,
            description="Bonificación pintura",
            amount=Decimal("100000.00"),
        )
    )
    db_session.commit()

    # Al registrar un pago en enero se recalculan los 7 pasos preservando los ítems manuales
    resp = client.post(
        f"/api/v1/rents/tenant/{tenant['id']}/2026010100/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"date": "2026-01-10", "amount": "500000", "payment_type": "cash"},
    )
    assert resp.status_code == 201, resp.text
    detail = resp.json()
    assert len(detail["debts"]) == 1
    assert detail["debts"][0]["amount"] == "200000.00"
    assert len(detail["discounts"]) == 1
    assert detail["discounts"][0]["amount"] == "100000.00"
    # Base 1_000_000 + Debt 200_000 - Discount 100_000 = 1_100_000; VAT = 100_000 + 20_000 - 10_000
    assert detail["total"]["vat"] == "110000.00"
    assert detail["total"]["grand_total"] == "1210000.00"
    assert detail["total"]["remaining"] == "710000.00"


def test_payment_idempotency_required_replay_and_conflict(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers)
    tenant = _create_tenant(client, headers, lease["id"], prop["id"])
    url = f"/api/v1/rents/tenant/{tenant['id']}/2026010100/payments"
    payload = {"date": "2026-01-05", "amount": "500000", "payment_type": "transfer"}

    missing = client.post(url, headers=headers, json=payload)
    assert missing.status_code == 400
    assert missing.json()["error"]["code"] == "IDEMPOTENCY_KEY_REQUIRED"

    blank = client.post(url, headers={**headers, "Idempotency-Key": "   "}, json=payload)
    assert blank.status_code == 400
    assert blank.json()["error"]["code"] == "IDEMPOTENCY_KEY_REQUIRED"

    key = secrets.token_hex(16)
    first = client.post(url, headers={**headers, "Idempotency-Key": key}, json=payload)
    assert first.status_code == 201, first.text
    assert first.headers["Idempotent-Replayed"] == "false"

    # Mismo key + mismo payload -> replay sin duplicar pago
    replay = client.post(
        url,
        headers={**headers, "Idempotency-Key": key},
        json={
            "payments": [
                {"date": "2026-01-05", "amount": "500000.00", "payment_type": "transfer"}
            ]
        },
    )
    assert replay.status_code == 201, replay.text
    assert replay.headers["Idempotent-Replayed"] == "true"
    assert replay.json() == first.json()
    assert len(
        client.get(f"/api/v1/rents/tenant/{tenant['id']}/2026010100", headers=headers).json()[
            "payments"
        ]
    ) == 1

    # Mismo key + distinto payload -> 409 IDEMPOTENCY_KEY_CONFLICT
    conflict = client.post(
        url,
        headers={**headers, "Idempotency-Key": key},
        json={"date": "2026-01-05", "amount": "600000", "payment_type": "transfer"},
    )
    assert conflict.status_code == 409, conflict.text
    assert conflict.json()["error"]["code"] == "IDEMPOTENCY_KEY_CONFLICT"


def test_monthly_rents_endpoint_filters_and_aggregates_totals(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers)
    prop1 = _create_property(client, headers, name="P1")
    prop2 = _create_property(client, headers, name="P2")
    t1 = _create_tenant(
        client,
        headers,
        lease["id"],
        prop1["id"],
        name="Pagador",
        begin_date="2026-01-01",
        end_date="2026-02-28",
        is_vat=False,
        vat_ratio="0",
        discount="0",
        properties=[{"property_id": prop1["id"], "rent": "1000000", "expenses": []}],
    )
    t2 = _create_tenant(
        client,
        headers,
        lease["id"],
        prop2["id"],
        name="Parcial",
        begin_date="2026-01-01",
        end_date="2026-02-28",
        is_vat=False,
        vat_ratio="0",
        discount="0",
        properties=[{"property_id": prop2["id"], "rent": "500000", "expenses": []}],
    )
    client.post(
        f"/api/v1/rents/tenant/{t1['id']}/2026010100/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"date": "2026-01-05", "amount": "1000000", "payment_type": "cash"},
    )
    client.post(
        f"/api/v1/rents/tenant/{t2['id']}/2026010100/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"date": "2026-01-06", "amount": "200000", "payment_type": "cash"},
    )

    jan = client.get("/api/v1/rents/2026/1", headers=headers)
    assert jan.status_code == 200, jan.text
    jan_body = jan.json()
    assert jan_body["year"] == 2026
    assert jan_body["month"] == 1
    assert jan_body["totals"]["count"] == 2
    assert jan_body["totals"]["paid_count"] == 1
    assert jan_body["totals"]["partially_paid_count"] == 1
    assert jan_body["totals"]["grand_total"] == "1500000.00"
    assert jan_body["totals"]["payment"] == "1200000.00"
    assert jan_body["totals"]["remaining"] == "300000.00"

    paid_only = client.get("/api/v1/rents/2026/1?status=paid", headers=headers).json()
    assert paid_only["totals"]["count"] == 1
    assert [item["tenant_id"] for item in paid_only["items"]] == [t1["id"]]

    assert client.get("/api/v1/rents/2026/13", headers=headers).status_code == 422


def test_patch_and_renew_tenant_updates_rents_and_preserves_tax_and_discount(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _create_lease(client, headers, number_of_terms=2, time_range="months")
    prop = _create_property(client, headers)
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        begin_date="2026-01-01",
        end_date="2026-02-28",
        is_vat=True,
        vat_ratio="10",
        discount="50000",
        properties=[{"property_id": prop["id"], "rent": "1000000", "expenses": []}],
    )

    # Editar renta a 1_200_000 y extender a marzo
    patched = client.patch(
        f"/api/v1/tenants/{tenant['id']}",
        headers=headers,
        json={
            "end_date": "2026-03-31",
            "properties": [{"property_id": prop["id"], "rent": "1200000", "expenses": []}],
        },
    )
    assert patched.status_code == 200, patched.text
    items = client.get(f"/api/v1/rents/tenant/{tenant['id']}", headers=headers).json()["items"]
    assert [item["term"] for item in items] == [2026010100, 2026020100, 2026030100]
    # (1_200_000 - 50_000) * 1.10 = 1_265_000
    assert items[0]["grand_total"] == "1265000.00"

    # Pagar enero
    client.post(
        f"/api/v1/rents/tenant/{tenant['id']}/2026010100/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"date": "2026-01-05", "amount": "1265000", "payment_type": "cash"},
    )

    # No se puede recortar begin_date dejando fuera enero que ya tiene pagos
    blocked_shrink = client.patch(
        f"/api/v1/tenants/{tenant['id']}",
        headers=headers,
        json={"begin_date": "2026-02-01"},
    )
    assert blocked_shrink.status_code == 409
    assert blocked_shrink.json()["error"]["code"] == "CONFLICT_RENT_HAS_PAYMENTS"

    # Renovar contrato extiende 2 meses más (abril y mayo) preservando IVA y descuento
    renewed = client.post(f"/api/v1/tenants/{tenant['id']}/renew", headers=headers)
    assert renewed.status_code == 200, renewed.text
    after_renew = client.get(
        f"/api/v1/rents/tenant/{tenant['id']}",
        headers=headers,
    ).json()["items"]
    assert [item["term"] for item in after_renew] == [
        2026010100,
        2026020100,
        2026030100,
        2026040100,
        2026050100,
    ]
    assert after_renew[3]["discount"] == "50000.00"
    assert after_renew[3]["vat"] == "115000.00"
    assert after_renew[3]["balance"] == "2530000.00"


def test_rents_rbac_isolation_and_sync_pull(client, db_session: Session) -> None:
    owner = signup_owner(client)
    owner_headers = bearer(owner["access_token"])
    collab = add_collaborator(client, owner_headers)
    collab_headers = bearer(collab["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])

    lease = _create_lease(client, owner_headers)
    prop = _create_property(client, owner_headers)
    tenant = _create_tenant(client, owner_headers, lease["id"], prop["id"])

    # Unauthenticated -> 401
    assert client.get("/api/v1/rents/2026/1").status_code == 401
    assert client.get(f"/api/v1/rents/tenant/{tenant['id']}").status_code == 401
    assert client.get(f"/api/v1/rents/tenant/{tenant['id']}/2026010100").status_code == 401
    assert (
        client.post(f"/api/v1/rents/tenant/{tenant['id']}/2026010100/payments", json={}).status_code
        == 401
    )

    # Collaborator allowed
    assert client.get("/api/v1/rents/2026/1", headers=collab_headers).status_code == 200
    assert (
        client.get(f"/api/v1/rents/tenant/{tenant['id']}", headers=collab_headers).status_code
        == 200
    )
    assert (
        client.get(
            f"/api/v1/rents/tenant/{tenant['id']}/2026010100",
            headers=collab_headers,
        ).status_code
        == 200
    )
    collab_pay = client.post(
        f"/api/v1/rents/tenant/{tenant['id']}/2026010100/payments",
        headers={**collab_headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"date": "2026-01-05", "amount": "100000", "payment_type": "cash"},
    )
    assert collab_pay.status_code == 201

    # Cross-realm -> 404 / vacío
    assert client.get("/api/v1/rents/2026/1", headers=other_headers).json()["items"] == []
    assert (
        client.get(f"/api/v1/rents/tenant/{tenant['id']}", headers=other_headers).status_code
        == 404
    )
    assert (
        client.get(
            f"/api/v1/rents/tenant/{tenant['id']}/2026010100",
            headers=other_headers,
        ).status_code
        == 404
    )
    assert (
        client.post(
            f"/api/v1/rents/tenant/{tenant['id']}/2026010100/payments",
            headers={**other_headers, "Idempotency-Key": secrets.token_hex(16)},
            json={"date": "2026-01-05", "amount": "100000", "payment_type": "cash"},
        ).status_code
        == 404
    )

    # Sync pull incluye rents y delta tras cascada
    pull = client.post("/api/v1/sync/pull", headers=collab_headers, json={})
    assert pull.status_code == 200, pull.text
    pulled_rents = pull.json()["rents"]
    assert [r["term"] for r in pulled_rents] == [2026010100, 2026020100, 2026030100]
    assert pulled_rents[0]["payment"] == "100000.00"

    future_since = (datetime.now(UTC) + timedelta(minutes=5)).isoformat().replace("+00:00", "Z")
    empty_pull = client.post(
        "/api/v1/sync/pull",
        headers=collab_headers,
        json={"since": future_since},
    ).json()
    assert empty_pull["rents"] == []

    # Al borrar un inquilino sin pagos, sync/pull reporta sus rent_ids en removed_rent_ids
    clean_prop = _create_property(client, owner_headers, name="Borrable Renta")
    clean_tenant = _create_tenant(
        client,
        owner_headers,
        lease["id"],
        clean_prop["id"],
        begin_date="2026-01-01",
        end_date="2026-01-31",
    )
    clean_rent_ids = [
        r["id"]
        for r in client.get(
            f"/api/v1/rents/tenant/{clean_tenant['id']}",
            headers=owner_headers,
        ).json()["items"]
    ]
    assert len(clean_rent_ids) == 1
    assert (
        client.delete(
            f"/api/v1/tenants/{clean_tenant['id']}",
            headers=owner_headers,
        ).status_code
        == 204
    )
    after_delete = client.post("/api/v1/sync/pull", headers=owner_headers, json={}).json()
    assert set(clean_rent_ids) <= set(after_delete["removed_rent_ids"])


def test_alembic_upgrade_head_on_clean_sqlite_db(tmp_path: Path) -> None:
    db_path = tmp_path / "alembic_rents_check.db"
    server_dir = Path(__file__).resolve().parents[1]
    env = os.environ.copy()
    env["DATABASE_URL"] = f"sqlite:///{db_path}"

    alembic_bin = Path(sys.executable).with_name("alembic")
    cmd = [str(alembic_bin), "upgrade", "head"] if alembic_bin.exists() else [
        sys.executable,
        "-m",
        "alembic",
        "upgrade",
        "head",
    ]
    result = subprocess.run(cmd, cwd=server_dir, env=env, capture_output=True, text=True)
    assert result.returncode == 0, result.stderr + result.stdout

    engine = create_engine(f"sqlite:///{db_path}")
    inspector = inspect(engine)
    tables = set(inspector.get_table_names())
    assert {"rents", "rent_line_items", "rent_payments", "idempotency_keys"} <= tables
    rent_columns = {col["name"] for col in inspector.get_columns("rents")}
    assert {
        "term",
        "period_start",
        "period_end",
        "due_date",
        "pre_tax_amount",
        "charges",
        "debts",
        "discount",
        "vat",
        "balance",
        "grand_total",
        "payment",
        "status",
    } <= rent_columns
    idem_columns = {col["name"] for col in inspector.get_columns("idempotency_keys")}
    assert "request_hash" in idem_columns
    engine.dispose()

    down_cmd = [*cmd[:-2], "downgrade", "0005_sync_tombstones"]
    down_res = subprocess.run(down_cmd, cwd=server_dir, env=env, capture_output=True, text=True)
    assert down_res.returncode == 0, down_res.stderr + down_res.stdout
    reup_res = subprocess.run(cmd, cwd=server_dir, env=env, capture_output=True, text=True)
    assert reup_res.returncode == 0, reup_res.stderr + reup_res.stdout
