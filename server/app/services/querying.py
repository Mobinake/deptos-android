from datetime import UTC, datetime, timedelta

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models.realm import Realm

OVERLAP_WINDOW = timedelta(seconds=60)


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
