import re
from datetime import date, datetime

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    field_serializer,
    field_validator,
    model_validator,
)

from app.schemas.common import utc_isoformat

_CODE_PATTERN = re.compile(r"^[a-z0-9][a-z0-9_-]{0,63}$")


class ReceiptSeriesCreateIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str | None = Field(default=None, max_length=120)
    prefix: str = Field(min_length=1, max_length=20)
    initial_number: int = Field(default=1, ge=1, le=999999999)
    timbrado: str | None = Field(default=None, max_length=40)
    valid_from: date | None = None
    valid_until: date | None = None
    active: bool = False

    @model_validator(mode="after")
    def _validate_validity_range(self) -> "ReceiptSeriesCreateIn":
        if (
            self.valid_from is not None
            and self.valid_until is not None
            and self.valid_until < self.valid_from
        ):
            raise ValueError("valid_until no puede ser anterior a valid_from.")
        return self


class ReceiptSeriesPatchIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str | None = Field(default=None, max_length=120)
    prefix: str | None = Field(default=None, min_length=1, max_length=20)
    initial_number: int | None = Field(default=None, ge=1, le=999999999)
    timbrado: str | None = Field(default=None, max_length=40)
    valid_from: date | None = None
    valid_until: date | None = None
    active: bool | None = None

    @model_validator(mode="after")
    def _reject_null_required_fields(self) -> "ReceiptSeriesPatchIn":
        for field in ("prefix", "initial_number", "active"):
            if field in self.model_fields_set and getattr(self, field) is None:
                raise ValueError(f"{field} no puede ser nulo.")
        if (
            self.valid_from is not None
            and self.valid_until is not None
            and self.valid_until < self.valid_from
        ):
            raise ValueError("valid_until no puede ser anterior a valid_from.")
        return self


class ReceiptSeriesOut(BaseModel):
    id: int
    name: str | None
    prefix: str
    initial_number: int
    current_number: int | None
    next_number: int
    timbrado: str | None
    valid_from: date | None
    valid_until: date | None
    active: bool
    created_at: datetime
    updated_at: datetime

    @field_serializer("created_at", "updated_at")
    def _serialize_timestamp(self, value: datetime) -> str:
        return utc_isoformat(value)


class PaymentMethodCreateIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str = Field(min_length=1, max_length=120)
    code: str | None = Field(default=None, max_length=64)
    active: bool = True

    @field_validator("code")
    @classmethod
    def _code(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = value.strip().lower()
        if _CODE_PATTERN.match(clean) is None:
            raise ValueError(
                "code debe contener minúsculas, dígitos, guiones o guiones bajos."
            )
        return clean


class PaymentMethodPatchIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str | None = Field(default=None, min_length=1, max_length=120)
    active: bool | None = None

    @model_validator(mode="after")
    def _validate_patch(self) -> "PaymentMethodPatchIn":
        if not self.model_fields_set:
            raise ValueError("Debe indicar al menos un campo para actualizar.")
        for field in ("name", "active"):
            if field in self.model_fields_set and getattr(self, field) is None:
                raise ValueError(f"{field} no puede ser nulo.")
        return self


class PaymentMethodOut(BaseModel):
    id: int
    code: str
    name: str
    is_standard: bool
    active: bool
    created_at: datetime
    updated_at: datetime

    @field_serializer("created_at", "updated_at")
    def _serialize_timestamp(self, value: datetime) -> str:
        return utc_isoformat(value)
