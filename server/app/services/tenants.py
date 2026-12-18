import calendar
from datetime import UTC, date, datetime, timedelta
from decimal import Decimal
from typing import Any

from sqlalchemy import delete, func, or_, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.core.errors import (
    BadRequestError,
    ConflictError,
    NotFoundError,
    UnprocessableEntityError,
)
from app.models.document import Document
from app.models.lease import Lease, LeaseTimeRange
from app.models.property import Property
from app.models.realm import Realm
from app.models.rent import Rent, RentPayment
from app.models.tenant import (
    PaymentType,
    SecurityDepositEntry,
    SecurityDepositKind,
    Tenant,
    TenantContact,
    TenantProperty,
)
from app.schemas.common import Page
from app.schemas.decimals import decimal_to_string
from app.schemas.safety import DeleteCheckOut, DuplicateMatchOut, DuplicateWarningOut
from app.schemas.tenant import (
    ExpenseOut,
    ReleasedPropertyOut,
    SecurityDepositCreateIn,
    SecurityDepositOut,
    TenantContactOut,
    TenantCreateIn,
    TenantOut,
    TenantPatchIn,
    TenantPropertyOut,
    TenantTerminateIn,
    TenantTerminationOut,
    TerminationSettlementOut,
)
from app.services import billing, idempotency
from app.services import rents as rent_service
from app.services.properties import occupied_property_ids
from app.services.querying import like_pattern, lock_realm, overlap_cutoff
from app.services.rent_engine import ZERO, quantize
from app.services.tombstones import record_tombstone

_LIKE_ESCAPE = "\\"


def _serialize_expenses(expenses: list[Any]) -> list[dict[str, Any]]:
    serialized: list[dict[str, Any]] = []
    for expense in expenses:
        if isinstance(expense, dict):
            title = expense.get("title")
            amount = expense.get("amount")
            begin = expense.get("begin_date")
            end = expense.get("end_date")
        else:
            title = expense.title
            amount = expense.amount
            begin = expense.begin_date
            end = expense.end_date
        serialized.append(
            {
                "title": title,
                "amount": decimal_to_string(
                    amount if isinstance(amount, Decimal) else Decimal(str(amount))
                ),
                "begin_date": begin.isoformat() if isinstance(begin, date) else begin,
                "end_date": end.isoformat() if isinstance(end, date) else end,
            }
        )
    return serialized


def _expense_out(item: dict[str, Any]) -> ExpenseOut:
    return ExpenseOut.model_validate(item)


def _tenant_property_out(item: TenantProperty) -> TenantPropertyOut:
    return TenantPropertyOut(
        id=item.id,
        property_id=item.property_id,
        rent=item.rent,
        expenses=[_expense_out(expense) for expense in (item.expenses or [])],
        entry_date=item.entry_date,
        exit_date=item.exit_date,
    )


def _load_children(
    db: Session,
    tenant_ids: list[int],
) -> tuple[
    dict[int, list[TenantContact]],
    dict[int, list[TenantProperty]],
    dict[int, list[SecurityDepositEntry]],
]:
    contacts: dict[int, list[TenantContact]] = {tenant_id: [] for tenant_id in tenant_ids}
    properties: dict[int, list[TenantProperty]] = {tenant_id: [] for tenant_id in tenant_ids}
    deposits: dict[int, list[SecurityDepositEntry]] = {tenant_id: [] for tenant_id in tenant_ids}
    if not tenant_ids:
        return contacts, properties, deposits
    for row in db.scalars(
        select(TenantContact)
        .where(TenantContact.tenant_id.in_(tenant_ids))
        .order_by(TenantContact.id)
    ).all():
        contacts[row.tenant_id].append(row)
    for row in db.scalars(
        select(TenantProperty)
        .where(TenantProperty.tenant_id.in_(tenant_ids))
        .order_by(TenantProperty.id)
    ).all():
        properties[row.tenant_id].append(row)
    for row in db.scalars(
        select(SecurityDepositEntry)
        .where(SecurityDepositEntry.tenant_id.in_(tenant_ids))
        .order_by(SecurityDepositEntry.id)
    ).all():
        deposits[row.tenant_id].append(row)
    return contacts, properties, deposits


