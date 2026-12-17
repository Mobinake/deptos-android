from datetime import UTC, date, datetime
from pathlib import Path
from typing import Any
from uuid import uuid4

from fastapi import UploadFile
from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.errors import BadRequestError, ConflictError, NotFoundError
from app.models.document import Document
from app.models.realm import Realm
from app.models.tenant import Tenant
from app.schemas.common import Page
from app.schemas.document import DocumentCreateIn, DocumentOut, DocumentPatchIn
from app.services import idempotency
from app.services.querying import like_pattern, lock_realm, overlap_cutoff
from app.services.tombstones import record_tombstone

_LIKE_ESCAPE = "\\"
_UPLOAD_CHUNK_SIZE = 1024 * 1024
MAX_DOCUMENT_BYTES = 25 * 1024 * 1024

_ALLOWED_MIME_TYPES: dict[str, frozenset[str]] = {
    "pdf": frozenset({"application/pdf"}),
    "png": frozenset({"image/png"}),
    "jpg": frozenset({"image/jpeg"}),
    "jpeg": frozenset({"image/jpeg"}),
    "webp": frozenset({"image/webp"}),
    "docx": frozenset(
        {"application/vnd.openxmlformats-officedocument.wordprocessingml.document"}
    ),
    "xlsx": frozenset({"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"}),
}


def to_document_out(document: Document) -> DocumentOut:
    return DocumentOut.model_validate(document)


def _documents_dir() -> Path:
    return Path(get_settings().documents_dir).expanduser().resolve()


def _normalize_mime(value: str | None) -> str:
    return (value or "").split(";", 1)[0].strip().lower()


def _extension(filename: str | None) -> str:
    suffix = Path(filename or "").suffix.lower()
    return suffix.lstrip(".")


def _validate_tenant(db: Session, realm: Realm, tenant_id: int | None) -> None:
    if tenant_id is None:
        return
    tenant = db.get(Tenant, tenant_id)
    if tenant is None or tenant.realm_id != realm.id:
        raise NotFoundError("Inquilino no encontrado.")


def get_document(db: Session, realm: Realm, document_id: int) -> Document:
    document = db.get(Document, document_id)
    if document is None or document.realm_id != realm.id or document.deleted_at is not None:
        raise NotFoundError("Documento no encontrado.")
    return document


def attachment_filename(name: str) -> str:
    cleaned = "".join(
        character
        for character in name
        if character.isprintable() and character not in {'"', "\\", "\r", "\n"}
    ).strip()
    try:
        cleaned.encode("latin-1")
    except UnicodeEncodeError:
        cleaned = cleaned.encode("ascii", "ignore").decode("ascii").strip()
    return cleaned or "documento"


def document_file_path(document: Document) -> Path:
    if document.kind != "file":
        raise ConflictError(
            "El documento no es un archivo.",
            code="DOCUMENT_NOT_A_FILE",
        )
    storage_name = document.storage_name or ""
    if not storage_name or Path(storage_name).name != storage_name:
        raise NotFoundError("Archivo del documento no encontrado.")
    path = _documents_dir() / storage_name
    if not path.is_file():
        raise NotFoundError("Archivo del documento no encontrado.")
    return path


def _conditions(
    realm: Realm,
    *,
    tenant_id: int | None,
    kind: str | None,
    q: str | None,
    updated_since: datetime | None,
) -> list[Any]:
    conditions: list[Any] = [
        Document.realm_id == realm.id,
        Document.deleted_at.is_(None),
    ]
    if tenant_id is not None:
        conditions.append(Document.tenant_id == tenant_id)
    if kind is not None:
        conditions.append(Document.kind == kind)
    if q:
        pattern = like_pattern(q)
        conditions.append(
            or_(
                Document.name.ilike(pattern, escape=_LIKE_ESCAPE),
                Document.text.ilike(pattern, escape=_LIKE_ESCAPE),
            )
        )
    if updated_since is not None:
        conditions.append(Document.updated_at > overlap_cutoff(updated_since))
    return conditions


def list_documents(
    db: Session,
    realm: Realm,
    *,
    limit: int,
    offset: int,
    tenant_id: int | None = None,
    kind: str | None = None,
    q: str | None = None,
    updated_since: datetime | None = None,
) -> Page[DocumentOut]:
    conditions = _conditions(
        realm,
        tenant_id=tenant_id,
        kind=kind,
        q=q,
        updated_since=updated_since,
    )
    total = db.scalar(select(func.count()).select_from(Document).where(*conditions)) or 0
    rows = db.scalars(
        select(Document)
        .where(*conditions)
        .order_by(Document.id)
        .limit(limit)
        .offset(offset)
    ).all()
    return Page[DocumentOut](
        items=[to_document_out(row) for row in rows],
        total=total,
        limit=limit,
        offset=offset,
    )


