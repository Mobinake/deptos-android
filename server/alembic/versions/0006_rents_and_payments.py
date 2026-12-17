"""Alquileres, conceptos de cálculo, pagos y hash de idempotencia

Revision ID: 0006_rents_and_payments
Revises: 0005_sync_tombstones
Create Date: 2026-12-16
"""

from collections.abc import Sequence

import sqlalchemy as sa

from alembic import op
from app.models.rent import RentLineKind, RentLineSource, RentStatus
from app.models.tenant import PaymentType

revision: str = "0006_rents_and_payments"
down_revision: str | Sequence[str] | None = "0005_sync_tombstones"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def _enum_values(
    enum_type: type[RentStatus] | type[RentLineKind] | type[RentLineSource] | type[PaymentType],
) -> list[str]:
    return [member.value for member in enum_type]


def upgrade() -> None:
    op.create_table(
        "rents",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("realm_id", sa.Integer(), nullable=False),
        sa.Column("tenant_id", sa.Integer(), nullable=False),
        sa.Column("term", sa.BigInteger(), nullable=False),
        sa.Column("period_start", sa.Date(), nullable=False),
        sa.Column("period_end", sa.Date(), nullable=False),
        sa.Column("due_date", sa.Date(), nullable=False),
        sa.Column("pre_tax_amount", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("charges", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("debts", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("discount", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("vat", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("balance", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("grand_total", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("payment", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column(
            "status",
            sa.Enum(
                *_enum_values(RentStatus),
                name="rent_statuses",
                native_enum=False,
                length=20,
            ),
            nullable=False,
        ),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["realm_id"], ["realms.id"], ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["tenant_id"], ["tenants.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("tenant_id", "term", name="uq_rents_tenant_term"),
    )
    op.create_index("ix_rents_id", "rents", ["id"], unique=False)
    op.create_index("ix_rents_realm_id", "rents", ["realm_id"], unique=False)
    op.create_index("ix_rents_tenant_id", "rents", ["tenant_id"], unique=False)
    op.create_index("ix_rents_realm_term", "rents", ["realm_id", "term"], unique=False)

    op.create_table(
        "rent_line_items",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("rent_id", sa.Integer(), nullable=False),
        sa.Column(
            "kind",
            sa.Enum(
                *_enum_values(RentLineKind),
                name="rent_line_kinds",
                native_enum=False,
                length=20,
            ),
            nullable=False,
        ),
        sa.Column(
            "source",
            sa.Enum(
                *_enum_values(RentLineSource),
                name="rent_line_sources",
                native_enum=False,
                length=20,
            ),
            nullable=False,
        ),
        sa.Column("description", sa.String(length=255), nullable=False),
        sa.Column("amount", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("property_id", sa.Integer(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["property_id"], ["properties.id"], ondelete="SET NULL"),
        sa.ForeignKeyConstraint(["rent_id"], ["rents.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index("ix_rent_line_items_id", "rent_line_items", ["id"], unique=False)
    op.create_index("ix_rent_line_items_rent_id", "rent_line_items", ["rent_id"], unique=False)
    op.create_index(
        "ix_rent_line_items_property_id",
        "rent_line_items",
        ["property_id"],
        unique=False,
    )

    op.create_table(
        "rent_payments",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("rent_id", sa.Integer(), nullable=False),
        sa.Column("date", sa.Date(), nullable=False),
        sa.Column("amount", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column(
            "payment_type",
            sa.Enum(
                *_enum_values(PaymentType),
                name="rent_payment_types",
                native_enum=False,
                length=20,
            ),
            nullable=False,
        ),
        sa.Column("reference", sa.String(length=120), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["rent_id"], ["rents.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index("ix_rent_payments_id", "rent_payments", ["id"], unique=False)
    op.create_index("ix_rent_payments_rent_id", "rent_payments", ["rent_id"], unique=False)

    op.add_column(
        "idempotency_keys",
        sa.Column("request_hash", sa.String(length=64), nullable=True),
    )


def downgrade() -> None:
    op.drop_column("idempotency_keys", "request_hash")

    op.drop_index("ix_rent_payments_rent_id", table_name="rent_payments")
    op.drop_index("ix_rent_payments_id", table_name="rent_payments")
    op.drop_table("rent_payments")

    op.drop_index("ix_rent_line_items_property_id", table_name="rent_line_items")
    op.drop_index("ix_rent_line_items_rent_id", table_name="rent_line_items")
    op.drop_index("ix_rent_line_items_id", table_name="rent_line_items")
    op.drop_table("rent_line_items")

    op.drop_index("ix_rents_realm_term", table_name="rents")
    op.drop_index("ix_rents_tenant_id", table_name="rents")
    op.drop_index("ix_rents_realm_id", table_name="rents")
    op.drop_index("ix_rents_id", table_name="rents")
    op.drop_table("rents")
