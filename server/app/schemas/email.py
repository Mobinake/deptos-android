from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_serializer, field_validator

from app.schemas.common import utc_isoformat
from app.schemas.validators import clean_email

EmailKind = Literal["rent_notice", "receipt", "test"]
EmailStatus = Literal["sent", "failed"]


class EmailSendIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    tenant_id: int | None = Field(default=None, ge=1)
    to_email: str = Field(max_length=320)
    subject: str = Field(min_length=1, max_length=255)
    body: str
    template_id: int | None = Field(default=None, ge=1)
    document_id: int | None = Field(default=None, ge=1)
    kind: Literal["rent_notice", "receipt"] = "rent_notice"

    @field_validator("to_email")
    @classmethod
    def _email(cls, value: str) -> str:
        return clean_email(value)


class SmtpTestIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    to_email: str | None = Field(default=None, max_length=320)

    @field_validator("to_email")
    @classmethod
    def _email(cls, value: str | None) -> str | None:
        return clean_email(value) if value else None


class SmtpTestOut(BaseModel):
    status: Literal["sent"] = "sent"


class EmailLogOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: int
    realm_id: int
    tenant_id: int | None
    template_id: int | None
    document_id: int | None
    to_email: str
    subject: str
    body: str | None
    kind: EmailKind
    status: EmailStatus
    error: str | None
    sent_at: datetime | None
    created_at: datetime

    @field_serializer("created_at")
    def _serialize_created_at(self, value: datetime) -> str:
        return utc_isoformat(value)

    @field_serializer("sent_at")
    def _serialize_sent_at(self, value: datetime | None) -> str | None:
        return utc_isoformat(value) if value is not None else None