def _stream_upload(upload: UploadFile, target: Path) -> int:
    total = 0
    try:
        with target.open("wb") as destination:
            while chunk := upload.file.read(_UPLOAD_CHUNK_SIZE):
                total += len(chunk)
                if total > MAX_DOCUMENT_BYTES:
                    raise BadRequestError(
                        "El archivo supera el límite de 25 MB.",
                        code="DOCUMENT_TOO_LARGE",
                        details={"max_bytes": MAX_DOCUMENT_BYTES},
                    )
                destination.write(chunk)
    except Exception:
        target.unlink(missing_ok=True)
        raise
    return total


def create_document_upload(
    db: Session,
    realm: Realm,
    *,
    name: str,
    kind: str,
    tenant_id: int | None,
    text: str | None,
    expiry_date: date | None,
    upload: UploadFile | None,
) -> DocumentOut:
    lock_realm(db, realm.id)
    _validate_tenant(db, realm, tenant_id)
    if kind == "file":
        if upload is None or not upload.filename:
            raise BadRequestError(
                "Archivo requerido cuando kind=file.",
                code="DOCUMENT_FILE_REQUIRED",
            )
        extension = _extension(upload.filename)
        mime_type = _normalize_mime(upload.content_type)
        allowed = _ALLOWED_MIME_TYPES.get(extension)
        if allowed is None or mime_type not in allowed:
            raise BadRequestError(
                "Tipo de archivo no permitido.",
                code="UNSUPPORTED_FILE_TYPE",
                details={"extension": extension or None, "mime_type": mime_type or None},
            )
        documents_dir = _documents_dir()
        documents_dir.mkdir(parents=True, exist_ok=True)
        storage_name = f"{uuid4().hex}.{extension}"
        target = documents_dir / storage_name
        file_size = _stream_upload(upload, target)
        document = Document(
            realm_id=realm.id,
            tenant_id=tenant_id,
            name=name,
            kind="file",
            text=None,
            mime_type=mime_type,
            file_size=file_size,
            storage_name=storage_name,
            expiry_date=expiry_date,
        )
        db.add(document)
        try:
            db.commit()
        except Exception:
            db.rollback()
            target.unlink(missing_ok=True)
            raise
        db.refresh(document)
        return to_document_out(document)

    document = Document(
        realm_id=realm.id,
        tenant_id=tenant_id,
        name=name,
        kind="text",
        text=text,
        mime_type=None,
        file_size=None,
        storage_name=None,
        expiry_date=expiry_date,
    )
    db.add(document)
    db.commit()
    db.refresh(document)
    return to_document_out(document)


def create_document_text(
    db: Session,
    realm: Realm,
    payload: DocumentCreateIn,
    *,
    idempotency_request: idempotency.IdempotencyRequest | None = None,
    commit: bool = True,
) -> idempotency.IdempotentOutcome:
    lock_realm(db, realm.id)
    if idempotency_request is not None:
        replayed = idempotency.replay(db, realm.id, idempotency_request)
        if replayed is not None:
            return replayed
    _validate_tenant(db, realm, payload.tenant_id)

    data = payload.model_dump()
    document = Document(
        realm_id=realm.id,
        tenant_id=data["tenant_id"],
        name=data["name"],
        kind="text",
        text=data["text"],
        mime_type=None,
        file_size=None,
        storage_name=None,
        expiry_date=data["expiry_date"],
    )
    db.add(document)
    db.flush()
    body = to_document_out(document).model_dump(mode="json")
    if idempotency_request is not None:
        idempotency.record(
            db,
            realm.id,
            idempotency_request,
            status_code=201,
            body=body,
        )
    if commit:
        db.commit()
        db.refresh(document)
    return idempotency.IdempotentOutcome(status_code=201, body=body, replayed=False)


def update_document(
    db: Session,
    realm: Realm,
    document_id: int,
    payload: DocumentPatchIn,
    *,
    commit: bool = True,
) -> DocumentOut:
    lock_realm(db, realm.id)
    document = get_document(db, realm, document_id)
    for field, value in payload.model_dump(exclude_unset=True).items():
        setattr(document, field, value)
    document.updated_at = datetime.now(UTC)
    if commit:
        db.commit()
        db.refresh(document)
    else:
        db.flush()
    return to_document_out(document)


def delete_document(
    db: Session,
    realm: Realm,
    document_id: int,
    *,
    commit: bool = True,
) -> None:
    lock_realm(db, realm.id)
    document = get_document(db, realm, document_id)
    now = datetime.now(UTC)
    document.deleted_at = now
    document.updated_at = now
    record_tombstone(db, realm.id, "document", document.id, now)
    if commit:
        db.commit()
    else:
        db.flush()
