from datetime import date as Date

from pydantic import BaseModel


class ContractNearRenewalOut(BaseModel):
    tenant_id: int
    tenant_name: str
    reference: str | None
    end_date: Date
    days_remaining: int
    property_ids: list[int]
    property_names: list[str]
