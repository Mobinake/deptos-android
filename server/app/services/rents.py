from collections.abc import Sequence
from datetime import UTC, date, datetime
from decimal import Decimal
from typing import Any
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from sqlalchemy import delete, func, or_, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.core.errors import ConflictError, DomainError, NotFoundError
from app.models.lease import Lease, LeaseTimeRange
from app.models.property import Property
from app.models.realm import Realm
from app.models.rent import (
    Rent,
    RentLineItem,
    RentLineKind,
    RentLineSource,
    RentPayment,
    RentStatus,
)
from app.models.tenant import Tenant, TenantProperty
from app.schemas.rent import (
    MonthlyRentsOut,
    RentAdjustmentItemIn,
    RentAdjustmentsIn,
    RentDetailOut,
    RentLineItemOut,
    RentMonthTotalsOut,
    RentPaymentOut,
    RentPaymentsCreateIn,
    RentSummaryOut,
    RentTotalOut,
    TenantRentsOut,
)
from app.services import billing, idempotency
from app.services.querying import lock_realm
from app.services.rent_engine import (
    ZERO,
    ComputedRent,
    ContractBillingInput,
    ExpenseInput,
    LineItemInput,
    PaymentInput,
    PropertyAssignmentInput,
    TermSpec,
    compute_period_rent,
    compute_rent_status,
    generate_term_specs,
    quantize,
    to_decimal,
)
from app.services.tombstones import record_tombstone


def _realm_today(realm: Realm) -> date:
    try:
        tz = ZoneInfo(realm.timezone)
    except (ZoneInfoNotFoundError, ValueError):
        tz = UTC
    return datetime.now(tz).date()


def _parse_optional_date(raw: Any) -> date | None:
    if raw is None or isinstance(raw, date):
        return raw
    if isinstance(raw, str) and raw.strip():
        return date.fromisoformat(raw.strip())
    return None


def _build_contract_input(
    db: Session,
    tenant: Tenant,
    tenant_properties: Sequence[TenantProperty] | None = None,
) -> ContractBillingInput:
    assignments = (
        list(tenant_properties)
        if tenant_properties is not None
        else list(
            db.scalars(
                select(TenantProperty)
                .where(TenantProperty.tenant_id == tenant.id)
                .order_by(TenantProperty.id)
            ).all()
        )
    )
    property_ids = list({item.property_id for item in assignments})
    property_names: dict[int, str] = {}
    if property_ids:
        for prop_id, prop_name in db.execute(
            select(Property.id, Property.name).where(Property.id.in_(property_ids))
        ).all():
            property_names[prop_id] = prop_name

    parsed_assignments: list[PropertyAssignmentInput] = []
    for item in assignments:
        expenses: list[ExpenseInput] = []
        for raw_exp in item.expenses or []:
            expenses.append(
                ExpenseInput(
                    title=str(raw_exp.get("title", "")),
                    amount=to_decimal(str(raw_exp.get("amount", "0"))),
                    begin_date=_parse_optional_date(raw_exp.get("begin_date")),
                    end_date=_parse_optional_date(raw_exp.get("end_date")),
                )
            )
        fallback_name = f"Propiedad #{item.property_id}"
        parsed_assignments.append(
            PropertyAssignmentInput(
                property_id=item.property_id,
                property_name=property_names.get(item.property_id, fallback_name),
                rent=quantize(item.rent),
                entry_date=item.entry_date,
                exit_date=item.exit_date,
                expenses=tuple(expenses),
            )
        )

    return ContractBillingInput(
        begin_date=tenant.begin_date,
        end_date=tenant.end_date,
        is_vat=tenant.is_vat,
        vat_ratio=quantize(tenant.vat_ratio),
        discount=quantize(tenant.discount),
        assignments=tuple(parsed_assignments),
    )


