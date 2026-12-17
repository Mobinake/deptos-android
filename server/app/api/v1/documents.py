from datetime import date, datetime
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, File, Form, Query, UploadFile, status
from fastapi.responses import FileResponse

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.common import Page
from app.schemas.document import DocumentOut, DocumentPatchIn
from app.services import documents as document_service

router = APIRouter(prefix="/documents", tags=["documents"])

DocumentViewer = Annotated[AuthContext, Depends(require_permission(Permission.DOCUMENT_VIEW))]
DocumentWriter = Annotated[AuthContext, Depends(require_permission(Permission.DOCUMENT_WRITE))]


@router.get("", response_model=Page[DocumentOut])
def list_documents(
    context: DocumentViewer,
    db: DbSession,
    limit: Annotated[int, Query(ge=1, le=200)] = 50,
    offset: Annotated[int, Query(ge=0)] = 0,
    tenant_id: Annotated[int | None, Query(ge=1)] = None,
    kind: Annotated[Literal["text", "file"] | None, Query()] = None,
    q: Annotated[str | None, Query(max_length=255)] = None,
    updated_since: Annotated[datetime | None, Query()] = None,
) -> Page[DocumentOut]:
    return document_service.list_documents(
        db,
        context.realm,
        limit=limit,
        offset=offset,
        tenant_id=tenant_id,
        kind=kind,
        q=q,
        updated_since=updated_since,
    )


@router.post("", response_model=DocumentOut, status_code=status.HTTP_201_CREATED)
def create_document(
    context: DocumentWriter,
    db: DbSession,
    name: Annotated[str, Form(min_length=1, max_length=255)],
    kind: Annotated[Literal["text", "file"], Form()],
    tenant_id: Annotated[int | None, Form(ge=1)] = None,
    text: Annotated[str | None, Form()] = None,
    expiry_date: Annotated[date | None, Form()] = None,
    file: Annotated[UploadFile | None, File()] = None,
) -> DocumentOut:
    return document_service.create_document_upload(
        db,
        context.realm,
        name=name,
        kind=kind,
        tenant_id=tenant_id,
        text=text,
        expiry_date=expiry_date,
        upload=file,
    )


@router.get("/{document_id}", response_model=DocumentOut)
def get_document(document_id: int, context: DocumentViewer, db: DbSession) -> DocumentOut:
    document = document_service.get_document(db, context.realm, document_id)
    return document_service.to_document_out(document)


@router.get("/{document_id}/download")
def download_document(
    document_id: int,
    context: DocumentViewer,
    db: DbSession,
) -> FileResponse:
    document = document_service.get_document(db, context.realm, document_id)
    path = document_service.document_file_path(document)
    filename = document_service.attachment_filename(document.name)
    return FileResponse(
        path,
        media_type=document.mime_type or "application/octet-stream",
        headers={"Content-Disposition": f'attachment; filename="{filename}"'},
    )


@router.patch("/{document_id}", response_model=DocumentOut)
def patch_document(
    document_id: int,
    payload: DocumentPatchIn,
    context: DocumentWriter,
    db: DbSession,
) -> DocumentOut:
    return document_service.update_document(db, context.realm, document_id, payload)


@router.delete("/{document_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_document(document_id: int, context: DocumentWriter, db: DbSession) -> None:
    document_service.delete_document(db, context.realm, document_id)
