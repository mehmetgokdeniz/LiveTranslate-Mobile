"""Security primitives: Argon2id hashing, JWT lifecycle, CSPRNG refresh tokens, Google OAuth."""

import hashlib
import secrets
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from typing import Protocol
from uuid import UUID, uuid4

import httpx
import jwt
from argon2 import PasswordHasher
from argon2.exceptions import VerifyMismatchError

from gateway.app.core.config import GatewaySettings
from gateway.app.core.errors import AppDomainError
from livetranslate_shared.enums import SubscriptionTier, UserRole

_PASSWORD_HASHER = PasswordHasher(time_cost=3, memory_cost=65536, parallelism=4, hash_len=32)
_COMMON_WEAK_PASSWORDS = frozenset(
    {
        "password123",
        "1234567890",
        "qwerty12345",
        "letmein1234",
        "admin12345",
        "welcome1234",
    }
)


@dataclass(frozen=True, slots=True)
class AccessTokenClaims:
    """Verified JWT principal extracted from Bearer access token."""

    user_id: UUID
    role: UserRole
    tier: SubscriptionTier
    jti: str


@dataclass(frozen=True, slots=True)
class VerifiedGoogleIdentity:
    """Verified identity extracted from Google Credential Manager ID token."""

    google_sub: str
    email: str
    display_name: str


class GoogleTokenVerifier(Protocol):
    """Protocol for verifying Google OAuth 2.0 ID tokens (injectable for tests)."""

    async def verify_id_token(self, id_token: str) -> VerifiedGoogleIdentity: ...


class HttpGoogleTokenVerifier:
    """Verifies Google ID tokens against Google's tokeninfo endpoint with audience check."""

    def __init__(self, expected_client_id: str) -> None:
        self._expected_client_id = expected_client_id

    async def verify_id_token(self, id_token: str) -> VerifiedGoogleIdentity:
        try:
            async with httpx.AsyncClient(timeout=5.0) as client:
                resp = await client.get(
                    "https://oauth2.googleapis.com/tokeninfo",
                    params={"id_token": id_token},
                )
        except httpx.HTTPError as exc:
            raise AppDomainError(
                code="EXTERNAL_SERVICE_UNAVAILABLE",
                message="External verification service is temporarily unavailable.",
                status_code=503,
            ) from exc

        if resp.status_code != 200:
            raise AppDomainError(
                code="AUTH_GOOGLE_TOKEN_INVALID",
                message="Google sign-in could not be verified. Please try again.",
                status_code=401,
            )
        payload = resp.json()
        aud = str(payload.get("aud", ""))
        sub = str(payload.get("sub", ""))
        email = str(payload.get("email", ""))
        email_verified = str(payload.get("email_verified", "")).lower() == "true"
        if not sub or not email or not email_verified:
            raise AppDomainError(
                code="AUTH_GOOGLE_TOKEN_INVALID",
                message="Google sign-in could not be verified. Please try again.",
                status_code=401,
            )
        if self._expected_client_id and aud != self._expected_client_id:
            raise AppDomainError(
                code="AUTH_GOOGLE_TOKEN_INVALID",
                message="Google sign-in could not be verified. Please try again.",
                status_code=401,
            )
        display_name = str(payload.get("name") or email.split("@", maxsplit=1)[0])[:80]
        return VerifiedGoogleIdentity(
            google_sub=sub, email=email.lower(), display_name=display_name
        )


def validate_password_policy(password: str) -> None:
    """Enforce >= 10 chars, >= 1 letter, >= 1 digit, and non-common weak list (TRD Sec. 2.1)."""
    has_alpha = any(ch.isalpha() for ch in password)
    has_digit = any(ch.isdigit() for ch in password)
    if len(password) < 10 or not has_alpha or not has_digit:
        raise AppDomainError(
            code="VALIDATION_ERROR",
            message="Password must be at least 10 characters and include a letter and a digit.",
            status_code=422,
            details={"password": "Must be >= 10 chars with at least 1 letter and 1 digit"},
        )
    if password.lower() in _COMMON_WEAK_PASSWORDS:
        raise AppDomainError(
            code="VALIDATION_ERROR",
            message="Password is too common. Please choose a stronger password.",
            status_code=422,
            details={"password": "Common weak password rejected"},
        )


def hash_password(password: str) -> str:
    return _PASSWORD_HASHER.hash(password)


def verify_password(password_hash: str, password: str) -> bool:
    try:
        return _PASSWORD_HASHER.verify(password_hash, password)
    except VerifyMismatchError:
        return False


def generate_refresh_token() -> tuple[str, str]:
    """Return (raw_opaque_token, sha256_hex_hash)."""
    raw_token = secrets.token_urlsafe(48)
    return raw_token, hash_refresh_token(raw_token)


def hash_refresh_token(raw_token: str) -> str:
    return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()


def create_access_token(
    *,
    user_id: UUID,
    role: UserRole,
    tier: SubscriptionTier,
    settings: GatewaySettings,
) -> str:
    now = datetime.now(UTC)
    payload = {
        "sub": str(user_id),
        "role": role.value,
        "tier": tier.value,
        "jti": uuid4().hex,
        "iat": int(now.timestamp()),
        "exp": int((now + timedelta(seconds=settings.jwt_access_ttl_seconds)).timestamp()),
    }
    return jwt.encode(payload, settings.jwt_secret_key, algorithm="HS256")


def decode_access_token(token: str, settings: GatewaySettings) -> AccessTokenClaims:
    try:
        raw = jwt.decode(token, settings.jwt_secret_key, algorithms=["HS256"])
        return AccessTokenClaims(
            user_id=UUID(str(raw["sub"])),
            role=UserRole(str(raw["role"])),
            tier=SubscriptionTier(str(raw["tier"])),
            jti=str(raw["jti"]),
        )
    except (jwt.PyJWTError, KeyError, ValueError) as exc:
        raise AppDomainError(
            code="AUTH_UNAUTHORIZED",
            message="Your session has expired. Please sign in again.",
            status_code=401,
        ) from exc
