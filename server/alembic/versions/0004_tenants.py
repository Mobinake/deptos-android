"""Inquilinos, contactos, propiedades asignadas y depósitos en garantía

Revision ID: 0004_tenants
Revises: 0003_properties_leases
Create Date: 2026-12-16
"""

from collections.abc import Sequence

import sqlalchemy as sa

from alembic import op
from app.models.tenant import PaymentType, SecurityDepositKind

revision: str = "0004_tenants"
down_revision: str | Sequence[str] | None = "0003_properties_leases"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def _enum_values(enum_type: type[SecurityDepositKind] | type[PaymentType]) -> list[str]:
    return [member.value for member in enum_type]


def upgrade() -> None:
    op.create_table(
        "tenants",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("realm_id", sa.Integer(), nullable=False),
        sa.Column("reference", sa.String(length=60), nullable=True),
        sa.Column("lease_id", sa.Integer(), nullable=False),
        sa.Column("name", sa.String(length=180), nullable=False),
        sa.Column("is_company", sa.Boolean(), nullable=False),
        sa.Column("company", sa.String(length=180), nullable=True),
        sa.Column("manager", sa.String(length=180), nullable=True),
        sa.Column("legal_form", sa.String(length=80), nullable=True),
        sa.Column("tax_id", sa.String(length=40), nullable=True),
        sa.Column("capital", sa.Numeric(precision=14, scale=2), nullable=True),
        sa.Column("street1", sa.String(length=180), nullable=True),
        sa.Column("street2", sa.String(length=180), nullable=True),
        sa.Column("zip_code", sa.String(length=20), nullable=True),
        sa.Column("city", sa.String(length=120), nullable=True),
        sa.Column("state", sa.String(length=120), nullable=True),
        sa.Column("country", sa.String(length=120), nullable=True),
        sa.Column("begin_date", sa.Date(), nullable=False),
        sa.Column("end_date", sa.Date(), nullable=False),
        sa.Column("termination_date", sa.Date(), nullable=True),
        sa.Column("is_vat", sa.Boolean(), nullable=False),
        sa.Column("vat_ratio", sa.Numeric(precision=6, scale=2), nullable=False),
        sa.Column("discount", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("expected_security_deposit", sa.Numeric(precision=14, scale=2), nullable=True),
        sa.Column("renewal_count", sa.Integer(), nullable=False),
        sa.Column("last_renewed_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["realm_id"], ["realms.id"], ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["lease_id"], ["leases.id"], ondelete="RESTRICT"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index("ix_tenants_id", "tenants", ["id"], unique=False)
    op.create_index("ix_tenants_realm_id", "tenants", ["realm_id"], unique=False)

    op.create_table(
        "tenant_contacts",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("tenant_id", sa.Integer(), nullable=False),
        sa.Column("name", sa.String(length=180), nullable=False),
        sa.Column("email", sa.String(length=254), nullable=True),
        sa.Column("phone1", sa.String(length=40), nullable=True),
        sa.Column("phone2", sa.String(length=40), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["tenant_id"], ["tenants.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index("ix_tenant_contacts_id", "tenant_contacts", ["id"], unique=False)
    op.create_index("ix_tenant_contacts_tenant_id", "tenant_contacts", ["tenant_id"], unique=False)

    op.create_table(
        "tenant_properties",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("tenant_id", sa.Integer(), nullable=False),
        sa.Column("property_id", sa.Integer(), nullable=False),
        sa.Column("rent", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("expenses", sa.JSON(), nullable=False, server_default=sa.text("'[]'")),
        sa.Column("entry_date", sa.Date(), nullable=True),
        sa.Column("exit_date", sa.Date(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["property_id"], ["properties.id"], ondelete="RESTRICT"),
        sa.ForeignKeyConstraint(["tenant_id"], ["tenants.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index("ix_tenant_properties_id", "tenant_properties", ["id"], unique=False)
    op.create_index(
        "ix_tenant_properties_tenant_id",
        "tenant_properties",
        ["tenant_id"],
        unique=False,
    )
    op.create_index(
        "ix_tenant_properties_property_id",
        "tenant_properties",
        ["property_id"],
        unique=False,
    )

    op.create_table(
        "security_deposit_entries",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("tenant_id", sa.Integer(), nullable=False),
        sa.Column(
            "kind",
            sa.Enum(
                *_enum_values(SecurityDepositKind),
                name="security_deposit_kinds",
                native_enum=False,
                length=20,
            ),
            nullable=False,
        ),
        sa.Column("amount", sa.Numeric(precision=14, scale=2), nullable=False),
        sa.Column("date", sa.Date(), nullable=False),
        sa.Column(
            "payment_type",
            sa.Enum(
                *_enum_values(PaymentType),
                name="payment_types",
                native_enum=False,
                length=20,
            ),
            nullable=False,
        ),
        sa.Column("reference", sa.String(length=120), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.ForeignKeyConstraint(["tenant_id"], ["tenants.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(
        "ix_security_deposit_entries_id",
        "security_deposit_entries",
        ["id"],
        unique=False,
    )
    op.create_index(
        "ix_security_deposit_entries_tenant_id",
        "security_deposit_entries",
        ["tenant_id"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index(
        "ix_security_deposit_entries_tenant_id",
        table_name="security_deposit_entries",
    )
    op.drop_index("ix_security_deposit_entries_id", table_name="security_deposit_entries")
    op.drop_table("security_deposit_entries")

    op.drop_index("ix_tenant_properties_property_id", table_name="tenant_properties")
    op.drop_index("ix_tenant_properties_tenant_id", table_name="tenant_properties")
    op.drop_index("ix_tenant_properties_id", table_name="tenant_properties")
    op.drop_table("tenant_properties")

    op.drop_index("ix_tenant_contacts_tenant_id", table_name="tenant_contacts")
    op.drop_index("ix_tenant_contacts_id", table_name="tenant_contacts")
    op.drop_table("tenant_contacts")

    op.drop_index("ix_tenants_realm_id", table_name="tenants")
    op.drop_index("ix_tenants_id", table_name="tenants")
    op.drop_table("tenants")
