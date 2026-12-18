from decimal import Decimal
from enum import StrEnum

from sqlalchemy import Enum, ForeignKey, Integer, Numeric, String, Text
from sqlalchemy.orm import Mapped, mapped_column

from app.core.database import Base
from app.models.base import TimestampMixin


class PropertyKind(StrEnum):
    APARTMENT = "apartment"
    BUILDING = "building"
    ROOM = "room"
    OFFICE = "office"
    STORE = "store"
    GARAGE = "garage"
    PARKING = "parking"
    LETTERBOX = "letterbox"


_PROPERTY_KIND_TYPE = Enum(
    PropertyKind,
    name="property_kinds",
    native_enum=False,
    length=20,
    values_callable=lambda kinds: [kind.value for kind in kinds],
)


class Property(Base, TimestampMixin):
    __tablename__ = "properties"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    realm_id: Mapped[int] = mapped_column(
        ForeignKey("realms.id", ondelete="CASCADE"),
        index=True,
        nullable=False,
    )
    name: Mapped[str] = mapped_column(String(180), nullable=False)
    type: Mapped[PropertyKind] = mapped_column(_PROPERTY_KIND_TYPE, nullable=False)
    description: Mapped[str | None] = mapped_column(Text, nullable=True)
    surface: Mapped[Decimal | None] = mapped_column(Numeric(10, 2), nullable=True)
    phone: Mapped[str | None] = mapped_column(String(40), nullable=True)
    digicode: Mapped[str | None] = mapped_column(String(40), nullable=True)
    street1: Mapped[str | None] = mapped_column(String(180), nullable=True)
    street2: Mapped[str | None] = mapped_column(String(180), nullable=True)
    zip_code: Mapped[str | None] = mapped_column(String(20), nullable=True)
    city: Mapped[str | None] = mapped_column(String(120), nullable=True)
    state: Mapped[str | None] = mapped_column(String(120), nullable=True)
    country: Mapped[str | None] = mapped_column(String(120), nullable=True)
    price: Mapped[Decimal | None] = mapped_column(Numeric(14, 2), nullable=True)
    parent_id: Mapped[int | None] = mapped_column(
        ForeignKey("properties.id", ondelete="SET NULL"),
        index=True,
        nullable=True,
    )
    floor: Mapped[str | None] = mapped_column(String(40), nullable=True)
