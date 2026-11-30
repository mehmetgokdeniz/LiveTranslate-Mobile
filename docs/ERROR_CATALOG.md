# Error Catalog & Fault Recovery Specification

All backend REST errors, WebSocket close codes, and Android typed errors MUST use the exact canonical codes and envelopes defined here. Raw stack traces, internal SQL messages, or sensitive tokens MUST NEVER leak to clients.

---

## 1. Standard Error Envelopes

### 1.1 REST API Error Envelope (`application/json`)
```json
{
  "error": {
    "code": "QUOTA_EXHAUSTED",
    "message": "Your monthly speech-active quota has been exhausted.",
    "details": {
      "remaining_seconds": 0,
      "cycle_end_at": "2026-12-28T00:00:00Z"
    },
    "request_id": "req_01JDE4F9A2K3M4N5P6Q7R8S9T0"
  }
}
```

### 1.2 WebSocket Error Control Frame (Sent prior to close when applicable)
```json
{
  "type": "error",
  "code": "QUOTA_EXHAUSTED",
  "message": "Monthly speech-active quota exhausted.",
  "recoverable": false,
  "server_ts": 1732750199000
}
```

### 1.3 Android Domain Error Hierarchy (`sealed interface AppError`)
Every repository, network client, and JNI bridge maps exceptions into a typed `AppError` (never exposing raw `IOException` or `HttpException` to Compose UI):
- `AppError.NetworkUnavailable`
- `AppError.ServerError(code: String, message: String, recoverable: Boolean)`
- `AppError.QuotaExhausted(cycleEndAtIso: String?)`
- `AppError.DrmProtectedAudio`
- `AppError.PermissionDenied(permission: RequiredPermission)`
- `AppError.CodecFailure(nativeCode: Int)`
- `AppError.AuthSessionExpired`

---

## 2. Categorized Error Registry

### 2.1 Authentication & Authorization Errors
| Error Code | HTTP / WS Status | User-Facing Message (EN Default) | Recovery / Trigger Condition |
| :--- | :---: | :--- | :--- |
| `AUTH_INVALID_CREDENTIALS` | `401` | Invalid email or password. | Wrong email/password on `/auth/login`. |
| `AUTH_EMAIL_ALREADY_EXISTS` | `409` | An account with this email already exists. | Duplicate `LOWER(email)` on `/auth/register`. |
| `AUTH_ACCOUNT_LOCKED` | `423` | Too many failed sign-in attempts. Please wait 15 minutes. | 5 consecutive failed logins. |
| `AUTH_GOOGLE_TOKEN_INVALID` | `401` | Google sign-in could not be verified. Please try again. | Expired, tampered, or wrong-audience Google ID Token. |
| `AUTH_UNAUTHORIZED` | `401` / WS `4001` | Your session has expired. Please sign in again. | Missing, invalid, or expired JWT Access Token. Client attempts single silent `/auth/refresh`; if that fails, prompts login. |
| `AUTH_TOKEN_EXPIRED` | `401` | Session expired. Please sign in again. | Refresh token past `expires_at`. Clear Keystore tokens and route to Login. |
| `AUTH_TOKEN_REVOKED` | `401` | Session has been signed out. | Refresh token explicitly revoked via logout. |
| `AUTH_TOKEN_REUSE_DETECTED` | `401` | Security alert: session invalidated. Please sign in again. | Revoked refresh token reused; entire `family_id` revoked immediately. |
| `AUTH_FORBIDDEN_TIER` | `403` | This feature requires a Pro subscription. | `USER_FREE` accesses Cloud Sync or Cloud Glossary endpoints. Prompt Upgrade Sheet. |
| `AUTH_FORBIDDEN_ROLE` | `403` | You do not have permission to perform this action. | Non-`ADMIN` accesses `/api/v1/admin/*`. |
| `AUTH_WEBHOOK_SIGNATURE_INVALID` | `401` | Invalid webhook authentication. | Invalid Google Pub/Sub OIDC JWT on `/billing/google/rtdn`. |

