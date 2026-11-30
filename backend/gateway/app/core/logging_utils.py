"""Structured log scrubber preventing secret, token, PII & raw audio leaks (SEC-02)."""

from collections.abc import Mapping

SENSITIVE_KEYS: frozenset[str] = frozenset(
    {
        "authorization",
        "password",
        "password_hash",
        "refresh_token",
        "access_token",
        "purchase_token",
        "google_id_token",
        "token_hash",
        "api_key",
        "self_hosted_api_key",
        "pcm",
        "audio",
        "opus_bytes",
    }
)


def redact_sensitive_mapping(payload: Mapping[str, object]) -> dict[str, object]:
    """Recursively redact sensitive fields before structured JSON logging."""
    redacted: dict[str, object] = {}
    for key, value in payload.items():
        if key.lower() in SENSITIVE_KEYS:
            redacted[key] = "[REDACTED]"
        elif isinstance(value, Mapping):
            redacted[key] = redact_sensitive_mapping({str(k): v for k, v in value.items()})
        else:
            redacted[key] = value
    return redacted
