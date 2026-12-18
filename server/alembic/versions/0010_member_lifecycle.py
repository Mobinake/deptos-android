"""Ciclo de vida de colaboradores sobre columnas existentes

Revision ID: 0010_member_lifecycle
Revises: 0009_delete_checks
Create Date: 2026-12-18
"""

from collections.abc import Sequence

revision: str = "0010_member_lifecycle"
down_revision: str | Sequence[str] | None = "0009_delete_checks"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    pass


def downgrade() -> None:
    pass
