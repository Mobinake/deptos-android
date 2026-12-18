"""Borrado lógico de métodos de pago

Revision ID: 0012_pm_delete
Revises: 0011_invoice_series
Create Date: 2026-12-18
"""

from collections.abc import Sequence

import sqlalchemy as sa

from alembic import op

revision: str = "0012_pm_delete"
down_revision: str | Sequence[str] | None = "0011_invoice_series"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    with op.batch_alter_table("payment_methods") as batch_op:
        batch_op.add_column(
            sa.Column("deleted", sa.Boolean(), nullable=False, server_default=sa.false())
        )


def downgrade() -> None:
    with op.batch_alter_table("payment_methods") as batch_op:
        batch_op.drop_column("deleted")
