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


class DashboardPeriodOut(BaseModel):
    year: int
    month: int


class DashboardPropertiesOut(BaseModel):
    total: int
    occupied: int
    vacant: int
    occupancy_rate: str


class DashboardMonthOut(BaseModel):
    expected: str
    collected: str
    pending: str


class TopDebtorOut(BaseModel):
    tenant_id: int
    tenant_name: str
    total_debt: str
    months_owed: int
    property_names: list[str]


class DashboardSummaryOut(BaseModel):
    period: DashboardPeriodOut
    properties: DashboardPropertiesOut
    month: DashboardMonthOut
    near_renewal: list[ContractNearRenewalOut]
    top_debtors: list[TopDebtorOut]


class ActivityMonthOut(BaseModel):
    month: int
    total: str
    paid: str
    balance: str


class ActivityTenantOut(BaseModel):
    tenant_id: int
    tenant_name: str
    reference: str | None
    months: list[ActivityMonthOut]


class DashboardActivityOut(BaseModel):
    year: int
    tenants: list[ActivityTenantOut]


class AccountingMonthOut(BaseModel):
    month: int
    income: str
    expenses: str
    deposits: str
    balance: str


class IncomingTenantOut(BaseModel):
    tenant_id: int
    name: str
    reference: str | None
    property_names: list[str]
    begin_date: Date
    end_date: Date
    termination_date: Date | None
    security_deposit: str


class OutgoingTenantOut(BaseModel):
    tenant_id: int
    name: str
    reference: str | None
    property_names: list[str]
    begin_date: Date
    end_date: Date
    termination_date: Date | None
    security_deposit: str
    security_deposit_refund: str
    balance: str
    final_balance: str


class SettlementPaymentOut(BaseModel):
    date: Date
    type: str
    amount: str
    reference: str | None


class SettlementTenantOut(BaseModel):
    tenant_id: int
    tenant_name: str
    begin_date: Date
    end_date: Date
    months: list[list[SettlementPaymentOut]]


class AccountingOut(BaseModel):
    year: int
    months: list[AccountingMonthOut]
    incoming_tenants: list[IncomingTenantOut]
    outgoing_tenants: list[OutgoingTenantOut]
    settlements: list[SettlementTenantOut]
