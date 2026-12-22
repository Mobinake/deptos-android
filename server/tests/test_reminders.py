import secrets
from datetime import date, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

from app.models.realm import Realm
from app.models.tenant import Tenant
from app.schemas.reminder import UnpaidRentReminderOut
from app.services.reminders import _build_message, _format_amount, _normalize_phone
from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner

_TZ = ZoneInfo("America/Asuncion")


def _today() -> date:
    from datetime import datetime

    return datetime.now(_TZ).date()


def _first_of_month(value: date, months_offset: int) -> date:
    total = value.year * 12 + (value.month - 1) + months_offset
    year, month_index = divmod(total, 12)
    return date(year, month_index + 1, 1)


def _setup_base(client, headers: dict[str, str]) -> dict:
    lease = client.post(
        "/api/v1/leases",
        headers=headers,
        json={"name": "Mensual", "number_of_terms": 12, "time_range": "months"},
    )
    assert lease.status_code == 201, lease.text
    return lease.json()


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
    name: str,
    begin_date: date,
    end_date: date,
    phone: str | None = None,
    tax_id: str | None = None,
) -> dict:
    contacts = [{"name": name, "phone1": phone}] if phone else []
    payload = {
        "name": name,
        "lease_id": lease_id,
        "begin_date": begin_date.isoformat(),
        "end_date": end_date.isoformat(),
        "tax_id": tax_id,
        "contacts": contacts,
        "properties": [{"property_id": property_id, "rent": "1000000", "expenses": []}],
    }
    response = client.post("/api/v1/tenants", headers=headers, json=payload)
    assert response.status_code == 201, response.text
    return response.json()


def _create_document(
    client,
    headers: dict[str, str],
    tenant_id: int,
    *,
    name: str,
    expiry_date: date,
) -> dict:
    response = client.post(
        "/api/v1/documents",
        headers=headers,
        data={
            "name": name,
            "kind": "text",
            "text": "contenido",
            "tenant_id": str(tenant_id),
            "expiry_date": expiry_date.isoformat(),
        },
    )
    assert response.status_code == 201, response.text
    return response.json()


def _pay(client, headers: dict[str, str], tenant_id: int, term: int, amount: str) -> dict:
    response = client.post(
        f"/api/v1/rents/tenant/{tenant_id}/{term}/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "date": _today().isoformat(),
            "amount": amount,
            "payment_type": "cash",
        },
    )
    assert response.status_code == 201, response.text
    return response.json()


def test_whatsapp_reminders_group_reasons_and_avoid_carry_double_count(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _setup_base(client, headers)
    prop = _create_property(client, headers, "Depto Recordatorio")
    today = _today()
    begin = _first_of_month(today, -2)
    end = today + timedelta(days=15)
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        name="Ana Morosa",
        begin_date=begin,
        end_date=end,
        phone="+595 981 123456",
    )
    terms = [item["term"] for item in client.get(
        f"/api/v1/rents/tenant/{tenant['id']}", headers=headers
    ).json()["items"]]
    assert len(terms) >= 3

    _pay(client, headers, tenant["id"], terms[0], "400000")
    _create_document(
        client,
        headers,
        tenant["id"],
        name="Contrato vencido",
        expiry_date=today - timedelta(days=3),
    )
    _create_document(
        client,
        headers,
        tenant["id"],
        name="Seguro próximo",
        expiry_date=today + timedelta(days=10),
    )

    response = client.get("/api/v1/reminders/whatsapp", headers=headers)
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["thresholds"] == {
        "unpaid_days": 0,
        "contract_days": 30,
        "document_days": 30,
    }
    assert len(body["items"]) == 1
    item = body["items"][0]
    assert item["tenant_id"] == tenant["id"]
    assert item["tenant_name"] == "Ana Morosa"
    assert item["tenant_url"] == f"/api/v1/tenants/{tenant['id']}"
    assert item["phone"] == "+595 981 123456"
    assert item["phone_valid"] is True
    assert item["wa_url"].startswith("https://wa.me/595981123456?text=")
    assert "Ana%20Morosa" in item["wa_url"]
    assert item["message"].startswith("Hola Ana Morosa")
    assert "Depto" not in item["message"]

    # Oct parcial 400k => saldo 600k; Nov y Dic impagos 1M cada uno.
    assert [rent["amount"] for rent in item["unpaid_rents"]] == [
        "600000.00",
        "1000000.00",
        "1000000.00",
    ]
    assert item["unpaid_rents"][0]["status"] == "partially_paid"
    assert item["unpaid_rents"][1]["status"] == "unpaid"
    assert item["total_debt"] == "2600000.00"
    assert item["contract"] == {
        "end_date": end.isoformat(),
        "days_remaining": (end - today).days,
    }
    assert [doc["name"] for doc in item["documents"]] == [
        "Contrato vencido",
        "Seguro próximo",
    ]
    assert item["documents"][0]["expired"] is True
    assert item["documents"][0]["days_until_expiry"] == -3
    assert item["documents"][1]["expired"] is False
    assert item["documents"][1]["days_until_expiry"] == 10
    assert "Ana Morosa" in item["message"]
    assert "Alquiler" in item["message"]
    assert "Contrato" in item["message"]
    assert "Contrato vencido" in item["message"]


