"""Canonical domain enumerations matching docs/GLOSSARY.md."""

from enum import StrEnum


class ConnectionMode(StrEnum):
    """Determines whether client targets managed Cloud or user Self-Hosted server."""

    CLOUD = "CLOUD"
    SELF_HOSTED = "SELF_HOSTED"


class SubscriptionTier(StrEnum):
    """Commercial Cloud entitlement tier."""

    FREE = "FREE"
    PRO = "PRO"


class SubscriptionStatus(StrEnum):
    """Google Play subscription lifecycle status."""

    ACTIVE = "ACTIVE"
    GRACE_PERIOD = "GRACE_PERIOD"
    CANCELED = "CANCELED"
    EXPIRED = "EXPIRED"
    REVOKED = "REVOKED"


class UserRole(StrEnum):
    """Canonical RBAC roles matching docs/09_RBAC_PERMISSIONS.md."""

    GUEST_SELF_HOSTED = "GUEST_SELF_HOSTED"
    USER_FREE = "USER_FREE"
    USER_PRO = "USER_PRO"
    ADMIN = "ADMIN"


class TranslationQuality(StrEnum):
    """Translation pipeline tier selector."""

    DRAFT_ONLY = "DRAFT_ONLY"
    HYBRID = "HYBRID"


class SubtitleStatus(StrEnum):
    """Wire subtitle status values emitted in subtitle_diff frames."""

    DRAFT = "draft"
    FINAL = "final"


class SessionState(StrEnum):
    """Live translation session FSM states matching docs/03_APPFLOW.md."""

    IDLE = "IDLE"
    PERMISSIONS_REQUIRED = "PERMISSIONS_REQUIRED"
    CONNECTING = "CONNECTING"
    STREAMING = "STREAMING"
    PAUSED_BY_USER = "PAUSED_BY_USER"
    IDLE_SLEEP = "IDLE_SLEEP"
    DRM_BLOCKED = "DRM_BLOCKED"
    RECONNECTING = "RECONNECTING"
    QUOTA_EXHAUSTED = "QUOTA_EXHAUSTED"
    ERROR = "ERROR"


class OverlayOrientationMode(StrEnum):
    """Floating subtitle layout orientation profile."""

    PORTRAIT_VERTICAL_VIDEO = "PORTRAIT_VERTICAL_VIDEO"
    LANDSCAPE_CINEMA = "LANDSCAPE_CINEMA"


class QuotaLedgerReason(StrEnum):
    """Immutable quota ledger entry reason codes."""

    CYCLE_GRANT = "CYCLE_GRANT"
    SESSION_DEBIT = "SESSION_DEBIT"
    UPGRADE_BONUS = "UPGRADE_BONUS"
    ADMIN_ADJUSTMENT = "ADMIN_ADJUSTMENT"


class SyncStatus(StrEnum):
    """Local-first Room SQLite synchronization states."""

    LOCAL_ONLY = "LOCAL_ONLY"
    PENDING_UPLOAD = "PENDING_UPLOAD"
    SYNCED = "SYNCED"
    PENDING_DELETE = "PENDING_DELETE"
