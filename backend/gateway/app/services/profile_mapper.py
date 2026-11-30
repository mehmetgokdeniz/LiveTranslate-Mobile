"""DTO mapping helpers for user profile & quota summary."""

from datetime import UTC, datetime

from gateway.app.db.models_auth import User, UserQuota
from gateway.app.schemas.auth import QuotaSummaryDto, UserProfileDto


def ensure_utc(dt: datetime) -> datetime:
    """Attach UTC tzinfo when reading naive timestamps from SQLite test engines."""
    return dt if dt.tzinfo is not None else dt.replace(tzinfo=UTC)


def build_user_profile(user: User, quota: UserQuota) -> UserProfileDto:
    """Explicitly map ORM entities to UserProfileDto without leaking sensitive fields."""
    return UserProfileDto(
        id=user.id,
        email=user.email,
        display_name=user.display_name,
        role=user.role,
        subscription_tier=user.subscription_tier,
        cloud_sync_enabled=user.cloud_sync_enabled,
        quota=QuotaSummaryDto(
            remaining_seconds=quota.remaining_seconds,
            cycle_allowance_seconds=quota.cycle_allowance_seconds,
            cycle_start_at=ensure_utc(quota.cycle_start_at),
            cycle_end_at=ensure_utc(quota.cycle_end_at),
        ),
    )
