from datetime import date, datetime
from decimal import Decimal
from typing import Literal

from pydantic import BaseModel, field_serializer

from app.schemas.common import utc_isoformat
from app.schemas.decimals import decimal_to_string


class ReminderThresholdsOut(BaseModel):
    unpaid_days: int
    contract_days: int
    document_days: int


class UnpaidRentReminderOut(BaseModel):
    term: int
    period_start: date
    due_date: date
    days_overdue: int
    amount: Decimal
    status: Literal["unpaid", "partially_paid"]

    @field_serializer("amount")
    def _serialize_amount(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class ContractReminderOut(BaseModel):
    end_date: date
    days_remaining: int


class DocumentReminderOut(BaseModel):
    document_id: int
    name: str
    expiry_date: date
    days_until_expiry: int
    expired: bool


class TenantReminderOut(BaseModel):
    tenant_id: int
    tenant_name: str
    tenant_url: str
    phone: str | None = None
    phone_valid: bool = False
    wa_url: str | None = None
    total_debt: Decimal
    unpaid_rents: list[UnpaidRentReminderOut]
    contract: ContractReminderOut | None = None
    documents: list[DocumentReminderOut]
    message: str

    @field_serializer("total_debt")
    def _serialize_total_debt(self, value: Decimal) -> str:
        return decimal_to_string(value) or "0.00"


class WhatsappRemindersOut(BaseModel):
    thresholds: ReminderThresholdsOut
    generated_at: datetime
    items: list[TenantReminderOut]

    @field_serializer("generated_at")
    def _serialize_generated_at(self, value: datetime) -> str:
        return utc_isoformat(value)
