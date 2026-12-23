import calendar
import csv
import io
import uuid
from datetime import UTC, date, datetime
from zoneinfo import ZoneInfo

import pytest
from sqlalchemy.orm import Session

from app.models.tenant import Tenant
from app.services.accounting import sanitize_cell
from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner


def _current_month_range() -> tuple[date, int, int, date, date]:
    today = datetime.now(UTC).date()
    last_day = calendar.monthrange(today.year, today.month)[1]
    return (
        today,
        today.year,
        today.month,
        date(today.year, today.month, 1),
        date(today.year, today.month, last_day),
    )


def _term(year: int, month: int) -> int:
    return year * 1_000_000 + month * 10_000 + 100


def _payments_headers(headers: dict[str, str]) -> dict[str, str]:
    return {**headers, "Idempotency-Key": uuid.uuid4().hex}


def _pay(
    client,
    headers: dict[str, str],
    tenant_id: int,
    term: int,
    *,
    date_str: str,
    amount: str,
    reference: str | None = None,
) -> None:
    response = client.post(
        f"/api/v1/rents/tenant/{tenant_id}/{term}/payments",
        headers=_payments_headers(headers),
        json={
            "payments": [
                {
                    "date": date_str,
                    "amount": amount,
                    "payment_type": "transfer",
                    "reference": reference,
                }
            ]
        },
    )
    assert response.status_code == 201, response.text


def _adjust_debt(
    client,
    headers: dict[str, str],
    tenant_id: int,
    term: int,
    *,
    amount: str,
) -> None:
    response = client.patch(
        f"/api/v1/rents/tenant/{tenant_id}/{term}/adjustments",
        headers=_payments_headers(headers),
        json={"debts": [{"description": "Gasto extra", "amount": amount}]},
    )
    assert response.status_code == 200, response.text


def _add_deposit(
    client,
    headers: dict[str, str],
    tenant_id: int,
    *,
    kind: str,
    amount: str,
    date_str: str,
) -> None:
    response = client.post(
        f"/api/v1/tenants/{tenant_id}/deposits",
        headers=headers,
        json={
            "kind": kind,
            "amount": amount,
            "date": date_str,
            "payment_type": "transfer",
        },
    )
    assert response.status_code == 201, response.text