def _deposit_balance(deposits: list[SecurityDepositEntry]) -> Decimal:
    balance = Decimal("0")
    for entry in deposits:
        if entry.kind == SecurityDepositKind.ENTRY:
            balance += entry.amount
        else:
            balance -= entry.amount
    return balance


def _build_tenant_out(
    tenant: Tenant,
    contacts: list[TenantContact],
    properties: list[TenantProperty],
    deposits: list[SecurityDepositEntry],
) -> TenantOut:
    return TenantOut(
        id=tenant.id,
        reference=tenant.reference,
        lease_id=tenant.lease_id,
        name=tenant.name,
        is_company=tenant.is_company,
        company=tenant.company,
        manager=tenant.manager,
        legal_form=tenant.legal_form,
        tax_id=tenant.tax_id,
        capital=tenant.capital,
        street1=tenant.street1,
        street2=tenant.street2,
        zip_code=tenant.zip_code,
        city=tenant.city,
        state=tenant.state,
        country=tenant.country,
        begin_date=tenant.begin_date,
        end_date=tenant.end_date,
        termination_date=tenant.termination_date,
        is_vat=tenant.is_vat,
        vat_ratio=tenant.vat_ratio,
        discount=tenant.discount,
        expected_security_deposit=tenant.expected_security_deposit,
        renewal_count=tenant.renewal_count,
        last_renewed_at=tenant.last_renewed_at,
        status="terminated" if tenant.termination_date is not None else "active",
        contacts=[
            TenantContactOut(
                id=contact.id,
                name=contact.name,
                email=contact.email,
                phone1=contact.phone1,
                phone2=contact.phone2,
            )
            for contact in contacts
        ],
        properties=[_tenant_property_out(item) for item in properties],
        deposits=[SecurityDepositOut.model_validate(deposit) for deposit in deposits],
        deposit_balance=decimal_to_string(_deposit_balance(deposits)) or "0.00",
        created_at=tenant.created_at,
        updated_at=tenant.updated_at,
    )


def to_tenant_out(db: Session, tenant: Tenant) -> TenantOut:
    contacts, properties, deposits = _load_children(db, [tenant.id])
    return _build_tenant_out(
        tenant,
        contacts[tenant.id],
        properties[tenant.id],
        deposits[tenant.id],
    )


def _serialize_tenants(db: Session, tenants: list[Tenant]) -> list[TenantOut]:
    tenant_ids = [tenant.id for tenant in tenants]
    contacts, properties, deposits = _load_children(db, tenant_ids)
    return [
        _build_tenant_out(
            tenant,
            contacts[tenant.id],
            properties[tenant.id],
            deposits[tenant.id],
        )
        for tenant in tenants
    ]


def get_tenant(db: Session, realm: Realm, tenant_id: int) -> Tenant:
    tenant = db.get(Tenant, tenant_id)
    if tenant is None or tenant.realm_id != realm.id:
        raise NotFoundError("Inquilino no encontrado.")
    return tenant


def _duplicate_warning(
    db: Session,
    realm: Realm,
    *,
    name: str,
    tax_id: str | None,
    exclude_id: int | None = None,
) -> DuplicateWarningOut | None:
    conditions: list[Any] = [Tenant.realm_id == realm.id, Tenant.termination_date.is_(None)]
    if exclude_id is not None:
        conditions.append(Tenant.id != exclude_id)
    matching_fields: list[Any] = [func.lower(Tenant.name) == name.strip().lower()]
    clean_tax_id = (tax_id or "").strip()
    if clean_tax_id:
        matching_fields.append(func.lower(Tenant.tax_id) == clean_tax_id.lower())
    matches = db.scalars(
        select(Tenant).where(*conditions, or_(*matching_fields)).order_by(Tenant.id).limit(10)
    ).all()
    if not matches:
        return None
    fields: list[str] = []
    if any(match.name.strip().lower() == name.strip().lower() for match in matches):
        fields.append("name")
    if clean_tax_id and any(
        (match.tax_id or "").strip().lower() == clean_tax_id.lower() for match in matches
    ):
        fields.append("tax_id")
    detail = "nombre" if fields == ["name"] else "nombre o documento"
    return DuplicateWarningOut(
        fields=fields,
        matches=[
            DuplicateMatchOut(id=match.id, name=match.name, tax_id=match.tax_id)
            for match in matches
        ],
        message=f"Ya existe un inquilino activo con el mismo {detail}: {matches[0].name}.",
    )


