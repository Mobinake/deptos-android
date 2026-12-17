from datetime import UTC, datetime, timedelta
from pathlib import Path

import pytest
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.models.document import Document
from tests.helpers import add_collaborator, bearer, create_owner_realm, signup_owner

PDF_BYTES = b"%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n"


@pytest.fixture(autouse=True)
def isolated_documents_dir(tmp_path: Path, monkeypatch):
    documents_dir = tmp_path / "documents"
    monkeypatch.setenv("DOCUMENTS_DIR", str(documents_dir))
    get_settings.cache_clear()
    yield documents_dir
    get_settings.cache_clear()


def create_property(client, headers: dict[str, str]) -> dict:
    response = client.post(
        "/api/v1/properties",
        headers=headers,
        json={"name": "Depto Docs", "type": "apartment", "price": "1000000"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def create_lease(client, headers: dict[str, str]) -> dict:
    response = client.post(
        "/api/v1/leases",
        headers=headers,
        json={"name": "Mensual", "number_of_terms": 12, "time_range": "months"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def create_tenant(client, headers: dict[str, str]) -> dict:
    lease = create_lease(client, headers)
    property_ = create_property(client, headers)
    response = client.post(
        "/api/v1/tenants",
        headers=headers,
        json={
            "name": "Inquilino Docs",
            "lease_id": lease["id"],
            "begin_date": "2026-01-01",
            "end_date": "2026-06-30",
            "properties": [{"property_id": property_["id"], "rent": "1000000"}],
        },
    )
    assert response.status_code == 201, response.text
    return response.json()


def create_text_document(client, headers: dict[str, str], **overrides) -> dict:
    data = {"name": "Acta", "kind": "text", "text": "Contenido del acta"}
    data.update(overrides)
    response = client.post("/api/v1/documents", headers=headers, data=data)
    assert response.status_code == 201, response.text
    return response.json()


def upload_file_document(
    client,
    headers: dict[str, str],
    *,
    name: str = "Contrato",
    filename: str = "contrato.pdf",
    content: bytes = PDF_BYTES,
    mime_type: str = "application/pdf",
    **fields,
):
    data = {"name": name, "kind": "file"}
    data.update(fields)
    return client.post(
        "/api/v1/documents",
        headers=headers,
        data=data,
        files={"file": (filename, content, mime_type)},
    )


def test_documents_upload_list_download_and_soft_delete(
    client,
    db_session: Session,
    isolated_documents_dir: Path,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    tenant = create_tenant(client, headers)

    response = upload_file_document(
        client,
        headers,
        name="Contrato alquiler",
        filename="Contrato.PDF",
        tenant_id=tenant["id"],
        expiry_date="2027-06-30",
    )
    assert response.status_code == 201, response.text
    created = response.json()
    assert created["name"] == "Contrato alquiler"
    assert created["tenant_id"] == tenant["id"]
    assert created["kind"] == "file"
    assert created["mime_type"] == "application/pdf"
    assert created["file_size"] == len(PDF_BYTES)
    assert created["expiry_date"] == "2027-06-30"
    assert created["text"] is None
    assert "storage_name" not in created
    assert created["created_at"].endswith("Z")

    row = db_session.get(Document, created["id"])
    assert row is not None
    assert row.storage_name is not None
    assert row.storage_name.endswith(".pdf")
    assert len(row.storage_name.split(".")[0]) == 32
    stored = isolated_documents_dir / row.storage_name
    assert stored.is_file()
    assert stored.read_bytes() == PDF_BYTES

    fetched = client.get(f"/api/v1/documents/{created['id']}", headers=headers)
    assert fetched.status_code == 200
    assert fetched.json() == created

    download = client.get(f"/api/v1/documents/{created['id']}/download", headers=headers)
    assert download.status_code == 200
    assert download.content == PDF_BYTES
    assert download.headers["content-type"].startswith("application/pdf")
    disposition = download.headers["content-disposition"]
    assert disposition == 'attachment; filename="Contrato alquiler"'

    text_doc = create_text_document(client, headers, tenant_id=tenant["id"])
    assert text_doc["kind"] == "text"
    assert text_doc["mime_type"] is None
    assert text_doc["file_size"] is None
    text_download = client.get(f"/api/v1/documents/{text_doc['id']}/download", headers=headers)
    assert text_download.status_code == 409
    assert text_download.json()["error"]["code"] == "DOCUMENT_NOT_A_FILE"

    listing = client.get("/api/v1/documents", headers=headers).json()
    assert listing["total"] == 2
    assert [item["id"] for item in listing["items"]] == [created["id"], text_doc["id"]]

    by_tenant = client.get(
        f"/api/v1/documents?tenant_id={tenant['id']}&kind=file",
        headers=headers,
    ).json()
    assert [item["id"] for item in by_tenant["items"]] == [created["id"]]

    by_query = client.get("/api/v1/documents?q=acta", headers=headers).json()
    assert [item["id"] for item in by_query["items"]] == [text_doc["id"]]

    paged = client.get("/api/v1/documents?limit=1&offset=1", headers=headers).json()
    assert paged["total"] == 2
    assert [item["id"] for item in paged["items"]] == [text_doc["id"]]

    patched = client.patch(
        f"/api/v1/documents/{text_doc['id']}",
        headers=headers,
        json={"name": "Acta editada", "text": "Otro texto", "expiry_date": "2028-01-15"},
    )
    assert patched.status_code == 200, patched.text
    assert patched.json()["name"] == "Acta editada"
    assert patched.json()["text"] == "Otro texto"
    assert patched.json()["expiry_date"] == "2028-01-15"

    null_name = client.patch(
        f"/api/v1/documents/{text_doc['id']}",
        headers=headers,
        json={"name": None},
    )
    assert null_name.status_code == 422

    deleted = client.delete(f"/api/v1/documents/{created['id']}", headers=headers)
    assert deleted.status_code == 204
    assert stored.is_file()
    assert client.get(f"/api/v1/documents/{created['id']}", headers=headers).status_code == 404
    assert (
        client.get(f"/api/v1/documents/{created['id']}/download", headers=headers).status_code
        == 404
    )
    assert (
        client.patch(
            f"/api/v1/documents/{created['id']}",
            headers=headers,
            json={"name": "Fantasma"},
        ).status_code
        == 404
    )
    remaining = client.get("/api/v1/documents", headers=headers).json()
    assert [item["id"] for item in remaining["items"]] == [text_doc["id"]]


def test_documents_updated_since_filter(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    old = create_text_document(client, headers, name="Viejo")
    recent = create_text_document(client, headers, name="Reciente")
    now = datetime.now(UTC)
    row = db_session.get(Document, old["id"])
    assert row is not None
    row.updated_at = now - timedelta(days=20)
    db_session.commit()
    since = (now - timedelta(days=2)).isoformat().replace("+00:00", "Z")
    listing = client.get(f"/api/v1/documents?updated_since={since}", headers=headers).json()
    assert [item["id"] for item in listing["items"]] == [recent["id"]]


def test_documents_reject_invalid_mime_extension_and_missing_file(client) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])

    bad_extension = upload_file_document(
        client,
        headers,
        filename="script.sh",
        mime_type="application/x-sh",
    )
    assert bad_extension.status_code == 400
    assert bad_extension.json()["error"]["code"] == "UNSUPPORTED_FILE_TYPE"

    mismatched = upload_file_document(
        client,
        headers,
        filename="foto.pdf",
        mime_type="image/png",
    )
    assert mismatched.status_code == 400
    assert mismatched.json()["error"]["code"] == "UNSUPPORTED_FILE_TYPE"

    octet_stream = upload_file_document(
        client,
        headers,
        filename="contrato.pdf",
        mime_type="application/octet-stream",
    )
    assert octet_stream.status_code == 400
    assert octet_stream.json()["error"]["code"] == "UNSUPPORTED_FILE_TYPE"

    missing_file = client.post(
        "/api/v1/documents",
        headers=headers,
        data={"name": "Sin archivo", "kind": "file"},
    )
    assert missing_file.status_code == 400
    assert missing_file.json()["error"]["code"] == "DOCUMENT_FILE_REQUIRED"

    allowed = upload_file_document(
        client,
        headers,
        filename="imagen.png",
        content=b"\x89PNG\r\n\x1a\n",
        mime_type="image/png",
    )
    assert allowed.status_code == 201
    assert allowed.json()["mime_type"] == "image/png"


def test_documents_download_missing_file_and_path_traversal_return_not_found(
    client,
    db_session: Session,
    isolated_documents_dir: Path,
    tmp_path: Path,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    created = upload_file_document(client, headers, name="Contrato")
    assert created.status_code == 201, created.text
    document_id = created.json()["id"]

    row = db_session.get(Document, document_id)
    assert row is not None
    assert row.storage_name is not None
    stored = isolated_documents_dir / row.storage_name
    stored.unlink()
    missing = client.get(f"/api/v1/documents/{document_id}/download", headers=headers)
    assert missing.status_code == 404
    assert missing.json()["error"]["code"] == "NOT_FOUND"

    secret = tmp_path / "secreto.pdf"
    secret_bytes = b"%PDF-1.4 secreto fuera de documents_dir"
    secret.write_bytes(secret_bytes)
    traversal = Document(
        realm_id=row.realm_id,
        tenant_id=None,
        name="Traversal",
        kind="file",
        text=None,
        mime_type="application/pdf",
        file_size=len(secret_bytes),
        storage_name="../secreto.pdf",
        expiry_date=None,
    )
    db_session.add(traversal)
    db_session.commit()
    db_session.refresh(traversal)

    blocked = client.get(f"/api/v1/documents/{traversal.id}/download", headers=headers)
    assert blocked.status_code == 404
    assert blocked.json()["error"]["code"] == "NOT_FOUND"
    assert secret_bytes not in blocked.content
    assert secret.is_file()


def test_documents_upload_exactly_25_mb_is_accepted(
    client,
    db_session: Session,
    isolated_documents_dir: Path,
) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    limit_bytes = 25 * 1024 * 1024
    assert limit_bytes == 26214400
    content = b"x" * limit_bytes

    response = upload_file_document(
        client,
        headers,
        name="En el limite",
        filename="limite.pdf",
        content=content,
        mime_type="application/pdf",
    )
    assert response.status_code == 201, response.text
    created = response.json()
    assert created["file_size"] == 26214400

    row = db_session.get(Document, created["id"])
    assert row is not None
    assert row.file_size == 26214400
    assert row.storage_name is not None
    stored = isolated_documents_dir / row.storage_name
    assert stored.is_file()
    assert stored.stat().st_size == 26214400

    download = client.get(f"/api/v1/documents/{created['id']}/download", headers=headers)
    assert download.status_code == 200
    assert download.content == content


def test_documents_reject_oversized_upload(client, isolated_documents_dir: Path) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    too_large = b"x" * (25 * 1024 * 1024 + 1)
    response = upload_file_document(
        client,
        headers,
        filename="enorme.pdf",
        content=too_large,
        mime_type="application/pdf",
    )
    assert response.status_code == 400
    assert response.json()["error"]["code"] == "DOCUMENT_TOO_LARGE"
    assert not isolated_documents_dir.exists() or list(isolated_documents_dir.iterdir()) == []


def test_documents_validate_tenant_belongs_to_realm(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    foreign_tenant = create_tenant(client, other_headers)

    rejected = client.post(
        "/api/v1/documents",
        headers=headers,
        data={"name": "Ajeno", "kind": "text", "text": "x", "tenant_id": foreign_tenant["id"]},
    )
    assert rejected.status_code == 404
    assert rejected.json()["error"]["code"] == "NOT_FOUND"

    missing = client.post(
        "/api/v1/documents",
        headers=headers,
        data={"name": "Fantasma", "kind": "text", "text": "x", "tenant_id": 999999},
    )
    assert missing.status_code == 404


def test_documents_rbac_and_realm_isolation(client, db_session: Session) -> None:
    owner = signup_owner(client)
    headers = bearer(owner["access_token"])
    collaborator = add_collaborator(client, headers)
    collaborator_headers = bearer(collaborator["access_token"])
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])

    created = upload_file_document(client, collaborator_headers)
    assert created.status_code == 201
    document = created.json()
    assert (
        client.get(f"/api/v1/documents/{document['id']}", headers=collaborator_headers).status_code
        == 200
    )
    assert (
        client.get(
            f"/api/v1/documents/{document['id']}/download",
            headers=collaborator_headers,
        ).status_code
        == 200
    )
    assert (
        client.patch(
            f"/api/v1/documents/{document['id']}",
            headers=collaborator_headers,
            json={"name": "Editado"},
        ).status_code
        == 200
    )

    assert client.get("/api/v1/documents").status_code == 401
    assert client.get(f"/api/v1/documents/{document['id']}").status_code == 401
    assert client.get(f"/api/v1/documents/{document['id']}/download").status_code == 401
    assert client.post("/api/v1/documents", data={"name": "x", "kind": "text"}).status_code == 401
    assert (
        client.patch(f"/api/v1/documents/{document['id']}", json={"name": "x"}).status_code
        == 401
    )
    assert client.delete(f"/api/v1/documents/{document['id']}").status_code == 401

    assert client.get("/api/v1/documents", headers=other_headers).json()["items"] == []
    assert (
        client.get(f"/api/v1/documents/{document['id']}", headers=other_headers).status_code == 404
    )
    assert (
        client.get(
            f"/api/v1/documents/{document['id']}/download",
            headers=other_headers,
        ).status_code
        == 404
    )
    assert (
        client.patch(
            f"/api/v1/documents/{document['id']}",
            headers=other_headers,
            json={"name": "Ajeno"},
        ).status_code
        == 404
    )
    assert (
        client.delete(f"/api/v1/documents/{document['id']}", headers=other_headers).status_code
        == 404
    )
    other_upload = upload_file_document(client, other_headers, name="Propio")
    assert other_upload.status_code == 201
    own_list = client.get("/api/v1/documents", headers=headers).json()
    assert [item["id"] for item in own_list["items"]] == [document["id"]]
