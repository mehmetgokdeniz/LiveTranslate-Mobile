"""Test factories and deterministic fakes for Gateway integration tests."""

from datetime import UTC, datetime, timedelta
from uuid import uuid4

from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.core.config import GatewaySettings
from gateway.app.core.errors import AppDomainError
from gateway.app.core.security import (
    VerifiedGoogleIdentity,
    create_access_token,
    hash_password,
)
from gateway.app.db.models_auth import QuotaLedgerEntry, User, UserQuota
from gateway.app.services.google_play_client import VerifiedPlaySubscription
from livetranslate_shared.enums import (
    QuotaLedgerReason,
    SubscriptionStatus,
    SubscriptionTier,
    UserRole,
)
from livetranslate_shared.quota_math import (
    FREE_CYCLE_ALLOWANCE_SECONDS,
    PRO_CYCLE_ALLOWANCE_SECONDS,
)


class FakeGoogleTokenVerifier:
    """Deterministic test double for Google Credential Manager ID tokens."""

    def __init__(self) -> None:
        self.tokens: dict[str, VerifiedGoogleIdentity] = {
            "valid-google-token-alice-0001": VerifiedGoogleIdentity(
                google_sub="google-sub-alice-001",
                email="alice.google@example.com",
                display_name="Alice Google",
            )
        }

    async def verify_id_token(self, id_token: str) -> VerifiedGoogleIdentity:
        identity = self.tokens.get(id_token)
        if identity is None:
            raise AppDomainError(
                code="AUTH_GOOGLE_TOKEN_INVALID",
                message="Google sign-in could not be verified. Please try again.",
                status_code=401,
            )
        return identity


async def create_user_with_quota(
    session: AsyncSession,
    *,
    email: str,
    role: UserRole = UserRole.USER_FREE,
    tier: SubscriptionTier = SubscriptionTier.FREE,
    remaining_seconds: int | None = None,
    password: str = "StrongPass123",
    cycle_end_at: datetime | None = None,
) -> User:
    """Persist a user + quota + initial grant ledger row inside a transaction."""
    now = datetime.now(UTC)
    allowance = (
        PRO_CYCLE_ALLOWANCE_SECONDS
        if tier == SubscriptionTier.PRO
        else FREE_CYCLE_ALLOWANCE_SECONDS
    )
    balance = allowance if remaining_seconds is None else remaining_seconds
    user = User(
        id=uuid4(),
        email=email.lower(),
        password_hash=hash_password(password),
        display_name=email.split("@", maxsplit=1)[0],
        role=role,
        subscription_tier=tier,
        created_at=now,
        updated_at=now,
    )
    async with session.begin():
        session.add(user)
        await session.flush()
        session.add(
            UserQuota(
                user_id=user.id,
                remaining_seconds=balance,
                cycle_allowance_seconds=allowance,
                cycle_start_at=now - timedelta(days=1),
                cycle_end_at=cycle_end_at or (now + timedelta(days=29)),
                updated_at=now,
            )
        )
        session.add(
            QuotaLedgerEntry(
                user_id=user.id,
                delta_seconds=allowance,
                balance_after_seconds=balance,
                reason=QuotaLedgerReason.CYCLE_GRANT,
                note="Test factory grant",
                created_at=now,
            )
        )
    return user


def auth_headers_for(user: User, settings: GatewaySettings) -> dict[str, str]:
    token = create_access_token(
        user_id=user.id, role=user.role, tier=user.subscription_tier, settings=settings
    )
    return {"Authorization": f"Bearer {token}"}


class FakeGooglePlayVerifier:
    """Deterministic fake Google Play Developer API verifier for billing & RTDN tests."""

    def __init__(self) -> None:
        now = datetime.now(UTC)
        self.subscriptions: dict[str, VerifiedPlaySubscription] = {
            "play-token-pro-valid-0001": VerifiedPlaySubscription(
                product_id="livetranslate_pro_monthly",
                purchase_token="play-token-pro-valid-0001",
                status=SubscriptionStatus.ACTIVE,
                starts_at=now,
                expires_at=now + timedelta(days=30),
            ),
            "play-token-expired-0002": VerifiedPlaySubscription(
                product_id="livetranslate_pro_monthly",
                purchase_token="play-token-expired-0002",
                status=SubscriptionStatus.EXPIRED,
                starts_at=now - timedelta(days=60),
                expires_at=now - timedelta(days=30),
            ),
        }

    async def verify_subscription(
        self, *, package_name: str, product_id: str, purchase_token: str
    ) -> VerifiedPlaySubscription:
        sub = self.subscriptions.get(purchase_token)
        if sub is None:
            raise AppDomainError(
                "BILLING_PURCHASE_INVALID", "We could not verify your Google Play purchase.", 400
            )
        return sub


class FakePubSubOidcVerifier:
    """Deterministic fake Pub/Sub OIDC JWT verifier."""

    VALID_TOKEN = "Bearer valid-pubsub-oidc-jwt"

    async def verify_bearer_jwt(
        self, authorization_header: str | None, *, expected_audience: str
    ) -> None:
        if authorization_header != self.VALID_TOKEN:
            raise AppDomainError(
                "AUTH_WEBHOOK_SIGNATURE_INVALID", "Invalid webhook authentication.", 401
            )
