import unicodedata
from dataclasses import dataclass
from datetime import date
from typing import Any

from sqlalchemy import case, func, or_, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.core.errors import (
    BadRequestError,
    ConflictError,
    NotFoundError,
    UnprocessableEntityError,
)
from app.models.billing import PaymentMethod, ReceiptSeries
from app.models.realm import Realm
from app.models.tenant import PaymentType
from app.schemas.billing import (
    PaymentMethodCreateIn,
    PaymentMethodOut,
    PaymentMethodPatchIn,
    ReceiptSeriesCreateIn,
    ReceiptSeriesOut,
    ReceiptSeriesPatchIn,
)
from app.services.querying import lock_realm

STANDARD_PAYMENT_METHODS: tuple[tuple[str, str], ...] = (
    ("transfer", "Transferencia"),
    ("card", "Tarjeta"),
    ("cash", "Efectivo"),
    ("cheque", "Cheque"),
    ("direct_debit", "Débito automático"),
    ("other", "Otro"),
)
STANDARD_PAYMENT_LABELS: dict[str, str] = dict(STANDARD_PAYMENT_METHODS)


@dataclass(frozen=True)
class ResolvedPaymentMethod:
    payment_type: PaymentType
    code: str
    label: str


@dataclass(frozen=True)
class ReceiptAssignment:
    series_id: int
    number: int
    prefix: str


def _slugify(name: str) -> str:
    normalized = unicodedata.normalize("NFKD", name)
    ascii_text = normalized.encode("ascii", "ignore").decode("ascii").lower()
    cleaned = "".join(char if char.isalnum() else "_" for char in ascii_text)
    collapsed = "_".join(part for part in cleaned.split("_") if part)
    return collapsed[:64]


def _method_out(method: PaymentMethod) -> PaymentMethodOut:
    return PaymentMethodOut(
        id=method.id,
        code=method.code,
        name=method.name,
        is_standard=method.is_standard,
        active=method.active,
        created_at=method.created_at,
        updated_at=method.updated_at,
    )


def _series_out(series: ReceiptSeries) -> ReceiptSeriesOut:
    current = series.current_number
    baseline = series.initial_number - 1
    next_number = (current if current is not None else baseline) + 1
    if next_number < series.initial_number:
        next_number = series.initial_number
    return ReceiptSeriesOut(
        id=series.id,
        name=series.name,
        prefix=series.prefix,
        initial_number=series.initial_number,
        current_number=series.current_number,
        next_number=next_number,
        timbrado=series.timbrado,
        valid_from=series.valid_from,
        valid_until=series.valid_until,
        active=series.active,
        created_at=series.created_at,
        updated_at=series.updated_at,
    )


def ensure_standard_payment_methods(db: Session, realm_id: int) -> None:
    existing = set(
        db.scalars(
            select(PaymentMethod.code).where(PaymentMethod.realm_id == realm_id)
        ).all()
    )
    for code, label in STANDARD_PAYMENT_METHODS:
        if code in existing:
            continue
        try:
            with db.begin_nested():
                db.add(
                    PaymentMethod(
                        realm_id=realm_id,
                        code=code,
                        name=label,
                        is_standard=True,
                        active=True,
                    )
                )
                db.flush()
        except IntegrityError:
            existing.add(code)


def _validate_active_method_collision(
    db: Session,
    realm_id: int,
    *,
    code: str,
    name: str,
    exclude_id: int | None = None,
) -> None:
    conditions: list[Any] = [
        PaymentMethod.realm_id == realm_id,
        PaymentMethod.active.is_(True),
    ]
    if exclude_id is not None:
        conditions.append(PaymentMethod.id != exclude_id)
    normalized_name = name.strip().lower()
    for other in db.scalars(select(PaymentMethod).where(*conditions)).all():
        other_name = other.name.strip().lower()
        if other.code == code:
            raise ConflictError(
                "Ya existe un método de pago con ese código en la organización.",
                code="PAYMENT_METHOD_EXISTS",
                details={"code": code},
            )
        if (
            other.name.strip().lower() == normalized_name
            or other.code == normalized_name
            or other_name == code
        ):
            raise ConflictError(
                "El método de pago colisiona con el código o nombre de otro método activo.",
                code="PAYMENT_METHOD_COLLISION",
                details={"code": code, "name": name},
            )


