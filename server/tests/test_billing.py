import secrets
from concurrent.futures import ThreadPoolExecutor
from datetime import date
from pathlib import Path
from threading import Barrier

from sqlalchemy import create_engine, select
from sqlalchemy.orm import sessionmaker

from app.core.database import Base
from app.core.security import hash_password
from app.models.billing import PaymentMethod, ReceiptSeries
from app.models.realm import Realm
from app.models.rent import RentPayment
from app.models.tenant import PaymentType, SecurityDepositEntry
from app.models.user import User
from app.services import billing as billing_service
from app.services.billing import next_receipt_number
from tests.helpers import (
    add_collaborator,
    bearer,
    create_owner_realm,
    random_email,
    random_password,
    signup_owner,
)

_STANDARD_CODES = ["transfer", "card", "cash", "cheque", "direct_debit", "other"]


def _create_lease(client, headers: dict[str, str]) -> dict:
    response = client.post(
        "/api/v1/leases",
        headers=headers,
        json={"name": "Mensual", "number_of_terms": 2, "time_range": "months"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def _create_property(client, headers: dict[str, str], name: str = "Depto Billing") -> dict:
    response = client.post(
        "/api/v1/properties",
        headers=headers,
        json={"name": name, "type": "apartment", "price": "1000000"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def _create_tenant(client, headers: dict[str, str], lease_id: int, property_id: int) -> dict:
    response = client.post(
        "/api/v1/tenants",
        headers=headers,
        json={
            "name": "Inquilino Billing",
            "lease_id": lease_id,
            "begin_date": "2026-01-01",
            "end_date": "2026-02-28",
            "properties": [{"property_id": property_id, "rent": "1000000", "expenses": []}],
        },
    )
    assert response.status_code == 201, response.text
    return response.json()


def _setup_rent(client, headers: dict[str, str]) -> dict:
    lease = _create_lease(client, headers)
    prop = _create_property(client, headers)
    return _create_tenant(client, headers, lease["id"], prop["id"])


def _pay(
    client,
    headers: dict[str, str],
    tenant_id: int,
    payload: dict,
    *,
    term: int = 2026010100,
):
    return client.post(
        f"/api/v1/rents/tenant/{tenant_id}/{term}/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json=payload,
    )


def test_realm_logo_url_and_document_footer(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    initial = client.get("/api/v1/realm", headers=headers).json()
    assert initial["logo_url"] is None
    assert initial["document_footer"] is None

    patched = client.patch(
        "/api/v1/realm",
        headers=headers,
        json={
            "logo_url": "https://cdn.example.com/logo.png",
            "document_footer": "Gracias por su preferencia.",
        },
    )
    assert patched.status_code == 200, patched.text
    body = patched.json()
    assert body["logo_url"] == "https://cdn.example.com/logo.png"
    assert body["document_footer"] == "Gracias por su preferencia."

    fetched = client.get("/api/v1/realm", headers=headers).json()
    assert fetched["logo_url"] == "https://cdn.example.com/logo.png"
    assert fetched["document_footer"] == "Gracias por su preferencia."

    cleared = client.patch(
        "/api/v1/realm",
        headers=headers,
        json={"logo_url": "   ", "document_footer": ""},
    )
    assert cleared.status_code == 200
    assert cleared.json()["logo_url"] is None
    assert cleared.json()["document_footer"] is None

    too_long = client.patch(
        "/api/v1/realm",
        headers=headers,
        json={"logo_url": "https://example.com/" + "a" * 500},
    )
    assert too_long.status_code == 422
    assert too_long.json()["error"]["code"] == "VALIDATION_ERROR"

    collaborator = add_collaborator(client, headers)
    forbidden = client.patch(
        "/api/v1/realm",
        headers=bearer(collaborator["access_token"]),
        json={"document_footer": "No permitido"},
    )
    assert forbidden.status_code == 403


def test_receipt_series_correlative_assignment_and_crud(client, db_session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    tenant = _setup_rent(client, headers)
    tenant_id = tenant["id"]

    created = client.post(
        "/api/v1/realm/receipt-series",
        headers=headers,
        json={
            "name": "Recibos 2026",
            "prefix": "001",
            "initial_number": 1,
            "timbrado": "80012345",
            "valid_from": "2026-01-01",
            "valid_until": "2026-12-31",
            "active": True,
        },
    )
    assert created.status_code == 201, created.text
    series = created.json()
    assert series["prefix"] == "001"
    assert series["initial_number"] == 1
    assert series["current_number"] is None
    assert series["next_number"] == 1
    assert series["active"] is True

    first = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2026-01-05", "amount": "100000", "payment_type": "cash"},
    )
    assert first.status_code == 201, first.text
    payment = first.json()["payments"][0]
    assert payment["receipt_series_id"] == series["id"]
    assert payment["receipt_number"] == 1
    assert payment["receipt_prefix"] == "001"
    assert payment["receipt_label"] == "001-0000001"

    listed = client.get("/api/v1/realm/receipt-series", headers=headers).json()
    assert listed[0]["current_number"] == 1
    assert listed[0]["next_number"] == 2

    batch = _pay(
        client,
        headers,
        tenant_id,
        {
            "payments": [
                {"date": "2026-01-06", "amount": "100000", "payment_type": "cash"},
                {"date": "2026-01-07", "amount": "100000", "payment_type": "cash"},
            ]
        },
    )
    assert batch.status_code == 201, batch.text
    batch_numbers = sorted(p["receipt_number"] for p in batch.json()["payments"])
    assert batch_numbers == [1, 2, 3]
    assert [p["receipt_label"] for p in batch.json()["payments"] if p["receipt_number"] == 3] == [
        "001-0000003"
    ]

    second = client.post(
        "/api/v1/realm/receipt-series",
        headers=headers,
        json={"name": "Serie B", "prefix": "B", "initial_number": 500, "active": True},
    )
    assert second.status_code == 201, second.text
    second_series = second.json()
    series_list = client.get("/api/v1/realm/receipt-series", headers=headers).json()
    active_by_id = {item["id"]: item["active"] for item in series_list}
    assert active_by_id == {series["id"]: False, second_series["id"]: True}

    second_payment = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2026-01-08", "amount": "50000", "payment_type": "cash"},
    )
    assert second_payment.status_code == 201, second_payment.text
    second_receipt = second_payment.json()["payments"][-1]
    assert second_receipt["receipt_number"] == 500
    assert second_receipt["receipt_label"] == "B-0000500"

    reactivated = client.patch(
        f"/api/v1/realm/receipt-series/{series['id']}",
        headers=headers,
        json={"active": True},
    )
    assert reactivated.status_code == 200, reactivated.text
    assert reactivated.json()["active"] is True
    assert reactivated.json()["next_number"] == 4
    after_reactivate = client.get("/api/v1/realm/receipt-series", headers=headers).json()
    assert {item["id"]: item["active"] for item in after_reactivate} == {
        series["id"]: True,
        second_series["id"]: False,
    }

    initial_change = client.patch(
        f"/api/v1/realm/receipt-series/{series['id']}",
        headers=headers,
        json={"initial_number": 10},
    )
    assert initial_change.status_code == 409
    assert initial_change.json()["error"]["code"] == "RECEIPT_SERIES_ALREADY_USED"

    prefixed = client.patch(
        f"/api/v1/realm/receipt-series/{series['id']}",
        headers=headers,
        json={"name": "Recibos renombrados", "timbrado": "999"},
    )
    assert prefixed.status_code == 200, prefixed.text
    assert prefixed.json()["name"] == "Recibos renombrados"
    assert prefixed.json()["timbrado"] == "999"

    invalid_range = client.post(
        "/api/v1/realm/receipt-series",
        headers=headers,
        json={
            "prefix": "X",
            "valid_from": "2026-05-01",
            "valid_until": "2026-04-01",
        },
    )
    assert invalid_range.status_code == 422

    out_of_validity = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2025-12-31", "amount": "1000", "payment_type": "cash"},
    )
    assert out_of_validity.status_code == 409
    assert out_of_validity.json()["error"]["code"] == "RECEIPT_SERIES_OUT_OF_VALIDITY"

    deactivate = client.patch(
        f"/api/v1/realm/receipt-series/{series['id']}",
        headers=headers,
        json={"active": False},
    )
    assert deactivate.status_code == 200
    assert deactivate.json()["active"] is False
    no_series_payment = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2026-01-09", "amount": "1000", "payment_type": "cash"},
    )
    assert no_series_payment.status_code == 201
    assert no_series_payment.json()["payments"][-1]["receipt_number"] is None
    assert no_series_payment.json()["payments"][-1]["receipt_label"] is None

    temp = client.post(
        "/api/v1/realm/receipt-series",
        headers=headers,
        json={"prefix": "TMP", "initial_number": 1},
    )
    assert temp.status_code == 201
    deleted = client.delete(
        f"/api/v1/realm/receipt-series/{temp.json()['id']}",
        headers=headers,
    )
    assert deleted.status_code == 204
    assert (
        client.patch(
            f"/api/v1/realm/receipt-series/{temp.json()['id']}",
            headers=headers,
            json={"name": "Fantasma"},
        ).status_code
        == 404
    )


def test_receipt_series_rbac_and_realm_isolation(client, db_session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    collaborator = add_collaborator(client, headers)
    collab_headers = bearer(collaborator["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])

    assert client.get("/api/v1/realm/receipt-series").status_code == 401
    assert client.get("/api/v1/realm/receipt-series", headers=collab_headers).status_code == 200

    forbidden = client.post(
        "/api/v1/realm/receipt-series",
        headers=collab_headers,
        json={"prefix": "C", "active": True},
    )
    assert forbidden.status_code == 403
    assert forbidden.json()["error"]["code"] == "PERMISSION_DENIED"

    own = client.post(
        "/api/v1/realm/receipt-series",
        headers=headers,
        json={"prefix": "A", "initial_number": 1, "active": True},
    ).json()
    assert client.patch(
        f"/api/v1/realm/receipt-series/{own['id']}",
        headers=collab_headers,
        json={"name": "No"},
    ).status_code == 403
    assert client.delete(
        f"/api/v1/realm/receipt-series/{own['id']}",
        headers=collab_headers,
    ).status_code == 403

    assert client.get("/api/v1/realm/receipt-series", headers=other_headers).json() == []
    assert (
        client.patch(
            f"/api/v1/realm/receipt-series/{own['id']}",
            headers=other_headers,
            json={"name": "Ajeno"},
        ).status_code
        == 404
    )
    assert (
        client.delete(
            f"/api/v1/realm/receipt-series/{own['id']}",
            headers=other_headers,
        ).status_code
        == 404
    )


def test_receipt_number_concurrent_allocation_is_unique(tmp_path: Path) -> None:
    db_path = tmp_path / "concurrency.db"
    engine = create_engine(
        f"sqlite:///{db_path}",
        connect_args={"check_same_thread": False, "timeout": 30},
    )
    Base.metadata.create_all(engine)
    session_factory = sessionmaker(bind=engine, autoflush=False, autocommit=False)

    with session_factory() as setup:
        user = User(
            email=random_email("concurrent"),
            firstname="Con",
            lastname="Current",
            hashed_password="not-used-in-this-test",
            is_active=True,
        )
        setup.add(user)
        setup.flush()
        realm = Realm(name="Concurrencia", owner_id=user.id)
        setup.add(realm)
        setup.flush()
        user.realm_id = realm.id
        series = ReceiptSeries(
            realm_id=realm.id,
            prefix="C",
            initial_number=1,
            active=True,
        )
        setup.add(series)
        setup.commit()
        realm_id = realm.id
        series_id = series.id

    def allocate(_: int) -> int:
        with session_factory() as session:
            number = next_receipt_number(session, realm_id, series_id)
            session.commit()
            return number

    with ThreadPoolExecutor(max_workers=8) as pool:
        numbers = list(pool.map(allocate, range(8)))

    assert sorted(numbers) == list(range(1, 9))
    assert len(set(numbers)) == 8
    with session_factory() as check:
        stored = check.scalar(select(ReceiptSeries).where(ReceiptSeries.id == series_id))
        assert stored is not None
        assert stored.current_number == 8
    engine.dispose()


def test_payment_methods_catalog_and_custom_payments(client, db_session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    tenant = _setup_rent(client, headers)
    tenant_id = tenant["id"]

    methods = client.get("/api/v1/realm/payment-methods", headers=headers)
    assert methods.status_code == 200, methods.text
    catalog = methods.json()
    assert [item["code"] for item in catalog] == _STANDARD_CODES
    assert all(item["is_standard"] is True and item["active"] is True for item in catalog)
    assert catalog[0]["name"] == "Transferencia"
    assert catalog[5]["name"] == "Otro"

    custom = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Alias SIPAP"},
    )
    assert custom.status_code == 201, custom.text
    custom_body = custom.json()
    assert custom_body["code"] == "alias_sipap"
    assert custom_body["is_standard"] is False
    assert custom_body["active"] is True

    explicit = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Código QR", "code": "QR"},
    )
    assert explicit.status_code == 201, explicit.text
    assert explicit.json()["code"] == "qr"

    duplicate = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Otro QR", "code": "qr"},
    )
    assert duplicate.status_code == 409
    assert duplicate.json()["error"]["code"] == "PAYMENT_METHOD_EXISTS"
    standard_clash = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Efectivo falso", "code": "cash"},
    )
    assert standard_clash.status_code == 409

    bad_code = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Inválido", "code": "Con Espacios!"},
    )
    assert bad_code.status_code == 422

    custom_payment = _pay(
        client,
        headers,
        tenant_id,
        {
            "date": "2026-01-05",
            "amount": "100000",
            "payment_method": "alias_sipap",
        },
    )
    assert custom_payment.status_code == 201, custom_payment.text
    custom_paid = custom_payment.json()["payments"][-1]
    assert custom_paid["payment_type"] == "other"
    assert custom_paid["payment_method"] == "alias_sipap"
    assert custom_paid["payment_method_label"] == "Alias SIPAP"

    standard_by_method = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2026-01-06", "amount": "100000", "payment_method": "cash"},
    )
    assert standard_by_method.status_code == 201, standard_by_method.text
    standard_paid = standard_by_method.json()["payments"][-1]
    assert standard_paid["payment_type"] == "cash"
    assert standard_paid["payment_method"] == "cash"
    assert standard_paid["payment_method_label"] == "Efectivo"

    standard_by_type = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2026-01-07", "amount": "100000", "payment_type": "transfer"},
    )
    assert standard_by_type.status_code == 201, standard_by_type.text
    typed_paid = standard_by_type.json()["payments"][-1]
    assert typed_paid["payment_type"] == "transfer"
    assert typed_paid["payment_method"] == "transfer"
    assert typed_paid["payment_method_label"] == "Transferencia"

    deposit = client.post(
        f"/api/v1/tenants/{tenant_id}/deposits",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "kind": "entry",
            "amount": "300000",
            "date": "2026-01-08",
            "payment_method": "alias_sipap",
        },
    )
    assert deposit.status_code == 201, deposit.text
    deposit_body = deposit.json()
    assert deposit_body["payment_type"] == "other"
    assert deposit_body["payment_method"] == "alias_sipap"
    assert deposit_body["payment_method_label"] == "Alias SIPAP"

    unknown = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2026-01-09", "amount": "1000", "payment_method": "inexistente"},
    )
    assert unknown.status_code == 422
    assert unknown.json()["error"]["code"] == "UNKNOWN_PAYMENT_METHOD"

    mismatch_custom = _pay(
        client,
        headers,
        tenant_id,
        {
            "date": "2026-01-09",
            "amount": "1000",
            "payment_type": "transfer",
            "payment_method": "alias_sipap",
        },
    )
    assert mismatch_custom.status_code == 422
    assert mismatch_custom.json()["error"]["code"] == "INVALID_PAYMENT_METHOD"

    mismatch_standard = _pay(
        client,
        headers,
        tenant_id,
        {
            "date": "2026-01-09",
            "amount": "1000",
            "payment_type": "transfer",
            "payment_method": "cash",
        },
    )
    assert mismatch_standard.status_code == 422
    assert mismatch_standard.json()["error"]["code"] == "INVALID_PAYMENT_METHOD"

    missing_method = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2026-01-09", "amount": "1000"},
    )
    assert missing_method.status_code == 422
    assert missing_method.json()["error"]["code"] == "VALIDATION_ERROR"

    renamed = client.patch(
        f"/api/v1/realm/payment-methods/{custom_body['id']}",
        headers=headers,
        json={"name": "Alias bancario"},
    )
    assert renamed.status_code == 200, renamed.text
    assert renamed.json()["name"] == "Alias bancario"

    standard_patch = client.patch(
        f"/api/v1/realm/payment-methods/{catalog[0]['id']}",
        headers=headers,
        json={"name": "Transferencia editada"},
    )
    assert standard_patch.status_code == 409
    assert standard_patch.json()["error"]["code"] == "STANDARD_PAYMENT_METHOD"
    standard_delete = client.delete(
        f"/api/v1/realm/payment-methods/{catalog[0]['id']}",
        headers=headers,
    )
    assert standard_delete.status_code == 409

    deactivated = client.patch(
        f"/api/v1/realm/payment-methods/{custom_body['id']}",
        headers=headers,
        json={"active": False},
    )
    assert deactivated.status_code == 200
    assert deactivated.json()["active"] is False
    active_codes = [
        item["code"]
        for item in client.get("/api/v1/realm/payment-methods", headers=headers).json()
    ]
    assert "alias_sipap" not in active_codes
    all_codes = [
        item["code"]
        for item in client.get(
            "/api/v1/realm/payment-methods?include_inactive=true",
            headers=headers,
        ).json()
    ]
    assert "alias_sipap" in all_codes
    inactive_payment = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2026-01-09", "amount": "1000", "payment_method": "alias_sipap"},
    )
    assert inactive_payment.status_code == 422
    assert inactive_payment.json()["error"]["code"] == "UNKNOWN_PAYMENT_METHOD"

    deleted = client.delete(
        f"/api/v1/realm/payment-methods/{custom_body['id']}",
        headers=headers,
    )
    assert deleted.status_code == 204
    deleted_payment = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2026-01-09", "amount": "1000", "payment_method": "alias_sipap"},
    )
    assert deleted_payment.status_code == 422

    # Los pagos ya registrados conservan la instantánea del método.
    detail = client.get(
        f"/api/v1/rents/tenant/{tenant_id}/2026010100",
        headers=headers,
    ).json()
    snapshot = next(
        payment for payment in detail["payments"] if payment["payment_method"] == "alias_sipap"
    )
    assert snapshot["payment_method_label"] == "Alias SIPAP"

    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    other_custom = client.post(
        "/api/v1/realm/payment-methods",
        headers=other_headers,
        json={"name": "Billetera local"},
    )
    assert other_custom.status_code == 201
    other_catalog = client.get(
        "/api/v1/realm/payment-methods",
        headers=other_headers,
    ).json()
    assert [item["code"] for item in other_catalog[:6]] == _STANDARD_CODES
    assert len(other_catalog) == 7
    assert (
        client.patch(
            f"/api/v1/realm/payment-methods/{custom_body['id']}",
            headers=other_headers,
            json={"name": "Ajeno"},
        ).status_code
        == 404
    )
    assert (
        client.delete(
            f"/api/v1/realm/payment-methods/{other_custom.json()['id']}",
            headers=headers,
        ).status_code
        == 404
    )
    other_tenant = _setup_rent(client, other_headers)
    other_custom_payment = _pay(
        client,
        other_headers,
        other_tenant["id"],
        {"date": "2026-01-05", "amount": "1000", "payment_method": "billetera_local"},
    )
    assert other_custom_payment.status_code == 201, other_custom_payment.text
    foreign_method = _pay(
        client,
        headers,
        tenant_id,
        {"date": "2026-01-09", "amount": "1000", "payment_method": "billetera_local"},
    )
    assert foreign_method.status_code == 422
    assert foreign_method.json()["error"]["code"] == "UNKNOWN_PAYMENT_METHOD"


