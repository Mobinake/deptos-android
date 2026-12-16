from datetime import UTC, datetime, timedelta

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
