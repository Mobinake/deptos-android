from collections.abc import Mapping
from datetime import date as Date
from datetime import datetime
from decimal import Decimal
from typing import Any

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    field_serializer,
    field_validator,
    model_validator,
)

from app.models.rent import RentLineKind, RentLineSource, RentStatus
from app.models.tenant import PaymentType
from app.schemas.common import TimestampedOut, utc_isoformat
from app.schemas.decimals import as_decimal, decimal_to_string
from app.schemas.property import MAX_PRICE


class RentLineItemOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: int
    kind: RentLineKind
    source: RentLineSource
    description: str
    amount: Decimal
    property_id: int | None
    created_at: datetime

    @field_serializer("amount")
    def _serialize_amount(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"

    @field_serializer("created_at")
    def _serialize_created_at(self, value: datetime) -> str:
        return utc_isoformat(value)


class RentPaymentIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    date: Date
    amount: Decimal = Field(gt=0, le=MAX_PRICE)
    payment_type: PaymentType | None = None
    payment_method: str | None = Field(default=None, max_length=64)
    reference: str | None = Field(default=None, max_length=120)

    @field_validator("amount", mode="before")
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)

    @model_validator(mode="after")
    def _require_payment_method(self) -> "RentPaymentIn":
        if self.payment_type is None and not (self.payment_method and self.payment_method.strip()):
            raise ValueError("payment_type o payment_method es obligatorio.")
        return self


class RentPaymentsCreateIn(BaseModel):
    model_config = ConfigDict(extra="forbid")

    payments: list[RentPaymentIn] = Field(min_length=1, max_length=50)

    @model_validator(mode="before")
    @classmethod
    def _normalize_single_or_batch(cls, value: Any) -> Any:
        if not isinstance(value, Mapping):
            return value
        if "payments" in value:
            single_keys = {"date", "amount", "payment_type", "payment_method", "reference"}
            if any(key in value for key in single_keys):
                raise ValueError("No mezclar payments con campos de pago individual.")
            return value
        single_fields = ("date", "amount", "payment_type", "payment_method", "reference")
        if any(key in value for key in single_fields):
            return {"payments": [dict(value)]}
        return value


class RentPaymentOut(TimestampedOut):
    id: int
    date: Date
    amount: Decimal
    payment_type: PaymentType
    payment_method: str | None = None
    payment_method_label: str | None = None
    receipt_series_id: int | None = None
    receipt_number: int | None = None
    receipt_prefix: str | None = None
    receipt_label: str | None = None
    reference: str | None

    @field_serializer("amount")
    def _serialize_amount(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class RentSummaryOut(TimestampedOut):
    id: int
    tenant_id: int
    tenant_name: str
    term: int
    period_start: Date
    period_end: Date
    due_date: Date
    pre_tax_amount: Decimal
    charges: Decimal
    debts: Decimal
    discount: Decimal
    vat: Decimal
    balance: Decimal
    grand_total: Decimal
    payment: Decimal
    remaining: Decimal
    status: RentStatus

    @field_serializer(
        "pre_tax_amount",
        "charges",
        "debts",
        "discount",
        "vat",
        "balance",
        "grand_total",
        "payment",
        "remaining",
    )
    def _serialize_decimal(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class RentMonthTotalsOut(BaseModel):
    count: int
    paid_count: int
    partially_paid_count: int
    unpaid_count: int
    not_due_count: int
    pre_tax_amount: Decimal
    charges: Decimal
    debts: Decimal
    discount: Decimal
    vat: Decimal
    balance: Decimal
    grand_total: Decimal
    payment: Decimal
    remaining: Decimal

    @field_serializer(
        "pre_tax_amount",
        "charges",
        "debts",
        "discount",
        "vat",
        "balance",
        "grand_total",
        "payment",
        "remaining",
    )
    def _serialize_decimal(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class MonthlyRentsOut(BaseModel):
    year: int
    month: int
    items: list[RentSummaryOut]
    totals: RentMonthTotalsOut


class TenantRentsOut(BaseModel):
    tenant_id: int
    tenant_name: str
    items: list[RentSummaryOut]


class RentTotalOut(BaseModel):
    pre_tax_amount: Decimal
    charges: Decimal
    debts: Decimal
    discount: Decimal
    vat: Decimal
    balance: Decimal
    grand_total: Decimal
    payment: Decimal
    remaining: Decimal

    @field_serializer(
        "pre_tax_amount",
        "charges",
        "debts",
        "discount",
        "vat",
        "balance",
        "grand_total",
        "payment",
        "remaining",
    )
    def _serialize_decimal(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class RentDetailOut(TimestampedOut):
    id: int
    tenant_id: int
    tenant_name: str
    term: int
    period_start: Date
    period_end: Date
    due_date: Date
    status: RentStatus
    pre_tax_amounts: list[RentLineItemOut]
    charges: list[RentLineItemOut]
    debts: list[RentLineItemOut]
    discounts: list[RentLineItemOut]
    vats: list[RentLineItemOut]
    payments: list[RentPaymentOut]
    total: RentTotalOut


class RentAdjustmentItemIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    description: str = Field(min_length=1, max_length=255)
    amount: Decimal = Field(gt=0, le=MAX_PRICE)
    property_id: int | None = Field(default=None, ge=1)

    @field_validator("amount", mode="before")
    @classmethod
    def _normalize_decimal(cls, value: Any) -> Decimal | None:
        return as_decimal(value)


class RentAdjustmentsIn(BaseModel):
    model_config = ConfigDict(extra="forbid")

    debts: list[RentAdjustmentItemIn] | None = Field(default=None, max_length=50)
    discounts: list[RentAdjustmentItemIn] | None = Field(default=None, max_length=50)

    @model_validator(mode="after")
    def _reject_null_lists(self) -> "RentAdjustmentsIn":
        for field in ("debts", "discounts"):
            if field in self.model_fields_set and getattr(self, field) is None:
                raise ValueError(f"{field} no puede ser nulo.")
        return self
