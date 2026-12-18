from datetime import date as Date
from datetime import datetime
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

from app.models.tenant import PaymentType, SecurityDepositKind
from app.schemas.common import TimestampedOut, utc_isoformat
from app.schemas.decimals import as_decimal, decimal_to_string
from app.schemas.property import MAX_PRICE
from app.schemas.safety import DuplicateWarningOut
from app.schemas.validators import clean_email

MAX_VAT_RATIO = Decimal("9999.99")
_VAT_RATIO_DESCRIPTION = (
    "Alícuota de IVA expresada en porcentaje (escala 0–100; ej. '10.00' para 10%, "
    "'21.00' para 21%). El servidor divide este valor por 100 al calcular el impuesto."
)


class ExpenseIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    title: str = Field(min_length=1, max_length=180)
    amount: Decimal = Field(ge=0, le=MAX_PRICE)
    begin_date: Date | None = None
    end_date: Date | None = None

    @field_validator("amount", mode="before")
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)


class ExpenseOut(BaseModel):
    title: str
    amount: Decimal
    begin_date: Date | None = None
    end_date: Date | None = None

    @field_validator("amount", mode="before")
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)

    @field_serializer("amount")
    def _serialize_decimal(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class TenantContactIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str = Field(min_length=1, max_length=180)
    email: str | None = Field(default=None, max_length=254)
    phone1: str | None = Field(default=None, max_length=40)
    phone2: str | None = Field(default=None, max_length=40)

    @field_validator("email")
    @classmethod
    def _email(cls, value: str | None) -> str | None:
        return clean_email(value) if value else None


class TenantContactOut(BaseModel):
    id: int
    name: str
    email: str | None
    phone1: str | None
    phone2: str | None


class TenantPropertyIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    property_id: int = Field(ge=1)
    rent: Decimal = Field(default=Decimal("0"), ge=0, le=MAX_PRICE)
    expenses: list[ExpenseIn] = Field(default_factory=list)
    entry_date: Date | None = None
    exit_date: Date | None = None

    @field_validator("rent", mode="before")
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)

    @model_validator(mode="after")
    def _validate_date_range(self) -> "TenantPropertyIn":
        if (
            self.entry_date is not None
            and self.exit_date is not None
            and self.exit_date < self.entry_date
        ):
            raise ValueError("exit_date no puede ser anterior a entry_date.")
        return self


class TenantPropertyOut(BaseModel):
    id: int
    property_id: int
    rent: Decimal
    expenses: list[ExpenseOut]
    entry_date: Date | None
    exit_date: Date | None

    @field_serializer("rent")
    def _serialize_decimal(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class TenantCreateIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    reference: str | None = Field(default=None, max_length=60)
    lease_id: int = Field(ge=1)
    name: str = Field(min_length=1, max_length=180)
    is_company: bool = False
    company: str | None = Field(default=None, max_length=180)
    manager: str | None = Field(default=None, max_length=180)
    legal_form: str | None = Field(default=None, max_length=80)
    tax_id: str | None = Field(default=None, max_length=40)
    capital: Decimal | None = Field(default=None, ge=0, le=MAX_PRICE)
    street1: str | None = Field(default=None, max_length=180)
    street2: str | None = Field(default=None, max_length=180)
    zip_code: str | None = Field(default=None, max_length=20)
    city: str | None = Field(default=None, max_length=120)
    state: str | None = Field(default=None, max_length=120)
    country: str | None = Field(default=None, max_length=120)
    begin_date: Date
    end_date: Date
    is_vat: bool = False
    vat_ratio: Decimal = Field(
        default=Decimal("0"),
        ge=0,
        le=MAX_VAT_RATIO,
        description=_VAT_RATIO_DESCRIPTION,
    )
    discount: Decimal = Field(default=Decimal("0"), ge=0, le=MAX_PRICE)
    expected_security_deposit: Decimal | None = Field(default=None, ge=0, le=MAX_PRICE)
    contacts: list[TenantContactIn] = Field(default_factory=list)
    properties: list[TenantPropertyIn] = Field(min_length=1)

    @field_validator(
        "capital",
        "vat_ratio",
        "discount",
        "expected_security_deposit",
        mode="before",
    )
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)

    @model_validator(mode="after")
    def _validate_date_range(self) -> "TenantCreateIn":
        if self.end_date < self.begin_date:
            raise ValueError("end_date no puede ser anterior a begin_date.")
        return self


class TenantPatchIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    reference: str | None = Field(default=None, max_length=60)
    lease_id: int | None = Field(default=None, ge=1)
    name: str | None = Field(default=None, min_length=1, max_length=180)
    is_company: bool | None = None
    company: str | None = Field(default=None, max_length=180)
    manager: str | None = Field(default=None, max_length=180)
    legal_form: str | None = Field(default=None, max_length=80)
    tax_id: str | None = Field(default=None, max_length=40)
    capital: Decimal | None = Field(default=None, ge=0, le=MAX_PRICE)
    street1: str | None = Field(default=None, max_length=180)
    street2: str | None = Field(default=None, max_length=180)
    zip_code: str | None = Field(default=None, max_length=20)
    city: str | None = Field(default=None, max_length=120)
    state: str | None = Field(default=None, max_length=120)
    country: str | None = Field(default=None, max_length=120)
    begin_date: Date | None = None
    end_date: Date | None = None
    termination_date: Date | None = None
    is_vat: bool | None = None
    vat_ratio: Decimal | None = Field(
        default=None,
        ge=0,
        le=MAX_VAT_RATIO,
        description=_VAT_RATIO_DESCRIPTION,
    )
    discount: Decimal | None = Field(default=None, ge=0, le=MAX_PRICE)
    expected_security_deposit: Decimal | None = Field(default=None, ge=0, le=MAX_PRICE)
    contacts: list[TenantContactIn] | None = None
    properties: list[TenantPropertyIn] | None = Field(default=None, min_length=1)

    @field_validator(
        "capital",
        "vat_ratio",
        "discount",
        "expected_security_deposit",
        mode="before",
    )
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)

    @model_validator(mode="after")
    def _reject_null_required_fields(self) -> "TenantPatchIn":
        for field in (
            "name",
            "lease_id",
            "begin_date",
            "end_date",
            "is_vat",
            "vat_ratio",
            "discount",
            "is_company",
            "contacts",
            "properties",
        ):
            if field in self.model_fields_set and getattr(self, field) is None:
                raise ValueError(f"{field} no puede ser nulo.")
        return self


class SecurityDepositCreateIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    kind: SecurityDepositKind
    amount: Decimal = Field(gt=0, le=MAX_PRICE)
    date: Date
    payment_type: PaymentType | None = None
    payment_method: str | None = Field(default=None, max_length=64)
    reference: str | None = Field(default=None, max_length=120)

    @field_validator("amount", mode="before")
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)

    @model_validator(mode="after")
    def _require_payment_method(self) -> "SecurityDepositCreateIn":
        if self.payment_type is None and not (self.payment_method and self.payment_method.strip()):
            raise ValueError("payment_type o payment_method es obligatorio.")
        return self


class SecurityDepositOut(TimestampedOut):
    id: int
    kind: SecurityDepositKind
    amount: Decimal
    date: Date
    payment_type: PaymentType
    payment_method: str | None = None
    payment_method_label: str | None = None
    reference: str | None

    @field_serializer("amount")
    def _serialize_decimal(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class TenantOut(TimestampedOut):
    id: int
    reference: str | None
    lease_id: int
    name: str
    is_company: bool
    company: str | None
    manager: str | None
    legal_form: str | None
    tax_id: str | None
    capital: Decimal | None
    street1: str | None
    street2: str | None
    zip_code: str | None
    city: str | None
    state: str | None
    country: str | None
    begin_date: Date
    end_date: Date
    termination_date: Date | None
    is_vat: bool
    vat_ratio: Decimal = Field(description=_VAT_RATIO_DESCRIPTION)
    discount: Decimal
    expected_security_deposit: Decimal | None
    renewal_count: int
    last_renewed_at: datetime | None
    status: Literal["active", "terminated"]
    contacts: list[TenantContactOut]
    properties: list[TenantPropertyOut]
    deposits: list[SecurityDepositOut]
    deposit_balance: str
    duplicate_warning: DuplicateWarningOut | None = None

    @field_serializer(
        "capital",
        "vat_ratio",
        "discount",
        "expected_security_deposit",
    )
    def _serialize_decimal(self, value: Decimal | None) -> str | None:
        return decimal_to_string(value)

    @field_serializer("last_renewed_at")
    def _serialize_last_renewed_at(self, value: datetime | None) -> str | None:
        return utc_isoformat(value) if value is not None else None


class TenantTerminateIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    termination_date: Date
    refund_deposit_amount: Decimal | None = Field(default=None, ge=0, le=MAX_PRICE)
    refund_payment_type: PaymentType | None = None
    refund_reference: str | None = Field(default=None, max_length=120)
    notes: str | None = Field(default=None, max_length=1000)

    @field_validator("refund_deposit_amount", mode="before")
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)


class TerminationSettlementOut(BaseModel):
    termination_date: Date
    final_rent_balance: Decimal
    deposit_received: Decimal
    deposit_refunded: Decimal
    deposit_net: Decimal
    net_settlement: Decimal
    closed_future_rents_count: int
    recalculated_rents_count: int
    notes: str | None = None

    @field_serializer(
        "final_rent_balance",
        "deposit_received",
        "deposit_refunded",
        "deposit_net",
        "net_settlement",
    )
    def _serialize_decimal(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class ReleasedPropertyOut(BaseModel):
    property_id: int
    property_name: str
    entry_date: Date | None
    exit_date: Date
    status: Literal["occupied", "vacant"] = "vacant"


class TenantTerminationOut(BaseModel):
    tenant: TenantOut
    settlement: TerminationSettlementOut
    released_properties: list[ReleasedPropertyOut]