def test_receipt_series_and_assignment_share_realm_lock(client, db_session, monkeypatch) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    realm_id = client.get("/api/v1/realm", headers=headers).json()["id"]
    lock_calls: list[int] = []
    monkeypatch.setattr(
        billing_service, "lock_realm", lambda db, target: lock_calls.append(target)
    )

    created = client.post(
        "/api/v1/realm/receipt-series",
        headers=headers,
        json={"prefix": "LOCK", "active": True},
    )
    assert created.status_code == 201, created.text
    series_id = created.json()["id"]
    updated = client.patch(
        f"/api/v1/realm/receipt-series/{series_id}",
        headers=headers,
        json={"name": "Con lock"},
    )
    assert updated.status_code == 200, updated.text
    billing_service.lock_realm(db_session, realm_id)
    realm = db_session.get(Realm, realm_id)
    assert realm is not None
    assignment = billing_service.assign_receipt_number(db_session, realm, date(2026, 1, 5))
    assert assignment is not None
    assert assignment.prefix == "LOCK"
    db_session.commit()
    deleted = client.delete(
        f"/api/v1/realm/receipt-series/{series_id}",
        headers=headers,
    )
    assert deleted.status_code == 204
    assert lock_calls == [realm_id, realm_id, realm_id, realm_id]