def _create_lease(client, headers: dict[str, str]) -> dict:
    response = client.post(
        "/api/v1/leases",
        headers=headers,
        json={"name": "Alquiler mensual", "number_of_terms": 12, "time_range": "months"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def _create_property(client, headers: dict[str, str], name: str) -> dict:
    response = client.post(
        "/api/v1/properties",
        headers=headers,
        json={"name": name, "type": "apartment", "price": "1000000.00"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def _create_tenant(
    client,
    headers: dict[str, str],
    lease_id: int,
    property_id: int,
    *,
    name: str,
    reference: str | None = None,
    begin_date: str,
    end_date: str,
    rent: str = "1000000",
) -> dict:
    response = client.post(
        "/api/v1/tenants",
        headers=headers,
        json={
            "name": name,
            "reference": reference,
            "lease_id": lease_id,
            "begin_date": begin_date,
            "end_date": end_date,
            "properties": [{"property_id": property_id, "rent": rent}],
        },
    )
    assert response.status_code == 201, response.text
    return response.json()


def _get(client, headers: dict[str, str], url: str, **params):
    response = client.get(url, headers=headers, params=params)
    assert response.status_code == 200, response.text
    return response.json()


def _csv(client, headers: dict[str, str], report: str, year: int):
    response = client.get(f"/api/v1/csv/{report}/{year}", headers=headers)
    assert response.status_code == 200, response.text
    text = response.content.decode("utf-8")
    rows = list(csv.reader(io.StringIO(text, newline="")))
    return response, text, rows


def _seed_accounting_scenario(client, headers: dict[str, str], year: int) -> dict:
    lease = _create_lease(client, headers)
    prop_a = _create_property(client, headers, "Depto A")
    prop_b = _create_property(client, headers, "Depto B")
    prop_c = _create_property(client, headers, "Depto C")
    ana = _create_tenant(
        client,
        headers,
        lease["id"],
        prop_a["id"],
        name="Ana",
        reference="C-1",
        begin_date=f"{year}-01-01",
        end_date=f"{year}-10-31",
        rent="750000",
    )
    beto = _create_tenant(
        client,
        headers,
        lease["id"],
        prop_b["id"],
        name="Beto",
        reference="C-2",
        begin_date=f"{year}-11-01",
        end_date=f"{year}-12-31",
        rent="500000",
    )
    dora = _create_tenant(
        client,
        headers,
        lease["id"],
        prop_c["id"],
        name="Dora",
        reference="C-3",
        begin_date=f"{year}-12-01",
        end_date=f"{year + 1}-01-31",
        rent="200000",
    )
    for month in range(1, 10):
        _pay(
            client,
            headers,
            ana["id"],
            _term(year, month),
            date_str=f"{year}-{month:02d}-05",
            amount="750000",
            reference=f"PAGO-{month}",
        )
    _adjust_debt(client, headers, ana["id"], _term(year, 10), amount="150000")
    _add_deposit(
        client,
        headers,
        ana["id"],
        kind="entry",
        amount="750000",
        date_str=f"{year}-03-10",
    )
    _add_deposit(
        client,
        headers,
        ana["id"],
        kind="refund",
        amount="250000",
        date_str=f"{year}-04-10",
    )
    _pay(
        client,
        headers,
        beto["id"],
        _term(year, 11),
        date_str=f"{year}-11-05",
        amount="500000",
        reference="PAGO-B11",
    )
    _add_deposit(
        client,
        headers,
        beto["id"],
        kind="entry",
        amount="300000",
        date_str=f"{year}-11-10",
    )
    _add_deposit(
        client,
        headers,
        beto["id"],
        kind="refund",
        amount="100000",
        date_str=f"{year}-12-10",
    )
    _pay(
        client,
        headers,
        dora["id"],
        _term(year, 12),
        date_str=f"{year}-12-05",
        amount="200000",
        reference="PAGO-D12",
    )
    return {
        "ana": ana,
        "beto": beto,
        "dora": dora,
        "prop_a": prop_a,
        "prop_b": prop_b,
        "prop_c": prop_c,
    }


def test_dashboard_summary_aggregates_and_defaults(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    today, year, month, month_start, month_end = _current_month_range()

    lease = _create_lease(client, headers)
    prop_a = _create_property(client, headers, "Depto A")
    prop_b = _create_property(client, headers, "Depto B")
    _create_property(client, headers, "Depto C")
    ana = _create_tenant(
        client,
        headers,
        lease["id"],
        prop_a["id"],
        name="Ana",
        reference="C-1",
        begin_date=month_start.isoformat(),
        end_date=month_end.isoformat(),
        rent="1000000",
    )
    bob = _create_tenant(
        client,
        headers,
        lease["id"],
        prop_b["id"],
        name="Bob",
        reference="C-2",
        begin_date=month_start.isoformat(),
        end_date=month_end.isoformat(),
        rent="500000",
    )
    term = _term(year, month)
    _pay(
        client,
        headers,
        ana["id"],
        term,
        date_str=today.isoformat(),
        amount="400000",
        reference="PAGO-ANA",
    )
    _pay(
        client,
        headers,
        bob["id"],
        term,
        date_str=today.isoformat(),
        amount="500000",
        reference="PAGO-BOB",
    )

    summary = _get(client, headers, "/api/v1/dashboard/summary")
    assert summary["period"] == {"year": year, "month": month}
    assert summary["properties"] == {
        "total": 3,
        "occupied": 2,
        "vacant": 1,
        "occupancy_rate": "66.67",
    }
    assert summary["month"] == {
        "expected": "1500000.00",
        "collected": "900000.00",
        "pending": "600000.00",
    }
    assert summary["top_debtors"] == [
        {
            "tenant_id": ana["id"],
            "tenant_name": "Ana",
            "total_debt": "600000.00",
            "months_owed": 1,
            "property_names": ["Depto A"],
        }
    ]
    near = _get(client, headers, "/api/v1/dashboard/contracts-near-renewal")
    assert summary["near_renewal"] == near

    explicit = _get(
        client,
        headers,
        "/api/v1/dashboard/summary",
        year=year,
        month=month,
        days=365,
    )
    assert explicit["period"] == {"year": year, "month": month}
    assert explicit["month"] == summary["month"]
    near_wide = _get(
        client,
        headers,
        "/api/v1/dashboard/contracts-near-renewal",
        days=365,
    )
    assert explicit["near_renewal"] == near_wide
    assert {item["tenant_id"] for item in explicit["near_renewal"]} == {
        ana["id"],
        bob["id"],
    }


def test_dashboard_summary_top_debtors_uses_last_period_balance(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    year = datetime.now(UTC).year
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, "Depto Deuda")
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        name="Moroso Tres Meses",
        reference="C-DEUDAS",
        begin_date=f"{year}-01-01",
        end_date=f"{year}-03-31",
        rent="100000",
    )

    rents = _get(client, headers, f"/api/v1/rents/tenant/{tenant['id']}")["items"]
    assert [item["grand_total"] for item in rents] == ["100000.00", "200000.00", "300000.00"]
    last_remaining = rents[-1]["remaining"]

    summary = _get(client, headers, "/api/v1/dashboard/summary")
    assert summary["top_debtors"] == [
        {
            "tenant_id": tenant["id"],
            "tenant_name": "Moroso Tres Meses",
            "total_debt": "300000.00",
            "months_owed": 3,
            "property_names": ["Depto Deuda"],
        }
    ]
    assert summary["top_debtors"][0]["total_debt"] == last_remaining


def test_dashboard_summary_empty_realm(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    _, year, month, _, _ = _current_month_range()

    summary = _get(
        client,
        headers,
        "/api/v1/dashboard/summary",
        year=year,
        month=month,
    )
    assert summary["period"] == {"year": year, "month": month}
    assert summary["properties"] == {
        "total": 0,
        "occupied": 0,
        "vacant": 0,
        "occupancy_rate": "0.00",
    }
    assert summary["month"] == {
        "expected": "0.00",
        "collected": "0.00",
        "pending": "0.00",
    }
    assert summary["near_renewal"] == []
    assert summary["top_debtors"] == []


def test_dashboard_summary_pending_clamped_on_overpayment(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    today, year, month, month_start, month_end = _current_month_range()
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, "Depto Sobrepago")
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        name="Pago Adelantado",
        reference="C-SOBRE",
        begin_date=month_start.isoformat(),
        end_date=month_end.isoformat(),
        rent="100000",
    )
    _pay(
        client,
        headers,
        tenant["id"],
        _term(year, month),
        date_str=today.isoformat(),
        amount="150000",
        reference="PAGO-EXCESO",
    )

    summary = _get(
        client,
        headers,
        "/api/v1/dashboard/summary",
        year=year,
        month=month,
    )
    assert summary["month"] == {
        "expected": "100000.00",
        "collected": "150000.00",
        "pending": "0.00",
    }
    assert summary["top_debtors"] == []


def test_accounting_termination_date_outgoing_and_settlements(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    year = datetime.now(UTC).year
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers, "Depto Terminado")
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        name="Terminado",
        reference="C-TERM",
        begin_date=f"{year}-01-01",
        end_date=f"{year}-04-30",
        rent="100000",
    )
    _add_deposit(
        client,
        headers,
        tenant["id"],
        kind="entry",
        amount="250000",
        date_str=f"{year}-01-05",
    )
    terminated = client.post(
        f"/api/v1/tenants/{tenant['id']}/terminate",
        headers={**headers, "Idempotency-Key": uuid.uuid4().hex},
        json={
            "termination_date": f"{year}-03-15",
            "refund_deposit_amount": "100000",
            "refund_payment_type": "transfer",
        },
    )
    assert terminated.status_code == 200, terminated.text

    body = _get(client, headers, f"/api/v1/accounting/{year}")
    assert body["incoming_tenants"] == [
        {
            "tenant_id": tenant["id"],
            "name": "Terminado",
            "reference": "C-TERM",
            "property_names": ["Depto Terminado"],
            "begin_date": f"{year}-01-01",
            "end_date": f"{year}-04-30",
            "termination_date": f"{year}-03-15",
            "security_deposit": "250000.00",
        }
    ]
    assert body["outgoing_tenants"] == [
        {
            "tenant_id": tenant["id"],
            "name": "Terminado",
            "reference": "C-TERM",
            "property_names": ["Depto Terminado"],
            "begin_date": f"{year}-01-01",
            "end_date": f"{year}-04-30",
            "termination_date": f"{year}-03-15",
            "security_deposit": "250000.00",
            "security_deposit_refund": "100000.00",
            "balance": "300000.00",
            "final_balance": "150000.00",
        }
    ]
    assert body["settlements"][0]["end_date"] == f"{year}-03-15"
    assert body["settlements"][0]["months"][0] == []
    assert body["settlements"][0]["months"][-1] == []

    next_year = _get(client, headers, f"/api/v1/accounting/{year + 1}")
    assert next_year["incoming_tenants"] == []
    assert next_year["outgoing_tenants"] == []
    assert next_year["settlements"] == []


def test_dashboard_summary_top_debtors_cap_order_and_active_only(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    # why: _top_debtors compares Rent.due_date against realm_today(realm), not UTC — #89
    realm = _get(client, headers, "/api/v1/realm")
    today = datetime.now(ZoneInfo(realm["timezone"])).date()
    year, month = today.year, today.month
    lease = _create_lease(client, headers)
    rents = ["100", "500", "500", "300", "700", "200", "999"]
    tenants = []
    for index, rent in enumerate(rents, start=1):
        prop = _create_property(client, headers, f"Depto Moroso {index}")
        tenant = _create_tenant(
            client,
            headers,
            lease["id"],
            prop["id"],
            name=f"Moroso {index}",
            begin_date=today.isoformat(),
            end_date=today.isoformat(),
            rent=rent,
        )
        tenants.append(tenant)
    patched = client.patch(
        f"/api/v1/tenants/{tenants[6]['id']}",
        headers=headers,
        json={"termination_date": today.isoformat()},
    )
    assert patched.status_code == 200, patched.text

    summary = _get(client, headers, "/api/v1/dashboard/summary", year=year, month=month)
    debtors = summary["top_debtors"]
    assert [item["tenant_id"] for item in debtors] == [
        tenants[4]["id"],
        tenants[1]["id"],
        tenants[2]["id"],
        tenants[3]["id"],
        tenants[5]["id"],
    ]
    assert [item["total_debt"] for item in debtors] == [
        "700.00",
        "500.00",
        "500.00",
        "300.00",
        "200.00",
    ]
    assert all(item["months_owed"] == 1 for item in debtors)
    assert all(item["property_names"] for item in debtors)
    assert tenants[0]["id"] not in {item["tenant_id"] for item in debtors}
    assert tenants[6]["id"] not in {item["tenant_id"] for item in debtors}


def test_dashboard_activity_returns_twelve_months(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    year = datetime.now(UTC).year
    scenario = _seed_accounting_scenario(client, headers, year)

    body = _get(client, headers, f"/api/v1/dashboard/activity/{year}")
    assert body["year"] == year
    assert [tenant["tenant_name"] for tenant in body["tenants"]] == ["Ana", "Beto", "Dora"]
    by_name = {tenant["tenant_name"]: tenant for tenant in body["tenants"]}
    assert [month["month"] for month in by_name["Ana"]["months"]] == list(range(1, 13))
    for month in range(1, 10):
        assert by_name["Ana"]["months"][month - 1] == {
            "month": month,
            "total": "750000.00",
            "paid": "750000.00",
            "balance": "0.00",
        }
    assert by_name["Ana"]["months"][9] == {
        "month": 10,
        "total": "900000.00",
        "paid": "0.00",
        "balance": "900000.00",
    }
    assert by_name["Ana"]["months"][10] == {
        "month": 11,
        "total": "0.00",
        "paid": "0.00",
        "balance": "0.00",
    }
    assert by_name["Beto"]["months"][10] == {
        "month": 11,
        "total": "500000.00",
        "paid": "500000.00",
        "balance": "0.00",
    }
    assert by_name["Beto"]["months"][11] == {
        "month": 12,
        "total": "500000.00",
        "paid": "0.00",
        "balance": "500000.00",
    }
    assert by_name["Dora"]["months"][11] == {
        "month": 12,
        "total": "200000.00",
        "paid": "200000.00",
        "balance": "0.00",
    }
    assert by_name["Dora"]["months"][0] == {
        "month": 1,
        "total": "0.00",
        "paid": "0.00",
        "balance": "0.00",
    }
    assert by_name["Ana"]["tenant_id"] == scenario["ana"]["id"]
    assert by_name["Ana"]["reference"] == "C-1"


def test_accounting_year_months_incoming_outgoing_settlements(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    year = datetime.now(UTC).year
    scenario = _seed_accounting_scenario(client, headers, year)

    body = _get(client, headers, f"/api/v1/accounting/{year}")
    assert body["year"] == year
    months = {item["month"]: item for item in body["months"]}
    assert list(months) == list(range(1, 13))
    assert months[1] == {
        "month": 1,
        "income": "750000.00",
        "expenses": "0.00",
        "deposits": "0.00",
        "balance": "750000.00",
    }
    assert months[3]["deposits"] == "750000.00"
    assert months[4]["deposits"] == "-250000.00"
    assert months[4]["balance"] == "750000.00"
    assert months[10] == {
        "month": 10,
        "income": "0.00",
        "expenses": "150000.00",
        "deposits": "0.00",
        "balance": "-150000.00",
    }
    assert months[11] == {
        "month": 11,
        "income": "500000.00",
        "expenses": "0.00",
        "deposits": "300000.00",
        "balance": "500000.00",
    }
    assert months[12] == {
        "month": 12,
        "income": "200000.00",
        "expenses": "0.00",
        "deposits": "-100000.00",
        "balance": "200000.00",
    }

    incoming = {item["name"]: item for item in body["incoming_tenants"]}
    assert list(incoming) == ["Ana", "Beto", "Dora"]
    assert incoming["Ana"] == {
        "tenant_id": scenario["ana"]["id"],
        "name": "Ana",
        "reference": "C-1",
        "property_names": ["Depto A"],
        "begin_date": f"{year}-01-01",
        "end_date": f"{year}-10-31",
        "termination_date": None,
        "security_deposit": "750000.00",
    }
    assert incoming["Beto"]["security_deposit"] == "300000.00"
    assert incoming["Dora"]["security_deposit"] == "0.00"
    assert incoming["Dora"]["end_date"] == f"{year + 1}-01-31"

    outgoing = {item["name"]: item for item in body["outgoing_tenants"]}
    assert list(outgoing) == ["Ana", "Beto"]
    assert outgoing["Ana"] == {
        "tenant_id": scenario["ana"]["id"],
        "name": "Ana",
        "reference": "C-1",
        "property_names": ["Depto A"],
        "begin_date": f"{year}-01-01",
        "end_date": f"{year}-10-31",
        "termination_date": None,
        "security_deposit": "750000.00",
        "security_deposit_refund": "250000.00",
        "balance": "900000.00",
        "final_balance": "400000.00",
    }
    assert outgoing["Beto"]["balance"] == "500000.00"
    assert outgoing["Beto"]["security_deposit_refund"] == "100000.00"
    assert outgoing["Beto"]["final_balance"] == "300000.00"

    settlements = {item["tenant_name"]: item for item in body["settlements"]}
    assert list(settlements) == ["Ana", "Beto", "Dora"]
    ana_settlement = settlements["Ana"]
    assert ana_settlement["tenant_id"] == scenario["ana"]["id"]
    assert ana_settlement["begin_date"] == f"{year}-01-01"
    assert ana_settlement["end_date"] == f"{year}-10-31"
    assert len(ana_settlement["months"]) == 12
    assert ana_settlement["months"][0] == [
        {
            "date": f"{year}-01-05",
            "type": "transfer",
            "amount": "750000.00",
            "reference": "PAGO-1",
        }
    ]
    assert ana_settlement["months"][9] == []
    assert ana_settlement["months"][11] == []
    assert settlements["Beto"]["months"][10][0]["reference"] == "PAGO-B11"
    assert settlements["Dora"]["months"][11][0]["reference"] == "PAGO-D12"


def test_csv_reports_headers_content_and_rows(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    year = datetime.now(UTC).year
    scenario = _seed_accounting_scenario(client, headers, year)

    expected_headers = {
        "tenants-incoming": (
            "tenant_id,name,reference,properties,begin_date,end_date,"
            "termination_date,security_deposit"
        ),
        "tenants-outgoing": (
            "tenant_id,name,reference,properties,begin_date,end_date,termination_date,"
            "security_deposit,security_deposit_refund,balance,final_balance"
        ),
        "settlements": "tenant_id,tenant_name,month,date,type,amount,reference",
        "accounting": "month,income,expenses,deposits,balance",
    }
    texts: dict[str, str] = {}
    tables: dict[str, list[list[str]]] = {}
    for report, header in expected_headers.items():
        response, text, rows = _csv(client, headers, report, year)
        assert response.headers["content-type"] == "text/csv; charset=utf-8"
        assert (
            response.headers["content-disposition"]
            == f'attachment; filename="{report}-{year}.csv"'
        )
        assert not response.content.startswith(b"\xef\xbb\xbf")
        assert text.count("\r\n") == text.count("\n")
        assert text.endswith("\r\n")
        assert rows[0] == header.split(",")
        texts[report] = text
        tables[report] = rows

    incoming_rows = {row[1]: row for row in tables["tenants-incoming"][1:]}
    assert list(incoming_rows) == ["Ana", "Beto", "Dora"]
    assert incoming_rows["Ana"] == [
        str(scenario["ana"]["id"]),
        "Ana",
        "C-1",
        "Depto A",
        f"{year}-01-01",
        f"{year}-10-31",
        "",
        "750000.00",
    ]
    assert incoming_rows["Dora"][3] == "Depto C"

    outgoing_rows = {row[1]: row for row in tables["tenants-outgoing"][1:]}
    assert list(outgoing_rows) == ["Ana", "Beto"]
    assert outgoing_rows["Ana"][-4:] == [
        "750000.00",
        "250000.00",
        "900000.00",
        "400000.00",
    ]

    settlement_rows = tables["settlements"][1:]
    assert len(settlement_rows) == 11
    assert settlement_rows[0] == [
        str(scenario["ana"]["id"]),
        "Ana",
        "1",
        f"{year}-01-05",
        "transfer",
        "750000.00",
        "PAGO-1",
    ]
    assert [row[2] for row in settlement_rows if row[1] == "Ana"] == [
        str(month) for month in range(1, 10)
    ]
    assert settlement_rows[-1][1:] == [
        "Dora",
        "12",
        f"{year}-12-05",
        "transfer",
        "200000.00",
        "PAGO-D12",
    ]

    accounting_rows = tables["accounting"][1:]
    assert len(accounting_rows) == 12
    assert accounting_rows[0] == ["1", "750000.00", "0.00", "0.00", "750000.00"]
    assert accounting_rows[3] == ["4", "750000.00", "0.00", "'-250000.00", "750000.00"]
    assert accounting_rows[9] == ["10", "0.00", "150000.00", "0.00", "'-150000.00"]
    assert "Ana" in texts["tenants-incoming"]
    assert "PAGO-B11" in texts["settlements"]


@pytest.mark.parametrize(
    ("raw", "expected"),
    [
        ("=1+1", "'=1+1"),
        ("+SUM(A1)", "'+SUM(A1)"),
        ("-100", "'-100"),
        ("@cmd", "'@cmd"),
        ("\ttexto", "'\ttexto"),
        ("\rtexto", "'\rtexto"),
        ("   =oculto", "'   =oculto"),
        ("Depto A", "Depto A"),
        ("", ""),
        (None, ""),
    ],
)
def test_sanitize_cell_prefixes(raw, expected) -> None:
    assert sanitize_cell(raw) == expected


def test_csv_sanitizes_formula_injection_cells(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    year = datetime.now(UTC).year
    lease = _create_lease(client, headers)
    prop_formula = _create_property(client, headers, "=Depto")
    prop_plain = _create_property(client, headers, "Depto Normal")
    prop_tab = _create_property(client, headers, "Depto Tab")
    prop_cr = _create_property(client, headers, "Depto CR")
    tenant_formula = _create_tenant(
        client,
        headers,
        lease["id"],
        prop_formula["id"],
        name="=Ana",
        reference="@REF-1",
        begin_date=f"{year}-01-01",
        end_date=f"{year}-12-31",
        rent="100000",
    )
    tenant_plus = _create_tenant(
        client,
        headers,
        lease["id"],
        prop_plain["id"],
        name="+Beto",
        reference="-REF-2",
        begin_date=f"{year}-01-01",
        end_date=f"{year}-12-31",
        rent="100000",
    )
    _pay(
        client,
        headers,
        tenant_formula["id"],
        _term(year, 1),
        date_str=f"{year}-01-05",
        amount="100000",
        reference="=SUM(A1)",
    )
    tenant_tab = _create_tenant(
        client,
        headers,
        lease["id"],
        prop_tab["id"],
        name="Carla",
        reference="REF-3",
        begin_date=f"{year}-01-01",
        end_date=f"{year}-12-31",
        rent="100000",
    )
    tenant_cr = _create_tenant(
        client,
        headers,
        lease["id"],
        prop_cr["id"],
        name="Dario",
        reference="REF-4",
        begin_date=f"{year}-01-01",
        end_date=f"{year}-12-31",
        rent="100000",
    )
    tab_tenant = db_session.get(Tenant, tenant_tab["id"])
    cr_tenant = db_session.get(Tenant, tenant_cr["id"])
    assert tab_tenant is not None
    assert cr_tenant is not None
    tab_tenant.name = "\tCarla"
    cr_tenant.name = "\rDario"
    db_session.commit()

    _, _, incoming = _csv(client, headers, "tenants-incoming", year)
    rows = {row[0]: row for row in incoming[1:]}
    formula_row = rows[str(tenant_formula["id"])]
    assert formula_row[1] == "'=Ana"
    assert formula_row[2] == "'@REF-1"
    assert formula_row[3] == "'=Depto"
    plus_row = rows[str(tenant_plus["id"])]
    assert plus_row[1] == "'+Beto"
    assert plus_row[2] == "'-REF-2"
    assert rows[str(tenant_tab["id"])][1] == "'\tCarla"
    assert rows[str(tenant_cr["id"])][1] == "'\rDario"

    _, _, settlements = _csv(client, headers, "settlements", year)
    formula_payment = next(
        row
        for row in settlements[1:]
        if row[0] == str(tenant_formula["id"]) and row[2] == "1"
    )
    assert formula_payment[6] == "'=SUM(A1)"

    accounting = _get(client, headers, f"/api/v1/accounting/{year}")
    names = {item["name"] for item in accounting["incoming_tenants"]}
    assert "=Ana" in names
    assert "'=Ana" not in names


def test_dashboard_accounting_and_csv_rbac(client) -> None:
    year = datetime.now(UTC).year
    urls = (
        "/api/v1/dashboard/summary",
        f"/api/v1/dashboard/activity/{year}",
        f"/api/v1/accounting/{year}",
        f"/api/v1/csv/tenants-incoming/{year}",
        f"/api/v1/csv/tenants-outgoing/{year}",
        f"/api/v1/csv/settlements/{year}",
        f"/api/v1/csv/accounting/{year}",
    )
    for url in urls:
        assert client.get(url).status_code == 401, url

    owner = signup_owner(client)
    collaborator = add_collaborator(client, bearer(owner["access_token"]))
    headers = bearer(collaborator["access_token"])
    for url in urls:
        response = client.get(url, headers=headers)
        assert response.status_code == 200, (url, response.text)


def test_dashboard_accounting_validation_errors(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    for url in (
        "/api/v1/dashboard/activity/1999",
        "/api/v1/dashboard/activity/2101",
        "/api/v1/accounting/1999",
        "/api/v1/accounting/2101",
        "/api/v1/csv/accounting/1999",
        "/api/v1/csv/tenants-incoming/2101",
        "/api/v1/csv/accounting/abc",
    ):
        response = client.get(url, headers=headers)
        assert response.status_code == 422, url

    for params in (
        {"year": 1999},
        {"year": 2101},
        {"month": 0},
        {"month": 13},
        {"days": -1},
        {"days": 366},
    ):
        response = client.get(
            "/api/v1/dashboard/summary",
            headers=headers,
            params=params,
        )
        assert response.status_code == 422, params

    for report in ("unknown", "Accounting", "tenants_incoming", "tenants-outgoing-x"):
        response = client.get(f"/api/v1/csv/{report}/2026", headers=headers)
        assert response.status_code == 400, report
        body = response.json()
        assert body["error"]["code"] == "INVALID_CSV_REPORT"


def test_realm_isolation_for_dashboard_accounting_and_csv(client, db_session: Session) -> None:
    year = datetime.now(UTC).year
    owner = signup_owner(client)
    own_headers = bearer(owner["access_token"])
    own_lease = _create_lease(client, own_headers)
    own_prop = _create_property(client, own_headers, "Depto Propio")
    own_tenant = _create_tenant(
        client,
        own_headers,
        own_lease["id"],
        own_prop["id"],
        name="Inquilino Propio",
        reference="PROP-1",
        begin_date=f"{year}-01-01",
        end_date=f"{year}-01-31",
        rent="100000",
    )
    _pay(
        client,
        own_headers,
        own_tenant["id"],
        _term(year, 1),
        date_str=f"{year}-01-05",
        amount="100000",
        reference="PAGO-PROPIO",
    )

    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    other_lease = _create_lease(client, other_headers)
    other_prop = _create_property(client, other_headers, "Depto Ajeno")
    other_tenant = _create_tenant(
        client,
        other_headers,
        other_lease["id"],
        other_prop["id"],
        name="Inquilino Ajeno",
        reference="AJEN-1",
        begin_date=f"{year}-01-01",
        end_date=f"{year}-01-31",
        rent="999999",
    )
    _pay(
        client,
        other_headers,
        other_tenant["id"],
        _term(year, 1),
        date_str=f"{year}-01-05",
        amount="999999",
        reference="PAGO-AJENO",
    )

    own_summary = _get(client, own_headers, "/api/v1/dashboard/summary")
    other_summary = _get(client, other_headers, "/api/v1/dashboard/summary")
    assert own_summary["properties"]["total"] == 1
    assert other_summary["properties"]["total"] == 1

    own_activity = _get(client, own_headers, f"/api/v1/dashboard/activity/{year}")
    other_activity = _get(client, other_headers, f"/api/v1/dashboard/activity/{year}")
    assert [item["tenant_name"] for item in own_activity["tenants"]] == ["Inquilino Propio"]
    assert [item["tenant_name"] for item in other_activity["tenants"]] == ["Inquilino Ajeno"]

    own_accounting = _get(client, own_headers, f"/api/v1/accounting/{year}")
    other_accounting = _get(client, other_headers, f"/api/v1/accounting/{year}")
    assert [item["name"] for item in own_accounting["incoming_tenants"]] == [
        "Inquilino Propio"
    ]
    assert [item["name"] for item in other_accounting["incoming_tenants"]] == [
        "Inquilino Ajeno"
    ]
    assert [item["tenant_name"] for item in own_accounting["settlements"]] == [
        "Inquilino Propio"
    ]
    assert [item["tenant_name"] for item in other_accounting["settlements"]] == [
        "Inquilino Ajeno"
    ]
    assert own_accounting["months"][0]["income"] == "100000.00"
    assert other_accounting["months"][0]["income"] == "999999.00"

    _, own_incoming_text, _ = _csv(client, own_headers, "tenants-incoming", year)
    _, other_incoming_text, _ = _csv(client, other_headers, "tenants-incoming", year)
    assert "Inquilino Propio" in own_incoming_text
    assert "Inquilino Ajeno" not in own_incoming_text
    assert "Inquilino Ajeno" in other_incoming_text
    assert "Inquilino Propio" not in other_incoming_text

    _, own_accounting_text, _ = _csv(client, own_headers, "accounting", year)
    _, other_accounting_text, _ = _csv(client, other_headers, "accounting", year)
    assert "100000.00" in own_accounting_text
    assert "999999.00" not in own_accounting_text
    assert "999999.00" in other_accounting_text
    assert "100000.00" not in other_accounting_text


def _shift_month(year: int, month: int, delta: int) -> tuple[int, int]:
    total = year * 12 + (month - 1) + delta
    return total // 12, (total % 12) + 1


def test_dashboard_summary_top_debtors_excludes_future_not_due_periods(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    today, year, month, _, _ = _current_month_range()
    lease = _create_lease(client, headers)
    prop_active = _create_property(client, headers, "Depto Vigente")
    prop_future = _create_property(client, headers, "Depto Futuro")

    prev_y, prev_m = _shift_month(year, month, -1)
    end_y, end_m = _shift_month(year, month, 10)
    end_last_day = calendar.monthrange(end_y, end_m)[1]

    active_tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop_active["id"],
        name="Inquilino Mixto",
        begin_date=date(prev_y, prev_m, 1).isoformat(),
        end_date=date(end_y, end_m, end_last_day).isoformat(),
        rent="1000000",
    )
    _pay(
        client,
        headers,
        active_tenant["id"],
        _term(prev_y, prev_m),
        date_str=date(prev_y, prev_m, 5).isoformat(),
        amount="400000",
        reference="PAGO-PARCIAL",
    )

    fut_start_y, fut_start_m = _shift_month(year, month, 1)
    fut_end_y, fut_end_m = _shift_month(year, month, 12)
    fut_end_last_day = calendar.monthrange(fut_end_y, fut_end_m)[1]
    _create_tenant(
        client,
        headers,
        lease["id"],
        prop_future["id"],
        name="Inquilino Futuro",
        begin_date=date(fut_start_y, fut_start_m, 1).isoformat(),
        end_date=date(fut_end_y, fut_end_m, fut_end_last_day).isoformat(),
        rent="2000000",
    )

    summary = _get(client, headers, "/api/v1/dashboard/summary", year=prev_y, month=prev_m)
    assert summary["top_debtors"] == [
        {
            "tenant_id": active_tenant["id"],
            "tenant_name": "Inquilino Mixto",
            "total_debt": "1600000.00",
            "months_owed": 2,
            "property_names": ["Depto Vigente"],
        }
    ]


def test_dashboard_summary_excludes_buildings_from_occupancy(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    today, year, month, month_start, month_end = _current_month_range()

    for idx in range(2):
        res = client.post(
            "/api/v1/properties",
            headers=headers,
            json={"name": f"Edificio {idx + 1}", "type": "building"},
        )
        assert res.status_code == 201, res.text

    only_buildings = _get(client, headers, "/api/v1/dashboard/summary", year=year, month=month)
    assert only_buildings["properties"] == {
        "total": 0,
        "occupied": 0,
        "vacant": 0,
        "occupancy_rate": "0.00",
    }

    lease = _create_lease(client, headers)
    apartments = [_create_property(client, headers, f"Depto {idx + 1}") for idx in range(4)]
    _create_tenant(
        client,
        headers,
        lease["id"],
        apartments[0]["id"],
        name="Ocupante",
        begin_date=month_start.isoformat(),
        end_date=month_end.isoformat(),
        rent="1000000",
    )

    summary = _get(client, headers, "/api/v1/dashboard/summary", year=year, month=month)
    assert summary["properties"] == {
        "total": 4,
        "occupied": 1,
        "vacant": 3,
        "occupancy_rate": "25.00",
    }
