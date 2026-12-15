from dataclasses import dataclass
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models.idempotency_key import IdempotencyKey


@dataclass(frozen=True)
class IdempotencyRequest:
    key: str
    method: str
    path: str


@dataclass(frozen=True)
class IdempotentOutcome:
    status_code: int
    body: dict[str, Any]
    replayed: bool


def request_from_header(
    key: str | None,
    *,
    method: str,
    path: str,
) -> IdempotencyRequest | None:
    clean = (key or "").strip()
    if not clean:
        return None
    return IdempotencyRequest(key=clean, method=method, path=path)


def replay(db: Session, realm_id: int, request: IdempotencyRequest) -> IdempotentOutcome | None:
    stored = db.scalar(
        select(IdempotencyKey).where(
            IdempotencyKey.realm_id == realm_id,
            IdempotencyKey.key == request.key,
            IdempotencyKey.method == request.method,
            IdempotencyKey.path == request.path,
        )
    )
    if stored is None:
        return None
    return IdempotentOutcome(
        status_code=stored.status_code,
        body=dict(stored.response_body),
        replayed=True,
    )


def record(
    db: Session,
    realm_id: int,
    request: IdempotencyRequest,
    *,
    status_code: int,
    body: dict[str, Any],
) -> None:
    db.add(
        IdempotencyKey(
            realm_id=realm_id,
            key=request.key,
            method=request.method,
            path=request.path,
            status_code=status_code,
            response_body=body,
        )
    )
