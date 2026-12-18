"""Índice de contratos por plantilla para verificación de borrado

Revision ID: 0009_delete_checks
Revises: 0008_reminders_whatsapp
Create Date: 2026-12-18
"""

from collections.abc import Sequence

from alembic import op

revision: str = "0009_delete_checks"
down_revision: str | Sequence[str] | None = "0008_reminders_whatsapp"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_index("ix_tenants_lease_id", "tenants", ["lease_id"], unique=False)


def downgrade() -> None:
    op.drop_index("ix_tenants_lease_id", table_name="tenants")
