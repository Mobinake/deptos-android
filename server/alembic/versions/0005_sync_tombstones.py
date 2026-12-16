"""Tombstones de sincronización para entidades borradas

Revision ID: 0005_sync_tombstones
Revises: 0004_tenants
Create Date: 2026-12-16
"""

from collections.abc import Sequence

import sqlalchemy as sa

from alembic import op

revision: str = "0005_sync_tombstones"
down_revision: str | Sequence[str] | None = "0004_tenants"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "sync_tombstones",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("realm_id", sa.Integer(), nullable=False),
        sa.Column("entity_type", sa.String(length=20), nullable=False),
        sa.Column("entity_id", sa.Integer(), nullable=False),
        sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["realm_id"], ["realms.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(
        "ix_sync_tombstones_realm_id",
        "sync_tombstones",
        ["realm_id"],
        unique=False,
    )
    op.create_index(
        "ix_sync_tombstones_realm_entity_deleted_at",
        "sync_tombstones",
        ["realm_id", "entity_type", "deleted_at"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index(
        "ix_sync_tombstones_realm_entity_deleted_at",
        table_name="sync_tombstones",
    )
    op.drop_index("ix_sync_tombstones_realm_id", table_name="sync_tombstones")
    op.drop_table("sync_tombstones")
