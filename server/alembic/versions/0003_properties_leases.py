"""Propiedades, plantillas de contrato e idempotencia de escrituras

Revision ID: 0003_properties_leases
Revises: 0002_auth_sessions_and_realm
Create Date: 2026-12-15
"""

from collections.abc import Sequence

import sqlalchemy as sa

from alembic import op
from app.models.lease import LeaseTimeRange
from app.models.property import PropertyKind

revision: str = "0003_properties_leases"
down_revision: str | Sequence[str] | None = "0002_auth_sessions_and_realm"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def _enum_values(enum_type: type[PropertyKind] | type[LeaseTimeRange]) -> list[str]:
    return [member.value for member in enum_type]


def upgrade() -> None:
    op.create_table(
        "properties",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("realm_id", sa.Integer(), nullable=False),
        sa.Column("name", sa.String(length=180), nullable=False),
        sa.Column(
            "type",
            sa.Enum(
                *_enum_values(PropertyKind),
                name="property_kinds",
                native_enum=False,
                length=20,
            ),
            nullable=False,
        ),
        sa.Column("description", sa.Text(), nullable=True),
        sa.Column("surface", sa.Numeric(precision=10, scale=2), nullable=True),
        sa.Column("phone", sa.String(length=40), nullable=True),
        sa.Column("digicode", sa.String(length=40), nullable=True),
        sa.Column("street1", sa.String(length=180), nullable=True),
        sa.Column("street2", sa.String(length=180), nullable=True),
        sa.Column("zip_code", sa.String(length=20), nullable=True),
        sa.Column("city", sa.String(length=120), nullable=True),
        sa.Column("state", sa.String(length=120), nullable=True),
        sa.Column("country", sa.String(length=120), nullable=True),
        sa.Column("price", sa.Numeric(precision=14, scale=2), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["realm_id"], ["realms.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index("ix_properties_id", "properties", ["id"], unique=False)
    op.create_index("ix_properties_realm_id", "properties", ["realm_id"], unique=False)

    op.create_table(
        "leases",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("realm_id", sa.Integer(), nullable=False),
        sa.Column("name", sa.String(length=180), nullable=False),
        sa.Column("description", sa.Text(), nullable=True),
        sa.Column("number_of_terms", sa.Integer(), nullable=False),
        sa.Column(
            "time_range",
            sa.Enum(
                *_enum_values(LeaseTimeRange),
                name="lease_time_ranges",
                native_enum=False,
                length=20,
            ),
            nullable=False,
        ),
        sa.Column("active", sa.Boolean(), nullable=False),
        sa.Column("auto_renew", sa.Boolean(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["realm_id"], ["realms.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index("ix_leases_id", "leases", ["id"], unique=False)
    op.create_index("ix_leases_realm_id", "leases", ["realm_id"], unique=False)

    op.create_table(
        "idempotency_keys",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("realm_id", sa.Integer(), nullable=False),
        sa.Column("key", sa.String(length=255), nullable=False),
        sa.Column("method", sa.String(length=10), nullable=False),
        sa.Column("path", sa.String(length=255), nullable=False),
        sa.Column("status_code", sa.Integer(), nullable=False),
        sa.Column("response_body", sa.JSON(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["realm_id"], ["realms.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint(
            "realm_id",
            "key",
            "method",
            "path",
            name="uq_idempotency_keys_scope",
        ),
    )


def downgrade() -> None:
    op.drop_table("idempotency_keys")

    op.drop_index("ix_leases_realm_id", table_name="leases")
    op.drop_index("ix_leases_id", table_name="leases")
    op.drop_table("leases")

    op.drop_index("ix_properties_realm_id", table_name="properties")
    op.drop_index("ix_properties_id", table_name="properties")
    op.drop_table("properties")
