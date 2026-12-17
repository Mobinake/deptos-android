from datetime import UTC, datetime
from typing import Any

from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.core.errors import NotFoundError, UnprocessableEntityError
from app.models.realm import Realm
from app.models.template import Template
from app.schemas.common import Page
from app.schemas.template import TemplateCreateIn, TemplateOut, TemplatePatchIn
from app.services import idempotency
from app.services.querying import like_pattern, lock_realm, overlap_cutoff
from app.services.tombstones import record_tombstone

_LIKE_ESCAPE = "\\"


def to_template_out(template: Template) -> TemplateOut:
    return TemplateOut.model_validate(template)


def get_template(db: Session, realm: Realm, template_id: int) -> Template:
    template = db.get(Template, template_id)
    if template is None or template.realm_id != realm.id or template.deleted_at is not None:
        raise NotFoundError("Plantilla no encontrada.")
    return template


def _conditions(
    realm: Realm,
    *,
    q: str | None,
    kind: str | None,
    updated_since: datetime | None,
) -> list[Any]:
    conditions: list[Any] = [
        Template.realm_id == realm.id,
        Template.deleted_at.is_(None),
    ]
    if kind is not None:
        conditions.append(Template.kind == kind)
    if q:
        pattern = like_pattern(q)
        conditions.append(
            or_(
                Template.name.ilike(pattern, escape=_LIKE_ESCAPE),
                Template.description.ilike(pattern, escape=_LIKE_ESCAPE),
            )
        )
    if updated_since is not None:
        conditions.append(Template.updated_at > overlap_cutoff(updated_since))
    return conditions


def list_templates(
    db: Session,
    realm: Realm,
    *,
    limit: int,
    offset: int,
    q: str | None = None,
    kind: str | None = None,
    updated_since: datetime | None = None,
) -> Page[TemplateOut]:
    conditions = _conditions(realm, q=q, kind=kind, updated_since=updated_since)
    total = db.scalar(select(func.count()).select_from(Template).where(*conditions)) or 0
    rows = db.scalars(
        select(Template)
        .where(*conditions)
        .order_by(Template.id)
        .limit(limit)
        .offset(offset)
    ).all()
    return Page[TemplateOut](
        items=[to_template_out(row) for row in rows],
        total=total,
        limit=limit,
        offset=offset,
    )


def create_template(
    db: Session,
    realm: Realm,
    payload: TemplateCreateIn,
    *,
    idempotency_request: idempotency.IdempotencyRequest | None = None,
    commit: bool = True,
) -> idempotency.IdempotentOutcome:
    lock_realm(db, realm.id)
    if idempotency_request is not None:
        replayed = idempotency.replay(db, realm.id, idempotency_request)
        if replayed is not None:
            return replayed

    template = Template(realm_id=realm.id, **payload.model_dump())
    db.add(template)
    db.flush()
    body = to_template_out(template).model_dump(mode="json")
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
        db.refresh(template)
    return idempotency.IdempotentOutcome(status_code=201, body=body, replayed=False)


def update_template(
    db: Session,
    realm: Realm,
    template_id: int,
    payload: TemplatePatchIn,
    *,
    commit: bool = True,
) -> TemplateOut:
    lock_realm(db, realm.id)
    template = get_template(db, realm, template_id)
    changes = payload.model_dump(exclude_unset=True)
    final_kind = changes.get("kind", template.kind)
    final_text = changes.get("text", template.text)
    if final_kind == "text" and not (final_text and final_text.strip()):
        raise UnprocessableEntityError(
            "text es obligatorio cuando kind=text.",
            code="VALIDATION_ERROR",
        )
    for field, value in changes.items():
        setattr(template, field, value)
    template.updated_at = datetime.now(UTC)
    if commit:
        db.commit()
        db.refresh(template)
    else:
        db.flush()
    return to_template_out(template)


def delete_template(
    db: Session,
    realm: Realm,
    template_id: int,
    *,
    commit: bool = True,
) -> None:
    lock_realm(db, realm.id)
    template = get_template(db, realm, template_id)
    now = datetime.now(UTC)
    template.deleted_at = now
    template.updated_at = now
    record_tombstone(db, realm.id, "template", template.id, now)
    if commit:
        db.commit()
    else:
        db.flush()
