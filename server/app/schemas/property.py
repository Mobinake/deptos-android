from datetime import date
from decimal import Decimal
from typing import Any, Literal

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    field_serializer,
    field_validator,
    model_validator,
)

from app.models.property import PropertyKind
from app.schemas.common import TimestampedOut
from app.schemas.decimals import as_decimal, decimal_to_string
from app.schemas.safety import DuplicateWarningOut

MAX_SURFACE = Decimal("99999999.99")
MAX_PRICE = Decimal("999999999999.99")


def _normalize_floor(value: Any) -> str | None:
    if value is None:
        return None
    if isinstance(value, bool):
        raise ValueError("floor debe ser texto o entero.")
    if isinstance(value, int):
        return str(value)
    if isinstance(value, str):
        clean = value.strip()
        return clean or None
    raise ValueError("floor debe ser texto o entero.")


class PropertyCreateIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str = Field(min_length=1, max_length=180)
    type: PropertyKind
    description: str | None = Field(default=None, max_length=2000)
    surface: Decimal | None = Field(default=None, ge=0, le=MAX_SURFACE)
    phone: str | None = Field(default=None, max_length=40)
    digicode: str | None = Field(default=None, max_length=40)
    street1: str | None = Field(default=None, max_length=180)
    street2: str | None = Field(default=None, max_length=180)
    zip_code: str | None = Field(default=None, max_length=20)
    city: str | None = Field(default=None, max_length=120)
    state: str | None = Field(default=None, max_length=120)
    country: str | None = Field(default=None, max_length=120)
    price: Decimal | None = Field(default=None, ge=0, le=MAX_PRICE)
    parent_id: int | None = Field(default=None, ge=1)
    floor: str | None = Field(default=None, max_length=40)

    @field_validator("surface", "price", mode="before")
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)

    @field_validator("floor", mode="before")
    @classmethod
    def _clean_floor(cls, value: Any) -> str | None:
        return _normalize_floor(value)


class PropertyPatchIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str | None = Field(default=None, min_length=1, max_length=180)
    type: PropertyKind | None = None
    description: str | None = Field(default=None, max_length=2000)
    surface: Decimal | None = Field(default=None, ge=0, le=MAX_SURFACE)
    phone: str | None = Field(default=None, max_length=40)
    digicode: str | None = Field(default=None, max_length=40)
    street1: str | None = Field(default=None, max_length=180)
    street2: str | None = Field(default=None, max_length=180)
    zip_code: str | None = Field(default=None, max_length=20)
    city: str | None = Field(default=None, max_length=120)
    state: str | None = Field(default=None, max_length=120)
    country: str | None = Field(default=None, max_length=120)
    price: Decimal | None = Field(default=None, ge=0, le=MAX_PRICE)
    parent_id: int | None = Field(default=None, ge=1)
    floor: str | None = Field(default=None, max_length=40)

    @field_validator("surface", "price", mode="before")
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)

    @field_validator("floor", mode="before")
    @classmethod
    def _clean_floor(cls, value: Any) -> str | None:
        return _normalize_floor(value)

    @model_validator(mode="after")
    def _reject_null_required_fields(self) -> "PropertyPatchIn":
        for field in ("name", "type"):
            if field in self.model_fields_set and getattr(self, field) is None:
                raise ValueError(f"{field} no puede ser nulo.")
        return self


class PropertyOut(TimestampedOut):
    id: int
    name: str
    type: PropertyKind
    description: str | None
    surface: Decimal | None
    phone: str | None
    digicode: str | None
    street1: str | None
    street2: str | None
    zip_code: str | None
    city: str | None
    state: str | None
    country: str | None
    price: Decimal | None
    parent_id: int | None = None
    floor: str | None = None
    status: Literal["occupied", "vacant"] = "vacant"
    duplicate_warning: DuplicateWarningOut | None = None

    @field_serializer("surface", "price")
    def _serialize_decimal(self, value: Decimal | None) -> str | None:
        return decimal_to_string(value)


class CurrentTenantOut(BaseModel):
    id: int
    name: str
    reference: str | None = None
    begin_date: date
    end_date: date
    entry_date: date | None = None
    exit_date: date | None = None
    rent: Decimal

    @field_serializer("rent")
    def _serialize_decimal(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class PropertyDetailOut(PropertyOut):
    current_tenant: CurrentTenantOut | None = None
