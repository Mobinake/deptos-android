from enum import StrEnum

from sqlalchemy import Boolean, Enum, ForeignKey, Integer, String, Text
from sqlalchemy.orm import Mapped, mapped_column

from app.core.database import Base
from app.models.base import TimestampMixin


class LeaseTimeRange(StrEnum):
    HOURS = "hours"
    DAYS = "days"
    WEEKS = "weeks"
    MONTHS = "months"
    YEARS = "years"


_LEASE_TIME_RANGE_TYPE = Enum(
    LeaseTimeRange,
    name="lease_time_ranges",
    native_enum=False,
    length=20,
    values_callable=lambda ranges: [time_range.value for time_range in ranges],
)


class Lease(Base, TimestampMixin):
    __tablename__ = "leases"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    realm_id: Mapped[int] = mapped_column(
        ForeignKey("realms.id", ondelete="CASCADE"),
        index=True,
        nullable=False,
    )
    name: Mapped[str] = mapped_column(String(180), nullable=False)
    description: Mapped[str | None] = mapped_column(Text, nullable=True)
    number_of_terms: Mapped[int] = mapped_column(Integer, default=1, nullable=False)
    time_range: Mapped[LeaseTimeRange] = mapped_column(_LEASE_TIME_RANGE_TYPE, nullable=False)
    active: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    auto_renew: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
