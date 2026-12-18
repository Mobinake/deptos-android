"""Identidad de comprobantes, series correlativas y métodos de pago

Revision ID: 0011_invoice_series
Revises: 0010_member_lifecycle
Create Date: 2026-12-18
"""

from collections.abc import Sequence
from datetime import UTC, datetime

import sqlalchemy as sa

from alembic import op

revision: str = "0011_invoice_series"
down_revision: str | Sequence[str] | None = "0010_member_lifecycle"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None

_STANDARD_METHODS: tuple[tuple[str, str], ...] = (
    ("transfer", "Transferencia"),
    ("card", "Tarjeta"),
    ("cash", "Efectivo"),
    ("cheque", "Cheque"),
    ("direct_debit", "Débito automático"),
    ("other", "Otro"),
)


def upgrade() -> None:
    op.add_column("realms", sa.Column("logo_url", sa.String(length=500), nullable=True))
    op.add_column("realms", sa.Column("document_footer", sa.Text(), nullable=True))

    op.create_table(
        "receipt_series",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("realm_id", sa.Integer(), nullable=False),
        sa.Column("name", sa.String(length=120), nullable=True),
        sa.Column("prefix", sa.String(length=20), nullable=False),
        sa.Column("initial_number", sa.Integer(), nullable=False),
        sa.Column("current_number", sa.Integer(), nullable=True),
        sa.Column("timbrado", sa.String(length=40), nullable=True),
        sa.Column("valid_from", sa.Date(), nullable=True),
        sa.Column("valid_until", sa.Date(), nullable=True),
        sa.Column("active", sa.Boolean(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["realm_id"], ["realms.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index("ix_receipt_series_id", "receipt_series", ["id"], unique=False)
    op.create_index("ix_receipt_series_realm_id", "receipt_series", ["realm_id"], unique=False)
    op.create_index(
        "uq_receipt_series_active_realm",
        "receipt_series",
        ["realm_id"],
        unique=True,
        sqlite_where=sa.text("active = 1"),
        postgresql_where=sa.text("active"),
    )

    op.create_table(
        "payment_methods",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("realm_id", sa.Integer(), nullable=False),
        sa.Column("code", sa.String(length=64), nullable=False),
        sa.Column("name", sa.String(length=120), nullable=False),
        sa.Column("is_standard", sa.Boolean(), nullable=False),
        sa.Column("active", sa.Boolean(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["realm_id"], ["realms.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("realm_id", "code", name="uq_payment_methods_realm_code"),
    )
    op.create_index("ix_payment_methods_id", "payment_methods", ["id"], unique=False)
    op.create_index(
        "ix_payment_methods_realm_id",
        "payment_methods",
        ["realm_id"],
        unique=False,
    )

    payment_methods_table = sa.table(
        "payment_methods",
        sa.column("realm_id", sa.Integer),
        sa.column("code", sa.String),
        sa.column("name", sa.String),
        sa.column("is_standard", sa.Boolean),
        sa.column("active", sa.Boolean),
        sa.column("created_at", sa.DateTime(timezone=True)),
        sa.column("updated_at", sa.DateTime(timezone=True)),
    )
    connection = op.get_bind()
    realm_ids = [row[0] for row in connection.execute(sa.text("SELECT id FROM realms")).all()]
    if realm_ids:
        now = datetime.now(UTC)
        op.bulk_insert(
            payment_methods_table,
            [
                {
                    "realm_id": realm_id,
                    "code": code,
                    "name": label,
                    "is_standard": True,
                    "active": True,
                    "created_at": now,
                    "updated_at": now,
                }
                for realm_id in realm_ids
                for code, label in _STANDARD_METHODS
            ],
        )

    with op.batch_alter_table("rent_payments") as batch_op:
        batch_op.add_column(sa.Column("payment_method", sa.String(length=64), nullable=True))
        batch_op.add_column(
            sa.Column("payment_method_label", sa.String(length=120), nullable=True)
        )
        batch_op.add_column(sa.Column("receipt_series_id", sa.Integer(), nullable=True))
        batch_op.add_column(sa.Column("receipt_number", sa.Integer(), nullable=True))
        batch_op.add_column(sa.Column("receipt_prefix", sa.String(length=20), nullable=True))
        batch_op.create_foreign_key(
            "fk_rent_payments_receipt_series_id",
            "receipt_series",
            ["receipt_series_id"],
            ["id"],
            ondelete="SET NULL",
        )
        batch_op.create_unique_constraint(
            "uq_rent_payments_receipt_number",
            ["receipt_series_id", "receipt_number"],
        )
        batch_op.create_index(
            "ix_rent_payments_receipt_series_id",
            ["receipt_series_id"],
            unique=False,
        )

    op.add_column(
        "security_deposit_entries",
        sa.Column("payment_method", sa.String(length=64), nullable=True),
    )
    op.add_column(
        "security_deposit_entries",
        sa.Column("payment_method_label", sa.String(length=120), nullable=True),
    )


def downgrade() -> None:
    op.drop_column("security_deposit_entries", "payment_method_label")
    op.drop_column("security_deposit_entries", "payment_method")

    with op.batch_alter_table("rent_payments") as batch_op:
        batch_op.drop_index("ix_rent_payments_receipt_series_id")
        batch_op.drop_constraint("uq_rent_payments_receipt_number", type_="unique")
        batch_op.drop_constraint("fk_rent_payments_receipt_series_id", type_="foreignkey")
        batch_op.drop_column("receipt_prefix")
        batch_op.drop_column("receipt_number")
        batch_op.drop_column("receipt_series_id")
        batch_op.drop_column("payment_method_label")
        batch_op.drop_column("payment_method")

    op.drop_index("ix_payment_methods_realm_id", table_name="payment_methods")
    op.drop_index("ix_payment_methods_id", table_name="payment_methods")
    op.drop_table("payment_methods")

    op.drop_index("uq_receipt_series_active_realm", table_name="receipt_series")
    op.drop_index("ix_receipt_series_realm_id", table_name="receipt_series")
    op.drop_index("ix_receipt_series_id", table_name="receipt_series")
    op.drop_table("receipt_series")

    op.drop_column("realms", "document_footer")
    op.drop_column("realms", "logo_url")