def delete_check(db: Session, realm: Realm, tenant_id: int) -> DeleteCheckOut:
    tenant = get_tenant(db, realm, tenant_id)
    rents = (
        db.scalar(select(func.count()).select_from(Rent).where(Rent.tenant_id == tenant.id)) or 0
    )
    rent_payments = (
        db.scalar(
            select(func.count())
            .select_from(RentPayment)
            .join(Rent, Rent.id == RentPayment.rent_id)
            .where(Rent.tenant_id == tenant.id)
        )
        or 0
    )
    deposit_entries = (
        db.scalar(
            select(func.count())
            .select_from(SecurityDepositEntry)
            .where(SecurityDepositEntry.tenant_id == tenant.id)
        )
        or 0
    )
    documents = (
        db.scalar(
            select(func.count())
            .select_from(Document)
            .where(Document.tenant_id == tenant.id, Document.deleted_at.is_(None))
        )
        or 0
    )
    contacts = (
        db.scalar(
            select(func.count())
            .select_from(TenantContact)
            .where(TenantContact.tenant_id == tenant.id)
        )
        or 0
    )
    property_assignments = (
        db.scalar(
            select(func.count())
            .select_from(TenantProperty)
            .where(TenantProperty.tenant_id == tenant.id)
        )
        or 0
    )
    blocked = deposit_entries > 0 or rent_payments > 0
    reason = None
    if deposit_entries > 0:
        reason = "El inquilino tiene movimientos de depósito registrados."
    elif rent_payments > 0:
        reason = "El inquilino tiene pagos de alquiler registrados."
    return DeleteCheckOut(
        resource="tenant",
        id=tenant.id,
        name=tenant.name,
        blocked=blocked,
        reason=reason,
        counts={
            "rents": rents,
            "rent_payments": rent_payments,
            "deposit_entries": deposit_entries,
            "documents": documents,
            "contacts": contacts,
            "property_assignments": property_assignments,
        },
    )


def _get_tenant_for_update(db: Session, realm: Realm, tenant_id: int) -> Tenant:
    # why: serializa mutaciones concurrentes y relee estado antes de validar — #11
    tenant = db.scalar(
        select(Tenant)
        .where(Tenant.id == tenant_id, Tenant.realm_id == realm.id)
        .with_for_update()
        .execution_options(populate_existing=True)
    )
    if tenant is None:
        raise NotFoundError("Inquilino no encontrado.")
    return tenant


def _get_realm_lease(db: Session, realm: Realm, lease_id: int) -> Lease:
    lease = db.get(Lease, lease_id)
    if lease is None or lease.realm_id != realm.id:
        raise NotFoundError("Plantilla de contrato no encontrada.")
    return lease


def _get_realm_property(db: Session, realm: Realm, property_id: int) -> Property:
    property_ = db.get(Property, property_id)
    if property_ is None or property_.realm_id != realm.id:
        raise NotFoundError("Propiedad no encontrada.")
    return property_


def _check_property_overlap(
    db: Session,
    realm: Realm,
    *,
    tenant_id: int | None,
    tenant_begin: date,
    tenant_end: date,
    termination_date: date | None,
    assignments: list[tuple[int, date | None, date | None]],
) -> None:
    if termination_date is not None or not assignments:
        return
    property_ids = list({item[0] for item in assignments})
    db.scalars(
        select(Property)
        .where(Property.realm_id == realm.id, Property.id.in_(property_ids))
        .with_for_update()
    ).all()

    candidate_ranges: dict[int, list[tuple[date, date]]] = {}
    for property_id, entry_date, exit_date in assignments:
        start = entry_date or tenant_begin
        end = exit_date or tenant_end
        candidate_ranges.setdefault(property_id, []).append((start, end))

    query = (
        select(TenantProperty, Tenant)
        .join(Tenant, Tenant.id == TenantProperty.tenant_id)
        .where(
            Tenant.realm_id == realm.id,
            Tenant.termination_date.is_(None),
            TenantProperty.property_id.in_(property_ids),
        )
    )
    if tenant_id is not None:
        query = query.where(Tenant.id != tenant_id)
    for existing_property, existing_tenant in db.execute(query).all():
        existing_start = existing_property.entry_date or existing_tenant.begin_date
        existing_end = existing_property.exit_date or existing_tenant.end_date
        for start, end in candidate_ranges.get(existing_property.property_id, []):
            if start <= existing_end and existing_start <= end:
                raise ConflictError(
                    "La propiedad ya está ocupada por otro inquilino activo.",
                    code="CONFLICT_PROPERTY_OCCUPIED",
                    details={"property_id": existing_property.property_id},
                )


