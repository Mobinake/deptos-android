"""Sesiones de autenticación, intentos de login y perfil de organización

Revision ID: 0002_auth_sessions_and_realm
Revises: 0001_initial_users_and_realms
Create Date: 2026-12-15
"""

from collections.abc import Sequence

import sqlalchemy as sa

from alembic import op

revision: str = "0002_auth_sessions_and_realm"
down_revision: str | Sequence[str] | None = "0001_initial_users_and_realms"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.add_column("users", sa.Column("realm_id", sa.Integer(), nullable=True))
    op.create_index("ix_users_realm_id", "users", ["realm_id"], unique=False)

    op.add_column("realms", sa.Column("company_info", sa.JSON(), nullable=True))
    op.add_column("realms", sa.Column("addresses", sa.JSON(), nullable=True))
    op.add_column("realms", sa.Column("contacts", sa.JSON(), nullable=True))
    op.add_column("realms", sa.Column("bank_info", sa.JSON(), nullable=True))
    op.add_column("realms", sa.Column("smtp_config", sa.JSON(), nullable=True))

    op.create_table(
        "refresh_tokens",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("user_id", sa.Integer(), nullable=False),
        sa.Column("jti", sa.String(length=64), nullable=False),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("revoked_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["user_id"], ["users.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("jti", name="uq_refresh_tokens_jti"),
    )
    op.create_index("ix_refresh_tokens_id", "refresh_tokens", ["id"], unique=False)
    op.create_index("ix_refresh_tokens_user_id", "refresh_tokens", ["user_id"], unique=False)
    op.create_index("ix_refresh_tokens_jti", "refresh_tokens", ["jti"], unique=True)

    op.create_table(
        "login_attempts",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("email", sa.String(length=254), nullable=False),
        sa.Column("ip_address", sa.String(length=64), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index("ix_login_attempts_id", "login_attempts", ["id"], unique=False)
    op.create_index("ix_login_attempts_email", "login_attempts", ["email"], unique=False)
    op.create_index("ix_login_attempts_ip_address", "login_attempts", ["ip_address"], unique=False)


def downgrade() -> None:
    op.drop_index("ix_login_attempts_ip_address", table_name="login_attempts")
    op.drop_index("ix_login_attempts_email", table_name="login_attempts")
    op.drop_index("ix_login_attempts_id", table_name="login_attempts")
    op.drop_table("login_attempts")

    op.drop_index("ix_refresh_tokens_jti", table_name="refresh_tokens")
    op.drop_index("ix_refresh_tokens_user_id", table_name="refresh_tokens")
    op.drop_index("ix_refresh_tokens_id", table_name="refresh_tokens")
    op.drop_table("refresh_tokens")

    op.drop_column("realms", "smtp_config")
    op.drop_column("realms", "bank_info")
    op.drop_column("realms", "contacts")
    op.drop_column("realms", "addresses")
    op.drop_column("realms", "company_info")

    op.drop_index("ix_users_realm_id", table_name="users")
    op.drop_column("users", "realm_id")