def test_whatsapp_reminders_thresholds_and_missing_phone(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _setup_base(client, headers)
    prop = _create_property(client, headers, "Depto Sin Teléfono")
    today = _today()
    begin = _first_of_month(today, -2)
    end = today + timedelta(days=4)
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        name="Sin Teléfono",
        begin_date=begin,
        end_date=end,
    )
    _create_document(
        client,
        headers,
        tenant["id"],
        name="Documento lejano",
        expiry_date=today + timedelta(days=20),
    )

    default = client.get("/api/v1/reminders/whatsapp", headers=headers).json()["items"]
    assert len(default) == 1
    assert default[0]["phone"] is None
    assert default[0]["phone_valid"] is False
    assert default[0]["wa_url"] is None
    assert default[0]["tenant_url"] == f"/api/v1/tenants/{tenant['id']}"

    tightened = client.get(
        "/api/v1/reminders/whatsapp?unpaid_days=60&contract_days=2&document_days=5",
        headers=headers,
    )
    assert tightened.status_code == 200, tightened.text
    item = tightened.json()["items"][0]
    # Solo quedan períodos con mora >= 60 días; el contrato y el documento quedan fuera.
    assert item["contract"] is None
    assert item["documents"] == []
    assert all(rent["days_overdue"] >= 60 for rent in item["unpaid_rents"])

    only_contract = client.get(
        "/api/v1/reminders/whatsapp?unpaid_days=3650&contract_days=10&document_days=0",
        headers=headers,
    ).json()["items"][0]
    assert only_contract["unpaid_rents"] == []
    assert only_contract["total_debt"] == "0.00"
    assert only_contract["contract"]["days_remaining"] == 4
    assert only_contract["documents"] == []


def test_phone_normalization_rejects_extensions() -> None:
    assert _normalize_phone("+595 981 123456") == "595981123456"
    assert _normalize_phone("+595 981 123456 ext 7") is None
    assert _normalize_phone("+595 981 123456 x7") is None
    assert _normalize_phone("+595 981 123456 #7") is None


def test_whatsapp_reminders_allocate_credit_oldest_first_across_periods(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _setup_base(client, headers)
    prop = _create_property(client, headers, "Depto Crédito")
    today = _today()
    begin = _first_of_month(today, -2)
    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        name="Crédito Antiguo",
        begin_date=begin,
        end_date=today,
        phone="+595 981 123456",
    )
    terms = [
        item["term"]
        for item in client.get(
            f"/api/v1/rents/tenant/{tenant['id']}", headers=headers
        ).json()["items"]
    ]
    assert len(terms) == 3

    _pay(client, headers, tenant["id"], terms[-1], "1200000")
    response = client.get("/api/v1/reminders/whatsapp", headers=headers)
    assert response.status_code == 200, response.text
    item = response.json()["items"][0]
    assert [rent["term"] for rent in item["unpaid_rents"]] == [terms[1], terms[2]]
    assert [rent["amount"] for rent in item["unpaid_rents"]] == ["800000.00", "1000000.00"]
    assert item["unpaid_rents"][0]["status"] == "partially_paid"
    assert item["unpaid_rents"][1]["status"] == "unpaid"
    assert item["total_debt"] == "1800000.00"


def test_whatsapp_reminders_validation_rbac_and_realm_isolation(client, db_session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    collaborator = add_collaborator(client, headers)
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])

    assert client.get("/api/v1/reminders/whatsapp").status_code == 401
    assert client.get("/api/v1/reminders/whatsapp", headers=headers).status_code == 200
    assert (
        client.get(
            "/api/v1/reminders/whatsapp",
            headers=bearer(collaborator["access_token"]),
        ).status_code
        == 200
    )

    for query in ("unpaid_days=-1", "contract_days=4000", "document_days=abc"):
        invalid = client.get(f"/api/v1/reminders/whatsapp?{query}", headers=headers)
        assert invalid.status_code == 422
        assert invalid.json()["error"]["code"] == "VALIDATION_ERROR"

    lease = _setup_base(client, headers)
    prop = _create_property(client, headers, "Depto Ajeno")
    today = _today()
    _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        name="Solo En Este Realm",
        begin_date=_first_of_month(today, -1),
        end_date=today + timedelta(days=5),
    )
    own_items = client.get("/api/v1/reminders/whatsapp", headers=headers).json()["items"]
    assert len(own_items) == 1
    assert client.get(
        "/api/v1/reminders/whatsapp", headers=other_headers
    ).json()["items"] == []