def test_payment_method_code_precedence_and_collision_validation(client, db_session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    realm_id = client.get("/api/v1/realm", headers=headers).json()["id"]
    created = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Cartera", "code": "cartera_uno"},
    )
    assert created.status_code == 201, created.text

    name_collides = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "cartera_uno", "code": "otra"},
    )
    assert name_collides.status_code == 409
    assert name_collides.json()["error"]["code"] == "PAYMENT_METHOD_COLLISION"

    code_collides = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Otra", "code": "cartera"},
    )
    assert code_collides.status_code == 409
    assert code_collides.json()["error"]["code"] == "PAYMENT_METHOD_COLLISION"

    second = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Bar", "code": "bar"},
    )
    assert second.status_code == 201, second.text
    patched = client.patch(
        f"/api/v1/realm/payment-methods/{second.json()['id']}",
        headers=headers,
        json={"name": "cartera_uno"},
    )
    assert patched.status_code == 409
    assert patched.json()["error"]["code"] == "PAYMENT_METHOD_COLLISION"

    realm = db_session.get(Realm, realm_id)
    assert realm is not None
    db_session.add_all(
        [
            PaymentMethod(
                realm_id=realm_id,
                code="cruzado_a",
                name="Nombre B",
                is_standard=False,
                active=True,
            ),
            PaymentMethod(
                realm_id=realm_id,
                code="cruzado_b",
                name="cruzado_a",
                is_standard=False,
                active=True,
            ),
        ]
    )
    db_session.commit()
    billing_service.lock_realm(db_session, realm_id)
    chosen = billing_service.resolve_payment_method(
        db_session,
        realm,
        payment_type=PaymentType.OTHER,
        payment_method="cruzado_a",
    )
    assert chosen.code == "cruzado_a"
    assert chosen.label == "Nombre B"