### 2.2 Quota & Billing Errors
| Error Code | HTTP / WS Status | User-Facing Message (EN Default) | Recovery / Trigger Condition |
| :--- | :---: | :--- | :--- |
| `QUOTA_EXHAUSTED` | `402` / WS `4002` | You have used all your monthly speech-active minutes. Upgrade to Pro or switch to Self-Hosted mode. | `user_quotas.remaining_seconds == 0` at handshake or mid-session flush. Stop reconnect loop; show Upgrade/Self-Hosted dialog. |
| `CONCURRENT_SESSION_LIMIT` | WS `4009` | Another live translation session is already active on your account. | Exceeds `1` session (`FREE`) or `2` sessions (`PRO`). Stop reconnect loop; notify user. |
| `BILLING_PURCHASE_INVALID` | `400` | We could not verify your Google Play purchase. | Google Play API returns canceled/expired/invalid state. |
| `BILLING_TOKEN_ALREADY_BOUND` | `409` | This Google Play subscription is already linked to another account. | `purchase_token` exists in `subscriptions` under a different `user_id`. |

### 2.3 Streaming, Audio & GPU Worker Errors
| Error Code | HTTP / WS Status | User-Facing Message (EN Default) | Recovery / Trigger Condition |
| :--- | :---: | :--- | :--- |
| `DRM_AUDIO_BLOCKED` | Client Local | This app blocks internal audio capture due to DRM protection. | `150` consecutive `20 ms` all-zero PCM frames (`3 s`) while `AudioManager.isMusicActive == true`. Pause upstream streaming; auto-recover when non-zero PCM resumes. |
| `INVALID_STREAM_PARAMS` | WS `4000` | Invalid language or stream settings selected. | Unsupported `target_lang`, `codec != opus`, or `mode != diff`. Do not auto-reconnect. |
| `RESUME_SESSION_EXPIRED` | WS `4010` | Previous session expired; starting a fresh translation stream. | Client reconnects with `resume_session_id` older than `30 s`. Client immediately reconnects without `resume_session_id`. |
| `AUDIO_FRAME_DECODE_ERROR` | WS `4003` | Audio stream corrupted. Reconnecting... | Malformed Opus packet > `512` bytes or `libopus` decode failure > `5` consecutive frames. Re-initialize JNI encoder and reconnect. |
| `GPU_CAPACITY_UNAVAILABLE` | `503` / WS `4503` | Translation servers are currently busy. Retrying shortly... | Zero healthy GPU workers with `active_sessions < max_sessions` in Redis. Client applies exponential backoff reconnect. |
| `WORKER_CONNECTION_LOST` | WS `1011` | Translation worker interrupted. Reconnecting seamlessly... | GPU worker crashed or disconnected from Gateway. Client buffers up to `3 s` in `AudioRingBuffer` and reconnects. |
| `SELF_HOSTED_URL_INVALID` | Client Local | Enter a valid `wss://` server URL (or local LAN `ws://` address). | Scheme validation failure or public cleartext `ws://` rejected. |
| `SELF_HOSTED_UNREACHABLE` | Client Local | Could not connect to your custom server. Check URL, port, and firewall. | TCP/TLS handshake failure or `/health` timeout (`> 5 s`). |
| `NATIVE_CODEC_INIT_FAILED` | Client Local | Audio processor failed to initialize on this device. | JNI `libopus` or ONNX Runtime `Silero VAD` load failure. Stop ForegroundService cleanly and report `ERROR`. |
| `MEDIA_PROJECTION_REVOKED` | Client Local | Screen audio capture permission was revoked by Android. | `MediaProjection.Callback.onStop()` fired by OS. Stop capture + overlay cleanly and transition to `IDLE`. |

### 2.4 Validation, Sync & General Errors
| Error Code | HTTP / WS Status | User-Facing Message (EN Default) | Recovery / Trigger Condition |
| :--- | :---: | :--- | :--- |
| `VALIDATION_ERROR` | `422` | Some input values are invalid. | Pydantic v2 validation error (field errors included in `details`). |
| `RESOURCE_NOT_FOUND` | `404` | The requested item could not be found. | Missing entity ID or entity belongs to another user (prevents IDOR existence oracle). |
| `GLOSSARY_LIMIT_EXCEEDED` | `400` | You can save up to 20 custom glossaries with 50 terms each. | User attempts to exceed `20` glossaries or `50` terms/glossary. |
| `SYNC_DISABLED` | `403` | Cloud Sync is turned off in your settings. | Sync endpoint called while `cloud_sync_enabled == false`. |
| `RATE_LIMIT_EXCEEDED` | `429` | Too many requests. Please wait a moment and try again. | Redis sliding window exceeded; includes `Retry-After` header. |
| `EXTERNAL_SERVICE_UNAVAILABLE` | `503` | External verification service is temporarily unavailable. | Google Play API or OAuth JWKS upstream timeout. |
| `INTERNAL_SERVER_ERROR` | `500` | An unexpected server error occurred. | Unhandled exception caught by global FastAPI handler; logged with `request_id`. |