def _load_manual_items_and_payments(
    db: Session,
    tenant_id: int,
) -> tuple[dict[int, list[LineItemInput]], dict[int, list[PaymentInput]]]:
    rent_ids_subq = select(Rent.id).where(Rent.tenant_id == tenant_id)
    manual_items: dict[int, list[LineItemInput]] = {}
    for row in db.scalars(
        select(RentLineItem)
        .where(
            RentLineItem.rent_id.in_(rent_ids_subq),
            RentLineItem.source == RentLineSource.MANUAL,
            RentLineItem.kind != RentLineKind.VAT,
        )
        .order_by(RentLineItem.id)
    ).all():
        manual_items.setdefault(row.rent_id, []).append(
            LineItemInput(
                kind=row.kind,
                source=row.source,
                description=row.description,
                amount=quantize(row.amount),
                property_id=row.property_id,
            )
        )

    payments: dict[int, list[PaymentInput]] = {}
    for row in db.scalars(
        select(RentPayment)
        .where(RentPayment.rent_id.in_(rent_ids_subq))
        .order_by(RentPayment.date, RentPayment.id)
    ).all():
        payments.setdefault(row.rent_id, []).append(PaymentInput(amount=quantize(row.amount)))

    return manual_items, payments


def _apply_computed_to_rent(rent: Rent, computed: ComputedRent, now: datetime) -> bool:
    changed = (
        rent.period_start != computed.period_start
        or rent.period_end != computed.period_end
        or rent.due_date != computed.due_date
        or quantize(rent.pre_tax_amount) != computed.pre_tax_amount
        or quantize(rent.charges) != computed.charges_total
        or quantize(rent.debts) != computed.debts_total
        or quantize(rent.discount) != computed.discount_total
        or quantize(rent.vat) != computed.vat_total
        or quantize(rent.balance) != computed.balance
        or quantize(rent.grand_total) != computed.grand_total
        or quantize(rent.payment) != computed.payment_total
        or rent.status != computed.status
    )
    rent.period_start = computed.period_start
    rent.period_end = computed.period_end
    rent.due_date = computed.due_date
    rent.pre_tax_amount = computed.pre_tax_amount
    rent.charges = computed.charges_total
    rent.debts = computed.debts_total
    rent.discount = computed.discount_total
    rent.vat = computed.vat_total
    rent.balance = computed.balance
    rent.grand_total = computed.grand_total
    rent.payment = computed.payment_total
    rent.status = computed.status
    if changed:
        rent.updated_at = now
    return changed


def _line_items_for_computed(
    rent_id: int,
    computed: ComputedRent,
    now: datetime,
) -> list[RentLineItem]:
    items: list[RentLineItem] = []
    for item in (
        *computed.pre_tax_amounts,
        *computed.charges,
        *computed.discounts,
        *computed.vats,
    ):
        # Los ítems manuales no-VAT ya existen persistidos en rent_line_items.
        if item.source == RentLineSource.MANUAL and item.kind != RentLineKind.VAT:
            continue
        items.append(
            RentLineItem(
                rent_id=rent_id,
                kind=item.kind,
                source=item.source,
                description=item.description,
                amount=item.amount,
                property_id=item.property_id,
                created_at=now,
            )
        )
    return items


def _paid_terms_in_rent_ids(db: Session, rent_ids: Sequence[int]) -> list[int]:
    if not rent_ids:
        return []
    return list(
        db.scalars(
            select(Rent.term)
            .join(RentPayment, RentPayment.rent_id == Rent.id)
            .where(Rent.id.in_(rent_ids))
            .distinct()
            .order_by(Rent.term)
        ).all()
    )


def validate_tenant_rent_range(
    db: Session,
    tenant_id: int,
    begin_date: date,
    end_date: date,
    time_range: LeaseTimeRange,
) -> None:
    specs_terms = {spec.term for spec in generate_term_specs(begin_date, end_date, time_range)}
    removed_ids = list(
        db.scalars(
            select(Rent.id).where(
                Rent.tenant_id == tenant_id,
                Rent.term.not_in(specs_terms) if specs_terms else True,
            )
        ).all()
    )
    paid_terms = _paid_terms_in_rent_ids(db, removed_ids)
    if paid_terms:
        raise ConflictError(
            "No se pueden eliminar períodos que ya tienen pagos registrados.",
            code="CONFLICT_RENT_HAS_PAYMENTS",
            details={"terms": paid_terms},
        )


