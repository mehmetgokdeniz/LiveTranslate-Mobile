"""Core auth, quota, subscription, and streaming session ORM models (docs/04_DATABASE_SCHEMA)."""

from datetime import UTC, datetime
from uuid import UUID, uuid4

from sqlalchemy import (
    BigInteger,
    Boolean,
    CheckConstraint,
    DateTime,
    Enum,
    ForeignKey,
    Index,
    Integer,
    String,
    Uuid,
    text,
)
from sqlalchemy.orm import Mapped, mapped_column

from gateway.app.db.base import Base
from livetranslate_shared.enums import (
    QuotaLedgerReason,
    SubscriptionStatus,
    SubscriptionTier,
    TranslationQuality,
    UserRole,
)


def _utc_now() -> datetime:
    return datetime.now(UTC)


class User(Base):
    __tablename__ = "users"
    __table_args__ = (
        CheckConstraint("failed_login_attempts >= 0", name="chk_users_failed_attempts_nonneg"),
        CheckConstraint(
            "password_hash IS NOT NULL OR google_sub IS NOT NULL",
            name="chk_auth_provider",
        ),
        Index("uq_users_email_lower", text("lower(email)"), unique=True),
    )

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True, default=uuid4)
    email: Mapped[str] = mapped_column(String(255), nullable=False)
    password_hash: Mapped[str | None] = mapped_column(String(255), nullable=True)
    google_sub: Mapped[str | None] = mapped_column(String(255), nullable=True, unique=True)
    display_name: Mapped[str] = mapped_column(String(80), nullable=False)
    role: Mapped[UserRole] = mapped_column(
        Enum(UserRole, name="user_role_enum"), nullable=False, default=UserRole.USER_FREE
    )
    subscription_tier: Mapped[SubscriptionTier] = mapped_column(
        Enum(SubscriptionTier, name="subscription_tier_enum"),
        nullable=False,
        default=SubscriptionTier.FREE,
    )
    cloud_sync_enabled: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    failed_login_attempts: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    locked_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now, onupdate=_utc_now
    )


class RefreshToken(Base):
    __tablename__ = "refresh_tokens"
    __table_args__ = (
        Index("ix_refresh_tokens_user_family", "user_id", "family_id"),
        Index("ix_refresh_tokens_expires_at", "expires_at"),
    )

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True, default=uuid4)
    user_id: Mapped[UUID] = mapped_column(
        Uuid, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    family_id: Mapped[UUID] = mapped_column(Uuid, nullable=False)
    token_hash: Mapped[str] = mapped_column(String(64), nullable=False, unique=True)
    is_revoked: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now
    )


class UserQuota(Base):
    __tablename__ = "user_quotas"
    __table_args__ = (
        CheckConstraint("remaining_seconds >= 0", name="chk_quota_remaining_nonneg"),
        CheckConstraint("cycle_allowance_seconds > 0", name="chk_quota_allowance_pos"),
        CheckConstraint("cycle_end_at > cycle_start_at", name="chk_cycle_window"),
        Index("ix_user_quotas_cycle_end", "cycle_end_at"),
    )

    user_id: Mapped[UUID] = mapped_column(
        Uuid, ForeignKey("users.id", ondelete="CASCADE"), primary_key=True
    )
    remaining_seconds: Mapped[int] = mapped_column(BigInteger, nullable=False)
    cycle_allowance_seconds: Mapped[int] = mapped_column(BigInteger, nullable=False)
    cycle_start_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    cycle_end_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now, onupdate=_utc_now
    )


class TranslationSession(Base):
    __tablename__ = "translation_sessions"
    __table_args__ = (
        CheckConstraint("total_speech_seconds >= 0", name="chk_session_speech_nonneg"),
        Index("ix_translation_sessions_user_started", "user_id", "started_at"),
    )

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True, default=uuid4)
    user_id: Mapped[UUID] = mapped_column(
        Uuid, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    source_lang: Mapped[str] = mapped_column(String(10), nullable=False)
    target_lang: Mapped[str] = mapped_column(String(10), nullable=False)
    translation_quality: Mapped[TranslationQuality] = mapped_column(
        Enum(TranslationQuality, name="translation_quality_enum"), nullable=False
    )
    worker_id: Mapped[str] = mapped_column(String(100), nullable=False)
    total_speech_seconds: Mapped[int] = mapped_column(BigInteger, nullable=False, default=0)
    close_reason: Mapped[str | None] = mapped_column(String(64), nullable=True)
    started_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now
    )
    ended_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)


class QuotaLedgerEntry(Base):
    __tablename__ = "quota_ledger_entries"
    __table_args__ = (
        CheckConstraint("balance_after_seconds >= 0", name="chk_ledger_balance_nonneg"),
        Index("ix_quota_ledger_user_created", "user_id", "created_at"),
    )

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True, default=uuid4)
    user_id: Mapped[UUID] = mapped_column(
        Uuid, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    session_id: Mapped[UUID | None] = mapped_column(
        Uuid, ForeignKey("translation_sessions.id", ondelete="SET NULL"), nullable=True
    )
    delta_seconds: Mapped[int] = mapped_column(BigInteger, nullable=False)
    balance_after_seconds: Mapped[int] = mapped_column(BigInteger, nullable=False)
    reason: Mapped[QuotaLedgerReason] = mapped_column(
        Enum(QuotaLedgerReason, name="quota_ledger_reason_enum"), nullable=False
    )
    idempotency_key: Mapped[str | None] = mapped_column(String(160), nullable=True, unique=True)
    note: Mapped[str | None] = mapped_column(String(200), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now
    )


class Subscription(Base):
    __tablename__ = "subscriptions"
    __table_args__ = (Index("ix_subscriptions_user_status", "user_id", "status"),)

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True, default=uuid4)
    user_id: Mapped[UUID] = mapped_column(
        Uuid, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    provider: Mapped[str] = mapped_column(String(32), nullable=False, default="GOOGLE_PLAY")
    product_id: Mapped[str] = mapped_column(String(100), nullable=False)
    purchase_token: Mapped[str] = mapped_column(String(512), nullable=False, unique=True)
    status: Mapped[SubscriptionStatus] = mapped_column(
        Enum(SubscriptionStatus, name="subscription_status_enum"), nullable=False
    )
    starts_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now, onupdate=_utc_now
    )
