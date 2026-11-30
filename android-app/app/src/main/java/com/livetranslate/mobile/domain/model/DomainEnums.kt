package com.livetranslate.mobile.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Canonical domain enumerations strictly matching docs/GLOSSARY.md. */
@Serializable
enum class ConnectionMode {
    @SerialName("CLOUD")
    CLOUD,

    @SerialName("SELF_HOSTED")
    SELF_HOSTED,
}

@Serializable
enum class SubscriptionTier {
    @SerialName("FREE")
    FREE,

    @SerialName("PRO")
    PRO,
}

@Serializable
enum class SubscriptionStatus {
    @SerialName("ACTIVE")
    ACTIVE,

    @SerialName("GRACE_PERIOD")
    GRACE_PERIOD,

    @SerialName("CANCELED")
    CANCELED,

    @SerialName("EXPIRED")
    EXPIRED,

    @SerialName("REVOKED")
    REVOKED,
}

@Serializable
enum class UserRole {
    @SerialName("GUEST_SELF_HOSTED")
    GUEST_SELF_HOSTED,

    @SerialName("USER_FREE")
    USER_FREE,

    @SerialName("USER_PRO")
    USER_PRO,

    @SerialName("ADMIN")
    ADMIN,
}

@Serializable
enum class TranslationQuality {
    @SerialName("DRAFT_ONLY")
    DRAFT_ONLY,

    @SerialName("HYBRID")
    HYBRID,
}

@Serializable
enum class SubtitleStatus {
    @SerialName("draft")
    DRAFT,

    @SerialName("final")
    FINAL,
}

@Serializable
enum class SessionState {
    @SerialName("IDLE")
    IDLE,

    @SerialName("PERMISSIONS_REQUIRED")
    PERMISSIONS_REQUIRED,

    @SerialName("CONNECTING")
    CONNECTING,

    @SerialName("STREAMING")
    STREAMING,

    @SerialName("PAUSED_BY_USER")
    PAUSED_BY_USER,

    @SerialName("IDLE_SLEEP")
    IDLE_SLEEP,

    @SerialName("DRM_BLOCKED")
    DRM_BLOCKED,

    @SerialName("RECONNECTING")
    RECONNECTING,

    @SerialName("QUOTA_EXHAUSTED")
    QUOTA_EXHAUSTED,

    @SerialName("ERROR")
    ERROR,
}

@Serializable
enum class OverlayOrientationMode {
    @SerialName("PORTRAIT_VERTICAL_VIDEO")
    PORTRAIT_VERTICAL_VIDEO,

    @SerialName("LANDSCAPE_CINEMA")
    LANDSCAPE_CINEMA,
}

@Serializable
enum class QuotaLedgerReason {
    @SerialName("CYCLE_GRANT")
    CYCLE_GRANT,

    @SerialName("SESSION_DEBIT")
    SESSION_DEBIT,

    @SerialName("UPGRADE_BONUS")
    UPGRADE_BONUS,

    @SerialName("ADMIN_ADJUSTMENT")
    ADMIN_ADJUSTMENT,
}

@Serializable
enum class SyncStatus {
    @SerialName("LOCAL_ONLY")
    LOCAL_ONLY,

    @SerialName("PENDING_UPLOAD")
    PENDING_UPLOAD,

    @SerialName("SYNCED")
    SYNCED,

    @SerialName("PENDING_DELETE")
    PENDING_DELETE,
}
