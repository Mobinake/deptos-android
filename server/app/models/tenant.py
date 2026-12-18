from datetime import date, datetime
from decimal import Decimal
from enum import StrEnum
from typing import Any

from sqlalchemy import JSON, Boolean, Date, DateTime, Enum, ForeignKey, Integer, Numeric, String
from sqlalchemy.orm import Mapped, mapped_column

from app.core.database import Base
from app.models.base import TimestampMixin


class SecurityDepositKind(StrEnum):
    ENTRY = "entry"
    REFUND = "refund"


class PaymentType(StrEnum):
    TRANSFER = "transfer"
    CARD = "card"
    CASH = "cash"
    CHEQUE = "cheque"
    DIRECT_DEBIT = "direct_debit"
    OTHER = "other"


_DEPOSIT_KIND_TYPE = Enum(
    SecurityDepositKind,
    name="security_deposit_kinds",
    native_enum=False,
    length=20,
    values_callable=lambda kinds: [kind.value for kind in kinds],
)

_PAYMENT_TYPE = Enum(
    PaymentType,
    name="payment_types",
    native_enum=False,
    length=20,
    values_callable=lambda types: [payment_type.value for payment_type in types],
)


class Tenant(Base, TimestampMixin):
    __tablename__ = "tenants"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    realm_id: Mapped[int] = mapped_column(
        ForeignKey("realms.id", ondelete="CASCADE"),
        index=True,
        nullable=False,
    )
    reference: Mapped[str | None] = mapped_column(String(60), nullable=True)
    lease_id: Mapped[int] = mapped_column(
        ForeignKey("leases.id", ondelete="RESTRICT"),
        index=True,
        nullable=False,
    )
    name: Mapped[str] = mapped_column(String(180), nullable=False)
    is_company: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    company: Mapped[str | None] = mapped_column(String(180), nullable=True)
    manager: Mapped[str | None] = mapped_column(String(180), nullable=True)
    legal_form: Mapped[str | None] = mapped_column(String(80), nullable=True)
    tax_id: Mapped[str | None] = mapped_column(String(40), nullable=True)
    capital: Mapped[Decimal | None] = mapped_column(Numeric(14, 2), nullable=True)
    street1: Mapped[str | None] = mapped_column(String(180), nullable=True)
    street2: Mapped[str | None] = mapped_column(String(180), nullable=True)
    zip_code: Mapped[str | None] = mapped_column(String(20), nullable=True)
    city: Mapped[str | None] = mapped_column(String(120), nullable=True)
    state: Mapped[str | None] = mapped_column(String(120), nullable=True)
    country: Mapped[str | None] = mapped_column(String(120), nullable=True)
    begin_date: Mapped[date] = mapped_column(Date, nullable=False)
    end_date: Mapped[date] = mapped_column(Date, nullable=False)
    termination_date: Mapped[date | None] = mapped_column(Date, nullable=True)
    is_vat: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    vat_ratio: Mapped[Decimal] = mapped_column(Numeric(6, 2), default=0, nullable=False)
    discount: Mapped[Decimal] = mapped_column(Numeric(14, 2), default=0, nullable=False)
    expected_security_deposit: Mapped[Decimal | None] = mapped_column(
        Numeric(14, 2),
        nullable=True,
    )
    renewal_count: Mapped[int] = mapped_column(Integer, default=0, nullable=False)
    last_renewed_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True),
        nullable=True,
    )


class TenantContact(Base, TimestampMixin):
    __tablename__ = "tenant_contacts"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    tenant_id: Mapped[int] = mapped_column(
        ForeignKey("tenants.id", ondelete="CASCADE"),
        index=True,
        nullable=False,
    )
    name: Mapped[str] = mapped_column(String(180), nullable=False)
    email: Mapped[str | None] = mapped_column(String(254), nullable=True)
    phone1: Mapped[str | None] = mapped_column(String(40), nullable=True)
    phone2: Mapped[str | None] = mapped_column(String(40), nullable=True)


class TenantProperty(Base, TimestampMixin):
    __tablename__ = "tenant_properties"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    tenant_id: Mapped[int] = mapped_column(
        ForeignKey("tenants.id", ondelete="CASCADE"),
        index=True,
        nullable=False,
    )
    property_id: Mapped[int] = mapped_column(
        ForeignKey("properties.id", ondelete="RESTRICT"),
        index=True,
        nullable=False,
    )
    rent: Mapped[Decimal] = mapped_column(Numeric(14, 2), default=0, nullable=False)
    expenses: Mapped[list[dict[str, Any]]] = mapped_column(JSON, default=list, nullable=False)
    entry_date: Mapped[date | None] = mapped_column(Date, nullable=True)
    exit_date: Mapped[date | None] = mapped_column(Date, nullable=True)


class SecurityDepositEntry(Base, TimestampMixin):
    __tablename__ = "security_deposit_entries"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    tenant_id: Mapped[int] = mapped_column(
        ForeignKey("tenants.id", ondelete="CASCADE"),
        index=True,
        nullable=False,
    )
    kind: Mapped[SecurityDepositKind] = mapped_column(_DEPOSIT_KIND_TYPE, nullable=False)
    amount: Mapped[Decimal] = mapped_column(Numeric(14, 2), nullable=False)
    date: Mapped[date] = mapped_column(Date, nullable=False)
    payment_type: Mapped[PaymentType] = mapped_column(_PAYMENT_TYPE, nullable=False)
    payment_method: Mapped[str | None] = mapped_column(String(64), nullable=True)
    payment_method_label: Mapped[str | None] = mapped_column(String(120), nullable=True)
    reference: Mapped[str | None] = mapped_column(String(120), nullable=True)


__all__ = [
    "PaymentType",
    "SecurityDepositEntry",
    "SecurityDepositKind",
    "Tenant",
    "TenantContact",
    "TenantProperty",
]
