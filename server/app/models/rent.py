from datetime import UTC, date, datetime
from decimal import Decimal
from enum import StrEnum

from sqlalchemy import (
    BigInteger,
    Date,
    DateTime,
    Enum,
    ForeignKey,
    Index,
    Integer,
    Numeric,
    String,
    UniqueConstraint,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.core.database import Base
from app.models.base import TimestampMixin
from app.models.tenant import PaymentType


class RentStatus(StrEnum):
    PAID = "paid"
    PARTIALLY_PAID = "partially_paid"
    UNPAID = "unpaid"
    NOT_DUE = "not_due"


class RentLineKind(StrEnum):
    PRE_TAX = "pre_tax"
    CHARGE = "charge"
    DEBT = "debt"
    DISCOUNT = "discount"
    VAT = "vat"


class RentLineSource(StrEnum):
    CONTRACT = "contract"
    MANUAL = "manual"


_RENT_STATUS_TYPE = Enum(
    RentStatus,
    name="rent_statuses",
    native_enum=False,
    length=20,
    values_callable=lambda statuses: [status.value for status in statuses],
)

_RENT_LINE_KIND_TYPE = Enum(
    RentLineKind,
    name="rent_line_kinds",
    native_enum=False,
    length=20,
    values_callable=lambda kinds: [kind.value for kind in kinds],
)

_RENT_LINE_SOURCE_TYPE = Enum(
    RentLineSource,
    name="rent_line_sources",
    native_enum=False,
    length=20,
    values_callable=lambda sources: [source.value for source in sources],
)

_RENT_PAYMENT_TYPE = Enum(
    PaymentType,
    name="rent_payment_types",
    native_enum=False,
    length=20,
    values_callable=lambda types: [payment_type.value for payment_type in types],
)


class Rent(Base, TimestampMixin):
    __tablename__ = "rents"
    __table_args__ = (
        UniqueConstraint("tenant_id", "term", name="uq_rents_tenant_term"),
        Index("ix_rents_realm_term", "realm_id", "term"),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    realm_id: Mapped[int] = mapped_column(
        ForeignKey("realms.id", ondelete="CASCADE"),
        index=True,
        nullable=False,
    )
    tenant_id: Mapped[int] = mapped_column(
        ForeignKey("tenants.id", ondelete="CASCADE"),
        index=True,
        nullable=False,
    )
    term: Mapped[int] = mapped_column(BigInteger, nullable=False)
    period_start: Mapped[date] = mapped_column(Date, nullable=False)
    period_end: Mapped[date] = mapped_column(Date, nullable=False)
    due_date: Mapped[date] = mapped_column(Date, nullable=False)
    pre_tax_amount: Mapped[Decimal] = mapped_column(
        Numeric(14, 2),
        default=Decimal("0.00"),
        nullable=False,
    )
    charges: Mapped[Decimal] = mapped_column(
        Numeric(14, 2),
        default=Decimal("0.00"),
        nullable=False,
    )
    debts: Mapped[Decimal] = mapped_column(
        Numeric(14, 2),
        default=Decimal("0.00"),
        nullable=False,
    )
    discount: Mapped[Decimal] = mapped_column(
        Numeric(14, 2),
        default=Decimal("0.00"),
        nullable=False,
    )
    vat: Mapped[Decimal] = mapped_column(
        Numeric(14, 2),
        default=Decimal("0.00"),
        nullable=False,
    )
    balance: Mapped[Decimal] = mapped_column(
        Numeric(14, 2),
        default=Decimal("0.00"),
        nullable=False,
    )
    grand_total: Mapped[Decimal] = mapped_column(
        Numeric(14, 2),
        default=Decimal("0.00"),
        nullable=False,
    )
    payment: Mapped[Decimal] = mapped_column(
        Numeric(14, 2),
        default=Decimal("0.00"),
        nullable=False,
    )
    status: Mapped[RentStatus] = mapped_column(
        _RENT_STATUS_TYPE,
        default=RentStatus.NOT_DUE,
        nullable=False,
    )


class RentLineItem(Base):
    __tablename__ = "rent_line_items"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    rent_id: Mapped[int] = mapped_column(
        ForeignKey("rents.id", ondelete="CASCADE"),
        index=True,
        nullable=False,
    )
    kind: Mapped[RentLineKind] = mapped_column(_RENT_LINE_KIND_TYPE, nullable=False)
    source: Mapped[RentLineSource] = mapped_column(_RENT_LINE_SOURCE_TYPE, nullable=False)
    description: Mapped[str] = mapped_column(String(255), nullable=False)
    amount: Mapped[Decimal] = mapped_column(Numeric(14, 2), nullable=False)
    property_id: Mapped[int | None] = mapped_column(
        ForeignKey("properties.id", ondelete="SET NULL"),
        index=True,
        nullable=True,
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        default=lambda: datetime.now(UTC),
        nullable=False,
    )


class RentPayment(Base, TimestampMixin):
    __tablename__ = "rent_payments"
    __table_args__ = (
        UniqueConstraint(
            "receipt_series_id",
            "receipt_number",
            name="uq_rent_payments_receipt_number",
        ),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    rent_id: Mapped[int] = mapped_column(
        ForeignKey("rents.id", ondelete="CASCADE"),
        index=True,
        nullable=False,
    )
    date: Mapped[date] = mapped_column(Date, nullable=False)
    amount: Mapped[Decimal] = mapped_column(Numeric(14, 2), nullable=False)
    payment_type: Mapped[PaymentType] = mapped_column(_RENT_PAYMENT_TYPE, nullable=False)
    payment_method: Mapped[str | None] = mapped_column(String(64), nullable=True)
    payment_method_label: Mapped[str | None] = mapped_column(String(120), nullable=True)
    receipt_series_id: Mapped[int | None] = mapped_column(
        ForeignKey("receipt_series.id", ondelete="SET NULL"),
        index=True,
        nullable=True,
    )
    receipt_number: Mapped[int | None] = mapped_column(Integer, nullable=True)
    receipt_prefix: Mapped[str | None] = mapped_column(String(20), nullable=True)
    reference: Mapped[str | None] = mapped_column(String(120), nullable=True)

    @property
    def receipt_label(self) -> str | None:
        if self.receipt_number is None:
            return None
        prefix = f"{self.receipt_prefix}-" if self.receipt_prefix else ""
        return f"{prefix}{self.receipt_number:07d}"


__all__ = [
    "Rent",
    "RentLineItem",
    "RentLineKind",
    "RentLineSource",
    "RentPayment",
    "RentStatus",
]