def _touch_properties(
    db: Session,
    realm_id: int,
    property_ids: set[int],
    now: datetime,
) -> None:
    if not property_ids:
        return
    for prop in db.scalars(
        select(Property).where(Property.realm_id == realm_id, Property.id.in_(property_ids))
    ).all():
        prop.updated_at = now


def _conditions(
    realm: Realm,
    *,
    q: str | None,
    status: str | None,
    updated_since: datetime | None,
) -> list[Any]:
    conditions: list[Any] = [Tenant.realm_id == realm.id]
    if status == "active":
        conditions.append(Tenant.termination_date.is_(None))
    elif status == "terminated":
        conditions.append(Tenant.termination_date.is_not(None))
    if q:
        pattern = like_pattern(q)
        conditions.append(
            or_(
                Tenant.name.ilike(pattern, escape=_LIKE_ESCAPE),
                Tenant.reference.ilike(pattern, escape=_LIKE_ESCAPE),
                Tenant.company.ilike(pattern, escape=_LIKE_ESCAPE),
                Tenant.tax_id.ilike(pattern, escape=_LIKE_ESCAPE),
            )
        )
    if updated_since is not None:
        # why: el corte exacto puede saltear filas que commitean tarde — #11
        conditions.append(Tenant.updated_at > overlap_cutoff(updated_since))
    return conditions


def list_tenants(
    db: Session,
    realm: Realm,
    *,
    limit: int,
    offset: int,
    q: str | None = None,
    status: str | None = None,
    updated_since: datetime | None = None,
) -> Page[TenantOut]:
    conditions = _conditions(realm, q=q, status=status, updated_since=updated_since)
    total = db.scalar(select(func.count()).select_from(Tenant).where(*conditions)) or 0
    rows = list(
        db.scalars(
            select(Tenant)
            .where(*conditions)
            .order_by(Tenant.id)
            .limit(limit)
            .offset(offset)
        ).all()
    )
    return Page[TenantOut](
        items=_serialize_tenants(db, rows),
        total=total,
        limit=limit,
        offset=offset,
    )


def create_tenant(
    db: Session,
    realm: Realm,
    payload: TenantCreateIn,
    *,
    idempotency_request: idempotency.IdempotencyRequest | None = None,
    commit: bool = True,
) -> idempotency.IdempotentOutcome:
    lock_realm(db, realm.id)
    if idempotency_request is not None:
        replayed = idempotency.replay(db, realm.id, idempotency_request)
        if replayed is not None:
            return replayed

    lease = _get_realm_lease(db, realm, payload.lease_id)
    for assignment in payload.properties:
        _get_realm_property(db, realm, assignment.property_id)

    _check_property_overlap(
        db,
        realm,
        tenant_id=None,
        tenant_begin=payload.begin_date,
        tenant_end=payload.end_date,
        termination_date=None,
        assignments=[
            (item.property_id, item.entry_date, item.exit_date) for item in payload.properties
        ],
    )

    scalar_data = payload.model_dump(
        exclude={"contacts", "properties"},
    )
    tenant = Tenant(realm_id=realm.id, **scalar_data)
    db.add(tenant)
    try:
        db.flush()
        for contact in payload.contacts:
            db.add(TenantContact(tenant_id=tenant.id, **contact.model_dump()))
        created_properties: list[TenantProperty] = []
        for assignment in payload.properties:
            data = assignment.model_dump(exclude={"expenses"})
            data["expenses"] = _serialize_expenses(assignment.expenses)
            tenant_property = TenantProperty(tenant_id=tenant.id, **data)
            db.add(tenant_property)
            created_properties.append(tenant_property)
        _touch_properties(
            db,
            realm.id,
            {assignment.property_id for assignment in payload.properties},
            datetime.now(UTC),
        )
        db.flush()
        rent_service.sync_tenant_rents(
            db,
            realm,
            tenant,
            lease=lease,
            tenant_properties=created_properties,
        )
        warning = _duplicate_warning(
            db,
            realm,
            name=tenant.name,
            tax_id=tenant.tax_id,
            exclude_id=tenant.id,
        )
        body = (
            to_tenant_out(db, tenant)
            .model_copy(update={"duplicate_warning": warning})
            .model_dump(mode="json")
        )
        if idempotency_request is not None:
            idempotency.record(
                db,
                realm.id,
                idempotency_request,
                status_code=201,
                body=body,
            )
        if commit:
            db.commit()
    except IntegrityError:
        if not commit:
            raise
        db.rollback()
        if idempotency_request is not None:
            replayed = idempotency.replay(db, realm.id, idempotency_request)
            if replayed is not None:
                return replayed
        raise
    return idempotency.IdempotentOutcome(status_code=201, body=body, replayed=False)