def list_payment_methods(
    db: Session,
    realm: Realm,
    *,
    include_inactive: bool = False,
) -> list[PaymentMethodOut]:
    lock_realm(db, realm.id)
    ensure_standard_payment_methods(db, realm.id)
    db.commit()
    conditions: list[Any] = [
        PaymentMethod.realm_id == realm.id,
        PaymentMethod.deleted.is_(False),
    ]
    if not include_inactive:
        conditions.append(PaymentMethod.active.is_(True))
    rows = db.scalars(
        select(PaymentMethod)
        .where(*conditions)
        .order_by(PaymentMethod.is_standard.desc(), PaymentMethod.id)
    ).all()
    return [_method_out(row) for row in rows]


def _get_payment_method(db: Session, realm: Realm, method_id: int) -> PaymentMethod:
    method = db.get(PaymentMethod, method_id)
    if method is None or method.realm_id != realm.id or method.deleted:
        raise NotFoundError("Método de pago no encontrado.")
    return method


def create_payment_method(
    db: Session,
    realm: Realm,
    payload: PaymentMethodCreateIn,
) -> PaymentMethodOut:
    lock_realm(db, realm.id)
    ensure_standard_payment_methods(db, realm.id)
    code = payload.code or _slugify(payload.name)
    if not code:
        raise BadRequestError(
            "No se pudo derivar un código válido para el método de pago.",
            code="INVALID_PAYMENT_METHOD_CODE",
        )
    existing = db.scalar(
        select(PaymentMethod).where(
            PaymentMethod.realm_id == realm.id,
            PaymentMethod.code == code,
        )
    )
    if existing is not None:
        raise ConflictError(
            "Ya existe un método de pago con ese código en la organización.",
            code="PAYMENT_METHOD_EXISTS",
            details={"code": code},
        )
    if payload.active:
        _validate_active_method_collision(
            db,
            realm.id,
            code=code,
            name=payload.name,
        )
    method = PaymentMethod(
        realm_id=realm.id,
        code=code,
        name=payload.name,
        is_standard=False,
        active=payload.active,
    )
    db.add(method)
    db.commit()
    db.refresh(method)
    return _method_out(method)


def update_payment_method(
    db: Session,
    realm: Realm,
    method_id: int,
    payload: PaymentMethodPatchIn,
) -> PaymentMethodOut:
    lock_realm(db, realm.id)
    method = _get_payment_method(db, realm, method_id)
    if method.is_standard:
        raise ConflictError(
            "Los métodos de pago estándar no se pueden modificar.",
            code="STANDARD_PAYMENT_METHOD",
        )
    changes = payload.model_dump(exclude_unset=True)
    candidate_name = changes.get("name", method.name)
    candidate_active = changes.get("active", method.active)
    if candidate_active:
        _validate_active_method_collision(
            db,
            realm.id,
            code=method.code,
            name=candidate_name,
            exclude_id=method.id,
        )
    for field, value in changes.items():
        setattr(method, field, value)
    db.commit()
    db.refresh(method)
    return _method_out(method)


def delete_payment_method(db: Session, realm: Realm, method_id: int) -> None:
    lock_realm(db, realm.id)
    method = _get_payment_method(db, realm, method_id)
    if method.is_standard:
        raise ConflictError(
            "Los métodos de pago estándar no se pueden eliminar.",
            code="STANDARD_PAYMENT_METHOD",
        )
    method.active = False
    method.deleted = True
    db.commit()


def _payment_method_rank(
    method: PaymentMethod,
    candidate: str,
    normalized_code: str,
) -> int | None:
    code = method.code.lower()
    name = method.name.strip().lower()
    if code == candidate:
        return 0
    if name == candidate:
        return 1
    if normalized_code and code == normalized_code:
        return 2
    if normalized_code and _slugify(method.name) == normalized_code:
        return 3
    return None