def test_standard_payment_methods_first_use_is_concurrency_safe(tmp_path: Path) -> None:
    db_path = tmp_path / "payment_methods.db"
    engine = create_engine(
        f"sqlite:///{db_path}",
        connect_args={"check_same_thread": False, "timeout": 30},
    )
    Base.metadata.create_all(engine)
    session_factory = sessionmaker(
        bind=engine, autoflush=False, autocommit=False, expire_on_commit=False
    )

    with session_factory() as setup:
        user = User(
            email=random_email("methods"),
            firstname="Con",
            lastname="Current",
            hashed_password=hash_password(random_password()),
            is_active=True,
        )
        setup.add(user)
        setup.flush()
        realm = Realm(name="Métodos concurrentes", owner_id=user.id)
        setup.add(realm)
        setup.flush()
        user.realm_id = realm.id
        setup.commit()
        realm_id = realm.id

    barrier = Barrier(4)

    def resolve(_: int) -> str:
        with session_factory() as session:
            realm = session.get(Realm, realm_id)
            assert realm is not None
            barrier.wait(timeout=10)
            billing_service.lock_realm(session, realm_id)
            resolved = billing_service.resolve_payment_method(
                session,
                realm,
                payment_type=PaymentType.CASH,
                payment_method=None,
            )
            session.commit()
            return resolved.code

    with ThreadPoolExecutor(max_workers=4) as pool:
        assert list(pool.map(resolve, range(4))) == ["cash", "cash", "cash", "cash"]

    with session_factory() as check:
        codes = list(
            check.scalars(
                select(PaymentMethod.code).where(PaymentMethod.realm_id == realm_id)
            ).all()
        )
    assert sorted(codes) == sorted(_STANDARD_CODES)
    engine.dispose()