def update_tenant(
    db: Session,
    realm: Realm,
    tenant_id: int,
    payload: TenantPatchIn,
    *,
    commit: bool = True,
) -> TenantOut:
    lock_realm(db, realm.id)
    tenant = _get_tenant_for_update(db, realm, tenant_id)
    updates = payload.model_dump(exclude_unset=True)

    lease = _get_realm_lease(db, realm, updates.get("lease_id", tenant.lease_id))
    if "properties" in updates:
        for item in payload.properties or []:
            _get_realm_property(db, realm, item.property_id)

    candidate_begin = updates.get("begin_date", tenant.begin_date)
    candidate_end = updates.get("end_date", tenant.end_date)
    candidate_termination = updates.get("termination_date", tenant.termination_date)

    if candidate_end < candidate_begin:
        raise BadRequestError(
            "end_date no puede ser anterior a begin_date.",
            code="INVALID_DATE_RANGE",
        )

    existing = db.scalars(
        select(TenantProperty)
        .where(TenantProperty.tenant_id == tenant.id)
        .order_by(TenantProperty.id)
    ).all()
    if "properties" in updates:
        assignments = [
            (item.property_id, item.entry_date, item.exit_date)
            for item in (payload.properties or [])
        ]
    else:
        assignments = [
            (item.property_id, item.entry_date, item.exit_date) for item in existing
        ]

    _check_property_overlap(
        db,
        realm,
        tenant_id=tenant.id,
        tenant_begin=candidate_begin,
        tenant_end=candidate_end,
        termination_date=candidate_termination,
        assignments=assignments,
    )
    rent_service.validate_tenant_rent_range(
        db,
        tenant.id,
        candidate_begin,
        candidate_end,
        LeaseTimeRange(lease.time_range),
    )

    for field, value in updates.items():
        if field in {"contacts", "properties"}:
            continue
        setattr(tenant, field, value)

    if "contacts" in updates:
        db.execute(delete(TenantContact).where(TenantContact.tenant_id == tenant.id))
        for contact in payload.contacts or []:
            db.add(TenantContact(tenant_id=tenant.id, **contact.model_dump()))
    if "properties" in updates:
        db.execute(delete(TenantProperty).where(TenantProperty.tenant_id == tenant.id))
        for assignment in payload.properties or []:
            data = assignment.model_dump(exclude={"expenses"})
            data["expenses"] = _serialize_expenses(assignment.expenses)
            db.add(TenantProperty(tenant_id=tenant.id, **data))

    now = datetime.now(UTC)
    tenant.updated_at = now
    if "properties" in updates:
        touched_property_ids = {item.property_id for item in existing} | {
            item.property_id for item in (payload.properties or [])
        }
    elif any(field in updates for field in ("begin_date", "end_date", "termination_date")):
        touched_property_ids = {item.property_id for item in existing}
    else:
        touched_property_ids = set()
    _touch_properties(db, realm.id, touched_property_ids, now)
    db.flush()
    rent_service.sync_tenant_rents(db, realm, tenant)
    result = to_tenant_out(db, tenant)
    if commit:
        db.commit()
        db.refresh(tenant)
        result = to_tenant_out(db, tenant)
    warning = _duplicate_warning(
        db,
        realm,
        name=result.name,
        tax_id=result.tax_id,
        exclude_id=tenant.id,
    )
    return result.model_copy(update={"duplicate_warning": warning})


