import calendar
from collections.abc import Sequence
from dataclasses import dataclass
from datetime import date, timedelta
from decimal import ROUND_HALF_UP, Decimal

from app.models.lease import LeaseTimeRange
from app.models.rent import RentLineKind, RentLineSource, RentStatus

QUANT = Decimal("0.01")
ZERO = Decimal("0.00")
HUNDRED = Decimal("100")


def quantize(value: Decimal) -> Decimal:
    return value.quantize(QUANT, rounding=ROUND_HALF_UP)


def to_decimal(value: Decimal | int | str) -> Decimal:
    if isinstance(value, bool):
        raise TypeError("No se puede convertir bool a Decimal.")
    if isinstance(value, float):
        raise TypeError("Prohibido usar float en cálculos financieros.")
    if isinstance(value, Decimal):
        return quantize(value)
    return quantize(Decimal(str(value)))


@dataclass(frozen=True)
class TermSpec:
    term: int
    period_start: date
    period_end: date
    due_date: date


@dataclass(frozen=True)
class ExpenseInput:
    title: str
    amount: Decimal
    begin_date: date | None
    end_date: date | None


@dataclass(frozen=True)
class PropertyAssignmentInput:
    property_id: int
    property_name: str
    rent: Decimal
    entry_date: date | None
    exit_date: date | None
    expenses: tuple[ExpenseInput, ...]


@dataclass(frozen=True)
class LineItemInput:
    kind: RentLineKind
    source: RentLineSource
    description: str
    amount: Decimal
    property_id: int | None = None


@dataclass(frozen=True)
class PaymentInput:
    amount: Decimal


@dataclass(frozen=True)
class ContractBillingInput:
    begin_date: date
    end_date: date
    is_vat: bool
    vat_ratio: Decimal
    discount: Decimal
    assignments: tuple[PropertyAssignmentInput, ...]


@dataclass(frozen=True)
class ComputedRent:
    term: int
    period_start: date
    period_end: date
    due_date: date
    pre_tax_amounts: tuple[LineItemInput, ...]
    charges: tuple[LineItemInput, ...]
    debts: tuple[LineItemInput, ...]
    discounts: tuple[LineItemInput, ...]
    vats: tuple[LineItemInput, ...]
    pre_tax_amount: Decimal
    charges_total: Decimal
    debts_total: Decimal
    discount_total: Decimal
    vat_total: Decimal
    balance: Decimal
    grand_total: Decimal
    payment_total: Decimal
    status: RentStatus


def _date_term(value: date, hour: int = 0) -> int:
    return value.year * 1_000_000 + value.month * 10_000 + value.day * 100 + hour


def generate_term_specs(
    begin_date: date,
    end_date: date,
    time_range: LeaseTimeRange,
) -> list[TermSpec]:
    if end_date < begin_date:
        return []

    specs: list[TermSpec] = []
    if time_range == LeaseTimeRange.MONTHS:
        year, month = begin_date.year, begin_date.month
        while date(year, month, 1) <= end_date:
            last_day = calendar.monthrange(year, month)[1]
            bucket_start = date(year, month, 1)
            bucket_end = date(year, month, last_day)
            period_start = max(bucket_start, begin_date)
            period_end = min(bucket_end, end_date)
            specs.append(
                TermSpec(
                    term=_date_term(bucket_start),
                    period_start=period_start,
                    period_end=period_end,
                    due_date=period_start,
                )
            )
            if month == 12:
                year += 1
                month = 1
            else:
                month += 1
        return specs

    if time_range == LeaseTimeRange.YEARS:
        year = begin_date.year
        while date(year, 1, 1) <= end_date:
            bucket_start = date(year, 1, 1)
            bucket_end = date(year, 12, 31)
            period_start = max(bucket_start, begin_date)
            period_end = min(bucket_end, end_date)
            specs.append(
                TermSpec(
                    term=_date_term(bucket_start),
                    period_start=period_start,
                    period_end=period_end,
                    due_date=period_start,
                )
            )
            year += 1
        return specs

    if time_range == LeaseTimeRange.WEEKS:
        current = begin_date
        while current <= end_date:
            period_end = min(current + timedelta(days=6), end_date)
            specs.append(
                TermSpec(
                    term=_date_term(current),
                    period_start=current,
                    period_end=period_end,
                    due_date=current,
                )
            )
            current += timedelta(days=7)
        return specs

    if time_range == LeaseTimeRange.DAYS:
        current = begin_date
        while current <= end_date:
            specs.append(
                TermSpec(
                    term=_date_term(current),
                    period_start=current,
                    period_end=current,
                    due_date=current,
                )
            )
            current += timedelta(days=1)
        return specs

    # LeaseTimeRange.HOURS
    current = begin_date
    while current <= end_date:
        for hour in range(24):
            specs.append(
                TermSpec(
                    term=_date_term(current, hour=hour),
                    period_start=current,
                    period_end=current,
                    due_date=current,
                )
            )
        current += timedelta(days=1)
    return specs


def compute_rent_status(
    grand_total: Decimal,
    payment: Decimal,
    due_date: date,
    today: date,
) -> RentStatus:
    gt = quantize(grand_total)
    paid = quantize(payment)
    if gt <= ZERO or paid >= gt:
        return RentStatus.PAID
    if paid > ZERO:
        return RentStatus.PARTIALLY_PAID
    if today < due_date:
        return RentStatus.NOT_DUE
    return RentStatus.UNPAID