def test_payment_batch_is_atomic_when_series_rejects_later_date(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    tenant = _setup_rent(client, headers)
    created = client.post(
        "/api/v1/realm/receipt-series",
        headers=headers,
        json={
            "name": "Serie 2026",
            "prefix": "R",
            "initial_number": 1,
            "valid_from": "2026-01-01",
            "valid_until": "2026-12-31",
            "active": True,
        },
    )
    assert created.status_code == 201, created.text
    series = created.json()

    rejected = _pay(
        client,
        headers,
        tenant["id"],
        {
            "payments": [
                {"date": "2026-01-05", "amount": "100000", "payment_type": "cash"},
                {"date": "2025-12-31", "amount": "100000", "payment_type": "cash"},
            ]
        },
    )
    assert rejected.status_code == 409, rejected.text
    assert rejected.json()["error"]["code"] == "RECEIPT_SERIES_OUT_OF_VALIDITY"

    stored = next(
        item
        for item in client.get("/api/v1/realm/receipt-series", headers=headers).json()
        if item["id"] == series["id"]
    )
    assert stored["current_number"] is None
    assert stored["next_number"] == 1
    detail = client.get(
        f"/api/v1/rents/tenant/{tenant['id']}/2026010100",
        headers=headers,
    ).json()
    assert detail["payments"] == []
    assert detail["total"]["payment"] == "0.00"

    accepted = _pay(
        client,
        headers,
        tenant["id"],
        {"date": "2026-01-05", "amount": "100000", "payment_type": "cash"},
    )
    assert accepted.status_code == 201, accepted.text
    assert accepted.json()["payments"][-1]["receipt_number"] == 1


def test_deposit_legacy_free_text_method_only_with_other_payment_type(client) -> None:
    """Regla: texto libre no catalogado se acepta sólo con payment_type=other."""
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    tenant = _setup_rent(client, headers)
    legacy = client.post(
        f"/api/v1/tenants/{tenant['id']}/deposits",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "kind": "entry",
            "amount": "300000",
            "date": "2026-01-05",
            "payment_type": "other",
            "payment_method": "  Bank Slip  ",
        },
    )
    assert legacy.status_code == 201, legacy.text
    body = legacy.json()
    assert body["payment_type"] == "other"
    assert body["payment_method"] == "bank_slip"
    assert body["payment_method_label"] == "Bank Slip"

    without_type = _pay(
        client,
        headers,
        tenant["id"],
        {
            "date": "2026-01-06",
            "amount": "1000",
            "payment_method": "bank_slip",
        },
    )
    assert without_type.status_code == 422
    assert without_type.json()["error"]["code"] == "UNKNOWN_PAYMENT_METHOD"

    inactive = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Cheque diferido"},
    )
    assert inactive.status_code == 201, inactive.text
    deactivated = client.patch(
        f"/api/v1/realm/payment-methods/{inactive.json()['id']}",
        headers=headers,
        json={"active": False},
    )
    assert deactivated.status_code == 200, deactivated.text
    inactive_legacy = client.post(
        f"/api/v1/tenants/{tenant['id']}/deposits",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "kind": "entry",
            "amount": "1000",
            "date": "2026-01-06",
            "payment_type": "other",
            "payment_method": "Cheque diferido",
        },
    )
    assert inactive_legacy.status_code == 422
    assert inactive_legacy.json()["error"]["code"] == "UNKNOWN_PAYMENT_METHOD"

    deleted_method = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Cuenta hermana"},
    )
    assert deleted_method.status_code == 201, deleted_method.text
    deleted = client.delete(
        f"/api/v1/realm/payment-methods/{deleted_method.json()['id']}",
        headers=headers,
    )
    assert deleted.status_code == 204
    deleted_legacy = client.post(
        f"/api/v1/tenants/{tenant['id']}/deposits",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "kind": "entry",
            "amount": "1000",
            "date": "2026-01-07",
            "payment_type": "other",
            "payment_method": "cuenta_hermana",
        },
    )
    assert deleted_legacy.status_code == 422
    assert deleted_legacy.json()["error"]["code"] == "UNKNOWN_PAYMENT_METHOD"


