"""Jerarquía edificio/piso/unidad en propiedades

Revision ID: 0013_property_hierarchy
Revises: 0012_pm_delete
Create Date: 2026-12-18
"""

from collections.abc import Sequence

import sqlalchemy as sa

from alembic import op

revision: str = "0013_property_hierarchy"
down_revision: str | Sequence[str] | None = "0012_pm_delete"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    with op.batch_alter_table("properties") as batch_op:
        batch_op.add_column(sa.Column("parent_id", sa.Integer(), nullable=True))
        batch_op.add_column(sa.Column("floor", sa.String(length=40), nullable=True))
        batch_op.create_foreign_key(
            "fk_properties_parent_id",
            "properties",
            ["parent_id"],
            ["id"],
            ondelete="SET NULL",
        )
        batch_op.create_index("ix_properties_parent_id", ["parent_id"], unique=False)


def downgrade() -> None:
    with op.batch_alter_table("properties") as batch_op:
        batch_op.drop_index("ix_properties_parent_id")
        batch_op.drop_constraint("fk_properties_parent_id", type_="foreignkey")
        batch_op.drop_column("floor")
        batch_op.drop_column("parent_id")