def compute_period_rent(
    spec: TermSpec,
    contract: ContractBillingInput,
    manual_items: Sequence[LineItemInput],
    payments: Sequence[PaymentInput],
    prev_balance: Decimal,
    today: date,
) -> ComputedRent:
    # Paso 1: base (renta base y expensas activas por propiedad vigente en el período)
    pre_tax_amounts: list[LineItemInput] = []
    charges: list[LineItemInput] = []
    for assignment in contract.assignments:
        prop_start = assignment.entry_date or contract.begin_date
        prop_end = assignment.exit_date or contract.end_date
        if prop_end < prop_start:
            continue
        if not (prop_start <= spec.period_end and prop_end >= spec.period_start):
            continue
        pre_tax_amounts.append(
            LineItemInput(
                kind=RentLineKind.PRE_TAX,
                source=RentLineSource.CONTRACT,
                description=assignment.property_name,
                amount=quantize(assignment.rent),
                property_id=assignment.property_id,
            )
        )
        for expense in assignment.expenses:
            exp_start = max(prop_start, expense.begin_date or prop_start)
            exp_end = min(prop_end, expense.end_date or prop_end)
            if exp_end < exp_start:
                continue
            if exp_start <= spec.period_end and exp_end >= spec.period_start:
                charges.append(
                    LineItemInput(
                        kind=RentLineKind.CHARGE,
                        source=RentLineSource.CONTRACT,
                        description=expense.title,
                        amount=quantize(expense.amount),
                        property_id=assignment.property_id,
                    )
                )

    for item in manual_items:
        if item.kind == RentLineKind.PRE_TAX:
            pre_tax_amounts.append(
                LineItemInput(
                    kind=RentLineKind.PRE_TAX,
                    source=RentLineSource.MANUAL,
                    description=item.description,
                    amount=quantize(item.amount),
                    property_id=item.property_id,
                )
            )
        elif item.kind == RentLineKind.CHARGE:
            charges.append(
                LineItemInput(
                    kind=RentLineKind.CHARGE,
                    source=RentLineSource.MANUAL,
                    description=item.description,
                    amount=quantize(item.amount),
                    property_id=item.property_id,
                )
            )

    # Paso 2: debts (cargos/deudas extra manuales del período)
    debts = [
        LineItemInput(
            kind=RentLineKind.DEBT,
            source=RentLineSource.MANUAL,
            description=item.description,
            amount=quantize(item.amount),
            property_id=item.property_id,
        )
        for item in manual_items
        if item.kind == RentLineKind.DEBT
    ]

    # Paso 3: discounts (descuento contractual + descuentos manuales)
    discounts: list[LineItemInput] = []
    contract_discount = quantize(contract.discount)
    if contract_discount > ZERO:
        discounts.append(
            LineItemInput(
                kind=RentLineKind.DISCOUNT,
                source=RentLineSource.CONTRACT,
                description="Descuento contractual",
                amount=contract_discount,
                property_id=None,
            )
        )
    for item in manual_items:
        if item.kind == RentLineKind.DISCOUNT:
            discounts.append(
                LineItemInput(
                    kind=RentLineKind.DISCOUNT,
                    source=RentLineSource.MANUAL,
                    description=item.description,
                    amount=quantize(item.amount),
                    property_id=item.property_id,
                )
            )

    # Paso 4: vats (IVA positivo sobre base/expensas/deudas, negativo sobre descuentos)
    vats: list[LineItemInput] = []
    vat_ratio = quantize(contract.vat_ratio)
    if contract.is_vat and vat_ratio > ZERO:
        vat_rate = vat_ratio / HUNDRED
        for item in (*pre_tax_amounts, *charges, *debts):
            vat_amount = quantize(item.amount * vat_rate)
            if vat_amount != ZERO:
                vats.append(
                    LineItemInput(
                        kind=RentLineKind.VAT,
                        source=item.source,
                        description=f"IVA {item.description}",
                        amount=vat_amount,
                        property_id=item.property_id,
                    )
                )
        for item in discounts:
            vat_amount = -quantize(item.amount * vat_rate)
            if vat_amount != ZERO:
                vats.append(
                    LineItemInput(
                        kind=RentLineKind.VAT,
                        source=item.source,
                        description=f"IVA {item.description}",
                        amount=vat_amount,
                        property_id=item.property_id,
                    )
                )

    # Paso 5: balance (saldo arrastrado del período inmediatamente anterior)
    balance = quantize(prev_balance)

    # Paso 6: payments (suma de pagos del período)
    payment_total = quantize(sum((quantize(p.amount) for p in payments), ZERO))

    # Paso 7: total (consolidación y estado derivado)
    pre_tax_amount = quantize(sum((item.amount for item in pre_tax_amounts), ZERO))
    charges_total = quantize(sum((item.amount for item in charges), ZERO))
    debts_total = quantize(sum((item.amount for item in debts), ZERO))
    discount_total = quantize(sum((item.amount for item in discounts), ZERO))
    vat_total = quantize(sum((item.amount for item in vats), ZERO))
    grand_total = quantize(
        pre_tax_amount + charges_total + debts_total - discount_total + vat_total + balance
    )
    status = compute_rent_status(grand_total, payment_total, spec.due_date, today)

    return ComputedRent(
        term=spec.term,
        period_start=spec.period_start,
        period_end=spec.period_end,
        due_date=spec.due_date,
        pre_tax_amounts=tuple(pre_tax_amounts),
        charges=tuple(charges),
        debts=tuple(debts),
        discounts=tuple(discounts),
        vats=tuple(vats),
        pre_tax_amount=pre_tax_amount,
        charges_total=charges_total,
        debts_total=debts_total,
        discount_total=discount_total,
        vat_total=vat_total,
        balance=balance,
        grand_total=grand_total,
        payment_total=payment_total,
        status=status,
    )