def test_deposit_and_payment_lock_realm_before_tenant(
    client, db_session, monkeypatch
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    tenant = _setup_rent(client, headers)
    locks: list[str] = []
    helper_locks: list[int] = []
    original_execute = db_session.execute
    original_scalar = db_session.scalar

    def record(statement) -> None:
        if getattr(statement, "_for_update_arg", None) is None:
            return
        text = str(statement)
        if "FROM realms" in text:
            locks.append("realm")
        elif "FROM tenants" in text:
            locks.append("tenant")

    def spy_execute(statement, *args, **kwargs):
        record(statement)
        return original_execute(statement, *args, **kwargs)

    def spy_scalar(statement, *args, **kwargs):
        record(statement)
        return original_scalar(statement, *args, **kwargs)

    monkeypatch.setattr(db_session, "execute", spy_execute)
    monkeypatch.setattr(db_session, "scalar", spy_scalar)
    monkeypatch.setattr(
        billing_service,
        "lock_realm",
        lambda db, target: helper_locks.append(target),
    )

    deposit = client.post(
        f"/api/v1/tenants/{tenant['id']}/deposits",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "kind": "entry",
            "amount": "100",
            "date": "2026-01-05",
            "payment_type": "cash",
        },
    )
    assert deposit.status_code == 201, deposit.text
    assert locks == ["realm", "tenant"]

    locks.clear()
    paid = _pay(
        client,
        headers,
        tenant["id"],
        {"date": "2026-01-05", "amount": "100", "payment_type": "cash"},
    )
    assert paid.status_code == 201, paid.text
    assert locks == ["realm", "tenant"]
    assert helper_locks == []


