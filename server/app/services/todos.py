from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.models.lease import Lease
from app.models.property import Property
from app.models.realm import Realm
from app.models.tenant import Tenant
from app.schemas.todo import TodoListOut, TodoOut

_TODO_CONTRACT = "setup_contract"
_TODO_PROPERTY = "setup_property"
_TODO_TENANT = "setup_tenant"
_TODO_EMAIL = "setup_email"


def _has_rows(
    db: Session,
    model: type[Property] | type[Lease] | type[Tenant],
    realm: Realm,
) -> bool:
    count = db.scalar(select(func.count()).select_from(model).where(model.realm_id == realm.id))
    return bool(count)


def _smtp_configured(realm: Realm) -> bool:
    config = realm.smtp_config or {}
    return bool(config.get("server"))


def build_todos(db: Session, realm: Realm) -> TodoListOut:
    has_property = _has_rows(db, Property, realm)
    has_lease = _has_rows(db, Lease, realm)
    has_tenant = _has_rows(db, Tenant, realm)
    return TodoListOut(
        items=[
            TodoOut(
                key=_TODO_CONTRACT,
                label="Crear una plantilla de contrato",
                completed=has_lease,
                blocked=False,
                optional=False,
            ),
            TodoOut(
                key=_TODO_PROPERTY,
                label="Crear una propiedad",
                completed=has_property,
                blocked=False,
                optional=False,
            ),
            TodoOut(
                key=_TODO_TENANT,
                label="Crear un inquilino",
                completed=has_tenant,
                blocked=not (has_lease and has_property),
                optional=False,
            ),
            TodoOut(
                key=_TODO_EMAIL,
                label="Configurar el correo SMTP",
                completed=_smtp_configured(realm),
                blocked=False,
                optional=True,
            ),
        ]
    )
