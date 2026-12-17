import hashlib
import json
from dataclasses import dataclass
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.errors import ConflictError
from app.models.idempotency_key import IdempotencyKey


@dataclass(frozen=True)
class IdempotencyRequest:
    key: str
    method: str
    path: str
    request_hash: str | None = None


@dataclass(frozen=True)
class IdempotentOutcome:
    status_code: int
    body: dict[str, Any]
    replayed: bool


def hash_payload(payload: Any) -> str:
    encoded = json.dumps(payload, sort_keys=True, separators=(",", ":"), default=str)
    return hashlib.sha256(encoded.encode("utf-8")).hexdigest()


def request_from_header(
    key: str | None,
    *,
    method: str,
    path: str,
    request_hash: str | None = None,
) -> IdempotencyRequest | None:
    clean = (key or "").strip()
    if not clean:
        return None
    return IdempotencyRequest(key=clean, method=method, path=path, request_hash=request_hash)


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
    if (
        request.request_hash is not None
        and stored.request_hash is not None
        and stored.request_hash != request.request_hash
    ):
        raise ConflictError(
            "La cabecera Idempotency-Key ya fue usada con una solicitud diferente.",
            code="IDEMPOTENCY_KEY_CONFLICT",
        )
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
            request_hash=request.request_hash,
        )
    )
