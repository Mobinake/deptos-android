from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator

from app.schemas.common import TimestampedOut

TemplateKind = Literal["text", "file_descriptor"]


class TemplateCreateIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str = Field(min_length=1, max_length=180)
    description: str | None = Field(default=None, max_length=2000)
    kind: TemplateKind = "text"
    text: str | None = None

    @model_validator(mode="after")
    def _require_text(self) -> "TemplateCreateIn":
        if self.kind == "text" and not (self.text and self.text.strip()):
            raise ValueError("text es obligatorio cuando kind=text.")
        return self


class TemplatePatchIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str | None = Field(default=None, min_length=1, max_length=180)
    description: str | None = Field(default=None, max_length=2000)
    kind: TemplateKind | None = None
    text: str | None = None

    @model_validator(mode="after")
    def _validate_patch(self) -> "TemplatePatchIn":
        for field in ("name", "kind"):
            if field in self.model_fields_set and getattr(self, field) is None:
                raise ValueError(f"{field} no puede ser nulo.")
        if (
            self.kind == "text"
            and "text" in self.model_fields_set
            and not (self.text and self.text.strip())
        ):
            raise ValueError("text es obligatorio cuando kind=text.")
        return self


class TemplateOut(TimestampedOut):
    id: int
    realm_id: int
    name: str
    description: str | None
    kind: TemplateKind
    text: str | None