def sync_tenant_rents(
    db: Session,
    realm: Realm,
    tenant: Tenant,
    *,
    lease: Lease | None = None,
    tenant_properties: Sequence[TenantProperty] | None = None,
) -> list[Rent]:
    if lease is None:
        lease = db.get(Lease, tenant.lease_id)
        if lease is None or lease.realm_id != realm.id:
            raise NotFoundError("Plantilla de contrato no encontrada.")

    specs = generate_term_specs(
        tenant.begin_date,
        tenant.end_date,
        LeaseTimeRange(lease.time_range),
    )
    specs_by_term = {spec.term: spec for spec in specs}
    existing_rents = list(
        db.scalars(
            select(Rent).where(Rent.tenant_id == tenant.id).order_by(Rent.term)
        ).all()
    )
    existing_by_term = {rent.term: rent for rent in existing_rents}

    removed_rents = [rent for rent in existing_rents if rent.term not in specs_by_term]
    if removed_rents:
        removed_ids = [rent.id for rent in removed_rents]
        paid_terms = _paid_terms_in_rent_ids(db, removed_ids)
        if paid_terms:
            raise ConflictError(
                "No se pueden eliminar períodos que ya tienen pagos registrados.",
                code="CONFLICT_RENT_HAS_PAYMENTS",
                details={"terms": paid_terms},
            )
        for removed in removed_rents:
            record_tombstone(db, realm.id, "rent", removed.id)
        db.execute(delete(RentLineItem).where(RentLineItem.rent_id.in_(removed_ids)))
        db.execute(delete(Rent).where(Rent.id.in_(removed_ids)))

    now = datetime.now(UTC)
    ordered_rents: list[Rent] = []
    created_any = False
    for spec in specs:
        rent = existing_by_term.get(spec.term)
        if rent is None:
            rent = Rent(
                realm_id=realm.id,
                tenant_id=tenant.id,
                term=spec.term,
                period_start=spec.period_start,
                period_end=spec.period_end,
                due_date=spec.due_date,
                created_at=now,
                updated_at=now,
            )
            db.add(rent)
            created_any = True
        ordered_rents.append(rent)

    if created_any:
        db.flush()

    if not ordered_rents:
        return []

    contract_input = _build_contract_input(db, tenant, tenant_properties=tenant_properties)
    manual_items_map, payments_map = _load_manual_items_and_payments(db, tenant.id)
    today = _realm_today(realm)

    rent_ids_subq = select(Rent.id).where(Rent.tenant_id == tenant.id)
    db.execute(
        delete(RentLineItem).where(
            RentLineItem.rent_id.in_(rent_ids_subq),
            or_(
                RentLineItem.source == RentLineSource.CONTRACT,
                RentLineItem.kind == RentLineKind.VAT,
            ),
        )
    )

    new_line_items: list[RentLineItem] = []
    prev_balance = ZERO
    for rent in ordered_rents:
        spec = specs_by_term[rent.term]
        computed = compute_period_rent(
            spec,
            contract_input,
            manual_items_map.get(rent.id, ()),
            payments_map.get(rent.id, ()),
            prev_balance,
            today,
        )
        _apply_computed_to_rent(rent, computed, now)
        new_line_items.extend(_line_items_for_computed(rent.id, computed, now))
        prev_balance = quantize(computed.grand_total - computed.payment_total)

    if new_line_items:
        db.add_all(new_line_items)
    db.flush()
    return ordered_rents


