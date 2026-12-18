from sqlalchemy import JSON, Boolean, ForeignKey, Integer, String, Text
from sqlalchemy.orm import Mapped, mapped_column

from app.core.database import Base
from app.models.base import TimestampMixin


class Realm(Base, TimestampMixin):
    __tablename__ = "realms"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, index=True)
    name: Mapped[str] = mapped_column(String(180), nullable=False)
    owner_id: Mapped[int] = mapped_column(
        ForeignKey("users.id", ondelete="RESTRICT"),
        index=True,
        nullable=False,
    )
    collaborator_id: Mapped[int | None] = mapped_column(
        ForeignKey("users.id", ondelete="SET NULL"),
        index=True,
        nullable=True,
    )
    currency: Mapped[str] = mapped_column(String(10), default="PYG", nullable=False)
    currency_symbol: Mapped[str] = mapped_column(String(10), default="₲", nullable=False)
    locale: Mapped[str] = mapped_column(String(16), default="es", nullable=False)
    timezone: Mapped[str] = mapped_column(String(64), default="America/Asuncion", nullable=False)
    is_company: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    company_info: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    addresses: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    contacts: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    bank_info: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    smtp_config: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    logo_url: Mapped[str | None] = mapped_column(String(500), nullable=True)
    document_footer: Mapped[str | None] = mapped_column(Text, nullable=True)