def delete_tenant(
    db: Session,
    realm: Realm,
    tenant_id: int,
    *,
    commit: bool = True,
) -> None:
    lock_realm(db, realm.id)
    tenant = _get_tenant_for_update(db, realm, tenant_id)
    has_deposits = (
        db.scalar(
            select(func.count())
            .select_from(SecurityDepositEntry)
            .where(SecurityDepositEntry.tenant_id == tenant.id)
        )
        or 0
    )
    if has_deposits:
        raise ConflictError(
            "El inquilino tiene movimientos de depósito registrados.",
            code="CONFLICT_TENANT_HAS_DEPOSITS",
        )
    if rent_service.tenant_has_rent_payments(db, tenant.id):
        raise ConflictError(
            "El inquilino tiene pagos de alquiler registrados.",
            code="CONFLICT_TENANT_HAS_PAYMENTS",
        )
    affected_property_ids = set(
        db.scalars(
            select(TenantProperty.property_id).where(TenantProperty.tenant_id == tenant.id)
        ).all()
    )
    record_tombstone(db, realm.id, "tenant", tenant.id)
    rent_service.delete_tenant_rents(db, realm.id, tenant.id)
    db.execute(delete(TenantContact).where(TenantContact.tenant_id == tenant.id))
    db.execute(delete(TenantProperty).where(TenantProperty.tenant_id == tenant.id))
    db.delete(tenant)
    _touch_properties(db, realm.id, affected_property_ids, datetime.now(UTC))
    if commit:
        db.commit()
    else:
        db.flush()


def create_deposit(
    db: Session,
    realm: Realm,
    tenant_id: int,
    payload: SecurityDepositCreateIn,
    *,
    idempotency_request: idempotency.IdempotencyRequest | None = None,
) -> SecurityDepositOut:
    lock_realm(db, realm.id)
    tenant = _get_tenant_for_update(db, realm, tenant_id)
    if idempotency_request is not None:
        replayed = idempotency.replay(db, realm.id, idempotency_request)
        if replayed is not None:
            return SecurityDepositOut.model_validate(replayed.body)
    deposits = list(
        db.scalars(
            select(SecurityDepositEntry)
            .where(SecurityDepositEntry.tenant_id == tenant.id)
            .order_by(SecurityDepositEntry.id)
        ).all()
    )
    if payload.kind == SecurityDepositKind.REFUND:
        balance = _deposit_balance(deposits)
        if payload.amount > balance:
            raise ConflictError(
                "La devolución excede el saldo del depósito en garantía.",
                code="DEPOSIT_REFUND_EXCEEDS_BALANCE",
                details={"balance": decimal_to_string(balance)},
            )
    resolved = billing.resolve_payment_method(
        db,
        realm,
        payment_type=payload.payment_type,
        payment_method=payload.payment_method,
    )
    entry = SecurityDepositEntry(
        tenant_id=tenant.id,
        kind=payload.kind,
        amount=payload.amount,
        date=payload.date,
        payment_type=resolved.payment_type,
        payment_method=resolved.code,
        payment_method_label=resolved.label,
        reference=payload.reference,
    )
    db.add(entry)
    db.flush()
    tenant.updated_at = datetime.now(UTC)
    body = SecurityDepositOut.model_validate(entry).model_dump(mode="json")
    if idempotency_request is not None:
        idempotency.record(
            db,
            realm.id,
            idempotency_request,
            status_code=201,
            body=body,
        )
    db.commit()
    db.refresh(entry)
    return SecurityDepositOut.model_validate(entry)


def _add_months(value: date, months: int) -> date:
    total = value.year * 12 + (value.month - 1) + months
    year, month_index = divmod(total, 12)
    month = month_index + 1
    day = min(value.day, calendar.monthrange(year, month)[1])
    return date(year, month, day)


