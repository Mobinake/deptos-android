"""Tablas iniciales users y realms

Revision ID: 0001_initial_users_and_realms
Revises:
Create Date: 2026-12-15
"""

from collections.abc import Sequence

import sqlalchemy as sa

from alembic import op

revision: str = "0001_initial_users_and_realms"
down_revision: str | Sequence[str] | None = None
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "users",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("email", sa.String(length=254), nullable=False),
        sa.Column("firstname", sa.String(length=120), nullable=False),
        sa.Column("lastname", sa.String(length=120), nullable=False),
        sa.Column("hashed_password", sa.String(length=255), nullable=False),
        sa.Column("must_change_password", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("is_active", sa.Boolean(), nullable=False, server_default=sa.true()),
        sa.Column("token_version", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("email", name="uq_users_email"),
    )
    op.create_index("ix_users_id", "users", ["id"], unique=False)
    op.create_index("ix_users_email", "users", ["email"], unique=True)

    op.create_table(
        "realms",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("name", sa.String(length=180), nullable=False),
        sa.Column("owner_id", sa.Integer(), nullable=False),
        sa.Column("collaborator_id", sa.Integer(), nullable=True),
        sa.Column("currency", sa.String(length=10), nullable=False, server_default="PYG"),
        sa.Column("currency_symbol", sa.String(length=10), nullable=False, server_default="₲"),
        sa.Column("locale", sa.String(length=16), nullable=False, server_default="es"),
        sa.Column(
            "timezone",
            sa.String(length=64),
            nullable=False,
            server_default="America/Asuncion",
        ),
        sa.Column("is_company", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["owner_id"], ["users.id"], ondelete="RESTRICT"),
        sa.ForeignKeyConstraint(["collaborator_id"], ["users.id"], ondelete="SET NULL"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index("ix_realms_id", "realms", ["id"], unique=False)
    op.create_index("ix_realms_owner_id", "realms", ["owner_id"], unique=False)
    op.create_index("ix_realms_collaborator_id", "realms", ["collaborator_id"], unique=False)


def downgrade() -> None:
    op.drop_index("ix_realms_collaborator_id", table_name="realms")
    op.drop_index("ix_realms_owner_id", table_name="realms")
    op.drop_index("ix_realms_id", table_name="realms")
    op.drop_table("realms")
    op.drop_index("ix_users_email", table_name="users")
    op.drop_index("ix_users_id", table_name="users")
    op.drop_table("users")