def test_whatsapp_reminders_message_formats_dates_as_dd_mm_yyyy(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _setup_base(client, headers)
    prop = _create_property(client, headers, "Depto Formato Fecha")
    today = _today()
    begin = _first_of_month(today, -1)
    end = today + timedelta(days=15)
    expired_doc_date = today - timedelta(days=3)
    expiring_doc_date = today + timedelta(days=10)

    tenant = _create_tenant(
        client,
        headers,
        lease["id"],
        prop["id"],
        name="Carlos Fecha",
        begin_date=begin,
        end_date=end,
    )
    _create_document(
        client,
        headers,
        tenant["id"],
        name="DNI vencido",
        expiry_date=expired_doc_date,
    )
    _create_document(
        client,
        headers,
        tenant["id"],
        name="Seguro vigente",
        expiry_date=expiring_doc_date,
    )

    response = client.get("/api/v1/reminders/whatsapp", headers=headers)
    assert response.status_code == 200, response.text
    item = response.json()["items"][0]
    message = item["message"]

    assert item["contract"]["end_date"] == end.isoformat()
    assert item["documents"][0]["expiry_date"] == expired_doc_date.isoformat()
    assert item["documents"][1]["expiry_date"] == expiring_doc_date.isoformat()

    assert end.strftime("%d/%m/%Y") in message
    assert end.isoformat() not in message
    assert expired_doc_date.strftime("%d/%m/%Y") in message
    assert expired_doc_date.isoformat() not in message
    assert expiring_doc_date.strftime("%d/%m/%Y") in message
    assert expiring_doc_date.isoformat() not in message


def test_format_amount_uses_dot_thousands_and_comma_decimals() -> None:
    assert _format_amount(Decimal("1470000.00")) == "1.470.000"
    assert _format_amount("1470000.50") == "1.470.000,50"
    assert _format_amount(Decimal("0.00")) == "0"
    assert _format_amount(None) == "0"
    assert _format_amount(Decimal("-1500.25")) == "-1.500,25"


def test_whatsapp_reminders_message_formats_amount_and_period_mm_yyyy(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    lease = _setup_base(client, headers)
    prop = _create_property(client, headers, "Depto Formato Monto")
    today = _today()
    begin = _first_of_month(today, -1)
    end = today + timedelta(days=45)

    tenant_resp = client.post(
        "/api/v1/tenants",
        headers=headers,
        json={
            "name": "Lucía Formato",
            "lease_id": lease["id"],
            "begin_date": begin.isoformat(),
            "end_date": end.isoformat(),
            "contacts": [{"name": "Lucía Formato", "phone1": "+595 981 555000"}],
            "properties": [{"property_id": prop["id"], "rent": "1470000", "expenses": []}],
        },
    )
    assert tenant_resp.status_code == 201, tenant_resp.text

    response = client.get("/api/v1/reminders/whatsapp", headers=headers)
    assert response.status_code == 200, response.text
    item = response.json()["items"][0]
    message = item["message"]
    expected_period = begin.strftime("%m/%Y")
    raw_period = begin.strftime("%Y-%m")
    currency = owner["realm"]["currency_symbol"] if "realm" in owner else "₲"

    assert f"{currency} 1.470.000" in message
    assert "1470000.00" not in message
    assert f"Alquiler {expected_period}:" in message
    assert f"Alquiler {raw_period}:" not in message


def test_build_message_formats_gs_and_october_2026_period() -> None:
    realm = Realm(name="Torre Central", currency_symbol="₲", timezone="America/Asuncion")
    tenant = Tenant(name="Ana Pérez")
    unpaid = [
        UnpaidRentReminderOut(
            term=20261001,
            period_start=date(2026, 10, 1),
            due_date=date(2026, 10, 5),
            days_overdue=12,
            amount=Decimal("1470000.00"),
            status="unpaid",
        )
    ]
    message = _build_message(realm, tenant, unpaid, None, [])
    assert "₲ 1.470.000" in message
    assert "1470000.00" not in message
    assert "Alquiler 10/2026:" in message
    assert "Alquiler 2026-10:" not in message