def _extend_end_date(current: date, number_of_terms: int, time_range: LeaseTimeRange) -> date:
    if time_range == LeaseTimeRange.HOURS:
        return current + timedelta(hours=number_of_terms)
    if time_range == LeaseTimeRange.DAYS:
        return current + timedelta(days=number_of_terms)
    if time_range == LeaseTimeRange.WEEKS:
        return current + timedelta(weeks=number_of_terms)
    if time_range == LeaseTimeRange.MONTHS:
        return _add_months(current, number_of_terms)
    return _add_months(current, number_of_terms * 12)


def renew_tenant(
    db: Session,
    realm: Realm,
    tenant_id: int,
    *,
    idempotency_request: idempotency.IdempotencyRequest | None = None,
) -> idempotency.IdempotentOutcome:
    lock_realm(db, realm.id)
    tenant = _get_tenant_for_update(db, realm, tenant_id)
    if idempotency_request is not None:
        replayed = idempotency.replay(db, realm.id, idempotency_request)
        if replayed is not None:
            return replayed
    if tenant.termination_date is not None:
        raise ConflictError(
            "No se puede renovar un contrato terminado.",
            code="TENANT_TERMINATED",
        )
    lease = db.get(Lease, tenant.lease_id)
    if lease is None or lease.realm_id != realm.id:
        raise NotFoundError("Plantilla de contrato no encontrada.")
    time_range = LeaseTimeRange(lease.time_range)
    proposed_end = _extend_end_date(tenant.end_date, lease.number_of_terms, time_range)
    if time_range == LeaseTimeRange.HOURS and proposed_end < tenant.end_date + timedelta(days=1):
        raise BadRequestError(
            "La renovación debe extender la fecha de fin al menos un día completo.",
            code="INVALID_RENEWAL_TERM",
        )
    existing = db.scalars(
        select(TenantProperty)
        .where(TenantProperty.tenant_id == tenant.id)
        .order_by(TenantProperty.id)
    ).all()
    assignments = [
        (item.property_id, item.entry_date, item.exit_date) for item in existing
    ]
    _check_property_overlap(
        db,
        realm,
        tenant_id=tenant.id,
        tenant_begin=tenant.begin_date,
        tenant_end=proposed_end,
        termination_date=tenant.termination_date,
        assignments=assignments,
    )
    tenant.end_date = proposed_end
    tenant.renewal_count += 1
    now = datetime.now(UTC)
    tenant.last_renewed_at = now
    tenant.updated_at = now
    _touch_properties(db, realm.id, {item.property_id for item in existing}, now)
    db.flush()
    rent_service.sync_tenant_rents(
        db,
        realm,
        tenant,
        lease=lease,
        tenant_properties=existing,
    )
    body = to_tenant_out(db, tenant).model_dump(mode="json")
    if idempotency_request is not None:
        idempotency.record(
            db,
            realm.id,
            idempotency_request,
            status_code=200,
            body=body,
        )
    db.commit()
    db.refresh(tenant)
    if idempotency_request is not None:
        return idempotency.IdempotentOutcome(status_code=200, body=body, replayed=False)
    return idempotency.IdempotentOutcome(
        status_code=200,
        body=to_tenant_out(db, tenant).model_dump(mode="json"),
        replayed=False,
    )


