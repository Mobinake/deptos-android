from datetime import date
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator

from app.schemas.common import TimestampedOut

DocumentKind = Literal["text", "file"]


class DocumentCreateIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str = Field(min_length=1, max_length=255)
    tenant_id: int | None = Field(default=None, ge=1)
    kind: Literal["text"] = "text"
    text: str | None = None
    expiry_date: date | None = None


class DocumentPatchIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str | None = Field(default=None, min_length=1, max_length=255)
    expiry_date: date | None = None
    text: str | None = None

    @model_validator(mode="after")
    def _reject_null_name(self) -> "DocumentPatchIn":
        if "name" in self.model_fields_set and self.name is None:
            raise ValueError("name no puede ser nulo.")
        return self


class DocumentOut(TimestampedOut):
    id: int
    realm_id: int
    tenant_id: int | None
    name: str
    kind: DocumentKind
    text: str | None
    mime_type: str | None
    file_size: int | None
    expiry_date: date | None
