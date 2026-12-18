from datetime import UTC, date, datetime, timedelta
from typing import Any
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.models.realm import Realm
from app.schemas.safety import DuplicateMatchOut, DuplicateWarningOut

OVERLAP_WINDOW = timedelta(seconds=60)


def realm_today(realm: Realm) -> date:
    """Return today's date in the realm timezone, falling back to UTC."""
    try:
        tz = ZoneInfo(realm.timezone)
    except (ZoneInfoNotFoundError, ValueError):
        tz = UTC
    return datetime.now(tz).date()


def as_utc(value: datetime) -> datetime:
    if value.tzinfo is None:
        return value.replace(tzinfo=UTC)
    return value.astimezone(UTC)


def overlap_cutoff(value: datetime) -> datetime:
    return as_utc(value) - OVERLAP_WINDOW


def like_pattern(value: str) -> str:
    escaped = value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    return f"%{escaped}%"


def lock_realm(db: Session, realm_id: int) -> None:
    # why: serializa mutaciones y pull del realm para que pushes con commit tardío
    # no se pierdan ni queden en vuelo durante un pull — #11
    db.execute(
        select(Realm.id)
        .where(Realm.id == realm_id)
        .with_for_update()
    )


def name_duplicate_warning(
    db: Session,
    model: Any,
    realm_id: int,
    name: str,
    *,
    exclude_id: int | None = None,
    label: str,
) -> DuplicateWarningOut | None:
    """Return a non-blocking duplicate warning when another record shares the normalized name."""
    conditions: list[Any] = [
        model.realm_id == realm_id,
        func.lower(model.name) == name.strip().lower(),
    ]
    if exclude_id is not None:
        conditions.append(model.id != exclude_id)
    matches = db.scalars(
        select(model).where(*conditions).order_by(model.id).limit(10)
    ).all()
    if not matches:
        return None
    return DuplicateWarningOut(
        fields=["name"],
        matches=[
            DuplicateMatchOut(id=match.id, name=match.name, tax_id=None) for match in matches
        ],
        message=f"Ya existe {label} con el mismo nombre: {matches[0].name}.",
    )
