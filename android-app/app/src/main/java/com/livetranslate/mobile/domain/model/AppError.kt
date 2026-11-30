package com.livetranslate.mobile.domain.model

enum class RequiredPermission {
    POST_NOTIFICATIONS,
    SYSTEM_ALERT_WINDOW,
    MEDIA_PROJECTION,
}

/** Canonical Android domain error hierarchy matching docs/ERROR_CATALOG.md Section 1.3. */
sealed interface AppError {
    data object NetworkUnavailable : AppError

    data class ServerError(
        val code: String,
        val message: String,
        val recoverable: Boolean,
    ) : AppError

    data class QuotaExhausted(val cycleEndAtIso: String?) : AppError

    data object DrmProtectedAudio : AppError

    data class PermissionDenied(val permission: RequiredPermission) : AppError

    data class CodecFailure(val nativeCode: Int) : AppError

    data object AuthSessionExpired : AppError
}