def recalculate_from_term(
    db: Session,
    realm: Realm,
    tenant: Tenant,
    from_term: int,
    *,
    force_touch_term: int | None = None,
) -> list[Rent]:
    ordered_rents = list(
        db.scalars(
            select(Rent).where(Rent.tenant_id == tenant.id).order_by(Rent.term)
        ).all()
    )
    if not ordered_rents:
        return []

    start_idx = next(
        (idx for idx, rent in enumerate(ordered_rents) if rent.term >= from_term),
        None,
    )
    if start_idx is None:
        return []

    contract_input = _build_contract_input(db, tenant)
    manual_items_map, payments_map = _load_manual_items_and_payments(db, tenant.id)
    today = _realm_today(realm)
    now = datetime.now(UTC)

    affected_rents = ordered_rents[start_idx:]
    affected_ids = [rent.id for rent in affected_rents]
    db.execute(
        delete(RentLineItem).where(
            RentLineItem.rent_id.in_(affected_ids),
            or_(
                RentLineItem.source == RentLineSource.CONTRACT,
                RentLineItem.kind == RentLineKind.VAT,
            ),
        )
    )

    prev_balance = ZERO
    if start_idx > 0:
        prev_rent = ordered_rents[start_idx - 1]
        prev_balance = quantize(prev_rent.grand_total - prev_rent.payment)

    new_line_items: list[RentLineItem] = []
    for rent in affected_rents:
        spec = TermSpec(
            term=rent.term,
            period_start=rent.period_start,
            period_end=rent.period_end,
            due_date=rent.due_date,
        )
        computed = compute_period_rent(
            spec,
            contract_input,
            manual_items_map.get(rent.id, ()),
            payments_map.get(rent.id, ()),
            prev_balance,
            today,
        )
        _apply_computed_to_rent(rent, computed, now)
        if force_touch_term is not None and rent.term == force_touch_term:
            rent.updated_at = now
        new_line_items.extend(_line_items_for_computed(rent.id, computed, now))
        prev_balance = quantize(computed.grand_total - computed.payment_total)

    if new_line_items:
        db.add_all(new_line_items)
    db.flush()
    return affected_rents


def _get_tenant_for_realm(db: Session, realm: Realm, tenant_id: int) -> Tenant:
    tenant = db.get(Tenant, tenant_id)
    if tenant is None or tenant.realm_id != realm.id:
        raise NotFoundError("Inquilino no encontrado.")
    return tenant


def _get_tenant_for_update(db: Session, realm: Realm, tenant_id: int) -> Tenant:
    tenant = db.scalar(
        select(Tenant)
        .where(Tenant.id == tenant_id, Tenant.realm_id == realm.id)
        .with_for_update()
        .execution_options(populate_existing=True)
    )
    if tenant is None:
        raise NotFoundError("Inquilino no encontrado.")
    return tenant


def to_rent_summary_out(rent: Rent, tenant_name: str, today: date) -> RentSummaryOut:
    grand_total = quantize(rent.grand_total)
    payment = quantize(rent.payment)
    effective_status = compute_rent_status(grand_total, payment, rent.due_date, today)
    return RentSummaryOut(
        id=rent.id,
        tenant_id=rent.tenant_id,
        tenant_name=tenant_name,
        term=rent.term,
        period_start=rent.period_start,
        period_end=rent.period_end,
        due_date=rent.due_date,
        pre_tax_amount=quantize(rent.pre_tax_amount),
        charges=quantize(rent.charges),
        debts=quantize(rent.debts),
        discount=quantize(rent.discount),
        vat=quantize(rent.vat),
        balance=quantize(rent.balance),
        grand_total=grand_total,
        payment=payment,
        remaining=quantize(grand_total - payment),
        status=effective_status,
        created_at=rent.created_at,
        updated_at=rent.updated_at,
    )


def serialize_rents(db: Session, realm: Realm, rents: Sequence[Rent]) -> list[RentSummaryOut]:
    if not rents:
        return []
    tenant_ids = list({rent.tenant_id for rent in rents})
    tenant_names = {
        tenant_id: name
        for tenant_id, name in db.execute(
            select(Tenant.id, Tenant.name).where(Tenant.id.in_(tenant_ids))
        ).all()
    }
    today = _realm_today(realm)
    return [
        to_rent_summary_out(rent, tenant_names.get(rent.tenant_id, ""), today)
        for rent in rents
    ]