def test_payment_method_resolution_prefers_exact_code_then_exact_name(
    client, db_session
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    realm_id = client.get("/api/v1/realm", headers=headers).json()["id"]
    legacy = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Voucher", "code": "bank_slip"},
    )
    assert legacy.status_code == 201, legacy.text
    current = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Bank Slip", "code": "wallet"},
    )
    assert current.status_code == 201, current.text

    realm = db_session.get(Realm, realm_id)
    assert realm is not None
    billing_service.lock_realm(db_session, realm_id)
    by_name = billing_service.resolve_payment_method(
        db_session,
        realm,
        payment_type=PaymentType.OTHER,
        payment_method="Bank Slip",
    )
    assert by_name.code == "wallet"
    assert by_name.label == "Bank Slip"
    by_code = billing_service.resolve_payment_method(
        db_session,
        realm,
        payment_type=PaymentType.OTHER,
        payment_method="bank_slip",
    )
    assert by_code.code == "bank_slip"
    assert by_code.label == "Voucher"
    db_session.commit()


def test_assign_receipt_number_keeps_caller_transaction_until_commit(tmp_path: Path) -> None:
    db_path = tmp_path / "assignment_lifecycle.db"
    engine = create_engine(
        f"sqlite:///{db_path}",
        connect_args={"check_same_thread": False, "timeout": 30},
    )
    Base.metadata.create_all(engine)
    session_factory = sessionmaker(bind=engine, autoflush=False, autocommit=False)

    with session_factory() as setup:
        user = User(
            email=random_email("lifecycle"),
            firstname="Con",
            lastname="Current",
            hashed_password=random_password(),
            is_active=True,
        )
        setup.add(user)
        setup.flush()
        realm = Realm(name="Ciclo de vida", owner_id=user.id)
        setup.add(realm)
        setup.flush()
        user.realm_id = realm.id
        series = ReceiptSeries(
            realm_id=realm.id,
            prefix="L",
            initial_number=1,
            current_number=5,
            active=True,
        )
        setup.add(series)
        setup.commit()
        realm_id = realm.id
        series_id = series.id

    with session_factory() as first:
        realm = first.get(Realm, realm_id)
        assert realm is not None
        billing_service.lock_realm(first, realm_id)
        assignment = billing_service.assign_receipt_number(first, realm, date(2026, 1, 5))
        assert assignment is not None
        assert assignment.number == 6
        assert first.in_transaction()
        with session_factory() as observer:
            stored = observer.get(ReceiptSeries, series_id)
            assert stored is not None
            assert stored.current_number == 5
        first.commit()

    with session_factory() as second:
        realm = second.get(Realm, realm_id)
        assert realm is not None
        billing_service.lock_realm(second, realm_id)
        assignment = billing_service.assign_receipt_number(second, realm, date(2026, 1, 5))
        assert assignment is not None
        assert assignment.number == 7
        second.commit()
    engine.dispose()


def test_concurrent_receipt_assignment_from_existing_current_number_stays_unique(
    tmp_path: Path,
) -> None:
    db_path = tmp_path / "assignment_concurrency.db"
    engine = create_engine(
        f"sqlite:///{db_path}",
        connect_args={"check_same_thread": False, "timeout": 30},
    )
    Base.metadata.create_all(engine)
    session_factory = sessionmaker(bind=engine, autoflush=False, autocommit=False)

    with session_factory() as setup:
        user = User(
            email=random_email("assignment"),
            firstname="Con",
            lastname="Current",
            hashed_password=random_password(),
            is_active=True,
        )
        setup.add(user)
        setup.flush()
        realm = Realm(name="Asignación concurrente", owner_id=user.id)
        setup.add(realm)
        setup.flush()
        user.realm_id = realm.id
        series = ReceiptSeries(
            realm_id=realm.id,
            prefix="A",
            initial_number=1,
            current_number=41,
            active=True,
        )
        setup.add(series)
        setup.commit()
        realm_id = realm.id
        series_id = series.id

    barrier = Barrier(2)

    def allocate(_: int) -> int:
        with session_factory() as session:
            realm = session.get(Realm, realm_id)
            assert realm is not None
            barrier.wait(timeout=10)
            billing_service.lock_realm(session, realm_id)
            assignment = billing_service.assign_receipt_number(session, realm, date(2026, 1, 5))
            assert assignment is not None
            session.commit()
            return assignment.number

    with ThreadPoolExecutor(max_workers=2) as pool:
        numbers = list(pool.map(allocate, range(2)))

    assert sorted(numbers) == [42, 43]
    with session_factory() as check:
        stored = check.get(ReceiptSeries, series_id)
        assert stored is not None
        assert stored.current_number == 43
    engine.dispose()