def terminate_tenant(
    db: Session,
    realm: Realm,
    tenant_id: int,
    payload: TenantTerminateIn,
    *,
    idempotency_request: idempotency.IdempotencyRequest,
) -> idempotency.IdempotentOutcome:
    lock_realm(db, realm.id)
    tenant = _get_tenant_for_update(db, realm, tenant_id)
    replayed = idempotency.replay(db, realm.id, idempotency_request)
    if replayed is not None:
        return replayed

    if tenant.termination_date is not None:
        raise ConflictError(
            "El contrato ya fue terminado.",
            code="TENANT_TERMINATED",
        )
    if payload.termination_date < tenant.begin_date:
        raise UnprocessableEntityError(
            "termination_date no puede ser anterior a begin_date.",
            code="INVALID_DATE_RANGE",
        )

    deposits = list(
        db.scalars(
            select(SecurityDepositEntry)
            .where(SecurityDepositEntry.tenant_id == tenant.id)
            .order_by(SecurityDepositEntry.id)
        ).all()
    )
    refund_amount = (
        quantize(payload.refund_deposit_amount)
        if payload.refund_deposit_amount is not None
        else ZERO
    )
    if refund_amount > ZERO:
        current_balance = _deposit_balance(deposits)
        if refund_amount > current_balance:
            raise ConflictError(
                "La devolución excede el saldo del depósito en garantía.",
                code="DEPOSIT_REFUND_EXCEEDS_BALANCE",
                details={"balance": decimal_to_string(current_balance)},
            )

    now = datetime.now(UTC)
    try:
        tenant.termination_date = payload.termination_date
        tenant.updated_at = now

        if refund_amount > ZERO:
            refund_type = payload.refund_payment_type or PaymentType.OTHER
            refund_entry = SecurityDepositEntry(
                tenant_id=tenant.id,
                kind=SecurityDepositKind.REFUND,
                amount=refund_amount,
                date=payload.termination_date,
                payment_type=refund_type,
                payment_method=refund_type.value,
                payment_method_label=billing.STANDARD_PAYMENT_LABELS.get(
                    refund_type.value,
                    refund_type.value,
                ),
                reference=payload.refund_reference,
            )
            db.add(refund_entry)
            deposits.append(refund_entry)

        assignments = list(
            db.scalars(
                select(TenantProperty)
                .where(TenantProperty.tenant_id == tenant.id)
                .order_by(TenantProperty.id)
            ).all()
        )
        released_assignments: list[TenantProperty] = []
        for item in assignments:
            if item.exit_date is None or item.exit_date > payload.termination_date:
                item.exit_date = payload.termination_date
                item.updated_at = now
                released_assignments.append(item)
            elif item.exit_date == payload.termination_date:
                released_assignments.append(item)

        _touch_properties(
            db,
            realm.id,
            {item.property_id for item in assignments},
            now,
        )

        db.flush()
        final_rent_balance, closed_count, recalculated_count = (
            rent_service.close_and_recalculate_for_termination(
                db,
                realm,
                tenant,
                payload.termination_date,
                now,
            )
        )

        deposit_received = quantize(
            sum(
                (entry.amount for entry in deposits if entry.kind == SecurityDepositKind.ENTRY),
                ZERO,
            )
        )
        deposit_refunded = quantize(
            sum(
                (entry.amount for entry in deposits if entry.kind == SecurityDepositKind.REFUND),
                ZERO,
            )
        )
        deposit_net = quantize(deposit_received - deposit_refunded)
        net_settlement = quantize(final_rent_balance - deposit_net)

        released_prop_ids = [item.property_id for item in released_assignments]
        prop_names: dict[int, str] = {}
        if released_prop_ids:
            for prop_id, prop_name in db.execute(
                select(Property.id, Property.name).where(Property.id.in_(released_prop_ids))
            ).all():
                prop_names[prop_id] = prop_name
        still_occupied = occupied_property_ids(db, realm, released_prop_ids)

        termination_out = TenantTerminationOut(
            tenant=to_tenant_out(db, tenant),
            settlement=TerminationSettlementOut(
                termination_date=payload.termination_date,
                final_rent_balance=final_rent_balance,
                deposit_received=deposit_received,
                deposit_refunded=deposit_refunded,
                deposit_net=deposit_net,
                net_settlement=net_settlement,
                closed_future_rents_count=closed_count,
                recalculated_rents_count=recalculated_count,
                notes=payload.notes,
            ),
            released_properties=[
                ReleasedPropertyOut(
                    property_id=item.property_id,
                    property_name=prop_names.get(
                        item.property_id,
                        f"Propiedad #{item.property_id}",
                    ),
                    entry_date=item.entry_date,
                    exit_date=item.exit_date or payload.termination_date,
                    status="occupied" if item.property_id in still_occupied else "vacant",
                )
                for item in released_assignments
            ],
        )
        body = termination_out.model_dump(mode="json")
        idempotency.record(
            db,
            realm.id,
            idempotency_request,
            status_code=200,
            body=body,
        )
        db.commit()
    except IntegrityError:
        db.rollback()
        replayed = idempotency.replay(db, realm.id, idempotency_request)
        if replayed is not None:
            return replayed
        raise

    return idempotency.IdempotentOutcome(status_code=200, body=body, replayed=False)
