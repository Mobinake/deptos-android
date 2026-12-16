from datetime import UTC, datetime

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models.sync_tombstone import SyncTombstone


def record_tombstone(
    db: Session,
    realm_id: int,
    entity_type: str,
    entity_id: int,
    deleted_at: datetime | None = None,
) -> None:
    timestamp = deleted_at or datetime.now(UTC)
    existing = db.scalar(
        select(SyncTombstone).where(
            SyncTombstone.realm_id == realm_id,
            SyncTombstone.entity_type == entity_type,
            SyncTombstone.entity_id == entity_id,
        )
    )
    if existing is not None:
        existing.deleted_at = timestamp
        return
    db.add(
        SyncTombstone(
            realm_id=realm_id,
            entity_type=entity_type,
            entity_id=entity_id,
            deleted_at=timestamp,
        )
    )
