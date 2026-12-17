import smtplib
from datetime import UTC, datetime
from email.message import EmailMessage
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.crypto import decrypt_secret
from app.core.errors import BadRequestError, NotFoundError
from app.models.document import Document
from app.models.email_log import EmailLog
from app.models.realm import Realm
from app.models.template import Template
from app.models.tenant import Tenant
from app.schemas.common import Page
from app.schemas.email import EmailLogOut, EmailSendIn, SmtpTestIn, SmtpTestOut

_SMTP_TIMEOUT = 15
_MAX_ERROR_LENGTH = 1000


def _smtp_config(realm: Realm) -> dict[str, Any]:
    config = realm.smtp_config or {}
    if not config.get("server") or not config.get("from_email"):
        raise BadRequestError("SMTP no configurado.", code="SMTP_NOT_CONFIGURED")
    return config


def _smtp_password(config: dict[str, Any]) -> str | None:
    encrypted = config.get("password_encrypted")
    if encrypted:
        return decrypt_secret(str(encrypted))
    legacy = config.get("password")
    if legacy:
        return str(legacy)
    return None


def _plain_password(config: dict[str, Any]) -> str | None:
    try:
        return _smtp_password(config)
    except Exception:
        return None


def _safe_error(exc: Exception, password: str | None) -> str:
    message = f"{type(exc).__name__}: {exc}"
    if password:
        message = message.replace(password, "***")
    return message[:_MAX_ERROR_LENGTH]


def _build_message(
    config: dict[str, Any],
    to_email: str,
    subject: str,
    body: str,
) -> EmailMessage:
    message = EmailMessage()
    message["From"] = config["from_email"]
    message["To"] = to_email
    message["Subject"] = subject
    reply_to = config.get("reply_to_email")
    if reply_to:
        message["Reply-To"] = reply_to
    message.set_content(body)
    return message


def _deliver(config: dict[str, Any], message: EmailMessage) -> None:
    encryption = str(config.get("encryption") or "none").lower()
    server = str(config["server"])
    port = config.get("port")
    user = config.get("user")
    password = _smtp_password(config)
    if encryption == "ssl":
        client: smtplib.SMTP = smtplib.SMTP_SSL(
            server,
            int(port or 465),
            timeout=_SMTP_TIMEOUT,
        )
        use_starttls = False
    elif encryption in {"tls", "starttls"}:
        client = smtplib.SMTP(server, int(port or 587), timeout=_SMTP_TIMEOUT)
        use_starttls = True
    else:
        client = smtplib.SMTP(server, int(port or 25), timeout=_SMTP_TIMEOUT)
        use_starttls = False
    with client:
        if use_starttls:
            client.starttls()
        if user and password:
            client.login(str(user), password)
        client.send_message(message)


def _validate_tenant(db: Session, realm: Realm, tenant_id: int | None) -> None:
    if tenant_id is None:
        return
    tenant = db.get(Tenant, tenant_id)
    if tenant is None or tenant.realm_id != realm.id:
        raise NotFoundError("Inquilino no encontrado.")


def _validate_template(db: Session, realm: Realm, template_id: int | None) -> None:
    if template_id is None:
        return
    template = db.get(Template, template_id)
    if template is None or template.realm_id != realm.id or template.deleted_at is not None:
        raise NotFoundError("Plantilla no encontrada.")


def _validate_document(db: Session, realm: Realm, document_id: int | None) -> None:
    if document_id is None:
        return
    document = db.get(Document, document_id)
    if document is None or document.realm_id != realm.id or document.deleted_at is not None:
        raise NotFoundError("Documento no encontrado.")


def to_email_log_out(log: EmailLog) -> EmailLogOut:
    return EmailLogOut.model_validate(log)


def send_email(db: Session, realm: Realm, payload: EmailSendIn) -> EmailLogOut:
    _validate_tenant(db, realm, payload.tenant_id)
    _validate_template(db, realm, payload.template_id)
    _validate_document(db, realm, payload.document_id)
    config = _smtp_config(realm)

    log = EmailLog(
        realm_id=realm.id,
        tenant_id=payload.tenant_id,
        template_id=payload.template_id,
        document_id=payload.document_id,
        to_email=payload.to_email,
        subject=payload.subject,
        body=payload.body,
        kind=payload.kind,
        status="failed",
        error=None,
        sent_at=None,
    )
    try:
        message = _build_message(config, payload.to_email, payload.subject, payload.body)
        _deliver(config, message)
    except Exception as exc:
        log.status = "failed"
        log.error = _safe_error(exc, _plain_password(config))
    else:
        log.status = "sent"
        log.sent_at = datetime.now(UTC)
    db.add(log)
    db.commit()
    db.refresh(log)
    return to_email_log_out(log)


def send_test_email(
    db: Session,
    realm: Realm,
    payload: SmtpTestIn | None,
) -> SmtpTestOut:
    config = _smtp_config(realm)
    target = (payload.to_email if payload is not None else None) or config.get("from_email")
    if not target:
        raise BadRequestError("SMTP no configurado.", code="SMTP_NOT_CONFIGURED")
    subject = "Correo de prueba"
    body = "Este es un correo de prueba enviado desde Deptos."
    log = EmailLog(
        realm_id=realm.id,
        tenant_id=None,
        template_id=None,
        document_id=None,
        to_email=str(target),
        subject=subject,
        body=body,
        kind="test",
        status="failed",
        error=None,
        sent_at=None,
    )
    try:
        message = _build_message(config, str(target), subject, body)
        _deliver(config, message)
    except Exception as exc:
        log.status = "failed"
        log.error = _safe_error(exc, _plain_password(config))
        db.add(log)
        db.commit()
        raise BadRequestError(
            "No se pudo enviar el correo de prueba.",
            code="SMTP_SEND_FAILED",
            details={"error": log.error},
        ) from exc
    log.status = "sent"
    log.sent_at = datetime.now(UTC)
    db.add(log)
    db.commit()
    return SmtpTestOut(status="sent")


def list_emails(
    db: Session,
    realm: Realm,
    *,
    limit: int,
    offset: int,
    tenant_id: int | None = None,
) -> Page[EmailLogOut]:
    conditions: list[Any] = [EmailLog.realm_id == realm.id]
    if tenant_id is not None:
        conditions.append(EmailLog.tenant_id == tenant_id)
    total = db.scalar(select(func.count()).select_from(EmailLog).where(*conditions)) or 0
    rows = db.scalars(
        select(EmailLog)
        .where(*conditions)
        .order_by(EmailLog.id)
        .limit(limit)
        .offset(offset)
    ).all()
    return Page[EmailLogOut](
        items=[to_email_log_out(row) for row in rows],
        total=total,
        limit=limit,
        offset=offset,
    )