def list_monthly_rents(
    db: Session,
    realm: Realm,
    *,
    year: int,
    month: int,
    status: RentStatus | None = None,
) -> MonthlyRentsOut:
    term_start = year * 1_000_000 + month * 10_000 + 100
    term_end = year * 1_000_000 + month * 10_000 + 3123
    rows = db.execute(
        select(Rent, Tenant.name)
        .join(Tenant, Tenant.id == Rent.tenant_id)
        .where(
            Rent.realm_id == realm.id,
            Rent.term >= term_start,
            Rent.term <= term_end,
        )
        .order_by(Rent.term, Tenant.name, Rent.id)
    ).all()

    today = _realm_today(realm)
    items: list[RentSummaryOut] = []
    for rent, tenant_name in rows:
        summary = to_rent_summary_out(rent, tenant_name, today)
        if status is not None and summary.status != status:
            continue
        items.append(summary)

    totals = RentMonthTotalsOut(
        count=len(items),
        paid_count=sum(1 for item in items if item.status == RentStatus.PAID),
        partially_paid_count=sum(
            1 for item in items if item.status == RentStatus.PARTIALLY_PAID
        ),
        unpaid_count=sum(1 for item in items if item.status == RentStatus.UNPAID),
        not_due_count=sum(1 for item in items if item.status == RentStatus.NOT_DUE),
        pre_tax_amount=quantize(sum((item.pre_tax_amount for item in items), ZERO)),
        charges=quantize(sum((item.charges for item in items), ZERO)),
        debts=quantize(sum((item.debts for item in items), ZERO)),
        discount=quantize(sum((item.discount for item in items), ZERO)),
        vat=quantize(sum((item.vat for item in items), ZERO)),
        balance=quantize(sum((item.balance for item in items), ZERO)),
        grand_total=quantize(sum((item.grand_total for item in items), ZERO)),
        payment=quantize(sum((item.payment for item in items), ZERO)),
        remaining=quantize(sum((item.remaining for item in items), ZERO)),
    )
    return MonthlyRentsOut(year=year, month=month, items=items, totals=totals)


def list_tenant_rents(db: Session, realm: Realm, tenant_id: int) -> TenantRentsOut:
    tenant = _get_tenant_for_realm(db, realm, tenant_id)
    rents = list(
        db.scalars(
            select(Rent)
            .where(Rent.tenant_id == tenant.id, Rent.realm_id == realm.id)
            .order_by(Rent.term)
        ).all()
    )
    today = _realm_today(realm)
    return TenantRentsOut(
        tenant_id=tenant.id,
        tenant_name=tenant.name,
        items=[to_rent_summary_out(rent, tenant.name, today) for rent in rents],
    )


def _build_rent_detail(
    db: Session,
    realm: Realm,
    tenant: Tenant,
    rent: Rent,
) -> RentDetailOut:
    line_items = list(
        db.scalars(
            select(RentLineItem)
            .where(RentLineItem.rent_id == rent.id)
            .order_by(RentLineItem.id)
        ).all()
    )
    payments = list(
        db.scalars(
            select(RentPayment)
            .where(RentPayment.rent_id == rent.id)
            .order_by(RentPayment.date, RentPayment.id)
        ).all()
    )

    grouped: dict[RentLineKind, list[RentLineItemOut]] = {
        RentLineKind.PRE_TAX: [],
        RentLineKind.CHARGE: [],
        RentLineKind.DEBT: [],
        RentLineKind.DISCOUNT: [],
        RentLineKind.VAT: [],
    }
    for item in line_items:
        grouped[item.kind].append(RentLineItemOut.model_validate(item))

    grand_total = quantize(rent.grand_total)
    payment_total = quantize(rent.payment)
    today = _realm_today(realm)
    effective_status = compute_rent_status(grand_total, payment_total, rent.due_date, today)

    return RentDetailOut(
        id=rent.id,
        tenant_id=tenant.id,
        tenant_name=tenant.name,
        term=rent.term,
        period_start=rent.period_start,
        period_end=rent.period_end,
        due_date=rent.due_date,
        status=effective_status,
        pre_tax_amounts=grouped[RentLineKind.PRE_TAX],
        charges=grouped[RentLineKind.CHARGE],
        debts=grouped[RentLineKind.DEBT],
        discounts=grouped[RentLineKind.DISCOUNT],
        vats=grouped[RentLineKind.VAT],
        payments=[RentPaymentOut.model_validate(p) for p in payments],
        total=RentTotalOut(
            pre_tax_amount=quantize(rent.pre_tax_amount),
            charges=quantize(rent.charges),
            debts=quantize(rent.debts),
            discount=quantize(rent.discount),
            vat=quantize(rent.vat),
            balance=quantize(rent.balance),
            grand_total=grand_total,
            payment=payment_total,
            remaining=quantize(grand_total - payment_total),
        ),
        created_at=rent.created_at,
        updated_at=rent.updated_at,
    )


