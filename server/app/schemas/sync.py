from datetime import datetime
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator

from app.schemas.document import DocumentOut
from app.schemas.lease import LeaseOut
from app.schemas.property import PropertyOut
from app.schemas.rent import RentSummaryOut
from app.schemas.template import TemplateOut
from app.schemas.tenant import TenantOut

EntityType = Literal["property", "lease", "tenant", "template", "document"]
OperationType = Literal["create", "update", "delete"]


class SyncPullIn(BaseModel):
    model_config = ConfigDict(extra="forbid")

    since: datetime | None = None


class SyncPullOut(BaseModel):
    server_time: str
    properties: list[PropertyOut]
    leases: list[LeaseOut]
    tenants: list[TenantOut]
    rents: list[RentSummaryOut] = Field(default_factory=list)
    templates: list[TemplateOut] = Field(default_factory=list)
    documents: list[DocumentOut] = Field(default_factory=list)
    removed_property_ids: list[int] = Field(default_factory=list)
    removed_lease_ids: list[int] = Field(default_factory=list)
    removed_tenant_ids: list[int] = Field(default_factory=list)
    removed_rent_ids: list[int] = Field(default_factory=list)
    removed_template_ids: list[int] = Field(default_factory=list)
    removed_document_ids: list[int] = Field(default_factory=list)


class SyncPushOpIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    idempotency_key: str = Field(min_length=1, max_length=255)
    entity_type: EntityType
    operation: OperationType
    entity_id: int | None = None
    payload: dict[str, Any] | None = None

    @model_validator(mode="after")
    def _validate_operation_shape(self) -> "SyncPushOpIn":
        if self.operation in {"update", "delete"} and self.entity_id is None:
            raise ValueError("entity_id es requerido para update/delete.")
        if self.operation in {"create", "update"} and self.payload is None:
            raise ValueError("payload es requerido para create/update.")
        return self


class SyncPushErrorOut(BaseModel):
    code: str
    message: str


class SyncPushResultOut(BaseModel):
    idempotency_key: str
    status: Literal["synced", "conflict"]
    entity_id: int | None = None
    error: SyncPushErrorOut | None = None


class SyncPushIn(BaseModel):
    model_config = ConfigDict(extra="forbid")

    operations: list[SyncPushOpIn] = Field(min_length=1, max_length=100)


class SyncPushOut(BaseModel):
    results: list[SyncPushResultOut]