def resolve_payment_method(
    db: Session,
    realm: Realm,
    *,
    payment_type: PaymentType | None,
    payment_method: str | None,
) -> ResolvedPaymentMethod:
    ensure_standard_payment_methods(db, realm.id)
    if payment_method is None:
        if payment_type is None:
            raise UnprocessableEntityError(
                "Debe indicar payment_type o payment_method.",
                code="PAYMENT_METHOD_REQUIRED",
            )
        code = payment_type.value
        return ResolvedPaymentMethod(
            payment_type=payment_type,
            code=code,
            label=STANDARD_PAYMENT_LABELS.get(code, code),
        )

    raw = payment_method.strip()
    if not raw:
        raise UnprocessableEntityError(
            "payment_method no puede ser vacío.",
            code="PAYMENT_METHOD_REQUIRED",
        )
    candidate = raw.lower()
    if candidate in STANDARD_PAYMENT_LABELS:
        resolved_type = PaymentType(candidate)
        if payment_type is not None and payment_type != resolved_type:
            raise UnprocessableEntityError(
                "payment_type no coincide con payment_method.",
                code="INVALID_PAYMENT_METHOD",
                details={"payment_type": payment_type.value, "payment_method": raw},
            )
        return ResolvedPaymentMethod(
            payment_type=resolved_type,
            code=candidate,
            label=STANDARD_PAYMENT_LABELS[candidate],
        )

    normalized_code = _slugify(raw)
    terms = {term for term in (candidate, normalized_code) if term}
    active_methods = db.scalars(
        select(PaymentMethod).where(
            PaymentMethod.realm_id == realm.id,
            PaymentMethod.active.is_(True),
            PaymentMethod.deleted.is_(False),
        )
    ).all()
    ranked = [
        (rank, method.id, method)
        for method in active_methods
        if (rank := _payment_method_rank(method, candidate, normalized_code)) is not None
    ]
    method = min(ranked)[2] if ranked else None
    if method is None:
        if payment_type == PaymentType.OTHER and normalized_code:
            prior = db.scalar(
                select(PaymentMethod.id)
                .where(
                    PaymentMethod.realm_id == realm.id,
                    or_(
                        PaymentMethod.code.in_(terms),
                        func.lower(PaymentMethod.name).in_(terms),
                    ),
                )
                .limit(1)
            )
            if prior is None:
                return ResolvedPaymentMethod(
                    payment_type=PaymentType.OTHER,
                    code=normalized_code,
                    label=raw[:120],
                )
        raise UnprocessableEntityError(
            "El método de pago no existe o está inactivo en la organización.",
            code="UNKNOWN_PAYMENT_METHOD",
            details={"payment_method": raw},
        )
    if method.is_standard:
        resolved_type = PaymentType(method.code)
        if payment_type is not None and payment_type != resolved_type:
            raise UnprocessableEntityError(
                "payment_type no coincide con payment_method.",
                code="INVALID_PAYMENT_METHOD",
                details={"payment_type": payment_type.value, "payment_method": raw},
            )
        return ResolvedPaymentMethod(
            payment_type=resolved_type,
            code=method.code,
            label=method.name,
        )
    if payment_type is not None and payment_type != PaymentType.OTHER:
        raise UnprocessableEntityError(
            "Los métodos personalizados requieren payment_type=other o nulo.",
            code="INVALID_PAYMENT_METHOD",
            details={"payment_type": payment_type.value, "payment_method": raw},
        )
    return ResolvedPaymentMethod(
        payment_type=PaymentType.OTHER,
        code=method.code,
        label=method.name,
    )


def list_receipt_series(db: Session, realm: Realm) -> list[ReceiptSeriesOut]:
    rows = db.scalars(
        select(ReceiptSeries)
        .where(ReceiptSeries.realm_id == realm.id)
        .order_by(ReceiptSeries.id)
    ).all()
    return [_series_out(row) for row in rows]


def _get_receipt_series(db: Session, realm: Realm, series_id: int) -> ReceiptSeries:
    series = db.get(ReceiptSeries, series_id)
    if series is None or series.realm_id != realm.id:
        raise NotFoundError("Serie de comprobantes no encontrada.")
    return series


def _validate_series_range(valid_from: date | None, valid_until: date | None) -> None:
    if valid_from is not None and valid_until is not None and valid_until < valid_from:
        raise UnprocessableEntityError(
            "valid_until no puede ser anterior a valid_from.",
            code="INVALID_DATE_RANGE",
        )