def get_rent_detail(db: Session, realm: Realm, tenant_id: int, term: int) -> RentDetailOut:
    tenant = _get_tenant_for_realm(db, realm, tenant_id)
    rent = db.scalar(
        select(Rent).where(
            Rent.tenant_id == tenant.id,
            Rent.realm_id == realm.id,
            Rent.term == term,
        )
    )
    if rent is None:
        raise NotFoundError("Período de alquiler no encontrado.")
    return _build_rent_detail(db, realm, tenant, rent)


def record_payments(
    db: Session,
    realm: Realm,
    tenant_id: int,
    term: int,
    payload: RentPaymentsCreateIn,
    *,
    idempotency_request: idempotency.IdempotencyRequest,
) -> idempotency.IdempotentOutcome:
    lock_realm(db, realm.id)
    tenant = _get_tenant_for_update(db, realm, tenant_id)
    replayed = idempotency.replay(db, realm.id, idempotency_request)
    if replayed is not None:
        return replayed

    rent = db.scalar(
        select(Rent).where(
            Rent.tenant_id == tenant.id,
            Rent.realm_id == realm.id,
            Rent.term == term,
        )
    )
    if rent is None:
        raise NotFoundError("Período de alquiler no encontrado.")

    try:
        for item in payload.payments:
            billing.validate_receipt_date(db, realm, item.date)
        resolved_payments = [
            (
                item,
                billing.resolve_payment_method(
                    db,
                    realm,
                    payment_type=item.payment_type,
                    payment_method=item.payment_method,
                ),
            )
            for item in payload.payments
        ]
        for item, resolved in resolved_payments:
            receipt = billing.assign_receipt_number(db, realm, item.date)
            db.add(
                RentPayment(
                    rent_id=rent.id,
                    date=item.date,
                    amount=quantize(item.amount),
                    payment_type=resolved.payment_type,
                    payment_method=resolved.code,
                    payment_method_label=resolved.label,
                    receipt_series_id=receipt.series_id if receipt is not None else None,
                    receipt_number=receipt.number if receipt is not None else None,
                    receipt_prefix=receipt.prefix if receipt is not None else None,
                    reference=item.reference,
                )
            )
        db.flush()
        recalculate_from_term(db, realm, tenant, term, force_touch_term=term)
        db.refresh(rent)
        body = _build_rent_detail(db, realm, tenant, rent).model_dump(mode="json")
        idempotency.record(
            db,
            realm.id,
            idempotency_request,
            status_code=201,
            body=body,
        )
        db.commit()
    except DomainError:
        db.rollback()
        raise
    except IntegrityError:
        db.rollback()
        replayed = idempotency.replay(db, realm.id, idempotency_request)
        if replayed is not None:
            return replayed
        raise

    return idempotency.IdempotentOutcome(status_code=201, body=body, replayed=False)


def _validate_adjustment_properties(
    db: Session,
    realm: Realm,
    items: Sequence[RentAdjustmentItemIn],
) -> None:
    property_ids = {item.property_id for item in items if item.property_id is not None}
    if not property_ids:
        return
    found = set(
        db.scalars(
            select(Property.id).where(
                Property.realm_id == realm.id,
                Property.id.in_(property_ids),
            )
        ).all()
    )
    if found != property_ids:
        raise NotFoundError("Propiedad no encontrada.")


def _replace_manual_adjustments(
    db: Session,
    rent_id: int,
    kind: RentLineKind,
    items: Sequence[RentAdjustmentItemIn],
    now: datetime,
) -> None:
    db.execute(
        delete(RentLineItem).where(
            RentLineItem.rent_id == rent_id,
            RentLineItem.source == RentLineSource.MANUAL,
            RentLineItem.kind == kind,
        )
    )
    for item in items:
        db.add(
            RentLineItem(
                rent_id=rent_id,
                kind=kind,
                source=RentLineSource.MANUAL,
                description=item.description,
                amount=quantize(item.amount),
                property_id=item.property_id,
                created_at=now,
            )
        )


