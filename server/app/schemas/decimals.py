from decimal import ROUND_HALF_UP, Decimal, InvalidOperation
from typing import Any

_TWO_PLACES = Decimal("0.01")


def as_decimal(value: Any) -> Decimal | None:
    if value is None:
        return None
    if isinstance(value, bool):
        raise ValueError("El monto no es un decimal válido.")
    if isinstance(value, Decimal):
        parsed = value
    elif isinstance(value, int):
        parsed = Decimal(value)
    elif isinstance(value, float):
        parsed = Decimal(str(value))
    elif isinstance(value, str):
        clean = value.strip()
        if not clean:
            raise ValueError("El monto no es un decimal válido.")
        try:
            parsed = Decimal(clean)
        except InvalidOperation as exc:
            raise ValueError("El monto no es un decimal válido.") from exc
    else:
        raise ValueError("El monto no es un decimal válido.")
    if not parsed.is_finite():
        raise ValueError("El monto no es un decimal válido.")
    try:
        return parsed.quantize(_TWO_PLACES, rounding=ROUND_HALF_UP)
    except InvalidOperation as exc:
        raise ValueError("El monto no es un decimal válido.") from exc


def decimal_to_string(value: Decimal | None) -> str | None:
    if value is None:
        return None
    return f"{value.quantize(_TWO_PLACES, rounding=ROUND_HALF_UP):.2f}"