def test_payment_callers_hold_realm_lock_until_commit(client, db_session, monkeypatch) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    tenant = _setup_rent(client, headers)
    series = client.post(
        "/api/v1/realm/receipt-series",
        headers=headers,
        json={"prefix": "LOCK", "initial_number": 1, "active": True},
    )
    assert series.status_code == 201, series.text
    events: list[str] = []
    original_execute = db_session.execute
    original_scalar = db_session.scalar
    original_add = db_session.add
    original_commit = db_session.commit
    original_rollback = db_session.rollback

    def record_statement(statement) -> None:
        text = str(statement)
        if getattr(statement, "_for_update_arg", None) is not None and "FROM realms" in text:
            events.append("lock_realm")
        elif "UPDATE receipt_series" in text:
            events.append("assign_receipt")

    def spy_execute(statement, *args, **kwargs):
        record_statement(statement)
        return original_execute(statement, *args, **kwargs)

    def spy_scalar(statement, *args, **kwargs):
        record_statement(statement)
        return original_scalar(statement, *args, **kwargs)

    def spy_add(instance, *args, **kwargs):
        if isinstance(instance, RentPayment):
            events.append("insert_payment")
        elif isinstance(instance, SecurityDepositEntry):
            events.append("insert_deposit")
        return original_add(instance, *args, **kwargs)

    def spy_commit(*args, **kwargs):
        events.append("commit")
        return original_commit(*args, **kwargs)

    def spy_rollback(*args, **kwargs):
        events.append("rollback")
        return original_rollback(*args, **kwargs)

    monkeypatch.setattr(db_session, "execute", spy_execute)
    monkeypatch.setattr(db_session, "scalar", spy_scalar)
    monkeypatch.setattr(db_session, "add", spy_add)
    monkeypatch.setattr(db_session, "commit", spy_commit)
    monkeypatch.setattr(db_session, "rollback", spy_rollback)

    deposit = client.post(
        f"/api/v1/tenants/{tenant['id']}/deposits",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={
            "kind": "entry",
            "amount": "100",
            "date": "2026-01-05",
            "payment_type": "cash",
        },
    )
    assert deposit.status_code == 201, deposit.text
    assert events[0] == "lock_realm"
    assert events.count("lock_realm") == 1
    assert events.count("commit") == 1
    assert "rollback" not in events
    assert events.index("lock_realm") < events.index("insert_deposit") < events.index("commit")
    assert events[-1] == "commit"

    events.clear()
    paid = _pay(
        client,
        headers,
        tenant["id"],
        {"date": "2026-01-05", "amount": "100", "payment_type": "cash"},
    )
    assert paid.status_code == 201, paid.text
    assert events[0] == "lock_realm"
    assert events.count("lock_realm") == 1
    assert events.count("commit") == 1
    assert "rollback" not in events
    assert (
        events.index("lock_realm")
        < events.index("assign_receipt")
        < events.index("insert_payment")
        < events.index("commit")
    )
    assert events[-1] == "commit"


def test_payment_methods_rbac(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    collaborator = add_collaborator(client, headers)
    collab_headers = bearer(collaborator["access_token"])

    assert client.get("/api/v1/realm/payment-methods").status_code == 401
    assert (
        client.get("/api/v1/realm/payment-methods", headers=collab_headers).status_code == 200
    )
    custom = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Personalizado"},
    )
    assert custom.status_code == 201
    created = custom.json()

    assert (
        client.post(
            "/api/v1/realm/payment-methods",
            headers=collab_headers,
            json={"name": "No permitido"},
        ).status_code
        == 403
    )
    assert (
        client.patch(
            f"/api/v1/realm/payment-methods/{created['id']}",
            headers=collab_headers,
            json={"name": "No"},
        ).status_code
        == 403
    )
    assert (
        client.delete(
            f"/api/v1/realm/payment-methods/{created['id']}",
            headers=collab_headers,
        ).status_code
        == 403
    )


def test_critical_input_schemas_forbid_unknown_fields(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    bad_series = client.post(
        "/api/v1/realm/receipt-series",
        headers=headers,
        json={"name": "Serie Negativa", "prefix": "NEG-", "next_number": -5},
    )
    assert bad_series.status_code == 422
    assert bad_series.json()["error"]["code"] == "VALIDATION_ERROR"
    assert bad_series.json()["error"]["details"]["errors"][0]["msg"] == "Campo no permitido."

    bad_method = client.post(
        "/api/v1/realm/payment-methods",
        headers=headers,
        json={"name": "Transferencia", "unknown_flag": True},
    )
    assert bad_method.status_code == 422

    bad_prop = client.post(
        "/api/v1/properties",
        headers=headers,
        json={"name": "Depto", "type": "apartment", "rent": "1000"},
    )
    assert bad_prop.status_code == 422

    bad_lease = client.post(
        "/api/v1/leases",
        headers=headers,
        json={"name": "Mensual", "number_of_terms": 12, "time_range": "months", "extra_x": 1},
    )
    assert bad_lease.status_code == 422

    tenant = _setup_rent(client, headers)
    bad_payment = client.post(
        f"/api/v1/rents/tenant/{tenant['id']}/2026010100/payments",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"payments": [{"date": "2026-01-05", "amount": "100", "typo": "x"}]},
    )
    assert bad_payment.status_code == 422

    bad_terminate = client.post(
        f"/api/v1/tenants/{tenant['id']}/terminate",
        headers={**headers, "Idempotency-Key": secrets.token_hex(16)},
        json={"termination_date": "2026-02-01", "refund_amount": "50"},
    )
    assert bad_terminate.status_code == 422