def adjust_rent_period(
    db: Session,
    realm: Realm,
    tenant_id: int,
    term: int,
    payload: RentAdjustmentsIn,
    *,
    idempotency_request: idempotency.IdempotencyRequest,
) -> idempotency.IdempotentOutcome:
    lock_realm(db, realm.id)
    tenant = _get_tenant_for_update(db, realm, tenant_id)
    replayed = idempotency.replay(db, realm.id, idempotency_request)
    if replayed is not None:
        return replayed

    rent = db.scalar(
        select(Rent).where(
            Rent.tenant_id == tenant.id,
            Rent.realm_id == realm.id,
            Rent.term == term,
        )
    )
    if rent is None:
        raise NotFoundError("Período de alquiler no encontrado.")

    all_items: list[RentAdjustmentItemIn] = []
    if payload.debts is not None:
        all_items.extend(payload.debts)
    if payload.discounts is not None:
        all_items.extend(payload.discounts)
    _validate_adjustment_properties(db, realm, all_items)

    now = datetime.now(UTC)
    try:
        if payload.debts is not None:
            _replace_manual_adjustments(db, rent.id, RentLineKind.DEBT, payload.debts, now)
        if payload.discounts is not None:
            _replace_manual_adjustments(
                db, rent.id, RentLineKind.DISCOUNT, payload.discounts, now
            )
        db.flush()
        recalculate_from_term(db, realm, tenant, term, force_touch_term=term)
        db.refresh(rent)
        body = _build_rent_detail(db, realm, tenant, rent).model_dump(mode="json")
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


def close_and_recalculate_for_termination(
    db: Session,
    realm: Realm,
    tenant: Tenant,
    termination_date: date,
    now: datetime,
) -> tuple[Decimal, int, int]:
    existing_rents = list(
        db.scalars(
            select(Rent)
            .where(Rent.tenant_id == tenant.id, Rent.realm_id == realm.id)
            .order_by(Rent.term)
        ).all()
    )
    kept_rents = [rent for rent in existing_rents if rent.period_start <= termination_date]
    future_rents = [rent for rent in existing_rents if rent.period_start > termination_date]

    if future_rents:
        future_ids = [rent.id for rent in future_rents]
        paid_terms = _paid_terms_in_rent_ids(db, future_ids)
        if paid_terms:
            raise ConflictError(
                "No se pueden cerrar períodos futuros que ya tienen pagos registrados.",
                code="CONFLICT_RENT_HAS_PAYMENTS",
                details={"terms": paid_terms},
            )
        for removed in future_rents:
            record_tombstone(db, realm.id, "rent", removed.id, deleted_at=now)
        db.execute(delete(RentLineItem).where(RentLineItem.rent_id.in_(future_ids)))
        db.execute(delete(Rent).where(Rent.id.in_(future_ids)))
        db.flush()

    if not kept_rents:
        return ZERO, len(future_rents), 0

    for rent in kept_rents:
        if rent.period_end > termination_date:
            rent.period_end = termination_date
            rent.updated_at = now

    recalculate_from_term(
        db,
        realm,
        tenant,
        kept_rents[0].term,
        force_touch_term=kept_rents[-1].term,
    )
    last_rent = kept_rents[-1]
    final_rent_balance = quantize(last_rent.grand_total - last_rent.payment)
    return final_rent_balance, len(future_rents), len(kept_rents)


def tenant_has_rent_payments(db: Session, tenant_id: int) -> bool:
    count = (
        db.scalar(
            select(func.count())
            .select_from(RentPayment)
            .join(Rent, Rent.id == RentPayment.rent_id)
            .where(Rent.tenant_id == tenant_id)
        )
        or 0
    )
    return count > 0


def delete_tenant_rents(db: Session, realm_id: int, tenant_id: int) -> None:
    rent_ids = list(
        db.scalars(
            select(Rent.id).where(Rent.tenant_id == tenant_id, Rent.realm_id == realm_id)
        ).all()
    )
    if not rent_ids:
        return
    for rent_id in rent_ids:
        record_tombstone(db, realm_id, "rent", rent_id)
    db.execute(delete(RentLineItem).where(RentLineItem.rent_id.in_(rent_ids)))
    db.execute(delete(Rent).where(Rent.id.in_(rent_ids)))
