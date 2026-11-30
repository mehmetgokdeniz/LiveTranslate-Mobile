"""Initial PostgreSQL 16 schema matching docs/04_DATABASE_SCHEMA.md.

Revision ID: 0001_initial_schema
Revises: None
Create Date: 2026-11-28
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "0001_initial_schema"
down_revision: str | None = None
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    user_role_enum = sa.Enum("USER_FREE", "USER_PRO", "ADMIN", name="user_role_enum")
    subscription_tier_enum = sa.Enum("FREE", "PRO", name="subscription_tier_enum")
    subscription_status_enum = sa.Enum(
        "ACTIVE", "GRACE_PERIOD", "CANCELED", "EXPIRED", "REVOKED", name="subscription_status_enum"
    )
    translation_quality_enum = sa.Enum("DRAFT_ONLY", "HYBRID", name="translation_quality_enum")
    quota_ledger_reason_enum = sa.Enum(
        "CYCLE_GRANT",
        "SESSION_DEBIT",
        "UPGRADE_BONUS",
        "ADMIN_ADJUSTMENT",
        name="quota_ledger_reason_enum",
    )

    op.create_table(
        "users",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("email", sa.String(255), nullable=False),
        sa.Column("password_hash", sa.String(255), nullable=True),
        sa.Column("google_sub", sa.String(255), nullable=True, unique=True),
        sa.Column("display_name", sa.String(80), nullable=False),
        sa.Column("role", user_role_enum, nullable=False, server_default="USER_FREE"),
        sa.Column(
            "subscription_tier", subscription_tier_enum, nullable=False, server_default="FREE"
        ),
        sa.Column("cloud_sync_enabled", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("failed_login_attempts", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("locked_until", sa.DateTime(timezone=True), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint("failed_login_attempts >= 0", name="chk_users_failed_attempts_nonneg"),
        sa.CheckConstraint(
            "password_hash IS NOT NULL OR google_sub IS NOT NULL", name="chk_auth_provider"
        ),
    )
    op.create_index("uq_users_email_lower", "users", [sa.text("lower(email)")], unique=True)

    op.create_table(
        "refresh_tokens",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column(
            "user_id", sa.Uuid(), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False
        ),
        sa.Column("family_id", sa.Uuid(), nullable=False),
        sa.Column("token_hash", sa.String(64), nullable=False, unique=True),
        sa.Column("is_revoked", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_refresh_tokens_user_family", "refresh_tokens", ["user_id", "family_id"])
    op.create_index("ix_refresh_tokens_expires_at", "refresh_tokens", ["expires_at"])

    op.create_table(
        "user_quotas",
        sa.Column(
            "user_id", sa.Uuid(), sa.ForeignKey("users.id", ondelete="CASCADE"), primary_key=True
        ),
        sa.Column("remaining_seconds", sa.BigInteger(), nullable=False),
        sa.Column("cycle_allowance_seconds", sa.BigInteger(), nullable=False),
        sa.Column("cycle_start_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("cycle_end_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint("remaining_seconds >= 0", name="chk_quota_remaining_nonneg"),
        sa.CheckConstraint("cycle_allowance_seconds > 0", name="chk_quota_allowance_pos"),
        sa.CheckConstraint("cycle_end_at > cycle_start_at", name="chk_cycle_window"),
    )
    op.create_index("ix_user_quotas_cycle_end", "user_quotas", ["cycle_end_at"])

    op.create_table(
        "translation_sessions",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column(
            "user_id", sa.Uuid(), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False
        ),
        sa.Column("source_lang", sa.String(10), nullable=False),
        sa.Column("target_lang", sa.String(10), nullable=False),
        sa.Column("translation_quality", translation_quality_enum, nullable=False),
        sa.Column("worker_id", sa.String(100), nullable=False),
        sa.Column("total_speech_seconds", sa.BigInteger(), nullable=False, server_default="0"),
        sa.Column("close_reason", sa.String(64), nullable=True),
        sa.Column("started_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("ended_at", sa.DateTime(timezone=True), nullable=True),
        sa.CheckConstraint("total_speech_seconds >= 0", name="chk_session_speech_nonneg"),
    )
    op.create_index(
        "ix_translation_sessions_user_started", "translation_sessions", ["user_id", "started_at"]
    )

    op.create_table(
        "quota_ledger_entries",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column(
            "user_id", sa.Uuid(), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False
        ),
        sa.Column(
            "session_id",
            sa.Uuid(),
            sa.ForeignKey("translation_sessions.id", ondelete="SET NULL"),
            nullable=True,
        ),
        sa.Column("delta_seconds", sa.BigInteger(), nullable=False),
        sa.Column("balance_after_seconds", sa.BigInteger(), nullable=False),
        sa.Column("reason", quota_ledger_reason_enum, nullable=False),
        sa.Column("idempotency_key", sa.String(160), nullable=True, unique=True),
        sa.Column("note", sa.String(200), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint("balance_after_seconds >= 0", name="chk_ledger_balance_nonneg"),
    )
    op.create_index(
        "ix_quota_ledger_user_created", "quota_ledger_entries", ["user_id", "created_at"]
    )

    op.create_table(
        "subscriptions",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column(
            "user_id", sa.Uuid(), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False
        ),
        sa.Column("provider", sa.String(32), nullable=False, server_default="GOOGLE_PLAY"),
        sa.Column("product_id", sa.String(100), nullable=False),
        sa.Column("purchase_token", sa.String(512), nullable=False, unique=True),
        sa.Column("status", subscription_status_enum, nullable=False),
        sa.Column("starts_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_subscriptions_user_status", "subscriptions", ["user_id", "status"])

    op.create_table(
        "custom_glossaries",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column(
            "user_id", sa.Uuid(), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False
        ),
        sa.Column("name", sa.String(60), nullable=False),
        sa.Column("source_lang", sa.String(10), nullable=False),
        sa.Column("target_lang", sa.String(10), nullable=False),
        sa.Column("is_deleted", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index(
        "ix_custom_glossaries_user_updated", "custom_glossaries", ["user_id", "updated_at"]
    )

    op.create_table(
        "glossary_terms",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column(
            "glossary_id",
            sa.Uuid(),
            sa.ForeignKey("custom_glossaries.id", ondelete="CASCADE"),
            nullable=False,
        ),
        sa.Column("source_term", sa.String(80), nullable=False),
        sa.Column("target_term", sa.String(80), nullable=False),
        sa.Column("sort_order", sa.Integer(), nullable=False, server_default="0"),
        sa.UniqueConstraint("glossary_id", "source_term", name="uq_glossary_source_term"),
    )

    op.create_table(
        "history_sessions",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column(
            "user_id", sa.Uuid(), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False
        ),
        sa.Column("title", sa.String(120), nullable=False),
        sa.Column("source_lang", sa.String(10), nullable=False),
        sa.Column("target_lang", sa.String(10), nullable=False),
        sa.Column("utterance_count", sa.Integer(), nullable=False, server_default="0"),
        sa.Column("is_deleted", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("started_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("ended_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint("utterance_count >= 0", name="chk_history_utterance_count_nonneg"),
    )
    op.create_index(
        "ix_history_sessions_user_updated", "history_sessions", ["user_id", "updated_at"]
    )

    op.create_table(
        "history_utterances",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column(
            "history_session_id",
            sa.Uuid(),
            sa.ForeignKey("history_sessions.id", ondelete="CASCADE"),
            nullable=False,
        ),
        sa.Column("utt_id", sa.Integer(), nullable=False),
        sa.Column("source_text", sa.Text(), nullable=False),
        sa.Column("translated_text", sa.Text(), nullable=False),
        sa.Column("speaker", sa.String(16), nullable=True),
        sa.Column("polished_by_llm", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("spoken_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint("utt_id > 0", name="chk_history_utt_id_pos"),
        sa.UniqueConstraint("history_session_id", "utt_id", name="uq_history_session_utt"),
    )

    op.create_table(
        "vocabulary_entries",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column(
            "user_id", sa.Uuid(), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False
        ),
        sa.Column("term", sa.String(120), nullable=False),
        sa.Column("translation", sa.String(200), nullable=False),
        sa.Column("source_lang", sa.String(10), nullable=False),
        sa.Column("target_lang", sa.String(10), nullable=False),
        sa.Column("context_source_sentence", sa.Text(), nullable=True),
        sa.Column("context_translated_sentence", sa.Text(), nullable=True),
        sa.Column("is_deleted", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_vocabulary_user_updated", "vocabulary_entries", ["user_id", "updated_at"])


def downgrade() -> None:
    for table in (
        "vocabulary_entries",
        "history_utterances",
        "history_sessions",
        "glossary_terms",
        "custom_glossaries",
        "subscriptions",
        "quota_ledger_entries",
        "translation_sessions",
        "user_quotas",
        "refresh_tokens",
        "users",
    ):
        op.drop_table(table)
