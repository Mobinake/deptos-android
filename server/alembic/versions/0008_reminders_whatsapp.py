"""Índices de consulta para recordatorios de WhatsApp

Revision ID: 0008_reminders_whatsapp
Revises: 0007_templates_docs_emails
Create Date: 2026-12-18
"""

from collections.abc import Sequence

from alembic import op

revision: str = "0008_reminders_whatsapp"
down_revision: str | Sequence[str] | None = "0007_templates_docs_emails"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_index(
        "ix_documents_realm_expiry",
        "documents",
        ["realm_id", "expiry_date"],
        unique=False,
    )
    op.create_index(
        "ix_rents_realm_due_date",
        "rents",
        ["realm_id", "due_date"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index("ix_rents_realm_due_date", table_name="rents")
    op.drop_index("ix_documents_realm_expiry", table_name="documents")