def create_receipt_series(
    db: Session,
    realm: Realm,
    payload: ReceiptSeriesCreateIn,
) -> ReceiptSeriesOut:
    lock_realm(db, realm.id)
    _validate_series_range(payload.valid_from, payload.valid_until)
    if payload.active:
        db.execute(
            update(ReceiptSeries)
            .where(ReceiptSeries.realm_id == realm.id, ReceiptSeries.active.is_(True))
            .values(active=False)
        )
    series = ReceiptSeries(
        realm_id=realm.id,
        name=payload.name,
        prefix=payload.prefix,
        initial_number=payload.initial_number,
        current_number=None,
        timbrado=payload.timbrado,
        valid_from=payload.valid_from,
        valid_until=payload.valid_until,
        active=payload.active,
    )
    db.add(series)
    db.commit()
    db.refresh(series)
    return _series_out(series)


def update_receipt_series(
    db: Session,
    realm: Realm,
    series_id: int,
    payload: ReceiptSeriesPatchIn,
) -> ReceiptSeriesOut:
    lock_realm(db, realm.id)
    series = _get_receipt_series(db, realm, series_id)
    changes = payload.model_dump(exclude_unset=True)
    candidate_from = changes["valid_from"] if "valid_from" in changes else series.valid_from
    candidate_until = (
        changes["valid_until"] if "valid_until" in changes else series.valid_until
    )
    _validate_series_range(candidate_from, candidate_until)
    if (
        "initial_number" in changes
        and changes["initial_number"] != series.initial_number
        and series.current_number is not None
    ):
        raise ConflictError(
            "No se puede cambiar el número inicial de una serie ya utilizada.",
            code="RECEIPT_SERIES_ALREADY_USED",
        )
    if changes.get("active") is True:
        db.execute(
            update(ReceiptSeries)
            .where(
                ReceiptSeries.realm_id == realm.id,
                ReceiptSeries.id != series.id,
                ReceiptSeries.active.is_(True),
            )
            .values(active=False)
        )
    for field, value in changes.items():
        setattr(series, field, value)
    db.commit()
    db.refresh(series)
    return _series_out(series)


def delete_receipt_series(db: Session, realm: Realm, series_id: int) -> None:
    lock_realm(db, realm.id)
    series = _get_receipt_series(db, realm, series_id)
    db.delete(series)
    db.commit()


def next_receipt_number(db: Session, realm_id: int, series_id: int) -> int:
    next_expression = case(
        (
            ReceiptSeries.current_number.is_(None),
            ReceiptSeries.initial_number,
        ),
        else_=ReceiptSeries.current_number + 1,
    )
    statement = (
        update(ReceiptSeries)
        .where(ReceiptSeries.id == series_id, ReceiptSeries.realm_id == realm_id)
        .values(current_number=next_expression)
        .returning(ReceiptSeries.current_number)
    )
    number = db.execute(statement).scalar_one_or_none()
    if number is None:
        raise NotFoundError("Serie de comprobantes no encontrada.")
    return int(number)


def _active_series_for_date(
    db: Session,
    realm: Realm,
    payment_date: date,
) -> ReceiptSeries | None:
    series = db.scalar(
        select(ReceiptSeries).where(
            ReceiptSeries.realm_id == realm.id,
            ReceiptSeries.active.is_(True),
        )
    )
    if series is None:
        return None
    if series.valid_from is not None and payment_date < series.valid_from:
        raise ConflictError(
            "La serie activa aún no está vigente para la fecha del pago.",
            code="RECEIPT_SERIES_OUT_OF_VALIDITY",
            details={
                "valid_from": series.valid_from.isoformat(),
                "payment_date": payment_date.isoformat(),
            },
        )
    if series.valid_until is not None and payment_date > series.valid_until:
        raise ConflictError(
            "La serie activa está vencida para la fecha del pago.",
            code="RECEIPT_SERIES_OUT_OF_VALIDITY",
            details={
                "valid_until": series.valid_until.isoformat(),
                "payment_date": payment_date.isoformat(),
            },
        )
    return series


def validate_receipt_date(db: Session, realm: Realm, payment_date: date) -> None:
    _active_series_for_date(db, realm, payment_date)


def assign_receipt_number(
    db: Session,
    realm: Realm,
    payment_date: date,
) -> ReceiptAssignment | None:
    series = _active_series_for_date(db, realm, payment_date)
    if series is None:
        return None
    number = next_receipt_number(db, realm.id, series.id)
    return ReceiptAssignment(series_id=series.id, number=number, prefix=series.prefix)
